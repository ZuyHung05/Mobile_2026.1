package vn.tv3.instructir.benchmark

import android.graphics.Bitmap
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.tv1.restoration.RestorationEngine
import vn.tv3.instructir.TestBitmaps
import vn.tv3.instructir.restoration.RestorationRunner

class BenchmarkRunnerTest {

    private class RecordingEngine(
        private val backend: RestorationEngine.Backend = RestorationEngine.Backend.CPU,
        private val fallbackReason: String? = null,
        private val partitionKnown: Boolean = backend == RestorationEngine.Backend.CPU,
        private val fullGpu: Boolean = false,
        private val gpuOpCount: Int = if (backend == RestorationEngine.Backend.CPU) 0 else -1,
        private val totalOpCount: Int = -1,
        private val gpuPercentage: Float = if (backend == RestorationEngine.Backend.CPU) 0f else -1f,
        private val failure: Throwable? = null,
        private val nullOutput: Boolean = false,
        private val duringRestore: (() -> Unit)? = null,
    ) : RestorationRunner.EngineHandle {
        val restoreThreads = mutableListOf<Thread>()
        var restoreCalls = 0
        var closeCount = 0
        var closedThread: Thread? = null

        override fun restore(
            bitmap: Bitmap,
            task: RestorationEngine.Task,
        ): RestorationRunner.EngineOutput {
            restoreCalls += 1
            restoreThreads += Thread.currentThread()
            duringRestore?.invoke()
            failure?.let { throw it }
            // Trả lại chính bitmap đầu vào để runner không gọi recycle() trên bitmap giả.
            return RestorationRunner.EngineOutput(
                bitmap = if (nullOutput) null else bitmap,
                backend = backend,
                fallbackReason = fallbackReason,
                partitionKnown = partitionKnown,
                fullGpu = fullGpu,
                gpuOpCount = gpuOpCount,
                totalOpCount = totalOpCount,
                gpuPercentage = gpuPercentage,
            )
        }

        override fun close() {
            closeCount += 1
            closedThread = Thread.currentThread()
        }
    }

    private fun config(
        backend: RestorationEngine.Backend = RestorationEngine.Backend.CPU,
        warmupRuns: Int = 5,
        measuredRuns: Int = 50,
        width: Int = 240,
        height: Int = 240,
    ) = BenchmarkConfig(
        backend = backend,
        task = RestorationEngine.Task.DENOISING,
        imageWidth = width,
        imageHeight = height,
        warmupRuns = warmupRuns,
        measuredRuns = measuredRuns,
    )

    @Test
    fun nullBitmap_failsWithoutCreatingEngine() = runBlocking {
        var createCalls = 0
        val runner = BenchmarkRunner(
            RestorationRunner.EngineFactory {
                createCalls += 1
                RecordingEngine()
            },
        )

        val result = runner.run(config(), null) {}

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is IllegalArgumentException)
        assertEquals(0, createCalls)
    }

    @Test
    fun engineIsCreatedOnce_runsWarmupThenMeasured_onOneThread_andClosesOnce() = runBlocking {
        val engine = RecordingEngine()
        var createCalls = 0
        var createThread: Thread? = null
        val testThread = Thread.currentThread()
        val runner = BenchmarkRunner(
            RestorationRunner.EngineFactory {
                createCalls += 1
                createThread = Thread.currentThread()
                engine
            },
        )
        val progress = mutableListOf<BenchmarkProgress>()

        val outcome = runner.run(config(), TestBitmaps.fake()) { progress += it }.getOrThrow()

        assertEquals(1, createCalls)
        assertEquals("5 warm-up + 50 đo phải gọi engine đúng 55 lần", 55, engine.restoreCalls)
        assertEquals(1, engine.closeCount)
        assertEquals(50, outcome.measuredRuns)
        assertEquals(5, outcome.warmupRuns)
        assertEquals(50, outcome.samplesMs.size)

        val threads = listOfNotNull(createThread) + engine.restoreThreads + listOfNotNull(engine.closedThread)
        assertEquals(57, threads.size) // create + 55 restore + close
        assertTrue("engine phải ở đúng một thread", threads.all { it === threads.first() })
        assertTrue("engine không được chạy trên thread test/UI", threads.first() !== testThread)

        assertEquals(55, progress.size)
        assertEquals(5, progress.count { it.phase == BenchmarkPhase.WARMING_UP })
        assertEquals(50, progress.count { it.phase == BenchmarkPhase.MEASURING })
        assertEquals(BenchmarkProgress(BenchmarkPhase.MEASURING, 50, 50), progress.last())
        assertEquals(BenchmarkProgress(BenchmarkPhase.WARMING_UP, 1, 5), progress.first())
    }

    @Test
    fun outcomeStatistics_matchSamples() = runBlocking {
        val runner = BenchmarkRunner(RestorationRunner.EngineFactory { RecordingEngine() })

        val outcome = runner.run(config(warmupRuns = 2, measuredRuns = 7), TestBitmaps.fake()) {}
            .getOrThrow()

        assertEquals(7, outcome.samplesMs.size)
        assertEquals(outcome.samplesMs.average(), outcome.averageMs, 0.0001)
        assertEquals(outcome.samplesMs.min(), outcome.minMs)
        assertEquals(outcome.samplesMs.max(), outcome.maxMs)
        assertTrue(outcome.medianMs >= outcome.minMs.toDouble())
        assertTrue(outcome.medianMs <= outcome.maxMs.toDouble())
        assertTrue(outcome.engineInitMs >= 0)
        assertTrue(outcome.totalElapsedMs >= outcome.engineInitMs)
    }

    @Test
    fun stats_oddNumberOfSamples() {
        val stats = computeBenchmarkStats(longArrayOf(5, 1, 9))

        assertEquals(5.0, stats.averageMs, 0.0001)
        assertEquals(1L, stats.minMs)
        assertEquals(9L, stats.maxMs)
        assertEquals(5.0, stats.medianMs, 0.0001)
    }

    @Test
    fun stats_evenNumberOfSamples() {
        val stats = computeBenchmarkStats(longArrayOf(4, 1, 3, 2))

        assertEquals(2.5, stats.averageMs, 0.0001)
        assertEquals(1L, stats.minMs)
        assertEquals(4L, stats.maxMs)
        assertEquals(2.5, stats.medianMs, 0.0001)
    }

    @Test
    fun engineInitTime_isNotIncludedInPerRunSamples() = runBlocking {
        val engine = RecordingEngine()
        val runner = BenchmarkRunner(
            RestorationRunner.EngineFactory {
                Thread.sleep(120)
                engine
            },
        )

        val outcome = runner.run(
            config(warmupRuns = 0, measuredRuns = 20),
            TestBitmaps.fake(),
        ) {}.getOrThrow()

        assertTrue("init=${outcome.engineInitMs}ms", outcome.engineInitMs >= 100L)
        assertTrue(
            "average=${outcome.averageMs}ms phải nhỏ hơn nhiều so với init",
            outcome.averageMs < outcome.engineInitMs.toDouble(),
        )
        assertTrue(outcome.samplesMs.all { it < outcome.engineInitMs })
    }

    @Test
    fun fallbackMetadata_isPropagatedFromEngineOutput() = runBlocking {
        val engine = RecordingEngine(
            backend = RestorationEngine.Backend.CPU,
            fallbackReason = "GPU initialization failed: unsupported",
        )
        val runner = BenchmarkRunner(RestorationRunner.EngineFactory { engine })

        val outcome = runner.run(
            config(backend = RestorationEngine.Backend.AUTO, warmupRuns = 1, measuredRuns = 3),
            TestBitmaps.fake(),
        ) {}.getOrThrow()

        // AUTO fallback phải báo CPU thực tế kèm lý do, không được ghi nhận là GPU.
        assertEquals(RestorationEngine.Backend.CPU, outcome.actualBackend)
        assertEquals("GPU initialization failed: unsupported", outcome.fallbackReason)
    }

    @Test
    fun partitionMetadata_isPropagatedFromEngineOutput() = runBlocking {
        val cpuEngine = RecordingEngine(
            backend = RestorationEngine.Backend.CPU,
            partitionKnown = true,
            fullGpu = false,
            gpuOpCount = 0,
            totalOpCount = -1,
            gpuPercentage = 0f,
        )
        val cpuOutcome = BenchmarkRunner(RestorationRunner.EngineFactory { cpuEngine })
            .run(config(warmupRuns = 0, measuredRuns = 1), TestBitmaps.fake()) {}
            .getOrThrow()

        assertTrue(cpuOutcome.partitionKnown)
        assertFalse(cpuOutcome.fullGpu)
        assertEquals(0, cpuOutcome.gpuOpCount)
        assertEquals(-1, cpuOutcome.totalOpCount)
        assertEquals(0f, cpuOutcome.gpuPercentage, 0f)

        // Probe native xác minh được phân vùng (máy thật có GPU): G == T → fullGpu.
        val gpuEngine = RecordingEngine(
            backend = RestorationEngine.Backend.GPU,
            partitionKnown = true,
            fullGpu = true,
            gpuOpCount = 120,
            totalOpCount = 120,
            gpuPercentage = 100f,
        )
        val gpuOutcome = BenchmarkRunner(RestorationRunner.EngineFactory { gpuEngine })
            .run(config(backend = RestorationEngine.Backend.GPU, warmupRuns = 0, measuredRuns = 1), TestBitmaps.fake()) {}
            .getOrThrow()

        assertTrue(gpuOutcome.partitionKnown)
        assertTrue(gpuOutcome.fullGpu)
        assertEquals(120, gpuOutcome.gpuOpCount)
        assertEquals(120, gpuOutcome.totalOpCount)
        assertEquals(100f, gpuOutcome.gpuPercentage, 0f)
    }

    @Test
    fun gpuOutcome_unknownPartition_doesNotInventCountsOrFullGpu() = runBlocking {
        val engine = RecordingEngine(backend = RestorationEngine.Backend.GPU)
        val runner = BenchmarkRunner(RestorationRunner.EngineFactory { engine })

        val outcome = runner.run(
            config(backend = RestorationEngine.Backend.GPU, warmupRuns = 0, measuredRuns = 1),
            TestBitmaps.fake(),
        ) {}.getOrThrow()

        // Probe native không đo được (VD emulator): không có số op/partition, không được đoán.
        assertFalse(outcome.partitionKnown)
        assertFalse(outcome.fullGpu)
        assertEquals(-1, outcome.gpuOpCount)
        assertEquals(-1, outcome.totalOpCount)
        assertEquals(-1f, outcome.gpuPercentage, 0f)
    }

    @Test
    fun fallbackDuringWarmupReportsCpuButMidMeasurementSwitchCannotBeAveraged() = runBlocking {
        fun runner(switchAt: Int) = BenchmarkRunner(RestorationRunner.EngineFactory {
            object : RestorationRunner.EngineHandle {
                var calls = 0
                override fun restore(bitmap: Bitmap, task: RestorationEngine.Task): RestorationRunner.EngineOutput {
                    val cpu = ++calls >= switchAt
                    return RestorationRunner.EngineOutput(
                        bitmap,
                        if (cpu) RestorationEngine.Backend.CPU else RestorationEngine.Backend.GPU,
                        if (cpu) "GPU failure" else null,
                    )
                }
                override fun close() = Unit
            }
        })
        val config = config(RestorationEngine.Backend.AUTO, warmupRuns = 2, measuredRuns = 3)
        val recovered = runner(2).run(config, TestBitmaps.fake()) {}.getOrThrow()
        assertEquals(RestorationEngine.Backend.CPU, recovered.actualBackend)
        assertEquals("GPU failure", recovered.fallbackReason)
        assertTrue(runner(4).run(config, TestBitmaps.fake()) {}.isFailure)
    }

    @Test
    fun engineInitFailure_isReturnedAsFailure() = runBlocking {
        val runner = BenchmarkRunner(
            RestorationRunner.EngineFactory {
                throw IOException("GPU initialization failed")
            },
        )

        val result = runner.run(config(), TestBitmaps.fake()) {}

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is IOException)
        assertEquals("GPU initialization failed", result.exceptionOrNull()?.message)
    }

    @Test
    fun restoreFailure_isReturnedAndEngineClosed() = runBlocking {
        val engine = RecordingEngine(failure = IllegalStateException("boom"))
        val runner = BenchmarkRunner(RestorationRunner.EngineFactory { engine })

        val result = runner.run(config(warmupRuns = 1, measuredRuns = 3), TestBitmaps.fake()) {}

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is IllegalStateException)
        assertEquals(1, engine.restoreCalls) // fail ở lượt warm-up đầu tiên
        assertEquals(1, engine.closeCount)
    }

    @Test
    fun engineReturningNullBitmap_isReportedAsFailureAndClosed() = runBlocking {
        val engine = RecordingEngine(nullOutput = true)
        val runner = BenchmarkRunner(RestorationRunner.EngineFactory { engine })

        val result = runner.run(config(warmupRuns = 0, measuredRuns = 2), TestBitmaps.fake()) {}

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is IllegalStateException)
        assertEquals(1, engine.closeCount)
    }

    @Test
    fun cancellation_closesEngine_andStopsBeforeNextRun() = runBlocking {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val closed = CountDownLatch(1)
        val engine = object : RestorationRunner.EngineHandle {
            var restoreCalls = 0

            override fun restore(
                bitmap: Bitmap,
                task: RestorationEngine.Task,
            ): RestorationRunner.EngineOutput {
                restoreCalls += 1
                started.countDown()
                release.await(5, TimeUnit.SECONDS)
                return RestorationRunner.EngineOutput(
                    bitmap,
                    RestorationEngine.Backend.CPU,
                    null,
                )
            }

            override fun close() {
                closed.countDown()
            }
        }
        val runner = BenchmarkRunner(RestorationRunner.EngineFactory { engine })

        val job = launch(Dispatchers.Default) {
            runner.run(config(warmupRuns = 0, measuredRuns = 10), TestBitmaps.fake()) {}
        }

        assertTrue("lượt đo đầu phải bắt đầu", started.await(5, TimeUnit.SECONDS))
        job.cancel()
        release.countDown()
        job.join()

        assertTrue("engine phải được đóng sau khi hủy", closed.await(5, TimeUnit.SECONDS))
        assertTrue("job phải kết thúc ở trạng thái cancelled", job.isCancelled)
        assertEquals("không chạy thêm lượt nào sau khi bị hủy", 1, engine.restoreCalls)
    }

    @Test
    fun multiPatch_isDerivedFromImageSize() = runBlocking {
        val runner = BenchmarkRunner(RestorationRunner.EngineFactory { RecordingEngine() })

        val small = runner.run(
            config(warmupRuns = 0, measuredRuns = 1, width = 240, height = 240),
            TestBitmaps.fake(),
        ) {}.getOrThrow()
        val large = runner.run(
            config(warmupRuns = 0, measuredRuns = 1, width = 1280, height = 720),
            TestBitmaps.fake(),
        ) {}.getOrThrow()

        assertFalse(small.isMultiPatch)
        assertTrue(large.isMultiPatch)
        assertEquals(1280, large.imageWidth)
        assertEquals(720, large.imageHeight)
        assertNull(large.fallbackReason)
    }
}
