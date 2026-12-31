package de.crysxd.pocketknife.ui.filaments

import de.crysxd.pocketknife.ui.theme.appPalette
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.delay
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.crysxd.pocketknife.feature.filaments.ActiveSlotRow
import de.crysxd.pocketknife.feature.filaments.FilamentsViewModel
import de.crysxd.pocketknife.feature.filaments.SettingsTabState
import de.crysxd.pocketknife.feature.filaments.SlotMenuState
import de.crysxd.pocketknife.feature.filaments.SlotRemovePickerState
import de.crysxd.pocketknife.feature.filaments.SlotPill
import de.crysxd.pocketknife.feature.filaments.SlotTrayState
import de.crysxd.pocketknife.feature.filaments.isLightArgb
import de.crysxd.pocketknife.ui.editor.SlotSwatch
import de.crysxd.pocketknife.ui.theme.Icons
import de.crysxd.pocketknife.ui.theme.ProBadge
import de.crysxd.pocketknife.ui.theme.ProBadgeSize

/** Tab change animation length (ms), same feel as iOS `.snappy`. */
internal const val TabAnimationMs = 250

/** Selection changes in the printer, filament and process sheets. */
internal const val SelectionAnimationMs = 250

/** A slot colour (0xAARRGGBB) as a Compose colour. */
internal fun slotColor(argb: Long): Color = Color(argb.toInt())

/**
 * Multi-color slot tray above the filament list (multi-color spec AC1-AC7). One slot: the single pill.
 * Several slots: a folder-tab strip, the active tab merges into the tinted panel with the slot row (the list below shares the tint,
 * FilamentSheet). The pill menu is a native popup. Stateless. Mirror: iosApp/Filaments/SlotTrayView.swift
 */
@Composable
internal fun SlotTray(tray: SlotTrayState, viewModel: FilamentsViewModel, modifier: Modifier = Modifier) {
    if (tray.tabs) {
        TabTray(tray = tray, viewModel = viewModel, modifier = modifier)
        return
    }
    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tray.pills.forEach { pill ->
                PillView(pill = pill, onTap = { viewModel.onSlotPillTapped(pill.index) })
            }
            tray.addLabel?.let { label ->
                AddButton(label = label, a11y = tray.addA11y, badge = tray.addBadge, onClick = viewModel::onAddSlotClicked)
            }
        }
        tray.active?.let { row -> ActiveRow(row = row, menu = tray.menu, removePicker = tray.removePicker, viewModel = viewModel) }
    }
}

/** Folder tabs: 40 dp; active = round top corners, the slot's tint; inactive = 40 dp round swatch with its number. The panel below carries the slot row. */
@Composable
private fun TabTray(tray: SlotTrayState, viewModel: FilamentsViewModel, modifier: Modifier) {
    // The panel's tint crossfades to the new slot's colour (~0.25 s); the last colour carries it while the tray has none.
    val tint by animateColorAsState(targetValue = tray.listTint?.let { slotColor(it) } ?: Color.Transparent, animationSpec = tween(TabAnimationMs), label = "tray-tint")
    // Layout only: where the active tab sits in the strip decides the panel's top corners and the tab's fillets.
    var stripLeft by remember { mutableStateOf(0f) }
    var stripWidth by remember { mutableStateOf(0f) }
    // Distance (px) of the active tab to the panel's edges. Fillet and panel corner shrink together at the same rate (t = gap / 28 dp):
    // their sum is the gap, so they never overlap; flush with the edge both are 0.
    val density = LocalDensity.current
    val far = with(density) { 28.dp.toPx() }
    var gapStart by remember { mutableStateOf(if (tray.panelSquareStart) 0f else far) }
    var gapEnd by remember { mutableStateOf(far) }
    val filletMax = with(density) { 12.dp.toPx() }
    val cornerMax = with(density) { 16.dp.toPx() }
    val tStart = minOf(1f, gapStart / far)
    val tEnd = minOf(1f, gapEnd / far)
    val filletStart = filletMax * tStart
    val filletEnd = filletMax * tEnd
    val cornerStart = with(density) { (cornerMax * tStart).toDp() }
    val cornerEnd = with(density) { (cornerMax * tEnd).toDp() }
    val scroll = rememberScrollState()
    // The active tab scrolls into view when it changes (animated, once its size animation has settled and its centre is measured).
    var measured by remember { mutableStateOf<Pair<Any?, Float>?>(null) }
    val currentKey: Any? = tray.pills.firstOrNull { it.active }?.index ?: if (tray.settingsTab?.active == true) "settings" else null
    val latestMeasured by rememberUpdatedState(measured)
    val latestStripWidth by rememberUpdatedState(stripWidth)
    LaunchedEffect(currentKey) {
        if (currentKey == null) return@LaunchedEffect
        delay(TabAnimationMs + 40L)
        val centre = latestMeasured?.takeIf { it.first == currentKey }?.second ?: return@LaunchedEffect
        scroll.animateScrollTo((centre - latestStripWidth / 2f).toInt().coerceIn(0, scroll.maxValue), tween(TabAnimationMs))
    }
    val hairline = MaterialTheme.colorScheme.outlineVariant
    Column(modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        // A tab cut off at the strip's edge gets a 0.5 dp hairline there (fades in with the overflow) so it does not clip in mid air:
        // transparent at the top, the separator colour over the tabs' height, transparent at the bottom.
        Box(
            Modifier.fillMaxWidth().drawWithContent {
                drawContent()
                val width = 0.5.dp.toPx()
                val brush = Brush.verticalGradient(0f to Color.Transparent, 0.3f to hairline, 0.7f to hairline, 1f to Color.Transparent)
                val start = minOf(1f, scroll.value / 8.dp.toPx())
                val end = minOf(1f, (scroll.maxValue - scroll.value) / 8.dp.toPx())
                if (start > 0f) drawRect(brush = brush, topLeft = Offset.Zero, size = Size(width, size.height), alpha = start)
                if (end > 0f) drawRect(brush = brush, topLeft = Offset(size.width - width, 0f), size = Size(width, size.height), alpha = end)
            },
        ) {
        Row(
            Modifier
                .fillMaxWidth()
                .onGloballyPositioned { stripLeft = it.positionInWindow().x; stripWidth = it.size.width.toFloat() }
                .horizontalScroll(scroll)
                .padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            tray.pills.forEach { pill ->
                TabView(
                    pill = pill,
                    onTap = { viewModel.onSlotPillTapped(pill.index) },
                    filletStart = if (pill.active) filletStart else 0f,
                    filletEnd = if (pill.active) filletEnd else 0f,
                    onPlaced = { left, right ->
                        gapStart = maxOf(0f, left - stripLeft)
                        gapEnd = maxOf(0f, stripLeft + stripWidth - right)
                        measured = pill.index to ((left + right) / 2f - stripLeft + scroll.value)
                    },
                )
            }
            if (tray.addLabel != null) {
                val colors = MaterialTheme.colorScheme
                // Same 26 dp circle as the slot number circles; the 48 dp box is the touch target, moved down 4 dp so its centre
                // is the 40 dp tabs' centre.
                Box(
                    Modifier
                        .offset(y = 4.dp)
                        .size(48.dp)
                        .semantics { contentDescription = tray.addA11y }
                        .clickable(role = Role.Button, onClick = viewModel::onAddSlotClicked),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.size(26.dp).border(BorderStroke(1.5.dp, colors.primary.copy(alpha = 0.35f)), CircleShape), contentAlignment = Alignment.Center) {
                        Icon(Icons.plus, contentDescription = null, tint = colors.primary, modifier = Modifier.size(14.dp))
                    }
                    tray.addBadge?.let { Box(Modifier.align(Alignment.TopEnd).padding(top = 2.dp)) { ProBadge(label = it, size = ProBadgeSize.Row) } }
                }
            }
            tray.settingsTab?.let { tab ->
                SettingsTabView(
                    tab = tab,
                    onTap = viewModel::onSettingsTabTapped,
                    filletStart = if (tab.active) filletStart else 0f,
                    filletEnd = if (tab.active) filletEnd else 0f,
                    onPlaced = { left, right ->
                        gapStart = maxOf(0f, left - stripLeft)
                        gapEnd = maxOf(0f, stripLeft + stripWidth - right)
                        measured = "settings" to ((left + right) / 2f - stripLeft + scroll.value)
                    },
                )
            }
        }
        }
        tray.active?.let { row ->
            Box(
                Modifier
                    .fillMaxWidth()
                    .background(tint, RoundedCornerShape(topStart = cornerStart, topEnd = cornerEnd))
                    .padding(start = 8.dp, end = 8.dp, top = 12.dp, bottom = 10.dp),
            ) {
                ActiveRow(row = row, menu = tray.menu, removePicker = tray.removePicker, viewModel = viewModel, onTint = true)
            }
        }
        // The settings tab is active: the panel's top edge (no slot row) so the tab and its fillets have something to merge into.
        if (tray.active == null && tray.settingsTab?.active == true) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .background(tint, RoundedCornerShape(topStart = cornerStart, topEnd = cornerEnd)),
            )
        }
    }
}

@Composable
private fun TabView(
    pill: SlotPill,
    onTap: () -> Unit,
    /** Fillet radii in px where the active tab meets the panel (0 = none). */
    filletStart: Float = 0f,
    filletEnd: Float = 0f,
    onPlaced: (left: Float, right: Float) -> Unit = { _, _ -> },
) {
    val colors = MaterialTheme.colorScheme
    TabShell(
        active = pill.active,
        tint = pill.tint,
        a11y = pill.a11y,
        onTap = onTap,
        filletStartTarget = filletStart,
        filletEndTarget = filletEnd,
        onPlaced = onPlaced,
    ) {
        val swatch = Modifier.size(26.dp).clip(CircleShape)
        val numberColor = if (!pill.empty && isLightArgb(pill.color)) Color.Black.copy(alpha = 0.8f) else Color.White
        if (pill.empty) {
            Box(swatch.border(BorderStroke(2.dp, colors.outline), CircleShape), contentAlignment = Alignment.Center) {
                Text(pill.number, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = colors.onSurfaceVariant)
            }
        } else {
            Box(swatch.background(slotColor(pill.color)).border(1.dp, colors.outlineVariant, CircleShape), contentAlignment = Alignment.Center) {
                Text(pill.number, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = numberColor)
            }
        }
        TabName(text = pill.name, maxWidth = 150.dp)
    }
}

/** The active tab's name: fades and grows in when the tab becomes active, fades and shrinks away when it stops (the last text carries the exit). */
@Composable
private fun TabName(text: String?, maxWidth: androidx.compose.ui.unit.Dp) {
    var last by remember { mutableStateOf(text) }
    if (text != null) last = text
    AnimatedVisibility(
        visible = text != null,
        enter = fadeIn(tween(TabAnimationMs)) + expandHorizontally(tween(TabAnimationMs)),
        exit = fadeOut(tween(TabAnimationMs)) + shrinkHorizontally(tween(TabAnimationMs)),
    ) {
        Text(last.orEmpty(), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 8.dp).widthIn(max = maxWidth))
    }
}

/** The "Multi color settings" tab (AC46): the slot tabs' geometry; a sliders icon, plus the label while active. */
@Composable
private fun SettingsTabView(
    tab: SettingsTabState,
    onTap: () -> Unit,
    filletStart: Float = 0f,
    filletEnd: Float = 0f,
    onPlaced: (left: Float, right: Float) -> Unit = { _, _ -> },
) {
    val colors = MaterialTheme.colorScheme
    TabShell(active = tab.active, tint = tab.tint, a11y = tab.a11y, onTap = onTap, filletStartTarget = filletStart, filletEndTarget = filletEnd, onPlaced = onPlaced) {
        Box(Modifier.size(26.dp), contentAlignment = Alignment.Center) {
            Icon(Icons.sliders, contentDescription = null, tint = colors.onSurface, modifier = Modifier.size(20.dp))
        }
        TabName(text = tab.label.takeIf { tab.active }, maxWidth = 190.dp)
    }
}

/** One folder tab, 40 dp: active = round top corners, [tint] and concave fillets where it meets the panel; inactive = 40 dp round. */
@Composable
private fun TabShell(
    active: Boolean,
    tint: Long?,
    a11y: String,
    onTap: () -> Unit,
    filletStartTarget: Float,
    filletEndTarget: Float,
    onPlaced: (left: Float, right: Float) -> Unit,
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
) {
    val filletStart by animateFloatAsState(targetValue = filletStartTarget, animationSpec = tween(TabAnimationMs), label = "fillet-start")
    val filletEnd by animateFloatAsState(targetValue = filletEndTarget, animationSpec = tween(TabAnimationMs), label = "fillet-end")
    val spec = tween<Float>(TabAnimationMs)
    val filletColor by animateColorAsState(targetValue = tint?.let { slotColor(it) } ?: Color.Transparent, animationSpec = tween(TabAnimationMs), label = "tab-tint")
    // Active and inactive are both 40 dp on the panel's top edge: selecting a tab only widens it (name), it never grows vertically;
    // the corners morph between round top corners and a full pill.
    val tabHeight = 40.dp
    val lift = 0.dp
    val bottomRadius by animateDpAsState(if (active) 0.dp else 20.dp, tween(TabAnimationMs), label = "tab-bottom")
    val topRadius by animateDpAsState(if (active) 16.dp else 20.dp, tween(TabAnimationMs), label = "tab-top")
    val tabAlpha by animateFloatAsState(if (active) 1f else 0.85f, spec, label = "tab-alpha")
    val shape = RoundedCornerShape(topStart = topRadius, topEnd = topRadius, bottomEnd = bottomRadius, bottomStart = bottomRadius)
    Row(
        Modifier
            .padding(bottom = lift)
            .height(tabHeight)
            .alpha(tabAlpha)
            .then(if (active) Modifier.onGloballyPositioned { onPlaced(it.positionInWindow().x, it.positionInWindow().x + it.size.width) } else Modifier)
            .then(
                if (filletStart > 0f || filletEnd > 0f) {
                    // Concave corners where the tab meets the panel (browser-tab style), up to 12 dp, shrinking towards the panel edge.
                    Modifier.drawBehind {
                        if (filletStart > 0f) {
                            val r = filletStart
                            val path = androidx.compose.ui.graphics.Path().apply {
                                moveTo(0f, size.height - r)
                                arcTo(androidx.compose.ui.geometry.Rect(-2 * r, size.height - 2 * r, 0f, size.height), 0f, 90f, false)
                                lineTo(0f, size.height)
                                close()
                            }
                            drawPath(path, filletColor)
                        }
                        if (filletEnd > 0f) {
                            val r = filletEnd
                            val path = androidx.compose.ui.graphics.Path().apply {
                                moveTo(size.width, size.height - r)
                                arcTo(androidx.compose.ui.geometry.Rect(size.width, size.height - 2 * r, size.width + 2 * r, size.height), 180f, -90f, false)
                                lineTo(size.width, size.height)
                                close()
                            }
                            drawPath(path, filletColor)
                        }
                    }
                } else {
                    Modifier
                },
            )
            .clip(shape)
            .background(filletColor)
            .semantics { contentDescription = a11y }
            .clickable(role = Role.RadioButton, onClick = onTap)
            .padding(start = 8.dp, end = animateDpAsState(if (active) 14.dp else 8.dp, tween(TabAnimationMs), label = "tab-end").value),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

@Composable
private fun PillView(pill: SlotPill, onTap: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(50)
    val dashed = pill.empty
    val outline = colors.outline
    Row(
        Modifier
            .height(40.dp)
            .clip(shape)
            .background(if (pill.active) colors.surfaceContainerLowest else colors.surfaceContainerHigh)
            .then(if (pill.active && !dashed) Modifier.border(BorderStroke(2.dp, colors.primary), shape) else Modifier)
            .then(
                if (dashed) {
                    Modifier.drawBehind {
                        drawRoundRect(
                            color = outline,
                            size = Size(size.width, size.height),
                            cornerRadius = CornerRadius(size.height / 2),
                            style = Stroke(width = 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))),
                        )
                    }
                } else {
                    Modifier
                },
            )
            .semantics { contentDescription = pill.a11y }
            .clickable(role = Role.RadioButton, onClick = onTap)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (!pill.empty) {
            Box(Modifier.size(20.dp).clip(CircleShape).background(slotColor(pill.color)).border(1.dp, colors.outlineVariant, CircleShape))
        }
        if (pill.number.isNotEmpty()) Text(pill.number, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        pill.name?.let {
            Text(it, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 130.dp))
        }
    }
}

@Composable
private fun AddButton(label: String, a11y: String, badge: String?, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .height(40.dp)
            .clip(RoundedCornerShape(50))
            .background(colors.surfaceContainerHigh)
            .semantics { contentDescription = a11y }
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(Icons.plus, contentDescription = null, tint = colors.primary, modifier = Modifier.size(16.dp))
        Text(label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = colors.primary, maxLines = 1)
        badge?.let { ProBadge(label = it, size = ProBadgeSize.Row) }
    }
}

@Composable
private fun ActiveRow(row: ActiveSlotRow, menu: SlotMenuState?, removePicker: SlotRemovePickerState?, viewModel: FilamentsViewModel, onTint: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
            Text(row.title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
        Box {
            TrayIconButton(description = row.colorA11y, enabled = true, onTint = onTint, onClick = viewModel::onActiveSlotColorClicked) {
                Box(Modifier.size(24.dp).clip(CircleShape).background(slotColor(row.color)).border(1.dp, colors.outlineVariant, CircleShape))
            }
            if (menu != null) SlotMenu(menu = menu, viewModel = viewModel)
        }
        TrayIconButton(description = row.moveLeftA11y, enabled = row.canMoveLeft, onTint = onTint, onClick = { viewModel.onActiveSlotMoved(-1) }) {
            Icon(Icons.chevronLeft, contentDescription = null, modifier = Modifier.size(20.dp))
        }
        TrayIconButton(description = row.moveRightA11y, enabled = row.canMoveRight, onTint = onTint, onClick = { viewModel.onActiveSlotMoved(1) }) {
            Icon(Icons.chevronRight, contentDescription = null, modifier = Modifier.size(20.dp))
        }
        Box {
            TrayIconButton(description = row.removeA11y, enabled = row.canRemove, onTint = onTint, onClick = viewModel::onActiveSlotRemoveClicked) {
                Icon(Icons.trash, contentDescription = null, tint = if (row.canRemove) colors.primary else colors.onSurface, modifier = Modifier.size(20.dp))
            }
            if (removePicker != null) SlotRemovePicker(picker = removePicker, viewModel = viewModel)
        }
    }
}

@Composable
private fun TrayIconButton(description: String, enabled: Boolean, onClick: () -> Unit, onTint: Boolean = false, content: @Composable () -> Unit) {
    Box(
        Modifier
            .size(40.dp)
            .clip(CircleShape)
            .then(if (onTint) Modifier.background(appPalette.card.copy(alpha = 0.8f)) else Modifier)
            .semantics { contentDescription = description }
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.alpha(if (enabled) 1f else 0.35f)) { content() }
    }
}

/** The colour menu of the active row's colour button (native popup): 8 colours, then "Use filament color" while the slot has its own. */
@Composable
private fun SlotMenu(menu: SlotMenuState, viewModel: FilamentsViewModel) {
    val colors = MaterialTheme.colorScheme
    DropdownMenu(expanded = true, onDismissRequest = viewModel::onSlotMenuDismissed) {
        Text(menu.title, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = colors.onSurfaceVariant, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 4.dp))
        Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            menu.colors.forEach { option ->
                Box(
                    Modifier
                        .size(32.dp)
                        .semantics { contentDescription = option.a11y }
                        .clickable(role = Role.Button) { viewModel.onSlotColorPicked(option.argb) },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier
                            .size(if (option.selected) 26.dp else 22.dp)
                            .clip(CircleShape)
                            .background(slotColor(option.argb))
                            .border(if (option.selected) BorderStroke(2.dp, colors.primary) else BorderStroke(1.dp, colors.outlineVariant), CircleShape),
                    )
                }
            }
        }
        menu.resetLabel?.let { label ->
            DropdownMenuItem(text = { Text(label) }, onClick = viewModel::onSlotColorReset)
        }
    }
}

/** The replacement picker of Remove on a used slot (AC6, native popup from the remove button): the other filled slots, then Cancel. */
@Composable
private fun SlotRemovePicker(picker: SlotRemovePickerState, viewModel: FilamentsViewModel) {
    val colors = MaterialTheme.colorScheme
    DropdownMenu(expanded = true, onDismissRequest = viewModel::onSlotRemovePickerDismissed) {
        Text(picker.title, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = colors.onSurfaceVariant, maxLines = 1, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 4.dp))
        picker.rows.forEach { row ->
            DropdownMenuItem(
                text = { Text(row.name.ifEmpty { "-" }, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 180.dp)) },
                leadingIcon = { SlotSwatch(colors = listOf(row.color), number = row.number, size = 26) },
                onClick = { viewModel.onSlotRemoveReplacementPicked(row.slot) },
            )
        }
        HorizontalDivider()
        DropdownMenuItem(text = { Text(picker.cancelLabel, fontSize = 15.sp) }, onClick = viewModel::onSlotRemovePickerDismissed)
    }
}
