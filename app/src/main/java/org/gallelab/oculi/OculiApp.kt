package org.gallelab.oculi

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.gallelab.oculi.data.AppPreferences
import org.gallelab.oculi.data.ChecklistRepository
import org.gallelab.oculi.data.FichaRepository
import org.gallelab.oculi.data.ManifestLoadResult
import org.gallelab.oculi.data.ManifestRepository
import org.gallelab.oculi.data.ModelsManifest
import org.gallelab.oculi.data.collection.OculiDatabase
import org.gallelab.oculi.data.collection.RoomSightingRepository
import org.gallelab.oculi.data.collection.SightingRepository
import org.gallelab.oculi.download.CorePackManager
import org.gallelab.oculi.download.ModelTier
import org.gallelab.oculi.export.DarwinCoreCsvExporter
import org.gallelab.oculi.export.EBirdCsvExporter
import org.gallelab.oculi.ml.AudioProbesData
import org.gallelab.oculi.ml.BinaryModelLoaders
import org.gallelab.oculi.ml.DiagnosticsRunner
import org.gallelab.oculi.ml.ExecutionProviderMode
import org.gallelab.oculi.ml.GoldenSelfTestRunner
import org.gallelab.oculi.ml.ModelManager
import org.gallelab.oculi.ml.OrtVisionEncoder
import org.gallelab.oculi.ml.PerchMapMeta
import org.gallelab.oculi.ml.PersonalPrototypeStore
import org.gallelab.oculi.ml.ProtopnetHeadData
import org.gallelab.oculi.ml.ProtopnetOnnxBuilder
import org.gallelab.oculi.ml.TextEmbeddingsData
import org.gallelab.oculi.ml.VisionHeadData
import org.gallelab.oculi.qa.IntentRouter
import java.util.concurrent.ConcurrentHashMap

data class ResolvedVisionArtifacts(
    val backbonePath: String?,
    val head: VisionHeadData?,
    val textEmbeddings: TextEmbeddingsData?,
) {
    val isReady: Boolean
        get() = backbonePath != null && (head != null || textEmbeddings != null)
}

data class ResolvedAudioArtifacts(
    val tier: ModelTier,
    val backbonePath: String?,
    val protopnetHead: ProtopnetHeadData?,
    val protopnetOnnxPath: String? = null,
    val audioProbes: AudioProbesData?,
    val audioProbesNc: AudioProbesData? = null,
    val perchMapMeta: PerchMapMeta?,
) {
    val isReady: Boolean
        get() = backbonePath != null && perchMapMeta != null && when (tier) {
            ModelTier.BASIC -> protopnetHead != null
            ModelTier.PRO -> true
        }
}

class OculiApp : Application() {
    val appCreatedElapsedMs: Long = android.os.SystemClock.elapsedRealtime()
    lateinit var preferences: AppPreferences
        private set
    lateinit var checklistRepository: ChecklistRepository
        private set
    lateinit var fichaRepository: FichaRepository
        private set
    lateinit var manifestRepository: ManifestRepository
        private set
    lateinit var corePackManager: CorePackManager
        private set
    lateinit var modelManager: ModelManager
        private set
    lateinit var visionEncoder: OrtVisionEncoder
        private set
    lateinit var goldenSelfTestRunner: GoldenSelfTestRunner
        private set
    lateinit var diagnosticsRunner: DiagnosticsRunner
        private set
    lateinit var database: OculiDatabase
        private set
    lateinit var sightingRepository: SightingRepository
        private set
    lateinit var eBirdExporter: EBirdCsvExporter
        private set
    lateinit var darwinCoreExporter: DarwinCoreCsvExporter
        private set
    lateinit var intentRouter: IntentRouter
        private set
    lateinit var personalPrototypeStore: PersonalPrototypeStore
        private set

    override fun onCreate() {
        super.onCreate()
        preferences = AppPreferences(this)
        checklistRepository = ChecklistRepository(assets)
        fichaRepository = FichaRepository(assets)
        manifestRepository = ManifestRepository(assets)
        corePackManager = CorePackManager(this)
        modelManager = ModelManager(ownDispatcher = true)
        visionEncoder = OrtVisionEncoder(modelManager)
        goldenSelfTestRunner = GoldenSelfTestRunner(assets, visionEncoder, modelManager)
        diagnosticsRunner = DiagnosticsRunner(this, modelManager, goldenSelfTestRunner)
        database = OculiDatabase.getInstance(this)
        sightingRepository = RoomSightingRepository(database.sightingDao())
        eBirdExporter = EBirdCsvExporter(assets)
        darwinCoreExporter = DarwinCoreCsvExporter()
        intentRouter = IntentRouter(
            checklist = checklistRepository.getAll(),
            fichaLoader = { slug -> fichaRepository.loadFicha(slug) },
        )
        personalPrototypeStore = PersonalPrototypeStore(
            java.io.File(noBackupFilesDir, "personal_prototypes"),
        )
        appScope.launch(Dispatchers.IO) {
            runCatching {
                val settings = preferences.settingsFlow.first()
                prewarmVision(settings.selectedTier, settings.preferredEp)
            }
        }
    }

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val visionCache = ConcurrentHashMap<ModelTier, ResolvedVisionArtifacts>()
    private val audioCache = ConcurrentHashMap<ModelTier, ResolvedAudioArtifacts>()

    fun invalidateArtifactCaches() {
        visionCache.clear()
        audioCache.clear()
    }

    suspend fun prewarmVision(tier: ModelTier, epMode: ExecutionProviderMode) {
        val resolved = resolveVisionArtifacts(tier)
        val path = resolved.backbonePath ?: return
        runCatching {
            modelManager.prewarm(
                modelId = "vision_${tier.id}",
                tier = tier,
                modelPath = path,
                epMode = epMode,
            )
        }
    }

    suspend fun prewarmAudio(tier: ModelTier, epMode: ExecutionProviderMode) {
        val resolved = resolveAudioArtifacts(tier)
        val path = resolved.backbonePath ?: return
        runCatching {
            modelManager.prewarmWithAux(
                modelId = "perch_audio_${tier.id}",
                tier = tier,
                modelPath = path,
                auxModelId = if (tier == ModelTier.BASIC) "protopnet_head_basic" else null,
                auxModelPath = if (tier == ModelTier.BASIC) resolved.protopnetOnnxPath else null,
                epMode = epMode,
            )
        }
    }

    fun currentManifest(): ModelsManifest? =
        (manifestRepository.loadManifest() as? ManifestLoadResult.Loaded)?.manifest

    /**
     * Resolves vision model + head + text embeddings strictly for [tier], never mixing across tiers.
     */
    fun resolveVisionArtifacts(tier: ModelTier): ResolvedVisionArtifacts {
        visionCache[tier]?.takeIf { it.isReady }?.let { return it }
        val manifest = currentManifest() ?: return ResolvedVisionArtifacts(null, null, null)
        val suffix = tier.id // "basic" or "pro"

        val backboneFile = corePackManager.resolveById(manifest, "vision_backbone_$suffix")
        val headBin = corePackManager.resolveById(manifest, "vision_head_$suffix")
        val headMeta = corePackManager.resolveById(manifest, "vision_head_meta_$suffix")
        val textBin = corePackManager.resolveById(manifest, "vision_text_embeddings_$suffix")
        val textMeta = corePackManager.resolveById(manifest, "vision_text_labels_$suffix")

        val head = if (headBin != null && headMeta != null) {
            runCatching { BinaryModelLoaders.loadVisionHead(headBin, headMeta) }.getOrNull()
        } else {
            null
        }
        val text = if (textBin != null && textMeta != null) {
            runCatching { BinaryModelLoaders.loadTextEmbeddings(textBin, textMeta) }.getOrNull()
        } else {
            null
        }
        val resolved = ResolvedVisionArtifacts(
            backbonePath = backboneFile?.absolutePath,
            head = head,
            textEmbeddings = text,
        )
        if (resolved.isReady) {
            visionCache[tier] = resolved
        }
        return resolved
    }

    /**
     * Resolves Perch audio backbone, Colombia ProtoPNet head (BASIC + ONNX graph), local probes, and Perch map metadata.
     */
    fun resolveAudioArtifacts(tier: ModelTier): ResolvedAudioArtifacts {
        audioCache[tier]?.takeIf { it.isReady }?.let { return it }
        val manifest = currentManifest()
        val suffix = tier.id // "basic" or "pro"
        val backboneFile = manifest?.let { corePackManager.resolveById(it, "audio_backbone_$suffix") }
        val headBin = manifest?.let { corePackManager.resolveById(it, "audio_colombia_head_basic") }
        val probesBin = manifest?.let { corePackManager.resolveById(it, "audio_local_probes") }
        val probesMeta = manifest?.let { corePackManager.resolveById(it, "audio_local_probes_meta") }
        val probesNcBin = manifest?.let { corePackManager.resolveById(it, "audio_local_probes_nc") }
        val probesNcMeta = manifest?.let { corePackManager.resolveById(it, "audio_local_probes_nc_meta") }

        var protopnetHead = headBin?.let { file ->
            runCatching { BinaryModelLoaders.loadProtopnetHead(file) }.getOrNull()
        }
        var protopnetOnnxPath: String? = null
        if (tier == ModelTier.BASIC && protopnetHead != null && headBin != null) {
            val onnxFile = java.io.File(
                noBackupFilesDir,
                "onnx_cache/protopnet_head_v3_${headBin.length()}_${protopnetHead.numClasses}x${protopnetHead.numPrototypes}.onnx",
            )
            val built = runCatching {
                if (!onnxFile.exists() || onnxFile.length() == 0L) {
                    ProtopnetOnnxBuilder.buildFromOcpFile(headBin, onnxFile)
                }
                onnxFile.absolutePath
            }.getOrNull()
            if (built != null) {
                protopnetOnnxPath = built
                // Free ~58 MB prototypes array from Java heap now that ORT owns the graph weights.
                protopnetHead = protopnetHead.copy(prototypes = FloatArray(0))
            }
        }
        val audioProbes = if (probesBin != null && probesMeta != null) {
            runCatching { BinaryModelLoaders.loadAudioProbes(probesBin, probesMeta) }.getOrNull()
        } else {
            null
        }
        val audioProbesNc = if (probesNcBin != null && probesNcMeta != null) {
            runCatching { BinaryModelLoaders.loadAudioProbes(probesNcBin, probesNcMeta) }.getOrNull()
        } else {
            null
        }
        val perchMapMeta = runCatching {
            assets.open("perch_map_meta.json").bufferedReader().use {
                BinaryModelLoaders.parsePerchMapMeta(it.readText())
            }
        }.getOrNull()

        val resolved = ResolvedAudioArtifacts(
            tier = tier,
            backbonePath = backboneFile?.absolutePath,
            protopnetHead = protopnetHead,
            protopnetOnnxPath = protopnetOnnxPath,
            audioProbes = audioProbes,
            audioProbesNc = audioProbesNc,
            perchMapMeta = perchMapMeta,
        )
        if (resolved.isReady) {
            audioCache[tier] = resolved
        }
        return resolved
    }

    override fun onTerminate() {
        super.onTerminate()
        modelManager.close()
    }
}
