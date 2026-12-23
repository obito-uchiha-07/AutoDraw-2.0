package com.obito.autodraw

/** Fixed-size palette contract. The user's exact 100 colors will be loaded in a later milestone. */
object ColorPalette {
    const val SLOT_COUNT = 100
    const val BLACK_FIRST_INDEX = 0

    fun slotLabel(index: Int): String {
        require(index in 0 until SLOT_COUNT)
        return if (index == BLACK_FIRST_INDEX) "BLACK" else "PALETTE SLOT ${index + 1}"
    }
}
