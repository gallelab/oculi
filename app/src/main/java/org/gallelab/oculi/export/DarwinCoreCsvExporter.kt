package org.gallelab.oculi.export

import org.gallelab.oculi.data.ChecklistEntry
import org.gallelab.oculi.data.TaxonGroup
import org.gallelab.oculi.data.collection.SightingEntity
import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Exports non-bird sightings (frogs, insects, trees/plants) in standard Darwin Core (DwC) CSV format.
 */
class DarwinCoreCsvExporter {

    fun buildCsv(
        sightings: List<SightingEntity>,
        checklistBySlug: Map<String, ChecklistEntry> = emptyMap(),
        includeBirds: Boolean = false,
    ): String {
        val filtered = if (includeBirds) {
            sightings
        } else {
            sightings.filterNot { it.taxonGroup.equals(TaxonGroup.BIRDS.key, ignoreCase = true) }
        }
        if (filtered.isEmpty()) return ""

        val sb = StringBuilder()
        sb.append(DWC_COLUMNS.joinToString(",") { EBirdCsvExporter.csvEscape(it) }).append('\n')

        for (s in filtered) {
            val entry = checklistBySlug[s.slug]
            val sciName = entry?.scientificName?.takeIf { it.isNotBlank() } ?: s.scientificName
            val rank = entry?.rank?.takeIf { it.isNotBlank() } ?: "species"
            val kingdom = when (TaxonGroup.fromKey(s.taxonGroup)) {
                TaxonGroup.TREES -> "Plantae"
                TaxonGroup.BIRDS, TaxonGroup.FROGS, TaxonGroup.INSECTS -> "Animalia"
                TaxonGroup.UNKNOWN -> ""
            }
            val vernacular = s.commonNameEs.ifBlank { s.commonNameEn }
            val eventDate = DateTimeFormatter.ISO_INSTANT
                .withZone(ZoneOffset.UTC)
                .format(Instant.ofEpochMilli(s.observedAtEpochMs))
            val basis = if (s.modality.equals("manual", ignoreCase = true)) {
                "HumanObservation"
            } else {
                "MachineObservation"
            }
            val remarks = buildString {
                append("ID asistida por IA (Oculi) | modality=${s.modality} | tier=${s.tierUsed}")
                if (s.notes.isNotBlank()) {
                    append(" | ")
                    append(s.notes.trim())
                }
            }

            val row = listOf(
                "oculi:${s.id}:${s.slug}",
                basis,
                sciName,
                vernacular,
                kingdom,
                rank,
                s.count.coerceAtLeast(1).toString(),
                eventDate,
                s.latitude?.let { String.format(Locale.US, "%.6f", it) }.orEmpty(),
                s.longitude?.let { String.format(Locale.US, "%.6f", it) }.orEmpty(),
                s.locationName.ifBlank { "Valle del Cauca" },
                "CO",
                "Valle del Cauca",
                "Oculi (AI-assisted)",
                remarks,
            )
            sb.append(row.joinToString(",") { EBirdCsvExporter.csvEscape(it) }).append('\n')
        }
        return sb.toString()
    }

    fun exportToFile(
        sightings: List<SightingEntity>,
        outFile: File,
        checklistBySlug: Map<String, ChecklistEntry> = emptyMap(),
        includeBirds: Boolean = false,
    ): ExportResult {
        val csv = buildCsv(sightings, checklistBySlug, includeBirds)
        if (csv.isEmpty()) return ExportResult(emptyList(), 0)
        outFile.parentFile?.mkdirs()
        outFile.writeText(csv, Charsets.UTF_8)
        val count = if (includeBirds) {
            sightings.size
        } else {
            sightings.count { !it.taxonGroup.equals(TaxonGroup.BIRDS.key, ignoreCase = true) }
        }
        return ExportResult(files = listOf(outFile), recordCount = count)
    }

    companion object {
        val DWC_COLUMNS = listOf(
            "occurrenceID",
            "basisOfRecord",
            "scientificName",
            "vernacularName",
            "kingdom",
            "taxonRank",
            "individualCount",
            "eventDate",
            "decimalLatitude",
            "decimalLongitude",
            "locality",
            "countryCode",
            "stateProvince",
            "identifiedBy",
            "occurrenceRemarks",
        )
    }
}
