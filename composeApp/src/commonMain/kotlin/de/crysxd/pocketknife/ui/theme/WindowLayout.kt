package de.crysxd.pocketknife.ui.theme

import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.crysxd.pocketknife.core.TabletLayout
import de.crysxd.pocketknife.core.WindowLayout

/**
 * Layout of the window's current width. The editor reports it to its view model and renders by
 * `EditorState.layout`; every other screen uses this directly. Mirror: `windowLayout` in iosApp/Core/WindowLayout.swift.
 */
@Composable
fun currentWindowLayout(): WindowLayout {
    val width = LocalWindowInfo.current.containerSize.width
    val widthDp = with(LocalDensity.current) { width.toDp() }.value.toInt()
    return WindowLayout.of(widthDp = widthDp)
}

/** The window's current size in dp (Android) for the editor's view model, which derives the layout and the canvas insets from it. */
@Composable
fun currentWindowSizeDp(): Pair<Int, Int> {
    val size = LocalWindowInfo.current.containerSize
    return with(LocalDensity.current) { size.width.toDp().value.toInt() to size.height.toDp().value.toInt() }
}

/** Tab bar and sheet width: at most [TabletLayout.barMaxWidth] unless [layout] is Compact (phones: no limit). */
fun Modifier.tabletBarWidth(layout: WindowLayout): Modifier =
    widthIn(max = if (layout != WindowLayout.Compact) TabletLayout.barMaxWidth.dp else Dp.Unspecified)

/** Bottom sheet max width: [TabletLayout.barMaxWidth] unless [layout] is Compact. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
fun sheetMaxWidthFor(layout: WindowLayout): Dp =
    if (layout != WindowLayout.Compact) TabletLayout.barMaxWidth.dp else androidx.compose.material3.BottomSheetDefaults.SheetMaxWidth
