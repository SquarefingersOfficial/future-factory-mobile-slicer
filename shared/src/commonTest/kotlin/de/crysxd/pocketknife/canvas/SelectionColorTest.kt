package de.crysxd.pocketknife.canvas

import kotlin.test.Test
import kotlin.test.assertEquals

/** Arrange-objects AC7: the selection colour contrasts with the filament colour. */
class SelectionColorTest {
    @Test
    fun warmFilamentsGetBlue() {
        assertEquals(SelectionColor.BLUE, SelectionColor.forFilament(0xFFE6B3B3)) // the default pink
        assertEquals(SelectionColor.BLUE, SelectionColor.forFilament(0xFFE53935)) // red
        assertEquals(SelectionColor.BLUE, SelectionColor.forFilament(0xFFFFC107)) // yellow
        assertEquals(SelectionColor.BLUE, SelectionColor.forFilament(0xFFFF6F00)) // orange
    }

    @Test
    fun blueAndGreenFilamentsGetPurple() {
        assertEquals(SelectionColor.PURPLE, SelectionColor.forFilament(0xFF43A047)) // green
        assertEquals(SelectionColor.PURPLE, SelectionColor.forFilament(0xFF1E88E5)) // blue
        assertEquals(SelectionColor.PURPLE, SelectionColor.forFilament(0xFF3D8BFF)) // the app's PETG blue
        assertEquals(SelectionColor.PURPLE, SelectionColor.forFilament(0xFF3F51B5)) // indigo
    }

    @Test
    fun purpleFilamentsGetBlue() {
        assertEquals(SelectionColor.BLUE, SelectionColor.forFilament(0xFF8E24AA)) // purple
    }

    @Test
    fun neutralFilamentsGetBlue() {
        assertEquals(SelectionColor.BLUE, SelectionColor.forFilament(0xFFFFFFFF))
        assertEquals(SelectionColor.BLUE, SelectionColor.forFilament(0xFF000000))
        assertEquals(SelectionColor.BLUE, SelectionColor.forFilament(0xFF808080))
    }
}
