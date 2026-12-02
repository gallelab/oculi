package org.gallelab.oculi.audio

import android.content.ContentResolver
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class DecodedAudio(
    val samples: FloatArray,
    val sampleRateHz: Int,
)

/**
 * Decodes `.wav` (pure PCM/float) and `.mp3`/`.m4a`/`.ogg` (via Android MediaExtractor + MediaCodec)
 * into mono float waveforms capped to 60 seconds to stay well within 4 GB RAM budgets.
 */
object AudioFileDecoder {
    private const val MAX_SECONDS = 60

    fun decodeFromUri(
        resolver: ContentResolver,
        uri: Uri,
        mimeOrExtHint: String = "",
    ): DecodedAudio {
        val rawBytes = resolver.openInputStream(uri)?.use { it.readBytes() }
            ?: error("No se pudo abrir el archivo de audio")
        val isWav = mimeOrExtHint.contains("wav", ignoreCase = true) ||
            (rawBytes.size >= 12 &&
                String(rawBytes, 0, 4, Charsets.US_ASCII) == "RIFF" &&
                String(rawBytes, 8, 4, Charsets.US_ASCII) == "WAVE")
        if (isWav) {
            return decodeWavBytes(rawBytes)
        }
        return decodeCompressedWithMediaCodec(resolver, uri)
    }

    fun decodeWavStream(stream: InputStream): DecodedAudio =
        decodeWavBytes(stream.readBytes())

    fun decodeWavBytes(bytes: ByteArray): DecodedAudio {
        require(bytes.size >= 44) { "Archivo WAV demasiado corto" }
        require(String(bytes, 0, 4, Charsets.US_ASCII) == "RIFF") { "Encabezado RIFF inválido" }
        require(String(bytes, 8, 4, Charsets.US_ASCII) == "WAVE") { "Encabezado WAVE inválido" }

        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        var pos = 12
        var audioFormat = 1
        var channels = 1
        var sampleRate = 48_000
        var bitsPerSample = 16
        var dataOffset = -1
        var dataSize = 0

        while (pos + 8 <= bytes.size) {
            val chunkId = String(bytes, pos, 4, Charsets.US_ASCII)
            val chunkSize = buf.getInt(pos + 4)
            val bodyStart = pos + 8
            if (chunkId == "fmt " && bodyStart + 16 <= bytes.size) {
                audioFormat = buf.getShort(bodyStart).toInt() and 0xFFFF
                channels = buf.getShort(bodyStart + 2).toInt() and 0xFFFF
                sampleRate = buf.getInt(bodyStart + 4)
                bitsPerSample = buf.getShort(bodyStart + 14).toInt() and 0xFFFF
            } else if (chunkId == "data") {
                dataOffset = bodyStart
                dataSize = minOf(chunkSize, bytes.size - bodyStart)
                break
            }
            pos = bodyStart + chunkSize + (chunkSize and 1)
        }
        require(dataOffset >= 0 && dataSize > 0) { "No se encontró el bloque de datos en el WAV" }

        val bytesPerSample = (bitsPerSample / 8).coerceAtLeast(1)
        val frameBytes = bytesPerSample * channels.coerceAtLeast(1)
        val maxFrames = sampleRate * MAX_SECONDS
        val totalFrames = minOf(dataSize / frameBytes, maxFrames)
        val out = FloatArray(totalFrames)

        for (i in 0 until totalFrames) {
            val fOff = dataOffset + i * frameBytes
            val sample = when {
                audioFormat == 3 && bitsPerSample == 32 -> buf.getFloat(fOff)
                bitsPerSample == 16 -> buf.getShort(fOff) / 32768.0f
                bitsPerSample == 24 -> {
                    val b0 = bytes[fOff].toInt() and 0xFF
                    val b1 = bytes[fOff + 1].toInt() and 0xFF
                    val b2 = bytes[fOff + 2].toInt()
                    val v = (b2 shl 16) or (b1 shl 8) or b0
                    v / 8388608.0f
                }
                bitsPerSample == 32 -> buf.getInt(fOff) / 2147483648.0f
                else -> ((bytes[fOff].toInt() and 0xFF) - 128) / 128.0f
            }
            out[i] = sample
        }
        return DecodedAudio(samples = out, sampleRateHz = sampleRate)
    }

    private fun decodeCompressedWithMediaCodec(
        resolver: ContentResolver,
        uri: Uri,
    ): DecodedAudio {
        val extractor = MediaExtractor()
        val pfd = resolver.openFileDescriptor(uri, "r")
            ?: error("No se pudo abrir descriptor de audio")
        try {
            extractor.setDataSource(pfd.fileDescriptor)
            var audioTrack = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrack = i
                    format = f
                    break
                }
            }
            require(audioTrack >= 0 && format != null) { "No se encontró pista de audio" }
            extractor.selectTrack(audioTrack)

            val mime = format.getString(MediaFormat.KEY_MIME)!!
            var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else {
                1
            }

            val codec = MediaCodec.createDecoderByType(mime)
            val pcmOut = ByteArrayOutputStream()
            val maxSamplesTotal = sampleRate * MAX_SECONDS * channels
            try {
                codec.configure(format, null, null, 0)
                codec.start()
                val info = MediaCodec.BufferInfo()
                var sawInputEos = false
                var sawOutputEos = false
                while (!sawOutputEos && pcmOut.size() / 2 < maxSamplesTotal) {
                    if (!sawInputEos) {
                        val inIdx = codec.dequeueInputBuffer(10_000L)
                        if (inIdx >= 0) {
                            val inBuf = codec.getInputBuffer(inIdx)!!
                            val sampleSize = extractor.readSampleData(inBuf, 0)
                            if (sampleSize < 0) {
                                codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                sawInputEos = true
                            } else {
                                codec.queueInputBuffer(inIdx, 0, sampleSize, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }
                    val outIdx = codec.dequeueOutputBuffer(info, 10_000L)
                    if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        val newFmt = codec.outputFormat
                        if (newFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            sampleRate = newFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        }
                        if (newFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            channels = newFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        }
                    } else if (outIdx >= 0) {
                        val outBuf = codec.getOutputBuffer(outIdx)!!
                        val chunk = ByteArray(info.size)
                        outBuf.position(info.offset)
                        outBuf.get(chunk)
                        pcmOut.write(chunk)
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            sawOutputEos = true
                        }
                    }
                }
            } finally {
                codec.stop()
                codec.release()
            }

            val pcmBytes = pcmOut.toByteArray()
            val shortBuf = ByteBuffer.wrap(pcmBytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
            val frameCount = (shortBuf.remaining() / channels.coerceAtLeast(1))
                .coerceAtMost(sampleRate * MAX_SECONDS)
            val mono = FloatArray(frameCount)
            for (i in 0 until frameCount) {
                var sum = 0f
                for (c in 0 until channels) {
                    sum += shortBuf.get() / 32768.0f
                }
                mono[i] = sum / channels.coerceAtLeast(1)
            }
            return DecodedAudio(samples = mono, sampleRateHz = sampleRate)
        } finally {
            extractor.release()
            pfd.close()
        }
    }
}
