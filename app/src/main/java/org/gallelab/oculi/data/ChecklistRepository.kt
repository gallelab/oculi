package org.gallelab.oculi.data

import android.content.res.AssetManager

enum class TaxonGroup(val key: String) {
    BIRDS("birds"),
    FROGS("frogs"),
    INSECTS("insects"),
    TREES("trees"),
    UNKNOWN("unknown");

    companion object {
        fun fromKey(raw: String): TaxonGroup =
            entries.firstOrNull { it.key.equals(raw.trim(), ignoreCase = true) } ?: UNKNOWN
    }
}

data class ChecklistEntry(
    val slug: String,
    val scientificName: String,
    val rank: String,
    val commonNameEs: String,
    val commonNameEn: String,
    val taxonGroup: TaxonGroup,
    val habitatTags: List<String>,
    val ebirdCode: String,
    val gbifKey: String,
    val perchLabel: String,
    val occurrenceEvidence: String,
    val status: String,
) {
    val isGenusLevel: Boolean
        get() = rank.equals("genus", ignoreCase = true)

    val isPlantOrTree: Boolean
        get() = taxonGroup == TaxonGroup.TREES
}

object ChecklistCsvParser {
    fun parse(csvContent: String): List<ChecklistEntry> {
        val lines = csvContent.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toList()
        if (lines.size < 2) return emptyList()

        val header = splitCsvLine(lines.first()).mapIndexed { idx, name ->
            name.trim().lowercase() to idx
        }.toMap()

        fun col(row: List<String>, name: String): String {
            val idx = header[name] ?: return ""
            return row.getOrNull(idx)?.trim() ?: ""
        }

        return lines.drop(1).mapNotNull { line ->
            val fields = splitCsvLine(line)
            val slug = col(fields, "slug")
            if (slug.isBlank()) return@mapNotNull null
            ChecklistEntry(
                slug = slug,
                scientificName = col(fields, "scientific_name"),
                rank = col(fields, "rank").ifBlank { "species" },
                commonNameEs = col(fields, "common_name_es"),
                commonNameEn = col(fields, "common_name_en"),
                taxonGroup = TaxonGroup.fromKey(col(fields, "taxon_group")),
                habitatTags = col(fields, "habitat_tags")
                    .split(';')
                    .map { it.trim() }
                    .filter { it.isNotEmpty() },
                ebirdCode = col(fields, "ebird_code"),
                gbifKey = col(fields, "gbif_key"),
                perchLabel = col(fields, "perch_label"),
                occurrenceEvidence = col(fields, "occurrence_evidence"),
                status = col(fields, "status"),
            )
        }
    }

    internal fun splitCsvLine(line: String): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            when {
                ch == '"' -> {
                    if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                        current.append('"')
                        i++
                    } else {
                        inQuotes = !inQuotes
                    }
                }
                ch == ',' && !inQuotes -> {
                    result.add(current.toString())
                    current.clear()
                }
                else -> current.append(ch)
            }
            i++
        }
        result.add(current.toString())
        return result
    }
}

class ChecklistRepository(private val assets: AssetManager) {
    @Volatile
    private var cached: List<ChecklistEntry>? = null

    fun getAll(): List<ChecklistEntry> {
        cached?.let { return it }
        val loaded = runCatching {
            assets.open("checklist_valle.csv").bufferedReader(Charsets.UTF_8).use { reader ->
                ChecklistCsvParser.parse(reader.readText())
            }
        }.getOrDefault(emptyList())
        cached = loaded
        return loaded
    }

    fun findBySlug(slug: String): ChecklistEntry? =
        getAll().firstOrNull { it.slug == slug }
}
