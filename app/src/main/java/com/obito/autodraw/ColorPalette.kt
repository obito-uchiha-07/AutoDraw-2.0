package com.obito.autodraw

import android.graphics.Bitmap
import android.graphics.Color

/**
 * Exact 12 x 10 palette sampled from the user's uploaded reference chart.
 * Order is row-major, left-to-right, top-to-bottom. The first row is the
 * grayscale ramp (white -> black); black is slot 12, not slot 1.
 */
object ColorPalette {
    const val COLUMNS = 12
    const val ROWS = 10
    const val SLOT_COUNT = COLUMNS * ROWS
    const val BLACK_INDEX = 11

    private val swatches = intArrayOf(
        0xFFFFFFFF.toInt(), 0xFFECEDEA.toInt(), 0xFFD7D8D5.toInt(), 0xFFC4C4C4.toInt(),
        0xFFAFAFAF.toInt(), 0xFF9B9B9B.toInt(), 0xFF878787.toInt(), 0xFF727272.toInt(),
        0xFF5C5E5D.toInt(), 0xFF474948.toInt(), 0xFF323433.toInt(), 0xFF000000.toInt(),

        0xFF003849.toInt(), 0xFF031C53.toInt(), 0xFF10083B.toInt(), 0xFF2F063D.toInt(),
        0xFF3B091A.toInt(), 0xFF5A0800.toInt(), 0xFF551A00.toInt(), 0xFF533204.toInt(),
        0xFF524102.toInt(), 0xFF646103.toInt(), 0xFF4F5707.toInt(), 0xFF233D0D.toInt(),

        0xFF014D63.toInt(), 0xFF012E77.toInt(), 0xFF1A0A52.toInt(), 0xFF440C56.toInt(),
        0xFF521026.toInt(), 0xFF811200.toInt(), 0xFF782801.toInt(), 0xFF774C02.toInt(),
        0xFF755A04.toInt(), 0xFF8B8702.toInt(), 0xFF6B7809.toInt(), 0xFF375819.toInt(),

        0xFF036D92.toInt(), 0xFF0040A5.toInt(), 0xFF290A74.toInt(), 0xFF5C1578.toInt(),
        0xFF771939.toInt(), 0xFFAF1800.toInt(), 0xFFAC3D03.toInt(), 0xFFA56802.toInt(),
        0xFFA57B03.toInt(), 0xFFC2BE03.toInt(), 0xFF98A709.toInt(), 0xFF4E7926.toInt(),

        0xFF036D92.toInt(), 0xFF003FA5.toInt(), 0xFF2C0A75.toInt(), 0xFF5D1777.toInt(),
        0xFF761A39.toInt(), 0xFFB01700.toInt(), 0xFFAA3E01.toInt(), 0xFFA36902.toInt(),
        0xFFA47C03.toInt(), 0xFFC4BE03.toInt(), 0xFF98A60B.toInt(), 0xFF4F7A28.toInt(),

        0xFF048DB5.toInt(), 0xFF0052D1.toInt(), 0xFF35198F.toInt(), 0xFF761B9B.toInt(),
        0xFF98214B.toInt(), 0xFFDE2200.toInt(), 0xFFD85100.toInt(), 0xFFCE8604.toInt(),
        0xFFD19F05.toInt(), 0xFFF5EE00.toInt(), 0xFFBED114.toInt(), 0xFF669E35.toInt(),

        0xFF06A1DA.toInt(), 0xFF015EF7.toInt(), 0xFF4920AE.toInt(), 0xFF9724B8.toInt(),
        0xFFB72C57.toInt(), 0xFFFB4109.toInt(), 0xFFFE6802.toInt(), 0xFFFFAE01.toInt(),
        0xFFFACC01.toInt(), 0xFFFEFD40.toInt(), 0xFFD7EC31.toInt(), 0xFF77BB3E.toInt(),

        0xFF02C4FD.toInt(), 0xFF3786F8.toInt(), 0xFF572EE6.toInt(), 0xFFBA33EE.toInt(),
        0xFFE83875.toInt(), 0xFFFD6244.toInt(), 0xFFFD8440.toInt(), 0xFFFDB23E.toInt(),
        0xFFFFCC3B.toInt(), 0xFFFFF967.toInt(), 0xFFE1F060.toInt(), 0xFF95D45D.toInt(),

        0xFF54D4FB.toInt(), 0xFF73A4FC.toInt(), 0xFF804DF9.toInt(), 0xFFD050F6.toInt(),
        0xFFEF7099.toInt(), 0xFFFE8A7B.toInt(), 0xFFFEA377.toInt(), 0xFFFEC775.toInt(),
        0xFFFDD976.toInt(), 0xFFFDF994.toInt(), 0xFFE7F38D.toInt(), 0xFFB1DC89.toInt(),

        0xFF93E3FC.toInt(), 0xFFA6C6FD.toInt(), 0xFFAD8BFB.toInt(), 0xFFDD8FF7.toInt(),
        0xFFF6A5BC.toInt(), 0xFFFEB4AD.toInt(), 0xFFFDC3A9.toInt(), 0xFFFDDAA6.toInt(),
        0xFFFDE5A7.toInt(), 0xFFFEFBB8.toInt(), 0xFFF1F6B7.toInt(), 0xFFCBE8B5.toInt()
    )

    // 5-bit RGB lookup avoids a 120-colour search for every image pixel.
    @Volatile private var lookup: IntArray? = null

    val isLoaded: Boolean get() = swatches.size == SLOT_COUNT

    fun slotLabel(index: Int): String {
        require(index in 0 until SLOT_COUNT)
        return if (index == BLACK_INDEX) "BLACK" else "PALETTE SLOT ${index + 1}"
    }

    fun swatchAt(index: Int): Int? = swatches.getOrNull(index)

    private fun buildLookup(): IntArray {
        val table = IntArray(32 * 32 * 32)
        for (r5 in 0..31) for (g5 in 0..31) for (b5 in 0..31) {
            val r = (r5 * 255 + 15) / 31
            val g = (g5 * 255 + 15) / 31
            val b = (b5 * 255 + 15) / 31
            var bestIndex = 0
            var bestDistance = Int.MAX_VALUE
            for (i in swatches.indices) {
                val c = swatches[i]
                val dr = r - Color.red(c)
                val dg = g - Color.green(c)
                val db = b - Color.blue(c)
                // Weighted RGB distance gives green slightly less influence
                // than red/blue while remaining deterministic and fast.
                val distance = 3 * dr * dr + 4 * dg * dg + 2 * db * db
                if (distance < bestDistance) {
                    bestDistance = distance
                    bestIndex = i
                }
            }
            table[(r5 shl 10) or (g5 shl 5) or b5] = swatches[bestIndex]
        }
        return table
    }

    fun applyIfLoaded(source: Bitmap): Bitmap {
        val table = lookup ?: synchronized(this) {
            lookup ?: buildLookup().also { lookup = it }
        }
        val width = source.width
        val height = source.height
        val pixels = IntArray(width * height)
        source.getPixels(pixels, 0, width, 0, 0, width, height)
        for (i in pixels.indices) {
            val p = pixels[i]
            val r5 = (Color.red(p) * 31 + 127) / 255
            val g5 = (Color.green(p) * 31 + 127) / 255
            val b5 = (Color.blue(p) * 31 + 127) / 255
            val index = (r5 shl 10) or (g5 shl 5) or b5
            pixels[i] = (p and -0x1000000) or (table[index] and 0x00FFFFFF)
        }
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, width, 0, 0, width, height)
        }
    }
}
