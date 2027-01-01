package com.obito.autodraw

import android.graphics.Bitmap
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.CancellationException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Mode-driven local image preparation. All seven modes produce a processed bitmap
 * that is later converted into the shared stroke plan.
 */
object ImageProcessor {
    /**
     * Offline, deterministic enhancement pass. It uses local edge-aware
     * sharpening and luminance contrast; no image is uploaded or sent online.
     * This is not a generative AI model.
     */
    private fun adjustRgb(source: Bitmap, brightness: Int, contrast: Float, invert: Boolean = false): Bitmap {
        val width = source.width
        val height = source.height
        val pixels = IntArray(width * height)
        source.getPixels(pixels, 0, width, 0, 0, width, height)
        val safeBrightness = brightness.coerceIn(-100, 100)
        val safeContrast = contrast.coerceIn(0.5f, 2f)
        for (i in pixels.indices) {
            val color = pixels[i]
            fun channel(shift: Int): Int {
                val value = (color ushr shift) and 255
                return (((value - 128f) * safeContrast) + 128f + safeBrightness).toInt().coerceIn(0, 255)
            }
            val red = channel(16); val green = channel(8); val blue = channel(0)
            pixels[i] = (color and -0x1000000) or
                ((if (invert) 255 - red else red) shl 16) or
                ((if (invert) 255 - green else green) shl 8) or
                (if (invert) 255 - blue else blue)
        }
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, width, 0, 0, width, height)
        }
    }

    private fun sharpenRgb(source: Bitmap, amount: Float): Bitmap {
        val width = source.width
        val height = source.height
        if (width < 3 || height < 3 || amount <= 0f) return source.copy(Bitmap.Config.ARGB_8888, false)
        val input = IntArray(width * height)
        source.getPixels(input, 0, width, 0, 0, width, height)
        val output = input.copyOf()
        val strength = amount.coerceIn(0f, 2f) * 0.5f
        for (y in 1 until height - 1) {
            for (x in 1 until width - 1) {
                val i = y * width + x
                val center = input[i]
                val up = input[i - width]
                val down = input[i + width]
                val left = input[i - 1]
                val right = input[i + 1]
                fun channel(shift: Int): Int {
                    val value = (center ushr shift) and 255
                    val average = (((up ushr shift) and 255) + ((down ushr shift) and 255) +
                        ((left ushr shift) and 255) + ((right ushr shift) and 255)) / 4f
                    return (value + (value - average) * strength).toInt().coerceIn(0, 255)
                }
                output[i] = (center and -0x1000000) or
                    (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
            }
        }
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
            setPixels(output, 0, width, 0, 0, width, height)
        }
    }

    fun enhanceLocally(source: Bitmap): Bitmap {
        val width = source.width
        val height = source.height
        if (width < 3 || height < 3) return source.copy(Bitmap.Config.ARGB_8888, false)
        val input = IntArray(width * height)
        source.getPixels(input, 0, width, 0, 0, width, height)
        val output = input.copyOf()
        for (y in 1 until height - 1) for (x in 1 until width - 1) {
            val i = y * width + x
            val center = input[i]
            val up = input[i - width]
            val down = input[i + width]
            val left = input[i - 1]
            val right = input[i + 1]
            val avgR = (((up ushr 16) and 255) + ((down ushr 16) and 255) + ((left ushr 16) and 255) + ((right ushr 16) and 255)) / 4
            val avgG = (((up ushr 8) and 255) + ((down ushr 8) and 255) + ((left ushr 8) and 255) + ((right ushr 8) and 255)) / 4
            val avgB = ((up and 255) + (down and 255) + (left and 255) + (right and 255)) / 4
            val r = (center ushr 16) and 255
            val g = (center ushr 8) and 255
            val b = center and 255
            val localEdge = maxOf(kotlin.math.abs(r - avgR), kotlin.math.abs(g - avgG), kotlin.math.abs(b - avgB))
            val amount = if (localEdge > 42) 0.18f else 0.42f
            val nr = (r + (r - avgR) * amount).toInt().coerceIn(0, 255)
            val ng = (g + (g - avgG) * amount).toInt().coerceIn(0, 255)
            val nb = (b + (b - avgB) * amount).toInt().coerceIn(0, 255)
            output[i] = (center and -0x1000000) or (nr shl 16) or (ng shl 8) or nb
        }
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
            setPixels(output, 0, width, 0, 0, width, height)
        }
    }
    suspend fun process(source: Bitmap, mode: String, detail: Float, subMode: String = "FULL", brightness: Int = 0, contrast: Float = 1f, invert: Boolean = false, sharpen: Float = 0f): Bitmap {
        // Apply the same memory budget and cancellation contract to every mode,
        // including COLOR. Previously COLOR returned before reaching this guard.
        val width = source.width
        val height = source.height
        require(width > 0 && height > 0 && width.toLong() * height.toLong() <= 1_100_000L) {
            "Image exceeds the safe processing budget"
        }
        currentCoroutineContext().ensureActive()
        if (mode == "COLOR" || mode == "COLOR-QUANTIZATION") {
            require(ColorPalette.isLoaded) { "Load the original 120-colour palette before colour mode" }
            val adjustedSource = if (brightness == 0 && contrast == 1f && !invert) source
                else adjustRgb(source, brightness, contrast, invert)
            var sharpenedSource: Bitmap? = null
            return try {
                val paletteSource = if (sharpen > 0f) {
                    sharpenRgb(adjustedSource, sharpen).also { sharpenedSource = it }
                } else adjustedSource
                if (mode == "COLOR-QUANTIZATION") {
                    ColorPalette.applyQuantizedIfLoadedCancellable(paletteSource)
                } else {
                    ColorPalette.applyIfLoadedCancellable(paletteSource)
                }
            } finally {
                sharpenedSource?.let { if (it !== source && !it.isRecycled) it.recycle() }
                if (adjustedSource !== source && !adjustedSource.isRecycled) adjustedSource.recycle()
            }
        }
        if (mode == "12-SHADE") {
            require(ColorPalette.isLoaded) { "Load the 120-colour palette before 12-SHADE mode" }
        }
        val input = IntArray(width * height)
        source.getPixels(input, 0, width, 0, 0, width, height)
        val gray = IntArray(input.size)
        for (i in input.indices) {
            if ((i and 4095) == 0) currentCoroutineContext().ensureActive()
            val pixel = input[i]
            val r = (pixel ushr 16) and 255
            val g = (pixel ushr 8) and 255
            val b = pixel and 255
            val luminance = (0.299 * r + 0.587 * g + 0.114 * b).toInt()
            val adjusted = if (invert) 255 - luminance else luminance
            gray[i] = (((adjusted - 128f) * contrast.coerceIn(0.5f, 2f)) + 128f + brightness.coerceIn(-100, 100))
                .toInt().coerceIn(0, 255)
        }
        currentCoroutineContext().ensureActive()
        val styleFactor = when (subMode) {
            "FULL" -> 1f
            "OUTER" -> 0.88f
            "INNER" -> 1.12f
            "120-SHADE PALETTE" -> 1f
            "SOFT" -> 0.68f
            "DETAILED" -> 1.12f
            "PURE B&W" -> 1f
            "GRAYSCALE" -> 1f
            "CLEAN" -> 0.92f
            "ROUGH" -> 0.82f
            "CLASSIC" -> 1f
            "MANGA" -> 1.05f
            "16-BIT" -> 0.78f
            "8-BIT" -> 0.42f
            else -> 1f
        }
        val strength = (detail * styleFactor).coerceIn(0f, 100f) / 100f
        val faceMask = if (mode in listOf("OUTLINE", "BLACK & WHITE", "SKETCH", "COMIC")) detectFaceMask(source) else BooleanArray(0)
        currentCoroutineContext().ensureActive()
        var working = gray

        // Edge-aware noise cleaning leaves high-contrast boundaries and detected face regions intact.
        if (mode in listOf("OUTLINE", "BLACK & WHITE", "SKETCH", "COMIC")) {
            working = edgeAwareDenoise(working, width, height, 14f + (1f - strength) * 24f, faceMask)
        }
        if (sharpen > 0f && mode !in setOf("COLOR", "COLOR-QUANTIZATION")) {
            working = sharpenGray(working, width, height, sharpen.coerceIn(0f, 2f))
        }
        // Remove only a near-uniform light background connected to the image border.
        if (mode in listOf("OUTLINE", "SKETCH", "COMIC")) {
            working = removeUniformLightBackground(working, width, height)
        }
        if (mode in listOf("OUTLINE", "BLACK & WHITE", "SKETCH", "COMIC")) {
            working = autoContrast(working)
        }

        currentCoroutineContext().ensureActive()
        val output = IntArray(input.size) { -0x1000000 or 0xFFFFFF }
        currentCoroutineContext().ensureActive()
        when (mode) {
            "OUTLINE" -> {
                val edges = edgeMap(working, width, height)
                val baseThreshold = (210f - strength * 165f).coerceIn(35f, 210f)
                val threshold = when (subMode) {
                    "OUTER" -> (baseThreshold + 24f).coerceAtMost(235f)
                    "INNER" -> (baseThreshold - 18f).coerceAtLeast(18f)
                    else -> baseThreshold
                }
                for (i in output.indices) { if ((i and 4095) == 0) currentCoroutineContext().ensureActive(); output[i] = opaqueGray(if (edges[i] > threshold) 0 else 255) }
            }
            "12-SHADE" -> {
                // Preview uses the same twelve real grayscale pens as the stroke planner.
                // Quantize each pixel to the nearest supplied pen so the preview and
                // eventual drawing cannot disagree about the selected shade.
                val contrasted = autoContrast(working)
                val pens = IntArray(12) { ColorPalette.swatchAt(it) ?: android.graphics.Color.BLACK }
                val penLuminance = IntArray(12) { c ->
                    (299 * android.graphics.Color.red(pens[c]) +
                        587 * android.graphics.Color.green(pens[c]) +
                        114 * android.graphics.Color.blue(pens[c])) / 1000
                }
                for (i in contrasted.indices) {
                    if ((i and 4095) == 0) currentCoroutineContext().ensureActive()
                    var best = 0
                    var distance = Int.MAX_VALUE
                    for (pen in 0 until 12) {
                        val candidate = abs(penLuminance[pen] - contrasted[i])
                        if (candidate < distance) { distance = candidate; best = pen }
                    }
                    output[i] = pens[best] or (0xFF shl 24)
                }
            }
            "BLACK & WHITE" -> {
                val contrasted = autoContrast(working)
                if (subMode == "PURE B&W") {
                    // A true two-tone black/white result, intentionally distinct
                    // from SHADING and the twelve-step grayscale mode.
                    val threshold = otsuThreshold(contrasted)
                    for (i in contrasted.indices) {
                        if ((i and 4095) == 0) currentCoroutineContext().ensureActive()
                        output[i] = opaqueGray(if (contrasted[i] < threshold) 0 else 255)
                    }
                } else {
                    for (i in contrasted.indices) {
                        if ((i and 4095) == 0) currentCoroutineContext().ensureActive()
                        output[i] = opaqueGray(contrasted[i])
                    }
                }
            }
            "SHADING" -> {
                val contrasted = autoContrast(working)
                val contrast = 1.15f + strength * 1.35f
                val gamma = 0.85f + (1f - strength) * 0.45f
                for (i in working.indices) {
                    if ((i and 4095) == 0) currentCoroutineContext().ensureActive()
                    val normalized = contrasted[i] / 255f
                    val curved = Math.pow(normalized.toDouble(), gamma.toDouble()).toFloat() * 255f
                    output[i] = opaqueGray(((curved - 128f) * contrast + 128f).toInt().coerceIn(0, 255))
                }
            }
            "SKETCH" -> {
                val edges = edgeMap(working, width, height)
                val threshold = 24f + (1f - strength) * 34f
                for (i in working.indices) {
                    if ((i and 4095) == 0) currentCoroutineContext().ensureActive()
                    val pencil = (255f - edges[i] * 0.82f - (255 - working[i]) * 0.12f).toInt()
                    output[i] = opaqueGray(if (edges[i] > threshold) pencil.coerceIn(20, 235) else 248)
                }
            }
            "COMIC" -> {
                val edges = edgeMap(working, width, height)
                val levels = if (subMode == "MANGA") 2 else 3 + (strength * 2f).toInt()
                val step = 256 / levels
                val threshold = 62f - strength * 22f
                for (i in working.indices) {
                    if ((i and 4095) == 0) currentCoroutineContext().ensureActive()
                    val poster = ((working[i] / step) * step + step / 2).coerceIn(0, 255)
                    output[i] = opaqueGray(if (edges[i] > threshold) 12 else poster)
                }
            }
            "DITHER" -> {
                val diffusion = working.copyOf()
                val atkinson = subMode == "ATKINSON"
                for (y in 0 until height) {
                    currentCoroutineContext().ensureActive()
                    for (x in 0 until width) {
                        val i = y * width + x
                        val old = diffusion[i].coerceIn(0, 255)
                        // Four-tone error diffusion retains detail while making
                        // the stippled/dithered texture clearly different from shading.
                        val quantized = ((old + 42) / 85).coerceIn(0, 3) * 85
                        output[i] = opaqueGray(quantized)
                        val error = old - quantized
                        fun spread(dx: Int, dy: Int, factor: Float) {
                            val nx = x + dx; val ny = y + dy
                            if (nx in 0 until width && ny in 0 until height) {
                                val ni = ny * width + nx
                                diffusion[ni] = (diffusion[ni] + error * factor).toInt().coerceIn(0, 255)
                            }
                        }
                        if (atkinson) {
                            spread(1, 0, 0.125f); spread(2, 0, 0.125f)
                            spread(-1, 1, 0.125f); spread(0, 1, 0.125f); spread(1, 1, 0.125f)
                            spread(0, 2, 0.125f)
                        } else {
                            spread(1, 0, 7f / 16f); spread(-1, 1, 3f / 16f)
                            spread(0, 1, 5f / 16f); spread(1, 1, 1f / 16f)
                        }
                    }
                }
            }
            "PIXEL ART" -> {
                val block = if (subMode == "8-BIT") 12 else (3 + ((1f - strength) * 9f).toInt()).coerceIn(3, 12)
                val levels = 5
                for (by in 0 until height step block) {
                    currentCoroutineContext().ensureActive()
                    for (bx in 0 until width step block) {
                    var sum = 0
                    var count = 0
                    for (y in by until min(by + block, height)) for (x in bx until min(bx + block, width)) {
                        sum += working[y * width + x]
                        count++
                    }
                    val average = if (count == 0) 255 else sum / count
                    val quantized = ((average * levels / 256) * (255 / (levels - 1))).coerceIn(0, 255)
                    for (y in by until min(by + block, height)) {
                        currentCoroutineContext().ensureActive()
                        for (x in bx until min(bx + block, width)) {
                            output[y * width + x] = opaqueGray(quantized)
                        }
                    }
                    }
                }
            }
            else -> for (i in working.indices) {
                if ((i and 4095) == 0) currentCoroutineContext().ensureActive()
                val value = ((working[i] - 128) * (1f + strength) + 128).toInt().coerceIn(0, 255)
                output[i] = opaqueGray(value)
            }
        }
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
            setPixels(output, 0, width, 0, 0, width, height)
        }
    }

    private fun otsuThreshold(gray: IntArray): Int {
        val histogram = IntArray(256)
        gray.forEach { histogram[it.coerceIn(0, 255)]++ }
        val total = gray.size.toDouble()
        var sum = 0.0
        for (value in 0..255) sum += value * histogram[value]
        var backgroundWeight = 0.0
        var backgroundSum = 0.0
        var bestVariance = -1.0
        var threshold = 127
        for (value in 0..255) {
            backgroundWeight += histogram[value]
            if (backgroundWeight <= 0.0) continue
            val foregroundWeight = total - backgroundWeight
            if (foregroundWeight <= 0.0) break
            backgroundSum += value * histogram[value]
            val backgroundMean = backgroundSum / backgroundWeight
            val foregroundMean = (sum - backgroundSum) / foregroundWeight
            val difference = backgroundMean - foregroundMean
            val variance = backgroundWeight * foregroundWeight * difference * difference
            if (variance > bestVariance) {
                bestVariance = variance
                threshold = value
            }
        }
        return threshold
    }

    private suspend fun sharpenGray(gray: IntArray, width: Int, height: Int, amount: Float): IntArray {
        if (width < 3 || height < 3 || amount <= 0f) return gray
        val result = gray.copyOf()
        for (y in 1 until height - 1) {
            currentCoroutineContext().ensureActive()
            for (x in 1 until width - 1) {
                val i = y * width + x
                val neighbors = gray[i - width] + gray[i + width] + gray[i - 1] + gray[i + 1]
                result[i] = (gray[i] + (gray[i] * 4 - neighbors) * amount * 0.25f).toInt().coerceIn(0, 255)
            }
        }
        return result
    }

    private suspend fun edgeAwareDenoise(gray: IntArray, width: Int, height: Int, tolerance: Float, faceMask: BooleanArray): IntArray {
        val result = gray.copyOf()
        for (y in 1 until height - 1) {
            currentCoroutineContext().ensureActive()
            for (x in 1 until width - 1) {
            val i = y * width + x
            if (faceMask.getOrNull(i) == true) continue
            val center = gray[i]
            var sum = center
            var count = 1
            for (dy in -1..1) for (dx in -1..1) {
                if (dx == 0 && dy == 0) continue
                val value = gray[(y + dy) * width + x + dx]
                if (abs(value - center) <= tolerance) { sum += value; count++ }
            }
            result[i] = sum / count
            }
        }
        return result
    }

    private suspend fun autoContrast(gray: IntArray): IntArray {
        val context = currentCoroutineContext()
        val histogram = IntArray(256)
        for (i in gray.indices) {
            if ((i and 4095) == 0) context.ensureActive()
            histogram[gray[i].coerceIn(0, 255)]++
        }
        val lowTarget = (gray.size * 0.01f).toInt()
        val highTarget = (gray.size * 0.99f).toInt()
        var cumulative = 0
        var low = 0
        var high = 255
        for (value in 0..255) {
            cumulative += histogram[value]
            if (cumulative >= lowTarget) { low = value; break }
        }
        cumulative = 0
        for (value in 0..255) {
            cumulative += histogram[value]
            if (cumulative >= highTarget) { high = value; break }
        }
        if (high <= low + 1) return gray
        val range = (high - low).toFloat()
        val stretched = IntArray(gray.size)
        for (i in gray.indices) {
            if ((i and 4095) == 0) context.ensureActive()
            stretched[i] = (((gray[i] - low) * 255f / range).toInt()).coerceIn(0, 255)
        }
        return stretched
    }

    private suspend fun removeUniformLightBackground(gray: IntArray, width: Int, height: Int): IntArray {
        if (width < 2 || height < 2) return gray
        val corners = intArrayOf(gray[0], gray[width - 1], gray[(height - 1) * width], gray[height * width - 1])
        val average = corners.average().toInt()
        if (average < 220 || corners.maxOrNull()!! - corners.minOrNull()!! > 18) return gray
        val tolerance = 20
        val visited = BooleanArray(gray.size)
        val queue = IntArray(gray.size)
        var head = 0
        var tail = 0
        fun enqueue(index: Int) {
            if (!visited[index] && abs(gray[index] - average) <= tolerance) {
                visited[index] = true
                queue[tail++] = index
            }
        }
        for (x in 0 until width) { enqueue(x); enqueue((height - 1) * width + x) }
        for (y in 0 until height) { enqueue(y * width); enqueue(y * width + width - 1) }
        val result = gray.copyOf()
        while (head < tail) {
            if ((head and 4095) == 0) currentCoroutineContext().ensureActive()
            val index = queue[head++]
            result[index] = 255
            val x = index % width
            val y = index / width
            if (x > 0) enqueue(index - 1)
            if (x < width - 1) enqueue(index + 1)
            if (y > 0) enqueue(index - width)
            if (y < height - 1) enqueue(index + width)
        }
        return result
    }

    private suspend fun detectFaceMask(source: Bitmap): BooleanArray {
        val width = source.width
        val height = source.height
        val context = currentCoroutineContext()
        return try {
            val mask = BooleanArray(width * height)
            val options = FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_NONE)
                .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_NONE)
                .enableTracking()
                .build()
            val detector = FaceDetection.getClient(options)
            val faces: List<Face> = suspendCancellableCoroutine { continuation ->
                val task = detector.process(InputImage.fromBitmap(source, 0))
                task.addOnCompleteListener { completed ->
                    runCatching { detector.close() }
                    if (!continuation.isActive) return@addOnCompleteListener
                    if (completed.isSuccessful) {
                        continuation.resume(completed.result ?: emptyList())
                    } else {
                        continuation.resumeWithException(
                            completed.exception ?: IllegalStateException("Face detection failed")
                        )
                    }
                }
                continuation.invokeOnCancellation { runCatching { detector.close() } }
            }
            for (face in faces) {
                context.ensureActive()
                val bounds = face.boundingBox
                val marginX = (bounds.width() * 0.16f).toInt()
                val marginY = (bounds.height() * 0.18f).toInt()
                val left = (bounds.left - marginX).coerceIn(0, width - 1)
                val right = (bounds.right + marginX).coerceIn(0, width - 1)
                val top = (bounds.top - marginY).coerceIn(0, height - 1)
                val bottom = (bounds.bottom + marginY).coerceIn(0, height - 1)
                for (y in top..bottom) {
                    context.ensureActive()
                    for (x in left..right) mask[y * width + x] = true
                }
            }
            mask
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: OutOfMemoryError) {
            BooleanArray(0)
        } catch (_: Exception) {
            BooleanArray(0)
        }
    }

    private suspend fun edgeMap(gray: IntArray, width: Int, height: Int): FloatArray {
        val edges = FloatArray(gray.size)
        for (y in 1 until height - 1) {
            currentCoroutineContext().ensureActive()
            for (x in 1 until width - 1) {
            val i = y * width + x
            val gx = -gray[i - width - 1] + gray[i - width + 1] - 2 * gray[i - 1] + 2 * gray[i + 1] - gray[i + width - 1] + gray[i + width + 1]
            val gy = -gray[i - width - 1] - 2 * gray[i - width] - gray[i - width + 1] + gray[i + width - 1] + 2 * gray[i + width] + gray[i + width + 1]
            edges[i] = sqrt((gx * gx + gy * gy).toFloat())
            }
        }
        return edges
    }

    private fun opaqueGray(value: Int): Int = -0x1000000 or (value shl 16) or (value shl 8) or value
}