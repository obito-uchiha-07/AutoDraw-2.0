package com.obito.autodraw

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * Drawing-path engine ported from the uploaded AutoDraw source.
 * The app UI, session controls and exact 120-slot palette remain owned by VYROX.
 */
internal object SourceDrawingEngine {
    private const val MAX_STROKES = 450_000

    fun build(bitmap: Bitmap, mode: String): VyroxStrokePlan {
        require(!bitmap.isRecycled && bitmap.width > 0 && bitmap.height > 0) {
            "Image is empty or recycled"
        }
        require(bitmap.width.toLong() * bitmap.height.toLong() <= 1_100_000L) {
            "Image exceeds safe processing budget"
        }

        val colorMode = mode == "COLOR" || mode == "COLOR-QUANTIZATION"
        val shadeMode = mode == "12-SHADE"
        if (colorMode || shadeMode) return buildColorLayers(bitmap, shadeMode)

        val maxDimension = 800
        val scale = minOf(1f, maxDimension.toFloat() / maxOf(bitmap.width, bitmap.height))
        val workWidth = (bitmap.width * scale).toInt().coerceAtLeast(1)
        val workHeight = (bitmap.height * scale).toInt().coerceAtLeast(1)
        val working = if (workWidth != bitmap.width || workHeight != bitmap.height) {
            Bitmap.createScaledBitmap(bitmap, workWidth, workHeight, true)
        } else bitmap

        val pixels = IntArray(workWidth * workHeight)
        working.getPixels(pixels, 0, workWidth, 0, 0, workWidth, workHeight)
        if (working !== bitmap) working.recycle()

        val luminance = IntArray(pixels.size)
        for (i in pixels.indices) {
            val c = pixels[i]
            luminance[i] = if (Color.alpha(c) < 50) 255 else
                (299 * Color.red(c) + 587 * Color.green(c) + 114 * Color.blue(c)) / 1000
        }

        val edgeMask = sobelMask(luminance, workWidth, workHeight, 50, 1)
        val sx = bitmap.width.toFloat() / workWidth
        val sy = bitmap.height.toFloat() / workHeight
        // Convert the edge mask into short, bounded horizontal AND vertical
        // runs. Each edge pixel is assigned to its stronger local axis, so the
        // same pixel is not double-painted while gaps between contour fragments
        // are reduced. Short segments also limit brush spill at the canvas edges.
        val strokes = ArrayList<VyroxStroke>()
        addOrthogonalEdgeRuns(edgeMask, workWidth, workHeight, sx, sy,
            bitmap.width, bitmap.height, strokes, 8)

        // Each monochrome mode gets its own stroke language. OUTLINE stays
        // contour-only; tonal modes use different masks, densities and directions.
        when (mode) {
            "SHADING" -> {
                val softTone = BooleanArray(luminance.size) { luminance[it] < 224 }
                val deepTone = BooleanArray(luminance.size) { luminance[it] < 132 }
                addToneMaskRuns(softTone, workWidth, workHeight, sx, sy,
                    bitmap.width, bitmap.height, strokes, vertical = false, maxSegment = 12)
                addToneMaskRuns(deepTone, workWidth, workHeight, sx, sy,
                    bitmap.width, bitmap.height, strokes, vertical = true, maxSegment = 10)
            }
            "BLACK & WHITE" -> {
                val binary = BooleanArray(luminance.size) { luminance[it] < 128 }
                addToneMaskRuns(binary, workWidth, workHeight, sx, sy,
                    bitmap.width, bitmap.height, strokes, vertical = false, maxSegment = 14)
            }
            "SKETCH" -> {
                val pencilTone = BooleanArray(luminance.size) { luminance[it] < 218 }
                val darkHatch = BooleanArray(luminance.size) { luminance[it] < 105 }
                addToneMaskRuns(pencilTone, workWidth, workHeight, sx, sy,
                    bitmap.width, bitmap.height, strokes, vertical = false, maxSegment = 7)
                addToneMaskRuns(darkHatch, workWidth, workHeight, sx, sy,
                    bitmap.width, bitmap.height, strokes, vertical = true, maxSegment = 6)
            }
            "COMIC" -> {
                val shadowInk = BooleanArray(luminance.size) { luminance[it] < 150 }
                addToneMaskRuns(shadowInk, workWidth, workHeight, sx, sy,
                    bitmap.width, bitmap.height, strokes, vertical = false, maxSegment = 18)
            }
            "PIXEL ART" -> {
                val block = 8
                val pixelMask = BooleanArray(luminance.size)
                for (by in 0 until workHeight step block) for (bx in 0 until workWidth step block) {
                    var total = 0
                    var count = 0
                    for (y in by until minOf(by + block, workHeight)) {
                        for (x in bx until minOf(bx + block, workWidth)) {
                            total += luminance[y * workWidth + x]
                            count++
                        }
                    }
                    if (count > 0 && total / count < 142) {
                        for (y in by until minOf(by + block, workHeight)) {
                            for (x in bx until minOf(bx + block, workWidth)) pixelMask[y * workWidth + x] = true
                        }
                    }
                }
                addToneMaskRuns(pixelMask, workWidth, workHeight, sx, sy,
                    bitmap.width, bitmap.height, strokes, vertical = false, maxSegment = block)
            }
            "DITHER" -> {
                val bayer = arrayOf(
                    intArrayOf(0, 8, 2, 10),
                    intArrayOf(12, 4, 14, 6),
                    intArrayOf(3, 11, 1, 9),
                    intArrayOf(15, 7, 13, 5)
                )
                val ditherMask = BooleanArray(luminance.size) { index ->
                    val x = index % workWidth
                    val y = index / workWidth
                    luminance[index] < bayer[y and 3][x and 3] * 16 + 8
                }
                addToneMaskRuns(ditherMask, workWidth, workHeight, sx, sy,
                    bitmap.width, bitmap.height, strokes, vertical = false, maxSegment = 2)
            }
        }

        SourceStrokeTravelOptimizer.optimizeInPlace(strokes)
        return VyroxStrokePlan(bitmap.width, bitmap.height, strokes)
    }

    private fun buildColorLayers(bitmap: Bitmap, shadeMode: Boolean): VyroxStrokePlan {
        check(ColorPalette.isLoaded) { "Load the original 120-colour palette first" }
        val maxDimension = 750
        val scale = minOf(1f, maxDimension.toFloat() / maxOf(bitmap.width, bitmap.height))
        val width = (bitmap.width * scale).toInt().coerceAtLeast(1)
        val height = (bitmap.height * scale).toInt().coerceAtLeast(1)
        val working = if (width != bitmap.width || height != bitmap.height) {
            Bitmap.createScaledBitmap(bitmap, width, height, true)
        } else bitmap

        val pixels = IntArray(width * height)
        working.getPixels(pixels, 0, width, 0, 0, width, height)
        if (working !== bitmap) working.recycle()

        val paletteCount = if (shadeMode) 12 else ColorPalette.SLOT_COUNT
        val palette = IntArray(paletteCount) { index ->
            ColorPalette.swatchAt(index) ?: Color.BLACK
        }
        val exactIndex = HashMap<Int, Int>(paletteCount)
        palette.forEachIndexed { index, color -> exactIndex[color] = index }

        val assignments = IntArray(pixels.size) { -1 }
        for (i in pixels.indices) {
            val pixel = pixels[i]
            if (Color.alpha(pixel) < 50) continue
            val assigned = if (shadeMode) {
                val lum = luminance(pixel)
                var bestIndex = 0
                var bestDistance = Int.MAX_VALUE
                for (slot in 0 until paletteCount) {
                    val distance = kotlin.math.abs(luminance(palette[slot]) - lum)
                    if (distance < bestDistance) {
                        bestDistance = distance
                        bestIndex = slot
                    }
                }
                bestIndex
            } else {
                val exact = exactIndex[pixel] ?: exactIndex[pixel or (0xFF shl 24)]
                exact ?: run {
                    val nearest = ColorPalette.nearestColor(pixel)
                    exactIndex[nearest] ?: exactIndex[nearest or (0xFF shl 24)] ?: -1
                }
            }
            // White is paper in full COLOR mode. 12-SHADE deliberately keeps
            // its lightest grayscale pen, matching the existing VYROX mode.
            if (!shadeMode && assigned == 1) continue
            assignments[i] = assigned
        }

        val strokes = ArrayList<VyroxStroke>(minOf(pixels.size / 3, MAX_STROKES))
        val sx = bitmap.width.toFloat() / width
        val sy = bitmap.height.toFloat() / height

        // Keep the fast two-pass order: finish all horizontal rows for a
        // colour, then run its vertical coverage pass at the end of that colour.
        val edgeInset = 0.025f
        val safeX: (Float) -> Float = { px ->
            edgeInset * bitmap.width + px * (1f - 2f * edgeInset)
        }
        val safeY: (Float) -> Float = { py ->
            edgeInset * bitmap.height + py * (1f - 2f * edgeInset)
        }
        val maxSegmentPixels = 12

        for (slot in 0 until paletteCount) {
            val color = palette[slot]

            // Horizontal pass first, uninterrupted by vertical work.
            for (y in 0 until height) {
                var x = 0
                while (x < width) {
                    if (assignments[y * width + x] != slot) {
                        x++
                        continue
                    }
                    val runStart = x
                    x++
                    while (x < width && assignments[y * width + x] == slot) x++
                    var segmentStart = runStart
                    while (segmentStart < x) {
                        val segmentEnd = minOf(x, segmentStart + maxSegmentPixels)
                        val startPixel = if (segmentStart > runStart) segmentStart - 0.5f else segmentStart + 0.5f
                        val endPixel = if (segmentEnd < x) segmentEnd + 0.5f else segmentEnd - 0.5f
                        addLine(
                            strokes,
                            safeX(startPixel * sx),
                            safeY((y + 0.5f) * sy),
                            safeX(endPixel * sx),
                            safeY((y + 0.5f) * sy),
                            color, bitmap.width, bitmap.height
                        )
                        segmentStart = segmentEnd
                    }
                }
            }

            // Vertical pass is deliberately last for this colour.
            for (x in 0 until width) {
                var y = 0
                while (y < height) {
                    if (assignments[y * width + x] != slot) {
                        y++
                        continue
                    }
                    val runStart = y
                    y++
                    while (y < height && assignments[y * width + x] == slot) y++
                    var segmentStart = runStart
                    while (segmentStart < y) {
                        val segmentEnd = minOf(y, segmentStart + maxSegmentPixels)
                        val vx = (x + 0.5f) * sx
                        val startPixel = if (segmentStart > runStart) segmentStart - 0.5f else segmentStart + 0.5f
                        val endPixel = if (segmentEnd < y) segmentEnd + 0.5f else segmentEnd - 0.5f
                        addLine(
                            strokes,
                            safeX(vx),
                            safeY(startPixel * sy),
                            safeX(vx),
                            safeY(endPixel * sy),
                            color, bitmap.width, bitmap.height
                        )
                        segmentStart = segmentEnd
                    }
                }
            }
        }

        // No colour travel optimizer here: it could undo the intentional
        // horizontal-row / vertical-start interleaving order.

        return VyroxStrokePlan(bitmap.width, bitmap.height, strokes)
    }

    private fun addToneMaskRuns(
        mask: BooleanArray,
        width: Int,
        height: Int,
        scaleX: Float,
        scaleY: Float,
        canvasWidth: Int,
        canvasHeight: Int,
        strokes: MutableList<VyroxStroke>,
        vertical: Boolean,
        maxSegment: Int
    ) {
        if (!vertical) {
            for (y in 0 until height) {
                var x = 0
                while (x < width) {
                    if (!mask[y * width + x]) { x++; continue }
                    val start = x
                    x++
                    while (x < width && mask[y * width + x] && x - start < maxSegment) x++
                    addLine(strokes, (start + 0.5f) * scaleX, (y + 0.5f) * scaleY,
                        (x - 0.5f) * scaleX, (y + 0.5f) * scaleY,
                        Color.BLACK, canvasWidth, canvasHeight)
                }
            }
        } else {
            for (x in 0 until width) {
                var y = 0
                while (y < height) {
                    if (!mask[y * width + x]) { y++; continue }
                    val start = y
                    y++
                    while (y < height && mask[y * width + x] && y - start < maxSegment) y++
                    addLine(strokes, (x + 0.5f) * scaleX, (start + 0.5f) * scaleY,
                        (x + 0.5f) * scaleX, (y - 0.5f) * scaleY,
                        Color.BLACK, canvasWidth, canvasHeight)
                }
            }
        }
    }

    private fun addColorVerticalRunsForSlot(
        assignments: IntArray,
        width: Int,
        height: Int,
        slot: Int,
        scaleX: Float,
        scaleY: Float,
        canvasWidth: Int,
        canvasHeight: Int,
        color: Int,
        strokes: MutableList<VyroxStroke>
    ) {
        for (x in 0 until width) {
            var y = 0
            while (y < height) {
                if (assignments[y * width + x] != slot) {
                    y++
                    continue
                }
                val start = y
                y++
                while (y < height && assignments[y * width + x] == slot) y++
                // Pixel-centre endpoints keep every vertical segment inside this
                // colour's contiguous source-mask run, including image edges.\n                // Horizontal scanlines use the same pixel-centre convention.
                addLine(
                    strokes,
                    (x + 0.5f) * scaleX,
                    (start + 0.5f) * scaleY,
                    (x + 0.5f) * scaleX,
                    (y - 0.5f) * scaleY,
                    color,
                    canvasWidth,
                    canvasHeight
                )
            }
        }
    }

    private fun addLine(
        strokes: MutableList<VyroxStroke>,
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        color: Int,
        canvasWidth: Int,
        canvasHeight: Int
    ) {
        if (strokes.size >= MAX_STROKES) {
            throw IllegalStateException("Drawing exceeds the safe stroke limit; reduce image detail")
        }
        strokes += VyroxStroke(
            x1 = (x1 / canvasWidth.toFloat()).coerceIn(0f, 1f),
            y = (y1 / canvasHeight.toFloat()).coerceIn(0f, 1f),
            x2 = (x2 / canvasWidth.toFloat()).coerceIn(0f, 1f),
            y2 = (y2 / canvasHeight.toFloat()).coerceIn(0f, 1f),
            color = color
        )
    }

    private fun addOrthogonalEdgeRuns(
        mask: BooleanArray,
        width: Int,
        height: Int,
        scaleX: Float,
        scaleY: Float,
        canvasWidth: Int,
        canvasHeight: Int,
        strokes: MutableList<VyroxStroke>,
        maxSegment: Int
    ) {
        val horizontalSpan = IntArray(mask.size)
        val verticalSpan = IntArray(mask.size)
        for (y in 0 until height) {
            var x = 0
            while (x < width) {
                if (!mask[y * width + x]) { x++; continue }
                val start = x
                while (x < width && mask[y * width + x]) x++
                for (xx in start until x) horizontalSpan[y * width + xx] = x - start
            }
        }
        for (x in 0 until width) {
            var y = 0
            while (y < height) {
                if (!mask[y * width + x]) { y++; continue }
                val start = y
                while (y < height && mask[y * width + x]) y++
                for (yy in start until y) verticalSpan[yy * width + x] = y - start
            }
        }
        // Horizontal owns ties; vertical owns pixels with a longer vertical run.
        for (y in 0 until height) {
            var x = 0
            while (x < width) {
                val i = y * width + x
                if (!mask[i] || verticalSpan[i] > horizontalSpan[i]) { x++; continue }
                val start = x
                val limit = minOf(width, start + maxSegment)
                x++
                while (x < limit) {
                    val j = y * width + x
                    if (!mask[j] || verticalSpan[j] > horizontalSpan[j]) break
                    x++
                }
                val startPixel = if (start > 0 && mask[y * width + start - 1] &&
                    verticalSpan[y * width + start - 1] <= horizontalSpan[y * width + start - 1]) start - 0.5f else start + 0.5f
                val endPixel = if (x < width && mask[y * width + x] &&
                    verticalSpan[y * width + x] <= horizontalSpan[y * width + x]) x + 0.5f else x - 0.5f
                addLine(strokes, startPixel * scaleX, (y + 0.5f) * scaleY,
                    endPixel * scaleX, (y + 0.5f) * scaleY, Color.BLACK, canvasWidth, canvasHeight)
            }
        }
        for (x in 0 until width) {
            var y = 0
            while (y < height) {
                val i = y * width + x
                if (!mask[i] || horizontalSpan[i] >= verticalSpan[i]) { y++; continue }
                val start = y
                val limit = minOf(height, start + maxSegment)
                y++
                while (y < limit) {
                    val j = y * width + x
                    if (!mask[j] || horizontalSpan[j] >= verticalSpan[j]) break
                    y++
                }
                val startPixel = if (start > 0 && mask[(start - 1) * width + x] &&
                    horizontalSpan[(start - 1) * width + x] < verticalSpan[(start - 1) * width + x]) start - 0.5f else start + 0.5f
                val endPixel = if (y < height && mask[y * width + x] &&
                    horizontalSpan[y * width + x] < verticalSpan[y * width + x]) y + 0.5f else y - 0.5f
                addLine(strokes, (x + 0.5f) * scaleX, startPixel * scaleY,
                    (x + 0.5f) * scaleX, endPixel * scaleY, Color.BLACK, canvasWidth, canvasHeight)
            }
        }
    }

    private fun addVerticalFullToneRuns(
        luminance: IntArray,
        width: Int,
        height: Int,
        scaleX: Float,
        scaleY: Float,
        canvasWidth: Int,
        canvasHeight: Int,
        strokes: MutableList<VyroxStroke>,
        threshold: Int
    ) {
        val maxSegment = 18
        for (x in 0 until width) {
            var y = 0
            while (y < height) {
                if (luminance[y * width + x] > threshold) { y++; continue }
                val start = y
                y++
                while (y < height && y - start < maxSegment && luminance[y * width + x] <= threshold) y++
                val endY = if (y < height && luminance[y * width + x] <= threshold) y + 0.5f else y - 0.5f
                addLine(strokes, (x + 0.5f) * scaleX, (start + 0.5f) * scaleY,
                    (x + 0.5f) * scaleX, endY * scaleY, Color.BLACK, canvasWidth, canvasHeight)
            }
        }
    }

    private fun addFullToneRuns(
        luminance: IntArray,
        width: Int,
        height: Int,
        scaleX: Float,
        scaleY: Float,
        canvasWidth: Int,
        canvasHeight: Int,
        strokes: MutableList<VyroxStroke>,
        threshold: Int
    ) {
        for (y in 0 until height) {
            var start = -1
            for (x in 0..width) {
                val dark = x < width && luminance[y * width + x] <= threshold
                if (dark && start < 0) start = x
                if ((!dark || x == width) && start >= 0) {
                    val end = x - 1
                    val x1 = start * scaleX
                    val x2 = end * scaleX
                    val py = y * scaleY
                    if (strokes.size >= MAX_STROKES) {
                        throw IllegalStateException("Drawing exceeds the safe stroke limit; reduce image detail")
                    }
                    strokes += VyroxStroke(
                        x1 = (x1 / canvasWidth.toFloat()).coerceIn(0f, 1f),
                        y = (py / canvasHeight.toFloat()).coerceIn(0f, 1f),
                        x2 = (x2 / canvasWidth.toFloat()).coerceIn(0f, 1f),
                        y2 = (py / canvasHeight.toFloat()).coerceIn(0f, 1f),
                        color = Color.BLACK
                    )
                    start = -1
                }
            }
        }
    }

    private fun sobelMask(
        luminance: IntArray,
        width: Int,
        height: Int,
        sensitivity: Int,
        thickness: Int
    ): BooleanArray {
        val edge = BooleanArray(luminance.size)
        val threshold = ((101 - sensitivity.coerceIn(1, 100)) * 2.5f).toInt().coerceIn(15, 230)
        for (y in 1 until height - 1) {
            val row = y * width
            val above = row - width
            val below = row + width
            for (x in 1 until width - 1) {
                val gx = (luminance[above + x + 1] - luminance[above + x - 1]) +
                    2 * (luminance[row + x + 1] - luminance[row + x - 1]) +
                    (luminance[below + x + 1] - luminance[below + x - 1])
                val gy = (luminance[below + x - 1] - luminance[above + x - 1]) +
                    2 * (luminance[below + x] - luminance[above + x]) +
                    (luminance[below + x + 1] - luminance[above + x + 1])
                if (sqrt((gx * gx + gy * gy).toDouble()) >= threshold) edge[row + x] = true
            }
        }
        if (thickness <= 1) return edge
        val dilated = BooleanArray(edge.size)
        val radius = (thickness - 1).coerceAtMost(2)
        for (y in 0 until height) for (x in 0 until width) {
            if (!edge[y * width + x]) continue
            for (dy in -radius..radius) for (dx in -radius..radius) {
                val nx = x + dx
                val ny = y + dy
                if (nx in 0 until width && ny in 0 until height) dilated[ny * width + nx] = true
            }
        }
        return dilated
    }

    private fun traceEdgeMask(
        edgeMask: BooleanArray,
        width: Int,
        height: Int,
        scaleX: Float,
        scaleY: Float,
        canvasWidth: Int,
        canvasHeight: Int
    ): MutableList<VyroxStroke> {
        val visited = BooleanArray(edgeMask.size)
        val neighbors = IntArray(8)
        val output = ArrayList<VyroxStroke>()

        fun collect(index: Int): Int {
            val x = index % width
            val y = index / width
            var count = 0
            for (dy in -1..1) for (dx in -1..1) {
                if (dx == 0 && dy == 0) continue
                val nx = x + dx
                val ny = y + dy
                if (nx !in 0 until width || ny !in 0 until height) continue
                val next = ny * width + nx
                if (!edgeMask[next]) continue
                if (dx != 0 && dy != 0 &&
                    (edgeMask[y * width + nx] || edgeMask[ny * width + x])) continue
                neighbors[count++] = next
            }
            return count
        }

        fun nextPoint(current: Int, previous: Int, start: Int): Int {
            val count = collect(current)
            val x = current % width
            val y = current / width
            val vx = x - previous % width
            val vy = y - previous / width
            val vLength = hypot(vx.toDouble(), vy.toDouble()).toFloat().coerceAtLeast(1f)
            var best = -1
            var bestScore = Float.NEGATIVE_INFINITY
            for (i in 0 until count) {
                val candidate = neighbors[i]
                if (candidate == previous || (visited[candidate] && candidate != start)) continue
                val dx = candidate % width - x
                val dy = candidate / width - y
                val length = hypot(dx.toDouble(), dy.toDouble()).toFloat()
                val score = (vx * dx + vy * dy) / (vLength * length)
                if (score > bestScore) {
                    bestScore = score
                    best = candidate
                }
            }
            return best
        }

        fun point(index: Int): Pair<Float, Float> =
            Pair((index % width) * scaleX, (index / width) * scaleY)

        fun emit(raw: MutableList<Pair<Float, Float>>) {
            if (raw.isEmpty()) return
            val simplified = ArrayList<Pair<Float, Float>>(raw.size)
            simplified += raw.first()
            var lastKept = 0
            for (i in 1 until raw.lastIndex) {
                val a = raw[lastKept]
                val b = raw[i]
                val c = raw[i + 1]
                val abx = b.first - a.first
                val aby = b.second - a.second
                val bcx = c.first - b.first
                val bcy = c.second - b.second
                val cross = abx * bcy - aby * bcx
                val dot = abx * bcx + aby * bcy
                if (kotlin.math.abs(cross) >= 1e-4f || dot <= 0f) {
                    simplified += b
                    lastKept = i
                }
            }
            simplified += raw.last()

            val smoothed = if (simplified.size in 4..512) {
                val curve = ArrayList<Pair<Float, Float>>(simplified.size * 2)
                curve += simplified.first()
                for (i in 0 until simplified.lastIndex) {
                    val a = simplified[i]
                    val b = simplified[i + 1]
                    curve += Pair(0.75f * a.first + 0.25f * b.first, 0.75f * a.second + 0.25f * b.second)
                    curve += Pair(0.25f * a.first + 0.75f * b.first, 0.25f * a.second + 0.75f * b.second)
                }
                curve += simplified.last()
                curve
            } else simplified

            var length = 0f
            for (i in 0 until smoothed.lastIndex) {
                length += hypot(
                    (smoothed[i + 1].first - smoothed[i].first).toDouble(),
                    (smoothed[i + 1].second - smoothed[i].second).toDouble()
                ).toFloat()
            }
            if (length < 2.5f && smoothed.size > 1) return
            // Saved VYR6 plans cap each polyline at 4096 points. Split longer
            // contours with one shared endpoint so every segment survives restore.
            var chunkStart = 0
            while (chunkStart < smoothed.size) {
                val chunkEnd = minOf(chunkStart + 4096, smoothed.size)
                val chunk = smoothed.subList(chunkStart, chunkEnd)
                val coords = FloatArray(chunk.size * 2)
                chunk.forEachIndexed { index, p ->
                    coords[index * 2] = (p.first / canvasWidth.toFloat()).coerceIn(0f, 1f)
                    coords[index * 2 + 1] = (p.second / canvasHeight.toFloat()).coerceIn(0f, 1f)
                }
                val first = chunk.first()
                val last = chunk.last()
                output += VyroxStroke(
                    x1 = (first.first / canvasWidth.toFloat()).coerceIn(0f, 1f),
                    y = (first.second / canvasHeight.toFloat()).coerceIn(0f, 1f),
                    x2 = (last.first / canvasWidth.toFloat()).coerceIn(0f, 1f),
                    y2 = (last.second / canvasHeight.toFloat()).coerceIn(0f, 1f),
                    color = Color.BLACK,
                    pathPoints = coords
                )
                if (chunkEnd >= smoothed.size) break
                chunkStart = chunkEnd - 1
            }
        }

        fun trace(start: Int, first: Int) {
            val raw = mutableListOf(point(start))
            visited[start] = true
            var previous = start
            var current = first
            var steps = 0
            while (steps++ < edgeMask.size && current != start && !visited[current]) {
                visited[current] = true
                raw += point(current)
                // Continue through junctions using the straightest available edge.
                // Stopping at every branch split contours into many tiny fragments;
                // choosing the best directional continuation keeps long natural strokes.
                val next = nextPoint(current, previous, start)
                if (next < 0) break
                previous = current
                current = next
            }
            if (current == start && raw.size > 2) raw += point(start)
            emit(raw)
        }

        for (index in edgeMask.indices) {
            if (!edgeMask[index] || collect(index) == 2) continue
            val count = collect(index)
            val candidates = IntArray(count) { neighbors[it] }
            for (candidate in candidates) if (!visited[candidate]) trace(index, candidate)
            if (count == 0) visited[index] = true
        }
        for (index in edgeMask.indices) {
            if (!edgeMask[index] || visited[index]) continue
            val count = collect(index)
            if (count == 0) visited[index] = true
            else trace(index, neighbors[0])
        }
        return output
    }

    private fun luminance(color: Int): Int =
        (299 * Color.red(color) + 587 * Color.green(color) + 114 * Color.blue(color)) / 1000
}
