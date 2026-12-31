package de.crysxd.pocketknife.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import de.crysxd.pocketknife.ui.theme.PillTextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.settings.demo.DemoEditorViewModel
import de.crysxd.pocketknife.ui.theme.PocketKnifeTheme

/** Debug route: the settings editor over the demo schema (see [DemoEditorViewModel]). */
@Composable
fun DemoEditorScreen(viewModel: DemoEditorViewModel) {
    PocketKnifeTheme {
        val state by viewModel.state.collectAsState()
        if (state.closed) {
            Column(
                Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(Strings.EDIT_CLOSED_TITLE, style = MaterialTheme.typography.titleLarge)
                PillTextButton(onClick = viewModel::onReopen) { Text(Strings.EDIT_REOPEN) }
            }
        } else {
            SettingsEditorScreen(state = state, editor = viewModel.editor)
        }
    }
}
