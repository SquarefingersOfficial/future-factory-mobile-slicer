package de.crysxd.pocketknife.ui.editor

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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Surface
import de.crysxd.pocketknife.ui.theme.Shapes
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.crysxd.pocketknife.feature.editor.ColorModeState
import de.crysxd.pocketknife.feature.editor.EditorViewModel
import de.crysxd.pocketknife.feature.editor.LayerAddMenuState
import de.crysxd.pocketknife.feature.editor.LayerItemSheetState
import de.crysxd.pocketknife.feature.project.LayerItemType
import de.crysxd.pocketknife.ui.settings.SegmentedControl
import de.crysxd.pocketknife.ui.theme.Icons
import de.crysxd.pocketknife.ui.theme.PillTextButton

/** Marker colours (pause blue, filament change green, custom grey). */
internal fun markerColor(type: LayerItemType): Color = when (type) {
    LayerItemType.Pause -> Color(0xFF2563EB)
    LayerItemType.FilamentChange -> Color(0xFF16A34A)
    LayerItemType.Custom -> Color(0xFF6B7280)
}

internal fun itemIcon(type: LayerItemType): ImageVector = when (type) {
    LayerItemType.Pause -> Icons.pause
    LayerItemType.FilamentChange -> Icons.swap
    LayerItemType.Custom -> Icons.code
}

/** The type's coloured dot with its icon (selector card, list rows). */
@Composable
private fun ItemDot(type: LayerItemType, size: Int) {
    Box(Modifier.size(size.dp).background(markerColor(type), CircleShape), contentAlignment = Alignment.Center) {
        Icon(itemIcon(type), contentDescription = null, tint = Color.White, modifier = Modifier.size((size / 2).dp))
    }
}

/** "Color by filament / Color by feature" (multi-color AC29): a dropdown chip, first in the legend row. Mirror: iosApp/Editor/LayerItemsViews.swift */
@Composable
internal fun ColorModeDropdown(state: ColorModeState, onSelect: (byFilament: Boolean) -> Unit, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        Surface(
            onClick = { open = true },
            shape = Shapes.pill,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shadowElevation = 2.dp,
            modifier = Modifier.semantics { contentDescription = state.accessibilityLabel + ", " + state.currentLabel },
        ) {
            Row(
                Modifier.height(32.dp).padding(start = 12.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(state.currentLabel, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                Icon(Icons.chevronDown, contentDescription = null, modifier = Modifier.size(16.dp))
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            listOf(true to state.filamentLabel, false to state.featureLabel).forEach { (byFilament, label) ->
                DropdownMenuItem(
                    text = { Text(label, fontWeight = if (byFilament == state.byFilament) FontWeight.SemiBold else FontWeight.Normal) },
                    trailingIcon = { if (byFilament == state.byFilament) Icon(Icons.check, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    onClick = {
                        open = false
                        onSelect(byFilament)
                    },
                )
            }
        }
    }
}

/** A marker on the layer slider (AC34): a coloured dot with the item's icon, tap = its sheet. */
@Composable
internal fun LayerMarker(type: LayerItemType, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(22.dp)
            .background(markerColor(type), CircleShape)
            .border(2.dp, Color.White, CircleShape)
            .semantics { contentDescription = label; role = Role.Button }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(itemIcon(type), contentDescription = null, tint = Color.White, modifier = Modifier.size(12.dp))
    }
}

/** The "+" of the slider (AC30) with its menu "At layer N · Z mm". */
@Composable
internal fun LayerAddButton(label: String, menu: LayerAddMenuState?, viewModel: EditorViewModel, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Box(modifier) {
        Box(
            Modifier
                .size(36.dp)
                .background(colors.primary, CircleShape)
                .semantics { contentDescription = label; role = Role.Button }
                .clickable(onClick = viewModel::onLayerAddClicked),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.plus, contentDescription = null, tint = colors.onPrimary, modifier = Modifier.size(18.dp))
        }
        DropdownMenu(expanded = menu != null, onDismissRequest = viewModel::onLayerAddDismissed) {
            menu?.let {
                Text(
                    it.title,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.widthIn(max = 260.dp).padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 4.dp),
                )
                it.items.forEach { item ->
                    DropdownMenuItem(
                        enabled = item.enabled,
                        leadingIcon = { Icon(itemIcon(item.type), contentDescription = null, modifier = Modifier.size(20.dp)) },
                        text = {
                            Column(Modifier.widthIn(max = 220.dp)) {
                                Text(item.label, fontSize = 16.sp)
                                item.hint?.let { hint -> Text(hint, fontSize = 12.sp, color = colors.onSurfaceVariant) }
                            }
                        },
                        onClick = { viewModel.onLayerAddPicked(item.type) },
                    )
                }
            }
        }
    }
}

/** The item sheet (AC32 to AC34). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LayerItemSheet(state: LayerItemSheetState, viewModel: EditorViewModel) {
    val colors = MaterialTheme.colorScheme
    de.crysxd.pocketknife.ui.theme.AppBottomSheet(
        onDismissRequest = viewModel::onLayerItemDone,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.surfaceContainerLow,
    ) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 4.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            var listOpen by remember { mutableStateOf(false) }
            SheetHeader(
                doneLabel = state.doneLabel,
                onDone = viewModel::onLayerItemDone,
                modifier = Modifier.padding(top = 0.dp),
                onCardClick = { listOpen = true },
                cardDescription = state.listA11y + ", " + state.selectorName,
            ) {
                ItemDot(type = state.type, size = 24)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(state.selectorName, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Text(state.selectorSubtitle, fontSize = 13.sp, color = colors.onSurfaceVariant, maxLines = 1)
                }
                Icon(Icons.chevronUpDown, contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(14.dp))
                DropdownMenu(expanded = listOpen, onDismissRequest = { listOpen = false }) {
                    state.listGroups.forEach { group ->
                        Text(
                            group.title,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 2.dp),
                        )
                        group.rows.forEach { row ->
                            DropdownMenuItem(
                                leadingIcon = { ItemDot(type = row.type, size = 22) },
                                text = {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Text(row.label, fontSize = 15.sp, fontWeight = if (row.selected) FontWeight.SemiBold else FontWeight.Normal)
                                        Text(row.z, fontSize = 13.sp, color = colors.onSurfaceVariant)
                                    }
                                },
                                trailingIcon = { if (row.selected) Icon(Icons.check, contentDescription = null, tint = colors.primary, modifier = Modifier.size(18.dp)) },
                                onClick = {
                                    listOpen = false
                                    viewModel.onLayerItemPicked(row.id)
                                },
                            )
                        }
                    }
                }
            }
            Surface(shape = RoundedCornerShape(14.dp), color = colors.surfaceContainerLowest, shadowElevation = 1.dp) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 14.dp, end = 10.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(state.layerTitle, fontSize = 15.sp)
                        Text(state.zText, fontSize = 13.sp, color = colors.onSurfaceVariant)
                    }
                    PillTextButton(onClick = { viewModel.onLayerItemLayerStepped(-1) }, enabled = state.canLayerDown, modifier = Modifier.semantics { contentDescription = state.layerDownA11y }) {
                        Text("\u2212", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Text(
                        state.layerValue,
                        modifier = Modifier.widthIn(min = 40.dp),
                        textAlign = TextAlign.Center,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                    )
                    PillTextButton(onClick = { viewModel.onLayerItemLayerStepped(1) }, enabled = state.canLayerUp, modifier = Modifier.semantics { contentDescription = state.layerUpA11y }) {
                        Text("+", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Box(
                        Modifier
                            .padding(start = 2.dp)
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f))
                            .semantics { contentDescription = state.deleteA11y; role = Role.Button }
                            .clickable(onClick = viewModel::onLayerItemDeleted),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.trash, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                    }
                }
            }
            SegmentedControl(
                options = state.types.map { it.label },
                selected = state.types.indexOfFirst { it.type == state.type }.coerceAtLeast(0),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = state.typeLabel },
                horizontalPadding = 10.dp,
                verticalPadding = 9.dp,
                onSelect = { viewModel.onLayerItemTypeSelected(state.types[it].type) },
            )
            when (state.type) {
                LayerItemType.Custom -> {
                    Text(state.gcodeTitle, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = colors.onSurfaceVariant)
                    var local by remember { mutableStateOf(TextFieldValue(state.gcode)) }
                    BasicTextField(
                        value = local,
                        onValueChange = { next ->
                            local = next
                            viewModel.onLayerItemGcodeChanged(next.text)
                        },
                        textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 14.sp, color = colors.onSurface),
                        cursorBrush = SolidColor(colors.primary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 120.dp)
                            .background(colors.surfaceContainerLowest, RoundedCornerShape(12.dp))
                            .padding(12.dp)
                            .semantics { contentDescription = state.gcodeTitle },
                    )
                }
                LayerItemType.FilamentChange -> if (state.slots.isNotEmpty()) {
                    Text(state.slotsTitle, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = colors.onSurfaceVariant)
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(colors.surfaceContainerLowest)) {
                        state.slots.forEachIndexed { index, slot ->
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable { viewModel.onLayerItemSlotSelected(slot.slot) }.padding(horizontal = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                SlotSwatch(colors = listOf(slot.color), number = slot.number, size = 28)
                                Text(slot.name, fontSize = 15.sp, modifier = Modifier.weight(1f), maxLines = 1)
                                if (slot.selected) Icon(Icons.check, contentDescription = null, tint = colors.primary, modifier = Modifier.size(18.dp))
                            }
                            if (index != state.slots.lastIndex) Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.outlineVariant))
                        }
                    }
                }
                LayerItemType.Pause -> Unit
            }
            Text(state.note, fontSize = 13.sp, color = colors.onSurfaceVariant)
            state.error?.let { Text(it, fontSize = 13.sp, color = colors.error) }
            Box(Modifier.height(8.dp))
        }
    }
}
