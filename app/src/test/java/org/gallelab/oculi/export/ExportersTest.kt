package org.gallelab.oculi.export

import org.gallelab.oculi.data.ChecklistEntry
import org.gallelab.oculi.data.TaxonGroup
import org.gallelab.oculi.data.collection.SightingEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.time.ZoneOffset

class ExportersTest {
    private val defaultSchema = EBirdSchemaConfig(
        headerIncludedInExport = false,
        maxFileBytes = 1_000_000,
        defaultProtocol = "Incidental",
        defaultComment = "ID asistida por IA (Oculi)",
        columns = listOf(
            "Common Name", "Genus", "Species", "Number", "Species Comments",
            "Location Name", "Latitude", "Longitude", "Date", "Start Time",
            "State/Province", "Country Code", "Protocol", "Number of Observers",
            "Duration", "All observations reported?", "Effort Distance Miles",
            "Effort area acres", "Submission Comments",
        ),
    )

    private val sampleBird = SightingEntity(
        id = 1L,
        slug = "chlorochrysa-nitidissima",
        scientificName = "Chlorochrysa nitidissima",
        commonNameEs = "Tangara Multicolor",
        commonNameEn = "Multicolored Tanager",
        taxonGroup = "birds",
        count = 2,
        latitude = 3.512345,
        longitude = -76.612345,
        locationName = "Km 18, Cali",
        observedAtEpochMs = 1_764_600_000_000L,
        modality = "photo",
        confidence = 0.91f,
        tierUsed = "pro",
        notes = "Pareja en dosel",
    )

    private val sampleFrog = SightingEntity(
        id = 2L,
        slug = "andinobates-bombetes",
        scientificName = "Andinobates bombetes",
        commonNameEs = "Rana Venenosa del Cauca",
        commonNameEn = "Cauca Poison Frog",
        taxonGroup = "frogs",
        count = 1,
        latitude = 3.510000,
        longitude = -76.620000,
        locationName = "Dagua",
        observedAtEpochMs = 1_764_600_000_000L,
        modality = "audio",
        confidence = 0.85f,
        tierUsed = "basic",
    )

    @Test
    fun `ebird export is headerless, 19 columns, filters birds only, and uses Incidental`() {
        val exporter = EBirdCsvExporter(schemaProvider = { defaultSchema }, zoneId = ZoneOffset.UTC)
        val chunks = exporter.buildCsvChunks(listOf(sampleBird, sampleFrog))
        assertEquals(1, chunks.size)

        val lines = chunks.first().trimEnd('\n').lines()
        assertEquals(1, lines.size)
        assertFalse(lines.first().startsWith("Common Name,"))

        val cols = org.gallelab.oculi.data.ChecklistCsvParser.splitCsvLine(lines.first())
        assertEquals(19, cols.size)
        assertEquals("Multicolored Tanager", cols[0])
        assertEquals("Chlorochrysa", cols[1])
        assertEquals("nitidissima", cols[2])
        assertEquals("2", cols[3])
        assertTrue(cols[4].contains("ID asistida por IA (Oculi)"))
        assertEquals("Km 18, Cali", cols[5])
        assertEquals("CO-VAC", cols[10])
        assertEquals("CO", cols[11])
        assertEquals("Incidental", cols[12])
        assertEquals("ID asistida por IA (Oculi)", cols[18])
    }

    @Test
    fun `ebird export splits chunks to stay under max_file_bytes`() {
        val smallSchema = defaultSchema.copy(maxFileBytes = 1024)
        val exporter = EBirdCsvExporter(schemaProvider = { smallSchema }, zoneId = ZoneOffset.UTC)
        val manyBirds = (1..20).map { idx ->
            sampleBird.copy(
                id = idx.toLong(),
                notes = "Observacion numero $idx con comentario largo para probar el limite",
            )
        }
        val outDir: File = Files.createTempDirectory("ebird-test").toFile()
        try {
            val res = exporter.exportToDirectory(manyBirds, outDir)
            assertTrue(res.files.size > 1)
            assertEquals(20, res.recordCount)
            res.files.forEach { f ->
                assertTrue("File ${f.name} exceeded 1024 bytes: ${f.length()}", f.length() <= 1024L)
            }
        } finally {
            outDir.deleteRecursively()
        }
    }

    @Test
    fun `darwin core export excludes birds by default and formats Animalia and Plantae`() {
        val tree = sampleFrog.copy(
            id = 3L,
            slug = "handroanthus-chrysanthus",
            scientificName = "Handroanthus chrysanthus",
            commonNameEs = "Guayacán Amarillo",
            commonNameEn = "Yellow Poui",
            taxonGroup = "trees",
        )
        val exporter = DarwinCoreCsvExporter()
        val csv = exporter.buildCsv(
            sightings = listOf(sampleBird, sampleFrog, tree),
            checklistBySlug = mapOf(
                "handroanthus-chrysanthus" to ChecklistEntry(
                    slug = "handroanthus-chrysanthus",
                    scientificName = "Handroanthus chrysanthus",
                    rank = "species",
                    commonNameEs = "Guayacán Amarillo",
                    commonNameEn = "Yellow Poui",
                    taxonGroup = TaxonGroup.TREES,
                    habitatTags = listOf("urbano"),
                    ebirdCode = "",
                    gbifKey = "",
                    perchLabel = "",
                    occurrenceEvidence = "",
                    status = "ok",
                ),
            ),
        )
        val lines = csv.trimEnd('\n').lines()
        assertEquals(3, lines.size) // header + frog + tree (bird excluded)
        assertTrue(lines[0].startsWith("occurrenceID,basisOfRecord,scientificName"))
        assertTrue(lines[1].contains("Andinobates bombetes"))
        assertTrue(lines[1].contains("Animalia"))
        assertTrue(lines[2].contains("Handroanthus chrysanthus"))
        assertTrue(lines[2].contains("Plantae"))
    }
}
