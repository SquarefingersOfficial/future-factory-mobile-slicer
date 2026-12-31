package de.crysxd.pocketknife.core

/** The card around the setup chips while the split view's sidebar is hidden (chip-navigation AC14). All values in dp / pt. */
object ChipCardLayout {
    /** Around the chip row, left, right and below. */
    const val PADDING: Int = 12
    const val WIDTH: Int = TabletLayout.barMaxWidth + 2 * PADDING
    private const val HEIGHT_SHARE = 0.9

    /** The card's height, the chip row included; the same for all chips, so nothing jumps on a switch. The top bar limits it further. */
    fun height(windowHeight: Double): Double = windowHeight * HEIGHT_SHARE
}
