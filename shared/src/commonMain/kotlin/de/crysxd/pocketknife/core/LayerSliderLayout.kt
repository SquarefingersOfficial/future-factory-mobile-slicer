package de.crysxd.pocketknife.core

/** How long the preview's layer slider (tablet-layout AC28) and its progress slider (AC29) are. All values in dp / pt. */
object LayerSliderLayout {
    /** The phone's track, and the shortest one of the split view. */
    const val MIN_TRACK: Double = 180.0
    const val MAX_TRACK: Double = 640.0
    /** Kept free above and below the slider's card. */
    const val MARGIN: Double = 16.0

    /** Split view: width limit of the bottom cards with their 12 padding on each side, and of the preview's card and legend. */
    const val CARDS_MAX_WIDTH: Double = 504.0
    const val PREVIEW_MAX_WIDTH: Double = 984.0

    /**
     * The track in the split view ([split]) for a slider centred in a box of [freeHeight], whose card is [otherHeight] taller than the
     * track (step buttons and labels). Phones keep [MIN_TRACK].
     */
    fun track(split: Boolean, freeHeight: Double, otherHeight: Double): Double =
        if (split) (freeHeight - 2 * MARGIN - otherHeight).coerceIn(MIN_TRACK, MAX_TRACK) else MIN_TRACK

    /** The split view's limit for the bottom cards; the progress slider's card ([preview]) gets more of a wide window. */
    fun cardsMaxWidth(preview: Boolean): Double = if (preview) PREVIEW_MAX_WIDTH else CARDS_MAX_WIDTH
}
