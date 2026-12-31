package de.crysxd.pocketknife.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import de.crysxd.pocketknife.ui.theme.PillTextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.crysxd.pocketknife.feature.project.SwitchAction
import de.crysxd.pocketknife.settings.editor.EditState
import de.crysxd.pocketknife.settings.editor.SettingsEditor

/** Prompt, option picker (always a sheet; searchable adds a search field) and help sheet; each renders nothing while its state is null. */
@Composable
internal fun Dialogs(state: EditState, editor: SettingsEditor) {
    // Multi-value resets list what resets in the changes sheet (Reset / Cancel), the other prompts are plain dialogs.
    state.prompt?.sheet?.let { sheet ->
        ChangesSheet(prompt = sheet, onPicked = { if (it == SwitchAction.Discard) editor.onPromptConfirmed() else editor.onPromptDismissed() })
    }
    state.prompt?.takeIf { it.sheet == null }?.let { prompt ->
        EditorDialog(
            onDismissRequest = editor::onPromptDismissed,
            title = { Text(prompt.title) },
            text = { Text(prompt.message) },
            dismissButton = { PillTextButton(onClick = editor::onPromptDismissed) { Text(prompt.cancel, fontWeight = FontWeight.Bold) } },
            confirmButton = {
                PillTextButton(
                    onClick = editor::onPromptConfirmed,
                    color = MaterialTheme.colorScheme.primary,
                ) {
                    Text(
                        text = prompt.confirm,
                        fontWeight = FontWeight.Bold,
                    )
                }
            },
        )
    }
    state.picker?.let { picker -> PickerSheet(picker = picker, labels = state.labels, editor = editor) }
    state.help?.let { help -> HelpSheet(help = help, labels = state.labels, editor = editor) }
}

/**
 * Material 3 dialog spacing without the extra gaps of the stock AlertDialog slots: 24 dp padding on all sides, 16 dp title to
 * text, 24 dp text to buttons, buttons right aligned with 8 dp between them.
 */
@Composable
internal fun EditorDialog(
    onDismissRequest: () -> Unit,
    title: @Composable () -> Unit,
    text: @Composable () -> Unit,
    dismissButton: @Composable () -> Unit,
    confirmButton: @Composable () -> Unit,
) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismissRequest) {
        androidx.compose.material3.Surface(
            shape = androidx.compose.foundation.shape.RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp,
        ) {
            Column(Modifier.padding(start = 24.dp, top = 24.dp, end = 24.dp, bottom = 16.dp)) {
                androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalTextStyle provides MaterialTheme.typography.headlineSmall) {
                    title()
                }
                Box(Modifier.padding(top = 16.dp, bottom = 24.dp)) {
                    androidx.compose.runtime.CompositionLocalProvider(
                        androidx.compose.material3.LocalTextStyle provides MaterialTheme.typography.bodyMedium,
                        androidx.compose.material3.LocalContentColor provides MaterialTheme.colorScheme.onSurfaceVariant,
                    ) { text() }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                    dismissButton()
                    confirmButton()
                }
            }
        }
    }
}
