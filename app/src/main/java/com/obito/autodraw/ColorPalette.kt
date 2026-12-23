package com.obito.autodraw

/**
 * Reserves the requested 120 fixed palette slots.
 * Exact swatches are not invented; load them from the original palette image.
 */
object ColorPalette {
    const val SLOT_COUNT = 120
    const val BLACK_FIRST_INDEX = 0
    fun slotLabel(index: Int): String {
        require(index in 0 until SLOT_COUNT)
        return if (index == BLACK_FIRST_INDEX) "BLACK" else "PALETTE SLOT ${index + 1}"
    }
}
