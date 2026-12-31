package de.crysxd.pocketknife.core

import kotlin.test.Test
import kotlin.test.assertEquals

class KeepUnitsTest {
    private val nbsp = " "
    private val wj = "⁠"

    @Test
    fun `number and unit never break and mm per s is unbreakable`() {
        assertEquals("350${nbsp}mm$wj/${wj}s travel", Strings.keepUnits("350 mm/s travel"))
        assertEquals("0,4${nbsp}mm lines", Strings.keepUnits("0,4 mm lines"))
        assertEquals("Fan 20${nbsp}% to 100${nbsp}%", Strings.keepUnits("Fan 20 % to 100 %"))
        assertEquals("3000${nbsp}mm$wj/${wj}s²", Strings.keepUnits("3000 mm/s²"))
        assertEquals("210${nbsp}°C", Strings.keepUnits("210 °C"))
    }

    @Test
    fun `words that only start with a unit letter stay untouched`() {
        assertEquals("2 groups, 3 mmx", Strings.keepUnits("2 groups, 3 mmx"))
    }
}
