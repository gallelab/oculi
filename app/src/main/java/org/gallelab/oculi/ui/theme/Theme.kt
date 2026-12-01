package org.gallelab.oculi.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val ForestGreen = Color(0xFF1B4332)
private val LeafGreen = Color(0xFF2D6A4F)
private val MintContainer = Color(0xFFD8F3DC)
private val GuayacanGold = Color(0xFFE9C46A)
private val ClayAmber = Color(0xFFB5651D)

private val LightColors = lightColorScheme(
    primary = LeafGreen,
    onPrimary = Color.White,
    primaryContainer = MintContainer,
    onPrimaryContainer = ForestGreen,
    secondary = ClayAmber,
    onSecondary = Color.White,
    tertiary = GuayacanGold,
    surface = Color(0xFFF8FAF7),
    background = Color(0xFFF8FAF7),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF74C69D),
    onPrimary = Color(0xFF081C15),
    primaryContainer = ForestGreen,
    onPrimaryContainer = MintContainer,
    secondary = GuayacanGold,
    onSecondary = Color(0xFF2C1B00),
    surface = Color(0xFF101714),
    background = Color(0xFF101714),
)

@Composable
fun OculiTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content,
    )
}
