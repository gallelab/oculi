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

@Composable
fun OculiTheme(
    nightMode: Boolean = false,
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
