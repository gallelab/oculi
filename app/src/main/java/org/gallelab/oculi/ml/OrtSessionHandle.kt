package org.gallelab.oculi.ml

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import org.gallelab.oculi.download.ModelTier
import java.io.Closeable
import java.io.File
import java.nio.FloatBuffer

data class SessionConfig(
    val modelId: String,
    val tier: ModelTier,
    val modelPath: String,
    val epMode: ExecutionProviderMode = ExecutionProviderMode.XNNPACK,
    val intraOpThreads: Int = Runtime.getRuntime().availableProcessors().coerceIn(2, 6),
    val cpuMemArenaEnabled: Boolean = false, // Always false per Oculi guardrail
)

/**
 * Abstraction over an ONNX Runtime session so [ModelManager] invariants can be
 * exhaustively tested on the JVM without native Android binaries.
 */
interface OrtSessionHandle : Closeable {
    val config: SessionConfig
    val outputNames: Set<String>
    val isClosed: Boolean

    fun runFloatTensor(
        inputName: String,
        data: FloatArray,
        shape: LongArray,
    ): Map<String, FloatArray>

    fun runFloatTensorMulti(
        inputName: String,
        data: FloatArray,
        shape: LongArray,
        outputNames: List<String>,
    ): Map<String, FloatArray> = runFloatTensor(inputName, data, shape)
}

interface SessionFactory {
    fun open(config: SessionConfig): OrtSessionHandle
}

class AndroidOrtSessionHandle(
    override val config: SessionConfig,
    private val env: OrtEnvironment,
    private val session: OrtSession,
) : OrtSessionHandle {

    @Volatile
    override var isClosed: Boolean = false
        private set

    override val outputNames: Set<String> = session.outputNames.toSet()

    override fun runFloatTensor(
        inputName: String,
        data: FloatArray,
        shape: LongArray,
    ): Map<String, FloatArray> = runFloatTensorMulti(
        inputName = inputName,
        data = data,
        shape = shape,
        outputNames = emptyList(),
    )

    override fun runFloatTensorMulti(
        inputName: String,
        data: FloatArray,
        shape: LongArray,
        outputNames: List<String>,
    ): Map<String, FloatArray> {
        check(!isClosed) { "OrtSessionHandle already closed for ${config.modelId}" }
        val tensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(data), shape)
        tensor.use { inputTensor ->
            val requested = outputNames.filter { it in this.outputNames }.toSet()
            val result = if (requested.isNotEmpty()) {
                session.run(mapOf(inputName to inputTensor), requested)
            } else {
                session.run(mapOf(inputName to inputTensor))
            }
            result.use { outputs ->
                val outMap = LinkedHashMap<String, FloatArray>(outputs.size())
                for (entry in outputs) {
                    val value = entry.value.value
                    outMap[entry.key] = flattenFloatValue(value)
                }
                return outMap
            }
        }
    }

    override fun close() {
        if (!isClosed) {
            isClosed = true
            runCatching { session.close() }
        }
    }

    private fun flattenFloatValue(value: Any?): FloatArray = when (value) {
        is FloatArray -> value
        is Array<*> -> {
            val chunks = value.map { flattenFloatValue(it) }
            val total = chunks.sumOf { it.size }
            val merged = FloatArray(total)
            var offset = 0
            for (chunk in chunks) {
                System.arraycopy(chunk, 0, merged, offset, chunk.size)
                offset += chunk.size
            }
            merged
        }
        else -> FloatArray(0)
    }
}

class AndroidOrtSessionFactory : SessionFactory {
    override fun open(config: SessionConfig): OrtSessionHandle {
        require(!config.cpuMemArenaEnabled) {
            "Oculi runtime guardrail: setCpuMemArena(false) is mandatory"
        }
        val file = File(config.modelPath)
        require(file.exists()) { "Model file does not exist: ${config.modelPath}" }

        val threads = config.intraOpThreads.coerceIn(1, 6)
        val env = OrtEnvironment.getEnvironment()
        val options = OrtSession.SessionOptions().apply {
            setCPUArenaAllocator(false)
            setIntraOpNumThreads(threads)
            setInterOpNumThreads(1)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            when (config.epMode) {
                ExecutionProviderMode.XNNPACK -> {
                    runCatching {
                        addConfigEntry("session.intra_op.allow_spinning", "0")
                        addXnnpack(mapOf("intra_op_num_threads" to threads.toString()))
                    }
                }
                ExecutionProviderMode.NNAPI -> {
                    val nnapiOk = runCatching { addNnapi() }.isSuccess
                    if (!nnapiOk) {
                        runCatching {
                            addXnnpack(mapOf("intra_op_num_threads" to threads.toString()))
                        }
                    }
                }
                ExecutionProviderMode.CPU -> Unit
            }
        }
        val session = try {
            env.createSession(file.absolutePath, options)
        } finally {
            options.close()
        }
        return AndroidOrtSessionHandle(config = config, env = env, session = session)
    }
}
