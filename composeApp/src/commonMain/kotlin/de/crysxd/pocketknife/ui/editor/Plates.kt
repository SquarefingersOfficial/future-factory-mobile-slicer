package de.crysxd.pocketknife.ui.editor

import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.foundation.layout.ColumnScope
import de.crysxd.pocketknife.ui.theme.appPalette
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.crysxd.pocketknife.feature.editor.ButtonState
import de.crysxd.pocketknife.feature.editor.EditorState
import de.crysxd.pocketknife.feature.editor.SliceAllRowState
import de.crysxd.pocketknife.feature.editor.EditorViewModel
import de.crysxd.pocketknife.feature.editor.PlateDeleteConfirmState
import de.crysxd.pocketknife.feature.editor.PlateMenuState
import de.crysxd.pocketknife.feature.editor.PlatesOverviewState
import de.crysxd.pocketknife.feature.editor.PlateRowState
import de.crysxd.pocketknife.feature.editor.PlateSwitcherState
import de.crysxd.pocketknife.feature.editor.PlateThumbState
import de.crysxd.pocketknife.feature.editor.Tone
import de.crysxd.pocketknife.ui.theme.Icons
import de.crysxd.pocketknife.ui.theme.accentGlow
import de.crysxd.pocketknife.ui.theme.PillTextButton

/** Multi-plate UI (multi-plate spec AC1 to AC8). Stateless. Mirror: iosApp/Editor/Plates.swift */

private val SuccessGreen = Color(0xFF15803D)

@Composable
private fun Tone.color(): Color = when (this) {
    Tone.Neutral -> MaterialTheme.colorScheme.onSurfaceVariant
    Tone.Success -> appPalette.success
    Tone.Accent -> MaterialTheme.colorScheme.primary
    Tone.Error -> MaterialTheme.colorScheme.error
}

/** Plate picture, or the bed tile in the first model's colour. */
@Composable
internal fun PlateThumb(thumb: PlateThumbState, size: Int, modifier: Modifier = Modifier) {
    val bitmap = rememberThumbnail(thumb.imagePath, thumb.imageVersion)
    val shape = RoundedCornerShape((size / 4).dp)
    if (thumb.empty) {
        // Empty plate: light tile with a dashed outline. Mirror: PlateThumb in Plates.swift.
        val outline = appPalette.emptyTileOutline
        Box(
            modifier = modifier
                .size(size.dp)
                .clip(shape)
                .background(appPalette.emptyTile)
                .drawBehind {
                    val inset = 1.dp.toPx()
                    drawRoundRect(
                        color = outline,
                        topLeft = Offset(inset, inset),
                        size = Size(this.size.width - 2 * inset, this.size.height - 2 * inset),
                        cornerRadius = CornerRadius((size / 4).dp.toPx() - inset),
                        style = Stroke(width = 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 2.5.dp.toPx()))),
                    )
                },
        )
        return
    }
    Box(
        modifier = modifier
            .size(size.dp)
            .clip(shape)
            .border(1.dp, appPalette.hairline(), shape),
    ) {
        if (bitmap != null) {
            Image(bitmap = bitmap, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
        } else {
            val tile = Color(thumb.color.toInt())
            Box(
                Modifier.matchParentSize().background(
                    Brush.linearGradient(
                        0f to Color(0xFF3A3D44), 0.45f to Color(0xFF3A3D44),
                        0.45f to tile, 0.75f to tile,
                        0.75f to Color(0xFF2C2E33), 1f to Color(0xFF2C2E33),
                    ),
                ),
            )
        }
    }
}

/**
 * The dropdown pill with its menu: next to Back on the phone, first in the canvas' top row in the split view.
 */
@Composable
internal fun PlateDropdown(state: EditorState, viewModel: EditorViewModel, modifier: Modifier = Modifier) {
    val switcher = state.plateSwitcher ?: return
    var anchorBottom by remember { mutableStateOf(0) }
    Box(modifier.onGloballyPositioned { anchorBottom = it.boundsInWindow().bottom.toInt() }) {
        PlateSwitcher(switcher = switcher, onClick = viewModel::onPlateMenuClicked)
        state.plateMenu?.let { menu ->
            if (menu.popover) PlatePopover(menu = menu, viewModel = viewModel, anchorBottom = anchorBottom) else PlateMenu(menu = menu, viewModel = viewModel)
        }
    }
}

/** The thumbnail of the dropdown; a locked current plate gets a small padlock badge at the bottom trailing corner. */
@Composable
private fun SwitcherThumb(switcher: PlateSwitcherState, size: Int) {
    Box {
        PlateThumb(thumb = switcher.thumbnail, size = size)
        if (switcher.locked) {
            Box(
                Modifier.align(Alignment.BottomEnd).offset(x = 4.dp, y = 4.dp).size(16.dp)
                    .background(appPalette.card, CircleShape).padding(1.5.dp).background(Color(0xFF3A3A3C), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.lock, contentDescription = null, modifier = Modifier.size(9.dp), tint = Color.White)
            }
        }
    }
}

@Composable
private fun PlateSwitcher(switcher: PlateSwitcherState, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        enabled = switcher.enabled,
        shape = CircleShape,
        color = colors.surfaceContainerLow,
        shadowElevation = 3.dp,
        modifier = Modifier.heightIn(min = 44.dp).semantics { contentDescription = switcher.accessibilityLabel },
    ) {
        Row(
            // Width changes (rename, other plate) animate.
            modifier = Modifier.animateContentSize().padding(start = 6.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SwitcherThumb(switcher = switcher, size = 32)
            Column(Modifier.weight(1f, fill = false)) {
                Text(switcher.name, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(switcher.subtitle, fontSize = 12.sp, lineHeight = 15.sp, color = colors.onSurfaceVariant, maxLines = 1)
            }
            Icon(Icons.chevronDown, contentDescription = null, modifier = Modifier.size(14.dp), tint = colors.onSurface.copy(alpha = if (switcher.enabled) 1f else 0.38f))
        }
    }
}

/** The plate sheet (was a dropdown, too much information for one). Done / swipe = onPlateMenuDismissed. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun PlateMenu(menu: PlateMenuState, viewModel: EditorViewModel) {
    val colors = MaterialTheme.colorScheme
    de.crysxd.pocketknife.ui.theme.AppBottomSheet(
        onDismissRequest = viewModel::onPlateMenuDismissed,
        containerColor = colors.surfaceContainerLow,
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp).padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth().padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(menu.title, style = MaterialTheme.typography.headlineSmall)
                    Text(menu.header, fontSize = 13.sp, lineHeight = 16.sp, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                PillTextButton(onClick = de.crysxd.pocketknife.ui.theme.LocalSheetDismiss.current) { Text(menu.doneLabel) }
            }
            PlateMenuContent(menu = menu, viewModel = viewModel)
        }
    }
}

/** Totals, plate rows, actions and footnote: the same in the sheet and in the popover. */
@Composable
private fun ColumnScope.PlateMenuContent(menu: PlateMenuState, viewModel: EditorViewModel) {
    val colors = MaterialTheme.colorScheme
    menu.summary?.let { Text(it, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = colors.onSurface, modifier = Modifier.padding(start = 4.dp)) }
    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
        // The card's rounded clip cuts the current row's tint (a plain rectangle, edge to edge).
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(appPalette.card)) {
            PlateMenuRows(menu = menu, viewModel = viewModel)
        }
        // The actions are their own rounded group under the plates.
        Column(Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(16.dp)).background(appPalette.card)) {
            PlateMenuActions(menu = menu, viewModel = viewModel)
        }
        menu.footnote?.let { Text(it, fontSize = 13.sp, color = colors.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp).padding(top = 8.dp)) }
    }
}

/** AC2a: the split view's popover at the dropdown pill: the sheet's content and actions without Done. */
@Composable
private fun PlatePopover(menu: PlateMenuState, viewModel: EditorViewModel, anchorBottom: Int) {
    val colors = MaterialTheme.colorScheme
    AnchoredPopover(onDismiss = viewModel::onPlateMenuDismissed, anchorBottom = anchorBottom, width = 360.dp) {
        Column(Modifier.padding(start = 4.dp)) {
            Text(menu.title, style = MaterialTheme.typography.titleLarge)
            Text(menu.header, fontSize = 13.sp, lineHeight = 16.sp, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        PlateMenuContent(menu = menu, viewModel = viewModel)
    }
}

@Composable
private fun PlateMenuRows(menu: PlateMenuState, viewModel: EditorViewModel) {
    val colors = MaterialTheme.colorScheme
    menu.rows.forEachIndexed { index, row ->
        if (index > 0) HorizontalDivider(color = colors.outlineVariant)
        PlateRow(row = row, viewModel = viewModel)
    }
}

@Composable
private fun PlateMenuActions(menu: PlateMenuState, viewModel: EditorViewModel) {
    val colors = MaterialTheme.colorScheme
    run {
        menu.overviewLabel?.let { label ->
            PlateActionRow(icon = Icons.list, label = label, enabled = true, onClick = viewModel::onPlatesOverviewClicked)
            HorizontalDivider(color = colors.outlineVariant)
        }
        PlateActionRow(icon = Icons.sliceAll, label = menu.arrangeLabel, enabled = menu.arrangeEnabled, onClick = viewModel::onArrangeAllPlates)
        HorizontalDivider(color = colors.outlineVariant)
        PlateActionRow(icon = Icons.trash, label = menu.deleteEmptyLabel, enabled = menu.deleteEmptyEnabled, onClick = viewModel::onDeleteEmptyPlatesClicked)
        HorizontalDivider(color = colors.outlineVariant)
        PlateActionRow(icon = Icons.plus, label = menu.addLabel, enabled = true, onClick = viewModel::onAddPlateClicked)
    }
}

/** An action under the plate list: accent icon in a tint circle + accent text (delete controls use the accent too). */
@Composable
private fun PlateActionRow(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 50.dp)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp)
            .alpha(if (enabled) 1f else 0.38f),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(28.dp).background(colors.surfaceContainerHighest, CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(14.dp), tint = colors.primary)
        }
        Text(label, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = colors.primary)
    }
}

@Composable
private fun PlateRow(row: PlateRowState, viewModel: EditorViewModel) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            // Theme tint, not a fixed peach: with the Material You palette the sheet (surfaceContainerLow) was the same peach, so the
            // current row looked like a hole in the white card. Same selection tint as the Objects sheet rows.
            .background(if (row.current) colors.primary.copy(alpha = 0.12f) else Color.Transparent)
            .padding(end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 58.dp)
                .clickable(role = Role.RadioButton) { viewModel.onPlatePicked(row.id) }
                .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Sliced: green check badge on the thumbnail, neutral text.
            Box {
                PlateThumb(thumb = row.thumbnail, size = 36)
                // Current plate: accent tile with a white check over the thumbnail, like the printer list.
                if (row.current) {
                    Box(Modifier.size(36.dp).clip(RoundedCornerShape(9.dp)).background(colors.primary), contentAlignment = Alignment.Center) {
                        Icon(Icons.check, contentDescription = null, modifier = Modifier.size(18.dp), tint = colors.onPrimary)
                    }
                }
                if (row.statusTone == Tone.Success) {
                    Box(
                        Modifier.align(Alignment.BottomEnd).offset(x = 4.dp, y = 4.dp).size(17.dp)
                            .background(appPalette.card, CircleShape).padding(1.5.dp).background(SuccessGreen, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.check, contentDescription = null, modifier = Modifier.size(10.dp), tint = Color.White)
                    }
                }
            }
            Column(Modifier.weight(1f)) {
                Text(row.name, fontSize = 16.sp, lineHeight = 20.sp, fontWeight = if (row.current) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val tone = if (row.statusTone == Tone.Success) Tone.Neutral else row.statusTone
                Text(row.status, fontSize = 13.sp, lineHeight = 16.sp, color = tone.color(), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        // AC29: open padlock = unlocked; closed + tinted background = locked.
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(if (row.locked) colors.surfaceContainerHighest else Color.Transparent)
                .clickable(role = Role.Switch) { viewModel.onPlateLockToggled(row.id) }
                .semantics { contentDescription = row.lockLabel },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (row.locked) Icons.lock else Icons.lockOpen,
                contentDescription = null,
                modifier = Modifier.size(17.dp),
                tint = if (row.locked) colors.onSurface else colors.onSurfaceVariant,
            )
        }
        RowIconButton(icon = Icons.sliders, label = row.settingsLabel, enabled = true, tint = colors.primary) { viewModel.onPlateSettingsClicked(row.id) }
        RowIconButton(icon = Icons.trash, label = row.deleteLabel, enabled = row.deleteEnabled, tint = colors.primary) { viewModel.onPlateDeleteClicked(row.id) }
    }
}

@Composable
private fun RowIconButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, enabled: Boolean, tint: Color, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = label, modifier = Modifier.size(17.dp), tint = tint.copy(alpha = if (enabled) 1f else 0.3f))
    }
}

/** Delete plate with models (AC7). */
@Composable
internal fun PlateDeleteDialog(dialog: PlateDeleteConfirmState, viewModel: EditorViewModel) {
    AlertDialog(
        onDismissRequest = viewModel::onPlateDeleteDismissed,
        title = { Text(dialog.title) },
        text = { Text(dialog.message) },
        confirmButton = { PillTextButton(onClick = viewModel::onPlateDeleteConfirmed, color = MaterialTheme.colorScheme.primary) { Text(dialog.deleteLabel) } },
        dismissButton = { PillTextButton(onClick = viewModel::onPlateDeleteDismissed) { Text(dialog.cancelLabel) } },
    )
}

/**
 * Multi-plate AC9: the Slice button with an arrow part for two or more plates. The main part slices the current plate,
 * the arrow opens the slice menu ([ButtonState.menu]) as a popup above the button. [fullWidth]: tablet sidebar.
 */
@Composable
internal fun SplitSliceButton(button: ButtonState, viewModel: EditorViewModel, fullWidth: Boolean, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val fill = colors.primary
    val shape = CircleShape
    Box(modifier.then(if (fullWidth) Modifier.fillMaxWidth() else Modifier)) {
        Row(
            modifier = Modifier
                .then(if (fullWidth) Modifier.fillMaxWidth() else Modifier)
                .height(52.dp)
                .accentGlow(color = fill, enabled = button.enabled)
                .clip(shape)
                .background(fill.copy(alpha = if (button.enabled) 1f else 0.12f)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val content = if (button.enabled) colors.onPrimary else colors.onSurface.copy(alpha = 0.38f)
            Box(
                modifier = Modifier
                    .then(if (fullWidth) Modifier.weight(1f) else Modifier)
                    .fillMaxHeight()
                    .clickable(enabled = button.enabled, role = Role.Button, onClick = viewModel::onSliceClicked)
                    .padding(start = 28.dp, end = 22.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(button.label, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = content)
            }
            Box(Modifier.width(1.dp).height(28.dp).background(content.copy(alpha = 0.4f)))
            Box(
                modifier = Modifier
                    .width(48.dp)
                    .fillMaxHeight()
                    .background(if (button.menu != null) Color.Black.copy(alpha = 0.15f) else Color.Transparent)
                    .clickable(enabled = button.enabled, role = Role.Button, onClick = viewModel::onSliceMenuClicked)
                    .semantics { contentDescription = button.moreLabel },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.chevronUp, contentDescription = null, modifier = Modifier.size(20.dp), tint = content)
            }
        }
        button.menu?.let { menu ->
            DropdownMenu(
                expanded = true,
                onDismissRequest = viewModel::onSliceMenuDismissed,
                shape = RoundedCornerShape(8.dp),
                containerColor = appPalette.card,
                modifier = Modifier.width(300.dp),
            ) {
                SliceMenuItem(icon = Icons.sliceOne, title = menu.thisLabel, subtitle = menu.thisSubtitle, onClick = viewModel::onSliceClicked)
                HorizontalDivider(color = colors.outlineVariant)
                SliceMenuItem(icon = Icons.sliceAll, title = menu.allLabel, subtitle = menu.allSubtitle, onClick = viewModel::onSliceAllClicked)
            }
        }
    }
}

@Composable
private fun SliceMenuItem(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurface)
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp)
            Text(subtitle, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Rows of the Slice all card (AC11): thumbnail 22, name, status in its tone. */
@Composable
internal fun SliceAllRows(rows: List<SliceAllRowState>) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        rows.forEach { row ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PlateThumb(thumb = row.thumbnail, size = 22)
                Text(row.name, fontSize = 14.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(row.status, fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold, color = row.tone.color(), maxLines = 1)
            }
        }
    }
}

/** AC28: the "All plates" bottom sheet: stat tiles, FILAMENT table, PLATES list. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun PlatesOverviewSheet(overview: PlatesOverviewState, viewModel: EditorViewModel) {
    val colors = MaterialTheme.colorScheme
    de.crysxd.pocketknife.ui.theme.AppBottomSheet(
        onDismissRequest = viewModel::onPlatesOverviewDismissed,
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.surfaceContainerLow,
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
                Text(overview.title, style = MaterialTheme.typography.headlineSmall)
                Text(overview.subtitle, fontSize = 13.sp, color = colors.onSurfaceVariant)
            }
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    overview.stats.forEach { stat ->
                        Column(Modifier.weight(1f).background(appPalette.card, RoundedCornerShape(16.dp)).padding(horizontal = 14.dp, vertical = 12.dp)) {
                            Text(stat.value, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            Text(stat.caption, fontSize = 12.sp, color = colors.onSurfaceVariant, maxLines = 1)
                        }
                    }
                }
                OverviewHeader(overview.filamentHeader)
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(appPalette.card)) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(overview.modelLabel, overview.supportLabel, overview.totalLabel).forEach {
                            Text(it, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = colors.onSurfaceVariant, modifier = Modifier.weight(1f))
                        }
                    }
                    overview.filamentRows.forEach { row ->
                        HorizontalDivider(color = colors.outlineVariant)
                        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(Modifier.size(14.dp).background(Color(row.color.toInt()), RoundedCornerShape(4.dp)))
                                Text(row.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OverviewCell(row.modelGrams, row.modelLength, bold = false, modifier = Modifier.weight(1f))
                                OverviewCell(row.supportGrams, row.supportLength, bold = false, modifier = Modifier.weight(1f))
                                OverviewCell(row.totalGrams, row.totalLength, bold = true, modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
                OverviewHeader(overview.platesHeader)
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(appPalette.card)) {
                    overview.plateRows.forEachIndexed { i, row ->
                        if (i > 0) HorizontalDivider(color = colors.outlineVariant)
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(role = Role.Button) { viewModel.onPlatePicked(row.id) }.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box {
                                PlateThumb(thumb = row.thumbnail, size = 34)
                                if (row.sliced) {
                                    Box(
                                        Modifier.align(Alignment.BottomEnd).offset(x = 4.dp, y = 4.dp).size(17.dp)
                                            .background(appPalette.card, CircleShape).padding(1.5.dp).background(SuccessGreen, CircleShape),
                                        contentAlignment = Alignment.Center,
                                    ) { Icon(Icons.check, contentDescription = null, modifier = Modifier.size(10.dp), tint = Color.White) }
                                }
                            }
                            Column(Modifier.weight(1f)) {
                                Text(row.name, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(row.sub, fontSize = 12.sp, color = colors.onSurfaceVariant, maxLines = 1)
                            }
                            Text(row.time, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            Icon(Icons.chevronRight, contentDescription = null, modifier = Modifier.size(14.dp), tint = colors.onSurfaceVariant)
                        }
                    }
                }
            }
            PillTextButton(onClick = viewModel::onPlatesOverviewDismissed, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                Text(overview.doneLabel, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun OverviewHeader(text: String) {
    Text(text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp, top = 4.dp))
}

@Composable
private fun OverviewCell(grams: String, length: String, bold: Boolean, modifier: Modifier) {
    Column(modifier) {
        Text(grams, fontSize = 14.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal)
        Text(length, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** AC27: "All plates · 4h 05m ›" under the result card's subtitle. */
@Composable
internal fun AllPlatesLink(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClick = onClick).heightIn(min = 28.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
        Icon(Icons.chevronRight, contentDescription = null, modifier = Modifier.size(12.dp), tint = MaterialTheme.colorScheme.primary)
    }
}
