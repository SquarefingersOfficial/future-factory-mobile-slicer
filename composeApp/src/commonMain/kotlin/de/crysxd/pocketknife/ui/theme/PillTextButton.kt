package de.crysxd.pocketknife.ui.theme

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

/** Alpha of the pill background while disabled. */
const val PillButtonDisabledBackgroundAlpha = 0.5f

/**
 * The standard text button: pill shape on the input-field background
 * (`secondaryContainer`, the Simple/Advanced track); the text keeps its own color.
 * Never use a bare `TextButton`. [color]: accent by default; destructive actions use the accent too.
 * Disabled: disabled text color, background at lower alpha. Touch target stays 48dp.
 * [onLongClick] is only for the rare hidden long-press action (bug report Send).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PillTextButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    color: Color = MaterialTheme.colorScheme.primary,
    containerColor: Color = MaterialTheme.colorScheme.secondaryContainer,
    contentPadding: PaddingValues = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
    onLongClick: (() -> Unit)? = null,
    content: @Composable RowScope.() -> Unit,
) {
    val tint = if (enabled) color else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
    val container = containerColor.let { if (enabled) it else it.copy(alpha = PillButtonDisabledBackgroundAlpha) }
    val inner: @Composable () -> Unit = {
        ProvideTextStyle(MaterialTheme.typography.labelLarge) {
            Row(
                modifier = Modifier.padding(contentPadding),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
                content = content,
            )
        }
    }
    if (onLongClick == null) {
        Surface(
            onClick = onClick,
            modifier = modifier.minimumInteractiveComponentSize(),
            enabled = enabled,
            shape = Shapes.pill,
            color = container,
            contentColor = tint,
            content = inner,
        )
    } else {
        Box(
            modifier = modifier
                .minimumInteractiveComponentSize()
                .clip(Shapes.pill)
                .combinedClickable(enabled = enabled, role = Role.Button, onClick = onClick, onLongClick = onLongClick),
            contentAlignment = Alignment.Center,
        ) {
            Surface(shape = Shapes.pill, color = container, contentColor = tint, content = inner)
        }
    }
}
