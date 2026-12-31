package de.crysxd.pocketknife.ui.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.crysxd.pocketknife.feature.editor.EditorViewModel
import de.crysxd.pocketknife.feature.editor.Tab
import de.crysxd.pocketknife.ui.profileimport.AddMenuButton
import de.crysxd.pocketknife.ui.theme.Icons

/**
 * Chip navigation AC6: the open sheet's title, in place of the plate dropdown. Same text and font the sheet's own title row used.
 * Mirror: iosApp/Editor/EditorSheetTopBar.swift
 */
@Composable
internal fun SheetTopTitle(tab: Tab, viewModel: EditorViewModel) {
    val printers by viewModel.printers.state.collectAsState()
    val filaments by viewModel.filaments.state.collectAsState()
    val prints by viewModel.prints.state.collectAsState()
    val title = when (tab) {
        Tab.Printer -> printers.title
        Tab.Filaments -> filaments.title
        Tab.Settings -> prints.title
        else -> ""
    }
    Text(title, style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** Chip navigation AC6: the open sheet's header buttons (Filaments: search + add menu), at the right end of the top bar. */
@Composable
internal fun SheetTopButtons(tab: Tab, viewModel: EditorViewModel) {
    val printers by viewModel.printers.state.collectAsState()
    val filaments by viewModel.filaments.state.collectAsState()
    val prints by viewModel.prints.state.collectAsState()
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End) {
        when (tab) {
            Tab.Printer -> AddMenuButton(
                menu = printers.addMenu,
                description = printers.addA11y,
                onAdd = viewModel.printers::onAddClicked,
                onImport = viewModel.printers::onImportClicked,
                inTopBar = true,
            )
            Tab.Filaments -> {
                if (filaments.loaded && filaments.empty == null && filaments.settings == null) {
                    SheetIconButton(
                        icon = Icons.search,
                        selected = filaments.searchOpen,
                        description = filaments.searchA11y,
                        onClick = viewModel.filaments::onSearchClicked,
                        inTopBar = true,
                    )
                }
                AddMenuButton(
                    menu = filaments.addMenu,
                    description = filaments.addA11y,
                    onAdd = viewModel.filaments::onAddClicked,
                    onImport = viewModel.filaments::onImportClicked,
                    inTopBar = true,
                )
            }
            Tab.Settings -> AddMenuButton(
                menu = prints.addMenu,
                description = prints.addA11y,
                onAdd = viewModel.prints::onAddClicked,
                onImport = viewModel.prints::onImportClicked,
                inTopBar = true,
            )
            else -> Unit
        }
    }
}
