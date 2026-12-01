package org.gallelab.oculi.qa

import org.gallelab.oculi.data.ChecklistEntry
import org.gallelab.oculi.data.FichaParser
import org.gallelab.oculi.data.TaxonGroup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IntentRouterTest {
    private val checklist = listOf(
        ChecklistEntry(
            slug = "andinobates-bombetes",
            scientificName = "Andinobates bombetes",
            rank = "species",
            commonNameEs = "Rana Venenosa del Cauca",
            commonNameEn = "Cauca Poison Frog",
            taxonGroup = TaxonGroup.FROGS,
            habitatTags = listOf("bosque"),
            ebirdCode = "",
            gbifKey = "",
            perchLabel = "",
            occurrenceEvidence = "",
            status = "ok",
        ),
        ChecklistEntry(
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
        ChecklistEntry(
            slug = "draft-species",
            scientificName = "Draftus exemplus",
            rank = "species",
            commonNameEs = "Especie Borrador",
            commonNameEn = "Draft Species",
            taxonGroup = TaxonGroup.INSECTS,
            habitatTags = emptyList(),
            ebirdCode = "",
            gbifKey = "",
            perchLabel = "",
            occurrenceEvidence = "",
            status = "ok",
        ),
    )

    private val frogMd = """
        ---
        slug: andinobates-bombetes
        status: revision
        ---
        ## Identificación
        Ranita venenosa diminuta de cuerpo negro brillante.
        ## Canto/sonido
        Zumbido agudo y corto emitido durante el día.
        ## Hábitat en el Valle
        Bosques nublados de Dagua y Km 18 entre 1.500 y 2.100 m.
        ## Seguridad
        Rana venenosa con alcaloides tóxicos en la piel. No tocar ni manipular bajo ninguna circunstancia.
    """.trimIndent()

    private val treeMd = """
        ---
        slug: handroanthus-chrysanthus
        status: verificada
        ---
        ## Identificación
        Árbol con hojas digitadas de 5 folíolos y flores amarillo oro.
        ## Floración/fructificación
        Floración sincronizada entre febrero-abril y agosto-octubre en Cali.
        ## Seguridad
        No es tóxica ni urticante al contacto.
    """.trimIndent()

    private val draftMd = """
        ---
        slug: draft-species
        status: borrador
        ---
        ## Seguridad
        TODO: confirmar toxicidad.
    """.trimIndent()

    private val router = IntentRouter(checklist) { slug ->
        when (slug) {
            "andinobates-bombetes" -> FichaParser.parse(slug, frogMd)
            "handroanthus-chrysanthus" -> FichaParser.parse(slug, treeMd)
            "draft-species" -> FichaParser.parse(slug, draftMd)
            else -> FichaParser.missing(slug)
        }
    }

    @Test
    fun `safety query returns Seguridad verbatim for confirmed ficha`() {
        val resp = router.route("¿Esta rana venenosa del Cauca es tóxica si la toco?")
        assertEquals(QaIntent.SAFETY, resp.intent)
        assertEquals("andinobates-bombetes", resp.matchedSlug)
        assertFalse(resp.isSafetyFallback)
        assertEquals(
            "Rana venenosa con alcaloides tóxicos en la piel. No tocar ni manipular bajo ninguna circunstancia.",
            resp.answer,
        )
    }

    @Test
    fun `safety query returns exact fallback for borrador or missing ficha`() {
        val resp = router.route("Is Draft Species poisonous?", activeSlug = "draft-species")
        assertEquals(QaIntent.SAFETY, resp.intent)
        assertEquals(QaLanguage.EN, resp.language)
        assertTrue(resp.isSafetyFallback)
        assertEquals(IntentRouter.UNCONFIRMED_FALLBACK, resp.answer)
    }

    @Test
    fun `phenology query matches Floracion y fructificacion`() {
        val resp = router.route("¿En qué mes florece el Guayacán Amarillo?")
        assertEquals(QaIntent.PHENOLOGY, resp.intent)
        assertEquals("handroanthus-chrysanthus", resp.matchedSlug)
        assertTrue(resp.answer.contains("febrero-abril"))
    }

    @Test
    fun `english habitat query uses activeSlug when species not named`() {
        val resp = router.route("Where does it live?", activeSlug = "andinobates-bombetes")
        assertEquals(QaIntent.HABITAT_ELEVATION, resp.intent)
        assertEquals(QaLanguage.EN, resp.language)
        assertTrue(resp.answer.contains("Km 18"))
    }
}
