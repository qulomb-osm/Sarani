package com.example.ui.capture

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Camera
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.GpsNotFixed
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ShutterSpeed
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.example.R
import com.example.service.CaptureServiceBridge
import com.example.service.CaptureTelemetryState
import com.example.service.RoadsideCaptureService
import com.example.ui.theme.BlackoutBg
import com.example.ui.theme.CardSurface
import com.example.ui.theme.CartographicEmerald
import com.example.ui.theme.CartographicEmeraldContainer
import com.example.ui.theme.InstrumentSurface
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SignalCoral
import com.example.ui.theme.SignalCoralContainer
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.TelemetryCyan
import com.example.ui.theme.TelemetryCyanContainer
import com.example.ui.theme.TelemetryMonoLarge
import com.example.ui.theme.TelemetryMonoMedium
import com.example.ui.theme.TelemetryMonoSmall
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WaypointAmber
import com.example.ui.theme.WaypointAmberContainer
import java.util.Locale

@Composable
fun LiveCaptureScreen(
    projectId: Long,
    telemetry: CaptureTelemetryState,
    onNavigateBack: () -> Unit,
    onStopAndReview: (Long, Int) -> Unit
) {
    val context = LocalContext.current

    val requiredPermissions = remember {
        buildList {
            add(Manifest.permission.CAMERA)
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    fun hasCoreCapturePermissions(): Boolean {
        val cam = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        return cam && fine
    }

    var permissionsGranted by remember { mutableStateOf(hasCoreCapturePermissions()) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        permissionsGranted = hasCoreCapturePermissions()
    }

    LaunchedEffect(Unit) {
        if (!permissionsGranted) {
            permissionLauncher.launch(requiredPermissions.toTypedArray())
        }
    }

    // Launch Foreground Service once permissions are granted
    LaunchedEffect(permissionsGranted, projectId) {
        if (permissionsGranted) {
            val alreadyRunningSame = telemetry.isServiceRunning && telemetry.activeProjectId == projectId
            if (!alreadyRunningSame) {
                RoadsideCaptureService.start(context, projectId)
            }
        }
    }

    // Dim display brightness during Blackout Saver mode and keep screen awake during active HUD
    DisposableEffect(telemetry.isBlackoutMode) {
        val activity = context as? Activity
        val window = activity?.window
        val originalBrightness = window?.attributes?.screenBrightness
            ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE

        if (window != null) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            val params = window.attributes
            params.screenBrightness = if (telemetry.isBlackoutMode) 0.01f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            window.attributes = params
        }

        onDispose {
            if (window != null) {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                val params = window.attributes
                params.screenBrightness = originalBrightness
                window.attributes = params
            }
        }
    }

    // Cleanly detach PreviewView surface when leaving screen (service continues recording in background if still running)
    DisposableEffect(Unit) {
        onDispose {
            CaptureServiceBridge.setPreviewSurfaceProvider(null)
        }
    }

    if (!permissionsGranted) {
        CapturePermissionGate(
            onRequestPermissions = {
                permissionLauncher.launch(requiredPermissions.toTypedArray())
            },
            onBack = onNavigateBack
        )
        return
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .testTag("live_capture_screen")
    ) {
        // 1. Live CameraX PreviewView (disabled completely during Blackout Saver Mode!)
        if (!telemetry.isBlackoutMode) {
            AndroidView(
                factory = { ctx ->
                    PreviewView(ctx).apply {
                        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                        scaleType = PreviewView.ScaleType.FILL_CENTER
                        CaptureServiceBridge.setPreviewSurfaceProvider(surfaceProvider)
                    }
                },
                update = { previewView ->
                    CaptureServiceBridge.setPreviewSurfaceProvider(previewView.surfaceProvider)
                },
                modifier = Modifier.fillMaxSize()
            )
        }

        // Subtle top & bottom HUD readability scrims
        if (!telemetry.isBlackoutMode) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(160.dp)
                    .align(Alignment.TopCenter)
                    .background(
                        androidx.compose.ui.graphics.Brush.verticalGradient(
                            colors = listOf(ObsidianBg.copy(alpha = 0.85f), Color.Transparent)
                        )
                    )
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(260.dp)
                    .align(Alignment.BottomCenter)
                    .background(
                        androidx.compose.ui.graphics.Brush.verticalGradient(
                            colors = listOf(Color.Transparent, ObsidianBg.copy(alpha = 0.94f))
                        )
                    )
            )
        }

        // 2. Active Telemetry HUD
        if (!telemetry.isBlackoutMode) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                // Top Telemetry Bar
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = CardSurface.copy(alpha = 0.86f),
                            modifier = Modifier
                                .size(48.dp)
                                .border(1.dp, SubtleBorder, RoundedCornerShape(10.dp))
                        ) {
                            IconButton(
                                onClick = onNavigateBack,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("capture_back_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = stringResource(R.string.action_back),
                                    tint = TextPrimary
                                )
                            }
                        }

                        Spacer(modifier = Modifier.width(8.dp))

                        // Active Lens Focal Length Badge
                        Surface(
                            color = CardSurface.copy(alpha = 0.88f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .border(1.dp, TelemetryCyan.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Camera,
                                    contentDescription = "Active camera lens",
                                    tint = TelemetryCyan,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = telemetry.selectedLensLabel,
                                    style = TelemetryMonoSmall,
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Spacer(modifier = Modifier.width(8.dp))

                        // GPS Accuracy Pill
                        val gpsColor = when {
                            !telemetry.isGpsProviderAvailable || !telemetry.hasGpsFix -> SignalCoral
                            telemetry.gpsAccuracyMeters <= 8f -> CartographicEmerald
                            telemetry.gpsAccuracyMeters <= 18f -> WaypointAmber
                            else -> SignalCoral
                        }
                        Surface(
                            color = CardSurface.copy(alpha = 0.88f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.border(1.dp, gpsColor.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (telemetry.hasGpsFix) Icons.Default.GpsFixed else Icons.Default.GpsNotFixed,
                                    contentDescription = "GPS signal status",
                                    tint = gpsColor,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = if (telemetry.hasGpsFix) {
                                        String.format(Locale.US, "±%.1fm", telemetry.gpsAccuracyMeters)
                                    } else {
                                        "NO FIX"
                                    },
                                    style = TelemetryMonoSmall,
                                    color = gpsColor
                                )
                            }
                        }
                    }

                    // Status Banner (Recording / Stationary Auto-Paused / Paused / Waiting GPS)
                    val (statusText, statusColor, statusBg) = when {
                        !telemetry.isGpsProviderAvailable -> Triple(
                            "GPS DISABLED • ENABLE LOCATION",
                            SignalCoral,
                            SignalCoralContainer
                        )
                        telemetry.isPaused -> Triple(
                            stringResource(R.string.status_paused),
                            WaypointAmber,
                            WaypointAmberContainer
                        )
                        !telemetry.hasGpsFix -> Triple(
                            stringResource(R.string.status_waiting_gps),
                            WaypointAmber,
                            WaypointAmberContainer
                        )
                        telemetry.isAutoPausedStationary -> Triple(
                            stringResource(R.string.status_stationary_paused),
                            WaypointAmber,
                            WaypointAmberContainer
                        )
                        else -> Triple(
                            stringResource(R.string.status_recording),
                            CartographicEmerald,
                            CartographicEmeraldContainer
                        )
                    }

                    Surface(
                        color = statusBg.copy(alpha = 0.92f),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .border(1.dp, statusColor.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(statusColor)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = statusText,
                                style = TelemetryMonoSmall,
                                color = statusColor
                            )
                        }
                    }

                    // Compact Optics & Motion Stabilization Telemetry Strip
                    OpticsTelemetryStrip(
                        telemetry = telemetry,
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    )

                    telemetry.lastErrorMessage?.let { err ->
                        Surface(
                            color = SignalCoralContainer,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.align(Alignment.CenterHorizontally)
                        ) {
                            Text(
                                text = err,
                                style = TelemetryMonoSmall,
                                color = SignalCoral,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                // Bottom Instrument Telemetry Cockpit + Controls
                Surface(
                    color = InstrumentSurface.copy(alpha = 0.94f),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, SubtleBorder, RoundedCornerShape(18.dp))
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        // 3-Column Live Telemetry Readout
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Speed
                            Column(
                                modifier = Modifier.weight(1f),
                                horizontalAlignment = Alignment.Start
                            ) {
                                Text("SPEED", style = TelemetryMonoSmall, color = TextMuted)
                                Text(
                                    text = String.format(Locale.US, "%.1f", telemetry.currentSpeedKmh),
                                    style = TelemetryMonoLarge,
                                    color = TextPrimary
                                )
                                Text(
                                    text = String.format(Locale.US, "km/h • %.1f m/s", telemetry.currentSpeedMps),
                                    style = TelemetryMonoSmall,
                                    color = TextSecondary
                                )
                            }

                            // Center Distance-to-Next-Shot Ring
                            DistanceTriggerRing(
                                progress = telemetry.intervalProgressFraction,
                                remainingMeters = telemetry.distanceRemainingMeters,
                                targetMeters = telemetry.targetIntervalMeters,
                                isCapturing = telemetry.isCapturingFrame
                            )

                            // Photos & Total Distance
                            Column(
                                modifier = Modifier.weight(1f),
                                horizontalAlignment = Alignment.End
                            ) {
                                Text("CAPTURED", style = TelemetryMonoSmall, color = TextMuted)
                                Text(
                                    text = "#${telemetry.capturedCount}",
                                    style = TelemetryMonoLarge,
                                    color = TelemetryCyan
                                )
                                val distLabel = if (telemetry.totalDistanceMeters >= 1000.0) {
                                    String.format(Locale.US, "%.2f km", telemetry.totalDistanceMeters / 1000.0)
                                } else {
                                    String.format(Locale.US, "%.0f m", telemetry.totalDistanceMeters)
                                }
                                Text(
                                    text = distLabel,
                                    style = TelemetryMonoSmall,
                                    color = CartographicEmerald
                                )
                            }
                        }

                        // Action Controls Row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Blackout / Battery Saver Toggle
                            HudActionButton(
                                icon = Icons.Default.Bedtime,
                                label = "Blackout",
                                tint = WaypointAmber,
                                container = WaypointAmberContainer,
                                testTag = "blackout_saver_button",
                                onClick = { RoadsideCaptureService.setBlackout(context, true) }
                            )

                            // Pause / Resume
                            HudActionButton(
                                icon = if (telemetry.isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                                label = if (telemetry.isPaused) "Resume" else "Pause",
                                tint = if (telemetry.isPaused) CartographicEmerald else TextPrimary,
                                container = CardSurface,
                                testTag = "pause_resume_button",
                                onClick = {
                                    val action = if (telemetry.isPaused) {
                                        RoadsideCaptureService.ACTION_RESUME
                                    } else {
                                        RoadsideCaptureService.ACTION_PAUSE
                                    }
                                    RoadsideCaptureService.sendAction(context, action)
                                }
                            )

                            // Manual Shutter Button
                            Surface(
                                onClick = {
                                    RoadsideCaptureService.sendAction(
                                        context,
                                        RoadsideCaptureService.ACTION_MANUAL_CAPTURE
                                    )
                                },
                                shape = CircleShape,
                                color = TelemetryCyan,
                                modifier = Modifier
                                    .size(62.dp)
                                    .border(3.dp, ObsidianBg, CircleShape)
                                    .testTag("manual_shutter_button")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Default.CameraAlt,
                                        contentDescription = stringResource(R.string.action_manual_snap),
                                        tint = ObsidianBg,
                                        modifier = Modifier.size(26.dp)
                                    )
                                }
                            }

                            // Stop & Save Button
                            HudActionButton(
                                icon = Icons.Default.Stop,
                                label = "Finish",
                                tint = SignalCoral,
                                container = SignalCoralContainer,
                                testTag = "stop_save_capture_button",
                                onClick = {
                                    val count = telemetry.capturedCount
                                    RoadsideCaptureService.sendAction(
                                        context,
                                        RoadsideCaptureService.ACTION_STOP
                                    )
                                    onStopAndReview(projectId, count)
                                }
                            )
                        }
                    }
                }
            }
        }

        // 3. Full-Screen OLED Blackout / Battery Saver Overlay
        AnimatedVisibility(
            visible = telemetry.isBlackoutMode,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(BlackoutBg)
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onDoubleTap = {
                                RoadsideCaptureService.setBlackout(context, false)
                            }
                        )
                    }
                    .testTag("blackout_overlay"),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Bedtime,
                        contentDescription = "Blackout battery saver active",
                        tint = TextMuted.copy(alpha = 0.45f),
                        modifier = Modifier.size(32.dp)
                    )
                    Text(
                        text = stringResource(R.string.status_blackout_hint),
                        style = TelemetryMonoSmall,
                        color = TextMuted.copy(alpha = 0.65f),
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = "#${telemetry.capturedCount} PHOTOS • ${String.format(Locale.US, "%.1f km/h", telemetry.currentSpeedKmh)} • ${if (telemetry.isAutoPausedStationary) "STATIONARY" else "ACTIVE"}",
                        style = TelemetryMonoMedium,
                        color = TelemetryCyan.copy(alpha = 0.45f),
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = "Camera preview disabled to conserve battery & OLED display.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted.copy(alpha = 0.45f),
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

@Composable
private fun OpticsTelemetryStrip(
    telemetry: CaptureTelemetryState,
    modifier: Modifier = Modifier
) {
    val shutterColor = when {
        !telemetry.antiBlurEnabled -> TextSecondary
        telemetry.isLowLightFallback -> WaypointAmber
        telemetry.shutterRegimeLabel.contains("DAY") -> TelemetryCyan
        else -> TextPrimary
    }

    val focusLabel = if (telemetry.isInfinityFocusLocked) "AF ∞" else "AF AUTO"
    val focusColor = if (telemetry.isInfinityFocusLocked) TelemetryCyan else TextSecondary

    val imuLabel = when {
        !telemetry.antiBlurEnabled -> "STD"
        telemetry.isJoltHolding -> "JOLT HOLD"
        else -> "STEADY"
    }
    val imuColor = when {
        !telemetry.antiBlurEnabled -> TextMuted
        telemetry.isJoltHolding -> WaypointAmber
        else -> CartographicEmerald
    }

    Row(
        modifier = modifier.testTag("optics_telemetry_strip"),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        OpticsPill(
            icon = Icons.Default.ShutterSpeed,
            text = "${telemetry.stabilizationBadge} • ${telemetry.shutterRegimeLabel}",
            tint = shutterColor,
            contentDescription = "Stabilization and shutter mode"
        )
        OpticsPill(
            icon = Icons.Default.CenterFocusStrong,
            text = focusLabel,
            tint = focusColor,
            contentDescription = "Focus lock state"
        )
        OpticsPill(
            icon = Icons.Default.Vibration,
            text = imuLabel,
            tint = imuColor,
            contentDescription = "Gyroscope stability status"
        )
    }
}

@Composable
private fun OpticsPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String,
    tint: Color,
    contentDescription: String
) {
    Surface(
        color = CardSurface.copy(alpha = 0.86f),
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.border(1.dp, tint.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = tint,
                modifier = Modifier.size(13.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = text,
                style = TelemetryMonoSmall,
                color = tint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun DistanceTriggerRing(
    progress: Float,
    remainingMeters: Float,
    targetMeters: Float,
    isCapturing: Boolean
) {
    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        label = "distance_ring_progress"
    )
    Box(
        modifier = Modifier.size(84.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val stroke = 7.dp.toPx()
            drawArc(
                color = CardSurface,
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                style = Stroke(width = stroke, cap = StrokeCap.Round)
            )
            drawArc(
                color = if (isCapturing) CartographicEmerald else TelemetryCyan,
                startAngle = -90f,
                sweepAngle = 360f * animatedProgress,
                useCenter = false,
                style = Stroke(width = stroke, cap = StrokeCap.Round)
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = String.format(Locale.US, "%.1fm", remainingMeters),
                style = TelemetryMonoMedium,
                color = TextPrimary,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "/${targetMeters.toInt()}m",
                style = TelemetryMonoSmall,
                color = TextMuted
            )
        }
    }
}

@Composable
private fun HudActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color,
    container: Color,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        color = container,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .border(1.dp, tint.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
            .testTag(testTag)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = tint,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = label,
                style = TelemetryMonoSmall,
                color = tint
            )
        }
    }
}

@Composable
private fun CapturePermissionGate(
    onRequestPermissions: () -> Unit,
    onBack: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = InstrumentSurface,
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, SubtleBorder, RoundedCornerShape(18.dp))
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.GpsFixed,
                    contentDescription = null,
                    tint = TelemetryCyan,
                    modifier = Modifier.size(44.dp)
                )
                Text(
                    text = stringResource(R.string.permissions_required_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = TextPrimary,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = stringResource(R.string.permissions_required_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(6.dp))
                Button(
                    onClick = onRequestPermissions,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = TelemetryCyan,
                        contentColor = ObsidianBg
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("grant_permissions_button")
                ) {
                    Text(stringResource(R.string.action_grant_permissions), fontWeight = FontWeight.Bold)
                }
                androidx.compose.material3.TextButton(onClick = onBack) {
                    Text(stringResource(R.string.action_back), color = TextSecondary)
                }
            }
        }
    }
}
