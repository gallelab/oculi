package org.gallelab.oculi.download

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.gallelab.oculi.data.ManifestFileEntry
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest

class HuggingFaceSourceTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    @Test
    fun downloadsAndAtomicallyRenamesWithSha256Verification() = runTest {
        val payload = ByteArray(1024) { (it % 251).toByte() }
        val expectedSha = sha256(payload)
        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(payload)))

        val source = HuggingFaceSource(baseUrl = server.url("/").toString())
        val entry = ManifestFileEntry(
            id = "vision_head_basic",
            tier = "basic",
            hfRepo = "gallelab/oculi-models",
            revision = "0123456789abcdef0123456789abcdef01234567",
            path = "basic/vision_head_basic.bin",
            sizeBytes = payload.size.toLong(),
            sha256 = expectedSha,
        )
        val dest = File(tempFolder.root, "basic/vision_head_basic.bin")
        val result = source.downloadFile(entry, dest)

        assertTrue(result.exists())
        assertFalse(File(dest.parentFile, "${dest.name}.part").exists())
        assertArrayEquals(payload, result.readBytes())

        val req = server.takeRequest()
        assertEquals(
            "/gallelab/oculi-models/resolve/0123456789abcdef0123456789abcdef01234567/basic/vision_head_basic.bin",
            req.path,
        )
    }

    @Test
    fun resumesFromExistingPartUsingHttpRangeOnFreshResolveUrl() = runTest {
        val payload = ByteArray(2048) { ((it * 7) % 256).toByte() }
        val split = 700
        val expectedSha = sha256(payload)

        val dest = File(tempFolder.root, "basic/model.onnx")
        dest.parentFile?.mkdirs()
        val part = File(dest.parentFile, "${dest.name}.part")
        part.writeBytes(payload.copyOfRange(0, split))

        val remainder = payload.copyOfRange(split, payload.size)
        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .setHeader("Content-Range", "bytes $split-${payload.size - 1}/${payload.size}")
                .setBody(Buffer().write(remainder))
        )

        val source = HuggingFaceSource(baseUrl = server.url("/").toString())
        val entry = ManifestFileEntry(
            id = "vision_backbone_basic",
            tier = "basic",
            hfRepo = "gallelab/oculi-models",
            revision = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
            path = "basic/model.onnx",
            sizeBytes = payload.size.toLong(),
            sha256 = expectedSha,
        )

        val result = source.downloadFile(entry, dest)
        assertArrayEquals(payload, result.readBytes())
        assertFalse(part.exists())

        val req = server.takeRequest()
        assertEquals("bytes=$split-", req.getHeader("Range"))
        assertEquals(
            "/gallelab/oculi-models/resolve/aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa/basic/model.onnx",
            req.path,
        )
    }

    @Test
    fun deletesCorruptPartOnSha256Mismatch() = runTest {
        val payload = "corrupt-bytes".toByteArray()
        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(payload)))

        val source = HuggingFaceSource(baseUrl = server.url("/").toString())
        val entry = ManifestFileEntry(
            id = "bad_file",
            tier = "basic",
            hfRepo = "gallelab/oculi-models",
            revision = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
            path = "basic/bad.bin",
            sizeBytes = payload.size.toLong(),
            sha256 = "0".repeat(64),
        )
        val dest = File(tempFolder.root, "basic/bad.bin")

        var caught = false
        try {
            source.downloadFile(entry, dest)
        } catch (_: ChecksumMismatchException) {
            caught = true
        }
        assertTrue("Expected ChecksumMismatchException", caught)
        assertFalse(dest.exists())
        assertFalse(File(dest.parentFile, "${dest.name}.part").exists())
    }
}
