package de.crysxd.pocketknife.feature.filaments

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FilamentCheckColourTest {
    @Test
    fun `light swatches get a dark check and dark swatches a white one`() {
        assertTrue(isLightColour("#FFFFFF"))
        assertTrue(isLightColour("#F2C94C"))
        assertFalse(isLightColour("#000000"))
        assertFalse(isLightColour("#1F4FD8"))
        assertFalse(isLightColour("#C0392B"))
        assertTrue(isLightColour("nonsense"))
    }
}
