package org.gallelab.oculi.ml

import org.gallelab.oculi.data.ChecklistEntry
import org.gallelab.oculi.data.TaxonGroup
import org.gallelab.oculi.data.ThresholdsConfig
import org.gallelab.oculi.download.ModelTier
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max

enum class PlantOrgan(val key: String) {
    LEAF("leaf"),
    FLOWER("flower"),
    FRUIT("fruit"),
    BARK("bark"),
    WHOLE_PLANT("whole_plant"),
}

enum class PredictionStatus {
    CONFIDENT,
    UNCERTAIN,
    OUT_OF_SCOPE,
}

data class TaxonCandidate(
    val slug: String,
    val entry: ChecklistEntry?,
    val score: Float,
    val isZeroShotOnly: Boolean,
    val isGenusLevel: Boolean,
)

data class PhotoObservation(
    val embedding: FloatArray,
    val preProjEmbedding: FloatArray? = null,
    val organ: PlantOrgan? = null,
)

data class ClassificationResult(
    val status: PredictionStatus,
    val topCandidates: List<TaxonCandidate>,
    val otrosScore: Float,
    val margin: Float,
    val appliedThreshold: Float,
    val appliedMargin: Float,
    val photoCount: Int,
    val isMultiOrganFused: Boolean,
    val distractorRejected: Boolean,
) {
    val top1: TaxonCandidate?
        get() = topCandidates.firstOrNull()
}

/**
 * Tier-isolated visual classifier implementing Oculi Slice 1 rules:
 * - Head + zero-shot blend (without renormalizing away open-set mass)
 * - `< 5` training images taxa (`zeroShotOnlySlugs`) fall back purely to zero-shot probability
 * - Open-set `__otros__` + distractor rejection gate
 * - Per-tier / per-group threshold + margin gate
 * - `rank = genus` reporting flag
 * - Up-to-4-photo multi-organ log-probability fusion for trees/plants
 */
class VisionClassifier(
    private val tier: ModelTier,
    private val checklist: List<ChecklistEntry>,
    private val head: VisionHeadData?,
    private val textEmbeddings: TextEmbeddingsData?,
    private val thresholds: ThresholdsConfig,
    private val logitScale: Float = DEFAULT_LOGIT_SCALE,
) {
    private val checklistBySlug: Map<String, ChecklistEntry> = checklist.associateBy { it.slug }
    private val checklistSlugs: List<String> = checklist.map { it.slug }
    private val headSlugToIndex: Map<String, Int> = head?.classSlugs
        ?.mapIndexed { idx, slug -> slug to idx }
        ?.toMap()
        ?: emptyMap()
    private val otrosHeadIndex: Int? = headSlugToIndex[OTROS_SLUG]

    private val checklistTextIndexBySlug: Map<String, Int>
    private val distractorTextIndices: IntArray

    init {
        val chkMap = HashMap<String, Int>()
        val distList = ArrayList<Int>()
        textEmbeddings?.entries?.forEachIndexed { idx, entry ->
            if (entry.kind == "checklist") {
                chkMap[entry.id] = idx
            } else {
                distList.add(idx)
            }
        }
        checklistTextIndexBySlug = chkMap
        distractorTextIndices = distList.toIntArray()
    }

    fun classifySingle(observation: PhotoObservation): ClassificationResult =
        classifyMultiPhoto(listOf(observation))

    /**
     * Classifies 1..4 photos. When multiple photos are supplied (up to [MAX_MULTI_ORGAN_PHOTOS]
     * for trees/plants), fuses their log-probabilities over `(checklist..., __otros__)` via
     * log-sum-exp normalization before applying open-set, threshold, and margin gates.
     */
    fun classifyMultiPhoto(observations: List<PhotoObservation>): ClassificationResult {
        require(observations.isNotEmpty()) { "At least 1 photo observation is required" }
        val bounded = observations.take(MAX_MULTI_ORGAN_PHOTOS)
        val numChecklist = checklistSlugs.size

        if (numChecklist == 0) {
            return ClassificationResult(
                status = PredictionStatus.OUT_OF_SCOPE,
                topCandidates = emptyList(),
                otrosScore = 1.0f,
                margin = 0.0f,
                appliedThreshold = thresholds.defaults.threshold,
                appliedMargin = thresholds.defaults.margin,
                photoCount = bounded.size,
                isMultiOrganFused = bounded.size > 1,
                distractorRejected = false,
            )
        }

        val logSumChecklist = DoubleArray(numChecklist)
        var logSumOtros = 0.0
        var distractorWinsCount = 0

        for (obs in bounded) {
            val single = scoreSingleObservation(obs)
            for (i in 0 until numChecklist) {
                logSumChecklist[i] += ln(single.checklistScores[i].toDouble().coerceAtLeast(EPSILON))
            }
            logSumOtros += ln(single.otrosScore.toDouble().coerceAtLeast(EPSILON))
            if (single.distractorWins) {
                distractorWinsCount++
            }
        }

        val fusedChecklist: FloatArray
        val fusedOtros: Float
        if (bounded.size == 1) {
            val single = scoreSingleObservation(bounded.first())
            fusedChecklist = single.checklistScores
            fusedOtros = single.otrosScore
        } else {
            // Normalize log-probabilities jointly over checklist + __otros__
            var maxLog = logSumOtros
            for (v in logSumChecklist) {
                if (v > maxLog) maxLog = v
            }
            var sumExp = exp(logSumOtros - maxLog)
            val expChecklist = DoubleArray(numChecklist)
            for (i in 0 until numChecklist) {
                val e = exp(logSumChecklist[i] - maxLog)
                expChecklist[i] = e
                sumExp += e
            }
            fusedChecklist = FloatArray(numChecklist) { i -> (expChecklist[i] / sumExp).toFloat() }
            fusedOtros = (exp(logSumOtros - maxLog) / sumExp).toFloat()
        }

        val rankedIndices = (0 until numChecklist).sortedByDescending { fusedChecklist[it] }
        val top1Idx = rankedIndices[0]
        val top2Idx = if (rankedIndices.size > 1) rankedIndices[1] else top1Idx
        val top1Score = fusedChecklist[top1Idx]
        val top2Score = if (rankedIndices.size > 1) fusedChecklist[top2Idx] else 0f
        val margin = (top1Score - top2Score).coerceAtLeast(0f)

        val top1Entry = checklistBySlug[checklistSlugs[top1Idx]]
        val groupThreshold = thresholds.visionThreshold(tier, top1Entry?.taxonGroup ?: TaxonGroup.UNKNOWN)

        val distractorRejected = distractorWinsCount > bounded.size / 2
        val otrosWins = fusedOtros > top1Score || distractorRejected

        val status = when {
            otrosWins -> PredictionStatus.OUT_OF_SCOPE
            top1Score >= groupThreshold.threshold && margin >= groupThreshold.margin ->
                PredictionStatus.CONFIDENT
            else -> PredictionStatus.UNCERTAIN
        }

        val zeroShotOnlySet = head?.zeroShotOnlySlugs ?: emptySet()
        val topCandidates = rankedIndices.take(3).map { idx ->
            val slug = checklistSlugs[idx]
            val entry = checklistBySlug[slug]
            TaxonCandidate(
                slug = slug,
                entry = entry,
                score = fusedChecklist[idx],
                isZeroShotOnly = slug in zeroShotOnlySet || slug !in headSlugToIndex,
                isGenusLevel = entry?.isGenusLevel ?: false,
            )
        }

        return ClassificationResult(
            status = status,
            topCandidates = topCandidates,
            otrosScore = fusedOtros,
            margin = margin,
            appliedThreshold = groupThreshold.threshold,
            appliedMargin = groupThreshold.margin,
            photoCount = bounded.size,
            isMultiOrganFused = bounded.size > 1,
            distractorRejected = distractorRejected,
        )
    }

    private data class SingleScore(
        val checklistScores: FloatArray,
        val otrosScore: Float,
        val distractorWins: Boolean,
    )

    private fun scoreSingleObservation(obs: PhotoObservation): SingleScore {
        val numChecklist = checklistSlugs.size

        // 1. Local logistic head probabilities (if head available)
        val headProbs: FloatArray? = head?.let { h ->
            val feat = if (h.featureSource == VisionFeatureSource.PRE_PROJ && obs.preProjEmbedding != null) {
                obs.preProjEmbedding
            } else {
                obs.embedding
            }
            if (feat.size == h.dim && h.numClasses > 0) {
                val logits = FloatArray(h.numClasses)
                for (c in 0 until h.numClasses) {
                    var dot = h.bias[c]
                    val rowOffset = c * h.dim
                    for (d in 0 until h.dim) {
                        dot += feat[d] * h.weights[rowOffset + d]
                    }
                    logits[c] = dot / h.temperature
                }
                softmax(logits)
            } else {
                null
            }
        }

        // 2. Zero-shot text similarity probabilities over checklist species only (no 1,000-distractor dilution),
        // while still tracking max distractor similarity for open-set rejection.
        var zsChecklist: FloatArray? = null
        var zsDistRatio = 0f
        var zsChkMaxCos = Float.NEGATIVE_INFINITY
        var zsDistMaxCos = Float.NEGATIVE_INFINITY

        if (textEmbeddings != null && obs.embedding.size == textEmbeddings.dim && textEmbeddings.count > 0) {
            val rawCos = FloatArray(textEmbeddings.count)
            for (r in 0 until textEmbeddings.count) {
                var dot = 0f
                val rowOffset = r * textEmbeddings.dim
                for (d in 0 until textEmbeddings.dim) {
                    dot += obs.embedding[d] * textEmbeddings.matrix[rowOffset + d]
                }
                rawCos[r] = dot
            }

            val chkScaled = FloatArray(numChecklist) { i ->
                val textIdx = checklistTextIndexBySlug[checklistSlugs[i]]
                val c = if (textIdx != null && textIdx < rawCos.size) rawCos[textIdx] else -1e4f
                if (c > zsChkMaxCos) zsChkMaxCos = c
                c * logitScale
            }
            zsChecklist = softmax(chkScaled)

            for (dIdx in distractorTextIndices) {
                if (dIdx < rawCos.size && rawCos[dIdx] > zsDistMaxCos) {
                    zsDistMaxCos = rawCos[dIdx]
                }
            }
            if (zsDistMaxCos > Float.NEGATIVE_INFINITY && zsChkMaxCos > Float.NEGATIVE_INFINITY) {
                val maxScaled = max(zsDistMaxCos * logitScale, zsChkMaxCos * logitScale)
                var sumChecklistExp = 0.0
                for (v in chkScaled) {
                    sumChecklistExp += exp((v - maxScaled).toDouble())
                }
                val distExp = exp((zsDistMaxCos * logitScale - maxScaled).toDouble())
                zsDistRatio = (distExp / (distExp + sumChecklistExp)).toFloat()
            }
        }

        // 3. Blend head + zero-shot without renormalizing away open-set mass
        val alpha = head?.blendAlphaHead ?: 0.65f
        val combined = FloatArray(numChecklist)
        val hasHead = headProbs != null && head != null && headSlugToIndex.size > 1
        val hasZs = zsChecklist != null

        for (i in 0 until numChecklist) {
            val slug = checklistSlugs[i]
            val headIdx = headSlugToIndex[slug]
            val isZsOnly = head?.zeroShotOnlySlugs?.contains(slug) == true
            val zsScore = zsChecklist?.get(i) ?: 0f

            combined[i] = when {
                !isZsOnly && headIdx != null && headProbs != null && hasZs ->
                    alpha * headProbs[headIdx] + (1f - alpha) * zsScore
                !isZsOnly && headIdx != null && headProbs != null ->
                    headProbs[headIdx]
                else -> zsScore
            }
        }

        val headOtros = if (otrosHeadIndex != null && headProbs != null && otrosHeadIndex < headProbs.size) {
            headProbs[otrosHeadIndex]
        } else {
            0f
        }

        val otrosScore = when {
            hasHead && hasZs -> alpha * headOtros + (1f - alpha) * zsDistRatio
            hasHead -> headOtros
            hasZs -> zsDistRatio
            else -> 1f
        }

        val distractorWins = hasZs &&
            distractorTextIndices.isNotEmpty() &&
            zsDistMaxCos > zsChkMaxCos + 0.025f

        return SingleScore(
            checklistScores = combined,
            otrosScore = otrosScore,
            distractorWins = distractorWins,
        )
    }

    companion object {
        const val OTROS_SLUG = "__otros__"
        const val MAX_MULTI_ORGAN_PHOTOS = 4
        const val DEFAULT_LOGIT_SCALE = 40.0f
        private const val EPSILON = 1e-7

        fun softmax(logits: FloatArray): FloatArray {
            if (logits.isEmpty()) return FloatArray(0)
            var maxVal = logits[0]
            for (i in 1 until logits.size) {
                maxVal = max(maxVal, logits[i])
            }
            var sum = 0.0
            val exps = DoubleArray(logits.size)
            for (i in logits.indices) {
                val e = exp((logits[i] - maxVal).toDouble())
                exps[i] = e
                sum += e
            }
            return FloatArray(logits.size) { i -> (exps[i] / sum).toFloat() }
        }
    }
}
