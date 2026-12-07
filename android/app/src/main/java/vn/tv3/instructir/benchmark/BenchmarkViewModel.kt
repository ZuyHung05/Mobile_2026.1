package vn.tv3.instructir.benchmark

import android.content.Context
import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import vn.tv1.restoration.RestorationEngine
import vn.tv3.instructir.restoration.TestImage
import vn.tv3.instructir.restoration.TestImageRepository
import vn.tv3.instructir.restoration.toUserMessage

/** Nạp bitmap của ảnh test; tách interface để unit test không cần Android/asset. */
fun interface BenchmarkImageLoader {
    suspend fun load(image: TestImage): Bitmap?
}

/**
 * Kết quả benchmark đã sẵn sàng hiển thị. Mọi trường đều lấy từ [BenchmarkOutcome]
 * của lần chạy thật, không có số mặc định/hardcode.
 */
data class BenchmarkResultUi(
    val averageMs: Double,
    val minMs: Long,
    val maxMs: Long,
    val medianMs: Double,
    val measuredRuns: Int,
    val warmupRuns: Int,
    val deviceModel: String,
    /** "Emulator CPU", "CPU", "GPU (máy thật)"… — nhãn để không nhầm máy ảo với máy thật. */
    val deviceLabel: String,
    val actualBackend: RestorationEngine.Backend,
    val fallbackReason: String?,
    /**
     * Lấy từ `RestorationEngine.Result.partitionKnown` — CPU: true; GPU: kết quả probe native
     * (false khi probe không đo được phân vùng trên thiết bị/lần chạy đó, VD emulator).
     */
    val partitionKnown: Boolean,
    /** Chỉ true khi probe native xác minh 100% op chạy GPU delegate (`gpuOpCount == totalOpCount`). */
    val fullGpu: Boolean,
    val gpuOpCount: Int,
    val totalOpCount: Int,
    val gpuPercentage: Float,
    /** Thời gian load model, đo riêng — không cộng vào latency. */
    val engineInitMs: Long,
    val totalElapsedMs: Long,
    val imageWidth: Int,
    val imageHeight: Int,
    val isMultiPatch: Boolean,
) {
    val averageLabel: String get() = formatMs(averageMs)
    val medianLabel: String get() = formatMs(medianMs)

    /**
     * Nhãn phân vùng theo quy tắc cứng — không suy diễn từ `backend` một mình:
     * - `GPU && partitionKnown && fullGpu` → "Full GPU" (probe xác minh G == T).
     * - `GPU && partitionKnown && !fullGpu` → "Hybrid" (probe xác minh 0 < G < T).
     * - `GPU && !partitionKnown` → "GPU — phân vùng chưa xác định" (probe native không đo được).
     * - CPU (kể cả AUTO fallback, `partitionKnown = true, fullGpu = false`) → "CPU".
     */
    val partitionLabel: String
        get() = when {
            actualBackend == RestorationEngine.Backend.GPU && partitionKnown && fullGpu -> "Full GPU"
            actualBackend == RestorationEngine.Backend.GPU && partitionKnown -> "Hybrid"
            actualBackend == RestorationEngine.Backend.GPU ->
                "GPU — phân vùng chưa xác định"
            actualBackend == RestorationEngine.Backend.CPU -> "CPU"
            else -> "Chưa xác định (backend ${actualBackend.name})"
        }

    /** Chi tiết số op GPU/CPU; nói rõ khi probe native không đo được phân vùng. */
    val partitionDetailLabel: String
        get() = when {
            !partitionKnown -> if (actualBackend == RestorationEngine.Backend.GPU) {
                "Chưa xác định — probe native không đo được số op GPU/CPU"
            } else {
                "Chưa xác định"
            }
            totalOpCount > 0 && gpuOpCount >= 0 ->
                "$gpuOpCount/$totalOpCount op GPU (${formatPercent(gpuPercentage)})"
            fullGpu -> "100% op GPU (engine xác nhận fullGpu)"
            gpuPercentage < 0f -> "Chưa xác định số op"
            gpuPercentage <= 0f -> "0% op GPU — toàn bộ graph chạy CPU"
            else -> "${formatPercent(gpuPercentage)} op GPU"
        }

    val latencyLabel: String
        get() = if (isMultiPatch) {
            "end-to-end latency (ảnh nhiều patch: gồm tiền xử lý, chia/ghép patch, " +
                "inference và hậu xử lý trong engine)"
        } else {
            "end-to-end latency (gồm tiền/hậu xử lý trong engine)"
        }

    companion object {
        fun formatMs(value: Double): String = String.format(Locale.US, "%.1f", value)

        fun formatPercent(value: Float): String = String.format(Locale.US, "%.0f%%", value)
    }
}

data class BenchmarkUiState(
    val task: RestorationEngine.Task = RestorationEngine.Task.DENOISING,
    val testImages: List<TestImage> = emptyList(),
    val selectedImage: TestImage? = null,
    /** Kịch bản đang chạy; null khi rảnh. Chỉ một kịch bản chạy tại một thời điểm. */
    val runningScenario: BenchmarkScenario? = null,
    val cancelRequested: Boolean = false,
    val phase: BenchmarkPhase? = null,
    val progressCompleted: Int = 0,
    val progressTotal: Int = 0,
    /** Trạng thái/kết quả riêng của từng kịch bản, giữ độc lập giữa các lần chạy. */
    val scenarioStates: Map<BenchmarkScenario, ScenarioUiState> = initialScenarioStates(),
    /** Lỗi cấu hình cấp màn hình (VD chưa chọn ảnh). */
    val errorMessage: String? = null,
    val infoMessage: String? = null,
) {
    val isRunning: Boolean get() = runningScenario != null

    /** Chỉ cho chạy khi đã chọn ảnh và không có kịch bản nào đang chạy. */
    val canRun: Boolean get() = !isRunning && selectedImage != null

    fun canRunScenario(scenario: BenchmarkScenario): Boolean = canRun && scenario.runnable

    fun scenarioState(scenario: BenchmarkScenario): ScenarioUiState =
        scenarioStates[scenario] ?: ScenarioUiState(scenario)

    /** "Warm-up 3/5" hoặc "Đo 12/50" trong lúc chạy; null khi rảnh. */
    val progressLabel: String?
        get() {
            val currentPhase = phase ?: return null
            return when (currentPhase) {
                BenchmarkPhase.WARMING_UP -> "Warm-up $progressCompleted/$progressTotal"
                BenchmarkPhase.MEASURING -> "Đo $progressCompleted/$progressTotal"
            }
        }
}

/**
 * ViewModel màn hình Benchmark với 3 kịch bản độc lập (Full GPU / Hybrid / CPU-only).
 *
 * Toàn bộ vòng đời engine nằm trong [BenchmarkExecutor] (mặc định [BenchmarkRunner]) chạy trên
 * worker `Dispatchers.Default`; ViewModel chỉ điều phối StateFlow và không bao giờ gọi engine
 * trên UI thread. Mỗi kịch bản có trạng thái/kết quả riêng, nhưng chỉ một kịch bản được chạy
 * tại một thời điểm để tránh tranh chấp tài nguyên và làm sai số đo.
 */
class BenchmarkViewModel(
    private val executor: BenchmarkExecutor,
    private val imageLoader: BenchmarkImageLoader,
    private val deviceInfo: DeviceInfo,
) : ViewModel() {

    private val _uiState = MutableStateFlow(BenchmarkUiState())
    val uiState: StateFlow<BenchmarkUiState> = _uiState.asStateFlow()

    private var benchmarkJob: Job? = null

    /** Danh sách ảnh test đóng gói; tự chọn ảnh denoising (nhỏ, nhanh) làm mặc định. */
    fun onTestImagesLoaded(images: List<TestImage>) {
        if (_uiState.value.isRunning) return
        _uiState.update { current ->
            val stillThere = current.selectedImage?.let { selected ->
                images.firstOrNull { it.assetPath == selected.assetPath }
            }
            val defaultImage = images.firstOrNull {
                it.suggestedTask == RestorationEngine.Task.DENOISING
            } ?: images.firstOrNull()
            val selection = stillThere ?: defaultImage
            val selectionChanged = selection?.assetPath != current.selectedImage?.assetPath
            current.copy(
                testImages = images,
                selectedImage = selection,
                // Đổi ảnh đo thì kết quả cũ không còn tương ứng — không để người đọc nhầm.
                scenarioStates = if (selectionChanged) {
                    current.scenarioStates.resetRunnableScenarios()
                } else {
                    current.scenarioStates
                },
            )
        }
    }

    fun selectImage(image: TestImage) {
        if (_uiState.value.isRunning) return
        _uiState.update {
            it.copy(
                selectedImage = image,
                scenarioStates = it.scenarioStates.resetRunnableScenarios(),
                errorMessage = null,
                infoMessage = null,
            )
        }
    }

    fun selectTask(task: RestorationEngine.Task) {
        if (_uiState.value.isRunning) return
        // Đổi cấu hình thì kết quả cũ không còn tương ứng — không để người đọc nhầm.
        _uiState.update {
            it.copy(
                task = task,
                scenarioStates = it.scenarioStates.resetRunnableScenarios(),
                errorMessage = null,
                infoMessage = null,
            )
        }
    }

    /**
     * Chạy đúng một kịch bản. Hybrid không có API engine và không thể ép chạy lai nên tuyệt đối
     * không gọi executor: thẻ Hybrid luôn PENDING kèm lý do trung thực, không có số giả. Số Hybrid
     * thật chỉ xuất hiện ở thẻ Full GPU khi lần chạy GPU thực tế có phân vùng một phần (0 < G < T).
     */
    fun runBenchmark(scenario: BenchmarkScenario) {
        val snapshot = _uiState.value
        if (snapshot.isRunning) return

        val backend = scenario.requestedBackend
        if (!scenario.runnable || backend == null) {
            _uiState.update {
                it.copy(
                    scenarioStates = it.scenarioStates.withScenario(
                        ScenarioUiState(
                            scenario = scenario,
                            status = ScenarioStatus.PENDING,
                            pendingReason = HYBRID_PENDING_REASON,
                        ),
                    ),
                )
            }
            return
        }

        val image = snapshot.selectedImage
        if (image == null) {
            _uiState.update {
                it.copy(
                    errorMessage = "Chưa chọn ảnh test. Hãy chọn một ảnh ở mục ảnh test.",
                    infoMessage = null,
                )
            }
            return
        }

        benchmarkJob = viewModelScope.launch {
            _uiState.update { current ->
                current.copy(
                    runningScenario = scenario,
                    cancelRequested = false,
                    phase = null,
                    progressCompleted = 0,
                    progressTotal = 0,
                    errorMessage = null,
                    infoMessage = "Đang tải ảnh test ${image.fileName}…",
                    scenarioStates = current.scenarioStates.withScenario(
                        ScenarioUiState(scenario = scenario, status = ScenarioStatus.RUNNING),
                    ),
                )
            }
            try {
                val bitmap = imageLoader.load(image)
                if (bitmap == null) {
                    val message = "Không đọc được ảnh test ${image.fileName}."
                    _uiState.update { current ->
                        current.copy(
                            runningScenario = null,
                            cancelRequested = false,
                            phase = null,
                            scenarioStates = current.scenarioStates.withScenario(
                                ScenarioUiState(
                                    scenario = scenario,
                                    status = ScenarioStatus.ERROR,
                                    errorMessage = message,
                                ),
                            ),
                            infoMessage = null,
                        )
                    }
                    return@launch
                }
                _uiState.update {
                    it.copy(infoMessage = "Đang khởi tạo engine (không tính vào latency)…")
                }

                val result = executor.run(
                    config = BenchmarkConfig(
                        backend = backend,
                        task = snapshot.task,
                        imageWidth = image.width,
                        imageHeight = image.height,
                    ),
                    bitmap = bitmap,
                    onProgress = { progress ->
                        _uiState.update {
                            it.copy(
                                phase = progress.phase,
                                progressCompleted = progress.completed,
                                progressTotal = progress.total,
                                // Engine đã khởi tạo xong khi có progress đầu tiên; bỏ dòng
                                // "Đang khởi tạo engine…" để không hiển thị thông tin cũ.
                                infoMessage = null,
                            )
                        }
                    },
                )
                result.fold(
                    onSuccess = { outcome ->
                        _uiState.update { current ->
                            current.copy(
                                runningScenario = null,
                                cancelRequested = false,
                                phase = null,
                                scenarioStates = current.scenarioStates.withScenario(
                                    ScenarioUiState(
                                        scenario = scenario,
                                        status = ScenarioStatus.SUCCESS,
                                        result = outcome.toUi(deviceInfo),
                                    ),
                                ),
                                errorMessage = null,
                                infoMessage = "Benchmark ${scenario.label} hoàn tất: " +
                                    "${outcome.warmupRuns} lượt warm-up + " +
                                    "${outcome.measuredRuns} lượt đo.",
                            )
                        }
                    },
                    onFailure = { error ->
                        if (error is CancellationException) throw error
                        val message = "Không chạy được benchmark ${scenario.label}: " +
                            error.toUserMessage()
                        _uiState.update { current ->
                            current.copy(
                                runningScenario = null,
                                cancelRequested = false,
                                phase = null,
                                scenarioStates = current.scenarioStates.withScenario(
                                    scenarioFailure(scenario, error, message),
                                ),
                                errorMessage = null,
                                infoMessage = null,
                            )
                        }
                    },
                )
            } catch (cancellation: CancellationException) {
                _uiState.update { current ->
                    current.copy(
                        runningScenario = null,
                        cancelRequested = false,
                        phase = null,
                        scenarioStates = current.scenarioStates.withScenario(
                            ScenarioUiState(scenario = scenario),
                        ),
                        infoMessage = "Đã hủy benchmark ${scenario.label}; engine đã được đóng. " +
                            "Không hiển thị kết quả trung bình vì chưa đủ lượt đo.",
                    )
                }
                throw cancellation
            } catch (error: Exception) {
                val message = "Không chạy được benchmark ${scenario.label}: " +
                    error.toUserMessage()
                _uiState.update { current ->
                    current.copy(
                        runningScenario = null,
                        cancelRequested = false,
                        phase = null,
                        scenarioStates = current.scenarioStates.withScenario(
                            scenarioFailure(scenario, error, message),
                        ),
                        infoMessage = null,
                    )
                }
            } finally {
                // Lưới an toàn: không bao giờ để UI kẹt ở trạng thái "đang chạy".
                _uiState.update { current ->
                    if (current.runningScenario != scenario) {
                        current
                    } else {
                        current.copy(
                            runningScenario = null,
                            cancelRequested = false,
                            phase = null,
                            scenarioStates = if (
                                current.scenarioStates[scenario]?.status == ScenarioStatus.RUNNING
                            ) {
                                current.scenarioStates.withScenario(
                                    ScenarioUiState(scenario = scenario),
                                )
                            } else {
                                current.scenarioStates
                            },
                        )
                    }
                }
            }
        }
    }

    fun cancel() {
        val job = benchmarkJob
        if (job == null || !job.isActive) return
        _uiState.update {
            it.copy(
                cancelRequested = true,
                infoMessage = "Đang hủy benchmark; hủy có hiệu lực sau lượt restore đang chạy…",
            )
        }
        job.cancel()
    }

    override fun onCleared() {
        benchmarkJob?.cancel()
        super.onCleared()
    }

    companion object {
        fun factory(context: Context): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val appContext = context.applicationContext
                BenchmarkViewModel(
                    executor = BenchmarkRunner(appContext),
                    imageLoader = BenchmarkImageLoader { image ->
                        TestImageRepository.load(appContext, image)
                    },
                    deviceInfo = DeviceInfo.current(),
                )
            }
        }
    }
}

/**
 * Lỗi của kịch bản: Full GPU không init được (thường gặp trên emulator) vẫn phải giữ thẻ
 * kết quả ở PENDING kèm lý do — không điền số. CPU lỗi là ERROR thông thường.
 */
private fun scenarioFailure(
    scenario: BenchmarkScenario,
    error: Throwable,
    message: String,
): ScenarioUiState = if (scenario == BenchmarkScenario.FULL_GPU) {
    ScenarioUiState(
        scenario = scenario,
        status = ScenarioStatus.PENDING,
        pendingReason = "GPU không khởi tạo được trên thiết bị này: ${error.toUserMessage()}",
        errorMessage = message,
    )
} else {
    ScenarioUiState(
        scenario = scenario,
        status = ScenarioStatus.ERROR,
        errorMessage = message,
    )
}

private fun BenchmarkOutcome.toUi(device: DeviceInfo): BenchmarkResultUi = BenchmarkResultUi(
    averageMs = averageMs,
    minMs = minMs,
    maxMs = maxMs,
    medianMs = medianMs,
    measuredRuns = measuredRuns,
    warmupRuns = warmupRuns,
    deviceModel = device.model,
    deviceLabel = deviceLabel(device, actualBackend),
    actualBackend = actualBackend,
    fallbackReason = fallbackReason,
    partitionKnown = partitionKnown,
    fullGpu = fullGpu,
    gpuOpCount = gpuOpCount,
    totalOpCount = totalOpCount,
    gpuPercentage = gpuPercentage,
    engineInitMs = engineInitMs,
    totalElapsedMs = totalElapsedMs,
    imageWidth = imageWidth,
    imageHeight = imageHeight,
    isMultiPatch = isMultiPatch,
)
