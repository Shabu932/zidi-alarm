package com.zidialarm.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import androidx.core.content.ContextCompat

/**
 * Live GPS distance tracker for the alarm screen.
 *
 * Honest limits (do not pretend otherwise):
 * - GPS indoors is weak: 10-50 m error is normal inside a house, and a fix
 *   may take a while or never arrive. GPS distance is therefore SHOWN live
 *   and recorded, but it never gates the alarm: the step count still comes
 *   from the hardware step sensor, which is the only reliable step source.
 *   Shaking the phone is not an easy cheat for the hardware step counter,
 *   and the GPS distance on screen shows whether the phone really moved.
 * - Location is used only while the alarm screen is open (foreground).
 *   Nothing is sent anywhere; distance stays on the phone.
 */
class GpsTracker(
    context: Context,
    private val onUpdate: (distanceMeters: Float, status: String) -> Unit
) {

    private val appContext: Context = context.applicationContext
    private val locationManager: LocationManager? =
        appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager

    private var lastLocation: Location? = null
    private var totalDistance: Float = 0f
    private var started: Boolean = false
    private var hasFix: Boolean = false

    val totalDistanceMeters: Float
        get() = totalDistance

    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            handleLocation(location)
        }

        override fun onProviderEnabled(provider: String) {
            pushStatus()
        }

        override fun onProviderDisabled(provider: String) {
            pushStatus()
        }

        @Suppress("DEPRECATION")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {
            // Deprecated callback, kept for older Android versions.
        }
    }

    @SuppressLint("MissingPermission")
    fun start() {
        if (started) return
        started = true
        totalDistance = 0f
        lastLocation = null
        hasFix = false

        if (locationManager == null) {
            onUpdate(0f, "GPS nahi mila is phone me")
            return
        }
        val fineGranted = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarseGranted = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!fineGranted && !coarseGranted) {
            onUpdate(0f, "GPS ke liye Location permission do (main screen se)")
            return
        }

        val gpsOn = try {
            locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)
        } catch (_: Exception) {
            false
        }
        val networkOn = try {
            locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
        } catch (_: Exception) {
            false
        }
        if (!gpsOn && !networkOn) {
            onUpdate(0f, "Location band hai, phone ki Location ON karo")
            return
        }

        // Fresh last-known fix as baseline only (no distance counted from it).
        try {
            val lm = locationManager ?: return
            val fresh = listOfNotNull(
                runCatching { lm.getLastKnownLocation(LocationManager.GPS_PROVIDER) }.getOrNull(),
                runCatching { lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER) }.getOrNull()
            ).filter { System.currentTimeMillis() - it.time < 60_000L }
                .minByOrNull { it.accuracy }
            if (fresh != null) {
                lastLocation = fresh
            }
        } catch (_: Exception) {
        }

        try {
            if (gpsOn) {
                locationManager.requestLocationUpdates(
                    LocationManager.GPS_PROVIDER,
                    1000L,
                    1f,
                    listener
                )
            }
        } catch (_: Exception) {
        }
        try {
            if (networkOn) {
                locationManager.requestLocationUpdates(
                    LocationManager.NETWORK_PROVIDER,
                    2000L,
                    5f,
                    listener
                )
            }
        } catch (_: Exception) {
        }
        pushStatus()
    }

    fun stop() {
        if (!started) return
        started = false
        try {
            locationManager?.removeUpdates(listener)
        } catch (_: Exception) {
        }
    }

    private fun handleLocation(location: Location) {
        // Weak fixes: report status, never count their distance.
        if (location.hasAccuracy() && location.accuracy > 35f) {
            onUpdate(
                totalDistance,
                "GPS kamzor hai (±${location.accuracy.toInt()} m)"
            )
            return
        }
        val prev = lastLocation
        lastLocation = location
        hasFix = true
        if (prev != null) {
            val delta = location.distanceTo(prev)
            // Ignore tiny drift (<2 m) and impossible teleports (>100 m).
            if (delta in 2f..100f) {
                totalDistance += delta
            }
        }
        pushStatus(location)
    }

    private fun pushStatus(location: Location? = null) {
        val acc = location?.takeIf { it.hasAccuracy() }?.accuracy?.toInt()
        val status = when {
            !hasFix -> "GPS dhoondh raha hai..."
            acc != null -> "GPS mil gaya • ±$acc m"
            else -> "GPS mil gaya"
        }
        onUpdate(totalDistance, status)
    }
}
