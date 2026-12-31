package de.crysxd.pocketknife.ui.editor

import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import de.crysxd.pocketknife.ui.theme.AccentButton
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import de.crysxd.pocketknife.ui.theme.PillTextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.crysxd.pocketknife.feature.profileimport.AddMenuState
import de.crysxd.pocketknife.feature.sheet.SheetEmptyState
import de.crysxd.pocketknife.ui.profileimport.AddMenuButton

/**
 * Parts shared by the editor's Printer, Filaments and Settings sheets, so the three look and behave the same.
 * Mirror: iosApp/Editor/SheetCommon.swift
 */

/** Title + "+" menu row (same paddings in all three sheets; the sheet column adds 16 dp at the sides). */
@Composable
internal fun SheetTitleRow(
    title: String,
    addMenu: AddMenuState,
    addA11y: String,
    onAdd: () -> Unit,
    onImport: () -> Unit,
    modifier: Modifier = Modifier,
    /** Buttons before "+" (Filaments: search), each with its own end gap. */
    actions: @Composable () -> Unit = {},
) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(start = 4.dp, top = 4.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
        actions()
        AddMenuButton(menu = addMenu, description = addA11y, onAdd = onAdd, onImport = onImport)
    }
}

/**
 * Sidebar (chip-navigation AC17): rows scrolled under a section title fade out below it instead of ending at a hard edge.
 * [scrolled] is read while drawing; at rest nothing is faded.
 */
internal fun Modifier.fadeUnderTitle(scrolled: () -> Boolean): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        if (scrolled()) {
            val height = 20.dp.toPx()
            drawRect(
                brush = Brush.verticalGradient(colors = listOf(Color.Transparent, Color.Black), startY = 0f, endY = height),
                size = Size(width = size.width, height = height),
                blendMode = BlendMode.DstIn,
            )
        }
    }

/** The empty card: title, optional message, primary button (full height, never squeezed) and secondary text button. */
@Composable
internal fun SheetEmptyBox(empty: SheetEmptyState, onPrimary: () -> Unit, onSecondary: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .background(colors.surfaceContainerLowest, RoundedCornerShape(16.dp))
            // Bottom is smaller: the secondary text button has its own 8 dp of touch padding, so the visible gaps match (28 top and bottom).
            .padding(start = 24.dp, end = 24.dp, top = 28.dp, bottom = 17.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(empty.title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        empty.message?.let { Text(it, fontSize = 14.sp, color = colors.onSurfaceVariant, textAlign = TextAlign.Center) }
        AccentButton(onClick = onPrimary, modifier = Modifier.padding(top = 8.dp).heightIn(min = 48.dp)) {
            Text(empty.primaryLabel, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        }
        PillTextButton(onClick = onSecondary) { Text(empty.secondaryLabel, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
    }
}

/** Loading placeholder rows. */
@Composable
internal fun SheetSkeleton() {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        repeat(6) {
            Box(Modifier.fillMaxWidth().height(60.dp).background(colors.surfaceContainerHigh.copy(alpha = 0.6f), RoundedCornerShape(12.dp)))
        }
    }
}

/** Section title above a block of rows ("User presets" / "System presets"); [first] = no top gap. */
@Composable
internal fun SheetSectionHeader(title: String, first: Boolean) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = if (first) 4.dp else 20.dp, bottom = 6.dp),
    )
}

/**
 * Search field under a sheet title (filaments.md AC1b), opened by the search button next to "+"; focused when it appears. The add flow's
 * field (owns its text while typing; [resetKey] clears it). Mirror: iosApp/Editor/SheetCommon.swift `SheetSearchField`.
 */
@Composable
internal fun SheetSearchField(search: de.crysxd.pocketknife.feature.sheet.SheetSearchState, resetKey: Int, onChanged: (String) -> Unit, modifier: Modifier = Modifier, autoFocus: Boolean = true) {
    val focus = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
    if (autoFocus) androidx.compose.runtime.LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    var focused by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    Row(modifier, verticalAlignment = Alignment.Top) {
        Box(Modifier.weight(1f).onFocusChanged { focused = it.hasFocus }) {
            de.crysxd.pocketknife.ui.catalog.SearchField(
                query = search.query,
                placeholder = search.placeholder,
                resetKey = resetKey,
                onChange = onChanged,
                outerPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 8.dp),
                fieldColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                focusRequester = focus,
            )
        }
        // Round X while the keyboard is up (same as iOS): hides the keyboard, query and filter stay.
        androidx.compose.animation.AnimatedVisibility(visible = focused) {
            androidx.compose.material3.Surface(
                onClick = { focusManager.clearFocus() },
                shape = androidx.compose.foundation.shape.CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                modifier = Modifier.padding(start = 8.dp).size(48.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    androidx.compose.material3.Icon(
                        de.crysxd.pocketknife.ui.theme.Icons.close,
                        contentDescription = search.hideKeyboardLabel,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

/** "No filaments match your search." + Clear search, in place of the rows (filaments.md AC1b). */
@Composable
internal fun SheetNoResults(search: de.crysxd.pocketknife.feature.sheet.SheetSearchState, onClear: () -> Unit) {
    val text = search.noResults ?: return
    Column(Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        PillTextButton(onClick = onClear) { Text(search.clearLabel) }
    }
}

/** Round icon button next to "+" in a sheet title (search); filled with the accent while [selected]. */
@Composable
internal fun SheetIconButton(icon: androidx.compose.ui.graphics.vector.ImageVector, selected: Boolean, description: String, onClick: () -> Unit, inTopBar: Boolean = false) {
    // 8 dp gap to the "+" after it.
    val colors = MaterialTheme.colorScheme
    androidx.compose.material3.Surface(
        onClick = onClick,
        shape = androidx.compose.foundation.shape.CircleShape,
        // In the editor's top bar over the open sheet: a bare icon, like the other sheets' header buttons (chip-navigation AC6).
        color = if (selected) colors.primary else if (inTopBar) androidx.compose.ui.graphics.Color.Transparent else colors.surfaceContainerHigh,
        modifier = Modifier.padding(end = 8.dp).size(44.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            androidx.compose.material3.Icon(icon, contentDescription = description, modifier = Modifier.size(22.dp), tint = if (selected) colors.onPrimary else colors.onSurface)
        }
    }
}

/** Material type chips of the Filaments sheet (filaments.md AC1b), horizontally scrolling. Mirror: SheetCommon.swift `FilamentTypeChipsView`. */
@Composable
internal fun FilamentTypeChips(chips: List<de.crysxd.pocketknife.feature.filaments.FilamentTypeChip>, onPicked: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    androidx.compose.foundation.lazy.LazyRow(
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
    ) {
        items(chips.size, key = { chips[it].id }) { i ->
            val chip = chips[i]
            androidx.compose.material3.FilterChip(
                selected = chip.selected,
                onClick = { onPicked(chip.id) },
                label = { Text(chip.label) },
                colors = androidx.compose.material3.FilterChipDefaults.filterChipColors(containerColor = colors.surfaceContainerLowest),
            )
        }
    }
}

/** Profile names in the process and filament lists wrap up to this many lines, then end in an ellipsis; the row grows with them. */
internal const val NAME_MAX_LINES = 4
