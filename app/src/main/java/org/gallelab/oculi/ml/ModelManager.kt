package org.gallelab.oculi.ml

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.gallelab.oculi.download.ModelTier
import java.io.Closeable
import java.util.concurrent.Executors
import kotlin.system.measureTimeMillis

data class ModelManagerState(
    val activeModelId: String? = null,
    val activeTier: ModelTier? = null,
    val activeEpMode: ExecutionProviderMode? = null,
    val activeSessionsCount: Int = 0,
    val lastLoadTimeMs: Long = 0L,
    val lastLoadWasWarm: Boolean = false,
    val totalLoads: Int = 0,
    val totalUnloads: Int = 0,
)

/**
 * Strict single-session ONNX Runtime lifecycle manager:
 * - Single-thread coroutine dispatcher + [Mutex]
 * - At most ONE model session resident in RAM at any instant (`close()` before loading another)
 * - Always disables ORT CPU memory arena (`cpuMemArenaEnabled = false`)
 * - Cancellation-safe cleanup via `withContext(NonCancellable)`
 */
class ModelManager(
    private val sessionFactory: SessionFactory = AndroidOrtSessionFactory(),
    private val dispatcher: CoroutineDispatcher = newSingleThreadOrtDispatcher(),
    private val ownDispatcher: Boolean = false,
) : Closeable {

    private val mutex = Mutex()
    private var currentSession: OrtSessionHandle? = null
    private var auxSession: OrtSessionHandle? = null

    private val _state = MutableStateFlow(ModelManagerState())
    val state: StateFlow<ModelManagerState> = _state.asStateFlow()

    /** Preloads [modelId] into RAM in the background so subsequent inference skips cold-start. */
    suspend fun prewarm(
        modelId: String,
        tier: ModelTier,
        modelPath: String,
        epMode: ExecutionProviderMode = ExecutionProviderMode.XNNPACK,
        intraOpThreads: Int = Runtime.getRuntime().availableProcessors().coerceIn(2, 6),
    ) {
        withModel(
            modelId = modelId,
            tier = tier,
            modelPath = modelPath,
            epMode = epMode,
            intraOpThreads = intraOpThreads,
        ) { /* session now warm in RAM */ }
    }

    /** Preloads [modelId] and an optional companion [auxModelId] (e.g. audio ProtoPNet ONNX head). */
    suspend fun prewarmWithAux(
        modelId: String,
        tier: ModelTier,
        modelPath: String,
        auxModelId: String?,
        auxModelPath: String?,
        epMode: ExecutionProviderMode = ExecutionProviderMode.XNNPACK,
        intraOpThreads: Int = Runtime.getRuntime().availableProcessors().coerceIn(2, 6),
    ) {
        withModelAndAux(
            modelId = modelId,
            tier = tier,
            modelPath = modelPath,
            auxModelId = auxModelId,
            auxModelPath = auxModelPath,
            epMode = epMode,
            intraOpThreads = intraOpThreads,
        ) { _, _ -> /* both sessions now warm in RAM */ }
    }

    /**
     * Runs [block] exclusively with the requested model loaded.
     * If a different model/tier/EP is currently loaded, it is closed BEFORE the new one opens.
     */
    suspend fun <T> withModel(
        modelId: String,
        tier: ModelTier,
        modelPath: String,
        epMode: ExecutionProviderMode = ExecutionProviderMode.XNNPACK,
        intraOpThreads: Int = Runtime.getRuntime().availableProcessors().coerceIn(2, 6),
        block: (OrtSessionHandle) -> T,
    ): T = withModelAndAux(
        modelId = modelId,
        tier = tier,
        modelPath = modelPath,
        auxModelId = null,
        auxModelPath = null,
        epMode = epMode,
        intraOpThreads = intraOpThreads,
    ) { primary, _ -> block(primary) }

    /**
     * Runs [block] exclusively with [modelId] and an optional companion [auxModelId] loaded.
     * Both sessions are closed whenever switching to a different primary model/tier/EP.
     */
    suspend fun <T> withModelAndAux(
        modelId: String,
        tier: ModelTier,
        modelPath: String,
        auxModelId: String?,
        auxModelPath: String?,
        epMode: ExecutionProviderMode = ExecutionProviderMode.XNNPACK,
        intraOpThreads: Int = Runtime.getRuntime().availableProcessors().coerceIn(2, 6),
        block: (OrtSessionHandle, OrtSessionHandle?) -> T,
    ): T = mutex.withLock {
        withContext(dispatcher) {
            val targetConfig = SessionConfig(
                modelId = modelId,
                tier = tier,
                modelPath = modelPath,
                epMode = epMode,
                intraOpThreads = intraOpThreads,
                cpuMemArenaEnabled = false,
            )
            val existing = currentSession
            val needsReload = existing == null ||
                existing.isClosed ||
                existing.config.modelId != targetConfig.modelId ||
                existing.config.tier != targetConfig.tier ||
                existing.config.modelPath != targetConfig.modelPath ||
                existing.config.epMode != targetConfig.epMode

            var totalLoadMs = 0L
            var anyLoaded = false
            if (needsReload) {
                unloadLocked()
                var opened: OrtSessionHandle? = null
                try {
                    val loadMs = measureTimeMillis {
                        opened = sessionFactory.open(targetConfig)
                    }
                    totalLoadMs += loadMs
                    anyLoaded = true
                    currentSession = opened
                    _state.value = _state.value.copy(
                        activeModelId = targetConfig.modelId,
                        activeTier = targetConfig.tier,
                        activeEpMode = targetConfig.epMode,
                        activeSessionsCount = 1,
                        lastLoadTimeMs = loadMs,
                        lastLoadWasWarm = false,
                        totalLoads = _state.value.totalLoads + 1,
                    )
                } catch (t: Throwable) {
                    withContext(NonCancellable) {
                        runCatching { opened?.close() }
                        currentSession = null
                        _state.value = _state.value.copy(
                            activeModelId = null,
                            activeTier = null,
                            activeEpMode = null,
                            activeSessionsCount = 0,
                            lastLoadWasWarm = false,
                        )
                    }
                    throw t
                }
            }

            if (auxModelId != null && auxModelPath != null) {
                val auxConfig = SessionConfig(
                    modelId = auxModelId,
                    tier = tier,
                    modelPath = auxModelPath,
                    epMode = epMode,
                    intraOpThreads = intraOpThreads,
                    cpuMemArenaEnabled = false,
                )
                val existingAux = auxSession
                val needsAuxReload = existingAux == null ||
                    existingAux.isClosed ||
                    existingAux.config.modelId != auxConfig.modelId ||
                    existingAux.config.tier != auxConfig.tier ||
                    existingAux.config.modelPath != auxConfig.modelPath ||
                    existingAux.config.epMode != auxConfig.epMode
                if (needsAuxReload) {
                    runCatching { existingAux?.close() }
                    auxSession = null
                    val auxMs = measureTimeMillis {
                        auxSession = sessionFactory.open(auxConfig)
                    }
                    totalLoadMs += auxMs
                    anyLoaded = true
                }
            } else if (auxSession != null) {
                runCatching { auxSession?.close() }
                auxSession = null
            }

            if (anyLoaded) {
                _state.value = _state.value.copy(
                    lastLoadTimeMs = totalLoadMs,
                    lastLoadWasWarm = false,
                )
            } else {
                _state.value = _state.value.copy(
                    lastLoadTimeMs = 0L,
                    lastLoadWasWarm = true,
                )
            }

            val active = requireNotNull(currentSession) { "Expected active session for $modelId" }
            block(active, auxSession)
        }
    }

    /** Explicitly unloads the active session (if any) in a cancellation-safe manner. */
    suspend fun unloadCurrent() {
        withContext(NonCancellable) {
            mutex.withLock {
                withContext(dispatcher) {
                    unloadLocked()
                }
            }
        }
    }

    private fun unloadLocked() {
        val existingAux = auxSession
        if (existingAux != null) {
            runCatching { existingAux.close() }
            auxSession = null
        }
        val existing = currentSession
        if (existing != null) {
            runCatching { existing.close() }
            currentSession = null
            _state.value = _state.value.copy(
                activeModelId = null,
                activeTier = null,
                activeEpMode = null,
                activeSessionsCount = 0,
                totalUnloads = _state.value.totalUnloads + 1,
            )
        }
    }

    override fun close() {
        runCatching { auxSession?.close() }
        auxSession = null
        runCatching { currentSession?.close() }
        currentSession = null
        _state.value = _state.value.copy(
            activeModelId = null,
            activeTier = null,
            activeEpMode = null,
            activeSessionsCount = 0,
        )
        if (ownDispatcher) {
            val closeable = dispatcher as? Closeable
            closeable?.let { runCatching { it.close() } }
        }
    }

    companion object {
        fun newSingleThreadOrtDispatcher(): CoroutineDispatcher =
            Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, "oculi-ort-single").apply { isDaemon = true }
            }.asCoroutineDispatcher()
    }
}
