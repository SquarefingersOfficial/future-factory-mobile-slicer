package de.crysxd.pocketknife.ui.printers

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import de.crysxd.pocketknife.ui.editor.SheetSectionHeader
import de.crysxd.pocketknife.ui.editor.SheetHairline
import de.crysxd.pocketknife.ui.editor.SheetEmptyBox
import de.crysxd.pocketknife.ui.editor.SheetSkeleton
import de.crysxd.pocketknife.ui.editor.SheetTitleRow
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import de.crysxd.pocketknife.ui.editor.fadeUnderTitle
import de.crysxd.pocketknife.ui.profileimport.AddMenuButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.crysxd.pocketknife.feature.printers.PrinterMenuAction
import de.crysxd.pocketknife.feature.printers.PrinterRowState
import de.crysxd.pocketknife.feature.printers.PrintersState
import de.crysxd.pocketknife.feature.printers.PrintersViewModel
import de.crysxd.pocketknife.ui.filaments.SelectionAnimationMs
import de.crysxd.pocketknife.ui.theme.Icons

/**
 * Printer tab content of the editor sheet (printers.md AC1 to AC6): title + add button, rows (check tile, name, Modified tag,
 * subtitle, pencil, "..." menu) or the empty state. Stateless; [onNaturalHeight] reports title + rows for the half detent.
 * Mirror: iosApp/Printers/PrinterSheetView.swift
 */
@Composable
fun PrinterSheetContent(
    state: PrintersState,
    viewModel: PrintersViewModel,
    onNaturalHeight: (Int) -> Unit,
    /** False: the title and the add menu live in the editor's top bar (chip-navigation AC6). */
    showHeader: Boolean = true,
    /** Extra room below the last row, so it can scroll clear of the chip row that covers the list's bottom (chip-navigation AC5). */
    bottomSpace: androidx.compose.ui.unit.Dp = 0.dp,
    /** Sidebar: rows fade out below the title instead of the hairline ([de.crysxd.pocketknife.ui.editor.fadeUnderTitle]). */
    inSidebar: Boolean = false,
) {
    val density = LocalDensity.current
    var titleHeight by remember { mutableStateOf(0) }
    var rowsHeight by remember { mutableStateOf(0) }
    LaunchedEffect(titleHeight, rowsHeight) {
        if (titleHeight > 0 && rowsHeight > 0) onNaturalHeight(titleHeight + rowsHeight)
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        if (showHeader) SheetTitleRow(
            title = state.title,
            addMenu = state.addMenu,
            addA11y = state.addA11y,
            onAdd = viewModel::onAddClicked,
            onImport = viewModel::onImportClicked,
            modifier = Modifier.onSizeChanged { titleHeight = it.height },
        )
        val scroll = rememberScrollState()
        if (!inSidebar) SheetHairline(visible = scroll.value > 0, bleed = 16.dp)
        val fade = if (inSidebar) Modifier.fadeUnderTitle { scroll.value > 0 } else Modifier
        Column(Modifier.weight(1f, fill = false).fillMaxWidth().then(fade).verticalScroll(scroll)) {
            Column(Modifier.fillMaxWidth().onSizeChanged { rowsHeight = it.height }) {
                val empty = state.empty
                if (!state.loaded) {
                    SheetSkeleton()
                } else if (empty != null) {
                    SheetEmptyBox(empty = empty, onPrimary = viewModel::onAddClicked, onSecondary = viewModel::onImportHelpClicked)
                } else {
                    state.sections.forEachIndexed { sectionIndex, section ->
                        SheetSectionHeader(title = section.title, first = sectionIndex == 0)
                        section.rows.forEachIndexed { index, row ->
                            PrinterRow(
                                row = row,
                                first = index == 0,
                                last = index == section.rows.lastIndex,
                                state = state,
                                viewModel = viewModel,
                            )
                        }
                    }
                }
            }
            // Room below the last row (not part of the natural height: the sheet adds its own bottom padding there).
            Box(Modifier.height((if (state.empty != null) 16.dp else 24.dp) + bottomSpace))
        }
    }
}

@Composable
private fun PrinterRow(
    row: PrinterRowState,
    first: Boolean,
    last: Boolean,
    state: PrintersState,
    viewModel: PrintersViewModel,
) {
    val colors = MaterialTheme.colorScheme
    val corner = 16.dp
    val shape = RoundedCornerShape(
        topStart = if (first) corner else 0.dp,
        topEnd = if (first) corner else 0.dp,
        bottomStart = if (last) corner else 0.dp,
        bottomEnd = if (last) corner else 0.dp,
    )
    // Selection changes crossfade: row tint, check tile, pencil, cards.
    val spec = androidx.compose.animation.core.tween<androidx.compose.ui.graphics.Color>(SelectionAnimationMs)
    val tint by androidx.compose.animation.animateColorAsState(
        targetValue = colors.primary.copy(alpha = if (row.selected) 0.12f else 0f),
        animationSpec = spec,
        label = "row-tint",
    )
    val tile by androidx.compose.animation.animateColorAsState(
        targetValue = if (row.selected) colors.primary else colors.surfaceContainer,
        animationSpec = spec,
        label = "tile",
    )
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.surfaceContainerLowest)
            .background(tint),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 60.dp)
                .clickable(role = Role.Button) { viewModel.onPrinterPicked(row.id) }
                .padding(start = 16.dp, end = 0.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                Modifier.size(36.dp).background(tile, RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (row.selected) Icons.check else Icons.printer,
                    contentDescription = null,
                    tint = if (row.selected) colors.onPrimary else colors.onSurface,
                    modifier = Modifier.size(20.dp),
                )
            }
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(row.title, fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    // AC18: a locked printer keeps its readable name, then the Pro badge and a lock.
                    row.proBadge?.let { badge -> de.crysxd.pocketknife.ui.theme.ProBadge(label = badge, size = de.crysxd.pocketknife.ui.theme.ProBadgeSize.Row) }
                    if (row.locked) {
                        Icon(
                            imageVector = remember { Icons.fromPath("M7 11V8a5 5 0 0 1 10 0v3M5 11h14v10H5z") },
                            contentDescription = row.lockedA11y,
                            tint = colors.onSurfaceVariant,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                    row.modifiedTag?.let { tag ->
                        Text(
                            tag,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.background(MaterialTheme.colorScheme.errorContainer, RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                    row.projectOnlyTag?.let { tag ->
                        Text(
                            tag,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.background(colors.surfaceContainerHigh, RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
                Text(row.subtitle, fontSize = 12.sp, lineHeight = 15.sp, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            // One trailing action group: the row's 12 dp spacing applies around it, not between pencil and menu.
            Row(verticalAlignment = Alignment.CenterVertically) {
            // AC10: the pencil on the selected row only (another printer: select it first, or its row menu).
            androidx.compose.animation.AnimatedVisibility(
                visible = row.canEdit,
                enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(SelectionAnimationMs)) + androidx.compose.animation.expandHorizontally(androidx.compose.animation.core.tween(SelectionAnimationMs)),
                exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(SelectionAnimationMs)) + androidx.compose.animation.shrinkHorizontally(androidx.compose.animation.core.tween(SelectionAnimationMs)),
            ) { RowIconButton(icon = Icons.pencil, description = row.editA11y, tint = colors.primary) { viewModel.onEditClicked(row.id) } }
            Box {
                // The popup itself is a native widget (open / closed is its own transient state); the items are `row.menuItems`.
                var menuOpen by remember { mutableStateOf(false) }
                RowIconButton(icon = Icons.more, description = row.menuA11y, tint = colors.onSurfaceVariant) { menuOpen = true }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    row.menuItems.forEach { item ->
                        DropdownMenuItem(
                            text = {
                                Text(item.label, color = androidx.compose.ui.graphics.Color.Unspecified)
                            },
                            enabled = item.enabled,
                            onClick = {
                                menuOpen = false
                                viewModel.onMenuActionPicked(id = row.id, action = item.action)
                            },
                        )
                    }
                }
            }
            }
        }
        // AC8: the selected library printer's cards sit under the row on the same tint; the row's bottom corners are the card row's.
        // Expands under the newly selected row and collapses under the old one (the last cards stay while it exits).
        var shownCards by remember { mutableStateOf(row.cards) }
        row.cards?.let { shownCards = it }
        androidx.compose.animation.AnimatedVisibility(
            visible = row.cards != null,
            enter = androidx.compose.animation.expandVertically(androidx.compose.animation.core.tween(SelectionAnimationMs), expandFrom = Alignment.Top) + androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(SelectionAnimationMs)),
            exit = androidx.compose.animation.shrinkVertically(androidx.compose.animation.core.tween(SelectionAnimationMs), shrinkTowards = Alignment.Top) + androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(SelectionAnimationMs)),
        ) {
            shownCards?.let { cards ->
                PrinterCardsRow(
                    cards = cards,
                    onNozzle = { viewModel.onRowNozzlePicked(printerId = row.id, sizeId = it) },
                    onPlate = { viewModel.onRowPlatePicked(printerId = row.id, plateId = it) },
                )
            }
        }
        if (!last) Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.outlineVariant))
    }
}

@Composable
private fun RowIconButton(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, tint: androidx.compose.ui.graphics.Color, onClick: () -> Unit) {
    Box(
        Modifier.size(36.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = description, tint = tint, modifier = Modifier.size(20.dp))
    }
}
