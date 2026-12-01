package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.os.Build
import android.os.PowerManager
import android.util.Log
import androidx.camera.core.Preview
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.example.MainActivity
import com.example.R
import com.example.StreetMapperApplication
import com.example.camera.CameraCompassMonitor
import com.example.camera.MotionStabilityMonitor
import com.example.camera.WideAngleCameraManager
import com.example.data.local.TrackPointEntity
import com.example.data.preferences.CaptureSettings
import com.example.data.preferences.ResolutionPreset
import com.example.export.ExifMetadataWriter
import com.example.location.OfflineGpsTracker
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

class RoadsideCaptureService : LifecycleService() {

    private lateinit var cameraManager: WideAngleCameraManager
    private lateinit var gpsTracker: OfflineGpsTracker
    private lateinit var stabilityMonitor: MotionStabilityMonitor
    private lateinit var compassMonitor: CameraCompassMonitor
    private var wakeLock: PowerManager.WakeLock? = null
    private var settingsObserverJob: Job? = null

    private var activeProjectId: Long = -1L
    private var activeSettings: CaptureSettings = CaptureSettings()
    private var lastKnownLocation: Location? = null
    private var lastCapturedLocation: Location? = null
    private val isCaptureInProgress = AtomicBoolean(false)

    override fun onCreate() {
        super.onCreate()
        cameraManager = WideAngleCameraManager(applicationContext)
        gpsTracker = OfflineGpsTracker(applicationContext)
        stabilityMonitor = MotionStabilityMonitor(applicationContext)
        compassMonitor = CameraCompassMonitor(applicationContext)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_START -> {
                val projectId = intent.getLongExtra(EXTRA_PROJECT_ID, -1L)
                if (projectId > 0L) {
                    startCaptureSession(projectId)
                }
            }
            ACTION_PAUSE -> {
                gpsTracker.setPaused(true)
                CaptureServiceBridge.updateTelemetry { it.copy(isPaused = true) }
                updateNotification()
            }
            ACTION_RESUME -> {
                gpsTracker.setPaused(false)
                CaptureServiceBridge.updateTelemetry { it.copy(isPaused = false) }
                updateNotification()
            }
            ACTION_TOGGLE_BLACKOUT -> {
                val nextBlackout = !CaptureServiceBridge.telemetry.value.isBlackoutMode
                setBlackoutMode(nextBlackout)
            }
            ACTION_SET_BLACKOUT -> {
                val enabled = intent.getBooleanExtra(EXTRA_BLACKOUT_ENABLED, false)
                setBlackoutMode(enabled)
            }
            ACTION_MANUAL_CAPTURE -> {
                triggerFrameCapture(isManual = true)
            }
            ACTION_STOP -> {
                stopCaptureSession()
            }
        }
        return START_NOT_STICKY
    }

    private fun startCaptureSession(projectId: Long) {
        activeProjectId = projectId
        promoteToForeground()
        acquireCpuWakeLock()

        val app = application as StreetMapperApplication
        val repository = app.repository

        lifecycleScope.launch {
            activeSettings = repository.captureSettings.first()
            val project = repository.getProjectById(projectId)
            val existingLastPoint = repository.getLastTrackPoint(projectId)

            val intervalMeters = project?.captureIntervalMeters ?: activeSettings.triggerDistanceMeters

            compassMonitor.start()
            if (activeSettings.antiBlurEnabled) {
                stabilityMonitor.start()
            } else {
                stabilityMonitor.stop()
            }

            CaptureServiceBridge.updateTelemetry {
                CaptureTelemetryState(
                    isServiceRunning = true,
                    activeProjectId = projectId,
                    activeProjectName = project?.name ?: "Roadside Survey",
                    isPaused = false,
                    isBlackoutMode = false,
                    targetIntervalMeters = intervalMeters,
                    capturedCount = project?.pointCount ?: 0,
                    totalDistanceMeters = project?.totalDistanceMeters ?: 0.0,
                    selectedLensLabel = "Initializing lens...",
                    antiBlurEnabled = activeSettings.antiBlurEnabled
                )
            }

            if (existingLastPoint != null) {
                gpsTracker.seedLastCapturedLocation(
                    existingLastPoint.latitude,
                    existingLastPoint.longitude
                )
                lastCapturedLocation = Location("gps").apply {
                    latitude = existingLastPoint.latitude
                    longitude = existingLastPoint.longitude
                    altitude = existingLastPoint.altitude
                }
            } else {
                lastCapturedLocation = null
            }

            try {
                val lensInfo = cameraManager.bindCamera(
                    lifecycleOwner = this@RoadsideCaptureService,
                    resolutionPreset = activeSettings.resolutionPreset,
                    jpegQuality = project?.jpegQuality ?: activeSettings.jpegQuality,
                    surfaceProvider = CaptureServiceBridge.getCurrentSurfaceProvider(),
                    antiBlurEnabled = activeSettings.antiBlurEnabled
                )
                val initialOptics = cameraManager.applyMotionProfile(
                    speedMps = 0f,
                    antiBlurEnabled = activeSettings.antiBlurEnabled
                )
                CaptureServiceBridge.updateTelemetry {
                    it.copy(
                        selectedLensLabel = lensInfo.label,
                        selectedFocalLengthMm = lensInfo.focalLengthMm,
                        stabilizationBadge = initialOptics.stabilizationBadge,
                        shutterRegimeLabel = initialOptics.shutterRegimeLabel,
                        isInfinityFocusLocked = initialOptics.isInfinityFocusLocked,
                        isLowLightFallback = initialOptics.isLowLightFallback,
                        lastErrorMessage = null
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "Camera initialization failed", e)
                CaptureServiceBridge.updateTelemetry {
                    it.copy(
                        selectedLensLabel = "Camera unavailable",
                        lastErrorMessage = "Camera init error: ${e.localizedMessage ?: "unknown"}"
                    )
                }
            }

            settingsObserverJob?.cancel()
            settingsObserverJob = lifecycleScope.launch {
                repository.captureSettings.collect { updated ->
                    activeSettings = updated
                    if (updated.antiBlurEnabled) {
                        stabilityMonitor.start()
                    } else {
                        stabilityMonitor.stop()
                    }
                    val currentSpeed = CaptureServiceBridge.telemetry.value.currentSpeedMps
                    val optics = cameraManager.applyMotionProfile(
                        speedMps = currentSpeed,
                        antiBlurEnabled = updated.antiBlurEnabled
                    )
                    CaptureServiceBridge.updateTelemetry { state ->
                        state.copy(
                            antiBlurEnabled = updated.antiBlurEnabled,
                            stabilizationBadge = optics.stabilizationBadge,
                            shutterRegimeLabel = optics.shutterRegimeLabel,
                            isInfinityFocusLocked = optics.isInfinityFocusLocked,
                            isLowLightFallback = optics.isLowLightFallback
                        )
                    }
                }
            }

            CaptureServiceBridge.registerPreviewCallback { surfaceProvider ->
                lifecycleScope.launch {
                    val isBlackout = CaptureServiceBridge.telemetry.value.isBlackoutMode
                    try {
                        cameraManager.setPreviewSurface(if (isBlackout) null else surfaceProvider)
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed to update preview surface: ${e.message}")
                    }
                }
            }

            gpsTracker.start(
                intervalMeters = intervalMeters,
                onGpsUpdate = { update ->
                    lastKnownLocation = Location(update.location)
                    compassMonitor.updateGeoPosition(
                        latitude = update.location.latitude,
                        longitude = update.location.longitude,
                        altitudeMeters = update.location.altitude
                    )
                    val optics = cameraManager.applyMotionProfile(
                        speedMps = update.speedMps,
                        antiBlurEnabled = activeSettings.antiBlurEnabled
                    )
                    val liveCameraAzimuth = compassMonitor.currentTrueAzimuthDegrees()
                    CaptureServiceBridge.updateTelemetry { state ->
                        state.copy(
                            isGpsProviderAvailable = true,
                            hasGpsFix = true,
                            latitude = update.location.latitude,
                            longitude = update.location.longitude,
                            altitude = update.location.altitude,
                            currentSpeedMps = update.speedMps,
                            bearingDegrees = update.bearingDegrees,
                            cameraAzimuthDegrees = liveCameraAzimuth,
                            gpsAccuracyMeters = update.accuracyMeters,
                            distanceSinceLastCaptureMeters = update.distanceSinceLastCapture,
                            isAutoPausedStationary = update.isStationary,
                            stabilizationBadge = optics.stabilizationBadge,
                            shutterRegimeLabel = optics.shutterRegimeLabel,
                            isInfinityFocusLocked = optics.isInfinityFocusLocked,
                            isLowLightFallback = optics.isLowLightFallback
                        )
                    }
                    if (update.shouldTriggerCapture) {
                        triggerFrameCapture(isManual = false)
                    }
                },
                onProviderUnavailable = {
                    CaptureServiceBridge.updateTelemetry {
                        it.copy(isGpsProviderAvailable = false)
                    }
                }
            )
            updateNotification()
        }
    }

    private fun setBlackoutMode(enabled: Boolean) {
        CaptureServiceBridge.updateTelemetry { it.copy(isBlackoutMode = enabled) }
        lifecycleScope.launch {
            try {
                // Disable live camera preview rendering when Blackout Saver is active to minimize GPU/battery draw
                val surface = if (enabled) null else CaptureServiceBridge.getCurrentSurfaceProvider()
                cameraManager.setPreviewSurface(surface)
            } catch (e: Exception) {
                Log.w(TAG, "Failed toggling blackout preview state: ${e.message}")
            }
        }
        updateNotification()
    }

    private fun triggerFrameCapture(isManual: Boolean) {
        val projectId = activeProjectId
        if (projectId <= 0L) return
        if (!isCaptureInProgress.compareAndSet(false, true)) return

        val app = application as StreetMapperApplication
        val repository = app.repository
        val snapshotTelemetry = CaptureServiceBridge.telemetry.value

        lifecycleScope.launch {
            CaptureServiceBridge.updateTelemetry { it.copy(isCapturingFrame = true) }
            try {
                val seq = repository.getNextSequenceNumber(projectId)
                val outputFile = repository.allocatePhotoFile(projectId, seq)
                val project = repository.getProjectById(projectId)
                val jpegQuality = project?.jpegQuality ?: activeSettings.jpegQuality
                val preset: ResolutionPreset = activeSettings.resolutionPreset

                // Wait briefly past sharp road bumps/potholes before snapping automatic shots
                if (!isManual && activeSettings.antiBlurEnabled) {
                    stabilityMonitor.awaitStableWindow(
                        maxWaitMs = MotionStabilityMonitor.DEFAULT_MAX_WAIT_MS,
                        onHoldStateChanged = { holding ->
                            CaptureServiceBridge.updateTelemetry { it.copy(isJoltHolding = holding) }
                        }
                    )
                }

                val captureResult = cameraManager.captureOptimizedJpeg(
                    outputFile = outputFile,
                    jpegQuality = jpegQuality,
                    resolutionPreset = preset,
                    enableTwoFrameSharpestPick = activeSettings.antiBlurEnabled
                )

                val now = System.currentTimeMillis()
                val loc = lastKnownLocation
                val lat = loc?.latitude ?: snapshotTelemetry.latitude
                val lon = loc?.longitude ?: snapshotTelemetry.longitude
                val alt = loc?.altitude ?: snapshotTelemetry.altitude
                val speed = snapshotTelemetry.currentSpeedMps
                val bearing = snapshotTelemetry.bearingDegrees
                val measuredCameraAzimuth = compassMonitor.currentTrueAzimuthDegrees(now)
                val effectiveCameraDirection = measuredCameraAzimuth ?: bearing
                val accuracy = snapshotTelemetry.gpsAccuracyMeters

                val addedDistance = if (loc != null && lastCapturedLocation != null) {
                    loc.distanceTo(lastCapturedLocation!!).toDouble()
                } else {
                    0.0
                }

                ExifMetadataWriter.writeGeoExif(
                    file = outputFile,
                    data = ExifMetadataWriter.GeoExifData(
                        latitude = lat,
                        longitude = lon,
                        altitude = alt,
                        bearingDegrees = effectiveCameraDirection,
                        timestampMillis = now,
                        description = ""
                    )
                )

                repository.recordCapturedPoint(
                    point = TrackPointEntity(
                        projectId = projectId,
                        sequenceNumber = seq,
                        latitude = lat,
                        longitude = lon,
                        altitude = alt,
                        speed = speed,
                        bearing = bearing,
                        accuracy = accuracy,
                        timestamp = now,
                        imageFilePath = outputFile.absolutePath,
                        noteText = "",
                        cameraAzimuth = measuredCameraAzimuth
                    ),
                    addedDistanceMeters = addedDistance
                )

                if (loc != null) {
                    lastCapturedLocation = Location(loc)
                    gpsTracker.markLocationCaptured(loc)
                }

                CaptureServiceBridge.updateTelemetry { state ->
                    state.copy(
                        capturedCount = state.capturedCount + 1,
                        totalDistanceMeters = state.totalDistanceMeters + addedDistance,
                        distanceSinceLastCaptureMeters = 0f,
                        lastCapturedFilePath = outputFile.absolutePath,
                        lastSharpnessScore = captureResult.sharpnessScore,
                        lastErrorMessage = null
                    )
                }
                updateNotification()
            } catch (e: Exception) {
                Log.e(TAG, "Frame capture failed (manual=$isManual)", e)
                CaptureServiceBridge.updateTelemetry {
                    it.copy(lastErrorMessage = "Capture failed: ${e.localizedMessage ?: "camera busy"}")
                }
            } finally {
                CaptureServiceBridge.updateTelemetry {
                    it.copy(isCapturingFrame = false, isJoltHolding = false)
                }
                isCaptureInProgress.set(false)
            }
        }
    }

    private fun stopCaptureSession() {
        settingsObserverJob?.cancel()
        settingsObserverJob = null
        CaptureServiceBridge.registerPreviewCallback(null)
        compassMonitor.stop()
        stabilityMonitor.stop()
        gpsTracker.stop()
        cameraManager.release()
        releaseCpuWakeLock()
        CaptureServiceBridge.resetTelemetry()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        settingsObserverJob?.cancel()
        settingsObserverJob = null
        CaptureServiceBridge.registerPreviewCallback(null)
        compassMonitor.stop()
        stabilityMonitor.stop()
        gpsTracker.stop()
        cameraManager.release()
        releaseCpuWakeLock()
        super.onDestroy()
    }

    private fun promoteToForeground() {
        val notification = buildNotification()
        val fgsTypes = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R ->
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ->
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            else -> 0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsTypes)
    }

    private fun updateNotification() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID, buildNotification())
    }

    private fun buildNotification(): Notification {
        val telemetry = CaptureServiceBridge.telemetry.value
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, RoadsideCaptureService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val statusPrefix = when {
            telemetry.isPaused -> "Paused"
            telemetry.isBlackoutMode -> "Blackout Saver"
            telemetry.isAutoPausedStationary -> "Stationary"
            else -> "Recording"
        }

        val detailText = String.format(
            Locale.US,
            "%s • %d photos • %.1f km/h • %.0fm",
            statusPrefix,
            telemetry.capturedCount,
            telemetry.currentSpeedKmh,
            telemetry.totalDistanceMeters
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentTitle(
                telemetry.activeProjectName.ifBlank { getString(R.string.notification_title) }
            )
            .setContentText(detailText)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(contentPendingIntent)
            .addAction(android.R.drawable.ic_media_pause, "Stop & Save", stopPendingIntent)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notification_channel_desc)
                setShowBadge(false)
            }
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }
    }

    private fun acquireCpuWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "StreetMapper::RoadsideCaptureWakeLock"
        ).apply {
            setReferenceCounted(false)
            acquire(6 * 60 * 60 * 1000L) // Max 6h safety timeout
        }
    }

    private fun releaseCpuWakeLock() {
        wakeLock?.let {
            if (it.isHeld) {
                try {
                    it.release()
                } catch (_: Exception) {
                }
            }
        }
        wakeLock = null
    }

    companion object {
        private const val TAG = "RoadsideCaptureService"
        private const val CHANNEL_ID = "streetmapper_capture_channel"
        private const val NOTIFICATION_ID = 4012

        const val ACTION_START = "com.example.action.CAPTURE_START"
        const val ACTION_PAUSE = "com.example.action.CAPTURE_PAUSE"
        const val ACTION_RESUME = "com.example.action.CAPTURE_RESUME"
        const val ACTION_TOGGLE_BLACKOUT = "com.example.action.CAPTURE_TOGGLE_BLACKOUT"
        const val ACTION_SET_BLACKOUT = "com.example.action.CAPTURE_SET_BLACKOUT"
        const val ACTION_MANUAL_CAPTURE = "com.example.action.CAPTURE_MANUAL_SHOT"
        const val ACTION_STOP = "com.example.action.CAPTURE_STOP"

        const val EXTRA_PROJECT_ID = "extra_project_id"
        const val EXTRA_BLACKOUT_ENABLED = "extra_blackout_enabled"

        fun start(context: Context, projectId: Long) {
            val intent = Intent(context, RoadsideCaptureService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_PROJECT_ID, projectId)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun sendAction(context: Context, action: String) {
            val intent = Intent(context, RoadsideCaptureService::class.java).apply {
                this.action = action
            }
            context.startService(intent)
        }

        fun setBlackout(context: Context, enabled: Boolean) {
            val intent = Intent(context, RoadsideCaptureService::class.java).apply {
                action = ACTION_SET_BLACKOUT
                putExtra(EXTRA_BLACKOUT_ENABLED, enabled)
            }
            context.startService(intent)
        }
    }
}
