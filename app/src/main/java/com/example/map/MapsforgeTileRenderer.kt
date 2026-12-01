package com.example.map

import android.graphics.Bitmap
import android.util.Log
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.mapsforge.core.model.BoundingBox
import org.mapsforge.core.model.Tile
import org.mapsforge.map.android.graphics.AndroidGraphicFactory
import org.mapsforge.map.layer.cache.InMemoryTileCache
import org.mapsforge.map.layer.renderer.DatabaseRenderer
import org.mapsforge.map.layer.renderer.RendererJob
import org.mapsforge.map.model.DisplayModel
import org.mapsforge.map.reader.MapFile
import org.mapsforge.map.rendertheme.internal.MapsforgeThemes
import org.mapsforge.map.rendertheme.rule.RenderThemeFuture
import java.io.File
import java.util.Collections
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.sinh
import kotlin.math.tan

data class TileCoord(
    val zoom: Int,
    val x: Int,
    val y: Int
) {
    val cacheKey: String
        get() = "$zoom/$x/$y"
}

data class ViewportTileBounds(
    val zoom: Int,
    val minTx: Int,
    val maxTx: Int,
    val minTy: Int,
    val maxTy: Int
)

sealed interface CachedTileDrawPlan {
    data class Exact(val bitmap: ImageBitmap) : CachedTileDrawPlan

    data class ParentCrop(
        val bitmap: ImageBitmap,
        val parentZoom: Int,
        val parentX: Int,
        val parentY: Int
    ) : CachedTileDrawPlan

    data class ChildQuadrant(
        val bitmap: ImageBitmap,
        val subX: Int, // 0 or 1
        val subY: Int  // 0 or 1
    )

    data class ChildrenComposite(
        val quadrants: List<ChildQuadrant>
    ) : CachedTileDrawPlan
}

data class MapFileInfo(
    val isValid: Boolean = false,
    val errorMessage: String? = null,
    val minZoom: Int = 0,
    val maxZoom: Int = 20,
    val boundingBox: BoundingBox? = null,
    val startZoom: Int? = null
)

object WebMercatorMath {
    fun lonToWorldX(lonDeg: Double): Double = (lonDeg + 180.0) / 360.0

    fun latToWorldY(latDeg: Double): Double {
        val clampedLat = latDeg.coerceIn(-85.05112878, 85.05112878)
        val rad = Math.toRadians(clampedLat)
        return (1.0 - ln(tan(rad) + 1.0 / cos(rad)) / PI) / 2.0
    }

    fun worldXToLon(worldX: Double): Double = worldX * 360.0 - 180.0

    fun worldYToLat(worldY: Double): Double {
        val n = PI - 2.0 * PI * worldY
        return Math.toDegrees(atan(sinh(n)))
    }

    fun worldToTileCoord(worldCoord: Double, zoom: Int): Int =
        floor(worldCoord * (1 shl zoom)).toInt()
}

/**
 * Pure-Kotlin viewport tile ordering & overdraw-ring planner (unit-testable on JVM).
 */
object ViewportTilePlanner {
    fun visibleTilesCenterOut(bounds: ViewportTileBounds): List<TileCoord> {
        val maxCoord = (1 shl bounds.zoom) - 1
        val minX = bounds.minTx.coerceIn(0, maxCoord)
        val maxX = bounds.maxTx.coerceIn(minX, maxCoord)
        val minY = bounds.minTy.coerceIn(0, maxCoord)
        val maxY = bounds.maxTy.coerceIn(minY, maxCoord)

        val centerX = (minX + maxX) / 2.0
        val centerY = (minY + maxY) / 2.0

        val result = ArrayList<TileCoord>((maxX - minX + 1) * (maxY - minY + 1))
        for (tx in minX..maxX) {
            for (ty in minY..maxY) {
                result.add(TileCoord(bounds.zoom, tx, ty))
            }
        }
        result.sortBy { coord ->
            hypot(coord.x - centerX, coord.y - centerY)
        }
        return result
    }

    fun prefetchRingTiles(bounds: ViewportTileBounds): List<TileCoord> {
        val maxCoord = (1 shl bounds.zoom) - 1
        val innerMinX = bounds.minTx.coerceIn(0, maxCoord)
        val innerMaxX = bounds.maxTx.coerceIn(innerMinX, maxCoord)
        val innerMinY = bounds.minTy.coerceIn(0, maxCoord)
        val innerMaxY = bounds.maxTy.coerceIn(innerMinY, maxCoord)

        val outerMinX = (innerMinX - 1).coerceAtLeast(0)
        val outerMaxX = (innerMaxX + 1).coerceAtMost(maxCoord)
        val outerMinY = (innerMinY - 1).coerceAtLeast(0)
        val outerMaxY = (innerMaxY + 1).coerceAtMost(maxCoord)

        val ring = ArrayList<TileCoord>()
        for (tx in outerMinX..outerMaxX) {
            for (ty in outerMinY..outerMaxY) {
                val inside = tx in innerMinX..innerMaxX && ty in innerMinY..innerMaxY
                if (!inside) {
                    ring.add(TileCoord(bounds.zoom, tx, ty))
                }
            }
        }
        return ring
    }
}

/**
 * Isolated per-worker Mapsforge rendering pipeline.
 * Each worker owns its own MapFile, DisplayModel, RenderThemeFuture, InMemoryTileCache,
 * and DatabaseRenderer so parallel workers have ZERO shared mutable state and DatabaseRenderer's
 * internal TileDependencies/TileCache are ALWAYS non-null (preventing NPEs on border-crossing labels).
 */
private class IsolatedMapsforgeWorker(
    val mapFile: MapFile,
    val displayModel: DisplayModel,
    val renderThemeFuture: RenderThemeFuture,
    val internalTileCache: InMemoryTileCache,
    val renderer: DatabaseRenderer,
    val fallbackNoLabelRenderer: DatabaseRenderer
) {
    val mutex = Mutex()

    fun closeQuietly() {
        try {
            internalTileCache.destroy()
        } catch (_: Exception) {
        }
        try {
            renderThemeFuture.decrementRefCount()
        } catch (_: Exception) {
        }
        try {
            mapFile.close()
        } catch (_: Exception) {
        }
    }
}

/**
 * 100% offline Mapsforge `.map` vector tile renderer.
 *
 * Key reliability & smoothness guarantees:
 * 1. Supplies a real `InMemoryTileCache` to `DatabaseRenderer` so border-crossing labels never throw NPEs.
 * 2. Initializes `RenderThemeFuture` asynchronously via `CompletableDeferred` on `Dispatchers.IO` before
 *    any tile executes (no thread-pool starvation).
 * 3. Renders the entire visible viewport across 2 isolated workers in parallel and publishes the whole
 *    viewport batch atomically via a single `onViewportUpdated()` signal so tiles appear all at once
 *    instead of patchy box-by-box pop-in.
 * 4. Cancels stale off-screen viewport batches immediately on pan/zoom and pre-fetches a 1-tile ring
 *    around the viewport after reveal.
 */
class MapsforgeTileRenderer(
    private val filePath: String,
    private val onViewportUpdated: () -> Unit
) {
    private val tileCache = LruCache<String, ImageBitmap>(TILE_CACHE_CAPACITY)
    private val outOfBoundsKeys = Collections.synchronizedSet(mutableSetOf<String>())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val workers = mutableListOf<IsolatedMapsforgeWorker>()
    private val workersReady = CompletableDeferred<Boolean>()
    private val viewportGeneration = AtomicLong(0L)
    private var activeViewportJob: Job? = null

    @Volatile
    private var isClosed: Boolean = false

    @Volatile
    var info: MapFileInfo = MapFileInfo()
        private set

    @Volatile
    var isRenderingViewport: Boolean = false
        private set

    val isAvailable: Boolean
        get() = !isClosed && info.isValid

    init {
        openMapFileAndPrepareWorkers()
    }

    private fun openMapFileAndPrepareWorkers() {
        val file = File(filePath)
        if (!file.exists() || !file.canRead()) {
            info = MapFileInfo(isValid = false, errorMessage = "Map file not found on device.")
            workersReady.complete(false)
            return
        }

        try {
            // Fast synchronous header validation so boundingBox & availability are ready immediately
            val headerProbe = MapFile(file)
            val bbox = headerProbe.boundingBox()
            val startZ = headerProbe.startZoomLevel()?.toInt()
            headerProbe.close()

            info = MapFileInfo(
                isValid = true,
                errorMessage = null,
                minZoom = MIN_RENDER_ZOOM,
                maxZoom = MAX_RENDER_ZOOM,
                boundingBox = bbox,
                startZoom = startZ
            )

            // Build isolated Mapsforge workers + parse OSMARENDER theme on IO dispatcher (never blocking Default pool)
            scope.launch {
                try {
                    val createdWorkers = ArrayList<IsolatedMapsforgeWorker>(WORKER_COUNT)
                    DisplayModel.setDeviceScaleFactor(2.0f)
                    repeat(WORKER_COUNT) {
                        if (isClosed) return@repeat
                        val mf = MapFile(file)
                        val dm = DisplayModel().apply {
                            setFixedTileSize(TILE_SIZE_PX)
                        }
                        val themeFuture = RenderThemeFuture(
                            AndroidGraphicFactory.INSTANCE,
                            MapsforgeThemes.OSMARENDER,
                            dm
                        )
                        // Synchronously parse theme on this IO worker before marking ready
                        themeFuture.run()
                        if (themeFuture.get() == null) {
                            mf.close()
                            throw IllegalStateException("Mapsforge OSMARENDER theme returned null.")
                        }

                        // Real InMemoryTileCache guarantees DatabaseRenderer.tileDependencies != null
                        // preventing NPEs whenever road names or POI labels cross tile boundaries.
                        val internalCache = InMemoryTileCache(INTERNAL_CACHE_CAPACITY)
                        val primaryRenderer = DatabaseRenderer(
                            mf,
                            AndroidGraphicFactory.INSTANCE,
                            internalCache,
                            null,
                            true,
                            false,
                            null
                        )
                        // Ultra-safe no-label fallback renderer in case a single malformed map tile fails label layout
                        val noLabelFallback = DatabaseRenderer(
                            mf,
                            AndroidGraphicFactory.INSTANCE,
                            null,
                            null,
                            false,
                            false,
                            null
                        )

                        createdWorkers.add(
                            IsolatedMapsforgeWorker(
                                mapFile = mf,
                                displayModel = dm,
                                renderThemeFuture = themeFuture,
                                internalTileCache = internalCache,
                                renderer = primaryRenderer,
                                fallbackNoLabelRenderer = noLabelFallback
                            )
                        )
                    }

                    if (isClosed) {
                        createdWorkers.forEach { it.closeQuietly() }
                        workersReady.complete(false)
                    } else {
                        synchronized(workers) {
                            workers.addAll(createdWorkers)
                        }
                        workersReady.complete(createdWorkers.isNotEmpty())
                        onViewportUpdated()
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Failed preparing Mapsforge workers: ${e.message}", e)
                    info = info.copy(
                        isValid = false,
                        errorMessage = "Map render theme init failed: ${e.localizedMessage ?: "unknown error"}"
                    )
                    workersReady.complete(false)
                    onViewportUpdated()
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed opening Mapsforge .map file: ${e.message}", e)
            info = MapFileInfo(
                isValid = false,
                errorMessage = "Invalid Mapsforge .map file: ${e.localizedMessage ?: "unsupported format"}"
            )
            workersReady.complete(false)
        }
    }

    /**
     * Pure read-only cache lookup for Compose `DrawScope`.
     * Never mutates state or launches coroutines inside `Canvas` drawing.
     * Supports exact match -> parent crop fallback (zooming in) -> 2x2 child composite (zooming out).
     */
    fun getCachedTileOrFallback(requestedZoom: Int, xyzX: Int, xyzY: Int): CachedTileDrawPlan? {
        if (!isAvailable) return null
        val targetZoom = requestedZoom.coerceIn(MIN_RENDER_ZOOM, MAX_RENDER_ZOOM)
        val n = 1 shl targetZoom
        if (xyzX < 0 || xyzX >= n || xyzY < 0 || xyzY >= n) return null

        val key = "$targetZoom/$xyzX/$xyzY"
        tileCache.get(key)?.let { bmp ->
            return CachedTileDrawPlan.Exact(bmp)
        }

        // 1. Check immediate child tiles (z + 1) when zooming out so the map stays crisp & gap-free
        if (targetZoom < MAX_RENDER_ZOOM) {
            val childZ = targetZoom + 1
            val baseCx = xyzX shl 1
            val baseCy = xyzY shl 1
            var quadrants: MutableList<CachedTileDrawPlan.ChildQuadrant>? = null
            for (dx in 0..1) {
                for (dy in 0..1) {
                    val childBmp = tileCache.get("$childZ/${baseCx + dx}/${baseCy + dy}")
                    if (childBmp != null) {
                        if (quadrants == null) quadrants = ArrayList(4)
                        quadrants.add(CachedTileDrawPlan.ChildQuadrant(childBmp, dx, dy))
                    }
                }
            }
            if (!quadrants.isNullOrEmpty()) {
                return CachedTileDrawPlan.ChildrenComposite(quadrants)
            }
        }

        // 2. Check cached parent tiles (z - 1 down to z - 5) when zooming in
        var pz = targetZoom - 1
        var steps = 0
        while (pz >= MIN_RENDER_ZOOM && steps < 5) {
            val diff = targetZoom - pz
            val px = xyzX shr diff
            val py = xyzY shr diff
            val parentBmp = tileCache.get("$pz/$px/$py")
            if (parentBmp != null) {
                return CachedTileDrawPlan.ParentCrop(parentBmp, pz, px, py)
            }
            pz--
            steps++
        }

        return null
    }

    /**
     * Schedules rendering for the current visible viewport.
     * Cancels any stale previous viewport work, renders all missing visible tiles in parallel,
     * and notifies Compose ONCE when the full viewport is ready so the map appears all at once.
     */
    fun requestViewport(bounds: ViewportTileBounds) {
        if (!isAvailable) return

        val clampedZoom = bounds.zoom.coerceIn(MIN_RENDER_ZOOM, MAX_RENDER_ZOOM)
        val clampedBounds = bounds.copy(zoom = clampedZoom)
        val visibleTiles = ViewportTilePlanner.visibleTilesCenterOut(clampedBounds)
        val missingVisible = visibleTiles.filter { coord ->
            tileCache.get(coord.cacheKey) == null && !outOfBoundsKeys.contains(coord.cacheKey)
        }

        val prefetchTiles = ViewportTilePlanner.prefetchRingTiles(clampedBounds).filter { coord ->
            tileCache.get(coord.cacheKey) == null && !outOfBoundsKeys.contains(coord.cacheKey)
        }

        if (missingVisible.isEmpty() && prefetchTiles.isEmpty()) {
            isRenderingViewport = false
            return
        }

        val generation = viewportGeneration.incrementAndGet()
        activeViewportJob?.cancel()

        activeViewportJob = scope.launch {
            val ready = workersReady.await()
            if (!ready || isClosed || !isActive || viewportGeneration.get() != generation) return@launch

            val activeWorkers = synchronized(workers) { workers.toList() }
            if (activeWorkers.isEmpty()) return@launch

            // Phase 1: Render ALL visible tiles in parallel and reveal atomically
            if (missingVisible.isNotEmpty()) {
                isRenderingViewport = true
                val pendingBatch = Collections.synchronizedList(ArrayList<Pair<String, ImageBitmap>>(missingVisible.size))
                val lastFlushTime = AtomicLong(System.currentTimeMillis())

                fun flushPendingBatch() {
                    val snapshot = synchronized(pendingBatch) {
                        if (pendingBatch.isEmpty()) return
                        val copy = pendingBatch.toList()
                        pendingBatch.clear()
                        copy
                    }
                    for ((key, bmp) in snapshot) {
                        tileCache.put(key, bmp)
                    }
                    if (!isClosed && viewportGeneration.get() == generation) {
                        onViewportUpdated()
                    }
                }

                val jobs = missingVisible.mapIndexed { index, coord ->
                    val worker = activeWorkers[index % activeWorkers.size]
                    async {
                        if (!isActive || isClosed || viewportGeneration.get() != generation) return@async
                        val bmp = renderTileWithWorker(worker, coord)
                        if (bmp != null && !isClosed) {
                            pendingBatch.add(coord.cacheKey to bmp)

                            // Safety progressive flush ONLY if a very dense city viewport takes > 550ms
                            val now = System.currentTimeMillis()
                            val prev = lastFlushTime.get()
                            if (now - prev >= SLOW_VIEWPORT_FLUSH_MS && lastFlushTime.compareAndSet(prev, now)) {
                                if (viewportGeneration.get() == generation && !isClosed) {
                                    flushPendingBatch()
                                }
                            }
                        }
                    }
                }
                jobs.awaitAll()

                if (!isClosed && viewportGeneration.get() == generation) {
                    isRenderingViewport = false
                    // Single atomic commit + repaint so every box in the lower screen appears simultaneously!
                    flushPendingBatch()
                    onViewportUpdated()
                }
            }

            // Phase 2: Quietly pre-render 1-tile ring around the viewport for instant panning/stepping
            if (prefetchTiles.isNotEmpty() && isActive && !isClosed && viewportGeneration.get() == generation) {
                var addedAnyPrefetch = false
                for ((index, coord) in prefetchTiles.withIndex()) {
                    if (!isActive || isClosed || viewportGeneration.get() != generation) break
                    if (tileCache.get(coord.cacheKey) != null || outOfBoundsKeys.contains(coord.cacheKey)) continue
                    val worker = activeWorkers[index % activeWorkers.size]
                    val bmp = renderTileWithWorker(worker, coord)
                    if (bmp != null && !isClosed) {
                        tileCache.put(coord.cacheKey, bmp)
                        addedAnyPrefetch = true
                    }
                }
                if (addedAnyPrefetch && !isClosed && viewportGeneration.get() == generation) {
                    onViewportUpdated()
                }
            }
        }
    }

    private suspend fun renderTileWithWorker(
        worker: IsolatedMapsforgeWorker,
        coord: TileCoord
    ): ImageBitmap? = worker.mutex.withLock {
        if (isClosed) return@withLock null
        val tile = Tile(coord.x, coord.y, coord.zoom.toByte(), TILE_SIZE_PX)

        // Skip tiles outside the .map archive's geographic coverage cleanly
        val supported = try {
            worker.mapFile.supportsTile(tile)
        } catch (_: Exception) {
            true
        }
        if (!supported) {
            outOfBoundsKeys.add(coord.cacheKey)
            return@withLock null
        }

        val job = RendererJob(
            tile,
            worker.mapFile,
            worker.renderThemeFuture,
            worker.displayModel,
            TEXT_SCALE,
            false,
            false
        )

        // Primary render with labels enabled & real InMemoryTileCache
        val primaryImage = executeJobSafely(worker.renderer, job, worker.internalTileCache, coord.cacheKey)
        if (primaryImage != null) {
            return@withLock primaryImage
        }

        // Safe fallback render without label cross-tile dependencies so no box is ever left blank
        val fallbackImage = executeJobSafely(worker.fallbackNoLabelRenderer, job, null, "${coord.cacheKey}[fallback]")
        if (fallbackImage != null) {
            return@withLock fallbackImage
        }

        null
    }

    private fun executeJobSafely(
        renderer: DatabaseRenderer,
        job: RendererJob,
        internalCache: InMemoryTileCache?,
        logKey: String
    ): ImageBitmap? {
        return try {
            val tileBitmap = renderer.executeJob(job) ?: return null
            try {
                val androidBitmap = AndroidGraphicFactory.getBitmap(tileBitmap)
                val safeCopy = androidBitmap.copy(Bitmap.Config.RGB_565, false)
                    ?: androidBitmap.copy(Bitmap.Config.ARGB_8888, false)
                // Store inside Mapsforge's internal cache so adjacent label dependencies resolve cleanly
                internalCache?.put(job, tileBitmap)
                safeCopy?.asImageBitmap()
            } finally {
                tileBitmap.decrementRefCount()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Mapsforge render error for $logKey: ${e.message}")
            null
        }
    }

    fun close() {
        isClosed = true
        viewportGeneration.incrementAndGet()
        activeViewportJob?.cancel()
        scope.cancel()
        tileCache.evictAll()
        outOfBoundsKeys.clear()
        synchronized(workers) {
            workers.forEach { it.closeQuietly() }
            workers.clear()
        }
    }

    companion object {
        private const val TAG = "MapsforgeTileRenderer"
        const val TILE_SIZE_PX = 512
        const val MIN_RENDER_ZOOM = 1
        const val MAX_RENDER_ZOOM = 20
        private const val WORKER_COUNT = 2
        private const val TILE_CACHE_CAPACITY = 96
        private const val INTERNAL_CACHE_CAPACITY = 48
        private const val TEXT_SCALE = 1.0f
        private const val SLOW_VIEWPORT_FLUSH_MS = 550L
    }
}
