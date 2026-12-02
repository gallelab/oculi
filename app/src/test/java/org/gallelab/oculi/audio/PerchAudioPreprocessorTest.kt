package org.gallelab.oculi.audio

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

class PerchAudioPreprocessorTest {

    @Serializable
    private data class GoldenAudio(
        @SerialName("perch_window_first32") val first32: List<Float> = emptyList(),
        @SerialName("perch_window_mid32") val mid32: List<Float> = emptyList(),
        @SerialName("perch_window_peak") val peak: Float = 0.25f,
    )

    @Serializable
    private data class GoldenRoot(
        val audio: GoldenAudio = GoldenAudio(),
    )

    private fun resolveAsset(relPath: String): File {
        val candidates = listOf(
            File("src/main/assets/$relPath"),
            File("app/src/main/assets/$relPath"),
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("Could not locate asset $relPath from ${File(".").absolutePath}")
    }

    @Test
    fun goldenAudio_48kTo32k_matchesPythonDspWithin1e3() {
        val wavFile = resolveAsset("golden/golden_audio_48k.wav")
        val jsonFile = resolveAsset("golden/golden_expected.json")

        val expected = Json { ignoreUnknownKeys = true }
            .decodeFromString(GoldenRoot.serializer(), jsonFile.readText(Charsets.UTF_8))
            .audio

        val decoded = AudioFileDecoder.decodeWavBytes(wavFile.readBytes())
        assertEquals(48_000, decoded.sampleRateHz)

        val windows = PerchAudioPreprocessor.preprocess(decoded.samples, decoded.sampleRateHz)
        assertTrue("Expected at least 1 Perch window", windows.isNotEmpty())
        val w0 = windows.first()
        assertEquals(PerchAudioPreprocessor.PERCH_WINDOW_SAMPLES, w0.size)

        var maxFirstDiff = 0f
        for (i in expected.first32.indices) {
            val d = abs(w0[i] - expected.first32[i])
            if (d > maxFirstDiff) maxFirstDiff = d
        }
        assertTrue("first32 maxDiff=$maxFirstDiff >= 1e-3", maxFirstDiff < 1e-3f)

        var maxMidDiff = 0f
        for (i in expected.mid32.indices) {
            val d = abs(w0[80_000 + i] - expected.mid32[i])
            if (d > maxMidDiff) maxMidDiff = d
        }
        assertTrue("mid32 maxDiff=$maxMidDiff >= 1e-3", maxMidDiff < 1e-3f)

        val peak = w0.maxOf { abs(it) }
        assertTrue("Expected peak ~0.25, got $peak", abs(peak - expected.peak) < 1e-4f)
    }

    @Test
    fun computeSpectrumBands_detectsTonePeak() {
        val sr = 32_000
        val samples = FloatArray(2048) { i ->
            kotlin.math.sin(2.0 * kotlin.math.PI * 4000.0 * i / sr).toFloat()
        }
        val (bands, peakKhz) = PerchAudioPreprocessor.computeSpectrumBands(samples, sr)
        assertEquals(20, bands.size)
        assertTrue("Expected peak near 4 kHz, got $peakKhz", peakKhz in 3.0f..5.0f)
    }
}
