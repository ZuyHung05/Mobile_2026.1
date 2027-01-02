package vn.tv3.instructir.restoration

import android.graphics.Bitmap
import java.io.IOException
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
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import vn.tv1.restoration.RestorationEngine
import vn.tv3.instructir.TestBitmaps

@OptIn(ExperimentalCoroutinesApi::class)
class RestorationViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    private class FakeExecutor(
        private val result: Result<RestorationOutcome>? = null,
        private val suspendForever: Boolean = false,
    ) : RestoreExecutor {
        var calls = 0
        var lastMaxWorkingDimension: Int? = -1

        override suspend fun restore(
            backend: RestorationEngine.Backend,
            task: RestorationEngine.Task,
            bitmap: Bitmap?,
        ): Result<RestorationOutcome> = restore(backend, task, bitmap, null)

        override suspend fun restore(
            backend: RestorationEngine.Backend,
            task: RestorationEngine.Task,
            bitmap: Bitmap?,
            maxWorkingDimension: Int?,
        ): Result<RestorationOutcome> {
            calls += 1
            lastMaxWorkingDimension = maxWorkingDimension
            if (suspendForever) awaitCancellation()
            return result ?: Result.failure(IllegalStateException("no result configured"))
        }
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
    fun sampleSuggestsTaskWhileLibrarySelectionKeepsManualChoice() {
        val viewModel = RestorationViewModel(FakeExecutor())
        viewModel.onImageSelected(TestBitmaps.fake(), RestorationEngine.Task.LOW_LIGHT)
        assertEquals(RestorationEngine.Task.LOW_LIGHT, viewModel.uiState.value.task)
        viewModel.selectTask(RestorationEngine.Task.DEHAZING)
        viewModel.onImageSelected(TestBitmaps.fake())
        assertEquals(RestorationEngine.Task.DEHAZING, viewModel.uiState.value.task)
    }

    @Test
    fun nullImage_showsErrorWithoutCallingExecutor() = runTest(dispatcher) {
        val executor = FakeExecutor()
        val viewModel = RestorationViewModel(executor)

        viewModel.runRestore()

        val state = viewModel.uiState.value
        assertFalse(state.isRunning)
        assertFalse(state.cancelRequested)
        assertNotNull(state.errorMessage)
        assertTrue(state.errorMessage!!.contains("Chưa có ảnh đầu vào"))
        assertEquals(0, executor.calls)
    }

    @Test
    fun gpuDelegateFailure_doesNotBlameTheInputImage() {
        val error = IllegalArgumentException(
            "Failed to apply delegate: TfLiteGpuDelegate Init: Mean calculation is supported only for height and width.",
        )
        for (failure in listOf(error, IllegalStateException("GPU initialization failed", error))) {
            val message = failure.toUserMessage()
            assertTrue(message.contains("GPU"))
            assertTrue(message.contains("CPU"))
            assertFalse(message.contains("Dữ liệu đầu vào"))
        }
    }

    @Test
    fun engineFailure_isShownInStateAndNotThrown() = runTest(dispatcher) {
        val executor = FakeExecutor(
            result = Result.failure(IllegalStateException("GPU initialization failed")),
        )
        val viewModel = RestorationViewModel(executor)
        viewModel.onImageSelected(TestBitmaps.fake())

        viewModel.runRestore()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.isRunning)
        assertFalse(state.cancelRequested)
        assertNull(state.outputBitmap)
        assertNotNull(state.errorMessage)
        assertTrue(state.errorMessage!!.contains("GPU initialization failed"))
        assertTrue(state.errorMessage!!.startsWith("Engine lỗi"))
        assertEquals(1, executor.calls)
    }

    @Test
    fun success_updatesBitmapBackendAndElapsed() = runTest(dispatcher) {
        val output = TestBitmaps.fake()
        val executor = FakeExecutor(
            result = Result.success(
                RestorationOutcome(
                    bitmap = output,
                    backend = RestorationEngine.Backend.CPU,
                    fallbackReason = "GPU initialization failed: unsupported",
                    elapsedMs = 1234L,
                    partitionKnown = true,
                    fullGpu = false,
                    gpuOpCount = 0,
                    totalOpCount = -1,
                    gpuPercentage = 0f,
                ),
            ),
        )
        val viewModel = RestorationViewModel(executor)
        viewModel.onImageSelected(TestBitmaps.fake())

        viewModel.runRestore()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.isRunning)
        assertSame(output, state.outputBitmap)
        assertEquals(RestorationEngine.Backend.CPU, state.actualBackend)
        assertEquals("GPU initialization failed: unsupported", state.fallbackReason)
        assertEquals(1234L, state.elapsedMs)
        // Thông tin phân vùng từ engine được giữ nguyên; CPU (kể cả fallback) là 0% op GPU.
        assertEquals(true, state.partitionKnown)
        assertEquals(false, state.fullGpu)
        assertEquals(0, state.gpuOpCount)
        assertEquals(-1, state.totalOpCount)
        assertEquals(0f, state.gpuPercentage)
        assertEquals("CPU (0% op GPU)", state.partitionSummary)
        assertNull(state.errorMessage)
        assertNotNull(state.infoMessage)
        assertEquals(1, executor.calls)
    }

    @Test
    fun partitionSummary_gpuWithoutPartitionInfo_reportsUnknown() = runTest(dispatcher) {
        val executor = FakeExecutor(
            result = Result.success(
                RestorationOutcome(
                    bitmap = TestBitmaps.fake(),
                    backend = RestorationEngine.Backend.GPU,
                    fallbackReason = null,
                    elapsedMs = 500L,
                    partitionKnown = false,
                    fullGpu = false,
                    gpuOpCount = -1,
                    totalOpCount = -1,
                    gpuPercentage = -1f,
                ),
            ),
        )
        val viewModel = RestorationViewModel(executor)
        viewModel.onImageSelected(TestBitmaps.fake())

        viewModel.runRestore()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(RestorationEngine.Backend.GPU, state.actualBackend)
        assertEquals(
            "Chưa xác định — probe native không đo được số op GPU/CPU",
            state.partitionSummary,
        )
    }

    @Test
    fun partitionSummary_fullGpu_reportsFullGpu() = runTest(dispatcher) {
        val executor = FakeExecutor(
            result = Result.success(
                RestorationOutcome(
                    bitmap = TestBitmaps.fake(),
                    backend = RestorationEngine.Backend.GPU,
                    fallbackReason = null,
                    elapsedMs = 500L,
                    partitionKnown = true,
                    fullGpu = true,
                    gpuOpCount = 42,
                    totalOpCount = 42,
                    gpuPercentage = 100f,
                ),
            ),
        )
        val viewModel = RestorationViewModel(executor)
        viewModel.onImageSelected(TestBitmaps.fake())

        viewModel.runRestore()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(RestorationEngine.Backend.GPU, state.actualBackend)
        assertEquals("Full GPU (engine xác nhận 100% op)", state.partitionSummary)
    }

    @Test
    fun partitionSummary_partialGpu_reportsHybrid() = runTest(dispatcher) {
        val executor = FakeExecutor(
            result = Result.success(
                RestorationOutcome(
                    bitmap = TestBitmaps.fake(),
                    backend = RestorationEngine.Backend.GPU,
                    fallbackReason = null,
                    elapsedMs = 500L,
                    partitionKnown = true,
                    fullGpu = false,
                    gpuOpCount = 30,
                    totalOpCount = 42,
                    gpuPercentage = 71.4f,
                ),
            ),
        )
        val viewModel = RestorationViewModel(executor)
        viewModel.onImageSelected(TestBitmaps.fake())

        viewModel.runRestore()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(RestorationEngine.Backend.GPU, state.actualBackend)
        assertEquals("Hybrid (một phần op chạy GPU)", state.partitionSummary)
    }

    @Test
    fun cancel_stopsRunningJobAndReportsCancelled() = runTest(dispatcher) {
        val executor = FakeExecutor(suspendForever = true)
        val viewModel = RestorationViewModel(executor)
        viewModel.onImageSelected(TestBitmaps.fake())

        viewModel.runRestore()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.isRunning)

        viewModel.cancel()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.isRunning)
        assertFalse(state.cancelRequested)
        assertNull(state.errorMessage)
        assertNotNull(state.infoMessage)
        assertTrue(state.infoMessage!!.contains("Đã hủy"))
    }

    @Test
    fun selectors_areIgnoredWhileRunning() = runTest(dispatcher) {
        val executor = FakeExecutor(suspendForever = true)
        val viewModel = RestorationViewModel(executor)
        viewModel.onImageSelected(TestBitmaps.fake())

        viewModel.runRestore()
        advanceUntilIdle()

        viewModel.selectTask(RestorationEngine.Task.LOW_LIGHT)
        viewModel.selectBackend(RestorationEngine.Backend.GPU)
        viewModel.setImproveQualityResize(true)

        assertEquals(RestorationEngine.Task.DENOISING, viewModel.uiState.value.task)
        assertEquals(RestorationEngine.Backend.AUTO, viewModel.uiState.value.backend)
        assertFalse(viewModel.uiState.value.improveQualityResize)
    }

    @Test
    fun improveQualityResize_defaultsOff_andPasses1024WhenEnabled() = runTest(dispatcher) {
        val executor = FakeExecutor(
            result = Result.success(
                RestorationOutcome(
                    bitmap = TestBitmaps.fake(),
                    backend = RestorationEngine.Backend.GPU,
                    fallbackReason = null,
                    elapsedMs = 400L,
                    workingWidth = 1024,
                    workingHeight = 576,
                ),
            ),
        )
        val viewModel = RestorationViewModel(executor)
        assertFalse(viewModel.uiState.value.improveQualityResize)
        viewModel.onImageSelected(TestBitmaps.fake())

        viewModel.runRestore()
        advanceUntilIdle()
        assertNull(executor.lastMaxWorkingDimension)

        viewModel.setImproveQualityResize(true)
        assertTrue(viewModel.uiState.value.improveQualityResize)
        viewModel.runRestore()
        advanceUntilIdle()
        assertEquals(RestorationRunner.OPTIMAL_MAX_WORKING_DIMENSION, executor.lastMaxWorkingDimension)
        assertEquals("1024×576", viewModel.uiState.value.workingSizeLabel)
    }

    @Test
    fun saveOutput_withoutOutput_doesNothing() = runTest(dispatcher) {
        var saves = 0
        val saver = OutputSaver { _, _ ->
            saves += 1
            "unused.png"
        }
        val viewModel = RestorationViewModel(FakeExecutor(), saver)

        viewModel.saveOutput()
        advanceUntilIdle()

        assertEquals(0, saves)
        assertFalse(viewModel.uiState.value.isSaving)
    }

    @Test
    fun saveOutput_usesTheTaskThatProducedTheBitmap() = runTest(dispatcher) {
        val output = TestBitmaps.fake()
        val saved = mutableListOf<Pair<Bitmap, String>>()
        val saver = OutputSaver { bitmap, name ->
            saved += bitmap to name
            name
        }
        val viewModel = RestorationViewModel(
            FakeExecutor(
                Result.success(
                    RestorationOutcome(
                        bitmap = output,
                        backend = RestorationEngine.Backend.CPU,
                        fallbackReason = null,
                        elapsedMs = 10L,
                    ),
                ),
            ),
            saver,
        )
        viewModel.onImageSelected(TestBitmaps.fake())
        viewModel.runRestore()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.canSave)

        viewModel.selectTask(RestorationEngine.Task.LOW_LIGHT)
        viewModel.saveOutput()
        advanceUntilIdle()

        assertEquals(1, saved.size)
        assertSame(output, saved.single().first)
        assertTrue(saved.single().second.startsWith("instructir_denoising_"))
        assertTrue(saved.single().second.endsWith(".png"))
        assertTrue(
            viewModel.uiState.value.infoMessage!!.contains("Đã lưu ảnh vào Pictures/InstructIR/"),
        )
        assertFalse(viewModel.uiState.value.isSaving)
        assertNull(viewModel.uiState.value.errorMessage)
    }

    @Test
    fun saveOutput_failureShowsErrorAndClearsSaving() = runTest(dispatcher) {
        val viewModel = RestorationViewModel(
            FakeExecutor(
                Result.success(
                    RestorationOutcome(
                        bitmap = TestBitmaps.fake(),
                        backend = RestorationEngine.Backend.CPU,
                        fallbackReason = null,
                        elapsedMs = 5L,
                    ),
                ),
            ),
            OutputSaver { _, _ -> throw IOException("disk full") },
        )
        viewModel.onImageSelected(TestBitmaps.fake())
        viewModel.runRestore()
        advanceUntilIdle()

        viewModel.saveOutput()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.isSaving)
        assertNotNull(state.errorMessage)
        assertTrue(state.errorMessage!!.contains("Lưu ảnh thất bại"))
        assertTrue(state.errorMessage!!.contains("disk full"))
    }
}
