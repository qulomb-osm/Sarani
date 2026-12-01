package com.example.camera

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlinx.coroutines.delay
import kotlin.math.sqrt

/**
 * Pure-JVM bump & rotational shake threshold evaluator used by MotionStabilityMonitor.
 */
object JoltStabilityEvaluator {
    // Thresholds tuned for vehicle dashboard / bicycle mounts:
    // > 1.35 rad/s (~77 deg/s) angular pitch/yaw/roll causes noticeable rotational smear.
    const val GYRO_JOLT_THRESHOLD_RAD_S = 1.35f

    // > 4.5 m/s^2 linear shock indicates potholes, speed bumps, or abrupt jarring.
    const val LINEAR_SHOCK_THRESHOLD_MPS2 = 4.5f

    // Short post-spike settle window so mount bounce damps before shutter fires
    const val SETTLE_COOLDOWN_MS = 110L

    fun magnitude3D(x: Float, y: Float, z: Float): Float =
        sqrt((x * x + y * y + z * z).toDouble()).toFloat()

    fun isJoltActive(
        angularSpeedRadS: Float,
        linearShockMps2: Float,
        nowMs: Long,
        lastSpikeTimestampMs: Long
    ): Boolean {
        val aboveThreshold = angularSpeedRadS >= GYRO_JOLT_THRESHOLD_RAD_S ||
            linearShockMps2 >= LINEAR_SHOCK_THRESHOLD_MPS2
        if (aboveThreshold) return true
        if (lastSpikeTimestampMs <= 0L) return false
        return (nowMs - lastSpikeTimestampMs) < SETTLE_COOLDOWN_MS
    }
}

/**
 * Offline gyroscope + linear acceleration monitor that briefly defers roadside capture
 * past sharp road bumps/potholes (up to maxWaitMs) so frames are not ruined by peak shock.
 * Detaches sensors immediately on stop() for zero idle battery drain.
 */
class MotionStabilityMonitor(context: Context) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val gyroSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private val linearAccelSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)

    @Volatile
    private var isStarted: Boolean = false

    @Volatile
    private var latestGyroRadS: Float = 0f

    @Volatile
    private var latestLinearShockMps2: Float = 0f

    @Volatile
    private var lastSpikeTimeMs: Long = 0L

    val hasMotionSensors: Boolean
        get() = gyroSensor != null || linearAccelSensor != null

    fun start() {
        if (isStarted) return
        if (!hasMotionSensors) return
        isStarted = true
        latestGyroRadS = 0f
        latestLinearShockMps2 = 0f
        lastSpikeTimeMs = 0L

        gyroSensor?.let { sensor ->
            sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)
        }
        linearAccelSensor?.let { sensor ->
            sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)
        }
    }

    fun stop() {
        if (!isStarted) return
        isStarted = false
        try {
            sensorManager.unregisterListener(this)
        } catch (_: Exception) {
        }
        latestGyroRadS = 0f
        latestLinearShockMps2 = 0f
        lastSpikeTimeMs = 0L
    }

    fun isCurrentlyJolting(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (!isStarted || !hasMotionSensors) return false
        return JoltStabilityEvaluator.isJoltActive(
            angularSpeedRadS = latestGyroRadS,
            linearShockMps2 = latestLinearShockMps2,
            nowMs = nowMs,
            lastSpikeTimestampMs = lastSpikeTimeMs
        )
    }

    /**
     * Waits for any active road bump/vibration jolt to settle, capped strictly at [maxWaitMs]
     * so continuous roadside coverage never stalls on rough cobblestone roads.
     *
     * @return true if capture fired during a steady window, false if maxWaitMs elapsed first.
     */
    suspend fun awaitStableWindow(
        maxWaitMs: Long = DEFAULT_MAX_WAIT_MS,
        pollIntervalMs: Long = 35L,
        onHoldStateChanged: (Boolean) -> Unit = {}
    ): Boolean {
        if (!isStarted || !hasMotionSensors) return true
        if (!isCurrentlyJolting()) return true

        onHoldStateChanged(true)
        val deadline = System.currentTimeMillis() + maxWaitMs
        try {
            while (System.currentTimeMillis() < deadline) {
                delay(pollIntervalMs)
                if (!isCurrentlyJolting()) {
                    return true
                }
            }
            return false
        } finally {
            onHoldStateChanged(false)
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        val values = event.values
        if (values.size < 3) return
        val mag = JoltStabilityEvaluator.magnitude3D(values[0], values[1], values[2])
        val now = System.currentTimeMillis()

        when (event.sensor.type) {
            Sensor.TYPE_GYROSCOPE -> {
                latestGyroRadS = mag
                if (mag >= JoltStabilityEvaluator.GYRO_JOLT_THRESHOLD_RAD_S) {
                    lastSpikeTimeMs = now
                }
            }
            Sensor.TYPE_LINEAR_ACCELERATION -> {
                latestLinearShockMps2 = mag
                if (mag >= JoltStabilityEvaluator.LINEAR_SHOCK_THRESHOLD_MPS2) {
                    lastSpikeTimeMs = now
                }
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    companion object {
        const val DEFAULT_MAX_WAIT_MS = 400L
    }
}
