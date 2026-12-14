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
import vn.tv1.restoration.RestorationEngine
import vn.tv3.instructir.TestBitmaps
import vn.tv3.instructir.restoration.RestorationOutcome
import vn.tv3.instructir.restoration.RestoreExecutor
import vn.tv3.instructir.yolo.contract.DegradationMapResult
import vn.tv3.instructir.yolo.contract.Detection
import vn.tv3.instructir.yolo.contract.MapKind
import vn.tv3.instructir.yolo.contract.MapMetrics
import vn.tv3.instructir.yolo.contract.MapResult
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

    private class FakeRestoreExecutor(
        private val outcome: Result<RestorationOutcome>,
    ) : RestoreExecutor {
        var calls = 0

        override suspend fun restore(
            backend: RestorationEngine.Backend,
            task: RestorationEngine.Task,
            bitmap: Bitmap?,
        ): Result<RestorationOutcome> {
            calls += 1
            return outcome
        }
    }

    private class FakeEvaluationExecutor(
        private val outcome: Result<EvaluationOutcome>,
        private val suspendForever: Boolean = false,
    ) : EvaluationExecutor {
        var calls = 0

        override suspend fun evaluate(
            backend: RestorationEngine.Backend,
            onProgress: (EvaluationProgress) -> Unit,
        ): Result<EvaluationOutcome> {
            calls += 1
            onProgress(EvaluationProgress(0, 15, "denoising_01", "denoising"))
            if (suspendForever) awaitCancellation()
            return outcome
        }
    }

    private fun viewModelWithBothImages(
        executor: FakeExecutor,
        restoreExecutor: RestoreExecutor? = null,
        evaluationExecutor: EvaluationExecutor? = null,
        isMock: Boolean = false,
    ): YoloEvaluationViewModel =
        YoloEvaluationViewModel(
            executor = executor,
            restoreExecutor = restoreExecutor,
            evaluationExecutor = evaluationExecutor,
            isMock = isMock,
        ).apply {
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
    fun onlyBeforeSampleSuggestsQuickRestoreTask() {
        val model = YoloEvaluationViewModel(FakeExecutor())
        model.onImageSelected(ImageSlot.BEFORE, TestBitmaps.fake(), RestorationEngine.Task.DERAINING)
        assertEquals(RestorationEngine.Task.DERAINING, model.uiState.value.restoreTask)
        model.onImageSelected(ImageSlot.AFTER, TestBitmaps.fake(), RestorationEngine.Task.LOW_LIGHT)
        assertEquals(RestorationEngine.Task.DERAINING, model.uiState.value.restoreTask)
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
    fun detectionSuccess_setsRealOverlaySummaryAndInfo() = runTest(dispatcher) {
        val executor = FakeExecutor()
        val viewModel = viewModelWithBothImages(executor)

        viewModel.runAnalysis()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.isMock)
        assertFalse(state.isRunning)
        assertTrue(state.hasAnalysis)
        assertNull(state.errorMessage)
        assertEquals(1, executor.detectCalls)
        assertEquals(2, executor.lastBitmapCount)
        assertTrue(state.infoMessage!!.contains("Detection hoàn tất"))
        assertFalse(state.infoMessage!!.contains("MOCK"))
        assertTrue(state.beforeOverlaySummary!!.startsWith("Detection ·"))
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
        assertTrue(state.infoMessage!!.contains("Segmentation hoàn tất"))
        assertTrue(state.beforeOverlaySummary!!.startsWith("Segmentation ·"))
    }

    @Test
    fun engineFailure_isShownInState() = runTest(dispatcher) {
        val executor = FakeExecutor(
            detectionResult = Result.failure(IllegalStateException("yolo boom")),
        )
        val viewModel = viewModelWithBothImages(executor)

        viewModel.runAnalysis()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.isRunning)
        assertFalse(state.hasAnalysis)
        assertNull(state.beforeOverlaySummary)
        assertTrue(state.errorMessage!!.contains("Engine lỗi:"))
        assertTrue(state.errorMessage!!.contains("yolo boom"))
    }

    @Test
    fun changingModeOrImage_clearsPreviousOverlay() = runTest(dispatcher) {
        val viewModel = viewModelWithBothImages(FakeExecutor())
        viewModel.runAnalysis()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.hasAnalysis)

        viewModel.selectMode(YoloMode.SEGMENTATION)
        assertFalse(viewModel.uiState.value.hasAnalysis)
        assertNull(viewModel.uiState.value.beforeOverlaySummary)

        viewModel.runAnalysis()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.hasAnalysis)

        viewModel.onImageSelected(ImageSlot.AFTER, TestBitmaps.fake())
        assertFalse(viewModel.uiState.value.hasAnalysis)
    }

    @Test
    fun restoreBeforeToAfter_populatesAfterBitmap() = runTest(dispatcher) {
        val restoredBitmap = TestBitmaps.fake()
        val restoreExec = FakeRestoreExecutor(
            Result.success(
                RestorationOutcome(
                    bitmap = restoredBitmap,
                    backend = RestorationEngine.Backend.CPU,
                    fallbackReason = "GPU unsupported",
                    elapsedMs = 420L,
                ),
            ),
        )
        val viewModel = YoloEvaluationViewModel(
            executor = FakeExecutor(),
            restoreExecutor = restoreExec,
            isMock = false,
        )
        viewModel.onImageSelected(ImageSlot.BEFORE, TestBitmaps.fake())

        viewModel.restoreBeforeToAfter()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(1, restoreExec.calls)
        assertFalse(state.isRestoringPair)
        assertEquals(restoredBitmap, state.afterBitmap)
        assertTrue(state.canAnalyze)
    }

    @Test
    fun runEvaluation_populatesSeparateBoxAndMaskMapResults() = runTest(dispatcher) {
        val fakeOutcome = EvaluationOutcome(
            boxMap = MapResult(
                kind = MapKind.BOX,
                before = MapMetrics(0.28f, 0.25f),
                after = MapMetrics(0.49f, 0.41f),
                sampleCount = 15,
                perDegradation = listOf(
                    DegradationMapResult("denoising", 3, MapMetrics(0.54f, 0.51f), MapMetrics(0.75f, 0.68f)),
                ),
            ),
            maskMap = MapResult(
                kind = MapKind.MASK,
                before = MapMetrics(0.37f, 0.26f),
                after = MapMetrics(0.55f, 0.44f),
                sampleCount = 15,
                perDegradation = listOf(
                    DegradationMapResult("denoising", 3, MapMetrics(0.60f, 0.48f), MapMetrics(0.79f, 0.62f)),
                ),
            ),
            sampleCount = 15,
            requestedBackend = RestorationEngine.Backend.AUTO,
            actualBackend = RestorationEngine.Backend.CPU,
            fallbackReason = "GPU delegate unsupported",
            elapsedMs = 12300L,
        )
        val evalExec = FakeEvaluationExecutor(Result.success(fakeOutcome))
        val viewModel = viewModelWithBothImages(
            executor = FakeExecutor(),
            evaluationExecutor = evalExec,
            isMock = false,
        )

        viewModel.runEvaluation()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(1, evalExec.calls)
        assertFalse(state.isEvaluating)
        assertNull(state.errorMessage)
        assertNotNull(state.evaluationOutcome)
        assertEquals(MapKind.BOX, state.evaluationOutcome!!.boxMap.kind)
        assertEquals(MapKind.MASK, state.evaluationOutcome!!.maskMap.kind)
        assertEquals(0.49f, state.evaluationOutcome!!.boxMap.after.map50, 1e-5f)
        assertEquals(0.55f, state.evaluationOutcome!!.maskMap.after.map50, 1e-5f)
        assertEquals(15, state.evaluationOutcome!!.sampleCount)
        assertTrue(state.evaluationMessage!!.contains("CPU"))
    }

    @Test
    fun cancelEvaluation_stopsJobCleanly() = runTest(dispatcher) {
        val evalExec = FakeEvaluationExecutor(
            outcome = Result.failure(IllegalStateException("unused")),
            suspendForever = true,
        )
        val viewModel = viewModelWithBothImages(
            executor = FakeExecutor(),
            evaluationExecutor = evalExec,
            isMock = false,
        )

        viewModel.runEvaluation()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.isEvaluating)

        viewModel.cancel()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.isEvaluating)
        assertFalse(state.cancelRequested)
        assertNull(state.infoMessage)
        assertTrue(state.evaluationMessage!!.contains("Đã hủy đánh giá"))

        viewModel.runEvaluation()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.isEvaluating)
        assertNull(viewModel.uiState.value.infoMessage)
        viewModel.cancel()
        advanceUntilIdle()
    }

    @Test
    fun mockModeEvaluation_neverFabricatesNumbers() = runTest(dispatcher) {
        val executor = FakeExecutor()
        val viewModel = viewModelWithBothImages(executor, isMock = true)

        viewModel.runEvaluation()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertNull(state.evaluationOutcome)
        assertTrue(state.evaluationMessage!!.contains("không điền số giả"))
        assertEquals(0, executor.detectCalls)
    }
}
