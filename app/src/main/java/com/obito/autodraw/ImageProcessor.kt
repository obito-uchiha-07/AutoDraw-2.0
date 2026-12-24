package com.obito.autodraw

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Local image preview processor only. It does not execute touches or strokes in WePlay.
 * COLOR is constrained to the exact user palette when that palette has been loaded.
 */
object ImageProcessor {
    fun process(source: Bitmap, mode: String, detail: Float): Bitmap {
        val width = source.width
        val height = source.height
        val input = IntArray(width * height)
        source.getPixels(input, 0, width, 0, 0, width, height)
        if (mode == "COLOR") return ColorPalette.applyIfLoaded(source)

        val gray = IntArray(input.size) { i ->
            val c = input[i]
            val r = (c ushr 16) and 255
            val g = (c ushr 8) and 255
            val b = c and 255
            (0.299 * r + 0.587 * g + 0.114 * b).toInt()
        }
        val output = IntArray(input.size) { -0x1000000 or 0xFFFFFF }
        val strength = detail.coerceIn(0f, 100f) / 100f

        when (mode) {
            "OUTLINE" -> {
                val edges = edgeMap(gray, width, height)
                val threshold = (210f - strength * 165f).coerceIn(35f, 210f)
                for (i in output.indices) output[i] = opaqueGray(if (edges[i] > threshold) 0 else 255)
            }
            "BLACK & WHITE" -> {
                val threshold = (190f - strength * 100f).coerceIn(45f, 210f)
                for (i in gray.indices) output[i] = opaqueGray(if (gray[i] < threshold) 0 else 255)
            }
            "SHADING" -> {
                val contrast = 1.15f + strength * 1.35f
                val gamma = 0.85f + (1f - strength) * 0.45f
                for (i in gray.indices) {
                    val normalized = gray[i] / 255f
                    val curved = Math.pow(normalized.toDouble(), gamma.toDouble()).toFloat() * 255f
                    output[i] = opaqueGray(((curved - 128f) * contrast + 128f).toInt().coerceIn(0, 255))
                }
            }
            "SKETCH" -> {
                // Pencil-style approximation: edge emphasis mixed with a light paper base.
                val edges = edgeMap(gray, width, height)
                val threshold = 24f + (1f - strength) * 34f
                for (i in gray.indices) {
                    val pencil = (255f - edges[i] * 0.82f - (255 - gray[i]) * 0.12f).toInt()
                    output[i] = opaqueGray(if (edges[i] > threshold) pencil.coerceIn(20, 235) else 248)
                }
            }
            "COMIC" -> {
                val edges = edgeMap(gray, width, height)
                val levels = 3 + (strength * 2f).toInt()
                val step = 256 / levels
                val threshold = 62f - strength * 22f
                for (i in gray.indices) {
                    val poster = ((gray[i] / step) * step + step / 2).coerceIn(0, 255)
                    output[i] = opaqueGray(if (edges[i] > threshold) 12 else poster)
                }
            }
            "PIXEL ART" -> {
                // Block-average luminance and quantized tones; not a claimed palette mode.
                val block = (3 + ((1f - strength) * 9f).toInt()).coerceIn(3, 12)
                val levels = 5
                for (by in 0 until height step block) {
                    for (bx in 0 until width step block) {
                        var sum = 0
                        var count = 0
                        for (y in by until minOf(by + block, height)) {
                            for (x in bx until minOf(bx + block, width)) {
                                sum += gray[y * width + x]
                                count++
                            }
                        }
                        val average = if (count == 0) 255 else sum / count
                        val quantized = ((average * levels / 256) * (255 / (levels - 1))).coerceIn(0, 255)
                        for (y in by until minOf(by + block, height)) {
                            for (x in bx until minOf(bx + block, width)) output[y * width + x] = opaqueGray(quantized)
                        }
                    }
                }
            }
            else -> for (i in gray.indices) {
                val value = ((gray[i] - 128) * (1f + strength) + 128).toInt().coerceIn(0, 255)
                output[i] = opaqueGray(value)
            }
        }

        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
            setPixels(output, 0, width, 0, 0, width, height)
        }
    }

    private fun edgeMap(gray: IntArray, width: Int, height: Int): FloatArray {
        val edges = FloatArray(gray.size)
        for (y in 1 until height - 1) for (x in 1 until width - 1) {
            val i = y * width + x
            val gx = -gray[i - width - 1] + gray[i - width + 1] - 2 * gray[i - 1] + 2 * gray[i + 1] - gray[i + width - 1] + gray[i + width + 1]
            val gy = -gray[i - width - 1] - 2 * gray[i - width] - gray[i - width + 1] + gray[i + width - 1] + 2 * gray[i + width] + gray[i + width + 1]
            edges[i] = sqrt((gx * gx + gy * gy).toFloat())
        }
        return edges
    }

    private fun opaqueGray(value: Int): Int = -0x1000000 or (value shl 16) or (value shl 8) or value
}