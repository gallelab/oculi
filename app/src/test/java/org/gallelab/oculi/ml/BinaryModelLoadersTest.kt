package org.gallelab.oculi.ml

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.sqrt

class BinaryModelLoadersTest {

    @Test
    fun parseProtopnetHead_ocphV2_computesExactMaxPoolLogits() {
        val numClasses = 2
        val protosPerClass = 2
        val dim = 4
        val logitScale = 2.5f

        val buf = ByteBuffer.allocate(16 + (numClasses * protosPerClass * dim + numClasses) * 4)
            .order(ByteOrder.LITTLE_ENDIAN)
        buf.put("OCPH".toByteArray(Charsets.US_ASCII))
        buf.putShort(2)
        buf.putShort(numClasses.toShort())
        buf.putShort(protosPerClass.toShort())
        buf.putShort(dim.toShort())
        buf.putFloat(logitScale)

        // Class 0 prototypes: [1,0,0,0], [0,1,0,0]
        val protos = floatArrayOf(
            1f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f,
            // Class 1 prototypes: [0,0,1,0], [0,0,0,1]
            0f, 0f, 1f, 0f,
            0f, 0f, 0f, 1f,
        )
        for (v in protos) buf.putFloat(v)

        // Biases: [0.5, -0.5]
        buf.putFloat(0.5f)
        buf.putFloat(-0.5f)

        val head = BinaryModelLoaders.parseProtopnetHead(buf.array())
        assertEquals(numClasses, head.numClasses)
        assertEquals(protosPerClass, head.protosPerClass)
        assertEquals(dim, head.dim)
        assertEquals(logitScale, head.logitScale, 1e-6f)

        // Unnormalized embedding [3, 4, 0, 0] -> L2 normalized [0.6, 0.8, 0, 0]
        // Class 0 max dot = 0.8 -> logit = 0.5 + 0.8 * 2.5 = 2.5
        // Class 1 max dot = 0.0 -> logit = -0.5 + 0.0 * 2.5 = -0.5
        val logits = BinaryModelLoaders.computeProtopnetLogits(
            embedding = floatArrayOf(3f, 4f, 0f, 0f),
            head = head,
        )
        assertEquals(2, logits.size)
        assertTrue(abs(logits[0] - 2.5f) < 1e-5f)
        assertTrue(abs(logits[1] - (-0.5f)) < 1e-5f)
    }

    @Test
    fun parseAudioProbes_ocapV1_roundTrip() {
        val count = 2
        val dim = 3
        val buf = ByteBuffer.allocate(12 + count * dim * 4).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("OCAP".toByteArray(Charsets.US_ASCII))
        buf.putInt(count)
        buf.putInt(dim)
        val matrix = floatArrayOf(
            1f, 0f, 0f,
            0f, 1f, 0f,
        )
        for (v in matrix) buf.putFloat(v)

        val metaJson = """
            {
              "count": 2,
              "dim": 3,
              "items": [
                {"id": "boana-pugnax", "taxon_group": "frogs", "is_noise": false},
                {"id": "noise:rain", "taxon_group": "noise", "is_noise": true}
              ]
            }
        """.trimIndent()

        val probes = BinaryModelLoaders.parseAudioProbes(buf.array(), metaJson)
        assertEquals(2, probes.count)
        assertEquals(3, probes.dim)
        assertEquals("boana-pugnax", probes.items[0].id)
        assertFalse(probes.items[0].isNoise)
        assertTrue(probes.items[1].isNoise)
    }

    @Test
    fun parsePerchMapMeta_parsesColombiaEntries() {
        val raw = """
            {
              "version": 1,
              "num_classes": 2,
              "entries": [
                {
                  "slug": "rupicola-peruvianus",
                  "scientific_name": "Rupicola peruvianus",
                  "rank": 0,
                  "taxon_group": "birds",
                  "sound_supported": true,
                  "perch_indices": [101, 102]
                },
                {
                  "slug": "dendrobates-truncatus",
                  "scientific_name": "Dendrobates truncatus",
                  "rank": 1,
                  "taxon_group": "frogs",
                  "sound_supported": false,
                  "perch_indices": []
                }
              ]
            }
        """.trimIndent()
        val meta = BinaryModelLoaders.parsePerchMapMeta(raw)
        assertEquals(2, meta.entries.size)
        assertEquals(listOf(101, 102), meta.entries[0].perchIndices)
        assertTrue(meta.entries[0].soundSupported)
        assertFalse(meta.entries[1].soundSupported)
    }
}
