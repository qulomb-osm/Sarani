package com.example.camera

import android.content.Context
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import com.example.data.local.TrackPointEntity
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Pure-Kotlin rear-camera optical-axis compass math, declination correction,
 * circular smoothing, and GPS-bearing fallback helpers.
 */
object CameraHeadingMath {

    private const val MIN_HORIZONTAL_PROJECTION = 0.25f

    fun normalizeDegrees(degrees: Float): Float {
        if (!degrees.isFinite()) return 0f
        val mod = degrees % 360f
        return if (mod < 0f) mod + 360f else mod
    }

    /**
     * Computes True/Magnetic compass azimuth [0, 360) for the device's REAR camera optical axis (-Z)
     * given a standard Android 3x3 world rotation matrix `R` (device -> East-North-Up).
     *
     * Because the rear camera always points along device (0, 0, -1):
     *   camEast  = -R[2]
     *   camNorth = -R[5]
     * This works identically in portrait, landscape, reverse-landscape, or angled dashboard mounts.
     * Returns null when the phone is pointed almost vertically down/up so azimuth is undefined.
     */
    fun rearCameraAzimuthFromRotationMatrix(r: FloatArray): Float? {
        if (r.size < 9) return null
        val camEast = -r[2]
        val camNorth = -r[5]
        val horizontalLen = hypot(camEast.toDouble(), camNorth.toDouble()).toFloat()
        if (horizontalLen < MIN_HORIZONTAL_PROJECTION) return null
        val rad = atan2(camEast.toDouble(), camNorth.toDouble())
        return normalizeDegrees(Math.toDegrees(rad).toFloat())
    }

    fun applyDeclination(magneticAzimuthDeg: Float, declinationDeg: Float): Float =
        normalizeDegrees(magneticAzimuthDeg + declinationDeg)

    /**
     * Exponential moving average on the unit circle so crossing 359° <-> 0° never wraps backward.
     */
    fun smoothAzimuthDegrees(
        currentDeg: Float?,
        sampleDeg: Float,
        alpha: Float = 0.25f
    ): Float {
        val normSample = normalizeDegrees(sampleDeg)
        if (currentDeg == null || !currentDeg.isFinite()) return normSample
        val clampedAlpha = alpha.coerceIn(0.05f, 1.0f)
        val curRad = Math.toRadians(currentDeg.toDouble())
        val smpRad = Math.toRadians(normSample.toDouble())
        val x = (1.0 - clampedAlpha) * cos(curRad) + clampedAlpha * cos(smpRad)
        val y = (1.0 - clampedAlpha) * sin(curRad) + clampedAlpha * sin(smpRad)
        if (hypot(x, y) < 1e-6) return normSample
        return normalizeDegrees(Math.toDegrees(atan2(y, x)).toFloat())
    }

    /**
     * Initial great-circle bearing [0, 360) from point 1 to point 2.
     * Returns null if both coordinates are virtually identical.
     */
    fun greatCircleBearingDegrees(
        lat1Deg: Double,
        lon1Deg: Double,
        lat2Deg: Double,
        lon2Deg: Double
    ): Float? {
        if (!lat1Deg.isFinite() || !lon1Deg.isFinite() || !lat2Deg.isFinite() || !lon2Deg.isFinite()) {
            return null
        }
        val dLat = lat2Deg - lat1Deg
        val dLon = lon2Deg - lon1Deg
        if (abs(dLat) < 1e-7 && abs(dLon) < 1e-7) return null

        val lat1 = Math.toRadians(lat1Deg)
        val lat2 = Math.toRadians(lat2Deg)
        val deltaLon = Math.toRadians(dLon)

        val y = sin(deltaLon) * cos(lat2)
        val x = cos(lat1) * sin(lat2) - sin(lat1) * cos(lat2) * cos(deltaLon)
        if (abs(x) < 1e-12 && abs(y) < 1e-12) return null
        return normalizeDegrees(Math.toDegrees(atan2(y, x)).toFloat())
    }

    /**
     * Resolves the best available True North camera facing heading [0, 360) for a captured point:
     * 1. Recorded compass cameraAzimuth (true rear-lens heading, supports sideways/handheld mounts).
     * 2. Non-zero GPS travel bearing.
     * 3. Geometric segment bearing toward next (or from previous) track point (handles legacy points).
     * 4. Finite 0° GPS bearing fallback if no neighbor exists.
     */
    fun resolvePointCameraHeading(
        point: TrackPointEntity,
        previousPoint: TrackPointEntity? = null,
        nextPoint: TrackPointEntity? = null
    ): Float? {
        point.cameraAzimuth?.takeIf { it.isFinite() }?.let { azimuth ->
            return normalizeDegrees(azimuth)
        }
        if (point.bearing.isFinite() && point.bearing > 0.01f) {
            return normalizeDegrees(point.bearing)
        }
        if (nextPoint != null) {
            greatCircleBearingDegrees(
                point.latitude,
                point.longitude,
                nextPoint.latitude,
                nextPoint.longitude
            )?.let { return it }
        }
        if (previousPoint != null) {
            greatCircleBearingDegrees(
                previousPoint.latitude,
                previousPoint.longitude,
                point.latitude,
                point.longitude
            )?.let { return it }
        }
        return if (point.bearing.isFinite()) normalizeDegrees(point.bearing) else null
    }

    fun formatCardinal(degrees: Float): String {
        val normalized = normalizeDegrees(degrees)
        val directions = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
        val index = ((normalized + 22.5f) / 45f).toInt() % 8
        return directions[index]
    }

    fun formatHeadingBadge(degrees: Float): String {
        val norm = normalizeDegrees(degrees)
        return "${norm.roundToInt() % 360}° ${formatCardinal(norm)}"
    }
}

/**
 * Low-power offline orientation monitor that continuously tracks the rear camera's True North
 * compass azimuth using `TYPE_ROTATION_VECTOR` (with `ACCELEROMETER` + `MAGNETIC_FIELD` fallback)
 * and offline `GeomagneticField` magnetic declination correction.
 * Immediately detaches sensors on `stop()` to conserve battery.
 */
class CameraCompassMonitor(context: Context) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val rotationVectorSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val accelerometerSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val magnetometerSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)

    private val rotationMatrix = FloatArray(9)
    private var lastAccelValues: FloatArray? = null
    private var lastMagValues: FloatArray? = null

    @Volatile
    private var isStarted: Boolean = false

    @Volatile
    private var smoothedMagneticAzimuth: Float? = null

    @Volatile
    private var lastReadingTimestampMs: Long = 0L

    @Volatile
    private var magneticDeclinationDeg: Float = 0f

    private var lastDeclinationUpdateMs: Long = 0L

    val hasCompassSensors: Boolean
        get() = rotationVectorSensor != null || (accelerometerSensor != null && magnetometerSensor != null)

    fun start() {
        if (isStarted || !hasCompassSensors) return
        isStarted = true
        smoothedMagneticAzimuth = null
        lastReadingTimestampMs = 0L
        lastAccelValues = null
        lastMagValues = null

        if (rotationVectorSensor != null) {
            sensorManager.registerListener(this, rotationVectorSensor, SensorManager.SENSOR_DELAY_UI)
        } else {
            accelerometerSensor?.let {
                sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
            }
            magnetometerSensor?.let {
                sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
            }
        }
    }

    fun stop() {
        if (!isStarted) return
        isStarted = false
        try {
            sensorManager.unregisterListener(this)
        } catch (_: Exception) {
        }
        smoothedMagneticAzimuth = null
        lastReadingTimestampMs = 0L
        lastAccelValues = null
        lastMagValues = null
    }

    /**
     * Updates offline magnetic declination from current GPS coordinates so headings align with True North.
     */
    fun updateGeoPosition(latitude: Double, longitude: Double, altitudeMeters: Double) {
        val now = System.currentTimeMillis()
        if (now - lastDeclinationUpdateMs < DECLINATION_REFRESH_MS) return
        if (!latitude.isFinite() || !longitude.isFinite()) return
        if (abs(latitude) < 1e-6 && abs(longitude) < 1e-6) return
        try {
            val field = GeomagneticField(
                latitude.toFloat(),
                longitude.toFloat(),
                altitudeMeters.toFloat(),
                now
            )
            magneticDeclinationDeg = field.declination
            lastDeclinationUpdateMs = now
        } catch (_: Exception) {
        }
    }

    /**
     * Returns the smoothed rear-camera True North azimuth [0, 360), or null if no fresh compass
     * reading is available (allowing automatic fallback to GPS travel bearing).
     */
    fun currentTrueAzimuthDegrees(nowMs: Long = System.currentTimeMillis()): Float? {
        if (!isStarted) return null
        val magnetic = smoothedMagneticAzimuth ?: return null
        if (nowMs - lastReadingTimestampMs > STALE_READING_MS) return null
        return CameraHeadingMath.applyDeclination(magnetic, magneticDeclinationDeg)
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_ROTATION_VECTOR -> {
                SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                recordRotationMatrix(rotationMatrix)
            }
            Sensor.TYPE_ACCELEROMETER -> {
                lastAccelValues = event.values.copyOf(3)
                tryComputeFromAccelMag()
            }
            Sensor.TYPE_MAGNETIC_FIELD -> {
                lastMagValues = event.values.copyOf(3)
                tryComputeFromAccelMag()
            }
        }
    }

    private fun tryComputeFromAccelMag() {
        val accel = lastAccelValues ?: return
        val mag = lastMagValues ?: return
        if (SensorManager.getRotationMatrix(rotationMatrix, null, accel, mag)) {
            recordRotationMatrix(rotationMatrix)
        }
    }

    private fun recordRotationMatrix(matrix: FloatArray) {
        val rawAzimuth = CameraHeadingMath.rearCameraAzimuthFromRotationMatrix(matrix) ?: return
        smoothedMagneticAzimuth = CameraHeadingMath.smoothAzimuthDegrees(
            currentDeg = smoothedMagneticAzimuth,
            sampleDeg = rawAzimuth,
            alpha = SMOOTHING_ALPHA
        )
        lastReadingTimestampMs = System.currentTimeMillis()
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    companion object {
        private const val SMOOTHING_ALPHA = 0.25f
        private const val STALE_READING_MS = 5_000L
        private const val DECLINATION_REFRESH_MS = 60_000L
    }
}
