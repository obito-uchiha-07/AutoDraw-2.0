package com.obito.autodraw

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Exact 120-slot palette contract, including black as slot 1. Values are sampled from the user's 12-grayscale + 108-colour reference image,
 * stored locally, and never synthesized or replaced with approximate colours.
 */
object ColorPalette {
    const val SLOT_COUNT = 120
    const val BLACK_FIRST_INDEX = 0
    private const val PREFS = "vyrox_exact_palette"
    private const val KEY_SWATCHES = "rgb_values"

    @Volatile private var swatches: IntArray = intArrayOf()
    @Volatile private var lookup: IntArray? = null
    @Volatile private var quantizedLookup: IntArray? = null
    // 120 source swatches sampled from the user's supplied 1536×1277 reference image.
    // Order: black, 11 remaining grayscale cells, then 9×12 chromatic cells row-major.
    private val BUNDLED_SWATCHES = intArrayOf(
        -16777216, -1, -1249814, -2631467, -3881788, -5263441, -6579301, -7895161, -9276814, -10723747,
        -12105400, -13487053, -16762807, -16704173, -15726533, -13695427, -12908262, -10876928, -11200000, -11324924,
        -11386622, -10394877, -11577593, -14467827, -16691869, -16699785, -15070384, -12317608, -11399130, -8318464,
        -8968702, -8958974, -9086460, -7633150, -9734135, -13019365, -16552560, -16760923, -13890955, -10480265,
        -8971975, -5236992, -5620223, -6002171, -5997565, -4014335, -6773237, -11568600, -16282699, -16756015,
        -13297265, -9036901, -6807221, -2219520, -2600704, -3242492, -3105532, -659968, -4206572, -10052045,
        -16407846, -16687369, -11984722, -6871880, -4772777, -311031, -104446, -20991, -340991, -66240,
        -2626511, -8799680, -16595715, -13138184, -11063578, -4574226, -1558665, -171452, -162752, -150978,
        -13507, -1689, -1970080, -6957987, -11217667, -9198340, -8368647, -3125002, -1085287, -95367,
        -89225, -80011, -140938, -132716, -1576051, -5120887, -7215876, -5847299, -5403653, -2256905,
        -678725, -19026, -146519, -140634, -137304, -66632, -919881, -3413837, -3410691, -3021825,
        -2700292, -1324292, -273444, -9003, -73003, -135726, -134444, -66850, -394789, -2101546
    )

    val isLoaded: Boolean get() = swatches.size == SLOT_COUNT

    fun loadBundledDefault(context: Context): Boolean {
        val reference = runCatching {
            BitmapFactory.decodeResource(context.resources, R.drawable.vyrox_color_palette)
        }.getOrNull()
        if (reference != null) {
            val loaded = try { loadFromBitmap(context, reference) } catch (_: Exception) { false }
            if (!reference.isRecycled) reference.recycle()
            if (loaded) return true
        }
        // Keep the previous exact swatch set as a fallback if a resource decode fails.
        loadExactSwatches(BUNDLED_SWATCHES)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_SWATCHES, BUNDLED_SWATCHES.joinToString(",") { it.toString() })
            .apply()
        return true
    }

    private fun isValidPalette(colors: IntArray): Boolean {
        if (colors.size != SLOT_COUNT || colors[0] != Color.BLACK) return false
        // The first twelve slots are contractually grayscale pens. A stale or
        // mis-oriented palette screenshot can otherwise put green/blue swatches
        // into these slots and make monochrome source art preview in one colour.
        for (index in 1 until 12) {
            val color = colors[index]
            val high = maxOf(Color.red(color), Color.green(color), Color.blue(color))
            val low = minOf(Color.red(color), Color.green(color), Color.blue(color))
            if (high - low > 32) return false
        }
        val chromaticCount = colors.drop(12).count { color ->
            val high = maxOf(Color.red(color), Color.green(color), Color.blue(color))
            val low = minOf(Color.red(color), Color.green(color), Color.blue(color))
            high - low >= 28
        }
        return chromaticCount >= 48
    }

    fun restore(context: Context): Boolean {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_SWATCHES, null) ?: return false
        val parsed = raw.split(",").mapNotNull { it.toIntOrNull() }.toIntArray()
        if (!isValidPalette(parsed)) return false
        swatches = parsed
        lookup = null
        return true
    }

    /**
     * Samples 11 non-black grayscale cells and all 108 chromatic cells; black is canonical slot 1.
     * This matches the supplied 12-cell grayscale strip plus 9×12 colour-grid artwork.
     */
    fun loadFromBitmap(context: Context, bitmap: Bitmap): Boolean {
        // Reference layout: 12 grayscale cells across the top strip, followed
        // by 9 rows × 12 chromatic cells. The top-left icon sits inside the
        // white first grayscale cell; its centre remains a valid white sample.
        if (bitmap.width < 120 || bitmap.height < 100) return false
        val colors = IntArray(SLOT_COUNT)
        val cellW = bitmap.width.toFloat() / 12f
        val stripHeight = (bitmap.height * 0.0963f).toInt().coerceIn(1, bitmap.height - 1)
        val chromaticLeft = (bitmap.width * 0.009f).toInt().coerceIn(0, bitmap.width - 1)
        val chromaticWidth = (bitmap.width - chromaticLeft).toFloat()
        val chromaticCellW = chromaticWidth / 12f

        // The supplied palette may be captured with the grayscale strip at
        // either edge. Detect the neutral band instead of assuming it is top.
        fun neutralBandScore(atTop: Boolean): Float {
            val y = if (atTop) stripHeight / 2 else bitmap.height - stripHeight / 2
            var saturation = 0f
            var sum = 0f
            var sumSq = 0f
            for (col in 0 until 12) {
                val x = ((col + 0.5f) * cellW).toInt().coerceIn(0, bitmap.width - 1)
                val c = bitmap.getPixel(x, y)
                val r = Color.red(c).toFloat()
                val g = Color.green(c).toFloat()
                val b = Color.blue(c).toFloat()
                val hi = maxOf(r, g, b)
                val lo = minOf(r, g, b)
                saturation += if (hi <= 0f) 0f else (hi - lo) / hi
                val lum = 0.299f * r + 0.587f * g + 0.114f * b
                sum += lum
                sumSq += lum * lum
            }
            val mean = sum / 12f
            val variance = (sumSq / 12f - mean * mean).coerceAtLeast(0f)
            return variance - saturation * 180f
        }
        val grayAtTop = neutralBandScore(true) >= neutralBandScore(false)
        val grayStartY = if (grayAtTop) 0 else bitmap.height - stripHeight
        val chromaticStartY = if (grayAtTop) stripHeight else 0
        val cellH = (bitmap.height - stripHeight).toFloat() / 9f
        val grayY = (grayStartY + stripHeight / 2).coerceIn(0, bitmap.height - 1)

        // Slot 1 is canonical black; slots 2–12 retain the other grayscale cells.
        colors[BLACK_FIRST_INDEX] = Color.BLACK
        for (col in 0 until 11) {
            val x = ((col + 0.5f) * cellW).toInt().coerceIn(0, bitmap.width - 1)
            colors[1 + col] = sampleCellColor(bitmap, x, grayY, cellW, stripHeight.toFloat())
        }
        // All 108 chromatic swatches are sampled from the region opposite the gray strip.
        for (row in 0 until 9) {
            for (col in 0 until 12) {
                val index = 12 + row * 12 + col
                val x = (chromaticLeft + (col + 0.5f) * chromaticCellW).toInt().coerceIn(0, bitmap.width - 1)
                val y = (chromaticStartY + (row + 0.5f) * cellH).toInt().coerceIn(0, bitmap.height - 1)
                colors[index] = sampleCellColor(bitmap, x, y, chromaticCellW, cellH)
            }
        }
        if (!isValidPalette(colors)) return false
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
        quantizedLookup = null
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

    private data class Lab(val l: Double, val a: Double, val b: Double)

    private fun rgbToLab(color: Int): Lab {
        fun linear(v: Int): Double {
            val c = v / 255.0
            return if (c <= 0.04045) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
        }
        val r = linear((color ushr 16) and 255)
        val g = linear((color ushr 8) and 255)
        val b = linear(color and 255)
        val x = (r * 0.4124564 + g * 0.3575761 + b * 0.1804375) / 0.95047
        val y = (r * 0.2126729 + g * 0.7151522 + b * 0.0721750)
        val z = (r * 0.0193339 + g * 0.1191920 + b * 0.9503041) / 1.08883
        fun pivot(t: Double): Double =
            if (t > 0.008856451679) Math.cbrt(t) else (7.787037037 * t) + (16.0 / 116.0)
        val fx = pivot(x)
        val fy = pivot(y)
        val fz = pivot(z)
        return Lab(116.0 * fy - 16.0, 500.0 * (fx - fy), 200.0 * (fy - fz))
    }

    private fun labDistance(a: Lab, b: Lab): Double {
        val dl = a.l - b.l
        val da = a.a - b.a
        val db = a.b - b.b
        return dl * dl + da * da + db * db
    }

    private fun buildLookup(palette: IntArray): IntArray {
        val table = IntArray(32 * 32 * 32)
        val paletteLab = palette.map(::rgbToLab)
        for (ri in 0 until 32) for (gi in 0 until 32) for (bi in 0 until 32) {
            val sample = rgbToLab(Color.rgb(ri * 8 + 4, gi * 8 + 4, bi * 8 + 4))
            var bestIndex = 0
            var bestDistance = Double.POSITIVE_INFINITY
            for (index in palette.indices) {
                val distance = labDistance(sample, paletteLab[index])
                if (distance < bestDistance) {
                    bestDistance = distance
                    bestIndex = index
                }
            }
            table[(ri shl 10) or (gi shl 5) or bi] = palette[bestIndex] and 0x00FFFFFF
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
            val pureBlack = alpha >= 128 && maxOf((p ushr 16) and 255, (p ushr 8) and 255, p and 255) <= 10
            pixels[i] = if (pureBlack) Color.BLACK else (0xFF shl 24) or table[key]
        }
        currentCoroutineContext().ensureActive()
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, width, 0, 0, width, height)
        }
    }

    suspend fun applyQuantizedIfLoadedCancellable(source: Bitmap): Bitmap {
        val width = source.width
        val height = source.height
        require(width > 0 && height > 0 && width.toLong() * height.toLong() <= 1_100_000L) {
            "Image exceeds the safe processing budget"
        }
        currentCoroutineContext().ensureActive()
        if (!isLoaded) return source.copy(Bitmap.Config.ARGB_8888, false)

        val palette = swatches
        val table = quantizedLookup ?: buildQuantizedLookupCancellable(palette).let { built ->
            synchronized(this) {
                if (quantizedLookup == null) quantizedLookup = built
                quantizedLookup!!
            }
        }
        currentCoroutineContext().ensureActive()
        val pixels = IntArray(width * height)
        source.getPixels(pixels, 0, width, 0, 0, width, height)
        val bayer = intArrayOf(
            0, 8, 2, 10,
            12, 4, 14, 6,
            3, 11, 1, 9,
            15, 7, 13, 5
        )
        for (i in pixels.indices) {
            if ((i and 4095) == 0) currentCoroutineContext().ensureActive()
            val pixel = pixels[i]
            val alpha = (pixel ushr 24) and 255
            val key = if (alpha < 128) {
                (63 shl 12) or (63 shl 6) or 63
            } else {
                val x = i % width
                val y = i / width
                // Gentle ordered RGB perturbation lets neighbouring pixels
                // choose nearby real palette swatches in gradients, producing
                // a richer, non-flat 120-colour pattern without changing COLOR.
                val adjustment = (bayer[(y and 3) * 4 + (x and 3)] - 7) * 2
                val red = (((pixel ushr 16) and 255) + adjustment).coerceIn(0, 255)
                val green = (((pixel ushr 8) and 255) + adjustment).coerceIn(0, 255)
                val blue = ((pixel and 255) + adjustment).coerceIn(0, 255)
                ((red ushr 2) shl 12) or ((green ushr 2) shl 6) or (blue ushr 2)
            }
            val pureBlack = alpha >= 128 &&
                maxOf((pixel ushr 16) and 255, (pixel ushr 8) and 255, pixel and 255) <= 10
            pixels[i] = if (pureBlack) Color.BLACK else (0xFF shl 24) or table[key]
        }
        currentCoroutineContext().ensureActive()
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, width, 0, 0, width, height)
        }
    }

    private suspend fun buildQuantizedLookupCancellable(palette: IntArray): IntArray {
        val table = IntArray(64 * 64 * 64)
        val paletteLab = palette.map(::rgbToLab)
        for (redIndex in 0 until 64) {
            currentCoroutineContext().ensureActive()
            for (greenIndex in 0 until 64) for (blueIndex in 0 until 64) {
                val sample = rgbToLab(
                    Color.rgb(redIndex * 4 + 2, greenIndex * 4 + 2, blueIndex * 4 + 2)
                )
                var bestIndex = 0
                var bestDistance = Double.POSITIVE_INFINITY
                for (index in palette.indices) {
                    val distance = labDistance(sample, paletteLab[index])
                    if (distance < bestDistance) {
                        bestDistance = distance
                        bestIndex = index
                    }
                }
                table[(redIndex shl 12) or (greenIndex shl 6) or blueIndex] =
                    palette[bestIndex] and 0x00FFFFFF
            }
        }
        return table
    }

    private suspend fun buildLookupCancellable(palette: IntArray): IntArray {
        val table = IntArray(32 * 32 * 32)
        val paletteLab = palette.map(::rgbToLab)
        for (ri in 0 until 32) {
            currentCoroutineContext().ensureActive()
            for (gi in 0 until 32) for (bi in 0 until 32) {
                val sample = rgbToLab(Color.rgb(ri * 8 + 4, gi * 8 + 4, bi * 8 + 4))
                var bestIndex = 0
                var bestDistance = Double.POSITIVE_INFINITY
                for (index in palette.indices) {
                    val distance = labDistance(sample, paletteLab[index])
                    if (distance < bestDistance) {
                        bestDistance = distance
                        bestIndex = index
                    }
                }
                table[(ri shl 10) or (gi shl 5) or bi] =
                    palette[bestIndex] and 0x00FFFFFF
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
            val pureBlack = alpha >= 128 && maxOf((p ushr 16) and 255, (p ushr 8) and 255, p and 255) <= 10
            pixels[i] = if (pureBlack) Color.BLACK else (0xFF shl 24) or table[key]
        }
        return Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, source.width, 0, 0, source.width, source.height)
        }
    }
}