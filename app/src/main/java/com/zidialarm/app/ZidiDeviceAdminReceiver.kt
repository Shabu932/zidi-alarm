package com.zidialarm.app

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent
import android.widget.Toast

/**
 * v1.6 — Uninstall lock ka Device Admin receiver.
 *
 * Android ka rule: Device Admin ON ho to app uninstall nahi hoti — pehle
 * Settings > Security > Device admin apps se admin hatana padta hai.
 *
 * v1.5 me onDisabled() sirf ek Toast dikhata tha — alarm ka schedule admin
 * se juda hi nahi tha, isliye admin hatne par alarm band hone ka koi code
 * path tha hi nahi. v1.6 me phir bhi har safety lagayi hai, taaki neend me
 * admin hat bhi jaye to alarm zinda rahe:
 * 1) onDisabled() par roz wala alarm turant dobara schedule hota hai.
 * 2) Ek ongoing nag notification chhodi jati hai (AdminNag) jo tab tak
 *    rehti hai jab tak admin dobara ON na ho.
 * 3) App har baar khulne par nag karta hai (MainActivity.refreshGuard).
 *
 * IMAANDAAR LIMIT: admin hatana aur uninstall karna Android me hamesha user
 * ke haath me rehta hai — koi bhi normal app use 100% rok nahi sakti.
 * Ye fix alarm ko admin se poori tarah alag karta hai, uninstall ko nahi rokta.
 */
class ZidiDeviceAdminReceiver : DeviceAdminReceiver() {

    override fun onEnabled(context: Context, intent: Intent) {
        try {
            AdminNag.cancel(context)
        } catch (_: Exception) {
        }
        Toast.makeText(
            context,
            "Uninstall lock ON ho gaya — jab tak admin ON hai, app uninstall nahi hogi.",
            Toast.LENGTH_LONG
        ).show()
    }

    override fun onDisabled(context: Context, intent: Intent) {
        Toast.makeText(
            context,
            "Uninstall lock hat gaya — alarm phir bhi ON rahega, lock dobara ON karo.",
            Toast.LENGTH_LONG
        ).show()
        // v1.6 FIX: admin hatne se alarm ka schedule nahi marta — dobara pakka lagao.
        // (v1.5 me yahan kuch nahi hota tha; schedule waise bhi admin se juda nahi tha,
        // lekin ab ye re-arm explicit hai, taaki koi bhi raasta alarm ko na mare.)
        try {
            if (AlarmScheduler.isEnabled(context)) {
                AlarmScheduler.scheduleDaily(context)
            }
        } catch (_: Exception) {
        }
        // Persistent nag — lock dobara ON karne tak notification rehti hai.
        try {
            AdminNag.notifyAdminOff(context)
        } catch (_: Exception) {
        }
    }

    override fun onDisableRequested(context: Context, intent: Intent): CharSequence {
        return "Target poora kiye bina admin mat hatao — admin hatate hi uninstall lock khatam ho jayega. Alarm phir bhi bajega, lekin app uninstall ho sakti hai."
    }
}
