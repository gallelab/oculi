package org.gallelab.oculi.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Exact Kotlin port of `scripts/audio_dsp.py` (`perch-hoplite` 32 kHz polyphase,
 * 5 s / 2.5 s hop framing, mean removal & 0.25 peak scaling).
 */
object PerchAudioPreprocessor {
    const val PERCH_SAMPLE_RATE = 32_000
    const val PERCH_WINDOW_SAMPLES = 160_000 // 5.0 s * 32,000 Hz
    const val PERCH_HOP_SAMPLES = 80_000     // 2.5 s * 32,000 Hz
    const val PERCH_TARGET_PEAK = 0.25f

    fun preprocess(waveform: FloatArray, origSr: Int): List<FloatArray> {
        val w32 = resamplePolyphase32k(waveform, origSr, PERCH_SAMPLE_RATE)
        val frames = frameAudio5s(w32)
        return frames.map { normalizePerchWindow(it) }
    }

    /**
     * Polyphase Kaiser-windowed sinc resampler matching `scipy.signal.resample_poly`.
     */
    fun resamplePolyphase32k(
        waveform: FloatArray,
        origSr: Int,
        targetSr: Int = PERCH_SAMPLE_RATE,
    ): FloatArray {
        if (waveform.isEmpty() || origSr <= 0) return FloatArray(0)
        if (origSr == targetSr) return waveform.copyOf()

        val g = gcd(origSr, targetSr)
        val up = targetSr / g
        val down = origSr / g
        val maxRate = maxOf(up, down)
        val halfLen = 10 * maxRate
        val fc = 1.0 / (2.0 * maxRate)
        val beta = 5.0
        val i0Beta = besselI0(beta)

        // Build Kaiser-windowed sinc FIR kernel of length (2 * halfLen + 1)
        val kernelLen = 2 * halfLen + 1
        val h = DoubleArray(kernelLen)
        var sum = 0.0
        for (i in 0 until kernelLen) {
            val n = i - halfLen
            val sinc = if (n == 0) {
                2.0 * fc
            } else {
                val x = PI * n * 2.0 * fc
                sin(x) / (PI * n)
            }
            val ratio = (n.toDouble() / halfLen).coerceIn(-1.0, 1.0)
            val win = besselI0(beta * sqrt((1.0 - ratio * ratio).coerceAtLeast(0.0))) / i0Beta
            val v = sinc * win * up
            h[i] = v
            sum += v
        }
        val normScale = if (sum != 0.0) up.toDouble() / sum else 1.0
        for (i in 0 until kernelLen) h[i] *= normScale

        val outLen = ((waveform.size.toLong() * up + down - 1) / down).toInt().coerceAtLeast(1)
        val out = FloatArray(outLen)
        for (m in 0 until outLen) {
            val outIdx = m * down
            // Sum over k such that 0 <= k < waveform.size and 0 <= outIdx - k*up + halfLen < kernelLen
            val kMin = floor((outIdx + halfLen - (kernelLen - 1)).toDouble() / up).toInt()
                .coerceAtLeast(0)
            val kMax = floor((outIdx + halfLen).toDouble() / up).toInt()
                .coerceAtMost(waveform.size - 1)
            var acc = 0.0
            for (k in kMin..kMax) {
                val tapIdx = outIdx - k * up + halfLen
                if (tapIdx in 0 until kernelLen) {
                    acc += waveform[k] * h[tapIdx]
                }
            }
            out[m] = acc.toFloat()
        }
        return out
    }

    fun padCenter1d(waveform: FloatArray, targetLen: Int = PERCH_WINDOW_SAMPLES): FloatArray {
        if (waveform.size >= targetLen) return waveform
        val lpad = (targetLen - waveform.size) / 2
        val out = FloatArray(targetLen)
        waveform.copyInto(out, destinationOffset = lpad)
        return out
    }

    fun frameAudio5s(
        waveform32k: FloatArray,
        frameLength: Int = PERCH_WINDOW_SAMPLES,
        hopLength: Int = PERCH_HOP_SAMPLES,
    ): List<FloatArray> {
        val padded = if (waveform32k.size < frameLength) {
            padCenter1d(waveform32k, frameLength)
        } else {
            waveform32k
        }
        val numFrames = 1 + (padded.size - frameLength) / hopLength
        val frames = ArrayList<FloatArray>(numFrames)
        for (i in 0 until numFrames) {
            val start = i * hopLength
            frames.add(padded.copyOfRange(start, start + frameLength))
        }
        return frames
    }

    fun normalizePerchWindow(
        window: FloatArray,
        targetPeak: Float = PERCH_TARGET_PEAK,
    ): FloatArray {
        if (window.isEmpty()) return FloatArray(0)
        var sum = 0.0
        for (v in window) sum += v
        val mean = (sum / window.size).toFloat()

        val out = FloatArray(window.size)
        var peak = 0f
        for (i in window.indices) {
            val centered = window[i] - mean
            out[i] = centered
            val a = abs(centered)
            if (a > peak) peak = a
        }
        if (peak > 0f) {
            val scale = targetPeak / peak
            for (i in out.indices) {
                out[i] *= scale
            }
        }
        return out
    }

    /**
     * Lightweight DFT band energy + peak frequency estimation for the live spectrogram UI.
     */
    fun computeSpectrumBands(
        samples: FloatArray,
        sampleRate: Int,
        numBands: Int = 20,
    ): Pair<FloatArray, Float> {
        if (samples.isEmpty()) return FloatArray(numBands) to 0f
        val n = minOf(512, samples.size)
        val offset = samples.size - n
        val bands = FloatArray(numBands)
        var maxMag = 0f
        var peakFreqHz = 0f
        val maxFreq = (sampleRate / 2f).coerceAtMost(12_000f)
        val minFreq = 300f

        for (b in 0 until numBands) {
            val freq = minFreq + (maxFreq - minFreq) * (b.toFloat() / (numBands - 1).coerceAtLeast(1))
            val omega = 2.0 * PI * freq / sampleRate
            var re = 0.0
            var im = 0.0
            for (i in 0 until n) {
                val w = 0.5 - 0.5 * cos(2.0 * PI * i / (n - 1).coerceAtLeast(1))
                val x = samples[offset + i] * w
                re += x * cos(omega * i)
                im -= x * sin(omega * i)
            }
            val mag = (sqrt(re * re + im * im) / n).toFloat()
            bands[b] = mag
            if (mag > maxMag) {
                maxMag = mag
                peakFreqHz = freq
            }
        }
        if (maxMag > 1e-6f) {
            for (b in bands.indices) {
                bands[b] = (bands[b] / maxMag).coerceIn(0f, 1f)
            }
        }
        return bands to (peakFreqHz / 1000f)
    }

    private fun gcd(a: Int, b: Int): Int {
        var x = abs(a)
        var y = abs(b)
        while (y != 0) {
            val t = x % y
            x = y
            y = t
        }
        return x.coerceAtLeast(1)
    }

    private fun besselI0(x: Double): Double {
        var sum = 1.0
        var term = 1.0
        val y = (x * x) / 4.0
        for (k in 1..20) {
            term *= y / (k * k)
            sum += term
            if (term < 1e-12 * sum) break
        }
        return sum
    }
}
