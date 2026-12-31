package de.crysxd.pocketknife.ui.theme

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Hairline under the sticky toolbar: outlineVariant at this alpha. */
const val ToolbarHairlineAlpha = 0.8f

/** Peach seed scheme Used when Material You is unavailable. */
val PeachColorScheme = lightColorScheme(
    primary = Color(0xFFC2410C),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFFFB68A),
    onPrimaryContainer = Color(0xFF341100),
    secondaryContainer = Color(0xFFFFB68A),
    // Pro yellow (heart, highlights); Material You supplies its own tertiary.
    tertiary = Color(0xFFF5B000),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFF1CC),
    onTertiaryContainer = Color(0xFF8A5A00),
    onSecondaryContainer = Color(0xFF341100),
    background = Color(0xFFF6DCC9),
    onBackground = Color(0xFF231917),
    surface = Color(0xFFFFF4EC),
    onSurface = Color(0xFF231917),
    onSurfaceVariant = Color(0xFF53433D),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFF4EC),
    surfaceContainer = Color(0xFFFFEBDD),
    surfaceContainerHigh = Color(0xFFFFE1CC),
    surfaceContainerHighest = Color(0xFFFFD9C2),
    outline = Color(0xFF85736C),
    outlineVariant = Color(0xFFF0C7AE),
    error = Color(0xFFBA1A1A),
)

/** Dark counterpart of [PeachColorScheme] (dark-mode spec, warm brown surfaces). */
val PeachDarkColorScheme = darkColorScheme(
    primary = Color(0xFFFFB68A),
    onPrimary = Color(0xFF541F00),
    primaryContainer = Color(0xFF7A2F00),
    onPrimaryContainer = Color(0xFFFFDBCB),
    inversePrimary = Color(0xFFC2410C),
    secondaryContainer = Color(0xFF723610),
    onSecondaryContainer = Color(0xFFFFDBCB),
    tertiary = Color(0xFFF5B000),
    onTertiary = Color(0xFF3A2A00),
    tertiaryContainer = Color(0xFF3A2D0C),
    onTertiaryContainer = Color(0xFFFFD88A),
    background = Color(0xFF1A1210),
    onBackground = Color(0xFFF1DFD9),
    surface = Color(0xFF1A1210),
    onSurface = Color(0xFFF1DFD9),
    onSurfaceVariant = Color(0xFFD8C2B9),
    surfaceContainerLowest = Color(0xFF322824),
    surfaceContainerLow = Color(0xFF231917),
    surfaceContainer = Color(0xFF271E1B),
    surfaceContainerHigh = Color(0xFF322824),
    surfaceContainerHighest = Color(0xFF3D322E),
    outline = Color(0xFFA08D85),
    outlineVariant = Color(0xFF53433D),
    inverseSurface = Color(0xFFF1DFD9),
    inverseOnSurface = Color(0xFF382E2A),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
)

/** Colors outside the Material scheme (same meaning as the iOS tokens in Theme.swift). Read with [appPalette]. */
@Immutable
data class AppPalette(
    val dark: Boolean,
    /** White cards and tiles in light. */
    val card: Color,
    /** The panel of an open setup chip in the sidebar: a step away from the sidebar, rows still stand out on it. */
    val sidebarPanel: Color,
    val warningContainer: Color,
    val warningInk: Color,
    /** The softer amber note card of the Match filaments sheet. */
    val noteContainer: Color,
    val noteInk: Color,
    val errorContainer: Color,
    val errorInk: Color,
    /** Red hint text on an error card. */
    val destructive: Color,
    /** Green as text or icon; green fills behind white stay the same in both. */
    val success: Color,
    /** The sale orange as text or outline (fills behind white keep the brand color). */
    val saleInk: Color,
    val emptyTile: Color,
    val emptyTileOutline: Color,
    /** Faint button fill inside a tinted card. */
    val tint: Color,
    val toast: Color,
    val onToast: Color,
    val toastAction: Color,
    val toastProgress: Color,
    /** Title ink of the blocking loader card. */
    val loaderInk: Color,
    /** Grey hint text and dashed marks. */
    val hint: Color,
) {
    /** Outline of swatches and thumbnails: a black hairline of [lightAlpha] in light, a light one in dark (AC10). */
    fun hairline(lightAlpha: Float = 0.12f): Color = if (dark) Color.White.copy(alpha = 0.18f) else Color.Black.copy(alpha = lightAlpha)
}

private fun lightPalette(colors: ColorScheme) = AppPalette(
    dark = false,
    card = Color.White,
    sidebarPanel = colors.surfaceContainerHigh,
    warningContainer = Color(0xFFFFF1CC),
    warningInk = Color(0xFF6B4A00),
    noteContainer = Color(0xFFFFF4E5),
    noteInk = Color(0xFF8A4B00),
    errorContainer = Color(0xFFFEE4E2),
    errorInk = Color(0xFF912018),
    destructive = Color(0xFFB42318),
    success = Color(0xFF15803D),
    saleInk = Color(0xFFC2410C),
    emptyTile = Color(0xFFF1F2F4),
    emptyTileOutline = Color(0xFFA3A8B0),
    tint = Color.Black.copy(alpha = 0.06f),
    toast = colors.inverseSurface,
    onToast = colors.inverseOnSurface,
    toastAction = colors.inversePrimary,
    toastProgress = Color.White.copy(alpha = 0.16f),
    loaderInk = Color(0xFF231917),
    hint = Color(0xFF8E8E93),
)

private fun darkPalette(colors: ColorScheme) = AppPalette(
    dark = true,
    card = colors.surfaceContainerHigh,
    sidebarPanel = lerp(colors.background, Color.Black, 0.3f),
    warningContainer = Color(0xFF3A2D0C),
    warningInk = Color(0xFFFFD88A),
    noteContainer = Color(0xFF3A2D0C),
    noteInk = Color(0xFFFFD88A),
    errorContainer = Color(0xFF4A1A16),
    errorInk = Color(0xFFFFB4AB),
    destructive = Color(0xFFFF7A70),
    success = Color(0xFF4ADE80),
    saleInk = Color(0xFFFF8A50),
    emptyTile = colors.surfaceContainerHighest,
    emptyTileOutline = colors.outline,
    tint = Color.White.copy(alpha = 0.1f),
    toast = colors.surfaceContainerHighest,
    onToast = colors.onSurface,
    toastAction = colors.primary,
    toastProgress = Color.White.copy(alpha = 0.1f),
    loaderInk = colors.onSurface,
    hint = colors.onSurfaceVariant,
)

private val LocalAppPalette = staticCompositionLocalOf { lightPalette(PeachColorScheme) }

val appPalette: AppPalette
    @Composable @ReadOnlyComposable get() = LocalAppPalette.current

/** Ubuntu (brand) for titles; body text uses the platform font. */
expect val Ubuntu: FontFamily

/** Material You (dynamic) colors where available, else [PeachColorScheme] / [PeachDarkColorScheme]. */
@Composable
expect fun platformColorScheme(dark: Boolean): ColorScheme

object Shapes {
    val pill = RoundedCornerShape(percent = 50)
    val card = RoundedCornerShape(28.dp)
    val sheet = RoundedCornerShape(28.dp)
    val row = RoundedCornerShape(16.dp)
}

@Composable
fun PocketKnifeTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val base = Typography()
    val colors = platformColorScheme(dark)
    MaterialTheme(
        colorScheme = colors,
        typography = base.copy(
            headlineSmall = TextStyle(fontFamily = Ubuntu, fontWeight = FontWeight.Bold, fontSize = 24.sp),
            titleLarge = TextStyle(fontFamily = Ubuntu, fontWeight = FontWeight.Bold, fontSize = 22.sp),
        ),
    ) {
        // Text outside a Surface defaults to black; only dark needs another default (light stays as it is).
        CompositionLocalProvider(
            LocalAppPalette provides if (dark) darkPalette(colors) else lightPalette(colors),
            LocalContentColor provides if (dark) colors.onBackground else LocalContentColor.current,
            content = content,
        )
    }
}
