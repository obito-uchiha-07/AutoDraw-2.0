package com.obito.autodraw

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.IntSize
import kotlin.math.max

data class VyroxStroke(
    val x1: Float,
    val y: Float,
    val x2: Float,
    val color: Int
)

data class VyroxStrokePlan(
    val width: Int,
    val height: Int,
    val strokes: List<VyroxStroke>
)

/**
 * Converts the processed bitmap into a deterministic, ordered horizontal stroke plan.
 * Both final preview and progressive mirror render this exact same plan.
 */
object VyroxStrokePlanner {
    fun build(bitmap: Bitmap, preserveExactColors: Boolean = false): VyroxStrokePlan {
        val targetWidth = 240
        val targetHeight = max(1, (bitmap.height.toFloat() * targetWidth / bitmap.width).toInt().coerceAtMost(360))
        val scaled = Bitmap.createScaledBitmap(bitmap, targetWidth, targetHeight, true)
        val pixels = IntArray(targetWidth * targetHeight)
        scaled.getPixels(pixels, 0, targetWidth, 0, 0, targetWidth, targetHeight)
        if (scaled !== bitmap) scaled.recycle()

        val result = ArrayList<VyroxStroke>()
        val rowStep = 2
        val xStep = 2
        for (y in 0 until targetHeight step rowStep) {
            var start = 0
            var lastKey = colorKey(pixels[y * targetWidth], preserveExactColors)
            var colorSumR = 0
            var colorSumG = 0
            var colorSumB = 0
            var count = 0
            var x = 0
            while (x < targetWidth) {
                val color = pixels[y * targetWidth + x]
                val key = colorKey(color, preserveExactColors)
                if (key != lastKey && count > 0) {
                    result.add(makeStroke(start, x - xStep, y, colorSumR, colorSumG, colorSumB, count, targetWidth, targetHeight, preserveExactColors))
                    start = x
                    colorSumR = 0; colorSumG = 0; colorSumB = 0; count = 0
                }
                lastKey = key
                colorSumR += (color ushr 16) and 255
                colorSumG += (color ushr 8) and 255
                colorSumB += color and 255
                count++
                x += xStep
            }
            if (count > 0) result.add(makeStroke(start, targetWidth - 1, y, colorSumR, colorSumG, colorSumB, count, targetWidth, targetHeight, preserveExactColors))
        }
        if (preserveExactColors && ColorPalette.isLoaded) {
            val rank = (0 until ColorPalette.SLOT_COUNT).associate { ColorPalette.swatchAt(it)!! to it }
            result.sortWith(compareBy<VyroxStroke> { rank[it.color] ?: Int.MAX_VALUE }.thenBy { it.y }.thenBy { it.x1 })
        }
        return VyroxStrokePlan(targetWidth, targetHeight, result)
    }

    private fun colorKey(c: Int, preserveExactColors: Boolean): Int {
        if (preserveExactColors) return c and 0x00FFFFFF
        val r = ((c ushr 16) and 255) shr 4
        val g = ((c ushr 8) and 255) shr 4
        val b = (c and 255) shr 4
        return (r shl 8) or (g shl 4) or b
    }

    private fun makeStroke(start: Int, end: Int, y: Int, r: Int, g: Int, b: Int, count: Int, w: Int, h: Int, preserveExactColors: Boolean): VyroxStroke {
        val average = android.graphics.Color.rgb(r / count, g / count, b / count)
        val color = if (preserveExactColors && ColorPalette.isLoaded) ColorPalette.nearestColor(average) else average
        return VyroxStroke(start.toFloat() / w, y.toFloat() / h, max(start, end).toFloat() / w, color)
    }
}

@Composable
fun VyroxStrokeCanvas(plan: VyroxStrokePlan?, completed: Int, modifier: Modifier = Modifier) {
    Box(modifier.background(Color.White)) {
        if (plan != null) {
            Canvas(Modifier.fillMaxSize()) {
                val count = completed.coerceIn(0, plan.strokes.size)
                val scale = minOf(size.width / plan.width.toFloat(), size.height / plan.height.toFloat())
                val contentWidth = plan.width * scale
                val contentHeight = plan.height * scale
                val offsetX = (size.width - contentWidth) / 2f
                val offsetY = (size.height - contentHeight) / 2f
                val strokeWidth = (scale * 1.8f).coerceAtLeast(1f)
                for (index in 0 until count) {
                    val stroke = plan.strokes[index]
                    drawLine(
                        color = Color(stroke.color),
                        start = Offset(offsetX + stroke.x1 * contentWidth, offsetY + stroke.y * contentHeight),
                        end = Offset(offsetX + stroke.x2 * contentWidth, offsetY + stroke.y * contentHeight),
                        strokeWidth = strokeWidth,
                        cap = androidx.compose.ui.graphics.StrokeCap.Round
                    )
                }
            }
        }
    }
}