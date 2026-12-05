package com.zidialarm.app

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import org.json.JSONObject

/**
 * v1.5 — Clear Data se bachav (backup + restore).
 *
 * IMAANDAAR BAAT — Android kisi bhi normal app ko "Clear Data" dabane se
 * 100% rok nahi sakta. Clear Data dabate hi OS app ka saara internal data
 * (SharedPreferences, scheduled alarms) mita deta hai aur app ko rok deta
 * hai — us waqt app ka koi code chal hi nahi raha hota, to rokne wala koi
 * nahi hota. Isliye dusra rasta banaya hai:
 *
 * 1. Alarm ki setting (ON/OFF, time, aakhri baar kab poora hua, step
 *    progress) har badlav par ek backup file me bhi likhi jati hai.
 * 2. Backup file phone ki Documents/ZidiAlarm/ folder me rehti hai —
 *    Clear Data internal data mitata hai, Documents ki file nahi mitata.
 * 3. App agli baar khulte hi (ya phone restart par BootReceiver se) dekhti
 *    hai: agar internal setting gayab hai lekin backup file mili, to alarm
 *    ki setting wapas laga deti hai aur roz wala alarm dobara schedule kar
 *    deti hai. Matlab Clear Data dabane se alarm hamesha ke liye nahi marta
 *    — ek baar app kholo ya phone restart karo, alarm wapas aa jata hai.
 *
 * Limit jo abhi bhi rehti hai: Clear Data ke baad agar app kabhi kholi hi
 * na jaye aur phone restart bhi na ho, to alarm wapas nahi aayega — use OS
 * koi app rok nahi sakti.
 */
object AlarmStateBackup {

    private const val FILE_NAME = "zidi_alarm_backup.json"
    private const val RELATIVE_PATH = "Documents/ZidiAlarm"

    /** Backup file me ye sab likha jata hai (koi password/OTP/personal data nahi). */
    fun save(context: Context) {
        try {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
            val prefs = context.getSharedPreferences(
                AlarmScheduler.PREFS, Context.MODE_PRIVATE
            )
            val json = JSONObject().apply {
                put("enabled", prefs.getBoolean(AlarmScheduler.KEY_ENABLED, true))
                put("hour", prefs.getInt(AlarmScheduler.KEY_HOUR, AlarmScheduler.DEFAULT_HOUR))
                put("minute", prefs.getInt(AlarmScheduler.KEY_MINUTE, AlarmScheduler.DEFAULT_MINUTE))
                put("last_done_ms", prefs.getLong(AlarmScheduler.KEY_LAST_DONE, 0L))
                put("last_gps_m", prefs.getFloat(AlarmScheduler.KEY_LAST_GPS, -1f).toDouble())
                put("step_progress", prefs.getInt(AlarmScheduler.KEY_STEP_PROGRESS, 0))
                put("step_saved_ms", prefs.getLong(AlarmScheduler.KEY_STEP_SAVED_MS, 0L))
                put("step_target", prefs.getInt(AlarmScheduler.KEY_STEP_TARGET, AlarmScheduler.TARGET_STEPS))
                put("step_is_test", prefs.getBoolean(AlarmScheduler.KEY_STEP_IS_TEST, false))
                // v1.6: 30-din lock bhi backup me — Clear Data ke baad bhi lock zinda rahe.
                put("month_start_ms", prefs.getLong(AlarmScheduler.KEY_MONTH_START_MS, 0L))
                put("saved_at_ms", System.currentTimeMillis())
            }
            val resolver = context.contentResolver
            val collection = MediaStore.Files.getContentUri("external")
            // Purani backup file ho to pehle mittao — hamesha ek hi fresh file rahe.
            try {
                resolver.query(
                    collection,
                    arrayOf(MediaStore.Files.FileColumns._ID),
                    "${MediaStore.Files.FileColumns.DISPLAY_NAME}=? AND " +
                        "${MediaStore.Files.FileColumns.RELATIVE_PATH}=?",
                    arrayOf(FILE_NAME, "$RELATIVE_PATH/"),
                    null
                )?.use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(0)
                        try {
                            resolver.delete(
                                android.net.Uri.withAppendedPath(collection, id.toString()),
                                null, null
                            )
                        } catch (_: Exception) {
                        }
                    }
                }
            } catch (_: Exception) {
            }
            val values = ContentValues().apply {
                put(MediaStore.Files.FileColumns.DISPLAY_NAME, FILE_NAME)
                put(MediaStore.Files.FileColumns.MIME_TYPE, "application/json")
                put(MediaStore.Files.FileColumns.RELATIVE_PATH, RELATIVE_PATH)
                put(MediaStore.Files.FileColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(collection, values) ?: return
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    out.write(json.toString().toByteArray(Charsets.UTF_8))
                    out.flush()
                }
                val done = ContentValues().apply {
                    put(MediaStore.Files.FileColumns.IS_PENDING, 0)
                }
                resolver.update(uri, done, null, null)
            } catch (_: Exception) {
                try {
                    resolver.delete(uri, null, null)
                } catch (_: Exception) {
                }
            }
        } catch (_: Exception) {
            // Backup fail ho to alarm par koi asar nahi — best-effort hi hai.
        }
    }

    /**
     * Internal setting gayab hai (Clear Data / fresh install) lekin backup
     * file mili to setting wapas lao. True = restore hua, false = kuch nahi mila.
     */
    fun restoreIfCleared(context: Context): Boolean {
        try {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
            val prefs = context.getSharedPreferences(
                AlarmScheduler.PREFS, Context.MODE_PRIVATE
            )
            // Marker maujood hai matlab internal setting zinda hai — restore nahi chahiye.
            if (prefs.getBoolean(AlarmScheduler.KEY_STATE_MARKER, false)) return false
            val json = readBackup(context) ?: return false
            prefs.edit()
                .putBoolean(
                    AlarmScheduler.KEY_ENABLED,
                    json.optBoolean("enabled", true)
                )
                .putInt(
                    AlarmScheduler.KEY_HOUR,
                    json.optInt("hour", AlarmScheduler.DEFAULT_HOUR)
                )
                .putInt(
                    AlarmScheduler.KEY_MINUTE,
                    json.optInt("minute", AlarmScheduler.DEFAULT_MINUTE)
                )
                .putLong(AlarmScheduler.KEY_LAST_DONE, json.optLong("last_done_ms", 0L))
                .putFloat(
                    AlarmScheduler.KEY_LAST_GPS,
                    json.optDouble("last_gps_m", -1.0).toFloat()
                )
                .putInt(AlarmScheduler.KEY_STEP_PROGRESS, json.optInt("step_progress", 0))
                .putLong(AlarmScheduler.KEY_STEP_SAVED_MS, json.optLong("step_saved_ms", 0L))
                .putInt(
                    AlarmScheduler.KEY_STEP_TARGET,
                    json.optInt("step_target", AlarmScheduler.TARGET_STEPS)
                )
                .putBoolean(AlarmScheduler.KEY_STEP_IS_TEST, json.optBoolean("step_is_test", false))
                .putLong(AlarmScheduler.KEY_MONTH_START_MS, json.optLong("month_start_ms", 0L))
                .putBoolean(AlarmScheduler.KEY_STATE_MARKER, true)
                .apply()
            // Restore ke baad roz wala alarm dobara lagao, agar ON tha.
            try {
                if (AlarmScheduler.isEnabled(context)) {
                    AlarmScheduler.scheduleDaily(context)
                }
            } catch (_: Exception) {
            }
            return true
        } catch (_: Exception) {
            return false
        }
    }

    private fun readBackup(context: Context): JSONObject? {
        return try {
            val resolver = context.contentResolver
            val collection = MediaStore.Files.getContentUri("external")
            var foundUri: android.net.Uri? = null
            resolver.query(
                collection,
                arrayOf(MediaStore.Files.FileColumns._ID),
                "${MediaStore.Files.FileColumns.DISPLAY_NAME}=? AND " +
                    "${MediaStore.Files.FileColumns.RELATIVE_PATH}=?",
                arrayOf(FILE_NAME, "$RELATIVE_PATH/"),
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val id = cursor.getLong(0)
                    foundUri = android.net.Uri.withAppendedPath(collection, id.toString())
                }
            }
            val uri = foundUri ?: return null
            resolver.openInputStream(uri)?.use { input ->
                val text = input.bufferedReader(Charsets.UTF_8).readText()
                JSONObject(text)
            }
        } catch (_: Exception) {
            null
        }
    }
}
