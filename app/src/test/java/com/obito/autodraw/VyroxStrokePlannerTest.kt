package com.obito.autodraw

import android.graphics.Bitmap
import android.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class VyroxStrokePlannerTest {

    @Test
    fun buildPreservesAnIsolatedDarkPixel() {
        val bitmap = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.WHITE)
            setPixel(4, 4, Color.BLACK)
        }

        val plan = VyroxStrokePlanner.build(bitmap, mode = "OUTLINE")

        assertEquals(8, plan.width)
        assertEquals(8, plan.height)
        assertFalse("A one-pixel detail must not be discarded", plan.strokes.isEmpty())
        assertEquals(1, plan.strokes.size)
    }

    @Test
    fun buildRejectsRecycledBitmap() {
        val bitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
        bitmap.recycle()

        assertThrows(IllegalArgumentException::class.java) {
            VyroxStrokePlanner.build(bitmap)
        }
    }

    @Test
    fun buildRejectsImageAboveSafePixelBudget() {
        val bitmap = Bitmap.createBitmap(1100, 1001, Bitmap.Config.ARGB_8888)

        try {
            assertThrows(IllegalArgumentException::class.java) {
                VyroxStrokePlanner.build(bitmap)
            }
        } finally {
            bitmap.recycle()
        }
    }
}
