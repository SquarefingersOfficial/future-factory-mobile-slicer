package de.crysxd.pocketknife.ui.printers

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import de.crysxd.pocketknife.ui.theme.PillTextButton
import de.crysxd.pocketknife.ui.common.besideSidebar
import androidx.compose.ui.text.font.FontWeight
import de.crysxd.pocketknife.ui.settings.EditorDialog
import de.crysxd.pocketknife.ui.settings.ChangesSheet
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import de.crysxd.pocketknife.feature.printers.PrintersState
import de.crysxd.pocketknife.feature.printers.PrintersViewModel
import de.crysxd.pocketknife.settings.editor.SettingsEditor
import de.crysxd.pocketknife.ui.projects.AnimatedUndoToast
import de.crysxd.pocketknife.ui.settings.SettingsEditorScreen

/** Tablet threshold of the printer editor: from this window width it is a centred modal instead of a full-screen page. */
private val ModalMin = 700.dp

/**
 * Everything the Printer tab shows above the sheet: delete / reset confirmation, the add flow, the printer editor and the toast.
 * Stateless; all state comes from [state]. Mirror: iosApp/Printers/PrintersHostView.swift
 */
@Composable
fun PrintersHost(state: PrintersState, viewModel: PrintersViewModel, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize()) {
        // Keep the last add state while it slides out.
        var lastAdd by remember { mutableStateOf(state.add) }
        if (state.add != null) lastAdd = state.add
        AnimatedVisibility(
            visible = state.add != null,
            enter = slideInVertically(tween(300)) { it } + fadeIn(tween(200)),
            exit = slideOutVertically(tween(250)) { it } + fadeOut(tween(200)),
        ) {
            lastAdd?.let { WideModal { PrinterAddScreen(add = it, viewModel = viewModel) } }
        }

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

        AnimatedUndoToast(
            toast = state.toast,
            fromTop = true,
            onAction = {},
            onExpired = viewModel::onToastShown,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .besideSidebar()
                .padding(top = 64.dp, start = 16.dp, end = 16.dp),
        )
    }
}

/**
 * The generic settings editor of a profile (printer, filament): full screen on phones, a centred modal on wide windows (wide
 * layout inside). The header action reads `EditState.primaryLabel` ("Done", "Create" for a just created profile).
 */
@Composable
internal fun ModalEditorSheet(editor: SettingsEditor) {
    val editState by editor.state.collectAsState()
    WideModal { SettingsEditorScreen(state = editState, editor = editor) }
}

/** Full screen page on phones, a centred modal (dimmed backdrop) on wide windows. Mirror: WideModal in PrintersHostView.swift. */
@Composable
internal fun WideModal(content: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth >= ModalMin) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.32f))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .widthIn(max = 960.dp)
                        .fillMaxWidth(0.9f)
                        .fillMaxHeight(0.9f)
                        .clip(RoundedCornerShape(28.dp)),
                ) {
                    content()
                }
            }
        } else {
            content()
        }
    }
}
