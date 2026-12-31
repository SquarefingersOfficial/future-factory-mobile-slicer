package de.crysxd.pocketknife.ui.theme

import android.app.UiModeManager
import android.graphics.Color
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.LocalActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import de.crysxd.pocketknife.core.Appearance
import io.github.aakira.napier.Napier

/** Transparent status and navigation bar with icons that are readable on the app's appearance. */
fun ComponentActivity.applySystemBars(dark: Boolean) {
    // Transparent navigation bar, also with 3-button navigation (the default draws a white scrim over the editor's chip row).
    val style = if (dark) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(scrim = Color.TRANSPARENT, darkScrim = Color.TRANSPARENT)
    enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) window.isNavigationBarContrastEnforced = false
}

@Composable
actual fun SystemAppearance(appearance: Appearance, dark: Boolean) {
    val activity = LocalActivity.current as? ComponentActivity ?: return
    LaunchedEffect(activity, dark) { activity.applySystemBars(dark) }
    LaunchedEffect(activity, appearance) {
        // Android 12+: the system remembers the app's night mode, for the launch window, dialogs, keyboard and pickers.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Napier.i(tag = "SystemAppearance", message = "Application night mode: $appearance")
            activity.getSystemService(UiModeManager::class.java).setApplicationNightMode(
                when (appearance) {
                    Appearance.System -> UiModeManager.MODE_NIGHT_AUTO
                    Appearance.Light -> UiModeManager.MODE_NIGHT_NO
                    Appearance.Dark -> UiModeManager.MODE_NIGHT_YES
                },
            )
        }
    }
}
