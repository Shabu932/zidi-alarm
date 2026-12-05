package com.zidialarm.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val targetSteps = intent.getIntExtra(
            AlarmScheduler.EXTRA_TARGET_STEPS,
            AlarmScheduler.TARGET_STEPS
        )
        val isTest = intent.getBooleanExtra(AlarmScheduler.EXTRA_IS_TEST, false)

        // Test alarm baj gaya to uska entry khatam — do alarm na dikhein.
        if (isTest) {
            try {
                AlarmScheduler.cancelTest(context)
            } catch (_: Exception) {
            }
        }

        // Daily alarm: schedule tomorrow's alarm right now, so the daily
        // cycle continues even if the phone is restarted later today.
        // scheduleDaily() pehle purana cancel karta hai, isliye sirf EK hi rehta hai.
        if (!isTest && AlarmScheduler.isEnabled(context)) {
            try {
                AlarmScheduler.scheduleDaily(context)
            } catch (_: Exception) {
            }
        }

        // Start the ringing service first: sound + vibration + full-screen
        // notification keep going even if the activity cannot open at once.
        try {
            val serviceIntent = Intent(context, RingService::class.java).apply {
                putExtra(AlarmScheduler.EXTRA_TARGET_STEPS, targetSteps)
                putExtra(AlarmScheduler.EXTRA_IS_TEST, isTest)
            }
            ContextCompat.startForegroundService(context, serviceIntent)
        } catch (_: Exception) {
        }

        // Try to open the step-count screen directly. On newer Android this
        // background launch can be blocked; the service notification carries
        // a full-screen intent as backup, and tapping it opens the screen.
        try {
            val activityIntent = Intent(context, AlarmActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(AlarmScheduler.EXTRA_TARGET_STEPS, targetSteps)
                putExtra(AlarmScheduler.EXTRA_IS_TEST, isTest)
            }
            context.startActivity(activityIntent)
        } catch (_: Exception) {
        }
    }
}
