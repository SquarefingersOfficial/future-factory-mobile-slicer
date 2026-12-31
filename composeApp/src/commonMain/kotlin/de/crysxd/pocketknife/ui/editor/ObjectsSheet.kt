package de.crysxd.pocketknife.ui.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.draw.rotate
import de.crysxd.pocketknife.feature.editor.EditorViewModel
import de.crysxd.pocketknife.feature.editor.ObjectListState
import de.crysxd.pocketknife.feature.editor.ObjectRowState
import de.crysxd.pocketknife.feature.editor.ObjectsBarState
import de.crysxd.pocketknife.feature.editor.AddButtonState
import de.crysxd.pocketknife.feature.editor.SlotPickerState
import de.crysxd.pocketknife.feature.filaments.isLightArgb
import de.crysxd.pocketknife.ui.theme.AccentButton
import de.crysxd.pocketknife.ui.theme.Icons
import de.crysxd.pocketknife.ui.theme.PillTextButton
import de.crysxd.pocketknife.ui.theme.ProBadge
import de.crysxd.pocketknife.ui.theme.ProBadgeSize

private fun slotArgb(argb: Long): Color = Color(argb.toInt())

/**
 * Objects sheet (multi-color AC11 to AC13, phones): title with "N objects · M parts", Select / Cancel and Done, the card with the object and part
 * rows, and in select mode the "Set filament" footer. Stateless. Mirror: iosApp/Editor/ObjectsSheetView.swift
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ObjectsSheet(state: ObjectListState, add: AddButtonState, viewModel: EditorViewModel) {
    de.crysxd.pocketknife.ui.theme.AppBottomSheet(
        onDismissRequest = viewModel::onObjectsDismissed,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        // More room around the content (the sheet felt cramped).
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp).padding(top = 4.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f).padding(start = 4.dp)) {
                    Text(state.title, style = MaterialTheme.typography.headlineSmall)
                    Text(state.subtitle, fontSize = 13.sp, lineHeight = 16.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                PillTextButton(onClick = viewModel::onObjectSelectModeToggled) { Text(state.selectLabel, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
                // No Done: like the other Android sheets, swipe down / back / tap outside closes it.
            }
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ObjectRows(state = state, viewModel = viewModel)
                Text(state.note, fontSize = 13.sp, lineHeight = 17.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp))
            }
            ObjectsFooter(state = state, viewModel = viewModel, modifier = Modifier.padding(bottom = 12.dp))
            // Multi-plate AC32: Add model at the bottom (select mode has its own footer).
            if (state.footer == null) AddModelButton(state = add, onClick = viewModel::onAddClicked, modifier = Modifier.padding(bottom = 12.dp))
        }
    }
}

/**
 * Footer of select mode: the wide "Set filament" button (the slot picker opens from it), then round Edit settings and Delete buttons
 * (whole objects only, AC13a / AC13b).
 */
@Composable
internal fun ObjectsFooter(state: ObjectListState, viewModel: EditorViewModel, modifier: Modifier = Modifier) {
    val footer = state.footer ?: return
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            AccentButton(onClick = viewModel::onAssignSlotClicked, enabled = footer.enabled, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Text(footer.label, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            }
            state.picker?.takeIf { it.anchor == SlotPickerState.FOOTER_ANCHOR }?.let { SlotPickerMenu(picker = it, viewModel = viewModel) }
        }
        FooterIconButton(icon = Icons.sliders, description = footer.settingsA11y, enabled = footer.settingsEnabled, tint = MaterialTheme.colorScheme.primary, onClick = viewModel::onObjectsSettingsClicked)
        FooterIconButton(icon = Icons.scissors, description = footer.cutA11y, enabled = footer.cutEnabled, tint = MaterialTheme.colorScheme.primary, onClick = viewModel::onObjectsCutClicked)
        FooterIconButton(icon = Icons.trash, description = footer.deleteA11y, enabled = footer.deleteEnabled, tint = MaterialTheme.colorScheme.primary, onClick = viewModel::onObjectsDeleteClicked)
    }
}

/** Round 52 dp icon button on the pill background (like [PillTextButton]). */
@Composable
private fun FooterIconButton(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, enabled: Boolean, tint: Color, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    androidx.compose.material3.Surface(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        color = colors.secondaryContainer,
        modifier = Modifier.size(52.dp).alpha(if (enabled) 1f else 0.4f).semantics { contentDescription = description },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
        }
    }
}

/** The grouped rows: caret, name + sub, swatch (and the checkbox in select mode). Used by the sheet and the tablet sidebar. */
@Composable
internal fun ObjectRows(state: ObjectListState, viewModel: EditorViewModel) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().alpha(if (state.enabled) 1f else 0.5f).clip(RoundedCornerShape(16.dp)).background(colors.surfaceContainerLowest)) {
        state.rows.forEachIndexed { index, row ->
            ObjectRow(row = row, state = state, viewModel = viewModel)
            if (index != state.rows.lastIndex) Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.outlineVariant))
        }
    }
}

@Composable
private fun ObjectRow(row: ObjectRowState, state: ObjectListState, viewModel: EditorViewModel) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (row.selected) colors.primary.copy(alpha = 0.12f) else Color.Transparent)
            .heightIn(min = if (row.level == 0) 58.dp else 52.dp)
            .padding(start = 6.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (state.selecting) {
            Box(
                Modifier
                    .size(44.dp)
                    .semantics { contentDescription = row.checkA11y }
                    .clickable(enabled = state.enabled && !row.clone, role = Role.Checkbox) { viewModel.onObjectRowChecked(objectId = row.objectId, partId = row.partId) },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(if (row.checked) colors.primary else Color.Transparent)
                        .then(if (row.checked) Modifier else Modifier.border(2.dp, colors.outline, CircleShape)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (row.checked) Icon(Icons.check, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(14.dp))
                }
            }
        }
        if (row.expandable) {
            Box(
                Modifier
                    .size(44.dp)
                    .semantics { contentDescription = row.caretA11y }
                    .clickable(enabled = state.enabled, role = Role.Button) { viewModel.onObjectExpandToggled(row.objectId) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.chevronRight, contentDescription = null, modifier = Modifier.size(16.dp).rotate(if (row.expanded) 90f else 0f))
            }
        } else if (!state.selecting) {
            Box(Modifier.width(if (row.level == 0) 14.dp else 44.dp))
        } else if (row.level == 1) {
            Box(Modifier.width(16.dp))
        }
        Column(
            Modifier
                .weight(1f)
                .heightIn(min = 44.dp)
                .clickable(enabled = state.enabled, role = Role.Button) { viewModel.onObjectRowTapped(objectId = row.objectId, partId = row.partId) },
            verticalArrangement = Arrangement.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    row.name,
                    fontSize = if (row.level == 0) 16.sp else 15.sp,
                    lineHeight = if (row.level == 0) 20.sp else 19.sp,
                    fontWeight = if (row.selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (row.selected) colors.primary else colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                // instances.md AC9: "×12" on a clone group row.
                row.countLabel?.let { CountPill(it) }
            }
            Text(row.sub, fontSize = 13.sp, lineHeight = 16.sp, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box {
            Box(
                Modifier
                    .size(44.dp)
                    .semantics { contentDescription = row.swatchA11y }
                    .clickable(enabled = state.enabled && !state.selecting && !row.clone, role = Role.Button) { viewModel.onObjectSwatchTapped(objectId = row.objectId, partId = row.partId) },
                contentAlignment = Alignment.Center,
            ) {
                SlotSwatch(colors = row.swatchColors, number = row.swatchNumber, size = if (row.level == 0) 32 else 30)
            }
            state.picker?.takeIf { it.anchor == row.key }?.let { SlotPickerMenu(picker = it, viewModel = viewModel) }
        }
    }
}

/** A round slot swatch: one colour, or equal pie slices for a multi-part object with several slots (AC11); [number] inside. */
@Composable
internal fun SlotSwatch(colors: List<Long>, number: String, size: Int) {
    val outline = MaterialTheme.colorScheme.outlineVariant
    Box(Modifier.size(size.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size.dp)) {
            if (colors.size <= 1) {
                drawCircle(color = slotArgb(colors.firstOrNull() ?: 0xFFCCCCCC))
            } else {
                val sweep = 360f / colors.size
                colors.forEachIndexed { i, c ->
                    drawArc(color = slotArgb(c), startAngle = -90f + i * sweep, sweepAngle = sweep, useCenter = true, topLeft = Offset.Zero, size = Size(this.size.width, this.size.height))
                }
            }
            drawCircle(color = outline, style = Stroke(width = 1.dp.toPx()))
        }
        if (number.isNotEmpty()) {
            Text(
                number,
                style = de.crysxd.pocketknife.ui.theme.centeredLabelStyle(12.sp),
                color = if (colors.size == 1 && isLightArgb(colors[0])) Color.Black.copy(alpha = 0.8f) else Color.White,
            )
        }
    }
}

/** The slot picker (AC12): a native dropdown menu from the swatch / footer: one row per filled slot, Pro badge for free users, "Manage filaments". */
@Composable
internal fun SlotPickerMenu(picker: SlotPickerState, viewModel: EditorViewModel) {
    val colors = MaterialTheme.colorScheme
    DropdownMenu(expanded = true, onDismissRequest = viewModel::onSlotPickerDismissed) {
        Text(
            picker.target,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = colors.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 240.dp).padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 4.dp),
        )
        picker.rows.forEach { row ->
            DropdownMenuItem(
                text = {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(row.name.ifEmpty { "-" }, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 150.dp))
                        row.badge?.let { ProBadge(label = it, size = ProBadgeSize.Row) }
                    }
                },
                leadingIcon = { SlotSwatch(colors = listOf(row.color), number = row.number, size = 26) },
                trailingIcon = { if (row.current) Icon(Icons.check, contentDescription = null, tint = colors.primary, modifier = Modifier.size(16.dp)) },
                onClick = { viewModel.onSlotPicked(row.slot) },
            )
        }
        HorizontalDivider()
        DropdownMenuItem(text = { Text(picker.manageLabel, fontSize = 15.sp) }, onClick = viewModel::onManageFilamentsClicked)
    }
}

/** AC10: the bar above the tab bar on phones: "Objects · N parts" (slot dots) next to Slice. */
@Composable
internal fun ObjectsBar(bar: ObjectsBarState, slice: de.crysxd.pocketknife.feature.editor.ButtonState?, viewModel: EditorViewModel) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        androidx.compose.material3.Surface(
            onClick = viewModel::onObjectsClicked,
            shape = RoundedCornerShape(26.dp),
            color = colors.surfaceContainerLowest,
            shadowElevation = 2.dp,
            modifier = Modifier.weight(1f).height(52.dp).semantics { contentDescription = bar.accessibilityLabel },
        ) {
            Row(Modifier.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy((-4).dp)) {
                    bar.dots.forEach { c ->
                        Box(Modifier.size(16.dp).clip(CircleShape).background(slotArgb(c)).border(1.5.dp, colors.surfaceContainerLowest, CircleShape))
                    }
                }
                Text(bar.label, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1)
                Text(bar.sub, fontSize = 13.sp, color = colors.onSurfaceVariant, maxLines = 1)
                Icon(Icons.chevronUpDown, contentDescription = null, modifier = Modifier.size(14.dp), tint = colors.outline)
            }
        }
        slice?.takeIf { it.split }?.let { SplitSliceButton(button = it, viewModel = viewModel, fullWidth = false) }
        slice?.takeIf { !it.split }?.let { button ->
            AccentButton(
                onClick = viewModel::onSliceClicked,
                enabled = button.enabled,
                modifier = Modifier.height(52.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 28.dp),
            ) {
                Text(button.label, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
