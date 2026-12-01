package org.gallelab.oculi.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Eco
import androidx.compose.material.icons.filled.FlutterDash
import androidx.compose.material.icons.filled.OfflinePin
import androidx.compose.material.icons.filled.Park
import androidx.compose.material.icons.filled.PestControl
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.gallelab.oculi.R
import org.gallelab.oculi.data.TaxonGroup
import org.gallelab.oculi.ui.theme.NightBg
import org.gallelab.oculi.ui.theme.NightBorder
import org.gallelab.oculi.ui.theme.NightRed
import org.gallelab.oculi.ui.theme.NightRedDim
import org.gallelab.oculi.ui.theme.NightSurface
import org.gallelab.oculi.ui.theme.NightSurfaceHigh
import org.gallelab.oculi.ui.theme.OculiMonoStyle
import org.gallelab.oculi.ui.theme.OculiRadii
import org.gallelab.oculi.ui.theme.OculiSpacing
import org.gallelab.oculi.ui.theme.OculiTheme
import org.gallelab.oculi.ui.theme.PrimaryContainerForest
import org.gallelab.oculi.ui.theme.PrimaryForest
import org.gallelab.oculi.ui.theme.SecondaryLeaf

/**
 * Persistent Offline indicator pill shown across Stitch screens.
 */
@Composable
fun OfflinePill(
    modifier: Modifier = Modifier,
    forceNightStyle: Boolean = false,
) {
    val isNight = forceNightStyle || OculiTheme.colors.isNightMode
    val containerColor = if (isNight) NightSurface else MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.92f)
    val textColor = if (isNight) NightRed else MaterialTheme.colorScheme.onSurface
    val iconColor = if (isNight) NightRed else MaterialTheme.colorScheme.primary
    val border = if (isNight) BorderStroke(1.dp, NightBorder) else null

    Surface(
        modifier = modifier,
        shape = OculiRadii.Pill,
        color = containerColor,
        shadowElevation = if (isNight) 0.dp else 2.dp,
        border = border,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OculiSpacing.GutterXs),
        ) {
            Icon(
                imageVector = Icons.Filled.OfflinePin,
                contentDescription = null,
                tint = iconColor,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = stringResource(R.string.status_offline_pill),
                style = MaterialTheme.typography.labelMedium,
                color = textColor,
            )
        }
    }
}

@Composable
fun BottomSheetDragHandle(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .width(40.dp)
            .height(4.dp)
            .clip(OculiRadii.Pill)
            .background(MaterialTheme.colorScheme.outlineVariant),
    )
}

@Composable
fun CircularIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.92f),
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    border: BorderStroke? = null,
    size: Dp = OculiSpacing.MinTouchTarget,
) {
    Surface(
        onClick = onClick,
        modifier = modifier.size(size),
        shape = CircleShape,
        color = containerColor,
        contentColor = contentColor,
        shadowElevation = if (OculiTheme.colors.isNightMode) 0.dp else 2.dp,
        border = border,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

/**
 * 3-dot confidence indicator + tabular-nums percentage from Stitch 3A/3B.
 */
@Composable
fun ConfidenceDotsIndicator(
    score: Float,
    modifier: Modifier = Modifier,
) {
    val pct = (score.coerceIn(0f, 1f) * 100f).toInt()
    val filledDots = when {
        score >= 0.75f -> 3
        score >= 0.45f -> 2
        else -> 1
    }
    val accessibilityLabel = stringResource(R.string.photo_confidence_a11y, pct)

    Row(
        modifier = modifier.semantics(mergeDescendants = true) {
            contentDescription = accessibilityLabel
        },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(OculiSpacing.GutterSm),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(OculiSpacing.GutterXs)) {
            for (i in 1..3) {
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(
                            if (i <= filledDots) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                        ),
                )
            }
        }
        Text(
            text = "$pct %",
            style = OculiMonoStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

fun taxonGroupIcon(group: TaxonGroup): ImageVector = when (group) {
    TaxonGroup.TREES -> Icons.Filled.Park
    TaxonGroup.BIRDS -> Icons.Filled.FlutterDash
    TaxonGroup.FROGS -> Icons.Filled.PestControl
    TaxonGroup.INSECTS -> Icons.Filled.BugReport
    TaxonGroup.UNKNOWN -> Icons.Filled.Eco
}

@Composable
fun taxonGroupSingularLabel(group: TaxonGroup): String = when (group) {
    TaxonGroup.TREES -> stringResource(R.string.taxon_singular_tree)
    TaxonGroup.BIRDS -> stringResource(R.string.taxon_singular_bird)
    TaxonGroup.FROGS -> stringResource(R.string.taxon_singular_frog)
    TaxonGroup.INSECTS -> stringResource(R.string.taxon_singular_insect)
    TaxonGroup.UNKNOWN -> stringResource(R.string.guide_group_all)
}

@Composable
fun TaxonGroupPill(
    group: TaxonGroup,
    modifier: Modifier = Modifier,
    solidAccent: Boolean = false,
) {
    val bg = if (solidAccent) OculiTheme.colors.guayacan else OculiTheme.colors.guayacanContainer
    val fg = if (solidAccent) OculiTheme.colors.onGuayacan else OculiTheme.colors.onGuayacanContainer
    Surface(
        modifier = modifier,
        shape = OculiRadii.Pill,
        color = bg,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OculiSpacing.GutterXs),
        ) {
            Icon(
                imageVector = taxonGroupIcon(group),
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = taxonGroupSingularLabel(group),
                style = MaterialTheme.typography.labelMedium,
                color = fg,
            )
        }
    }
}

/**
 * Local vector/canvas misty cloud-forest artwork for Valle del Cauca (no remote URLs).
 */
@Composable
fun CloudForestHeroBackdrop(
    modifier: Modifier = Modifier,
) {
    val isNight = OculiTheme.colors.isNightMode
    val bgColor = MaterialTheme.colorScheme.background
    val topSky = if (isNight) NightBg else Color(0xFF23472C)
    val midMist = if (isNight) NightSurface else Color(0xFF476B50)
    val ridgeFar = if (isNight) NightSurfaceHigh else Color(0xFF2E4F34)
    val ridgeNear = if (isNight) NightBorder.copy(alpha = 0.6f) else PrimaryForest
    val sunGlow = if (isNight) NightRedDim.copy(alpha = 0.25f) else Color(0x55F7BE2B)

    Box(modifier = modifier) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(topSky, midMist, bgColor),
                    startY = 0f,
                    endY = h,
                ),
            )

            // Soft Andean morning sun / mist glow
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(sunGlow, Color.Transparent),
                    center = Offset(w * 0.72f, h * 0.26f),
                    radius = w * 0.55f,
                ),
                radius = w * 0.55f,
                center = Offset(w * 0.72f, h * 0.26f),
            )

            // Far Farallones mountain ridge
            val farPath = Path().apply {
                moveTo(0f, h * 0.55f)
                quadraticTo(w * 0.25f, h * 0.34f, w * 0.52f, h * 0.48f)
                quadraticTo(w * 0.78f, h * 0.60f, w, h * 0.38f)
                lineTo(w, h)
                lineTo(0f, h)
                close()
            }
            drawPath(farPath, color = ridgeFar.copy(alpha = 0.72f))

            // Near cloud-forest canopy silhouette
            val nearPath = Path().apply {
                moveTo(0f, h * 0.66f)
                quadraticTo(w * 0.22f, h * 0.52f, w * 0.48f, h * 0.64f)
                quadraticTo(w * 0.74f, h * 0.74f, w, h * 0.56f)
                lineTo(w, h)
                lineTo(0f, h)
                close()
            }
            drawPath(nearPath, color = ridgeNear.copy(alpha = 0.85f))

            // Smooth fade into warm off-white / night background at bottom
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(Color.Transparent, bgColor.copy(alpha = 0.92f), bgColor),
                    startY = h * 0.50f,
                    endY = h,
                ),
            )
        }
    }
}

/**
 * Local botanical/wildlife placeholder artwork for species cards and hero headers (zero remote images).
 */
@Composable
fun SpeciesArtworkPlaceholder(
    group: TaxonGroup?,
    modifier: Modifier = Modifier,
    iconSize: Dp = 44.dp,
    showIcon: Boolean = true,
) {
    val isNight = OculiTheme.colors.isNightMode
    val resolvedGroup = group ?: TaxonGroup.TREES

    val gradientColors = if (isNight) {
        listOf(NightSurfaceHigh, NightBg)
    } else {
        when (resolvedGroup) {
            TaxonGroup.TREES, TaxonGroup.UNKNOWN -> listOf(PrimaryForest, PrimaryContainerForest, SecondaryLeaf)
            TaxonGroup.BIRDS -> listOf(Color(0xFF1F4238), Color(0xFF396B59), Color(0xFF5D8A6E))
            TaxonGroup.FROGS -> listOf(Color(0xFF284326), Color(0xFF476E3A), Color(0xFF7B8E42))
            TaxonGroup.INSECTS -> listOf(Color(0xFF3D3418), Color(0xFF6B5A24), Color(0xFFA6862C))
        }
    }
    val iconTint = if (isNight) NightRed.copy(alpha = 0.7f) else Color.White.copy(alpha = 0.78f)
    val accentDot = if (isNight) NightRedDim.copy(alpha = 0.35f) else Color(0x33F7BE2B)

    Box(
        modifier = modifier.background(Brush.linearGradient(gradientColors)),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawCircle(
                color = accentDot,
                radius = size.minDimension * 0.45f,
                center = Offset(size.width * 0.82f, size.height * 0.22f),
            )
            drawCircle(
                color = Color.White.copy(alpha = if (isNight) 0.03f else 0.08f),
                radius = size.minDimension * 0.32f,
                center = Offset(size.width * 0.18f, size.height * 0.80f),
            )
        }
        if (showIcon) {
            Icon(
                imageVector = if (group != null) taxonGroupIcon(group) else Icons.Filled.Eco,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(iconSize),
            )
        }
    }
}
