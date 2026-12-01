package org.gallelab.oculi.ui.tier

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.gallelab.oculi.R
import org.gallelab.oculi.download.ModelTier
import org.gallelab.oculi.download.TierRecommendation
import org.gallelab.oculi.download.TierRecommender

@Composable
fun TierSelectionScreen(
    proAvailableInManifest: Boolean,
    onTierConfirmed: (ModelTier) -> Unit,
) {
    val context = LocalContext.current
    var recommendation by remember { mutableStateOf<TierRecommendation?>(null) }
    var selectedTier by remember { mutableStateOf(ModelTier.BASIC) }

    LaunchedEffect(proAvailableInManifest) {
        val rec = withContext(Dispatchers.Default) {
            TierRecommender.evaluateDevice(context, proAvailableInManifest)
        }
        recommendation = rec
        selectedTier = rec.recommendedTier
    }

    Surface(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = stringResource(R.string.tier_title),
                style = MaterialTheme.typography.titleLarge,
            )
            Text(
                text = stringResource(R.string.tier_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            recommendation?.let { rec ->
                Text(
                    text = stringResource(R.string.tier_device_ram, rec.totalRamGb, rec.microBenchmarkMs),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            TierOptionCard(
                title = stringResource(R.string.tier_basic_title),
                description = stringResource(R.string.tier_basic_desc),
                selected = selectedTier == ModelTier.BASIC,
                recommended = recommendation?.recommendedTier == ModelTier.BASIC,
                enabled = true,
                onSelect = { selectedTier = ModelTier.BASIC },
            )

            TierOptionCard(
                title = stringResource(R.string.tier_pro_title),
                description = if (proAvailableInManifest) {
                    stringResource(R.string.tier_pro_desc)
                } else {
                    stringResource(R.string.tier_pro_unavailable)
                },
                selected = selectedTier == ModelTier.PRO,
                recommended = recommendation?.recommendedTier == ModelTier.PRO,
                enabled = proAvailableInManifest,
                onSelect = { if (proAvailableInManifest) selectedTier = ModelTier.PRO },
            )

            Spacer(modifier = Modifier.weight(1f))

            Button(
                onClick = { onTierConfirmed(selectedTier) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(text = stringResource(R.string.tier_continue))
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
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }

    Card(
        onClick = onSelect,
        enabled = enabled,
        colors = CardDefaults.cardColors(containerColor = containerColor),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            RadioButton(
                selected = selected,
                onClick = if (enabled) onSelect else null,
                enabled = enabled,
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                if (recommended) {
                    AssistChip(
                        onClick = {},
                        label = { Text(stringResource(R.string.tier_recommended_badge)) },
                    )
                }
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}
