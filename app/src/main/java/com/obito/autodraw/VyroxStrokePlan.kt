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
    // A denser raster improves facial features, thin contours and small details.
    // Tiles alternate scan direction so the route moves horizontally and vertically
    // across the complete image instead of repeatedly sweeping only horizontal rows.
    private const val TARGET_WIDTH = 320
    private const val MAX_HEIGHT = 480
    private const val TILE_SIZE = 32

    fun build(bitmap: Bitmap, preserveExactColors: Boolean = false): VyroxStrokePlan {
        require(bitmap.width > 0 && bitmap.height > 0) { "Image is empty" }
        val fitScale = minOf(TARGET_WIDTH.toFloat() / bitmap.width, MAX_HEIGHT.toFloat() / bitmap.height)
        val targetWidth = max(1, (bitmap.width * fitScale).toInt())
        val targetHeight = max(1, (bitmap.height * fitScale).toInt())
        // Fit within the detail budget without stretching portrait or landscape images.
        // Nearest-neighbour scaling is essential for COLOR: filtered scaling
        // invents blended RGB values that are not members of the exact 120 swatches.
        val scaled = Bitmap.createScaledBitmap(bitmap, targetWidth, targetHeight, !preserveExactColors)
        val pixels = IntArray(targetWidth * targetHeight)
        scaled.getPixels(pixels, 0, targetWidth, 0, 0, targetWidth, targetHeight)
        if (scaled !== bitmap) scaled.recycle()

        val result = ArrayList<VyroxStroke>()
        fun colorKey(color: Int): Int = if (preserveExactColors) color else {
            val r = ((color ushr 16) and 255) shr 4
            val g = ((color ushr 8) and 255) shr 4
            val bl = (color and 255) shr 4
            (r shl 8) or (g shl 4) or bl
        }

        // fixed is the row for a horizontal scan or column for a vertical scan.
        // from/to are inclusive and may run in either direction.
        fun emitScanLine(fixed: Int, from: Int, to: Int, horizontal: Boolean) {
            val step = if (to >= from) 1 else -1
            var position = from
            var segmentStart = from
            var previousPosition = from
            var segmentColor = 0
            var segmentKey = 0
            var red = 0
            var green = 0
            var blue = 0
            var count = 0

            fun flush(endPosition: Int) {
                if (count <= 0) return
                val outputColor = if (preserveExactColors) segmentColor else
                    android.graphics.Color.rgb(red / count, green / count, blue / count)
                if (!preserveExactColors) {
                    val luminance = (
                        android.graphics.Color.red(outputColor) * 299 +
                            android.graphics.Color.green(outputColor) * 587 +
                            android.graphics.Color.blue(outputColor) * 114
                        ) / 1000
                    // Ignore only near-white paper; keep pale details and highlights.
                    if (luminance >= 250) return
                }
                val startX = if (horizontal) segmentStart else fixed
                val startY = if (horizontal) fixed else segmentStart
                val endX = if (horizontal) endPosition else fixed
                val endY = if (horizontal) fixed else endPosition
                result.add(
                    VyroxStroke(
                        startX.toFloat() / targetWidth,
                        startY.toFloat() / targetHeight,
                        endX.toFloat() / targetWidth,
                        outputColor,
                        endY.toFloat() / targetHeight
                    )
                )
            }

            while (if (step > 0) position <= to else position >= to) {
                val px = if (horizontal) position else fixed
                val py = if (horizontal) fixed else position
                val color = pixels[py * targetWidth + px]
                val key = colorKey(color)
                if (count > 0 && key != segmentKey) {
                    flush(previousPosition)
                    segmentStart = position
                    segmentColor = color
                    segmentKey = key
                    red = 0
                    green = 0
                    blue = 0
                    count = 0
                } else if (count == 0) {
                    segmentStart = position
                    segmentColor = color
                    segmentKey = key
                }
                red += (color ushr 16) and 255
                green += (color ushr 8) and 255
                blue += color and 255
                count++
                previousPosition = position
                position += step
            }
            flush(previousPosition)
        }

        val tileRows = (targetHeight + TILE_SIZE - 1) / TILE_SIZE
        val tileColumns = (targetWidth + TILE_SIZE - 1) / TILE_SIZE
        for (tileRow in 0 until tileRows) {
            val top = tileRow * TILE_SIZE
            val bottom = minOf(targetHeight - 1, top + TILE_SIZE - 1)
            val tileColumnOrder = if (tileRow % 2 == 0) 0 until tileColumns else (tileColumns - 1 downTo 0)
            for (tileColumn in tileColumnOrder) {
                val left = tileColumn * TILE_SIZE
                val right = minOf(targetWidth - 1, left + TILE_SIZE - 1)
                val horizontal = (tileRow + tileColumn) % 2 == 0
                val reverseTile = (tileRow % 2) == 1

                if (horizontal) {
                    val rows = if (reverseTile) bottom downTo top else top..bottom
                    var rowOrder = 0
                    for (y in rows) {
                        val reverseLine = (rowOrder % 2 == 1) xor reverseTile
                        emitScanLine(
                            y,
                            if (reverseLine) right else left,
                            if (reverseLine) left else right,
                            true
                        )
                        rowOrder++
                    }
                } else {
                    val columns = if (reverseTile) right downTo left else left..right
                    var columnOrder = 0
                    for (x in columns) {
                        val reverseLine = (columnOrder % 2 == 1) xor reverseTile
                        emitScanLine(
                            x,
                            if (reverseLine) bottom else top,
                            if (reverseLine) top else bottom,
                            false
                        )
                        columnOrder++
                    }
                }
            }
        }
        // In COLOR mode, draw all runs belonging to one exact palette swatch
        // together. This gives one manual colour prompt per swatch instead of
        // repeatedly asking for the same colour in separate scan tiles.
        if (preserveExactColors) {
            val paletteOrder = (0 until ColorPalette.SLOT_COUNT).associate { index ->
                (ColorPalette.swatchAt(index) ?: 0) to index
            }
            result.sortBy { paletteOrder[it.color] ?: Int.MAX_VALUE }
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
