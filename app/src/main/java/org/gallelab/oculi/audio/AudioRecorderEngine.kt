package org.gallelab.oculi.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Live microphone recorder using `UNPROCESSED` preferred (fallback `VOICE_RECOGNITION`, then `MIC`)
 * with a bounded 30-second ring buffer for 4 GB RAM safety.
 */
class AudioRecorderEngine {
    private var recordJob: Job? = null
    private var activeRecord: AudioRecord? = null
    private val lock = Any()
    private var ringBuffer = FloatArray(0)
    private var writePos = 0
    private var totalWritten = 0
    var sampleRateHz: Int = 48_000
        private set

    @SuppressLint("MissingPermission")
    fun start(
        scope: CoroutineScope,
        onChunk: (latestWindow: FloatArray, sampleRate: Int, totalSeconds: Int) -> Unit,
        onError: (String) -> Unit,
    ) {
        stop()

        val sources = listOf(
            MediaRecorder.AudioSource.UNPROCESSED,
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.MIC,
        )
        val rates = listOf(48_000, 32_000)

        var chosenRecord: AudioRecord? = null
        var chosenRate = 48_000
        var chosenBufSize = 0

        outer@ for (rate in rates) {
            val minBuf = AudioRecord.getMinBufferSize(
                rate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            )
            if (minBuf <= 0) continue
            val bufSize = maxOf(minBuf * 2, rate / 2)
            for (src in sources) {
                val rec = runCatching {
                    AudioRecord(
                        src,
                        rate,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        bufSize,
                    )
                }.getOrNull()
                if (rec != null && rec.state == AudioRecord.STATE_INITIALIZED) {
                    chosenRecord = rec
                    chosenRate = rate
                    chosenBufSize = bufSize
                    break@outer
                } else {
                    rec?.release()
                }
            }
        }

        val recorder = chosenRecord
        if (recorder == null) {
            onError("No se pudo inicializar el micrófono en este dispositivo.")
            return
        }

        sampleRateHz = chosenRate
        synchronized(lock) {
            ringBuffer = FloatArray(chosenRate * 30) // 30s bounded cap
            writePos = 0
            totalWritten = 0
        }
        activeRecord = recorder
        recorder.startRecording()

        recordJob = scope.launch(Dispatchers.IO) {
            val readBuf = ShortArray(chosenBufSize / 2)
            var lastNotifySamples = 0
            try {
                while (isActive && recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    val n = recorder.read(readBuf, 0, readBuf.size)
                    if (n > 0) {
                        synchronized(lock) {
                            for (i in 0 until n) {
                                ringBuffer[writePos] = readBuf[i] / 32768.0f
                                writePos = (writePos + 1) % ringBuffer.size
                                totalWritten++
                            }
                        }
                        if (totalWritten - lastNotifySamples >= chosenRate / 4) {
                            lastNotifySamples = totalWritten
                            val snapshot = snapshotLatestLocked(minOf(totalWritten, chosenRate * 5))
                            onChunk(snapshot, chosenRate, totalWritten / chosenRate)
                        }
                    }
                }
            } finally {
                runCatching { recorder.stop() }
                runCatching { recorder.release() }
            }
        }
    }

    fun snapshotLatestSeconds(seconds: Int = 5): FloatArray =
        snapshotLatestLocked(sampleRateHz * seconds)

    private fun snapshotLatestLocked(maxSamples: Int): FloatArray = synchronized(lock) {
        if (ringBuffer.isEmpty() || totalWritten == 0) return FloatArray(0)
        val count = minOf(maxSamples, minOf(totalWritten, ringBuffer.size))
        val out = FloatArray(count)
        val start = (writePos - count + ringBuffer.size) % ringBuffer.size
        for (i in 0 until count) {
            out[i] = ringBuffer[(start + i) % ringBuffer.size]
        }
        out
    }

    fun stop() {
        recordJob?.cancel()
        recordJob = null
        runCatching { activeRecord?.stop() }
        runCatching { activeRecord?.release() }
        activeRecord = null
    }
}
