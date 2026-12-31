package de.crysxd.pocketknife.ui.catalog

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import de.crysxd.pocketknife.ui.theme.PillTextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.crysxd.pocketknife.feature.catalog.CatalogAddState
import de.crysxd.pocketknife.feature.catalog.GENERIC_ROW_ID
import de.crysxd.pocketknife.ui.settings.SettingsIcons
import de.crysxd.pocketknife.ui.theme.Icons
import kotlinx.coroutines.flow.filterNotNull

/** Intents of the catalog list; both add flows wire them to their view model. */
class CatalogAddActions(
    val onSearch: (String) -> Unit,
    val onVendor: (String) -> Unit,
    val onScrolled: () -> Unit,
    val onRowsInView: (List<String>) -> Unit,
    val onCustom: () -> Unit,
    val onRowPicked: (String) -> Unit,
    val onCustomPickerDismissed: () -> Unit = {},
)

/**
 * The catalog add list (printer add step 1, filament add flow): search, vendor jump-bar chips that follow the scroll position, one scrolling
 * list (top "Custom" row, plain vendor headers, Custom section last). Stateless; scroll states are hoisted by the caller.
 * Mirror: iosApp/iosApp/Catalog/CatalogAddListView.swift
 */
@Composable
fun CatalogAddList(add: CatalogAddState, actions: CatalogAddActions, listState: LazyListState, chipsState: LazyListState) {
    val colors = MaterialTheme.colorScheme
    // Row keys in list order (index 0 = generic row): jump targets and scroll reports are keys.
    val keys = remember(add.groups) {
        buildList {
            add(GENERIC_ROW_ID)
            add.groups.forEach { g ->
                add(g.headerId)
                g.models.forEach { add(it.id) }
            }
        }
    }
    // Scroll report: the topmost visible row decides the selected chip (the view model ignores it while a jump is pending).
    LaunchedEffect(listState, add.loading) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.firstOrNull()?.key as? String }
            .filterNotNull()
            .collect { actions.onRowsInView(listOf(it)) }
    }
    // Jump (chip tap, search): animate, then acknowledge.
    LaunchedEffect(add.scrollToRowId, keys) {
        val target = add.scrollToRowId ?: return@LaunchedEffect
        val index = keys.indexOf(target)
        if (index >= 0) listState.animateScrollToItem(index)
        actions.onScrolled()
    }
    // The selected chip stays visible (centred), animated.
    val selectedChip = add.vendorChips.indexOfFirst { it.selected }
    // The chip state is hoisted (outlives this composition): its layout info is stale when step 1 comes back, so the first run jumps.
    var chipsPlaced by remember { mutableStateOf(false) }
    LaunchedEffect(selectedChip) {
        if (selectedChip < 0) return@LaunchedEffect
        if (!chipsPlaced) {
            chipsPlaced = true
            chipsState.scrollToItem(selectedChip)
            return@LaunchedEffect
        }
        val info = chipsState.layoutInfo
        val item = info.visibleItemsInfo.firstOrNull { it.index == selectedChip }
        val viewportCentre = (info.viewportStartOffset + info.viewportEndOffset) / 2
        if (item != null) chipsState.animateScrollBy((item.offset + item.size / 2 - viewportCentre).toFloat())
        else chipsState.animateScrollToItem(selectedChip)
    }
    add.customPicker?.let { CustomPickerSheet(picker = it, actions = actions) }
    Column(Modifier.fillMaxSize()) {
        var resetKey by remember { mutableStateOf(0) }
        SearchField(query = add.query, placeholder = add.searchPlaceholder, resetKey = resetKey, onChange = actions.onSearch)
        if (add.vendorChips.isNotEmpty()) {
            LazyRow(
                state = chipsState,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(bottom = 8.dp),
            ) {
                items(add.vendorChips, key = { it.id }) { chip ->
                    // Selection colours crossfade (FilterChip animates its container and label colours).
                    FilterChip(selected = chip.selected, onClick = { actions.onVendor(chip.id) }, label = { Text(chip.label) })
                }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(Modifier.fillMaxSize(), state = listState) {
                item(key = GENERIC_ROW_ID) {
                    // Without the top Custom row the item stays as a small top spacer: the scroll report needs a visible item for "All".
                    if (!add.showCustomRow) Spacer(Modifier.height(4.dp)) else Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(colors.surfaceContainerLowest)
                            .clickable(role = Role.Button) { actions.onCustom() }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(Modifier.size(36.dp).background(colors.primary, RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                            Icon(Icons.plus, contentDescription = null, tint = colors.onPrimary, modifier = Modifier.size(20.dp))
                        }
                        Column(Modifier.weight(1f)) {
                            Text(add.customTitle, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                            Text(add.customSubtitle, fontSize = 13.sp, color = colors.onSurfaceVariant)
                        }
                    }
                }
                when {
                    add.loading -> item { Box(Modifier.padding(top = 8.dp)) { Skeleton() } }
                    add.error != null -> item { Text(add.error!!, color = colors.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(24.dp)) }
                    add.noResults != null -> item {
                        Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(add.noResults!!, color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
                            PillTextButton(onClick = { resetKey++; actions.onSearch("") }) { Text(add.clearSearchLabel) }
                        }
                    }
                    else -> add.groups.forEach { group ->
                        // A normal item: headers scroll with the list (chips are the jump bar).
                        item(key = group.headerId) {
                            Text(
                                group.header,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.onSurfaceVariant,
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 8.dp),
                            )
                        }
                        items(group.models, key = { it.id }) { model ->
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp)
                                    .background(colors.surfaceContainerLowest)
                                    .clickable(role = Role.Button) { actions.onRowPicked(model.id) },
                            ) {
                                Column(Modifier.heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.Center) {
                                    Text(model.title, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (model.subtitle.isNotEmpty()) Text(model.subtitle, fontSize = 13.sp, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.outlineVariant))
                            }
                        }
                    }
                }
                item { Box(Modifier.navigationBarsPadding().height(24.dp)) }
            }
        }
    }
}

/**
 * The Custom sheet (top "Custom" row with several options): the options as hairline-separated rows; a tap answers with the normal row-pick
 * intent, swipe / scrim / back dismiss. Mirror: iosApp/iosApp/Catalog/CatalogAddListView.swift `CustomPickerSheet`.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun CustomPickerSheet(picker: de.crysxd.pocketknife.feature.catalog.CustomPickerState, actions: CatalogAddActions) {
    val colors = MaterialTheme.colorScheme
    de.crysxd.pocketknife.ui.theme.AppBottomSheet(
        onDismissRequest = actions.onCustomPickerDismissed,
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = false),
        containerColor = colors.surfaceContainerLow,
    ) {
        Text(picker.title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
        LazyColumn(Modifier.fillMaxWidth()) {
            items(picker.rows, key = { it.id }) { row ->
                Column(Modifier.fillMaxWidth().clickable(role = Role.Button) { actions.onRowPicked(row.id) }) {
                    Column(Modifier.heightIn(min = 56.dp).padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.Center) {
                        Text(row.title, fontSize = 16.sp)
                        if (row.subtitle.isNotEmpty()) Text(row.subtitle, fontSize = 13.sp, color = colors.onSurfaceVariant)
                    }
                    Box(Modifier.padding(horizontal = 24.dp).fillMaxWidth().height(0.5.dp).background(colors.outlineVariant))
                }
            }
            item { Box(Modifier.navigationBarsPadding().height(16.dp)) }
        }
    }
}

@Composable
internal fun SearchField(
    query: String,
    placeholder: String,
    resetKey: Int,
    onChange: (String) -> Unit,
    outerPadding: androidx.compose.foundation.layout.PaddingValues = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 8.dp),
    fieldColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    focusRequester: androidx.compose.ui.focus.FocusRequester? = null,
) {
    val colors = MaterialTheme.colorScheme
    val focus = LocalFocusManager.current
    // The field owns its text while typing (state echoes would drop characters of fast typing); only [resetKey] clears it from outside.
    var value by remember { mutableStateOf(TextFieldValue(query)) }
    LaunchedEffect(resetKey) { if (resetKey > 0) value = TextFieldValue("") }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(outerPadding)
            .height(48.dp)
            .background(fieldColor, RoundedCornerShape(24.dp))
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.search, contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(20.dp))
        Box(Modifier.weight(1f)) {
            if (value.text.isEmpty()) Text(placeholder, color = colors.onSurfaceVariant, fontSize = 16.sp)
            BasicTextField(
                value = value,
                onValueChange = {
                    value = it
                    onChange(it.text)
                },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
                cursorBrush = SolidColor(colors.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                modifier = Modifier.fillMaxWidth().let { m -> focusRequester?.let { m.focusRequester(it) } ?: m },
            )
        }
        if (value.text.isNotEmpty()) {
            Icon(
                SettingsIcons.close,
                contentDescription = null,
                tint = colors.onSurfaceVariant,
                modifier = Modifier.size(20.dp).clickable {
                    value = TextFieldValue("")
                    onChange("")
                },
            )
        }
    }
}

@Composable
private fun Skeleton() {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        repeat(6) {
            Box(Modifier.fillMaxWidth().height(52.dp).background(colors.surfaceContainerHigh.copy(alpha = 0.6f), RoundedCornerShape(12.dp)))
        }
    }
}

