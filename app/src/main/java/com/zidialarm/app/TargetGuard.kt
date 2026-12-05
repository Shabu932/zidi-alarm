package com.zidialarm.app

import android.content.Context
import java.util.Calendar

/**
 * v1.5 — Aaj ka target poora hua ya nahi, ye batata hai.
 * AlarmScheduler.recordDone() aaj ki date par last_done_ms likhta hai;
 * wahi yahan check hota hai.
 */
object TargetGuard {

    fun isTargetDoneToday(context: Context): Boolean {
        return try {
            val prefs = context.getSharedPreferences(
                AlarmScheduler.PREFS, Context.MODE_PRIVATE
            )
            val doneMs = prefs.getLong(AlarmScheduler.KEY_LAST_DONE, 0L)
            if (doneMs == 0L) return false
            val doneCal = Calendar.getInstance().apply { timeInMillis = doneMs }
            val nowCal = Calendar.getInstance()
            doneCal.get(Calendar.YEAR) == nowCal.get(Calendar.YEAR) &&
                doneCal.get(Calendar.DAY_OF_YEAR) == nowCal.get(Calendar.DAY_OF_YEAR)
        } catch (_: Exception) {
            false
        }
    }
}
