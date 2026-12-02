package vn.tv3.instructir.restoration

import android.graphics.Bitmap
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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
            return RestorationRunner.EngineOutput(outputBitmap, backend, fallbackReason)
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
}
