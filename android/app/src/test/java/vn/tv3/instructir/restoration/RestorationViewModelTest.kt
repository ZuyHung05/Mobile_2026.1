package vn.tv3.instructir.restoration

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

        override suspend fun restore(
            backend: RestorationEngine.Backend,
            task: RestorationEngine.Task,
            bitmap: Bitmap?,
        ): Result<RestorationOutcome> {
            calls += 1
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
        assertNull(state.errorMessage)
        assertNotNull(state.infoMessage)
        assertEquals(1, executor.calls)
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

        assertEquals(RestorationEngine.Task.DENOISING, viewModel.uiState.value.task)
        assertEquals(RestorationEngine.Backend.AUTO, viewModel.uiState.value.backend)
    }
}
