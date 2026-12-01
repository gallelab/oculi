package org.gallelab.oculi.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

// --- Day Mode Palette (Stitch: Oculi Offline Field Guide) ---
val PrimaryForest = Color(0xFF17381F)
val OnPrimaryWhite = Color(0xFFFFFFFF)
val PrimaryContainerForest = Color(0xFF2E4F34)
val OnPrimaryContainerMist = Color(0xFFD4FBD5)

val SecondaryLeaf = Color(0xFF45664D)
val OnSecondaryWhite = Color(0xFFFFFFFF)
val SecondaryContainerStone = Color(0xFFEFEEE9)
val OnSecondaryContainerInk = Color(0xFF1B1C19)

val GuayacanYellow = Color(0xFFF7BE2B)
val OnGuayacanDark = Color(0xFF261A00)
val GuayacanContainer = Color(0xFFFFEFD4)
val OnGuayacanContainer = Color(0xFF402D00)

val WarningAmber = Color(0xFFB45309)
val OnWarningWhite = Color(0xFFFFFFFF)
val WarningContainer = Color(0xFFFEF3C7)
val OnWarningContainer = Color(0xFF451A03)

val ErrorCrimson = Color(0xFFBA1A1A)
val OnErrorWhite = Color(0xFFFFFFFF)
val ErrorContainer = Color(0xFFFFDAD6)
val OnErrorContainer = Color(0xFF410002)

val BackgroundWarm = Color(0xFFFAF9F4)
val OnBackgroundInk = Color(0xFF1B1C19)
val SurfaceWarm = Color(0xFFFAF9F4)
val SurfaceContainerLowest = Color(0xFFFFFFFF)
val SurfaceContainerLow = Color(0xFFF5F4EF)
val SurfaceContainer = Color(0xFFEFEEE9)
val SurfaceContainerHigh = Color(0xFFE9E8E3)
val SurfaceContainerHighest = Color(0xFFE3E3DE)
val OnSurfaceInk = Color(0xFF1B1C19)
val SurfaceVariantStone = Color(0xFFEFEEE9)
val OnSurfaceVariantSage = Color(0xFF424841)
val OutlineStone = Color(0xFF727971)
val OutlineVariantStone = Color(0xFFDCDAD3)
val ScrimBlack = Color(0xFF000000)

// --- Red Night Mode Palette (OLED true-black + night-vision-preserving red) ---
val NightBg = Color(0xFF000000)
val NightSurface = Color(0xFF080100)
val NightSurfaceHigh = Color(0xFF120301)
val NightRed = Color(0xFFE83E28)
val NightRedBright = Color(0xFFFF5A36)
val NightRedDim = Color(0xFF7A180D)
val NightBorder = Color(0xFF4D1109)

val OculiDayColorScheme: ColorScheme = lightColorScheme(
    primary = PrimaryForest,
    onPrimary = OnPrimaryWhite,
    primaryContainer = PrimaryContainerForest,
    onPrimaryContainer = OnPrimaryContainerMist,
    secondary = SecondaryLeaf,
    onSecondary = OnSecondaryWhite,
    secondaryContainer = SecondaryContainerStone,
    onSecondaryContainer = OnSecondaryContainerInk,
    tertiary = GuayacanYellow,
    onTertiary = OnGuayacanDark,
    tertiaryContainer = GuayacanContainer,
    onTertiaryContainer = OnGuayacanContainer,
    error = ErrorCrimson,
    onError = OnErrorWhite,
    errorContainer = ErrorContainer,
    onErrorContainer = OnErrorContainer,
    background = BackgroundWarm,
    onBackground = OnBackgroundInk,
    surface = SurfaceWarm,
    onSurface = OnSurfaceInk,
    surfaceVariant = SurfaceVariantStone,
    onSurfaceVariant = OnSurfaceVariantSage,
    outline = OutlineStone,
    outlineVariant = OutlineVariantStone,
    scrim = ScrimBlack,
    surfaceContainerLowest = SurfaceContainerLowest,
    surfaceContainerLow = SurfaceContainerLow,
    surfaceContainer = SurfaceContainer,
    surfaceContainerHigh = SurfaceContainerHigh,
    surfaceContainerHighest = SurfaceContainerHighest,
    surfaceTint = Color.Transparent,
)

val OculiNightColorScheme: ColorScheme = darkColorScheme(
    primary = NightRed,
    onPrimary = NightBg,
    primaryContainer = NightSurfaceHigh,
    onPrimaryContainer = NightRedBright,
    secondary = NightRedDim,
    onSecondary = NightRedBright,
    secondaryContainer = NightSurface,
    onSecondaryContainer = NightRed,
    tertiary = NightRedBright,
    onTertiary = NightBg,
    tertiaryContainer = NightSurfaceHigh,
    onTertiaryContainer = NightRedBright,
    error = NightRedBright,
    onError = NightBg,
    errorContainer = NightSurfaceHigh,
    onErrorContainer = NightRedBright,
    background = NightBg,
    onBackground = NightRed,
    surface = NightBg,
    onSurface = NightRedBright,
    surfaceVariant = NightSurface,
    onSurfaceVariant = NightRed,
    outline = NightBorder,
    outlineVariant = NightBorder,
    scrim = NightBg,
    surfaceContainerLowest = NightSurface,
    surfaceContainerLow = NightSurface,
    surfaceContainer = NightSurfaceHigh,
    surfaceContainerHigh = NightSurfaceHigh,
    surfaceContainerHighest = NightBorder,
    surfaceTint = Color.Transparent,
)

@Immutable
data class OculiExtendedColors(
    val isNightMode: Boolean,
    val guayacan: Color,
    val onGuayacan: Color,
    val guayacanContainer: Color,
    val onGuayacanContainer: Color,
    val warning: Color,
    val onWarning: Color,
    val warningContainer: Color,
    val onWarningContainer: Color,
    val nightBg: Color,
    val nightSurface: Color,
    val nightSurfaceHigh: Color,
    val nightRed: Color,
    val nightRedBright: Color,
    val nightRedDim: Color,
    val nightBorder: Color,
)

val DayExtendedColors = OculiExtendedColors(
    isNightMode = false,
    guayacan = GuayacanYellow,
    onGuayacan = OnGuayacanDark,
    guayacanContainer = GuayacanContainer,
    onGuayacanContainer = OnGuayacanContainer,
    warning = WarningAmber,
    onWarning = OnWarningWhite,
    warningContainer = WarningContainer,
    onWarningContainer = OnWarningContainer,
    nightBg = NightBg,
    nightSurface = NightSurface,
    nightSurfaceHigh = NightSurfaceHigh,
    nightRed = NightRed,
    nightRedBright = NightRedBright,
    nightRedDim = NightRedDim,
    nightBorder = NightBorder,
)

val NightExtendedColors = OculiExtendedColors(
    isNightMode = true,
    guayacan = NightRedBright,
    onGuayacan = NightBg,
    guayacanContainer = NightSurfaceHigh,
    onGuayacanContainer = NightRedBright,
    warning = NightRed,
    onWarning = NightBg,
    warningContainer = NightSurfaceHigh,
    onWarningContainer = NightRedBright,
    nightBg = NightBg,
    nightSurface = NightSurface,
    nightSurfaceHigh = NightSurfaceHigh,
    nightRed = NightRed,
    nightRedBright = NightRedBright,
    nightRedDim = NightRedDim,
    nightBorder = NightBorder,
)

val LocalOculiColors = staticCompositionLocalOf { DayExtendedColors }
