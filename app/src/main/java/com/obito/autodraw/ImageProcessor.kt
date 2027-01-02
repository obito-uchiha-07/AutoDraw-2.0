package com.obito.autodraw

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Local preview processing only. This class does not execute strokes in WePlay.
 * COLOR uses the supplied fixed palette only when its exact swatches are loaded.
 */
object ImageProcessor {
    fun process(source: Bitmap, mode: String, detail: Float, subMode: String = ""): Bitmap {
        val width = source.width
        val height = source.height
        val input = IntArray(width * height)
        source.getPixels(input, 0, width, 0, 0, width, height)

        if (mode == "COLOR") {
            // Never invent substitute colours: until the user's exact 120 swatches
            // are loaded, retain the source image as an honest reference preview.
            return ColorPalette.applyIfLoaded(source)
        }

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
                val threshold = (210f - strength * 165f).coerceIn(35f, 210f)
                for (y in 1 until height - 1) {
                    for (x in 1 until width - 1) {
                        val i = y * width + x
                        val gx =
                            -gray[i - width - 1] + gray[i - width + 1] -
                            2 * gray[i - 1] + 2 * gray[i + 1] -
                            gray[i + width - 1] + gray[i + width + 1]
                        val gy =
                            -gray[i - width - 1] - 2 * gray[i - width] -
                            gray[i - width + 1] +
                            gray[i + width - 1] + 2 * gray[i + width] +
                            gray[i + width + 1]
                        val edge = sqrt((gx * gx + gy * gy).toFloat())
                        val value = if (edge > threshold) 0 else 255
                        output[i] = opaqueGray(value)
                    }
                }
            }
            "BLACK & WHITE" -> {
                val threshold = (190f - strength * 100f).coerceIn(45f, 210f)
                for (i in gray.indices) {
                    output[i] = opaqueGray(if (gray[i] < threshold) 0 else 255)
                }
            }
            "SHADING" -> {
                val contrast = 1.15f + strength * 1.35f
                val gamma = 0.85f + (1f - strength) * 0.45f
                for (i in gray.indices) {
                    val normalized = gray[i] / 255f
                    val curved = (Math.pow(normalized.toDouble(), gamma.toDouble()).toFloat() * 255f)
                    val value = ((curved - 128f) * contrast + 128f).toInt().coerceIn(0, 255)
                    output[i] = opaqueGray(value)
                }
            }
            else -> {
                val contrast = 1f + strength
                for (i in gray.indices) {
                    val value = ((gray[i] - 128) * contrast + 128).toInt().coerceIn(0, 255)
                    output[i] = opaqueGray(value)
                }
            }
        }

        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
            setPixels(output, 0, width, 0, 0, width, height)
        }
    }

    private fun opaqueGray(value: Int): Int =
        -0x1000000 or (value shl 16) or (value shl 8) or value
}
