package com.example.camera

import android.graphics.Bitmap
import kotlin.math.max

data class SharpnessMetrics(
    val laplacianVariance: Float,
    val meanLuma: Float
)

/**
 * Fast grayscale Laplacian variance sharpness evaluator + mean luminance estimator.
 * Evaluates a downsampled center roadside ROI (<= 256px long side) in ~2-4ms so the
 * 2-frame burst picker can keep only the crispest shot with negligible latency/battery overhead.
 */
object FrameSharpnessEvaluator {

    private const val MAX_EVAL_DIMENSION = 256

    fun evaluateBitmap(bitmap: Bitmap): SharpnessMetrics {
        val srcW = bitmap.width
        val srcH = bitmap.height
        if (srcW < 8 || srcH < 8) {
            return SharpnessMetrics(laplacianVariance = 0f, meanLuma = 128f)
        }

        // Crop central 64% roadside region to ignore hood/sky vignette edges
        val roiW = (srcW * 0.64f).toInt().coerceAtLeast(8)
        val roiH = (srcH * 0.64f).toInt().coerceAtLeast(8)
        val roiX = ((srcW - roiW) / 2).coerceAtLeast(0)
        val roiY = ((srcH - roiH) / 2).coerceAtLeast(0)

        val longSide = max(roiW, roiH)
        val step = (longSide / MAX_EVAL_DIMENSION).coerceAtLeast(1)
        val sampleW = (roiW / step).coerceAtLeast(3)
        val sampleH = (roiH / step).coerceAtLeast(3)

        val rowPixels = IntArray(roiW)
        val luma = IntArray(sampleW * sampleH)

        var outIdx = 0
        for (sy in 0 until sampleH) {
            val py = (roiY + sy * step).coerceAtMost(srcH - 1)
            bitmap.getPixels(rowPixels, 0, roiW, roiX, py, roiW, 1)
            for (sx in 0 until sampleW) {
                val pixel = rowPixels[(sx * step).coerceAtMost(roiW - 1)]
                val r = (pixel ushr 16) and 0xFF
                val g = (pixel ushr 8) and 0xFF
                val b = pixel and 0xFF
                // Fast integer Rec.601 luminance approximation (0..255)
                luma[outIdx++] = (77 * r + 150 * g + 29 * b) ushr 8
            }
        }

        return computeLaplacianVarianceAndLuma(luma, sampleW, sampleH)
    }

    /**
     * Pure-JVM computation of 4-neighbor discrete Laplacian variance and mean luminance.
     * Higher variance strictly corresponds to sharper high-frequency edge detail.
     */
    fun computeLaplacianVarianceAndLuma(
        luma: IntArray,
        width: Int,
        height: Int
    ): SharpnessMetrics {
        if (width < 3 || height < 3 || luma.size < width * height) {
            return SharpnessMetrics(laplacianVariance = 0f, meanLuma = 128f)
        }

        var lumaSum = 0L
        val totalPixels = width * height
        for (i in 0 until totalPixels) {
            lumaSum += luma[i]
        }
        val meanLuma = lumaSum.toFloat() / totalPixels.toFloat()

        var lapSum = 0.0
        var lapSqSum = 0.0
        var count = 0

        for (y in 1 until (height - 1)) {
            val rowOffset = y * width
            val upOffset = (y - 1) * width
            val downOffset = (y + 1) * width
            for (x in 1 until (width - 1)) {
                val center = luma[rowOffset + x]
                val lap = (
                    luma[upOffset + x] +
                        luma[downOffset + x] +
                        luma[rowOffset + x - 1] +
                        luma[rowOffset + x + 1] -
                        4 * center
                    ).toDouble()
                lapSum += lap
                lapSqSum += lap * lap
                count++
            }
        }

        if (count == 0) {
            return SharpnessMetrics(laplacianVariance = 0f, meanLuma = meanLuma)
        }

        val meanLap = lapSum / count.toDouble()
        val variance = (lapSqSum / count.toDouble() - meanLap * meanLap).coerceAtLeast(0.0)
        return SharpnessMetrics(
            laplacianVariance = variance.toFloat(),
            meanLuma = meanLuma
        )
    }
}
