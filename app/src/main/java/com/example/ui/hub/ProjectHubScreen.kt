package com.example.ui.hub

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.BookmarkAdded
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.ShutterSpeed
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.ProjectSummary
import com.example.data.preferences.CaptureSettings
import com.example.data.preferences.ResolutionPreset
import com.example.service.CaptureTelemetryState
import com.example.ui.theme.CardSurface
import com.example.ui.theme.CartographicEmerald
import com.example.ui.theme.CartographicEmeraldContainer
import com.example.ui.theme.InstrumentSurface
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SignalCoral
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.TelemetryCyan
import com.example.ui.theme.TelemetryCyanContainer
import com.example.ui.theme.TelemetryMonoMedium
import com.example.ui.theme.TelemetryMonoSmall
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WaypointAmber
import com.example.ui.theme.WaypointAmberContainer
import com.example.viewmodel.ExportUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectHubScreen(
    projects: List<ProjectSummary>,
    settings: CaptureSettings,
    telemetry: CaptureTelemetryState,
    exportState: ExportUiState,
    statusBanner: String?,
    onConsumeStatusBanner: () -> Unit,
    onCreateProjectAndStart: (String) -> Unit,
    onOpenReview: (Long) -> Unit,
    onResumeCapture: (Long) -> Unit,
    onRequestExportZip: (Long) -> Unit,
    onDeleteProject: (Long) -> Unit,
    onUpdateInterval: (Float) -> Unit,
    onUpdateJpegQuality: (Int) -> Unit,
    onUpdateResolution: (ResolutionPreset) -> Unit,
    onUpdateAntiBlur: (Boolean) -> Unit,
    onPickMapFile: () -> Unit,
    onClearMapFile: () -> Unit,
    onDismissExportState: () -> Unit
) {
    val snackbarHostState = remember { SnackbarHostState() }
    var showNewProjectDialog by remember { mutableStateOf(false) }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var projectPendingDelete by remember { mutableStateOf<ProjectSummary?>(null) }

    LaunchedEffect(statusBanner) {
        if (!statusBanner.isNullOrBlank()) {
            snackbarHostState.showSnackbar(statusBanner)
            onConsumeStatusBanner()
        }
    }

    Scaffold(
        containerColor = ObsidianBg,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showNewProjectDialog = true },
                containerColor = TelemetryCyan,
                contentColor = ObsidianBg,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .navigationBarsPadding()
                    .testTag("new_capture_fab")
            ) {
                Icon(
                    imageVector = Icons.Default.AddAPhoto,
                    contentDescription = stringResource(R.string.action_new_session)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = stringResource(R.string.action_new_session),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = innerPadding.calculateBottomPadding()),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 720.dp),
                contentPadding = PaddingValues(bottom = 104.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Hero Tactical Banner
                item(key = "hero_header") {
                    CartographicHeroHeader(
                        projectCount = projects.size,
                        totalPhotos = projects.sumOf { it.pointCount },
                        onOpenSettings = { showSettingsSheet = true }
                    )
                }

                // Active Background Capture Banner (if Foreground Service is currently running)
                if (telemetry.isServiceRunning && telemetry.activeProjectId != null) {
                    item(key = "active_recording_banner") {
                        ActiveRecordingBanner(
                            telemetry = telemetry,
                            onReturnToCapture = { onResumeCapture(telemetry.activeProjectId) },
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )
                    }
                }

                // Quick Capture Settings Summary Strip
                item(key = "settings_strip") {
                    CaptureConfigStrip(
                        settings = settings,
                        onOpenSettings = { showSettingsSheet = true },
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                }

                // Section Title
                item(key = "section_title") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "OFFLINE SURVEY PROJECTS",
                            style = TelemetryMonoSmall,
                            color = TextSecondary
                        )
                        Text(
                            text = "${projects.size} SAVED",
                            style = TelemetryMonoSmall,
                            color = TelemetryCyan
                        )
                    }
                }

                if (projects.isEmpty()) {
                    item(key = "empty_state") {
                        EmptyProjectsCard(
                            onStartNew = { showNewProjectDialog = true },
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )
                    }
                } else {
                    items(items = projects, key = { it.id }) { project ->
                        ProjectSummaryCard(
                            project = project,
                            onReview = { onOpenReview(project.id) },
                            onResume = { onResumeCapture(project.id) },
                            onExport = { onRequestExportZip(project.id) },
                            onDelete = { projectPendingDelete = project },
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )
                    }
                }
            }
        }
    }

    if (showNewProjectDialog) {
        NewProjectDialog(
            settings = settings,
            onDismiss = { showNewProjectDialog = false },
            onConfirm = { name ->
                showNewProjectDialog = false
                onCreateProjectAndStart(name)
            }
        )
    }

    projectPendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { projectPendingDelete = null },
            containerColor = InstrumentSurface,
            title = {
                Text(
                    text = stringResource(R.string.dialog_delete_project_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = TextPrimary
                )
            },
            text = {
                Text(
                    text = "\"${target.name}\" (${target.pointCount} photos) — ${stringResource(R.string.dialog_delete_project_message)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteProject(target.id)
                        projectPendingDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SignalCoral,
                        contentColor = TextPrimary
                    ),
                    modifier = Modifier.testTag("confirm_delete_project_button")
                ) {
                    Text(stringResource(R.string.action_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { projectPendingDelete = null }) {
                    Text(stringResource(R.string.action_cancel), color = TextSecondary)
                }
            }
        )
    }

    if (showSettingsSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showSettingsSheet = false },
            sheetState = sheetState,
            containerColor = InstrumentSurface,
            contentColor = TextPrimary
        ) {
            CaptureSettingsSheetContent(
                settings = settings,
                onUpdateInterval = onUpdateInterval,
                onUpdateJpegQuality = onUpdateJpegQuality,
                onUpdateResolution = onUpdateResolution,
                onUpdateAntiBlur = onUpdateAntiBlur,
                onPickMapFile = onPickMapFile,
                onClearMapFile = onClearMapFile,
                onClose = { showSettingsSheet = false }
            )
        }
    }

    ExportProgressDialog(
        exportState = exportState,
        onDismiss = onDismissExportState
    )
}

@Composable
private fun CartographicHeroHeader(
    projectCount: Int,
    totalPhotos: Int,
    onOpenSettings: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(210.dp)
    ) {
        Image(
            painter = painterResource(id = R.drawable.img_cartographic_hero_1795762952487),
            contentDescription = "Offline cartographic street grid header",
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            ObsidianBg.copy(alpha = 0.55f),
                            ObsidianBg.copy(alpha = 0.72f),
                            ObsidianBg
                        )
                    )
                )
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = TelemetryCyanContainer.copy(alpha = 0.9f),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.border(1.dp, TelemetryCyan.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(CartographicEmerald)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "100% OFFLINE • GPS ONLY",
                            style = TelemetryMonoSmall,
                            color = TelemetryCyan
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = CardSurface.copy(alpha = 0.88f),
                    modifier = Modifier
                        .size(48.dp)
                        .border(1.dp, SubtleBorder, RoundedCornerShape(10.dp))
                ) {
                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("open_settings_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Tune,
                            contentDescription = stringResource(R.string.action_settings),
                            tint = TextPrimary
                        )
                    }
                }
            }

            Column {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.displaySmall,
                    color = TextPrimary
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "Roadside Imagery & JOSM Field Exporter • $projectCount projects • $totalPhotos frames",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
            }
        }
    }
}

@Composable
private fun ActiveRecordingBanner(
    telemetry: CaptureTelemetryState,
    onReturnToCapture: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onReturnToCapture,
        color = CartographicEmeraldContainer,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, CartographicEmerald, RoundedCornerShape(12.dp))
            .testTag("active_recording_banner")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Icon(
                    imageVector = Icons.Default.FiberManualRecord,
                    contentDescription = "Active capture indicator",
                    tint = CartographicEmerald,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = "ACTIVE SESSION: ${telemetry.activeProjectName}",
                        style = TelemetryMonoSmall,
                        color = CartographicEmerald,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${telemetry.capturedCount} photos • ${String.format(Locale.US, "%.1f km/h", telemetry.currentSpeedKmh)} • Tap to open HUD",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextPrimary
                    )
                }
            }
            Icon(
                imageVector = Icons.Default.PlayArrow,
                contentDescription = "Return to live capture",
                tint = CartographicEmerald
            )
        }
    }
}

@Composable
private fun CaptureConfigStrip(
    settings: CaptureSettings,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onOpenSettings,
        color = CardSurface,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, SubtleBorder, RoundedCornerShape(12.dp))
            .testTag("capture_settings_strip")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            ConfigChipItem(
                label = "INTERVAL",
                value = "${settings.triggerDistanceMeters.roundToInt()}m"
            )
            ConfigChipItem(
                label = "JPEG",
                value = "${settings.jpegQuality}%"
            )
            ConfigChipItem(
                label = "ANTI-BLUR",
                value = if (settings.antiBlurEnabled) "ON" else "OFF",
                highlight = settings.antiBlurEnabled
            )
            ConfigChipItem(
                label = "BASEMAP",
                value = if (settings.mapFileLocalPath != null) ".map" else "Grid",
                highlight = settings.mapFileLocalPath != null
            )
        }
    }
}

@Composable
private fun ConfigChipItem(
    label: String,
    value: String,
    highlight: Boolean = false
) {
    Column(horizontalAlignment = Alignment.Start) {
        Text(
            text = label,
            style = TelemetryMonoSmall,
            color = TextMuted
        )
        Text(
            text = value,
            style = TelemetryMonoMedium,
            color = if (highlight) TelemetryCyan else TextPrimary
        )
    }
}

@Composable
private fun ProjectSummaryCard(
    project: ProjectSummary,
    onReview: () -> Unit,
    onResume: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val dateStr = remember(project.createdAt) {
        SimpleDateFormat("MMM dd, yyyy • HH:mm", Locale.getDefault()).format(Date(project.createdAt))
    }
    val distanceStr = remember(project.totalDistanceMeters) {
        if (project.totalDistanceMeters >= 1000.0) {
            String.format(Locale.US, "%.2f km", project.totalDistanceMeters / 1000.0)
        } else {
            String.format(Locale.US, "%.0f m", project.totalDistanceMeters)
        }
    }

    Surface(
        color = CardSurface,
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, SubtleBorder, RoundedCornerShape(14.dp))
            .testTag("project_card_${project.id}")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = project.name,
                        style = MaterialTheme.typography.titleLarge,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = dateStr,
                        style = TelemetryMonoSmall,
                        color = TextSecondary
                    )
                }

                IconButton(
                    onClick = onDelete,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("delete_project_${project.id}")
                ) {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = "Delete project ${project.name}",
                        tint = TextMuted
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Metrics Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MetricBadge(
                    icon = Icons.Outlined.PhotoCamera,
                    text = "${project.pointCount} pts",
                    tint = TelemetryCyan,
                    container = TelemetryCyanContainer
                )
                MetricBadge(
                    icon = Icons.Default.Route,
                    text = distanceStr,
                    tint = CartographicEmerald,
                    container = CartographicEmeraldContainer
                )
                MetricBadge(
                    icon = Icons.Outlined.BookmarkAdded,
                    text = "${project.annotatedCount} tags",
                    tint = WaypointAmber,
                    container = WaypointAmberContainer
                )
            }

            Spacer(modifier = Modifier.height(12.dp))
            HorizontalDivider(color = SubtleBorder.copy(alpha = 0.6f))
            Spacer(modifier = Modifier.height(10.dp))

            // Action Controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onReview,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = TelemetryCyan,
                        contentColor = ObsidianBg
                    ),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    modifier = Modifier
                        .weight(1.2f)
                        .testTag("review_project_${project.id}")
                ) {
                    Icon(
                        imageVector = Icons.Default.Map,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.action_review),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1
                    )
                }

                OutlinedButton(
                    onClick = onResume,
                    shape = RoundedCornerShape(10.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, SubtleBorder),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                    modifier = Modifier
                        .weight(0.9f)
                        .testTag("resume_project_${project.id}")
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = null,
                        tint = CartographicEmerald,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.action_resume_capture),
                        style = MaterialTheme.typography.labelLarge,
                        color = TextPrimary,
                        maxLines = 1
                    )
                }

                OutlinedButton(
                    onClick = onExport,
                    enabled = project.pointCount > 0,
                    shape = RoundedCornerShape(10.dp),
                    border = androidx.compose.foundation.BorderStroke(
                        1.dp,
                        if (project.pointCount > 0) WaypointAmber.copy(alpha = 0.65f) else SubtleBorder
                    ),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                    modifier = Modifier
                        .weight(0.9f)
                        .testTag("export_project_${project.id}")
                ) {
                    Icon(
                        imageVector = Icons.Default.Archive,
                        contentDescription = null,
                        tint = if (project.pointCount > 0) WaypointAmber else TextMuted,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "JOSM",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (project.pointCount > 0) WaypointAmber else TextMuted,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun MetricBadge(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String,
    tint: Color,
    container: Color
) {
    Surface(
        color = container,
        shape = RoundedCornerShape(8.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(13.dp)
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = text,
                style = TelemetryMonoSmall,
                color = tint
            )
        }
    }
}

@Composable
private fun EmptyProjectsCard(
    onStartNew: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = InstrumentSurface,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, SubtleBorder, RoundedCornerShape(16.dp))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Surface(
                color = TelemetryCyanContainer,
                shape = CircleShape,
                modifier = Modifier.size(56.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.Route,
                        contentDescription = null,
                        tint = TelemetryCyan,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = stringResource(R.string.empty_projects_title),
                style = MaterialTheme.typography.titleLarge,
                color = TextPrimary
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.empty_projects_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary
            )
            Spacer(modifier = Modifier.height(18.dp))
            Button(
                onClick = onStartNew,
                colors = ButtonDefaults.buttonColors(
                    containerColor = TelemetryCyan,
                    contentColor = ObsidianBg
                ),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.testTag("empty_start_session_button")
            ) {
                Icon(Icons.Default.AddAPhoto, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.action_new_session), fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun NewProjectDialog(
    settings: CaptureSettings,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val defaultName = remember {
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())
        "Survey $stamp"
    }
    var projectName by remember { mutableStateOf(defaultName) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = InstrumentSurface,
        title = {
            Text(
                text = stringResource(R.string.dialog_new_project_title),
                style = MaterialTheme.typography.titleLarge,
                color = TextPrimary
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = projectName,
                    onValueChange = { projectName = it },
                    label = { Text(stringResource(R.string.dialog_project_name_label)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("new_project_name_input")
                )
                Text(
                    text = "Trigger every ${settings.triggerDistanceMeters.roundToInt()}m • ${settings.resolutionPreset.label} @ ${settings.jpegQuality}% JPEG • Auto-pause < 0.5 m/s",
                    style = TelemetryMonoSmall,
                    color = TextSecondary
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(projectName) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = TelemetryCyan,
                    contentColor = ObsidianBg
                ),
                modifier = Modifier.testTag("confirm_new_project_button")
            ) {
                Text(stringResource(R.string.action_start_capture), fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel), color = TextSecondary)
            }
        }
    )
}

@Composable
private fun CaptureSettingsSheetContent(
    settings: CaptureSettings,
    onUpdateInterval: (Float) -> Unit,
    onUpdateJpegQuality: (Int) -> Unit,
    onUpdateResolution: (ResolutionPreset) -> Unit,
    onUpdateAntiBlur: (Boolean) -> Unit,
    onPickMapFile: () -> Unit,
    onClearMapFile: () -> Unit,
    onClose: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Capture & Offline Map Settings",
                style = MaterialTheme.typography.headlineSmall,
                color = TextPrimary
            )
            IconButton(onClick = onClose, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Default.Close, contentDescription = "Close settings", tint = TextSecondary)
            }
        }

        // Distance Interval Slider
        Column {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Distance Trigger Interval", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "${settings.triggerDistanceMeters.roundToInt()} meters",
                    style = TelemetryMonoMedium,
                    color = TelemetryCyan
                )
            }
            Text(
                text = "Takes a shot automatically every X meters while speed ≥ 0.5 m/s.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
            Slider(
                value = settings.triggerDistanceMeters,
                onValueChange = { onUpdateInterval(it.roundToInt().toFloat()) },
                valueRange = 3f..25f,
                steps = 21,
                colors = SliderDefaults.colors(
                    thumbColor = TelemetryCyan,
                    activeTrackColor = TelemetryCyan
                ),
                modifier = Modifier.testTag("interval_slider")
            )
        }

        // JPEG Compression Quality Slider
        Column {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("JPEG Compression Quality", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "${settings.jpegQuality}% (~${estimateKb(settings.resolutionPreset, settings.jpegQuality)} KB)",
                    style = TelemetryMonoMedium,
                    color = CartographicEmerald
                )
            }
            Text(
                text = "60–70% keeps street signs crisp while minimizing storage & battery overhead.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
            Slider(
                value = settings.jpegQuality.toFloat(),
                onValueChange = { onUpdateJpegQuality(it.roundToInt()) },
                valueRange = 50f..85f,
                steps = 6,
                colors = SliderDefaults.colors(
                    thumbColor = CartographicEmerald,
                    activeTrackColor = CartographicEmerald
                ),
                modifier = Modifier.testTag("jpeg_quality_slider")
            )
        }

        // Resolution Selector
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Image Resolution Footprint", style = MaterialTheme.typography.titleMedium)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ResolutionPreset.entries.forEach { preset ->
                    val selected = settings.resolutionPreset == preset
                    FilterChip(
                        selected = selected,
                        onClick = { onUpdateResolution(preset) },
                        label = {
                            Text(
                                text = "${preset.maxWidth}×${preset.maxHeight}",
                                style = TelemetryMonoSmall
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = TelemetryCyanContainer,
                            selectedLabelColor = TelemetryCyan
                        ),
                        modifier = Modifier.testTag("resolution_chip_${preset.name}")
                    )
                }
            }
        }

        HorizontalDivider(color = SubtleBorder)

        // Moving Anti-Blur & Stabilization Suite Switch
        Surface(
            color = CardSurface,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(
                    1.dp,
                    if (settings.antiBlurEnabled) TelemetryCyan.copy(alpha = 0.45f) else SubtleBorder,
                    RoundedCornerShape(12.dp)
                )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.ShutterSpeed,
                            contentDescription = null,
                            tint = if (settings.antiBlurEnabled) TelemetryCyan else TextMuted,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.setting_anti_blur_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary
                        )
                    }
                    Text(
                        text = stringResource(R.string.setting_anti_blur_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
                Switch(
                    checked = settings.antiBlurEnabled,
                    onCheckedChange = onUpdateAntiBlur,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = ObsidianBg,
                        checkedTrackColor = TelemetryCyan,
                        uncheckedThumbColor = TextSecondary,
                        uncheckedTrackColor = InstrumentSurface
                    ),
                    modifier = Modifier.testTag("anti_blur_switch")
                )
            }
        }

        HorizontalDivider(color = SubtleBorder)

        // Offline Mapsforge .map File Loader
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Layers,
                    contentDescription = null,
                    tint = WaypointAmber,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Offline Mapsforge .map File", style = MaterialTheme.typography.titleMedium)
            }
            Text(
                text = settings.mapFileDisplayName?.let { "Active map: $it" }
                    ?: "No .map file loaded. Pick a Mapsforge offline .map file (e.g. OpenAndroMaps) to render roads and labels during review.",
                style = MaterialTheme.typography.bodySmall,
                color = if (settings.mapFileDisplayName != null) TelemetryCyan else TextSecondary
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = onPickMapFile,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.testTag("pick_map_file_button")
                ) {
                    Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.action_load_map_file))
                }
                if (settings.mapFileLocalPath != null) {
                    TextButton(
                        onClick = onClearMapFile,
                        modifier = Modifier.testTag("clear_map_file_button")
                    ) {
                        Text(stringResource(R.string.action_clear_map_file), color = SignalCoral)
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
    }
}

@Composable
fun ExportProgressDialog(
    exportState: ExportUiState,
    onDismiss: () -> Unit
) {
    when (exportState) {
        ExportUiState.Idle -> Unit
        is ExportUiState.Exporting -> {
            AlertDialog(
                onDismissRequest = {},
                containerColor = InstrumentSurface,
                title = {
                    Text(
                        text = "Exporting JOSM ZIP...",
                        style = MaterialTheme.typography.titleLarge,
                        color = TextPrimary
                    )
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = "Writing EXIF coordinates, bearing, OSM notes, and track.gpx for \"${exportState.projectName}\"...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                        LinearProgressIndicator(
                            progress = { exportState.progress.coerceIn(0f, 1f) },
                            color = TelemetryCyan,
                            trackColor = CardSurface,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            text = "${(exportState.progress * 100).roundToInt()}%",
                            style = TelemetryMonoMedium,
                            color = TelemetryCyan
                        )
                    }
                },
                confirmButton = {}
            )
        }
        is ExportUiState.Success -> {
            val sizeMb = exportState.result.totalBytesWritten / (1024.0 * 1024.0)
            AlertDialog(
                onDismissRequest = onDismiss,
                containerColor = InstrumentSurface,
                title = {
                    Text(
                        text = "JOSM Archive Ready",
                        style = MaterialTheme.typography.titleLarge,
                        color = CartographicEmerald
                    )
                },
                text = {
                    Text(
                        text = "Exported ${exportState.result.exportedPhotos} EXIF-geotagged JPEGs and track.gpx (${String.format(Locale.US, "%.2f MB", sizeMb)}).\n\nUnzip on desktop and open track.gpx in JOSM to inspect linked roadside photos and waypoints.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimary
                    )
                },
                confirmButton = {
                    Button(
                        onClick = onDismiss,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = TelemetryCyan,
                            contentColor = ObsidianBg
                        ),
                        modifier = Modifier.testTag("export_success_ok_button")
                    ) {
                        Text("Done", fontWeight = FontWeight.Bold)
                    }
                }
            )
        }
        is ExportUiState.Error -> {
            AlertDialog(
                onDismissRequest = onDismiss,
                containerColor = InstrumentSurface,
                title = {
                    Text(
                        text = "Export Failed",
                        style = MaterialTheme.typography.titleLarge,
                        color = SignalCoral
                    )
                },
                text = {
                    Text(
                        text = exportState.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                },
                confirmButton = {
                    TextButton(onClick = onDismiss) {
                        Text("Close", color = TelemetryCyan)
                    }
                }
            )
        }
    }
}

private fun estimateKb(preset: ResolutionPreset, quality: Int): Int {
    val baseKb = when (preset) {
        ResolutionPreset.COMPACT_HD -> 145
        ResolutionPreset.BALANCED_HD -> 215
        ResolutionPreset.FULL_HD -> 310
    }
    return ((baseKb * (quality / 65f))).roundToInt()
}
