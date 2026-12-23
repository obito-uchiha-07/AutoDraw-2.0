package com.obito.autodraw

import android.graphics.Bitmap

/**
 * Fixed 120-slot palette contract. Exact RGB swatches are intentionally empty
 * until the original user-provided 12x10 palette image is available.
 */
object ColorPalette {
    const val SLOT_COUNT = 120
    const val BLACK_FIRST_INDEX = 0

    // Populate from the original palette image in row-major order. Do not guess.
    @Volatile private var swatches: IntArray = intArrayOf()

    val isLoaded: Boolean get() = swatches.size == SLOT_COUNT

    fun slotLabel(index: Int): String {
        require(index in 0 until SLOT_COUNT)
        return if (index == BLACK_FIRST_INDEX) "BLACK" else "PALETTE SLOT ${index + 1}"
    }

    @Synchronized
    fun loadExactSwatches(colors: IntArray) {
        require(colors.size == SLOT_COUNT) { "Palette must contain exactly 120 colours" }
        require(colors[BLACK_FIRST_INDEX] == android.graphics.Color.BLACK) {
            "Palette slot 1 must be black"
        }
        swatches = colors.copyOf()
    }

    fun swatchAt(index: Int): Int? =
        if (isLoaded && index in 0 until SLOT_COUNT) swatches[index] else null

    fun applyIfLoaded(source: Bitmap): Bitmap {
        if (!isLoaded) return source.copy(Bitmap.Config.ARGB_8888, false)
        val palette = swatches
        val pixels = IntArray(source.width * source.height)
        source.getPixels(pixels, 0, source.width, 0, 0, source.width, source.height)
        for (i in pixels.indices) {
            val p = pixels[i]
            val r = (p ushr 16) and 255
            val g = (p ushr 8) and 255
            val b = p and 255
            var best = palette[0]
            var bestDistance = Int.MAX_VALUE
            for (candidate in palette) {
                val dr = r - ((candidate ushr 16) and 255)
                val dg = g - ((candidate ushr 8) and 255)
                val db = b - (candidate and 255)
                val distance = dr * dr + dg * dg + db * db
                if (distance < bestDistance) {
                    bestDistance = distance
                    best = candidate
                }
            }
            pixels[i] = (p and -0x1000000) or (best and 0x00FFFFFF)
        }
        return Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, source.width, 0, 0, source.width, source.height)
        }
    }
}
