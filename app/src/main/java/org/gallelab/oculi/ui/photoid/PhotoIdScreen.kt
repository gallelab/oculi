package org.gallelab.oculi.ui.photoid

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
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
import org.gallelab.oculi.ui.components.BottomSheetDragHandle
import org.gallelab.oculi.ui.components.CircularIconButton
import org.gallelab.oculi.ui.components.ConfidenceDotsIndicator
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
 * Photo ID experience styled after Stitch screens:
 * - 2. Cámara con guía de órganos
 * - 3A. Identificado
 * - 3B. No estoy seguro
 */
@Composable
fun PhotoIdScreen(
    app: OculiApp,
    settings: UserSettings,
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

    fun runInference() {
        val backbone = artifacts.backbonePath ?: return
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
                            ),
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
    }

    // Route to Stitch 3A (Identificado) or 3B (No estoy seguro) when we have a result
    val currentResult = classification
    if (currentResult != null) {
        if (currentResult.status == PredictionStatus.CONFIDENT) {
            IdentifiedResultView(
                result = currentResult,
                usedOrgans = selectedPhotos.map { it.organ }.distinct(),
                inferenceMs = lastInferenceMs,
                onBackToCamera = { classification = null },
                onOpenFicha = onOpenFicha,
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

    // Stitch 2: Cámara con guía de órganos
    val soundHint = stringResource(R.string.photo_sound_future_hint)
    val isNight = OculiTheme.colors.isNightMode
    val overlayScrim = if (isNight) Color(0xCC080100) else Color(0x8C000000)
    val viewfinderBg = if (isNight) OculiTheme.colors.nightBg else Color(0xFF102416)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(viewfinderBg),
    ) {
        // Local subtle botanical gradient viewfinder background (zero remote images)
        SpeciesArtworkPlaceholder(
            group = null,
            showIcon = false,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Black.copy(alpha = 0.70f),
                            Color.Black.copy(alpha = 0.25f),
                            Color.Black.copy(alpha = 0.85f),
                        ),
                    ),
                ),
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = OculiSpacing.GutterMd, vertical = OculiSpacing.GutterMd),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // Top bar + Organ Chips + Hint
            Column(verticalArrangement = Arrangement.spacedBy(OculiSpacing.GutterMd)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (selectedPhotos.isNotEmpty()) {
                        CircularIconButton(
                            icon = Icons.Filled.Close,
                            contentDescription = stringResource(R.string.photo_clear),
                            onClick = {
                                selectedPhotos = emptyList()
                                errorMessage = null
                            },
                            containerColor = overlayScrim,
                            contentColor = Color.White,
                        )
                    } else {
                        // Mode toggle chip (Multi-organ vs Single)
                        Surface(
                            onClick = {
                                multiOrganMode = !multiOrganMode
                                if (!multiOrganMode) selectedPhotos = selectedPhotos.take(1)
                            },
                            shape = OculiRadii.Pill,
                            color = overlayScrim,
                            contentColor = Color.White,
                            modifier = Modifier.heightIn(min = OculiSpacing.MinTouchTarget),
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 14.dp),
                            ) {
                                Text(
                                    text = stringResource(
                                        if (multiOrganMode) R.string.photo_mode_multiorgan else R.string.photo_mode_single,
                                    ),
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            }
                        }
                    }

                    OfflinePill()

                    CircularIconButton(
                        icon = Icons.Filled.DarkMode,
                        contentDescription = stringResource(R.string.photo_night_mode_a11y),
                        onClick = onToggleNightMode,
                        containerColor = if (isNight) OculiTheme.colors.nightSurfaceHigh else overlayScrim,
                        contentColor = if (isNight) OculiTheme.colors.nightRedBright else Color.White,
                        border = if (isNight) BorderStroke(1.dp, OculiTheme.colors.nightRed) else null,
                    )
                }

                // Organ Chips (Stitch 2: Guayacán yellow selected, dark translucent unselected)
                if (multiOrganMode) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(OculiSpacing.GutterSm),
                    ) {
                        for (organ in PlantOrgan.entries) {
                            val selected = activeOrgan == organ
                            Surface(
                                onClick = { activeOrgan = organ },
                                shape = OculiRadii.Pill,
                                color = if (selected) OculiTheme.colors.guayacan else overlayScrim,
                                contentColor = if (selected) OculiTheme.colors.onGuayacan else Color.White,
                                modifier = Modifier.heightIn(min = 40.dp),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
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

                    // Small Hint Banner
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
                }

                if (!artifacts.isReady) {
                    Surface(
                        shape = OculiRadii.Md,
                        color = OculiTheme.colors.warningContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = stringResource(R.string.photo_models_missing, settings.selectedTier.displayName),
                            style = MaterialTheme.typography.bodySmall,
                            color = OculiTheme.colors.onWarningContainer,
                            modifier = Modifier.padding(OculiSpacing.GutterMd),
                        )
                    }
                }
            }

            // Center Soft Frame Guide (4 Guayacán corner brackets)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = OculiSpacing.GutterLg, vertical = OculiSpacing.GutterMd),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.82f)
                        .aspectRatio(3f / 4f)
                        .heightIn(max = 260.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    val bracketColor = OculiTheme.colors.guayacan
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val stroke = 3.dp.toPx()
                        val arm = 28.dp.toPx()
                        val w = size.width
                        val h = size.height
                        // Top-left
                        drawLine(bracketColor, Offset(0f, 0f), Offset(arm, 0f), stroke, StrokeCap.Round)
                        drawLine(bracketColor, Offset(0f, 0f), Offset(0f, arm), stroke, StrokeCap.Round)
                        // Top-right
                        drawLine(bracketColor, Offset(w, 0f), Offset(w - arm, 0f), stroke, StrokeCap.Round)
                        drawLine(bracketColor, Offset(w, 0f), Offset(w, arm), stroke, StrokeCap.Round)
                        // Bottom-left
                        drawLine(bracketColor, Offset(0f, h), Offset(arm, h), stroke, StrokeCap.Round)
                        drawLine(bracketColor, Offset(0f, h), Offset(0f, h - arm), stroke, StrokeCap.Round)
                        // Bottom-right
                        drawLine(bracketColor, Offset(w, h), Offset(w - arm, h), stroke, StrokeCap.Round)
                        drawLine(bracketColor, Offset(w, h), Offset(w, h - arm), stroke, StrokeCap.Round)
                    }

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(OculiSpacing.GutterSm),
                        modifier = Modifier.padding(OculiSpacing.GutterMd),
                    ) {
                        if (isRunning) {
                            CircularProgressIndicator(
                                color = OculiTheme.colors.guayacan,
                                modifier = Modifier.size(36.dp),
                            )
                            Text(
                                text = "ONNX (${settings.selectedTier.displayName} / ${settings.preferredEp})…",
                                style = OculiMonoStyle,
                                color = Color.White,
                            )
                        } else {
                            Surface(
                                shape = OculiRadii.Pill,
                                color = overlayScrim,
                            ) {
                                Text(
                                    text = stringResource(R.string.photo_viewfinder_ready, organLabel(activeOrgan)),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                )
                            }
                            if (selectedPhotos.isNotEmpty()) {
                                Surface(
                                    shape = OculiRadii.Pill,
                                    color = OculiTheme.colors.guayacan,
                                ) {
                                    Text(
                                        text = "${selectedPhotos.size} / ${if (multiOrganMode) VisionClassifier.MAX_MULTI_ORGAN_PHOTOS else 1}",
                                        style = OculiMonoStyle,
                                        color = OculiTheme.colors.onGuayacan,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Bottom controls: queued photos + Identify CTA + Camera shutter bar
            Column(verticalArrangement = Arrangement.spacedBy(OculiSpacing.GutterMd)) {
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

                if (selectedPhotos.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(OculiSpacing.GutterXs),
                    ) {
                        selectedPhotos.forEachIndexed { idx, item ->
                            Surface(
                                shape = OculiRadii.Pill,
                                color = OculiTheme.colors.guayacanContainer,
                            ) {
                                Text(
                                    text = "${idx + 1}. ${organLabel(item.organ)}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = OculiTheme.colors.onGuayacanContainer,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                )
                            }
                        }
                    }

                    Button(
                        onClick = { runInference() },
                        enabled = !isRunning && artifacts.isReady,
                        shape = OculiRadii.Pill,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = OculiTheme.colors.guayacan,
                            contentColor = OculiTheme.colors.onGuayacan,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.photo_identify),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }

                // Bottom Camera Control Bar (Gallery · Shutter · Sonido)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = OculiSpacing.GutterSm, vertical = OculiSpacing.GutterSm),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // Gallery button (56dp)
                    Surface(
                        onClick = {
                            val req = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            if (multiOrganMode) multiPicker.launch(req) else singlePicker.launch(req)
                        },
                        enabled = !isRunning && selectedPhotos.size < VisionClassifier.MAX_MULTI_ORGAN_PHOTOS,
                        shape = OculiRadii.Md,
                        color = overlayScrim,
                        contentColor = Color.White,
                        modifier = Modifier.size(56.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.PhotoLibrary,
                                contentDescription = stringResource(R.string.photo_pick_gallery),
                                modifier = Modifier.size(26.dp),
                            )
                        }
                    }

                    // Primary Shutter Button (78dp outer ring + 56dp inner circle)
                    val shutterEnabled = !isRunning && selectedPhotos.size < VisionClassifier.MAX_MULTI_ORGAN_PHOTOS
                    Box(
                        modifier = Modifier
                            .size(78.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.85f))
                            .border(4.dp, Color.White, CircleShape)
                            .clickable(
                                enabled = shutterEnabled,
                                onClickLabel = stringResource(R.string.photo_take_camera),
                            ) {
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
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(54.dp)
                                .clip(CircleShape)
                                .background(if (shutterEnabled) Color.White else Color.White.copy(alpha = 0.4f)),
                        )
                    }

                    // Sound shortcut button (56dp) -> Listening preview when flag enabled
                    Surface(
                        onClick = {
                            if (settings.enableFutureSlicePreviews) {
                                onOpenListeningPreview()
                            } else {
                                Toast.makeText(context, soundHint, Toast.LENGTH_SHORT).show()
                            }
                        },
                        shape = OculiRadii.Md,
                        color = overlayScrim,
                        contentColor = Color.White,
                        modifier = Modifier.sizeIn(minWidth = 56.dp, minHeight = 56.dp),
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Mic,
                                contentDescription = null,
                                tint = OculiTheme.colors.guayacan,
                                modifier = Modifier.size(22.dp),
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
private fun IdentifiedResultView(
    result: ClassificationResult,
    usedOrgans: List<PlantOrgan>,
    inferenceMs: Long?,
    onBackToCamera: () -> Unit,
    onOpenFicha: (String) -> Unit,
) {
    val context = LocalContext.current
    val top = result.top1 ?: return
    val saveHint = stringResource(R.string.photo_save_sighting_future)
    val isNight = OculiTheme.colors.isNightMode

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState()),
    ) {
        // Photo/Placeholder Full-Bleed Top Half
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(280.dp),
        ) {
            SpeciesArtworkPlaceholder(
                group = top.entry?.taxonGroup,
                iconSize = 68.dp,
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

        // Rounded Bottom Sheet overlapping top artwork
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .offset(y = (-24).dp),
            shape = OculiRadii.SheetTop,
            color = MaterialTheme.colorScheme.surface,
            shadowElevation = if (isNight) 0.dp else 8.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = OculiSpacing.GutterLg, vertical = OculiSpacing.GutterMd),
                verticalArrangement = Arrangement.spacedBy(OculiSpacing.GutterMd),
            ) {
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
                        shadowElevation = if (isNight) 0.dp else 1.dp,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(OculiSpacing.GutterXs),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Verified,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = stringResource(R.string.photo_result_confident),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }

                    ConfidenceDotsIndicator(score = top.score)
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
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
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

                // Subtle technical footer
                inferenceMs?.let { ms ->
                    Text(
                        text = "${result.photoCount} foto(s) · $ms ms",
                        style = OculiMonoStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Spacer(modifier = Modifier.height(OculiSpacing.GutterSm))

                // Primary "Ver ficha" + Secondary Save Sighting icon button
                Row(
                    modifier = Modifier.fillMaxWidth(),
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
                        onClick = { Toast.makeText(context, saveHint, Toast.LENGTH_SHORT).show() },
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                        contentColor = MaterialTheme.colorScheme.primary,
                        size = 52.dp,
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
private fun UncertainResultView(
    result: ClassificationResult,
    missingOrgan: PlantOrgan,
    onBackToCamera: () -> Unit,
    onAddMissingOrganPhoto: (PlantOrgan) -> Unit,
    onOpenFicha: (String) -> Unit,
) {
    val isNight = OculiTheme.colors.isNightMode
    val cardBorder = if (isNight) BorderStroke(1.dp, OculiTheme.colors.nightBorder) else null

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(OculiSpacing.PageMargin),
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

        // Candidate cards with local thumbnails to tap & compare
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
                            iconSize = 32.dp,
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
                            ConfidenceDotsIndicator(score = cand.score)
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

        Spacer(modifier = Modifier.height(OculiSpacing.GutterSm))

        // Primary CTA with missing organ icon
        Button(
            onClick = { onAddMissingOrganPhoto(missingOrgan) },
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
                imageVector = Icons.Filled.Park,
                contentDescription = null,
                modifier = Modifier.size(22.dp),
            )
            Spacer(modifier = Modifier.width(OculiSpacing.GutterSm))
            Text(
                text = stringResource(R.string.photo_add_missing_organ, organLabel(missingOrgan).lowercase()),
                style = MaterialTheme.typography.labelLarge,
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
