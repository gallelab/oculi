package org.gallelab.oculi.ui.diagnostics

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.widget.Toast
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.gallelab.oculi.OculiApp
import org.gallelab.oculi.R
import org.gallelab.oculi.data.UserSettings
import org.gallelab.oculi.ml.EpBenchmarkEntry
import org.gallelab.oculi.ml.ExecutionProviderMode
import org.gallelab.oculi.ml.GoldenSelfTestResult
import org.gallelab.oculi.ml.StressCycleEntry

@Composable
fun DiagnosticsScreen(
    app: OculiApp,
    settings: UserSettings,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val managerState by app.modelManager.state.collectAsState()

    var pss by remember { mutableStateOf(app.diagnosticsRunner.capturePss()) }
    var epBenchmarks by remember { mutableStateOf<List<EpBenchmarkEntry>>(emptyList()) }
    var stressCycles by remember { mutableStateOf<List<StressCycleEntry>>(emptyList()) }
    var goldenResult by remember { mutableStateOf<GoldenSelfTestResult?>(null) }
    var busyLabel by remember { mutableStateOf<String?>(null) }

    val totalRamMb = remember { app.diagnosticsRunner.deviceTotalRamMb() }
    val copiedToast = stringResource(R.string.diag_copied)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(R.string.diag_title),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )

        // Device + ModelManager live status
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "${Build.MANUFACTURER} ${Build.MODEL}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "ABI: ${Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown"} · API ${Build.VERSION.SDK_INT} · RAM: $totalRamMb MB",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    text = "Tier: ${settings.selectedTier.displayName} · Active sessions: ${managerState.activeSessionsCount} " +
                        "(loads=${managerState.totalLoads}, unloads=${managerState.totalUnloads}, lastLoad=${managerState.lastLoadTimeMs} ms)",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    text = "PSS Total: ${"%.1f".format(pss.totalPssMb)} MB · Graphics: ${"%.1f".format(pss.graphicsPssMb)} MB · Native: ${"%.1f".format(pss.nativeHeapPssMb)} MB",
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                )
            }
        }

        // Preferred Execution Provider selector
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (ep in ExecutionProviderMode.entries) {
                FilterChip(
                    selected = settings.preferredEp == ep,
                    onClick = { scope.launch { app.preferences.setPreferredEp(ep) } },
                    label = { Text("EP: ${ep.name}") },
                )
            }
        }

        // Action buttons
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { pss = app.diagnosticsRunner.capturePss() },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.diag_refresh_pss))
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
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.diag_run_ep_bench))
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
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.diag_run_stress))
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
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.diag_run_golden))
            }

            OutlinedButton(
                onClick = {
                    val report = app.diagnosticsRunner.buildReport(
                        tier = settings.selectedTier,
                        epBenchmarks = epBenchmarks,
                        stressCycles = stressCycles,
                        goldenSelfTest = goldenResult,
                    )
                    val jsonText = app.diagnosticsRunner.toJson(report)
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("Oculi Diagnostics JSON", jsonText))
                    Toast.makeText(context, copiedToast, Toast.LENGTH_SHORT).show()
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.diag_copy_json))
            }
        }

        busyLabel?.let { label ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CircularProgressIndicator()
                Text(label)
            }
        }

        if (epBenchmarks.isNotEmpty()) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text("CPU vs XNNPACK", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    for (entry in epBenchmarks) {
                        val line = if (entry.available) {
                            "${entry.epMode}: load=${entry.loadTimeMs}ms, infer=${"%.1f".format(entry.meanInferenceMs)}ms, " +
                                "pss=${"%.1f".format(entry.pssAfterLoad?.totalPssMb ?: 0.0)}MB"
                        } else {
                            "${entry.epMode}: ${entry.error}"
                        }
                        Text(line, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                    }
                }
            }
        }

        if (stressCycles.isNotEmpty()) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text("Load/Unload Stress (5x)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    for (c in stressCycles) {
                        Text(
                            text = "#${c.cycle}: load=${c.loadTimeMs}ms infer=${c.inferenceTimeMs}ms " +
                                "pssAfterUnload=${"%.1f".format(c.pssAfterUnloadKb / 1024.0)}MB active=${c.activeSessionsAfterUnload}",
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                }
            }
        }

        goldenResult?.let { g ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "Golden Self-Test: ${g.status}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = g.detail,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                    )
                }
            }
        }
    }
}
