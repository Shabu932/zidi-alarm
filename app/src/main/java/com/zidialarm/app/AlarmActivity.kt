package com.zidialarm.app

import android.animation.ObjectAnimator
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

/**
 * Zidi alarm screen: NO dismiss button, NO snooze, back button does nothing.
 * Shows the LIVE step count and stops ringing only when the target is reached.
 */
class AlarmActivity : AppCompatActivity() {

    private var targetSteps: Int = AlarmScheduler.TARGET_STEPS
    private var isTest: Boolean = false
    private var done: Boolean = false
    private var stepCounter: StepCounter? = null
    private var gpsTracker: GpsTracker? = null
    private var lastGpsMeters: Float = 0f
    private var prevStepsShown: Int = 0
    private var stepsOffset: Int = 0
    private var lastStepTimeMs: Long = 0L
    private val tickHandler = Handler(Looper.getMainLooper())
    private val tickRunnable = object : Runnable {
        override fun run() {
            updateLastStepText()
            if (!done) tickHandler.postDelayed(this, 1000L)
        }
    }

    private lateinit var tvSteps: TextView
    private lateinit var tvTarget: TextView
    private lateinit var tvStepFlash: TextView
    private lateinit var tvLastStep: TextView
    private lateinit var progressSteps: ProgressBar
    private lateinit var tvRemaining: TextView
    private lateinit var tvSensor: TextView
    private lateinit var tvGps: TextView
    private lateinit var tvTestBadge: TextView
    private lateinit var tvDone: TextView
    private lateinit var btnDone: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Volume buttons alarm ki awaaz ko control na karein — hamesha MAX rahe.
        volumeControlStream = AudioManager.STREAM_ALARM

        // Lock screen ke upar dikho, screen on karo, screen on rakho.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        window.addFlags(
            WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD
        )

        setContentView(R.layout.activity_alarm)

        tvSteps = findViewById(R.id.tvSteps)
        tvTarget = findViewById(R.id.tvTarget)
        tvStepFlash = findViewById(R.id.tvStepFlash)
        tvLastStep = findViewById(R.id.tvLastStep)
        progressSteps = findViewById(R.id.progressSteps)
        tvRemaining = findViewById(R.id.tvRemaining)
        tvSensor = findViewById(R.id.tvSensor)
        tvGps = findViewById(R.id.tvGps)
        tvTestBadge = findViewById(R.id.tvTestBadge)
        tvDone = findViewById(R.id.tvDone)
        btnDone = findViewById(R.id.btnDone)

        // Back button zidi: kuch nahi karega jab tak steps poore na hon.
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (done) {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    }
                    // Not done: swallow the back press, alarm keeps ringing.
                }
            }
        )

        readExtras(intent)
        applyTargetToUi()

        btnDone.setOnClickListener {
            finish()
        }

        // Agar service kisi wajah se nahi chal rahi to awaaz dobara shuru karo.
        if (!RingService.isRinging) {
            try {
                val serviceIntent = Intent(this, RingService::class.java).apply {
                    putExtra(AlarmScheduler.EXTRA_TARGET_STEPS, targetSteps)
                    putExtra(AlarmScheduler.EXTRA_IS_TEST, isTest)
                }
                ContextCompat.startForegroundService(this, serviceIntent)
            } catch (_: Exception) {
            }
        }

        startCounting()
        startGps()
        tickHandler.removeCallbacks(tickRunnable)
        tickHandler.post(tickRunnable)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (done) return
        readExtras(intent)
        applyTargetToUi()
        startCounting()
        startGps()
    }

    override fun onResume() {
        super.onResume()
        // Wapas aate hi volume dobara MAX — power/volume dabane ke baad bhi.
        RingService.forceMaxVolume(this)
    }

    /**
     * Volume keys ko kha jao: volume up/down/mute se alarm ki awaaz kam/band
     * nahi hogi. Power key ko Android app-level par block nahi kar sakta,
     * isliye uska fix RingService me hai (screen-off hote hi wapas on + ring).
     */
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (!done && (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN ||
                keyCode == KeyEvent.KEYCODE_VOLUME_UP ||
                keyCode == KeyEvent.KEYCODE_VOLUME_MUTE)
        ) {
            RingService.forceMaxVolume(this)
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun dispatchKeyEvent(event: KeyEvent?): Boolean {
        if (!done && event?.action == KeyEvent.ACTION_DOWN &&
            (event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN ||
                event.keyCode == KeyEvent.KEYCODE_VOLUME_UP ||
                event.keyCode == KeyEvent.KEYCODE_VOLUME_MUTE)
        ) {
            RingService.forceMaxVolume(this)
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    private fun readExtras(intent: Intent?) {
        targetSteps = intent?.getIntExtra(
            AlarmScheduler.EXTRA_TARGET_STEPS,
            AlarmScheduler.TARGET_STEPS
        ) ?: AlarmScheduler.TARGET_STEPS
        if (targetSteps <= 0) targetSteps = AlarmScheduler.TARGET_STEPS
        isTest = intent?.getBooleanExtra(AlarmScheduler.EXTRA_IS_TEST, false) ?: false
        // Power dabane se screen dobara bani to pehle wale steps wapas lo.
        stepsOffset = try {
            AlarmScheduler.loadStepProgress(this, targetSteps, isTest)
        } catch (_: Exception) {
            0
        }
    }

    private fun applyTargetToUi() {
        tvTarget.text = "/ $targetSteps steps"
        progressSteps.max = targetSteps
        progressSteps.progress = stepsOffset.coerceIn(0, targetSteps)
        tvSteps.text = stepsOffset.toString()
        val remaining0 = (targetSteps - stepsOffset).coerceAtLeast(0)
        tvRemaining.text = if (remaining0 == 0) "Poora ho gaya!" else "$remaining0 steps baaki"
        prevStepsShown = 0
        lastStepTimeMs = 0L
        tvStepFlash.visibility = View.INVISIBLE
        tvLastStep.text = if (stepsOffset > 0) {
            "$stepsOffset steps pehle se gine hue hain — chalo!"
        } else {
            "Abhi tak koi step nahi gina — chalo!"
        }
        tvTestBadge.visibility = if (isTest) View.VISIBLE else View.GONE
        tvDone.visibility = View.GONE
        btnDone.visibility = View.GONE
    }

    private fun startCounting() {
        stepCounter?.stop()
        done = false
        stepCounter = StepCounter(
            this,
            onStepsChanged = { steps ->
                runOnUiThread {
                    if (done) return@runOnUiThread
                    val delta = (steps - prevStepsShown).coerceAtLeast(0)
                    prevStepsShown = steps
                    // Offset = power dabane se pehle gine hue steps, total wahi + naye.
                    val total = (stepsOffset + steps).coerceAtMost(targetSteps)
                    tvSteps.text = total.toString()
                    progressSteps.progress = total
                    val remaining = (targetSteps - total).coerceAtLeast(0)
                    tvRemaining.text = if (remaining == 0) {
                        "Poora ho gaya!"
                    } else {
                        "$remaining steps baaki"
                    }
                    if (delta > 0) {
                        lastStepTimeMs = SystemClock.elapsedRealtime()
                        showStepFlash(delta)
                        pulseSteps()
                        updateLastStepText()
                        try {
                            AlarmScheduler.saveStepProgress(
                                this@AlarmActivity, total, targetSteps, isTest
                            )
                        } catch (_: Exception) {
                        }
                    }
                    if (total >= targetSteps) {
                        finishRinging()
                    }
                }
            },
            onSensorInfo = { info ->
                runOnUiThread {
                    tvSensor.text = info
                }
            }
        )
        stepCounter?.start()
    }

    private fun startGps() {
        gpsTracker?.stop()
        lastGpsMeters = 0f
        tvGps.text = "GPS doori: 0 m"
        gpsTracker = GpsTracker(this) { meters, status ->
            runOnUiThread {
                lastGpsMeters = meters
                tvGps.text = "GPS doori: ${meters.toInt()} m • $status"
            }
        }
        gpsTracker?.start()
    }

    /** Har naya step dikhe: "+N" flash + number ka pulse, taaki counting saaf nazar aaye. */
    private fun showStepFlash(delta: Int) {
        tvStepFlash.animate().cancel()
        tvStepFlash.text = "+$delta"
        tvStepFlash.visibility = View.VISIBLE
        tvStepFlash.alpha = 1f
        tvStepFlash.animate()
            .alpha(0f)
            .setStartDelay(250L)
            .setDuration(700L)
            .withEndAction { tvStepFlash.visibility = View.INVISIBLE }
            .start()
    }

    private fun pulseSteps() {
        ObjectAnimator.ofFloat(tvSteps, "scaleX", 1f, 1.12f, 1f).setDuration(300L).start()
        ObjectAnimator.ofFloat(tvSteps, "scaleY", 1f, 1.12f, 1f).setDuration(300L).start()
    }

    /** Har second update: aakhri step kab gina, taaki pata chale counting chal rahi hai ya ruki hai. */
    private fun updateLastStepText() {
        if (done) {
            tvLastStep.text = "Counting poori ho gayi • $targetSteps steps"
            return
        }
        if (lastStepTimeMs == 0L) {
            tvLastStep.text = "Abhi tak koi step nahi gina — chalo!"
            return
        }
        val secs = ((SystemClock.elapsedRealtime() - lastStepTimeMs) / 1000L).coerceAtLeast(0L)
        tvLastStep.text = if (secs == 0L) {
            "Aakhri step: abhi-abhi gina"
        } else {
            "Aakhri step: $secs second pehle"
        }
    }

    private fun finishRinging() {
        if (done) return
        done = true
        tickHandler.removeCallbacks(tickRunnable)
        stepCounter?.stop()
        stepCounter = null
        gpsTracker?.stop()
        gpsTracker = null
        RingService.stop(this)
        try {
            AlarmScheduler.clearStepProgress(this)
        } catch (_: Exception) {
        }
        if (!isTest) {
            try {
                AlarmScheduler.recordDone(this, lastGpsMeters)
            } catch (_: Exception) {
            }
        }
        tvSteps.text = targetSteps.toString()
        progressSteps.progress = targetSteps
        tvRemaining.text = "Poora ho gaya!"
        tvStepFlash.visibility = View.INVISIBLE
        updateLastStepText()
        tvDone.visibility = View.VISIBLE
        btnDone.visibility = View.VISIBLE
    }

    override fun onDestroy() {
        // Screen band ho bhi jaye to service bajti rahegi; counter yahin rok do
        // taaki dobara khulne par counting saaf shuru ho.
        tickHandler.removeCallbacks(tickRunnable)
        stepCounter?.stop()
        stepCounter = null
        gpsTracker?.stop()
        gpsTracker = null
        super.onDestroy()
    }
}
