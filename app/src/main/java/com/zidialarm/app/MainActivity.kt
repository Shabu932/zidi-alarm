package com.zidialarm.app

import android.Manifest
import android.app.AlarmManager
import android.app.DatePickerDialog
import android.app.NotificationManager
import android.app.TimePickerDialog
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.RenderEffect
import android.graphics.Shader
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.ProgressBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.util.Calendar

class MainActivity : AppCompatActivity() {

    companion object {
        private const val REQ_RUNTIME_PERMS = 3001
    }

    private lateinit var tvStatus: TextView
    private lateinit var tvAlarmTime: TextView
    private lateinit var tvNextAlarm: TextView
    private lateinit var tvLastDone: TextView
    private lateinit var tvGuardStatus: TextView
    private lateinit var tvAdminNag: TextView
    private lateinit var tvMonthStatus: TextView
    private lateinit var progressMonth: ProgressBar
    private lateinit var btnMonthStart: Button
    private lateinit var btnMonthClear: Button
    private lateinit var switchAlarm: Switch
    private lateinit var tvPerms: TextView
    private var previewPlayer: MediaPlayer? = null
    private var previewIndex: Int = 0
    private var previewPlaying: Boolean = false
    private val previewClips = intArrayOf(R.raw.voice_wake1, R.raw.voice_wake2, R.raw.voice_wake3)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvStatus = findViewById(R.id.tvStatus)
        tvAlarmTime = findViewById(R.id.tvAlarmTime)
        tvNextAlarm = findViewById(R.id.tvNextAlarm)
        tvLastDone = findViewById(R.id.tvLastDone)
        tvGuardStatus = findViewById(R.id.tvGuardStatus)
        tvAdminNag = findViewById(R.id.tvAdminNag)
        tvMonthStatus = findViewById(R.id.tvMonthStatus)
        progressMonth = findViewById(R.id.progressMonth)
        btnMonthStart = findViewById(R.id.btnMonthStart)
        btnMonthClear = findViewById(R.id.btnMonthClear)
        switchAlarm = findViewById(R.id.switchAlarm)
        tvPerms = findViewById(R.id.tvPerms)
        val btnChangeTime: Button = findViewById(R.id.btnChangeTime)
        val btnTest: Button = findViewById(R.id.btnTest)
        val btnPreview: Button = findViewById(R.id.btnPreview)
        val btnAdminLock: Button = findViewById(R.id.btnAdminLock)
        val btnPerms: Button = findViewById(R.id.btnPerms)
        val btnBattery: Button = findViewById(R.id.btnBattery)
        val btnOverlay: Button = findViewById(R.id.btnOverlay)

        // v1.5: Clear Data hua tha to backup se alarm setting wapas lao.
        // (Backup Documents/ZidiAlarm me rehta hai — Clear Data use nahi mitata.)
        try {
            if (AlarmStateBackup.restoreIfCleared(this)) {
                Toast.makeText(
                    this,
                    "Data clear hua tha — alarm ki setting backup se wapas laga di gayi hai.",
                    Toast.LENGTH_LONG
                ).show()
            }
        } catch (_: Exception) {
        }
        // v1.5: pehli baar v1.5 khulne par backup bana lo, taaki aage se
        // Clear Data ho to restore ke liye file maujood rahe.
        try {
            val prefs = getSharedPreferences(AlarmScheduler.PREFS, Context.MODE_PRIVATE)
            if (!prefs.getBoolean(AlarmScheduler.KEY_STATE_MARKER, false)) {
                prefs.edit().putBoolean(AlarmScheduler.KEY_STATE_MARKER, true).apply()
                AlarmStateBackup.save(this)
            }
        } catch (_: Exception) {
        }

        // App khulte hi roz wala alarm pakka lagao (pehle se laga ho to wahi rehta hai).
        try {
            if (AlarmScheduler.isEnabled(this)) {
                AlarmScheduler.scheduleDaily(this)
            }
        } catch (_: Exception) {
        }

        // v1.6 glassmorphism: API 31+ par peeche wale glow blobs ko blur karo.
        // Purane phones par radial gradient waise bhi soft dikhta hai.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                val blur = RenderEffect.createBlurEffect(
                    70f, 70f, Shader.TileMode.CLAMP
                )
                findViewById<View>(R.id.viewBlob1)?.setRenderEffect(blur)
                findViewById<View>(R.id.viewBlob2)?.setRenderEffect(blur)
            } catch (_: Exception) {
            }
        }

        switchAlarm.isChecked = AlarmScheduler.isEnabled(this)
        switchAlarm.setOnCheckedChangeListener { _, isChecked ->
            // v1.6: lock chal raha ho to switch OFF hi nahi hoga — neend me
            // dab bhi jaye to wapas ON ho jayega aur wajah batayega.
            if (!isChecked && AlarmScheduler.isAlarmLocked(this)) {
                switchAlarm.isChecked = true
                refreshStatus()
                Toast.makeText(
                    this,
                    AlarmScheduler.alarmLockReason(this),
                    Toast.LENGTH_LONG
                ).show()
                return@setOnCheckedChangeListener
            }
            AlarmScheduler.setEnabled(this, isChecked)
            refreshStatus()
            Toast.makeText(
                this,
                if (isChecked) "Alarm ON: roz subah ${AlarmScheduler.alarmTimeText(this)} bajega."
                else "Alarm BAND kar diya hai.",
                Toast.LENGTH_SHORT
            ).show()
        }

        // Apne according time: TimePicker kholo, naya time save karte hi
        // purana alarm cancel hoke EK HI naya alarm lag jata hai.
        btnChangeTime.setOnClickListener {
            val hour = AlarmScheduler.getAlarmHour(this)
            val minute = AlarmScheduler.getAlarmMinute(this)
            TimePickerDialog(this, { _, h, m ->
                AlarmScheduler.setAlarmTime(this, h, m)
                refreshStatus()
                Toast.makeText(
                    this,
                    "Alarm ab roz subah ${AlarmScheduler.alarmTimeText(this)} bajega. Sirf ek hi alarm hai.",
                    Toast.LENGTH_LONG
                ).show()
            }, hour, minute, false).show()
        }

        btnTest.setOnClickListener {
            try {
                AlarmScheduler.scheduleTest(this)
                Toast.makeText(
                    this,
                    "Test alarm 10 second me bajega. 10 steps chalne par band hoga.",
                    Toast.LENGTH_LONG
                ).show()
            } catch (e: Exception) {
                Toast.makeText(this, "Test alarm nahi lag paya: " + e.message, Toast.LENGTH_LONG).show()
            }
        }

        btnPerms.setOnClickListener { fixPermissionsStepwise() }
        btnBattery.setOnClickListener { openBatterySettings() }
        btnOverlay.setOnClickListener { openOverlaySettings() }
        btnAdminLock.setOnClickListener { toggleAdminLock() }
        btnMonthStart.setOnClickListener { pickMonthStartDate() }
        btnMonthClear.setOnClickListener {
            AlarmScheduler.clearMonthLock(this)
            refreshMonth()
            refreshStatus()
            Toast.makeText(
                this,
                "30 din poore ho gaye — lock khatam. Ab alarm ko band kar sakte ho.",
                Toast.LENGTH_LONG
            ).show()
        }
        btnPreview.setOnClickListener {
            if (previewPlaying) {
                stopPreview()
                Toast.makeText(this, "Preview band kar diya.", Toast.LENGTH_SHORT).show()
            } else {
                startPreview()
            }
        }

        refreshStatus()
        refreshPerms()
        refreshGuard()
        refreshMonth()
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
        refreshPerms()
        refreshGuard()
        refreshMonth()
    }

    override fun onPause() {
        stopPreview()
        super.onPause()
    }

    override fun onDestroy() {
        stopPreview()
        super.onDestroy()
    }

    /** Preview: teeno nayi Hindi voices ek baar sunao, taaki subah se pehle pata chale kya bajega. */
    private fun startPreview() {
        previewIndex = 0
        previewPlaying = true
        Toast.makeText(this, "Teeno nayi voices suno, ek ke baad ek.", Toast.LENGTH_SHORT).show()
        playNextPreviewClip()
    }

    private fun playNextPreviewClip() {
        if (!previewPlaying) return
        if (previewIndex >= previewClips.size) {
            stopPreview()
            Toast.makeText(this, "Preview khatam. Subah yahi voices poori awaaz me bajengi.", Toast.LENGTH_LONG).show()
            return
        }
        try {
            previewPlayer?.release()
        } catch (_: Exception) {
        }
        previewPlayer = null
        try {
            val resId = previewClips[previewIndex]
            previewIndex += 1
            val fd = resources.openRawResourceFd(resId)
            val player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                setDataSource(fd.fileDescriptor, fd.startOffset, fd.length)
                setVolume(1.0f, 1.0f)
                setOnCompletionListener {
                    if (previewPlaying) playNextPreviewClip()
                }
                setOnErrorListener { _, _, _ ->
                    stopPreview()
                    Toast.makeText(
                        this@MainActivity,
                        "Preview nahi baj paya.",
                        Toast.LENGTH_SHORT
                    ).show()
                    true
                }
                prepare()
            }
            try {
                fd.close()
            } catch (_: Exception) {
            }
            previewPlayer = player
            player.start()
        } catch (_: Exception) {
            stopPreview()
            Toast.makeText(this, "Preview nahi baj paya.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun stopPreview() {
        previewPlaying = false
        try {
            previewPlayer?.stop()
        } catch (_: Exception) {
        }
        try {
            previewPlayer?.release()
        } catch (_: Exception) {
        }
        previewPlayer = null
    }

    /**
     * v1.5 — Uninstall lock (Device Admin).
     * Imaandaar baat: Android kisi bhi normal app ko uninstall se 100% rokne
     * nahi deta. Jo possible hai wahi kiya hai: Device Admin ON ho to Android
     * khud uninstall rok deta hai — pehle Settings se admin hatana padta hai.
     * Admin hatana user ke haath me hi rehta hai, use app rok nahi sakti.
     * Target poora hone ke baad hi admin hatana chahiye — app khud yaad dilayegi.
     */
    private fun adminComponent(): ComponentName {
        return ComponentName(this, ZidiDeviceAdminReceiver::class.java)
    }

    private fun isAdminActive(): Boolean {
        return try {
            val dpm = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
            dpm.isAdminActive(adminComponent())
        } catch (_: Exception) {
            false
        }
    }

    private fun toggleAdminLock() {
        if (isAdminActive()) {
            Toast.makeText(
                this,
                "Lock ON hai. Hatane ke liye Settings > Security > Device admin apps me jao — target poora hone ke baad hi hatana.",
                Toast.LENGTH_LONG
            ).show()
            return
        }
        try {
            val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                putExtra(
                    DevicePolicyManager.EXTRA_DEVICE_ADMIN,
                    adminComponent()
                )
                putExtra(
                    DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                    "Jab tak subah ka 100 steps target poora na ho, Zidi Alarm uninstall nahi hogi. Admin ON karne se Android khud uninstall rok dega."
                )
            }
            startActivity(intent)
            Toast.makeText(
                this,
                "Device admin wali screen par 'Activate' dabao — uske baad uninstall lock ON ho jayega.",
                Toast.LENGTH_LONG
            ).show()
        } catch (_: Exception) {
            Toast.makeText(this, "Device admin screen nahi khul payi.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun refreshGuard() {
        val adminOn = isAdminActive()
        val doneToday = TargetGuard.isTargetDoneToday(this)
        val monthActive = AlarmScheduler.isMonthLockActive(this)
        val lockActive = monthActive || !doneToday
        tvGuardStatus.text = when {
            adminOn && doneToday && !monthActive ->
                "Uninstall lock: ON hai • Aaj ka target POORA ho gaya — chaaho to lock hata sakte ho."
            adminOn && monthActive ->
                "Uninstall lock: ON hai • 30-din target chal raha hai (Day ${AlarmScheduler.monthDayNumber(this)}/30) — uninstall nahi hogi."
            adminOn ->
                "Uninstall lock: ON hai • Aaj ka target abhi baaki hai — uninstall nahi hogi."
            else ->
                "Uninstall lock: BAND hai • 'UNINSTALL LOCK ON KARO' dabao, warna app uninstall ho sakti hai."
        }
        tvGuardStatus.setTextColor(
            ContextCompat.getColor(
                this,
                if (adminOn) android.R.color.holo_green_dark else android.R.color.holo_red_dark
            )
        )
        // v1.6: lock chal raha ho aur admin OFF ho to HAR BAAR nag karo —
        // banner + notification, dono, jab tak admin dobara ON na ho.
        if (lockActive && !adminOn) {
            tvAdminNag.visibility = View.VISIBLE
            tvAdminNag.text = "⚠ Lock hat gaya hai! Alarm abhi bhi ON hai, lekin app uninstall " +
                "ho sakti hai. Neeche wala 'UNINSTALL LOCK ON KARO' button dabao."
            try {
                AdminNag.notifyAdminOff(this)
            } catch (_: Exception) {
            }
        } else {
            tvAdminNag.visibility = View.GONE
            if (adminOn) {
                try {
                    AdminNag.cancel(this)
                } catch (_: Exception) {
                }
            }
        }
    }

    /** v1.6: 30-din target — start date chuno (default aaj), phir 30 din tak lock. */
    private fun pickMonthStartDate() {
        if (AlarmScheduler.isMonthLockActive(this)) {
            Toast.makeText(
                this,
                "30-din target pehle se chal raha hai (Day ${AlarmScheduler.monthDayNumber(this)}/30).",
                Toast.LENGTH_LONG
            ).show()
            return
        }
        if (AlarmScheduler.isMonthLockCompleted(this)) {
            Toast.makeText(
                this,
                "Pichla 30-din target poora ho gaya — pehle 'LOCK KHATAM KARO' dabao.",
                Toast.LENGTH_LONG
            ).show()
            return
        }
        val now = Calendar.getInstance()
        val dialog = DatePickerDialog(
            this,
            { _, year, month, day ->
                val picked = Calendar.getInstance().apply {
                    set(Calendar.YEAR, year)
                    set(Calendar.MONTH, month)
                    set(Calendar.DAY_OF_MONTH, day)
                    set(Calendar.HOUR_OF_DAY, 0)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }
                AlarmScheduler.startMonthLock(this, picked.timeInMillis)
                refreshMonth()
                refreshStatus()
                Toast.makeText(
                    this,
                    "30-din target shuru! Ab 30 din tak alarm band nahi hoga aur app uninstall nahi hogi.",
                    Toast.LENGTH_LONG
                ).show()
            },
            now.get(Calendar.YEAR),
            now.get(Calendar.MONTH),
            now.get(Calendar.DAY_OF_MONTH)
        )
        // Aaj se pehle ki date nahi — start aaj ya aaj ke baad.
        dialog.datePicker.minDate = System.currentTimeMillis()
        dialog.show()
    }

    private fun refreshMonth() {
        val active = AlarmScheduler.isMonthLockActive(this)
        val completed = AlarmScheduler.isMonthLockCompleted(this)
        tvMonthStatus.text = AlarmScheduler.monthStatusText(this)
        tvMonthStatus.setTextColor(
            ContextCompat.getColor(
                this,
                if (active) android.R.color.holo_green_dark
                else if (completed) android.R.color.holo_orange_dark
                else android.R.color.white
            )
        )
        progressMonth.max = AlarmScheduler.MONTH_DAYS
        progressMonth.progress = if (active || completed) {
            if (completed) AlarmScheduler.MONTH_DAYS
            else AlarmScheduler.monthDayNumber(this)
        } else {
            0
        }
        btnMonthStart.isEnabled = !active && !completed
        btnMonthStart.text = when {
            active -> "30-DIN TARGET CHAL RAHA HAI (DAY ${AlarmScheduler.monthDayNumber(this)}/30)"
            completed -> "30 DIN POORE — LOCK KHATAM KARO"
            else -> "30-DIN TARGET SHURU KARO"
        }
        btnMonthClear.visibility = if (completed) View.VISIBLE else View.GONE
    }

    private fun refreshStatus() {
        val enabled = AlarmScheduler.isEnabled(this)
        tvStatus.text = if (enabled) "Status: Alarm ON hai" else "Status: Alarm BAND hai"
        tvStatus.setTextColor(
            ContextCompat.getColor(
                this,
                if (enabled) android.R.color.holo_green_dark else android.R.color.holo_red_dark
            )
        )
        tvAlarmTime.text = "Alarm time: ${AlarmScheduler.alarmTimeText(this)} (roz)"
        switchAlarm.text = "Roz ${AlarmScheduler.alarmTimeText(this)} ka alarm ON"
        tvNextAlarm.text = AlarmScheduler.nextAlarmText(this)
        tvLastDone.text = AlarmScheduler.lastDoneText(this)
        if (switchAlarm.isChecked != enabled) {
            switchAlarm.isChecked = enabled
        }
        refreshMonth()
    }

    private data class PermRow(val label: String, val ok: Boolean)

    private fun permissionRows(): List<PermRow> {
        val rows = mutableListOf<PermRow>()

        val notificationsOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        rows.add(PermRow("Notifications (alarm dikhane ke liye)", notificationsOk))

        val activityOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.ACTIVITY_RECOGNITION
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        rows.add(PermRow("Physical activity (steps ginne ke liye)", activityOk))

        val locationOk = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.ACCESS_COARSE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        rows.add(PermRow("Location (GPS doori dikhane ke liye)", locationOk))

        val exactOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val am = getSystemService(Context.ALARM_SERVICE) as AlarmManager
            try {
                am.canScheduleExactAlarms()
            } catch (_: Exception) {
                true
            }
        } else {
            true
        }
        rows.add(PermRow("Exact alarm (time par bajne ke liye)", exactOk))

        val fullScreenOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            try {
                nm.canUseFullScreenIntent()
            } catch (_: Exception) {
                true
            }
        } else {
            true
        }
        rows.add(PermRow("Full-screen notification (lock screen par khulne ke liye)", fullScreenOk))

        val batteryOk = try {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            pm.isIgnoringBatteryOptimizations(packageName)
        } catch (_: Exception) {
            false
        }
        rows.add(PermRow("Battery optimization band (neend me app na mare)", batteryOk))

        val overlayOk = try {
            Settings.canDrawOverlays(this)
        } catch (_: Exception) {
            false
        }
        rows.add(PermRow("Doosre apps ke upar dikhana", overlayOk))

        return rows
    }

    private fun refreshPerms() {
        val text = permissionRows().joinToString("\n") { row ->
            (if (row.ok) "OK  " else "NAHI  ") + row.label
        }
        tvPerms.text = text
    }

    private fun fixPermissionsStepwise() {
        // Step 1: runtime permissions maango.
        val missing = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            missing.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.ACTIVITY_RECOGNITION
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            missing.add(Manifest.permission.ACTIVITY_RECOGNITION)
        }
        if (ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.ACCESS_FINE_LOCATION
            ) != PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.ACCESS_COARSE_LOCATION
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            missing.add(Manifest.permission.ACCESS_FINE_LOCATION)
            missing.add(Manifest.permission.ACCESS_COARSE_LOCATION)
        }
        if (missing.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, missing.toTypedArray(), REQ_RUNTIME_PERMS)
            return
        }

        // Step 2: exact alarm ki setting kholo, agar band hai.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val am = getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val allowed = try {
                am.canScheduleExactAlarms()
            } catch (_: Exception) {
                true
            }
            if (!allowed) {
                try {
                    val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                        data = Uri.parse("package:$packageName")
                    }
                    startActivity(intent)
                    Toast.makeText(
                        this,
                        "Exact alarm ko Allow karo, phir wapas aao.",
                        Toast.LENGTH_LONG
                    ).show()
                    return
                } catch (_: Exception) {
                }
            }
        }

        // Step 3: full-screen notification ki setting kholo, agar band hai.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val allowed = try {
                nm.canUseFullScreenIntent()
            } catch (_: Exception) {
                true
            }
            if (!allowed) {
                try {
                    val intent = Intent(
                        Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT
                    ).apply {
                        data = Uri.parse("package:$packageName")
                    }
                    startActivity(intent)
                    Toast.makeText(
                        this,
                        "Full-screen notification ko Allow karo, phir wapas aao.",
                        Toast.LENGTH_LONG
                    ).show()
                    return
                } catch (_: Exception) {
                    openAppDetailsSettings()
                    return
                }
            }
        }

        Toast.makeText(
            this,
            "Permissions theek lag rahe hain. Battery aur Overlay wale button bhi dabao.",
            Toast.LENGTH_LONG
        ).show()
        refreshPerms()
    }

    private fun openBatterySettings() {
        try {
            val intent = Intent(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS
            ).apply {
                data = Uri.parse("package:$packageName")
            }
            startActivity(intent)
        } catch (_: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            } catch (_: Exception) {
                Toast.makeText(this, "Battery setting nahi khul payi.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun openOverlaySettings() {
        try {
            val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION).apply {
                data = Uri.parse("package:$packageName")
            }
            startActivity(intent)
            Toast.makeText(
                this,
                "Zidi Alarm ke liye 'Allow' karo, phir wapas aao.",
                Toast.LENGTH_LONG
            ).show()
        } catch (_: Exception) {
            Toast.makeText(this, "Overlay setting nahi khul payi.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun openAppDetailsSettings() {
        try {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:$packageName")
            }
            startActivity(intent)
        } catch (_: Exception) {
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refreshPerms()
        if (requestCode == REQ_RUNTIME_PERMS) {
            Toast.makeText(
                this,
                "Permissions button dobara dabao, agla step khulega.",
                Toast.LENGTH_LONG
            ).show()
        }
    }
}
