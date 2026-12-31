package de.crysxd.pocketknife.core

import kotlin.test.Test
import kotlin.test.assertEquals

/** tablet-layout AC28 */
class LayerSliderLayoutTest {
    @Test
    fun `AC28 the split view track takes the free height less the margins and the rest of the card`() {
        assertEquals(400.0, LayerSliderLayout.track(split = true, freeHeight = 600.0, otherHeight = 168.0))
    }

    @Test
    fun `AC28 the track stays between 180 and 640`() {
        assertEquals(180.0, LayerSliderLayout.track(split = true, freeHeight = 250.0, otherHeight = 168.0))
        assertEquals(180.0, LayerSliderLayout.track(split = true, freeHeight = 0.0, otherHeight = 0.0))
        assertEquals(640.0, LayerSliderLayout.track(split = true, freeHeight = 1400.0, otherHeight = 168.0))
    }

    @Test
    fun `AC28 a phone keeps 180`() {
        assertEquals(180.0, LayerSliderLayout.track(split = false, freeHeight = 800.0, otherHeight = 168.0))
    }

    @Test
    fun `AC29 the progress slider gets more width than the other cards`() {
        assertEquals(504.0, LayerSliderLayout.cardsMaxWidth(preview = false))
        assertEquals(984.0, LayerSliderLayout.cardsMaxWidth(preview = true))
    }
}
