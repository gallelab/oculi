package org.gallelab.oculi.ui.download

import android.text.format.Formatter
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
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.gallelab.oculi.OculiApp
import org.gallelab.oculi.R
import org.gallelab.oculi.data.ManifestLoadResult
import org.gallelab.oculi.data.UserSettings
import org.gallelab.oculi.download.DownloadWorkStatus
import org.gallelab.oculi.download.ModelTier
import org.gallelab.oculi.download.StorageChecker
import org.gallelab.oculi.ui.components.BottomSheetDragHandle
import org.gallelab.oculi.ui.components.CircularIconButton
import org.gallelab.oculi.ui.components.CloudForestHeroBackdrop
import org.gallelab.oculi.ui.components.OfflinePill
import org.gallelab.oculi.ui.theme.OculiMonoStyle
import org.gallelab.oculi.ui.theme.OculiRadii
import org.gallelab.oculi.ui.theme.OculiSpacing
import org.gallelab.oculi.ui.theme.OculiTheme

/**
 * Offline Core Pack downloader screen styled after Stitch 1B / 1C.
 */
@Composable
fun CorePackScreen(
    app: OculiApp,
    settings: UserSettings,
    onBack: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val manifestResult = remember { app.manifestRepository.loadManifest() }
    val workStatus by app.corePackManager.observeDownloadStatus()
        .collectAsState(initial = DownloadWorkStatus())
    val freeBytes = remember(workStatus.completedFiles) {
        StorageChecker.availableBytes(app.corePackManager.modelsRoot())
    }

    // When actively downloading and manifest is loaded, show Stitch 1C full-screen circular progress layout
    if ((workStatus.isRunning || workStatus.isEnqueued) && manifestResult is ManifestLoadResult.Loaded) {
        val packStatus = app.corePackManager.inspectLocalPack(manifestResult.manifest, settings.selectedTier)
        val totalFormatted = Formatter.formatShortFileSize(context, packStatus.totalBytes)
        CorePackDownloadingContent(
            percent = workStatus.percent,
            totalSizeLabel = totalFormatted,
            onCancel = { app.corePackManager.cancelDownload() },
            onBack = onBack,
        )
        return
    }

    val isNight = OculiTheme.colors.isNightMode
    val cardBorder = if (isNight) BorderStroke(1.dp, OculiTheme.colors.nightBorder) else null

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(OculiSpacing.PageMargin),
        verticalArrangement = Arrangement.spacedBy(OculiSpacing.GutterMd),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OculiSpacing.GutterSm),
                modifier = Modifier.weight(1f),
            ) {
                if (onBack != null) {
                    CircularIconButton(
                        icon = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.ficha_back),
                        onClick = onBack,
                    )
                }
                Text(
                    text = stringResource(R.string.packs_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            OfflinePill()
        }

        val proAvailable = (manifestResult as? ManifestLoadResult.Loaded)?.manifest?.proTierAvailable == true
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
                Row(horizontalArrangement = Arrangement.spacedBy(OculiSpacing.GutterSm)) {
                    for (tier in listOf(ModelTier.BASIC, ModelTier.PRO)) {
                        val selected = settings.selectedTier == tier
                        val enabled = tier == ModelTier.BASIC || proAvailable
                        FilterChip(
                            selected = selected,
                            enabled = enabled,
                            onClick = { scope.launch { app.preferences.setSelectedTier(tier) } },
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
                                selectedContainerColor = OculiTheme.colors.guayacanContainer,
                                selectedLabelColor = OculiTheme.colors.onGuayacanContainer,
                                selectedLeadingIconColor = OculiTheme.colors.onGuayacanContainer,
                            ),
                            label = {
                                Text(
                                    text = tier.displayName,
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            },
                            modifier = Modifier.heightIn(min = OculiSpacing.MinTouchTarget),
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.packs_wifi_only),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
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
                    style = OculiMonoStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        when (manifestResult) {
            is ManifestLoadResult.Missing -> {
                Surface(
                    shape = OculiRadii.Lg,
                    color = OculiTheme.colors.warningContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(R.string.packs_manifest_missing),
                        style = MaterialTheme.typography.bodyMedium,
                        color = OculiTheme.colors.onWarningContainer,
                        modifier = Modifier.padding(OculiSpacing.GutterMd),
                    )
                }
            }
            is ManifestLoadResult.Error -> {
                Surface(
                    shape = OculiRadii.Lg,
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = manifestResult.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(OculiSpacing.GutterMd),
                    )
                }
            }
            is ManifestLoadResult.Loaded -> {
                val manifest = manifestResult.manifest
                val packStatus = app.corePackManager.inspectLocalPack(manifest, settings.selectedTier)
                val totalFormatted = Formatter.formatShortFileSize(context, packStatus.totalBytes)

                Surface(
                    shape = OculiRadii.Xl,
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    shadowElevation = if (isNight) 0.dp else 4.dp,
                    border = cardBorder,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(OculiSpacing.GutterLg),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(OculiSpacing.GutterMd),
                    ) {
                        Text(
                            text = if (packStatus.isComplete) {
                                stringResource(R.string.packs_status_ready)
                            } else {
                                stringResource(R.string.packs_status_pending)
                            },
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            text = "${packStatus.downloadedFiles}/${packStatus.totalFiles} · " +
                                "${Formatter.formatShortFileSize(context, packStatus.downloadedBytes)} / $totalFormatted",
                            style = OculiMonoStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )

                        workStatus.error?.let { err ->
                            Text(
                                text = err,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                textAlign = TextAlign.Center,
                            )
                        }

                        Button(
                            onClick = {
                                app.corePackManager.enqueueDownload(
                                    tier = settings.selectedTier,
                                    wifiOnly = settings.wifiOnlyDownloads,
                                )
                            },
                            shape = OculiRadii.Pill,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            ),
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
                                text = stringResource(R.string.packs_download_start, totalFormatted),
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }

                        Text(
                            text = stringResource(R.string.tier_wifi_footnote),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }

                Text(
                    text = stringResource(R.string.packs_files_header),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )

                val tierFiles = manifest.filesForTier(settings.selectedTier)
                for (file in tierFiles) {
                    val local = app.corePackManager.resolveFile(file)
                    val ok = local.exists() && local.length() == file.sizeBytes
                    Surface(
                        shape = OculiRadii.Md,
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        shadowElevation = if (isNight) 0.dp else 1.dp,
                        border = cardBorder,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(OculiSpacing.GutterMd),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = file.id,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = "${file.path} · ${Formatter.formatShortFileSize(context, file.sizeBytes)}",
                                    style = OculiMonoStyle,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Icon(
                                imageVector = if (ok) Icons.Filled.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                                contentDescription = null,
                                tint = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Exact Stitch 1C ("Bienvenida — Descargando") layout:
 * Full-bleed cloud-forest hero fading into #FAF9F4 + rounded #FFFFFF bottom sheet
 * with 96dp circular progress ring (6dp stroke), percentage, title, and footnote.
 */
@Composable
fun CorePackDownloadingContent(
    percent: Int,
    totalSizeLabel: String,
    onCancel: (() -> Unit)? = null,
    onBack: (() -> Unit)? = null,
) {
    val isNight = OculiTheme.colors.isNightMode
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                CloudForestHeroBackdrop(modifier = Modifier.fillMaxSize())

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

                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.size(96.dp),
                    ) {
                        CircularProgressIndicator(
                            progress = { (percent / 100f).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxSize(),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            strokeWidth = 6.dp,
                            strokeCap = StrokeCap.Round,
                        )
                        Text(
                            text = "$percent %",
                            style = OculiMonoStyle.copy(
                                fontSize = MaterialTheme.typography.titleMedium.fontSize,
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(OculiSpacing.GutterXs),
                    ) {
                        Text(
                            text = stringResource(R.string.packs_downloading_title, totalSizeLabel),
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            text = stringResource(R.string.packs_downloading_can_close),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }

                    Text(
                        text = stringResource(R.string.tier_wifi_footnote),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )

                    if (onCancel != null) {
                        OutlinedButton(
                            onClick = onCancel,
                            shape = OculiRadii.Pill,
                            modifier = Modifier.heightIn(min = OculiSpacing.MinTouchTarget),
                        ) {
                            Text(
                                text = stringResource(R.string.packs_download_cancel),
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    }
                }
            }
        }
    }
}
