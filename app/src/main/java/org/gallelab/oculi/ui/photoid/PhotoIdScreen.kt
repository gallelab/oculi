package org.gallelab.oculi.ui.photoid

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.gallelab.oculi.OculiApp
import org.gallelab.oculi.R
import org.gallelab.oculi.data.UserSettings
import org.gallelab.oculi.ml.ClassificationResult
import org.gallelab.oculi.ml.ClipImagePreprocessor
import org.gallelab.oculi.ml.PhotoObservation
import org.gallelab.oculi.ml.PlantOrgan
import org.gallelab.oculi.ml.PredictionStatus
import org.gallelab.oculi.ml.VisionClassifier
import java.io.File

private data class SelectedPhotoItem(
    val uri: Uri,
    val organ: PlantOrgan,
)

@Composable
fun PhotoIdScreen(
    app: OculiApp,
    settings: UserSettings,
    onOpenFicha: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var multiOrganMode by remember { mutableStateOf(true) } // Trees/plants multi-organ first
    var activeOrgan by remember { mutableStateOf(PlantOrgan.LEAF) }
    var selectedPhotos by remember { mutableStateOf<List<SelectedPhotoItem>>(emptyList()) }
    var isRunning by remember { mutableStateOf(false) }
    var lastInferenceMs by remember { mutableStateOf<Long?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var classification by remember { mutableStateOf<ClassificationResult?>(null) }
    var pendingCaptureUri by remember { mutableStateOf<Uri?>(null) }

    val artifacts = remember(settings.selectedTier) {
        app.resolveVisionArtifacts(settings.selectedTier)
    }

    fun addPhotoUri(uri: Uri) {
        classification = null
        errorMessage = null
        selectedPhotos = if (multiOrganMode) {
            (selectedPhotos + SelectedPhotoItem(uri, activeOrgan))
                .take(VisionClassifier.MAX_MULTI_ORGAN_PHOTOS)
        } else {
            listOf(SelectedPhotoItem(uri, activeOrgan))
        }
    }

    val singlePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) addPhotoUri(uri)
    }

    val multiPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(VisionClassifier.MAX_MULTI_ORGAN_PHOTOS),
    ) { uris ->
        if (uris.isNotEmpty()) {
            classification = null
            errorMessage = null
            val defaultOrgans = listOf(
                PlantOrgan.LEAF,
                PlantOrgan.FLOWER,
                PlantOrgan.FRUIT,
                PlantOrgan.BARK,
            )
            val newItems = uris.mapIndexed { idx, uri ->
                SelectedPhotoItem(uri, defaultOrgans[idx % defaultOrgans.size])
            }
            selectedPhotos = (selectedPhotos + newItems).take(VisionClassifier.MAX_MULTI_ORGAN_PHOTOS)
        }
    }

    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture(),
    ) { success ->
        val uri = pendingCaptureUri
        if (success && uri != null) {
            addPhotoUri(uri)
        }
    }

    fun launchCameraCapture() {
        val capturesDir = File(context.cacheDir, "captures").apply { mkdirs() }
        val file = File(capturesDir, "oculi_${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        pendingCaptureUri = uri
        takePictureLauncher.launch(uri)
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) launchCameraCapture()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(R.string.photo_title),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )

        // Mode toggle: Multi-organ (Trees/Plants up to 4 photos) vs Single Photo
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = multiOrganMode,
                onClick = {
                    multiOrganMode = true
                    classification = null
                },
                label = { Text(stringResource(R.string.photo_mode_multiorgan)) },
            )
            FilterChip(
                selected = !multiOrganMode,
                onClick = {
                    multiOrganMode = false
                    selectedPhotos = selectedPhotos.take(1)
                    classification = null
                },
                label = { Text(stringResource(R.string.photo_mode_single)) },
            )
        }

        if (multiOrganMode) {
            Text(
                text = stringResource(R.string.photo_multiorgan_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            // Organ tag selector for next captured/picked photo
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for (organ in PlantOrgan.entries) {
                    FilterChip(
                        selected = activeOrgan == organ,
                        onClick = { activeOrgan = organ },
                        label = { Text(organLabel(organ)) },
                    )
                }
            }
        }

        if (!artifacts.isReady) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(R.string.photo_models_missing, settings.selectedTier.displayName),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(14.dp),
                )
            }
        }

        // Capture / Pick / Clear buttons
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = {
                    val granted = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.CAMERA,
                    ) == PackageManager.PERMISSION_GRANTED
                    if (granted) {
                        launchCameraCapture()
                    } else {
                        cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                    }
                },
                enabled = !isRunning && selectedPhotos.size < VisionClassifier.MAX_MULTI_ORGAN_PHOTOS,
                modifier = Modifier.weight(1f),
            ) {
                Text(stringResource(R.string.photo_take_camera))
            }

            OutlinedButton(
                onClick = {
                    val req = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    if (multiOrganMode) {
                        multiPicker.launch(req)
                    } else {
                        singlePicker.launch(req)
                    }
                },
                enabled = !isRunning && selectedPhotos.size < VisionClassifier.MAX_MULTI_ORGAN_PHOTOS,
                modifier = Modifier.weight(1f),
            ) {
                Text(stringResource(R.string.photo_pick_gallery))
            }
        }

        if (selectedPhotos.isNotEmpty()) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "${selectedPhotos.size} / ${if (multiOrganMode) VisionClassifier.MAX_MULTI_ORGAN_PHOTOS else 1}",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    selectedPhotos.forEachIndexed { idx, item ->
                        Text(
                            text = "${idx + 1}. [${organLabel(item.organ)}] ${item.uri.lastPathSegment ?: item.uri}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                val backbone = artifacts.backbonePath ?: return@Button
                                isRunning = true
                                errorMessage = null
                                scope.launch {
                                    try {
                                        val (res, totalMs) = withContext(Dispatchers.Default) {
                                            val obsList = mutableListOf<PhotoObservation>()
                                            var inferMsSum = 0L
                                            for (photo in selectedPhotos) {
                                                val bmp = ClipImagePreprocessor.decodeFromUri(
                                                    context.contentResolver,
                                                    photo.uri,
                                                ) ?: error("No se pudo leer la imagen seleccionada")
                                                val tensor = try {
                                                    ClipImagePreprocessor.preprocess(bmp)
                                                } finally {
                                                    bmp.recycle()
                                                }
                                                val embRes = app.visionEncoder.encode(
                                                    chwTensor = tensor,
                                                    tier = settings.selectedTier,
                                                    modelPath = backbone,
                                                    epMode = settings.preferredEp,
                                                )
                                                inferMsSum += embRes.inferenceTimeMs
                                                obsList.add(
                                                    PhotoObservation(
                                                        embedding = embRes.embedding,
                                                        preProjEmbedding = embRes.preProjEmbedding,
                                                        organ = photo.organ,
                                                    )
                                                )
                                            }
                                            val classifier = VisionClassifier(
                                                tier = settings.selectedTier,
                                                checklist = app.checklistRepository.getAll(),
                                                head = artifacts.head,
                                                textEmbeddings = artifacts.textEmbeddings,
                                                thresholds = app.manifestRepository.loadThresholds(),
                                            )
                                            classifier.classifyMultiPhoto(obsList) to inferMsSum
                                        }
                                        classification = res
                                        lastInferenceMs = totalMs
                                    } catch (ex: Exception) {
                                        errorMessage = ex.message ?: "Inference failed"
                                    } finally {
                                        isRunning = false
                                    }
                                }
                            },
                            enabled = !isRunning && artifacts.isReady,
                        ) {
                            Text(stringResource(R.string.photo_identify))
                        }

                        OutlinedButton(
                            onClick = {
                                selectedPhotos = emptyList()
                                classification = null
                                errorMessage = null
                            },
                            enabled = !isRunning,
                        ) {
                            Text(stringResource(R.string.photo_clear))
                        }
                    }
                }
            }
        }

        if (isRunning) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CircularProgressIndicator()
                Text(text = "ONNX Runtime (${settings.selectedTier.displayName} / ${settings.preferredEp})...")
            }
        }

        errorMessage?.let { err ->
            Text(
                text = err,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
            )
        }

        classification?.let { result ->
            ClassificationResultCard(
                result = result,
                inferenceMs = lastInferenceMs,
                onOpenFicha = onOpenFicha,
            )
        }
    }
}

@Composable
private fun organLabel(organ: PlantOrgan): String = when (organ) {
    PlantOrgan.LEAF -> stringResource(R.string.organ_leaf)
    PlantOrgan.FLOWER -> stringResource(R.string.organ_flower)
    PlantOrgan.FRUIT -> stringResource(R.string.organ_fruit)
    PlantOrgan.BARK -> stringResource(R.string.organ_bark)
    PlantOrgan.WHOLE_PLANT -> stringResource(R.string.organ_whole_plant)
}

@Composable
private fun ClassificationResultCard(
    result: ClassificationResult,
    inferenceMs: Long?,
    onOpenFicha: (String) -> Unit,
) {
    val statusText = when (result.status) {
        PredictionStatus.CONFIDENT -> stringResource(R.string.photo_result_confident)
        PredictionStatus.UNCERTAIN -> stringResource(R.string.photo_result_uncertain)
        PredictionStatus.OUT_OF_SCOPE -> stringResource(R.string.photo_result_out_of_scope)
    }
    val containerColor = when (result.status) {
        PredictionStatus.CONFIDENT -> MaterialTheme.colorScheme.primaryContainer
        PredictionStatus.UNCERTAIN -> MaterialTheme.colorScheme.secondaryContainer
        PredictionStatus.OUT_OF_SCOPE -> MaterialTheme.colorScheme.errorContainer
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = containerColor),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = statusText,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "Fotos: ${result.photoCount} · Margen: ${"%.2f".format(result.margin)} " +
                    "(umbral ${"%.2f".format(result.appliedThreshold)}) · Otros: ${"%.2f".format(result.otrosScore)}" +
                    (inferenceMs?.let { " · ${it} ms" } ?: ""),
                style = MaterialTheme.typography.labelSmall,
            )

            result.top1?.takeIf { it.isGenusLevel }?.let { genusCand ->
                Text(
                    text = stringResource(
                        R.string.photo_rank_genus,
                        genusCand.entry?.scientificName ?: genusCand.slug,
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            for (cand in result.topCandidates) {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = cand.entry?.commonNameEs?.ifBlank { cand.slug } ?: cand.slug,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "${"%.1f".format(cand.score * 100f)}%",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        cand.entry?.let {
                            Text(
                                text = it.scientificName,
                                style = MaterialTheme.typography.bodySmall,
                                fontStyle = FontStyle.Italic,
                            )
                        }
                        LinearProgressIndicator(
                            progress = { cand.score.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedButton(onClick = { onOpenFicha(cand.slug) }) {
                            Text(stringResource(R.string.photo_open_ficha))
                        }
                    }
                }
            }
        }
    }
}
