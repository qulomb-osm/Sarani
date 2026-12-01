package com.example

import com.example.camera.CameraMotionCapabilities
import com.example.camera.FrameSharpnessEvaluator
import com.example.camera.HybridShutterPolicy
import com.example.camera.JoltStabilityEvaluator
import com.example.camera.LiveExposureSample
import com.example.camera.ShutterRegime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MotionStabilizationTest {

    private val fullCaps = CameraMotionCapabilities(
        hasOis = true,
        hasEis = true,
        hasPreviewStabilization = true,
        supportsZsl = true,
        supportsManualSensor = true,
        supportsManualFocus = true,
        hyperfocalDistanceDiopters = 0.22f,
        exposureRangeNs = 100_000L..100_000_000L,
        isoRange = 50..3200
    )

    @Test
    fun laplacianSharpness_sharpEdgesOutscoreBlurredImage() {
        val width = 64
        val height = 64
        val sharp = IntArray(width * height) { idx ->
            val x = idx % width
            val y = idx / width
            // High-contrast crisp street-sign stripes & checkerboard pattern
            if (((x / 4) + (y / 4)) % 2 == 0) 230 else 30
        }

        // Apply 3x3 box blur twice to simulate motion blur
        fun boxBlur(src: IntArray): IntArray {
            val dst = src.copyOf()
            for (y in 1 until height - 1) {
                for (x in 1 until width - 1) {
                    var sum = 0
                    for (dy in -1..1) {
                        for (dx in -1..1) {
                            sum += src[(y + dy) * width + (x + dx)]
                        }
                    }
                    dst[y * width + x] = sum / 9
                }
            }
            return dst
        }

        val blurred = boxBlur(boxBlur(sharp))
        val sharpMetrics = FrameSharpnessEvaluator.computeLaplacianVarianceAndLuma(sharp, width, height)
        val blurredMetrics = FrameSharpnessEvaluator.computeLaplacianVarianceAndLuma(blurred, width, height)

        assertTrue(
            "Expected sharp variance (${sharpMetrics.laplacianVariance}) > blurred variance (${blurredMetrics.laplacianVariance})",
            sharpMetrics.laplacianVariance > blurredMetrics.laplacianVariance * 3f
        )
        assertTrue(sharpMetrics.meanLuma in 110f..150f)
    }

    @Test
    fun hybridShutter_stationaryUsesAutoAeAndContinuousAf() {
        val directive = HybridShutterPolicy.solve(
            speedMps = 0.2f,
            antiBlurEnabled = true,
            capabilities = fullCaps,
            liveSample = LiveExposureSample(exposureTimeNs = 10_000_000L, iso = 100),
            previouslyInDaylightFast = false
        )

        assertEquals(ShutterRegime.AUTO_STANDARD, directive.regime)
        assertFalse(directive.lockInfinityFocus)
        assertFalse(directive.useManualExposure)
        assertNull(directive.manualExposureTimeNs)
    }

    @Test
    fun hybridShutter_daylightMovingClampsFastShutterWithMatchedIsoAndLocksFocus() {
        // Driving at 54 km/h (15 m/s) -> target ceiling 1/1000s (1,000,000 ns)
        // Live AE is 1/200s (5,000,000 ns) at ISO 100 -> EV product = 5e8 -> at 1/1000s ISO = 500
        val directive = HybridShutterPolicy.solve(
            speedMps = 15.0f,
            antiBlurEnabled = true,
            capabilities = fullCaps,
            liveSample = LiveExposureSample(exposureTimeNs = 5_000_000L, iso = 100),
            previouslyInDaylightFast = false
        )

        assertEquals(ShutterRegime.DAYLIGHT_FAST_SHUTTER, directive.regime)
        assertTrue(directive.lockInfinityFocus)
        assertEquals(0.22f, directive.targetFocusDistanceDiopters, 0.001f)
        assertTrue(directive.useManualExposure)
        assertEquals(HybridShutterPolicy.SHUTTER_FAST_NS, directive.manualExposureTimeNs)
        assertEquals(500, directive.manualIso)
        assertEquals("1/1000s DAY", directive.hudShutterLabel)
    }

    @Test
    fun hybridShutter_lowLightFallsBackToAutoAeWhileKeepingInfinityFocus() {
        // Dusk / tunnel: Live AE is 1/30s (33,333,333 ns) at ISO 800 -> clamping to 1/500s needs ISO 13,333
        val directive = HybridShutterPolicy.solve(
            speedMps = 8.0f, // ~28.8 km/h -> 1/500s target
            antiBlurEnabled = true,
            capabilities = fullCaps,
            liveSample = LiveExposureSample(exposureTimeNs = 33_333_333L, iso = 800),
            previouslyInDaylightFast = true
        )

        assertEquals(ShutterRegime.LOW_LIGHT_AUTO, directive.regime)
        assertTrue(directive.lockInfinityFocus)
        assertFalse(directive.useManualExposure)
        assertEquals("AUTO LOW-LIGHT", directive.hudShutterLabel)
    }

    @Test
    fun hybridShutter_hysteresisPreventsDappledShadeFlicker() {
        // Required ISO = 1200 (between ENTER=1000 and EXIT=1400)
        val sample = LiveExposureSample(exposureTimeNs = 12_000_000L, iso = 200) // at 1/500s (2ms) -> ISO 1200
        val entering = HybridShutterPolicy.solve(
            speedMps = 7.0f,
            antiBlurEnabled = true,
            capabilities = fullCaps,
            liveSample = sample,
            previouslyInDaylightFast = false
        )
        val staying = HybridShutterPolicy.solve(
            speedMps = 7.0f,
            antiBlurEnabled = true,
            capabilities = fullCaps,
            liveSample = sample,
            previouslyInDaylightFast = true
        )

        assertEquals(ShutterRegime.LOW_LIGHT_AUTO, entering.regime)
        assertEquals(ShutterRegime.DAYLIGHT_FAST_SHUTTER, staying.regime)
        assertNotNull(staying.manualIso)
    }

    @Test
    fun joltStabilityEvaluator_detectsSpikesAndCooldownProperly() {
        val t0 = 10_000L
        assertFalse(
            JoltStabilityEvaluator.isJoltActive(
                angularSpeedRadS = 0.25f,
                linearShockMps2 = 0.8f,
                nowMs = t0,
                lastSpikeTimestampMs = 0L
            )
        )
        assertTrue(
            JoltStabilityEvaluator.isJoltActive(
                angularSpeedRadS = 1.8f,
                linearShockMps2 = 0.5f,
                nowMs = t0,
                lastSpikeTimestampMs = t0
            )
        )
        // Still within 110ms settle cooldown after bump passes
        assertTrue(
            JoltStabilityEvaluator.isJoltActive(
                angularSpeedRadS = 0.1f,
                linearShockMps2 = 0.2f,
                nowMs = t0 + 60L,
                lastSpikeTimestampMs = t0
            )
        )
        // Settled after cooldown elapses
        assertFalse(
            JoltStabilityEvaluator.isJoltActive(
                angularSpeedRadS = 0.1f,
                linearShockMps2 = 0.2f,
                nowMs = t0 + 150L,
                lastSpikeTimestampMs = t0
            )
        )
    }
}
