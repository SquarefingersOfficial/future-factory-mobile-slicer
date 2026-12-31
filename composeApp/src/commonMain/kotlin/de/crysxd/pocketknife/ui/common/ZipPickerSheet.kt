package de.crysxd.pocketknife.ui.common

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.crysxd.pocketknife.feature.project.CheckState
import de.crysxd.pocketknife.feature.project.ZipPickerRowState
import de.crysxd.pocketknife.feature.project.ZipPickerState
import de.crysxd.pocketknife.ui.theme.AccentButton
import de.crysxd.pocketknife.ui.theme.Icons
import de.crysxd.pocketknife.ui.theme.PillTextButton
import de.crysxd.pocketknife.ui.theme.currentWindowLayout
import de.crysxd.pocketknife.ui.theme.sheetMaxWidthFor

/** Rows indent by depth, capped here (zip-picker edge case: nesting 5+ deep). */
private const val MAX_INDENT_DEPTH = 4

/**
 * ZIP picker (zip-picker spec AC1 to AC12): a bottom sheet with the ZIP's models as one tree. Stateless: renders the flat
 * row list of [state]. Swipe down, back and tap outside = [onDismiss]. Mirror: iosApp/Core/ZipPickerSheet.swift
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ZipPickerSheet(
    state: ZipPickerState?,
    onEntryToggled: (String) -> Unit,
    onFolderExpandToggled: (String) -> Unit,
    onSelectAllToggled: () -> Unit,
    onImport: () -> Unit,
    onDismiss: () -> Unit,
) {
    if (state == null) return
    val colors = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val windowHeight = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        sheetMaxWidth = sheetMaxWidthFor(layout = currentWindowLayout()),
        containerColor = colors.surfaceContainerLow,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = windowHeight * 0.8f)
                .navigationBarsPadding(),
        ) {
            Column(Modifier.padding(horizontal = 24.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(state.title, style = MaterialTheme.typography.headlineSmall)
                Text(
                    state.subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.MiddleEllipsis,
                )
            }
            SelectAllRow(state = state, onClick = onSelectAllToggled)
            HorizontalDivider(color = colors.outlineVariant)
            LazyColumn(Modifier.weight(1f, fill = false).fillMaxWidth()) {
                items(state.rows, key = { it.id }) { row ->
                    ZipRow(row = row, onEntryToggled = onEntryToggled, onFolderExpandToggled = onFolderExpandToggled)
                }
            }
            HorizontalDivider(color = colors.outlineVariant)
            Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                state.hint?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.error) }
                AccentButton(
                    onClick = onImport,
                    enabled = state.importEnabled,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
                ) {
                    Text(state.importLabel, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                }
                PillTextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth().height(44.dp)) {
                    Text(state.cancelLabel, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun SelectAllRow(state: ZipPickerState, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TriStateCheckbox(
            state = state.selectAll.toggleable(),
            onClick = null,
            modifier = Modifier.semantics { contentDescription = state.selectAllAccessibilityLabel },
        )
        Text(state.selectAllLabel, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun ZipRow(row: ZipPickerRowState, onEntryToggled: (String) -> Unit, onFolderExpandToggled: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable { if (row.isFolder) onFolderExpandToggled(row.id) else onEntryToggled(row.id) }
            .padding(start = 16.dp + 20.dp * row.depth.coerceAtMost(MAX_INDENT_DEPTH), end = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (row.isFolder) {
            Icon(
                imageVector = if (row.expanded) Icons.chevronDown else Icons.chevronRight,
                contentDescription = row.expandAccessibilityLabel,
                tint = colors.onSurfaceVariant,
                modifier = Modifier
                    .size(32.dp)
                    .clickable { onFolderExpandToggled(row.id) }
                    .padding(4.dp),
            )
        } else {
            Box(Modifier.size(32.dp))
        }
        TriStateCheckbox(
            state = row.check.toggleable(),
            onClick = { onEntryToggled(row.id) },
            modifier = Modifier.semantics { contentDescription = row.checkAccessibilityLabel },
        )
        Text(
            row.name,
            modifier = Modifier.weight(1f).padding(start = 4.dp).clearAndSetSemantics { },
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = if (row.isFolder) FontWeight.Medium else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.MiddleEllipsis,
        )
        Text(
            row.detail,
            modifier = Modifier.padding(start = 12.dp).clearAndSetSemantics { },
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
        )
    }
}

private fun CheckState.toggleable() = when (this) {
    CheckState.Checked -> ToggleableState.On
    CheckState.Unchecked -> ToggleableState.Off
    CheckState.Partial -> ToggleableState.Indeterminate
}
