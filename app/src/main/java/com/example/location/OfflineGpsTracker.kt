package com.example.location

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper

data class GpsUpdate(
    val location: Location,
    val speedMps: Float,
    val bearingDegrees: Float,
    val accuracyMeters: Float,
    val distanceSinceLastCapture: Float,
    val isStationary: Boolean,
    val shouldTriggerCapture: Boolean
)

class OfflineGpsTracker(
    private val context: Context,
    private val stationarySpeedThresholdMps: Float = 0.5f
) {
    private val locationManager: LocationManager =
        context.getSystemService(Context.LOCATION_SERVICE) as LocationManager

    private var listener: LocationListener? = null
    private var lastCapturedLocation: Location? = null
    private var previousLocation: Location? = null
    private var targetIntervalMeters: Float = 7.0f
    private var isPaused: Boolean = false

    fun updateInterval(intervalMeters: Float) {
        targetIntervalMeters = intervalMeters.coerceAtLeast(1.0f)
    }

    fun setPaused(paused: Boolean) {
        isPaused = paused
    }

    fun seedLastCapturedLocation(latitude: Double, longitude: Double) {
        lastCapturedLocation = Location(LocationManager.GPS_PROVIDER).apply {
            this.latitude = latitude
            this.longitude = longitude
        }
    }

    fun markLocationCaptured(location: Location) {
        lastCapturedLocation = Location(location)
    }

    @SuppressLint("MissingPermission")
    fun start(
        intervalMeters: Float,
        onGpsUpdate: (GpsUpdate) -> Unit,
        onProviderUnavailable: () -> Unit
    ) {
        stop()
        targetIntervalMeters = intervalMeters.coerceAtLeast(1.0f)

        val gpsEnabled = try {
            locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)
        } catch (_: Exception) {
            false
        }
        if (!gpsEnabled) {
            onProviderUnavailable()
        }

        val gpsListener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                val computedSpeed = resolveSpeedMps(location, previousLocation)
                val computedBearing = resolveBearing(location, previousLocation)
                previousLocation = Location(location)

                val isStationary = computedSpeed < stationarySpeedThresholdMps
                val distanceFromLast = lastCapturedLocation?.let { location.distanceTo(it) } ?: targetIntervalMeters

                val shouldTrigger = !isPaused &&
                    !isStationary &&
                    distanceFromLast >= targetIntervalMeters

                onGpsUpdate(
                    GpsUpdate(
                        location = location,
                        speedMps = computedSpeed,
                        bearingDegrees = computedBearing,
                        accuracyMeters = if (location.hasAccuracy()) location.accuracy else 99f,
                        distanceSinceLastCapture = if (lastCapturedLocation == null) 0f else distanceFromLast,
                        isStationary = isStationary,
                        shouldTriggerCapture = shouldTrigger
                    )
                )
            }

            @Deprecated("Deprecated in Android API 29")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}

            override fun onProviderDisabled(provider: String) {
                if (provider == LocationManager.GPS_PROVIDER) {
                    onProviderUnavailable()
                }
            }

            override fun onProviderEnabled(provider: String) {}
        }

        listener = gpsListener
        try {
            // Strictly GPS_PROVIDER — 100% offline, no Play Services required
            locationManager.requestLocationUpdates(
                LocationManager.GPS_PROVIDER,
                800L,
                0.5f,
                gpsListener,
                Looper.getMainLooper()
            )
        } catch (_: SecurityException) {
            onProviderUnavailable()
        } catch (_: IllegalArgumentException) {
            onProviderUnavailable()
        }
    }

    fun stop() {
        listener?.let {
            try {
                locationManager.removeUpdates(it)
            } catch (_: Exception) {
            }
        }
        listener = null
        previousLocation = null
        lastCapturedLocation = null
    }

    private fun resolveSpeedMps(current: Location, previous: Location?): Float {
        if (current.hasSpeed() && current.speed >= 0f) {
            return current.speed
        }
        if (previous != null) {
            val dtSec = (current.time - previous.time) / 1000.0f
            if (dtSec > 0.25f) {
                return (current.distanceTo(previous) / dtSec).coerceAtLeast(0f)
            }
        }
        return 0f
    }

    private fun resolveBearing(current: Location, previous: Location?): Float {
        if (current.hasBearing()) {
            return current.bearing
        }
        if (previous != null && current.distanceTo(previous) > 0.5f) {
            val raw = previous.bearingTo(current)
            return ((raw % 360f) + 360f) % 360f
        }
        return 0f
    }
}
