package com.example.map

import android.graphics.Paint
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.camera.CameraHeadingMath
import com.example.data.local.TrackPointEntity
import com.example.ui.theme.CardSurface
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SignalCoral
import com.example.ui.theme.SignalCoralContainer
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.TelemetryCyan
import com.example.ui.theme.TelemetryMonoSmall
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WaypointAmber
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

private const val EARTH_CIRCUMFERENCE_METERS = 40_075_016.686

@Composable
fun OfflineTrackCanvas(
    points: List<TrackPointEntity>,
    selectedPointId: Long?,
    mapFilePath: String?,
    onSelectPoint: (TrackPointEntity) -> Unit,
    onPickMapFile: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val baseTileSizePx = remember(density) { with(density) { 256.dp.toPx().toDouble() } }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    var tileRevision by remember { mutableIntStateOf(0) }

    val mapsforgeRenderer = remember(mapFilePath) {
        mapFilePath?.let { path ->
            MapsforgeTileRenderer(
                filePath = path,
                onViewportUpdated = {
                    mainHandler.post { tileRevision++ }
                }
            )
        }
    }
    DisposableEffect(mapsforgeRenderer) {
        onDispose { mapsforgeRenderer?.close() }
    }

    var showMapBackground by remember(mapFilePath) {
        mutableStateOf(mapsforgeRenderer?.isAvailable == true)
    }

    var canvasSize by remember { mutableStateOf(IntSize.Zero) }

    // Camera state in normalized Web-Mercator world coordinates [0..1]
    var centerWorldX by remember { mutableDoubleStateOf(0.5) }
    var centerWorldY by remember { mutableDoubleStateOf(0.5) }
    var zoomLevel by remember { mutableFloatStateOf(16.0f) }
    var hasFittedToPoints by remember { mutableStateOf(false) }
    var hasInitializedViewport by remember { mutableStateOf(false) }

    val projectedPoints = remember(points) {
        points.map { pt ->
            Triple(
                pt,
                WebMercatorMath.lonToWorldX(pt.longitude),
                WebMercatorMath.latToWorldY(pt.latitude)
            )
        }
    }

    val pointHeadings = remember(points) {
        buildMap<Long, Float?> {
            points.forEachIndexed { idx, pt ->
                put(
                    pt.id,
                    CameraHeadingMath.resolvePointCameraHeading(
                        point = pt,
                        previousPoint = points.getOrNull(idx - 1),
                        nextPoint = points.getOrNull(idx + 1)
                    )
                )
            }
        }
    }

    fun fitToMapFileBounds(): Boolean {
        val bbox = mapsforgeRenderer?.info?.boundingBox ?: return false
        if (canvasSize.width <= 0 || canvasSize.height <= 0) return false
        val minX = WebMercatorMath.lonToWorldX(bbox.minLongitude)
        val maxX = WebMercatorMath.lonToWorldX(bbox.maxLongitude)
        val maxY = WebMercatorMath.latToWorldY(bbox.minLatitude)
        val minY = WebMercatorMath.latToWorldY(bbox.maxLatitude)
        centerWorldX = (minX + maxX) / 2.0
        centerWorldY = (minY + maxY) / 2.0
        val spanX = max(abs(maxX - minX), 1e-6)
        val spanY = max(abs(maxY - minY), 1e-6)
        val zoomX = log2((canvasSize.width * 0.8) / (spanX * baseTileSizePx))
        val zoomY = log2((canvasSize.height * 0.8) / (spanY * baseTileSizePx))
        zoomLevel = min(zoomX, zoomY).toFloat().coerceIn(3f, 18f)
        return true
    }

    fun fitAllPoints() {
        if (canvasSize.width <= 0 || canvasSize.height <= 0) return
        val validPoints = projectedPoints.filter { (pt, _, _) ->
            !(abs(pt.latitude) < 1e-6 && abs(pt.longitude) < 1e-6)
        }
        val targets = validPoints.ifEmpty { projectedPoints }
        if (targets.isEmpty()) {
            fitToMapFileBounds()
            return
        }

        val minX = targets.minOf { it.second }
        val maxX = targets.maxOf { it.second }
        val minY = targets.minOf { it.third }
        val maxY = targets.maxOf { it.third }

        centerWorldX = (minX + maxX) / 2.0
        centerWorldY = (minY + maxY) / 2.0

        val spanX = max(maxX - minX, 1e-6)
        val spanY = max(maxY - minY, 1e-6)
        val usableW = canvasSize.width * 0.72
        val usableH = canvasSize.height * 0.72
        val zoomX = log2(usableW / (spanX * baseTileSizePx))
        val zoomY = log2(usableH / (spanY * baseTileSizePx))
        val fitted = min(zoomX, zoomY).toFloat()
        zoomLevel = if (targets.size == 1) 17.0f else fitted.coerceIn(3f, 18.5f)
    }

    // Initial auto-fit once points/mapFile and canvas size are ready.
    // Re-fits cleanly once Room emits real track points so initial empty emission never traps zoom at region scale.
    LaunchedEffect(projectedPoints.size, canvasSize, mapFilePath) {
        if (canvasSize.width > 0 && canvasSize.height > 0) {
            if (projectedPoints.isNotEmpty() && !hasFittedToPoints) {
                fitAllPoints()
                hasFittedToPoints = true
                hasInitializedViewport = true
            } else if (!hasInitializedViewport && fitToMapFileBounds()) {
                hasInitializedViewport = true
            }
        }
    }

    // Smoothly recenter on newly selected point when navigating from upper photo pane
    LaunchedEffect(selectedPointId, hasFittedToPoints) {
        if (selectedPointId != null && hasFittedToPoints) {
            val match = projectedPoints.firstOrNull { it.first.id == selectedPointId }
            if (match != null) {
                centerWorldX = match.second
                centerWorldY = match.third
            }
        }
    }

    // Compute exact visible tile bounds outside DrawScope and trigger conflated atomic batch rendering
    val visibleTileBounds = remember(
        centerWorldX,
        centerWorldY,
        zoomLevel,
        canvasSize,
        baseTileSizePx,
        hasInitializedViewport
    ) {
        if (!hasInitializedViewport || canvasSize.width <= 0 || canvasSize.height <= 0) {
            null
        } else {
            val requestedZoom = floor(zoomLevel + 0.35f).toInt().coerceIn(
                MapsforgeTileRenderer.MIN_RENDER_ZOOM,
                MapsforgeTileRenderer.MAX_RENDER_ZOOM
            )
            val worldScalePx = baseTileSizePx * 2.0.pow(zoomLevel.toDouble())
            val tileCount = 1 shl requestedZoom
            val halfW = canvasSize.width / 2.0
            val halfH = canvasSize.height / 2.0

            val leftWorld = centerWorldX - halfW / worldScalePx
            val rightWorld = centerWorldX + halfW / worldScalePx
            val topWorld = centerWorldY - halfH / worldScalePx
            val bottomWorld = centerWorldY + halfH / worldScalePx

            ViewportTileBounds(
                zoom = requestedZoom,
                minTx = WebMercatorMath.worldToTileCoord(leftWorld, requestedZoom).coerceIn(0, tileCount - 1),
                maxTx = WebMercatorMath.worldToTileCoord(rightWorld, requestedZoom).coerceIn(0, tileCount - 1),
                minTy = WebMercatorMath.worldToTileCoord(topWorld, requestedZoom).coerceIn(0, tileCount - 1),
                maxTy = WebMercatorMath.worldToTileCoord(bottomWorld, requestedZoom).coerceIn(0, tileCount - 1)
            )
        }
    }

    LaunchedEffect(mapsforgeRenderer, showMapBackground, visibleTileBounds) {
        val bounds = visibleTileBounds ?: return@LaunchedEffect
        if (showMapBackground && mapsforgeRenderer?.isAvailable == true) {
            mapsforgeRenderer.requestViewport(bounds)
        }
    }

    // Gentle glare-reduction tint so bright OSMARENDER vector tiles harmonize with cyan/amber GPS markers
    val mapTintFilter = remember {
        ColorFilter.colorMatrix(
            ColorMatrix(
                floatArrayOf(
                    0.86f, 0f, 0f, 0f, -8f,
                    0f, 0.88f, 0f, 0f, -6f,
                    0f, 0f, 0.92f, 0f, -2f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        )
    }

    val labelPaint = remember {
        Paint().apply {
            isAntiAlias = true
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 26f
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            .background(ObsidianBg)
            .onSizeChanged { canvasSize = it }
            .testTag("offline_track_canvas")
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .clipToBounds()
                .pointerInput(baseTileSizePx) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val nextZoom = (zoomLevel + log2(zoom.coerceAtLeast(0.01f)))
                            .coerceIn(2.0f, 20.5f)
                        val worldScalePx = baseTileSizePx * 2.0.pow(nextZoom.toDouble())
                        centerWorldX = (centerWorldX - pan.x / worldScalePx).coerceIn(0.0, 1.0)
                        centerWorldY = (centerWorldY - pan.y / worldScalePx).coerceIn(0.0, 1.0)
                        zoomLevel = nextZoom
                    }
                }
                .pointerInput(projectedPoints, centerWorldX, centerWorldY, zoomLevel, canvasSize, baseTileSizePx) {
                    detectTapGestures { tapOffset ->
                        if (projectedPoints.isEmpty()) return@detectTapGestures
                        val worldScalePx = baseTileSizePx * 2.0.pow(zoomLevel.toDouble())
                        val halfW = size.width / 2f
                        val halfH = size.height / 2f

                        var nearestPoint: TrackPointEntity? = null
                        var nearestDist = 64f

                        for ((pt, wx, wy) in projectedPoints) {
                            val sx = halfW + ((wx - centerWorldX) * worldScalePx).toFloat()
                            val sy = halfH + ((wy - centerWorldY) * worldScalePx).toFloat()
                            val d = hypot(tapOffset.x - sx, tapOffset.y - sy)
                            if (d < nearestDist) {
                                nearestDist = d
                                nearestPoint = pt
                            }
                        }
                        nearestPoint?.let { onSelectPoint(it) }
                    }
                }
        ) {
            // Observe tileRevision so async Mapsforge tile renders immediately repaint Canvas
            @Suppress("UNUSED_VARIABLE")
            val currentRevision = tileRevision

            val worldScalePx = baseTileSizePx * 2.0.pow(zoomLevel.toDouble())
            val halfW = size.width / 2f
            val halfH = size.height / 2f

            fun worldToScreen(wx: Double, wy: Double): Offset = Offset(
                x = halfW + ((wx - centerWorldX) * worldScalePx).toFloat(),
                y = halfH + ((wy - centerWorldY) * worldScalePx).toFloat()
            )

            // 1. Tactical coordinate grid underneath
            drawCartographicGrid()

            // 2. Offline Mapsforge `.map` background tiles (read-only cache draw pass)
            if (showMapBackground && hasInitializedViewport && mapsforgeRenderer?.isAvailable == true) {
                drawMapsforgeLayer(
                    renderer = mapsforgeRenderer,
                    centerWorldX = centerWorldX,
                    centerWorldY = centerWorldY,
                    zoomLevel = zoomLevel,
                    baseTileSizePx = baseTileSizePx,
                    colorFilter = mapTintFilter
                )
            }

            if (projectedPoints.isEmpty()) return@Canvas

            val screenCoords = projectedPoints.map { (pt, wx, wy) ->
                pt to worldToScreen(wx, wy)
            }

            // 3. GPS Track Polyline with dark contrast halo + glowing cyan core
            if (screenCoords.size >= 2) {
                val trackPath = Path().apply {
                    moveTo(screenCoords.first().second.x, screenCoords.first().second.y)
                    for (i in 1 until screenCoords.size) {
                        lineTo(screenCoords[i].second.x, screenCoords[i].second.y)
                    }
                }
                drawPath(
                    path = trackPath,
                    color = ObsidianBg.copy(alpha = 0.72f),
                    style = Stroke(width = 11f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
                drawPath(
                    path = trackPath,
                    color = TelemetryCyan.copy(alpha = 0.96f),
                    style = Stroke(width = 5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                )

                // Directional chevrons along segments
                for (i in 0 until screenCoords.size - 1) {
                    val a = screenCoords[i].second
                    val b = screenCoords[i + 1].second
                    val segLen = hypot(b.x - a.x, b.y - a.y)
                    if (segLen >= 46f) {
                        val mid = Offset((a.x + b.x) / 2f, (a.y + b.y) / 2f)
                        val angle = atan2(b.y - a.y, b.x - a.x)
                        drawChevron(mid, angle, TelemetryCyan)
                    }
                }
            }

            // 4. Draw waypoint markers + camera-facing directional arrows (unselected first, selected on top)
            val showDenseLabels = screenCoords.size <= 35 || zoomLevel >= 16.0f
            for ((pt, pos) in screenCoords) {
                if (pt.id == selectedPointId) continue
                if (pos.x < -70f || pos.x > size.width + 70f || pos.y < -70f || pos.y > size.height + 70f) {
                    continue
                }
                val hasNote = pt.noteText.isNotBlank()
                val fillColor = if (hasNote) WaypointAmber else Color(0xFF131B26)
                val borderColor = if (hasNote) Color(0xFFFDE68A) else TelemetryCyan
                val arrowColor = if (hasNote) WaypointAmber else TelemetryCyan
                val radius = if (hasNote) 16f else 13f

                // Camera-facing directional arrow emerging from this numbered point
                pointHeadings[pt.id]?.let { headingDeg ->
                    drawCameraDirectionArrow(
                        origin = pos,
                        azimuthDegrees = headingDeg,
                        markerRadius = radius,
                        shaftLength = 11f,
                        headLength = 12f,
                        headHalfWidth = 6.5f,
                        color = arrowColor
                    )
                }

                drawCircle(color = fillColor, radius = radius, center = pos)
                drawCircle(
                    color = borderColor,
                    radius = radius,
                    center = pos,
                    style = Stroke(width = 3f)
                )

                if (showDenseLabels || hasNote) {
                    labelPaint.textSize = if (hasNote) 20f else 18f
                    labelPaint.color = if (hasNote) ObsidianBg.toArgb() else TextPrimary.toArgb()
                    drawContext.canvas.nativeCanvas.drawText(
                        pt.sequenceNumber.toString(),
                        pos.x,
                        pos.y + 6.5f,
                        labelPaint
                    )
                }
            }

            // 5. Draw Selected Point 60° Camera FOV Cone + Prominent Arrow + Reticle on top
            val selectedEntry = screenCoords.firstOrNull { it.first.id == selectedPointId }
            if (selectedEntry != null) {
                val (pt, pos) = selectedEntry
                val hasNote = pt.noteText.isNotBlank()
                val ringColor = if (hasNote) WaypointAmber else TelemetryCyan

                pointHeadings[pt.id]?.let { headingDeg ->
                    drawSelectedCameraFovCone(
                        origin = pos,
                        azimuthDegrees = headingDeg,
                        color = ringColor,
                        coneRadius = 116f,
                        fovDegrees = 60f
                    )
                    drawCameraDirectionArrow(
                        origin = pos,
                        azimuthDegrees = headingDeg,
                        markerRadius = 23f,
                        shaftLength = 15f,
                        headLength = 16f,
                        headHalfWidth = 8.5f,
                        color = ringColor
                    )
                }

                drawCircle(color = ObsidianBg.copy(alpha = 0.55f), radius = 36f, center = pos)
                drawCircle(color = ringColor.copy(alpha = 0.28f), radius = 32f, center = pos)
                drawCircle(color = ringColor, radius = 24f, center = pos, style = Stroke(width = 3.5f))
                drawCircle(color = ringColor, radius = 18f, center = pos)
                labelPaint.textSize = 23f
                labelPaint.color = ObsidianBg.toArgb()
                drawContext.canvas.nativeCanvas.drawText(
                    pt.sequenceNumber.toString(),
                    pos.x,
                    pos.y + 8f,
                    labelPaint
                )
            }
        }

        // Top-left Legend + Mapsforge .map Layer Toggle + Load .map Button
        Column(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = CardSurface.copy(alpha = 0.92f),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.border(1.dp, SubtleBorder, RoundedCornerShape(8.dp))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        LegendDot(color = TelemetryCyan, label = "Point")
                        LegendDot(color = WaypointAmber, label = "Tagged")
                    }
                }

                if (mapsforgeRenderer?.isAvailable == true) {
                    Surface(
                        onClick = { showMapBackground = !showMapBackground },
                        color = if (showMapBackground) TelemetryCyan.copy(alpha = 0.18f) else CardSurface.copy(alpha = 0.92f),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .border(
                                1.dp,
                                if (showMapBackground) TelemetryCyan else SubtleBorder,
                                RoundedCornerShape(8.dp)
                            )
                            .testTag("toggle_map_layer_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Layers,
                                contentDescription = "Toggle offline .map layer",
                                tint = if (showMapBackground) TelemetryCyan else TextSecondary,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = if (showMapBackground) ".map ON" else "Grid",
                                style = TelemetryMonoSmall,
                                color = if (showMapBackground) TelemetryCyan else TextSecondary
                            )
                        }
                    }
                }

                if (onPickMapFile != null) {
                    Surface(
                        onClick = onPickMapFile,
                        color = CardSurface.copy(alpha = 0.92f),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .border(1.dp, SubtleBorder, RoundedCornerShape(8.dp))
                            .testTag("review_load_map_file_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.FolderOpen,
                                contentDescription = "Load offline Mapsforge .map file",
                                tint = WaypointAmber,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = if (mapsforgeRenderer?.isAvailable == true) "Change .map" else "Load .map",
                                style = TelemetryMonoSmall,
                                color = TextPrimary
                            )
                        }
                    }
                }
            }

            // Show clear diagnostic badge if an invalid .map file was loaded
            val mapError = mapsforgeRenderer?.info?.errorMessage
            if (mapFilePath != null && !mapError.isNullOrBlank()) {
                Surface(
                    color = SignalCoralContainer.copy(alpha = 0.92f),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.border(1.dp, SignalCoral, RoundedCornerShape(8.dp))
                ) {
                    Text(
                        text = mapError,
                        style = TelemetryMonoSmall,
                        color = SignalCoral,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
        }

        // Bottom-left Metric Scale Bar
        val metersPerPx = remember(centerWorldY, zoomLevel, baseTileSizePx) {
            val latRad = Math.toRadians(WebMercatorMath.worldYToLat(centerWorldY))
            (EARTH_CIRCUMFERENCE_METERS * cos(latRad)) / (baseTileSizePx * 2.0.pow(zoomLevel.toDouble()))
        }
        val scaleBarMeters = (metersPerPx * 110.0).coerceAtLeast(1.0)
        val scaleLabel = if (scaleBarMeters >= 1000.0) {
            String.format(Locale.US, "%.2f km", scaleBarMeters / 1000.0)
        } else {
            String.format(Locale.US, "%.0f m", scaleBarMeters)
        }

        Surface(
            color = CardSurface.copy(alpha = 0.88f),
            shape = RoundedCornerShape(6.dp),
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(10.dp)
                .border(1.dp, SubtleBorder, RoundedCornerShape(6.dp))
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(height = 3.dp, width = 36.dp)
                        .background(TelemetryCyan)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "$scaleLabel • Z${zoomLevel.roundToInt()}",
                    style = TelemetryMonoSmall,
                    color = TextSecondary
                )
            }
        }

        // Right-side Map Controls (Zoom In, Zoom Out, Fit Track)
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            MapControlButton(
                icon = Icons.Default.Add,
                contentDescription = "Zoom in track map",
                testTag = "map_zoom_in",
                onClick = { zoomLevel = (zoomLevel + 1f).coerceAtMost(20.5f) }
            )
            MapControlButton(
                icon = Icons.Default.Remove,
                contentDescription = "Zoom out track map",
                testTag = "map_zoom_out",
                onClick = { zoomLevel = (zoomLevel - 1f).coerceAtLeast(2.0f) }
            )
            MapControlButton(
                icon = Icons.Default.CenterFocusStrong,
                contentDescription = "Fit entire GPS track",
                testTag = "map_fit_track",
                onClick = { fitAllPoints() }
            )
        }

        if (points.isEmpty()) {
            Text(
                text = "No GPS track points recorded yet",
                style = MaterialTheme.typography.bodyMedium,
                color = TextMuted,
                modifier = Modifier.align(Alignment.Center)
            )
        }
    }
}

private fun DrawScope.drawMapsforgeLayer(
    renderer: MapsforgeTileRenderer,
    centerWorldX: Double,
    centerWorldY: Double,
    zoomLevel: Float,
    baseTileSizePx: Double,
    colorFilter: ColorFilter
) {
    val requestedZoom = floor(zoomLevel + 0.35f).toInt().coerceIn(
        MapsforgeTileRenderer.MIN_RENDER_ZOOM,
        MapsforgeTileRenderer.MAX_RENDER_ZOOM
    )
    val worldScalePx = baseTileSizePx * 2.0.pow(zoomLevel.toDouble())
    val tileCount = 1 shl requestedZoom

    val halfW = size.width / 2.0
    val halfH = size.height / 2.0

    val leftWorld = centerWorldX - halfW / worldScalePx
    val rightWorld = centerWorldX + halfW / worldScalePx
    val topWorld = centerWorldY - halfH / worldScalePx
    val bottomWorld = centerWorldY + halfH / worldScalePx

    val minTx = WebMercatorMath.worldToTileCoord(leftWorld, requestedZoom).coerceIn(0, tileCount - 1)
    val maxTx = WebMercatorMath.worldToTileCoord(rightWorld, requestedZoom).coerceIn(0, tileCount - 1)
    val minTy = WebMercatorMath.worldToTileCoord(topWorld, requestedZoom).coerceIn(0, tileCount - 1)
    val maxTy = WebMercatorMath.worldToTileCoord(bottomWorld, requestedZoom).coerceIn(0, tileCount - 1)

    for (tx in minTx..maxTx) {
        for (ty in minTy..maxTy) {
            val plan = renderer.getCachedTileOrFallback(requestedZoom, tx, ty) ?: continue

            val tileWorldX = tx.toDouble() / tileCount
            val tileWorldY = ty.toDouble() / tileCount
            val dstLeft = (halfW + (tileWorldX - centerWorldX) * worldScalePx).roundToInt()
            val dstTop = (halfH + (tileWorldY - centerWorldY) * worldScalePx).roundToInt()
            val dstRight = (halfW + ((tx + 1).toDouble() / tileCount - centerWorldX) * worldScalePx).roundToInt()
            val dstBottom = (halfH + ((ty + 1).toDouble() / tileCount - centerWorldY) * worldScalePx).roundToInt()
            val dstW = (dstRight - dstLeft).coerceAtLeast(1)
            val dstH = (dstBottom - dstTop).coerceAtLeast(1)

            when (plan) {
                is CachedTileDrawPlan.Exact -> {
                    val img = plan.bitmap
                    drawImage(
                        image = img,
                        srcOffset = IntOffset.Zero,
                        srcSize = IntSize(img.width, img.height),
                        dstOffset = IntOffset(dstLeft, dstTop),
                        dstSize = IntSize(dstW, dstH),
                        colorFilter = colorFilter
                    )
                }
                is CachedTileDrawPlan.ParentCrop -> {
                    val img = plan.bitmap
                    val zoomDiff = (requestedZoom - plan.parentZoom).coerceIn(1, 10)
                    val factor = 1 shl zoomDiff
                    val subX = tx - (plan.parentX shl zoomDiff)
                    val subY = ty - (plan.parentY shl zoomDiff)
                    val srcX = ((subX.toLong() * img.width) / factor).toInt().coerceIn(0, img.width - 1)
                    val srcY = ((subY.toLong() * img.height) / factor).toInt().coerceIn(0, img.height - 1)
                    val srcEndX = (((subX + 1).toLong() * img.width) / factor).toInt().coerceIn(srcX + 1, img.width)
                    val srcEndY = (((subY + 1).toLong() * img.height) / factor).toInt().coerceIn(srcY + 1, img.height)

                    drawImage(
                        image = img,
                        srcOffset = IntOffset(srcX, srcY),
                        srcSize = IntSize(srcEndX - srcX, srcEndY - srcY),
                        dstOffset = IntOffset(dstLeft, dstTop),
                        dstSize = IntSize(dstW, dstH),
                        colorFilter = colorFilter
                    )
                }
                is CachedTileDrawPlan.ChildrenComposite -> {
                    val halfDstW = (dstW / 2).coerceAtLeast(1)
                    val halfDstH = (dstH / 2).coerceAtLeast(1)
                    for (quad in plan.quadrants) {
                        val img = quad.bitmap
                        val qLeft = if (quad.subX == 0) dstLeft else dstLeft + halfDstW
                        val qTop = if (quad.subY == 0) dstTop else dstTop + halfDstH
                        val qW = if (quad.subX == 0) halfDstW else (dstRight - qLeft).coerceAtLeast(1)
                        val qH = if (quad.subY == 0) halfDstH else (dstBottom - qTop).coerceAtLeast(1)

                        drawImage(
                            image = img,
                            srcOffset = IntOffset.Zero,
                            srcSize = IntSize(img.width, img.height),
                            dstOffset = IntOffset(qLeft, qTop),
                            dstSize = IntSize(qW, qH),
                            colorFilter = colorFilter
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(modifier = Modifier.width(5.dp))
        Text(
            text = label,
            style = TelemetryMonoSmall,
            color = TextPrimary
        )
    }
}

@Composable
private fun MapControlButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = CardSurface.copy(alpha = 0.92f),
        modifier = Modifier
            .size(48.dp)
            .border(1.dp, SubtleBorder, RoundedCornerShape(10.dp))
    ) {
        IconButton(
            onClick = onClick,
            modifier = Modifier
                .fillMaxSize()
                .testTag(testTag)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = TextPrimary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

private fun DrawScope.drawCartographicGrid() {
    val gridStep = 64f
    val minorColor = Color(0xFF16202C)
    val majorColor = Color(0xFF1E2D3D)

    var x = 0f
    var col = 0
    while (x <= size.width) {
        drawLine(
            color = if (col % 4 == 0) majorColor else minorColor,
            start = Offset(x, 0f),
            end = Offset(x, size.height),
            strokeWidth = if (col % 4 == 0) 1.5f else 1f
        )
        x += gridStep
        col++
    }

    var y = 0f
    var row = 0
    while (y <= size.height) {
        drawLine(
            color = if (row % 4 == 0) majorColor else minorColor,
            start = Offset(0f, y),
            end = Offset(size.width, y),
            strokeWidth = if (row % 4 == 0) 1.5f else 1f
        )
        y += gridStep
        row++
    }
}

private fun DrawScope.drawChevron(center: Offset, angleRad: Float, color: Color) {
    val wingLength = 9f
    val spread = 2.55f
    val left = Offset(
        x = center.x + cos(angleRad + spread) * wingLength,
        y = center.y + sin(angleRad + spread) * wingLength
    )
    val right = Offset(
        x = center.x + cos(angleRad - spread) * wingLength,
        y = center.y + sin(angleRad - spread) * wingLength
    )
    drawLine(color = color, start = left, end = center, strokeWidth = 2.8f, cap = StrokeCap.Round)
    drawLine(color = color, start = right, end = center, strokeWidth = 2.8f, cap = StrokeCap.Round)
}

/**
 * Draws a high-contrast directional arrow pointing along [azimuthDegrees] (0° = North/Up, 90° = East/Right)
 * starting at the edge of a numbered waypoint marker. Includes a dark halo for readability over bright maps.
 */
private fun DrawScope.drawCameraDirectionArrow(
    origin: Offset,
    azimuthDegrees: Float,
    markerRadius: Float,
    shaftLength: Float,
    headLength: Float,
    headHalfWidth: Float,
    color: Color
) {
    val rad = Math.toRadians(azimuthDegrees.toDouble())
    val ux = sin(rad).toFloat()
    val uy = -cos(rad).toFloat()
    val px = -uy
    val py = ux

    val start = Offset(
        x = origin.x + ux * (markerRadius - 1f),
        y = origin.y + uy * (markerRadius - 1f)
    )
    val headBaseDist = markerRadius + shaftLength
    val headBase = Offset(
        x = origin.x + ux * headBaseDist,
        y = origin.y + uy * headBaseDist
    )
    val tip = Offset(
        x = origin.x + ux * (headBaseDist + headLength),
        y = origin.y + uy * (headBaseDist + headLength)
    )
    // Slightly swept-back wings for crisp tactical pointer silhouette
    val wingBack = headBaseDist - 2.2f
    val leftWing = Offset(
        x = origin.x + ux * wingBack + px * headHalfWidth,
        y = origin.y + uy * wingBack + py * headHalfWidth
    )
    val rightWing = Offset(
        x = origin.x + ux * wingBack - px * headHalfWidth,
        y = origin.y + uy * wingBack - py * headHalfWidth
    )

    val arrowHeadPath = Path().apply {
        moveTo(tip.x, tip.y)
        lineTo(leftWing.x, leftWing.y)
        lineTo(headBase.x, headBase.y)
        lineTo(rightWing.x, rightWing.y)
        close()
    }

    // Dark obsidian contrast halo (keeps arrows crisp over light Mapsforge roads & polygons)
    drawLine(
        color = ObsidianBg.copy(alpha = 0.88f),
        start = start,
        end = headBase,
        strokeWidth = 6.5f,
        cap = StrokeCap.Round
    )
    drawPath(
        path = arrowHeadPath,
        color = ObsidianBg.copy(alpha = 0.88f),
        style = Stroke(width = 4.5f, join = StrokeJoin.Round)
    )

    // Colored arrow shaft & filled arrowhead
    drawLine(
        color = color,
        start = start,
        end = headBase,
        strokeWidth = 3.2f,
        cap = StrokeCap.Round
    )
    drawPath(
        path = arrowHeadPath,
        color = color,
        style = Fill
    )
}

/**
 * Draws a translucent radial-gradient camera Field-of-View cone (~60° horizontal primary lens spread)
 * centered on [azimuthDegrees] (0° = North/Up, 90° = East/Right) for the currently selected waypoint.
 */
private fun DrawScope.drawSelectedCameraFovCone(
    origin: Offset,
    azimuthDegrees: Float,
    color: Color,
    coneRadius: Float,
    fovDegrees: Float
) {
    val halfFov = fovDegrees / 2f
    // Compose drawArc uses 0° = East (3 o'clock), increasing clockwise -> subtract 90° from North-up azimuth
    val startAngle = azimuthDegrees - 90f - halfFov
    val topLeft = Offset(origin.x - coneRadius, origin.y - coneRadius)
    val arcSize = Size(coneRadius * 2f, coneRadius * 2f)

    // Translucent radial cone gradient fading cleanly outward
    drawArc(
        brush = Brush.radialGradient(
            colors = listOf(
                color.copy(alpha = 0.44f),
                color.copy(alpha = 0.18f),
                color.copy(alpha = 0.0f)
            ),
            center = origin,
            radius = coneRadius
        ),
        startAngle = startAngle,
        sweepAngle = fovDegrees,
        useCenter = true,
        topLeft = topLeft,
        size = arcSize
    )

    // Subtle left & right FOV boundary rays for sharp optical framing over bright basemaps
    val leftRayRad = Math.toRadians((azimuthDegrees - halfFov).toDouble())
    val rightRayRad = Math.toRadians((azimuthDegrees + halfFov).toDouble())
    val leftEnd = Offset(
        x = origin.x + sin(leftRayRad).toFloat() * (coneRadius * 0.92f),
        y = origin.y - cos(leftRayRad).toFloat() * (coneRadius * 0.92f)
    )
    val rightEnd = Offset(
        x = origin.x + sin(rightRayRad).toFloat() * (coneRadius * 0.92f),
        y = origin.y - cos(rightRayRad).toFloat() * (coneRadius * 0.92f)
    )
    drawLine(
        color = ObsidianBg.copy(alpha = 0.55f),
        start = origin,
        end = leftEnd,
        strokeWidth = 3.5f,
        cap = StrokeCap.Round
    )
    drawLine(
        color = ObsidianBg.copy(alpha = 0.55f),
        start = origin,
        end = rightEnd,
        strokeWidth = 3.5f,
        cap = StrokeCap.Round
    )
    drawLine(
        color = color.copy(alpha = 0.68f),
        start = origin,
        end = leftEnd,
        strokeWidth = 1.8f,
        cap = StrokeCap.Round
    )
    drawLine(
        color = color.copy(alpha = 0.68f),
        start = origin,
        end = rightEnd,
        strokeWidth = 1.8f,
        cap = StrokeCap.Round
    )
}
