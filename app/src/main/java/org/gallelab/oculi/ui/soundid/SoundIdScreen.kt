package org.gallelab.oculi.ui.soundid

import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.outlined.NightsStay
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import org.gallelab.oculi.OculiApp
import org.gallelab.oculi.R
import org.gallelab.oculi.audio.LiveAudioDetection
import org.gallelab.oculi.audio.SoundIdViewModel
import org.gallelab.oculi.collection.CollectionViewModel
import org.gallelab.oculi.data.UserSettings
import org.gallelab.oculi.ui.components.CircularIconButton
import org.gallelab.oculi.ui.components.OfflinePill
import org.gallelab.oculi.ui.theme.OculiMonoStyle
import org.gallelab.oculi.ui.theme.OculiRadii
import org.gallelab.oculi.ui.theme.OculiSpacing
import org.gallelab.oculi.ui.theme.OculiTheme
import java.util.Locale

@Composable
fun SoundIdScreen(
    app: OculiApp,
    settings: UserSettings,
    collectionViewModel: CollectionViewModel?,
    onOpenFicha: (String) -> Unit,
    onToggleNightMode: () -> Unit,
    onBack: () -> Unit,
    autoStartListening: Boolean = false,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val viewModel = remember(app, collectionViewModel) {
        SoundIdViewModel(app, collectionViewModel)
    }
    val state by viewModel.uiState.collectAsState()
    val isNight = OculiTheme.colors.isNightMode
    val cardBorder = if (isNight) BorderStroke(1.dp, OculiTheme.colors.nightBorder) else null

    var savedSlugs by remember { mutableStateOf<Set<String>>(emptySet()) }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(settings.selectedTier) {
        viewModel.refreshAvailability(settings)
    }

    LaunchedEffect(state.detections.isNotEmpty(), state.isListening) {
        while (state.isListening || state.detections.isNotEmpty()) {
            nowMs = System.currentTimeMillis()
            delay(1000L)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            viewModel.stopListening()
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            viewModel.startListening(scope, settings)
        } else {
            Toast.makeText(
                context,
                "Se requiere permiso de micrófono para escuchar offline.",
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            viewModel.analyzeImportedFile(
                scope = scope,
                resolver = context.contentResolver,
                uri = uri,
                settings = settings,
            )
        }
    }

    fun requestStartListening() {
        val hasMic = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (hasMic) {
            viewModel.startListening(scope, settings)
        } else {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    LaunchedEffect(autoStartListening, state.modelsReady) {
        if (autoStartListening && state.modelsReady && !state.isListening) {
            requestStartListening()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(OculiSpacing.PageMargin),
        verticalArrangement = Arrangement.spacedBy(OculiSpacing.GutterMd),
    ) {
        // Header (Stitch 7 Day / Stitch 6 Night)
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
                CircularIconButton(
                    icon = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.ficha_back),
                    onClick = {
                        viewModel.stopListening()
                        onBack()
                    },
                )
                Text(
                    text = if (isNight) "Audio noche" else "Audio · Aves",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OculiSpacing.GutterXs),
            ) {
                IconButton(onClick = onToggleNightMode) {
                    Icon(
                        imageVector = if (isNight) Icons.Filled.NightsStay else Icons.Outlined.NightsStay,
                        contentDescription = "Modo noche rojo",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
                OfflinePill()
            }
        }

        // Live Spectrogram Card
        Surface(
            shape = OculiRadii.Lg,
            color = if (isNight) Color.Black else MaterialTheme.colorScheme.surfaceContainerLowest,
            shadowElevation = if (isNight) 0.dp else 2.dp,
            border = cardBorder,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(OculiSpacing.GutterMd),
                verticalArrangement = Arrangement.spacedBy(OculiSpacing.GutterSm),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.GraphicEq,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = if (state.isListening) "Grabando 32 kHz mono" else "Listo para escuchar",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    val mins = state.elapsedSeconds / 60
                    val secs = state.elapsedSeconds % 60
                    Text(
                        text = String.format(
                            Locale.US,
                            "%02d:%02d · %.1f kHz",
                            mins,
                            secs,
                            state.peakFreqKhz,
                        ),
                        style = OculiMonoStyle,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }

                SpectrogramCanvas(
                    columns = state.spectrogramColumns,
                    isNight = isNight,
                    primaryColor = MaterialTheme.colorScheme.primary,
                    accentColor = if (isNight) OculiTheme.colors.nightBorder else OculiTheme.colors.guayacan,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(148.dp),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(OculiSpacing.GutterSm),
                ) {
                    Button(
                        onClick = {
                            if (state.isListening) {
                                viewModel.stopListening()
                            } else {
                                requestStartListening()
                            }
                        },
                        enabled = !state.isAnalyzingFile,
                        shape = OculiRadii.Pill,
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (state.isListening) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        modifier = Modifier
                            .weight(0.9f)
                            .heightIn(min = 52.dp),
                    ) {
                        Icon(
                            imageVector = if (state.isListening) Icons.Filled.Stop else Icons.Filled.Mic,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.size(4.dp))
                        Text(
                            text = if (state.isListening) "Detener" else "Escuchar",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            softWrap = false,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                    }

                    OutlinedButton(
                        onClick = {
                            filePickerLauncher.launch(
                                arrayOf("audio/*", "audio/wav", "audio/mpeg", "audio/mp4", "audio/ogg"),
                            )
                        },
                        enabled = !state.isAnalyzingFile,
                        shape = OculiRadii.Pill,
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 12.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                        modifier = Modifier
                            .weight(1.1f)
                            .heightIn(min = 52.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.UploadFile,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.size(4.dp))
                        Text(
                            text = "Importar audio",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            softWrap = false,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                    }
                }

                if (state.isAnalyzingFile) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(OculiSpacing.GutterSm),
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text(
                            text = "Analizando archivo de audio con Perch...",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                val status = state.lastStatusMessage
                val latency = state.lastInferenceMs
                if (status != null || latency != null) {
                    val info = buildString {
                        if (latency != null) append("Perch ${latency} ms/ventana")
                        if (status != null) {
                            if (isNotEmpty()) append(" · ")
                            append(status)
                        }
                    }
                    Text(
                        text = info,
                        style = OculiMonoStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // Detections section
        Text(
            text = if (state.detections.isEmpty()) {
                "Sin detecciones recientes"
            } else {
                "Detecciones (${state.detections.size})"
            },
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )

        if (state.detections.isEmpty()) {
            Surface(
                shape = OculiRadii.Lg,
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = cardBorder,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = if (state.modelsReady) {
                        "Presiona Escuchar o importa un archivo (.wav, .mp3, .m4a, .ogg) para identificar aves, ranas e insectos offline."
                    } else {
                        "Falta descargar el Core Pack para activar Perch offline."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(OculiSpacing.GutterMd),
                )
            }
        } else {
            for (det in state.detections) {
                DetectionCard(
                    detection = det,
                    nowMs = nowMs,
                    isNight = isNight,
                    cardBorder = cardBorder,
                    isSaved = det.slug in savedSlugs,
                    onOpenFicha = { onOpenFicha(det.slug) },
                    onSaveSighting = {
                        viewModel.saveAudioSighting(det, settings)
                        savedSlugs = savedSlugs + det.slug
                        Toast.makeText(
                            context,
                            "Avistamiento guardado: ${det.commonNameEs}",
                            Toast.LENGTH_SHORT,
                        ).show()
                    },
                )
            }
        }
    }
}

@Composable
private fun SpectrogramCanvas(
    columns: List<FloatArray>,
    isNight: Boolean,
    primaryColor: Color,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    val bgColor = if (isNight) Color(0xFF0A0000) else Color(0xFF101D17)
    Canvas(modifier = modifier) {
        drawRoundRect(
            color = bgColor,
            cornerRadius = CornerRadius(24f, 24f),
        )
        if (columns.isEmpty()) return@Canvas
        val numCols = columns.size
        val numBands = columns.first().size.coerceAtLeast(1)
        val colW = size.width / numCols.toFloat()
        val bandH = size.height / numBands.toFloat()
        for (c in 0 until numCols) {
            val col = columns[c]
            for (b in 0 until minOf(numBands, col.size)) {
                val energy = col[b].coerceIn(0f, 1f)
                if (energy <= 0.04f) continue
                val y = size.height - (b + 1) * bandH
                val color = if (energy > 0.65f) {
                    accentColor.copy(alpha = (0.45f + 0.55f * energy).coerceIn(0f, 1f))
                } else {
                    primaryColor.copy(alpha = (0.2f + 0.8f * energy).coerceIn(0f, 1f))
                }
                drawRect(
                    color = color,
                    topLeft = Offset(c * colW + 1f, y + 1f),
                    size = Size((colW - 2f).coerceAtLeast(1f), (bandH - 2f).coerceAtLeast(1f)),
                )
            }
        }
    }
}

@Composable
private fun DetectionCard(
    detection: LiveAudioDetection,
    nowMs: Long,
    isNight: Boolean,
    cardBorder: BorderStroke?,
    isSaved: Boolean,
    onOpenFicha: () -> Unit,
    onSaveSighting: () -> Unit,
) {
    val ageSec = ((nowMs - detection.lastSeenAtEpochMs) / 1000L).coerceAtLeast(0L)
    val recencyLabel = if (ageSec <= 6L) "Cantando" else "Hace ${ageSec} s"
    val pct = (detection.score * 100f).toInt().coerceIn(0, 99)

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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = detection.commonNameEs,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = detection.scientificName,
                        style = MaterialTheme.typography.bodySmall,
                        fontStyle = FontStyle.Italic,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Surface(
                        shape = OculiRadii.Pill,
                        color = if (ageSec <= 6L) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                    ) {
                        Text(
                            text = recencyLabel,
                            style = OculiMonoStyle,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "$pct% · ${detection.taxonGroup.key}",
                        style = OculiMonoStyle,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            if (!detection.soundSupported) {
                Text(
                    text = "Especie sin referencia acústica validada (resultado aproximado).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(OculiSpacing.GutterSm),
            ) {
                OutlinedButton(
                    onClick = onOpenFicha,
                    shape = OculiRadii.Pill,
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 44.dp),
                ) {
                    Text(
                        text = "Ver ficha",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        softWrap = false,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                }
                Button(
                    onClick = onSaveSighting,
                    enabled = !isSaved,
                    shape = OculiRadii.Pill,
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 44.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.BookmarkAdd,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.size(4.dp))
                    Text(
                        text = if (isSaved) "Guardado" else "Guardar",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        softWrap = false,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
