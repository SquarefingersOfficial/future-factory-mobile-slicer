package de.crysxd.pocketknife.ui.filaments

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.remember
import de.crysxd.pocketknife.feature.filaments.FilamentsViewModel
import de.crysxd.pocketknife.feature.filaments.FlushEditState
import de.crysxd.pocketknife.feature.filaments.FlushSection
import de.crysxd.pocketknife.feature.filaments.FlushSheetState
import de.crysxd.pocketknife.feature.filaments.MultiColorSettingsState
import de.crysxd.pocketknife.feature.filaments.TowerSection
import de.crysxd.pocketknife.feature.filaments.isLightArgb
import de.crysxd.pocketknife.ui.editor.SheetSectionHeader
import de.crysxd.pocketknife.ui.editor.Stepper
import de.crysxd.pocketknife.ui.editor.TowerWallRow
import de.crysxd.pocketknife.ui.editor.towerEnter
import de.crysxd.pocketknife.ui.editor.towerExit
import de.crysxd.pocketknife.ui.theme.Icons
import de.crysxd.pocketknife.ui.theme.PillTextButton

private val CELL_WIDTH = 56.dp
private val CELL_HEIGHT = 44.dp
private val HEADER_WIDTH = 64.dp
private val MATRIX_MAX_HEIGHT = 420.dp

/**
 * Content of the "Multi color settings" tab (multi-color spec AC46 to AC52): the prime tower controls (same as the canvas panel) and the
 * flushing volumes (Orca's dialog). Stateless; shown in the tinted panel instead of the filament list. Mirror: iosApp/Filaments/MultiColorSettingsView.swift
 */
@Composable
internal fun MultiColorSettingsPanel(settings: MultiColorSettingsState, viewModel: FilamentsViewModel, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 8.dp)) {
        var first = true
        settings.tower?.let { TowerCard(it, viewModel, first); first = false }
        settings.flush?.let { FlushCard(it, viewModel, first); first = false }
        Box(Modifier.height(24.dp))
    }
    settings.flush?.sheet?.let { FlushSheet(it, viewModel) }
}

@Composable
private fun TowerCard(section: TowerSection, viewModel: FilamentsViewModel, first: Boolean) {
    val colors = MaterialTheme.colorScheme
    val state = section.panel
    SheetSectionHeader(title = section.sectionTitle, first = first)
    Surface(shape = RoundedCornerShape(16.dp), color = colors.surfaceContainerLowest, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.animateContentSize(tween(250))) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(state.title, fontSize = 15.sp)
                    Text(state.subtitle, fontSize = 12.sp, color = animateColorAsState(if (state.error) colors.error else colors.onSurfaceVariant, tween(250)).value, maxLines = 1)
                }
                Switch(
                    checked = state.on,
                    onCheckedChange = { viewModel.onSettingsTowerSwitchToggled() },
                    modifier = Modifier.semantics { contentDescription = state.title },
                )
            }
            HorizontalDivider(color = colors.outlineVariant)
            TowerWallRow(state = state, onSelected = viewModel::onSettingsTowerWallTypeSelected)
            HorizontalDivider(color = colors.outlineVariant)
            AnimatedVisibility(visible = state.widthShown, enter = towerEnter, exit = towerExit) {
                Column {
                    Stepper(
                        title = state.widthTitle,
                        value = state.widthValue,
                        minusLabel = state.narrowerA11y,
                        plusLabel = state.widerA11y,
                        canMinus = state.canNarrower,
                        canPlus = state.canWider,
                        onMinus = { viewModel.onSettingsTowerWidthStepped(-1) },
                        onPlus = { viewModel.onSettingsTowerWidthStepped(1) },
                    )
                    HorizontalDivider(color = colors.outlineVariant)
                }
            }
            Stepper(
                title = state.brimTitle,
                value = state.brimValue,
                minusLabel = state.smallerA11y,
                plusLabel = state.biggerA11y,
                canMinus = state.canSmaller,
                canPlus = state.canBigger,
                onMinus = { viewModel.onSettingsTowerBrimStepped(-1) },
                onPlus = { viewModel.onSettingsTowerBrimStepped(1) },
            )
            HorizontalDivider(color = colors.outlineVariant)
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), horizontalArrangement = Arrangement.End) {
                PillTextButton(onClick = viewModel::onSettingsTowerAllSettingsClicked, modifier = Modifier.heightIn(min = 44.dp)) {
                    Text(state.allSettingsLabel, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Icon(Icons.chevronRight, contentDescription = null, modifier = Modifier.padding(start = 4.dp).size(14.dp))
                }
            }
        }
    }
}

@Composable
private fun FlushCard(section: FlushSection, viewModel: FilamentsViewModel, first: Boolean) {
    val colors = MaterialTheme.colorScheme
    SheetSectionHeader(title = section.sectionTitle, first = first)
    Surface(shape = RoundedCornerShape(16.dp), color = colors.surfaceContainerLowest, modifier = Modifier.fillMaxWidth()) {
        Column {
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(section.autoLabel, fontSize = 15.sp)
                    Text(section.autoHint, fontSize = 12.sp, color = colors.onSurfaceVariant)
                }
                Switch(
                    checked = section.isAuto,
                    onCheckedChange = { viewModel.onFlushAutoChanged(it) },
                    modifier = Modifier.semantics { contentDescription = section.autoLabel },
                )
            }
            HorizontalDivider(color = colors.outlineVariant)
            Stepper(
                title = section.multiplierTitle,
                value = section.multiplierValue,
                minusLabel = section.lowerA11y,
                plusLabel = section.higherA11y,
                canMinus = section.canLower,
                canPlus = section.canHigher,
                onMinus = { viewModel.onFlushMultiplierStepped(-1) },
                onPlus = { viewModel.onFlushMultiplierStepped(1) },
            )
            section.tableRow?.let { row ->
                HorizontalDivider(color = colors.outlineVariant)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .clickable(role = Role.Button) { viewModel.onFlushTableClicked() }
                        .semantics { contentDescription = row.a11y }
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(row.title, fontSize = 15.sp, modifier = Modifier.weight(1f))
                    Text(row.value, fontSize = 15.sp, color = colors.onSurfaceVariant)
                    Icon(Icons.chevronRight, contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp).size(14.dp))
                }
            }
        }
    }
}

/** The "Flushing volumes" sheet: title with Reset to auto / Done, nozzle selector, note, matrix. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun FlushSheet(sheet: FlushSheetState, viewModel: FilamentsViewModel) {
    val colors = MaterialTheme.colorScheme
    de.crysxd.pocketknife.ui.theme.AppBottomSheet(
        onDismissRequest = viewModel::onFlushTableDismissed,
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.surfaceContainerLow,
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp)) {
            Row(Modifier.fillMaxWidth().padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(sheet.title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                PillTextButton(onClick = viewModel::onFlushResetClicked) { Text(sheet.resetLabel, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
                Box(Modifier.width(8.dp))
                PillTextButton(onClick = de.crysxd.pocketknife.ui.theme.LocalSheetDismiss.current) { Text(sheet.doneLabel, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
            }
            if (sheet.nozzles.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    sheet.nozzles.forEach { nozzle ->
                        Text(
                            nozzle.label,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (nozzle.selected) colors.onPrimary else colors.onSurface,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(if (nozzle.selected) colors.primary else colors.surfaceContainerHigh)
                                .clickable(role = Role.RadioButton) { viewModel.onFlushNozzlePicked(nozzle.index) }
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                        )
                    }
                }
            }
            Text(
                sheet.unitNote,
                fontSize = 12.sp,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = if (sheet.nozzles.isEmpty()) 8.dp else 0.dp, bottom = 8.dp),
            )
            Surface(shape = RoundedCornerShape(16.dp), color = colors.surfaceContainerLowest, modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
                if (sheet.loading) {
                    Text(sheet.loadingText, fontSize = 14.sp, color = colors.onSurfaceVariant, modifier = Modifier.padding(14.dp))
                } else {
                    Matrix(sheet, viewModel)
                }
            }
        }
    }
    sheet.edit?.let { FlushEditDialog(it, viewModel) }
}

/** From \ To matrix: row and column headers stay while the values scroll both ways (the headers follow the scroll states). */
@Composable
private fun Matrix(section: FlushSheetState, viewModel: FilamentsViewModel) {
    val colors = MaterialTheme.colorScheme
    val horizontal = rememberScrollState()
    val vertical = rememberScrollState()
    val bodyHeight = CELL_HEIGHT * section.rows.size
    Column(Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, bottom = 12.dp)) {
        Row {
            Box(Modifier.width(HEADER_WIDTH).height(CELL_HEIGHT), contentAlignment = Alignment.Center) {
                Text(section.corner, fontSize = 11.sp, color = colors.onSurfaceVariant, textAlign = TextAlign.Center, maxLines = 1)
            }
            Row(Modifier.weight(1f).horizontalScroll(horizontal, enabled = false)) {
                section.slots.forEach { SlotHeader(it.number, it.color, it.a11y, Modifier.width(CELL_WIDTH).height(CELL_HEIGHT)) }
            }
        }
        HorizontalDivider(color = colors.outlineVariant)
        Row(Modifier.heightIn(max = MATRIX_MAX_HEIGHT)) {
            Column(Modifier.width(HEADER_WIDTH).height(minOf(bodyHeight, MATRIX_MAX_HEIGHT)).verticalScroll(vertical, enabled = false)) {
                section.slots.forEach { SlotHeader(it.number, it.color, it.a11y, Modifier.width(HEADER_WIDTH).height(CELL_HEIGHT)) }
            }
            Column(Modifier.weight(1f).verticalScroll(vertical).horizontalScroll(horizontal)) {
                section.rows.forEachIndexed { from, row ->
                    Row {
                        row.cells.forEachIndexed { to, cell ->
                            Box(
                                Modifier
                                    .width(CELL_WIDTH)
                                    .height(CELL_HEIGHT)
                                    .then(
                                        if (cell.diagonal) {
                                            Modifier.background(colors.surfaceContainerHigh.copy(alpha = 0.5f))
                                        } else {
                                            Modifier
                                                .semantics { contentDescription = cell.a11y }
                                                .clickable(role = Role.Button) { viewModel.onFlushCellTapped(from = from, to = to) }
                                        },
                                    )
                                    .border(BorderStroke(0.5.dp, colors.outlineVariant)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    cell.text,
                                    fontSize = 15.sp,
                                    fontWeight = if (cell.edited) FontWeight.Bold else FontWeight.Normal,
                                    color = if (cell.edited) colors.primary else if (cell.diagonal) colors.onSurfaceVariant else colors.onSurface,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SlotHeader(number: String, color: Long, a11y: String, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Box(modifier.semantics { contentDescription = a11y }, contentAlignment = Alignment.Center) {
        Box(Modifier.size(28.dp).clip(CircleShape).background(slotColor(color)).border(1.dp, colors.outlineVariant, CircleShape), contentAlignment = Alignment.Center) {
            Text(number, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (isLightArgb(color)) Color.Black.copy(alpha = 0.8f) else Color.White)
        }
    }
}

/** The number field of one value; Save needs a value in range. */
@Composable
private fun FlushEditDialog(edit: FlushEditState, viewModel: FilamentsViewModel) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    AlertDialog(
        onDismissRequest = viewModel::onFlushEditCancelled,
        title = { Text(edit.title) },
        text = {
            OutlinedTextField(
                value = edit.text,
                onValueChange = viewModel::onFlushEditChanged,
                singleLine = true,
                isError = !edit.valid,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                supportingText = { Text(edit.range) },
                modifier = Modifier.focusRequester(focus),
            )
        },
        confirmButton = { PillTextButton(onClick = viewModel::onFlushEditSaved, enabled = edit.valid) { Text(edit.saveLabel) } },
        dismissButton = { PillTextButton(onClick = viewModel::onFlushEditCancelled) { Text(edit.cancelLabel) } },
    )
}
