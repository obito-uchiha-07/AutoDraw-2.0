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
    private const val TARGET_WIDTH = 480
    private const val MAX_HEIGHT = 720
    private const val MAX_STROKES = 420_000

    /**
     * Pixel classifier adapted from the supplied VYROX HTML algorithm.
     * The processed bitmap remains the source of truth for each mode; Sobel
     * edges are used to protect/segment contours while horizontal runs cover
     * the image without the old periodic vertical reinforcement artifacts.
     */
    fun build(
        bitmap: Bitmap,
        preserveExactColors: Boolean = false,
        mode: String = "OUTLINE"
    ): VyroxStrokePlan {
        require(bitmap.width > 0 && bitmap.height > 0) { "Image is empty" }
        val fitScale = minOf(TARGET_WIDTH.toFloat() / bitmap.width, MAX_HEIGHT.toFloat() / bitmap.height)
        val targetWidth = max(1, (bitmap.width * fitScale).toInt())
        val targetHeight = max(1, (bitmap.height * fitScale).toInt())
        // Nearest-neighbour sampling avoids introducing extra blended pixels
        // before the pixel classifier. The decoded image is already bounded
        // by Dashboard's device-memory profile.
        val scaled = Bitmap.createScaledBitmap(bitmap, targetWidth, targetHeight, false)
        val pixels = IntArray(targetWidth * targetHeight)
        scaled.getPixels(pixels, 0, targetWidth, 0, 0, targetWidth, targetHeight)
        if (scaled !== bitmap) scaled.recycle()

        val total = pixels.size
        val gray = IntArray(total)
        for (i in pixels.indices) {
            val color = pixels[i]
            gray[i] = (android.graphics.Color.red(color) * 299 +
                android.graphics.Color.green(color) * 587 +
                android.graphics.Color.blue(color) * 114) / 1000
        }

        val edgeThreshold = when (mode) {
            "BLACK & WHITE" -> 128f
            "COMIC" -> 70f
            "OUTLINE" -> 80f
            "SKETCH" -> 95f
            "SHADING" -> 90f
            "COLOR" -> 90f
            else -> 90f
        }
        val edgeMap = FloatArray(total)
        if (targetWidth >= 3 && targetHeight >= 3) {
            for (y in 1 until targetHeight - 1) {
                val row = y * targetWidth
                for (x in 1 until targetWidth - 1) {
                    val p = row + x
                    val gx = -gray[p - targetWidth - 1] - 2 * gray[p - 1] - gray[p + targetWidth - 1] +
                        gray[p - targetWidth + 1] + 2 * gray[p + 1] + gray[p + targetWidth + 1]
                    val gy = -gray[p - targetWidth - 1] - 2 * gray[p - targetWidth] - gray[p - targetWidth + 1] +
                        gray[p + targetWidth - 1] + 2 * gray[p + targetWidth] + gray[p + targetWidth + 1]
                    edgeMap[p] = sqrt((gx * gx + gy * gy).toFloat())
                }
            }
        }

        fun quantizedKey(color: Int): Int {
            val r = android.graphics.Color.red(color) shr 5
            val g = android.graphics.Color.green(color) shr 5
            val b = android.graphics.Color.blue(color) shr 5
            return (r shl 6) or (g shl 3) or b
        }

        val strokes = ArrayList<VyroxStroke>(minOf(total / 3, MAX_STROKES))
        // One horizontal pass: every non-background pixel is covered. A run
        // ends at either a colour boundary or an edge/fill boundary, retaining
        // contours as small independent marks without adding vertical stripes.
        for (y in 0 until targetHeight) {
            var x = 0
            while (x < targetWidth) {
                val index = y * targetWidth + x
                val sourceColor = pixels[index]
                val luminance = gray[index]
                val isEdge = edgeMap[index] >= edgeThreshold
                val isVisible = isEdge || luminance < 250
                if (!isVisible) {
                    x++
                    continue
                }

                val edgeInk = isEdge && mode != "COLOR" && mode != "SHADING"
                val runColor = if (edgeInk) android.graphics.Color.BLACK else sourceColor
                val runKey = if (preserveExactColors) runColor else quantizedKey(runColor)
                val runEdge = isEdge
                val startX = x
                x++

                while (x < targetWidth) {
                    val nextIndex = y * targetWidth + x
                    val nextLuminance = gray[nextIndex]
                    val nextEdge = edgeMap[nextIndex] >= edgeThreshold
                    val nextVisible = nextEdge || nextLuminance < 250
                    if (!nextVisible) break
                    val nextEdgeInk = nextEdge && mode != "COLOR" && mode != "SHADING"
                    val nextColor = if (nextEdgeInk) android.graphics.Color.BLACK else pixels[nextIndex]
                    val nextKey = if (preserveExactColors) nextColor else quantizedKey(nextColor)
                    if (nextEdge != runEdge || nextKey != runKey) break
                    x++
                }

                if (strokes.size >= MAX_STROKES) {
                    // The fixed 480×720 planner normally remains below this
                    // ceiling. Fail loudly rather than silently dropping pixels.
                    throw IllegalStateException("Pixel detail exceeds safe stroke limit")
                }

                val endX = x - 1
                strokes.add(
                    VyroxStroke(
                        startX.toFloat() / targetWidth,
                        y.toFloat() / targetHeight,
                        endX.toFloat() / targetWidth,
                        runColor,
                        y.toFloat() / targetHeight
                    )
                )
            }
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
        strokeWidth = 0.85f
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
