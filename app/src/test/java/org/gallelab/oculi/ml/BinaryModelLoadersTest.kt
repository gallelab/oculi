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
        val numPrototypes = 2
        val dim = 4
        val l2NormEps = 1e-6f

        val totalBytes = 16 +
            numClasses * numPrototypes * 4 +
            numClasses * 4 +
            numClasses * numPrototypes * dim * 2 +
            numClasses * 2 +
            numClasses
        val buf = ByteBuffer.allocate(totalBytes).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("OCPH".toByteArray(Charsets.US_ASCII))
        buf.putShort(2)
        buf.putShort(numClasses.toShort())
        buf.putShort(numPrototypes.toShort())
        buf.putShort(dim.toShort())
        buf.putFloat(l2NormEps)

        // protoWeights [numClasses, numPrototypes]
        val protoWeights = floatArrayOf(2.0f, 0.5f, 1.0f, 1.0f)
        for (w in protoWeights) buf.putFloat(w)

        // bias [numClasses]
        buf.putFloat(0.5f)
        buf.putFloat(-0.5f)

        // prototypes [numClasses, numPrototypes, dim] as IEEE 754 half-floats (1.0f = 0x3C00, 0.0f = 0x0000)
        val one: Short = 0x3C00.toShort()
        val zero: Short = 0x0000.toShort()
        val protosFp16 = shortArrayOf(
            one, zero, zero, zero, // class 0 proto 0
            zero, one, zero, zero, // class 0 proto 1
            zero, zero, one, zero, // class 1 proto 0
            zero, zero, zero, one, // class 1 proto 1
        )
        for (p in protosFp16) buf.putShort(p)

        // originalPerchIndices [numClasses]
        buf.putShort(10)
        buf.putShort(20)

        // isNonAnimalEvent [numClasses]
        buf.put(0.toByte())
        buf.put(1.toByte())

        val head = BinaryModelLoaders.parseProtopnetHead(buf.array())
        assertEquals(numClasses, head.numClasses)
        assertEquals(numPrototypes, head.numPrototypes)
        assertEquals(dim, head.dim)
        assertFalse(head.isNonAnimalEvent[0])
        assertTrue(head.isNonAnimalEvent[1])

        // spatialEmbedding [tDim=2, fDim=1, dim=4]:
        // cell 0 = [3, 4, 0, 0] -> L2 norm [0.6, 0.8, 0, 0]
        // cell 1 = [0, 0, 0, 0] -> [0, 0, 0, 0]
        // Class 0: bias 0.5 + 2.0 * 0.6 + 0.5 * 0.8 = 2.1
        // Class 1: bias -0.5 + 0 = -0.5
        val logits = BinaryModelLoaders.computeProtopnetLogits(
            spatialEmbedding = floatArrayOf(3f, 4f, 0f, 0f, 0f, 0f, 0f, 0f),
            tDim = 2,
            fDim = 1,
            head = head,
        )
        assertEquals(2, logits.size)
        assertTrue("Expected ~2.1, got ${logits[0]}", abs(logits[0] - 2.1f) < 1e-4f)
        assertTrue("Expected ~-0.5, got ${logits[1]}", abs(logits[1] - (-0.5f)) < 1e-4f)
    }

    @Test
    fun parseAudioProbes_ocapV1_roundTrip() {
        val numClasses = 2
        val dim = 3
        val temperature = 1.5f
        val buf = ByteBuffer.allocate(14 + numClasses * dim * 2 + numClasses * 4)
            .order(ByteOrder.LITTLE_ENDIAN)
        buf.put("OCAP".toByteArray(Charsets.US_ASCII))
        buf.putShort(1)
        buf.putShort(numClasses.toShort())
        buf.putShort(dim.toShort())
        buf.putFloat(temperature)
        val one: Short = 0x3C00.toShort()
        val zero: Short = 0x0000.toShort()
        val weightsFp16 = shortArrayOf(
            one, zero, zero,
            zero, one, zero,
        )
        for (v in weightsFp16) buf.putShort(v)
        buf.putFloat(0.2f)
        buf.putFloat(-0.1f)

        val metaJson = """
            {
              "schema_version": 1,
              "num_classes": 2,
              "dim": 3,
              "temperature": 1.5,
              "class_slugs": ["boana-pugnax", "__ruido_otros__"]
            }
        """.trimIndent()

        val probes = BinaryModelLoaders.parseAudioProbes(buf.array(), metaJson)
        assertEquals(2, probes.numClasses)
        assertEquals(3, probes.dim)
        assertEquals(1.5f, probes.temperature, 1e-5f)
        assertEquals(listOf("boana-pugnax", "__ruido_otros__"), probes.classSlugs)
        assertEquals(1.0f, probes.weights[0], 1e-4f)
        assertEquals(0.2f, probes.bias[0], 1e-5f)
    }

    @Test
    fun parsePerchMapMeta_parsesColombiaEntries() {
        val raw = """
            {
              "schema_version": 1,
              "perch_total_classes": 14795,
              "entries": [
                {
                  "slug": "rupicola-peruvianus",
                  "scientific_name": "Rupicola peruvianus",
                  "rank": "species",
                  "taxon_group": "birds",
                  "sound_supported": true,
                  "perch_indices": [101, 102]
                },
                {
                  "slug": "dendrobates-truncatus",
                  "scientific_name": "Dendrobates truncatus",
                  "rank": "species",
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

    @Test
    fun protopnetOnnxBuilder_encodesValidGraphProto() {
        val head = ProtopnetHeadData(
            numClasses = 2,
            numPrototypes = 2,
            dim = 4,
            l2NormEps = 1e-6f,
            protoWeights = floatArrayOf(2f, 0.5f, 1f, 1f),
            bias = floatArrayOf(0.5f, -0.5f),
            prototypes = floatArrayOf(
                1f, 0f, 0f, 0f,
                0f, 1f, 0f, 0f,
                0f, 0f, 1f, 0f,
                0f, 0f, 0f, 1f,
            ),
            originalPerchIndices = shortArrayOf(10, 20),
            isNonAnimalEvent = booleanArrayOf(false, true),
        )
        val onnx = ProtopnetOnnxBuilder.buildToBytes(head)
        assertTrue(onnx.size > 100)
        val ascii = String(onnx, Charsets.ISO_8859_1)
        assertTrue(ascii.contains("oculi"))
        assertTrue(ascii.contains("ocph_v2"))
        assertTrue(ascii.contains("Transpose"))
        assertTrue(ascii.contains("MatMul"))
        assertTrue(ascii.contains("ReduceMax"))
        assertTrue(ascii.contains("ReduceSum"))
        assertTrue(ascii.contains("prototypes"))
    }
}

