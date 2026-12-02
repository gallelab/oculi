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
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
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
import org.gallelab.oculi.data.SpeciesFicha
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
    collectionViewModel: org.gallelab.oculi.collection.CollectionViewModel? = null,
    onOpenFicha: (String) -> Unit,
) {
    val context = LocalContext.current
    val allEntries = remember { app.checklistRepository.getAll() }
    val uiState = collectionViewModel?.uiState?.collectAsState()?.value
    val exportDir = remember {
        context.getExternalFilesDir(android.os.Environment.DIRECTORY_DOCUMENTS)
            ?: java.io.File(context.filesDir, "exports")
    }
    ChecklistContent(
        allEntries = allEntries,
        onOpenFicha = onOpenFicha,
        sightings = uiState?.sightings.orEmpty(),
        exportMessage = uiState?.lastExportMessage,
        onExportEBird = if (collectionViewModel != null) {
            { collectionViewModel.exportEBird(exportDir) }
        } else {
            null
        },
        onExportDarwinCore = if (collectionViewModel != null) {
            { collectionViewModel.exportDarwinCore(java.io.File(exportDir, "oculi_darwin_core.csv")) }
        } else {
            null
        },
        onDeleteSighting = if (collectionViewModel != null) {
            { id -> collectionViewModel.deleteSighting(id) }
        } else {
            null
        },
    )
}

@Composable
fun ChecklistContent(
    allEntries: List<ChecklistEntry>,
    onOpenFicha: (String) -> Unit,
    sightings: List<org.gallelab.oculi.data.collection.SightingEntity> = emptyList(),
    exportMessage: String? = null,
    onExportEBird: (() -> Unit)? = null,
    onExportDarwinCore: (() -> Unit)? = null,
    onDeleteSighting: ((Long) -> Unit)? = null,
) {
    var showSightingsTab by remember { mutableStateOf(false) }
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

        // Pill Search Field (shadow-sm white pill, no border in Day Mode)
        Surface(
            shape = OculiRadii.Pill,
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            shadowElevation = if (isNight) 0.dp else 2.dp,
            border = if (isNight) BorderStroke(1.dp, OculiTheme.colors.nightBorder) else null,
            modifier = Modifier.fillMaxWidth(),
        ) {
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
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = Color.Transparent,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = OculiSpacing.MinTouchTarget),
            )
        }

        // Stitch Filter Chips (Warm off-white + Guayacán highlight, shadow-sm, no borders)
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
                    border = if (isNight) {
                        BorderStroke(1.dp, if (selected) OculiTheme.colors.nightRed else OculiTheme.colors.nightBorder)
                    } else {
                        null
                    },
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

        if (onExportEBird != null && onExportDarwinCore != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(OculiSpacing.GutterXs),
            ) {
                Surface(
                    onClick = { showSightingsTab = false },
                    shape = OculiRadii.Pill,
                    color = if (!showSightingsTab) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerLowest,
                    contentColor = if (!showSightingsTab) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f).heightIn(min = 36.dp),
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 8.dp)) {
                        Text(
                            text = stringResource(R.string.collection_tab_guide, allEntries.size),
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
                Surface(
                    onClick = { showSightingsTab = true },
                    shape = OculiRadii.Pill,
                    color = if (showSightingsTab) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerLowest,
                    contentColor = if (showSightingsTab) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f).heightIn(min = 36.dp),
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 8.dp)) {
                        Text(
                            text = stringResource(R.string.collection_tab_sightings, sightings.size),
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }
        }

        if (showSightingsTab && onExportEBird != null && onExportDarwinCore != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(OculiSpacing.GutterXs),
            ) {
                androidx.compose.material3.OutlinedButton(
                    onClick = onExportEBird,
                    shape = OculiRadii.Pill,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = stringResource(R.string.collection_export_ebird),
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
                androidx.compose.material3.OutlinedButton(
                    onClick = onExportDarwinCore,
                    shape = OculiRadii.Pill,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = stringResource(R.string.collection_export_dwc),
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
            if (!exportMessage.isNullOrBlank()) {
                Text(
                    text = exportMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            if (sightings.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.collection_empty_sightings),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            } else {
                androidx.compose.foundation.lazy.LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(OculiSpacing.GutterSm),
                    contentPadding = PaddingValues(bottom = OculiSpacing.GutterMd),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(sightings.size, key = { sightings[it].id }) { idx ->
                        val s = sightings[idx]
                        Surface(
                            onClick = { onOpenFicha(s.slug) },
                            shape = OculiRadii.Lg,
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            shadowElevation = if (isNight) 0.dp else 2.dp,
                            border = if (isNight) BorderStroke(1.dp, OculiTheme.colors.nightBorder) else null,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(OculiSpacing.GutterMd),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = s.commonNameEs.ifBlank { s.scientificName },
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        text = "${s.scientificName} · ${s.modality} (${s.tierUsed})",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontStyle = FontStyle.Italic,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (onDeleteSighting != null) {
                                    androidx.compose.material3.TextButton(onClick = { onDeleteSighting(s.id) }) {
                                        Text("✕")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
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
                    slug = entry.slug,
                    modifier = Modifier.fillMaxSize(),
                )
                Surface(
                    shape = OculiRadii.Pill,
                    color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.90f),
                    shadowElevation = if (isNight) 0.dp else 2.dp,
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
 * Editorial Species Sheet styled pixel-faithfully after Stitch 4B ("Ficha de especie — Editorial")
 * and 4C ("Ficha de campo pendiente").
 */
@Composable
fun FichaScreen(
    app: OculiApp,
    slug: String,
    onBack: () -> Unit,
    onSaveSighting: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val entry = remember(slug) { app.checklistRepository.findBySlug(slug) }
    val ficha = remember(slug) { app.fichaRepository.loadFicha(slug) }
    val qaViewModel = remember(slug) {
        org.gallelab.oculi.qa.QaViewModel(app.intentRouter).apply { setActiveSlug(slug) }
    }
    val qaState by qaViewModel.uiState.collectAsState()
    val ttsHelper = remember { org.gallelab.oculi.qa.OfflineTtsHelper(context).apply { warmup() } }
    val voiceHelper = remember { org.gallelab.oculi.qa.VoiceInputHelper(context) }
    var isListening by remember { mutableStateOf(false) }
    var ttsBanner by remember { mutableStateOf<String?>(null) }
    var showInstallVoiceButton by remember { mutableStateOf(false) }
    var pendingMicCallback by remember { mutableStateOf<((String) -> Unit)?>(null) }

    val audioPermLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val cb = pendingMicCallback
        pendingMicCallback = null
        if (granted && cb != null) {
            voiceHelper.startListening(
                onPartialOrFinalText = cb,
                onStateChanged = { isListening = it },
                onError = { msg -> Toast.makeText(context, msg, Toast.LENGTH_SHORT).show() },
            )
        }
    }

    androidx.compose.runtime.DisposableEffect(ttsHelper, voiceHelper) {
        onDispose {
            ttsHelper.shutdown()
            voiceHelper.stopListening()
        }
    }

    FichaContent(
        slug = slug,
        entry = entry,
        ficha = ficha,
        onBack = onBack,
        qaMessages = qaState.history,
        onSubmitQuestion = { q -> qaViewModel.submitQuery(q) },
        onReadAloud = { text, lang ->
            when (val res = ttsHelper.speak(text, lang)) {
                is org.gallelab.oculi.qa.TtsSpeakResult.Speaking -> {
                    ttsBanner = null
                    showInstallVoiceButton = false
                }
                is org.gallelab.oculi.qa.TtsSpeakResult.MissingSpanishVoice -> {
                    ttsBanner = res.message
                    showInstallVoiceButton = true
                }
                is org.gallelab.oculi.qa.TtsSpeakResult.Unavailable -> {
                    ttsBanner = res.message
                    showInstallVoiceButton = false
                }
            }
        },
        onMicClick = { onText ->
            val hasPerm = androidx.core.content.ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.RECORD_AUDIO,
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
            if (hasPerm) {
                voiceHelper.startListening(
                    onPartialOrFinalText = onText,
                    onStateChanged = { isListening = it },
                    onError = { msg -> Toast.makeText(context, msg, Toast.LENGTH_SHORT).show() },
                )
            } else {
                pendingMicCallback = onText
                audioPermLauncher.launch(android.Manifest.permission.RECORD_AUDIO)
            }
        },
        isListening = isListening,
        ttsBanner = ttsBanner,
        onInstallSpanishVoice = if (showInstallVoiceButton) {
            { context.startActivity(org.gallelab.oculi.qa.OfflineTtsHelper.buildInstallVoiceIntent()) }
        } else {
            null
        },
        onSaveSighting = onSaveSighting,
    )
}

@Composable
fun FichaContent(
    slug: String,
    entry: ChecklistEntry?,
    ficha: SpeciesFicha,
    onBack: () -> Unit,
    qaMessages: List<org.gallelab.oculi.qa.QaMessage> = emptyList(),
    onSubmitQuestion: ((String) -> Unit)? = null,
    onReadAloud: ((String, org.gallelab.oculi.qa.QaLanguage) -> Unit)? = null,
    onMicClick: (((String) -> Unit) -> Unit)? = null,
    isListening: Boolean = false,
    ttsBanner: String? = null,
    onInstallSpanishVoice: (() -> Unit)? = null,
    onSaveSighting: (() -> Unit)? = null,
) {
    val context = LocalContext.current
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
            // Collapsing Editorial Hero Photo (288dp = h-72)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(288.dp),
            ) {
                SpeciesArtworkPlaceholder(
                    group = entry?.taxonGroup,
                    slug = slug,
                    preferWideHero = true,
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
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(OculiSpacing.GutterSm),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (onSaveSighting != null) {
                            CircularIconButton(
                                icon = Icons.Filled.BookmarkAdd,
                                contentDescription = stringResource(R.string.photo_save_sighting_a11y),
                                onClick = {
                                    onSaveSighting()
                                    Toast.makeText(
                                        context,
                                        "Avistamiento guardado: ${entry?.commonNameEs ?: slug}",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                },
                            )
                        }
                        OfflinePill()
                    }
                }

                // Bottom-left Name, Italic Scientific Name & Group/Pending Badges Over Hero
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(
                            start = OculiSpacing.GutterMd,
                            end = 80.dp,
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
                            color = Color.White,
                        )
                    }
                    val credit = remember(slug) {
                        org.gallelab.oculi.data.MediaCreditsRepository.getCredit(context.assets, slug)
                    }
                    credit?.let { c ->
                        Text(
                            text = "Foto: ${c.author} · ${c.license} (${c.source})",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.78f),
                            maxLines = 1,
                        )
                    }
                }

                // Floating Round "Leer en voz alta" Button (56dp = w-14 h-14)
                Surface(
                    onClick = {
                        val lastQa = qaMessages.lastOrNull()?.response
                        val textToSpeak = lastQa?.answer
                            ?: sections.getOrNull(safeIndex)?.body.orEmpty()
                        val lang = lastQa?.language ?: org.gallelab.oculi.qa.QaLanguage.ES
                        if (onReadAloud != null && textToSpeak.isNotBlank()) {
                            onReadAloud(textToSpeak, lang)
                        } else if (!ficha.isGated) {
                            Toast.makeText(context, readAloudHint, Toast.LENGTH_SHORT).show()
                        }
                    },
                    enabled = !ficha.isGated || qaMessages.isNotEmpty(),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = if (ficha.isGated) 0.40f else 1f),
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    shadowElevation = if (isNight) 0.dp else 8.dp,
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

            // Editorial Segmented Pill Tabs & Content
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
                        horizontalArrangement = Arrangement.spacedBy(OculiSpacing.GutterXs),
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
                                shadowElevation = if (!selected && !isNight) 2.dp else 0.dp,
                                border = if (!selected && isNight) BorderStroke(1.dp, OculiTheme.colors.nightBorder) else null,
                                modifier = Modifier.heightIn(min = 36.dp),
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(horizontal = OculiSpacing.GutterMd, vertical = 8.dp),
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

                // Friendly Empty State (Stitch 4C) vs Verified Editorial Card (Stitch 4B)
                if (ficha.isGated) {
                    Surface(
                        shape = OculiRadii.Lg,
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        shadowElevation = if (isNight) 0.dp else 1.dp,
                        border = cardBorder,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 280.dp),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(OculiSpacing.GutterLg),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(OculiSpacing.GutterSm, Alignment.CenterVertically),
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
                            verticalArrangement = Arrangement.spacedBy(OculiSpacing.GutterMd),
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

                if (!ttsBanner.isNullOrBlank()) {
                    Surface(
                        shape = OculiRadii.Lg,
                        color = OculiTheme.colors.warningContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(OculiSpacing.GutterMd),
                            verticalArrangement = Arrangement.spacedBy(OculiSpacing.GutterXs),
                        ) {
                            Text(
                                text = ttsBanner,
                                style = MaterialTheme.typography.bodySmall,
                                color = OculiTheme.colors.onWarningContainer,
                            )
                            if (onInstallSpanishVoice != null) {
                                androidx.compose.material3.TextButton(onClick = onInstallSpanishVoice) {
                                    Text(text = stringResource(R.string.tts_install_voice))
                                }
                            }
                        }
                    }
                }

                if (qaMessages.isNotEmpty()) {
                    val latest = qaMessages.last()
                    Surface(
                        shape = OculiRadii.Lg,
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                        border = cardBorder,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(OculiSpacing.GutterMd),
                            verticalArrangement = Arrangement.spacedBy(OculiSpacing.GutterXs),
                        ) {
                            Text(
                                text = latest.query,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = latest.response.answer,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }
        }

        // Sticky Question Box at Bottom with 3 Suggestion Chips (Stitch 4B/4C)
        Surface(
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
            shadowElevation = if (isNight) 0.dp else 2.dp,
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
                    horizontalArrangement = Arrangement.spacedBy(OculiSpacing.GutterXs),
                ) {
                    val chips = listOf(
                        R.string.ficha_chip_where to arrayOf("hábitat", "habitat", "distribución"),
                        R.string.ficha_chip_when to arrayOf("floración", "fructificación", "fenología", "canto"),
                        R.string.ficha_chip_danger to arrayOf("seguridad", "peligr", "venen", "cuidado"),
                    )
                    for ((labelRes, keywords) in chips) {
                        val chipText = stringResource(labelRes)
                        Surface(
                            onClick = {
                                questionText = chipText
                                jumpToSectionKeyword(*keywords)
                                onSubmitQuestion?.invoke(chipText)
                            },
                            shape = OculiRadii.Pill,
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            shadowElevation = if (isNight) 0.dp else 2.dp,
                            border = cardBorder,
                            modifier = Modifier.heightIn(min = 32.dp),
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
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

                Surface(
                    shape = OculiRadii.Pill,
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    shadowElevation = if (isNight) 0.dp else 2.dp,
                    border = cardBorder,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    OutlinedTextField(
                        value = questionText,
                        onValueChange = { questionText = it },
                        placeholder = {
                            Text(
                                text = if (isListening) {
                                    stringResource(R.string.qa_mic_listening)
                                } else {
                                    stringResource(R.string.ficha_question_hint)
                                },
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
                        trailingIcon = if (onSubmitQuestion != null) {
                            {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (onMicClick != null) {
                                        androidx.compose.material3.IconButton(
                                            onClick = { onMicClick { transcript -> questionText = transcript } },
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.Mic,
                                                contentDescription = stringResource(R.string.qa_mic_listening),
                                                tint = if (isListening) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                    if (questionText.isNotBlank()) {
                                        androidx.compose.material3.IconButton(
                                            onClick = {
                                                val q = questionText.trim()
                                                if (q.isNotEmpty()) {
                                                    onSubmitQuestion(q)
                                                    questionText = ""
                                                }
                                            },
                                        ) {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Filled.Send,
                                                contentDescription = stringResource(R.string.qa_ask_cta),
                                                tint = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                    }
                                }
                            }
                        } else {
                            null
                        },
                        singleLine = true,
                        shape = OculiRadii.Pill,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = Color.Transparent,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = OculiSpacing.MinTouchTarget),
                    )
                }
            }
        }
    }
}
