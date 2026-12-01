package org.gallelab.oculi.ml

import org.gallelab.oculi.data.ChecklistEntry
import org.gallelab.oculi.data.GroupThreshold
import org.gallelab.oculi.data.TaxonGroup
import org.gallelab.oculi.data.ThresholdsConfig
import org.gallelab.oculi.data.TierThresholds
import org.gallelab.oculi.download.ModelTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class VisionClassifierTest {

    private val checklist = listOf(
        ChecklistEntry(
            slug = "handroanthus-chrysanthus",
            scientificName = "Handroanthus chrysanthus",
            rank = "species",
            commonNameEs = "Guayacán amarillo",
            commonNameEn = "Golden Trumpet Tree",
            taxonGroup = TaxonGroup.TREES,
            habitatTags = listOf("cali_urbano"),
            ebirdCode = "",
            gbifKey = "1",
            perchLabel = "",
            occurrenceEvidence = "",
            status = "proposed",
        ),
        ChecklistEntry(
            slug = "cecropia",
            scientificName = "Cecropia",
            rank = "genus",
            commonNameEs = "Yarumo",
            commonNameEn = "Cecropia",
            taxonGroup = TaxonGroup.TREES,
            habitatTags = listOf("km18"),
            ebirdCode = "",
            gbifKey = "2",
            perchLabel = "",
            occurrenceEvidence = "",
            status = "proposed",
        ),
        ChecklistEntry(
            slug = "rare-orchid",
            scientificName = "Cattleya quadricolor",
            rank = "species",
            commonNameEs = "Azucena del Valle",
            commonNameEn = "Valley Cattleya",
            taxonGroup = TaxonGroup.TREES,
            habitatTags = listOf("farallones"),
            ebirdCode = "",
            gbifKey = "3",
            perchLabel = "",
            occurrenceEvidence = "",
            status = "proposed",
        ),
    )

    private val thresholds = ThresholdsConfig(
        defaults = GroupThreshold(threshold = 0.65f, margin = 0.15f),
        tiers = mapOf(
            "basic" to TierThresholds(
                vision = mapOf("trees" to GroupThreshold(threshold = 0.65f, margin = 0.15f))
            )
        ),
    )

    @Test
    fun parsesOcvhAndOcteBinaryFormatsCorrectly() {
        // Build OCVH: 2 classes x 3 dim
        val ocvhBuf = ByteBuffer.allocate(20 + 2 * 3 * 2 + 2 * 4).order(ByteOrder.LITTLE_ENDIAN)
        ocvhBuf.put("OCVH".toByteArray(Charsets.US_ASCII))
        ocvhBuf.putShort(1) // version
        ocvhBuf.putShort(0) // proj
        ocvhBuf.putShort(2) // numClasses
        ocvhBuf.putShort(3) // dim
        ocvhBuf.putFloat(1.25f) // temperature
        ocvhBuf.putFloat(0.70f) // blend_alpha_head
        val w = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f)
        w.forEach { ocvhBuf.putShort(HalfFloat.fromFloat(it)) }
        ocvhBuf.putFloat(0.1f)
        ocvhBuf.putFloat(-0.2f)

        val headMeta = """
            {
              "class_slugs": ["handroanthus-chrysanthus", "__otros__"],
              "zero_shot_only_slugs": ["rare-orchid"]
            }
        """.trimIndent()

        val parsedHead = BinaryModelLoaders.parseVisionHead(ocvhBuf.array(), headMeta)
        assertEquals(2, parsedHead.numClasses)
        assertEquals(3, parsedHead.dim)
        assertEquals(1.25f, parsedHead.temperature, 1e-4f)
        assertEquals(0.70f, parsedHead.blendAlphaHead, 1e-4f)
        assertEquals(1.0f, parsedHead.weights[0], 1e-3f)
        assertEquals(-0.2f, parsedHead.bias[1], 1e-4f)
        assertTrue("rare-orchid" in parsedHead.zeroShotOnlySlugs)

        // Build OCTE: 2 entries x 3 dim
        val octeBuf = ByteBuffer.allocate(12 + 2 * 3 * 2).order(ByteOrder.LITTLE_ENDIAN)
        octeBuf.put("OCTE".toByteArray(Charsets.US_ASCII))
        octeBuf.putShort(1) // version
        octeBuf.putInt(2)   // n
        octeBuf.putShort(3) // d
        floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f).forEach { octeBuf.putShort(HalfFloat.fromFloat(it)) }

        val textMeta = """
            {
              "entries": [
                {"id": "handroanthus-chrysanthus", "kind": "checklist"},
                {"id": "generic:0", "kind": "generic_distractor"}
              ]
            }
        """.trimIndent()
        val parsedText = BinaryModelLoaders.parseTextEmbeddings(octeBuf.array(), textMeta)
        assertEquals(2, parsedText.count)
        assertEquals(3, parsedText.dim)
        assertEquals(1.0f, parsedText.matrix[5], 1e-3f)
    }

    @Test
    fun zeroShotOnlyTaxonAndGenusFlagAndDistractorGate() {
        val text = TextEmbeddingsData(
            count = 4,
            dim = 4,
            matrix = floatArrayOf(
                1f, 0f, 0f, 0f, // handroanthus-chrysanthus
                0f, 1f, 0f, 0f, // cecropia (genus)
                0f, 0f, 1f, 0f, // rare-orchid (zero-shot only)
                0f, 0f, 0f, 1f, // distractor
            ),
            entries = listOf(
                TextEmbeddingEntry("handroanthus-chrysanthus", "checklist"),
                TextEmbeddingEntry("cecropia", "checklist"),
                TextEmbeddingEntry("rare-orchid", "checklist"),
                TextEmbeddingEntry("generic:0", "generic_distractor"),
            ),
        )
        val head = VisionHeadData(
            featureSource = VisionFeatureSource.PROJ,
            numClasses = 3,
            dim = 4,
            temperature = 1.0f,
            blendAlphaHead = 0.65f,
            weights = floatArrayOf(
                4f, 0f, 0f, 0f, // handroanthus
                0f, 4f, 0f, 0f, // cecropia
                0f, 0f, 0f, 4f, // __otros__
            ),
            bias = floatArrayOf(0f, 0f, 0f),
            classSlugs = listOf("handroanthus-chrysanthus", "cecropia", "__otros__"),
            zeroShotOnlySlugs = setOf("rare-orchid"),
        )

        val classifier = VisionClassifier(
            tier = ModelTier.BASIC,
            checklist = checklist,
            head = head,
            textEmbeddings = text,
            thresholds = thresholds,
        )

        // 1. Genus-level match (Cecropia)
        val genusRes = classifier.classifySingle(PhotoObservation(floatArrayOf(0f, 1f, 0f, 0f)))
        assertEquals(PredictionStatus.CONFIDENT, genusRes.status)
        assertEquals("cecropia", genusRes.top1?.slug)
        assertTrue("Expected genus flag true", genusRes.top1?.isGenusLevel == true)

        // 2. Zero-shot only (<5 images) rare taxon still matches via zero-shot fallback
        val rareRes = classifier.classifySingle(PhotoObservation(floatArrayOf(0f, 0f, 1f, 0f)))
        assertEquals("rare-orchid", rareRes.top1?.slug)
        assertTrue(rareRes.top1?.isZeroShotOnly == true)

        // 3. Distractor / open-set rejection
        val otrosRes = classifier.classifySingle(PhotoObservation(floatArrayOf(0f, 0f, 0f, 1f)))
        assertEquals(PredictionStatus.OUT_OF_SCOPE, otrosRes.status)
        assertTrue(otrosRes.distractorRejected)
    }

    @Test
    fun multiOrganLogProbFusionBoostsAmbiguousSinglePhotosToConfident() {
        val text = TextEmbeddingsData(
            count = 3,
            dim = 3,
            matrix = floatArrayOf(
                1f, 0f, 0f, // handroanthus
                0f, 1f, 0f, // cecropia
                0f, 0f, 1f, // rare-orchid
            ),
            entries = listOf(
                TextEmbeddingEntry("handroanthus-chrysanthus", "checklist"),
                TextEmbeddingEntry("cecropia", "checklist"),
                TextEmbeddingEntry("rare-orchid", "checklist"),
            ),
        )
        // Use modest logit scale so a single noisy photo is uncertain (~0.45)
        val classifier = VisionClassifier(
            tier = ModelTier.BASIC,
            checklist = checklist,
            head = null,
            textEmbeddings = text,
            thresholds = thresholds,
            logitScale = 3.0f,
        )

        // Single slightly ambiguous leaf photo -> UNCERTAIN
        val leafObs = PhotoObservation(floatArrayOf(0.55f, 0.35f, 0.20f), organ = PlantOrgan.LEAF)
        val singleRes = classifier.classifySingle(leafObs)
        assertEquals(PredictionStatus.UNCERTAIN, singleRes.status)
        assertFalse(singleRes.isMultiOrganFused)

        // Fuse 3 organ photos (leaf + flower + bark) all leaning toward handroanthus -> CONFIDENT
        val flowerObs = PhotoObservation(floatArrayOf(0.60f, 0.30f, 0.20f), organ = PlantOrgan.FLOWER)
        val barkObs = PhotoObservation(floatArrayOf(0.52f, 0.32f, 0.25f), organ = PlantOrgan.BARK)
        val fusedRes = classifier.classifyMultiPhoto(listOf(leafObs, flowerObs, barkObs))

        assertEquals(PredictionStatus.CONFIDENT, fusedRes.status)
        assertEquals("handroanthus-chrysanthus", fusedRes.top1?.slug)
        assertTrue(fusedRes.isMultiOrganFused)
        assertEquals(3, fusedRes.photoCount)
        assertTrue("Fused score should exceed single-photo score", fusedRes.top1!!.score > singleRes.top1!!.score)
    }
}
