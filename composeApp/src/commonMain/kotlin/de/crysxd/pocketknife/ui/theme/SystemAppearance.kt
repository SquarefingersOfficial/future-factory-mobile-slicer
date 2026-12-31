package de.crysxd.pocketknife.ui.theme

import androidx.compose.runtime.Composable
import de.crysxd.pocketknife.core.Appearance

/** Makes the system surfaces (bar icons, keyboard, launch window) follow the app's appearance (dark-mode spec AC5). */
@Composable
expect fun SystemAppearance(appearance: Appearance, dark: Boolean)
