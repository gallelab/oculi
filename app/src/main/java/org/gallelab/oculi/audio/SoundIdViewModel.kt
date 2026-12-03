package org.gallelab.oculi.audio

import android.content.ContentResolver
import android.net.Uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.gallelab.oculi.OculiApp
import org.gallelab.oculi.collection.CollectionViewModel
import org.gallelab.oculi.data.TaxonGroup
import org.gallelab.oculi.data.UserSettings
import org.gallelab.oculi.data.collection.SightingEntity

data class LiveAudioDetection(
    val slug: String,
    val commonNameEs: String,
    val scientificName: String,
    val taxonGroup: TaxonGroup,
    val score: Float,
    val lastSeenAtEpochMs: Long,
    val soundSupported: Boolean,
)

data class SoundIdUiState(
    val isListening: Boolean = false,
    val isAnalyzingFile: Boolean = false,
    val elapsedSeconds: Int = 0,
    val peakFreqKhz: Float = 0f,
    val spectrogramColumns: List<FloatArray> = List(28) { FloatArray(20) { 0.05f } },
    val detections: List<LiveAudioDetection> = emptyList(),
    val lastStatusMessage: String? = null,
    val lastInferenceMs: Long? = null,
    val modelsReady: Boolean = false,
)

/**
 * Coordinates live [AudioRecorderEngine], imported audio decoding, and background
 * [PerchAudioClassifier] inference without blocking the UI thread.
 */
class SoundIdViewModel(
    private val app: OculiApp,
    private val collectionViewModel: CollectionViewModel?,
) {
    private val recorder = AudioRecorderEngine()
    private var inferJob: Job? = null
    private var lastInferredSec = -1

    private val _uiState = MutableStateFlow(SoundIdUiState())
    val uiState: StateFlow<SoundIdUiState> = _uiState.asStateFlow()

    fun refreshAvailability(settings: UserSettings) {
        val resolved = app.resolveAudioArtifacts(settings.selectedTier)
        _uiState.value = _uiState.value.copy(modelsReady = resolved.isReady)
        if (resolved.isReady) {
            CoroutineScope(Dispatchers.IO).launch {
                app.prewarmAudio(settings.selectedTier, settings.preferredEp)
            }
        }
    }

    fun startListening(scope: CoroutineScope, settings: UserSettings) {
        val resolved = app.resolveAudioArtifacts(settings.selectedTier)
        if (!resolved.isReady) {
            _uiState.value = _uiState.value.copy(
                modelsReady = false,
                lastStatusMessage = "Descarga el Core Pack para usar Sound ID offline.",
            )
            return
        }
        lastInferredSec = -1
        _uiState.value = _uiState.value.copy(
            isListening = true,
            elapsedSeconds = 0,
            lastStatusMessage = null,
            modelsReady = true,
        )

        recorder.start(
            scope = scope,
            onChunk = { latest, sr, elapsedSec ->
                val (bands, peakKhz) = PerchAudioPreprocessor.computeSpectrumBands(latest, sr)
                val updatedSpec = (_uiState.value.spectrogramColumns.drop(1) + bands)
                _uiState.value = _uiState.value.copy(
                    elapsedSeconds = elapsedSec,
                    peakFreqKhz = peakKhz,
                    spectrogramColumns = updatedSpec,
                )

                // Run Perch window inference every ~3 seconds in background
                if (elapsedSec >= 2 && elapsedSec - lastInferredSec >= 3 && inferJob?.isActive != true) {
                    lastInferredSec = elapsedSec
                    val snapshot = recorder.snapshotLatestSeconds(5)
                    inferJob = scope.launch(Dispatchers.Default) {
                        runWindowInference(snapshot, sr, settings)
                    }
                }
            },
            onError = { err ->
                _uiState.value = _uiState.value.copy(
                    isListening = false,
                    lastStatusMessage = err,
                )
            },
        )
    }

    fun stopListening() {
        recorder.stop()
        inferJob?.cancel()
        inferJob = null
        _uiState.value = _uiState.value.copy(isListening = false)
    }

    fun analyzeImportedFile(
        scope: CoroutineScope,
        resolver: ContentResolver,
        uri: Uri,
        settings: UserSettings,
    ) {
        val resolved = app.resolveAudioArtifacts(settings.selectedTier)
        if (!resolved.isReady) {
            _uiState.value = _uiState.value.copy(
                lastStatusMessage = "Descarga el Core Pack para analizar audios offline.",
            )
            return
        }
        stopListening()
        _uiState.value = _uiState.value.copy(isAnalyzingFile = true, lastStatusMessage = null)
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val tDec0 = android.os.SystemClock.elapsedRealtime()
                    val decoded = AudioFileDecoder.decodeFromUri(resolver, uri, uri.toString())
                    val (bands, peakKhz) = PerchAudioPreprocessor.computeSpectrumBands(
                        decoded.samples,
                        decoded.sampleRateHz,
                    )
                    _uiState.value = _uiState.value.copy(
                        peakFreqKhz = peakKhz,
                        spectrogramColumns = (_uiState.value.spectrogramColumns.drop(1) + bands),
                    )
                    val windows = PerchAudioPreprocessor.preprocess(decoded.samples, decoded.sampleRateHz)
                    val decodeMs = android.os.SystemClock.elapsedRealtime() - tDec0
                    val classified = classifyWindowsInternal(windows, settings)
                    val endToEndMs = decodeMs + classified.inferenceTimeMs + classified.headTimeMs
                    android.util.Log.i(
                        "OculiPerf",
                        "audio_file|decode_ms=$decodeMs|ort_ms=${classified.inferenceTimeMs}|head_ms=${classified.headTimeMs}|windows=${classified.windowCount}|total_ms=$endToEndMs|ep=${settings.preferredEp.name}",
                    )
                    classified
                }
            }
            result.onSuccess { res ->
                mergeDetections(res)
                _uiState.value = _uiState.value.copy(
                    isAnalyzingFile = false,
                    lastInferenceMs = res.inferenceTimeMs + res.headTimeMs,
                    lastStatusMessage = res.message,
                )
            }.onFailure { ex ->
                _uiState.value = _uiState.value.copy(
                    isAnalyzingFile = false,
                    lastStatusMessage = ex.message ?: "Error al decodificar audio",
                )
            }
        }
    }

    private suspend fun runWindowInference(
        samples: FloatArray,
        sampleRate: Int,
        settings: UserSettings,
    ) {
        if (samples.isEmpty()) return
        val tPre0 = android.os.SystemClock.elapsedRealtime()
        val windows = PerchAudioPreprocessor.preprocess(samples, sampleRate)
        val preMs = android.os.SystemClock.elapsedRealtime() - tPre0
        val res = runCatching { classifyWindowsInternal(windows, settings) }.getOrNull() ?: return
        val endToEndMs = preMs + res.inferenceTimeMs + res.headTimeMs
        android.util.Log.i(
            "OculiPerf",
            "audio_live|preprocess_ms=$preMs|ort_ms=${res.inferenceTimeMs}|head_ms=${res.headTimeMs}|windows=${res.windowCount}|total_ms=$endToEndMs|ep=${settings.preferredEp.name}",
        )
        mergeDetections(res)
        _uiState.value = _uiState.value.copy(
            lastInferenceMs = res.inferenceTimeMs + res.headTimeMs,
            lastStatusMessage = res.message,
        )
    }

    private suspend fun classifyWindowsInternal(
        windows: List<FloatArray>,
        settings: UserSettings,
    ): AudioClassificationResult {
        val resolved = app.resolveAudioArtifacts(settings.selectedTier)
        val modelPath = resolved.backbonePath ?: error("Modelo de audio no descargado")
        val classifier = PerchAudioClassifier(
            tier = settings.selectedTier,
            modelManager = app.modelManager,
            modelPath = modelPath,
            epMode = settings.preferredEp,
            checklist = app.checklistRepository.getAll(),
            perchMapMeta = resolved.perchMapMeta ?: error("Falta perch_map_meta.json"),
            protopnetHead = resolved.protopnetHead,
            audioProbes = resolved.audioProbes,
            audioProbesNc = resolved.audioProbesNc,
            thresholds = app.manifestRepository.loadThresholds(),
            protopnetOnnxPath = resolved.protopnetOnnxPath,
        )
        val tCls0 = android.os.SystemClock.elapsedRealtime()
        val res = classifier.classifyWindows(windows)
        val mmState = app.modelManager.state.value
        val clsTotal = android.os.SystemClock.elapsedRealtime() - tCls0
        android.util.Log.i(
            "OculiPerf",
            "audio_classify|warm=${mmState.lastLoadWasWarm}|load_ms=${if (mmState.lastLoadWasWarm) 0L else mmState.lastLoadTimeMs}|ort_ms=${res.inferenceTimeMs}|head_ms=${res.headTimeMs}|total_ms=$clsTotal|windows=${res.windowCount}|ep=${settings.preferredEp.name}",
        )
        return res
    }

    private fun mergeDetections(res: AudioClassificationResult) {
        val now = System.currentTimeMillis()
        val currentMap = _uiState.value.detections.associateBy { it.slug }.toMutableMap()
        for (cand in res.topCandidates) {
            if (cand.score < 0.15f) continue
            val entry = cand.entry
            val item = LiveAudioDetection(
                slug = cand.slug,
                commonNameEs = entry?.commonNameEs?.ifBlank { cand.slug } ?: cand.slug,
                scientificName = entry?.scientificName ?: cand.slug,
                taxonGroup = entry?.taxonGroup ?: TaxonGroup.BIRDS,
                score = cand.score,
                lastSeenAtEpochMs = now,
                soundSupported = cand.soundSupported,
            )
            val prev = currentMap[cand.slug]
            if (prev == null || item.score >= prev.score * 0.85f) {
                currentMap[cand.slug] = item
            }
        }
        _uiState.value = _uiState.value.copy(
            detections = currentMap.values.sortedByDescending { it.lastSeenAtEpochMs }.take(8),
        )
    }

    fun saveAudioSighting(detection: LiveAudioDetection, settings: UserSettings) {
        collectionViewModel?.addSighting(
            SightingEntity(
                slug = detection.slug,
                scientificName = detection.scientificName,
                commonNameEs = detection.commonNameEs,
                commonNameEn = detection.commonNameEs,
                taxonGroup = detection.taxonGroup.key,
                locationName = "Valle del Cauca",
                observedAtEpochMs = System.currentTimeMillis(),
                modality = "audio",
                confidence = detection.score,
                tierUsed = settings.selectedTier.id,
            ),
        )
    }
}
