package vn.tv3.instructir.benchmark

import android.content.Context
import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import java.io.IOException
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
    /** Thời gian load model, đo riêng — không cộng vào latency. */
    val engineInitMs: Long,
    val totalElapsedMs: Long,
    val imageWidth: Int,
    val imageHeight: Int,
    val isMultiPatch: Boolean,
) {
    val averageLabel: String get() = formatMs(averageMs)
    val medianLabel: String get() = formatMs(medianMs)

    val latencyLabel: String
        get() = if (isMultiPatch) {
            "end-to-end latency (ảnh nhiều patch: gồm tiền xử lý, chia/ghép patch, " +
                "inference và hậu xử lý trong engine)"
        } else {
            "end-to-end latency (gồm tiền/hậu xử lý trong engine)"
        }

    companion object {
        fun formatMs(value: Double): String = String.format(Locale.US, "%.1f", value)
    }
}

data class BenchmarkUiState(
    val task: RestorationEngine.Task = RestorationEngine.Task.DENOISING,
    val backend: RestorationEngine.Backend = RestorationEngine.Backend.CPU,
    val testImages: List<TestImage> = emptyList(),
    val selectedImage: TestImage? = null,
    val isRunning: Boolean = false,
    val cancelRequested: Boolean = false,
    val phase: BenchmarkPhase? = null,
    val progressCompleted: Int = 0,
    val progressTotal: Int = 0,
    val result: BenchmarkResultUi? = null,
    val errorMessage: String? = null,
    val infoMessage: String? = null,
) {
    /** Chỉ cho chạy khi đã chọn ảnh và không có benchmark nào đang chạy. */
    val canRun: Boolean
        get() = !isRunning && selectedImage != null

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
 * ViewModel màn hình Benchmark. Toàn bộ vòng đời engine nằm trong [BenchmarkExecutor]
 * (mặc định [BenchmarkRunner]) chạy trên worker `Dispatchers.Default`; ViewModel chỉ
 * điều phối StateFlow và không bao giờ gọi engine trên UI thread.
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
            current.copy(
                testImages = images,
                selectedImage = stillThere ?: defaultImage,
            )
        }
    }

    fun selectImage(image: TestImage) {
        if (_uiState.value.isRunning) return
        _uiState.update {
            it.copy(selectedImage = image, result = null, errorMessage = null)
        }
    }

    fun selectTask(task: RestorationEngine.Task) {
        if (_uiState.value.isRunning) return
        // Đổi cấu hình thì kết quả cũ không còn tương ứng — không để người đọc nhầm.
        _uiState.update { it.copy(task = task, result = null, errorMessage = null) }
    }

    fun selectBackend(backend: RestorationEngine.Backend) {
        if (_uiState.value.isRunning) return
        _uiState.update { it.copy(backend = backend, result = null, errorMessage = null) }
    }

    fun runBenchmark() {
        val snapshot = _uiState.value
        if (snapshot.isRunning) return
        val image = snapshot.selectedImage
        if (image == null) {
            _uiState.update {
                it.copy(
                    result = null,
                    errorMessage = "Chưa chọn ảnh test. Hãy chọn một ảnh ở mục ảnh test.",
                )
            }
            return
        }

        benchmarkJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isRunning = true,
                    cancelRequested = false,
                    phase = null,
                    progressCompleted = 0,
                    progressTotal = 0,
                    result = null,
                    errorMessage = null,
                    infoMessage = "Đang tải ảnh test ${image.fileName}…",
                )
            }
            try {
                val bitmap = imageLoader.load(image)
                    ?: throw IOException("Không đọc được ảnh test ${image.fileName}.")
                _uiState.update {
                    it.copy(infoMessage = "Đang khởi tạo engine (không tính vào latency)…")
                }

                executor.run(
                    config = BenchmarkConfig(
                        backend = snapshot.backend,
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
                ).fold(
                    onSuccess = { outcome ->
                        _uiState.update {
                            it.copy(
                                isRunning = false,
                                cancelRequested = false,
                                phase = null,
                                result = outcome.toUi(deviceInfo),
                                errorMessage = null,
                                infoMessage = "Benchmark hoàn tất: ${outcome.warmupRuns} lượt warm-up + " +
                                    "${outcome.measuredRuns} lượt đo.",
                            )
                        }
                    },
                    onFailure = { error ->
                        if (error is CancellationException) throw error
                        _uiState.update {
                            it.copy(
                                isRunning = false,
                                cancelRequested = false,
                                phase = null,
                                result = null,
                                errorMessage = "Không chạy được benchmark: ${error.toUserMessage()}",
                                infoMessage = null,
                            )
                        }
                    },
                )
            } catch (cancellation: CancellationException) {
                _uiState.update {
                    it.copy(
                        isRunning = false,
                        cancelRequested = false,
                        phase = null,
                        result = null,
                        infoMessage = "Đã hủy benchmark; engine đã được đóng. " +
                            "Không hiển thị kết quả trung bình vì chưa đủ lượt đo.",
                    )
                }
                throw cancellation
            } catch (error: Exception) {
                _uiState.update {
                    it.copy(
                        isRunning = false,
                        cancelRequested = false,
                        phase = null,
                        result = null,
                        errorMessage = "Không chạy được benchmark: ${error.toUserMessage()}",
                        infoMessage = null,
                    )
                }
            } finally {
                if (_uiState.value.isRunning) {
                    _uiState.update { it.copy(isRunning = false, cancelRequested = false) }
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
    engineInitMs = engineInitMs,
    totalElapsedMs = totalElapsedMs,
    imageWidth = imageWidth,
    imageHeight = imageHeight,
    isMultiPatch = isMultiPatch,
)
