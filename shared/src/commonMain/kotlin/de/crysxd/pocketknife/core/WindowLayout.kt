package de.crysxd.pocketknife.core

/**
 * The layout class of the window's current width, never the device type.
 * Both UIs map the window width in dp / pt with [of] and report it to the view model.
 */
enum class WindowLayout {
    /** < 600: phone layout, tab bar and sheets full width. */
    Compact,

    /** 600 to < 800: phone layout, tab bar and sheets at most [TabletLayout.barMaxWidth] wide. */
    Medium,

    /** >= 800: split view. */
    Expanded;

    companion object {
        const val MEDIUM_MIN_WIDTH: Int = 600
        const val EXPANDED_MIN_WIDTH: Int = 800

        /** Expanded editor sidebar (tablet-layout AC6), dp / pt: standard panel width, inset from the window edges, gap to the canvas content. */
        const val SIDEBAR_WIDTH: Int = 336

        /** tablet-layout AC25: the drag handle's limits, and what the canvas keeps beside the sidebar. */
        const val SIDEBAR_MIN_WIDTH: Int = 300
        const val SIDEBAR_MAX_WIDTH: Int = 520
        const val MIN_CANVAS_WIDTH: Int = 420
        const val SIDEBAR_INSET: Int = 28
        const val SIDEBAR_GAP: Int = 16

        /** Left part of the window a sidebar of [width] covers, including the gap the canvas content keeps from it. */
        fun sidebarFootprint(width: Int): Int = SIDEBAR_INSET + width + SIDEBAR_GAP

        /**
         * tablet-layout AC25, AC26: the width a sidebar of the [remembered] width shows in a window [windowWidthDp] wide (0 = not known yet):
         * within the limits, and the canvas keeps at least [MIN_CANVAS_WIDTH].
         */
        fun sidebarWidth(remembered: Int, windowWidthDp: Int): Int {
            val room = if (windowWidthDp > 0) windowWidthDp - SIDEBAR_INSET - SIDEBAR_GAP - MIN_CANVAS_WIDTH else SIDEBAR_MAX_WIDTH
            return remembered.coerceIn(SIDEBAR_MIN_WIDTH, room.coerceIn(SIDEBAR_MIN_WIDTH, SIDEBAR_MAX_WIDTH))
        }

        /** Swift: `WindowLayout.companion.of(widthDp:)` with the window's width in points. */
        fun of(widthDp: Int): WindowLayout = when {
            widthDp >= EXPANDED_MIN_WIDTH -> Expanded
            widthDp >= MEDIUM_MIN_WIDTH -> Medium
            else -> Compact
        }
    }
}
