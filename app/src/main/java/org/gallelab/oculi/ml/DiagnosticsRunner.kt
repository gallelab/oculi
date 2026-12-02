package org.gallelab.oculi.ml

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.Debug
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.gallelab.oculi.download.ModelTier
import kotlin.system.measureTimeMillis

@Serializable
data class MemoryPssSnapshot(
    val totalPssKb: Int,
    val graphicsPssKb: Int,
    val nativeHeapPssKb: Int,
) {
    val totalPssMb: Double get() = totalPssKb / 1024.0
    val graphicsPssMb: Double get() = graphicsPssKb / 1024.0
    val nativeHeapPssMb: Double get() = nativeHeapPssKb / 1024.0
}

@Serializable
data class EpBenchmarkEntry(
    val epMode: String,
    val available: Boolean,
    val loadTimeMs: Long = 0L,
    val meanInferenceMs: Double = 0.0,
    val pssAfterLoad: MemoryPssSnapshot? = null,
    val error: String? = null,
)

@Serializable
data class StressCycleEntry(
    val cycle: Int,
    val loadTimeMs: Long,
    val inferenceTimeMs: Long,
    val pssAfterUnloadKb: Int,
    val activeSessionsAfterUnload: Int,
)

@Serializable
data class AudioBenchmarkEntry(
    val epMode: String,
    val available: Boolean,
    val loadTimeMs: Long = 0L,
    val meanWindowInferenceMs: Double = 0.0,
    val headLatencyMs: Double = 0.0,
    val pssAfterLoad: MemoryPssSnapshot? = null,
    val error: String? = null,
)

@Serializable
data class DiagnosticsReport(
    val deviceModel: String,
    val abi: String,
    val sdkInt: Int,
    val totalRamMb: Long,
    val activeTier: String,
    val currentPss: MemoryPssSnapshot,
    val epBenchmarks: List<EpBenchmarkEntry> = emptyList(),
    val stressCycles: List<StressCycleEntry> = emptyList(),
    val goldenSelfTest: GoldenSelfTestResult? = null,
    val audioBenchmark: AudioBenchmarkEntry? = null,
    val audioGoldenSelfTest: GoldenSelfTestResult? = null,
)

class DiagnosticsRunner(
    private val context: Context,
    private val modelManager: ModelManager,
    private val goldenSelfTestRunner: GoldenSelfTestRunner,
) {
    private val json = Json { prettyPrint = true }

    fun capturePss(): MemoryPssSnapshot {
        val info = Debug.MemoryInfo()
        Debug.getMemoryInfo(info)
        val graphicsKb = info.getMemoryStat("summary.graphics")?.toIntOrNull() ?: 0
        val nativeKb = info.getMemoryStat("summary.native-heap")?.toIntOrNull() ?: 0
        return MemoryPssSnapshot(
            totalPssKb = info.totalPss,
            graphicsPssKb = graphicsKb,
            nativeHeapPssKb = nativeKb,
        )
    }

    fun deviceTotalRamMb(): Long {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val mi = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(mi)
        return mi.totalMem / (1024L * 1024L)
    }

    suspend fun runEpBenchmark(
        tier: ModelTier,
        visionModelPath: String?,
        runs: Int = 3,
    ): List<EpBenchmarkEntry> {
        if (visionModelPath == null) {
            return ExecutionProviderMode.entries.map { mode ->
                EpBenchmarkEntry(
                    epMode = mode.name,
                    available = false,
                    error = "Vision model not downloaded for tier=${tier.id}",
                )
            }
        }

        val dummyInput = FloatArray(3 * ClipImagePreprocessor.TARGET_SIZE * ClipImagePreprocessor.TARGET_SIZE) { 0.1f }
        val shape = longArrayOf(1L, 3L, ClipImagePreprocessor.TARGET_SIZE.toLong(), ClipImagePreprocessor.TARGET_SIZE.toLong())
        val results = mutableListOf<EpBenchmarkEntry>()

        for (mode in listOf(ExecutionProviderMode.CPU, ExecutionProviderMode.XNNPACK)) {
            modelManager.unloadCurrent()
            val entry = try {
                var loadMs = 0L
                val inferTimes = mutableListOf<Long>()
                var pssSnap: MemoryPssSnapshot? = null

                modelManager.withModel(
                    modelId = "bench_vision_${tier.id}_${mode.name}",
                    tier = tier,
                    modelPath = visionModelPath,
                    epMode = mode,
                ) { session ->
                    loadMs = modelManager.state.value.lastLoadTimeMs
                    // 1 warmup run
                    session.runFloatTensor("image", dummyInput, shape)
                    repeat(runs) {
                        inferTimes.add(
                            measureTimeMillis {
                                session.runFloatTensor("image", dummyInput, shape)
                            }
                        )
                    }
                    pssSnap = capturePss()
                }
                EpBenchmarkEntry(
                    epMode = mode.name,
                    available = true,
                    loadTimeMs = loadMs,
                    meanInferenceMs = inferTimes.average(),
                    pssAfterLoad = pssSnap,
                )
            } catch (ex: Exception) {
                EpBenchmarkEntry(
                    epMode = mode.name,
                    available = false,
                    error = ex.message ?: "EP failed",
                )
            } finally {
                modelManager.unloadCurrent()
            }
            results.add(entry)
        }
        return results
    }

    suspend fun runLoadUnloadStressTest(
        tier: ModelTier,
        visionModelPath: String?,
        epMode: ExecutionProviderMode = ExecutionProviderMode.CPU,
        cycles: Int = 5,
    ): List<StressCycleEntry> {
        if (visionModelPath == null) return emptyList()
        val dummyInput = FloatArray(3 * ClipImagePreprocessor.TARGET_SIZE * ClipImagePreprocessor.TARGET_SIZE) { 0.05f }
        val shape = longArrayOf(1L, 3L, ClipImagePreprocessor.TARGET_SIZE.toLong(), ClipImagePreprocessor.TARGET_SIZE.toLong())
        val entries = mutableListOf<StressCycleEntry>()

        for (cycle in 1..cycles) {
            modelManager.unloadCurrent()
            var loadMs = 0L
            var inferMs = 0L
            modelManager.withModel(
                modelId = "stress_vision_${tier.id}_$cycle",
                tier = tier,
                modelPath = visionModelPath,
                epMode = epMode,
            ) { session ->
                loadMs = modelManager.state.value.lastLoadTimeMs
                inferMs = measureTimeMillis {
                    session.runFloatTensor("image", dummyInput, shape)
                }
            }
            modelManager.unloadCurrent()
            val pss = capturePss()
            entries.add(
                StressCycleEntry(
                    cycle = cycle,
                    loadTimeMs = loadMs,
                    inferenceTimeMs = inferMs,
                    pssAfterUnloadKb = pss.totalPssKb,
                    activeSessionsAfterUnload = modelManager.state.value.activeSessionsCount,
                )
            )
        }
        return entries
    }

    suspend fun runGoldenSelfTest(
        tier: ModelTier,
        visionModelPath: String?,
        textEmbeddings: TextEmbeddingsData?,
        epMode: ExecutionProviderMode = ExecutionProviderMode.CPU,
    ): GoldenSelfTestResult = goldenSelfTestRunner.runVisionGoldenTest(
        tier = tier,
        visionModelPath = visionModelPath,
        textEmbeddings = textEmbeddings,
        epMode = epMode,
    )

    suspend fun runAudioGoldenSelfTest(
        tier: ModelTier,
        audioBackbonePath: String?,
        epMode: ExecutionProviderMode = ExecutionProviderMode.CPU,
    ): GoldenSelfTestResult = goldenSelfTestRunner.runAudioGoldenTest(
        tier = tier,
        audioBackbonePath = audioBackbonePath,
        epMode = epMode,
    )

    suspend fun runAudioBenchmark(
        tier: ModelTier,
        audioBackbonePath: String?,
        protopnetHead: ProtopnetHeadData?,
        epMode: ExecutionProviderMode = ExecutionProviderMode.CPU,
    ): AudioBenchmarkEntry {
        if (audioBackbonePath == null) {
            return AudioBenchmarkEntry(
                epMode = epMode.name,
                available = false,
                error = "Perch audio model not downloaded yet.",
            )
        }
        val dummyWindow = FloatArray(160_000) { i -> kotlin.math.sin(i * 0.05).toFloat() * 0.1f }
        val shape = longArrayOf(1L, 160_000L)
        return try {
            var loadMs = 0L
            val windowTimes = mutableListOf<Long>()
            val headTimes = mutableListOf<Double>()
            var pssSnap: MemoryPssSnapshot? = null
            modelManager.withModel(
                modelId = "diag_audio_${tier.id}_${epMode.name}",
                tier = tier,
                modelPath = audioBackbonePath,
                epMode = epMode,
            ) { session ->
                loadMs = modelManager.state.value.lastLoadTimeMs
                val requested = buildList {
                    if ("embedding" in session.outputNames) add("embedding")
                    if ("spatial_embedding" in session.outputNames) add("spatial_embedding")
                    if ("label" in session.outputNames) add("label")
                }
                // Warmup
                session.runFloatTensorMulti("inputs", dummyWindow, shape, requested)
                repeat(3) {
                    var spatial: FloatArray? = null
                    windowTimes.add(
                        measureTimeMillis {
                            val out = session.runFloatTensorMulti("inputs", dummyWindow, shape, requested)
                            spatial = out["spatial_embedding"]
                        }
                    )
                    val sp = spatial
                    if (protopnetHead != null && sp != null && sp.size % protopnetHead.dim == 0) {
                        val spatialCount = sp.size / protopnetHead.dim
                        val fDim = if (spatialCount % 4 == 0) 4 else 1
                        val tDim = spatialCount / fDim
                        val t0 = System.nanoTime()
                        BinaryModelLoaders.computeProtopnetLogits(sp, tDim, fDim, protopnetHead)
                        headTimes.add((System.nanoTime() - t0) / 1_000_000.0)
                    }
                }
                pssSnap = capturePss()
            }
            AudioBenchmarkEntry(
                epMode = epMode.name,
                available = true,
                loadTimeMs = loadMs,
                meanWindowInferenceMs = windowTimes.average(),
                headLatencyMs = if (headTimes.isNotEmpty()) headTimes.average() else 0.0,
                pssAfterLoad = pssSnap,
            )
        } catch (ex: Exception) {
            AudioBenchmarkEntry(
                epMode = epMode.name,
                available = false,
                error = ex.message ?: "Audio benchmark failed",
            )
        } finally {
            modelManager.unloadCurrent()
        }
    }

    fun buildReport(
        tier: ModelTier,
        epBenchmarks: List<EpBenchmarkEntry>,
        stressCycles: List<StressCycleEntry>,
        goldenSelfTest: GoldenSelfTestResult?,
        audioBenchmark: AudioBenchmarkEntry? = null,
        audioGoldenSelfTest: GoldenSelfTestResult? = null,
    ): DiagnosticsReport = DiagnosticsReport(
        deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}",
        abi = Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown",
        sdkInt = Build.VERSION.SDK_INT,
        totalRamMb = deviceTotalRamMb(),
        activeTier = tier.id,
        currentPss = capturePss(),
        epBenchmarks = epBenchmarks,
        stressCycles = stressCycles,
        goldenSelfTest = goldenSelfTest,
        audioBenchmark = audioBenchmark,
        audioGoldenSelfTest = audioGoldenSelfTest,
    )

    fun toJson(report: DiagnosticsReport): String = json.encodeToString(report)
}
