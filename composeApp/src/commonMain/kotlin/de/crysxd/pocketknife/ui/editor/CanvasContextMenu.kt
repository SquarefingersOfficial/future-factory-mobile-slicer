package de.crysxd.pocketknife.ui.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import de.crysxd.pocketknife.feature.editor.ContextMenuIcon
import de.crysxd.pocketknife.feature.editor.ContextMenuState
import de.crysxd.pocketknife.ui.theme.Icons

/**
 * The right-click menu (mac spec AC19 to AC24) at the clicked point of the canvas, which fills the editor from its top left corner.
 * Mirror: ContextMenuAnchor (EditorCommandsViews.swift).
 */
@Composable
fun CanvasContextMenu(menu: ContextMenuState?, onPicked: (id: String) -> Unit, onDismiss: () -> Unit) {
    // The last menu stays while it fades out.
    var last by remember { mutableStateOf(menu) }
    if (menu != null) last = menu
    val shown = last ?: return
    Box(Modifier.offset(x = shown.x.dp, y = shown.y.dp).size(1.dp)) {
        DropdownMenu(expanded = menu != null, onDismissRequest = onDismiss) {
            shown.sections.forEachIndexed { index, section ->
                if (index > 0) HorizontalDivider()
                section.items.forEach { item ->
                    val tint = if (item.destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                    DropdownMenuItem(
                        text = { Text(item.label) },
                        leadingIcon = item.icon?.let { icon -> { Icon(iconOf(icon), contentDescription = null) } },
                        trailingIcon = if (item.checked) {
                            { Icon(Icons.check, contentDescription = null) }
                        } else {
                            null
                        },
                        enabled = item.enabled,
                        colors = MenuDefaults.itemColors(textColor = tint, leadingIconColor = tint),
                        onClick = { onPicked(item.id) },
                        modifier = Modifier.semantics { selected = item.checked },
                    )
                }
            }
        }
    }
}

private fun iconOf(icon: ContextMenuIcon): ImageVector = when (icon) {
    ContextMenuIcon.SelectAll -> Icons.check
    ContextMenuIcon.Center -> Icons.target
    ContextMenuIcon.Copy -> Icons.duplicate
    ContextMenuIcon.Cut -> Icons.scissors
    ContextMenuIcon.Paste -> Icons.clipboard
    ContextMenuIcon.Duplicate -> Icons.duplicate
    ContextMenuIcon.LayOnFace -> Icons.layOnFace
    ContextMenuIcon.Paint -> Icons.brush
    ContextMenuIcon.Settings -> Icons.sliders
    ContextMenuIcon.Delete -> Icons.trash
    ContextMenuIcon.Add -> Icons.plus
    ContextMenuIcon.Arrange -> Icons.arrangeAll
    ContextMenuIcon.ResetView -> Icons.target
    ContextMenuIcon.Undo -> Icons.undo
    ContextMenuIcon.Back -> Icons.chevronLeft
    ContextMenuIcon.Brush -> Icons.brush
    ContextMenuIcon.Fill -> Icons.paintBucket
}
