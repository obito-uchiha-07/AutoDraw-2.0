package com.obito.autodraw

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.abs
import kotlin.math.sqrt
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Offline, deterministic detail-preservation and tiny-gap repair for VYROX.
 *
 * This deliberately runs after ImageProcessor and before VyroxStrokePlanner:
 * the preview and the actual Accessibility drawing therefore consume the
 * same enhanced raster and the same stroke plan.
 *
 * It does not invent semantic details. It preserves existing fine contrast,
 * sharpens tonal modes gently, and joins only short, directionally aligned
 * endpoints in OUTLINE/COMIC line art.
 */
data class VyroxDetailGapReport(
    val bitmap: Bitmap,
    val detectedEndpoints: Int,
    val repairedGaps: Int,
    val enhancedPixels: Int
)

object VyroxDetailGapEngine {
    private data class Endpoint(
        val x: Int,
        val y: Int,
        val outwardX: Int,
        val outwardY: Int
    )

    private data class Candidate(
        val first: Int,
        val second: Int,
        val distance: Float
    )

    /**
     * [detail] is VYROX's existing 0..100 detail control.
     * COLOR and PIXEL ART are returned unchanged to preserve exact palette
     * swatches and intentional block geometry.
     */
    suspend fun enhance(
        source: Bitmap,
        mode: String,
        detail: Float
    ): VyroxDetailGapReport {
        require(!source.isRecycled && source.width > 0 && source.height > 0) {
            "Cannot enhance an empty or recycled bitmap"
        }
        if (mode == "COLOR" || mode == "GREEN" || mode == "PIXEL ART") {
            return VyroxDetailGapReport(source, 0, 0, 0)
        }

        val width = source.width
        val height = source.height
        val size = width * height
        val context = currentCoroutineContext()
        val pixels = IntArray(size)
        source.getPixels(pixels, 0, width, 0, 0, width, height)

        val gray = IntArray(size)
        var borderSum = 0L
        var borderCount = 0
        val borderStepX = (width / 128).coerceAtLeast(1)
        val borderStepY = (height / 128).coerceAtLeast(1)
        fun luminance(pixel: Int): Int =
            (Color.red(pixel) * 299 + Color.green(pixel) * 587 + Color.blue(pixel) * 114) / 1000

        for (y in 0 until height) {
            if ((y and 15) == 0) context.ensureActive()
            for (x in 0 until width) {
                val i = y * width + x
                gray[i] = luminance(pixels[i])
            }
        }
        for (x in 0 until width step borderStepX) {
            borderSum += gray[x].toLong()
            borderSum += gray[(height - 1) * width + x].toLong()
            borderCount += 2
        }
        for (y in 0 until height step borderStepY) {
            borderSum += gray[y * width].toLong()
            borderSum += gray[y * width + width - 1].toLong()
            borderCount += 2
        }
        val darkBackground = borderCount > 0 && borderSum / borderCount < 128L

        // Keep the source's one-pixel marks. No blur, erosion, or global
        // morphology is applied, because those can erase eyelashes/hair lines.
        val output = pixels.copyOf()
        var enhancedPixels = 0
        val sharpenAmount = 0.08f + detail.coerceIn(0f, 100f) / 100f * 0.18f
        if (mode !in setOf("OUTLINE", "COMIC")) {
            for (y in 1 until height - 1) {
                if ((y and 15) == 0) context.ensureActive()
                for (x in 1 until width - 1) {
                    val i = y * width + x
                    val center = gray[i]
                    val neighbours = gray[i - width] + gray[i + width] +
                        gray[i - 1] + gray[i + 1]
                    val localMean = neighbours / 4
                    val difference = center - localMean
                    if (abs(difference) < 12) continue
                    val value = (center + difference * sharpenAmount)
                        .toInt().coerceIn(0, 255)
                    if (value != center) {
                        val alpha = Color.alpha(pixels[i])
                        output[i] = Color.argb(alpha, value, value, value)
                        enhancedPixels++
                    }
                }
            }
        }

        if (mode !in setOf("OUTLINE", "COMIC") || width < 3 || height < 3) {
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            bitmap.setPixels(output, 0, width, 0, 0, width, height)
            return VyroxDetailGapReport(bitmap, 0, 0, enhancedPixels)
        }

        // A line pixel is foreground relative to the inferred paper polarity.
        // A conservative threshold avoids treating faint paper texture as ink.
        val foreground = BooleanArray(size)
        val threshold = if (darkBackground) 28 else 238
        for (i in gray.indices) {
            if ((i and 8191) == 0) context.ensureActive()
            foreground[i] = if (darkBackground) gray[i] > threshold else gray[i] < threshold
        }

        val endpoints = ArrayList<Endpoint>()
        for (y in 1 until height - 1) {
            if ((y and 15) == 0) context.ensureActive()
            for (x in 1 until width - 1) {
                val index = y * width + x
                if (!foreground[index]) continue
                var neighbourCount = 0
                var neighbourX = 0
                var neighbourY = 0
                for (dy in -1..1) for (dx in -1..1) {
                    if (dx == 0 && dy == 0) continue
                    if (foreground[(y + dy) * width + x + dx]) {
                        neighbourCount++
                        neighbourX = dx
                        neighbourY = dy
                    }
                }
                if (neighbourCount == 1) {
                    endpoints.add(Endpoint(x, y, -neighbourX, -neighbourY))
                }
            }
        }

        // Spatial lookup keeps candidate matching bounded even for dense images.
        val endpointAt = IntArray(size) { -1 }
        endpoints.forEachIndexed { index, endpoint ->
            endpointAt[endpoint.y * width + endpoint.x] = index
        }
        val candidates = ArrayList<Candidate>()
        val maxDistance = if (detail >= 70f) 3.2f else 2.4f
        val maxDistanceSquared = maxDistance * maxDistance
        for (i in endpoints.indices) {
            if ((i and 255) == 0) context.ensureActive()
            val a = endpoints[i]
            for (dy in -3..3) for (dx in -3..3) {
                if (dx == 0 && dy == 0) continue
                val bx = a.x + dx
                val by = a.y + dy
                if (bx !in 1 until width - 1 || by !in 1 until height - 1) continue
                val j = endpointAt[by * width + bx]
                if (j <= i) continue
                val distanceSquared = (dx * dx + dy * dy).toFloat()
                if (distanceSquared > maxDistanceSquared || distanceSquared == 0f) continue
                val distance = sqrt(distanceSquared)
                val b = endpoints[j]
                val alignmentA = (a.outwardX * dx + a.outwardY * dy) / distance
                val alignmentB = (b.outwardX * -dx + b.outwardY * -dy) / distance
                // Both strokes must point toward the proposed connection.
                if (alignmentA >= 0.45f && alignmentB >= 0.45f) {
                    candidates.add(Candidate(i, j, distance))
                }
            }
        }
        candidates.sortBy { it.distance }

        val paired = BooleanArray(endpoints.size)
        var repairedGaps = 0
        for (candidate in candidates) {
            context.ensureActive()
            if (paired[candidate.first] || paired[candidate.second]) continue
            val a = endpoints[candidate.first]
            val b = endpoints[candidate.second]
            drawConnector(
                foreground, width, height, a.x, a.y, b.x, b.y,
                if (darkBackground) Color.WHITE else Color.BLACK
            )
            paired[candidate.first] = true
            paired[candidate.second] = true
            repairedGaps++
        }

        // Re-apply only the pixels added by the connector. Original pixel colours
        // remain untouched, including antialiasing and source-specific line tone.
        val ink = if (darkBackground) Color.WHITE else Color.BLACK
        for (i in foreground.indices) {
            if ((i and 8191) == 0) context.ensureActive()
            if (foreground[i] && !isForegroundPixel(pixels[i], darkBackground, threshold)) {
                output[i] = ink
            }
        }

        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.setPixels(output, 0, width, 0, 0, width, height)
        return VyroxDetailGapReport(bitmap, endpoints.size, repairedGaps, enhancedPixels)
    }

    private fun isForegroundPixel(pixel: Int, darkBackground: Boolean, threshold: Int): Boolean {
        val lum = (Color.red(pixel) * 299 + Color.green(pixel) * 587 + Color.blue(pixel) * 114) / 1000
        return if (darkBackground) lum > threshold else lum < threshold
    }

    private fun drawConnector(
        mask: BooleanArray,
        width: Int,
        height: Int,
        x0: Int,
        y0: Int,
        x1: Int,
        y1: Int,
        ink: Int
    ) {
        // The mask is used as a temporary set; [ink] documents the chosen polarity
        // and is intentionally not written here.
        var x = x0
        var y = y0
        val dx = abs(x1 - x0)
        val sx = if (x0 < x1) 1 else -1
        val dy = -abs(y1 - y0)
        val sy = if (y0 < y1) 1 else -1
        var error = dx + dy
        while (true) {
            mask[y * width + x] = true
            if (x == x1 && y == y1) break
            val twice = 2 * error
            if (twice >= dy) { error += dy; x += sx }
            if (twice <= dx) { error += dx; y += sy }
        }
    }
}
