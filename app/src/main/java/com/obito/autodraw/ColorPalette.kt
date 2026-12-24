package com.obito.autodraw

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color

/**
 * Exact 120-slot palette contract. Values are sampled from the user's 12x10 image,
 * stored locally, and never synthesized or replaced with approximate colours.
 */
object ColorPalette {
    const val SLOT_COUNT = 120
    const val BLACK_FIRST_INDEX = 0
    private const val PREFS = "vyrox_exact_palette"
    private const val KEY_SWATCHES = "rgb_values"

    @Volatile private var swatches: IntArray = intArrayOf()
    @Volatile private var lookup: IntArray? = null
    val isLoaded: Boolean get() = swatches.size == SLOT_COUNT

    fun restore(context: Context): Boolean {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_SWATCHES, null) ?: return false
        val parsed = raw.split(",").mapNotNull { it.toIntOrNull() }.toIntArray()
        if (parsed.size != SLOT_COUNT || parsed[0] != Color.BLACK) return false
        swatches = parsed
        lookup = null
        return true
    }

    /**
     * Samples the centre of each cell in a tightly cropped 12-column by 10-row image.
     * The first cell must be pure black; otherwise the image is rejected.
     */
    fun loadFromBitmap(context: Context, bitmap: Bitmap): Boolean {
        if (bitmap.width < 12 || bitmap.height < 10) return false
        val colors = IntArray(SLOT_COUNT)
        val cellW = bitmap.width.toFloat() / 12f
        val cellH = bitmap.height.toFloat() / 10f
        for (row in 0 until 10) {
            for (col in 0 until 12) {
                val x = ((col + 0.5f) * cellW).toInt().coerceIn(0, bitmap.width - 1)
                val y = ((row + 0.5f) * cellH).toInt().coerceIn(0, bitmap.height - 1)
                colors[row * 12 + col] = bitmap.getPixel(x, y) or (0xFF shl 24)
            }
        }
        if (colors[BLACK_FIRST_INDEX] != Color.BLACK) return false
        loadExactSwatches(colors)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_SWATCHES, colors.joinToString(",") { it.toString() })
            .apply()
        return true
    }

    @Synchronized
    fun loadExactSwatches(colors: IntArray) {
        require(colors.size == SLOT_COUNT) { "Palette must contain exactly 120 colours" }
        require(colors[BLACK_FIRST_INDEX] == Color.BLACK) { "Palette slot 1 must be black" }
        swatches = colors.copyOf()
        lookup = null
    }

    fun slotLabel(index: Int): String {
        require(index in 0 until SLOT_COUNT)
        return if (index == BLACK_FIRST_INDEX) "BLACK" else "PALETTE SLOT ${index + 1}"
    }

    fun swatchAt(index: Int): Int? = if (isLoaded && index in 0 until SLOT_COUNT) swatches[index] else null
    fun indexOfColor(color: Int): Int = if (isLoaded) swatches.indexOf(color or (0xFF shl 24)) else -1

    fun nearestColor(color: Int): Int {
        check(isLoaded) { "Original 120-colour palette is not loaded" }
        val r = Color.red(color)
        val g = Color.green(color)
        val b = Color.blue(color)
        var best = swatches[0]
        var bestDistance = Int.MAX_VALUE
        for (candidate in swatches) {
            val dr = r - Color.red(candidate)
            val dg = g - Color.green(candidate)
            val db = b - Color.blue(candidate)
            val distance = dr * dr + dg * dg + db * db
            if (distance < bestDistance) {
                bestDistance = distance
                best = candidate
            }
        }
        return best
    }
    fun hexAt(index: Int): String? = swatchAt(index)?.let { "#%06X".format(it and 0xFFFFFF) }

    private fun buildLookup(palette: IntArray): IntArray {
        val table = IntArray(32 * 32 * 32)
        for (ri in 0 until 32) for (gi in 0 until 32) for (bi in 0 until 32) {
            val r = ri * 8 + 4
            val g = gi * 8 + 4
            val b = bi * 8 + 4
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
            table[(ri shl 10) or (gi shl 5) or bi] = best and 0x00FFFFFF
        }
        return table
    }

    fun applyIfLoaded(source: Bitmap): Bitmap {
        if (!isLoaded) return source.copy(Bitmap.Config.ARGB_8888, false)
        val palette = swatches
        val table = lookup ?: buildLookup(palette).also { lookup = it }
        val pixels = IntArray(source.width * source.height)
        source.getPixels(pixels, 0, source.width, 0, 0, source.width, source.height)
        for (i in pixels.indices) {
            val p = pixels[i]
            val r = (p ushr 16) and 255
            val g = (p ushr 8) and 255
            val b = p and 255
            val key = ((r ushr 3) shl 10) or ((g ushr 3) shl 5) or (b ushr 3)
            pixels[i] = (p and -0x1000000) or table[key]
        }
        return Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, source.width, 0, 0, source.width, source.height)
        }
    }
}