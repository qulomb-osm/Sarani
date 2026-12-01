package com.example.camera

import kotlin.math.roundToInt

enum class ShutterRegime {
    DAYLIGHT_FAST_SHUTTER,
    DAYLIGHT_AUTO_FAST,
    LOW_LIGHT_AUTO,
    AUTO_STANDARD
}

data class CameraMotionCapabilities(
    val hasOis: Boolean = false,
    val hasEis: Boolean = false,
    val hasPreviewStabilization: Boolean = false,
    val supportsZsl: Boolean = false,
    val supportsManualSensor: Boolean = false,
    val supportsManualFocus: Boolean = false,
    val hyperfocalDistanceDiopters: Float = 0f,
    val exposureRangeNs: LongRange? = null,
    val isoRange: IntRange? = null
) {
    val stabilizationBadge: String
        get() = when {
            hasOis && (hasPreviewStabilization || hasEis) -> "OIS+EIS"
            hasOis -> "OIS"
            hasPreviewStabilization || hasEis -> "EIS"
            else -> "SW-STAB"
        }
}

data class LiveExposureSample(
    val exposureTimeNs: Long,
    val iso: Int
)

data class MotionCameraDirective(
    val regime: ShutterRegime,
    val lockInfinityFocus: Boolean,
    val targetFocusDistanceDiopters: Float,
    val useManualExposure: Boolean,
    val manualExposureTimeNs: Long?,
    val manualIso: Int?,
    val hudShutterLabel: String
)

/**
 * Pure-Kotlin speed-adaptive Smart Hybrid Shutter & Infinity Focus solver.
 *
 * - Daylight + Moving: enforces speed-adaptive fast shutter ceilings (1/250s–1/1000s) with matched ISO.
 * - Low Light / Shade / Tunnels: falls back to Auto-AE with hysteresis so images stay bright & legible.
 * - Moving (>= 0.5 m/s): locks focus at optical infinity / hyperfocal diopter to prevent AF hunting.
 */
object HybridShutterPolicy {

    const val MOVING_SPEED_THRESHOLD_MPS = 0.5f

    // Speed-adaptive exposure ceilings in nanoseconds
    const val SHUTTER_SLOW_NS = 4_000_000L    // 1/250s (<= 15 km/h: walking / slow bike)
    const val SHUTTER_MEDIUM_NS = 2_000_000L  // 1/500s (15–40 km/h: city street)
    const val SHUTTER_FAST_NS = 1_000_000L    // 1/1000s (> 40 km/h: arterial / highway)

    // ISO hysteresis thresholds separating clean daylight from low-light Auto-AE fallback
    const val DAYLIGHT_ENTER_MAX_ISO = 1000
    const val DAYLIGHT_EXIT_MAX_ISO = 1400

    fun targetShutterCeilingNs(speedMps: Float): Long {
        val speedKmh = speedMps * 3.6f
        return when {
            speedKmh > 40f -> SHUTTER_FAST_NS
            speedKmh > 15f -> SHUTTER_MEDIUM_NS
            else -> SHUTTER_SLOW_NS
        }
    }

    fun formatShutterFraction(exposureNs: Long): String {
        if (exposureNs <= 0L) return "AUTO"
        val denom = (1_000_000_000.0 / exposureNs.toDouble()).roundToInt().coerceAtLeast(1)
        return "1/${denom}s"
    }

    fun solve(
        speedMps: Float,
        antiBlurEnabled: Boolean,
        capabilities: CameraMotionCapabilities,
        liveSample: LiveExposureSample?,
        previouslyInDaylightFast: Boolean,
        isRemeteringAutoAe: Boolean = false
    ): MotionCameraDirective {
        val isMoving = speedMps >= MOVING_SPEED_THRESHOLD_MPS
        val shouldLockFocus = antiBlurEnabled && isMoving && capabilities.supportsManualFocus
        val focusDiopters = if (shouldLockFocus) {
            // Prefer calibrated hyperfocal distance when sane (>0 and <= 0.5 diopters -> >=2m), else 0f (optical infinity)
            val hf = capabilities.hyperfocalDistanceDiopters
            if (hf in 0.001f..0.45f) hf else 0f
        } else {
            0f
        }

        if (!antiBlurEnabled) {
            return MotionCameraDirective(
                regime = ShutterRegime.AUTO_STANDARD,
                lockInfinityFocus = false,
                targetFocusDistanceDiopters = 0f,
                useManualExposure = false,
                manualExposureTimeNs = null,
                manualIso = null,
                hudShutterLabel = "AUTO"
            )
        }

        if (!isMoving || isRemeteringAutoAe) {
            val liveLabel = if (liveSample != null && liveSample.exposureTimeNs > 0L) {
                "${formatShutterFraction(liveSample.exposureTimeNs)} AUTO"
            } else {
                "AUTO"
            }
            return MotionCameraDirective(
                regime = ShutterRegime.AUTO_STANDARD,
                lockInfinityFocus = shouldLockFocus,
                targetFocusDistanceDiopters = focusDiopters,
                useManualExposure = false,
                manualExposureTimeNs = null,
                manualIso = null,
                hudShutterLabel = liveLabel
            )
        }

        val targetCeilingNs = targetShutterCeilingNs(speedMps)
        val sample = liveSample
        if (sample == null || sample.exposureTimeNs <= 0L || sample.iso <= 0) {
            return MotionCameraDirective(
                regime = ShutterRegime.AUTO_STANDARD,
                lockInfinityFocus = shouldLockFocus,
                targetFocusDistanceDiopters = focusDiopters,
                useManualExposure = false,
                manualExposureTimeNs = null,
                manualIso = null,
                hudShutterLabel = "AUTO"
            )
        }

        // If hardware Auto-AE is already shooting faster than or equal to our ceiling (bright noon sun),
        // let Auto-AE preserve highlight headroom without manual clipping.
        if (sample.exposureTimeNs <= targetCeilingNs) {
            return MotionCameraDirective(
                regime = ShutterRegime.DAYLIGHT_AUTO_FAST,
                lockInfinityFocus = shouldLockFocus,
                targetFocusDistanceDiopters = focusDiopters,
                useManualExposure = false,
                manualExposureTimeNs = null,
                manualIso = null,
                hudShutterLabel = "${formatShutterFraction(sample.exposureTimeNs)} DAY"
            )
        }

        if (!capabilities.supportsManualSensor) {
            return MotionCameraDirective(
                regime = ShutterRegime.AUTO_STANDARD,
                lockInfinityFocus = shouldLockFocus,
                targetFocusDistanceDiopters = focusDiopters,
                useManualExposure = false,
                manualExposureTimeNs = null,
                manualIso = null,
                hudShutterLabel = "${formatShutterFraction(sample.exposureTimeNs)} AUTO"
            )
        }

        val clampedExposureNs = capabilities.exposureRangeNs?.let { range ->
            targetCeilingNs.coerceIn(range.first, range.last)
        } ?: targetCeilingNs

        val evProduct = sample.exposureTimeNs.toDouble() * sample.iso.toDouble()
        val rawRequiredIso = (evProduct / clampedExposureNs.toDouble()).roundToInt().coerceAtLeast(1)

        val isoCeiling = if (previouslyInDaylightFast) {
            DAYLIGHT_EXIT_MAX_ISO
        } else {
            DAYLIGHT_ENTER_MAX_ISO
        }

        val maxSupportedIso = capabilities.isoRange?.last ?: isoCeiling
        val minSupportedIso = capabilities.isoRange?.first ?: 50
        val effectiveIsoCeiling = minOf(isoCeiling, maxSupportedIso)

        return if (rawRequiredIso <= effectiveIsoCeiling) {
            val clampedIso = rawRequiredIso.coerceIn(minSupportedIso, maxSupportedIso)
            MotionCameraDirective(
                regime = ShutterRegime.DAYLIGHT_FAST_SHUTTER,
                lockInfinityFocus = shouldLockFocus,
                targetFocusDistanceDiopters = focusDiopters,
                useManualExposure = true,
                manualExposureTimeNs = clampedExposureNs,
                manualIso = clampedIso,
                hudShutterLabel = "${formatShutterFraction(clampedExposureNs)} DAY"
            )
        } else {
            // Ambient light too dim for fast shutter without severe noise/underexposure -> Low-Light Auto-AE
            MotionCameraDirective(
                regime = ShutterRegime.LOW_LIGHT_AUTO,
                lockInfinityFocus = shouldLockFocus,
                targetFocusDistanceDiopters = focusDiopters,
                useManualExposure = false,
                manualExposureTimeNs = null,
                manualIso = null,
                hudShutterLabel = "AUTO LOW-LIGHT"
            )
        }
    }
}
