package org.gallelab.oculi.ml

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.gallelab.oculi.download.ModelTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

class ModelManagerTest {

    private class FakeSession(
        override val config: SessionConfig,
        private val liveCounter: AtomicInteger,
        private val events: MutableList<String>,
    ) : OrtSessionHandle {
        @Volatile
        override var isClosed: Boolean = false
            private set

        override val outputNames: Set<String> = setOf("embedding")

        override fun runFloatTensor(
            inputName: String,
            data: FloatArray,
            shape: LongArray,
        ): Map<String, FloatArray> {
            check(!isClosed) { "Used closed session" }
            return mapOf("embedding" to floatArrayOf(1f, 0f, 0f))
        }

        override fun close() {
            if (!isClosed) {
                isClosed = true
                liveCounter.decrementAndGet()
                events.add("close:${config.modelId}")
            }
        }
    }

    private class RecordingSessionFactory : SessionFactory {
        val liveCounter = AtomicInteger(0)
        val maxConcurrentLive = AtomicInteger(0)
        val events: MutableList<String> = Collections.synchronizedList(mutableListOf())
        val observedCpuMemArenaFlags: MutableList<Boolean> = Collections.synchronizedList(mutableListOf())

        override fun open(config: SessionConfig): OrtSessionHandle {
            observedCpuMemArenaFlags.add(config.cpuMemArenaEnabled)
            val nowLive = liveCounter.incrementAndGet()
            maxConcurrentLive.accumulateAndGet(nowLive) { prev, next -> maxOf(prev, next) }
            events.add("open:${config.modelId}")
            return FakeSession(config, liveCounter, events)
        }
    }

    @Test
    fun enforcesSingleSessionInRamAndCloseBeforeOpen() = runTest {
        val factory = RecordingSessionFactory()
        val manager = ModelManager(sessionFactory = factory, ownDispatcher = true)
        try {
            val jobs = (0 until 8).map { i ->
                async {
                    val modelId = if (i % 2 == 0) "vision_basic" else "audio_basic"
                    manager.withModel(
                        modelId = modelId,
                        tier = ModelTier.BASIC,
                        modelPath = "/tmp/$modelId.onnx",
                        epMode = ExecutionProviderMode.CPU,
                    ) { session ->
                        session.runFloatTensor("image", FloatArray(4), longArrayOf(1, 4))
                    }
                }
            }
            jobs.awaitAll()
            manager.unloadCurrent()

            assertEquals("Never more than 1 ORT session in RAM", 1, factory.maxConcurrentLive.get())
            assertEquals("Zero live sessions after unload", 0, factory.liveCounter.get())
            assertTrue("All sessions must disable CPU mem arena", factory.observedCpuMemArenaFlags.all { !it })

            // Verify every open after the first was preceded by a close
            for (idx in 1 until factory.events.size) {
                if (factory.events[idx].startsWith("open:")) {
                    assertTrue(
                        "Expected close before ${factory.events[idx]}, got ${factory.events}",
                        factory.events[idx - 1].startsWith("close:"),
                    )
                }
            }
        } finally {
            manager.close()
        }
    }

    @Test
    fun cancellationSafeLifecycleReleasesLock() = runTest {
        val factory = RecordingSessionFactory()
        val manager = ModelManager(sessionFactory = factory, ownDispatcher = true)
        try {
            val job = launch {
                manager.withModel(
                    modelId = "vision_basic",
                    tier = ModelTier.BASIC,
                    modelPath = "/tmp/vision_basic.onnx",
                ) {
                    throw CancellationException("Simulated user cancel")
                }
            }
            job.join()

            // Subsequent call must still acquire lock cleanly
            val out = manager.withModel(
                modelId = "vision_pro",
                tier = ModelTier.PRO,
                modelPath = "/tmp/vision_pro.onnx",
            ) { session ->
                assertFalse(session.isClosed)
                session.config.modelId
            }
            assertEquals("vision_pro", out)
            manager.unloadCurrent()
            assertEquals(0, manager.state.value.activeSessionsCount)
        } finally {
            manager.close()
        }
    }
}
