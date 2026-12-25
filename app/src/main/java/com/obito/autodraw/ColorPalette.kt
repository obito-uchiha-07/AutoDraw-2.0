package com.obito.autodraw

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Exact 120-slot palette contract, including black as slot 1. Values are sampled from the user's 12x10 image,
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
     * Samples the grayscale strip's final black cell, then the first 119 cells of the 12x10 colour grid.
     * The 120 chromatic swatches retain their original row/column order.
     */
    fun loadFromBitmap(context: Context, bitmap: Bitmap): Boolean {
        // Require enough source pixels to sample the interior of every cell;
        // tiny thumbnails cannot provide trustworthy 120-colour values.
        if (bitmap.width < 36 || bitmap.height < 30) return false
        val colors = IntArray(SLOT_COUNT)
        val cellW = bitmap.width.toFloat() / 12f
        val gridTop = (bitmap.height * 0.097f).toInt().coerceIn(1, bitmap.height - 1)
        val gridHeight = bitmap.height - gridTop
        val blackX = (11.5f * cellW).toInt().coerceIn(0, bitmap.width - 1)
        val grayY = (gridTop * 0.5f).toInt().coerceIn(0, bitmap.height - 1)
        colors[BLACK_FIRST_INDEX] = sampleCellColor(bitmap, blackX, grayY, cellW, maxOf(1f, gridTop.toFloat()))
        // The reference artwork may be JPEG-compressed or antialiased. Accept
        // only a genuinely near-black sample, then canonicalize slot 1 to exact
        // #000000 so compression noise cannot create a fake dark-grey entry.
        val blackSample = colors[BLACK_FIRST_INDEX]
        val blackDeviation = maxOf(
            Color.red(blackSample), Color.green(blackSample), Color.blue(blackSample)
        )
        if (blackDeviation > 24) return false
        colors[BLACK_FIRST_INDEX] = Color.BLACK
        val cellH = gridHeight.toFloat() / 10f
        for (row in 0 until 10) {
            for (col in 0 until 12) {
                val index = 1 + row * 12 + col
                if (index >= SLOT_COUNT) continue // black + 119 chromatic cells = 120 total
                val x = ((col + 0.5f) * cellW).toInt().coerceIn(0, bitmap.width - 1)
                val y = (gridTop + (row + 0.5f) * cellH).toInt().coerceIn(0, bitmap.height - 1)
                colors[index] = sampleCellColor(bitmap, x, y, cellW, cellH)
            }
        }
        loadExactSwatches(colors)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_SWATCHES, colors.joinToString(",") { it.toString() })
            .apply()
        return true
    }

    /**
     * Sample a small patch around each cell centre instead of one potentially
     * JPEG/anti-aliased pixel. The patch is capped to the inner portion of the
     * cell so borders and neighbouring swatches are excluded.
     */
    private fun sampleCellColor(bitmap: Bitmap, centerX: Int, centerY: Int, cellW: Float, cellH: Float): Int {
        val radiusX = minOf(2, ((cellW * 0.12f).toInt()).coerceAtLeast(0))
        val radiusY = minOf(2, ((cellH * 0.12f).toInt()).coerceAtLeast(0))
        val red = ArrayList<Int>(25)
        val green = ArrayList<Int>(25)
        val blue = ArrayList<Int>(25)
        for (dy in -radiusY..radiusY) {
            for (dx in -radiusX..radiusX) {
                val x = (centerX + dx).coerceIn(0, bitmap.width - 1)
                val y = (centerY + dy).coerceIn(0, bitmap.height - 1)
                val pixel = bitmap.getPixel(x, y)
                val alpha = Color.alpha(pixel)
                // Flatten transparent artwork pixels over white, matching the
                // visible palette cell instead of accidentally sampling hidden RGB.
                val inverseAlpha = 255 - alpha
                red += (((Color.red(pixel) * alpha) + (255 * inverseAlpha)) / 255)
                green += (((Color.green(pixel) * alpha) + (255 * inverseAlpha)) / 255)
                blue += (((Color.blue(pixel) * alpha) + (255 * inverseAlpha)) / 255)
            }
        }
        // Median rejects thin grid borders, compression ringing and isolated
        // antialiased pixels better than a simple average around the cell centre.
        red.sort()
        green.sort()
        blue.sort()
        val middle = red.size / 2
        return Color.rgb(red[middle], green[middle], blue[middle])
    }

    @Synchronized
    fun loadExactSwatches(colors: IntArray) {
        require(colors.size == SLOT_COUNT) { "Palette must contain exactly 120 colours including black" }
        require(colors[BLACK_FIRST_INDEX] == Color.BLACK) { "Palette slot 1 must be black" }
        swatches = colors.copyOf()
        lookup = null
    }

    fun slotLabel(index: Int): String {
        require(index in 0 until SLOT_COUNT)
        return if (index == BLACK_FIRST_INDEX) "COLOUR 1" else "COLOUR ${index + 1}"
    }

    /** Human-readable guidance name; the stored RGB/HEX remains the exact source swatch. */
    fun colorNameAt(index: Int): String? {
        val color = swatchAt(index) ?: return null
        if (index == BLACK_FIRST_INDEX) return "BLACK"
        val hsv = FloatArray(3)
        Color.colorToHSV(color, hsv)
        val hue = hsv[0]
        val saturation = hsv[1]
        val value = hsv[2]
        if (value < 0.16f) return "NEAR BLACK"
        if (saturation < 0.12f) return when {
            value > 0.92f -> "WHITE"
            value > 0.72f -> "LIGHT GREY"
            value > 0.42f -> "GREY"
            else -> "DARK GREY"
        }
        if (value < 0.38f) return when {
            hue < 18f || hue >= 345f -> "DARK RED"
            hue < 48f -> "DARK ORANGE"
            hue < 75f -> "OLIVE"
            hue < 165f -> "DARK GREEN"
            hue < 205f -> "DARK CYAN"
            hue < 260f -> "DARK BLUE"
            hue < 300f -> "DARK PURPLE"
            else -> "DARK PINK"
        }
        return when {
            hue < 12f || hue >= 350f -> if (value > 0.82f) "LIGHT RED" else "RED"
            hue < 32f -> "ORANGE"
            hue < 48f -> "GOLD"
            hue < 68f -> "YELLOW"
            hue < 88f -> "LIME"
            hue < 155f -> "GREEN"
            hue < 185f -> "TEAL"
            hue < 205f -> "CYAN"
            hue < 250f -> "BLUE"
            hue < 275f -> "VIOLET"
            hue < 310f -> "PURPLE"
            hue < 340f -> "MAGENTA"
            else -> "PINK"
        }
    }

    fun swatchAt(index: Int): Int? = if (isLoaded && index in 0 until SLOT_COUNT) swatches[index] else null
    fun indexOfColor(color: Int): Int = if (isLoaded) swatches.indexOf(color or (0xFF shl 24)) else -1

    fun nearestColor(color: Int): Int {
        check(isLoaded) { "Original 120-colour palette is not loaded" }
        val table = lookup ?: synchronized(this) {
            lookup ?: buildLookup(swatches).also { lookup = it }
        }
        val r = (color ushr 16) and 255
        val g = (color ushr 8) and 255
        val b = color and 255
        val key = ((r ushr 3) shl 10) or ((g ushr 3) shl 5) or (b ushr 3)
        return (0xFF shl 24) or table[key]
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

    /**
     * Coroutine-aware COLOR conversion. Checks cancellation while building the
     * RGB lookup table and while mapping source pixels, so replacing an image
     * does not leave a long, stale colour-quantization job running.
     */
    suspend fun applyIfLoadedCancellable(source: Bitmap): Bitmap {
        val width = source.width
        val height = source.height
        require(width > 0 && height > 0 && width.toLong() * height.toLong() <= 1_100_000L) {
            "Image exceeds the safe processing budget"
        }
        currentCoroutineContext().ensureActive()
        if (!isLoaded) return source.copy(Bitmap.Config.ARGB_8888, false)

        val palette = swatches
        val table = lookup ?: buildLookupCancellable(palette).let { built ->
            synchronized(this) {
                if (lookup == null) lookup = built
                lookup!!
            }
        }
        currentCoroutineContext().ensureActive()
        val pixels = IntArray(width * height)
        source.getPixels(pixels, 0, width, 0, 0, width, height)
        for (i in pixels.indices) {
            if ((i and 4095) == 0) currentCoroutineContext().ensureActive()
            val p = pixels[i]
            val alpha = (p ushr 24) and 255
            val key = if (alpha < 128) {
                (31 shl 10) or (31 shl 5) or 31
            } else {
                val r = (p ushr 16) and 255
                val g = (p ushr 8) and 255
                val b = p and 255
                ((r ushr 3) shl 10) or ((g ushr 3) shl 5) or (b ushr 3)
            }
            pixels[i] = (0xFF shl 24) or table[key]
        }
        currentCoroutineContext().ensureActive()
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, width, 0, 0, width, height)
        }
    }

    private suspend fun buildLookupCancellable(palette: IntArray): IntArray {
        val table = IntArray(32 * 32 * 32)
        for (ri in 0 until 32) {
            currentCoroutineContext().ensureActive()
            for (gi in 0 until 32) for (bi in 0 until 32) {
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
        }
        return table
    }

    fun applyIfLoaded(source: Bitmap): Bitmap {
        if (!isLoaded) return source.copy(Bitmap.Config.ARGB_8888, false)
        val palette = swatches
        val table = lookup ?: synchronized(this) {
            lookup ?: buildLookup(palette).also { lookup = it }
        }
        val pixels = IntArray(source.width * source.height)
        source.getPixels(pixels, 0, source.width, 0, 0, source.width, source.height)
        for (i in pixels.indices) {
            val p = pixels[i]
            val alpha = (p ushr 24) and 255
            // Transparent source pixels represent the canvas background. Map
            // them to the palette's nearest white swatch and make every planned
            // drawing colour opaque so it remains selectable in the palette UI.
            val key = if (alpha < 128) {
                (31 shl 10) or (31 shl 5) or 31
            } else {
                val r = (p ushr 16) and 255
                val g = (p ushr 8) and 255
                val b = p and 255
                ((r ushr 3) shl 10) or ((g ushr 3) shl 5) or (b ushr 3)
            }
            pixels[i] = (0xFF shl 24) or table[key]
        }
        return Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, source.width, 0, 0, source.width, source.height)
        }
    }
}