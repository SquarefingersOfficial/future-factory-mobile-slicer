package de.crysxd.pocketknife.ui.profileimport

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.crysxd.pocketknife.feature.profileimport.AddMenuState
import de.crysxd.pocketknife.ui.theme.Icons
import de.crysxd.pocketknife.ui.theme.ProBadge
import de.crysxd.pocketknife.ui.theme.ProBadgeSize

/**
 * The "+" of the Printers / Filaments / Print settings lists (AC10): a menu with the list's add action first, then "Import from Orca or Bambu Studio".
 * The popup is a native widget (open / closed is its own transient state); the labels are [menu]'s.
 */
@Composable
internal fun AddMenuButton(
    menu: AddMenuState,
    description: String,
    onAdd: () -> Unit,
    onImport: () -> Unit,
    /** In the editor's top bar over the open sheet (chip-navigation AC6): a bare icon, like the other sheets' header buttons. */
    inTopBar: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    var open by remember { mutableStateOf(false) }
    Box {
        Surface(
            onClick = { open = true },
            shape = CircleShape,
            color = if (inTopBar) androidx.compose.ui.graphics.Color.Transparent else colors.surfaceContainerHigh,
            modifier = Modifier.size(44.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(Icons.plus, contentDescription = description, modifier = Modifier.size(22.dp), tint = colors.onSurface)
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { MenuLabel(menu.addLabel, menu.addBadge) }, onClick = { open = false; onAdd() })
            DropdownMenuItem(text = { MenuLabel(menu.importLabel, menu.importBadge) }, onClick = { open = false; onImport() })
        }
    }
}

/** A menu item's label with the Pro badge right after it (AC5). */
@Composable
private fun MenuLabel(label: String, badge: String?) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        // The popup is at most 280 dp wide: a long label wraps, the badge keeps its size.
        Text(label, modifier = Modifier.weight(1f, fill = false))
        badge?.let { ProBadge(label = it, size = ProBadgeSize.Large) }
    }
}
