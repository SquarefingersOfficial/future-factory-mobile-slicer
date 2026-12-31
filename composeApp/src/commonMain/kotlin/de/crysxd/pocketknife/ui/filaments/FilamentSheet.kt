package de.crysxd.pocketknife.ui.filaments

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.border
import androidx.compose.foundation.BorderStroke
import de.crysxd.pocketknife.ui.editor.SheetSectionHeader
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import de.crysxd.pocketknife.ui.editor.NAME_MAX_LINES
import de.crysxd.pocketknife.ui.editor.SheetHairline
import de.crysxd.pocketknife.ui.editor.SheetEmptyBox
import de.crysxd.pocketknife.ui.editor.SheetSkeleton
import de.crysxd.pocketknife.ui.editor.SheetTitleRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import de.crysxd.pocketknife.ui.profileimport.AddMenuButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.crysxd.pocketknife.feature.filaments.FilamentRow
import de.crysxd.pocketknife.feature.filaments.FilamentTag
import de.crysxd.pocketknife.feature.filaments.FilamentsState
import de.crysxd.pocketknife.feature.filaments.FilamentsViewModel
import de.crysxd.pocketknife.ui.settings.Swatch
import de.crysxd.pocketknife.ui.theme.Icons

/**
 * Filaments tab content of the editor sheet (filaments.md AC1, AC1b): title + add button, search field, the user's filaments (row = colour dot, name, tag,
 * subtitle, check, pencil, "..." menu), skeleton while loading, empty state. The library is reached through "+" (FilamentAddScreen).
 * Stateless. Mirror: iosApp/Filaments/FilamentSheetView.swift
 */
@Composable
fun FilamentSheetContent(
    state: FilamentsState,
    viewModel: FilamentsViewModel,
    onNaturalHeight: (Int) -> Unit,
    /** False: the title, search and add buttons live in the editor's top bar (chip-navigation AC6). */
    showHeader: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    val density = androidx.compose.ui.platform.LocalDensity.current
    var titleHeight by remember { mutableStateOf(0) }
    var emptyHeight by remember { mutableStateOf(0) }
    var resetKey by remember { mutableStateOf(0) }
    // Only the empty card is wrapped by the sheet (the detent is a third of the screen otherwise).
    androidx.compose.runtime.LaunchedEffect(titleHeight, emptyHeight) {
        if (titleHeight > 0 && emptyHeight > 0) onNaturalHeight(titleHeight + emptyHeight)
    }
    Column(Modifier.fillMaxSize()) {
        if (showHeader) SheetTitleRow(
            title = state.title,
            addMenu = state.addMenu,
            addA11y = state.addA11y,
            onAdd = viewModel::onAddClicked,
            onImport = viewModel::onImportClicked,
            modifier = Modifier
                .padding(horizontal = 16.dp)
                .onSizeChanged { titleHeight = it.height },
            actions = {
                if (state.loaded && state.empty == null && state.settings == null) {
                    de.crysxd.pocketknife.ui.editor.SheetIconButton(
                        icon = de.crysxd.pocketknife.ui.theme.Icons.search,
                        selected = state.searchOpen,
                        description = state.searchA11y,
                        onClick = viewModel::onSearchClicked,
                    )
                }
            },
        )
        // AC1b: material type chips under the title, fixed above the list (the search field is the first thing in the list panel).
        if (state.typeChips.isNotEmpty()) {
            de.crysxd.pocketknife.ui.editor.FilamentTypeChips(chips = state.typeChips, onPicked = viewModel::onTypeChipPicked)
        }
        if (state.loaded) state.tray?.let { SlotTray(tray = it, viewModel = viewModel, modifier = Modifier.padding(bottom = if (it.tabs) 0.dp else 8.dp)) }
        val listState = rememberLazyListState()
        // Not in the editor panel: there the rows are clipped inside the tinted card (no hairline wanted).
        if (showHeader) SheetHairline(visible = listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0)
        if (state.resolving) {
            Text(
                state.resolvingText,
                fontSize = 12.sp,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
            )
        }
        // Multi-color AC3: with several slots the list is the tinted panel under the active tab (8 dp side margin, round bottom corners).
        // The panel's tint crossfades to the new slot's colour; the content fades in when the active tab changes (tab animation, ~0.25 s).
        val tintTarget = state.tray?.listTint?.let { slotColor(it) }
        var lastTint by remember { mutableStateOf(tintTarget) }
        if (tintTarget != null) lastTint = tintTarget
        val animatedTint by androidx.compose.animation.animateColorAsState(targetValue = tintTarget ?: lastTint ?: Color.Transparent, animationSpec = androidx.compose.animation.core.tween(TabAnimationMs), label = "panel-tint")
        val tint = if (tintTarget != null) animatedTint else null
        val tabKey: Any? = state.tray?.pills?.firstOrNull { it.active }?.index ?: if (state.settings != null) "settings" else null
        val contentFade = remember { androidx.compose.animation.core.Animatable(1f) }
        var shownKey by remember { mutableStateOf(tabKey) }
        androidx.compose.runtime.LaunchedEffect(tabKey) {
            if (shownKey != tabKey) {
                shownKey = tabKey
                contentFade.snapTo(0f)
                contentFade.animateTo(1f, androidx.compose.animation.core.tween(TabAnimationMs))
            }
        }
        val fadeModifier = Modifier.graphicsLayer { alpha = contentFade.value }
        val panel = if (tint != null) {
            // Concentric with the sheet (28 dp) at the 8 dp inset: 20 dp.
            // No slot row and no settings tab above (one slot): the panel's own top edge meets the tab strip, so it rounds its top end
            // (the tray's 16 dp panel corner); the single tab sits at the start, flush with the square top start.
            val roundTop = state.tray?.let { it.active == null && it.settingsTab?.active != true } == true
            val concentric = RoundedCornerShape(topEnd = if (roundTop) 16.dp else 0.dp, bottomStart = 20.dp, bottomEnd = 20.dp)
            Modifier.padding(start = 8.dp, end = 8.dp, bottom = 8.dp).background(tint, concentric).clip(concentric)
        } else {
            Modifier
        }.then(fadeModifier)
        // The touch ripple in the tinted panel takes the slot's colour (the tab colour), not the theme's grey.
        val panelRipple = tint?.let { androidx.compose.material3.RippleConfiguration(color = it.copy(alpha = 1f)) } ?: androidx.compose.material3.LocalRippleConfiguration.current
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalRippleConfiguration provides panelRipple) {
        val settings = state.settings
        if (settings != null) {
            // Multi color settings tab (AC46): the panel shows the settings instead of the slot's list.
            Column(Modifier.weight(1f).fillMaxWidth().then(panel)) { MultiColorSettingsPanel(settings = settings, viewModel = viewModel) }
        } else
        Column(Modifier.weight(1f).fillMaxWidth().then(panel)) {
        // Search field at the top of the panel, directly under the slot row, inside the tint; expands from the top.
        var shownSearch by remember { mutableStateOf(state.search) }
        if (state.search != null) shownSearch = state.search
        androidx.compose.animation.AnimatedVisibility(
            visible = state.search != null,
            enter = androidx.compose.animation.expandVertically(expandFrom = Alignment.Top) + androidx.compose.animation.fadeIn(),
            exit = androidx.compose.animation.shrinkVertically(shrinkTowards = Alignment.Top) + androidx.compose.animation.fadeOut(),
        ) {
            shownSearch?.let { search ->
                de.crysxd.pocketknife.ui.editor.SheetSearchField(
                    search = search,
                    resetKey = resetKey,
                    onChanged = viewModel::onSheetSearchChanged,
                    modifier = Modifier.padding(horizontal = if (tint != null) 8.dp else 16.dp).padding(top = if (tint != null) 2.dp else 0.dp),
                )
            }
        }
        // Tinted card: the rows are clipped 8 dp inside it on every side, corners concentric to the card's (20 - 8), so they keep the
        // same distance to all its edges and corners while scrolling (chip-navigation AC5).
        val innerClip = if (tint != null) {
            Modifier.padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 8.dp).clip(RoundedCornerShape(12.dp))
        } else {
            Modifier
        }
        Box(Modifier.weight(1f).fillMaxWidth().then(innerClip)) {
            when {
                !state.loaded -> Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) { SheetSkeleton() }
                state.empty != null -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                  Column(Modifier.onSizeChanged { emptyHeight = it.height }) {
                    // Scrolls instead of compressing at the small detent.
                    SheetEmptyBox(empty = state.empty!!, onPrimary = viewModel::onAddClicked, onSecondary = viewModel::onImportHelpClicked)
                  }
                    // Empty: the sheet wraps the card, bottom gap = side gap (16 dp).
                }
                else -> LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(horizontal = if (tint != null) 0.dp else 16.dp)) {
                    state.search?.let { search ->
                        item(key = "noResults") {
                            de.crysxd.pocketknife.ui.editor.SheetNoResults(search = search, onClear = { resetKey++; viewModel.onSheetSearchChanged("") })
                        }
                    }
                    state.sections.forEachIndexed { index, section ->
                        item(key = "section:${section.id}") { SheetSectionHeader(title = section.title, first = index == 0) }
                        items(section.rows, key = { it.id }) { row ->
                            FilamentRowItem(row = row, first = row === section.rows.first(), last = row === section.rows.last(), onPick = { viewModel.onFilamentPicked(row.id) }, viewModel = viewModel)
                        }
                    }
                    item { Box(Modifier.height(24.dp)) }
                }
            }
        }
        }
        }
    }
}

/** One filament row. [viewModel] null = a plain picker row without the pencil and "..." menu (the paint workspace's Add slot sheet). */
@Composable
internal fun FilamentRowItem(row: FilamentRow, first: Boolean, last: Boolean, onPick: () -> Unit, viewModel: FilamentsViewModel?, showSelection: Boolean = true) {
    val selected = row.selected && showSelection
    val colors = MaterialTheme.colorScheme
    val corner = 16.dp
    val shape = RoundedCornerShape(
        topStart = if (first) corner else 0.dp,
        topEnd = if (first) corner else 0.dp,
        bottomStart = if (last) corner else 0.dp,
        bottomEnd = if (last) corner else 0.dp,
    )
    val tint by animateColorAsState(
        targetValue = colors.primary.copy(alpha = if (selected) 0.12f else 0f),
        animationSpec = tween(SelectionAnimationMs),
        label = "row-tint",
    )
    val ring by animateColorAsState(targetValue = if (selected) colors.primary else colors.primary.copy(alpha = 0f), animationSpec = tween(SelectionAnimationMs), label = "swatch-ring")
    val swatchSize by androidx.compose.animation.core.animateDpAsState(targetValue = if (selected) 24.dp else 28.dp, animationSpec = tween(SelectionAnimationMs), label = "swatch-size")
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.surfaceContainerLowest)
            .background(tint),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 60.dp)
                .clickable(role = Role.Button, onClick = onPick)
                .padding(start = 16.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Selection on the left: accent ring around the swatch, check inside.
            Box(
                Modifier.size(34.dp).border(BorderStroke(2.dp, ring), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Swatch(hex = row.colourHex, size = swatchSize)
                androidx.compose.animation.AnimatedVisibility(visible = selected, enter = fadeIn(tween(SelectionAnimationMs)), exit = fadeOut(tween(SelectionAnimationMs))) {
                    Icon(Icons.check, contentDescription = null, tint = if (row.checkDark) Color.Black.copy(alpha = 0.75f) else Color.White, modifier = Modifier.size(14.dp))
                }
            }
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        row.name,
                        fontSize = 16.sp,
                        lineHeight = 20.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = NAME_MAX_LINES,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    row.tagLabel?.let { label ->
                        Text(
                            label,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (row.tag == FilamentTag.Edited) colors.onErrorContainer else colors.onSurfaceVariant,
                            modifier = Modifier
                                .background(if (row.tag == FilamentTag.Edited) colors.errorContainer else colors.surfaceContainerHigh, RoundedCornerShape(50))
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.slotBadges.forEach { badge -> SlotBadgeView(badge) }
                    row.slotBadgesMore?.let { Text(it, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = colors.onSurfaceVariant, maxLines = 1) }
                    Text(row.subtitle, fontSize = 12.sp, lineHeight = 15.sp, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                }
            }
            // One trailing action group, like the printer sheet.
            if (viewModel != null) Row(verticalAlignment = Alignment.CenterVertically) {
                AnimatedVisibility(
                    visible = row.canEdit,
                    enter = fadeIn(tween(SelectionAnimationMs)) + expandHorizontally(tween(SelectionAnimationMs)),
                    exit = fadeOut(tween(SelectionAnimationMs)) + shrinkHorizontally(tween(SelectionAnimationMs)),
                ) { RowIconButton(icon = Icons.pencil, description = row.editA11y, tint = colors.primary) { viewModel.onEditClicked(row.id) } }
                Box {
                    // The popup is a native widget (open / closed is its own transient state); the items are `row.menuItems`.
                    var menuOpen by remember { mutableStateOf(false) }
                    RowIconButton(icon = Icons.more, description = row.menuA11y, tint = colors.onSurfaceVariant) { menuOpen = true }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        row.menuItems.forEach { item ->
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text(item.label, color = Color.Unspecified)
                                        item.hint?.let { if (!item.enabled) Text(it, fontSize = 12.sp, color = colors.onSurfaceVariant) }
                                    }
                                },
                                enabled = item.enabled,
                                onClick = {
                                    menuOpen = false
                                    viewModel.onMenuActionPicked(id = row.id, action = item.action)
                                },
                            )
                        }
                    }
                }
            } else Spacer(Modifier.size(12.dp))
        }
        if (!last) Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.outlineVariant))
    }
}

@Composable
private fun RowIconButton(icon: ImageVector, description: String, tint: Color, onClick: () -> Unit) {
    Box(
        Modifier.size(36.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = description, tint = tint, modifier = Modifier.size(20.dp))
    }
}

/** The number of a slot that uses the row's filament, in the slot's colour. */
@Composable
private fun SlotBadgeView(badge: de.crysxd.pocketknife.feature.filaments.SlotBadge) {
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier
            .size(18.dp)
            .clip(CircleShape)
            .background(slotColor(badge.color))
            .border(if (badge.active) BorderStroke(2.dp, colors.primary) else BorderStroke(1.dp, colors.outlineVariant), CircleShape)
            .semantics { contentDescription = badge.a11y },
        contentAlignment = Alignment.Center,
    ) {
        val light = de.crysxd.pocketknife.feature.filaments.isLightArgb(badge.color)
        Text(badge.number, style = de.crysxd.pocketknife.ui.theme.centeredLabelStyle(10.sp), color = if (light) Color.Black.copy(alpha = 0.8f) else Color.White)
    }
}
