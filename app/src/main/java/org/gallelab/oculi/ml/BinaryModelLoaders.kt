package org.gallelab.oculi.ml

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

enum class VisionFeatureSource(val code: Int) {
    PROJ(0),
    PRE_PROJ(1);

    companion object {
        fun fromCode(code: Int): VisionFeatureSource =
            if (code == 1) PRE_PROJ else PROJ
    }
}

@Serializable
data class VisionHeadMeta(
    @SerialName("schema_version") val schemaVersion: Int = 1,
    @SerialName("feature_source") val featureSource: String = "proj",
    @SerialName("num_classes") val numClasses: Int = 0,
    val dim: Int = 0,
    val temperature: Float = 1.0f,
    @SerialName("blend_alpha_head") val blendAlphaHead: Float = 0.65f,
    @SerialName("class_slugs") val classSlugs: List<String> = emptyList(),
    @SerialName("zero_shot_only_slugs") val zeroShotOnlySlugs: List<String> = emptyList(),
)

data class VisionHeadData(
    val featureSource: VisionFeatureSource,
    val numClasses: Int,
    val dim: Int,
    val temperature: Float,
    val blendAlphaHead: Float,
    val weights: FloatArray, // Row-major [numClasses, dim]
    val bias: FloatArray,    // [numClasses]
    val classSlugs: List<String>,
    val zeroShotOnlySlugs: Set<String>,
)

@Serializable
data class TextEmbeddingEntry(
    val id: String,
    val kind: String = "checklist",
    @SerialName("taxon_group") val taxonGroup: String = "",
    @SerialName("scientific_name") val scientificName: String = "",
)

@Serializable
data class TextEmbeddingsMeta(
    val entries: List<TextEmbeddingEntry> = emptyList(),
)

data class TextEmbeddingsData(
    val count: Int,
    val dim: Int,
    val matrix: FloatArray, // Row-major [count, dim], L2-normalized
    val entries: List<TextEmbeddingEntry>,
)

object BinaryModelLoaders {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun loadVisionHead(binFile: File, metaFile: File): VisionHeadData =
        parseVisionHead(binFile.readBytes(), metaFile.readText(Charsets.UTF_8))

    fun parseVisionHead(raw: ByteArray, metaJson: String): VisionHeadData {
        require(raw.size >= 20) { "OCVH binary too short (${raw.size} bytes)" }
        val magic = String(raw, 0, 4, Charsets.US_ASCII)
        require(magic == "OCVH") { "Invalid OCVH magic: $magic" }

        val buf = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        buf.position(4)
        val version = buf.short.toInt() and 0xFFFF
        require(version == 1) { "Unsupported OCVH version: $version" }
        val srcCode = buf.short.toInt() and 0xFFFF
        val numClasses = buf.short.toInt() and 0xFFFF
        val dim = buf.short.toInt() and 0xFFFF
        val temperature = buf.float
        val blendAlphaHead = buf.float

        val expectedSize = 20 + numClasses * dim * 2 + numClasses * 4
        require(raw.size >= expectedSize) {
            "OCVH truncated: expected >= $expectedSize bytes, got ${raw.size}"
        }

        val weights = FloatArray(numClasses * dim)
        for (i in weights.indices) {
            weights[i] = HalfFloat.toFloat(buf.short)
        }
        val bias = FloatArray(numClasses)
        for (i in bias.indices) {
            bias[i] = buf.float
        }

        val meta = json.decodeFromString(VisionHeadMeta.serializer(), metaJson)
        return VisionHeadData(
            featureSource = VisionFeatureSource.fromCode(srcCode),
            numClasses = numClasses,
            dim = dim,
            temperature = temperature.coerceAtLeast(1e-4f),
            blendAlphaHead = blendAlphaHead.coerceIn(0f, 1f),
            weights = weights,
            bias = bias,
            classSlugs = meta.classSlugs,
            zeroShotOnlySlugs = meta.zeroShotOnlySlugs.toSet(),
        )
    }

    fun loadTextEmbeddings(binFile: File, metaFile: File): TextEmbeddingsData =
        parseTextEmbeddings(binFile.readBytes(), metaFile.readText(Charsets.UTF_8))

    fun parseTextEmbeddings(raw: ByteArray, metaJson: String): TextEmbeddingsData {
        require(raw.size >= 12) { "OCTE binary too short (${raw.size} bytes)" }
        val magic = String(raw, 0, 4, Charsets.US_ASCII)
        require(magic == "OCTE") { "Invalid OCTE magic: $magic" }

        val buf = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        buf.position(4)
        val version = buf.short.toInt() and 0xFFFF
        require(version == 1) { "Unsupported OCTE version: $version" }
        val count = buf.int
        val dim = buf.short.toInt() and 0xFFFF

        val expectedSize = 12 + count * dim * 2
        require(raw.size >= expectedSize) {
            "OCTE truncated: expected >= $expectedSize bytes, got ${raw.size}"
        }

        val matrix = FloatArray(count * dim)
        for (i in matrix.indices) {
            matrix[i] = HalfFloat.toFloat(buf.short)
        }
        val meta = json.decodeFromString(TextEmbeddingsMeta.serializer(), metaJson)
        return TextEmbeddingsData(
            count = count,
            dim = dim,
            matrix = matrix,
            entries = meta.entries,
        )
    }

    fun loadProtopnetHead(binFile: File): ProtopnetHeadData =
        parseProtopnetHead(binFile.readBytes())

    /**
     * Parses Perch 2.0 ProtoPNet subset head binary (`OCPH` v2):
     * - 16-byte header `<4sHHHHf`: magic='OCPH', version=2, N, K, D, eps
     * - float32[N, K] proto_weights
     * - float32[N] bias
     * - float16[N, K, D] prototypes
     * - int16[N] original_perch_indices
     * - uint8[N] is_non_animal_event
     */
    fun parseProtopnetHead(raw: ByteArray): ProtopnetHeadData {
        require(raw.size >= 16) { "OCPH binary too short (${raw.size} bytes)" }
        val magic = String(raw, 0, 4, Charsets.US_ASCII)
        require(magic == "OCPH") { "Invalid OCPH magic: $magic" }

        val buf = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        buf.position(4)
        val version = buf.short.toInt() and 0xFFFF
        require(version == 2) { "Unsupported OCPH version: $version (expected 2)" }
        val numClasses = buf.short.toInt() and 0xFFFF
        val numPrototypes = buf.short.toInt() and 0xFFFF
        val dim = buf.short.toInt() and 0xFFFF
        val l2NormEps = buf.float

        val expectedSize = 16L +
            4L * numClasses * numPrototypes +
            4L * numClasses +
            2L * numClasses * numPrototypes * dim +
            2L * numClasses +
            numClasses
        require(raw.size.toLong() == expectedSize) {
            "OCPH v2 byte size mismatch: expected $expectedSize bytes, got ${raw.size}"
        }

        val protoWeights = FloatArray(numClasses * numPrototypes)
        for (i in protoWeights.indices) {
            protoWeights[i] = buf.float
        }
        val bias = FloatArray(numClasses)
        for (i in bias.indices) {
            bias[i] = buf.float
        }
        val prototypes = FloatArray(numClasses * numPrototypes * dim)
        for (i in prototypes.indices) {
            prototypes[i] = HalfFloat.toFloat(buf.short)
        }
        val originalIndices = ShortArray(numClasses)
        for (i in originalIndices.indices) {
            originalIndices[i] = buf.short
        }
        val isNonAnimalEvent = BooleanArray(numClasses)
        for (i in isNonAnimalEvent.indices) {
            isNonAnimalEvent[i] = (buf.get().toInt() and 0xFF) != 0
        }

        return ProtopnetHeadData(
            numClasses = numClasses,
            numPrototypes = numPrototypes,
            dim = dim,
            l2NormEps = l2NormEps,
            protoWeights = protoWeights,
            bias = bias,
            prototypes = prototypes,
            originalPerchIndices = originalIndices,
            isNonAnimalEvent = isNonAnimalEvent,
        )
    }

    /**
     * Exact Kotlin port of `scripts/perch_protopnet_head.py:compute_protopnet_logits`
     * over `spatial_embedding [T, F, D]` (default Perch 2.0: T=16, F=4, D=1536).
     */
    fun computeProtopnetLogits(
        spatialEmbedding: FloatArray,
        tDim: Int,
        fDim: Int,
        head: ProtopnetHeadData,
    ): FloatArray {
        val spatialCount = tDim * fDim
        val d = head.dim
        require(spatialEmbedding.size == spatialCount * d) {
            "Expected spatialEmbedding size ${spatialCount * d}, got ${spatialEmbedding.size}"
        }

        // 1. L2-normalize each spatial cell [spatialCount, D]
        val xNorm = FloatArray(spatialCount * d)
        val eps = head.l2NormEps
        for (s in 0 until spatialCount) {
            val base = s * d
            var sumSq = 0.0
            for (j in 0 until d) {
                val v = spatialEmbedding[base + j].toDouble()
                sumSq += v * v
            }
            val denom = (kotlin.math.sqrt(sumSq).toFloat() + eps).coerceAtLeast(1e-12f)
            val inv = 1f / denom
            for (j in 0 until d) {
                xNorm[base + j] = spatialEmbedding[base + j] * inv
            }
        }

        // 2. For each class n and prototype k, take max_s (xNorm[s] dot prototypes[n, k])
        val n = head.numClasses
        val k = head.numPrototypes
        val logits = FloatArray(n)
        for (ci in 0 until n) {
            var acc = head.bias[ci]
            val wBase = ci * k
            for (ki in 0 until k) {
                val pBase = (wBase + ki) * d
                var maxSim = Float.NEGATIVE_INFINITY
                for (s in 0 until spatialCount) {
                    val xBase = s * d
                    var dot = 0f
                    var j = 0
                    while (j < d) {
                        dot += xNorm[xBase + j] * head.prototypes[pBase + j]
                        j++
                    }
                    if (dot > maxSim) maxSim = dot
                }
                acc += maxSim * head.protoWeights[wBase + ki]
            }
            logits[ci] = acc
        }
        return logits
    }

    fun loadAudioProbes(binFile: File, metaFile: File): AudioProbesData =
        parseAudioProbes(binFile.readBytes(), metaFile.readText(Charsets.UTF_8))

    /**
     * Parses `audio_probes.bin` (`OCAP` v1):
     * - 14-byte header `<4sHHHf`: magic='OCAP', version=1, num_classes, dim, temperature
     * - float16[num_classes, dim] W
     * - float32[num_classes] b
     */
    fun parseAudioProbes(raw: ByteArray, metaJson: String): AudioProbesData {
        require(raw.size >= 14) { "OCAP binary too short (${raw.size} bytes)" }
        val magic = String(raw, 0, 4, Charsets.US_ASCII)
        require(magic == "OCAP") { "Invalid OCAP magic: $magic" }

        val buf = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        buf.position(4)
        val version = buf.short.toInt() and 0xFFFF
        require(version == 1) { "Unsupported OCAP version: $version" }
        val numClasses = buf.short.toInt() and 0xFFFF
        val dim = buf.short.toInt() and 0xFFFF
        val temperature = buf.float

        val expectedSize = 14 + numClasses * dim * 2 + numClasses * 4
        require(raw.size >= expectedSize) {
            "OCAP truncated: expected >= $expectedSize bytes, got ${raw.size}"
        }

        val weights = FloatArray(numClasses * dim)
        for (i in weights.indices) {
            weights[i] = HalfFloat.toFloat(buf.short)
        }
        val bias = FloatArray(numClasses)
        for (i in bias.indices) {
            bias[i] = buf.float
        }
        val meta = json.decodeFromString(AudioProbesMeta.serializer(), metaJson)
        return AudioProbesData(
            numClasses = numClasses,
            dim = dim,
            temperature = temperature.coerceAtLeast(1e-4f),
            weights = weights,
            bias = bias,
            classSlugs = meta.classSlugs,
        )
    }

    fun parsePerchMapMeta(metaJson: String): PerchMapMeta =
        json.decodeFromString(PerchMapMeta.serializer(), metaJson)
}

data class ProtopnetHeadData(
    val numClasses: Int,
    val numPrototypes: Int,
    val dim: Int,
    val l2NormEps: Float,
    val protoWeights: FloatArray, // [N, K]
    val bias: FloatArray,         // [N]
    val prototypes: FloatArray,   // [N, K, D]
    val originalPerchIndices: ShortArray, // [N]
    val isNonAnimalEvent: BooleanArray,   // [N]
)

@Serializable
data class AudioProbesMeta(
    @SerialName("schema_version") val schemaVersion: Int = 1,
    @SerialName("num_classes") val numClasses: Int = 0,
    val dim: Int = 1536,
    val temperature: Float = 1.0f,
    @SerialName("class_slugs") val classSlugs: List<String> = emptyList(),
)

data class AudioProbesData(
    val numClasses: Int,
    val dim: Int,
    val temperature: Float,
    val weights: FloatArray, // [N, D]
    val bias: FloatArray,    // [N]
    val classSlugs: List<String>,
)

@Serializable
data class PerchMapEntry(
    val slug: String,
    @SerialName("scientific_name") val scientificName: String = "",
    val rank: String = "species",
    @SerialName("taxon_group") val taxonGroup: String = "birds",
    @SerialName("sound_supported") val soundSupported: Boolean = false,
    @SerialName("perch_indices") val perchIndices: List<Int> = emptyList(),
)

@Serializable
data class PerchMapMeta(
    @SerialName("schema_version") val schemaVersion: Int = 1,
    @SerialName("perch_total_classes") val perchTotalClasses: Int = 14795,
    val entries: List<PerchMapEntry> = emptyList(),
)
