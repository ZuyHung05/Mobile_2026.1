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
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import vn.tv1.restoration.RestorationEngine
import vn.tv3.instructir.TestBitmaps
import vn.tv3.instructir.benchmark.BenchmarkScenario.CPU_ONLY
import vn.tv3.instructir.benchmark.BenchmarkScenario.FULL_GPU
import vn.tv3.instructir.benchmark.BenchmarkScenario.HYBRID
import vn.tv3.instructir.restoration.TestImage

@OptIn(ExperimentalCoroutinesApi::class)
class BenchmarkViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val emulator = DeviceInfo(model = "sdk_gphone64_x86_64", isEmulator = true)
    private val realDevice = DeviceInfo(model = "SM-S918B", isEmulator = false)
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
        private val resultFor: ((BenchmarkConfig) -> Result<BenchmarkOutcome>)? = null,
    ) : BenchmarkExecutor {
        var calls = 0
        var lastConfig: BenchmarkConfig? = null
        var lastBitmap: Bitmap? = null
        val configs = mutableListOf<BenchmarkConfig>()

        override suspend fun run(
            config: BenchmarkConfig,
            bitmap: Bitmap?,
            onProgress: (BenchmarkProgress) -> Unit,
        ): Result<BenchmarkOutcome> {
            calls += 1
            lastConfig = config
            lastBitmap = bitmap
            configs += config
            progressToEmit?.let(onProgress)
            if (suspendForever) awaitCancellation()
            return resultFor?.invoke(config)
                ?: result
                ?: Result.failure(IllegalStateException("no result configured"))
        }
    }

    private fun outcome(
        backend: RestorationEngine.Backend = RestorationEngine.Backend.CPU,
        fallbackReason: String? = null,
        partitionKnown: Boolean = backend == RestorationEngine.Backend.CPU,
        fullGpu: Boolean = false,
        gpuOpCount: Int = if (backend == RestorationEngine.Backend.CPU) 0 else -1,
        totalOpCount: Int = -1,
        gpuPercentage: Float = if (backend == RestorationEngine.Backend.CPU) 0f else -1f,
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
        partitionKnown = partitionKnown,
        fullGpu = fullGpu,
        gpuOpCount = gpuOpCount,
        totalOpCount = totalOpCount,
        gpuPercentage = gpuPercentage,
        engineInitMs = 850,
        totalElapsedMs = 35_000,
        imageWidth = width,
        imageHeight = height,
    )

    private fun viewModel(
        executor: BenchmarkExecutor,
        loader: BenchmarkImageLoader = BenchmarkImageLoader { TestBitmaps.fake() },
        deviceInfo: DeviceInfo = emulator,
    ) = BenchmarkViewModel(executor, loader, deviceInfo)

    private fun BenchmarkUiState.scenario(scenario: BenchmarkScenario): ScenarioUiState =
        scenarioState(scenario)

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun initialState_allScenariosIdleRunnableWithoutNumbers() {
        val state = BenchmarkUiState()

        assertEquals(4, state.scenarioStates.size)
        assertEquals(
            listOf(
                BenchmarkScenario.FULL_GPU,
                BenchmarkScenario.HYBRID,
                BenchmarkScenario.CPU_ONLY,
                BenchmarkScenario.AUTO,
            ),
            BenchmarkScenario.displayOrder,
        )
        // Các kịch bản (kể cả Hybrid) đều chưa chạy và không có số liệu giả.
        assertTrue(state.scenarioStates.values.all { it.status == ScenarioStatus.IDLE })
        assertTrue(state.scenarioStates.values.all { it.result == null })
        assertTrue(state.scenarioStates.values.all { it.pendingReason == null })

        val model = viewModel(FakeExecutor())
        model.onTestImagesLoaded(listOf(denoisingImage))
        val loaded = model.uiState.value
        assertTrue("Full GPU phải chạy được", loaded.canRunScenario(FULL_GPU))
        assertTrue("Hybrid phải chạy được (dùng cấu hình GPU)", loaded.canRunScenario(HYBRID))
        assertTrue("CPU-only phải chạy được", loaded.canRunScenario(CPU_ONLY))
    }

    @Test
    fun autoUsesActualBackendAndReportsFallback() = runTest(dispatcher) {
        val executor = FakeExecutor(result = Result.success(outcome(fallbackReason = "unsupported")))
        val model = viewModel(executor)
        model.onTestImagesLoaded(listOf(denoisingImage))
        model.runBenchmark(BenchmarkScenario.AUTO)
        advanceUntilIdle()
        assertEquals(RestorationEngine.Backend.AUTO, executor.lastConfig?.backend)
        val result = model.uiState.value.scenario(BenchmarkScenario.AUTO).result!!
        assertEquals("CPU", result.partitionLabel)
        assertEquals("unsupported", result.fallbackReason)
    }

    @Test
    fun runWithoutImage_showsErrorWithoutCallingExecutor() = runTest(dispatcher) {
        val executor = FakeExecutor()
        val model = viewModel(executor)

        model.runBenchmark(BenchmarkScenario.CPU_ONLY)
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
        assertEquals(RestorationEngine.Task.DEBLURRING, model.uiState.value.task)
        model.selectTask(RestorationEngine.Task.DERAINING)
        model.onTestImagesLoaded(listOf(deblurringImage, denoisingImage))
        assertEquals(RestorationEngine.Task.DERAINING, model.uiState.value.task)
    }

    @Test
    fun cpuOnly_success_showsRealAverageWithEmulatorCpuLabel() = runTest(dispatcher) {
        val executor = FakeExecutor(result = Result.success(outcome()))
        val model = viewModel(executor)
        model.onTestImagesLoaded(listOf(denoisingImage))

        model.runBenchmark(BenchmarkScenario.CPU_ONLY)
        advanceUntilIdle()

        val state = model.uiState.value
        assertFalse(state.isRunning)
        assertNull(state.errorMessage)
        val cpu = state.scenario(CPU_ONLY)
        assertEquals(ScenarioStatus.SUCCESS, cpu.status)
        val result = cpu.result!!
        assertEquals("623.4", result.averageLabel)
        assertEquals(50, result.measuredRuns)
        assertEquals(5, result.warmupRuns)
        assertEquals("sdk_gphone64_x86_64", result.deviceModel)
        assertEquals("Emulator CPU", result.deviceLabel)
        assertEquals(RestorationEngine.Backend.CPU, result.actualBackend)
        assertNull(result.fallbackReason)
        assertTrue(result.partitionKnown)
        assertFalse(result.fullGpu)
        assertEquals("CPU", result.partitionLabel)
        assertEquals(600L, result.minMs)
        assertEquals(700L, result.maxMs)
        assertEquals("620.0", result.medianLabel)
        assertEquals(850L, result.engineInitMs)
        assertFalse(result.isMultiPatch)
        assertTrue(result.latencyLabel.contains("end-to-end latency"))
        assertTrue(state.infoMessage!!.contains("Benchmark CPU-only hoàn tất"))

        // Cấu hình chuyền xuống executor phải khớp lựa chọn trên UI.
        assertEquals(RestorationEngine.Task.DENOISING, executor.lastConfig?.task)
        assertEquals(RestorationEngine.Backend.CPU, executor.lastConfig?.backend)
        assertEquals(240, executor.lastConfig?.imageWidth)
        assertEquals(240, executor.lastConfig?.imageHeight)
        assertNotNull(executor.lastBitmap)

        // Hai kịch bản còn lại không bị ảnh hưởng.
        assertEquals(ScenarioStatus.IDLE, state.scenario(FULL_GPU).status)
        assertNull(state.scenario(FULL_GPU).result)
        assertEquals(ScenarioStatus.IDLE, state.scenario(HYBRID).status)
        assertNull(state.scenario(HYBRID).result)
    }

    @Test
    fun fullGpu_initFailure_showsClearError_andPendingCardWithoutNumbers() = runTest(dispatcher) {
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

        model.runBenchmark(BenchmarkScenario.FULL_GPU)
        advanceUntilIdle()

        val state = model.uiState.value
        assertFalse(state.isRunning)
        assertNull(state.errorMessage)
        val gpu = state.scenario(FULL_GPU)
        assertEquals(ScenarioStatus.PENDING, gpu.status)
        assertNull("GPU fail tuyệt đối không được điền số", gpu.result)

        val error = gpu.errorMessage!!
        assertTrue(error.startsWith("Không chạy được benchmark Full GPU: Engine lỗi:"))
        assertTrue(error.contains("GPU delegate reports device unsupported"))

        val reason = gpu.pendingReason!!
        assertTrue(reason.contains("GPU không khởi tạo được"))
        assertTrue(reason.contains("GPU delegate reports device unsupported"))

        // Đúng backend GPU được yêu cầu, không âm thầm fallback CPU.
        assertEquals(RestorationEngine.Backend.GPU, executor.lastConfig?.backend)
        // Card CPU-only vẫn chưa chạy và không có số.
        assertEquals(ScenarioStatus.IDLE, state.scenario(CPU_ONLY).status)
        assertNull(state.scenario(CPU_ONLY).result)
        // Có thể bấm chạy lại sau khi fail (không kẹt trạng thái).
        assertTrue(state.canRunScenario(FULL_GPU))
    }

    @Test
    fun fullGpu_successOnRealDevice_showsRealGpuResult_withUnknownPartitionLabel() = runTest(dispatcher) {
        val executor = FakeExecutor(
            result = Result.success(outcome(backend = RestorationEngine.Backend.GPU)),
        )
        val model = viewModel(executor, deviceInfo = realDevice)
        model.onTestImagesLoaded(listOf(denoisingImage))

        model.runBenchmark(BenchmarkScenario.FULL_GPU)
        advanceUntilIdle()

        val gpu = model.uiState.value.scenario(FULL_GPU)
        assertEquals(ScenarioStatus.SUCCESS, gpu.status)
        val result = gpu.result!!
        assertEquals(RestorationEngine.Backend.GPU, result.actualBackend)
        assertEquals("GPU (máy thật)", result.deviceLabel)
        assertNull(result.fallbackReason)
        assertEquals(RestorationEngine.Backend.GPU, executor.lastConfig?.backend)

        // Probe native không đo được (VD emulator thiếu GPU/native lib): không được khẳng định
        // Full GPU/Hybrid, chỉ hiển thị "phân vùng chưa xác định".
        assertFalse(result.partitionKnown)
        assertFalse(result.fullGpu)
        assertEquals("GPU — phân vùng chưa xác định", result.partitionLabel)
        assertNotEquals("Full GPU", result.partitionLabel)
        assertNotEquals("Hybrid", result.partitionLabel)
        assertTrue(result.partitionDetailLabel.contains("probe native không đo được số op GPU/CPU"))
    }

    @Test
    fun gpu_unknownPartition_isNeverLabelledFullGpuOrHybrid() = runTest(dispatcher) {
        val executor = FakeExecutor(
            result = Result.success(
                outcome(
                    backend = RestorationEngine.Backend.GPU,
                    partitionKnown = false,
                    fullGpu = false,
                    gpuOpCount = -1,
                    totalOpCount = -1,
                    gpuPercentage = -1f,
                ),
            ),
        )
        val model = viewModel(executor, deviceInfo = realDevice)
        model.onTestImagesLoaded(listOf(denoisingImage))

        model.runBenchmark(BenchmarkScenario.FULL_GPU)
        advanceUntilIdle()

        val result = model.uiState.value.scenario(FULL_GPU).result!!
        assertEquals(ScenarioStatus.SUCCESS, model.uiState.value.scenario(FULL_GPU).status)
        assertEquals("GPU — phân vùng chưa xác định", result.partitionLabel)
        assertFalse("GPU chưa rõ phân vùng không được gán Hybrid", result.partitionLabel.contains("Hybrid"))
        assertNotEquals("Full GPU", result.partitionLabel)
    }

    @Test
    fun gpu_knownFullPartition_isLabelledFullGpu() = runTest(dispatcher) {
        val executor = FakeExecutor(
            result = Result.success(
                outcome(
                    backend = RestorationEngine.Backend.GPU,
                    partitionKnown = true,
                    fullGpu = true,
                    gpuOpCount = 120,
                    totalOpCount = 120,
                    gpuPercentage = 100f,
                ),
            ),
        )
        val model = viewModel(executor, deviceInfo = realDevice)
        model.onTestImagesLoaded(listOf(denoisingImage))

        model.runBenchmark(BenchmarkScenario.FULL_GPU)
        advanceUntilIdle()

        val result = model.uiState.value.scenario(FULL_GPU).result!!
        assertTrue(result.partitionKnown)
        assertTrue(result.fullGpu)
        assertEquals("Full GPU", result.partitionLabel)
        assertEquals("120/120 op GPU (100%)", result.partitionDetailLabel)
    }

    @Test
    fun gpu_knownPartialPartition_isLabelledHybrid() = runTest(dispatcher) {
        val executor = FakeExecutor(
            result = Result.success(
                outcome(
                    backend = RestorationEngine.Backend.GPU,
                    partitionKnown = true,
                    fullGpu = false,
                    gpuOpCount = 40,
                    totalOpCount = 100,
                    gpuPercentage = 40f,
                ),
            ),
        )
        val model = viewModel(executor, deviceInfo = realDevice)
        model.onTestImagesLoaded(listOf(denoisingImage))

        model.runBenchmark(BenchmarkScenario.FULL_GPU)
        advanceUntilIdle()

        val result = model.uiState.value.scenario(FULL_GPU).result!!
        assertTrue(result.partitionKnown)
        assertFalse(result.fullGpu)
        assertEquals("Hybrid", result.partitionLabel)
        assertEquals("40/100 op GPU (40%)", result.partitionDetailLabel)
    }

    @Test
    fun cpu_withKnownPartition_isLabelledCpu_neverHybrid() = runTest(dispatcher) {
        val executor = FakeExecutor(
            result = Result.success(
                outcome(
                    backend = RestorationEngine.Backend.CPU,
                    partitionKnown = true,
                    fullGpu = false,
                    gpuOpCount = 0,
                    totalOpCount = -1,
                    gpuPercentage = 0f,
                ),
            ),
        )
        val model = viewModel(executor)
        model.onTestImagesLoaded(listOf(denoisingImage))

        model.runBenchmark(BenchmarkScenario.CPU_ONLY)
        advanceUntilIdle()

        val result = model.uiState.value.scenario(CPU_ONLY).result!!
        assertEquals("CPU", result.partitionLabel)
        assertNotEquals("Hybrid", result.partitionLabel)
        assertEquals("0% op GPU — toàn bộ graph chạy CPU", result.partitionDetailLabel)
    }

    @Test
    fun gpuScenario_reportingCpuFallback_isNeverLabelledGpu() = runTest(dispatcher) {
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

        model.runBenchmark(BenchmarkScenario.FULL_GPU)
        advanceUntilIdle()

        val result = model.uiState.value.scenario(FULL_GPU).result!!
        assertEquals(RestorationEngine.Backend.CPU, result.actualBackend)
        assertEquals("Emulator CPU", result.deviceLabel)
        assertEquals("GPU initialization failed: unsupported", result.fallbackReason)
        assertFalse(result.deviceLabel.contains("GPU"))
        // AUTO fallback là CPU đã xác minh: nhãn CPU, tuyệt đối không phải Hybrid/Full GPU.
        assertTrue(result.partitionKnown)
        assertFalse(result.fullGpu)
        assertEquals("CPU", result.partitionLabel)
        assertNotEquals("Hybrid", result.partitionLabel)
        assertNotEquals("Full GPU", result.partitionLabel)
    }

    @Test
    fun hybrid_runsWithGpuBackend_andReportsRealHybridNumbers() = runTest(dispatcher) {
        val executor = FakeExecutor(
            result = Result.success(
                outcome(
                    backend = RestorationEngine.Backend.GPU,
                    partitionKnown = true,
                    fullGpu = false,
                    gpuOpCount = 40,
                    totalOpCount = 100,
                    gpuPercentage = 40f,
                ),
            ),
        )
        val model = viewModel(executor, deviceInfo = realDevice)
        model.onTestImagesLoaded(listOf(denoisingImage))
        assertTrue(model.uiState.value.canRunScenario(HYBRID))

        model.runBenchmark(BenchmarkScenario.HYBRID)
        advanceUntilIdle()

        val hybrid = model.uiState.value.scenario(HYBRID)
        assertEquals(ScenarioStatus.SUCCESS, hybrid.status)
        val result = hybrid.result!!
        assertEquals("623.4", result.averageLabel)
        assertEquals(50, result.measuredRuns)
        assertEquals(5, result.warmupRuns)
        assertEquals(RestorationEngine.Backend.GPU, result.actualBackend)
        assertEquals("Hybrid", result.partitionLabel)
        assertEquals("40/100 op GPU (40%)", result.partitionDetailLabel)
        assertEquals(
            "Đây là số Hybrid thật (40/100 op trên GPU).",
            hybrid.hybridResultNotice,
        )

        // Hybrid chạy đúng cấu hình GPU và đúng quy trình đo của mọi kịch bản.
        assertEquals(RestorationEngine.Backend.GPU, executor.lastConfig?.backend)
        assertEquals(5, executor.lastConfig?.warmupRuns)
        assertEquals(50, executor.lastConfig?.measuredRuns)
        assertEquals(1, executor.calls)

        // Kết quả của hai kịch bản còn lại không bị ảnh hưởng.
        assertEquals(ScenarioStatus.IDLE, model.uiState.value.scenario(FULL_GPU).status)
        assertEquals(ScenarioStatus.IDLE, model.uiState.value.scenario(CPU_ONLY).status)
    }

    @Test
    fun hybrid_fullGpuPartition_showsRealNumber_withEquivalenceNotice() = runTest(dispatcher) {
        val executor = FakeExecutor(
            result = Result.success(
                outcome(
                    backend = RestorationEngine.Backend.GPU,
                    partitionKnown = true,
                    fullGpu = true,
                    gpuOpCount = 1387,
                    totalOpCount = 1387,
                    gpuPercentage = 100f,
                ),
            ),
        )
        val model = viewModel(executor, deviceInfo = realDevice)
        model.onTestImagesLoaded(listOf(denoisingImage))

        model.runBenchmark(BenchmarkScenario.HYBRID)
        advanceUntilIdle()

        val hybrid = model.uiState.value.scenario(HYBRID)
        assertEquals(ScenarioStatus.SUCCESS, hybrid.status)
        // Số đo là thật và vẫn được hiển thị, nhưng phải nói rõ bản chất: không có hybrid thật.
        val result = hybrid.result!!
        assertEquals("623.4", result.averageLabel)
        assertEquals("Full GPU", result.partitionLabel)
        assertEquals("1387/1387 op GPU (100%)", result.partitionDetailLabel)
        assertEquals(
            "GPU delegate nhận toàn bộ graph (G=T=1387) — không có hybrid thật; " +
                "kết quả này tương đương Full GPU.",
            hybrid.hybridResultNotice,
        )
        assertEquals(RestorationEngine.Backend.GPU, executor.lastConfig?.backend)
    }

    @Test
    fun hybrid_unknownPartition_showsRealNumber_withUnknownWarning() = runTest(dispatcher) {
        val executor = FakeExecutor(
            result = Result.success(
                outcome(
                    backend = RestorationEngine.Backend.GPU,
                    partitionKnown = false,
                    fullGpu = false,
                    gpuOpCount = -1,
                    totalOpCount = -1,
                    gpuPercentage = -1f,
                ),
            ),
        )
        val model = viewModel(executor, deviceInfo = realDevice)
        model.onTestImagesLoaded(listOf(denoisingImage))

        model.runBenchmark(BenchmarkScenario.HYBRID)
        advanceUntilIdle()

        val hybrid = model.uiState.value.scenario(HYBRID)
        assertEquals(ScenarioStatus.SUCCESS, hybrid.status)
        // Probe fail: vẫn có số đo thật, nhưng không được kết luận Hybrid hay Full GPU.
        assertNotNull(hybrid.result)
        val result = hybrid.result!!
        assertEquals("GPU — phân vùng chưa xác định", result.partitionLabel)
        assertNotEquals("Hybrid", result.partitionLabel)
        assertNotEquals("Full GPU", result.partitionLabel)
        assertEquals(
            "Phân vùng chưa xác định — không kết luận được Hybrid hay Full GPU.",
            hybrid.hybridResultNotice,
        )
    }

    @Test
    fun hybrid_gpuInitFailure_showsClearError_andPendingCardWithoutNumbers() = runTest(dispatcher) {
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

        model.runBenchmark(BenchmarkScenario.HYBRID)
        advanceUntilIdle()

        val state = model.uiState.value
        assertFalse(state.isRunning)
        assertNull(state.errorMessage)
        val hybrid = state.scenario(HYBRID)
        assertEquals(ScenarioStatus.PENDING, hybrid.status)
        assertNull("GPU init fail tuyệt đối không được điền số", hybrid.result)
        assertNull(hybrid.hybridResultNotice)

        val error = hybrid.errorMessage!!
        assertTrue(error.startsWith("Không chạy được benchmark Hybrid: Engine lỗi:"))
        assertTrue(error.contains("GPU delegate reports device unsupported"))

        val reason = hybrid.pendingReason!!
        assertTrue(reason.contains("GPU không khởi tạo được"))
        assertTrue(reason.contains("GPU delegate reports device unsupported"))

        // Đúng backend GPU được yêu cầu, không âm thầm fallback CPU.
        assertEquals(RestorationEngine.Backend.GPU, executor.lastConfig?.backend)
        // Có thể bấm chạy lại sau khi fail (không kẹt trạng thái).
        assertTrue(state.canRunScenario(HYBRID))
    }

    @Test
    fun hybrid_cpuFallback_isNeverLabelledHybrid() = runTest(dispatcher) {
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

        model.runBenchmark(BenchmarkScenario.HYBRID)
        advanceUntilIdle()

        val hybrid = model.uiState.value.scenario(HYBRID)
        assertEquals(ScenarioStatus.SUCCESS, hybrid.status)
        val result = hybrid.result!!
        assertEquals(RestorationEngine.Backend.CPU, result.actualBackend)
        assertEquals("CPU", result.partitionLabel)
        assertNotEquals("Hybrid", result.partitionLabel)
        assertEquals(
            "Backend thực tế là CPU — kết quả này không phải Hybrid.",
            hybrid.hybridResultNotice,
        )
    }

    @Test
    fun imageLoadFailure_isShownAsScenarioErrorWithoutCallingExecutor() = runTest(dispatcher) {
        val executor = FakeExecutor()
        val model = viewModel(executor, loader = BenchmarkImageLoader { null })
        model.onTestImagesLoaded(listOf(denoisingImage))

        model.runBenchmark(BenchmarkScenario.CPU_ONLY)
        advanceUntilIdle()

        val state = model.uiState.value
        assertFalse(state.isRunning)
        val cpu = state.scenario(CPU_ONLY)
        assertEquals(ScenarioStatus.ERROR, cpu.status)
        assertNull(cpu.result)
        assertTrue(cpu.errorMessage!!.contains("Không đọc được ảnh test"))
        assertEquals(0, executor.calls)
    }

    @Test
    fun progress_isShownForTheRunningScenarioOnly() = runTest(dispatcher) {
        val executor = FakeExecutor(
            suspendForever = true,
            progressToEmit = BenchmarkProgress(BenchmarkPhase.WARMING_UP, 3, 5),
        )
        val model = viewModel(executor)
        model.onTestImagesLoaded(listOf(denoisingImage))

        model.runBenchmark(BenchmarkScenario.CPU_ONLY)
        advanceUntilIdle()

        val state = model.uiState.value
        assertTrue(state.isRunning)
        assertEquals(BenchmarkScenario.CPU_ONLY, state.runningScenario)
        assertEquals(ScenarioStatus.RUNNING, state.scenario(CPU_ONLY).status)
        assertEquals("Warm-up 3/5", state.progressLabel)
        // Không thể chạy kịch bản khác khi một kịch bản đang chạy.
        assertFalse(state.canRunScenario(FULL_GPU))

        model.cancel()
        advanceUntilIdle()
    }

    @Test
    fun cancel_stopsRunAndReportsCancelledWithoutResult() = runTest(dispatcher) {
        val executor = FakeExecutor(suspendForever = true)
        val model = viewModel(executor)
        model.onTestImagesLoaded(listOf(denoisingImage))

        model.runBenchmark(BenchmarkScenario.CPU_ONLY)
        advanceUntilIdle()
        assertTrue(model.uiState.value.isRunning)

        model.cancel()
        advanceUntilIdle()

        val state = model.uiState.value
        assertFalse(state.isRunning)
        assertFalse(state.cancelRequested)
        assertNull(state.scenario(CPU_ONLY).result)
        assertEquals(ScenarioStatus.IDLE, state.scenario(CPU_ONLY).status)
        assertNotNull(state.infoMessage)
        assertTrue(state.infoMessage!!.contains("Đã hủy benchmark CPU-only"))
    }

    @Test
    fun selectorsAndImage_areIgnoredWhileRunning() = runTest(dispatcher) {
        val executor = FakeExecutor(suspendForever = true)
        val model = viewModel(executor)
        model.onTestImagesLoaded(listOf(denoisingImage, deblurringImage))

        model.runBenchmark(BenchmarkScenario.CPU_ONLY)
        advanceUntilIdle()

        model.selectTask(RestorationEngine.Task.LOW_LIGHT)
        model.selectImage(deblurringImage)

        val state = model.uiState.value
        assertEquals(RestorationEngine.Task.DENOISING, state.task)
        assertEquals("denoising.png", state.selectedImage?.fileName)

        model.cancel()
        advanceUntilIdle()
    }

    @Test
    fun multiPatchResult_isLabelledEndToEnd() = runTest(dispatcher) {
        val executor = FakeExecutor(
            result = Result.success(outcome(width = 1280, height = 720)),
        )
        val model = viewModel(executor)
        model.onTestImagesLoaded(listOf(denoisingImage, deblurringImage))
        model.selectImage(deblurringImage)

        model.runBenchmark(BenchmarkScenario.CPU_ONLY)
        advanceUntilIdle()

        val result = model.uiState.value.scenario(CPU_ONLY).result!!
        assertTrue(result.isMultiPatch)
        assertTrue(result.latencyLabel.contains("end-to-end latency"))
        assertTrue(result.latencyLabel.contains("nhiều patch"))
        assertEquals(1280, executor.lastConfig?.imageWidth)
        assertEquals(720, executor.lastConfig?.imageHeight)
    }

    @Test
    fun changingConfig_clearsResultsOfAllRunnableScenarios() = runTest(dispatcher) {
        val executor = FakeExecutor(
            resultFor = { config ->
                if (config.backend == RestorationEngine.Backend.CPU) {
                    Result.success(outcome(backend = RestorationEngine.Backend.CPU))
                } else {
                    Result.success(
                        outcome(
                            backend = RestorationEngine.Backend.GPU,
                            partitionKnown = true,
                            fullGpu = false,
                            gpuOpCount = 40,
                            totalOpCount = 100,
                            gpuPercentage = 40f,
                        ),
                    )
                }
            },
        )
        val model = viewModel(executor)
        model.onTestImagesLoaded(listOf(denoisingImage, deblurringImage))
        model.runBenchmark(BenchmarkScenario.CPU_ONLY)
        advanceUntilIdle()
        model.runBenchmark(BenchmarkScenario.HYBRID)
        advanceUntilIdle()
        assertNotNull(model.uiState.value.scenario(CPU_ONLY).result)
        assertNotNull(model.uiState.value.scenario(HYBRID).result)

        model.selectImage(denoisingImage)
        model.selectTask(RestorationEngine.Task.DENOISING)
        assertNotNull(model.uiState.value.scenario(CPU_ONLY).result)
        model.selectTask(RestorationEngine.Task.DEBLURRING)
        assertNull(model.uiState.value.infoMessage)
        assertNull(model.uiState.value.scenario(CPU_ONLY).result)
        assertEquals(ScenarioStatus.IDLE, model.uiState.value.scenario(CPU_ONLY).status)
        assertNull(model.uiState.value.scenario(HYBRID).result)
        assertEquals(ScenarioStatus.IDLE, model.uiState.value.scenario(HYBRID).status)

        model.runBenchmark(BenchmarkScenario.CPU_ONLY)
        advanceUntilIdle()
        assertNotNull(model.uiState.value.scenario(CPU_ONLY).result)

        model.selectImage(deblurringImage)
        assertNull(model.uiState.value.infoMessage)
        assertNull(model.uiState.value.scenario(CPU_ONLY).result)
        assertEquals(ScenarioStatus.IDLE, model.uiState.value.scenario(CPU_ONLY).status)
        assertNull(model.uiState.value.scenario(HYBRID).result)
        assertEquals(ScenarioStatus.IDLE, model.uiState.value.scenario(HYBRID).status)
    }

    @Test
    fun onlyOneScenarioRunsAtATime_secondRunIsIgnored() = runTest(dispatcher) {
        val executor = FakeExecutor(suspendForever = true)
        val model = viewModel(executor)
        model.onTestImagesLoaded(listOf(denoisingImage))

        model.runBenchmark(BenchmarkScenario.CPU_ONLY)
        advanceUntilIdle()
        model.runBenchmark(BenchmarkScenario.FULL_GPU)
        advanceUntilIdle()

        assertEquals(1, executor.calls)
        assertEquals(BenchmarkScenario.CPU_ONLY, model.uiState.value.runningScenario)

        model.cancel()
        advanceUntilIdle()
    }

    @Test
    fun scenarioResults_areIndependent() = runTest(dispatcher) {
        val executor = FakeExecutor(
            resultFor = { config ->
                if (config.backend == RestorationEngine.Backend.CPU) {
                    Result.success(outcome(backend = RestorationEngine.Backend.CPU))
                } else {
                    Result.failure(IllegalStateException("GPU initialization failed"))
                }
            },
        )
        val model = viewModel(executor)
        model.onTestImagesLoaded(listOf(denoisingImage))

        model.runBenchmark(BenchmarkScenario.CPU_ONLY)
        advanceUntilIdle()
        assertEquals(ScenarioStatus.SUCCESS, model.uiState.value.scenario(CPU_ONLY).status)

        model.runBenchmark(BenchmarkScenario.FULL_GPU)
        advanceUntilIdle()

        val state = model.uiState.value
        // Chạy GPU fail không được xóa kết quả CPU đã đo thật.
        assertEquals(ScenarioStatus.SUCCESS, state.scenario(CPU_ONLY).status)
        assertEquals("623.4", state.scenario(CPU_ONLY).result!!.averageLabel)
        assertEquals(ScenarioStatus.PENDING, state.scenario(FULL_GPU).status)
        assertNull(state.scenario(FULL_GPU).result)
        assertEquals(2, executor.calls)
        assertEquals(
            listOf(
                RestorationEngine.Backend.CPU,
                RestorationEngine.Backend.GPU,
            ),
            executor.configs.map { it.backend },
        )
    }

    @Test
    fun idleState_hasNoFakeBenchmarkNumbers() {
        val state = BenchmarkUiState()
        assertNull(state.progressLabel)
        assertNull(state.errorMessage)
        assertNull(state.infoMessage)
        assertTrue(state.scenarioStates.values.none { it.result != null })
        assertTrue(state.scenarioStates.values.all { it.errorMessage == null })
    }
}
