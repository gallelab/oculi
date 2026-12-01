package org.gallelab.oculi.data

import org.gallelab.oculi.download.ModelTier
import org.gallelab.oculi.download.TierRecommender
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FichaAndChecklistTest {

    @Test
    fun fichaParserGatesBorradorAndStripsTodoComments() {
        val md = """
            ---
            slug: handroanthus-chrysanthus
            status: borrador
            sources: []
            reviewed_by: ""
            ---

            ## Identificación

            <!-- TODO: Redactar rasgos diagnósticos -->

            ## Floración/fructificación

            <!-- TODO: Indicar épocas -->
        """.trimIndent()

        val ficha = FichaParser.parse("handroanthus-chrysanthus", md)
        assertEquals(FichaStatus.DRAFT, ficha.status)
        assertTrue(ficha.isGated)
        assertEquals(2, ficha.sections.size)
        assertEquals("", ficha.sections[0].body)
    }

    @Test
    fun fichaParserAllowsVerifiedContentAndSources() {
        val md = """
            ---
            slug: chlorochrysa-nitidissima
            status: verificada
            sources:
              - "Ayerbe Quiñones (2019)"
              - "eBird Valle del Cauca"
            reviewed_by: "Equipo Oculi"
            ---

            ## Identificación

            Tángara pequeña de bosque nublado con cabeza amarilla y dorso azul verdoso.
        """.trimIndent()

        val ficha = FichaParser.parse("chlorochrysa-nitidissima", md)
        assertEquals(FichaStatus.VERIFIED, ficha.status)
        assertFalse(ficha.isGated)
        assertEquals("Equipo Oculi", ficha.reviewedBy)
        assertEquals(2, ficha.sources.size)
        assertTrue(ficha.sections.first().body.contains("bosque nublado"))
    }

    @Test
    fun missingFichaIsGated() {
        val missing = FichaParser.missing("unknown-slug")
        assertEquals(FichaStatus.MISSING, missing.status)
        assertTrue(missing.isGated)
    }

    @Test
    fun checklistCsvParserHandlesGenusRankAndHabitats() {
        val csv = """
            slug,scientific_name,rank,common_name_es,common_name_en,taxon_group,habitat_tags,ebird_code,gbif_key,perch_label,occurrence_evidence,status
            cecropia,Cecropia,genus,Yarumo,Cecropia,trees,cali_urbano;km18,,2984476,,inat_rg=100,proposed
        """.trimIndent()

        val entries = ChecklistCsvParser.parse(csv)
        assertEquals(1, entries.size)
        assertTrue(entries[0].isGenusLevel)
        assertTrue(entries[0].isPlantOrTree)
        assertEquals(listOf("cali_urbano", "km18"), entries[0].habitatTags)
    }

    @Test
    fun tierRecommenderRespectsRamBenchmarkAndManifestAvailability() {
        val noPro = TierRecommender.evaluate(
            totalRamBytes = 12_000_000_000L,
            microBenchmarkMs = 40L,
            proAvailableInManifest = false,
        )
        assertEquals(ModelTier.BASIC, noPro.recommendedTier)

        val highEnd = TierRecommender.evaluate(
            totalRamBytes = 8_000_000_000L,
            microBenchmarkMs = 60L,
            proAvailableInManifest = true,
        )
        assertEquals(ModelTier.PRO, highEnd.recommendedTier)

        val lowRam = TierRecommender.evaluate(
            totalRamBytes = 4_000_000_000L,
            microBenchmarkMs = 50L,
            proAvailableInManifest = true,
        )
        assertEquals(ModelTier.BASIC, lowRam.recommendedTier)
    }
}
