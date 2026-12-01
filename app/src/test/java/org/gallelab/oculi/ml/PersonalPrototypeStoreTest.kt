package org.gallelab.oculi.ml

import org.gallelab.oculi.download.ModelTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class PersonalPrototypeStoreTest {
    @Test
    fun `prototypes are isolated per tier and cosine kNN ranks matching species first`() {
        val dir = Files.createTempDirectory("proto-store-test").toFile()
        try {
            val store = PersonalPrototypeStore(dir)
            store.addPrototype(ModelTier.BASIC, "andinobates-bombetes", floatArrayOf(1f, 0f, 0f, 0f))
            store.addPrototype(ModelTier.BASIC, "handroanthus-chrysanthus", floatArrayOf(0f, 1f, 0f, 0f))
            store.addPrototype(ModelTier.PRO, "chlorochrysa-nitidissima", floatArrayOf(1f, 0f, 0f, 0f))

            val basicMatches = store.scoreWithKnn(ModelTier.BASIC, floatArrayOf(0.95f, 0.05f, 0f, 0f))
            assertEquals(2, basicMatches.size)
            assertEquals("andinobates-bombetes", basicMatches.first().slug)
            assertTrue(basicMatches.first().calibratedScore > 0.7f)

            val proMatches = store.scoreWithKnn(ModelTier.PRO, floatArrayOf(1f, 0f, 0f, 0f))
            assertEquals(1, proMatches.size)
            assertEquals("chlorochrysa-nitidissima", proMatches.first().slug)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `exportTrainingBundle writes manifest and copies labeled photos`() {
        val dir = Files.createTempDirectory("proto-bundle-test").toFile()
        val outDir = Files.createTempDirectory("proto-bundle-out").toFile()
        try {
            val photo = File(dir, "sample.jpg").apply { writeText("fake-jpg") }
            val store = PersonalPrototypeStore(dir)
            store.addPrototype(
                tier = ModelTier.BASIC,
                slug = "cecropia",
                rawEmbedding = floatArrayOf(0.5f, 0.5f, 0.5f, 0.5f),
                photoPath = photo.absolutePath,
            )
            val manifest = store.exportTrainingBundle(ModelTier.BASIC, outDir)
            assertTrue(manifest.exists())
            assertTrue(File(outDir, "photos/cecropia/sample.jpg").exists())
        } finally {
            dir.deleteRecursively()
            outDir.deleteRecursively()
        }
    }
}
