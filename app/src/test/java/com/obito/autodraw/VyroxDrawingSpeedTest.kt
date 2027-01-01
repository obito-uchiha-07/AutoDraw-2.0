package com.obito.autodraw

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VyroxDrawingSpeedTest {
    @Test fun roundsAndClampsToSupportedIntegerSteps() {
        assertEquals(1f, VyroxDrawingSpeed.normalize(0.4f))
        assertEquals(6f, VyroxDrawingSpeed.normalize(5.6f))
        assertEquals(15f, VyroxDrawingSpeed.normalize(99f))
    }

    @Test fun nonFiniteValuesUseSafeDefault() {
        assertEquals(VyroxDrawingSpeed.DEFAULT, VyroxDrawingSpeed.normalize(Float.NaN))
        assertEquals(VyroxDrawingSpeed.DEFAULT, VyroxDrawingSpeed.normalize(Float.POSITIVE_INFINITY))
    }

    @Test fun presetsStayInsideSupportedRange() {
        assertEquals(listOf("SLOW" to 4f, "BALANCED" to 8f, "FAST" to 12f), VyroxDrawingSpeed.PRESETS)
        assertTrue(VyroxDrawingSpeed.PRESETS.all { it.second in VyroxDrawingSpeed.MIN..VyroxDrawingSpeed.MAX })
    }
}
