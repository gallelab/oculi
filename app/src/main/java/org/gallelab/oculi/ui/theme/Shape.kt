package org.gallelab.oculi.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

val OculiShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),   // sm
    small = RoundedCornerShape(16.dp),       // DEFAULT / md
    medium = RoundedCornerShape(16.dp),      // md
    large = RoundedCornerShape(20.dp),       // lg
    extraLarge = RoundedCornerShape(24.dp),  // xl
)

object OculiRadii {
    val Sm = RoundedCornerShape(8.dp)
    val Md = RoundedCornerShape(16.dp)
    val Lg = RoundedCornerShape(20.dp)
    val Xl = RoundedCornerShape(24.dp)
    val SheetTop = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    val Pill = RoundedCornerShape(percent = 50)
}

object OculiSpacing {
    val GutterXs = 4.dp
    val GutterSm = 8.dp
    val GutterMd = 16.dp
    val GutterLg = 24.dp
    val GutterXl = 32.dp
    val Section = 24.dp
    val PageMargin = 16.dp
    val MinTouchTarget = 48.dp
}
