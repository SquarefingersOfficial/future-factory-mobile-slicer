package de.crysxd.pocketknife.feature.editor

import de.crysxd.pocketknife.core.Preferences
import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.core.WindowLayout
import io.github.aakira.napier.Napier
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** The split view's sidebar width, render-ready: what the sidebar and everything beside it lay out with. */
data class SidebarWidthState(
    /** Width shown, dp / pt: the remembered one, limited by the window. */
    val width: Int,
    /** Left part of the window the sidebar covers, including its inset and the gap the canvas content keeps from it. */
    val footprint: Int,
    /** A drag is running: the layout follows without animation. */
    val dragging: Boolean,
    /** Accessibility label and value of the drag handle. */
    val handleLabel: String,
    val handleValue: String,
    /** Accessibility adjustment: the range and step. */
    val minWidth: Int,
    val maxWidth: Int,
    val step: Int,
)

/**
 * The sidebar's drag handle (tablet-layout AC25, AC26). Its own flow, so a drag renders nothing but the layout: the editor hears of the new
 * width through [onSettled] only when a gesture ends, and only then the width is remembered and the plate centred again.
 */
class SidebarResizeViewModel(
    private val preferences: Preferences,
    private val onSettled: (width: Int) -> Unit,
) {
    private var windowWidth = 0
    private var dragStart: Int? = null

    private val mutableState = MutableStateFlow(render(WindowLayout.sidebarWidth(remembered = preferences.sidebarWidth, windowWidthDp = 0)))
    val state: StateFlow<SidebarWidthState> = mutableState

    /** The editor's window size report: the limits change, the remembered width does not. Returns the width shown. */
    internal fun setWindowWidth(widthDp: Int): Int {
        windowWidth = widthDp
        mutableState.value = render(WindowLayout.sidebarWidth(remembered = preferences.sidebarWidth, windowWidthDp = widthDp))
        return mutableState.value.width
    }

    fun onDragStarted() {
        Napier.i(tag = TAG, message = "onDragStarted(width=${state.value.width})")
        dragStart = state.value.width
        mutableState.value = render(state.value.width)
    }

    /** [translation] = how far the handle is from where the drag started, dp / pt. */
    fun onDragged(translation: Int) {
        val start = dragStart ?: return
        mutableState.value = render(WindowLayout.sidebarWidth(remembered = start + translation, windowWidthDp = windowWidth))
    }

    fun onDragEnded() {
        val start = dragStart ?: return
        dragStart = null
        val width = state.value.width
        mutableState.value = render(width)
        Napier.i(tag = TAG, message = "onDragEnded(width=$width)")
        // Unchanged (a tap on the handle, a drag past a limit of a narrow window): the remembered width stays.
        if (width != start) settle(width)
    }

    /** Double tap / double click on the handle: the standard width. */
    fun onReset() {
        Napier.i(tag = TAG, message = "onReset")
        dragStart = null
        preferences.sidebarWidth = WindowLayout.SIDEBAR_WIDTH
        val width = WindowLayout.sidebarWidth(remembered = WindowLayout.SIDEBAR_WIDTH, windowWidthDp = windowWidth)
        mutableState.value = render(width)
        onSettled(width)
    }

    /** Accessibility adjustment: one step wider ([direction] > 0) or narrower. */
    fun onStepped(direction: Int) {
        Napier.i(tag = TAG, message = "onStepped(direction=$direction)")
        val current = state.value.width
        val width = WindowLayout.sidebarWidth(remembered = current + if (direction > 0) STEP else -STEP, windowWidthDp = windowWidth)
        if (width == current) return
        mutableState.value = render(width)
        settle(width)
    }

    private fun settle(width: Int) {
        preferences.sidebarWidth = width
        onSettled(width)
    }

    private fun render(width: Int) = SidebarWidthState(
        width = width,
        footprint = WindowLayout.sidebarFootprint(width),
        dragging = dragStart != null,
        handleLabel = Strings.SIDEBAR_WIDTH_A11Y,
        handleValue = width.toString(),
        minWidth = WindowLayout.SIDEBAR_MIN_WIDTH,
        maxWidth = WindowLayout.sidebarWidth(remembered = WindowLayout.SIDEBAR_MAX_WIDTH, windowWidthDp = windowWidth),
        step = STEP,
    )

    private companion object {
        const val TAG = "SidebarResizeViewModel"
        const val STEP = 20
    }
}
