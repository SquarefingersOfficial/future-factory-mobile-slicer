package de.crysxd.pocketknife.ui.editor

import de.crysxd.pocketknife.ui.theme.appPalette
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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.crysxd.pocketknife.feature.editor.EditorViewModel
import de.crysxd.pocketknife.feature.project.MatchChoiceRow
import de.crysxd.pocketknife.feature.project.MatchFilamentsState
import de.crysxd.pocketknife.feature.project.MatchPickerState
import de.crysxd.pocketknife.feature.project.MatchRowState
import de.crysxd.pocketknife.ui.catalog.SearchField
import de.crysxd.pocketknife.ui.theme.AccentButton
import de.crysxd.pocketknife.ui.theme.Icons
import de.crysxd.pocketknife.ui.theme.PillTextButton
import de.crysxd.pocketknife.ui.theme.ProBadge
import de.crysxd.pocketknife.ui.theme.ProBadgeSize


/**
 * "Match filaments" (multi-color AC38 to AC41): the file, notes, one row per file filament with the slot it goes to (tap = filament picker),
 * Import / Cancel. Stateless. Mirror: iosApp/Editor/MatchFilamentsViews.swift
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MatchFilamentsSheet(state: MatchFilamentsState, viewModel: EditorViewModel) {
    val colors = MaterialTheme.colorScheme
    de.crysxd.pocketknife.ui.theme.AppBottomSheet(
        onDismissRequest = viewModel::onMatchCancelled,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.surfaceContainerLow,
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(state.title, style = MaterialTheme.typography.headlineSmall)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(colors.surfaceContainerHighest), contentAlignment = Alignment.Center) {
                    Icon(Icons.file, contentDescription = null, modifier = Modifier.size(20.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(state.fileName, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(state.sub, fontSize = 13.sp, color = colors.onSurfaceVariant)
                }
            }
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                state.notes.forEach { note ->
                    Text(
                        note.text,
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        color = if (note.warning) appPalette.noteInk else colors.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().background(if (note.warning) appPalette.noteContainer else colors.surfaceContainerLowest, RoundedCornerShape(16.dp)).padding(14.dp),
                    )
                }
                Text(state.sectionTitle, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = colors.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp))
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(colors.surfaceContainerLowest)) {
                    state.rows.forEachIndexed { index, row ->
                        MatchRow(row = row, viewModel = viewModel)
                        if (index != state.rows.lastIndex) HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.6f))
                    }
                }
            }
            AccentButton(onClick = viewModel::onMatchImportClicked, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Text(state.importLabel, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            PillTextButton(onClick = viewModel::onMatchCancelled, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                Text(state.cancelLabel, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
    state.picker?.let { MatchPickerSheet(picker = it, viewModel = viewModel) }
}

/** The filament picker of a row (AC39): search, "Your filaments", "Library", "Same as slot N". Mirror: iosApp MatchPickerView. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MatchPickerSheet(picker: MatchPickerState, viewModel: EditorViewModel) {
    val colors = MaterialTheme.colorScheme
    de.crysxd.pocketknife.ui.theme.AppBottomSheet(
        onDismissRequest = viewModel::onMatchPickerDismissed,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.surfaceContainerLow,
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.92f)) {
            Text(picker.title, style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            SearchField(
                query = picker.query,
                placeholder = picker.searchPlaceholder,
                resetKey = 0,
                onChange = viewModel::onMatchSearchChanged,
                outerPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                fieldColor = colors.surfaceContainerLowest,
            )
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(bottom = 16.dp)) {
                picker.noResults?.let { text -> item { Text(text, color = colors.onSurfaceVariant, modifier = Modifier.fillMaxWidth().padding(24.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center) } }
                if (picker.yours.isNotEmpty()) {
                    item { PickerHeader(picker.yoursTitle) }
                    items(picker.yours, key = { "y:" + it.ref }) { PickerFilamentRow(row = it, viewModel = viewModel) }
                }
                if (picker.same.isNotEmpty()) {
                    item { PickerHeader(picker.sameTitle) }
                    items(picker.same, key = { "s:" + it.slot }) { slot ->
                        PickerLine(current = slot.current, onClick = { viewModel.onMatchSlotPicked(slot.slot) }) {
                            SlotSwatch(colors = listOf(slot.color), number = slot.number, size = 28)
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(slot.title, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    slot.badge?.let { ProBadge(label = it, size = ProBadgeSize.Row) }
                                }
                                Text(slot.name, fontSize = 13.sp, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
                if (picker.library.isNotEmpty()) {
                    item { PickerHeader(picker.libraryTitle) }
                    items(picker.library, key = { "l:" + it.ref }) { PickerFilamentRow(row = it, viewModel = viewModel) }
                }
            }
        }
    }
}

@Composable
private fun PickerHeader(text: String) {
    Text(text.uppercase(), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 6.dp))
}

@Composable
private fun PickerFilamentRow(row: MatchChoiceRow, viewModel: EditorViewModel) {
    val colors = MaterialTheme.colorScheme
    PickerLine(current = row.current, onClick = { viewModel.onMatchFilamentPicked(row.ref) }) {
        Box(Modifier.size(28.dp).clip(CircleShape).background(Color(row.color.toInt())).border(1.dp, colors.outlineVariant, CircleShape))
        Column(Modifier.weight(1f)) {
            Text(row.name, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (row.subtitle.isNotEmpty()) Text(row.subtitle, fontSize = 13.sp, color = colors.onSurfaceVariant, maxLines = 1)
        }
        row.tag?.let { MatchTag(it) }
    }
}

@Composable
private fun MatchTag(tag: String) {
    val colors = MaterialTheme.colorScheme
    Text(
        tag,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        color = colors.primary,
        maxLines = 1,
        modifier = Modifier.background(colors.primaryContainer, RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

@Composable
private fun PickerLine(current: Boolean, onClick: () -> Unit, content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 56.dp).padding(horizontal = 20.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        content()
        if (current) Icon(Icons.check, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun MatchRow(row: MatchRowState, viewModel: EditorViewModel) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(28.dp).clip(CircleShape).background(Color(row.fileColor.toInt())).border(1.dp, colors.outlineVariant, CircleShape))
            Column(Modifier.weight(1f)) {
                Text(row.name, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (row.sub.isNotEmpty()) Text(row.sub, fontSize = 13.sp, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Box {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(colors.surfaceContainerHighest)
                    .clickable(role = Role.Button) { viewModel.onMatchSlotTapped(row.index) }
                    .semantics { contentDescription = row.a11y }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SlotSwatch(colors = listOf(row.slotColor), number = row.slotNumber, size = 24)
                Text(row.slotName, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                row.tag?.let { tag ->
                    Text(
                        tag,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.primary,
                        modifier = Modifier.background(colors.primaryContainer, RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
                Icon(Icons.chevronUpDown, contentDescription = null, modifier = Modifier.size(14.dp), tint = colors.outline)
            }
        }
    }
}
