package com.obito.autodraw

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Deterministic region-aware ordering and source-image diagnostics.
 * This optimizes the order of existing raster strokes; it does not claim
 * camera-based physical gap detection or calibrated brush-width coverage.
 */
data class VyroxImageDiagnostics(
    val width: Int,
    val height: Int,
    val edgeDensity: Int,
    val detailLevel: String,
    val strokeCount: Int,
    val estimatedSeconds: Long,
    val suggestedMode: String
)

object VyroxSmartOptimizer {
    // Small regions preserve local detail while allowing non-linear traversal.
    private const val TILE = 32

    fun order(
        strokes: List<VyroxStroke>,
        pixels: IntArray,
        width: Int,
        height: Int,
        preserveExactColors: Boolean
    ): List<VyroxStroke> {
        if (strokes.size < 2 || preserveExactColors) return strokes
        val tilesX = (width + TILE - 1) / TILE
        val tilesY = (height + TILE - 1) / TILE
        val scores = HashMap<Int, Int>()
        for (ty in 0 until tilesY) for (tx in 0 until tilesX) {
            var score = 0
            val x0 = tx * TILE
            val y0 = ty * TILE
            for (y in y0 until min(y0 + TILE, height) step 2) {
                for (x in x0 until min(x0 + TILE, width) step 2) {
                    val i = y * width + x
                    val c = pixels[i]
                    val lum = luminance(c)
                    if (x + 1 < width && abs(lum - luminance(pixels[i + 1])) > 22) score++
                    if (y + 1 < height && abs(lum - luminance(pixels[i + width])) > 22) score++
                }
            }
            scores[ty * tilesX + tx] = score
        }
        // Alternate tile rows; visit the most detailed regions first within
        // each band, then serpentine within each tile to avoid long resets.
        val tileRank = HashMap<Int, Int>()
        var rank = 0
        for (ty in 0 until tilesY) {
            val xs = if (ty % 2 == 0) (0 until tilesX).toList() else (0 until tilesX).reversed()
            val ordered = xs.sortedWith(compareByDescending<Int> { scores[ty * tilesX + it] }
                .thenBy { if (ty % 2 == 0) it else -it })
            for (tx in ordered) tileRank[ty * tilesX + tx] = rank++
        }
        return strokes.sortedWith(
            compareBy<VyroxStroke> {
                val x = (it.x1.coerceIn(0f, .9999f) * width).toInt()
                val y = (it.y.coerceIn(0f, .9999f) * height).toInt()
                tileRank[(y / TILE) * tilesX + (x / TILE)] ?: Int.MAX_VALUE
            }.thenBy { it.y.toInt() / TILE }
                .thenBy {
                    val row = (it.y * height).toInt()
                    val tileX = (it.x1 * width).toInt() / TILE
                    if ((row / TILE) % 2 == 0) it.x1 else -it.x1
                }
        )
    }

    fun diagnose(bitmap: Bitmap, strokeCount: Int): VyroxImageDiagnostics {
        val w = bitmap.width
        val h = bitmap.height
        val sampleW = min(w, 256)
        val sampleH = min(h, 256)
        val sample = Bitmap.createScaledBitmap(bitmap, sampleW, sampleH, true)
        val pixels = IntArray(sampleW * sampleH)
        sample.getPixels(pixels, 0, sampleW, 0, 0, sampleW, sampleH)
        if (sample !== bitmap) sample.recycle()
        var edges = 0
        var tested = 0
        var saturationTotal = 0L
        for (y in 0 until sampleH - 1 step 2) for (x in 0 until sampleW - 1 step 2) {
            val color = pixels[y * sampleW + x]
            val l = luminance(color)
            val r = (color ushr 16) and 255
            val g = (color ushr 8) and 255
            val b = color and 255
            saturationTotal += (max(r, max(g, b)) - min(r, min(g, b))).toLong()
            val dx = abs(l - luminance(pixels[y * sampleW + x + 1]))
            val dy = abs(l - luminance(pixels[(y + 1) * sampleW + x]))
            if (dx + dy > 38) edges++
            tested++
        }
        val density = if (tested == 0) 0 else edges * 100 / tested
        val seconds = max(1L, strokeCount.toLong() * 120L / 1000L)
        val averageSaturation = if (tested == 0) 0 else (saturationTotal / tested).toInt()
        val suggestion = when {
            averageSaturation >= 42 -> "COLOR"
            density >= 25 -> "OUTLINE"
            density >= 12 -> "SKETCH"
            else -> "SHADING"
        }
        return VyroxImageDiagnostics(
            w, h, density,
            when { density >= 28 -> "HIGH DETAIL"; density >= 12 -> "BALANCED DETAIL"; else -> "LOW DETAIL" },
            strokeCount, seconds, suggestion
        )
    }

    private fun luminance(color: Int): Int {
        val r = (color ushr 16) and 255
        val g = (color ushr 8) and 255
        val b = color and 255
        return (r * 299 + g * 587 + b * 114) / 1000
    }
}
