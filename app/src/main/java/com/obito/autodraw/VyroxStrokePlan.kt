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
        // Fit both bounds with one scale factor so portrait images are never
        // squashed to the 512x768 planning rectangle.
        val scale = minOf(
            1f,
            MAX_PLAN_WIDTH.toFloat() / bitmap.width.coerceAtLeast(1),
            MAX_PLAN_HEIGHT.toFloat() / bitmap.height.coerceAtLeast(1)
        )
        val targetWidth = max(1, (bitmap.width * scale).toInt())
        val targetHeight = max(1, (bitmap.height * scale).toInt())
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

        // Sweep the WHOLE canvas in continuous diagonal passes. The previous
        // 32x32 tile traversal restarted direction at every tile edge, creating
        // visible square/block boundaries in the preview and in the generated path.
        // A global diagonal sweep has no tile seams and alternates travel direction.
        var diagonalIndex = 0
        for (diagonal in -(targetHeight - 1)..(targetWidth - 1)) {
            val points = ArrayList<Pair<Int, Int>>()
            val yStart = maxOf(0, -diagonal)
            val yEnd = minOf(targetHeight - 1, targetWidth - 1 - diagonal)
            for (py in yStart..yEnd) {
                points.add((py + diagonal) to py)
            }
            addLine(points, diagonalIndex++ % 2 == 1)
        }
        if (preserveExactColors && ColorPalette.isLoaded) {
            // Keep the manual target-app palette workflow grouped by swatch.
            val rank = (0 until ColorPalette.SLOT_COUNT)
                .associate { ColorPalette.swatchAt(it)!! to it }
            result.sortWith(compareBy<VyroxStroke> { rank[it.color] ?: Int.MAX_VALUE }
                .thenBy { it.y }.thenBy { it.x1 })
        }
        return VyroxStrokePlan(targetWidth, targetHeight, result)
    }

    // Merge tiny per-pixel colour fluctuations into stable tone bands. Exact
    // RGB grouping fragmented shaded gradients into thousands of one-pixel
    // strokes, which looked like little boxes. Final stroke colours still use
    // the averaged source colour (or nearest exact palette swatch in COLOR mode).
    private fun colorKey(color: Int): Int {
        val r = ((color ushr 16) and 255) shr 3
        val g = ((color ushr 8) and 255) shr 3
        val b = (color and 255) shr 3
        return (r shl 10) or (g shl 5) or b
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
