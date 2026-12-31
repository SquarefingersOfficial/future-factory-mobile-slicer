package de.crysxd.pocketknife.ui.settings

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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.crysxd.pocketknife.settings.editor.EditLabels
import de.crysxd.pocketknife.settings.editor.EditRow
import de.crysxd.pocketknife.settings.editor.HelpState
import de.crysxd.pocketknife.settings.editor.PickerState
import de.crysxd.pocketknife.settings.editor.SettingsEditor
import de.crysxd.pocketknife.ui.theme.PillTextButton

/** Round colour chip; [hex] null (invalid or empty) draws an outlined empty circle. */
@Composable
internal fun Swatch(hex: String?, size: Dp, ring: Boolean = false) {
    val color = hex?.let(::parseHex)
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(color ?: Color.Transparent)
            .border(
                width = if (ring) 3.dp else 1.dp,
                color = if (ring) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                shape = CircleShape,
            ),
    )
}

private fun parseHex(hex: String): Color? {
    val digits = hex.removePrefix("#")
    val value = digits.toLongOrNull(16) ?: return null
    return when (digits.length) {
        6 -> Color(0xFF000000 or value)
        8 -> Color(value)
        else -> null
    }
}

/** Sheet header: Cancel | title | Done (or only a title and a trailing action). */
@Composable
private fun SheetBar(title: String, start: String?, onStart: () -> Unit, end: String?, endEnabled: Boolean = true, onEnd: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (start != null) BarButton(text = start, enabled = true, onClick = onStart)
        }
        Text(title, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.onSurface)
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
            if (end != null) BarButton(text = end, enabled = endEnabled, onClick = onEnd)
        }
    }
}

@Composable
private fun BarButton(text: String, enabled: Boolean, onClick: () -> Unit) {
    PillTextButton(onClick = onClick, enabled = enabled) {
        Text(text = text, fontWeight = FontWeight.Bold)
    }
}

/** Colour sheet: presets, custom hex field. Edits are live (`onColourPicked`); Cancel restores the value from opening; Done is off while the hex is invalid. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ColourSheet(row: EditRow, labels: EditLabels, editor: SettingsEditor, onClose: () -> Unit) {
    val original = remember { row.value }
    var focused by remember { mutableStateOf(false) }
    var local by remember { mutableStateOf(TextFieldValue(row.value.removePrefix("#"))) }
    val shown = if (focused) local else TextFieldValue(row.value.removePrefix("#"))
    val cancel = {
        editor.onColourPicked(rowId = row.id, hex = original)
        onClose()
    }
    de.crysxd.pocketknife.ui.theme.AppBottomSheet(
        onDismissRequest = cancel,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.fillMaxWidth().imePadding().navigationBarsPadding().padding(bottom = 16.dp)) {
            SheetBar(
                title = labels.colourTitle,
                start = cancelLabel(labels),
                onStart = cancel,
                end = labels.done,
                endEnabled = row.error == null,
                onEnd = onClose,
            )
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                labels.colourPresets.chunked(5).forEach { line ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        line.forEach { preset ->
                            Column(
                                Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable(role = Role.RadioButton) {
                                        local = TextFieldValue(preset.hex.removePrefix("#"))
                                        editor.onColourPicked(rowId = row.id, hex = preset.hex)
                                    }
                                    .padding(vertical = 4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Swatch(hex = preset.hex, size = 40.dp, ring = preset.hex.equals(row.value, ignoreCase = true))
                                Text(preset.name, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        repeat(5 - line.size) { Box(Modifier.weight(1f)) }
                    }
                }
                Text(
                    labels.colourCustom,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                        .then(if (row.error != null) Modifier.border(1.5.dp, MaterialTheme.colorScheme.error, RoundedCornerShape(12.dp)) else Modifier)
                        .padding(horizontal = 12.dp)
                        .heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Swatch(hex = row.swatchHex, size = 24.dp)
                    Text("#", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    BasicTextField(
                        value = shown,
                        onValueChange = { next ->
                            val text = next.text.removePrefix("#").take(8).uppercase()
                            val changed = text != local.text
                            local = next.copy(text = text)
                            if (changed) editor.onColourPicked(rowId = row.id, hex = "#$text")
                        },
                        modifier = Modifier
                            .weight(1f)
                            .onFocusChanged { state ->
                                if (state.isFocused && !focused) local = TextFieldValue(text = row.value.removePrefix("#"), selection = TextRange(row.value.length))
                                focused = state.isFocused
                            },
                        singleLine = true,
                        textStyle = TextStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 17.sp,
                            color = if (row.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false),
                    )
                }
                row.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}

private fun cancelLabel(labels: EditLabels): String = labels.cancel

/** Help sheet of one row: title, "Section › Group", text, range line, Close. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HelpSheet(help: HelpState, labels: EditLabels, editor: SettingsEditor) {
    de.crysxd.pocketknife.ui.theme.AppBottomSheet(
        onDismissRequest = editor::onHelpDismissed,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 24.dp).padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Column {
                Text(help.title, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
                Text(help.path, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(help.text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
            help.rangeLine?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                        .padding(12.dp),
                )
            }
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                BarButton(text = labels.close, enabled = true, onClick = editor::onHelpDismissed)
            }
        }
    }
}

/** Options with descriptions and a check on the selected one; [searchable] adds a search field (bottom). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PickerSheet(picker: PickerState, labels: EditLabels, editor: SettingsEditor) {
    val shown = picker.options
    var local by remember { mutableStateOf(TextFieldValue("")) }
    val query = local.text
    de.crysxd.pocketknife.ui.theme.AppBottomSheet(
        onDismissRequest = editor::onPickerDismissed,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.fillMaxWidth().imePadding().navigationBarsPadding()) {
            SheetBar(title = picker.title, start = labels.cancel, onStart = editor::onPickerDismissed, end = null, onEnd = {})
            LazyColumn(
                Modifier.weight(1f, fill = false).padding(horizontal = 16.dp).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerLowest),
            ) {
                items(items = shown, key = { it.id }) { option ->
                    val selected = option.id == picker.selectedId
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable(enabled = option.enabled, role = Role.RadioButton) { editor.onOptionPicked(option.id) }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = option.label,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                color = if (option.enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                            )
                            option.description?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                        if (selected) Icon(SettingsIcons.check, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                    }
                    if (option.id != shown.last().id) {
                        Box(Modifier.fillMaxWidth().padding(start = 16.dp).height(1.dp).background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)))
                    }
                }
            }
            if (picker.searchable) {
                Row(
                    Modifier
                        .padding(16.dp)
                        .fillMaxWidth()
                        .height(52.dp)
                        .clip(RoundedCornerShape(50))
                        .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(de.crysxd.pocketknife.ui.theme.Icons.search, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                    Box(Modifier.weight(1f)) {
                        if (query.isEmpty()) Text(labels.pickerSearch, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        BasicTextField(
                            value = local,
                            onValueChange = {
                                val changed = it.text != local.text
                                local = it
                                if (changed) editor.onPickerQueryChanged(query = it.text)
                            },
                            singleLine = true,
                            textStyle = TextStyle(fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurface),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            } else {
                Box(Modifier.height(16.dp))
            }
        }
    }
}
