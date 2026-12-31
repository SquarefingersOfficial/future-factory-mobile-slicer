package de.crysxd.pocketknife.ui.theme

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * The app's primary (filled) button: a Material [Button] without its grey elevation, with a glow in its own container color instead
 * (iOS: `View.accentGlow`, Theme.swift). Every filled call-to-action uses this, never a bare [Button].
 */
@Composable
fun AccentButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: ButtonColors = ButtonDefaults.buttonColors(),
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) {
    Button(
        onClick = onClick,
        modifier = modifier.accentGlow(color = colors.containerColor, enabled = enabled),
        enabled = enabled,
        colors = colors,
        elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp, pressedElevation = 0.dp, focusedElevation = 0.dp, hoveredElevation = 0.dp, disabledElevation = 0.dp),
        contentPadding = contentPadding,
        content = content,
    )
}

/** The glow under [AccentButton] (iOS `.shadow(color: accent.opacity(0.35), radius: 12, y: 8)`). */
fun Modifier.accentGlow(color: Color, enabled: Boolean = true): Modifier =
    if (enabled) shadow(elevation = 8.dp, shape = CircleShape, clip = false, ambientColor = color, spotColor = color) else this
