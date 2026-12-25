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
 * Collinear points are removed: only stroke starts, turns and ends are stored.
 */
object VyroxStrokePlanner {
    private const val MAX_PLAN_WIDTH = 512
    private const val MAX_PLAN_HEIGHT = 768
    private const val MAX_PLAN_PIXELS = 160_000
    private const val MAX_PIXELS_PER_STROKE = 10
    private const val COLOR_TOLERANCE_SQUARED = 22 * 22 * 3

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
        var red = 0
        var green = 0
        var blue = 0
        var count = 0
        var firstColor = 0
        var points = ArrayList<Float>(12)
        // A compact coverage map enforces that every planned pixel is visited
        // once, never skipped or visited twice by a sweep transition.
        val visited = ByteArray(pixels.size)
        var visitedCount = 0
        var lastVisitedX = -1
        var lastVisitedY = -1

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
            check(points.size <= MAX_PIXELS_PER_STROKE * 2) {
                "Stroke geometry exceeded the bounded point budget"
            }
            // COLOR plans arrive already quantized by ImageProcessor. Preserve
            // the exact palette swatch; a second nearest-colour lookup can move a
            // valid swatch to a neighbour when both fall in the same 5-bit RGB bin.
            val outColor = if (preserveExactColors) firstColor else
                android.graphics.Color.rgb(red / count, green / count, blue / count)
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
            val pixelIndex = y * targetWidth + x
            check(visited[pixelIndex].toInt() == 0) { "Drawing sweep visited a pixel twice" }
            if (visitedCount > 0) {
                val stepX = abs(x - lastVisitedX)
                val stepY = abs(y - lastVisitedY)
                check(max(stepX, stepY) == 1) { "Drawing sweep contains a disconnected jump" }
            }
            visited[pixelIndex] = 1
            visitedCount++
            lastVisitedX = x
            lastVisitedY = y
            val color = pixels[pixelIndex]
            val r = (color ushr 16) and 255
            val g = (color ushr 8) and 255
            val b = color and 255

            // COLOR mode must never merge two distinct palette swatches,
            // even when their RGB distance is small. Other modes can safely
            // smooth tiny pixel variations into short, bounded runs.
            if (preserveExactColors) {
                if (count > 0 && (color != firstColor || count >= MAX_PIXELS_PER_STROKE)) flush()
            } else if (count > 0) {
                val avgR = red / count
                val avgG = green / count
                val avgB = blue / count
                val dr = r - avgR
                val dg = g - avgG
                val db = b - avgB
                val distance = dr * dr + dg * dg + db * db
                // Split immediately at a strong edge, even if the current run
                // is only one pixel long. This prevents small eyes, thin lines,
                // and sharp corners from being averaged into their neighbours.
                if (distance > COLOR_TOLERANCE_SQUARED || count >= MAX_PIXELS_PER_STROKE) flush()
            }

            if (count == 0) {
                firstColor = color
                startX = x
                startY = y
                endX = x
                endY = y
                previousX = x
                previousY = y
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

            red += r
            green += g
            blue += b
            count++
        }

        // Traverse the complete canvas with a Hilbert space-filling curve.
        // Unlike row/column sweeps, this continuously turns through the whole
        // board in both axes, avoiding repeated horizontal scan-line artifacts.
        // The curve is generated on a power-of-two square and mapped to the
        // working rectangle. Duplicate mapped pixels are skipped; every
        // remaining step stays adjacent and every source pixel is covered.
        var side = 1
        while (side < max(targetWidth, targetHeight)) side = side shl 1
        fun hilbertPoint(distance: Int): Pair<Int, Int> {
            var t = distance
            var x = 0
            var y = 0
            var scale = 1
            while (scale < side) {
                val rx = 1 and (t / 2)
                val ry = 1 and (t xor rx)
                if (ry == 0) {
                    if (rx == 1) {
                        x = scale - 1 - x
                        y = scale - 1 - y
                    }
                    val swap = x
                    x = y
                    y = swap
                }
                x += scale * rx
                y += scale * ry
                t /= 4
                scale *= 2
            }
            return x to y
        }
        for (distance in 0 until side * side) {
            val (curveX, curveY) = hilbertPoint(distance)
            val x = (curveX.toLong() * targetWidth / side).toInt().coerceIn(0, targetWidth - 1)
            val y = (curveY.toLong() * targetHeight / side).toInt().coerceIn(0, targetHeight - 1)
            val pixelIndex = y * targetWidth + x
            if (visited[pixelIndex].toInt() == 0) visit(x, y)
        }
        flush()
        check(visitedCount == pixels.size) {
            "Drawing sweep missed " + (pixels.size - visitedCount) + " pixels"
        }

        if (preserveExactColors && ColorPalette.isLoaded) {
            val rank = (0 until ColorPalette.SLOT_COUNT)
                .associate { ColorPalette.swatchAt(it)!! to it }
            // Kotlin's stable sort preserves Hilbert traversal order within
            // each colour group. Do not re-sort by y/x: that recreates stripes.
            result.sortBy { rank[it.color] ?: Int.MAX_VALUE }
        }
        return VyroxStrokePlan(targetWidth, targetHeight, result)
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
