package de.crysxd.pocketknife.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import de.crysxd.pocketknife.ui.theme.PillTextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.crysxd.pocketknife.feature.incoming.IncomingContentRouter
import de.crysxd.pocketknife.ui.projects.AnimatedUndoToast

/** App-level UI of the OS hand-off: the "Add to this project / New project / Cancel" dialog and the toast. State is Kotlin's. */
@Composable
internal fun IncomingOverlay(incoming: IncomingContentRouter, modifier: Modifier = Modifier) {
    val state by incoming.state.collectAsState()
    Box(modifier) {
        AnimatedUndoToast(
            toast = state.toast,
            fromTop = false,
            onAction = {},
            onExpired = incoming::onToastExpired,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 100.dp, start = 16.dp, end = 16.dp),
        )
        state.dialog?.let { dialog ->
            AlertDialog(
                onDismissRequest = incoming::onDialogCancelled,
                title = { Text(dialog.title) },
                text = { Text(dialog.message) },
                confirmButton = { PillTextButton(onClick = incoming::onDialogAddClicked) { Text(dialog.addLabel) } },
                dismissButton = {
                    Row {
                        PillTextButton(onClick = incoming::onDialogCancelled) { Text(dialog.cancelLabel) }
                        PillTextButton(onClick = incoming::onDialogNewProjectClicked) { Text(dialog.newProjectLabel) }
                    }
                },
            )
        }
    }
}
