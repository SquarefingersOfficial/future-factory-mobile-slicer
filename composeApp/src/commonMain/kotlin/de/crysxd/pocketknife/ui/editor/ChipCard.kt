package de.crysxd.pocketknife.ui.editor

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.crysxd.pocketknife.core.ChipCardLayout
import de.crysxd.pocketknife.feature.editor.EditorViewModel
import de.crysxd.pocketknife.feature.editor.SheetState
import de.crysxd.pocketknife.feature.editor.Tab
import de.crysxd.pocketknife.feature.filaments.FilamentsState
import de.crysxd.pocketknife.feature.printers.PrintersState
import de.crysxd.pocketknife.feature.prints.PrintsState
import de.crysxd.pocketknife.ui.filaments.FilamentSheetContent
import de.crysxd.pocketknife.ui.printers.PrinterSheetContent
import de.crysxd.pocketknife.ui.prints.PrintSheetContent
import de.crysxd.pocketknife.ui.theme.currentWindowSizeDp

/** An open setup chip's content with its title and buttons: in the sidebar's panel and in [ChipCard]. */
@Composable
internal fun ChipContent(tab: Tab, printers: PrintersState, filaments: FilamentsState, prints: PrintsState, viewModel: EditorViewModel) = when (tab) {
    Tab.Printer -> PrinterSheetContent(state = printers, viewModel = viewModel.printers, onNaturalHeight = {}, inSidebar = true)
    Tab.Filaments -> FilamentSheetContent(state = filaments, viewModel = viewModel.filaments, onNaturalHeight = {})
    Tab.Settings -> PrintSheetContent(state = prints, viewModel = viewModel.prints, onNaturalHeight = {}, inSidebar = true)
    Tab.Slice -> Unit
}

/**
 * Split view with the sidebar hidden (chip-navigation AC14): an open chip's content in a card that rises around the chip row, which the
 * editor draws above it, [rowBottom] from the screen edge; the canvas beside it stays usable. [sheet] null = closed.
 * Mirror: iosApp/Editor/ChipCard.swift
 */
@Composable
internal fun ChipCard(
    sheet: SheetState?,
    printers: PrintersState,
    filaments: FilamentsState,
    prints: PrintsState,
    viewModel: EditorViewModel,
    rowBottom: Dp,
    modifier: Modifier = Modifier,
) {
    // Kept while the card sinks back.
    var last by remember { mutableStateOf(sheet) }
    if (sheet != null) last = sheet
    val density = LocalDensity.current
    val keyboard = with(density) { WindowInsets.ime.getBottom(density).toDp() }
    val padding = ChipCardLayout.PADDING.dp
    AnimatedVisibility(
        visible = sheet != null,
        enter = slideInVertically(PanelSpring) { it } + fadeIn(tween(160)),
        exit = slideOutVertically(PanelSpring) { it } + fadeOut(tween(200)),
        modifier = modifier
            .statusBarsPadding()
            // Below the top bar; with the keyboard up (filament search) the card stands on the keyboard.
            .padding(start = 12.dp, end = 12.dp, top = 64.dp, bottom = if (keyboard > 0.dp) keyboard + 8.dp else (rowBottom - padding).coerceAtLeast(0.dp)),
    ) {
        Surface(
            shape = RoundedCornerShape(NavBarHeight / 2 + padding),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shadowElevation = 8.dp,
            modifier = Modifier.widthIn(max = ChipCardLayout.WIDTH.dp).fillMaxWidth().heightIn(max = ChipCardLayout.height(windowHeight = currentWindowSizeDp().second.toDouble()).dp).fillMaxHeight(),
        ) {
            AnimatedContent(
                targetState = last?.tab ?: return@Surface,
                // Another chip: the card stays where it is, the new content fades in over the old.
                transitionSpec = { (fadeIn(tween(220)) togetherWith ExitTransition.KeepUntilTransitionsFinished).apply { targetContentZIndex = 1f } },
                modifier = Modifier.fillMaxSize().padding(bottom = if (keyboard > 0.dp) 0.dp else NavBarHeight + padding),
                label = "chip-card",
            ) { tab ->
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLow).padding(top = 8.dp)) {
                    ChipContent(tab = tab, printers = printers, filaments = filaments, prints = prints, viewModel = viewModel)
                }
            }
        }
    }
}
