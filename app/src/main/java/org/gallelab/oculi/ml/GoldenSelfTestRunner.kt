package org.gallelab.oculi.ml

import android.content.res.AssetManager
import android.graphics.BitmapFactory
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.gallelab.oculi.download.ModelTier
import kotlin.math.abs
import kotlin.math.sqrt

@Serializable
data class GoldenZeroShotEntry(
    val id: String,
    val cosine: Float,
)

@Serializable
data class GoldenVisionTierExpected(
    @SerialName("embedding_dim") val embeddingDim: Int = 0,
    @SerialName("embedding_first16") val embeddingFirst16: List<Float> = emptyList(),
    @SerialName("zero_shot_top3") val zeroShotTop3: List<GoldenZeroShotEntry> = emptyList(),
)

@Serializable
data class GoldenImageExpected(
    @SerialName("asset_path") val assetPath: String = "golden/golden_image.png",
    @SerialName("preprocessed_first16") val preprocessedFirst16: List<Float> = emptyList(),
    val tiers: Map<String, GoldenVisionTierExpected> = emptyMap(),
)

@Serializable
data class GoldenExpectedFile(
    @SerialName("schema_version") val schemaVersion: Int = 1,
    val image: GoldenImageExpected = GoldenImageExpected(),
)

@Serializable
data class GoldenSelfTestResult(
    val status: String, // PASSED, FAILED, SKIPPED
    val detail: String,
    val preprocessMaxAbsDiff: Float? = null,
    val embeddingFirst16Cosine: Float? = null,
    val embeddingMaxAbsDiff: Float? = null,
    val top1Matches: Boolean? = null,
)

class GoldenSelfTestRunner(
    private val assets: AssetManager,
    private val visionEncoder: VisionEncoder,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    suspend fun runVisionGoldenTest(
        tier: ModelTier,
        visionModelPath: String?,
        textEmbeddings: TextEmbeddingsData?,
        epMode: ExecutionProviderMode = ExecutionProviderMode.CPU,
    ): GoldenSelfTestResult {
        val expectedRaw = runCatching {
            assets.open("golden/golden_expected.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
        }.getOrNull() ?: return GoldenSelfTestResult(
            status = "SKIPPED",
            detail = "assets/golden/golden_expected.json not yet bundled (awaiting Slice 0 PR #1).",
        )

        val expected = runCatching {
            json.decodeFromString(GoldenExpectedFile.serializer(), expectedRaw)
        }.getOrElse { ex ->
            return GoldenSelfTestResult(
                status = "FAILED",
                detail = "Failed to parse golden_expected.json: ${ex.message}",
            )
        }

        val bitmap = runCatching {
            assets.open(expected.image.assetPath).use { BitmapFactory.decodeStream(it) }
        }.getOrNull() ?: return GoldenSelfTestResult(
            status = "FAILED",
            detail = "Missing golden image asset: ${expected.image.assetPath}",
        )

        val tensor = try {
            ClipImagePreprocessor.preprocess(bitmap)
        } finally {
            bitmap.recycle()
        }

        val preDiff = maxAbsDiff(tensor, expected.image.preprocessedFirst16)
        if (visionModelPath == null) {
            val ok = preDiff == null || preDiff <= PREPROCESS_TOLERANCE
            return GoldenSelfTestResult(
                status = if (ok) "PASSED" else "FAILED",
                detail = "Preprocess verified (maxAbsDiff=${"%.5f".format(preDiff ?: 0f)}); model not downloaded so ORT check skipped.",
                preprocessMaxAbsDiff = preDiff,
            )
        }

        val tierExpected = expected.image.tiers[tier.id] ?: return GoldenSelfTestResult(
            status = "SKIPPED",
            detail = "No golden expectation for tier=${tier.id} in golden_expected.json.",
            preprocessMaxAbsDiff = preDiff,
        )

        val embResult = visionEncoder.encode(
            chwTensor = tensor,
            tier = tier,
            modelPath = visionModelPath,
            epMode = epMode,
        )

        val embMaxDiff = maxAbsDiff(embResult.embedding, tierExpected.embeddingFirst16)
        val embCosine = cosineFirstN(embResult.embedding, tierExpected.embeddingFirst16)

        var top1Matches: Boolean? = null
        if (textEmbeddings != null && tierExpected.zeroShotTop3.isNotEmpty() &&
            embResult.embedding.size == textEmbeddings.dim
        ) {
            var bestIdx = -1
            var bestSim = Float.NEGATIVE_INFINITY
            for (r in 0 until textEmbeddings.count) {
                var dot = 0f
                val off = r * textEmbeddings.dim
                for (d in 0 until textEmbeddings.dim) {
                    dot += embResult.embedding[d] * textEmbeddings.matrix[off + d]
                }
                if (dot > bestSim) {
                    bestSim = dot
                    bestIdx = r
                }
            }
            val actualTop1 = textEmbeddings.entries.getOrNull(bestIdx)?.id
            top1Matches = actualTop1 == tierExpected.zeroShotTop3.first().id
        }

        val passed = (embCosine == null || embCosine >= EMBEDDING_COSINE_MIN) &&
            (top1Matches == null || top1Matches)

        return GoldenSelfTestResult(
            status = if (passed) "PASSED" else "FAILED",
            detail = "tier=${tier.id} ep=$epMode preDiff=${"%.4f".format(preDiff ?: 0f)} " +
                "embCos=${"%.5f".format(embCosine ?: 0f)} top1Match=$top1Matches",
            preprocessMaxAbsDiff = preDiff,
            embeddingFirst16Cosine = embCosine,
            embeddingMaxAbsDiff = embMaxDiff,
            top1Matches = top1Matches,
        )
    }

    companion object {
        // Android Bitmap.createScaledBitmap (bilinear) vs PIL bicubic allows small pixel diff
        private const val PREPROCESS_TOLERANCE = 0.25f
        private const val EMBEDDING_COSINE_MIN = 0.96f

        fun maxAbsDiff(actual: FloatArray, expectedPrefix: List<Float>): Float? {
            if (expectedPrefix.isEmpty()) return null
            val n = minOf(actual.size, expectedPrefix.size)
            var maxDiff = 0f
            for (i in 0 until n) {
                val d = abs(actual[i] - expectedPrefix[i])
                if (d > maxDiff) maxDiff = d
            }
            return maxDiff
        }

        fun cosineFirstN(actual: FloatArray, expectedPrefix: List<Float>): Float? {
            if (expectedPrefix.isEmpty()) return null
            val n = minOf(actual.size, expectedPrefix.size)
            var dot = 0.0
            var na = 0.0
            var nb = 0.0
            for (i in 0 until n) {
                val a = actual[i].toDouble()
                val b = expectedPrefix[i].toDouble()
                dot += a * b
                na += a * a
                nb += b * b
            }
            val denom = sqrt(na) * sqrt(nb)
            return if (denom <= 1e-12) 0f else (dot / denom).toFloat()
        }
    }
}
