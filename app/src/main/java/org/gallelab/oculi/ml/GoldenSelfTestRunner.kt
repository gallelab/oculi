package org.gallelab.oculi.ml

import android.content.res.AssetManager
import android.graphics.BitmapFactory
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.gallelab.oculi.audio.AudioFileDecoder
import org.gallelab.oculi.audio.PerchAudioPreprocessor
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
data class GoldenAudioTierExpected(
    @SerialName("embedding_dim") val embeddingDim: Int = 0,
    @SerialName("embedding_first16") val embeddingFirst16: List<Float> = emptyList(),
    @SerialName("embedding_l2_norm") val embeddingL2Norm: Float? = null,
    @SerialName("top3_perch_class_indices") val top3PerchClassIndices: List<Int> = emptyList(),
    @SerialName("top3_perch_logits") val top3PerchLogits: List<Float> = emptyList(),
)

@Serializable
data class GoldenAudioExpected(
    @SerialName("asset_path") val assetPath: String = "golden/golden_audio_48k.wav",
    @SerialName("sample_rate_hz") val sampleRateHz: Int = 48000,
    @SerialName("perch_window_first32") val perchWindowFirst32: List<Float> = emptyList(),
    @SerialName("perch_window_mid32") val perchWindowMid32: List<Float> = emptyList(),
    val tiers: Map<String, GoldenAudioTierExpected> = emptyMap(),
)

@Serializable
data class GoldenExpectedFile(
    @SerialName("schema_version") val schemaVersion: Int = 1,
    val image: GoldenImageExpected = GoldenImageExpected(),
    val audio: GoldenAudioExpected = GoldenAudioExpected(),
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
    private val modelManager: ModelManager? = null,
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

    suspend fun runAudioGoldenTest(
        tier: ModelTier,
        audioBackbonePath: String?,
        epMode: ExecutionProviderMode = ExecutionProviderMode.CPU,
    ): GoldenSelfTestResult {
        val expectedRaw = runCatching {
            assets.open("golden/golden_expected.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
        }.getOrNull() ?: return GoldenSelfTestResult(
            status = "SKIPPED",
            detail = "assets/golden/golden_expected.json missing.",
        )

        val expected = runCatching {
            json.decodeFromString(GoldenExpectedFile.serializer(), expectedRaw)
        }.getOrElse { ex ->
            return GoldenSelfTestResult(
                status = "FAILED",
                detail = "Failed to parse golden_expected.json: ${ex.message}",
            )
        }

        val wavBytes = runCatching {
            assets.open(expected.audio.assetPath).use { it.readBytes() }
        }.getOrNull() ?: return GoldenSelfTestResult(
            status = "FAILED",
            detail = "Missing golden audio asset: ${expected.audio.assetPath}",
        )

        val decoded = runCatching { AudioFileDecoder.decodeWavBytes(wavBytes) }.getOrElse { ex ->
            return GoldenSelfTestResult(
                status = "FAILED",
                detail = "Failed to decode ${expected.audio.assetPath}: ${ex.message}",
            )
        }

        val windows = PerchAudioPreprocessor.preprocess(decoded.samples, decoded.sampleRateHz)
        val firstWindow = windows.firstOrNull() ?: return GoldenSelfTestResult(
            status = "FAILED",
            detail = "Audio preprocessor produced 0 windows.",
        )

        val diffFirst = maxAbsDiff(firstWindow, expected.audio.perchWindowFirst32) ?: 0f
        val midSlice = if (firstWindow.size >= 80032) {
            firstWindow.copyOfRange(80000, 80032)
        } else {
            FloatArray(0)
        }
        val diffMid = maxAbsDiff(midSlice, expected.audio.perchWindowMid32) ?: 0f
        val preDiff = maxOf(diffFirst, diffMid)

        if (audioBackbonePath == null || modelManager == null) {
            val ok = preDiff <= AUDIO_PREPROCESS_TOLERANCE
            return GoldenSelfTestResult(
                status = if (ok) "PASSED" else "FAILED",
                detail = "Audio DSP verified (maxAbsDiff=${"%.6f".format(preDiff)}); Perch model not loaded so ORT check skipped.",
                preprocessMaxAbsDiff = preDiff,
            )
        }

        val tierExpected = expected.audio.tiers[tier.id] ?: return GoldenSelfTestResult(
            status = "SKIPPED",
            detail = "No audio golden expectation for tier=${tier.id}.",
            preprocessMaxAbsDiff = preDiff,
        )

        val outputs = modelManager.withModel(
            modelId = "golden_audio_${tier.id}",
            tier = tier,
            modelPath = audioBackbonePath,
            epMode = epMode,
        ) { session ->
            val inputName = "inputs"
            val requested = buildList {
                if ("embedding" in session.outputNames) add("embedding")
                if ("label" in session.outputNames) add("label")
            }
            session.runFloatTensorMulti(
                inputName = inputName,
                data = firstWindow,
                shape = longArrayOf(1L, PerchAudioPreprocessor.PERCH_WINDOW_SAMPLES.toLong()),
                outputNames = requested,
            )
        }

        val emb = outputs["embedding"] ?: outputs.values.firstOrNull() ?: FloatArray(0)
        val embMaxDiff = maxAbsDiff(emb, tierExpected.embeddingFirst16)
        val embCosine = cosineFirstN(emb, tierExpected.embeddingFirst16)

        var top1Matches: Boolean? = null
        val logits = outputs["label"]
        if (logits != null && tierExpected.top3PerchClassIndices.isNotEmpty()) {
            var bestIdx = 0
            var bestVal = Float.NEGATIVE_INFINITY
            for (i in logits.indices) {
                if (logits[i] > bestVal) {
                    bestVal = logits[i]
                    bestIdx = i
                }
            }
            top1Matches = bestIdx == tierExpected.top3PerchClassIndices.first()
        }

        val passed = preDiff <= AUDIO_PREPROCESS_TOLERANCE &&
            (embCosine == null || embCosine >= EMBEDDING_COSINE_MIN) &&
            (top1Matches == null || top1Matches)

        return GoldenSelfTestResult(
            status = if (passed) "PASSED" else "FAILED",
            detail = "audio tier=${tier.id} ep=$epMode preDiff=${"%.6f".format(preDiff)} " +
                "embCos=${"%.5f".format(embCosine ?: 0f)} embDiff=${"%.5f".format(embMaxDiff ?: 0f)} top1Match=$top1Matches",
            preprocessMaxAbsDiff = preDiff,
            embeddingFirst16Cosine = embCosine,
            embeddingMaxAbsDiff = embMaxDiff,
            top1Matches = top1Matches,
        )
    }

    companion object {
        // Android Bitmap.createScaledBitmap (bilinear) vs PIL bicubic allows small pixel diff
        private const val PREPROCESS_TOLERANCE = 0.25f
        private const val AUDIO_PREPROCESS_TOLERANCE = 1e-3f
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
