package com.zidialarm.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // v1.5: Clear Data hua tha to backup se setting wapas lao, phir alarm lagao.
        try {
            AlarmStateBackup.restoreIfCleared(context)
        } catch (_: Exception) {
        }
        // Phone restart ke baad roz wala alarm dobara lagao.
        try {
            if (AlarmScheduler.isEnabled(context)) {
                AlarmScheduler.scheduleDaily(context)
            }
        } catch (_: Exception) {
        }
    }
}
