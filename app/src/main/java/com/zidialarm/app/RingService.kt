package com.zidialarm.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat

/**
 * Foreground service that keeps the alarm sound + vibration going until
 * AlarmActivity reports the step target is done. The sound keeps ringing
 * even if the alarm screen is sent to background.
 *
 * v1.4 fixes (user-reported):
 * - Power button dabane se alarm band nahi hoga: screen-off hote hi watchdog
 *   awaaz + vibration dobara full karta hai aur alarm screen wapas kholta hai.
 *   (Android power key ko app seedha block nahi kar sakti — isliye dabate hi
 *   turant wapas on karna hi sahi fix hai.)
 * - Volume button se awaaz kam nahi hogi: har 2 second me watchdog alarm
 *   volume ko wapas MAX par le jata hai, aur AlarmActivity volume keys ko
 *   kha jati hai (swallow).
 * - Vibration band ho jaye to watchdog har 5 second me dobara shuru karta hai.
 */
class RingService : Service() {

    companion object {
        const val ACTION_STOP = "com.zidialarm.app.STOP_RINGING"
        const val CHANNEL_ID = "zidi_alarm_channel"
        const val NOTIF_ID = 2001

        @Volatile
        var isRinging: Boolean = false
            private set

        @Volatile
        var lastTargetSteps: Int = AlarmScheduler.TARGET_STEPS
            private set

        @Volatile
        var lastIsTest: Boolean = false
            private set

        fun stop(context: Context) {
            val intent = Intent(context, RingService::class.java).apply {
                action = ACTION_STOP
            }
            try {
                context.startService(intent)
            } catch (_: Exception) {
                try {
                    context.stopService(Intent(context, RingService::class.java))
                } catch (_: Exception) {
                }
            }
        }

        /** Alarm screen se volume wapas MAX karne ke liye (volume key dabane par). */
        fun forceMaxVolume(context: Context) {
            try {
                val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                val max = am.getStreamMaxVolume(AudioManager.STREAM_ALARM)
                if (am.getStreamVolume(AudioManager.STREAM_ALARM) != max) {
                    am.setStreamVolume(AudioManager.STREAM_ALARM, max, 0)
                }
            } catch (_: Exception) {
            }
        }
    }

    private var mediaPlayer: MediaPlayer? = null
    private var voicePlayer: MediaPlayer? = null
    private var voiceIndex: Int = 0
    private var usingRingtoneFallback: Boolean = false
    private val voiceClips = intArrayOf(R.raw.voice_wake1, R.raw.voice_wake2, R.raw.voice_wake3)
    private var vibrator: Vibrator? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var audioManager: AudioManager? = null
    private var oldAlarmVolume: Int = -1
    private val handler = Handler(Looper.getMainLooper())
    private var ringtoneFallback: android.media.Ringtone? = null
    private var lastVibrateMs: Long = 0L
    private var lastVoiceActivityMs: Long = 0L
    private var screenReceiverRegistered: Boolean = false

    private val ringtoneReplay = object : Runnable {
        override fun run() {
            if (!isRinging) return
            try {
                if (ringtoneFallback?.isPlaying != true) ringtoneFallback?.play()
            } catch (_: Exception) {
            }
            handler.postDelayed(this, 2000L)
        }
    }

    /** Har 2 second: volume MAX, vibration zinda, voice chal rahi — nahi to dobara shuru. */
    private val watchdog = object : Runnable {
        override fun run() {
            if (!isRinging) return
            try {
                ensureMaxVolume()
                ensureWakeLock()
                // Vibration: kuch phones screen-off par vibration rok dete hain.
                if (SystemClock.elapsedRealtime() - lastVibrateMs > 4000L) {
                    startVibration()
                }
                // Voice atak gayi ho (power dabane / audio focus chhinne par) to dobara.
                val voiceSilentMs = SystemClock.elapsedRealtime() - lastVoiceActivityMs
                if (!usingRingtoneFallback && voicePlayer == null && voiceSilentMs > 1500L) {
                    playNextVoiceClip()
                } else if (!usingRingtoneFallback && voicePlayer != null &&
                    voicePlayer?.isPlaying != true && voiceSilentMs > 3000L
                ) {
                    playNextVoiceClip()
                }
            } catch (_: Exception) {
            }
            handler.postDelayed(this, 2000L)
        }
    }

    /** Power button / screen-off-on par turant awaaz + vibration + screen wapas lao. */
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (!isRinging) return
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    // Power dabate hi screen band hoti hai — 700 ms me wapas kholo.
                    handler.postDelayed({
                        if (!isRinging) return@postDelayed
                        ensureMaxVolume()
                        startVibration()
                        reopenAlarmScreen()
                    }, 700L)
                }
                Intent.ACTION_SCREEN_ON -> {
                    ensureMaxVolume()
                    startVibration()
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        createChannel()
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
            vm.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }
        try {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
            }
            registerReceiver(screenReceiver, filter)
            screenReceiverRegistered = true
        } catch (_: Exception) {
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopRinging()
            return START_NOT_STICKY
        }
        val targetSteps = intent?.getIntExtra(
            AlarmScheduler.EXTRA_TARGET_STEPS,
            AlarmScheduler.TARGET_STEPS
        ) ?: AlarmScheduler.TARGET_STEPS
        val isTest = intent?.getBooleanExtra(AlarmScheduler.EXTRA_IS_TEST, false) ?: false
        lastTargetSteps = targetSteps
        lastIsTest = isTest
        startRinging(targetSteps, isTest)
        return START_STICKY
    }

    /** App swipe-away karne par bhi bajta rahe — service ko dobara shuru karo. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        if (isRinging) {
            try {
                val restart = Intent(this, RingService::class.java).apply {
                    putExtra(AlarmScheduler.EXTRA_TARGET_STEPS, lastTargetSteps)
                    putExtra(AlarmScheduler.EXTRA_IS_TEST, lastIsTest)
                }
                androidx.core.content.ContextCompat.startForegroundService(this, restart)
            } catch (_: Exception) {
            }
        }
        super.onTaskRemoved(rootIntent)
    }

    private fun ensureMaxVolume() {
        try {
            val am = audioManager ?: return
            val max = am.getStreamMaxVolume(AudioManager.STREAM_ALARM)
            if (am.getStreamVolume(AudioManager.STREAM_ALARM) != max) {
                am.setStreamVolume(AudioManager.STREAM_ALARM, max, 0)
            }
        } catch (_: Exception) {
        }
    }

    private fun ensureWakeLock() {
        try {
            if (wakeLock?.isHeld != true) {
                val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                wakeLock = pm.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    "ZidiAlarm::Ringing"
                ).apply { acquire(10 * 60 * 1000L) }
            }
        } catch (_: Exception) {
        }
    }

    private fun reopenAlarmScreen() {
        try {
            val activityIntent = Intent(this, AlarmActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(AlarmScheduler.EXTRA_TARGET_STEPS, lastTargetSteps)
                putExtra(AlarmScheduler.EXTRA_IS_TEST, lastIsTest)
            }
            startActivity(activityIntent)
        } catch (_: Exception) {
            // Background launch block ho to full-screen notification backup hai.
            try {
                startForeground(NOTIF_ID, buildNotification(lastTargetSteps, lastIsTest))
            } catch (_: Exception) {
            }
        }
    }

    private fun startRinging(targetSteps: Int, isTest: Boolean) {
        if (isRinging) {
            // Already ringing: just refresh the foreground notification.
            startForeground(NOTIF_ID, buildNotification(targetSteps, isTest))
            return
        }
        isRinging = true
        lastVoiceActivityMs = SystemClock.elapsedRealtime()

        ensureWakeLock()

        // Alarm volume full, taaki awaaz dab na jaye. Band hone par wapas.
        try {
            val am = audioManager
            if (am != null) {
                oldAlarmVolume = am.getStreamVolume(AudioManager.STREAM_ALARM)
                val max = am.getStreamMaxVolume(AudioManager.STREAM_ALARM)
                am.setStreamVolume(AudioManager.STREAM_ALARM, max, 0)
            }
        } catch (_: Exception) {
        }

        startForeground(NOTIF_ID, buildNotification(targetSteps, isTest))
        startVoiceLoop()
        startVibration()
        handler.removeCallbacks(watchdog)
        handler.postDelayed(watchdog, 2000L)
    }

    /**
     * v1.5: purani rude voices DELETE kar di — ab nayi Hindi wake-up voices loop:
     * 1. "Jaldi uth, subah ho gayi hai, jaldi uth!"
     * 2. "Utho, subah ho gayi hai, ab aur mat so."
     * 3. "Jaldi utho, ab walk par chalo, sau kadam poore karo."
     * Same voice (vdc_NOID29, hi) — teeno lines faster-whisper se audit-clean hain.
     * Volume NEVER drops as steps progress - user requirement, guaranteed.
     * Only completing the steps (AlarmActivity -> RingService.stop) ends this.
     */
    private fun startVoiceLoop() {
        voiceIndex = 0
        usingRingtoneFallback = false
        playNextVoiceClip()
    }

    private fun playNextVoiceClip() {
        if (!isRinging) return
        lastVoiceActivityMs = SystemClock.elapsedRealtime()
        try {
            voicePlayer?.release()
        } catch (_: Exception) {
        }
        voicePlayer = null
        try {
            val resId = voiceClips[voiceIndex % voiceClips.size]
            voiceIndex += 1
            val fd = resources.openRawResourceFd(resId)
            val player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                setDataSource(fd.fileDescriptor, fd.startOffset, fd.length)
                // FULL volume, always. Never lower it, never fade.
                setVolume(1.0f, 1.0f)
                setOnCompletionListener {
                    lastVoiceActivityMs = SystemClock.elapsedRealtime()
                    if (isRinging) playNextVoiceClip()
                }
                setOnErrorListener { _, _, _ ->
                    if (isRinging && !usingRingtoneFallback) startRingtoneFallback()
                    true
                }
                prepare()
            }
            try {
                fd.close()
            } catch (_: Exception) {
            }
            voicePlayer = player
            player.start()
            lastVoiceActivityMs = SystemClock.elapsedRealtime()
        } catch (_: Exception) {
            if (isRinging && !usingRingtoneFallback) startRingtoneFallback()
        }
    }

    /**
     * Safety fallback ONLY if the voice files cannot play at all: normal
     * alarm ringtone loop, so the alarm is never silent. Should never trigger
     * because the voice files are bundled in the APK.
     */
    private fun startRingtoneFallback() {
        usingRingtoneFallback = true
        try {
            voicePlayer?.release()
        } catch (_: Exception) {
        }
        voicePlayer = null
        startSound()
    }

    private fun startSound() {
        val alarmUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        try {
            val player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                setDataSource(applicationContext, alarmUri)
                isLooping = true
                prepare()
            }
            mediaPlayer = player
            player.start()
        } catch (_: Exception) {
            // Fallback: system Ringtone, replayed every 2 seconds.
            try {
                ringtoneFallback = RingtoneManager.getRingtone(applicationContext, alarmUri)
                ringtoneFallback?.audioAttributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                ringtoneFallback?.play()
                handler.post(ringtoneReplay)
            } catch (_: Exception) {
            }
        }
    }

    private fun startVibration() {
        try {
            val pattern = longArrayOf(0L, 1000L, 500L)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator?.vibrate(VibrationEffect.createWaveform(pattern, 0))
            } else {
                @Suppress("DEPRECATION")
                vibrator?.vibrate(pattern, 0)
            }
            lastVibrateMs = SystemClock.elapsedRealtime()
        } catch (_: Exception) {
        }
    }

    private fun buildNotification(targetSteps: Int, isTest: Boolean): Notification {
        val activityIntent = Intent(this, AlarmActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(AlarmScheduler.EXTRA_TARGET_STEPS, targetSteps)
            putExtra(AlarmScheduler.EXTRA_IS_TEST, isTest)
        }
        val fullScreenPending = PendingIntent.getActivity(
            this,
            2002,
            activityIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val title = if (isTest) {
            "TEST alarm baj raha hai: 10 steps chalo"
        } else {
            "Zidi Alarm baj raha hai: 100 steps chalo"
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(title)
            .setContentText("Alarm tabhi band hoga jab steps poore honge. Tap karo.")
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setOngoing(true)
            .setAutoCancel(false)
            .setFullScreenIntent(fullScreenPending, true)
            .setContentIntent(fullScreenPending)
            .build()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.channel_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = getString(R.string.channel_desc)
                setSound(null, null)
                enableVibration(false)
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    private fun stopRinging() {
        if (!isRinging && mediaPlayer == null && ringtoneFallback == null) {
            stopSelfSafely()
            return
        }
        isRinging = false
        handler.removeCallbacks(ringtoneReplay)
        handler.removeCallbacks(watchdog)
        try {
            voicePlayer?.stop()
        } catch (_: Exception) {
        }
        try {
            voicePlayer?.release()
        } catch (_: Exception) {
        }
        voicePlayer = null
        usingRingtoneFallback = false
        try {
            mediaPlayer?.stop()
        } catch (_: Exception) {
        }
        try {
            mediaPlayer?.release()
        } catch (_: Exception) {
        }
        mediaPlayer = null
        try {
            ringtoneFallback?.stop()
        } catch (_: Exception) {
        }
        ringtoneFallback = null
        try {
            vibrator?.cancel()
        } catch (_: Exception) {
        }
        try {
            val am = audioManager
            if (am != null && oldAlarmVolume >= 0) {
                am.setStreamVolume(AudioManager.STREAM_ALARM, oldAlarmVolume, 0)
            }
        } catch (_: Exception) {
        }
        oldAlarmVolume = -1
        try {
            wakeLock?.let { if (it.isHeld) it.release() }
        } catch (_: Exception) {
        }
        wakeLock = null
        stopSelfSafely()
    }

    private fun stopSelfSafely() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        } catch (_: Exception) {
        }
        try {
            stopSelf()
        } catch (_: Exception) {
        }
    }

    override fun onDestroy() {
        // Service kisi bhi wajah se mare to awaaz/vibration atakni nahi chahiye.
        handler.removeCallbacks(ringtoneReplay)
        handler.removeCallbacks(watchdog)
        if (screenReceiverRegistered) {
            try {
                unregisterReceiver(screenReceiver)
            } catch (_: Exception) {
            }
            screenReceiverRegistered = false
        }
        if (isRinging || mediaPlayer != null || ringtoneFallback != null || voicePlayer != null) {
            isRinging = false
            try {
                voicePlayer?.stop()
                voicePlayer?.release()
            } catch (_: Exception) {
            }
            voicePlayer = null
            try {
                mediaPlayer?.stop()
                mediaPlayer?.release()
            } catch (_: Exception) {
            }
            mediaPlayer = null
            try {
                ringtoneFallback?.stop()
            } catch (_: Exception) {
            }
            ringtoneFallback = null
            try {
                vibrator?.cancel()
            } catch (_: Exception) {
            }
            try {
                val am = audioManager
                if (am != null && oldAlarmVolume >= 0) {
                    am.setStreamVolume(AudioManager.STREAM_ALARM, oldAlarmVolume, 0)
                }
            } catch (_: Exception) {
            }
            try {
                wakeLock?.let { if (it.isHeld) it.release() }
            } catch (_: Exception) {
            }
            wakeLock = null
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
