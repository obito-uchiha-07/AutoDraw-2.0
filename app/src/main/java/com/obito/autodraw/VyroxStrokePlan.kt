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
    val color: Int
)

data class VyroxStrokePlan(
    val width: Int,
    val height: Int,
    val strokes: List<VyroxStroke>
)

/**
 * Dense raster-to-gesture planner.
 *
 * Every output row is visited (not every second row), and every horizontal
 * sample is visited (not every second pixel). Adjacent colour runs meet at
 * their boundaries. Rows use alternating directions to avoid the old
 * top-to-bottom, full-width reset pattern and reduce dead travel.
 *
 * Android/target-app brush width still controls physical coverage, so the
 * planner deliberately overlaps the preview raster slightly and keeps
 * neighbouring gesture paths one source pixel apart.
 */
object VyroxStrokePlanner {
    private const val MAX_PLAN_WIDTH = 512
    private const val MAX_PLAN_HEIGHT = 768

    fun build(bitmap: Bitmap, preserveExactColors: Boolean = false): VyroxStrokePlan {
        require(bitmap.width > 0 && bitmap.height > 0) { "Image is empty" }
        val targetWidth = minOf(MAX_PLAN_WIDTH, bitmap.width.coerceAtLeast(1))
        val targetHeight = max(
            1,
            (bitmap.height.toFloat() * targetWidth / bitmap.width)
                .toInt().coerceAtMost(MAX_PLAN_HEIGHT)
        )
        val scaled = Bitmap.createScaledBitmap(bitmap, targetWidth, targetHeight, true)
        val pixels = IntArray(targetWidth * targetHeight)
        scaled.getPixels(pixels, 0, targetWidth, 0, 0, targetWidth, targetHeight)
        if (scaled !== bitmap) scaled.recycle()

        val result = ArrayList<VyroxStroke>()
        for (y in 0 until targetHeight) {
            val reverse = y % 2 == 1
            var runStart = if (reverse) targetWidth - 1 else 0
            var previousX = runStart
            var firstColor = pixels[y * targetWidth + runStart]
            var runKey = colorKey(firstColor, preserveExactColors)
            var red = 0
            var green = 0
            var blue = 0
            var count = 0

            fun addSample(color: Int) {
                red += (color ushr 16) and 255
                green += (color ushr 8) and 255
                blue += color and 255
                count++
            }

            fun flushRun(endX: Int) {
                if (count == 0) return
                result.add(
                    makeStroke(
                        runStart, endX, y, red, green, blue, count,
                        targetWidth, targetHeight, preserveExactColors
                    )
                )
            }

            for (step in 0 until targetWidth) {
                val x = if (reverse) targetWidth - 1 - step else step
                val color = pixels[y * targetWidth + x]
                val key = colorKey(color, preserveExactColors)
                if (key != runKey && count > 0) {
                    flushRun(previousX)
                    runStart = x
                    red = 0
                    green = 0
                    blue = 0
                    count = 0
                    runKey = key
                }
                firstColor = color
                addSample(color)
                previousX = x
            }
            flushRun(previousX)
        }

        // COLOR mode must group exact palette swatches so the existing manual
        // brush-selection workflow remains valid. Other modes retain the
        // serpentine path order generated above.
        if (preserveExactColors && ColorPalette.isLoaded) {
            val rank = (0 until ColorPalette.SLOT_COUNT)
                .associate { ColorPalette.swatchAt(it)!! to it }
            result.sortWith(
                compareBy<VyroxStroke> { rank[it.color] ?: Int.MAX_VALUE }
                    .thenBy { it.y }
                    .thenBy { if (it.y.toInt() % 2 == 0) it.x1 else -it.x1 }
            )
        } else {
            val ordered = VyroxSmartOptimizer.order(
                result, pixels, targetWidth, targetHeight, preserveExactColors
            )
            result.clear()
            result.addAll(ordered)
        }
        return VyroxStrokePlan(targetWidth, targetHeight, result)
    }

    private fun colorKey(color: Int, preserveExactColors: Boolean): Int {
        if (preserveExactColors) return color and 0x00FFFFFF
        val red = ((color ushr 16) and 255) shr 4
        val green = ((color ushr 8) and 255) shr 4
        val blue = (color and 255) shr 4
        return (red shl 8) or (green shl 4) or blue
    }

    private fun makeStroke(
        start: Int,
        end: Int,
        y: Int,
        red: Int,
        green: Int,
        blue: Int,
        count: Int,
        width: Int,
        height: Int,
        preserveExactColors: Boolean
    ): VyroxStroke {
        val average = android.graphics.Color.rgb(red / count, green / count, blue / count)
        val color = if (preserveExactColors && ColorPalette.isLoaded) {
            ColorPalette.nearestColor(average)
        } else {
            average
        }
        return VyroxStroke(
            start.toFloat() / width,
            y.toFloat() / height,
            end.toFloat() / width,
            color
        )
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
                // A slight overlap closes raster seams in preview. Actual
                // physical coverage also depends on the selected target brush.
                val strokeWidth = (scale * 1.35f).coerceAtLeast(1.25f)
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
