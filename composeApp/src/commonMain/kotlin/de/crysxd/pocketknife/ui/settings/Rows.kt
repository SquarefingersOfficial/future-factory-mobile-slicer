package de.crysxd.pocketknife.ui.settings

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.crysxd.pocketknife.settings.editor.AreaRow
import de.crysxd.pocketknife.settings.editor.EditLabels
import de.crysxd.pocketknife.settings.editor.EditRow
import de.crysxd.pocketknife.settings.editor.RowKind
import de.crysxd.pocketknife.settings.editor.RowMarker
import de.crysxd.pocketknife.settings.editor.SettingsEditor
import de.crysxd.pocketknife.ui.theme.PillTextButton
import de.crysxd.pocketknife.settings.editor.UnitSwitch

/**
 * Warning colours (row warnings, banners): the theme's tertiary container pair, so Material You devices get warnings in their
 * wallpaper palette; the Peach fallback scheme keeps the amber (#FFF1CC / #8A5A00).
 */
internal val Amber: Color
    @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.onTertiaryContainer
internal val AmberContainer: Color
    @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.tertiaryContainer
/** Pill button background inside a warning (instead of the secondary container, which clashes with it). */
internal val AmberAction: Color
    @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.12f)

/**
 * One list row inside its group card. Gets the row value (not the whole state) so an unchanged row is skipped;
 * intents go straight to [editor] by row id.
 */
@Composable
internal fun SettingsRow(
    row: EditRow,
    first: Boolean,
    last: Boolean,
    flash: Boolean,
    labels: EditLabels,
    editor: SettingsEditor,
) {
    val shape = RoundedCornerShape(
        topStart = if (first) 24.dp else 0.dp,
        topEnd = if (first) 24.dp else 0.dp,
        bottomStart = if (last) 24.dp else 0.dp,
        bottomEnd = if (last) 24.dp else 0.dp,
    )
    val card = MaterialTheme.colorScheme.surfaceContainerLowest
    val divider = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
    val highlight = rememberFlash(flash)
    val primary = MaterialTheme.colorScheme.primary
    Box(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, bottom = if (last) 12.dp else 0.dp)
            .clip(shape)
            .background(card)
            .drawBehind { if (highlight.value > 0f) drawRect(primary.copy(alpha = 0.24f * highlight.value)) }
    ) {
        RowBody(row = row, labels = labels, editor = editor)
        if (!last) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = 0.dp).height(1.dp).background(divider))
    }
}

/**
 * Large text rule shared with iOS (`SettingsRows.swift`): from Android font scale 1.35 (about iOS Dynamic Type xxxLarge, where the
 * system accessibility sizes begin) the editor puts a row's control under its label and the toolbar's mode switch on its own line.
 * iOS uses `dynamicTypeSize.isAccessibilitySize` for the same decision.
 */
internal const val LARGE_TEXT_FONT_SCALE = 1.35f

/** Number fields grow with the text up to this scale (same on iOS). */
internal const val MAX_FIELD_TEXT_SCALE = 1.6f

/** Width of the marker gutter before the label and the indent of a control under the label (36 on both platforms). */
internal val SettingsGutter = 36.dp

@Composable
internal fun isLargeText(): Boolean = androidx.compose.ui.platform.LocalDensity.current.fontScale >= LARGE_TEXT_FONT_SCALE

/** Double pulse of the flash highlight, then a fade (search result / jump target). The state does not track time. */
@Composable
private fun rememberFlash(flash: Boolean): Animatable<Float, *> {
    val anim = remember { Animatable(0f) }
    // The state clears `flashRowId` as soon as the scroll is acknowledged; the fade must outlive that change.
    LaunchedEffect(flash) {
        if (flash) {
            withContext(NonCancellable) {
                anim.snapTo(0f)
                anim.animateTo(1f, tween(durationMillis = 200))
                anim.animateTo(0.25f, tween(durationMillis = 250))
                anim.animateTo(1f, tween(durationMillis = 200))
                anim.animateTo(0f, tween(durationMillis = 1200))
            }
        }
    }
    return anim
}

@Composable
private fun RowBody(row: EditRow, labels: EditLabels, editor: SettingsEditor) {
    val interactive = row.enabled && !row.readOnly
    val stacked = row.kind == RowKind.Areas || row.kind == RowKind.Gcode
    // Large text (see [isLargeText]): the control moves under the label (no mid-word wrapping, no clipped value).
    val controlBelow = isLargeText() && interactive &&
        (row.kind == RowKind.Number || row.kind == RowKind.Pick || row.kind == RowKind.Text || row.kind == RowKind.Colour)
    val control: @Composable () -> Unit = {
        Box(Modifier.padding(start = 8.dp), contentAlignment = Alignment.CenterEnd) {
            when {
                row.kind == RowKind.Areas && interactive -> Unit
                row.kind == RowKind.Gcode -> if (interactive) EditButton(row = row, labels = labels, editor = editor)
                !interactive && row.kind != RowKind.ReadOnly && row.kind != RowKind.Toggle -> ValueText(row)
                row.kind == RowKind.Number -> NumberWithSwitch(row, editor)
                row.kind == RowKind.Toggle -> ToggleControl(row, interactive, editor)
                row.kind == RowKind.Pick -> PickValue(row, editor)
                row.kind == RowKind.Text -> TextValue(row, editor)
                row.kind == RowKind.Colour -> ColourValue(row, labels, editor)
                else -> ValueText(row)
            }
        }
    }
    Column(
        Modifier
            .fillMaxWidth()
            .alpha(if (row.enabled) 1f else 0.5f)
            // AC19: an Advanced row that is read-only after a lapse; a tap anywhere on it asks the paywall.
            .then(if (row.proBadge != null) Modifier.clickable(role = Role.Button) { editor.onProLockedTapped(row.id) } else Modifier),
    ) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp),
        verticalAlignment = if (stacked) Alignment.Top else Alignment.CenterVertically,
    ) {
        // Gutter with the marker: accent dot = unsaved change, grey ring = differs from the library; tap = `onMarkerTapped`
        // (undo / library reset, both confirmed). A focused field is committed first, so it shows the restored value afterwards.
        val markerFocus = LocalFocusManager.current
        Box(
            Modifier
                .width(SettingsGutter)
                .height(48.dp)
                .then(
                    if (row.marker != RowMarker.Off) {
                        Modifier
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                role = Role.Button,
                                onClick = {
                                    markerFocus.clearFocus()
                                    editor.onMarkerTapped(row.id)
                                },
                            )
                            .semantics { contentDescription = row.markerA11y.orEmpty() }
                    } else {
                        Modifier
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            when (row.marker) {
                RowMarker.Unsaved -> Box(Modifier.size(8.dp).background(MaterialTheme.colorScheme.error, CircleShape))
                RowMarker.Library -> Box(Modifier.size(8.dp).border(1.5.dp, MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f), CircleShape))
                RowMarker.Off -> Unit
            }
        }
        Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = row.label,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = (if (stacked) Modifier.heightIn(min = 28.dp) else Modifier).weight(1f, fill = false),
                )
                row.proBadge?.let { de.crysxd.pocketknife.ui.theme.ProBadge(label = it, size = de.crysxd.pocketknife.ui.theme.ProBadgeSize.Row) }
            }
            Messages(row)
            if (row.autoCapable && !row.auto && interactive) {
                Text(
                    text = labels.useDefault,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(role = Role.Button) { editor.onAutoCleared(rowId = row.id) }
                        .padding(vertical = 4.dp),
                )
            }
            if (row.kind == RowKind.Areas && interactive) {
                AreasBody(row = row, labels = labels, editor = editor)
            }
            if (row.kind == RowKind.Gcode) GcodePreview(row = row, labels = labels)
        }
        if (!controlBelow) control()
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            if (row.hasHelp) {
                Icon(
                    imageVector = SettingsIcons.info,
                    contentDescription = labels.helpA11y,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(40.dp)
                        .clickable(role = Role.Button, onClick = { editor.onHelpOpened(row.id) })
                        .padding(10.dp),
                )
            }
        }
    }
    if (controlBelow) Box(Modifier.fillMaxWidth().padding(start = SettingsGutter, end = 16.dp, bottom = 10.dp), contentAlignment = Alignment.CenterStart) { control() }
    }
}

@Composable
private fun Messages(row: EditRow) {
    val small = MaterialTheme.typography.bodySmall
    when {
        row.error != null -> Text(row.error!!, style = small, color = MaterialTheme.colorScheme.error)
        row.warning != null -> Text(row.warning!!, style = small, color = Amber)
        row.hint != null -> Text(row.hint!!, style = small, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ValueText(row: EditRow) {
    Text(
        text = row.value,
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.End,
        modifier = Modifier.widthIn(max = 180.dp),
    )
}

@Composable
private fun ToggleControl(row: EditRow, interactive: Boolean, editor: SettingsEditor) {
    Switch(
        checked = row.checked,
        onCheckedChange = { editor.onToggled(rowId = row.id, on = it) },
        enabled = interactive,
    )
}

@Composable
private fun PickValue(row: EditRow, editor: SettingsEditor) {
    Row(
        Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClick = { editor.onPickerOpened(row.id) })
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = row.value,
            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Medium),
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.widthIn(max = 170.dp),
        )
        Icon(SettingsIcons.upDown, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
    }
}

/** FloatOrPercent rows put the mm | % switch next to the field; the switch names the unit, so the field shows none. */
@Composable
private fun NumberWithSwitch(row: EditRow, editor: SettingsEditor) {
    val unitSwitch = row.unitSwitch
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        NumberField(row = row, editor = editor, narrow = unitSwitch != null)
        if (unitSwitch != null) UnitSwitchControl(unitSwitch = unitSwitch, onSwitch = { editor.onUnitSwitched(rowId = row.id) })
    }
}

@Composable
private fun UnitSwitchControl(unitSwitch: UnitSwitch, onSwitch: () -> Unit) {
    SegmentedControl(
        options = unitSwitch.options,
        selected = unitSwitch.index,
        enabled = unitSwitch.enabled,
        horizontalPadding = 9.dp,
        verticalPadding = 6.dp,
        outerPadding = 2.dp,
        modifier = Modifier.alpha(if (unitSwitch.enabled) 1f else 0.4f),
        onSelect = { onSwitch() }, // any tap on the control toggles
    )
}

/**
 * Segmented control shared by Simple | Advanced and mm | %: the thumb slides to the selected segment (UI-only animation),
 * a tap calls [onSelect] immediately.
 */
@Composable
internal fun SegmentedControl(
    options: List<String>,
    selected: Int,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    horizontalPadding: androidx.compose.ui.unit.Dp = 12.dp,
    verticalPadding: androidx.compose.ui.unit.Dp = 7.dp,
    outerPadding: androidx.compose.ui.unit.Dp = 3.dp,
    /** Pro badge text per option (null = none), drawn after the label. */
    badges: List<String?> = emptyList(),
    onSelect: (Int) -> Unit,
) {
    val starts = remember { androidx.compose.runtime.mutableStateListOf<Int>() }
    val widths = remember { androidx.compose.runtime.mutableStateListOf<Int>() }
    var segmentHeight by remember { mutableStateOf(0) }
    while (starts.size < options.size) { starts.add(0); widths.add(0) }
    val x = androidx.compose.animation.core.animateIntAsState(starts[selected.coerceIn(0, options.lastIndex)], androidx.compose.animation.core.tween(200), label = "thumb-x")
    val w = androidx.compose.animation.core.animateIntAsState(widths[selected.coerceIn(0, options.lastIndex)], androidx.compose.animation.core.tween(200), label = "thumb-w")
    val density = androidx.compose.ui.platform.LocalDensity.current
    Box(
        modifier
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .padding(outerPadding),
    ) {
        if (widths[selected.coerceIn(0, options.lastIndex)] > 0) {
            Box(
                Modifier
                    .offset { androidx.compose.ui.unit.IntOffset(x.value, 0) }
                    .width(with(density) { w.value.toDp() })
                    .height(with(density) { segmentHeight.toDp() })
                    .clip(RoundedCornerShape(50))
                    .background(MaterialTheme.colorScheme.surfaceContainerLowest),
            )
        }
        Row {
            options.forEachIndexed { index, option ->
                val isSelected = index == selected
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .onGloballyPositioned { starts[index] = it.positionInParent().x.toInt(); widths[index] = it.size.width; segmentHeight = it.size.height }
                        .clip(RoundedCornerShape(50))
                        .clickable(enabled = enabled, role = Role.Tab) { onSelect(index) }
                        .padding(horizontal = horizontalPadding, vertical = verticalPadding),
                ) {
                    Text(
                        text = option,
                        maxLines = 1,
                        softWrap = false,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium, fontSize = 12.sp),
                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    )
                    badges.getOrNull(index)?.let { de.crysxd.pocketknife.ui.theme.ProBadge(label = it, size = de.crysxd.pocketknife.ui.theme.ProBadgeSize.Small) }
                }
            }
        }
    }
}

/**
 * Number field per the text input contract: while focused the text lives in
 * [local], every change goes to [SettingsEditor.onTextChanged], blur / Done commits; unfocused it follows `row.value`.
 * An Auto row shows a grey italic "Auto" and starts empty when focused.
 */
@Composable
private fun NumberField(row: EditRow, editor: SettingsEditor, narrow: Boolean = false) {
    val focusManager = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }
    var local by remember { mutableStateOf(TextFieldValue(row.value)) }
    val shown = if (focused) local else TextFieldValue(row.value)
    val failed = row.error != null
    val placeholder = row.auto && !focused
    val textColor = when {
        failed -> MaterialTheme.colorScheme.error
        placeholder -> MaterialTheme.colorScheme.onSurfaceVariant
        else -> MaterialTheme.colorScheme.onSurface
    }
    val borderColor = if (failed) MaterialTheme.colorScheme.error else if (focused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
    Row(
        Modifier
            .width((if (narrow) 96.dp else 136.dp) * androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceIn(1f, MAX_FIELD_TEXT_SCALE))
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .drawBottomLine(color = borderColor, width = if (focused || failed) 2.dp else 1.dp)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.End,
    ) {
        BasicTextField(
            value = shown,
            onValueChange = { next ->
                val changed = next.text != local.text
                local = next
                if (changed) editor.onTextChanged(rowId = row.id, text = next.text)
            },
            modifier = Modifier
                .weight(1f)
                .onFocusChanged { state ->
                    if (state.isFocused && !focused) {
                        val seed = if (row.auto) "" else row.value
                        local = TextFieldValue(text = seed, selection = TextRange(0, seed.length))
                    } else if (!state.isFocused && focused) {
                        editor.onTextCommitted(rowId = row.id)
                    }
                    focused = state.isFocused
                },
            singleLine = true,
            textStyle = TextStyle(
                color = textColor,
                fontSize = 16.sp,
                textAlign = TextAlign.End,
                fontStyle = if (placeholder) FontStyle.Italic else FontStyle.Normal,
            ),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
        )
        if (row.unit.isNotEmpty() && !narrow) {
            Text(
                text = row.unit,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp),
            )
        }
    }
}

/** One small text cell of an area row (X / Y / W / D): same focus contract as numbers, per cell. */
@Composable
private fun AreaCell(
    row: EditRow,
    area: AreaRow,
    cell: String,
    value: String,
    editor: SettingsEditor,
    modifier: Modifier,
) {
    val focusManager = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }
    var local by remember { mutableStateOf(TextFieldValue(value)) }
    val shown = if (focused) local else TextFieldValue(value)
    val failed = area.errorCell == cell
    Column(
        modifier
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .then(if (failed) Modifier.border(1.5.dp, MaterialTheme.colorScheme.error, RoundedCornerShape(8.dp)) else Modifier)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Text(
            text = cell.uppercase(),
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, fontSize = 10.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        BasicTextField(
            value = shown,
            onValueChange = { next ->
                val changed = next.text != local.text
                local = next
                if (changed) editor.onAreaCellChanged(rowId = row.id, index = area.index, cell = cell, text = next.text)
            },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 28.dp)
                .onFocusChanged { state ->
                    if (state.isFocused && !focused) {
                        local = TextFieldValue(text = value, selection = TextRange(0, value.length))
                    } else if (!state.isFocused && focused) {
                        editor.onTextCommitted(rowId = row.id)
                    }
                    focused = state.isFocused
                }
                .semantics { contentDescription = "${row.label} ${area.index + 1} $cell" },
            singleLine = true,
            textStyle = TextStyle(color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface, fontSize = 15.sp),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
        )
    }
}

/** Excluded areas: one line of four cells + remove per area, errors under it, then "Add area". */
@Composable
private fun AreasBody(row: EditRow, labels: EditLabels, editor: SettingsEditor) {
    Column(Modifier.fillMaxWidth().padding(end = 12.dp, top = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        row.areas.forEach { area ->
            key(area.index) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        AreaCell(row, area, "x", area.x, editor, Modifier.weight(1f))
                        AreaCell(row, area, "y", area.y, editor, Modifier.weight(1f))
                        AreaCell(row, area, "w", area.w, editor, Modifier.weight(1f))
                        AreaCell(row, area, "d", area.d, editor, Modifier.weight(1f))
                        Icon(
                            imageVector = SettingsIcons.minus,
                            contentDescription = "${labels.removeAreaA11y} ${area.index + 1}",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .clickable(role = Role.Button) { editor.onAreaRemoved(rowId = row.id, index = area.index) }
                                .padding(8.dp),
                        )
                    }
                    area.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                }
            }
        }
        Row(
            Modifier
                .clip(RoundedCornerShape(50))
                .clickable(role = Role.Button) { editor.onAreaAdded(rowId = row.id) }
                .padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(de.crysxd.pocketknife.ui.theme.Icons.plus, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
            Text(labels.addArea, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.primary)
        }
    }
}

/** First lines of a G-code field in monospace, "… N more lines" under them; "Empty" when there is none. */
@Composable
private fun GcodePreview(row: EditRow, labels: EditLabels) {
    Column(Modifier.padding(top = 4.dp, end = 12.dp)) {
        if (row.gcodePreview.isEmpty()) {
            Text(labels.gcodeEmpty, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            row.gcodePreview.forEach { line ->
                Text(
                    text = line.ifEmpty { " " },
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 12.sp),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            row.gcodeMoreLines?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun EditButton(row: EditRow, labels: EditLabels, editor: SettingsEditor) {
    PillTextButton(onClick = { editor.onGcodeEditRequested(rowId = row.id) }) {
        Text(text = labels.edit, fontWeight = FontWeight.Bold)
    }
}

/** Colour row: swatch + hex (+ chevron); the preset / custom sheet is local UI state, edits go through `onColourPicked`. */
@Composable
private fun ColourValue(row: EditRow, labels: EditLabels, editor: SettingsEditor) {
    var open by remember { mutableStateOf(false) }
    Row(
        Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button) { open = true }
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Swatch(hex = row.swatchHex, size = 22.dp)
        Text(
            text = row.value,
            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.primary,
        )
        Icon(SettingsIcons.chevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
    }
    if (open) ColourSheet(row = row, labels = labels, editor = editor, onClose = { open = false })
}

/** Profile name and other text rows: the same bordered field as the number inputs, same focus contract. */
@Composable
private fun TextValue(row: EditRow, editor: SettingsEditor) {
    val focusManager = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }
    var local by remember { mutableStateOf(TextFieldValue(row.value)) }
    val shown = if (focused) local else TextFieldValue(row.value)
    val failed = row.error != null
    val borderColor = if (failed) MaterialTheme.colorScheme.error else if (focused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
    Row(
        Modifier
            .width(190.dp)
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .drawBottomLine(color = borderColor, width = if (focused || failed) 2.dp else 1.dp)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicTextField(
            value = shown,
            onValueChange = { next ->
                val changed = next.text != local.text
                local = next
                if (changed) editor.onTextChanged(rowId = row.id, text = next.text)
            },
            modifier = Modifier
                .weight(1f)
                .onFocusChanged { state ->
                    if (state.isFocused && !focused) {
                        local = TextFieldValue(text = row.value, selection = TextRange(row.value.length))
                    } else if (!state.isFocused && focused) {
                        editor.onTextCommitted(rowId = row.id)
                    }
                    focused = state.isFocused
                },
            singleLine = true,
            textStyle = TextStyle(
                color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                fontSize = 16.sp,
                textAlign = TextAlign.End,
            ),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
        )
    }
}

private fun Modifier.drawBottomLine(color: Color, width: androidx.compose.ui.unit.Dp): Modifier = drawBehind {
    val stroke = width.toPx()
    drawRect(color = color, topLeft = androidx.compose.ui.geometry.Offset(0f, size.height - stroke), size = androidx.compose.ui.geometry.Size(size.width, stroke))
}
