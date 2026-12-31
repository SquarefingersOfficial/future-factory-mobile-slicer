package de.crysxd.pocketknife.ui.filaments

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import de.crysxd.pocketknife.ui.theme.PillTextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.crysxd.pocketknife.feature.catalog.CatalogAddState
import de.crysxd.pocketknife.feature.filaments.FilamentsViewModel
import de.crysxd.pocketknife.ui.catalog.CatalogAddActions
import de.crysxd.pocketknife.ui.catalog.CatalogAddList
import de.crysxd.pocketknife.ui.editor.BackEffect
import de.crysxd.pocketknife.ui.settings.SettingsIcons
import de.crysxd.pocketknife.ui.theme.Ubuntu

/**
 * Filament add flow, full-screen (filaments.md AC2, AC4): Cancel, title and the shared catalog list (feature/catalog): library filaments
 * compatible with the printer by vendor, the top "Custom" row and the Custom section last. One step. Stateless.
 * Mirror: iosApp/Filaments/FilamentAddView.swift
 */
@Composable
fun FilamentAddScreen(add: CatalogAddState, viewModel: FilamentsViewModel) {
    val colors = MaterialTheme.colorScheme
    BackEffect(enabled = true) { viewModel.onAddCancelled() }
    Box(Modifier.fillMaxSize().background(colors.surface), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.fillMaxSize().statusBarsPadding().widthIn(max = 720.dp)) {
            Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                PillTextButton(onClick = viewModel::onAddCancelled) {
                    Icon(SettingsIcons.close, contentDescription = null, modifier = Modifier.size(20.dp))
                    Text(add.cancelLabel, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 4.dp))
                }
            }
            Text(
                add.title,
                style = MaterialTheme.typography.headlineSmall.copy(fontFamily = Ubuntu, fontWeight = FontWeight.Bold, fontSize = 28.sp),
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp),
            )
            Box(Modifier.weight(1f).fillMaxWidth()) {
                CatalogAddList(
                    add = add,
                    actions = CatalogAddActions(
                        onSearch = viewModel::onSearchChanged,
                        onVendor = viewModel::onVendorPicked,
                        onScrolled = viewModel::onAddScrolled,
                        onRowsInView = viewModel::onRowsInView,
                        onCustom = viewModel::onCustomClicked,
                        onRowPicked = viewModel::onAddRowPicked,
                        onCustomPickerDismissed = viewModel::onCustomPickerDismissed,
                    ),
                    listState = rememberLazyListState(),
                    chipsState = rememberLazyListState(),
                )
            }
        }
    }
}
