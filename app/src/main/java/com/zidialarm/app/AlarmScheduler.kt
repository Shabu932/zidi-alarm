package com.zidialarm.app

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

object AlarmScheduler {
    const val PREFS = "zidi_alarm"
    const val KEY_ENABLED = "enabled"
    const val KEY_LAST_DONE = "last_done_ms"
    const val KEY_LAST_GPS = "last_gps_m"
    const val KEY_HOUR = "alarm_hour"
    const val KEY_MINUTE = "alarm_minute"
    const val KEY_STEP_PROGRESS = "step_progress"
    const val KEY_STEP_SAVED_MS = "step_saved_ms"
    const val KEY_STEP_TARGET = "step_target"
    const val KEY_STEP_IS_TEST = "step_is_test"
    // v1.5: marker — internal setting zinda hai ya Clear Data se gayab hui.
    // Marker gayab + backup file mili = restore karo (AlarmStateBackup).
    const val KEY_STATE_MARKER = "state_marker_v1"
    // v1.6: 30-din target lock — start date ka din-start ms (0 = lock nahi hai).
    const val KEY_MONTH_START_MS = "month_start_ms"
    const val MONTH_DAYS = 30
    const val DAY_MS = 24L * 60L * 60L * 1000L
    // v1.6: default alarm time 5:50 (pehle 5:00 tha) — subah 6 baje walk se pehle.
    const val DEFAULT_HOUR = 5
    const val DEFAULT_MINUTE = 50
    const val TARGET_STEPS = 100
    const val TEST_STEPS = 10
    const val REQ_DAILY = 1001
    const val REQ_TEST = 1002
    const val EXTRA_TARGET_STEPS = "target_steps"
    const val EXTRA_IS_TEST = "is_test"

    fun isEnabled(context: Context): Boolean {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_ENABLED, true)
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        // v1.6: lock chal raha ho to alarm BAND hi nahi ho sakta — switch
        // dabane se kuch nahi hoga. Lock tabhi khulta hai jab aaj ka 100 steps
        // target poora ho ya 30-din lock khatam ho jaye.
        if (!enabled && isAlarmLocked(context)) return
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_ENABLED, enabled)
            .putBoolean(KEY_STATE_MARKER, true).apply()
        // v1.5: har badlav backup file me bhi likho (Clear Data se bachav).
        try {
            AlarmStateBackup.save(context)
        } catch (_: Exception) {
        }
        if (enabled) scheduleDaily(context) else cancelDaily(context)
    }

    fun getAlarmHour(context: Context): Int {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt(KEY_HOUR, DEFAULT_HOUR)
    }

    fun getAlarmMinute(context: Context): Int {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt(KEY_MINUTE, DEFAULT_MINUTE)
    }

    fun alarmTimeText(context: Context): String {
        val fmt = SimpleDateFormat("h:mm a", Locale("en", "IN"))
        val cal = Calendar.getInstance()
        cal.set(Calendar.HOUR_OF_DAY, getAlarmHour(context))
        cal.set(Calendar.MINUTE, getAlarmMinute(context))
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return fmt.format(cal.time)
    }

    /**
     * Apne according time set karo. Purana wala alarm PEHLE cancel hota hai,
     * phir naya ek hi alarm lagta hai — isliye do alarm kabhi nahi dikhenge.
     */
    fun setAlarmTime(context: Context, hour: Int, minute: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putInt(KEY_HOUR, hour).putInt(KEY_MINUTE, minute)
            .putBoolean(KEY_STATE_MARKER, true).apply()
        // v1.5: har badlav backup file me bhi likho (Clear Data se bachav).
        try {
            AlarmStateBackup.save(context)
        } catch (_: Exception) {
        }
        if (isEnabled(context)) {
            scheduleDaily(context)
        } else {
            cancelDaily(context)
        }
    }

    fun nextDailyTimeMillis(nowMs: Long = System.currentTimeMillis()): Long {
        // Note: yeh overload purane callers ke liye hai; asli time prefs se aata hai.
        // Context wala version neeche hai — bina context ke default 5:00 use hota hai.
        val cal = Calendar.getInstance()
        cal.timeInMillis = nowMs
        cal.set(Calendar.HOUR_OF_DAY, DEFAULT_HOUR)
        cal.set(Calendar.MINUTE, DEFAULT_MINUTE)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        if (cal.timeInMillis <= nowMs) {
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        return cal.timeInMillis
    }

    fun nextDailyTimeMillis(context: Context, nowMs: Long = System.currentTimeMillis()): Long {
        val cal = Calendar.getInstance()
        cal.timeInMillis = nowMs
        cal.set(Calendar.HOUR_OF_DAY, getAlarmHour(context))
        cal.set(Calendar.MINUTE, getAlarmMinute(context))
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        if (cal.timeInMillis <= nowMs) {
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        return cal.timeInMillis
    }

    private fun alarmPendingIntent(
        context: Context,
        requestCode: Int,
        targetSteps: Int,
        isTest: Boolean
    ): PendingIntent {
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = "com.zidialarm.app.ALARM_$requestCode"
            putExtra(EXTRA_TARGET_STEPS, targetSteps)
            putExtra(EXTRA_IS_TEST, isTest)
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun showPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
        return PendingIntent.getActivity(
            context,
            1000,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /**
     * Daily alarm via setAlarmClock: most reliable way to wake the phone, shows the alarm icon.
     * EK HI alarm: schedule karne se pehle purana daily PendingIntent cancel karte hain,
     * taaki time badalne par ya app dobara khulne par doosra alarm na ban jaye.
     */
    fun scheduleDaily(context: Context) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        // Pehle purana cancel — yahi do-alarm bug ki jad thi.
        try {
            alarmManager.cancel(alarmPendingIntent(context, REQ_DAILY, TARGET_STEPS, false))
        } catch (_: Exception) {
        }
        val triggerAt = nextDailyTimeMillis(context)
        val operation = alarmPendingIntent(context, REQ_DAILY, TARGET_STEPS, false)
        try {
            val info = AlarmManager.AlarmClockInfo(triggerAt, showPendingIntent(context))
            alarmManager.setAlarmClock(info, operation)
        } catch (e: SecurityException) {
            // Fallback if exact alarms are blocked: inexact but still fires.
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                triggerAt,
                operation
            )
        }
    }

    fun cancelDaily(context: Context) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        try {
            alarmManager.cancel(alarmPendingIntent(context, REQ_DAILY, TARGET_STEPS, false))
        } catch (_: Exception) {
        }
    }

    fun cancelTest(context: Context) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        try {
            alarmManager.cancel(alarmPendingIntent(context, REQ_TEST, TEST_STEPS, true))
        } catch (_: Exception) {
        }
    }

    /** Test alarm: rings 10 seconds from now, needs only 10 steps. Pehle wala test cancel. */
    fun scheduleTest(context: Context) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        cancelTest(context)
        val triggerAt = System.currentTimeMillis() + 10_000L
        val operation = alarmPendingIntent(context, REQ_TEST, TEST_STEPS, true)
        try {
            val info = AlarmManager.AlarmClockInfo(triggerAt, showPendingIntent(context))
            alarmManager.setAlarmClock(info, operation)
        } catch (e: SecurityException) {
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                triggerAt,
                operation
            )
        }
    }

    fun recordDone(context: Context, gpsMeters: Float = -1f) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_LAST_DONE, System.currentTimeMillis())
            .putFloat(KEY_LAST_GPS, gpsMeters)
            .putBoolean(KEY_STATE_MARKER, true)
            .apply()
        // v1.5: target poora hua — backup bhi update karo.
        try {
            AlarmStateBackup.save(context)
        } catch (_: Exception) {
        }
        clearStepProgress(context)
    }

    /** Power button / screen-off se screen dobara bane to steps zero se na shuru hon. */
    fun saveStepProgress(context: Context, steps: Int, targetSteps: Int, isTest: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_STEP_PROGRESS, steps)
            .putLong(KEY_STEP_SAVED_MS, System.currentTimeMillis())
            .putInt(KEY_STEP_TARGET, targetSteps)
            .putBoolean(KEY_STEP_IS_TEST, isTest)
            .apply()
    }

    /** 15 minute ke andar ka progress hi wapas lo — purana alarm ka count nahi. */
    fun loadStepProgress(context: Context, targetSteps: Int, isTest: Boolean): Int {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val savedMs = prefs.getLong(KEY_STEP_SAVED_MS, 0L)
        if (savedMs == 0L) return 0
        if (System.currentTimeMillis() - savedMs > 15 * 60 * 1000L) return 0
        if (prefs.getInt(KEY_STEP_TARGET, -1) != targetSteps) return 0
        if (prefs.getBoolean(KEY_STEP_IS_TEST, false) != isTest) return 0
        return prefs.getInt(KEY_STEP_PROGRESS, 0).coerceIn(0, targetSteps)
    }

    fun clearStepProgress(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_STEP_PROGRESS, 0)
            .putLong(KEY_STEP_SAVED_MS, 0L)
            .putBoolean(KEY_STATE_MARKER, true)
            .apply()
        // v1.5: progress zero hua — backup bhi update karo.
        try {
            AlarmStateBackup.save(context)
        } catch (_: Exception) {
        }
    }

    fun lastDoneText(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val ms = prefs.getLong(KEY_LAST_DONE, 0L)
        if (ms == 0L) return "Pichli baar poora hua: kabhi nahi"
        val fmt = SimpleDateFormat("d MMM yyyy, h:mm a", Locale("en", "IN"))
        val base = "Pichli baar poora hua: " + fmt.format(Date(ms))
        val gps = prefs.getFloat(KEY_LAST_GPS, -1f)
        return if (gps >= 0f) "$base • GPS doori: ${gps.toInt()} m" else base
    }

    fun nextAlarmText(context: Context): String {
        if (!isEnabled(context)) return "Agla alarm: BAND hai (switch ON karo)"
        val fmt = SimpleDateFormat("EEEE, d MMM yyyy, h:mm a", Locale("en", "IN"))
        return "Agla alarm: " + fmt.format(Date(nextDailyTimeMillis(context)))
    }

    // ---------- v1.6: 30-din target lock + alarm lock ----------

    private fun startOfDayMs(ms: Long): Long {
        val cal = Calendar.getInstance()
        cal.timeInMillis = ms
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    fun getMonthStartMs(context: Context): Long {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getLong(KEY_MONTH_START_MS, 0L)
    }

    /** 30-din target shuru karo (start date = chuni hui date, default aaj). */
    fun startMonthLock(context: Context, startDayMs: Long) {
        val start = startOfDayMs(startDayMs)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putLong(KEY_MONTH_START_MS, start)
            .putBoolean(KEY_STATE_MARKER, true).apply()
        try {
            AlarmStateBackup.save(context)
        } catch (_: Exception) {
        }
        // Lock ke saath alarm pakka ON — band hone ka rasta hi nahi.
        if (!isEnabled(context)) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_ENABLED, true).apply()
        }
        scheduleDaily(context)
    }

    /** 30-din lock poora hone ke baad hi hataya ja sakta hai. */
    fun clearMonthLock(context: Context) {
        if (!isMonthLockCompleted(context)) return
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putLong(KEY_MONTH_START_MS, 0L)
            .putBoolean(KEY_STATE_MARKER, true).apply()
        try {
            AlarmStateBackup.save(context)
        } catch (_: Exception) {
        }
    }

    /** Aaj lock ke andar ka kaun sa din hai (1..30), 0 = lock nahi hai. */
    fun monthDayNumber(context: Context): Int {
        val start = getMonthStartMs(context)
        if (start == 0L) return 0
        val today = startOfDayMs(System.currentTimeMillis())
        val days = ((today - start) / DAY_MS).toInt() + 1
        return days.coerceIn(1, MONTH_DAYS)
    }

    fun isMonthLockActive(context: Context): Boolean {
        val start = getMonthStartMs(context)
        if (start == 0L) return false
        val today = startOfDayMs(System.currentTimeMillis())
        return today <= start + (MONTH_DAYS - 1) * DAY_MS
    }

    /** 30 din poore ho gaye (aaj end date ke baad hai). */
    fun isMonthLockCompleted(context: Context): Boolean {
        val start = getMonthStartMs(context)
        if (start == 0L) return false
        val today = startOfDayMs(System.currentTimeMillis())
        return today > start + (MONTH_DAYS - 1) * DAY_MS
    }

    fun monthStatusText(context: Context): String {
        val start = getMonthStartMs(context)
        if (start == 0L) return "30-din target: abhi shuru nahi hua"
        val fmt = SimpleDateFormat("d MMM yyyy", Locale("en", "IN"))
        val endMs = start + (MONTH_DAYS - 1) * DAY_MS
        return if (isMonthLockCompleted(context)) {
            "30 din POORE ho gaye! (${fmt.format(Date(start))} – ${fmt.format(Date(endMs))})"
        } else {
            "30-din target: Day ${monthDayNumber(context)}/30 • khatam: ${fmt.format(Date(endMs))}"
        }
    }

    /**
     * Alarm kab band nahi ho sakta:
     * - 30-din lock chal raha ho, ya
     * - aaj ka 100 steps target abhi baaki ho.
     * Target poora hote hi switch us din ke liye khul jata hai.
     */
    fun isAlarmLocked(context: Context): Boolean {
        if (isMonthLockActive(context)) return true
        return try {
            !TargetGuard.isTargetDoneToday(context)
        } catch (_: Exception) {
            true
        }
    }

    fun alarmLockReason(context: Context): String {
        return if (isMonthLockActive(context)) {
            "30-din target chal raha hai (Day ${monthDayNumber(context)}/30) — alarm band nahi ho sakta."
        } else {
            "Aaj ka 100 steps target abhi baaki hai — pehle target poora karo, phir alarm band hoga."
        }
    }
}
