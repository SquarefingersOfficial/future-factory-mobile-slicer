package de.crysxd.pocketknife.core

import kotlin.test.Test
import kotlin.test.assertEquals

class CornerLayoutTest {
    private fun fit(areaStart: Double, areaEnd: Double, itemWidth: Double, itemBottom: Double = 32.0, itemHeight: Double = 200.0, cornerWidth: Double = 150.0) =
        CornerLayout.fit(
            areaStart = areaStart,
            areaEnd = areaEnd,
            itemWidth = itemWidth,
            itemBottom = itemBottom,
            itemHeight = itemHeight,
            cornerWidth = cornerWidth,
            cornerHeight = 52.0,
            cornerBottom = 16.0,
        )

    // tablet-layout AC23: enough room beside the centred card, nothing moves
    @Test
    fun tabletLayoutAC23CardWithRoomStaysCentred() {
        assertEquals(CornerFit(shift = 0.0, cornerBottom = 16.0), fit(areaStart = 0.0, areaEnd = 1210.0, itemWidth = 480.0))
    }

    // tablet-layout AC23: the card moves left as far as needed, no further
    @Test
    fun tabletLayoutAC23CardMovesLeftAsFarAsNeeded() {
        // Card 260 to 740, corner from 834 - 100 with a 250 wide corner: from 734.
        val result = fit(areaStart = 0.0, areaEnd = 1000.0, itemWidth = 480.0, cornerWidth = 250.0)
        assertEquals(16.0, result.cornerBottom)
        assertEquals(740.0 + 12 - 734, result.shift)
    }

    // tablet-layout AC23: without room to move, the button goes above the card
    @Test
    fun tabletLayoutAC23NoRoomPutsTheCornerAboveTheCard() {
        assertEquals(CornerFit(shift = 0.0, cornerBottom = 244.0), fit(areaStart = 364.0, areaEnd = 800.0, itemWidth = 412.0))
    }

    // tablet-layout AC23: an item that does not reach the corner's height never moves it
    @Test
    fun tabletLayoutAC23ItemAboveTheCornerIsIgnored() {
        assertEquals(CornerFit(shift = 0.0, cornerBottom = 16.0), fit(areaStart = 0.0, areaEnd = 800.0, itemWidth = 700.0, itemBottom = 90.0))
        assertEquals(CornerFit(shift = 0.0, cornerBottom = 16.0), fit(areaStart = 0.0, areaEnd = 800.0, itemWidth = 0.0, itemHeight = 0.0))
    }
}
