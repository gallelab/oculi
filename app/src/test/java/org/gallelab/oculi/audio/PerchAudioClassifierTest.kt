package org.gallelab.oculi.audio

import kotlinx.coroutines.test.runTest
import org.gallelab.oculi.data.ChecklistEntry
import org.gallelab.oculi.data.TaxonGroup
import org.gallelab.oculi.data.ThresholdsConfig
import org.gallelab.oculi.download.ModelTier
import org.gallelab.oculi.ml.AudioProbesData
import org.gallelab.oculi.ml.ExecutionProviderMode
import org.gallelab.oculi.ml.ModelManager
import org.gallelab.oculi.ml.OrtSessionHandle
import org.gallelab.oculi.ml.PerchMapEntry
import org.gallelab.oculi.ml.PerchMapMeta
import org.gallelab.oculi.ml.ProtopnetHeadData
import org.gallelab.oculi.ml.SessionConfig
import org.gallelab.oculi.ml.SessionFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PerchAudioClassifierTest {

    private class FakePerchSession(
        override val config: SessionConfig,
        private val outputsPerCall: List<Map<String, FloatArray>>,
    ) : OrtSessionHandle {
        private var callIdx = 0
        override var isClosed: Boolean = false
            private set
        override val outputNames: Set<String> = setOf("embedding", "spatial_embedding", "label")

        override fun runFloatTensor(
            inputName: String,
            data: FloatArray,
            shape: LongArray,
        ): Map<String, FloatArray> {
            val res = outputsPerCall[callIdx.coerceAtMost(outputsPerCall.lastIndex)]
            callIdx++
            return res
        }

        override fun close() {
            isClosed = true
        }
    }

    private val checklist = listOf(
        ChecklistEntry(
            slug = "rupicola-peruvianus",
            scientificName = "Rupicola peruvianus",
            rank = "species",
            commonNameEs = "Gallito de las rocas",
            commonNameEn = "Andean Cock-of-the-rock",
            taxonGroup = TaxonGroup.BIRDS,
            habitatTags = listOf("cloud_forest"),
            ebirdCode = "acotrk1",
            gbifKey = "2482442",
            perchLabel = "Rupicola peruvianus",
            occurrenceEvidence = "ebird",
            status = "confirmed",
        ),
        ChecklistEntry(
            slug = "boana-pugnax",
            scientificName = "Boana pugnax",
            rank = "species",
            commonNameEs = "Rana platanera",
            commonNameEn = "Chirping Treefrog",
            taxonGroup = TaxonGroup.FROGS,
            habitatTags = listOf("wetland"),
            ebirdCode = "",
            gbifKey = "2428741",
            perchLabel = "",
            occurrenceEvidence = "gbif",
            status = "confirmed",
        ),
    )

    private val mapMeta = PerchMapMeta(
        schemaVersion = 1,
        perchTotalClasses = 10,
        entries = listOf(
            PerchMapEntry(
                slug = "rupicola-peruvianus",
                scientificName = "Rupicola peruvianus",
                rank = "species",
                taxonGroup = "birds",
                soundSupported = true,
                perchIndices = listOf(2),
            ),
            PerchMapEntry(
                slug = "boana-pugnax",
                scientificName = "Boana pugnax",
                rank = "species",
                taxonGroup = "frogs",
                soundSupported = false,
                perchIndices = emptyList(),
            ),
        ),
    )

    @Test
    fun basicTier_usesProtopnetHeadAndMaxWindowAggregation() = runTest {
        // 16*4 = 64 spatial cells * dim=2 = 128 floats per window
        val spWeak = FloatArray(128) { i -> if (i % 2 == 0) 0.2f else 0.9f }
        val spStrong = FloatArray(128) { i -> if (i % 2 == 0) 1.0f else 0.0f }
        val fakeOutputs = listOf(
            mapOf("embedding" to floatArrayOf(0.5f, 0.5f), "spatial_embedding" to spWeak),
            mapOf("embedding" to floatArrayOf(1.0f, 0.0f), "spatial_embedding" to spStrong),
        )
        val mm = ModelManager(
            ownDispatcher = false,
            sessionFactory = object : SessionFactory {
                override fun open(config: SessionConfig): OrtSessionHandle =
                    FakePerchSession(config, fakeOutputs)
            },
        )
        val head = ProtopnetHeadData(
            numClasses = 2,
            numPrototypes = 1,
            dim = 2,
            l2NormEps = 1e-6f,
            protoWeights = floatArrayOf(6.0f, 6.0f),
            bias = floatArrayOf(0f, 0f),
            prototypes = floatArrayOf(
                1f, 0f, // class 0
                0f, 1f, // class 1
            ),
            originalPerchIndices = shortArrayOf(2, 3),
            isNonAnimalEvent = booleanArrayOf(false, false),
        )
        val classifier = PerchAudioClassifier(
            tier = ModelTier.BASIC,
            modelManager = mm,
            modelPath = "fake.onnx",
            epMode = ExecutionProviderMode.CPU,
            checklist = checklist,
            perchMapMeta = mapMeta,
            protopnetHead = head,
            audioProbes = null,
            thresholds = ThresholdsConfig(),
        )
        val res = classifier.classifyWindows(listOf(FloatArray(160_000), FloatArray(160_000)))
        assertTrue(res.topCandidates.isNotEmpty())
        assertEquals("rupicola-peruvianus", res.topCandidates.first().slug)
        assertTrue(res.topCandidates.first().score > 0.9f)
    }

    @Test
    fun proTier_appliesColombiaGeomaskAndFailsOverToProbesForFrogs() = runTest {
        // Global Perch logit index 0 is huge (12.0) but NOT in Colombia perchIndices ([2]).
        // Index 2 has logit 4.0 -> after geomask, rupicola-peruvianus wins.
        // Embedding matches frog probe strongly.
        val logits = FloatArray(10) { -5f }.apply {
            this[0] = 12.0f
            this[2] = 4.0f
        }
        val mm = ModelManager(
            ownDispatcher = false,
            sessionFactory = object : SessionFactory {
                override fun open(config: SessionConfig): OrtSessionHandle =
                    FakePerchSession(
                        config,
                        listOf(mapOf("embedding" to floatArrayOf(0f, 1f), "label" to logits)),
                    )
            },
        )
        val probes = AudioProbesData(
            numClasses = 1,
            dim = 2,
            temperature = 0.1f,
            weights = floatArrayOf(0f, 1f),
            bias = floatArrayOf(0f),
            classSlugs = listOf("boana-pugnax"),
        )
        val classifier = PerchAudioClassifier(
            tier = ModelTier.PRO,
            modelManager = mm,
            modelPath = "fake_pro.onnx",
            epMode = ExecutionProviderMode.CPU,
            checklist = checklist,
            perchMapMeta = mapMeta,
            protopnetHead = null,
            audioProbes = probes,
            thresholds = ThresholdsConfig(),
        )
        val res = classifier.classifyWindows(listOf(FloatArray(160_000)))
        val slugs = res.topCandidates.map { it.slug }
        assertTrue("Expected rupicola-peruvianus from geomasked logits", "rupicola-peruvianus" in slugs)
        val frog = res.topCandidates.firstOrNull { it.slug == "boana-pugnax" }
        assertTrue("Expected frog probe match", frog != null)
        assertFalse(frog!!.soundSupported)
    }
}
