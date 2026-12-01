package org.gallelab.oculi.map

import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.util.zip.GZIPInputStream

/**
 * Extracts `map_style_assets.tar.gz` (OFL Noto Sans glyphs, light/night sprites, and styles)
 * into `noBackupFilesDir/map_assets/` using pure stdlib GZIP + POSIX tar parsing.
 */
object MapStyleAssetsExtractor {
    private const val MARKER_FILE = ".extracted_ok"

    fun ensureExtracted(tarGzFile: File, targetDir: File): Boolean {
        val marker = File(targetDir, MARKER_FILE)
        if (marker.exists() && targetDir.listFiles()?.isNotEmpty() == true) {
            return true
        }
        if (!tarGzFile.exists()) return false

        targetDir.mkdirs()
        val canonicalRoot = targetDir.canonicalPath
        GZIPInputStream(BufferedInputStream(FileInputStream(tarGzFile))).use { gzis ->
            val header = ByteArray(512)
            while (true) {
                val read = readFully(gzis, header)
                if (read < 512) break
                if (header.all { it == 0.toByte() }) break

                val name = parseNullTerminatedString(header, 0, 100)
                val sizeStr = parseNullTerminatedString(header, 124, 12).trim()
                val size = if (sizeStr.isEmpty()) 0L else sizeStr.toLong(8)
                val typeFlag = header[156].toInt().toChar()

                val cleanName = name.trimStart('/').removePrefix("./")
                val outFile = File(targetDir, cleanName)
                val isSafe = outFile.canonicalPath.startsWith(canonicalRoot)

                if (cleanName.isNotEmpty() && isSafe) {
                    if (typeFlag == '5' || cleanName.endsWith("/")) {
                        outFile.mkdirs()
                    } else if (typeFlag == '0' || typeFlag == '\u0000') {
                        outFile.parentFile?.mkdirs()
                        outFile.outputStream().use { out ->
                            copyExactBytes(gzis, out, size)
                        }
                    } else {
                        skipExactBytes(gzis, size)
                    }
                } else {
                    skipExactBytes(gzis, size)
                }

                val pad = ((512L - (size % 512L)) % 512L)
                if (pad > 0) skipExactBytes(gzis, pad)
            }
        }
        marker.writeText("ok\n", Charsets.UTF_8)
        return true
    }

    private fun parseNullTerminatedString(buf: ByteArray, offset: Int, len: Int): String {
        var end = offset
        val limit = offset + len
        while (end < limit && buf[end] != 0.toByte()) end++
        return String(buf, offset, end - offset, Charsets.UTF_8)
    }

    private fun readFully(input: GZIPInputStream, dst: ByteArray): Int {
        var total = 0
        while (total < dst.size) {
            val n = input.read(dst, total, dst.size - total)
            if (n <= 0) break
            total += n
        }
        return total
    }

    private fun copyExactBytes(input: GZIPInputStream, out: java.io.OutputStream, count: Long) {
        val buf = ByteArray(8192)
        var remaining = count
        while (remaining > 0) {
            val toRead = minOf(buf.size.toLong(), remaining).toInt()
            val n = input.read(buf, 0, toRead)
            if (n <= 0) break
            out.write(buf, 0, n)
            remaining -= n
        }
    }

    private fun skipExactBytes(input: GZIPInputStream, count: Long) {
        val buf = ByteArray(4096)
        var remaining = count
        while (remaining > 0) {
            val toRead = minOf(buf.size.toLong(), remaining).toInt()
            val n = input.read(buf, 0, toRead)
            if (n <= 0) break
            remaining -= n
        }
    }
}
