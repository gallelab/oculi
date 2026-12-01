package org.gallelab.oculi.ui.tier

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.gallelab.oculi.R
import org.gallelab.oculi.download.ModelTier
import org.gallelab.oculi.download.TierRecommendation
import org.gallelab.oculi.download.TierRecommender
import org.gallelab.oculi.ui.components.BottomSheetDragHandle
import org.gallelab.oculi.ui.components.CircularIconButton
import org.gallelab.oculi.ui.components.CloudForestHeroBackdrop
import org.gallelab.oculi.ui.components.OfflinePill
import org.gallelab.oculi.ui.theme.OculiRadii
import org.gallelab.oculi.ui.theme.OculiSpacing
import org.gallelab.oculi.ui.theme.OculiTheme

/**
 * Welcome & Tier Selection screen styled pixel-faithfully after Stitch 1B ("Bienvenida — Lista para descargar").
 */
@Composable
fun TierSelectionScreen(
    proAvailableInManifest: Boolean,
    onTierConfirmed: (ModelTier) -> Unit,
    initialTier: ModelTier? = null,
    onBack: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    var recommendation by remember { mutableStateOf<TierRecommendation?>(null) }
    var selectedTier by remember { mutableStateOf(initialTier ?: ModelTier.BASIC) }
    var showTierPicker by remember { mutableStateOf(onBack != null) }

    LaunchedEffect(proAvailableInManifest) {
        val rec = withContext(Dispatchers.Default) {
            TierRecommender.evaluateDevice(context, proAvailableInManifest)
        }
        recommendation = rec
        if (initialTier == null) {
            selectedTier = rec.recommendedTier
        }
    }

    TierWelcomeContent(
        selectedTier = selectedTier,
        recommendedTier = recommendation?.recommendedTier ?: ModelTier.BASIC,
        proAvailableInManifest = proAvailableInManifest,
        showTierPicker = showTierPicker,
        onToggleTierPicker = { showTierPicker = !showTierPicker },
        onSelectTier = { selectedTier = it },
        onConfirm = { onTierConfirmed(selectedTier) },
        onBack = onBack,
    )
}

@Composable
fun TierWelcomeContent(
    selectedTier: ModelTier,
    recommendedTier: ModelTier,
    proAvailableInManifest: Boolean,
    showTierPicker: Boolean,
    onToggleTierPicker: () -> Unit,
    onSelectTier: (ModelTier) -> Unit,
    onConfirm: () -> Unit,
    onBack: (() -> Unit)? = null,
) {
    val isNight = OculiTheme.colors.isNightMode
    val tierDisplay = if (selectedTier == ModelTier.BASIC) "Básico" else "Pro"

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // Full-bleed misty cloud-forest photo fading smoothly into warm off-white background
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                CloudForestHeroBackdrop(modifier = Modifier.fillMaxSize())

                // Top bar: Back (if opened from Settings) or "Valle del Cauca" pill + Persistent Offline Pill
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = OculiSpacing.GutterMd, vertical = OculiSpacing.GutterMd),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (onBack != null) {
                        CircularIconButton(
                            icon = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.ficha_back),
                            onClick = onBack,
                        )
                    } else {
                        Surface(
                            shape = OculiRadii.Pill,
                            color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.90f),
                            shadowElevation = if (isNight) 0.dp else 2.dp,
                        ) {
                            Text(
                                text = stringResource(R.string.region_badge_valle),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                    }

                    OfflinePill()
                }

                // Large App Name "Oculi" & Tagline Over Fade
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(horizontal = OculiSpacing.GutterLg, vertical = OculiSpacing.GutterLg),
                    verticalArrangement = Arrangement.spacedBy(OculiSpacing.GutterXs),
                ) {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.displayLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = stringResource(R.string.app_subtitle),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Clean Rounded Bottom Sheet (Stitch 1B)
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = OculiRadii.SheetTop,
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                shadowElevation = if (isNight) 0.dp else 10.dp,
                border = if (isNight) BorderStroke(1.dp, OculiTheme.colors.nightBorder) else null,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .verticalScroll(rememberScrollState())
                        .padding(
                            start = OculiSpacing.GutterLg,
                            end = OculiSpacing.GutterLg,
                            top = OculiSpacing.GutterMd,
                            bottom = OculiSpacing.GutterLg,
                        ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(OculiSpacing.GutterMd),
                ) {
                    BottomSheetDragHandle()

                    Text(
                        text = stringResource(R.string.tier_compatible_summary, tierDisplay),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )

                    AnimatedVisibility(visible = showTierPicker) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(OculiSpacing.GutterSm),
                        ) {
                            TierOptionCard(
                                title = stringResource(R.string.tier_basic_title),
                                description = stringResource(R.string.tier_basic_desc),
                                selected = selectedTier == ModelTier.BASIC,
                                recommended = recommendedTier == ModelTier.BASIC,
                                enabled = true,
                                onSelect = { onSelectTier(ModelTier.BASIC) },
                            )

                            TierOptionCard(
                                title = stringResource(R.string.tier_pro_title),
                                description = if (proAvailableInManifest) {
                                    stringResource(R.string.tier_pro_desc)
                                } else {
                                    stringResource(R.string.tier_pro_unavailable)
                                },
                                selected = selectedTier == ModelTier.PRO,
                                recommended = recommendedTier == ModelTier.PRO,
                                enabled = proAvailableInManifest,
                                onSelect = { if (proAvailableInManifest) onSelectTier(ModelTier.PRO) },
                            )
                        }
                    }

                    // One Big Primary CTA in Thumb Reach (min-h 56dp, rounded-full, bg-primary)
                    Button(
                        onClick = onConfirm,
                        shape = OculiRadii.Pill,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        elevation = ButtonDefaults.buttonElevation(defaultElevation = 4.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Download,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(modifier = Modifier.size(OculiSpacing.GutterSm))
                        Text(
                            text = stringResource(R.string.packs_download_start, "250 MB"),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }

                    Text(
                        text = stringResource(R.string.tier_wifi_footnote),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )

                    TextButton(
                        onClick = onToggleTierPicker,
                        modifier = Modifier.heightIn(min = 40.dp),
                    ) {
                        Text(
                            text = stringResource(
                                if (showTierPicker) R.string.tier_hide_levels else R.string.tier_change_level,
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TierOptionCard(
    title: String,
    description: String,
    selected: Boolean,
    recommended: Boolean,
    enabled: Boolean,
    onSelect: () -> Unit,
) {
    val containerColor = if (selected) {
        OculiTheme.colors.guayacanContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }
    val contentColor = if (selected) {
        OculiTheme.colors.onGuayacanContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }

    Surface(
        onClick = onSelect,
        enabled = enabled,
        shape = OculiRadii.Lg,
        color = containerColor,
        contentColor = contentColor,
        border = if (selected) BorderStroke(1.5.dp, OculiTheme.colors.guayacan) else null,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(OculiSpacing.GutterMd),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(OculiSpacing.GutterSm),
        ) {
            RadioButton(
                selected = selected,
                onClick = if (enabled) onSelect else null,
                enabled = enabled,
            )
            Column(verticalArrangement = Arrangement.spacedBy(OculiSpacing.GutterXs)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                )
                if (recommended) {
                    Surface(
                        shape = OculiRadii.Pill,
                        color = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ) {
                        Text(
                            text = stringResource(R.string.tier_recommended_badge),
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (selected) {
                        OculiTheme.colors.onGuayacanContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
    }
}
