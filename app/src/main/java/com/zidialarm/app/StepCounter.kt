package com.zidialarm.app

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.sqrt

/**
 * Live step counting, best sensor first:
 * 1) TYPE_STEP_COUNTER (hardware, most reliable, Samsung phones have it)
 * 2) TYPE_STEP_DETECTOR (one event per step)
 * 3) Accelerometer peak detection (approximate fallback only)
 *
 * Every counted step is reported immediately through [onStepsChanged],
 * so the alarm screen shows the LIVE count the user asked for.
 */
class StepCounter(
    context: Context,
    private val onStepsChanged: (Int) -> Unit,
    private val onSensorInfo: (String) -> Unit
) : SensorEventListener {

    private val sensorManager =
        context.getSystemService(Context.SENSOR_SERVICE) as SensorManager

    private var mode: String = "none"
    private var baseline: Float? = null
    private var steps: Int = 0

    // Accelerometer fallback state.
    private var lastMagnitude: Float = 0f
    private var lastStepTimeMs: Long = 0L
    private var armed: Boolean = true

    fun start() {
        steps = 0
        baseline = null
        lastMagnitude = 0f
        lastStepTimeMs = 0L
        armed = true

        val counter = sensorManager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
        if (counter != null) {
            mode = "counter"
            sensorManager.registerListener(
                this,
                counter,
                SensorManager.SENSOR_DELAY_FASTEST
            )
            onSensorInfo("Sensor: Step Counter (live)")
            return
        }

        val detector = sensorManager.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)
        if (detector != null) {
            mode = "detector"
            sensorManager.registerListener(
                this,
                detector,
                SensorManager.SENSOR_DELAY_FASTEST
            )
            onSensorInfo("Sensor: Step Detector (live)")
            return
        }

        val accel = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (accel != null) {
            mode = "accel"
            sensorManager.registerListener(
                this,
                accel,
                SensorManager.SENSOR_DELAY_GAME
            )
            onSensorInfo("Sensor: Accelerometer (andaaza, step sensor nahi mila)")
            return
        }

        mode = "none"
        onSensorInfo("Sensor: KOI STEP SENSOR NAHI MILA. Phone hilane se bhi nahi ginega.")
    }

    fun stop() {
        try {
            sensorManager.unregisterListener(this)
        } catch (_: Exception) {
        }
    }

    fun currentSteps(): Int = steps

    override fun onSensorChanged(event: SensorEvent) {
        when (mode) {
            "counter" -> {
                val value = event.values[0]
                val base = baseline
                if (base == null) {
                    baseline = value
                    steps = 0
                    onStepsChanged(0)
                } else {
                    val counted = (value - base).toInt().coerceAtLeast(0)
                    if (counted != steps) {
                        steps = counted
                        onStepsChanged(steps)
                    }
                }
            }
            "detector" -> {
                // TYPE_STEP_DETECTOR fires one event per step (values[0] == 1.0).
                steps += 1
                onStepsChanged(steps)
            }
            "accel" -> {
                val x = event.values[0]
                val y = event.values[1]
                val z = event.values[2]
                val magnitude = sqrt(x * x + y * y + z * z)
                val now = System.currentTimeMillis()
                // Hysteresis + minimum gap: a real step is a rise past the
                // threshold after a dip. Plain shaking still fools this
                // fallback sometimes; it only runs when no step sensor exists.
                if (armed && magnitude > 12.5f && lastMagnitude <= 12.5f &&
                    now - lastStepTimeMs > 280L
                ) {
                    steps += 1
                    lastStepTimeMs = now
                    armed = false
                    onStepsChanged(steps)
                }
                if (magnitude < 10.5f) {
                    armed = true
                }
                lastMagnitude = magnitude
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        // No-op: accuracy changes do not affect counting.
    }
}
