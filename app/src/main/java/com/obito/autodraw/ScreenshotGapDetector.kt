package com.obito.autodraw

import android.graphics.Bitmap
import kotlin.math.max
import kotlin.math.min\nimport kotlinx.coroutines.ensureActive

data class ScreenshotGapReport(
    val overlay: Bitmap,
    val expectedPixels: Int,
    val missingPixels: Int,
    val coveragePercent: Int
)

/**
 * Compares a cropped screenshot of the target drawing canvas with VYROX's
 * processed reference. The screenshot is normalized to the reference raster;
 * a 1-pixel neighbourhood tolerance avoids flagging small antialiasing shifts.
 *
 * This is an image-space comparison, not a device/display capture API. The user
 * must crop the screenshot to the drawing canvas before importing it.
 */
object ScreenshotGapDetector {
    suspend fun analyze(reference: Bitmap, screenshot: Bitmap): ScreenshotGapReport {
        require(reference.width > 0 && reference.height > 0) { "Reference image is empty" }
        require(screenshot.width > 0 && screenshot.height > 0) { "Screenshot is empty" }

        val width = min(reference.width, 512).coerceAtLeast(1)
        val height = min(reference.height, 768).coerceAtLeast(1)
        val ref = if (reference.width == width && reference.height == height) reference
            else Bitmap.createScaledBitmap(reference, width, height, true)
        val scaledShot = Bitmap.createScaledBitmap(screenshot, width, height, true)\n        val shot = scaledShot.copy(Bitmap.Config.ARGB_8888, true)\n        if (scaledShot !== screenshot && !scaledShot.isRecycled) scaledShot.recycle()
        try {
            val expected = IntArray(width * height)
            val actual = IntArray(width * height)
            ref.getPixels(expected, 0, width, 0, 0, width, height)
            shot.getPixels(actual, 0, width, 0, 0, width, height)
            val output = actual.copyOf()
            var expectedCount = 0
            var missingCount = 0

            fun luminance(pixel: Int): Int {
                val r = (pixel ushr 16) and 255
                val g = (pixel ushr 8) and 255
                val b = pixel and 255
                return (r * 299 + g * 587 + b * 114) / 1000
            }

            for (y in 0 until height) {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                for (x in 0 until width) {
                    val index = y * width + x
                    // White/light reference pixels are background, not required ink.
                    if (luminance(expected[index]) >= 232) continue
                    expectedCount++
                    var bestActual = 255
                    for (dy in -1..1) for (dx in -1..1) {
                        val sx = (x + dx).coerceIn(0, width - 1)
                        val sy = (y + dy).coerceIn(0, height - 1)
                        bestActual = min(bestActual, luminance(actual[sy * width + sx]))
                    }
                    val expectedLuma = luminance(expected[index])
                    // A clearly lighter screenshot pixel indicates an uncovered reference mark.
                    if (bestActual > max(170, expectedLuma + 32)) {
                        missingCount++
                        output[index] = 0xFFFF1744.toInt()
                    }
                }
            }
            shot.setPixels(output, 0, width, 0, 0, width, height)
            val coverage = if (expectedCount == 0) 100
                else (((expectedCount - missingCount) * 100f) / expectedCount).toInt().coerceIn(0, 100)
            return ScreenshotGapReport(shot, expectedCount, missingCount, coverage)
        } finally {
            if (ref !== reference && !ref.isRecycled) ref.recycle()
        }
    }
}
