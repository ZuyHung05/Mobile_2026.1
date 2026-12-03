package vn.tv3.instructir.benchmark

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
import vn.tv3.instructir.restoration.TestImage

@OptIn(ExperimentalCoroutinesApi::class)
class BenchmarkViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val emulator = DeviceInfo(model = "sdk_gphone64_x86_64", isEmulator = true)
    private val denoisingImage = TestImage(
        assetPath = "test_images/denoising.png",
        fileName = "denoising.png",
        width = 240,
        height = 240,
        suggestedTask = RestorationEngine.Task.DENOISING,
    )
    private val deblurringImage = TestImage(
        assetPath = "test_images/deblurring.png",
        fileName = "deblurring.png",
        width = 1280,
        height = 720,
        suggestedTask = RestorationEngine.Task.DEBLURRING,
    )

    private class FakeExecutor(
        private val result: Result<BenchmarkOutcome>? = null,
        private val suspendForever: Boolean = false,
        private val progressToEmit: BenchmarkProgress? = null,
    ) : BenchmarkExecutor {
        var calls = 0
        var lastConfig: BenchmarkConfig? = null
        var lastBitmap: Bitmap? = null

        override suspend fun run(
            config: BenchmarkConfig,
            bitmap: Bitmap?,
            onProgress: (BenchmarkProgress) -> Unit,
        ): Result<BenchmarkOutcome> {
            calls += 1
            lastConfig = config
            lastBitmap = bitmap
            progressToEmit?.let(onProgress)
            if (suspendForever) awaitCancellation()
            return result ?: Result.failure(IllegalStateException("no result configured"))
        }
    }

    private fun outcome(
        backend: RestorationEngine.Backend = RestorationEngine.Backend.CPU,
        fallbackReason: String? = null,
        averageMs: Double = 623.4,
        warmupRuns: Int = 5,
        measuredRuns: Int = 50,
        width: Int = 240,
        height: Int = 240,
    ) = BenchmarkOutcome(
        averageMs = averageMs,
        minMs = 600,
        maxMs = 700,
        medianMs = 620.0,
        samplesMs = List(measuredRuns) { averageMs.toLong() },
        warmupRuns = warmupRuns,
        measuredRuns = measuredRuns,
        actualBackend = backend,
        fallbackReason = fallbackReason,
        engineInitMs = 850,
        totalElapsedMs = 35_000,
        imageWidth = width,
        imageHeight = height,
    )

    private fun viewModel(
        executor: BenchmarkExecutor,
        loader: BenchmarkImageLoader = BenchmarkImageLoader { TestBitmaps.fake() },
    ) = BenchmarkViewModel(executor, loader, emulator)

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun runWithoutImage_showsErrorWithoutCallingExecutor() = runTest(dispatcher) {
        val executor = FakeExecutor()
        val model = viewModel(executor)

        model.runBenchmark()
        advanceUntilIdle()

        val state = model.uiState.value
        assertFalse(state.isRunning)
        assertFalse(state.canRun)
        assertNotNull(state.errorMessage)
        assertTrue(state.errorMessage!!.contains("Chưa chọn ảnh test"))
        assertEquals(0, executor.calls)
    }

    @Test
    fun testImagesLoaded_selectsDenoisingByDefault() = runTest(dispatcher) {
        val model = viewModel(FakeExecutor())

        model.onTestImagesLoaded(listOf(deblurringImage, denoisingImage))

        val state = model.uiState.value
        assertEquals(2, state.testImages.size)
        assertEquals("denoising.png", state.selectedImage?.fileName)
        assertTrue(state.canRun)
    }

    @Test
    fun testImagesLoaded_keepsExistingSelection() = runTest(dispatcher) {
        val model = viewModel(FakeExecutor())
        model.onTestImagesLoaded(listOf(denoisingImage, deblurringImage))
        model.selectImage(deblurringImage)

        model.onTestImagesLoaded(listOf(deblurringImage, denoisingImage))

        assertEquals("deblurring.png", model.uiState.value.selectedImage?.fileName)
    }

    @Test
    fun success_updatesResultWithRealFieldsAndEmulatorLabel() = runTest(dispatcher) {
        val executor = FakeExecutor(result = Result.success(outcome()))
        val model = viewModel(executor)
        model.onTestImagesLoaded(listOf(denoisingImage))

        model.runBenchmark()
        advanceUntilIdle()

        val state = model.uiState.value
        assertFalse(state.isRunning)
        assertNull(state.errorMessage)
        val result = state.result!!
        assertEquals("623.4", result.averageLabel)
        assertEquals(50, result.measuredRuns)
        assertEquals(5, result.warmupRuns)
        assertEquals("sdk_gphone64_x86_64", result.deviceModel)
        assertEquals("Emulator CPU", result.deviceLabel)
        assertEquals(RestorationEngine.Backend.CPU, result.actualBackend)
        assertFalse(result.isMultiPatch)
        assertTrue(result.latencyLabel.contains("end-to-end latency"))
        assertTrue(state.infoMessage!!.contains("Benchmark hoàn tất"))

        // Cấu hình chuyền xuống executor phải khớp lựa chọn trên UI.
        assertEquals(RestorationEngine.Task.DENOISING, executor.lastConfig?.task)
        assertEquals(RestorationEngine.Backend.CPU, executor.lastConfig?.backend)
        assertEquals(240, executor.lastConfig?.imageWidth)
        assertEquals(240, executor.lastConfig?.imageHeight)
        assertNotNull(executor.lastBitmap)
    }

    @Test
    fun autoFallback_isDisplayedAsCpuWithReason_notGpu() = runTest(dispatcher) {
        val executor = FakeExecutor(
            result = Result.success(
                outcome(
                    backend = RestorationEngine.Backend.CPU,
                    fallbackReason = "GPU initialization failed: unsupported",
                ),
            ),
        )
        val model = viewModel(executor)
        model.onTestImagesLoaded(listOf(denoisingImage))
        model.selectBackend(RestorationEngine.Backend.AUTO)

        model.runBenchmark()
        advanceUntilIdle()

        val result = model.uiState.value.result!!
        assertEquals(RestorationEngine.Backend.CPU, result.actualBackend)
        assertEquals("Emulator CPU", result.deviceLabel)
        assertEquals("GPU initialization failed: unsupported", result.fallbackReason)
        assertFalse(result.deviceLabel.contains("GPU"))
    }

    @Test
    fun gpuInitFailure_isShownAsClearErrorWithoutResult() = runTest(dispatcher) {
        val executor = FakeExecutor(
            result = Result.failure(
                IllegalStateException(
                    "GPU initialization failed",
                    IllegalStateException("GPU delegate reports device unsupported"),
                ),
            ),
        )
        val model = viewModel(executor)
        model.onTestImagesLoaded(listOf(denoisingImage))
        model.selectBackend(RestorationEngine.Backend.GPU)

        model.runBenchmark()
        advanceUntilIdle()

        val state = model.uiState.value
        assertFalse(state.isRunning)
        assertNull(state.result)
        assertNull(state.infoMessage)
        assertNotNull(state.errorMessage)
        assertTrue(state.errorMessage!!.startsWith("Không chạy được benchmark: Engine lỗi:"))
        assertTrue(state.errorMessage!!.contains("GPU delegate reports device unsupported"))
    }

    @Test
    fun imageLoadFailure_isShownAsErrorWithoutCallingExecutor() = runTest(dispatcher) {
        val executor = FakeExecutor()
        val model = viewModel(executor, loader = BenchmarkImageLoader { null })
        model.onTestImagesLoaded(listOf(denoisingImage))

        model.runBenchmark()
        advanceUntilIdle()

        val state = model.uiState.value
        assertFalse(state.isRunning)
        assertNull(state.result)
        assertTrue(state.errorMessage!!.contains("Không đọc được ảnh test"))
        assertEquals(0, executor.calls)
    }

    @Test
    fun progress_isShownFromExecutorCallback() = runTest(dispatcher) {
        val executor = FakeExecutor(
            suspendForever = true,
            progressToEmit = BenchmarkProgress(BenchmarkPhase.WARMING_UP, 3, 5),
        )
        val model = viewModel(executor)
        model.onTestImagesLoaded(listOf(denoisingImage))

        model.runBenchmark()
        advanceUntilIdle()

        assertTrue(model.uiState.value.isRunning)
        assertEquals("Warm-up 3/5", model.uiState.value.progressLabel)

        model.cancel()
        advanceUntilIdle()
    }

    @Test
    fun cancel_stopsRunAndReportsCancelled() = runTest(dispatcher) {
        val executor = FakeExecutor(suspendForever = true)
        val model = viewModel(executor)
        model.onTestImagesLoaded(listOf(denoisingImage))

        model.runBenchmark()
        advanceUntilIdle()
        assertTrue(model.uiState.value.isRunning)

        model.cancel()
        advanceUntilIdle()

        val state = model.uiState.value
        assertFalse(state.isRunning)
        assertFalse(state.cancelRequested)
        assertNull(state.result)
        assertNotNull(state.infoMessage)
        assertTrue(state.infoMessage!!.contains("Đã hủy benchmark"))
    }

    @Test
    fun selectorsAndImage_areIgnoredWhileRunning() = runTest(dispatcher) {
        val executor = FakeExecutor(suspendForever = true)
        val model = viewModel(executor)
        model.onTestImagesLoaded(listOf(denoisingImage, deblurringImage))

        model.runBenchmark()
        advanceUntilIdle()

        model.selectTask(RestorationEngine.Task.LOW_LIGHT)
        model.selectBackend(RestorationEngine.Backend.GPU)
        model.selectImage(deblurringImage)

        val state = model.uiState.value
        assertEquals(RestorationEngine.Task.DENOISING, state.task)
        assertEquals(RestorationEngine.Backend.CPU, state.backend)
        assertEquals("denoising.png", state.selectedImage?.fileName)

        model.cancel()
        advanceUntilIdle()
    }

    @Test
    fun multiPatchResult_isLabelledEndToEnd() = runTest(dispatcher) {
        val executor = FakeExecutor(
            result = Result.success(
                outcome(width = 1280, height = 720),
            ),
        )
        val model = viewModel(executor)
        model.onTestImagesLoaded(listOf(denoisingImage, deblurringImage))
        model.selectImage(deblurringImage)

        model.runBenchmark()
        advanceUntilIdle()

        val result = model.uiState.value.result!!
        assertTrue(result.isMultiPatch)
        assertTrue(result.latencyLabel.contains("end-to-end latency"))
        assertTrue(result.latencyLabel.contains("nhiều patch"))
        assertEquals(1280, executor.lastConfig?.imageWidth)
        assertEquals(720, executor.lastConfig?.imageHeight)
    }

    @Test
    fun changingConfig_clearsStaleResult() = runTest(dispatcher) {
        val executor = FakeExecutor(result = Result.success(outcome()))
        val model = viewModel(executor)
        model.onTestImagesLoaded(listOf(denoisingImage, deblurringImage))
        model.runBenchmark()
        advanceUntilIdle()
        assertNotNull(model.uiState.value.result)

        model.selectBackend(RestorationEngine.Backend.AUTO)
        assertNull(model.uiState.value.result)

        model.runBenchmark()
        advanceUntilIdle()
        assertNotNull(model.uiState.value.result)

        model.selectTask(RestorationEngine.Task.DEBLURRING)
        assertNull(model.uiState.value.result)
    }

    @Test
    fun idleState_hasNoFakeBenchmarkNumbers() {
        val state = BenchmarkUiState()
        assertNull(state.result)
        assertNull(state.progressLabel)
        assertNull(state.errorMessage)
        assertNull(state.infoMessage)
    }
}
