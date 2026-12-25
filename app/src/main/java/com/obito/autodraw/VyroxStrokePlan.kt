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
    private const val TARGET_WIDTH = 320
    private const val MAX_HEIGHT = 480
    private const val MONO_BLOCK = 6
    private const val VERTICAL_REINFORCEMENT_STEP = 4

    fun build(bitmap: Bitmap, preserveExactColors: Boolean = false): VyroxStrokePlan {
        require(bitmap.width > 0 && bitmap.height > 0) { "Image is empty" }
        val fitScale = minOf(TARGET_WIDTH.toFloat() / bitmap.width, MAX_HEIGHT.toFloat() / bitmap.height)
        val targetWidth = max(1, (bitmap.width * fitScale).toInt())
        val targetHeight = max(1, (bitmap.height * fitScale).toInt())
        val scaled = Bitmap.createScaledBitmap(bitmap, targetWidth, targetHeight, !preserveExactColors)
        val pixels = IntArray(targetWidth * targetHeight)
        scaled.getPixels(pixels, 0, targetWidth, 0, 0, targetWidth, targetHeight)
        if (scaled !== bitmap) scaled.recycle()

        val strokes = ArrayList<VyroxStroke>()
        fun quantizedKey(color: Int): Int {
            val r = android.graphics.Color.red(color) shr 5
            val g = android.graphics.Color.green(color) shr 5
            val blue = android.graphics.Color.blue(color) shr 5
            return (r shl 6) or (g shl 3) or blue
        }

        // Scan every horizontal row edge-to-edge, then add full-height vertical
        // reinforcement lines. No 32px tile boundaries or skipped tile areas.
        fun emitFullLine(horizontal: Boolean, fixed: Int, reverse: Boolean) {
            val length = if (horizontal) targetWidth else targetHeight
            val block = if (preserveExactColors) 1 else MONO_BLOCK
            var cursor = if (reverse) length - 1 else 0
            val step = if (reverse) -1 else 1
            var runStart = cursor
            var runKey = Int.MIN_VALUE
            var runColor = 0
            var red = 0
            var green = 0
            var blue = 0
            var samples = 0

            fun readPixel(position: Int): Int {
                val px = if (horizontal) position else fixed
                val py = if (horizontal) fixed else position
                return pixels[py * targetWidth + px]
            }
            fun flush(end: Int) {
                if (samples == 0) return
                val color = if (preserveExactColors) runColor else
                    android.graphics.Color.rgb(red / samples, green / samples, blue / samples)
                val luminance = (android.graphics.Color.red(color) * 299 +
                    android.graphics.Color.green(color) * 587 +
                    android.graphics.Color.blue(color) * 114) / 1000
                if (luminance < 250) {
                    val x1 = if (horizontal) runStart else fixed
                    val y1 = if (horizontal) fixed else runStart
                    val x2 = if (horizontal) end else fixed
                    val y2 = if (horizontal) fixed else end
                    strokes.add(VyroxStroke(
                        x1.toFloat() / targetWidth,
                        y1.toFloat() / targetHeight,
                        x2.toFloat() / targetWidth,
                        color,
                        y2.toFloat() / targetHeight
                    ))
                }
            }

            while (if (step > 0) cursor < length else cursor >= 0) {
                val blockEnd = if (step > 0) minOf(length - 1, cursor + block - 1)
                    else max(0, cursor - block + 1)
                var localRed = 0
                var localGreen = 0
                var localBlue = 0
                var localCount = 0
                var samplePosition = cursor
                while (if (step > 0) samplePosition <= blockEnd else samplePosition >= blockEnd) {
                    val px = readPixel(samplePosition)
                    localRed += android.graphics.Color.red(px)
                    localGreen += android.graphics.Color.green(px)
                    localBlue += android.graphics.Color.blue(px)
                    localCount++
                    samplePosition += step
                }
                val average = android.graphics.Color.rgb(
                    localRed / localCount, localGreen / localCount, localBlue / localCount
                )
                val key = if (preserveExactColors) average else quantizedKey(average)
                if (samples > 0 && key != runKey) {
                    flush(if (step > 0) cursor - 1 else cursor + 1)
                    red = 0
                    green = 0
                    blue = 0
                    samples = 0
                }
                if (samples == 0) {
                    runStart = cursor
                    runKey = key
                    runColor = average
                }
                red += localRed
                green += localGreen
                blue += localBlue
                samples += localCount
                cursor = if (step > 0) blockEnd + 1 else blockEnd - 1
            }
            flush(if (step > 0) length - 1 else 0)
        }

        // Artist-like roaming route: visit rows from the centre outward,
        // alternating above/below the centre instead of sweeping top-to-bottom.
        // Each row reverses direction, so the route snakes across the full frame.
        val rowOrder = ArrayList<Int>(targetHeight)
        val middleY = targetHeight / 2
        rowOrder.add(middleY)
        for (distance in 1..max(middleY, targetHeight - middleY)) {
            val upper = middleY - distance
            val lower = middleY + distance
            if (upper >= 0) rowOrder.add(upper)
            if (lower < targetHeight) rowOrder.add(lower)
        }
        rowOrder.forEachIndexed { index, y ->
            emitFullLine(horizontal = true, fixed = y, reverse = index % 2 == 1)
        }

        // Cross-frame vertical passes also roam from the centre outwards.
        // This gives the drawing multiple directions without leaving tile gaps.
        val columnOrder = ArrayList<Int>()
        val middleX = targetWidth / 2
        columnOrder.add(middleX)
        for (distance in VERTICAL_REINFORCEMENT_STEP..max(middleX, targetWidth - middleX)
            step VERTICAL_REINFORCEMENT_STEP) {
            val left = middleX - distance
            val right = middleX + distance
            if (left >= 0) columnOrder.add(left)
            if (right < targetWidth) columnOrder.add(right)
        }
        columnOrder.forEachIndexed { index, x ->
            emitFullLine(
                horizontal = false,
                fixed = x,
                reverse = index % 2 == 1
            )
        }

        if (preserveExactColors) {
            val paletteOrder = (0 until ColorPalette.SLOT_COUNT).associate { index ->
                (ColorPalette.swatchAt(index) ?: 0) to index
            }
            strokes.sortBy { paletteOrder[it.color] ?: Int.MAX_VALUE }
        }
        return VyroxStrokePlan(targetWidth, targetHeight, strokes)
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
