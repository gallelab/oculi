package org.gallelab.oculi.ml

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.gallelab.oculi.download.ModelTier
import java.io.File
import kotlin.math.exp
import kotlin.math.sqrt

@Serializable
data class PersonalPrototypeEntry(
    val id: String,
    val tier: String,
    val slug: String,
    val embedding: List<Float>,
    val photoPath: String = "",
    val createdAtEpochMs: Long = 0L,
)

@Serializable
data class PersonalPrototypeBank(
    val schemaVersion: Int = 1,
    val tier: String,
    val entries: List<PersonalPrototypeEntry> = emptyList(),
)

data class PersonalKnnMatch(
    val slug: String,
    val calibratedScore: Float,
    val maxCosine: Float,
    val sampleCount: Int,
)

/**
 * "Enséñale a Oculi" per-tier personal prototype store:
 * - Never mixes embeddings across BASIC and PRO tiers (`<tier>.json`).
 * - Computes calibrated cosine-kNN (`k = 3`, temperature-scaled) scores.
 * - Exports a portable training bundle (`data/photos/<slug>/` layout + `manifest.json`)
 *   ready to feed CI `retrain_heads`.
 */
class PersonalPrototypeStore(
    private val baseDir: File,
) {
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun loadBank(tier: ModelTier): PersonalPrototypeBank {
        val file = bankFile(tier)
        if (!file.exists()) return PersonalPrototypeBank(tier = tier.id)
        return runCatching {
            json.decodeFromString(PersonalPrototypeBank.serializer(), file.readText(Charsets.UTF_8))
        }.getOrDefault(PersonalPrototypeBank(tier = tier.id))
    }

    fun addPrototype(
        tier: ModelTier,
        slug: String,
        rawEmbedding: FloatArray,
        photoPath: String = "",
        nowEpochMs: Long = System.currentTimeMillis(),
    ): PersonalPrototypeEntry {
        val normEmb = l2Normalize(rawEmbedding)
        val existing = loadBank(tier)
        val entry = PersonalPrototypeEntry(
            id = "proto_${nowEpochMs}_${existing.entries.size}",
            tier = tier.id,
            slug = slug,
            embedding = normEmb.toList(),
            photoPath = photoPath,
            createdAtEpochMs = nowEpochMs,
        )
        val updated = existing.copy(entries = existing.entries + entry)
        val file = bankFile(tier)
        file.parentFile?.mkdirs()
        file.writeText(json.encodeToString(PersonalPrototypeBank.serializer(), updated), Charsets.UTF_8)
        return entry
    }

    /**
     * Calibrated cosine-kNN (`topK = 3`, temperature `0.12`) grouped by slug for [tier] only.
     */
    fun scoreWithKnn(
        tier: ModelTier,
        queryEmbedding: FloatArray,
        topK: Int = 3,
        temperature: Float = 0.12f,
    ): List<PersonalKnnMatch> {
        val bank = loadBank(tier)
        if (bank.entries.isEmpty()) return emptyList()

        val q = l2Normalize(queryEmbedding)
        val bySlug = mutableMapOf<String, MutableList<Float>>()

        for (entry in bank.entries) {
            if (entry.tier != tier.id || entry.embedding.size != q.size) continue
            var dot = 0f
            for (i in q.indices) {
                dot += q[i] * entry.embedding[i]
            }
            bySlug.getOrPut(entry.slug) { mutableListOf() }.add(dot)
        }
        if (bySlug.isEmpty()) return emptyList()

        val rawLogits = bySlug.mapValues { (_, sims) ->
            val topSims = sims.sortedDescending().take(topK)
            val meanSim = topSims.sum() / topSims.size.toFloat()
            meanSim to sims
        }

        val temp = temperature.coerceAtLeast(1e-3f)
        val maxVal = rawLogits.values.maxOf { it.first / temp }
        val exps = rawLogits.mapValues { (_, pair) -> exp((pair.first / temp - maxVal).toDouble()) }
        val sumExp = exps.values.sum().coerceAtLeast(1e-12)

        return rawLogits.map { (slug, pair) ->
            val maxCos = pair.second.maxOrNull() ?: 0f
            val prob = (exps[slug]!! / sumExp).toFloat()
            // Calibrate by gating low cosine similarities
            val gate = ((maxCos - 0.18f) / 0.35f).coerceIn(0f, 1f)
            PersonalKnnMatch(
                slug = slug,
                calibratedScore = (prob * gate).coerceIn(0f, 1f),
                maxCosine = maxCos,
                sampleCount = pair.second.size,
            )
        }.sortedByDescending { it.calibratedScore }
    }

    /**
     * Exports a portable training bundle under [outDir] with `manifest.json` + copied photos
     * organized as `photos/<slug>/<file>.jpg` for CI `retrain_heads`.
     */
    fun exportTrainingBundle(tier: ModelTier, outDir: File): File {
        val bank = loadBank(tier)
        outDir.mkdirs()
        for (entry in bank.entries) {
            if (entry.photoPath.isBlank()) continue
            val src = File(entry.photoPath)
            if (!src.exists()) continue
            val slugDir = File(outDir, "photos/${entry.slug}").apply { mkdirs() }
            src.copyTo(File(slugDir, src.name), overwrite = true)
        }
        val manifestFile = File(outDir, "personal_training_bundle_${tier.id}.json")
        manifestFile.writeText(
            json.encodeToString(PersonalPrototypeBank.serializer(), bank),
            Charsets.UTF_8,
        )
        return manifestFile
    }

    private fun bankFile(tier: ModelTier): File =
        File(baseDir, "personal_prototypes_${tier.id}.json")

    companion object {
        fun l2Normalize(vec: FloatArray): FloatArray {
            var sumSq = 0.0
            for (v in vec) sumSq += v * v
            val norm = sqrt(sumSq).toFloat().coerceAtLeast(1e-12f)
            return FloatArray(vec.size) { i -> vec[i] / norm }
        }
    }
}
