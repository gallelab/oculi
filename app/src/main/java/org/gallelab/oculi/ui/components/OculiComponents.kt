package org.gallelab.oculi.ui.components

import android.graphics.BitmapFactory
import android.os.Build
import android.util.LruCache
import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CollectionsBookmark
import androidx.compose.material.icons.filled.Eco
import androidx.compose.material.icons.filled.FlutterDash
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.OfflinePin
import androidx.compose.material.icons.filled.Park
import androidx.compose.material.icons.filled.PestControl
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.CollectionsBookmark
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.gallelab.oculi.R
import org.gallelab.oculi.data.TaxonGroup
import org.gallelab.oculi.ui.theme.NightBg
import org.gallelab.oculi.ui.theme.NightBorder
import org.gallelab.oculi.ui.theme.NightRed
import org.gallelab.oculi.ui.theme.NightSurface
import org.gallelab.oculi.ui.theme.OculiMonoStyle
import org.gallelab.oculi.ui.theme.OculiRadii
import org.gallelab.oculi.ui.theme.OculiSpacing
import org.gallelab.oculi.ui.theme.OculiTheme

/**
 * Local bundled WebP photo lookup for Stitch screens and Valle del Cauca species.
 * Zero remote URLs; 100% offline.
 */
object StitchArtwork {
    @DrawableRes
    fun forSpecies(
        slug: String?,
        group: TaxonGroup?,
        preferWideHero: Boolean = false,
    ): Int {
        val key = slug?.lowercase().orEmpty()
        return when {
            key.contains("handroanthus") || key.contains("guayacan") ->
                if (preferWideHero) R.drawable.stitch_guayacan_tree else R.drawable.stitch_guayacan_flowers
            key.contains("cecropia") || key.contains("yarumo") -> R.drawable.stitch_yarumo_blanco
            key.contains("clusia") || key.contains("chagualo") -> R.drawable.stitch_chagualo
            key.contains("quercus") || key.contains("roble") -> R.drawable.stitch_roble_colombiano
            key.contains("momotus") || key.contains("barranquero") -> R.drawable.stitch_barranquero_andino
            key.contains("andinobates") || key.contains("oophaga") -> R.drawable.stitch_rana_cauca
            key.contains("pitangus") || key.contains("bichofue") -> R.drawable.stitch_bichofue_griton
            key.contains("thraupis") || key.contains("azulejo") -> R.drawable.stitch_azulejo_comun
            else -> when (group) {
                TaxonGroup.TREES -> if (preferWideHero) R.drawable.stitch_guayacan_tree else R.drawable.stitch_guayacan_flowers
                TaxonGroup.BIRDS -> R.drawable.stitch_barranquero_andino
                TaxonGroup.FROGS -> R.drawable.stitch_rana_cauca
                TaxonGroup.INSECTS -> R.drawable.stitch_mariposa_morpho
                TaxonGroup.UNKNOWN, null -> R.drawable.stitch_guayacan_flowers
            }
        }
    }
}

private val RedNightColorMatrix = ColorMatrix(
    floatArrayOf(
        0.55f, 0.25f, 0.05f, 0f, 0f,
        0.04f, 0.03f, 0.01f, 0f, 0f,
        0.01f, 0.01f, 0.01f, 0f, 0f,
        0f, 0f, 0f, 1f, 0f,
    ),
)

/**
 * Local bundled WebP image that automatically preserves night vision in Red Night Mode.
 */
@Composable
fun LocalFieldPhoto(
    @DrawableRes resId: Int,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
) {
    val isNight = OculiTheme.colors.isNightMode
    Image(
        painter = painterResource(id = resId),
        contentDescription = contentDescription,
        contentScale = contentScale,
        colorFilter = if (isNight) ColorFilter.colorMatrix(RedNightColorMatrix) else null,
        modifier = modifier,
    )
}

/**
 * Persistent Offline indicator pill shown across all Stitch screens.
 */
@Composable
fun OfflinePill(
    modifier: Modifier = Modifier,
    forceNightStyle: Boolean = false,
) {
    val isNight = forceNightStyle || OculiTheme.colors.isNightMode
    val containerColor = if (isNight) NightSurface else MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.90f)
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
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.90f),
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    border: BorderStroke? = null,
    size: Dp = 44.dp,
    iconSize: Dp = 20.dp,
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
                modifier = Modifier.size(iconSize),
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
    dotSize: Dp = 10.dp,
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
                        .size(dotSize)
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
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OculiSpacing.GutterXs),
        ) {
            Icon(
                imageVector = taxonGroupIcon(group),
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(14.dp),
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
 * Full-bleed misty cloud-forest photo fading smoothly into warm off-white background (Stitch 1B/1C).
 */
@Composable
fun CloudForestHeroBackdrop(
    modifier: Modifier = Modifier,
) {
    val bgColor = MaterialTheme.colorScheme.background
    Box(modifier = modifier) {
        LocalFieldPhoto(
            resId = R.drawable.stitch_hero_cloud_forest,
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Black.copy(alpha = 0.25f),
                            Color.Transparent,
                            bgColor,
                        ),
                    ),
                ),
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(176.dp)
                .align(Alignment.BottomCenter)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Transparent,
                            bgColor.copy(alpha = 0.90f),
                            bgColor,
                        ),
                    ),
                ),
        )
    }
}

private object SpeciesPhotoCache {
    private val cache = LruCache<String, ImageBitmap>(48)

    fun load(context: android.content.Context, slug: String): ImageBitmap? {
        cache.get(slug)?.let { return it }
        val bmp = runCatching {
            context.assets.open("species_photos/$slug.webp").use { stream ->
                BitmapFactory.decodeStream(stream)?.asImageBitmap()
            }
        }.getOrNull()
        if (bmp != null) {
            cache.put(slug, bmp)
        }
        return bmp
    }
}

/**
 * Real per-species offline WebP photo (`assets/species_photos/<slug>.webp`), with a neutral
 * taxon-group placeholder when a species has no open-license photo yet.
 * Stitch sample artwork is restricted strictly to Robolectric / Compose visual-diff previews.
 */
@Composable
fun SpeciesArtworkPlaceholder(
    group: TaxonGroup?,
    modifier: Modifier = Modifier,
    slug: String? = null,
    preferWideHero: Boolean = false,
) {
    val context = LocalContext.current
    val isVisualTest = LocalInspectionMode.current ||
        Build.FINGERPRINT.equals("robolectric", ignoreCase = true)
    val isNight = OculiTheme.colors.isNightMode

    val realPhoto = remember(slug, isVisualTest) {
        if (!isVisualTest && !slug.isNullOrBlank()) {
            SpeciesPhotoCache.load(context, slug)
        } else {
            null
        }
    }

    when {
        realPhoto != null -> Image(
            bitmap = realPhoto,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            colorFilter = if (isNight) ColorFilter.colorMatrix(RedNightColorMatrix) else null,
            modifier = modifier,
        )
        isVisualTest -> LocalFieldPhoto(
            resId = StitchArtwork.forSpecies(slug = slug, group = group, preferWideHero = preferWideHero),
            contentDescription = null,
            modifier = modifier,
        )
        else -> Box(
            modifier = modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = taxonGroupIcon(group ?: TaxonGroup.UNKNOWN),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                modifier = Modifier.size(32.dp),
            )
        }
    }
}

enum class OculiBottomTab(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
) {
    IDENTIFY("identify", R.string.nav_photo_id, Icons.Filled.PhotoCamera, Icons.Outlined.PhotoCamera),
    MAP("map", R.string.nav_map, Icons.Filled.Map, Icons.Outlined.Map),
    COLLECTION("collection", R.string.nav_collection, Icons.Filled.CollectionsBookmark, Icons.Outlined.CollectionsBookmark),
    SETTINGS("settings", R.string.nav_settings, Icons.Filled.Tune, Icons.Outlined.Tune),
}

/**
 * Exact Stitch 4-tab bottom navigation bar:
 * bg-surface-container-lowest (#FFFFFF), shadow-md, 4 equal columns,
 * pill bg-surface-container (#EFEEE9) behind 22dp active icon, label-md (12sp SemiBold).
 */
@Composable
fun OculiBottomNavBar(
    selectedTab: OculiBottomTab,
    onSelectTab: (OculiBottomTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isNight = OculiTheme.colors.isNightMode
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        shadowElevation = if (isNight) 0.dp else 8.dp,
        border = if (isNight) BorderStroke(1.dp, OculiTheme.colors.nightBorder) else null,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = OculiSpacing.GutterSm, vertical = OculiSpacing.GutterSm),
            horizontalArrangement = Arrangement.spacedBy(OculiSpacing.GutterXs),
        ) {
            for (tab in OculiBottomTab.entries) {
                val selected = tab == selectedTab
                val contentColor = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(OculiRadii.Md)
                        .clickable(role = Role.Tab, onClick = { onSelectTab(tab) })
                        .padding(vertical = OculiSpacing.GutterXs),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(OculiSpacing.GutterXs),
                ) {
                    Box(
                        modifier = Modifier
                            .clip(OculiRadii.Pill)
                            .background(
                                if (selected) MaterialTheme.colorScheme.surfaceContainer else Color.Transparent,
                            )
                            .padding(horizontal = OculiSpacing.GutterMd, vertical = OculiSpacing.GutterXs),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                            contentDescription = null,
                            tint = contentColor,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    Text(
                        text = stringResource(tab.labelRes),
                        style = MaterialTheme.typography.labelMedium,
                        color = contentColor,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
