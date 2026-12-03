package org.gallelab.oculi.ui.photoid

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Eco
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LocalFlorist
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Park
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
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
import org.gallelab.oculi.ui.components.BottomSheetDragHandle
import org.gallelab.oculi.ui.components.CircularIconButton
import org.gallelab.oculi.ui.components.ConfidenceDotsIndicator
import org.gallelab.oculi.ui.components.LocalFieldPhoto
import org.gallelab.oculi.ui.components.OfflinePill
import org.gallelab.oculi.ui.components.SpeciesArtworkPlaceholder
import org.gallelab.oculi.ui.theme.OculiMonoStyle
import org.gallelab.oculi.ui.theme.OculiRadii
import org.gallelab.oculi.ui.theme.OculiSpacing
import org.gallelab.oculi.ui.theme.OculiTheme
import java.io.File

private data class SelectedPhotoItem(
    val uri: Uri,
    val organ: PlantOrgan,
)

/**
 * Photo ID experience styled pixel-faithfully after Stitch screens:
 * - 2. Cámara con guía de órganos
 * - 3A. Identificado
 * - 3B. No estoy seguro
 */
@Composable
fun PhotoIdScreen(
    app: OculiApp,
    settings: UserSettings,
    collectionViewModel: org.gallelab.oculi.collection.CollectionViewModel? = null,
    onOpenFicha: (String) -> Unit,
    onToggleNightMode: () -> Unit,
    onOpenListeningPreview: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var multiOrganMode by remember { mutableStateOf(true) }
    var activeOrgan by remember { mutableStateOf(PlantOrgan.LEAF) }
    var selectedPhotos by remember { mutableStateOf<List<SelectedPhotoItem>>(emptyList()) }
    var isRunning by remember { mutableStateOf(false) }
    var lastInferenceMs by remember { mutableStateOf<Long?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var classification by remember { mutableStateOf<ClassificationResult?>(null) }
    var lastPrimaryEmbedding by remember { mutableStateOf<FloatArray?>(null) }
    var pendingCaptureUri by remember { mutableStateOf<Uri?>(null) }
    val checklistEntries = remember { app.checklistRepository.getAll() }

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

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.CAMERA,
            ) == PackageManager.PERMISSION_GRANTED,
        )
    }
    var cameraImageCapture by remember { mutableStateOf<ImageCapture?>(null) }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasCameraPermission = granted
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    LaunchedEffect(artifacts.backbonePath, settings.selectedTier, settings.preferredEp) {
        if (artifacts.backbonePath != null) {
            withContext(Dispatchers.IO) {
                app.prewarmVision(settings.selectedTier, settings.preferredEp)
            }
        }
    }

    fun captureWithCameraX() {
        val capture = cameraImageCapture ?: run {
            errorMessage = "Cámara inicializando, intenta de nuevo en un segundo."
            return
        }
        val capturesDir = File(context.cacheDir, "captures").apply { mkdirs() }
        val file = File(capturesDir, "oculi_${System.currentTimeMillis()}.jpg")
        val outputOptions = ImageCapture.OutputFileOptions.Builder(file).build()
        capture.takePicture(
            outputOptions,
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    addPhotoUri(Uri.fromFile(file))
                }

                override fun onError(exception: ImageCaptureException) {
                    errorMessage = exception.message ?: "Error al capturar foto"
                }
            },
        )
    }

    fun runInference() {
        val backbone = artifacts.backbonePath ?: return
        isRunning = true
        errorMessage = null
        scope.launch {
            try {
                val (res, totalMs) = withContext(Dispatchers.Default) {
                    val tTotal0 = android.os.SystemClock.elapsedRealtime()
                    val obsList = mutableListOf<PhotoObservation>()
                    var preprocessMsSum = 0L
                    var ortMsSum = 0L
                    var loadMsSum = 0L
                    var wasWarm = true
                    for (photo in selectedPhotos) {
                        val tPre0 = android.os.SystemClock.elapsedRealtime()
                        val bmp = ClipImagePreprocessor.decodeFromUri(
                            context.contentResolver,
                            photo.uri,
                        ) ?: error("No se pudo leer la imagen seleccionada")
                        val tensor = try {
                            ClipImagePreprocessor.preprocess(bmp)
                        } finally {
                            bmp.recycle()
                        }
                        preprocessMsSum += (android.os.SystemClock.elapsedRealtime() - tPre0)

                        val embRes = app.visionEncoder.encode(
                            chwTensor = tensor,
                            tier = settings.selectedTier,
                            modelPath = backbone,
                            epMode = settings.preferredEp,
                        )
                        val mmState = app.modelManager.state.value
                        if (!mmState.lastLoadWasWarm) {
                            wasWarm = false
                            loadMsSum += mmState.lastLoadTimeMs
                        }
                        ortMsSum += (embRes.inferenceTimeMs - if (!mmState.lastLoadWasWarm) mmState.lastLoadTimeMs else 0L).coerceAtLeast(0L)
                        obsList.add(
                            PhotoObservation(
                                embedding = embRes.embedding,
                                preProjEmbedding = embRes.preProjEmbedding,
                                organ = photo.organ,
                            ),
                        )
                    }
                    val tHead0 = android.os.SystemClock.elapsedRealtime()
                    val classifier = VisionClassifier(
                        tier = settings.selectedTier,
                        checklist = app.checklistRepository.getAll(),
                        head = artifacts.head,
                        textEmbeddings = artifacts.textEmbeddings,
                        thresholds = app.manifestRepository.loadThresholds(),
                    )
                    val classified = classifier.classifyMultiPhoto(obsList)
                    val headMs = android.os.SystemClock.elapsedRealtime() - tHead0
                    val totalElapsed = android.os.SystemClock.elapsedRealtime() - tTotal0
                    android.util.Log.i(
                        "OculiPerf",
                        "vision|warm=$wasWarm|load_ms=$loadMsSum|preprocess_ms=$preprocessMsSum|ort_ms=$ortMsSum|head_ms=$headMs|total_ms=$totalElapsed|photos=${selectedPhotos.size}|ep=${settings.preferredEp.name}",
                    )
                    classified to totalElapsed
                }
                classification = res
                lastInferenceMs = totalMs
            } catch (ex: Exception) {
                errorMessage = ex.message ?: "Inference failed"
            } finally {
                isRunning = false
            }
        }
    }

    val currentResult = classification
    if (currentResult != null) {
        if (currentResult.status == PredictionStatus.CONFIDENT) {
            IdentifiedResultView(
                result = currentResult,
                usedOrgans = selectedPhotos.map { it.organ }.distinct(),
                inferenceMs = lastInferenceMs,
                onBackToCamera = { classification = null },
                onOpenFicha = onOpenFicha,
                onSaveSighting = {
                    currentResult.top1?.let { top ->
                        collectionViewModel?.addSighting(
                            org.gallelab.oculi.data.collection.SightingEntity(
                                slug = top.slug,
                                scientificName = top.entry?.scientificName ?: top.slug,
                                commonNameEs = top.entry?.commonNameEs ?: top.slug,
                                commonNameEn = top.entry?.commonNameEn ?: top.slug,
                                taxonGroup = top.entry?.taxonGroup?.key ?: "plant",
                                locationName = "Valle del Cauca",
                                observedAtEpochMs = System.currentTimeMillis(),
                                modality = "photo",
                                confidence = top.score,
                                tierUsed = settings.selectedTier.id,
                            ),
                        )
                        Toast.makeText(
                            context,
                            "Avistamiento guardado: ${top.entry?.commonNameEs ?: top.slug}",
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                },
            )
        } else {
            val missingOrgan = PlantOrgan.entries.firstOrNull { cand ->
                selectedPhotos.none { it.organ == cand }
            } ?: PlantOrgan.BARK
            UncertainResultView(
                result = currentResult,
                missingOrgan = missingOrgan,
                onBackToCamera = { classification = null },
                onAddMissingOrganPhoto = { organ ->
                    activeOrgan = organ
                    multiOrganMode = true
                    classification = null
                },
                onOpenFicha = onOpenFicha,
            )
        }
        return
    }

    val galleryThumb = rememberLatestGalleryBitmap(selectedPhotos.lastOrNull()?.uri)
    CameraGuideContent(
        activeOrgan = activeOrgan,
        selectedOrgans = selectedPhotos.map { it.organ },
        modelsReady = artifacts.isReady,
        tierDisplayName = settings.selectedTier.displayName,
        epLabel = settings.preferredEp.name,
        isRunning = isRunning,
        errorMessage = errorMessage,
        onSelectOrgan = { activeOrgan = it },
        onClearPhotos = {
            selectedPhotos = emptyList()
            errorMessage = null
        },
        onToggleNightMode = onToggleNightMode,
        onOpenGallery = {
            val req = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            if (multiOrganMode) multiPicker.launch(req) else singlePicker.launch(req)
        },
        onTakePhoto = {
            if (hasCameraPermission) {
                captureWithCameraX()
            } else {
                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
            }
        },
        onIdentify = { runInference() },
        onOpenSound = {
            onOpenListeningPreview()
        },
        useStitchSampleViewfinder = false,
        galleryThumb = galleryThumb,
        viewfinderContent = {
            CameraXLiveViewfinder(
                hasPermission = hasCameraPermission,
                onRequestPermission = { cameraPermissionLauncher.launch(Manifest.permission.CAMERA) },
                onImageCaptureReady = { cameraImageCapture = it },
                modifier = Modifier.fillMaxSize(),
            )
        },
    )
}

/**
 * Exact Stitch 2 ("Cámara con guía de órganos") layout.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CameraGuideContent(
    activeOrgan: PlantOrgan,
    selectedOrgans: List<PlantOrgan>,
    modelsReady: Boolean,
    tierDisplayName: String,
    epLabel: String,
    isRunning: Boolean,
    errorMessage: String?,
    onSelectOrgan: (PlantOrgan) -> Unit,
    onClearPhotos: () -> Unit,
    onToggleNightMode: () -> Unit,
    onOpenGallery: () -> Unit,
    onTakePhoto: () -> Unit,
    onIdentify: () -> Unit,
    onOpenSound: () -> Unit,
    useStitchSampleViewfinder: Boolean = false,
    galleryThumb: ImageBitmap? = null,
    viewfinderContent: (@Composable BoxScope.() -> Unit)? = null,
) {
    val isNight = OculiTheme.colors.isNightMode
    val overlayScrim = if (isNight) Color(0xCC080100) else Color.Black.copy(alpha = 0.55f)
    val canAddMore = !isRunning && selectedOrgans.size < VisionClassifier.MAX_MULTI_ORGAN_PHOTOS

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        when {
            viewfinderContent != null -> viewfinderContent()
            useStitchSampleViewfinder -> LocalFieldPhoto(
                resId = R.drawable.stitch_guayacan_flowers,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (isNight) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0x993D0000)),
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Black.copy(alpha = 0.70f),
                            Color.Transparent,
                            Color.Black.copy(alpha = 0.80f),
                        ),
                    ),
                ),
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = OculiSpacing.GutterMd, vertical = OculiSpacing.GutterMd),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // Top Bar + Wrapping Organ Chips + Hint
            Column(verticalArrangement = Arrangement.spacedBy(OculiSpacing.GutterMd)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularIconButton(
                        icon = Icons.Filled.Close,
                        contentDescription = stringResource(R.string.photo_clear),
                        onClick = onClearPhotos,
                        containerColor = overlayScrim,
                        contentColor = Color.White,
                        size = 48.dp,
                        iconSize = 22.dp,
                    )

                    OfflinePill()

                    CircularIconButton(
                        icon = Icons.Filled.DarkMode,
                        contentDescription = stringResource(R.string.photo_night_mode_a11y),
                        onClick = onToggleNightMode,
                        containerColor = if (isNight) OculiTheme.colors.nightSurfaceHigh else overlayScrim,
                        contentColor = if (isNight) OculiTheme.colors.nightRedBright else Color.White,
                        border = if (isNight) BorderStroke(1.dp, OculiTheme.colors.nightRed) else null,
                        size = 48.dp,
                        iconSize = 22.dp,
                    )
                }

                // Wrapping Organ Chips (Stitch 2: flex-wrap gap-2)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(OculiSpacing.GutterSm),
                    verticalArrangement = Arrangement.spacedBy(OculiSpacing.GutterSm),
                ) {
                    for (organ in PlantOrgan.entries) {
                        val selected = activeOrgan == organ
                        Surface(
                            onClick = { onSelectOrgan(organ) },
                            shape = OculiRadii.Pill,
                            color = if (selected) OculiTheme.colors.guayacan else overlayScrim,
                            contentColor = if (selected) OculiTheme.colors.onGuayacan else Color.White,
                            shadowElevation = if (selected) 2.dp else 0.dp,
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
                                    text = organLabel(organ),
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            }
                        }
                    }
                }

                // Small Hint Text
                Surface(
                    shape = OculiRadii.Md,
                    color = overlayScrim,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(R.string.photo_multiorgan_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White,
                        modifier = Modifier.padding(
                            horizontal = OculiSpacing.GutterMd,
                            vertical = OculiSpacing.GutterSm,
                        ),
                    )
                }

                if (!modelsReady) {
                    Surface(
                        shape = OculiRadii.Md,
                        color = OculiTheme.colors.warningContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = stringResource(R.string.photo_models_missing, tierDisplayName),
                            style = MaterialTheme.typography.bodySmall,
                            color = OculiTheme.colors.onWarningContainer,
                            modifier = Modifier.padding(OculiSpacing.GutterSm),
                        )
                    }
                }
            }

            // Center Soft Frame Guide (4 Guayacán rounded corner brackets, 3:4 aspect)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clipToBounds()
                    .padding(horizontal = OculiSpacing.GutterLg, vertical = OculiSpacing.GutterSm),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight(0.86f)
                        .aspectRatio(3f / 4f, matchHeightConstraintsFirst = true)
                        .heightIn(max = 280.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    val bracketColor = OculiTheme.colors.guayacan
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val strokePx = 2.5.dp.toPx()
                        val arm = 32.dp.toPx()
                        val r = 16.dp.toPx()
                        val w = size.width
                        val h = size.height
                        val style = Stroke(width = strokePx, cap = StrokeCap.Round)

                        // Top-left corner
                        drawPath(
                            Path().apply {
                                moveTo(0f, arm)
                                lineTo(0f, r)
                                quadraticTo(0f, 0f, r, 0f)
                                lineTo(arm, 0f)
                            },
                            color = bracketColor,
                            style = style,
                        )
                        // Top-right corner
                        drawPath(
                            Path().apply {
                                moveTo(w - arm, 0f)
                                lineTo(w - r, 0f)
                                quadraticTo(w, 0f, w, r)
                                lineTo(w, arm)
                            },
                            color = bracketColor,
                            style = style,
                        )
                        // Bottom-left corner
                        drawPath(
                            Path().apply {
                                moveTo(0f, h - arm)
                                lineTo(0f, h - r)
                                quadraticTo(0f, h, r, h)
                                lineTo(arm, h)
                            },
                            color = bracketColor,
                            style = style,
                        )
                        // Bottom-right corner
                        drawPath(
                            Path().apply {
                                moveTo(w - arm, h)
                                lineTo(w - r, h)
                                quadraticTo(w, h, w, h - r)
                                lineTo(w, h - arm)
                            },
                            color = bracketColor,
                            style = style,
                        )
                    }

                    if (isRunning) {
                        Surface(
                            shape = OculiRadii.Md,
                            color = overlayScrim,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                CircularProgressIndicator(
                                    color = OculiTheme.colors.guayacan,
                                    modifier = Modifier.size(22.dp),
                                    strokeWidth = 2.5.dp,
                                )
                                Text(
                                    text = "ONNX ($tierDisplayName / $epLabel)…",
                                    style = OculiMonoStyle,
                                    color = Color.White,
                                )
                            }
                        }
                    }
                }
            }

            // Queued photos CTA (if any) + Bottom Camera Controls (Gallery · Shutter · Sonido)
            Column(verticalArrangement = Arrangement.spacedBy(OculiSpacing.GutterSm)) {
                errorMessage?.let { err ->
                    Surface(
                        shape = OculiRadii.Md,
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(OculiSpacing.GutterSm),
                        )
                    }
                }

                if (selectedOrgans.isNotEmpty()) {
                    Button(
                        onClick = onIdentify,
                        enabled = !isRunning && modelsReady,
                        shape = OculiRadii.Pill,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = OculiTheme.colors.guayacan,
                            contentColor = OculiTheme.colors.onGuayacan,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 50.dp),
                    ) {
                        Text(
                            text = "${stringResource(R.string.photo_identify)} (${selectedOrgans.size}/${VisionClassifier.MAX_MULTI_ORGAN_PHOTOS})",
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = OculiSpacing.GutterSm, vertical = OculiSpacing.GutterSm),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // Gallery photo thumbnail button (56dp x 56dp, rounded-16dp)
                    Surface(
                        onClick = onOpenGallery,
                        enabled = canAddMore,
                        shape = OculiRadii.Md,
                        color = Color(0xFF1C241F),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.25f)),
                        shadowElevation = 4.dp,
                        modifier = Modifier.size(56.dp),
                    ) {
                        when {
                            galleryThumb != null -> Image(
                                bitmap = galleryThumb,
                                contentDescription = stringResource(R.string.photo_pick_gallery),
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                            useStitchSampleViewfinder -> LocalFieldPhoto(
                                resId = R.drawable.stitch_guayacan_tree,
                                contentDescription = stringResource(R.string.photo_pick_gallery),
                                modifier = Modifier.fillMaxSize(),
                            )
                            else -> Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.PhotoLibrary,
                                    contentDescription = stringResource(R.string.photo_pick_gallery),
                                    tint = Color.White.copy(alpha = 0.85f),
                                    modifier = Modifier.size(26.dp),
                                )
                            }
                        }
                    }

                    // Primary 80dp Shutter Button (4dp white border, primary/80 fill, 56dp white inner circle)
                    Box(
                        modifier = Modifier
                            .size(80.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.80f))
                            .border(4.dp, Color.White, CircleShape)
                            .clickable(
                                enabled = canAddMore,
                                onClickLabel = stringResource(R.string.photo_take_camera),
                                onClick = onTakePhoto,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(CircleShape)
                                .background(if (canAddMore) Color.White else Color.White.copy(alpha = 0.45f)),
                        )
                    }

                    // Sonido shortcut button (56dp x 56dp, rounded-16dp, bg-black/55)
                    Surface(
                        onClick = onOpenSound,
                        shape = OculiRadii.Md,
                        color = overlayScrim,
                        contentColor = Color.White,
                        modifier = Modifier.sizeIn(minWidth = 56.dp, minHeight = 56.dp),
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Mic,
                                contentDescription = null,
                                tint = OculiTheme.colors.guayacan,
                                modifier = Modifier.size(24.dp),
                            )
                            Text(
                                text = stringResource(R.string.photo_sound_shortcut),
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Stitch 3A ("Identificado") confident identification sheet.
 */
@Composable
fun IdentifiedResultView(
    result: ClassificationResult,
    usedOrgans: List<PlantOrgan>,
    inferenceMs: Long?,
    onBackToCamera: () -> Unit,
    onOpenFicha: (String) -> Unit,
    onSaveSighting: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val top = result.top1 ?: return
    val saveHint = stringResource(R.string.photo_save_sighting_future)
    val isNight = OculiTheme.colors.isNightMode

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        // Photo Full-Bleed Top Half (320dp = h-80)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(320.dp),
        ) {
            SpeciesArtworkPlaceholder(
                group = top.entry?.taxonGroup,
                slug = top.slug,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Black.copy(alpha = 0.50f),
                                Color.Transparent,
                                Color.Black.copy(alpha = 0.30f),
                            ),
                        ),
                    ),
            )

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
                    contentDescription = stringResource(R.string.photo_back_to_camera),
                    onClick = onBackToCamera,
                )
                OfflinePill()
            }
        }

        // Overlapping Rounded Bottom Sheet (296dp down to bottom edge, zero gap)
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 296.dp),
            shape = OculiRadii.SheetTop,
            color = MaterialTheme.colorScheme.surface,
            shadowElevation = if (isNight) 0.dp else 8.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = OculiSpacing.GutterLg, vertical = OculiSpacing.GutterMd),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(OculiSpacing.GutterMd)) {
                    BottomSheetDragHandle(modifier = Modifier.align(Alignment.CenterHorizontally))

                    // Status pill + 3-dot confidence indicator
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(
                            shape = OculiRadii.Pill,
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            shadowElevation = if (isNight) 0.dp else 2.dp,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(OculiSpacing.GutterXs),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Verified,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(14.dp),
                                )
                                Text(
                                    text = stringResource(R.string.photo_result_confident),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }

                        ConfidenceDotsIndicator(score = top.score, dotSize = 10.dp)
                    }

                    // Common name + italic scientific name
                    Column(verticalArrangement = Arrangement.spacedBy(OculiSpacing.GutterXs)) {
                        Text(
                            text = top.entry?.commonNameEs?.ifBlank { top.slug } ?: top.slug,
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        top.entry?.let { entry ->
                            Text(
                                text = if (entry.isGenusLevel) "${entry.scientificName} sp." else entry.scientificName,
                                style = MaterialTheme.typography.bodyLarge,
                                fontStyle = FontStyle.Italic,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    if (top.isGenusLevel) {
                        Surface(
                            shape = OculiRadii.Pill,
                            color = OculiTheme.colors.warningContainer,
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.photo_rank_genus,
                                    top.entry?.scientificName ?: top.slug,
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                color = OculiTheme.colors.onWarningContainer,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }
                    }

                    // Organ chips used
                    if (usedOrgans.isNotEmpty()) {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(OculiSpacing.GutterSm),
                        ) {
                            for (organ in usedOrgans) {
                                Surface(
                                    shape = OculiRadii.Pill,
                                    color = OculiTheme.colors.guayacanContainer,
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(OculiSpacing.GutterXs),
                                    ) {
                                        Icon(
                                            imageVector = if (organ == PlantOrgan.FLOWER) Icons.Filled.LocalFlorist else Icons.Filled.Eco,
                                            contentDescription = null,
                                            tint = OculiTheme.colors.onGuayacanContainer,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Text(
                                            text = organLabel(organ),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = OculiTheme.colors.onGuayacanContainer,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Primary "Ver ficha" + Secondary Bookmark icon button
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = OculiSpacing.GutterSm),
                    horizontalArrangement = Arrangement.spacedBy(OculiSpacing.GutterSm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(
                        onClick = { onOpenFicha(top.slug) },
                        shape = OculiRadii.Pill,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        elevation = ButtonDefaults.buttonElevation(defaultElevation = 4.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 52.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.photo_open_ficha),
                            style = MaterialTheme.typography.labelLarge,
                        )
                        Spacer(modifier = Modifier.width(OculiSpacing.GutterSm))
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                    }

                    CircularIconButton(
                        icon = Icons.Filled.BookmarkAdd,
                        contentDescription = stringResource(R.string.photo_save_sighting_a11y),
                        onClick = {
                            if (onSaveSighting != null) {
                                onSaveSighting()
                            } else {
                                Toast.makeText(context, saveHint, Toast.LENGTH_SHORT).show()
                            }
                        },
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                        contentColor = MaterialTheme.colorScheme.primary,
                        size = 52.dp,
                        iconSize = 24.dp,
                    )
                }
            }
        }
    }
}

/**
 * Stitch 3B ("No estoy seguro") uncertain / out-of-scope candidate list.
 */
@Composable
fun UncertainResultView(
    result: ClassificationResult,
    missingOrgan: PlantOrgan,
    onBackToCamera: () -> Unit,
    onAddMissingOrganPhoto: (PlantOrgan) -> Unit,
    onOpenFicha: (String) -> Unit,
    checklistEntries: List<org.gallelab.oculi.data.ChecklistEntry> = emptyList(),
    onTeachOculi: ((String) -> Unit)? = null,
) {
    var showTeachDialog by remember { mutableStateOf(false) }
    val isNight = OculiTheme.colors.isNightMode
    val cardBorder = if (isNight) BorderStroke(1.dp, OculiTheme.colors.nightBorder) else null

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .padding(OculiSpacing.PageMargin),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(OculiSpacing.GutterMd),
        ) {
            // Top bar: Back + "No estoy seguro" + Offline Pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(OculiSpacing.GutterSm),
                ) {
                    CircularIconButton(
                        icon = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.photo_back_to_camera),
                        onClick = onBackToCamera,
                    )
                    Text(
                        text = stringResource(R.string.photo_result_uncertain),
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                OfflinePill()
            }

            // Calm Amber Banner (Guayacán container, not alarming)
            Surface(
                shape = OculiRadii.Lg,
                color = OculiTheme.colors.guayacanContainer,
                shadowElevation = if (isNight) 0.dp else 1.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(OculiSpacing.GutterMd),
                    horizontalArrangement = Arrangement.spacedBy(OculiSpacing.GutterSm),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Info,
                        contentDescription = null,
                        tint = OculiTheme.colors.onGuayacanContainer,
                        modifier = Modifier
                            .padding(top = 2.dp)
                            .size(20.dp),
                    )
                    Text(
                        text = stringResource(R.string.photo_uncertain_banner),
                        style = MaterialTheme.typography.bodyMedium,
                        color = OculiTheme.colors.onGuayacanContainer,
                    )
                }
            }

            // 3 Large Candidate Cards with local WebP thumbnails
            Column(verticalArrangement = Arrangement.spacedBy(OculiSpacing.GutterMd)) {
                for (cand in result.topCandidates.take(3)) {
                    Surface(
                        onClick = { onOpenFicha(cand.slug) },
                        shape = OculiRadii.Lg,
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        shadowElevation = if (isNight) 0.dp else 2.dp,
                        border = cardBorder,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(OculiSpacing.GutterSm),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(OculiSpacing.GutterMd),
                        ) {
                            SpeciesArtworkPlaceholder(
                                group = cand.entry?.taxonGroup,
                                slug = cand.slug,
                                modifier = Modifier
                                    .size(80.dp)
                                    .clip(OculiRadii.Md),
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(OculiSpacing.GutterXs),
                            ) {
                                Text(
                                    text = cand.entry?.commonNameEs?.ifBlank { cand.slug } ?: cand.slug,
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                cand.entry?.let { entry ->
                                    Text(
                                        text = entry.scientificName,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontStyle = FontStyle.Italic,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                ConfidenceDotsIndicator(score = cand.score, dotSize = 8.dp)
                            }
                            Icon(
                                imageVector = Icons.Filled.ChevronRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                }
            }
        }

        // Primary CTA with missing organ icon in thumb reach
        Button(
            onClick = { onAddMissingOrganPhoto(missingOrgan) },
            shape = OculiRadii.Pill,
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
            elevation = ButtonDefaults.buttonElevation(defaultElevation = 4.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = OculiSpacing.GutterMd)
                .heightIn(min = 56.dp),
        ) {
            Icon(
                imageVector = Icons.Filled.Park,
                contentDescription = null,
                modifier = Modifier.size(22.dp),
            )
            Spacer(modifier = Modifier.width(OculiSpacing.GutterSm))
            Text(
                text = stringResource(R.string.photo_add_missing_organ, organWithArticle(missingOrgan)),
                style = MaterialTheme.typography.labelLarge,
            )
        }

        if (onTeachOculi != null && checklistEntries.isNotEmpty()) {
            OutlinedButton(
                onClick = { showTeachDialog = true },
                shape = OculiRadii.Pill,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = OculiSpacing.GutterXs)
                    .heightIn(min = 48.dp),
            ) {
                Text(
                    text = stringResource(R.string.teach_oculi_cta),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }

    if (showTeachDialog && onTeachOculi != null) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showTeachDialog = false },
            title = { Text(text = stringResource(R.string.teach_oculi_title)) },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 320.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for (entry in checklistEntries) {
                        Surface(
                            onClick = {
                                onTeachOculi(entry.slug)
                                showTeachDialog = false
                            },
                            shape = OculiRadii.Md,
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(
                                    text = entry.commonNameEs.ifBlank { entry.scientificName },
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                Text(
                                    text = entry.scientificName,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontStyle = FontStyle.Italic,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = { showTeachDialog = false }) {
                    Text(text = stringResource(R.string.ficha_back))
                }
            },
        )
    }
}

@Composable
private fun organWithArticle(organ: PlantOrgan): String = when (organ) {
    PlantOrgan.LEAF -> stringResource(R.string.organ_leaf_article)
    PlantOrgan.FLOWER -> stringResource(R.string.organ_flower_article)
    PlantOrgan.FRUIT -> stringResource(R.string.organ_fruit_article)
    PlantOrgan.BARK -> stringResource(R.string.organ_bark_article)
    PlantOrgan.WHOLE_PLANT -> stringResource(R.string.organ_whole_plant_article)
}

@Composable
private fun organLabel(organ: PlantOrgan): String = when (organ) {
    PlantOrgan.LEAF -> stringResource(R.string.organ_leaf)
    PlantOrgan.FLOWER -> stringResource(R.string.organ_flower)
    PlantOrgan.FRUIT -> stringResource(R.string.organ_fruit)
    PlantOrgan.BARK -> stringResource(R.string.organ_bark)
    PlantOrgan.WHOLE_PLANT -> stringResource(R.string.organ_whole_plant)
}
