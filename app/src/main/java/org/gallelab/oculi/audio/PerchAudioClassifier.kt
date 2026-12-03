package org.gallelab.oculi.audio

import org.gallelab.oculi.data.ChecklistEntry
import org.gallelab.oculi.data.TaxonGroup
import org.gallelab.oculi.data.ThresholdsConfig
import org.gallelab.oculi.download.ModelTier
import org.gallelab.oculi.ml.AudioProbesData
import org.gallelab.oculi.ml.BinaryModelLoaders
import org.gallelab.oculi.ml.ExecutionProviderMode
import org.gallelab.oculi.ml.ModelManager
import org.gallelab.oculi.ml.PerchMapMeta
import org.gallelab.oculi.ml.ProtopnetHeadData
import kotlin.math.exp

enum class AudioPredictionStatus {
    CONFIDENT,
    UNCERTAIN,
    NOISE_OR_UNSUPPORTED,
}

data class AudioTaxonCandidate(
    val slug: String,
    val entry: ChecklistEntry?,
    val score: Float,
    val soundSupported: Boolean,
)

data class AudioClassificationResult(
    val status: AudioPredictionStatus,
    val top1: AudioTaxonCandidate?,
    val topCandidates: List<AudioTaxonCandidate>,
    val windowCount: Int,
    val inferenceTimeMs: Long,
    val headTimeMs: Long = 0L,
    val message: String? = null,
)

/**
 * Tiered Perch 2.0 audio classifier using [ModelManager] (CPU arena off):
 * - BASIC: `perch_v2_headless.onnx` + `OCPH v2` ProtoPNet ONNX head (XNNPACK) + `OCAP v1` local probes
 * - PRO: full `perch_v2_no_dft.onnx` + Colombia geographic mask before softmax + `OCAP v1` local probes
 */
class PerchAudioClassifier(
    private val tier: ModelTier,
    private val modelManager: ModelManager,
    private val modelPath: String,
    private val epMode: ExecutionProviderMode,
    private val checklist: List<ChecklistEntry>,
    private val perchMapMeta: PerchMapMeta,
    private val protopnetHead: ProtopnetHeadData?,
    private val audioProbes: AudioProbesData?,
    private val thresholds: ThresholdsConfig,
    private val allowGlobalVagrants: Boolean = false,
    private val protopnetOnnxPath: String? = null,
    private val audioProbesNc: AudioProbesData? = null,
) {
    private val checklistBySlug = checklist.associateBy { it.slug }
    private val mapBySlug = perchMapMeta.entries.associateBy { it.slug }

    suspend fun classifyWindows(windows32k: List<FloatArray>): AudioClassificationResult {
        if (windows32k.isEmpty()) {
            return AudioClassificationResult(
                status = AudioPredictionStatus.NOISE_OR_UNSUPPORTED,
                top1 = null,
                topCandidates = emptyList(),
                windowCount = 0,
                inferenceTimeMs = 0L,
                headTimeMs = 0L,
                message = "Sin audio suficiente",
            )
        }

        val speciesList = perchMapMeta.entries
        val speciesIndexBySlug = speciesList.withIndex().associate { (idx, ent) -> ent.slug to idx }
        val maxScores = FloatArray(speciesList.size)
        var maxNoiseScore = 0f
        var totalInferMs = 0L
        var totalHeadMs = 0L

        modelManager.withModelAndAux(
            modelId = "perch_audio_${tier.id}",
            tier = tier,
            modelPath = modelPath,
            auxModelId = if (tier == ModelTier.BASIC && protopnetOnnxPath != null) "protopnet_head_basic" else null,
            auxModelPath = if (tier == ModelTier.BASIC) protopnetOnnxPath else null,
            epMode = epMode,
        ) { session, auxSession ->
            val shape = longArrayOf(1L, PerchAudioPreprocessor.PERCH_WINDOW_SAMPLES.toLong())
            val origToSubPos = protopnetHead?.let { h ->
                h.originalPerchIndices.withIndex().associate { (pos, orig) -> orig.toInt() to pos }
            } ?: emptyMap()

            for (win in windows32k) {
                val t0 = System.currentTimeMillis()
                val outputs = if (tier == ModelTier.BASIC) {
                    session.runFloatTensorMulti("inputs", win, shape, listOf("embedding", "spatial_embedding"))
                } else {
                    session.runFloatTensorMulti("inputs", win, shape, listOf("embedding", "label"))
                }
                totalInferMs += (System.currentTimeMillis() - t0)

                val tHead0 = System.currentTimeMillis()
                val emb = outputs["embedding"] ?: FloatArray(1536)
                val winSpeciesScores = FloatArray(speciesList.size)

                if (tier == ModelTier.BASIC && protopnetHead != null) {
                    val spatial = outputs["spatial_embedding"]
                    if (spatial != null) {
                        val subLogits = if (auxSession != null) {
                            auxSession.runFloatTensor(
                                inputName = "x",
                                data = spatial,
                                shape = longArrayOf(64L, protopnetHead.dim.toLong()),
                            )["logits"] ?: FloatArray(protopnetHead.numClasses)
                        } else if (protopnetHead.prototypes.isNotEmpty()) {
                            BinaryModelLoaders.computeProtopnetLogits(
                                spatialEmbedding = spatial,
                                tDim = 16,
                                fDim = 4,
                                head = protopnetHead,
                            )
                        } else {
                            FloatArray(protopnetHead.numClasses)
                        }
                        val subProbs = softmax(subLogits)
                        for (i in subProbs.indices) {
                            if (protopnetHead.isNonAnimalEvent[i] && subProbs[i] > maxNoiseScore) {
                                maxNoiseScore = subProbs[i]
                            }
                        }
                        for (ti in speciesList.indices) {
                            val ent = speciesList[ti]
                            var s = 0f
                            for (pi in ent.perchIndices) {
                                val pos = origToSubPos[pi]
                                if (pos != null) s += subProbs[pos]
                            }
                            winSpeciesScores[ti] = s
                        }
                    }
                } else {
                    val fullLogits = outputs["label"]
                    if (fullLogits != null) {
                        val probs = if (!allowGlobalVagrants && protopnetHead != null) {
                            val masked = FloatArray(fullLogits.size) { -1e9f }
                            for (origIdx in protopnetHead.originalPerchIndices) {
                                val idx = origIdx.toInt()
                                if (idx in fullLogits.indices) masked[idx] = fullLogits[idx]
                            }
                            softmax(masked)
                        } else {
                            softmax(fullLogits)
                        }
                        for (ti in speciesList.indices) {
                            val ent = speciesList[ti]
                            var s = 0f
                            for (pi in ent.perchIndices) {
                                if (pi in probs.indices) s += probs[pi]
                            }
                            winSpeciesScores[ti] = s
                        }
                    }
                }

                // Blend local probes (open + optional non-commercial CC-BY-NC-SA pack)
                val probeHeads = listOfNotNull(audioProbes, audioProbesNc).filter { it.classSlugs.size > 1 }
                if (probeHeads.isNotEmpty()) {
                    val top3BirdIndices = winSpeciesScores.indices
                        .filter { checklistBySlug[speciesList[it].slug]?.taxonGroup == TaxonGroup.BIRDS && winSpeciesScores[it] > 0f }
                        .sortedByDescending { winSpeciesScores[it] }
                        .take(3)
                        .toSet()
                    for (probes in probeHeads) {
                        val pProbs = scoreLinearProbes(emb, probes)
                        for (ci in probes.classSlugs.indices) {
                            val cSlug = probes.classSlugs[ci]
                            if (cSlug == "__ruido_otros__") {
                                if (pProbs[ci] > maxNoiseScore) maxNoiseScore = pProbs[ci]
                            } else {
                                val ti = speciesIndexBySlug[cSlug] ?: -1
                                if (ti >= 0) {
                                    val isBird = checklistBySlug[cSlug]?.taxonGroup == TaxonGroup.BIRDS
                                    if (!isBird || ti in top3BirdIndices) {
                                        if (pProbs[ci] > winSpeciesScores[ti]) {
                                            winSpeciesScores[ti] = pProbs[ci]
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Max aggregation across 5 s windows
                for (ti in speciesList.indices) {
                    if (winSpeciesScores[ti] > maxScores[ti]) {
                        maxScores[ti] = winSpeciesScores[ti]
                    }
                }
                totalHeadMs += (System.currentTimeMillis() - tHead0)
            }
        }

        val ranked = speciesList.indices
            .map { idx ->
                val ent = speciesList[idx]
                AudioTaxonCandidate(
                    slug = ent.slug,
                    entry = checklistBySlug[ent.slug],
                    score = maxScores[idx],
                    soundSupported = ent.soundSupported || mapBySlug[ent.slug]?.soundSupported == true,
                )
            }
            .sortedByDescending { it.score }

        val top1 = ranked.firstOrNull()
        val top3 = ranked.take(3)
        if (top1 == null || maxNoiseScore > top1.score * 1.25f && top1.score < 0.25f) {
            return AudioClassificationResult(
                status = AudioPredictionStatus.NOISE_OR_UNSUPPORTED,
                top1 = top1,
                topCandidates = top3,
                windowCount = windows32k.size,
                inferenceTimeMs = totalInferMs,
                headTimeMs = totalHeadMs,
                message = "Ruido ambiental o sonido fuera del modelo",
            )
        }

        val group = top1.entry?.taxonGroup ?: TaxonGroup.BIRDS
        val thr = thresholds.audioThreshold(tier, group)
        val secondScore = ranked.getOrNull(1)?.score ?: 0f
        val margin = top1.score - secondScore

        val status = when {
            !top1.soundSupported && top1.score < thr.threshold -> AudioPredictionStatus.NOISE_OR_UNSUPPORTED
            top1.score >= thr.threshold && margin >= thr.margin -> AudioPredictionStatus.CONFIDENT
            else -> AudioPredictionStatus.UNCERTAIN
        }
        val msg = if (!top1.soundSupported) "Este sonido no está en el modelo" else null

        return AudioClassificationResult(
            status = status,
            top1 = top1,
            topCandidates = top3,
            windowCount = windows32k.size,
            inferenceTimeMs = totalInferMs,
            headTimeMs = totalHeadMs,
            message = msg,
        )
    }

    companion object {
        fun softmax(logits: FloatArray): FloatArray {
            if (logits.isEmpty()) return FloatArray(0)
            var maxVal = Float.NEGATIVE_INFINITY
            for (v in logits) if (v > maxVal) maxVal = v
            val exps = DoubleArray(logits.size)
            var sum = 0.0
            for (i in logits.indices) {
                val e = exp((logits[i] - maxVal).toDouble())
                exps[i] = e
                sum += e
            }
            val denom = sum.coerceAtLeast(1e-12)
            return FloatArray(logits.size) { i -> (exps[i] / denom).toFloat() }
        }

        fun scoreLinearProbes(embedding: FloatArray, probes: AudioProbesData): FloatArray {
            val normEmb = normalizeL2(embedding)
            val d = probes.dim.coerceAtMost(normEmb.size)
            val logits = FloatArray(probes.numClasses)
            for (c in 0 until probes.numClasses) {
                var dot = 0f
                val off = c * probes.dim
                for (j in 0 until d) {
                    dot += normEmb[j] * probes.weights[off + j]
                }
                logits[c] = (dot + probes.bias[c]) / probes.temperature
            }
            return softmax(logits)
        }

        private fun normalizeL2(v: FloatArray): FloatArray {
            var sumSq = 0.0
            for (x in v) sumSq += x * x
            val inv = (1.0 / kotlin.math.sqrt(sumSq).coerceAtLeast(1e-12)).toFloat()
            return FloatArray(v.size) { i -> v[i] * inv }
        }
    }
}
