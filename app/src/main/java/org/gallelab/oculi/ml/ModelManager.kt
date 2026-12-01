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

    private val _state = MutableStateFlow(ModelManagerState())
    val state: StateFlow<ModelManagerState> = _state.asStateFlow()

    /**
     * Runs [block] exclusively with the requested model loaded.
     * If a different model/tier/EP is currently loaded, it is closed BEFORE the new one opens.
     */
    suspend fun <T> withModel(
        modelId: String,
        tier: ModelTier,
        modelPath: String,
        epMode: ExecutionProviderMode = ExecutionProviderMode.CPU,
        intraOpThreads: Int = 4,
        block: (OrtSessionHandle) -> T,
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

            if (needsReload) {
                unloadLocked()
                var opened: OrtSessionHandle? = null
                try {
                    val loadMs = measureTimeMillis {
                        opened = sessionFactory.open(targetConfig)
                    }
                    currentSession = opened
                    _state.value = _state.value.copy(
                        activeModelId = targetConfig.modelId,
                        activeTier = targetConfig.tier,
                        activeEpMode = targetConfig.epMode,
                        activeSessionsCount = 1,
                        lastLoadTimeMs = loadMs,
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
                        )
                    }
                    throw t
                }
            }

            val active = requireNotNull(currentSession) { "Expected active session for $modelId" }
            block(active)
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
