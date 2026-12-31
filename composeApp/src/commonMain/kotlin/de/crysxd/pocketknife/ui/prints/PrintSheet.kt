package de.crysxd.pocketknife.ui.prints

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import de.crysxd.pocketknife.ui.editor.fadeUnderTitle
import de.crysxd.pocketknife.ui.filaments.SelectionAnimationMs
import androidx.compose.foundation.border
import androidx.compose.foundation.BorderStroke
import de.crysxd.pocketknife.ui.editor.SheetSectionHeader
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import de.crysxd.pocketknife.ui.editor.NAME_MAX_LINES
import de.crysxd.pocketknife.ui.editor.SheetHairline
import de.crysxd.pocketknife.ui.editor.SheetEmptyBox
import de.crysxd.pocketknife.ui.editor.SheetSkeleton
import de.crysxd.pocketknife.ui.editor.SheetTitleRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import de.crysxd.pocketknife.ui.profileimport.AddMenuButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.crysxd.pocketknife.feature.prints.PrintProfileRow
import de.crysxd.pocketknife.feature.prints.PrintTag
import de.crysxd.pocketknife.feature.prints.PrintsState
import de.crysxd.pocketknife.feature.prints.PrintsViewModel
import de.crysxd.pocketknife.ui.printers.PrinterCardsRow
import de.crysxd.pocketknife.ui.theme.Icons

/**
 * Settings tab content of the editor sheet (print-settings.md AC2): title + add button, the user's print profiles (row = name, tag,
 * subtitle, check, pencil, "..." menu), skeleton while loading, empty state. The library is reached through "+" (PrintAddScreen).
 * Stateless. Mirror: iosApp/Prints/PrintSheetView.swift
 */
@Composable
fun PrintSheetContent(
    state: PrintsState,
    viewModel: PrintsViewModel,
    onNaturalHeight: (Int) -> Unit,
    /**
     * False: the title and the add menu live in the editor's top bar (chip-navigation AC6) and the nozzle / bed cards scroll with the
     * list, as on the Printer tab.
     */
    showHeader: Boolean = true,
    /** Extra room below the last row, so it can scroll clear of the chip row that covers the list's bottom (chip-navigation AC5). */
    bottomSpace: androidx.compose.ui.unit.Dp = 0.dp,
    /** Sidebar: rows fade out below the title instead of the hairline ([de.crysxd.pocketknife.ui.editor.fadeUnderTitle]). */
    inSidebar: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val density = androidx.compose.ui.platform.LocalDensity.current
    var titleHeight by remember { mutableStateOf(0) }
    var emptyHeight by remember { mutableStateOf(0) }
    // Only the empty card is wrapped by the sheet (the detent is a third of the screen otherwise).
    androidx.compose.runtime.LaunchedEffect(titleHeight, emptyHeight) {
        if (titleHeight > 0 && emptyHeight > 0) onNaturalHeight(titleHeight + emptyHeight)
    }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.onSizeChanged { titleHeight = it.height }) {
            if (showHeader) SheetTitleRow(
                title = state.title,
                addMenu = state.addMenu,
                addA11y = state.addA11y,
                onAdd = viewModel::onAddClicked,
                onImport = viewModel::onImportClicked,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            if (showHeader) state.cards?.let { cards ->
                PrinterCardsRow(
                    cards = cards,
                    onNozzle = viewModel::onNozzleCardPicked,
                    onPlate = viewModel::onPlateCardPicked,
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 0.dp, bottom = 10.dp),
                )
            }
        }
        val listState = rememberLazyListState()
        if (!inSidebar) SheetHairline(visible = listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0)
        val fade = if (inSidebar) Modifier.fadeUnderTitle { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0 } else Modifier
        Box(Modifier.weight(1f).fillMaxWidth().then(fade)) {
            when {
                !state.loaded -> Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) { SheetSkeleton() }
                state.empty != null -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                  Column(Modifier.onSizeChanged { emptyHeight = it.height }) {
                    // Scrolls instead of compressing at the small detent.
                    SheetEmptyBox(empty = state.empty!!, onPrimary = viewModel::onAddClicked, onSecondary = viewModel::onImportHelpClicked)
                  }
                    // Empty: the sheet wraps the card, bottom gap = side gap (16 dp).
                }
                else -> LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(horizontal = 16.dp)) {
                    if (!showHeader) state.cards?.let { cards ->
                        item(key = "cards") {
                            PrinterCardsRow(
                                cards = cards,
                                onNozzle = viewModel::onNozzleCardPicked,
                                onPlate = viewModel::onPlateCardPicked,
                                contentPadding = PaddingValues(start = 0.dp, end = 0.dp, top = 0.dp, bottom = 10.dp),
                            )
                        }
                    }
                    state.sections.forEachIndexed { index, section ->
                        // Rows fade and slide when the list changes, e.g. the profiles of another nozzle (nozzle-and-plate AC4).
                        item(key = "section:${section.id}") { Box(Modifier.animateItem()) { SheetSectionHeader(title = section.title, first = index == 0) } }
                        items(section.rows, key = { it.id }) { row ->
                            Box(Modifier.animateItem()) {
                                PrintRowItem(row = row, first = row === section.rows.first(), last = row === section.rows.last(), viewModel = viewModel)
                            }
                        }
                    }
                    item { Box(Modifier.height(24.dp + bottomSpace)) }
                }
            }
        }
    }
}

@Composable
private fun PrintRowItem(row: PrintProfileRow, first: Boolean, last: Boolean, viewModel: PrintsViewModel) {
    val colors = MaterialTheme.colorScheme
    val corner = 16.dp
    val shape = RoundedCornerShape(
        topStart = if (first) corner else 0.dp,
        topEnd = if (first) corner else 0.dp,
        bottomStart = if (last) corner else 0.dp,
        bottomEnd = if (last) corner else 0.dp,
    )
    val tint by animateColorAsState(
        targetValue = colors.primary.copy(alpha = if (row.selected) 0.12f else 0f),
        animationSpec = tween(SelectionAnimationMs),
        label = "row-tint",
    )
    val fill by animateColorAsState(targetValue = if (row.selected) colors.primary else colors.primary.copy(alpha = 0f), animationSpec = tween(SelectionAnimationMs), label = "radio-fill")
    val ring by animateColorAsState(targetValue = if (row.selected) colors.primary else colors.outlineVariant, animationSpec = tween(SelectionAnimationMs), label = "radio-ring")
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
                .clickable(role = Role.Button) { viewModel.onPrintProfilePicked(row.id) }
                .padding(start = 16.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Selection on the left: a radio circle, filled with a check when selected.
            Box(Modifier.size(34.dp), contentAlignment = Alignment.Center) {
                Box(
                    Modifier
                        .size(24.dp)
                        .background(fill, CircleShape)
                        .border(BorderStroke(1.5.dp, ring), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    androidx.compose.animation.AnimatedVisibility(visible = row.selected, enter = fadeIn(tween(SelectionAnimationMs)), exit = fadeOut(tween(SelectionAnimationMs))) {
                        Icon(Icons.check, contentDescription = null, tint = colors.onPrimary, modifier = Modifier.size(14.dp))
                    }
                }
            }
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        row.name,
                        fontSize = 16.sp,
                        lineHeight = 20.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = NAME_MAX_LINES,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    row.tagLabel?.let { label ->
                        Text(
                            label,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (row.tag == PrintTag.Edited) colors.onErrorContainer else colors.onSurfaceVariant,
                            modifier = Modifier
                                .background(if (row.tag == PrintTag.Edited) colors.errorContainer else colors.surfaceContainerHigh, RoundedCornerShape(50))
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
                Text(row.subtitle, fontSize = 12.sp, lineHeight = 15.sp, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            // One trailing action group, like the printer sheet.
            Row(verticalAlignment = Alignment.CenterVertically) {
                AnimatedVisibility(
                    visible = row.canEdit,
                    enter = fadeIn(tween(SelectionAnimationMs)) + expandHorizontally(tween(SelectionAnimationMs)),
                    exit = fadeOut(tween(SelectionAnimationMs)) + shrinkHorizontally(tween(SelectionAnimationMs)),
                ) { RowIconButton(icon = Icons.pencil, description = row.editA11y, tint = colors.primary) { viewModel.onEditClicked(row.id) } }
                Box {
                    // The popup is a native widget (open / closed is its own transient state); the items are `row.menuItems`.
                    var menuOpen by remember { mutableStateOf(false) }
                    RowIconButton(icon = Icons.more, description = row.menuA11y, tint = colors.onSurfaceVariant) { menuOpen = true }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        row.menuItems.forEach { item ->
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text(item.label, color = Color.Unspecified)
                                        item.hint?.let { if (!item.enabled) Text(it, fontSize = 12.sp, color = colors.onSurfaceVariant) }
                                    }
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
        if (!last) Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.outlineVariant))
    }
}

@Composable
private fun RowIconButton(icon: ImageVector, description: String, tint: Color, onClick: () -> Unit) {
    Box(
        Modifier.size(36.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = description, tint = tint, modifier = Modifier.size(20.dp))
    }
}
