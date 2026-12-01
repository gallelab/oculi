package org.gallelab.oculi.ml

import org.gallelab.oculi.download.ModelTier
import kotlin.math.sqrt
import kotlin.system.measureTimeMillis

data class VisionEmbeddingResult(
    val embedding: FloatArray,        // L2-normalized projected embedding (e.g., 512-d or 768-d)
    val preProjEmbedding: FloatArray?, // Optional pre-projection embedding (e.g., 768-d on BioCAP)
    val inferenceTimeMs: Long,
)

interface VisionEncoder {
    suspend fun encode(
        chwTensor: FloatArray,
        tier: ModelTier,
        modelPath: String,
        epMode: ExecutionProviderMode = ExecutionProviderMode.CPU,
    ): VisionEmbeddingResult
}

class OrtVisionEncoder(
    private val modelManager: ModelManager,
) : VisionEncoder {

    override suspend fun encode(
        chwTensor: FloatArray,
        tier: ModelTier,
        modelPath: String,
        epMode: ExecutionProviderMode,
    ): VisionEmbeddingResult {
        require(chwTensor.size == 3 * ClipImagePreprocessor.TARGET_SIZE * ClipImagePreprocessor.TARGET_SIZE) {
            "Invalid NCHW tensor length: ${chwTensor.size}"
        }
        val modelId = "vision_backbone_${tier.id}"
        var outputs: Map<String, FloatArray> = emptyMap()
        val inferMs = measureTimeMillis {
            outputs = modelManager.withModel(
                modelId = modelId,
                tier = tier,
                modelPath = modelPath,
                epMode = epMode,
            ) { session ->
                session.runFloatTensor(
                    inputName = "image",
                    data = chwTensor,
                    shape = longArrayOf(
                        1L,
                        3L,
                        ClipImagePreprocessor.TARGET_SIZE.toLong(),
                        ClipImagePreprocessor.TARGET_SIZE.toLong(),
                    ),
                )
            }
        }

        val proj = l2Normalize(outputs["embedding"] ?: outputs.values.first())
        val preProj = outputs["pre_proj"]?.let { l2Normalize(it) }
        return VisionEmbeddingResult(
            embedding = proj,
            preProjEmbedding = preProj,
            inferenceTimeMs = inferMs,
        )
    }

    companion object {
        fun l2Normalize(vec: FloatArray): FloatArray {
            var sumSq = 0.0
            for (v in vec) sumSq += v.toDouble() * v.toDouble()
            val norm = sqrt(sumSq).toFloat()
            if (norm <= 1e-12f) return vec.copyOf()
            return FloatArray(vec.size) { i -> vec[i] / norm }
        }
    }
}
