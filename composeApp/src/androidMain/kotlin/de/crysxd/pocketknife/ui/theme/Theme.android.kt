package de.crysxd.pocketknife.ui.theme

import android.os.Build
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import de.crysxd.pocketknife.R

actual val Ubuntu: FontFamily = FontFamily(
    Font(R.font.ubuntu_regular, FontWeight.Normal),
    Font(R.font.ubuntu_medium, FontWeight.Medium),
    Font(R.font.ubuntu_bold, FontWeight.Bold),
)

@Composable
actual fun platformColorScheme(dark: Boolean): ColorScheme {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return if (dark) PeachDarkColorScheme else PeachColorScheme
    val context = LocalContext.current
    if (!dark) return dynamicLightColorScheme(context)
    // Dark mode: the "white cards" of light are the raised container here, not the darkest one. The tertiary container is pinned to a
    // dark tone: newer color specs make it pastel in dark, and the app lays translucent tints and light text on it.
    return dynamicDarkColorScheme(context).let {
        it.copy(
            surfaceContainerLowest = it.surfaceContainerHigh,
            tertiaryContainer = colorResource(android.R.color.system_accent3_700),
            onTertiaryContainer = colorResource(android.R.color.system_accent3_100),
        )
    }
}
