package de.crysxd.pocketknife.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import de.crysxd.pocketknife.core.WindowLayout
import de.crysxd.pocketknife.feature.editor.SidebarResizeViewModel
import de.crysxd.pocketknife.feature.editor.SidebarWidthState
import kotlin.math.roundToInt

/** The hit area; it starts at the sidebar's edge and covers none of its content. */
internal val SidebarResizeHandleWidth = 24.dp

/**
 * The drag handle beside the sidebar's right edge (tablet-layout AC25, AC26): a short bar in a 24 dp wide target outside the
 * sidebar, resize pointer with a mouse, double tap = standard width. Reports the drag; Kotlin holds the width. Mirror: iosApp/Editor/SidebarResizeHandle.swift
 */
@Composable
internal fun SidebarResizeHandle(state: SidebarWidthState, viewModel: SidebarResizeViewModel, modifier: Modifier = Modifier) {
    // The handle moves with the width: the drag is measured in root coordinates.
    var coordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    Box(
        contentAlignment = Alignment.CenterStart,
        modifier = modifier
            .size(width = SidebarResizeHandleWidth, height = 88.dp)
            .onGloballyPositioned { coordinates = it }
            .pointerHoverIcon(ResizeWidthPointerIcon)
            .pointerInput(viewModel) { detectTapGestures(onDoubleTap = { viewModel.onReset() }) }
            .pointerInput(viewModel) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val startX = coordinates?.localToRoot(down.position)?.x ?: return@awaitEachGesture
                    val slop = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() } ?: return@awaitEachGesture
                    fun report(x: Float) = viewModel.onDragged(translation = ((x - startX) / density).roundToInt())
                    viewModel.onDragStarted()
                    coordinates?.let { report(it.localToRoot(slop.position).x) }
                    horizontalDrag(slop.id) { change ->
                        change.consume()
                        coordinates?.let { report(it.localToRoot(change.position).x) }
                    }
                    viewModel.onDragEnded()
                }
            }
            .semantics {
                contentDescription = state.handleLabel
                stateDescription = state.handleValue
                progressBarRangeInfo = ProgressBarRangeInfo(
                    current = state.width.toFloat(),
                    range = state.minWidth.toFloat()..state.maxWidth.toFloat(),
                )
                setProgress { target ->
                    viewModel.onStepped(direction = if (target > state.width) 1 else -1)
                    true
                }
            },
    ) {
        Box(
            Modifier
                // In the middle of the gap between the sidebar and the canvas.
                .padding(start = (WindowLayout.SIDEBAR_GAP.dp - 5.dp) / 2)
                .size(width = 5.dp, height = 36.dp)
                .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (state.dragging) 0.9f else 0.5f), CircleShape),
        )
    }
}
