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
import androidx.compose.ui.graphics.Path
import kotlin.math.max
import kotlin.math.sqrt

/**
 * A drawing stroke may be a polyline. The point list is normalized to [0,1]
 * and preserves turns between adjacent scan rows.
 */
data class VyroxStroke(
    val x1: Float,
    val y: Float,
    val x2: Float,
    val color: Int,
    val y2: Float = y,
    val pathPoints: FloatArray = floatArrayOf()
)

data class VyroxStrokePlan(
    val width: Int,
    val height: Int,
    val strokes: List<VyroxStroke>
)

/**
 * Full-image serpentine planner. It visits every pixel once, alternating
 * horizontal direction on each row. Adjacent rows connect at their shared
 * edge, producing continuous left/right, up/down and turning paths rather
 * than restarting isolated diagonal/tile sweeps.
 *
 * Collinear points are removed: only stroke starts, turns and ends are stored.
 */
object VyroxStrokePlanner {
    private const val MAX_PLAN_WIDTH = 384
    private const val MAX_PLAN_HEIGHT = 576
    private const val MAX_PLAN_PIXELS = 100_000

    fun build(bitmap: Bitmap, preserveExactColors: Boolean = false): VyroxStrokePlan {
        require(bitmap.width > 0 && bitmap.height > 0) { "Image is empty" }
        val pixelScale = sqrt(
            MAX_PLAN_PIXELS.toFloat() / (bitmap.width.toLong() * bitmap.height.toLong()).coerceAtLeast(1L)
        )
        val scale = minOf(
            1f,
            MAX_PLAN_WIDTH.toFloat() / bitmap.width.coerceAtLeast(1),
            MAX_PLAN_HEIGHT.toFloat() / bitmap.height.coerceAtLeast(1),
            pixelScale
        )
        val targetWidth = max(1, (bitmap.width * scale).toInt())
        val targetHeight = max(1, (bitmap.height * scale).toInt())
        val scaled = Bitmap.createScaledBitmap(bitmap, targetWidth, targetHeight, true)
        val pixels = IntArray(targetWidth * targetHeight)
        scaled.getPixels(pixels, 0, targetWidth, 0, 0, targetWidth, targetHeight)
        if (scaled !== bitmap) scaled.recycle()

        val result = ArrayList<VyroxStroke>()
        var startX = 0
        var startY = 0
        var endX = 0
        var endY = 0
        var previousX = 0
        var previousY = 0
        var previousDx = 0
        var previousDy = 0
        var key = 0
        var red = 0
        var green = 0
        var blue = 0
        var count = 0
        var points = ArrayList<Float>(12)

        fun appendPoint(x: Int, y: Int) {
            val nx = x.toFloat() / targetWidth
            val ny = y.toFloat() / targetHeight
            val last = points.size
            if (last < 2 || points[last - 2] != nx || points[last - 1] != ny) {
                points.add(nx)
                points.add(ny)
            }
        }

        fun flush() {
            if (count == 0) return
            appendPoint(endX, endY)
            val average = android.graphics.Color.rgb(red / count, green / count, blue / count)
            val outColor = if (preserveExactColors && ColorPalette.isLoaded) {
                ColorPalette.nearestColor(average)
            } else average
            // Straight and single-pixel runs use the compact x/y fields;
            // allocate a polyline array only when the stroke contains real turns.
            val path = if (points.size > 4) points.toFloatArray() else floatArrayOf()
            result.add(
                VyroxStroke(
                    startX.toFloat() / targetWidth,
                    startY.toFloat() / targetHeight,
                    endX.toFloat() / targetWidth,
                    outColor,
                    endY.toFloat() / targetHeight,
                    path
                )
            )
            points = ArrayList(12)
            count = 0
            red = 0
            green = 0
            blue = 0
            previousDx = 0
            previousDy = 0
        }

        fun visit(x: Int, y: Int) {
            val color = pixels[y * targetWidth + x]
            val nextKey = colorKey(color)
            if (count > 0 && nextKey != key) flush()

            if (count == 0) {
                startX = x
                startY = y
                endX = x
                endY = y
                previousX = x
                previousY = y
                key = nextKey
                appendPoint(x, y)
            } else {
                val dx = x - previousX
                val dy = y - previousY
                if ((previousDx != 0 || previousDy != 0) &&
                    (dx != previousDx || dy != previousDy)
                ) {
                    appendPoint(previousX, previousY)
                }
                previousDx = dx
                previousDy = dy
                previousX = x
                previousY = y
                endX = x
                endY = y
            }

            red += (color ushr 16) and 255
            green += (color ushr 8) and 255
            blue += color and 255
            count++
            // Keep each persisted/accessibility polyline bounded. When the
            // turn list reaches 511 points, flush at this pixel; the next
            // pixel begins a new stroke at its adjacent position.
            if (points.size >= 1022) flush()
        }

        // Alternate paired diagonal sweeps with paired horizontal serpentine
        // sweeps. Every pixel is visited exactly once and each successive point
        // is adjacent, while the drawing direction changes across all axes.
        var bandY = 0
        var bandIndex = 0
        while (bandY + 1 < targetHeight) {
            if (bandIndex % 2 == 0) {
                for (x in 0 until targetWidth) visit(x, bandY + (x and 1))
                for (x in targetWidth - 1 downTo 0) visit(x, bandY + 1 - (x and 1))
            } else {
                for (x in 0 until targetWidth) visit(x, bandY)
                for (x in targetWidth - 1 downTo 0) visit(x, bandY + 1)
            }
            bandY += 2
            bandIndex++
        }
        if (bandY < targetHeight) {
            for (x in 0 until targetWidth) visit(x, bandY)
        }
        flush()

        if (preserveExactColors && ColorPalette.isLoaded) {
            val rank = (0 until ColorPalette.SLOT_COUNT)
                .associate { ColorPalette.swatchAt(it)!! to it }
            result.sortWith(
                compareBy<VyroxStroke> { rank[it.color] ?: Int.MAX_VALUE }
                    .thenBy { it.y }.thenBy { it.x1 }
            )
        }
        return VyroxStrokePlan(targetWidth, targetHeight, result)
    }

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
                    if (stroke.pathPoints.size >= 4) {
                        val path = Path()
                        path.moveTo(
                            offsetX + stroke.pathPoints[0] * contentWidth,
                            offsetY + stroke.pathPoints[1] * contentHeight
                        )
                        var point = 2
                        while (point + 1 < stroke.pathPoints.size) {
                            path.lineTo(
                                offsetX + stroke.pathPoints[point] * contentWidth,
                                offsetY + stroke.pathPoints[point + 1] * contentHeight
                            )
                            point += 2
                        }
                        drawPath(path, Color(stroke.color), style = androidx.compose.ui.graphics.drawscope.Stroke(
                            width = strokeWidth,
                            cap = androidx.compose.ui.graphics.StrokeCap.Round
                        ))
                    } else {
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
}
