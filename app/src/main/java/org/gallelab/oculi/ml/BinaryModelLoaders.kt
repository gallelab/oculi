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
}
