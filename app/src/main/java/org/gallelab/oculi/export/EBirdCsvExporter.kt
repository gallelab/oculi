package org.gallelab.oculi.export

import android.content.res.AssetManager
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.gallelab.oculi.data.ChecklistEntry
import org.gallelab.oculi.data.TaxonGroup
import org.gallelab.oculi.data.collection.SightingEntity
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Serializable
data class EBirdSchemaConfig(
    val format: String = "eBird Record Format (Extended)",
    @SerialName("header_included_in_export") val headerIncludedInExport: Boolean = false,
    @SerialName("max_file_bytes") val maxFileBytes: Int = 1_000_000,
    @SerialName("default_protocol") val defaultProtocol: String = "Incidental",
    @SerialName("default_comment") val defaultComment: String = "ID asistida por IA (Oculi)",
    val columns: List<String> = emptyList(),
)

data class ExportResult(
    val files: List<File>,
    val recordCount: Int,
)

/**
 * Exports bird sightings in the official headerless eBird Record Format (Extended),
 * deriving column order dynamically from `assets/ebird_record_format_columns.json`
 * and splitting files so each file stays <= `max_file_bytes` (1 MB).
 */
class EBirdCsvExporter(
    private val schemaProvider: () -> EBirdSchemaConfig,
    private val zoneId: ZoneId = ZoneId.of("America/Bogota"),
) {
    constructor(assets: AssetManager) : this(
        schemaProvider = {
            val raw = assets.open("ebird_record_format_columns.json")
                .bufferedReader(Charsets.UTF_8)
                .use { it.readText() }
            json.decodeFromString(EBirdSchemaConfig.serializer(), raw)
        },
    )

    fun buildCsvChunks(
        sightings: List<SightingEntity>,
        checklistBySlug: Map<String, ChecklistEntry> = emptyMap(),
    ): List<String> {
        val schema = schemaProvider()
        require(schema.columns.isNotEmpty()) { "eBird schema columns must not be empty" }

        val birdSightings = sightings.filter {
            it.taxonGroup.equals(TaxonGroup.BIRDS.key, ignoreCase = true)
        }
        if (birdSightings.isEmpty()) return emptyList()

        val dateFmt = DateTimeFormatter.ofPattern("MM/dd/yyyy", Locale.US).withZone(zoneId)
        val timeFmt = DateTimeFormatter.ofPattern("HH:mm", Locale.US).withZone(zoneId)

        val rows = birdSightings.map { s ->
            val entry = checklistBySlug[s.slug]
            val sciParts = (entry?.scientificName ?: s.scientificName)
                .trim()
                .split(Regex("\\s+"))
            val genus = sciParts.getOrNull(0).orEmpty()
            val species = if (sciParts.size >= 2) sciParts[1] else ""
            val commonName = entry?.commonNameEn?.takeIf { it.isNotBlank() }
                ?: s.commonNameEn.takeIf { it.isNotBlank() }
                ?: s.commonNameEs.ifBlank { s.slug }

            val instant = Instant.ofEpochMilli(s.observedAtEpochMs)
            val dateStr = dateFmt.format(instant)
            val timeStr = timeFmt.format(instant)
            val speciesComments = buildString {
                append(schema.defaultComment)
                if (s.notes.isNotBlank()) {
                    append(" | ")
                    append(s.notes.trim())
                }
            }

            val valuesByColumn = mapOf(
                "Common Name" to commonName,
                "Genus" to genus,
                "Species" to species,
                "Number" to s.count.coerceAtLeast(1).toString(),
                "Species Comments" to speciesComments,
                "Location Name" to s.locationName.ifBlank { "Valle del Cauca (Oculi)" },
                "Latitude" to (s.latitude?.let { String.format(Locale.US, "%.6f", it) } ?: ""),
                "Longitude" to (s.longitude?.let { String.format(Locale.US, "%.6f", it) } ?: ""),
                "Date" to dateStr,
                "Start Time" to timeStr,
                "State/Province" to "CO-VAC",
                "Country Code" to "CO",
                "Protocol" to schema.defaultProtocol,
                "Number of Observers" to "1",
                "Duration" to "",
                "All observations reported?" to "N",
                "Effort Distance Miles" to "",
                "Effort area acres" to "",
                "Submission Comments" to schema.defaultComment,
            )

            schema.columns.joinToString(",") { colName ->
                csvEscape(valuesByColumn[colName].orEmpty())
            }
        }

        val maxBytes = schema.maxFileBytes.coerceAtLeast(1024)
        val headerLine = if (schema.headerIncludedInExport) {
            schema.columns.joinToString(",") { csvEscape(it) } + "\n"
        } else {
            ""
        }

        val chunks = mutableListOf<String>()
        val current = StringBuilder(headerLine)
        var currentBytes = headerLine.toByteArray(Charsets.UTF_8).size

        for (row in rows) {
            val line = row + "\n"
            val lineBytes = line.toByteArray(Charsets.UTF_8).size
            if (current.length > headerLine.length && currentBytes + lineBytes > maxBytes) {
                chunks.add(current.toString())
                current.clear()
                current.append(headerLine)
                currentBytes = headerLine.toByteArray(Charsets.UTF_8).size
            }
            current.append(line)
            currentBytes += lineBytes
        }
        if (current.length > headerLine.length) {
            chunks.add(current.toString())
        }
        return chunks
    }

    fun exportToDirectory(
        sightings: List<SightingEntity>,
        outDir: File,
        checklistBySlug: Map<String, ChecklistEntry> = emptyMap(),
        filePrefix: String = "oculi_ebird",
    ): ExportResult {
        val chunks = buildCsvChunks(sightings, checklistBySlug)
        if (chunks.isEmpty()) return ExportResult(emptyList(), 0)
        outDir.mkdirs()
        val birdCount = sightings.count { it.taxonGroup.equals(TaxonGroup.BIRDS.key, ignoreCase = true) }
        val files = chunks.mapIndexed { idx, content ->
            val suffix = if (chunks.size == 1) "" else "_part${idx + 1}"
            val file = File(outDir, "${filePrefix}${suffix}.csv")
            file.writeText(content, Charsets.UTF_8)
            file
        }
        return ExportResult(files = files, recordCount = birdCount)
    }

    companion object {
        private val json = Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

        internal fun csvEscape(value: String): String {
            val sanitized = value.replace("\r\n", " ").replace('\n', ' ').replace('\r', ' ')
            return if (sanitized.contains(',') || sanitized.contains('"')) {
                "\"${sanitized.replace("\"", "\"\"")}\""
            } else {
                sanitized
            }
        }
    }
}
