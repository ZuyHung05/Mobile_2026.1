package vn.tv3.instructir.yolo

import android.graphics.Bitmap
import java.io.IOException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.tv3.instructir.TestBitmaps
import vn.tv3.instructir.yolo.contract.Detection
import vn.tv3.instructir.yolo.contract.MapResult
import vn.tv3.instructir.yolo.contract.Sample
import vn.tv3.instructir.yolo.contract.Segmentation
import vn.tv3.instructir.yolo.contract.YoloEngine

/**
 * Test vòng đời [YoloRunner] bằng fake engine: tạo/dùng/đóng trong cùng một worker,
 * lỗi được bọc thành `Result.failure`, engine vẫn được đóng khi lỗi.
 */
class YoloRunnerTest {

    private class FakeEngine(
        private val failOnDetect: Boolean = false,
        private val failOnClose: Boolean = false,
    ) : YoloEngine {
        var detectCalls = 0
        var segmentCalls = 0
        var closeCalls = 0
        val detectThreads = mutableListOf<Thread>()
        val closeThreads = mutableListOf<Thread>()

        override fun detect(bitmap: Bitmap): List<Detection> {
            detectCalls += 1
            detectThreads += Thread.currentThread()
            if (failOnDetect) throw IllegalStateException("mock detect failure")
            return emptyList()
        }

        override fun segment(bitmap: Bitmap): List<Segmentation> {
            segmentCalls += 1
            return emptyList()
        }

        override fun evaluateDetection(samples: List<Sample>): MapResult =
            throw UnsupportedOperationException("not used in runner test")

        override fun evaluateSegmentation(samples: List<Sample>): MapResult =
            throw UnsupportedOperationException("not used in runner test")

        override fun close() {
            closeCalls += 1
            closeThreads += Thread.currentThread()
            if (failOnClose) throw IllegalStateException("mock close failure")
        }
    }

    private class RecordingFactory(
        private val engine: FakeEngine? = null,
        private val fail: Boolean = false,
    ) : YoloEngineFactory {
        var createCalls = 0
        val creationThreads = mutableListOf<Thread>()

        override fun create(): YoloEngine {
            createCalls += 1
            creationThreads += Thread.currentThread()
            if (fail) throw IOException("model asset missing")
            return engine ?: FakeEngine()
        }
    }

    @Test
    fun detection_createsUsesAndClosesOnSameWorkerThread() = runTest {
        val engine = FakeEngine()
        val factory = RecordingFactory(engine)
        val runner = YoloRunner(factory)
        val first = TestBitmaps.fake()
        val second = TestBitmaps.fake()

        val result = runner.detectAll(listOf(first, second))

        assertTrue(result.isSuccess)
        val perBitmap = result.getOrThrow()
        assertEquals(2, perBitmap.size)
        assertTrue(perBitmap.all { it.isEmpty() })
        assertEquals(1, factory.createCalls)
        assertEquals(2, engine.detectCalls)
        assertEquals(1, engine.closeCalls)

        val createThread = factory.creationThreads.single()
        assertTrue(engine.detectThreads.all { it === createThread })
        assertSame(createThread, engine.closeThreads.single())
    }

    @Test
    fun segmentation_returnsOneResultListPerBitmapAndClosesEngine() = runTest {
        val engine = FakeEngine()
        val factory = RecordingFactory(engine)
        val runner = YoloRunner(factory)

        val result = runner.segmentAll(listOf(TestBitmaps.fake(), TestBitmaps.fake()))

        assertTrue(result.isSuccess)
        assertEquals(2, result.getOrThrow().size)
        assertEquals(2, engine.segmentCalls)
        assertEquals(1, engine.closeCalls)
    }

    @Test
    fun emptyInput_failsWithoutCreatingEngine() = runTest {
        val factory = RecordingFactory()
        val runner = YoloRunner(factory)

        val result = runner.detectAll(emptyList())

        assertTrue(result.isFailure)
        assertEquals(0, factory.createCalls)
        assertTrue(result.exceptionOrNull() is IllegalArgumentException)
    }

    @Test
    fun factoryFailure_isWrappedInResult() = runTest {
        val factory = RecordingFactory(fail = true)
        val runner = YoloRunner(factory)

        val result = runner.detectAll(listOf(TestBitmaps.fake()))

        assertTrue(result.isFailure)
        assertNotNull(result.exceptionOrNull())
        assertTrue(result.exceptionOrNull() is IOException)
        assertTrue(result.exceptionOrNull()!!.message!!.contains("model asset missing"))
    }

    @Test
    fun detectFailure_isWrappedAndEngineStillClosed() = runTest {
        val engine = FakeEngine(failOnDetect = true)
        val factory = RecordingFactory(engine)
        val runner = YoloRunner(factory)

        val result = runner.detectAll(listOf(TestBitmaps.fake()))

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is IllegalStateException)
        assertEquals(1, engine.closeCalls)
    }

    @Test
    fun closeFailure_doesNotOverrideSuccessfulResult() = runTest {
        val engine = FakeEngine(failOnClose = true)
        val runner = YoloRunner(RecordingFactory(engine))

        val result = runner.detectAll(listOf(TestBitmaps.fake()))

        assertTrue(result.isSuccess)
        assertEquals(1, engine.closeCalls)
    }
}
