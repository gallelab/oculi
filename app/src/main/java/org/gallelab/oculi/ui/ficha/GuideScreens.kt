package org.gallelab.oculi.ui.ficha

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.gallelab.oculi.OculiApp
import org.gallelab.oculi.R
import org.gallelab.oculi.data.ChecklistEntry
import org.gallelab.oculi.data.FichaStatus
import org.gallelab.oculi.data.TaxonGroup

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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = "${stringResource(R.string.guide_title)} (${filtered.size})",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text(stringResource(R.string.guide_search_hint)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = selectedGroup == null,
                onClick = { selectedGroup = null },
                label = { Text(stringResource(R.string.guide_group_all)) },
            )
            FilterChip(
                selected = selectedGroup == TaxonGroup.BIRDS,
                onClick = { selectedGroup = TaxonGroup.BIRDS },
                label = { Text(stringResource(R.string.guide_group_birds)) },
            )
            FilterChip(
                selected = selectedGroup == TaxonGroup.FROGS,
                onClick = { selectedGroup = TaxonGroup.FROGS },
                label = { Text(stringResource(R.string.guide_group_frogs)) },
            )
            FilterChip(
                selected = selectedGroup == TaxonGroup.INSECTS,
                onClick = { selectedGroup = TaxonGroup.INSECTS },
                label = { Text(stringResource(R.string.guide_group_insects)) },
            )
            FilterChip(
                selected = selectedGroup == TaxonGroup.TREES,
                onClick = { selectedGroup = TaxonGroup.TREES },
                label = { Text(stringResource(R.string.guide_group_trees)) },
            )
        }

        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(filtered, key = { it.slug }) { entry ->
                ChecklistRowCard(entry = entry, onClick = { onOpenFicha(entry.slug) })
            }
        }
    }
}

@Composable
private fun ChecklistRowCard(
    entry: ChecklistEntry,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = entry.commonNameEs.ifBlank { entry.scientificName },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = if (entry.isGenusLevel) "${entry.scientificName} sp. (género)" else entry.scientificName,
                style = MaterialTheme.typography.bodyMedium,
                fontStyle = FontStyle.Italic,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "${entry.taxonGroup.key} · ${entry.habitatTags.joinToString(", ")}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
fun FichaScreen(
    app: OculiApp,
    slug: String,
    onBack: () -> Unit,
) {
    val entry = remember(slug) { app.checklistRepository.findBySlug(slug) }
    val ficha = remember(slug) { app.fichaRepository.loadFicha(slug) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        OutlinedButton(onClick = onBack) {
            Text(stringResource(R.string.ficha_back))
        }

        Text(
            text = entry?.commonNameEs?.ifBlank { slug } ?: slug,
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
        )
        entry?.let {
            Text(
                text = if (it.isGenusLevel) "${it.scientificName} sp." else it.scientificName,
                style = MaterialTheme.typography.titleMedium,
                fontStyle = FontStyle.Italic,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (it.commonNameEn.isNotBlank()) {
                Text(
                    text = it.commonNameEn,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (it.habitatTags.isNotEmpty()) {
                Text(
                    text = it.habitatTags.joinToString(" · "),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }

        // Strict borrador / missing .md gate banner
        when (ficha.status) {
            FichaStatus.DRAFT -> {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(R.string.ficha_draft_banner),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(14.dp),
                    )
                }
            }
            FichaStatus.MISSING -> {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(R.string.ficha_missing_banner),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(14.dp),
                    )
                }
            }
            FichaStatus.VERIFIED -> {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(
                            R.string.ficha_verified_banner,
                            ficha.reviewedBy.ifBlank { "Oculi" },
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(14.dp),
                    )
                }
            }
        }

        // Only render verified prose; gated fichas show section outline with pending notice
        for (section in ficha.sections) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = section.heading,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    val displayBody = if (ficha.isGated || section.body.isBlank()) {
                        stringResource(R.string.ficha_section_pending)
                    } else {
                        section.body
                    }
                    Text(
                        text = displayBody,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (ficha.isGated || section.body.isBlank()) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    )
                }
            }
        }

        if (!ficha.isGated && ficha.sources.isNotEmpty()) {
            Text(
                text = "Sources: ${ficha.sources.joinToString("; ")}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
