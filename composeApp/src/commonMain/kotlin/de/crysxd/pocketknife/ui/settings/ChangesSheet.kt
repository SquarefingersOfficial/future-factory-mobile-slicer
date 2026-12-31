package de.crysxd.pocketknife.ui.settings

import de.crysxd.pocketknife.ui.theme.AccentButton
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import de.crysxd.pocketknife.ui.theme.PillTextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.crysxd.pocketknife.feature.project.ChangeGroup
import de.crysxd.pocketknife.feature.project.ChangeRow
import de.crysxd.pocketknife.feature.project.SwitchAction
import de.crysxd.pocketknife.feature.project.SwitchPromptAction
import de.crysxd.pocketknife.feature.project.SwitchPromptState
import de.crysxd.pocketknife.ui.theme.sheetMaxWidthFor
import de.crysxd.pocketknife.ui.theme.currentWindowLayout

/**
 * "Unsaved changes to <name>" (project-changes AC9) and "Your changes to <name>" (AC10): a sheet that lists the changes ([SwitchPromptState.groups])
 * above the actions (first = filled; the rest as text buttons in one row). Medium and large detent; swipe / scrim / back = Cancel, or nothing
 * while the state has no Cancel ([SwitchPromptState.canDismiss]). Mirror: iosApp/Settings/ChangesSheet.swift
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChangesSheet(prompt: SwitchPromptState, onPicked: (SwitchAction) -> Unit) {
    val canDismiss = prompt.canDismiss
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = false,
        confirmValueChange = { canDismiss || it != SheetValue.Hidden },
    )
    val expanded = sheetState.targetValue == SheetValue.Expanded
    // The medium detent shows the bottom half of the window only: the content (actions at its bottom) is that tall there.
    val half = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() } / 2
    de.crysxd.pocketknife.ui.theme.AppBottomSheet(
        onDismissRequest = { if (canDismiss) onPicked(SwitchAction.Cancel) },
        sheetState = sheetState,
        sheetMaxWidth = sheetMaxWidthFor(layout = currentWindowLayout()),
        properties = ModalBottomSheetProperties(shouldDismissOnBackPress = canDismiss),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .then(if (expanded) Modifier.height(half * 2 - 72.dp) else Modifier.heightIn(max = half - 56.dp))
                .animateContentSize()
                .navigationBarsPadding(),
        ) {
            Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(prompt.title, style = MaterialTheme.typography.headlineSmall)
                Text(prompt.message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            LazyColumn(Modifier.weight(1f, fill = expanded).fillMaxWidth(), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 24.dp, vertical = 8.dp)) {
                prompt.groups.forEach { group ->
                    item(key = "h:${group.title}") { GroupHeader(group) }
                    items(group.rows, key = { "r:${group.title}:${it.label}:${it.value}" }) { ChangeRowItem(it) }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Actions(prompt.actions, onPicked)
        }
    }
}

@Composable
private fun GroupHeader(group: ChangeGroup) {
    Text(
        text = group.title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
    )
}

@Composable
private fun ChangeRowItem(row: ChangeRow) {
    val muted = row.note.isNotEmpty()
    val color = if (muted) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Text(row.label, style = MaterialTheme.typography.bodyLarge, color = color)
        Text(row.value, style = MaterialTheme.typography.bodyMedium, color = color, fontWeight = FontWeight.Medium)
        if (muted) Text(row.note, style = MaterialTheme.typography.bodySmall, fontStyle = FontStyle.Italic, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Actions(actions: List<SwitchPromptAction>, onPicked: (SwitchAction) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        actions.firstOrNull()?.let { primary ->
            AccentButton(
                onClick = { onPicked(primary.action) },
                modifier = Modifier.fillMaxWidth().height(52.dp),
                            ) {
                Text(primary.label, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            actions.drop(1).forEach { action ->
                PillTextButton(
                    onClick = { onPicked(action.action) },
                    modifier = Modifier.weight(1f),
                    color = MaterialTheme.colorScheme.onSurface,
                ) {
                    Text(
                        text = action.label,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}
