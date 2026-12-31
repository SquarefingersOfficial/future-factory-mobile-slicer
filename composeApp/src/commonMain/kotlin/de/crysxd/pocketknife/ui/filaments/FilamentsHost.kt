package de.crysxd.pocketknife.ui.filaments

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import de.crysxd.pocketknife.ui.theme.PillTextButton
import de.crysxd.pocketknife.ui.common.besideSidebar
import androidx.compose.ui.text.font.FontWeight
import de.crysxd.pocketknife.ui.settings.EditorDialog
import de.crysxd.pocketknife.ui.settings.ChangesSheet
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.crysxd.pocketknife.feature.filaments.FilamentsState
import de.crysxd.pocketknife.feature.filaments.FilamentsViewModel
import de.crysxd.pocketknife.ui.printers.ModalEditorSheet
import de.crysxd.pocketknife.ui.printers.WideModal
import de.crysxd.pocketknife.ui.projects.AnimatedUndoToast

/**
 * Everything the Filaments tab shows above the sheet: the reset confirmation, the add flow, the filament editor (full screen on phones, a modal
 * on wide windows) and the toast. Stateless; all state comes from [state]. Mirror: iosApp/Filaments/FilamentsHostView.swift
 */
@Composable
fun FilamentsHost(state: FilamentsState, viewModel: FilamentsViewModel, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize()) {
        // Keep the last add state while it slides out.
        var lastAdd by remember { mutableStateOf(state.add) }
        if (state.add != null) lastAdd = state.add
        AnimatedVisibility(
            visible = state.add != null,
            enter = slideInVertically(tween(300)) { it } + fadeIn(tween(200)),
            exit = slideOutVertically(tween(250)) { it } + fadeOut(tween(200)),
        ) {
            lastAdd?.let { WideModal { FilamentAddScreen(add = it, viewModel = viewModel) } }
        }

        // Keep the last editor while it slides out.
        var lastEditor by remember { mutableStateOf(state.editor) }
        if (state.editor != null) lastEditor = state.editor
        AnimatedVisibility(
            visible = state.editor != null,
            enter = slideInVertically(tween(300)) { it } + fadeIn(tween(200)),
            exit = slideOutVertically(tween(250)) { it } + fadeOut(tween(200)),
        ) {
            lastEditor?.let { ModalEditorSheet(editor = it) }
        }

        state.switchPrompt?.let { prompt -> ChangesSheet(prompt = prompt, onPicked = viewModel::onSwitchPromptPicked) }

        state.confirm?.let { confirm ->
            EditorDialog(
                onDismissRequest = viewModel::onConfirmDismissed,
                title = { Text(confirm.title) },
                text = { Text(confirm.message) },
                dismissButton = { PillTextButton(onClick = viewModel::onConfirmDismissed) { Text(confirm.cancel, fontWeight = FontWeight.Bold) } },
                confirmButton = {
                    PillTextButton(
                        onClick = viewModel::onConfirm,
                        color = MaterialTheme.colorScheme.primary,
                    ) {
                        Text(
                            confirm.confirm,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                },
            )
        }

        // A toast with an action (Undo) lives as long as the view model says (its own 5 s timer); plain toasts use the generic ~4 s.
        AnimatedUndoToast(
            toast = state.toast,
            fromTop = true,
            onAction = viewModel::onUndoDelete,
            onExpired = viewModel::onToastDismissed,
            expires = state.toast?.actionLabel == null,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .besideSidebar()
                .padding(top = 64.dp, start = 16.dp, end = 16.dp),
        )
    }
}
