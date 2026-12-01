package com.example.ui.review

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.NavigateBefore
import androidx.compose.material.icons.automirrored.filled.NavigateNext
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Photo
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.SuggestionChipDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.camera.CameraHeadingMath
import com.example.data.local.ProjectEntity
import com.example.data.local.TrackPointEntity
import com.example.map.OfflineTrackCanvas
import com.example.ui.hub.ExportProgressDialog
import com.example.ui.theme.CardSurface
import com.example.ui.theme.InstrumentSurface
import com.example.ui.theme.ObsidianBg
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
import com.example.viewmodel.OsmTagPresets
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SplitReviewScreen(
    project: ProjectEntity?,
    points: List<TrackPointEntity>,
    selectedPointId: Long?,
    mapFilePath: String?,
    exportState: ExportUiState,
    statusBanner: String?,
    onConsumeStatusBanner: () -> Unit,
    onSelectPoint: (Long) -> Unit,
    onStepPoint: (Int) -> Unit,
    onSavePointNote: (Long, String) -> Unit,
    onPickMapFile: () -> Unit,
    onExportJosmZip: () -> Unit,
    onDismissExportState: () -> Unit,
    onNavigateBack: () -> Unit
) {
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(statusBanner) {
        if (!statusBanner.isNullOrBlank()) {
            snackbarHostState.showSnackbar(statusBanner)
            onConsumeStatusBanner()
        }
    }

    // Automatically select first point if none is selected yet
    val activePoint = remember(points, selectedPointId) {
        points.firstOrNull { it.id == selectedPointId } ?: points.firstOrNull()
    }
    LaunchedEffect(points, selectedPointId) {
        if (selectedPointId == null && points.isNotEmpty()) {
            onSelectPoint(points.first().id)
        }
    }

    val activeIndex = remember(points, activePoint) {
        if (activePoint == null) -1 else points.indexOfFirst { it.id == activePoint.id }
    }
    val activeCameraHeading = remember(points, activePoint, activeIndex) {
        if (activePoint == null || activeIndex < 0) {
            null
        } else {
            CameraHeadingMath.resolvePointCameraHeading(
                point = activePoint,
                previousPoint = points.getOrNull(activeIndex - 1),
                nextPoint = points.getOrNull(activeIndex + 1)
            )
        }
    }

    Scaffold(
        containerColor = ObsidianBg,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            ReviewTopBar(
                projectName = project?.name ?: "Survey Review",
                activeIndex = activeIndex,
                totalPoints = points.size,
                onBack = onNavigateBack,
                onExport = onExportJosmZip,
                canExport = points.isNotEmpty()
            )
        }
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding()
                .imePadding()
                .testTag("split_review_screen")
        ) {
            val useSideBySide = maxWidth >= 720.dp

            if (useSideBySide) {
                // Canonical List-Detail / Split side-by-side on tablets & landscape foldables
                Row(modifier = Modifier.fillMaxSize()) {
                    PhotoAnnotationPane(
                        point = activePoint,
                        cameraHeadingDegrees = activeCameraHeading,
                        canGoPrev = activeIndex > 0,
                        canGoNext = activeIndex >= 0 && activeIndex < points.lastIndex,
                        onPrev = { onStepPoint(-1) },
                        onNext = { onStepPoint(1) },
                        onSaveNote = { note ->
                            activePoint?.let { onSavePointNote(it.id, note) }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                    VerticalDivider(thickness = 2.dp, color = SubtleBorder)
                    OfflineTrackCanvas(
                        points = points,
                        selectedPointId = activePoint?.id,
                        mapFilePath = mapFilePath,
                        onSelectPoint = { pt -> onSelectPoint(pt.id) },
                        onPickMapFile = onPickMapFile,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                }
            } else {
                // Standard 50/50 Vertical Split Screen on Phones
                Column(modifier = Modifier.fillMaxSize()) {
                    // Upper Half (50%): Zoomable Photo + Telemetry Badge + Prev/Next + OSM Note Editor
                    PhotoAnnotationPane(
                        point = activePoint,
                        cameraHeadingDegrees = activeCameraHeading,
                        canGoPrev = activeIndex > 0,
                        canGoNext = activeIndex >= 0 && activeIndex < points.lastIndex,
                        onPrev = { onStepPoint(-1) },
                        onNext = { onStepPoint(1) },
                        onSaveNote = { note ->
                            activePoint?.let { onSavePointNote(it.id, note) }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    )

                    HorizontalDivider(thickness = 2.dp, color = SubtleBorder)

                    // Lower Half (50%): Interactive Offline Vector Track + Mapsforge .map Background
                    OfflineTrackCanvas(
                        points = points,
                        selectedPointId = activePoint?.id,
                        mapFilePath = mapFilePath,
                        onSelectPoint = { pt -> onSelectPoint(pt.id) },
                        onPickMapFile = onPickMapFile,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    )
                }
            }
        }
    }

    ExportProgressDialog(
        exportState = exportState,
        onDismiss = onDismissExportState
    )
}

@Composable
private fun ReviewTopBar(
    projectName: String,
    activeIndex: Int,
    totalPoints: Int,
    onBack: () -> Unit,
    onExport: () -> Unit,
    canExport: Boolean
) {
    Surface(
        color = InstrumentSurface,
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("review_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back),
                            tint = TextPrimary
                        )
                    }
                    Column {
                        Text(
                            text = projectName,
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (totalPoints > 0 && activeIndex >= 0) {
                                "POINT ${activeIndex + 1} OF $totalPoints"
                            } else {
                                "0 POINTS"
                            },
                            style = TelemetryMonoSmall,
                            color = TelemetryCyan
                        )
                    }
                }

                Surface(
                    onClick = onExport,
                    enabled = canExport,
                    color = if (canExport) WaypointAmberContainer else CardSurface,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .padding(end = 6.dp)
                        .border(
                            1.dp,
                            if (canExport) WaypointAmber else SubtleBorder,
                            RoundedCornerShape(10.dp)
                        )
                        .testTag("review_export_josm_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Archive,
                            contentDescription = stringResource(R.string.action_export_josm),
                            tint = if (canExport) WaypointAmber else TextMuted,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "JOSM ZIP",
                            style = TelemetryMonoSmall,
                            color = if (canExport) WaypointAmber else TextMuted
                        )
                    }
                }
            }
            HorizontalDivider(color = SubtleBorder)
        }
    }
}

@Composable
private fun PhotoAnnotationPane(
    point: TrackPointEntity?,
    cameraHeadingDegrees: Float?,
    canGoPrev: Boolean,
    canGoNext: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onSaveNote: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var scale by remember(point?.id) { mutableFloatStateOf(1f) }
    var panOffset by remember(point?.id) { mutableStateOf(Offset.Zero) }
    var isEditingNote by remember(point?.id) { mutableStateOf(false) }
    var draftNote by remember(point?.id, point?.noteText) { mutableStateOf(point?.noteText.orEmpty()) }

    Box(
        modifier = modifier
            .background(Color(0xFF070A0E))
            .clipToBounds()
            .testTag("photo_inspector_pane")
    ) {
        if (point == null) {
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Photo,
                    contentDescription = null,
                    tint = TextMuted,
                    modifier = Modifier.size(40.dp)
                )
                Text(
                    text = "No captured photos in this project",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextMuted
                )
            }
            return@Box
        }

        // 1. Pinch-to-Zoom & Pan Photo Viewer
        val imageFile = remember(point.imageFilePath) { File(point.imageFilePath) }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(point.id) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val nextScale = (scale * zoom).coerceIn(1f, 5f)
                        scale = nextScale
                        panOffset = if (nextScale <= 1.01f) {
                            Offset.Zero
                        } else {
                            val maxPanX = (size.width * (nextScale - 1f)) / 2f
                            val maxPanY = (size.height * (nextScale - 1f)) / 2f
                            Offset(
                                x = (panOffset.x + pan.x).coerceIn(-maxPanX, maxPanX),
                                y = (panOffset.y + pan.y).coerceIn(-maxPanY, maxPanY)
                            )
                        }
                    }
                }
                .pointerInput(point.id) {
                    detectTapGestures(
                        onDoubleTap = {
                            if (scale > 1.05f) {
                                scale = 1f
                                panOffset = Offset.Zero
                            } else {
                                scale = 2.5f
                            }
                        }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            AsyncImage(
                model = imageFile,
                contentDescription = "Roadside photo for point ${point.sequenceNumber}",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(
                        scaleX = scale,
                        scaleY = scale,
                        translationX = panOffset.x,
                        translationY = panOffset.y
                    )
            )
        }

        // 2. Top Overlay Badge: Point Number, Coordinates, Timestamp, Speed/Bearing
        val formattedTime = remember(point.timestamp) {
            SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(point.timestamp))
        }
        Surface(
            color = ObsidianBg.copy(alpha = 0.82f),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(10.dp)
                .border(1.dp, SubtleBorder, RoundedCornerShape(10.dp))
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    color = if (point.noteText.isNotBlank()) WaypointAmber else TelemetryCyan,
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        text = "#${point.sequenceNumber}",
                        style = TelemetryMonoMedium,
                        color = ObsidianBg,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
                Column {
                    Text(
                        text = String.format(
                            Locale.US,
                            "%.6f, %.6f",
                            point.latitude,
                            point.longitude
                        ),
                        style = TelemetryMonoSmall,
                        color = TextPrimary
                    )
                    val headingText = cameraHeadingDegrees?.let {
                        "CAM ${CameraHeadingMath.formatHeadingBadge(it)}"
                    } ?: String.format(Locale.US, "%.0f°", point.bearing)
                    Text(
                        text = String.format(
                            Locale.US,
                            "%s • %.1f km/h • %s",
                            formattedTime,
                            point.speed * 3.6f,
                            headingText
                        ),
                        style = TelemetryMonoSmall,
                        color = TextSecondary
                    )
                }
            }
        }

        // Zoom Indicator Badge (top right when zoomed)
        if (scale > 1.05f) {
            Surface(
                color = ObsidianBg.copy(alpha = 0.8f),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp)
            ) {
                Text(
                    text = String.format(Locale.US, "%.1fx", scale),
                    style = TelemetryMonoSmall,
                    color = TelemetryCyan,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }

        // 3. Left / Right Quick Previous & Next Navigation Buttons
        if (!isEditingNote) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = ObsidianBg.copy(alpha = if (canGoPrev) 0.78f else 0.35f),
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 8.dp)
                    .size(48.dp)
                    .border(1.dp, SubtleBorder.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
            ) {
                IconButton(
                    onClick = onPrev,
                    enabled = canGoPrev,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("previous_point_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.NavigateBefore,
                        contentDescription = stringResource(R.string.action_previous_point),
                        tint = if (canGoPrev) TextPrimary else TextMuted
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = ObsidianBg.copy(alpha = if (canGoNext) 0.78f else 0.35f),
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 8.dp)
                    .size(48.dp)
                    .border(1.dp, SubtleBorder.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
            ) {
                IconButton(
                    onClick = onNext,
                    enabled = canGoNext,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("next_point_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.NavigateNext,
                        contentDescription = stringResource(R.string.action_next_point),
                        tint = if (canGoNext) TextPrimary else TextMuted
                    )
                }
            }
        }

        // 4. Bottom Inline Note Display OR Expandable OSM Note & Preset Chip Editor
        Surface(
            color = InstrumentSurface.copy(alpha = 0.95f),
            shape = RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .border(
                    width = 1.dp,
                    color = if (point.noteText.isNotBlank() || isEditingNote) WaypointAmber.copy(alpha = 0.6f) else SubtleBorder,
                    shape = RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp)
                )
        ) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                if (!isEditingNote) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Default.EditNote,
                                contentDescription = null,
                                tint = if (point.noteText.isNotBlank()) WaypointAmber else TextMuted,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = point.noteText.ifBlank { "Add OSM tags or roadside note for #${point.sequenceNumber}..." },
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (point.noteText.isNotBlank()) WaypointAmber else TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Surface(
                            onClick = { isEditingNote = true },
                            color = if (point.noteText.isNotBlank()) WaypointAmberContainer else TelemetryCyanContainer,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.testTag("open_note_editor_button")
                        ) {
                            Text(
                                text = if (point.noteText.isNotBlank()) "Edit Tag" else "Add Note",
                                style = TelemetryMonoSmall,
                                color = if (point.noteText.isNotBlank()) WaypointAmber else TelemetryCyan,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                            )
                        }
                    }
                }

                AnimatedVisibility(visible = isEditingNote) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        // Quick-Tap OSM Tag Preset Chips
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            OsmTagPresets.defaultPresets.forEach { preset ->
                                val alreadyIncluded = draftNote.contains(preset.tag, ignoreCase = true)
                                SuggestionChip(
                                    onClick = {
                                        draftNote = toggleOsmTag(draftNote, preset.tag)
                                    },
                                    label = {
                                        Text(
                                            text = preset.tag,
                                            style = TelemetryMonoSmall
                                        )
                                    },
                                    colors = SuggestionChipDefaults.suggestionChipColors(
                                        containerColor = if (alreadyIncluded) WaypointAmberContainer else CardSurface,
                                        labelColor = if (alreadyIncluded) WaypointAmber else TextPrimary
                                    ),
                                    border = androidx.compose.foundation.BorderStroke(
                                        1.dp,
                                        if (alreadyIncluded) WaypointAmber else SubtleBorder
                                    ),
                                    modifier = Modifier.testTag("osm_chip_${preset.tag}")
                                )
                            }
                        }

                        // Free-form Note Input + Save/Cancel Row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = draftNote,
                                onValueChange = { draftNote = it },
                                placeholder = {
                                    Text(
                                        text = "e.g. maxspeed=50; shop=bakery; crosswalk faded",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextMuted
                                    )
                                },
                                singleLine = true,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = WaypointAmber,
                                    unfocusedBorderColor = SubtleBorder,
                                    focusedTextColor = TextPrimary,
                                    unfocusedTextColor = TextPrimary
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("point_note_input")
                            )

                            IconButton(
                                onClick = {
                                    draftNote = point.noteText
                                    isEditingNote = false
                                },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = stringResource(R.string.action_cancel),
                                    tint = TextSecondary
                                )
                            }

                            Button(
                                onClick = {
                                    onSaveNote(draftNote)
                                    isEditingNote = false
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = WaypointAmber,
                                    contentColor = ObsidianBg
                                ),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("save_point_note_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = stringResource(R.string.action_save),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun toggleOsmTag(currentText: String, tag: String): String {
    val tokens = currentText
        .split(";")
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .toMutableList()

    val existingIndex = tokens.indexOfFirst { it.equals(tag, ignoreCase = true) }
    if (existingIndex >= 0) {
        tokens.removeAt(existingIndex)
    } else {
        tokens.add(tag)
    }
    return tokens.joinToString("; ")
}
