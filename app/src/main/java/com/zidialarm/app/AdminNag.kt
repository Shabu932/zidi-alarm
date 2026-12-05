package com.zidialarm.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat

/**
 * v1.6 — Device Admin hatne par nag.
 *
 * IMAANDAAR BAAT: admin hatana Android me user ke haath me hi hai — app use
 * rok nahi sakti. Jo app kar sakti hai wahi karta hai:
 * 1) Admin hat-te hi alarm ka schedule dobara pakka lagata hai (receiver se).
 * 2) Ek ongoing notification chhoda jata hai jo tab tak rehta hai jab tak
 *    admin dobara ON na ho — tap karte hi app khulti hai, lock dobara ON
 *    karne ka button saamne hota hai.
 * 3) App har baar khulne par bhi nag karta hai (MainActivity.refreshGuard).
 */
object AdminNag {

    const val CHANNEL_ID = "zidi_admin_nag"
    const val NOTIF_ID = 2003
    private const val REQ_OPEN_APP = 2003

    private fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        try {
            val channel = NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.nag_channel_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = context.getString(R.string.nag_channel_desc)
                setSound(null, null)
                enableVibration(false)
            }
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        } catch (_: Exception) {
        }
    }

    /** Admin OFF hai aur lock chal raha hai — persistent nag dikhao. */
    fun notifyAdminOff(context: Context) {
        try {
            createChannel(context)
            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pending = PendingIntent.getActivity(
                context,
                REQ_OPEN_APP,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle("Uninstall lock hat gaya!")
                .setContentText("Alarm abhi bhi ON hai — lock dobara ON karo, warna app uninstall ho sakti hai. Tap karo.")
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setOngoing(true)
                .setAutoCancel(false)
                .setContentIntent(pending)
                .build()
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(NOTIF_ID, notification)
        } catch (_: Exception) {
        }
    }

    /** Admin dobara ON ho gaya — nag hatao. */
    fun cancel(context: Context) {
        try {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel(NOTIF_ID)
        } catch (_: Exception) {
        }
    }
}
