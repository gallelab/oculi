package org.gallelab.oculi.download

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.gallelab.oculi.data.ManifestFileEntry
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

data class DownloadProgress(
    val fileId: String,
    val bytesDownloaded: Long,
    val totalBytes: Long,
)

class ChecksumMismatchException(
    val fileId: String,
    val expectedSha256: String,
    val actualSha256: String,
) : IOException("SHA-256 mismatch for $fileId: expected=$expectedSha256 actual=$actualSha256")

class HttpDownloadException(
    val code: Int,
    override val message: String,
) : IOException(message)

interface ModelSource {
    suspend fun downloadFile(
        entry: ManifestFileEntry,
        destinationFile: File,
        onProgress: (DownloadProgress) -> Unit = {},
    ): File
}

/**
 * Downloads immutable, commit-SHA-pinned artifacts from Hugging Face Hub using:
 * - Fresh `/resolve/<revision>/<path>` request on every attempt/resume (never caches redirect URLs)
 * - HTTP `Range` resume against `<destination>.part`
 * - Streaming SHA-256 verification (and full-file SHA-256 verification when resuming)
 * - Atomic `.part` -> final rename inside `noBackupFilesDir`
 */
class HuggingFaceSource(
    private val client: OkHttpClient = defaultClient(),
    private val baseUrl: String = DEFAULT_HF_BASE_URL,
) : ModelSource {

    fun buildResolveUrl(entry: ManifestFileEntry): String {
        val cleanBase = baseUrl.trimEnd('/')
        val cleanRepo = entry.hfRepo.trim('/')
        val cleanRev = entry.revision.trim('/')
        val cleanPath = entry.path.trimStart('/')
        return "$cleanBase/$cleanRepo/resolve/$cleanRev/$cleanPath"
    }

    override suspend fun downloadFile(
        entry: ManifestFileEntry,
        destinationFile: File,
        onProgress: (DownloadProgress) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        destinationFile.parentFile?.mkdirs()

        // Fast-path: already verified on disk
        if (destinationFile.exists() &&
            destinationFile.length() == entry.sizeBytes &&
            computeFileSha256(destinationFile).equals(entry.sha256, ignoreCase = true)
        ) {
            onProgress(DownloadProgress(entry.id, entry.sizeBytes, entry.sizeBytes))
            return@withContext destinationFile
        }

        val partFile = File(destinationFile.parentFile, "${destinationFile.name}.part")
        var existingBytes = if (partFile.exists()) partFile.length() else 0L
        if (existingBytes > entry.sizeBytes && entry.sizeBytes > 0L) {
            partFile.delete()
            existingBytes = 0L
        }

        // If .part already has all expected bytes, verify checksum directly before making a request
        if (existingBytes > 0L && existingBytes == entry.sizeBytes) {
            val actualSha = computeFileSha256(partFile)
            if (actualSha.equals(entry.sha256, ignoreCase = true)) {
                atomicMove(partFile, destinationFile)
                onProgress(DownloadProgress(entry.id, entry.sizeBytes, entry.sizeBytes))
                return@withContext destinationFile
            } else {
                partFile.delete()
                existingBytes = 0L
            }
        }

        // Always build a fresh /resolve/<revision>/<path> URL on every resume attempt
        val resolveUrl = buildResolveUrl(entry)
        val requestBuilder = Request.Builder()
            .url(resolveUrl)
            .header("User-Agent", "Oculi-Android/0.1")

        if (existingBytes > 0L) {
            requestBuilder.header("Range", "bytes=$existingBytes-")
        }

        val response = client.newCall(requestBuilder.build()).execute()
        response.use { resp ->
            val code = resp.code
            if (code == 416 && existingBytes == entry.sizeBytes && entry.sizeBytes > 0L) {
                val actualSha = computeFileSha256(partFile)
                if (!actualSha.equals(entry.sha256, ignoreCase = true)) {
                    partFile.delete()
                    throw ChecksumMismatchException(entry.id, entry.sha256, actualSha)
                }
                atomicMove(partFile, destinationFile)
                onProgress(DownloadProgress(entry.id, entry.sizeBytes, entry.sizeBytes))
                return@withContext destinationFile
            }

            if (code != 200 && code != 206) {
                throw HttpDownloadException(code, "HTTP $code downloading ${entry.id} from $resolveUrl")
            }

            val append = (code == 206 && existingBytes > 0L)
            val startingOffset = if (append) existingBytes else 0L
            val body = resp.body ?: throw IOException("Empty HTTP body for ${entry.id}")
            val expectedTotal = if (entry.sizeBytes > 0L) entry.sizeBytes else {
                val contentLen = body.contentLength()
                if (contentLen > 0L) startingOffset + contentLen else -1L
            }

            val digest = MessageDigest.getInstance("SHA-256")
            if (append) {
                // Feed existing bytes into streaming digest so we still verify full-file SHA-256 in one pass
                feedFileToDigest(partFile, digest)
            } else if (partFile.exists()) {
                partFile.delete()
            }

            var written = startingOffset
            onProgress(DownloadProgress(entry.id, written, expectedTotal))

            body.byteStream().use { input ->
                FileOutputStream(partFile, append).use { output ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    var lastReportBytes = written
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        written += read
                        if (written - lastReportBytes >= PROGRESS_STEP_BYTES) {
                            lastReportBytes = written
                            onProgress(DownloadProgress(entry.id, written, expectedTotal))
                        }
                    }
                    output.fd.sync()
                }
            }

            onProgress(DownloadProgress(entry.id, written, expectedTotal))

            val actualSha = digest.digest().toHexString()
            if (!actualSha.equals(entry.sha256, ignoreCase = true)) {
                partFile.delete()
                throw ChecksumMismatchException(entry.id, entry.sha256, actualSha)
            }

            if (entry.sizeBytes > 0L && partFile.length() != entry.sizeBytes) {
                partFile.delete()
                throw IOException(
                    "Size mismatch for ${entry.id}: expected=${entry.sizeBytes} actual=${partFile.length()}"
                )
            }

            atomicMove(partFile, destinationFile)
            destinationFile
        }
    }

    private fun feedFileToDigest(file: File, digest: MessageDigest) {
        val buf = ByteArray(BUFFER_SIZE)
        FileInputStream(file).use { fis ->
            while (true) {
                val read = fis.read(buf)
                if (read == -1) break
                digest.update(buf, 0, read)
            }
        }
    }

    private fun atomicMove(src: File, dst: File) {
        try {
            Files.move(
                src.toPath(),
                dst.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (_: Exception) {
            Files.move(src.toPath(), dst.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    companion object {
        const val DEFAULT_HF_BASE_URL = "https://huggingface.co"
        private const val BUFFER_SIZE = 64 * 1024
        private const val PROGRESS_STEP_BYTES = 256 * 1024L

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .followRedirects(true)
            .followSslRedirects(true)
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()

        fun computeFileSha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            val buf = ByteArray(BUFFER_SIZE)
            FileInputStream(file).use { fis ->
                while (true) {
                    val read = fis.read(buf)
                    if (read == -1) break
                    digest.update(buf, 0, read)
                }
            }
            return digest.digest().toHexString()
        }

        private fun ByteArray.toHexString(): String =
            joinToString(separator = "") { "%02x".format(it) }
    }
}
