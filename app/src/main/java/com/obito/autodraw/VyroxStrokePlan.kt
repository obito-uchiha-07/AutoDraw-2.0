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

/**
 * One horizontal contiguous run from the processed image.
 * Preview and AccessibilityService both consume this exact route.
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
 * Pixel-mask planner:
 * - no Sobel/edge map and no additional resize in this stage;
 * - classify each pixel from the already processed mode bitmap;
 * - trace OUTLINE masks into smooth connected paths; retain pixel runs for colour/tonal modes;
 * - retain single-pixel marks rather than silently dropping details.
 *
 * This creates a screen-coordinate route, not a claim of physical 1:1 output:
 * the target app's brush diameter and Smart Frame scaling still affect marks.
 */
object VyroxStrokePlanner {
    private const val MAX_STROKES = 450_000

    private fun luminance(color: Int): Int {
        val r = android.graphics.Color.red(color)
        val g = android.graphics.Color.green(color)
        val b = android.graphics.Color.blue(color)
        return (299 * r + 587 * g + 114 * b) / 1000
    }

    private fun thresholdFor(mode: String): Int = when (mode) {
        "OUTLINE" -> 95
        "BLACK & WHITE" -> 128
        "SKETCH" -> 170
        "COMIC" -> 128
        "SHADING" -> 180
        "PIXEL ART" -> 128
        else -> 128
    }

    fun build(
        bitmap: Bitmap,
        preserveExactColors: Boolean = false,
        mode: String = "OUTLINE",
        distributedScan: Boolean = false,
        brushWidthPx: Int = 1
    ): VyroxStrokePlan {
        require(!bitmap.isRecycled && bitmap.width > 0 && bitmap.height > 0) {
            "Image is empty or recycled"
        }
        val width = bitmap.width
        val height = bitmap.height
        require(width.toLong() * height.toLong() <= 1_100_000L) {
            "Image exceeds safe pixel-plan memory budget"
        }

        // Read the processed bitmap directly: do not scale it a second time.
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val colorMode = mode == "COLOR" && preserveExactColors
        val twelveShadeMode = mode == "12-SHADE"
        val tonalMode = mode == "BLACK & WHITE" || mode == "SHADING" ||
            mode == "SKETCH" || mode == "COMIC" || mode == "PIXEL ART"
        val threshold = thresholdFor(mode)
        val strokes = ArrayList<VyroxStroke>(minOf(width * height / 4, MAX_STROKES))

        // Infer paper/background polarity from the image border rather than
        // assuming every uploaded image has a black or white background.
        // A median is less sensitive than a four-corner average to a logo touching
        // one corner or a single dark/bright mark on the border.
        val borderSamples = ArrayList<Int>(512)
        val sampleStepX = (width / 128).coerceAtLeast(1)
        val sampleStepY = (height / 128).coerceAtLeast(1)
        for (x in 0 until width step sampleStepX) {
            borderSamples.add(luminance(pixels[x]))
            borderSamples.add(luminance(pixels[(height - 1) * width + x]))
        }
        for (y in 0 until height step sampleStepY) {
            borderSamples.add(luminance(pixels[y * width]))
            borderSamples.add(luminance(pixels[y * width + width - 1]))
        }
        borderSamples.sort()
        val borderMedian = borderSamples.getOrElse(borderSamples.size / 2) { 255 }
        val darkBackground = borderMedian < 128

        // COLOR mode must not spend thousands of manual palette strokes repainting
        // a plain white canvas. Detect a neutral bright border colour and flood-fill
        // only the border-connected near-background region. Foreground white details
        // enclosed by artwork remain drawable; exact palette swatches are untouched.
        val colorBackgroundMask: BooleanArray? = if (colorMode && borderMedian >= 238) {
            val borderColors = HashMap<Int, Int>()
            fun countBorderColor(color: Int) {
                borderColors[color] = (borderColors[color] ?: 0) + 1
            }
            for (x in 0 until width step sampleStepX) {
                countBorderColor(pixels[x])
                countBorderColor(pixels[(height - 1) * width + x])
            }
            for (y in 0 until height step sampleStepY) {
                countBorderColor(pixels[y * width])
                countBorderColor(pixels[y * width + width - 1])
            }
            val background = borderColors.maxByOrNull { it.value }?.key
            if (background != null) {
                val bgR = android.graphics.Color.red(background)
                val bgG = android.graphics.Color.green(background)
                val bgB = android.graphics.Color.blue(background)
                val neutral = maxOf(bgR, bgG, bgB) - minOf(bgR, bgG, bgB) <= 20 &&
                    (299 * bgR + 587 * bgG + 114 * bgB) / 1000 >= 238
                if (neutral) {
                    val mask = BooleanArray(width * height)
                    val queue = IntArray(width * height)
                    var head = 0
                    var tail = 0
                    fun isBackground(index: Int): Boolean {
                        val color = pixels[index]
                        return kotlin.math.abs(android.graphics.Color.red(color) - bgR) <= 22 &&
                            kotlin.math.abs(android.graphics.Color.green(color) - bgG) <= 22 &&
                            kotlin.math.abs(android.graphics.Color.blue(color) - bgB) <= 22
                    }
                    fun enqueue(index: Int) {
                        if (!mask[index] && isBackground(index)) {
                            mask[index] = true
                            queue[tail++] = index
                        }
                    }
                    for (x in 0 until width) {
                        enqueue(x)
                        enqueue((height - 1) * width + x)
                    }
                    for (y in 0 until height) {
                        enqueue(y * width)
                        enqueue(y * width + width - 1)
                    }
                    while (head < tail) {
                        val index = queue[head++]
                        val x = index % width
                        val y = index / width
                        if (x > 0) enqueue(index - 1)
                        if (x + 1 < width) enqueue(index + 1)
                        if (y > 0) enqueue(index - width)
                        if (y + 1 < height) enqueue(index + width)
                    }
                    mask
                } else null
            } else null
        } else null
        // Local integral-image mean lets OUTLINE retain faint engraving,
        // thin grey contours and texture without treating the whole image as
        // a single global black/white threshold.
        // Only OUTLINE needs a local-mean image. Avoid allocating and filling
        // this additional full-frame buffer for colour and tonal drawing modes.
        val integral = if (mode == "OUTLINE") IntArray((width + 1) * (height + 1)) else null
        if (integral != null) {
            for (y in 1..height) {
                var rowSum = 0
                for (x in 1..width) {
                    rowSum += luminance(pixels[(y - 1) * width + (x - 1)])
                    integral[y * (width + 1) + x] =
                        integral[(y - 1) * (width + 1) + x] + rowSum
                }
            }
        }
        fun localMean(x: Int, y: Int): Int {
            val sums = integral ?: return luminance(pixels[y * width + x])
            val radius = 8
            val left = (x - radius).coerceAtLeast(0)
            val right = (x + radius + 1).coerceAtMost(width)
            val top = (y - radius).coerceAtLeast(0)
            val bottom = (y + radius + 1).coerceAtMost(height)
            val stride = width + 1
            val sum = sums[bottom * stride + right] -
                sums[top * stride + right] -
                sums[bottom * stride + left] +
                sums[top * stride + left]
            return sum / ((right - left) * (bottom - top)).coerceAtLeast(1)
        }

        // Ordered halftone thresholds preserve light and mid-tone detail in
        // continuous-tone styles. A single fixed cutoff discarded every
        // highlight and half of the levels produced by COMIC/PIXEL ART.
        val bayer4 = intArrayOf(
            8, 136, 40, 168,
            200, 72, 232, 104,
            56, 184, 24, 152,
            248, 120, 216, 88
        )
        fun isDrawable(color: Int, x: Int, y: Int): Boolean {
            if (android.graphics.Color.alpha(color) < 128) return false
            val lum = luminance(color)
            if (colorMode) {
                // Leave a plain white canvas as untouched paper instead of
                // generating invisible white-pen strokes for every background run.
                // Enclosed white details and all non-background palette pixels remain.
                return colorBackgroundMask?.get(y * width + x) != true
            }
            if (twelveShadeMode) {
                // Preserve tonal texture; draw it with grayscale pen strokes.
                return if (darkBackground) lum > 8 else lum < 248
            }
            if (mode == "OUTLINE") {
                val mean = localMean(x, y)
                val localContrast = maxOf(10, (if (darkBackground) 255 - mean else mean) / 12)
                return if (darkBackground) lum > mean + localContrast else lum < mean - localContrast
            }
            // Tonal modes must encode midtones as spatial pen density.
            // A single global cutoff erased every highlight and collapsed
            // grayscale photographs into a mostly-black silhouette.
            if (tonalMode) {
                val thresholdAtPixel = bayer4[(y and 3) * 4 + (x and 3)]
                return if (darkBackground) lum > 255 - thresholdAtPixel else lum < thresholdAtPixel
            }
            return if (darkBackground) lum > threshold else lum < threshold
        }

        // Precompute the nearest existing 12-shade swatch once per possible
        // luminance. This preserves the exact palette entries and tie ordering,
        // while avoiding twelve comparisons for every source pixel.
        val shadeLookup = if (twelveShadeMode) IntArray(256) { lum ->
            var best = ColorPalette.swatchAt(0) ?: android.graphics.Color.BLACK
            var bestDistance = Int.MAX_VALUE
            for (slot in 0 until 12) {
                val candidate = ColorPalette.swatchAt(slot) ?: continue
                val distance = kotlin.math.abs(luminance(candidate) - lum)
                if (distance < bestDistance) {
                    bestDistance = distance
                    best = candidate
                }
            }
            best
        } else null

        fun routeColor(color: Int): Int {
            if (colorMode) return color
            if (twelveShadeMode) return shadeLookup!![luminance(color)]
            return android.graphics.Color.BLACK
        }

        // Cache per-pixel classification and routed pen colour once. The
        // original planner recalculated local contrast and palette matching
        // in horizontal, vertical and diagonal passes.
        val drawableMask = BooleanArray(width * height)
        val routedColors = IntArray(width * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val index = y * width + x
                val pixel = pixels[index]
                val drawable = isDrawable(pixel, x, y)
                drawableMask[index] = drawable
                if (drawable) routedColors[index] = routeColor(pixel)
            }
        }

        if (mode == "OUTLINE") {
            // Thin connected outline pixels into ordinary smooth pen paths.
            // Preview and AccessibilityService consume these exact same points.
            VyroxSkeletonTracer.trace(drawableMask, width, height).forEach { points ->
                if (points.isEmpty()) return@forEach
                if (strokes.size >= MAX_STROKES) {
                    throw IllegalStateException("Image creates more than $MAX_STROKES outline paths; use a lower detail setting")
                }
                val x1 = points[0]
                val y1 = points[1]
                if (points.size == 2) {
                    // Preserve isolated outline pixels as tap-like dot strokes;
                    // the executor expands zero-length paths by one frame pixel.
                    strokes.add(
                        VyroxStroke(
                            x1 = x1,
                            y = y1,
                            x2 = x1,
                            color = android.graphics.Color.BLACK,
                            y2 = y1
                        )
                    )
                    return@forEach
                }
                val x2 = points[points.size - 2]
                val y2 = points[points.size - 1]
                strokes.add(
                    VyroxStroke(
                        x1 = x1,
                        y = y1,
                        x2 = x2,
                        color = android.graphics.Color.BLACK,
                        y2 = y2,
                        pathPoints = points
                    )
                )
            }
        } else if (colorMode) {
            // Trace each 8-connected region of one exact palette colour as a
            // continuous depth-first walk. The walk only visits pixels belonging
            // to that swatch; backtracking stays inside the same region and makes
            // the pen travel connected instead of emitting one horizontal dash
            // for every scanline. Long walks are split into overlapping chunks.
            val visited = BooleanArray(width * height)
            val stackNodes = IntArray(width * height)
            val stackNext = ByteArray(width * height)
            val routeChunk = IntArray(512)
            var componentHasEdge = false
            val dx = intArrayOf(-1, 0, 1, -1, 1, -1, 0, 1)
            val dy = intArrayOf(-1, -1, -1, 0, 0, 1, 1, 1)

            fun emitRoute(count: Int, color: Int) {
                if (count <= 0) return
                if (count > 1) componentHasEdge = true
                if (strokes.size >= MAX_STROKES) {
                    throw IllegalStateException(
                        "Image creates more than $MAX_STROKES connected colour paths; use a lower detail setting"
                    )
                }
                val points = FloatArray(count * 2)
                for (point in 0 until count) {
                    val pixel = routeChunk[point]
                    points[point * 2] = (pixel % width).toFloat() / width
                    points[point * 2 + 1] = (pixel / width).toFloat() / height
                }
                val first = routeChunk[0]
                val last = routeChunk[count - 1]
                strokes.add(
                    VyroxStroke(
                        x1 = (first % width).toFloat() / width,
                        y = (first / width).toFloat() / height,
                        x2 = (last % width).toFloat() / width,
                        color = color,
                        y2 = (last / width).toFloat() / height,
                        pathPoints = points
                    )
                )
            }

            for (seed in drawableMask.indices) {
                if (!drawableMask[seed] || visited[seed]) continue
                val componentColor = routedColors[seed]
                componentHasEdge = false
                var depth = 0
                stackNodes[0] = seed
                stackNext[0] = 0
                visited[seed] = true
                var chunkCount = 0
                routeChunk[chunkCount++] = seed

                while (depth >= 0) {
                    val current = stackNodes[depth]
                    val direction = stackNext[depth].toInt()
                    if (direction < 8) {
                        stackNext[depth] = (direction + 1).toByte()
                        val nx = current % width + dx[direction]
                        val ny = current / width + dy[direction]
                        if (nx in 0 until width && ny in 0 until height) {
                            val next = ny * width + nx
                            if (drawableMask[next] && !visited[next] &&
                                routedColors[next] == componentColor
                            ) {
                                visited[next] = true
                                depth++
                                stackNodes[depth] = next
                                stackNext[depth] = 0
                                routeChunk[chunkCount++] = next
                                if (chunkCount == routeChunk.size) {
                                    emitRoute(chunkCount, componentColor)
                                    val last = routeChunk[chunkCount - 1]
                                    routeChunk[0] = last
                                    chunkCount = 1
                                }
                            }
                        }
                    } else {
                        // Finish this branch without drawing the return journey.
                        // The parent pixel starts the next sibling branch, so each
                        // emitted segment covers new pixels without overpainting
                        // the DFS backtrack or crossing into another palette colour.
                        depth--
                        if (depth >= 0) {
                            if (chunkCount > 1) emitRoute(chunkCount, componentColor)
                            routeChunk[0] = stackNodes[depth]
                            chunkCount = 1
                        }
                    }
                }
                if (chunkCount == 1 && !componentHasEdge) {
                    val pixel = routeChunk[0]
                    val px = (pixel % width).toFloat() / width
                    val py = (pixel / width).toFloat() / height
                    if (strokes.size >= MAX_STROKES) {
                        throw IllegalStateException("Image creates more than $MAX_STROKES connected colour paths")
                    }
                    strokes.add(VyroxStroke(px, py, px, componentColor, py))
                } else {
                    emitRoute(chunkCount, componentColor)
                }
            }
        } else {
            // Monochrome and 12-shade modes keep their established pixel-run
            // geometry for now; the connected same-swatch tracer is COLOR-only.
            for (y in 0 until height) {
                var x = 0
                while (x < width) {
                    val index = y * width + x
                    if (!drawableMask[index]) {
                        x++
                        continue
                    }
                    val left = x
                    val runColor = routedColors[index]
                    x++
                    while (x < width) {
                        val nextIndex = y * width + x
                        if (!drawableMask[nextIndex] || routedColors[nextIndex] != runColor) break
                        x++
                    }
                    if (strokes.size >= MAX_STROKES) {
                        throw IllegalStateException(
                            "Image creates more than $MAX_STROKES separate pen paths; use a lower detail setting"
                        )
                    }
                    val normalizedY = y.toFloat() / height
                    strokes.add(
                        VyroxStroke(
                            x1 = left.toFloat() / width,
                            y = normalizedY,
                            x2 = (x - 1).toFloat() / width,
                            color = runColor,
                            y2 = normalizedY
                        )
                    )
                }
            }
        }

        // Planner-only 12px micro-blocks distribute ordinary pen strokes across the canvas.
        // Blocks are never rendered, filled, outlined or sent as square gestures; only the
        // original image-derived line/path strokes reach the preview and accessibility service.
        // Deterministic scattered order in tiny 12px micro-blocks. Colour
        // modes keep pen changes grouped, but still hop between distant blocks
        // within each selected colour rather than sweeping the full frame.
        val microBlock = 12
        fun blockKey(stroke: VyroxStroke): Long {
            val bx = (stroke.x1 * width).toInt().coerceAtLeast(0) / microBlock
            val by = (stroke.y * height).toInt().coerceAtLeast(0) / microBlock
            var value = bx.toLong() * 73856093L
            value = value xor (by.toLong() * 19349663L)
            value = value xor ((bx.toLong() shl 32) or by.toLong())
            return value and 0x7fffffffffffffffL
        }
        // Precompute route-order keys once. Computing a block hash from normalized
        // coordinates inside a comparison callback repeats the same math O(n log n).
        if (distributedScan) {
            // Progressive whole-canvas coverage: visit one stroke in every
            // spatial block before returning for that block's next detail.
            // Checkerboard parity + diagonal bands make consecutive visits
            // jump across the canvas instead of completing a local cluster.
            fun blockCoordinates(stroke: VyroxStroke): Pair<Int, Int> {
                val bx = ((stroke.x1 * width).toInt().coerceAtLeast(0) / microBlock)
                val by = ((stroke.y * height).toInt().coerceAtLeast(0) / microBlock)
                return bx to by
            }
            fun spreadWithin(group: List<VyroxStroke>): List<VyroxStroke> {
                val blocks = LinkedHashMap<Pair<Int, Int>, MutableList<VyroxStroke>>()
                group.forEach { stroke ->
                    val key = blockCoordinates(stroke)
                    blocks.getOrPut(key) { ArrayList() }.add(stroke)
                }
                val orderedBlocks = blocks.keys.sortedWith(
                    compareBy<Pair<Int, Int>> { it.first + it.second }
                        .thenBy { (it.first + it.second) and 1 }
                        .thenBy { it.second }
                        .thenBy { it.first }
                )
                val result = ArrayList<VyroxStroke>(group.size)
                var round = 0
                while (result.size < group.size) {
                    for (key in orderedBlocks) {
                        val next = blocks[key]?.getOrNull(round)
                        if (next != null) result.add(next)
                    }
                    round++
                }
                return result
            }
            val distributed = if (colorMode || twelveShadeMode) {
                val paletteOrder = (0 until ColorPalette.SLOT_COUNT).associate { index ->
                    (ColorPalette.swatchAt(index) ?: 0) to index
                }
                strokes.groupBy { paletteOrder[it.color] ?: Int.MAX_VALUE }
                    .toSortedMap()
                    .values
                    .flatMap(::spreadWithin)
            } else {
                spreadWithin(strokes)
            }
            strokes.clear()
            strokes.addAll(distributed)
        } else if (colorMode || twelveShadeMode) {
            val paletteOrder = (0 until ColorPalette.SLOT_COUNT).associate { index ->
                (ColorPalette.swatchAt(index) ?: 0) to index
            }
            val keyed = strokes.map { stroke ->
                Triple(paletteOrder[stroke.color] ?: Int.MAX_VALUE, blockKey(stroke), stroke)
            }.sortedWith(compareBy<Triple<Int, Long, VyroxStroke>> { it.first }.thenBy { it.second })
            strokes.clear()
            keyed.forEach { strokes.add(it.third) }
        } else {
            val keyed = strokes.map { stroke ->
                val row = (stroke.y * height).toInt()
                val x = (stroke.x1 * width).toInt()
                Triple(blockKey(stroke), row % microBlock, x % microBlock) to stroke
            }.sortedWith(compareBy<Pair<Triple<Long, Int, Int>, VyroxStroke>> { it.first.first }
                .thenBy { it.first.second }.thenBy { it.first.third })
            strokes.clear()
            keyed.forEach { strokes.add(it.second) }
        }

        return VyroxStrokePlan(width, height, strokes)
    }
}

/**
 * Rasterizes the same plan consumed by the AccessibilityService.
 * Non-antialiased square-capped strokes keep the preview close to the
 * horizontal row-run geometry; target brush width remains target-app-specific.
 */
private class StrokePreviewCache(val plan: VyroxStrokePlan, brushWidthPx: Int) {
    val bitmap: Bitmap = Bitmap.createBitmap(plan.width, plan.height, Bitmap.Config.ARGB_8888)
    private val canvas = AndroidCanvas(bitmap)
    private val paint = Paint().apply {
        isAntiAlias = false
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.SQUARE
        strokeJoin = Paint.Join.MITER
        strokeWidth = brushWidthPx.coerceIn(1, 6).toFloat()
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
                path.moveTo(stroke.pathPoints[0] * plan.width, stroke.pathPoints[1] * plan.height)
                var point = 2
                while (point + 1 < stroke.pathPoints.size) {
                    path.lineTo(stroke.pathPoints[point] * plan.width, stroke.pathPoints[point + 1] * plan.height)
                    point += 2
                }
                canvas.drawPath(path, paint)
            } else {
                val x1 = stroke.x1 * plan.width
                val y1 = stroke.y * plan.height
                val x2 = stroke.x2 * plan.width
                // A one-pixel run must be visible in preview as well as a tap-like target gesture.
                if (stroke.x1 == stroke.x2 && stroke.y == stroke.y2) {
                    canvas.drawPoint(x1, y1, paint)
                } else {
                    canvas.drawLine(x1, y1, x2, stroke.y2 * plan.height, paint)
                }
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
fun VyroxStrokeCanvas(
    plan: VyroxStrokePlan?,
    completed: Int,
    modifier: Modifier = Modifier,
    brushWidthPx: Int = 1
) {
    val cache = remember(plan, brushWidthPx) { plan?.let { StrokePreviewCache(it, brushWidthPx) } }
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
