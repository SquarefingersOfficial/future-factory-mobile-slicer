package de.crysxd.pocketknife.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import de.crysxd.pocketknife.ui.theme.PillTextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.crysxd.pocketknife.feature.arrange.FieldDialogState
import de.crysxd.pocketknife.feature.arrange.LayOnFaceState
import de.crysxd.pocketknife.feature.arrange.OutsideBedDialogState
import de.crysxd.pocketknife.feature.editor.EditorViewModel
import de.crysxd.pocketknife.ui.theme.Icons
import de.crysxd.pocketknife.ui.theme.tabletBarWidth

/** Alert with a numeric field (position, angle, %, size). Mirror: arrangeFieldAlert in ArrangeSheet.swift */
@Composable
internal fun NumberFieldDialog(
    dialog: FieldDialogState,
    onTextChanged: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    var value by remember { mutableStateOf(TextFieldValue(dialog.text, selection = TextRange(0, dialog.text.length))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(dialog.title) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = {
                    value = it
                    onTextChanged(it.text)
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { onConfirm() }),
                modifier = Modifier.focusRequester(focus),
            )
        },
        confirmButton = { PillTextButton(onClick = onConfirm) { Text(dialog.confirmLabel) } },
        dismissButton = { PillTextButton(onClick = onDismiss) { Text(dialog.cancelLabel) } },
    )
}

/** AC6: "Some models are outside the bed" with Arrange all / Cancel. */
@Composable
internal fun OutsideBedDialog(dialog: OutsideBedDialogState, viewModel: EditorViewModel) {
    AlertDialog(
        onDismissRequest = viewModel::onOutsideBedCancelled,
        title = { Text(dialog.title) },
        text = { Text(dialog.message) },
        confirmButton = { PillTextButton(onClick = viewModel::onOutsideBedArrangeAll) { Text(dialog.arrangeLabel, fontWeight = FontWeight.SemiBold) } },
        dismissButton = { PillTextButton(onClick = viewModel::onOutsideBedCancelled) { Text(dialog.cancelLabel) } },
    )
}

/**
 * Lay on face (AC20): top bar, hint chip and bottom card over the canvas, which keeps every
 * touch outside these controls. Mirror: iosApp/Editor/LayOnFaceOverlay.swift
 */
@Composable
internal fun LayOnFaceOverlay(state: LayOnFaceState, viewModel: EditorViewModel, layout: de.crysxd.pocketknife.core.WindowLayout) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().statusBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                Surface(
                    onClick = viewModel::onLayOnFaceCancel,
                    shape = RoundedCornerShape(22.dp),
                    color = colors.surfaceContainerLow,
                    shadowElevation = 3.dp,
                    modifier = Modifier.align(Alignment.CenterStart),
                ) {
                    Box(Modifier.heightIn(min = 44.dp).padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                        Text(state.cancelLabel, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                Text(state.title, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.padding(horizontal = 96.dp))
                Surface(
                    onClick = viewModel::onLayOnFaceResetView,
                    shape = CircleShape,
                    color = colors.surfaceContainerLow,
                    shadowElevation = 3.dp,
                    modifier = Modifier.align(Alignment.CenterEnd).size(44.dp).semantics { contentDescription = state.resetViewLabel },
                ) {
                    Box(contentAlignment = Alignment.Center) { Icon(Icons.rotateLeft, contentDescription = null, modifier = Modifier.size(20.dp)) }
                }
            }
            Surface(shape = RoundedCornerShape(18.dp), color = colors.surfaceContainerLow, shadowElevation = 3.dp, modifier = Modifier.padding(top = 6.dp, start = 16.dp, end = 16.dp)) {
                Row(
                    Modifier.heightIn(min = 36.dp).padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.hand, contentDescription = null, modifier = Modifier.size(16.dp), tint = colors.primary)
                    Text(state.hint, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .tabletBarWidth(layout = layout)
                .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
        ) {
            Surface(shape = RoundedCornerShape(30.dp), color = colors.surfaceContainerLow, shadowElevation = 6.dp, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(
                            Modifier
                                .size(40.dp)
                                .background(if (state.applyEnabled) colors.primary else colors.surfaceContainerHighest, RoundedCornerShape(12.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.layOnFace, contentDescription = null, modifier = Modifier.size(20.dp), tint = if (state.applyEnabled) colors.onPrimary else colors.onSurfaceVariant)
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(state.cardTitle, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                            Text(state.cardText, fontSize = 13.sp, color = colors.onSurfaceVariant)
                        }
                    }
                    Surface(
                        onClick = viewModel::onLayOnFaceApply,
                        enabled = state.applyEnabled,
                        shape = CircleShape,
                        color = if (state.applyEnabled) colors.primary else Color(0x2E767680),
                        contentColor = if (state.applyEnabled) colors.onPrimary else colors.outline,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Box(Modifier.heightIn(min = 52.dp).padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                            Text(state.applyLabel, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                        }
                    }
                }
            }
        }
    }
}
