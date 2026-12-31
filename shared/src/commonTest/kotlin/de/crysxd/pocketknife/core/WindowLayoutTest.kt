package de.crysxd.pocketknife.core

import kotlin.test.Test
import kotlin.test.assertEquals

/** tablet-layout spec. */
class WindowLayoutTest {

    @Test
    fun layoutRuleBoundaries() {
        assertEquals(WindowLayout.Compact, WindowLayout.of(widthDp = 0))
        assertEquals(WindowLayout.Compact, WindowLayout.of(widthDp = 411))
        assertEquals(WindowLayout.Compact, WindowLayout.of(widthDp = 599))
        assertEquals(WindowLayout.Medium, WindowLayout.of(widthDp = 600))
        assertEquals(WindowLayout.Medium, WindowLayout.of(widthDp = 744))
        assertEquals(WindowLayout.Medium, WindowLayout.of(widthDp = 799))
        assertEquals(WindowLayout.Expanded, WindowLayout.of(widthDp = 800))
        assertEquals(WindowLayout.Expanded, WindowLayout.of(widthDp = 1133))
    }
}
