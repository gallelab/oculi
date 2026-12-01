package org.gallelab.oculi.ui.download

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.gallelab.oculi.OculiApp
import org.gallelab.oculi.R
import org.gallelab.oculi.data.ManifestLoadResult
import org.gallelab.oculi.data.UserSettings
import org.gallelab.oculi.download.DownloadWorkStatus
import org.gallelab.oculi.download.ModelTier
import org.gallelab.oculi.download.StorageChecker

@Composable
fun CorePackScreen(
    app: OculiApp,
    settings: UserSettings,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val manifestResult = remember { app.manifestRepository.loadManifest() }
    val workStatus by app.corePackManager.observeDownloadStatus()
        .collectAsState(initial = DownloadWorkStatus())
    val freeBytes = remember(workStatus.completedFiles) {
        StorageChecker.availableBytes(app.corePackManager.modelsRoot())
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            text = stringResource(R.string.packs_title),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )

        // Tier override selector
        val proAvailable = (manifestResult as? ManifestLoadResult.Loaded)?.manifest?.proTierAvailable == true
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            FilterChip(
                selected = settings.selectedTier == ModelTier.BASIC,
                onClick = { scope.launch { app.preferences.setSelectedTier(ModelTier.BASIC) } },
                label = { Text("BASIC") },
            )
            FilterChip(
                selected = settings.selectedTier == ModelTier.PRO,
                enabled = proAvailable,
                onClick = { scope.launch { app.preferences.setSelectedTier(ModelTier.PRO) } },
                label = { Text("PRO") },
            )
        }

        // Wi-Fi only constraint switch
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(R.string.packs_wifi_only),
                style = MaterialTheme.typography.bodyMedium,
            )
            Switch(
                checked = settings.wifiOnlyDownloads,
                onCheckedChange = { enabled ->
                    scope.launch { app.preferences.setWifiOnlyDownloads(enabled) }
                },
            )
        }

        Text(
            text = stringResource(
                R.string.packs_storage_free,
                Formatter.formatShortFileSize(context, freeBytes),
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        when (manifestResult) {
            is ManifestLoadResult.Missing -> {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(R.string.packs_manifest_missing),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
            is ManifestLoadResult.Error -> {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = manifestResult.message,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
            is ManifestLoadResult.Loaded -> {
                val manifest = manifestResult.manifest
                val packStatus = app.corePackManager.inspectLocalPack(manifest, settings.selectedTier)

                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = if (packStatus.isComplete) {
                                stringResource(R.string.packs_status_ready)
                            } else {
                                stringResource(R.string.packs_status_pending)
                            },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "${packStatus.downloadedFiles}/${packStatus.totalFiles} · " +
                                "${Formatter.formatShortFileSize(context, packStatus.downloadedBytes)} / " +
                                Formatter.formatShortFileSize(context, packStatus.totalBytes),
                            style = MaterialTheme.typography.bodySmall,
                        )

                        if (workStatus.isRunning || workStatus.isEnqueued) {
                            LinearProgressIndicator(
                                progress = { workStatus.percent / 100f },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Text(
                                text = "${workStatus.currentFile} (${workStatus.percent}%)",
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }

                        workStatus.error?.let { err ->
                            Text(
                                text = err,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = {
                                    app.corePackManager.enqueueDownload(
                                        tier = settings.selectedTier,
                                        wifiOnly = settings.wifiOnlyDownloads,
                                    )
                                },
                                enabled = !workStatus.isRunning,
                            ) {
                                Text(
                                    stringResource(
                                        R.string.packs_download_start,
                                        settings.selectedTier.displayName,
                                    )
                                )
                            }
                            if (workStatus.isRunning || workStatus.isEnqueued) {
                                OutlinedButton(onClick = { app.corePackManager.cancelDownload() }) {
                                    Text(stringResource(R.string.packs_download_cancel))
                                }
                            }
                        }
                    }
                }

                // Individual files status list
                val tierFiles = manifest.filesForTier(settings.selectedTier)
                for (file in tierFiles) {
                    val local = app.corePackManager.resolveFile(file)
                    val ok = local.exists() && local.length() == file.sizeBytes
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(text = file.id, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                Text(
                                    text = "${file.path} · ${Formatter.formatShortFileSize(context, file.sizeBytes)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                text = if (ok) "OK" else "—",
                                color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }
        }
    }
}
