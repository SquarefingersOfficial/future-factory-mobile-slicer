package de.crysxd.pocketknife.core

import kotlin.test.Test
import kotlin.test.assertEquals

class ChipCardLayoutTest {
    // chip-navigation AC14
    @Test
    fun `AC14 the card takes nine tenths of the window`() {
        assertEquals(900.0, ChipCardLayout.height(windowHeight = 1000.0), absoluteTolerance = 0.001)
    }
}
