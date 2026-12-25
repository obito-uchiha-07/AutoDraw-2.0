package com.obito.autodraw

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import android.graphics.Path as AndroidPath
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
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
 * Collinear points are removed: only stroke starts, turns and ends are stored.\n * Strokes span up to 64 source pixels so they remain long enough to be\n * recognised as drawing movement after fitting the image into a phone frame.
 */
object VyroxStrokePlanner {
    // Restored from the first Android drawing engine: a compact 240px raster,
    // sampled every 2px and emitted as long horizontal row segments.
    private const val TARGET_WIDTH = 240
    private const val MAX_HEIGHT = 360
    private const val ROW_STEP = 2
    private const val X_STEP = 2

    fun build(bitmap: Bitmap, preserveExactColors: Boolean = false): VyroxStrokePlan {
        require(bitmap.width > 0 && bitmap.height > 0) { "Image is empty" }
        val targetHeight = max(1, (bitmap.height.toFloat() * TARGET_WIDTH / bitmap.width)
            .toInt().coerceAtMost(MAX_HEIGHT))
        val scaled = Bitmap.createScaledBitmap(bitmap, TARGET_WIDTH, targetHeight, true)
        val pixels = IntArray(TARGET_WIDTH * targetHeight)
        scaled.getPixels(pixels, 0, TARGET_WIDTH, 0, 0, TARGET_WIDTH, targetHeight)
        if (scaled !== bitmap) scaled.recycle()

        val result = ArrayList<VyroxStroke>()
        for (y in 0 until targetHeight step ROW_STEP) {
            // One long, continuous row traversal. Alternate direction each row
            // so the finger path naturally snakes left/right without jumps.
            val reverse = ((y / ROW_STEP) and 1) == 1
            val firstX = if (reverse) TARGET_WIDTH - 1 else 0
            val lastX = if (reverse) 0 else TARGET_WIDTH - 1
            val step = if (reverse) -X_STEP else X_STEP
            var segmentStart = firstX
            var segmentColor = pixels[y * TARGET_WIDTH + firstX]
            var red = 0
            var green = 0
            var blue = 0
            var count = 0

            fun colorKey(color: Int): Int = if (preserveExactColors) color else {
                val r = ((color ushr 16) and 255) shr 4
                val g = ((color ushr 8) and 255) shr 4
                val b = (color and 255) shr 4
                (r shl 8) or (g shl 4) or b
            }

            fun flush(endX: Int) {
                if (count == 0) return
                val outColor = if (preserveExactColors) segmentColor else
                    android.graphics.Color.rgb(red / count, green / count, blue / count)
                // In monochrome modes the target app keeps one manually chosen
                // brush colour. Sending near-white background runs as gestures
                // wastes touches and can paint the entire canvas solid. Keep
                // actual ink/detail runs; COLOR mode still retains every swatch.
                if (!preserveExactColors) {
                    val luminance = (
                        android.graphics.Color.red(outColor) * 299 +
                            android.graphics.Color.green(outColor) * 587 +
                            android.graphics.Color.blue(outColor) * 114
                        ) / 1000
                    if (luminance >= 246) return
                }
                result.add(
                    VyroxStroke(
                        segmentStart.toFloat() / TARGET_WIDTH,
                        y.toFloat() / targetHeight,
                        endX.toFloat() / TARGET_WIDTH,
                        outColor,
                        y.toFloat() / targetHeight
                    )
                )
            }

            var x = firstX
            while (if (step > 0) x <= lastX else x >= lastX) {
                val color = pixels[y * TARGET_WIDTH + x]
                if (count > 0 && colorKey(color) != colorKey(segmentColor)) {
                    flush(x - step)
                    segmentStart = x
                    segmentColor = color
                    red = 0
                    green = 0
                    blue = 0
                    count = 0
                }
                red += (color ushr 16) and 255
                green += (color ushr 8) and 255
                blue += color and 255
                count++
                x += step
            }
            flush(lastX)
        }
        return VyroxStrokePlan(TARGET_WIDTH, targetHeight, result)
    }
}

/**
 * Incremental preview renderer. A plan is rasterized once into a small bitmap;
 * live progress appends only newly completed strokes instead of rebuilding
 * tens of thousands of Compose Paths on every progress update.
 */
private class StrokePreviewCache(val plan: VyroxStrokePlan) {
    val bitmap: Bitmap = Bitmap.createBitmap(plan.width, plan.height, Bitmap.Config.ARGB_8888)
    private val canvas = AndroidCanvas(bitmap)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 1.15f
    }
    var renderedCount: Int = 0
        private set

    init {
        bitmap.eraseColor(android.graphics.Color.WHITE)
    }

    @Synchronized
    fun renderUntil(requested: Int) {
        if (bitmap.isRecycled) return
        val target = requested.coerceIn(0, plan.strokes.size)
        if (target < renderedCount) {
            bitmap.eraseColor(android.graphics.Color.WHITE)
            renderedCount = 0
        }
        for (index in renderedCount until target) {
            val stroke = plan.strokes[index]
            paint.color = stroke.color
            if (stroke.pathPoints.size >= 4) {
                val path = AndroidPath()
                path.moveTo(
                    stroke.pathPoints[0] * plan.width,
                    stroke.pathPoints[1] * plan.height
                )
                var point = 2
                while (point + 1 < stroke.pathPoints.size) {
                    path.lineTo(
                        stroke.pathPoints[point] * plan.width,
                        stroke.pathPoints[point + 1] * plan.height
                    )
                    point += 2
                }
                canvas.drawPath(path, paint)
            } else {
                canvas.drawLine(
                    stroke.x1 * plan.width,
                    stroke.y * plan.height,
                    stroke.x2 * plan.width,
                    stroke.y2 * plan.height,
                    paint
                )
            }
        }
        renderedCount = target
    }

    @Synchronized
    fun recycle() {
        if (!bitmap.isRecycled) bitmap.recycle()
    }
}

@Composable
fun VyroxStrokeCanvas(plan: VyroxStrokePlan?, completed: Int, modifier: Modifier = Modifier) {
    val cache = remember(plan) { plan?.let(::StrokePreviewCache) }
    val previewImage = remember(cache) { cache?.bitmap?.asImageBitmap() }
    var renderedVersion by remember(cache) { mutableIntStateOf(0) }

    DisposableEffect(cache) {
        onDispose { cache?.recycle() }
    }

    LaunchedEffect(cache, completed) {
        val current = cache ?: return@LaunchedEffect
        withContext(Dispatchers.Default) {
            current.renderUntil(completed)
        }
        renderedVersion = current.renderedCount
    }

    Box(modifier.background(Color.White)) {
        if (cache != null && previewImage != null) {
            Canvas(Modifier.fillMaxSize()) {
                // Reading this state invalidates the canvas only after a new
                // incremental bitmap segment has finished rendering.
                val version = renderedVersion
                val currentPlan = cache.plan
                if (version >= 0) {
                    val scale = minOf(size.width / currentPlan.width.toFloat(), size.height / currentPlan.height.toFloat())
                    val contentWidth = (currentPlan.width * scale).toInt().coerceAtLeast(1)
                    val contentHeight = (currentPlan.height * scale).toInt().coerceAtLeast(1)
                    val offsetX = ((size.width - contentWidth) / 2f).toInt()
                    val offsetY = ((size.height - contentHeight) / 2f).toInt()
                    drawImage(
                        previewImage,
                        dstOffset = IntOffset(offsetX, offsetY),
                        dstSize = IntSize(contentWidth, contentHeight)
                    )
                }
            }
        }
    }
}
