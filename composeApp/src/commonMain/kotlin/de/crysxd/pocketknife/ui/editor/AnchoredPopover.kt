package de.crysxd.pocketknife.ui.editor

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import de.crysxd.pocketknife.ui.theme.currentWindowSizeDp

/**
 * A popover with an arrow at its anchor (the composable it is placed in), below it: the split view's plate menu (multi-plate AC2a)
 * and project menu (tablet-layout AC27). A tap outside or back closes it; as tall as [content], which scrolls itself when the window
 * is too low. [anchorBottom]: the anchor's lower edge in the window, px. Mirror: iosApp/Editor/FittingPopover.swift
 */
@Composable
internal fun AnchoredPopover(
    onDismiss: () -> Unit,
    anchorBottom: Int,
    width: Dp,
    corner: Dp = 24.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val windowHeight = currentWindowSizeDp().second
    // Room below the anchor, less the arrow, the shadow and a margin.
    val maxHeight = (windowHeight - with(density) { anchorBottom.toDp().value } - 40).coerceAtLeast(160f).dp
    var arrowCenter by remember { mutableStateOf(0) }
    val position = remember(density) {
        object : PopupPositionProvider {
            override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
                val anchorCenter = (anchorBounds.left + anchorBounds.right) / 2
                // The padding around the card is its margin to the window's edges.
                val x = (anchorCenter - popupContentSize.width / 2).coerceIn(0, maxOf(0, windowSize.width - popupContentSize.width))
                arrowCenter = anchorCenter - x
                return IntOffset(x, anchorBounds.bottom)
            }
        }
    }
    Popup(popupPositionProvider = position, onDismissRequest = onDismiss, properties = PopupProperties(focusable = true)) {
        // The padding keeps the shadow inside the popup's window.
        Box(Modifier.width(width + 24.dp).padding(start = 12.dp, end = 12.dp, bottom = 12.dp)) {
            // One outline for card and arrow, so shadow and hairline run around both.
            val shape = GenericShape { size, _ ->
                popoverOutline(size = size, arrowCenter = arrowCenter - with(density) { 12.dp.toPx() }, corner = corner, density = density)
            }
            Surface(
                shape = shape,
                color = colors.surfaceContainerLow,
                shadowElevation = 8.dp,
                border = BorderStroke(1.dp, colors.outlineVariant),
                modifier = Modifier.heightIn(max = maxHeight),
            ) {
                Column(
                    Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp + ArrowHeight, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    content = content,
                )
            }
        }
    }
}

private val ArrowHeight = 9.dp

/** A rounded card with an arrow on its top edge at [arrowCenter] (px), kept clear of the corners. */
private fun Path.popoverOutline(size: Size, arrowCenter: Float, corner: Dp, density: Density) = with(density) {
    val top = ArrowHeight.toPx()
    val radius = corner.toPx()
    val half = 10.dp.toPx()
    val center = arrowCenter.coerceIn(radius + half, maxOf(radius + half, size.width - radius - half))
    moveTo(radius, top)
    lineTo(center - half, top)
    lineTo(center, 0f)
    lineTo(center + half, top)
    lineTo(size.width - radius, top)
    arcTo(Rect(size.width - 2 * radius, top, size.width, top + 2 * radius), -90f, 90f, false)
    lineTo(size.width, size.height - radius)
    arcTo(Rect(size.width - 2 * radius, size.height - 2 * radius, size.width, size.height), 0f, 90f, false)
    lineTo(radius, size.height)
    arcTo(Rect(0f, size.height - 2 * radius, 2 * radius, size.height), 90f, 90f, false)
    lineTo(0f, top + radius)
    arcTo(Rect(0f, top, 2 * radius, top + 2 * radius), 180f, 90f, false)
    close()
}
