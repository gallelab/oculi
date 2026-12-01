package org.gallelab.oculi.ui.preview

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Eco
import androidx.compose.material.icons.filled.FlutterDash
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Hearing
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Park
import androidx.compose.material.icons.filled.PestControl
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.gallelab.oculi.R
import org.gallelab.oculi.data.TaxonGroup
import org.gallelab.oculi.ui.components.BottomSheetDragHandle
import org.gallelab.oculi.ui.components.CircularIconButton
import org.gallelab.oculi.ui.components.LocalFieldPhoto
import org.gallelab.oculi.ui.components.OfflinePill
import org.gallelab.oculi.ui.components.SpeciesArtworkPlaceholder
import org.gallelab.oculi.ui.theme.NightBg
import org.gallelab.oculi.ui.theme.NightBorder
import org.gallelab.oculi.ui.theme.NightRed
import org.gallelab.oculi.ui.theme.NightRedBright
import org.gallelab.oculi.ui.theme.NightRedDim
import org.gallelab.oculi.ui.theme.NightSurface
import org.gallelab.oculi.ui.theme.NightSurfaceHigh
import org.gallelab.oculi.ui.theme.OculiMonoStyle
import org.gallelab.oculi.ui.theme.OculiRadii
import org.gallelab.oculi.ui.theme.OculiSpacing
import org.gallelab.oculi.ui.theme.OculiTheme
import org.gallelab.oculi.ui.theme.OnBackgroundInk
import org.gallelab.oculi.ui.theme.OnPrimaryContainerMist
import org.gallelab.oculi.ui.theme.PrimaryContainerForest

private data class SampleSightingCard(
    val commonName: String,
    val scientificName: String,
    val slug: String,
    val group: TaxonGroup,
    val count: Int,
    val placeholderIcon: ImageVector? = null,
)

private val SAMPLE_SIGHTINGS = listOf(
    SampleSightingCard("Guayacán amarillo", "Handroanthus chrysanthus", "handroanthus-chrysanthus", TaxonGroup.TREES, 3),
    SampleSightingCard("Barranquero andino", "Momotus aequatorialis", "momotus-aequatorialis", TaxonGroup.BIRDS, 4),
    SampleSightingCard("Yarumo blanco", "Cecropia telealba", "cecropia", TaxonGroup.TREES, 2, Icons.Filled.Eco),
    SampleSightingCard("Rana del Cauca", "Andinobates bombetes", "andinobates-bombetes", TaxonGroup.FROGS, 1, Icons.Filled.PestControl),
)

/**
 * Stitch 5B ("Mapa y colección") preview screen — UI-only with sample data, gated by feature flag.
 */
@Composable
fun MapCollectionPreviewScreen(
    previewEnabled: Boolean,
    onEnablePreview: () -> Unit,
    onOpenCollection: () -> Unit,
) {
    if (!previewEnabled) {
        FutureSliceGatedPlaceholder(
            onEnablePreview = onEnablePreview,
            onOpenCollection = onOpenCollection,
        )
        return
    }

    var selectedGroup by remember { mutableStateOf(TaxonGroup.TREES) }
    val isNight = OculiTheme.colors.isNightMode
    val cardBorder = if (isNight) BorderStroke(1.dp, OculiTheme.colors.nightBorder) else null

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState()),
    ) {
        // Top Offline Map of Cali & Western Mountains (local bundled WebP)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(410.dp),
        ) {
            LocalFieldPhoto(
                resId = R.drawable.stitch_map_cali_farallones,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
            )

            // Persistent Top-Bar Offline Pill
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(OculiSpacing.GutterMd),
            ) {
                OfflinePill(modifier = Modifier.align(Alignment.TopEnd))
            }

            // Custom Green Cluster Pins (12, 5, 3)
            MapClusterPin(
                count = "12",
                size = 44.dp,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 56.dp, top = 80.dp),
            )
            MapClusterPin(
                count = "5",
                size = 40.dp,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 64.dp, top = 144.dp),
            )
            MapClusterPin(
                count = "3",
                size = 36.dp,
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 84.dp),
            )

            // Individual teardrop pins (park, flutter_dash)
            MapTeardropPin(
                icon = Icons.Filled.Park,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 112.dp),
            )
            MapTeardropPin(
                icon = Icons.Filled.FlutterDash,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 64.dp, bottom = 96.dp),
            )

            // OSM Attribution
            Surface(
                shape = OculiRadii.Sm,
                color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.85f),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 12.dp, bottom = 32.dp),
            ) {
                Text(
                    text = stringResource(R.string.map_osm_attribution),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }

        // Draggable Bottom Sheet: Mi colección
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .offset(y = (-24).dp),
            shape = OculiRadii.SheetTop,
            color = MaterialTheme.colorScheme.surface,
            shadowElevation = if (isNight) 0.dp else 10.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = OculiSpacing.GutterMd, vertical = OculiSpacing.GutterSm),
                verticalArrangement = Arrangement.spacedBy(OculiSpacing.GutterMd),
            ) {
                BottomSheetDragHandle(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .padding(top = OculiSpacing.GutterXs),
                )

                // Header + Gamification Progress Line + Menu Icon
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(OculiSpacing.GutterXs),
                    ) {
                        Text(
                            text = stringResource(R.string.guide_title),
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.map_progress_sample),
                            style = OculiMonoStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        LinearProgressIndicator(
                            progress = { 18f / 66f },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(OculiRadii.Pill),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            gapSize = 0.dp,
                            drawStopIndicator = {},
                        )
                    }
                    Spacer(modifier = Modifier.width(OculiSpacing.GutterSm))
                    CircularIconButton(
                        icon = Icons.Filled.MoreVert,
                        contentDescription = stringResource(R.string.map_export_a11y),
                        onClick = {},
                    )
                }

                // Filter Chips (Stitch 5B)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(OculiSpacing.GutterSm),
                ) {
                    val groups = listOf(
                        TaxonGroup.TREES to R.string.guide_group_trees,
                        TaxonGroup.BIRDS to R.string.guide_group_birds,
                        TaxonGroup.FROGS to R.string.guide_group_frogs,
                        TaxonGroup.INSECTS to R.string.guide_group_insects,
                    )
                    for ((group, labelRes) in groups) {
                        val selected = selectedGroup == group
                        Surface(
                            onClick = { selectedGroup = group },
                            shape = OculiRadii.Pill,
                            color = if (selected) {
                                OculiTheme.colors.guayacanContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLowest
                            },
                            contentColor = if (selected) {
                                OculiTheme.colors.onGuayacanContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            shadowElevation = if (isNight) 0.dp else 2.dp,
                            modifier = Modifier.heightIn(min = 36.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = OculiSpacing.GutterMd, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(OculiSpacing.GutterXs),
                            ) {
                                if (selected) {
                                    Icon(
                                        imageVector = Icons.Filled.Check,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                                Text(
                                    text = stringResource(labelRes),
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            }
                        }
                    }
                }

                // 2x2 Square Collection Cards Grid (Stitch 5B)
                val rows = SAMPLE_SIGHTINGS.chunked(2)
                for (rowItems in rows) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(OculiSpacing.GutterSm),
                    ) {
                        for (item in rowItems) {
                            Surface(
                                shape = OculiRadii.Lg,
                                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                                shadowElevation = if (isNight) 0.dp else 2.dp,
                                border = cardBorder,
                                modifier = Modifier.weight(1f),
                            ) {
                                Column(
                                    modifier = Modifier.padding(OculiSpacing.GutterSm),
                                    verticalArrangement = Arrangement.spacedBy(OculiSpacing.GutterSm),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .aspectRatio(1f)
                                            .clip(OculiRadii.Md)
                                            .background(MaterialTheme.colorScheme.surfaceContainer),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (item.placeholderIcon != null) {
                                            Icon(
                                                imageVector = item.placeholderIcon,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(40.dp),
                                            )
                                        } else {
                                            SpeciesArtworkPlaceholder(
                                                group = item.group,
                                                slug = item.slug,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                        }
                                        Surface(
                                            shape = OculiRadii.Pill,
                                            color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.90f),
                                            shadowElevation = if (isNight) 0.dp else 2.dp,
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(OculiSpacing.GutterSm),
                                        ) {
                                            Text(
                                                text = item.count.toString(),
                                                style = OculiMonoStyle,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                            )
                                        }
                                    }
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = item.commonName,
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = item.scientificName,
                                            style = MaterialTheme.typography.bodySmall,
                                            fontStyle = FontStyle.Italic,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MapTeardropPin(
    icon: ImageVector,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .size(32.dp)
            .rotate(-45f),
        shape = RoundedCornerShape(
            topStart = 16.dp,
            topEnd = 16.dp,
            bottomEnd = 16.dp,
            bottomStart = 0.dp,
        ),
        color = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        shadowElevation = 4.dp,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier
                    .size(16.dp)
                    .rotate(45f),
            )
        }
    }
}

@Composable
private fun FutureSliceGatedPlaceholder(
    onEnablePreview: () -> Unit,
    onOpenCollection: () -> Unit,
) {
    val isNight = OculiTheme.colors.isNightMode
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .padding(OculiSpacing.PageMargin),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.nav_map),
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            OfflinePill()
        }

        Surface(
            shape = OculiRadii.Xl,
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            shadowElevation = if (isNight) 0.dp else 2.dp,
            border = if (isNight) BorderStroke(1.dp, OculiTheme.colors.nightBorder) else null,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(OculiSpacing.GutterLg),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(OculiSpacing.GutterMd),
            ) {
                Surface(
                    shape = CircleShape,
                    color = OculiTheme.colors.guayacanContainer,
                    modifier = Modifier.size(56.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.Map,
                            contentDescription = null,
                            tint = OculiTheme.colors.onGuayacanContainer,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                }
                Text(
                    text = stringResource(R.string.preview_disabled_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = stringResource(R.string.preview_disabled_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Button(
                    onClick = onEnablePreview,
                    shape = OculiRadii.Pill,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp),
                ) {
                    Text(
                        text = stringResource(R.string.preview_enable_cta),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
                OutlinedButton(
                    onClick = onOpenCollection,
                    shape = OculiRadii.Pill,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = OculiSpacing.MinTouchTarget),
                ) {
                    Text(
                        text = stringResource(R.string.nav_collection),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(OculiSpacing.GutterMd))
    }
}

@Composable
private fun MapClusterPin(
    count: String,
    size: Dp = 42.dp,
    containerColor: Color = MaterialTheme.colorScheme.primary,
    contentColor: Color = MaterialTheme.colorScheme.onPrimary,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.size(size),
        shape = CircleShape,
        color = containerColor,
        contentColor = contentColor,
        shadowElevation = 4.dp,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(text = count, style = OculiMonoStyle)
        }
    }
}

/**
 * Stitch 7 ("Escuchando — Aves") preview screen — UI-only with sample data.
 */
@Composable
fun ListeningPreviewScreen(
    onBack: () -> Unit,
) {
    val isNight = OculiTheme.colors.isNightMode
    val cardBorder = if (isNight) BorderStroke(1.dp, OculiTheme.colors.nightBorder) else null

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .padding(OculiSpacing.PageMargin),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(OculiSpacing.GutterMd),
        ) {
            // Top bar: Back + Escuchando / 00:18 · Aves + Offline Pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(OculiSpacing.GutterSm),
                ) {
                    CircularIconButton(
                        icon = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.photo_back_to_camera),
                        onClick = onBack,
                    )
                    Column {
                        Text(
                            text = stringResource(R.string.listening_title),
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.listening_timer_sample),
                            style = OculiMonoStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                OfflinePill()
            }

            // Scrolling Spectrogram Card (Stitch 7)
            val specBg = if (isNight) NightSurface else OnBackgroundInk
            val harmonicColor = if (isNight) NightRed else OnPrimaryContainerMist
            val chirpColor = OculiTheme.colors.guayacan
            Surface(
                shape = OculiRadii.Lg,
                color = specBg,
                shadowElevation = if (isNight) 0.dp else 4.dp,
                border = cardBorder,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(176.dp),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(OculiSpacing.GutterMd),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("8 kHz", style = OculiMonoStyle, color = harmonicColor)
                        Surface(
                            shape = OculiRadii.Pill,
                            color = if (isNight) NightSurfaceHigh else PrimaryContainerForest,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.GraphicEq,
                                    contentDescription = null,
                                    tint = harmonicColor,
                                    modifier = Modifier.size(14.dp),
                                )
                                Text(
                                    text = stringResource(R.string.listening_live_pill),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = harmonicColor,
                                )
                            }
                        }
                    }

                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(84.dp),
                    ) {
                        val w = size.width
                        val h = size.height
                        for (frac in listOf(0.25f, 0.56f, 0.85f)) {
                            drawLine(
                                color = Color.White.copy(alpha = 0.15f),
                                start = Offset(0f, h * frac),
                                end = Offset(w, h * frac),
                                strokeWidth = 1.dp.toPx(),
                            )
                        }
                        val harmonic1 = Path().apply {
                            moveTo(w * 0.03f, h * 0.70f)
                            quadraticTo(w * 0.12f, h * 0.35f, w * 0.24f, h * 0.55f)
                            quadraticTo(w * 0.34f, h * 0.42f, w * 0.45f, h * 0.65f)
                        }
                        val harmonic2 = Path().apply {
                            moveTo(w * 0.52f, h * 0.72f)
                            quadraticTo(w * 0.65f, h * 0.28f, w * 0.78f, h * 0.50f)
                            quadraticTo(w * 0.88f, h * 0.35f, w * 0.96f, h * 0.58f)
                        }
                        drawPath(harmonic1, color = harmonicColor.copy(alpha = 0.7f), style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round))
                        drawPath(harmonic2, color = harmonicColor.copy(alpha = 0.75f), style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round))

                        val chirps = listOf(0.16f to 0.24f, 0.28f to 0.35f, 0.60f to 0.68f, 0.74f to 0.83f, 0.87f to 0.95f)
                        for ((x0, x1) in chirps) {
                            val xm = (x0 + x1) / 2f
                            val p = Path().apply {
                                moveTo(w * x0, h * 0.40f)
                                lineTo(w * xm, h * 0.16f)
                                lineTo(w * x1, h * 0.34f)
                            }
                            drawPath(p, color = chirpColor, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("2 kHz", style = OculiMonoStyle, color = harmonicColor)
                        Text(
                            text = stringResource(R.string.listening_peak_sample),
                            style = OculiMonoStyle,
                            color = chirpColor,
                        )
                    }
                }
            }

            // Detected species list
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.listening_detected_header),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.listening_detected_count),
                    style = OculiMonoStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            DetectedBirdCard(
                commonName = "Bichofué gritón",
                scientificName = "Pitangus sulphuratus",
                slug = "pitangus-sulphuratus",
                singing = true,
                timeAgo = null,
            )
            DetectedBirdCard(
                commonName = "Barranquero andino",
                scientificName = "Momotus aequatorialis",
                slug = "momotus-aequatorialis",
                singing = true,
                timeAgo = null,
            )
            DetectedBirdCard(
                commonName = "Azulejo común",
                scientificName = "Thraupis episcopus",
                slug = "thraupis-episcopus",
                singing = false,
                timeAgo = stringResource(R.string.listening_recent_sample),
            )
        }

        // Bottom Stop button in thumb reach
        Button(
            onClick = onBack,
            shape = OculiRadii.Pill,
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
            elevation = ButtonDefaults.buttonElevation(defaultElevation = 4.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = OculiSpacing.GutterSm)
                .heightIn(min = 56.dp),
        ) {
            Icon(
                imageVector = Icons.Filled.Stop,
                contentDescription = null,
                modifier = Modifier.size(22.dp),
            )
            Spacer(modifier = Modifier.width(OculiSpacing.GutterSm))
            Text(
                text = stringResource(R.string.listening_stop),
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

@Composable
private fun DetectedBirdCard(
    commonName: String,
    scientificName: String,
    slug: String,
    singing: Boolean,
    timeAgo: String?,
) {
    val isNight = OculiTheme.colors.isNightMode
    val bg = if (singing) OculiTheme.colors.guayacanContainer else MaterialTheme.colorScheme.surfaceContainerLowest
    val fg = if (singing) OculiTheme.colors.onGuayacanContainer else MaterialTheme.colorScheme.onSurface
    val subFg = if (singing) OculiTheme.colors.onGuayacanContainer else MaterialTheme.colorScheme.onSurfaceVariant

    Surface(
        shape = OculiRadii.Lg,
        color = bg,
        shadowElevation = if (isNight) 0.dp else if (singing) 4.dp else 1.dp,
        border = if (singing) {
            BorderStroke(2.dp, OculiTheme.colors.guayacan)
        } else if (isNight) {
            BorderStroke(1.dp, OculiTheme.colors.nightBorder)
        } else {
            null
        },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(OculiSpacing.GutterSm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OculiSpacing.GutterMd),
        ) {
            SpeciesArtworkPlaceholder(
                group = TaxonGroup.BIRDS,
                slug = slug,
                modifier = Modifier
                    .size(64.dp)
                    .clip(OculiRadii.Md),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(OculiSpacing.GutterXs),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = commonName,
                        style = MaterialTheme.typography.titleMedium,
                        color = fg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (singing) {
                        Surface(
                            shape = OculiRadii.Pill,
                            color = OculiTheme.colors.guayacan,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.GraphicEq,
                                    contentDescription = null,
                                    tint = OculiTheme.colors.onGuayacan,
                                    modifier = Modifier.size(14.dp),
                                )
                                Text(
                                    text = stringResource(R.string.listening_singing_pill),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = OculiTheme.colors.onGuayacan,
                                )
                            }
                        }
                    } else if (timeAgo != null) {
                        Text(
                            text = timeAgo,
                            style = OculiMonoStyle,
                            color = subFg,
                        )
                    }
                }
                Text(
                    text = scientificName,
                    style = MaterialTheme.typography.bodySmall,
                    fontStyle = FontStyle.Italic,
                    color = subFg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * Stitch 6 ("Modo noche") OLED true-black + red night-vision audio preview screen.
 */
@Composable
fun NightModePreviewScreen(
    onExit: () -> Unit,
) {
    val waveformBars = listOf(8, 16, 28, 12, 32, 36, 20, 12, 28, 16, 32, 16, 24, 8, 8, 8)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(NightBg)
            .statusBarsPadding()
            .padding(horizontal = OculiSpacing.GutterMd, vertical = OculiSpacing.GutterLg),
        verticalArrangement = Arrangement.SpaceBetween,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(OculiSpacing.GutterSm),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularIconButton(
                    icon = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.night_mode_exit_hint),
                    onClick = onExit,
                    containerColor = NightSurface,
                    contentColor = NightRed,
                    border = BorderStroke(1.dp, NightBorder),
                )

                Surface(
                    onClick = onExit,
                    shape = OculiRadii.Pill,
                    color = NightSurfaceHigh,
                    contentColor = NightRedBright,
                    border = BorderStroke(1.dp, NightRed),
                    modifier = Modifier.heightIn(min = 44.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(OculiSpacing.GutterSm),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DarkMode,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = stringResource(R.string.night_mode_title),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }

                OfflinePill(forceNightStyle = true)
            }

            Text(
                text = stringResource(R.string.night_mode_exit_hint),
                style = MaterialTheme.typography.bodySmall,
                color = NightRed,
                textAlign = TextAlign.Center,
            )
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(OculiSpacing.GutterLg),
        ) {
            Surface(
                onClick = {},
                shape = CircleShape,
                color = NightSurfaceHigh,
                contentColor = NightRedBright,
                border = BorderStroke(2.dp, NightRed),
                modifier = Modifier.size(128.dp),
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Mic,
                        contentDescription = null,
                        modifier = Modifier.size(40.dp),
                    )
                    Spacer(modifier = Modifier.height(OculiSpacing.GutterXs))
                    Text(
                        text = stringResource(R.string.night_mode_record),
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(OculiSpacing.GutterSm),
                modifier = Modifier.fillMaxWidth(0.78f),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(40.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    for (barH in waveformBars) {
                        val barColor = when {
                            barH >= 28 -> NightRedBright
                            barH >= 16 -> NightRed
                            else -> NightRedDim
                        }
                        Box(
                            modifier = Modifier
                                .width(4.dp)
                                .height(barH.dp)
                                .clip(OculiRadii.Pill)
                                .background(barColor),
                        )
                    }
                }
                Text(
                    text = stringResource(R.string.night_mode_timer_sample),
                    style = OculiMonoStyle,
                    color = NightRed,
                )
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OculiSpacing.GutterSm),
        ) {
            Icon(
                imageVector = Icons.Filled.Hearing,
                contentDescription = null,
                tint = NightRedBright,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = buildAnnotatedString {
                    append(stringResource(R.string.night_mode_result_prefix))
                    append(" ")
                    withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                        append("Andinobates bombetes")
                    }
                    append(" ")
                    append(stringResource(R.string.night_mode_result_suffix))
                },
                style = MaterialTheme.typography.bodyMedium,
                color = NightRedBright,
                textAlign = TextAlign.Center,
            )
        }
    }
}
