package com.obito.autodraw

import kotlin.math.roundToInt

/** Shared contract for both drawing-speed controls. */
internal object VyroxDrawingSpeed {
    const val MIN = 1f
    const val MAX = 15f
    const val DEFAULT = 12f
    val PRESETS = listOf("SLOW" to 4f, "BALANCED" to 8f, "FAST" to 12f)

    fun normalize(value: Float): Float =
        if (value.isFinite()) value.roundToInt().coerceIn(MIN.toInt(), MAX.toInt()).toFloat()
        else DEFAULT
}
