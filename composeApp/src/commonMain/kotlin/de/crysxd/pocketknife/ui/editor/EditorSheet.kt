package de.crysxd.pocketknife.ui.editor

import de.crysxd.pocketknife.ui.theme.appPalette
import androidx.compose.animation.core.Animatable
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.delay
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.EaseIn
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.animation.togetherWith
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import de.crysxd.pocketknife.ui.theme.tabletBarWidth
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.crysxd.pocketknife.feature.editor.RowIcon
import de.crysxd.pocketknife.feature.editor.SheetRow
import de.crysxd.pocketknife.feature.editor.SheetState
import de.crysxd.pocketknife.feature.editor.Tab
import de.crysxd.pocketknife.feature.filaments.FilamentsState
import de.crysxd.pocketknife.feature.filaments.FilamentsViewModel
import de.crysxd.pocketknife.feature.prints.PrintsState
import de.crysxd.pocketknife.feature.prints.PrintsViewModel
import de.crysxd.pocketknife.ui.prints.PrintSheetContent
import de.crysxd.pocketknife.feature.printers.PrintersState
import de.crysxd.pocketknife.feature.printers.PrintersViewModel
import de.crysxd.pocketknife.ui.filaments.FilamentSheetContent
import de.crysxd.pocketknife.ui.printers.PrinterSheetContent
import de.crysxd.pocketknife.ui.theme.Icons
import de.crysxd.pocketknife.ui.theme.Shapes
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Full-screen panel behind the top bar and the chip row (chip-navigation AC5): the theme's sheet colour, no grabber, no detents, no
 * drag; lists scroll. Opens / closes with a fade and a slight rise; switching chips cross-fades the content only.
 * Mirror: iosApp/Editor/EditorSheet.swift
 */
@Composable
fun EditorSheet(
    sheet: SheetState?,
    printers: PrintersState,
    printersViewModel: PrintersViewModel,
    filaments: FilamentsState,
    filamentsViewModel: FilamentsViewModel,
    prints: PrintsState,
    printsViewModel: PrintsViewModel,
    layout: de.crysxd.pocketknife.core.WindowLayout,
    /** Content top, below the status bar (the top bar and its gap). */
    topInset: Dp,
    /** Content bottom: distance from the screen edge (chip row + gap, or the keyboard). */
    bottomInset: Dp,
    modifier: Modifier = Modifier,
) {
    // The sheet on screen: kept while it fades out.
    var shown by remember { mutableStateOf(sheet) }
    if (sheet != null) shown = sheet
    val open = sheet != null
    val progress by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (open) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.9f, stiffness = 500f),
        label = "sheet-open",
    )
    LaunchedEffect(open, progress) { if (!open && progress <= 0.001f) shown = null }
    val current = shown ?: return
    val rise = with(LocalDensity.current) { 24.dp.toPx() }
    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer {
                alpha = progress.coerceIn(0f, 1f)
                translationY = (1f - progress) * rise
            }
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            // Swallows touches meant for the canvas behind the panel.
            .clickable(enabled = open, indication = null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }) {},
    ) {
        androidx.compose.animation.AnimatedContent(
            targetState = current,
            contentKey = { it.tab },
            transitionSpec = { androidx.compose.animation.fadeIn(tween(200)) togetherWith androidx.compose.animation.fadeOut(tween(200)) },
            modifier = Modifier
                .align(Alignment.TopCenter)
                // Printer and Process scroll on under the chip row (it hides the rows, no clip); the filament card ends above it.
                .padding(top = topInset, bottom = if (current.tab == Tab.Filaments) bottomInset else 0.dp)
                .padding(horizontal = 8.dp)
                .tabletBarWidth(layout = layout)
                .fillMaxSize(),
            label = "sheet-content",
        ) { state ->
            when (state.tab) {
                Tab.Printer -> PrinterSheetContent(state = printers, viewModel = printersViewModel, onNaturalHeight = {}, showHeader = false, bottomSpace = bottomInset)
                Tab.Filaments -> FilamentSheetContent(state = filaments, viewModel = filamentsViewModel, onNaturalHeight = {}, showHeader = false)
                Tab.Settings -> PrintSheetContent(state = prints, viewModel = printsViewModel, onNaturalHeight = {}, showHeader = false, bottomSpace = bottomInset)
                else -> SheetContent(sheet = state, onNaturalHeight = {})
            }
        }
    }
}

@Composable
private fun SheetContent(sheet: SheetState, onNaturalHeight: (Int) -> Unit) {
    val density = LocalDensity.current
    var titleHeight by remember { mutableStateOf(0) }
    var rowsHeight by remember { mutableStateOf(0) }
    LaunchedEffect(titleHeight, rowsHeight) {
        if (titleHeight > 0 && rowsHeight > 0) onNaturalHeight(titleHeight + rowsHeight)
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Text(
            sheet.title,
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier
                .padding(start = 4.dp, top = 4.dp, bottom = 12.dp)
                .onSizeChanged { titleHeight = it.height + with(density) { 16.dp.roundToPx() } },
        )
        val scroll = rememberScrollState()
        SheetHairline(visible = scroll.value > 0, bleed = 16.dp)
        Column(
            Modifier
                .weight(1f, fill = false)
                .fillMaxWidth()
                .verticalScroll(scroll),
        ) {
            Column(Modifier.fillMaxWidth().onSizeChanged { rowsHeight = it.height }) {
                sheet.sectionTitle?.let {
                    Text(
                        it.uppercase(),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 16.dp, bottom = 8.dp),
                    )
                }
                sheet.rows.forEachIndexed { index, row ->
                    SheetRowItem(row = row, first = index == 0, last = index == sheet.rows.lastIndex)
                }
            }
            Box(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SheetRowItem(row: SheetRow, first: Boolean, last: Boolean) {
    val corner = 16.dp
    val shape = RoundedCornerShape(
        topStart = if (first) corner else 0.dp,
        topEnd = if (first) corner else 0.dp,
        bottomStart = if (last) corner else 0.dp,
        bottomEnd = if (last) corner else 0.dp,
    )
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .background(colors.surfaceContainerLowest, shape)
            .background(if (row.selected) colors.primary.copy(alpha = 0.12f) else Color.Transparent, shape),
    ) {
        Row(
            modifier = Modifier.heightIn(min = 60.dp).padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (row.icon) {
                RowIcon.Printer -> Box(
                    Modifier.size(36.dp).background(if (row.selected) colors.primary else colors.surfaceContainer, RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (row.selected) Icons.check else Icons.printer,
                        contentDescription = null,
                        tint = if (row.selected) colors.onPrimary else colors.onSurface,
                        modifier = Modifier.size(20.dp),
                    )
                }
                RowIcon.Color -> Box(
                    // Selected: accent ring with a gap to the swatch.
                    Modifier
                        .size(36.dp)
                        .then(if (row.selected) Modifier.border(BorderStroke(2.dp, colors.primary), CircleShape) else Modifier)
                        .padding(if (row.selected) 5.dp else 1.dp)
                        .background(Color(row.color ?: 0xFF888888), CircleShape)
                        .border(BorderStroke(1.dp, appPalette.hairline(0.15f)), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (row.selected) Icon(Icons.check, contentDescription = null, tint = Color.Black.copy(alpha = 0.75f), modifier = Modifier.size(16.dp))
                }
                RowIcon.None -> Unit
            }
            Column(Modifier.weight(1f)) {
                Text(row.title, fontSize = 16.sp, fontWeight = if (row.icon == RowIcon.None) FontWeight.Normal else FontWeight.Medium)
                row.subtitle?.let { Text(it, fontSize = 13.sp, color = colors.onSurfaceVariant) }
            }
            row.value?.let { Text(it, fontSize = 15.sp, color = colors.onSurfaceVariant) }
        }
        if (!last) Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.outlineVariant))
    }
}
