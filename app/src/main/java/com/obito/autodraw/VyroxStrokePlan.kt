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
 * - convert each contiguous row run into one horizontal pen stroke;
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
        mode: String = "OUTLINE"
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
        // RGB border medians identify the actual paper colour. Luminance-only
        // filtering incorrectly erased pale yellows, cyan, pink and deep blues
        // in COLOR mode even though they are valid palette swatches.
        fun channelMedian(channel: (Int) -> Int): Int {
            val values = ArrayList<Int>(borderSamples.size)
            for (x in 0 until width step sampleStepX) {
                values.add(channel(pixels[x]))
                values.add(channel(pixels[(height - 1) * width + x]))
            }
            for (y in 0 until height step sampleStepY) {
                values.add(channel(pixels[y * width]))
                values.add(channel(pixels[y * width + width - 1]))
            }
            values.sort()
            return values.getOrElse(values.size / 2) { 255 }
        }
        val backgroundR = channelMedian { android.graphics.Color.red(it) }
        val backgroundG = channelMedian { android.graphics.Color.green(it) }
        val backgroundB = channelMedian { android.graphics.Color.blue(it) }

        // Local integral-image mean lets OUTLINE retain faint engraving,
        // thin grey contours and texture without treating the whole image as
        // a single global black/white threshold.
        val integral = IntArray((width + 1) * (height + 1))
        for (y in 1..height) {
            var rowSum = 0
            for (x in 1..width) {
                rowSum += luminance(pixels[(y - 1) * width + (x - 1)])
                integral[y * (width + 1) + x] =
                    integral[(y - 1) * (width + 1) + x] + rowSum
            }
        }
        fun localMean(x: Int, y: Int): Int {
            val radius = 8
            val left = (x - radius).coerceAtLeast(0)
            val right = (x + radius + 1).coerceAtMost(width)
            val top = (y - radius).coerceAtLeast(0)
            val bottom = (y + radius + 1).coerceAtMost(height)
            val stride = width + 1
            val sum = integral[bottom * stride + right] -
                integral[top * stride + right] -
                integral[bottom * stride + left] +
                integral[top * stride + left]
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
                // Full-image fidelity: the canvas/background is part of the
                // source artwork too. Do not discard pixels matching the edge
                // colour; that erased dark navy/black backgrounds and also
                // removed genuine black regions touching the border.
                return true
            }
            if (twelveShadeMode) {
                // Advanced 12-pen photo mode maps every source pixel, including
                // pure black shadows and the full background, to its nearest
                // grayscale pen. White paper is therefore represented as the
                // lightest shade instead of being silently omitted.
                return true
            }
            if (mode == "OUTLINE") {
                val mean = localMean(x, y)
                val localContrast = maxOf(10, (if (darkBackground) 255 - mean else mean) / 12)
                return if (darkBackground) lum > mean + localContrast else lum < mean - localContrast
            }
            // Tonal modes must encode midtones as spatial pen density.
            // A single global cutoff erased every highlight and collapsed
            // grayscale photographs into a mostly-black silhouette.
            if (mode in setOf("BLACK & WHITE", "SHADING", "SKETCH", "COMIC", "PIXEL ART")) {
                val thresholdAtPixel = bayer4[(y and 3) * 4 + (x and 3)]
                return if (darkBackground) lum > 255 - thresholdAtPixel else lum < thresholdAtPixel
            }
            return if (darkBackground) lum > threshold else lum < threshold
        }

        fun routeColor(color: Int): Int {
            if (colorMode) return color
            if (twelveShadeMode) {
                val lum = luminance(color)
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
                return best
            }
            return android.graphics.Color.BLACK
        }

        // Repair isolated pinholes in grayscale and pure-black COLOR regions.
        // Only a 7-of-8 neighbour majority is repaired; broad highlights, colour
        // boundaries and image-border pixels remain untouched.
        if ((twelveShadeMode || colorMode) && width >= 3 && height >= 3) {
            val repaired = pixels.copyOf()
            for (y in 1 until height - 1) {
                for (x in 1 until width - 1) {
                    val index = y * width + x
                    if (isDrawable(pixels[index], x, y)) continue
                    val shadeCounts = IntArray(12)
                    var inkNeighbors = 0
                    var blackNeighbors = 0
                    for (dy in -1..1) for (dx in -1..1) {
                        if (dx == 0 && dy == 0) continue
                        val nx = x + dx
                        val ny = y + dy
                        val neighbor = pixels[ny * width + nx]
                        if (!isDrawable(neighbor, nx, ny)) continue
                        val neighborColor = routeColor(neighbor)
                        if (colorMode) {
                            if (neighborColor == android.graphics.Color.BLACK) blackNeighbors++
                        } else {
                            val shadeIndex = (0 until 12).firstOrNull {
                                ColorPalette.swatchAt(it) == neighborColor
                            } ?: continue
                            shadeCounts[shadeIndex]++
                            inkNeighbors++
                        }
                    }
                    if (colorMode && blackNeighbors >= 7) {
                        repaired[index] = android.graphics.Color.BLACK
                    } else if (twelveShadeMode && inkNeighbors >= 7) {
                        val dominant = shadeCounts.indices.maxByOrNull { shadeCounts[it] } ?: 0
                        if (shadeCounts[dominant] > 0) {
                            repaired[index] = ColorPalette.swatchAt(dominant) ?: pixels[index]
                        }
                    }
                }
            }
            for (i in pixels.indices) pixels[i] = repaired[i]
        }

        // Assign every drawable pixel to exactly one scan direction.
        // Long horizontal features stay horizontal; upright features use the
        // vertical pass. This avoids painting the same pixels twice while
        // preserving complete mask coverage in both directions.
        val horizontalSpan = IntArray(width * height)
        val verticalSpan = IntArray(width * height)
        for (y in 0 until height) {
            var x = 0
            while (x < width) {
                val index = y * width + x
                if (!isDrawable(pixels[index], x, y)) {
                    x++
                    continue
                }
                val color = routeColor(pixels[index])
                val start = x
                x++
                while (x < width && isDrawable(pixels[y * width + x], x, y) &&
                    routeColor(pixels[y * width + x]) == color
                ) x++
                val span = x - start
                for (column in start until x) horizontalSpan[y * width + column] = span
            }
        }
        for (x in 0 until width) {
            var y = 0
            while (y < height) {
                val index = y * width + x
                if (!isDrawable(pixels[index], x, y)) {
                    y++
                    continue
                }
                val color = routeColor(pixels[index])
                val start = y
                y++
                while (y < height && isDrawable(pixels[y * width + x], x, y) &&
                    routeColor(pixels[y * width + x]) == color
                ) y++
                val span = y - start
                for (row in start until y) verticalSpan[row * width + x] = span
            }
        }

        data class Run(val left: Int, val right: Int, val color: Int)
        val rows = ArrayList<MutableList<Run>>(height)

        // Extract every drawable run first. Rows alternate direction so the
        // route naturally forms a block-like serpentine instead of restarting
        // at the left edge on every row.
        for (y in 0 until height) {
            val rowRuns = ArrayList<Run>()
            var x = 0
            while (x < width) {
                val first = pixels[y * width + x]
                val index = y * width + x
                if (!isDrawable(first, x, y) || verticalSpan[index] > horizontalSpan[index]) {
                    x++
                    continue
                }
                val left = x
                val runColor = routeColor(first)
                x++
                while (x < width) {
                    val next = pixels[y * width + x]
                    val nextIndex = y * width + x
                    if (!isDrawable(next, x, y) || routeColor(next) != runColor ||
                        verticalSpan[nextIndex] > horizontalSpan[nextIndex]
                    ) break
                    x++
                }
                rowRuns.add(Run(left, x - 1, runColor))
            }
            if (y % 2 == 1) rowRuns.reverse()
            rows.add(rowRuns)
        }

        // Join adjacent scan rows into one orthogonal polyline only when the
        // next run actually touches the current endpoint column. This avoids
        // drawing connector marks across blank/background regions.
        val used = Array(height) { BooleanArray(rows[it].size) }
        val maxPathVertices = 2048
        for (y in 0 until height) {
            for (runIndex in rows[y].indices) {
                if (used[y][runIndex]) continue
                val firstRun = rows[y][runIndex]
                used[y][runIndex] = true
                val points = ArrayList<Float>(64)
                val firstStartX = if (y % 2 == 0) firstRun.left else firstRun.right
                val firstEndX = if (y % 2 == 0) firstRun.right else firstRun.left
                points.add(firstStartX.toFloat() / width)
                points.add(y.toFloat() / height)
                points.add(firstEndX.toFloat() / width)
                points.add(y.toFloat() / height)

                var currentY = y
                var currentEndX = firstEndX
                var currentColor = firstRun.color
                while (currentY + 1 < height && points.size / 2 < maxPathVertices - 2) {
                    val nextY = currentY + 1
                    val nextIndex = rows[nextY].indices.firstOrNull { candidate ->
                        if (used[nextY][candidate]) false else {
                            val nextRun = rows[nextY][candidate]
                            nextRun.color == currentColor &&
                                currentEndX in nextRun.left..nextRun.right
                        }
                    } ?: break
                    val nextRun = rows[nextY][nextIndex]
                    used[nextY][nextIndex] = true
                    val nextEndX = if (nextY % 2 == 0) nextRun.right else nextRun.left
                    // Turn vertically at the shared column, then continue
                    // horizontally across the next scan band.
                    points.add(currentEndX.toFloat() / width)
                    points.add(nextY.toFloat() / height)
                    points.add(nextEndX.toFloat() / width)
                    points.add(nextY.toFloat() / height)
                    currentY = nextY
                    currentEndX = nextEndX
                }

                if (strokes.size >= MAX_STROKES) {
                    throw IllegalStateException(
                        "Image creates more than $MAX_STROKES separate pen paths; use a lower detail setting"
                    )
                }
                val path = points.toFloatArray()
                strokes.add(
                    VyroxStroke(
                        x1 = path[0],
                        y = path[1],
                        x2 = path[path.size - 2],
                        color = currentColor,
                        y2 = path[path.size - 1],
                        pathPoints = if (path.size > 4) path else floatArrayOf()
                    )
                )
            }
        }

        // Add a complementary vertical scan pass. Horizontal rows keep
        // contours and broad structure; vertical runs close the small gaps
        // between rows and preserve narrow upright details.
        for (x in 0 until width) {
            var y = 0
            while (y < height) {
                val pixel = pixels[y * width + x]
                val index = y * width + x
                if (!isDrawable(pixel, x, y) || horizontalSpan[index] >= verticalSpan[index]) {
                    y++
                    continue
                }
                val runColor = routeColor(pixel)
                val startY = y
                y++
                while (y < height) {
                    val next = pixels[y * width + x]
                    val nextIndex = y * width + x
                    if (!isDrawable(next, x, y) || routeColor(next) != runColor ||
                        horizontalSpan[nextIndex] >= verticalSpan[nextIndex]
                    ) break
                    y++
                }
                if (strokes.size >= MAX_STROKES) {
                    throw IllegalStateException("Image creates more than $MAX_STROKES pen paths; reduce detail")
                }
                strokes.add(
                    VyroxStroke(
                        x1 = x.toFloat() / width,
                        y = startY.toFloat() / height,
                        x2 = x.toFloat() / width,
                        y2 = (y - 1).toFloat() / height,
                        color = runColor
                    )
                )
            }
        }

        // Adaptive diagonal cross-hatching supplements the orthogonal passes.
        // It is intentionally limited to tonal/monochrome modes: COLOR must keep
        // exact palette-colour regions and must not receive mixed-colour diagonals.
        if (mode in setOf("BLACK & WHITE", "12-SHADE", "SHADING", "SKETCH", "COMIC")) {
            val diagonalSpacing = when (mode) {
                "SKETCH", "COMIC" -> 5
                "12-SHADE", "SHADING" -> 6
                else -> 7
            }
            fun addDiagonalFamily(positiveSlope: Boolean) {
                val firstOffset = if (positiveSlope) -(height - 1) else 0
                val lastOffset = if (positiveSlope) width - 1 else width + height - 2
                var offset = firstOffset
                while (offset <= lastOffset) {
                    val maxSteps = width + height
                    var activeColor: Int? = null
                    var startX = 0
                    var startY = 0
                    var endX = 0
                    var endY = 0
                    var count = 0
                    fun flushSegment() {
                        if (count >= 2 && strokes.size < MAX_STROKES) {
                            strokes.add(
                                VyroxStroke(
                                    x1 = startX.toFloat() / width,
                                    y = startY.toFloat() / height,
                                    x2 = endX.toFloat() / width,
                                    y2 = endY.toFloat() / height,
                                    color = activeColor ?: android.graphics.Color.BLACK
                                )
                            )
                        }
                    }
                    for (step in 0 until maxSteps) {
                        val x: Int
                        val y: Int
                        if (positiveSlope) {
                            // x - y = offset, traverse down-right.
                            x = if (offset >= 0) offset + step else step
                            y = if (offset >= 0) step else -offset + step
                        } else {
                            // x + y = offset, traverse down-left.
                            x = step
                            y = offset - step
                        }
                        if (x !in 0 until width || y !in 0 until height) {
                            flushSegment()
                            activeColor = null
                            count = 0
                            continue
                        }
                        val pixel = pixels[y * width + x]
                        val lum = luminance(pixel)
                        val hatchEligible = isDrawable(pixel, x, y) &&
                            if (darkBackground) lum > 35 else lum < 224
                        val color = if (hatchEligible) routeColor(pixel) else null
                        if (color == null || (activeColor != null && color != activeColor)) {
                            flushSegment()
                            activeColor = null
                            count = 0
                        }
                        if (color != null) {
                            if (activeColor == null) {
                                activeColor = color
                                startX = x
                                startY = y
                                count = 0
                            }
                            endX = x
                            endY = y
                            count++
                        }
                    }
                    flushSegment()
                    offset += diagonalSpacing
                }
            }
            addDiagonalFamily(positiveSlope = true)
            addDiagonalFamily(positiveSlope = false)
        }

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
        if (colorMode || twelveShadeMode) {
            val paletteOrder = (0 until ColorPalette.SLOT_COUNT).associate { index ->
                (ColorPalette.swatchAt(index) ?: 0) to index
            }
            strokes.sortWith(compareBy<VyroxStroke> { paletteOrder[it.color] ?: Int.MAX_VALUE }
                .thenBy { blockKey(it) })
            // Keep all manual palette changes in their original palette order.
            // Only optimize pen-up travel inside a consecutive same-colour group.
            SourceStrokeTravelOptimizer.optimizeConsecutiveColors(strokes)
        } else {
            strokes.sortWith(compareBy<VyroxStroke> { blockKey(it) }
                .thenBy { (it.y * height).toInt() % microBlock }
                .thenBy { (it.x1 * width).toInt() % microBlock })
            // Source engine's nearest-neighbour / spatial snake ordering reduces
            // blank-canvas travel without changing or dropping a single stroke.
            SourceStrokeTravelOptimizer.optimizeInPlace(strokes)
        }

        return VyroxStrokePlan(width, height, strokes)
    }
}

/**
 * Rasterizes the same plan consumed by the AccessibilityService.
 * Non-antialiased square-capped strokes keep the preview close to the
 * horizontal row-run geometry; target brush width remains target-app-specific.
 */
private class StrokePreviewCache(val plan: VyroxStrokePlan) {
    val bitmap: Bitmap = Bitmap.createBitmap(plan.width, plan.height, Bitmap.Config.ARGB_8888)
    private val canvas = AndroidCanvas(bitmap)
    private val paint = Paint().apply {
        isAntiAlias = false
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.SQUARE
        strokeJoin = Paint.Join.MITER
        strokeWidth = 1f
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
