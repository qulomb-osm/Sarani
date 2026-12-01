package com.example.camera

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.TotalCaptureResult
import android.os.Build
import android.util.Log
import android.util.Size
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalZeroShutterLag
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.example.data.preferences.ResolutionPreset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class SelectedLensInfo(
    val cameraIdToBind: String,
    val physicalCameraId: String?,
    val focalLengthMm: Float,
    val isUltraWide: Boolean,
    val usesLogicalMinZoom: Boolean,
    val label: String,
    val capabilities: CameraMotionCapabilities = CameraMotionCapabilities()
)

data class OpticsStatusSnapshot(
    val stabilizationBadge: String,
    val shutterRegimeLabel: String,
    val isInfinityFocusLocked: Boolean,
    val isLowLightFallback: Boolean,
    val usesZsl: Boolean
)

data class CapturedFrameResult(
    val file: File,
    val sharpnessScore: Float,
    val meanLuma: Float,
    val evaluatedFrames: Int
)

private data class DecodedCandidate(
    val bitmap: Bitmap,
    val rotationDegrees: Int,
    val metrics: SharpnessMetrics
)

class WideAngleCameraManager(private val context: Context) {

    private var cameraProvider: ProcessCameraProvider? = null
    private var imageCapture: ImageCapture? = null
    private var previewUseCase: Preview? = null
    private var activeCamera: Camera? = null
    private var captureExecutor: ExecutorService = Executors.newSingleThreadExecutor()

    private var currentLifecycleOwner: LifecycleOwner? = null
    private var currentResolutionPreset: ResolutionPreset = ResolutionPreset.COMPACT_HD
    private var currentJpegQuality: Int = 65
    private var activeLensInfo: SelectedLensInfo? = null
    private var activeUsesZsl: Boolean = false

    // Live Auto-AE exposure telemetry captured from the repeating camera stream
    private val latestAutoAeSample = AtomicReference<LiveExposureSample?>(null)
    private val needsImmediateRemeter = AtomicBoolean(false)

    @Volatile
    private var lastAppliedDirective: MotionCameraDirective? = null

    @Volatile
    private var inDaylightFastRegime: Boolean = false

    @Volatile
    private var manualShutterLockedSinceMs: Long = 0L

    @Volatile
    private var remeterStartedAtMs: Long = 0L

    @Volatile
    private var isCurrentlyRemetering: Boolean = false

    @Volatile
    private var lastSpeedMps: Float = 0f

    @Volatile
    private var lastAntiBlurEnabled: Boolean = true

    private val repeatingExposureCallback = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureCompleted(
            session: CameraCaptureSession,
            request: CaptureRequest,
            result: TotalCaptureResult
        ) {
            val aeMode = result.get(TotalCaptureResult.CONTROL_AE_MODE)
            // Only record scene brightness samples while Auto-AE is metering so manual overrides don't self-feedback
            if (aeMode == null || aeMode == CaptureRequest.CONTROL_AE_MODE_ON) {
                val exposureNs = result.get(TotalCaptureResult.SENSOR_EXPOSURE_TIME) ?: return
                val iso = result.get(TotalCaptureResult.SENSOR_SENSITIVITY) ?: return
                if (exposureNs > 0L && iso > 0) {
                    latestAutoAeSample.set(LiveExposureSample(exposureTimeNs = exposureNs, iso = iso))
                }
            }
        }
    }

    fun inspectPrimaryRearLens(boundCameraId: String? = null): SelectedLensInfo {
        val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        try {
            val targetId = boundCameraId?.takeIf { it.isNotBlank() }
                ?: cameraManager.cameraIdList.firstOrNull { id ->
                    val chars = cameraManager.getCameraCharacteristics(id)
                    chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
                }

            if (targetId != null) {
                val chars = cameraManager.getCameraCharacteristics(targetId)
                val capabilities = extractMotionCapabilities(chars)
                val focalLengths = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
                val primaryFocal = focalLengths?.firstOrNull { it > 0f }
                val badge = if (primaryFocal != null) {
                    String.format(Locale.US, "%.2fmm Primary (1.0x)", primaryFocal)
                } else {
                    "Primary Rear (1.0x)"
                }
                return SelectedLensInfo(
                    cameraIdToBind = targetId,
                    physicalCameraId = null,
                    focalLengthMm = primaryFocal ?: 0f,
                    isUltraWide = false,
                    usesLogicalMinZoom = false,
                    label = badge,
                    capabilities = capabilities
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error inspecting primary rear camera characteristics: ${e.message}")
        }

        return SelectedLensInfo(
            cameraIdToBind = boundCameraId.orEmpty(),
            physicalCameraId = null,
            focalLengthMm = 0f,
            isUltraWide = false,
            usesLogicalMinZoom = false,
            label = "Primary Rear (1.0x)",
            capabilities = CameraMotionCapabilities()
        )
    }

    private fun extractMotionCapabilities(chars: CameraCharacteristics): CameraMotionCapabilities {
        val oisModes = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION)
        val hasOis = oisModes?.contains(CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON) == true

        val eisModes = chars.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES)
        val hasEis = eisModes?.contains(CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON) == true
        val hasPreviewStabilization = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            eisModes?.contains(CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_PREVIEW_STABILIZATION) == true

        val requestCaps = chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
        val supportsManualSensor = requestCaps?.contains(
            CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR
        ) == true
        val supportsZsl = requestCaps?.contains(
            CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_PRIVATE_REPROCESSING
        ) == true

        val minFocusDist = chars.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f
        val hyperfocal = chars.get(CameraCharacteristics.LENS_INFO_HYPERFOCAL_DISTANCE) ?: 0f
        val afModes = chars.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)
        val supportsManualFocus = minFocusDist > 0f &&
            (afModes?.contains(CameraMetadata.CONTROL_AF_MODE_OFF) == true)

        val exposureRange = chars.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)?.let {
            it.lower..it.upper
        }
        val isoRange = chars.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)?.let {
            it.lower..it.upper
        }

        return CameraMotionCapabilities(
            hasOis = hasOis,
            hasEis = hasEis,
            hasPreviewStabilization = hasPreviewStabilization,
            supportsZsl = supportsZsl,
            supportsManualSensor = supportsManualSensor,
            supportsManualFocus = supportsManualFocus,
            hyperfocalDistanceDiopters = hyperfocal,
            exposureRangeNs = exposureRange,
            isoRange = isoRange
        )
    }

    @OptIn(ExperimentalCamera2Interop::class, ExperimentalZeroShutterLag::class)
    suspend fun bindCamera(
        lifecycleOwner: LifecycleOwner,
        resolutionPreset: ResolutionPreset,
        jpegQuality: Int,
        surfaceProvider: Preview.SurfaceProvider?,
        antiBlurEnabled: Boolean = lastAntiBlurEnabled
    ): SelectedLensInfo = withContext(Dispatchers.Main) {
        currentLifecycleOwner = lifecycleOwner
        currentResolutionPreset = resolutionPreset
        currentJpegQuality = jpegQuality.coerceIn(50, 90)
        lastAntiBlurEnabled = antiBlurEnabled
        lastAppliedDirective = null

        if (captureExecutor.isShutdown) {
            captureExecutor = Executors.newSingleThreadExecutor()
        }

        val provider = getCameraProvider()
        val preInspect = inspectPrimaryRearLens()
        val caps = preInspect.capabilities

        val targetSize = Size(resolutionPreset.maxWidth, resolutionPreset.maxHeight)
        val resolutionSelector = ResolutionSelector.Builder()
            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
            .setResolutionStrategy(
                ResolutionStrategy(
                    targetSize,
                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                )
            )
            .build()

        val tryZsl = antiBlurEnabled && caps.supportsZsl
        var useZsl = tryZsl

        fun buildCaptureUseCase(enableZsl: Boolean): ImageCapture {
            val builder = ImageCapture.Builder()
                .setCaptureMode(
                    if (enableZsl) {
                        ImageCapture.CAPTURE_MODE_ZERO_SHUTTER_LAG
                    } else {
                        ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY
                    }
                )
                .setFlashMode(ImageCapture.FLASH_MODE_OFF)
                .setResolutionSelector(resolutionSelector)
                .setJpegQuality(currentJpegQuality)

            val extender = Camera2Interop.Extender(builder)
            applyBaselineStabilizationToExtender(extender, caps)
            extender.setSessionCaptureCallback(repeatingExposureCallback)
            return builder.build()
        }

        fun buildPreviewUseCase(): Preview? {
            if (surfaceProvider == null) return null
            val builder = Preview.Builder()
                .setResolutionSelector(resolutionSelector)
            val extender = Camera2Interop.Extender(builder)
            applyBaselineStabilizationToExtender(extender, caps)
            extender.setSessionCaptureCallback(repeatingExposureCallback)
            return builder.build().also { it.surfaceProvider = surfaceProvider }
        }

        var capture = buildCaptureUseCase(useZsl)
        var preview = buildPreviewUseCase()

        provider.unbindAll()
        val boundCamera = try {
            bindUseCases(provider, lifecycleOwner, capture, preview)
        } catch (e: Exception) {
            if (useZsl) {
                Log.w(TAG, "ZSL bind unsupported on hardware, falling back to MINIMIZE_LATENCY: ${e.message}")
                useZsl = false
                capture = buildCaptureUseCase(enableZsl = false)
                preview = buildPreviewUseCase()
                provider.unbindAll()
                bindUseCases(provider, lifecycleOwner, capture, preview)
            } else {
                throw e
            }
        }

        // Lock zoom to 1.0x so logical multi-camera devices always stay on the primary main lens
        val zoomState = boundCamera.cameraInfo.zoomState.value
        val minZoom = zoomState?.minZoomRatio ?: 1.0f
        val maxZoom = zoomState?.maxZoomRatio ?: 1.0f
        boundCamera.cameraControl.setZoomRatio(1.0f.coerceIn(minZoom, maxZoom))

        val boundCameraId = try {
            Camera2CameraInfo.from(boundCamera.cameraInfo).cameraId
        } catch (_: Exception) {
            null
        }
        val lensInfo = inspectPrimaryRearLens(boundCameraId)

        activeLensInfo = lensInfo
        activeUsesZsl = useZsl
        imageCapture = capture
        previewUseCase = preview
        activeCamera = boundCamera

        applyMotionProfile(speedMps = lastSpeedMps, antiBlurEnabled = antiBlurEnabled)
        lensInfo
    }

    private fun bindUseCases(
        provider: ProcessCameraProvider,
        lifecycleOwner: LifecycleOwner,
        capture: ImageCapture,
        preview: Preview?
    ): Camera {
        return if (preview != null) {
            provider.bindToLifecycle(
                lifecycleOwner,
                CameraSelector.DEFAULT_BACK_CAMERA,
                capture,
                preview
            )
        } else {
            provider.bindToLifecycle(
                lifecycleOwner,
                CameraSelector.DEFAULT_BACK_CAMERA,
                capture
            )
        }
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun <T> applyBaselineStabilizationToExtender(
        extender: Camera2Interop.Extender<T>,
        caps: CameraMotionCapabilities
    ) {
        if (caps.hasOis) {
            extender.setCaptureRequestOption(
                CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,
                CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON
            )
        }
        if (caps.hasPreviewStabilization && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            extender.setCaptureRequestOption(
                CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_PREVIEW_STABILIZATION
            )
        } else if (!caps.hasOis && caps.hasEis) {
            // Only enable legacy video EIS when OIS is unavailable, avoiding HAL conflicts that turn off OIS
            extender.setCaptureRequestOption(
                CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON
            )
        }
    }

    suspend fun setPreviewSurface(surfaceProvider: Preview.SurfaceProvider?) {
        val owner = currentLifecycleOwner ?: return
        bindCamera(
            lifecycleOwner = owner,
            resolutionPreset = currentResolutionPreset,
            jpegQuality = currentJpegQuality,
            surfaceProvider = surfaceProvider,
            antiBlurEnabled = lastAntiBlurEnabled
        )
    }

    /**
     * Dynamically updates primary lens focus lock (Infinity / Hyperfocal while moving)
     * and Smart Hybrid Shutter (daylight fast shutter cap vs low-light Auto-AE) via Camera2CameraControl.
     */
    @OptIn(ExperimentalCamera2Interop::class)
    fun applyMotionProfile(
        speedMps: Float,
        antiBlurEnabled: Boolean
    ): OpticsStatusSnapshot {
        lastSpeedMps = speedMps
        lastAntiBlurEnabled = antiBlurEnabled

        val caps = activeLensInfo?.capabilities ?: CameraMotionCapabilities()
        val now = System.currentTimeMillis()

        // Periodically release manual exposure for ~350ms every 3.5s (or immediately if a captured frame
        // was too dark/bright) so ambient light transitions (sun -> shade -> tunnel) stay accurately metered.
        if (isCurrentlyRemetering) {
            if (now - remeterStartedAtMs >= REMETER_WINDOW_MS) {
                isCurrentlyRemetering = false
                manualShutterLockedSinceMs = now
            }
        } else if (
            antiBlurEnabled &&
            lastAppliedDirective?.useManualExposure == true &&
            (needsImmediateRemeter.getAndSet(false) || (now - manualShutterLockedSinceMs >= REMETER_INTERVAL_MS))
        ) {
            isCurrentlyRemetering = true
            remeterStartedAtMs = now
        }

        val directive = HybridShutterPolicy.solve(
            speedMps = speedMps,
            antiBlurEnabled = antiBlurEnabled,
            capabilities = caps,
            liveSample = latestAutoAeSample.get(),
            previouslyInDaylightFast = inDaylightFastRegime,
            isRemeteringAutoAe = isCurrentlyRemetering
        )

        inDaylightFastRegime = directive.regime == ShutterRegime.DAYLIGHT_FAST_SHUTTER ||
            directive.regime == ShutterRegime.DAYLIGHT_AUTO_FAST

        if (directive.useManualExposure && lastAppliedDirective?.useManualExposure != true) {
            manualShutterLockedSinceMs = now
        }

        val camera = activeCamera
        if (camera != null && shouldPushCamera2Options(lastAppliedDirective, directive)) {
            pushCamera2Options(camera, caps, directive)
            lastAppliedDirective = directive
        }

        return OpticsStatusSnapshot(
            stabilizationBadge = caps.stabilizationBadge,
            shutterRegimeLabel = directive.hudShutterLabel,
            isInfinityFocusLocked = directive.lockInfinityFocus,
            isLowLightFallback = directive.regime == ShutterRegime.LOW_LIGHT_AUTO,
            usesZsl = activeUsesZsl
        )
    }

    private fun shouldPushCamera2Options(
        prev: MotionCameraDirective?,
        next: MotionCameraDirective
    ): Boolean {
        if (prev == null) return true
        if (prev.lockInfinityFocus != next.lockInfinityFocus) return true
        if (prev.useManualExposure != next.useManualExposure) return true
        if (prev.manualExposureTimeNs != next.manualExposureTimeNs) return true
        val prevIso = prev.manualIso
        val nextIso = next.manualIso
        if (prevIso != null && nextIso != null) {
            // Avoid spamming Camera2 control for tiny ISO jitter (< 12%)
            val deltaRatio = kotlin.math.abs(nextIso - prevIso).toFloat() / prevIso.coerceAtLeast(1).toFloat()
            if (deltaRatio >= 0.12f) return true
        } else if (prevIso != nextIso) {
            return true
        }
        return false
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun pushCamera2Options(
        camera: Camera,
        caps: CameraMotionCapabilities,
        directive: MotionCameraDirective
    ) {
        try {
            val builder = CaptureRequestOptions.Builder()

            // Re-assert hardware stabilization on every setCaptureRequestOptions batch
            if (caps.hasOis) {
                builder.setCaptureRequestOption(
                    CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,
                    CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON
                )
            }
            if (caps.hasPreviewStabilization && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                builder.setCaptureRequestOption(
                    CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                    CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_PREVIEW_STABILIZATION
                )
            } else if (!caps.hasOis && caps.hasEis) {
                builder.setCaptureRequestOption(
                    CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                    CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON
                )
            }

            // Moving Infinity / Hyperfocal Focus Lock vs Continuous Picture AF
            if (directive.lockInfinityFocus && caps.supportsManualFocus) {
                builder.setCaptureRequestOption(
                    CaptureRequest.CONTROL_AF_MODE,
                    CaptureRequest.CONTROL_AF_MODE_OFF
                )
                builder.setCaptureRequestOption(
                    CaptureRequest.LENS_FOCUS_DISTANCE,
                    directive.targetFocusDistanceDiopters
                )
            } else {
                builder.setCaptureRequestOption(
                    CaptureRequest.CONTROL_AF_MODE,
                    CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE
                )
            }

            // Smart Hybrid Shutter (Daylight manual fast-shutter ceiling vs Low-Light Auto-AE)
            if (directive.useManualExposure &&
                directive.manualExposureTimeNs != null &&
                directive.manualIso != null
            ) {
                builder.setCaptureRequestOption(
                    CaptureRequest.CONTROL_AE_MODE,
                    CaptureRequest.CONTROL_AE_MODE_OFF
                )
                builder.setCaptureRequestOption(
                    CaptureRequest.SENSOR_EXPOSURE_TIME,
                    directive.manualExposureTimeNs
                )
                builder.setCaptureRequestOption(
                    CaptureRequest.SENSOR_SENSITIVITY,
                    directive.manualIso
                )
            } else {
                builder.setCaptureRequestOption(
                    CaptureRequest.CONTROL_AE_MODE,
                    CaptureRequest.CONTROL_AE_MODE_ON
                )
            }

            Camera2CameraControl.from(camera.cameraControl)
                .setCaptureRequestOptions(builder.build())
        } catch (e: Exception) {
            Log.w(TAG, "Failed to apply Camera2 motion profile options: ${e.message}")
        }
    }

    suspend fun captureOptimizedJpeg(
        outputFile: File,
        jpegQuality: Int = currentJpegQuality,
        resolutionPreset: ResolutionPreset = currentResolutionPreset,
        enableTwoFrameSharpestPick: Boolean = lastAntiBlurEnabled
    ): CapturedFrameResult {
        val capture = imageCapture
            ?: throw IllegalStateException("Camera ImageCapture is not bound.")

        val candidates = mutableListOf<DecodedCandidate>()
        try {
            val firstProxy = takeSingleImageProxy(capture)
            candidates.add(decodeAndScoreProxy(firstProxy))

            if (enableTwoFrameSharpestPick) {
                delay(BURST_FRAME_GAP_MS)
                try {
                    val secondProxy = takeSingleImageProxy(capture)
                    candidates.add(decodeAndScoreProxy(secondProxy))
                } catch (e: Exception) {
                    // Graceful degradation: if second burst frame is busy, proceed cleanly with Frame 1
                    Log.w(TAG, "Second burst frame skipped; using primary frame: ${e.message}")
                }
            }

            val winner = candidates.maxBy { it.metrics.laplacianVariance }

            // Recycle losing candidate bitmaps immediately to keep RAM footprint tiny
            candidates.forEach { candidate ->
                if (candidate !== winner && !candidate.bitmap.isRecycled) {
                    candidate.bitmap.recycle()
                }
            }

            // If captured frame brightness drifted too dark or too bright during manual fast-shutter,
            // trigger an immediate Auto-AE re-meter before the next roadside frame.
            if (winner.metrics.meanLuma < LOW_LUMA_REMETER_THRESHOLD ||
                winner.metrics.meanLuma > HIGH_LUMA_REMETER_THRESHOLD
            ) {
                needsImmediateRemeter.set(true)
            }

            withContext(Dispatchers.IO) {
                val rotatedAndScaled = transformForMinimalFootprint(
                    source = winner.bitmap,
                    rotationDegrees = winner.rotationDegrees,
                    maxLongSide = maxOf(resolutionPreset.maxWidth, resolutionPreset.maxHeight)
                )

                outputFile.parentFile?.mkdirs()
                FileOutputStream(outputFile).use { fos ->
                    rotatedAndScaled.compress(
                        Bitmap.CompressFormat.JPEG,
                        jpegQuality.coerceIn(50, 90),
                        fos
                    )
                    fos.flush()
                }

                if (rotatedAndScaled !== winner.bitmap && !rotatedAndScaled.isRecycled) {
                    rotatedAndScaled.recycle()
                }
                if (!winner.bitmap.isRecycled) {
                    winner.bitmap.recycle()
                }
            }

            return CapturedFrameResult(
                file = outputFile,
                sharpnessScore = winner.metrics.laplacianVariance,
                meanLuma = winner.metrics.meanLuma,
                evaluatedFrames = candidates.size
            )
        } catch (e: Exception) {
            candidates.forEach { candidate ->
                if (!candidate.bitmap.isRecycled) {
                    candidate.bitmap.recycle()
                }
            }
            throw e
        }
    }

    private suspend fun takeSingleImageProxy(capture: ImageCapture): ImageProxy =
        suspendCancellableCoroutine { continuation ->
            capture.takePicture(
                captureExecutor,
                object : ImageCapture.OnImageCapturedCallback() {
                    override fun onCaptureSuccess(image: ImageProxy) {
                        if (continuation.isActive) {
                            continuation.resume(image)
                        } else {
                            image.close()
                        }
                    }

                    override fun onError(exception: ImageCaptureException) {
                        if (continuation.isActive) {
                            continuation.resumeWithException(exception)
                        }
                    }
                }
            )
        }

    private suspend fun decodeAndScoreProxy(proxy: ImageProxy): DecodedCandidate =
        withContext(Dispatchers.Default) {
            proxy.use { image ->
                val buffer = image.planes[0].buffer
                val bytes = ByteArray(buffer.remaining())
                buffer.get(bytes)
                val rotation = image.imageInfo.rotationDegrees

                val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    ?: throw IllegalStateException("Failed to decode captured JPEG frame.")
                val metrics = FrameSharpnessEvaluator.evaluateBitmap(decoded)
                DecodedCandidate(
                    bitmap = decoded,
                    rotationDegrees = rotation,
                    metrics = metrics
                )
            }
        }

    fun release() {
        try {
            cameraProvider?.unbindAll()
        } catch (_: Exception) {
        }
        imageCapture = null
        previewUseCase = null
        activeCamera = null
        currentLifecycleOwner = null
        lastAppliedDirective = null
        latestAutoAeSample.set(null)
        isCurrentlyRemetering = false
        inDaylightFastRegime = false
        if (!captureExecutor.isShutdown) {
            captureExecutor.shutdownNow()
        }
    }

    private fun transformForMinimalFootprint(
        source: Bitmap,
        rotationDegrees: Int,
        maxLongSide: Int
    ): Bitmap {
        val currentLongSide = maxOf(source.width, source.height)
        val scale = if (currentLongSide > maxLongSide) {
            maxLongSide.toFloat() / currentLongSide.toFloat()
        } else {
            1.0f
        }

        if (rotationDegrees == 0 && scale >= 0.99f) {
            return source
        }

        val matrix = Matrix().apply {
            if (scale < 0.99f) postScale(scale, scale)
            if (rotationDegrees != 0) postRotate(rotationDegrees.toFloat())
        }
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
    }

    private suspend fun getCameraProvider(): ProcessCameraProvider {
        cameraProvider?.let { return it }
        return suspendCancellableCoroutine { continuation ->
            val future = ProcessCameraProvider.getInstance(context)
            future.addListener(
                {
                    try {
                        val provider = future.get()
                        cameraProvider = provider
                        if (continuation.isActive) {
                            continuation.resume(provider)
                        }
                    } catch (e: Exception) {
                        if (continuation.isActive) {
                            continuation.resumeWithException(e)
                        }
                    }
                },
                ContextCompat.getMainExecutor(context)
            )
        }
    }

    companion object {
        private const val TAG = "WideAngleCameraManager"
        private const val BURST_FRAME_GAP_MS = 45L
        private const val REMETER_INTERVAL_MS = 3500L
        private const val REMETER_WINDOW_MS = 380L
        private const val LOW_LUMA_REMETER_THRESHOLD = 48f
        private const val HIGH_LUMA_REMETER_THRESHOLD = 222f
    }
}
