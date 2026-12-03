package vn.tv3.instructir.yolo

import android.graphics.Bitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import vn.tv3.instructir.TestBitmaps
import vn.tv3.instructir.yolo.contract.Detection
import vn.tv3.instructir.yolo.contract.Segmentation

@OptIn(ExperimentalCoroutinesApi::class)
class YoloEvaluationViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    private class FakeExecutor(
        private val detectionResult: Result<List<List<Detection>>> =
            Result.success(listOf(emptyList(), emptyList())),
        private val segmentationResult: Result<List<List<Segmentation>>> =
            Result.success(listOf(emptyList(), emptyList())),
        private val suspendForever: Boolean = false,
    ) : YoloExecutor {
        var detectCalls = 0
        var segmentCalls = 0
        var lastBitmapCount = 0

        override suspend fun detectAll(bitmaps: List<Bitmap>): Result<List<List<Detection>>> {
            detectCalls += 1
            lastBitmapCount = bitmaps.size
            if (suspendForever) awaitCancellation()
            return detectionResult
        }

        override suspend fun segmentAll(bitmaps: List<Bitmap>): Result<List<List<Segmentation>>> {
            segmentCalls += 1
            lastBitmapCount = bitmaps.size
            if (suspendForever) awaitCancellation()
            return segmentationResult
        }
    }

    private fun viewModelWithBothImages(executor: FakeExecutor): YoloEvaluationViewModel =
        YoloEvaluationViewModel(executor).apply {
            onImageSelected(ImageSlot.BEFORE, TestBitmaps.fake())
            onImageSelected(ImageSlot.AFTER, TestBitmaps.fake())
        }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun missingImage_showsErrorWithoutCallingExecutor() = runTest(dispatcher) {
        val executor = FakeExecutor()
        val viewModel = YoloEvaluationViewModel(executor)
        viewModel.onImageSelected(ImageSlot.BEFORE, TestBitmaps.fake())

        viewModel.runAnalysis()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertNotNull(state.errorMessage)
        assertTrue(state.errorMessage!!.contains("Chưa đủ ảnh"))
        assertFalse(state.hasAnalysis)
        assertEquals(0, executor.detectCalls)
        assertEquals(0, executor.segmentCalls)
    }

    @Test
    fun detectionSuccess_setsOverlayMockSummaryAndInfo() = runTest(dispatcher) {
        val executor = FakeExecutor()
        val viewModel = viewModelWithBothImages(executor)

        viewModel.runAnalysis()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.isRunning)
        assertTrue(state.hasAnalysis)
        assertNull(state.errorMessage)
        assertEquals(1, executor.detectCalls)
        assertEquals(2, executor.lastBitmapCount)
        assertTrue(state.infoMessage!!.contains("MOCK Detection hoàn tất"))
        assertTrue(state.beforeOverlaySummary!!.contains("MOCK · Detection"))
        assertTrue(state.afterOverlaySummary!!.contains("MOCK · Detection"))
        assertEquals(0, state.beforeDetections.size)
    }

    @Test
    fun segmentationSuccess_usesMaskSummaryAndDoesNotRunDetection() = runTest(dispatcher) {
        val executor = FakeExecutor()
        val viewModel = viewModelWithBothImages(executor)
        viewModel.selectMode(YoloMode.SEGMENTATION)

        viewModel.runAnalysis()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue(state.hasAnalysis)
        assertEquals(0, executor.detectCalls)
        assertEquals(1, executor.segmentCalls)
        assertTrue(state.infoMessage!!.contains("MOCK Segmentation hoàn tất"))
        assertTrue(state.beforeOverlaySummary!!.contains("MOCK · Segmentation"))
    }

    @Test
    fun engineFailure_isShownInStateWithYoloPrefix() = runTest(dispatcher) {
        val executor = FakeExecutor(
            detectionResult = Result.failure(IllegalStateException("mock engine boom")),
        )
        val viewModel = viewModelWithBothImages(executor)

        viewModel.runAnalysis()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.isRunning)
        assertFalse(state.hasAnalysis)
        assertNull(state.beforeOverlaySummary)
        assertTrue(state.errorMessage!!.startsWith("Không chạy được overlay MOCK: Engine lỗi:"))
        assertTrue(state.errorMessage!!.contains("mock engine boom"))
    }

    @Test
    fun changingMode_clearsPreviousOverlay() = runTest(dispatcher) {
        val viewModel = viewModelWithBothImages(FakeExecutor())
        viewModel.runAnalysis()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.hasAnalysis)

        viewModel.selectMode(YoloMode.SEGMENTATION)

        val state = viewModel.uiState.value
        assertFalse(state.hasAnalysis)
        assertTrue(state.beforeDetections.isEmpty())
        assertTrue(state.afterDetections.isEmpty())
        assertNull(state.beforeOverlaySummary)
    }

    @Test
    fun changingAnImage_clearsStaleOverlay() = runTest(dispatcher) {
        val viewModel = viewModelWithBothImages(FakeExecutor())
        viewModel.runAnalysis()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.hasAnalysis)

        viewModel.onImageSelected(ImageSlot.AFTER, TestBitmaps.fake())

        val state = viewModel.uiState.value
        assertFalse(state.hasAnalysis)
        assertTrue(state.afterDetections.isEmpty())
        assertTrue(state.beforeDetections.isEmpty())
        assertNull(state.beforeOverlaySummary)
    }

    @Test
    fun cancel_stopsJobAndReportsCancelled() = runTest(dispatcher) {
        val viewModel = viewModelWithBothImages(FakeExecutor(suspendForever = true))

        viewModel.runAnalysis()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.isRunning)

        viewModel.cancel()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.isRunning)
        assertFalse(state.hasAnalysis)
        assertTrue(state.infoMessage!!.contains("Đã hủy tác vụ; engine (MOCK) đã được đóng"))
    }

    @Test
    fun runEvaluation_keepsMapPendingAndNeverFillsNumbers() = runTest(dispatcher) {
        val executor = FakeExecutor()
        val viewModel = viewModelWithBothImages(executor)

        viewModel.runEvaluation()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertNotNull(state.evaluationMessage)
        assertTrue(state.evaluationMessage!!.contains("chưa có engine YOLO thật"))
        assertTrue(state.evaluationMessage!!.contains("không điền số giả"))
        assertFalse(state.hasAnalysis)
        assertFalse(state.isRunning)
        // Không gọi engine: mAP không thể có số giả từ mock.
        assertEquals(0, executor.detectCalls)
        assertEquals(0, executor.segmentCalls)
    }

    @Test
    fun selectorsAndImages_areIgnoredWhileRunning() = runTest(dispatcher) {
        val viewModel = viewModelWithBothImages(FakeExecutor(suspendForever = true))
        viewModel.runAnalysis()
        advanceUntilIdle()

        viewModel.selectMode(YoloMode.SEGMENTATION)
        viewModel.selectSlot(ImageSlot.AFTER)
        viewModel.onImageSelected(ImageSlot.BEFORE, null)

        val state = viewModel.uiState.value
        assertEquals(YoloMode.DETECTION, state.mode)
        assertEquals(ImageSlot.BEFORE, state.slot)
        assertNotNull(state.beforeBitmap)

        viewModel.cancel()
        advanceUntilIdle()
    }
}
