package vn.tv3.instructir.restoration

import android.graphics.Bitmap
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.tv1.restoration.RestorationEngine
import vn.tv3.instructir.TestBitmaps

class RestorationRunnerTest {

    private class RecordingEngine(
        private val outputBitmap: Bitmap,
        private val failure: Throwable? = null,
        private val duringRestore: (() -> Unit)? = null,
        private val backend: RestorationEngine.Backend = RestorationEngine.Backend.CPU,
        private val fallbackReason: String? = null,
        private val partitionKnown: Boolean = backend == RestorationEngine.Backend.CPU,
        private val fullGpu: Boolean = false,
        private val gpuOpCount: Int = if (backend == RestorationEngine.Backend.CPU) 0 else -1,
        private val totalOpCount: Int = -1,
        private val gpuPercentage: Float = if (backend == RestorationEngine.Backend.CPU) 0f else -1f,
    ) : RestorationRunner.EngineHandle {
        val events = mutableListOf<Pair<String, Thread>>()
        var closeCount = 0

        override fun restore(
            bitmap: Bitmap,
            task: RestorationEngine.Task,
        ): RestorationRunner.EngineOutput {
            events += "restore" to Thread.currentThread()
            duringRestore?.invoke()
            failure?.let { throw it }
            return RestorationRunner.EngineOutput(
                bitmap = outputBitmap,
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
            events += "close" to Thread.currentThread()
        }
    }

    @Test
    fun nullBitmap_failsWithoutCreatingEngine() = runBlocking {
        var createCalls = 0
        val runner = RestorationRunner(
            RestorationRunner.EngineFactory {
                createCalls += 1
                RecordingEngine(TestBitmaps.fake())
            },
        )

        val result = runner.restore(
            RestorationEngine.Backend.CPU,
            RestorationEngine.Task.DENOISING,
            null,
        )

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is IllegalArgumentException)
        assertEquals(0, createCalls)
    }

    @Test
    fun engineInitFailure_isReturnedAsResult() = runBlocking {
        val runner = RestorationRunner(
            RestorationRunner.EngineFactory { throw IOException("missing model asset") },
        )

        val result = runner.restore(
            RestorationEngine.Backend.CPU,
            RestorationEngine.Task.DENOISING,
            TestBitmaps.fake(),
        )

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is IOException)
        assertEquals("missing model asset", result.exceptionOrNull()?.message)
    }

    @Test
    fun engineLifecycle_runsOnOneWorkerThread_andClosesOnce() = runBlocking {
        val output = TestBitmaps.fake()
        val engine = RecordingEngine(output)
        var createThread: Thread? = null
        val testThread = Thread.currentThread()
        val runner = RestorationRunner(
            RestorationRunner.EngineFactory {
                createThread = Thread.currentThread()
                engine
            },
        )

        val result = runner.restore(
            RestorationEngine.Backend.CPU,
            RestorationEngine.Task.DEBLURRING,
            TestBitmaps.fake(),
        )

        val outcome = result.getOrThrow()
        assertSame(output, outcome.bitmap)
        assertEquals(RestorationEngine.Backend.CPU, outcome.backend)
        assertNull(outcome.fallbackReason)
        assertTrue(outcome.elapsedMs >= 0L)
        assertEquals(1, engine.closeCount)

        val threads = listOfNotNull(createThread) +
            engine.events.map { (_, thread) -> thread }
        assertEquals(3, threads.size) // create + restore + close
        assertTrue("engine must stay on one thread", threads.all { it === threads.first() })
        assertTrue("engine must not run on the test/UI thread", threads.first() !== testThread)
    }

    @Test
    fun fallbackMetadata_isPropagated() = runBlocking {
        val output = TestBitmaps.fake()
        val engine = RecordingEngine(
            outputBitmap = output,
            backend = RestorationEngine.Backend.CPU,
            fallbackReason = "GPU initialization failed: unsupported",
        )
        val runner = RestorationRunner(RestorationRunner.EngineFactory { engine })

        val outcome = runner.restore(
            RestorationEngine.Backend.AUTO,
            RestorationEngine.Task.DERAINING,
            TestBitmaps.fake(),
        ).getOrThrow()

        // AUTO fallback phải báo backend thực tế là CPU, kèm lý do.
        assertEquals(RestorationEngine.Backend.CPU, outcome.backend)
        assertEquals("GPU initialization failed: unsupported", outcome.fallbackReason)
    }

    @Test
    fun partitionMetadata_isPropagatedFromEngineResult() = runBlocking {
        // CPU (kể cả AUTO fallback): engine xác nhận toàn bộ graph chạy CPU, 0 op GPU.
        val cpuEngine = RecordingEngine(
            outputBitmap = TestBitmaps.fake(),
            backend = RestorationEngine.Backend.CPU,
            partitionKnown = true,
            fullGpu = false,
            gpuOpCount = 0,
            totalOpCount = -1,
            gpuPercentage = 0f,
        )
        val cpuOutcome = RestorationRunner(RestorationRunner.EngineFactory { cpuEngine })
            .restore(RestorationEngine.Backend.AUTO, RestorationEngine.Task.DENOISING, TestBitmaps.fake())
            .getOrThrow()
        assertTrue(cpuOutcome.partitionKnown)
        assertFalse(cpuOutcome.fullGpu)
        assertEquals(0, cpuOutcome.gpuOpCount)
        assertEquals(-1, cpuOutcome.totalOpCount)
        assertEquals(0f, cpuOutcome.gpuPercentage, 0f)

        // GPU: probe native không đo được → partitionKnown=false, không được bịa số.
        val gpuEngine = RecordingEngine(
            outputBitmap = TestBitmaps.fake(),
            backend = RestorationEngine.Backend.GPU,
        )
        val gpuOutcome = RestorationRunner(RestorationRunner.EngineFactory { gpuEngine })
            .restore(RestorationEngine.Backend.GPU, RestorationEngine.Task.DENOISING, TestBitmaps.fake())
            .getOrThrow()
        assertFalse(gpuOutcome.partitionKnown)
        assertFalse(gpuOutcome.fullGpu)
        assertEquals(-1, gpuOutcome.gpuOpCount)
        assertEquals(-1, gpuOutcome.totalOpCount)
        assertEquals(-1f, gpuOutcome.gpuPercentage, 0f)
    }

    @Test
    fun restoreFailure_isReturnedAndEngineIsClosed() = runBlocking {
        val engine = RecordingEngine(
            outputBitmap = TestBitmaps.fake(),
            failure = IllegalStateException("boom"),
        )
        val runner = RestorationRunner(RestorationRunner.EngineFactory { engine })

        val result = runner.restore(
            RestorationEngine.Backend.CPU,
            RestorationEngine.Task.DEHAZING,
            TestBitmaps.fake(),
        )

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is IllegalStateException)
        assertEquals(1, engine.closeCount)
    }

    @Test
    fun engineReturningNullBitmap_isReportedAsFailure() = runBlocking {
        val engine = object : RestorationRunner.EngineHandle {
            override fun restore(
                bitmap: Bitmap,
                task: RestorationEngine.Task,
            ) = RestorationRunner.EngineOutput(null, RestorationEngine.Backend.CPU, null)

            override fun close() = Unit
        }
        val runner = RestorationRunner(RestorationRunner.EngineFactory { engine })

        val result = runner.restore(
            RestorationEngine.Backend.CPU,
            RestorationEngine.Task.LOW_LIGHT,
            TestBitmaps.fake(),
        )

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is IllegalStateException)
        assertNotNull(result.exceptionOrNull()?.message)
    }

    @Test
    fun elapsedMs_measuresOnlyRestoreCall() = runBlocking {
        val engine = RecordingEngine(
            outputBitmap = TestBitmaps.fake(),
            duringRestore = { Thread.sleep(30) },
        )
        val runner = RestorationRunner(RestorationRunner.EngineFactory { engine })

        val outcome = runner.restore(
            RestorationEngine.Backend.CPU,
            RestorationEngine.Task.DENOISING,
            TestBitmaps.fake(),
        ).getOrThrow()

        assertTrue("elapsed=${outcome.elapsedMs}ms should cover the 30ms restore", outcome.elapsedMs >= 20L)
    }

    @Test
    fun cancellation_closesEngineAndCancelsJob() = runBlocking {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val closed = CountDownLatch(1)
        val engine = object : RestorationRunner.EngineHandle {
            override fun restore(
                bitmap: Bitmap,
                task: RestorationEngine.Task,
            ): RestorationRunner.EngineOutput {
                started.countDown()
                release.await(5, TimeUnit.SECONDS)
                return RestorationRunner.EngineOutput(
                    TestBitmaps.fake(),
                    RestorationEngine.Backend.CPU,
                    null,
                )
            }

            override fun close() {
                closed.countDown()
            }
        }
        val runner = RestorationRunner(RestorationRunner.EngineFactory { engine })

        val job = launch(Dispatchers.Default) {
            runner.restore(
                RestorationEngine.Backend.CPU,
                RestorationEngine.Task.DENOISING,
                TestBitmaps.fake(),
            )
        }

        assertTrue("restore should start", started.await(5, TimeUnit.SECONDS))
        job.cancel()
        release.countDown()
        job.join()

        assertTrue("engine must be closed after cancellation", closed.await(5, TimeUnit.SECONDS))
        assertTrue("job must end cancelled", job.isCancelled)
    }

    @Test
    fun cancellationDuringInit_closesEngineWithoutRestoring() = runBlocking {
        val initStarted = CountDownLatch(1)
        val releaseInit = CountDownLatch(1)
        val closed = CountDownLatch(1)
        var restoreCalls = 0
        val engine = object : RestorationRunner.EngineHandle {
            override fun restore(
                bitmap: Bitmap,
                task: RestorationEngine.Task,
            ): RestorationRunner.EngineOutput {
                restoreCalls += 1
                return RestorationRunner.EngineOutput(
                    TestBitmaps.fake(),
                    RestorationEngine.Backend.CPU,
                    null,
                )
            }

            override fun close() {
                closed.countDown()
            }
        }
        val runner = RestorationRunner(
            RestorationRunner.EngineFactory {
                initStarted.countDown()
                releaseInit.await(5, TimeUnit.SECONDS)
                engine
            },
        )

        val job = launch(Dispatchers.Default) {
            runner.restore(
                RestorationEngine.Backend.CPU,
                RestorationEngine.Task.DENOISING,
                TestBitmaps.fake(),
            )
        }

        assertTrue(initStarted.await(5, TimeUnit.SECONDS))
        job.cancel()
        releaseInit.countDown()
        job.join()

        assertTrue(closed.await(5, TimeUnit.SECONDS))
        assertEquals(0, restoreCalls)
        assertTrue(job.isCancelled)
    }

    @Test
    fun computeWorkingSize_scalesOnlyImagesLargerThanMaxDimension() {
        assertNull(RestorationRunner.computeWorkingSize(800, 600, 1024))
        assertNull(RestorationRunner.computeWorkingSize(1024, 768, 1024))
        assertNull(RestorationRunner.computeWorkingSize(0, 500, 1024))
        assertEquals(1024 to 576, RestorationRunner.computeWorkingSize(1280, 720, 1024))
        assertEquals(1024 to 683, RestorationRunner.computeWorkingSize(3000, 2000, 1024))
        assertEquals(512 to 1024, RestorationRunner.computeWorkingSize(2000, 4000, 1024))
    }

    @Test
    fun maxWorkingDimension_downscalesBeforeEngineAndUpscalesBackAndRecyclesTemporaries() = runBlocking {
        val original = TestBitmaps.fake()
        val downscaled = TestBitmaps.fake()
        val restoredSmall = TestBitmaps.fake()
        val upscaled = TestBitmaps.fake()
        val scaleCalls = mutableListOf<Triple<Bitmap, Int, Int>>()
        val recycled = mutableListOf<Bitmap>()
        val sizes = mutableMapOf(
            original to (3000 to 2000),
            downscaled to (1024 to 683),
            restoredSmall to (1024 to 683),
            upscaled to (3000 to 2000),
        )
        val fakeScaler = object : RestorationRunner.BitmapScaler {
            override fun widthOf(bitmap: Bitmap): Int = sizes.getValue(bitmap).first
            override fun heightOf(bitmap: Bitmap): Int = sizes.getValue(bitmap).second
            override fun scale(bitmap: Bitmap, width: Int, height: Int): Bitmap {
                scaleCalls += Triple(bitmap, width, height)
                return when (bitmap) {
                    original -> downscaled
                    restoredSmall -> upscaled
                    else -> error("Unexpected bitmap scaled")
                }
            }
            override fun recycle(bitmap: Bitmap) {
                recycled += bitmap
            }
        }
        var engineInput: Bitmap? = null
        val runner = RestorationRunner(
            RestorationRunner.EngineFactory {
                object : RestorationRunner.EngineHandle {
                    override fun restore(bitmap: Bitmap, task: RestorationEngine.Task): RestorationRunner.EngineOutput {
                        engineInput = bitmap
                        return RestorationRunner.EngineOutput(restoredSmall, RestorationEngine.Backend.GPU, null)
                    }
                    override fun close() {}
                }
            },
            scaler = fakeScaler,
        )

        val outcome = runner.restore(
            RestorationEngine.Backend.AUTO,
            RestorationEngine.Task.DEBLURRING,
            original,
            maxWorkingDimension = 1024,
        ).getOrThrow()

        assertSame(downscaled, engineInput)
        assertSame(upscaled, outcome.bitmap)
        assertEquals(1024, outcome.workingWidth)
        assertEquals(683, outcome.workingHeight)
        assertEquals(
            listOf(Triple(original, 1024, 683), Triple(restoredSmall, 3000, 2000)),
            scaleCalls,
        )
        assertTrue(downscaled in recycled)
        assertTrue(restoredSmall in recycled)
        assertFalse(original in recycled)
        assertFalse(upscaled in recycled)
    }

    @Test
    fun maxWorkingDimension_skipsScalingWhenImageAlreadyFits() = runBlocking {
        val original = TestBitmaps.fake()
        val restored = TestBitmaps.fake()
        var scaleCalls = 0
        val fakeScaler = object : RestorationRunner.BitmapScaler {
            override fun widthOf(bitmap: Bitmap): Int = 800
            override fun heightOf(bitmap: Bitmap): Int = 600
            override fun scale(bitmap: Bitmap, width: Int, height: Int): Bitmap {
                scaleCalls += 1
                return bitmap
            }
            override fun recycle(bitmap: Bitmap) {}
        }
        var engineInput: Bitmap? = null
        val runner = RestorationRunner(
            RestorationRunner.EngineFactory {
                object : RestorationRunner.EngineHandle {
                    override fun restore(bitmap: Bitmap, task: RestorationEngine.Task): RestorationRunner.EngineOutput {
                        engineInput = bitmap
                        return RestorationRunner.EngineOutput(restored, RestorationEngine.Backend.CPU, null)
                    }
                    override fun close() {}
                }
            },
            scaler = fakeScaler,
        )

        val outcome = runner.restore(
            RestorationEngine.Backend.CPU,
            RestorationEngine.Task.DENOISING,
            original,
            maxWorkingDimension = 1024,
        ).getOrThrow()

        assertEquals(0, scaleCalls)
        assertSame(original, engineInput)
        assertSame(restored, outcome.bitmap)
        assertNull(outcome.workingWidth)
        assertNull(outcome.workingHeight)
    }
}
