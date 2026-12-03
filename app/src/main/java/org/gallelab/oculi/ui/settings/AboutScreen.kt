package org.gallelab.oculi.ui.settings

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import org.gallelab.oculi.BuildConfig
import org.gallelab.oculi.R
import org.gallelab.oculi.ui.theme.OculiRadii
import org.gallelab.oculi.ui.theme.OculiSpacing
import org.gallelab.oculi.ui.theme.OculiTheme

data class MediaCreditEntry(
    val slug: String,
    val scientificName: String,
    val taxonGroup: String,
    val source: String,
    val license: String,
    val author: String,
    val url: String,
)

data class AudioCreditEntry(
    val taxonSlug: String,
    val scientificName: String,
    val recordId: String,
    val source: String,
    val license: String,
    val author: String,
    val url: String,
    val isNc: Boolean,
)

@Composable
fun AboutScreen(
    onBack: () -> Unit,
) {
    val ctx = LocalContext.current
    val isNight = OculiTheme.colors.isNightMode
    val cardBorder = if (isNight) BorderStroke(1.dp, OculiTheme.colors.nightBorder) else null

    val licensesText = remember(ctx) { loadAssetText(ctx, "LICENSES.md") }
    val mediaCredits = remember(ctx) { loadMediaCredits(ctx) }
    val audioCredits = remember(ctx) { loadAudioCredits(ctx) }
    var selectedTab by remember { mutableIntStateOf(0) } // 0 = Licencias, 1 = Fotos, 2 = Audios

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .padding(horizontal = OculiSpacing.PageMargin, vertical = OculiSpacing.GutterMd),
        verticalArrangement = Arrangement.spacedBy(OculiSpacing.GutterMd),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OculiSpacing.GutterSm),
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.ficha_back),
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
            Text(
                text = stringResource(R.string.settings_about_title),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }

        Surface(
            shape = OculiRadii.Lg,
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            shadowElevation = if (isNight) 0.dp else 2.dp,
            border = cardBorder,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(OculiSpacing.GutterMd),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "Oculi — Valle del Cauca / Km 18",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "Versión ${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "${mediaCredits.size} especies con fotografía abierta verificada · ${audioCredits.size} grabaciones de audio · Offline-first",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = stringResource(R.string.about_nc_audio_notice),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(OculiSpacing.GutterSm),
        ) {
            FilterChip(
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                label = { Text(stringResource(R.string.about_tab_licenses), maxLines = 1) },
            )
            FilterChip(
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                label = { Text("${stringResource(R.string.about_tab_credits)} (${mediaCredits.size})", maxLines = 1) },
            )
            FilterChip(
                selected = selectedTab == 2,
                onClick = { selectedTab = 2 },
                label = { Text("${stringResource(R.string.about_tab_audio_credits)} (${audioCredits.size})", maxLines = 1) },
            )
        }

        when (selectedTab) {
            0 -> {
                val licenseLines = remember(licensesText) {
                    licensesText.lineSequence()
                        .map { it.trim() }
                        .filter { it.isNotEmpty() && !it.startsWith("| ---") }
                        .toList()
                }
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(OculiSpacing.GutterXs),
                ) {
                    items(licenseLines) { line ->
                        val isHeading = line.startsWith("#")
                        Text(
                            text = line.trimStart('#', ' '),
                            style = if (isHeading) {
                                MaterialTheme.typography.titleSmall
                            } else {
                                MaterialTheme.typography.bodySmall
                            },
                            color = if (isHeading) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.padding(top = if (isHeading) 8.dp else 0.dp),
                        )
                    }
                }
            }
            1 -> {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(OculiSpacing.GutterSm),
                ) {
                    items(mediaCredits, key = { it.slug }) { credit ->
                        Surface(
                            shape = OculiRadii.Md,
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            border = cardBorder,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(OculiSpacing.GutterSm),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = credit.scientificName,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontStyle = FontStyle.Italic,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = "${credit.source} · ${credit.license}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    text = credit.author,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = credit.url,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
            else -> {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(OculiSpacing.GutterSm),
                ) {
                    items(audioCredits, key = { "${it.taxonSlug}:${it.recordId}" }) { credit ->
                        Surface(
                            shape = OculiRadii.Md,
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            border = cardBorder,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(OculiSpacing.GutterSm),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = credit.scientificName,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontStyle = FontStyle.Italic,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = "${credit.recordId} · ${credit.source} · ${credit.license}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    text = credit.author,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = credit.url,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun loadAssetText(context: Context, assetName: String): String =
    runCatching {
        context.assets.open(assetName).bufferedReader(Charsets.UTF_8).use { it.readText() }
    }.getOrElse { "No disponible ($assetName)" }

private fun loadMediaCredits(context: Context): List<MediaCreditEntry> =
    runCatching {
        context.assets.open("media_credits.csv").bufferedReader(Charsets.UTF_8).useLines { lines ->
            lines.drop(1)
                .mapNotNull { line ->
                    val cols = parseCsvLine(line)
                    if (cols.size >= 7) {
                        MediaCreditEntry(
                            slug = cols[0],
                            scientificName = cols[1],
                            taxonGroup = cols[2],
                            source = cols[3],
                            license = cols[4],
                            author = cols[5],
                            url = cols[6],
                        )
                    } else {
                        null
                    }
                }
                .toList()
        }
    }.getOrElse { emptyList() }

private fun loadAudioCredits(context: Context): List<AudioCreditEntry> =
    runCatching {
        context.assets.open("audio_credits.csv").bufferedReader(Charsets.UTF_8).useLines { lines ->
            lines.drop(1)
                .mapNotNull { line ->
                    val cols = parseCsvLine(line)
                    if (cols.size >= 8) {
                        AudioCreditEntry(
                            taxonSlug = cols[0],
                            scientificName = cols[1],
                            recordId = cols[2],
                            source = cols[3],
                            license = cols[4],
                            author = cols[5],
                            url = cols[6],
                            isNc = cols[7].equals("true", ignoreCase = true),
                        )
                    } else {
                        null
                    }
                }
                .toList()
        }
    }.getOrElse { emptyList() }

private fun parseCsvLine(line: String): List<String> {
    val result = mutableListOf<String>()
    val cur = StringBuilder()
    var inQuotes = false
    for (ch in line) {
        when {
            ch == '"' -> inQuotes = !inQuotes
            ch == ',' && !inQuotes -> {
                result.add(cur.toString().trim())
                cur.clear()
            }
            else -> cur.append(ch)
        }
    }
    result.add(cur.toString().trim())
    return result
}
