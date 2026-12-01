package org.gallelab.oculi.download

import android.app.ActivityManager
import android.content.Context
import kotlin.system.measureTimeMillis

data class TierRecommendation(
    val recommendedTier: ModelTier,
    val totalRamBytes: Long,
    val microBenchmarkMs: Long,
    val proAvailableInManifest: Boolean,
    val reason: String,
) {
    val totalRamGb: Double
        get() = totalRamBytes.toDouble() / (1024.0 * 1024.0 * 1024.0)
}

object TierRecommender {
    const val PRO_MIN_RAM_BYTES: Long = 7_500_000_000L // ~7.5 GB reported by Android on 8 GB devices
    const val PRO_MAX_BENCHMARK_MS: Long = 180L

    fun evaluate(
        totalRamBytes: Long,
        microBenchmarkMs: Long,
        proAvailableInManifest: Boolean,
    ): TierRecommendation {
        if (!proAvailableInManifest) {
            return TierRecommendation(
                recommendedTier = ModelTier.BASIC,
                totalRamBytes = totalRamBytes,
                microBenchmarkMs = microBenchmarkMs,
                proAvailableInManifest = false,
                reason = "PRO tier not shipped in current manifest; BASIC selected.",
            )
        }
        val meetsRam = totalRamBytes >= PRO_MIN_RAM_BYTES
        val meetsSpeed = microBenchmarkMs <= PRO_MAX_BENCHMARK_MS
        return if (meetsRam && meetsSpeed) {
            TierRecommendation(
                recommendedTier = ModelTier.PRO,
                totalRamBytes = totalRamBytes,
                microBenchmarkMs = microBenchmarkMs,
                proAvailableInManifest = true,
                reason = "Device meets >= 8 GB RAM and CPU micro-benchmark thresholds for PRO.",
            )
        } else {
            TierRecommendation(
                recommendedTier = ModelTier.BASIC,
                totalRamBytes = totalRamBytes,
                microBenchmarkMs = microBenchmarkMs,
                proAvailableInManifest = true,
                reason = "BASIC recommended for optimal RAM/latency headroom.",
            )
        }
    }

    fun evaluateDevice(
        context: Context,
        proAvailableInManifest: Boolean,
    ): TierRecommendation {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(memInfo)
        val benchMs = runCpuMicroBenchmark()
        return evaluate(
            totalRamBytes = memInfo.totalMem,
            microBenchmarkMs = benchMs,
            proAvailableInManifest = proAvailableInManifest,
        )
    }

    /**
     * Lightweight deterministic float32 GEMV micro-benchmark (approximating a 512x512 linear
     * projection pass x 16 iterations) so first-run tier selection takes < 100 ms even on
     * mid-range ARM64 phones without requiring downloaded weights.
     */
    fun runCpuMicroBenchmark(): Long {
        val dim = 512
        val mat = FloatArray(dim * dim) { ((it * 31) % 97) * 0.01f }
        val vec = FloatArray(dim) { ((it * 17) % 53) * 0.01f }
        val out = FloatArray(dim)
        var checksum = 0f
        val elapsed = measureTimeMillis {
            repeat(16) {
                for (r in 0 until dim) {
                    var sum = 0f
                    val rowOffset = r * dim
                    for (c in 0 until dim) {
                        sum += mat[rowOffset + c] * vec[c]
                    }
                    out[r] = sum
                }
                checksum += out[0]
            }
        }
        if (checksum.isNaN()) return Long.MAX_VALUE
        return elapsed
    }
}
