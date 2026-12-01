package org.gallelab.oculi.ui.ficha

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.gallelab.oculi.OculiApp
import org.gallelab.oculi.R
import org.gallelab.oculi.data.ChecklistEntry
import org.gallelab.oculi.data.FichaStatus
import org.gallelab.oculi.data.TaxonGroup
import org.gallelab.oculi.ui.components.CircularIconButton
import org.gallelab.oculi.ui.components.OfflinePill
import org.gallelab.oculi.ui.components.SpeciesArtworkPlaceholder
import org.gallelab.oculi.ui.components.TaxonGroupPill
import org.gallelab.oculi.ui.components.taxonGroupSingularLabel
import org.gallelab.oculi.ui.theme.OculiMonoStyle
import org.gallelab.oculi.ui.theme.OculiRadii
import org.gallelab.oculi.ui.theme.OculiSpacing
import org.gallelab.oculi.ui.theme.OculiTheme

/**
 * Checklist / Collection screen styled after Stitch 5B ("Mi colección").
 */
@Composable
fun ChecklistScreen(
    app: OculiApp,
    onOpenFicha: (String) -> Unit,
) {
    val allEntries = remember { app.checklistRepository.getAll() }
    var query by remember { mutableStateOf("") }
    var selectedGroup by remember { mutableStateOf<TaxonGroup?>(null) }

    val filtered = remember(allEntries, query, selectedGroup) {
        val q = query.trim().lowercase()
        allEntries.filter { entry ->
            val groupMatch = selectedGroup == null || entry.taxonGroup == selectedGroup
            val textMatch = q.isEmpty() ||
                entry.commonNameEs.lowercase().contains(q) ||
                entry.commonNameEn.lowercase().contains(q) ||
                entry.scientificName.lowercase().contains(q) ||
                entry.slug.lowercase().contains(q)
            groupMatch && textMatch
        }
    }

    val isNight = OculiTheme.colors.isNightMode

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .padding(horizontal = OculiSpacing.PageMargin),
        verticalArrangement = Arrangement.spacedBy(OculiSpacing.GutterMd),
    ) {
        Spacer(modifier = Modifier.height(OculiSpacing.GutterXs))

        // Header: Title + species count + persistent Offline Pill
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(R.string.guide_title),
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.guide_species_count, filtered.size),
                    style = OculiMonoStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            OfflinePill()
        }

        // Pill Search Field (min-h 48dp, surfaceContainerLowest)
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = {
                Text(
                    text = stringResource(R.string.guide_search_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.outline,
                )
            },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Filled.Search,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            singleLine = true,
            shape = OculiRadii.Pill,
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                focusedBorderColor = MaterialTheme.colorScheme.primary,
                unfocusedBorderColor = if (isNight) OculiTheme.colors.nightBorder else Color.Transparent,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = OculiSpacing.MinTouchTarget),
        )

        // Filter Chips (Warm off-white + Guayacán highlight, no green-on-green)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(OculiSpacing.GutterSm),
        ) {
            val groups = listOf(
                null to R.string.guide_group_all,
                TaxonGroup.TREES to R.string.guide_group_trees,
                TaxonGroup.BIRDS to R.string.guide_group_birds,
                TaxonGroup.FROGS to R.string.guide_group_frogs,
                TaxonGroup.INSECTS to R.string.guide_group_insects,
            )
            for ((group, labelRes) in groups) {
                val selected = selectedGroup == group
                FilterChip(
                    selected = selected,
                    onClick = { selectedGroup = group },
                    shape = OculiRadii.Pill,
                    leadingIcon = if (selected) {
                        {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    } else {
                        null
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                        labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        selectedContainerColor = OculiTheme.colors.guayacanContainer,
                        selectedLabelColor = OculiTheme.colors.onGuayacanContainer,
                        selectedLeadingIconColor = OculiTheme.colors.onGuayacanContainer,
                    ),
                    border = if (isNight) {
                        FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = selected,
                            borderColor = OculiTheme.colors.nightBorder,
                            selectedBorderColor = OculiTheme.colors.nightRed,
                        )
                    } else {
                        null
                    },
                    label = {
                        Text(
                            text = stringResource(labelRes),
                            style = MaterialTheme.typography.labelMedium,
                        )
                    },
                    modifier = Modifier.heightIn(min = OculiSpacing.MinTouchTarget),
                )
            }
        }

        // 2-Column Square Species Grid (Stitch 5B)
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            horizontalArrangement = Arrangement.spacedBy(OculiSpacing.GutterSm),
            verticalArrangement = Arrangement.spacedBy(OculiSpacing.GutterSm),
            contentPadding = PaddingValues(bottom = OculiSpacing.GutterMd),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(filtered, key = { it.slug }) { entry ->
                SpeciesGridCard(entry = entry, onClick = { onOpenFicha(entry.slug) })
            }
        }
    }
}

@Composable
private fun SpeciesGridCard(
    entry: ChecklistEntry,
    onClick: () -> Unit,
) {
    val isNight = OculiTheme.colors.isNightMode
    Surface(
        onClick = onClick,
        shape = OculiRadii.Lg,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        shadowElevation = if (isNight) 0.dp else 2.dp,
        border = if (isNight) BorderStroke(1.dp, OculiTheme.colors.nightBorder) else null,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(OculiSpacing.GutterSm),
            verticalArrangement = Arrangement.spacedBy(OculiSpacing.GutterSm),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(OculiRadii.Md),
            ) {
                SpeciesArtworkPlaceholder(
                    group = entry.taxonGroup,
                    iconSize = 40.dp,
                    modifier = Modifier.fillMaxSize(),
                )
                Surface(
                    shape = OculiRadii.Pill,
                    color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.90f),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(OculiSpacing.GutterSm),
                ) {
                    Text(
                        text = taxonGroupSingularLabel(entry.taxonGroup),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = entry.commonNameEs.ifBlank { entry.scientificName },
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (entry.isGenusLevel) "${entry.scientificName} sp." else entry.scientificName,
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

/**
 * Editorial Species Sheet styled after Stitch 4B ("Ficha de especie — Editorial")
 * and 4C ("Ficha de campo pendiente").
 */
@Composable
fun FichaScreen(
    app: OculiApp,
    slug: String,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val entry = remember(slug) { app.checklistRepository.findBySlug(slug) }
    val ficha = remember(slug) { app.fichaRepository.loadFicha(slug) }
    var selectedTabIndex by remember(slug) { mutableIntStateOf(0) }
    var questionText by remember(slug) { mutableStateOf("") }

    val sections = ficha.sections
    val safeIndex = selectedTabIndex.coerceIn(0, (sections.size - 1).coerceAtLeast(0))
    val readAloudHint = stringResource(R.string.ficha_read_aloud_unavailable)
    val isNight = OculiTheme.colors.isNightMode
    val cardBorder = if (isNight) BorderStroke(1.dp, OculiTheme.colors.nightBorder) else null

    fun jumpToSectionKeyword(vararg keywords: String) {
        val idx = sections.indexOfFirst { sec ->
            val lower = sec.heading.lowercase()
            keywords.any { lower.contains(it) }
        }
        if (idx >= 0) selectedTabIndex = idx
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
        ) {
            // Editorial Hero Header with local artwork + scrim + floating Read Aloud button
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(272.dp),
            ) {
                SpeciesArtworkPlaceholder(
                    group = entry?.taxonGroup,
                    iconSize = 72.dp,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Black.copy(alpha = 0.55f),
                                    Color.Black.copy(alpha = 0.15f),
                                    Color.Black.copy(alpha = 0.85f),
                                ),
                            ),
                        ),
                )

                // Top Bar: Back + Persistent Offline Pill
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(OculiSpacing.GutterMd),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularIconButton(
                        icon = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.ficha_back),
                        onClick = onBack,
                    )
                    OfflinePill()
                }

                // Bottom-left Species Name, Scientific Name & Group/Status Badges over Hero
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(
                            start = OculiSpacing.GutterMd,
                            end = 84.dp,
                            bottom = OculiSpacing.GutterLg,
                        ),
                    verticalArrangement = Arrangement.spacedBy(OculiSpacing.GutterXs),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(OculiSpacing.GutterXs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        entry?.let {
                            TaxonGroupPill(group = it.taxonGroup, solidAccent = true)
                        }
                        if (ficha.isGated) {
                            Surface(
                                shape = OculiRadii.Pill,
                                color = OculiTheme.colors.warningContainer,
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.EditNote,
                                        contentDescription = null,
                                        tint = OculiTheme.colors.onWarningContainer,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Text(
                                        text = stringResource(R.string.ficha_draft_badge),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = OculiTheme.colors.onWarningContainer,
                                    )
                                }
                            }
                        } else if (ficha.status == FichaStatus.VERIFIED) {
                            Surface(
                                shape = OculiRadii.Pill,
                                color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.90f),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Verified,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Text(
                                        text = stringResource(
                                            R.string.ficha_verified_banner,
                                            ficha.reviewedBy.ifBlank { "Oculi" },
                                        ),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                        }
                    }

                    Text(
                        text = entry?.commonNameEs?.ifBlank { slug } ?: slug,
                        style = MaterialTheme.typography.headlineMedium,
                        color = Color.White,
                    )
                    entry?.let {
                        Text(
                            text = if (it.isGenusLevel) "${it.scientificName} sp." else it.scientificName,
                            style = MaterialTheme.typography.bodyMedium,
                            fontStyle = FontStyle.Italic,
                            color = Color.White.copy(alpha = 0.92f),
                        )
                    }
                }

                // Floating Round "Leer en voz alta" button (Stitch 4B/4C)
                Surface(
                    onClick = {
                        if (!ficha.isGated) {
                            Toast.makeText(context, readAloudHint, Toast.LENGTH_SHORT).show()
                        }
                    },
                    enabled = !ficha.isGated,
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = if (ficha.isGated) 0.45f else 1f),
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    shadowElevation = if (isNight) 0.dp else 6.dp,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(OculiSpacing.GutterMd)
                        .size(56.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (ficha.isGated) {
                                Icons.AutoMirrored.Filled.VolumeOff
                            } else {
                                Icons.AutoMirrored.Filled.VolumeUp
                            },
                            contentDescription = stringResource(R.string.ficha_read_aloud),
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
            }

            // Segmented Pill Tabs + Section Content
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(OculiSpacing.GutterMd),
                verticalArrangement = Arrangement.spacedBy(OculiSpacing.GutterMd),
            ) {
                if (sections.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(OculiSpacing.GutterSm),
                    ) {
                        sections.forEachIndexed { idx, section ->
                            val selected = idx == safeIndex
                            Surface(
                                onClick = { selectedTabIndex = idx },
                                shape = OculiRadii.Pill,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerLowest
                                },
                                contentColor = if (selected) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                shadowElevation = if (!selected && !isNight) 1.dp else 0.dp,
                                border = if (!selected && isNight) BorderStroke(1.dp, OculiTheme.colors.nightBorder) else null,
                                modifier = Modifier.heightIn(min = 40.dp),
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                ) {
                                    Text(
                                        text = section.heading,
                                        style = MaterialTheme.typography.labelMedium,
                                    )
                                }
                            }
                        }
                    }
                }

                // Strict pending gate (Stitch 4C) vs Verified prose card (Stitch 4B)
                if (ficha.isGated) {
                    Surface(
                        shape = OculiRadii.Lg,
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        shadowElevation = if (isNight) 0.dp else 2.dp,
                        border = cardBorder,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(OculiSpacing.GutterLg),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(OculiSpacing.GutterSm),
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = OculiTheme.colors.warningContainer,
                                modifier = Modifier.size(48.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Filled.EditNote,
                                        contentDescription = null,
                                        tint = OculiTheme.colors.onWarningContainer,
                                        modifier = Modifier.size(24.dp),
                                    )
                                }
                            }
                            Text(
                                text = stringResource(R.string.ficha_pending_title),
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                textAlign = TextAlign.Center,
                            )
                            Text(
                                text = stringResource(
                                    if (ficha.status == FichaStatus.MISSING) {
                                        R.string.ficha_missing_banner
                                    } else {
                                        R.string.ficha_draft_banner
                                    },
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                } else {
                    val activeSection = sections.getOrNull(safeIndex)
                    Surface(
                        shape = OculiRadii.Lg,
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        shadowElevation = if (isNight) 0.dp else 2.dp,
                        border = cardBorder,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(OculiSpacing.GutterMd),
                            verticalArrangement = Arrangement.spacedBy(OculiSpacing.GutterSm),
                        ) {
                            val body = activeSection?.body.orEmpty()
                            Text(
                                text = body.ifBlank { stringResource(R.string.ficha_section_pending) },
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (body.isBlank()) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                            )
                        }
                    }

                    if (ficha.sources.isNotEmpty()) {
                        Text(
                            text = stringResource(
                                R.string.ficha_sources_label,
                                ficha.sources.joinToString("; "),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        // Bottom Suggestion Chips + Question Input (Stitch 4B/4C)
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shadowElevation = if (isNight) 0.dp else 4.dp,
            border = if (isNight) BorderStroke(1.dp, OculiTheme.colors.nightBorder) else null,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = OculiSpacing.GutterMd, vertical = OculiSpacing.GutterSm),
                verticalArrangement = Arrangement.spacedBy(OculiSpacing.GutterSm),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(OculiSpacing.GutterSm),
                ) {
                    val chips = listOf(
                        Triple(R.string.ficha_chip_where, arrayOf("hábitat", "habitat", "distribución"), "hábitat"),
                        Triple(R.string.ficha_chip_when, arrayOf("floración", "fructificación", "fenología", "canto"), "floración"),
                        Triple(R.string.ficha_chip_danger, arrayOf("seguridad", "peligr", "venen", "cuidado"), "seguridad"),
                    )
                    for ((labelRes, keywords, _) in chips) {
                        val chipText = stringResource(labelRes)
                        Surface(
                            onClick = {
                                questionText = chipText
                                jumpToSectionKeyword(*keywords)
                            },
                            shape = OculiRadii.Pill,
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            shadowElevation = if (isNight) 0.dp else 1.dp,
                            border = cardBorder,
                            modifier = Modifier.heightIn(min = 36.dp),
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    text = chipText,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = questionText,
                    onValueChange = { questionText = it },
                    placeholder = {
                        Text(
                            text = stringResource(R.string.ficha_question_hint),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.outline,
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Filled.HelpOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    singleLine = true,
                    shape = OculiRadii.Pill,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = if (isNight) OculiTheme.colors.nightBorder else Color.Transparent,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = OculiSpacing.MinTouchTarget),
                )
            }
        }
    }
}
