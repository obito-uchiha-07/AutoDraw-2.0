package com.obito.autodraw

import android.graphics.Bitmap
import kotlin.math.sqrt

object ImageProcessor {

    fun process(source: Bitmap, mode: String, detail: Float): Bitmap {
        val width = source.width
        val height = source.height
        val input = IntArray(width * height)
        source.getPixels(input, 0, width, 0, 0, width, height)

        if (mode == "COLOR") {
            return source.copy(Bitmap.Config.ARGB_8888, false)
        }

        val gray = IntArray(input.size) { i ->
            val c = input[i]
            val r = (c shr 16) and 255
            val g = (c shr 8) and 255
            val b = c and 255
            (0.299 * r + 0.587 * g + 0.114 * b).toInt()
        }

        val output = IntArray(input.size)

        if (mode == "OUTLINE") {
            val threshold = (180f - detail * 1.4f).coerceIn(25f, 180f)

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
                    output[i] = -0x1000000 or (value shl 16) or
                        (value shl 8) or value
                }
            }
        } else {
            val contrast = 1f + detail / 100f

            for (i in gray.indices) {
                val value = ((gray[i] - 128) * contrast + 128)
                    .toInt().coerceIn(0, 255)
                output[i] = -0x1000000 or (value shl 16) or
                    (value shl 8) or value
            }
        }

        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            .apply { setPixels(output, 0, width, 0, 0, width, height) }
    }
}
