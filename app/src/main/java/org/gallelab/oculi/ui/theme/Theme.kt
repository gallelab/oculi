package org.gallelab.oculi.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable

object OculiTheme {
    val colors: OculiExtendedColors
        @Composable
        @ReadOnlyComposable
        get() = LocalOculiColors.current
}

/**
 * Oculi Material 3 theme (Day Mode & OLED Red Night Mode).
 * Material You dynamicColor is intentionally disabled (`dynamicColor = false`) so
 * Android 12+ wallpaper colors never override the Stitch field-guide palette.
 */
@Composable
fun OculiTheme(
    nightMode: Boolean = false,
    @Suppress("UNUSED_PARAMETER") dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val colorScheme = if (nightMode) OculiNightColorScheme else OculiDayColorScheme
    val extendedColors = if (nightMode) NightExtendedColors else DayExtendedColors

    CompositionLocalProvider(LocalOculiColors provides extendedColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = OculiTypography,
            shapes = OculiShapes,
            content = content,
        )
    }
}
