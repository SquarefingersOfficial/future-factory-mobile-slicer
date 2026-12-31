package de.crysxd.pocketknife.ui.editor

import de.crysxd.pocketknife.ui.theme.appPalette
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import de.crysxd.pocketknife.feature.paint.PaintTool
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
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
import de.crysxd.pocketknife.core.WindowLayout
import de.crysxd.pocketknife.feature.editor.SidebarWidthState
import de.crysxd.pocketknife.feature.editor.EditorViewModel
import de.crysxd.pocketknife.feature.paint.EnableSupportChoiceState
import de.crysxd.pocketknife.feature.paint.PaintBrushOption
import de.crysxd.pocketknife.feature.paint.PaintLegendRow
import de.crysxd.pocketknife.feature.paint.PaintState
import de.crysxd.pocketknife.feature.paint.PaintSwatch
import de.crysxd.pocketknife.ui.settings.Amber
import de.crysxd.pocketknife.ui.settings.AmberAction
import de.crysxd.pocketknife.ui.settings.AmberContainer
import de.crysxd.pocketknife.ui.theme.AccentButton
import de.crysxd.pocketknife.ui.theme.Icons
import de.crysxd.pocketknife.ui.theme.PillTextButton
import de.crysxd.pocketknife.ui.theme.tabletBarWidth
import kotlin.math.roundToInt

private val AddColor = Color(0xFF16A34A)
private val BlockColor = Color(0xFF7C3AED)
private val SeamColor = Color(0xFF0891B2)
private val NoSeamColor = Color(0xFFDB2777)

/**
 * Paint workspace (painting AC4 to AC10): top bar, hint chip or support-off banner, floating
 * Undo / Clear column and the tools panel (phone: bottom panel, tablet: left sidebar) over the canvas, which keeps every touch
 * outside these controls. Renders [PaintState] 1:1. Mirror: iosApp/Editor/PaintOverlay.swift
 */
@Composable
internal fun PaintOverlay(state: PaintState, viewModel: EditorViewModel, layout: WindowLayout, sidebar: SidebarWidthState) {
    val tablet = layout == WindowLayout.Expanded
    Box(Modifier.fillMaxSize()) {
        if (tablet) {
            Box(Modifier.align(Alignment.CenterStart).fillMaxHeight().padding(start = WindowLayout.SIDEBAR_INSET.dp - 16.dp, top = 12.dp, bottom = 12.dp)) {
                PaintPanel(state = state, viewModel = viewModel, tablet = true, modifier = Modifier.width(sidebar.width.dp).fillMaxHeight())
            }
        }
        Column(
            Modifier.fillMaxSize().statusBarsPadding().padding(start = if (tablet) (sidebar.footprint - 16).dp else 0.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (!tablet) PaintTopBar(state = state, viewModel = viewModel)
            Box(Modifier.fillMaxWidth().padding(top = if (tablet) 12.dp else 4.dp, start = 16.dp, end = 16.dp), contentAlignment = Alignment.TopCenter) {
                when {
                    state.preparing -> Unit
                    state.warning != null -> PaintWarningBanner(state = state, viewModel = viewModel)
                    state.hint != null -> PaintHint(text = state.hint!!)
                }
            }
            if (!state.preparing) {
                Row(Modifier.fillMaxWidth().padding(top = 12.dp, end = 16.dp), horizontalArrangement = Arrangement.End) {
                    FloatingColumn(state = state, viewModel = viewModel)
                }
            }
        }
        state.addSlotSheet?.let { PaintAddSlotSheet(sheet = it, viewModel = viewModel, layout = layout) }
        if (!tablet) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .tabletBarWidth(layout = layout)
                    .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
            ) {
                PaintPanel(state = state, viewModel = viewModel, tablet = false, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun PaintTopBar(state: PaintState, viewModel: EditorViewModel) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        PillTextButton(onClick = viewModel::onPaintCancel, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
            Text(state.cancelLabel, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
        TitleBlock(state = state, modifier = Modifier.weight(1f))
        DoneButton(state = state, viewModel = viewModel)
    }
}

@Composable
private fun TitleBlock(state: PaintState, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(state.title, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        Text(state.subtitle, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.MiddleEllipsis)
    }
}

@Composable
private fun DoneButton(state: PaintState, viewModel: EditorViewModel) {
    AccentButton(
        onClick = viewModel::onPaintDone,
        enabled = state.doneEnabled,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 18.dp, vertical = 10.dp),
    ) {
        Text(state.doneLabel, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun PaintHint(text: String) {
    val colors = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(18.dp), color = colors.surfaceContainerLow, shadowElevation = 3.dp) {
        Row(
            Modifier.heightIn(min = 36.dp).padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.hand, contentDescription = null, modifier = Modifier.size(16.dp), tint = colors.primary)
            Text(text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        }
    }
}

/** AC26: the amber banner with Enable support; its button opens the choice as a dropdown menu. */
@Composable
private fun PaintWarningBanner(state: PaintState, viewModel: EditorViewModel) {
    val warning = state.warning ?: return
    Row(
        Modifier.widthIn(max = 520.dp).fillMaxWidth().background(AmberContainer, RoundedCornerShape(12.dp)).padding(start = 14.dp, top = 8.dp, end = 6.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.warning, contentDescription = null, tint = Amber, modifier = Modifier.size(18.dp))
        Text(warning.text, fontSize = 13.sp, lineHeight = 18.sp, color = Amber, modifier = Modifier.weight(1f))
        Box {
            PillTextButton(onClick = viewModel::onPaintEnableSupportClicked, color = Amber, containerColor = AmberAction) { Text(warning.actionLabel, fontWeight = FontWeight.Bold, fontSize = 13.sp) }
            state.enableSupportChoice?.let { EnableSupportMenu(choice = it, viewModel = viewModel) }
        }
    }
}

/** AC27 / AC28: This object / Whole project as a dropdown menu from the button that opened it. */
@Composable
internal fun EnableSupportMenu(choice: EnableSupportChoiceState, viewModel: EditorViewModel) {
    DropdownMenu(expanded = true, onDismissRequest = viewModel::onPaintEnableSupportDismissed) {
        Text(
            choice.title,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 4.dp),
        )
        DropdownMenuItem(text = { Text(choice.objectLabel, fontSize = 15.sp) }, onClick = { viewModel.onPaintEnableSupportPicked(project = false) })
        DropdownMenuItem(text = { Text(choice.projectLabel, fontSize = 15.sp) }, onClick = { viewModel.onPaintEnableSupportPicked(project = true) })
    }
}

@Composable
private fun FloatingColumn(state: PaintState, viewModel: EditorViewModel) {
    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        RoundFloat(onClick = viewModel::onPaintUndo, enabled = state.undoEnabled, label = state.undoAccessibilityLabel) {
            Icon(Icons.undo, contentDescription = null, modifier = Modifier.size(20.dp))
        }
        RoundFloat(onClick = viewModel::onPaintClear, enabled = state.clearEnabled, label = state.clearAccessibilityLabel) {
            Icon(Icons.trash, contentDescription = null, tint = MaterialTheme.colorScheme.primary.copy(alpha = if (state.clearEnabled) 1f else 0.38f), modifier = Modifier.size(20.dp))
        }
        state.fingerToggle?.let { toggle ->
            Surface(shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, shadowElevation = 3.dp) {
                Row(Modifier.padding(start = 14.dp, end = 8.dp).heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(toggle.label, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Switch(checked = toggle.on, onCheckedChange = viewModel::onPaintFingerToggled)
                }
            }
        }
    }
}

@Composable
private fun RoundFloat(onClick: () -> Unit, enabled: Boolean, label: String, content: @Composable () -> Unit) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shadowElevation = 3.dp,
        modifier = Modifier.size(44.dp).semantics { contentDescription = label },
    ) {
        Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.material3.LocalContentColor provides MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.38f),
                content = content,
            )
        }
    }
}

/** The tools panel: phone = bottom card, tablet = full-height left sidebar with title row and legend. */
@Composable
private fun PaintPanel(state: PaintState, viewModel: EditorViewModel, tablet: Boolean, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(28.dp), color = colors.surfaceContainerLow, shadowElevation = 6.dp, modifier = modifier) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (tablet) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillTextButton(onClick = viewModel::onPaintCancel, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 10.dp)) {
                        Text(state.cancelLabel, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    }
                    TitleBlock(state = state, modifier = Modifier.weight(1f))
                    DoneButton(state = state, viewModel = viewModel)
                }
            }
            if (state.preparing) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 120.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                    Text(state.preparingText, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                }
            } else {
                PaintControls(state = state, viewModel = viewModel)
                if (tablet) Legend(state = state)
            }
        }
    }
}

@Composable
private fun PaintControls(state: PaintState, viewModel: EditorViewModel) {
    val colors = MaterialTheme.colorScheme
    // AC8: Supports | Seam, the tonal segmented pill (what to paint).
    Row(
        Modifier.fillMaxWidth().background(colors.surfaceContainerHigh, RoundedCornerShape(21.dp)).padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        state.modes.forEach { mode ->
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = 36.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(if (mode.selected) colors.surfaceContainerHighest else Color.Transparent)
                    .semantics { role = Role.RadioButton; selected = mode.selected }
                    .clickable { viewModel.onPaintModeSelected(mode.id) },
                contentAlignment = Alignment.Center,
            ) {
                Text(mode.label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = if (mode.selected) colors.onSurface else colors.onSurfaceVariant)
            }
        }
    }
    val slotRow = state.slotRow
    if (slotRow != null) {
        PaintSlotRow(row = slotRow, viewModel = viewModel)
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            state.brushes.forEach { brush -> BrushTile(brush = brush, onClick = { viewModel.onPaintBrushSelected(brush.id) }, modifier = Modifier.weight(1f)) }
        }
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        // AC35: icon-only Brush | Fill, the tonal pill.
        Row(Modifier.background(colors.surfaceContainerHigh, RoundedCornerShape(22.dp)).padding(3.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            state.tools.forEach { tool ->
                Box(
                    Modifier
                        .size(width = 40.dp, height = 38.dp)
                        .clip(RoundedCornerShape(19.dp))
                        .background(if (tool.selected) colors.surfaceContainerHighest else Color.Transparent)
                        .semantics { role = Role.RadioButton; selected = tool.selected; contentDescription = tool.label }
                        .clickable { viewModel.onPaintToolSelected(tool.id) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (tool.id == PaintTool.Fill) Icons.paintBucket else Icons.paintBrush,
                        contentDescription = null,
                        tint = if (tool.selected) colors.primary else colors.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(0.dp)) {
            Text(state.sliderLabel, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            if (state.fillSelected) {
                PaintSlider(
                    value = state.fillAngleDeg,
                    range = state.fillAngleMinDeg..state.fillAngleMaxDeg,
                    onChange = viewModel::onPaintFillAngleChanged,
                    label = state.sliderLabel,
                )
            } else {
                PaintSlider(
                    value = state.sizeMm,
                    range = state.sizeMinMm..state.sizeMaxMm,
                    onChange = viewModel::onPaintSizeChanged,
                    label = state.sliderLabel,
                )
            }
        }
        Text(
            if (state.fillSelected) state.fillAngleLabel else state.sizeLabel,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.End,
            modifier = Modifier.width(48.dp),
        )
    }
}

/** Slider with a 22 dp white thumb. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun PaintSlider(value: Int, range: IntRange, onChange: (Int) -> Unit, label: String) {
    val interaction = androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Slider(
        value = value.toFloat(),
        onValueChange = { onChange(it.roundToInt()) },
        valueRange = range.first.toFloat()..range.last.toFloat(),
        interactionSource = interaction,
        thumb = {
            androidx.compose.material3.SliderDefaults.Thumb(
                interactionSource = interaction,
                thumbSize = androidx.compose.ui.unit.DpSize(22.dp, 22.dp),
                colors = androidx.compose.material3.SliderDefaults.colors(thumbColor = Color.White),
                modifier = Modifier.shadow(3.dp, CircleShape),
            )
        },
        track = { sliderState ->
            androidx.compose.material3.SliderDefaults.Track(
                sliderState = sliderState,
                modifier = Modifier.height(4.dp),
                thumbTrackGapSize = 0.dp,
                trackInsideCornerSize = 0.dp,
                drawStopIndicator = null,
            )
        },
        modifier = Modifier.fillMaxWidth().height(24.dp).semantics { contentDescription = label },
    )
}

@Composable
private fun BrushTile(brush: PaintBrushOption, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = colors.surfaceContainerLowest,
        shadowElevation = 1.dp,
        modifier = modifier.semantics { role = Role.RadioButton; selected = brush.selected }
            .let { if (brush.selected) it.border(2.dp, colors.primary, RoundedCornerShape(16.dp)) else it },
    ) {
        Column(
            Modifier.heightIn(min = 64.dp).padding(horizontal = 4.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
        ) {
            SwatchBox(swatch = brush.swatch, size = 22.dp)
            Text(brush.label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 1)
        }
    }
}

/** AC10: "ON THIS MODEL" rows ("Painted" / "None") and the note under the controls of the tablet sidebar. */
@Composable
private fun Legend(state: PaintState) {
    val colors = MaterialTheme.colorScheme
    Text(state.legendTitle, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.5.sp, color = colors.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp, top = 6.dp))
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(colors.surfaceContainerLowest)) {
        state.legend.forEachIndexed { index, row ->
            LegendRow(row)
            if (index != state.legend.lastIndex) Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.outlineVariant))
        }
    }
}

@Composable
private fun LegendRow(row: PaintLegendRow) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(horizontal = 12.dp).alpha(if (row.dimmed) 0.45f else 1f),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (row.color != null) {
            Box(Modifier.size(18.dp).background(Color(row.color!!.toInt()), CircleShape).border(1.dp, appPalette.hairline(), CircleShape))
        } else {
            SwatchBox(swatch = row.swatch, size = 18.dp)
        }
        Text(row.label, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Text(row.value, fontSize = 13.sp, color = colors.onSurfaceVariant)
    }
}

/** A brush / legend swatch: Add #16A34A, Block #7C3AED hatched, Seam #0891B2, NoSeam #DB2777 hatched, Erase checker (AC8). */
@Composable
internal fun SwatchBox(swatch: PaintSwatch, size: Dp) {
    val shape = RoundedCornerShape(6.dp)
    Canvas(
        Modifier
            .size(size)
            .clip(shape)
            .border(1.dp, appPalette.hairline(), shape),
    ) {
        val w = this.size.width
        val h = this.size.height
        when (swatch) {
            PaintSwatch.Add -> drawRect(AddColor)
            PaintSwatch.Seam -> drawRect(SeamColor)
            PaintSwatch.Block -> hatched(color = BlockColor, reverse = false)
            PaintSwatch.NoSeam -> hatched(color = NoSeamColor, reverse = true)
            PaintSwatch.Erase -> {
                drawRect(Color.White)
                val cell = w / 3f
                for (i in 0 until 3) for (j in 0 until 3) if ((i + j) % 2 == 0) drawRect(Color(0xFFE5E5EA), topLeft = Offset(i * cell, j * cell), size = Size(cell, cell))
            }
        }
        drawRect(Color(0xB3FFFFFF), style = Stroke(width = 1.5.dp.toPx()), size = Size(w, h))
    }
}

/** 45 degree stripes, full and half colour (the canvas draws the blockers the same way). */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.hatched(color: Color, reverse: Boolean) {
    val w = size.width
    val h = size.height
    drawRect(color.copy(alpha = 0.5f))
    val step = 6.dp.toPx()
    val band = step / 2f
    var x = -h
    while (x < w + h) {
        val path = Path().apply {
            if (reverse) {
                moveTo(x, 0f); lineTo(x + band, 0f); lineTo(x + band + h, h); lineTo(x + h, h)
            } else {
                moveTo(x, h); lineTo(x + band, h); lineTo(x + band + h, 0f); lineTo(x + h, 0f)
            }
            close()
        }
        drawPath(path, color)
        x += step
    }
}
