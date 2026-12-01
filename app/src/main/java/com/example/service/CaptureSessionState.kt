package com.example.service

import androidx.camera.core.Preview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class CaptureTelemetryState(
    val isServiceRunning: Boolean = false,
    val activeProjectId: Long? = null,
    val activeProjectName: String = "",
    val isPaused: Boolean = false,
    val isBlackoutMode: Boolean = false,
    val isAutoPausedStationary: Boolean = false,
    val isGpsProviderAvailable: Boolean = true,
    val hasGpsFix: Boolean = false,
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val altitude: Double = 0.0,
    val currentSpeedMps: Float = 0f,
    val bearingDegrees: Float = 0f,
    val cameraAzimuthDegrees: Float? = null,
    val gpsAccuracyMeters: Float = 0f,
    val distanceSinceLastCaptureMeters: Float = 0f,
    val targetIntervalMeters: Float = 7.0f,
    val capturedCount: Int = 0,
    val totalDistanceMeters: Double = 0.0,
    val selectedLensLabel: String = "Detecting lens...",
    val selectedFocalLengthMm: Float = 0f,
    val antiBlurEnabled: Boolean = true,
    val stabilizationBadge: String = "OIS",
    val shutterRegimeLabel: String = "AUTO",
    val isInfinityFocusLocked: Boolean = false,
    val isLowLightFallback: Boolean = false,
    val isJoltHolding: Boolean = false,
    val lastSharpnessScore: Float = 0f,
    val isCapturingFrame: Boolean = false,
    val lastCapturedFilePath: String? = null,
    val lastErrorMessage: String? = null
) {
    val distanceRemainingMeters: Float
        get() = (targetIntervalMeters - distanceSinceLastCaptureMeters).coerceAtLeast(0f)

    val intervalProgressFraction: Float
        get() = if (targetIntervalMeters <= 0f) {
            0f
        } else {
            (distanceSinceLastCaptureMeters / targetIntervalMeters).coerceIn(0f, 1f)
        }

    val currentSpeedKmh: Float
        get() = currentSpeedMps * 3.6f
}

/**
 * In-process reactive bridge connecting RoadsideCaptureService and Compose UI without memory leaks.
 */
object CaptureServiceBridge {
    private val _telemetry = MutableStateFlow(CaptureTelemetryState())
    val telemetry: StateFlow<CaptureTelemetryState> = _telemetry.asStateFlow()

    @Volatile
    private var previewAttachCallback: ((Preview.SurfaceProvider?) -> Unit)? = null

    @Volatile
    private var latestSurfaceProvider: Preview.SurfaceProvider? = null

    fun updateTelemetry(transform: (CaptureTelemetryState) -> CaptureTelemetryState) {
        _telemetry.update(transform)
    }

    fun resetTelemetry() {
        _telemetry.value = CaptureTelemetryState()
    }

    fun registerPreviewCallback(callback: ((Preview.SurfaceProvider?) -> Unit)?) {
        previewAttachCallback = callback
        if (callback != null && !_telemetry.value.isBlackoutMode) {
            callback(latestSurfaceProvider)
        }
    }

    fun setPreviewSurfaceProvider(surfaceProvider: Preview.SurfaceProvider?) {
        latestSurfaceProvider = surfaceProvider
        if (!_telemetry.value.isBlackoutMode) {
            previewAttachCallback?.invoke(surfaceProvider)
        }
    }

    fun getCurrentSurfaceProvider(): Preview.SurfaceProvider? = latestSurfaceProvider
}
