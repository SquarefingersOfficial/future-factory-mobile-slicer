package de.crysxd.pocketknife.core

/** How an item centred in the canvas keeps clear of the Slice button in the lower right corner. */
data class CornerFit(
    /** How far the item moves left from the centre. */
    val shift: Double,
    /** Distance of the corner's lower edge from the window's bottom edge: raised above the item when it cannot move far enough. */
    val cornerBottom: Double,
)

/** The split view's Slice button in the canvas' lower right corner (tablet-layout AC22, AC23). All values in dp / pt. */
object CornerLayout {
    /** Distance of the corner from the window's right and bottom edge. */
    const val MARGIN: Double = 16.0
    private const val GAP = 12.0

    /**
     * An item of [itemWidth] x [itemHeight] with its lower edge [itemBottom] above the window's bottom edge, centred between [areaStart] and
     * [areaEnd] (the canvas right of the sidebar), next to a corner of [cornerWidth] x [cornerHeight] that sits at [cornerBottom] so far.
     * The item moves left as far as needed; without room for that, the corner goes above the item.
     */
    fun fit(
        areaStart: Double,
        areaEnd: Double,
        itemWidth: Double,
        itemBottom: Double,
        itemHeight: Double,
        cornerWidth: Double,
        cornerHeight: Double,
        cornerBottom: Double,
    ): CornerFit {
        val unchanged = CornerFit(shift = 0.0, cornerBottom = cornerBottom)
        if (itemWidth <= 0 || itemHeight <= 0 || cornerWidth <= 0 || cornerHeight <= 0) return unchanged
        if (itemBottom >= cornerBottom + cornerHeight || itemBottom + itemHeight <= cornerBottom) return unchanged
        val itemStart = (areaStart + areaEnd - itemWidth) / 2
        val overlap = itemStart + itemWidth + GAP - (areaEnd - MARGIN - cornerWidth)
        if (overlap <= 0) return unchanged
        return if (itemStart - overlap >= areaStart + GAP) {
            CornerFit(shift = overlap, cornerBottom = cornerBottom)
        } else {
            CornerFit(shift = 0.0, cornerBottom = itemBottom + itemHeight + GAP)
        }
    }
}
