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
import kotlin.math.max

data class VyroxStroke(
    val x1: Float,
    val y: Float,
    val x2: Float,
    val color: Int,
    val y2: Float = y
)

data class VyroxStrokePlan(
    val width: Int,
    val height: Int,
    val strokes: List<VyroxStroke>
)

/**
 * Full-area diagonal planner. Each source pixel is assigned to exactly one
 * diagonal family: even x-y diagonals run down-right, odd x+y diagonals run
 * down-left. Consecutive lines reverse direction, so traversal naturally
 * moves across the canvas in both diagonal directions rather than rastering
 * only from the top. Every pixel contributes to a colour run.
 */
object VyroxStrokePlanner {
    private const val MAX_PLAN_WIDTH = 512
    private const val MAX_PLAN_HEIGHT = 768

    fun build(bitmap: Bitmap, preserveExactColors: Boolean = false): VyroxStrokePlan {
        require(bitmap.width > 0 && bitmap.height > 0) { "Image is empty" }
        val targetWidth = minOf(MAX_PLAN_WIDTH, bitmap.width.coerceAtLeast(1))
        val targetHeight = max(1, (bitmap.height.toFloat() * targetWidth / bitmap.width).toInt().coerceAtMost(MAX_PLAN_HEIGHT))
        val scaled = Bitmap.createScaledBitmap(bitmap, targetWidth, targetHeight, true)
        val pixels = IntArray(targetWidth * targetHeight)
        scaled.getPixels(pixels, 0, targetWidth, 0, 0, targetWidth, targetHeight)
        if (scaled !== bitmap) scaled.recycle()

        val result = ArrayList<VyroxStroke>()
        fun addLine(points: List<Pair<Int, Int>>, reverse: Boolean) {
            if (points.isEmpty()) return
            val ordered = if (reverse) points.asReversed() else points
            var start = ordered.first()
            var end = start
            var key = colorKey(pixels[start.second * targetWidth + start.first])
            var red = 0; var green = 0; var blue = 0; var count = 0
            fun addPixel(p: Pair<Int, Int>) {
                val c = pixels[p.second * targetWidth + p.first]
                red += (c ushr 16) and 255
                green += (c ushr 8) and 255
                blue += c and 255
                count++
                end = p
            }
            fun flush() {
                if (count == 0) return
                val average = android.graphics.Color.rgb(red / count, green / count, blue / count)
                val outColor = if (preserveExactColors && ColorPalette.isLoaded) ColorPalette.nearestColor(average) else average
                result.add(VyroxStroke(
                    start.first.toFloat() / targetWidth,
                    start.second.toFloat() / targetHeight,
                    end.first.toFloat() / targetWidth,
                    outColor,
                    end.second.toFloat() / targetHeight
                ))
            }
            for (p in ordered) {
                val c = pixels[p.second * targetWidth + p.first]
                val nextKey = colorKey(c)
                if (nextKey != key && count > 0) {
                    flush()
                    start = p
                    red = 0; green = 0; blue = 0; count = 0
                    key = nextKey
                }
                addPixel(p)
            }
            flush()
        }

        var lineIndex = 0
        // x-y diagonals (down-right); only even offsets belong to this family.
        for (d in -(targetHeight - 1)..(targetWidth - 1)) {
            if (d % 2 != 0) continue
            val points = ArrayList<Pair<Int, Int>>()
            val yStart = maxOf(0, -d)
            val yEnd = minOf(targetHeight - 1, targetWidth - 1 - d)
            for (y in yStart..yEnd) points.add((y + d) to y)
            addLine(points, lineIndex++ % 2 == 1)
        }
        // x+y diagonals (down-left); only odd offsets fill the remaining pixels.
        for (sum in 0..(targetWidth + targetHeight - 2)) {
            if (sum % 2 == 0) continue
            val points = ArrayList<Pair<Int, Int>>()
            val yStart = maxOf(0, sum - (targetWidth - 1))
            val yEnd = minOf(targetHeight - 1, sum)
            for (y in yStart..yEnd) points.add((sum - y) to y)
            addLine(points, lineIndex++ % 2 == 1)
        }
        return VyroxStrokePlan(targetWidth, targetHeight, result)
    }

    private fun colorKey(color: Int): Int = color and 0x00FFFFFF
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
                val strokeWidth = (scale * 1.15f).coerceAtLeast(1.1f)
                for (index in 0 until count) {
                    val stroke = plan.strokes[index]
                    drawLine(
                        color = Color(stroke.color),
                        start = Offset(offsetX + stroke.x1 * contentWidth, offsetY + stroke.y * contentHeight),
                        end = Offset(offsetX + stroke.x2 * contentWidth, offsetY + stroke.y2 * contentHeight),
                        strokeWidth = strokeWidth,
                        cap = androidx.compose.ui.graphics.StrokeCap.Round
                    )
                }
            }
        }
    }
}
