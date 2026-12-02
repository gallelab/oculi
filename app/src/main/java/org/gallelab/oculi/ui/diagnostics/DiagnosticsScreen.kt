package org.gallelab.oculi.ui.diagnostics

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.gallelab.oculi.OculiApp
import org.gallelab.oculi.R
import org.gallelab.oculi.data.UserSettings
import org.gallelab.oculi.ml.AudioBenchmarkEntry
import org.gallelab.oculi.ml.EpBenchmarkEntry
import org.gallelab.oculi.ml.ExecutionProviderMode
import org.gallelab.oculi.ml.GoldenSelfTestResult
import org.gallelab.oculi.ml.StressCycleEntry
import org.gallelab.oculi.ui.components.CircularIconButton
import org.gallelab.oculi.ui.components.OfflinePill
import org.gallelab.oculi.ui.theme.OculiMonoStyle
import org.gallelab.oculi.ui.theme.OculiRadii
import org.gallelab.oculi.ui.theme.OculiSpacing
import org.gallelab.oculi.ui.theme.OculiTheme

@Composable
fun DiagnosticsScreen(
    app: OculiApp,
    settings: UserSettings,
    onBack: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val managerState by app.modelManager.state.collectAsState()

    var pss by remember { mutableStateOf(app.diagnosticsRunner.capturePss()) }
    var epBenchmarks by remember { mutableStateOf<List<EpBenchmarkEntry>>(emptyList()) }
    var stressCycles by remember { mutableStateOf<List<StressCycleEntry>>(emptyList()) }
    var goldenResult by remember { mutableStateOf<GoldenSelfTestResult?>(null) }
    var audioBenchmark by remember { mutableStateOf<AudioBenchmarkEntry?>(null) }
    var audioGoldenResult by remember { mutableStateOf<GoldenSelfTestResult?>(null) }
    var busyLabel by remember { mutableStateOf<String?>(null) }

    val totalRamMb = remember { app.diagnosticsRunner.deviceTotalRamMb() }
    val copiedToast = stringResource(R.string.diag_copied)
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
        // Header with Back + Title + Offline Pill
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
                    text = stringResource(R.string.diag_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            OfflinePill()
        }

        // Device + ModelManager live status card
        Surface(
            shape = OculiRadii.Lg,
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            shadowElevation = if (isNight) 0.dp else 2.dp,
            border = cardBorder,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(OculiSpacing.GutterMd),
                verticalArrangement = Arrangement.spacedBy(OculiSpacing.GutterXs),
            ) {
                Text(
                    text = "${Build.MANUFACTURER} ${Build.MODEL}",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "ABI: ${Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown"} · API ${Build.VERSION.SDK_INT} · RAM: $totalRamMb MB",
                    style = OculiMonoStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "Tier: ${settings.selectedTier.displayName} · Active sessions: ${managerState.activeSessionsCount} " +
                        "(loads=${managerState.totalLoads}, unloads=${managerState.totalUnloads}, lastLoad=${managerState.lastLoadTimeMs} ms)",
                    style = OculiMonoStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "PSS Total: ${"%.1f".format(pss.totalPssMb)} MB · Graphics: ${"%.1f".format(pss.graphicsPssMb)} MB · Native: ${"%.1f".format(pss.nativeHeapPssMb)} MB",
                    style = OculiMonoStyle,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }

        // Preferred Execution Provider selector (Guayacán active chip)
        Row(horizontalArrangement = Arrangement.spacedBy(OculiSpacing.GutterSm)) {
            for (ep in ExecutionProviderMode.entries) {
                val selected = settings.preferredEp == ep
                FilterChip(
                    selected = selected,
                    onClick = { scope.launch { app.preferences.setPreferredEp(ep) } },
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
                            text = "EP: ${ep.name}",
                            style = MaterialTheme.typography.labelMedium,
                        )
                    },
                    modifier = Modifier.heightIn(min = OculiSpacing.MinTouchTarget),
                )
            }
        }

        // Action buttons (Stitch pill buttons, min-h 52dp)
        Column(verticalArrangement = Arrangement.spacedBy(OculiSpacing.GutterSm)) {
            OutlinedButton(
                onClick = { pss = app.diagnosticsRunner.capturePss() },
                shape = OculiRadii.Pill,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = OculiSpacing.MinTouchTarget),
            ) {
                Text(
                    text = stringResource(R.string.diag_refresh_pss),
                    style = MaterialTheme.typography.labelLarge,
                )
            }

            Button(
                onClick = {
                    busyLabel = "CPU vs XNNPACK..."
                    scope.launch {
                        val artifacts = withContext(Dispatchers.IO) {
                            app.resolveVisionArtifacts(settings.selectedTier)
                        }
                        epBenchmarks = withContext(Dispatchers.Default) {
                            app.diagnosticsRunner.runEpBenchmark(
                                tier = settings.selectedTier,
                                visionModelPath = artifacts.backbonePath,
                            )
                        }
                        pss = app.diagnosticsRunner.capturePss()
                        busyLabel = null
                    }
                },
                enabled = busyLabel == null,
                shape = OculiRadii.Pill,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp),
            ) {
                Text(
                    text = stringResource(R.string.diag_run_ep_bench),
                    style = MaterialTheme.typography.labelLarge,
                )
            }

            Button(
                onClick = {
                    busyLabel = "Stress test (5x)..."
                    scope.launch {
                        val artifacts = withContext(Dispatchers.IO) {
                            app.resolveVisionArtifacts(settings.selectedTier)
                        }
                        stressCycles = withContext(Dispatchers.Default) {
                            app.diagnosticsRunner.runLoadUnloadStressTest(
                                tier = settings.selectedTier,
                                visionModelPath = artifacts.backbonePath,
                                epMode = settings.preferredEp,
                                cycles = 5,
                            )
                        }
                        pss = app.diagnosticsRunner.capturePss()
                        busyLabel = null
                    }
                },
                enabled = busyLabel == null,
                shape = OculiRadii.Pill,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp),
            ) {
                Text(
                    text = stringResource(R.string.diag_run_stress),
                    style = MaterialTheme.typography.labelLarge,
                )
            }

            Button(
                onClick = {
                    busyLabel = "Golden self-test..."
                    scope.launch {
                        val artifacts = withContext(Dispatchers.IO) {
                            app.resolveVisionArtifacts(settings.selectedTier)
                        }
                        goldenResult = withContext(Dispatchers.Default) {
                            app.diagnosticsRunner.runGoldenSelfTest(
                                tier = settings.selectedTier,
                                visionModelPath = artifacts.backbonePath,
                                textEmbeddings = artifacts.textEmbeddings,
                                epMode = settings.preferredEp,
                            )
                        }
                        pss = app.diagnosticsRunner.capturePss()
                        busyLabel = null
                    }
                },
                enabled = busyLabel == null,
                shape = OculiRadii.Pill,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp),
            ) {
                Text(
                    text = stringResource(R.string.diag_run_golden),
                    style = MaterialTheme.typography.labelLarge,
                )
            }

            Button(
                onClick = {
                    busyLabel = "Benchmark Audio (Perch 5s)..."
                    scope.launch {
                        val artifacts = withContext(Dispatchers.IO) {
                            app.resolveAudioArtifacts(settings.selectedTier)
                        }
                        audioBenchmark = withContext(Dispatchers.Default) {
                            app.diagnosticsRunner.runAudioBenchmark(
                                tier = settings.selectedTier,
                                audioBackbonePath = artifacts.backbonePath,
                                protopnetHead = artifacts.protopnetHead,
                                epMode = settings.preferredEp,
                            )
                        }
                        pss = app.diagnosticsRunner.capturePss()
                        busyLabel = null
                    }
                },
                enabled = busyLabel == null,
                shape = OculiRadii.Pill,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp),
            ) {
                Text(
                    text = "Benchmark Audio (Perch 5s + RAM)",
                    style = MaterialTheme.typography.labelLarge,
                )
            }

            Button(
                onClick = {
                    busyLabel = "Audio Golden Self-Test..."
                    scope.launch {
                        val artifacts = withContext(Dispatchers.IO) {
                            app.resolveAudioArtifacts(settings.selectedTier)
                        }
                        audioGoldenResult = withContext(Dispatchers.Default) {
                            app.diagnosticsRunner.runAudioGoldenSelfTest(
                                tier = settings.selectedTier,
                                audioBackbonePath = artifacts.backbonePath,
                                epMode = settings.preferredEp,
                            )
                        }
                        pss = app.diagnosticsRunner.capturePss()
                        busyLabel = null
                    }
                },
                enabled = busyLabel == null,
                shape = OculiRadii.Pill,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp),
            ) {
                Text(
                    text = "Audio Golden Self-Test",
                    style = MaterialTheme.typography.labelLarge,
                )
            }

            OutlinedButton(
                onClick = {
                    val report = app.diagnosticsRunner.buildReport(
                        tier = settings.selectedTier,
                        epBenchmarks = epBenchmarks,
                        stressCycles = stressCycles,
                        goldenSelfTest = goldenResult,
                        audioBenchmark = audioBenchmark,
                        audioGoldenSelfTest = audioGoldenResult,
                    )
                    val jsonText = app.diagnosticsRunner.toJson(report)
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("Oculi Diagnostics JSON", jsonText))
                    Toast.makeText(context, copiedToast, Toast.LENGTH_SHORT).show()
                },
                shape = OculiRadii.Pill,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = OculiSpacing.MinTouchTarget),
            ) {
                Text(
                    text = stringResource(R.string.diag_copy_json),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }

        busyLabel?.let { label ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OculiSpacing.GutterSm),
            ) {
                CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 3.dp)
                Text(
                    text = label,
                    style = OculiMonoStyle,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }

        if (epBenchmarks.isNotEmpty()) {
            Surface(
                shape = OculiRadii.Lg,
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                shadowElevation = if (isNight) 0.dp else 2.dp,
                border = cardBorder,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(OculiSpacing.GutterMd),
                    verticalArrangement = Arrangement.spacedBy(OculiSpacing.GutterXs),
                ) {
                    Text(
                        text = "CPU vs XNNPACK",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    for (entry in epBenchmarks) {
                        val line = if (entry.available) {
                            "${entry.epMode}: load=${entry.loadTimeMs}ms, infer=${"%.1f".format(entry.meanInferenceMs)}ms, " +
                                "pss=${"%.1f".format(entry.pssAfterLoad?.totalPssMb ?: 0.0)}MB"
                        } else {
                            "${entry.epMode}: ${entry.error}"
                        }
                        Text(
                            text = line,
                            style = OculiMonoStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        if (stressCycles.isNotEmpty()) {
            Surface(
                shape = OculiRadii.Lg,
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                shadowElevation = if (isNight) 0.dp else 2.dp,
                border = cardBorder,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(OculiSpacing.GutterMd),
                    verticalArrangement = Arrangement.spacedBy(OculiSpacing.GutterXs),
                ) {
                    Text(
                        text = "Load/Unload Stress (5x)",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    for (c in stressCycles) {
                        Text(
                            text = "#${c.cycle}: load=${c.loadTimeMs}ms infer=${c.inferenceTimeMs}ms " +
                                "pssAfterUnload=${"%.1f".format(c.pssAfterUnloadKb / 1024.0)}MB active=${c.activeSessionsAfterUnload}",
                            style = OculiMonoStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        goldenResult?.let { g ->
            Surface(
                shape = OculiRadii.Lg,
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                shadowElevation = if (isNight) 0.dp else 2.dp,
                border = cardBorder,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(OculiSpacing.GutterMd),
                    verticalArrangement = Arrangement.spacedBy(OculiSpacing.GutterXs),
                ) {
                    Text(
                        text = "Golden Self-Test: ${g.status}",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = g.detail,
                        style = OculiMonoStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        audioBenchmark?.let { ab ->
            Surface(
                shape = OculiRadii.Lg,
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                shadowElevation = if (isNight) 0.dp else 2.dp,
                border = cardBorder,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(OculiSpacing.GutterMd),
                    verticalArrangement = Arrangement.spacedBy(OculiSpacing.GutterXs),
                ) {
                    Text(
                        text = "Audio Perch 5s (${ab.epMode})",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    val detail = if (ab.available) {
                        "load=${ab.loadTimeMs}ms · window=${"%.1f".format(ab.meanWindowInferenceMs)}ms · " +
                            "head=${"%.2f".format(ab.headLatencyMs)}ms · " +
                            "pss=${"%.1f".format(ab.pssAfterLoad?.totalPssMb ?: 0.0)}MB"
                    } else {
                        ab.error ?: "Unavailable"
                    }
                    Text(
                        text = detail,
                        style = OculiMonoStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        audioGoldenResult?.let { ag ->
            Surface(
                shape = OculiRadii.Lg,
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                shadowElevation = if (isNight) 0.dp else 2.dp,
                border = cardBorder,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(OculiSpacing.GutterMd),
                    verticalArrangement = Arrangement.spacedBy(OculiSpacing.GutterXs),
                ) {
                    Text(
                        text = "Audio Golden Self-Test: ${ag.status}",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = ag.detail,
                        style = OculiMonoStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
