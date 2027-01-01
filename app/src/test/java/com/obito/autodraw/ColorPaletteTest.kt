package com.obito.autodraw

import android.graphics.Bitmap
import android.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ColorPaletteTest {
    private fun installGrayscalePalette() {
        val colors = IntArray(ColorPalette.SLOT_COUNT) { index ->
            when (index) {
                0 -> Color.BLACK
                1 -> Color.WHITE
                in 2..11 -> {
                    val shade = 255 - (index - 1) * 23
                    Color.rgb(shade, shade, shade)
                }
                else -> Color.rgb(index % 256, (index * 3) % 256, (index * 7) % 256)
            }
        }
        ColorPalette.loadExactSwatches(colors)
    }

    @Test fun preservesThe120SlotContractAndBlackFirst() {
        installGrayscalePalette()
        assertEquals(120, ColorPalette.SLOT_COUNT)
        assertEquals(Color.BLACK, ColorPalette.swatchAt(0))
        assertEquals("COLOUR 1", ColorPalette.slotLabel(0))
        assertEquals("COLOUR 120", ColorPalette.slotLabel(119))
    }

    @Test fun firstTwelveSlotsAreGrayscalePens() {
        installGrayscalePalette()
        for (index in 0 until 12) {
            val color = requireNotNull(ColorPalette.swatchAt(index))
            assertEquals(Color.red(color), Color.green(color))
            assertEquals(Color.green(color), Color.blue(color))
        }
    }

    @Test fun twelveShadePlannerKeepsWhitePaperAndBlackInkMappedToGrayscalePens() {
        installGrayscalePalette()
        val bitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888).apply {
            setPixel(0, 0, Color.WHITE)
            setPixel(1, 0, Color.BLACK)
            setPixel(0, 1, Color.WHITE)
            setPixel(1, 1, Color.BLACK)
        }
        try {
            val plan = VyroxStrokePlanner.build(bitmap, mode = "12-SHADE")
            assertTrue(plan.strokes.any { it.color == Color.WHITE })
            assertTrue(plan.strokes.any { it.color == Color.BLACK })
        } finally {
            bitmap.recycle()
        }
    }

    @Test fun blackAndWhitePlannerSkipsWhiteCanvasPixels() {
        val bitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.WHITE)
            setPixel(0, 0, Color.BLACK)
        }
        try {
            val plan = VyroxStrokePlanner.build(bitmap, mode = "BLACK & WHITE")
            assertFalse(plan.strokes.isEmpty())
            assertTrue(plan.strokes.all { it.color == Color.BLACK })
        } finally {
            bitmap.recycle()
        }
    }
}
