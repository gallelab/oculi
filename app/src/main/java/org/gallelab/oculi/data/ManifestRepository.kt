package org.gallelab.oculi.data

import android.content.res.AssetManager
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.gallelab.oculi.download.ModelTier

@Serializable
data class ManifestFileEntry(
    val id: String,
    val pack: String = "core",
    val tier: String,
    val hfRepo: String,
    val revision: String,
    val path: String,
    val sizeBytes: Long,
    val sha256: String,
    val license: String = "",
) {
    fun matchesTier(selectedTier: ModelTier): Boolean {
        val normalized = tier.lowercase()
        return normalized == "shared" || normalized == selectedTier.id
    }
}

@Serializable
data class ModelsManifest(
    val schemaVersion: Int = 2,
    val generatedAtUtc: String = "",
    val hfRepo: String = "gallelab/oculi-models",
    val proTierAvailable: Boolean = false,
    val basicPackTotalBytes: Long = 0L,
    val proPackTotalBytes: Long = 0L,
    val files: List<ManifestFileEntry> = emptyList(),
) {
    fun filesForTier(tier: ModelTier): List<ManifestFileEntry> =
        files.filter { it.matchesTier(tier) }

    fun findById(id: String): ManifestFileEntry? =
        files.firstOrNull { it.id == id }
}

sealed interface ManifestLoadResult {
    data class Loaded(val manifest: ModelsManifest) : ManifestLoadResult
    data class Missing(val reason: String) : ManifestLoadResult
    data class Error(val message: String) : ManifestLoadResult
}

@Serializable
data class GroupThreshold(
    val threshold: Float = 0.65f,
    val margin: Float = 0.10f,
)

@Serializable
data class TierThresholds(
    val vision: Map<String, GroupThreshold> = emptyMap(),
    val audio: Map<String, GroupThreshold> = emptyMap(),
)

@Serializable
data class ThresholdsConfig(
    val schemaVersion: Int = 2,
    val defaults: GroupThreshold = GroupThreshold(),
    val tiers: Map<String, TierThresholds> = emptyMap(),
) {
    fun visionThreshold(tier: ModelTier, group: TaxonGroup): GroupThreshold {
        val tierMap = tiers[tier.id]?.vision ?: return defaults
        return tierMap[group.key] ?: tierMap["all"] ?: defaults
    }

    fun audioThreshold(tier: ModelTier, group: TaxonGroup): GroupThreshold {
        val tierMap = tiers[tier.id]?.audio ?: return defaults
        return tierMap[group.key] ?: tierMap["all"] ?: defaults
    }

    companion object {
        val DEFAULT = ThresholdsConfig()
    }
}

class ManifestRepository(private val assets: AssetManager) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun loadManifest(): ManifestLoadResult {
        val raw = runCatching {
            assets.open("models_manifest.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
        }.getOrNull() ?: return ManifestLoadResult.Missing("assets/models_manifest.json not bundled")

        return runCatching {
            ManifestLoadResult.Loaded(json.decodeFromString(ModelsManifest.serializer(), raw))
        }.getOrElse { ex ->
            ManifestLoadResult.Error(ex.message ?: "Failed to parse models_manifest.json")
        }
    }

    fun loadThresholds(): ThresholdsConfig {
        val raw = runCatching {
            assets.open("thresholds.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
        }.getOrNull() ?: return ThresholdsConfig.DEFAULT

        return runCatching {
            json.decodeFromString(ThresholdsConfig.serializer(), raw)
        }.getOrDefault(ThresholdsConfig.DEFAULT)
    }
}
