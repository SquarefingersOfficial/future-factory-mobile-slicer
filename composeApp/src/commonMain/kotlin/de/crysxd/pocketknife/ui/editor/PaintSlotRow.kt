package de.crysxd.pocketknife.ui.editor

import de.crysxd.pocketknife.ui.theme.appPalette
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import de.crysxd.pocketknife.core.WindowLayout
import de.crysxd.pocketknife.feature.editor.EditorViewModel
import de.crysxd.pocketknife.feature.paint.PaintAddSlotButton
import de.crysxd.pocketknife.feature.paint.PaintAddSlotSheetState
import de.crysxd.pocketknife.feature.paint.PaintSlotRowState
import de.crysxd.pocketknife.feature.paint.PaintSlotSwatch
import de.crysxd.pocketknife.ui.filaments.FilamentRowItem
import de.crysxd.pocketknife.ui.theme.Icons
import de.crysxd.pocketknife.ui.theme.PillTextButton
import de.crysxd.pocketknife.ui.theme.ProBadge
import de.crysxd.pocketknife.ui.theme.ProBadgeSize
import de.crysxd.pocketknife.ui.theme.ProHeart
import de.crysxd.pocketknife.ui.theme.sheetMaxWidthFor

private val ProBadgeFill = Color(0xFFFFF1CC)
private val ProHeartColor = Color(0xFFF5B000)
private val CheckerLight = Color(0xFFE5E5EA)

/**
 * Color painting AC3 to AC5, AC8, AC11: the slot row that replaces the three brush tiles in Color mode:
 * 44 dp hit targets with a 34 dp slot-colour circle, the Erase checkerboard, "+" or the wide "Add a color", up to 12 slots wrapping, more
 * scrolling with a fade at the right edge, and the 12 sp line under it. Mirror: iosApp/Editor/PaintSlotRow.swift
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PaintSlotRow(row: PaintSlotRowState, viewModel: EditorViewModel) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val items: @Composable () -> Unit = {
            row.swatches.forEach { SlotSwatch(swatch = it, onClick = { viewModel.onPaintSlotSelected(it.slot) }) }
            EraseSwatch(selected = row.erase.selected, label = row.erase.accessibilityLabel, onClick = viewModel::onPaintEraseSelected)
            row.add?.let { AddSlotButton(add = it, onClick = viewModel::onPaintAddSlotClicked) }
        }
        Box(Modifier.fillMaxWidth().semantics { contentDescription = row.accessibilityLabel }) {
            if (row.scrolls) {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 3.dp, vertical = 4.dp).padding(end = 28.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) { items() }
                Box(
                    Modifier
                        .align(Alignment.CenterEnd)
                        .width(36.dp)
                        .fillMaxHeight()
                        .background(Brush.horizontalGradient(listOf(Color.Transparent, colors.surfaceContainerLow.copy(alpha = 0.95f)))),
                )
            } else {
                FlowRow(
                    Modifier.padding(horizontal = 3.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) { items() }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp).heightIn(min = 18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val dot = row.line.dotColor
            if (dot != null) {
                Box(Modifier.size(10.dp).background(Color(dot.toInt()), CircleShape))
            } else if (row.erase.selected) {
                val hint = appPalette.hint
                Box(
                    Modifier.size(10.dp).drawBehind {
                        drawCircle(
                            color = hint,
                            style = Stroke(width = 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 2.dp.toPx()))),
                        )
                    },
                )
            }
            Text(row.line.text, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = colors.onSurfaceVariant)
        }
    }
}

/** The accent ring of the selected swatch, drawn outside the 44 dp hit target like a box-shadow. */
private fun Modifier.selectionRing(selected: Boolean, color: Color): Modifier =
    if (!selected) this else drawBehind { drawCircle(color = color, radius = size.minDimension / 2f + 1.25.dp.toPx(), style = Stroke(width = 2.5.dp.toPx())) }

@Composable
private fun SlotSwatch(swatch: PaintSlotSwatch, onClick: () -> Unit) {
    val ring = MaterialTheme.colorScheme.primary
    // The tag and the badge hang over the 44 dp hit target, so only the inner box is clipped to the circle.
    Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .size(44.dp)
                .selectionRing(selected = swatch.selected, color = ring)
                .clip(CircleShape)
                .semantics(mergeDescendants = true) {
                    role = Role.RadioButton
                    selected = swatch.selected
                    contentDescription = swatch.accessibilityLabel
                }
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .size(34.dp)
                    .alpha(if (swatch.locked) 0.55f else 1f)
                    .background(Color(swatch.color.toInt()), CircleShape)
                    .border(1.dp, appPalette.hairline(), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(swatch.number, style = de.crysxd.pocketknife.ui.theme.centeredLabelStyle(13.sp), color = if (swatch.darkNumber) Color(0xFF1C1C1E) else Color.White)
            }
        }
        swatch.partTag?.let { tag ->
            Text(
                tag,
                fontSize = 9.sp,
                lineHeight = 13.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .offset(y = 7.dp)
                    .background(appPalette.card, RoundedCornerShape(6.dp))
                    .border(1.dp, appPalette.hairline(), RoundedCornerShape(6.dp))
                    .padding(horizontal = 5.dp),
            )
        }
        if (swatch.locked) ProCornerBadge(Modifier.align(Alignment.TopEnd))
    }
}

/** The heart on #FFF1CC with a white ring at the top right of a locked swatch / the "+". */
@Composable
private fun ProCornerBadge(modifier: Modifier = Modifier) {
    Box(
        modifier.size(16.dp).background(appPalette.card, CircleShape).padding(1.5.dp).background(ProBadgeFill, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(ProHeart, contentDescription = null, tint = ProHeartColor, modifier = Modifier.size(9.dp))
    }
}

@Composable
private fun EraseSwatch(selected: Boolean, label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .size(44.dp)
            .selectionRing(selected = selected, color = MaterialTheme.colorScheme.primary)
            .clip(CircleShape)
            .semantics { role = Role.RadioButton; this.selected = selected; contentDescription = label }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(34.dp)
                .clip(CircleShape)
                .drawBehind {
                    drawRect(Color.White)
                    val cell = 10.dp.toPx()
                    var y = 0f
                    var row = 0
                    while (y < size.height) {
                        var x = 0f
                        var col = 0
                        while (x < size.width) {
                            if ((row + col) % 2 == 0) drawRect(CheckerLight, topLeft = Offset(x, y), size = Size(cell, cell))
                            x += cell
                            col++
                        }
                        y += cell
                        row++
                    }
                }
                .border(1.dp, appPalette.hairline(0.15f), CircleShape),
        )
    }
}

@Composable
private fun AddSlotButton(add: PaintAddSlotButton, onClick: () -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    if (add.wide) {
        Row(
            Modifier
                .padding(start = 4.dp)
                .height(40.dp)
                .clip(CircleShape)
                .border(1.5.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
                .semantics { role = Role.Button }
                .clickable(onClick = onClick)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(Icons.plus, contentDescription = null, tint = accent, modifier = Modifier.size(16.dp))
            Text(add.label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = accent)
            if (add.pro) ProBadge(label = add.proLabel, size = ProBadgeSize.Small)
        }
    } else {
        Box(
            Modifier
                .padding(start = 2.dp)
                .size(40.dp)
                .clip(CircleShape)
                .border(1.5.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
                .semantics { role = Role.Button; contentDescription = add.label }
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.plus, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
            if (add.pro) ProCornerBadge(Modifier.align(Alignment.TopEnd).offset(x = 2.dp, y = (-2).dp))
        }
    }
}

/**
 * Color painting AC9: the Add slot sheet over the Filaments tab's list pieces. Phone: a bottom sheet (swipe down, scrim and Cancel close it);
 * tablet: a centred 480 dp card. Mirror: iosApp/Editor/PaintAddSlotSheet.swift
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PaintAddSlotSheet(sheet: PaintAddSlotSheetState, viewModel: EditorViewModel, layout: WindowLayout) {
    if (layout == WindowLayout.Expanded) {
        Dialog(onDismissRequest = viewModel::onPaintAddSlotDismissed, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 24.dp,
                modifier = Modifier.width(480.dp).height(520.dp),
            ) { AddSlotContent(sheet = sheet, viewModel = viewModel, topPadding = 12.dp) }
        }
    } else {
        ModalBottomSheet(
            onDismissRequest = viewModel::onPaintAddSlotDismissed,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            sheetMaxWidth = sheetMaxWidthFor(layout = layout),
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            Box(Modifier.fillMaxWidth().height(480.dp).navigationBarsPadding()) { AddSlotContent(sheet = sheet, viewModel = viewModel, topPadding = 0.dp) }
        }
    }
}

@Composable
private fun AddSlotContent(sheet: PaintAddSlotSheetState, viewModel: EditorViewModel, topPadding: Dp) {
    val colors = MaterialTheme.colorScheme
    var resetKey by remember { mutableStateOf(0) }
    Column(Modifier.fillMaxSize().padding(top = topPadding)) {
        Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 2.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillTextButton(onClick = viewModel::onPaintAddSlotDismissed, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
                Text(sheet.cancelLabel, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(sheet.title, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                Text(sheet.subtitle, fontSize = 12.sp, color = colors.onSurfaceVariant, maxLines = 1)
            }
            Box(Modifier.width(76.dp))
        }
        sheet.search?.let { search ->
            SheetSearchField(search = search, resetKey = resetKey, onChanged = viewModel::onPaintAddSlotSearchChanged, modifier = Modifier.padding(horizontal = 16.dp), autoFocus = false)
        }
        if (sheet.typeChips.isNotEmpty()) FilamentTypeChips(chips = sheet.typeChips, onPicked = viewModel::onPaintAddSlotTypeChipPicked)
        val empty = sheet.empty
        if (empty != null) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp).background(colors.surfaceContainerLowest, RoundedCornerShape(16.dp)).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(empty.title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                empty.message?.let { Text(it, fontSize = 14.sp, color = colors.onSurfaceVariant, textAlign = TextAlign.Center) }
            }
        } else {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
                sheet.search?.let { search ->
                    item(key = "noResults") { SheetNoResults(search = search, onClear = { resetKey++; viewModel.onPaintAddSlotSearchChanged("") }) }
                }
                sheet.sections.forEachIndexed { index, section ->
                    item(key = "section:${section.id}") { SheetSectionHeader(title = section.title, first = index == 0) }
                    items(section.rows.size, key = { section.rows[it].id }) { i ->
                        val row = section.rows[i]
                        FilamentRowItem(
                            row = row,
                            first = i == 0,
                            last = i == section.rows.lastIndex,
                            onPick = { viewModel.onPaintAddSlotPicked(row.id) },
                            viewModel = null,
                            showSelection = false,
                        )
                    }
                }
            }
        }
    }
}
