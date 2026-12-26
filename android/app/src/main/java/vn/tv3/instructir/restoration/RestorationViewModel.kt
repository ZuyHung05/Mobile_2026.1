package vn.tv3.instructir.restoration

import android.content.Context
import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import java.io.IOException
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import vn.tv1.restoration.RestorationEngine

/** Toàn bộ trạng thái màn hình Restoration, UI chỉ cần collect StateFlow này. */
data class RestorationUiState(
    val inputBitmap: Bitmap? = null,
    val outputBitmap: Bitmap? = null,
    val task: RestorationEngine.Task = RestorationEngine.Task.DENOISING,
    val backend: RestorationEngine.Backend = RestorationEngine.Backend.AUTO,
    val improveQualityResize: Boolean = false,
    val workingSizeLabel: String? = null,
    val isRunning: Boolean = false,
    val cancelRequested: Boolean = false,
    val isSaving: Boolean = false,
    val errorMessage: String? = null,
    val infoMessage: String? = null,
    val elapsedMs: Long? = null,
    val actualBackend: RestorationEngine.Backend? = null,
    val fallbackReason: String? = null,
    /** Thông tin phân vùng engine trả về; null khi chưa có kết quả chạy. */
    val partitionKnown: Boolean? = null,
    val fullGpu: Boolean? = null,
    val gpuOpCount: Int? = null,
    val totalOpCount: Int? = null,
    val gpuPercentage: Float? = null,
) {
    /** Chỉ cho chạy khi có ảnh và không có tác vụ nào đang chạy. */
    val canRestore: Boolean
        get() = inputBitmap != null && !isRunning

    /** Chỉ cho lưu khi đã có ảnh ra, không đang chạy restore và không đang lưu. */
    val canSave: Boolean
        get() = outputBitmap != null && !isRunning && !isSaving

    /** "256×256 → 256×256" (ảnh ra chưa có thì hiển thị "—"). */
    val sizeSummary: String?
        get() {
            val input = inputBitmap ?: return null
            val output = outputBitmap
            val outputSize = output?.let { "${it.width}×${it.height}" } ?: "—"
            return "${input.width}×${input.height} → $outputSize"
        }

    /**
     * Nhãn phân vùng GPU/CPU lấy từ `RestorationEngine.Result` (probe native đo phân vùng graph);
     * null khi chưa có kết quả.
     *
     * Quy tắc cứng: chỉ gọi "Full GPU" khi `backend == GPU && partitionKnown && fullGpu` (G == T);
     * chỉ gọi "Hybrid" khi `backend == GPU && partitionKnown && !fullGpu` (0 < G < T); CPU (kể cả
     * AUTO fallback) luôn là "CPU" dù `partitionKnown = true, fullGpu = false`. Khi probe native
     * không đo được (`partitionKnown != true`) và backend là GPU, hiển thị "Chưa xác định".
     */
    val partitionSummary: String?
        get() {
            val backend = actualBackend ?: return null
            if (partitionKnown != true) {
                return if (backend == RestorationEngine.Backend.GPU) {
                    "Chưa xác định — probe native không đo được số op GPU/CPU"
                } else {
                    "Chưa xác định"
                }
            }
            return when {
                backend == RestorationEngine.Backend.GPU && fullGpu == true ->
                    "Full GPU (engine xác nhận 100% op)"
                backend == RestorationEngine.Backend.GPU ->
                    "Hybrid (một phần op chạy GPU)"
                else -> "CPU (0% op GPU)"
            }
        }
}

/**
 * ViewModel cho Restoration. Không bao giờ gọi engine trên UI thread: mọi lần chạy đều
 * được giao cho [RestoreExecutor] (mặc định là [RestorationRunner], worker `Dispatchers.Default`).
 * Lỗi được đưa vào [RestorationUiState.errorMessage] thay vì ném ra Compose.
 */
class RestorationViewModel(
    private val executor: RestoreExecutor,
    private val outputSaver: OutputSaver? = null,
) : ViewModel() {

    private val _uiState = MutableStateFlow(RestorationUiState())
    val uiState: StateFlow<RestorationUiState> = _uiState.asStateFlow()

    private var restoreJob: Job? = null
    private var saveJob: Job? = null
    private var outputTask: RestorationEngine.Task? = null

    fun onImageSelected(bitmap: Bitmap?, suggestedTask: RestorationEngine.Task? = null) {
        if (_uiState.value.isRunning) return
        _uiState.update {
            it.copy(
                inputBitmap = bitmap,
                task = suggestedTask ?: it.task,
                outputBitmap = null,
                workingSizeLabel = null,
                elapsedMs = null,
                actualBackend = null,
                fallbackReason = null,
                partitionKnown = null,
                fullGpu = null,
                gpuOpCount = null,
                totalOpCount = null,
                gpuPercentage = null,
                errorMessage = null,
                infoMessage = bitmap?.let { "Đã chọn ảnh đầu vào." },
            )
        }
    }

    /** Lỗi giải mã ảnh từ Photo Picker/asset: hiển thị trên UI thay vì crash. */
    fun onImageLoadFailed(message: String) {
        if (_uiState.value.isRunning) return
        _uiState.update {
            it.copy(errorMessage = message, infoMessage = null)
        }
    }

    fun selectTask(task: RestorationEngine.Task) {
        if (_uiState.value.isRunning) return
        _uiState.update { it.copy(task = task, errorMessage = null) }
    }

    fun selectBackend(backend: RestorationEngine.Backend) {
        if (_uiState.value.isRunning) return
        _uiState.update { it.copy(backend = backend, errorMessage = null) }
    }

    fun setImproveQualityResize(enabled: Boolean) {
        if (_uiState.value.isRunning) return
        _uiState.update { it.copy(improveQualityResize = enabled, errorMessage = null) }
    }

    fun runRestore() {
        val snapshot = _uiState.value
        if (snapshot.isRunning) return

        if (snapshot.inputBitmap == null) {
            _uiState.update {
                it.copy(
                    isRunning = false,
                    cancelRequested = false,
                    outputBitmap = null,
                    elapsedMs = null,
                    actualBackend = null,
                    fallbackReason = null,
                    partitionKnown = null,
                    fullGpu = null,
                    gpuOpCount = null,
                    totalOpCount = null,
                    gpuPercentage = null,
                    infoMessage = null,
                    errorMessage = "Chưa có ảnh đầu vào. Hãy chọn ảnh trước khi chạy restore.",
                )
            }
            return
        }

        restoreJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isRunning = true,
                    cancelRequested = false,
                    outputBitmap = null,
                    workingSizeLabel = null,
                    elapsedMs = null,
                    actualBackend = null,
                    fallbackReason = null,
                    partitionKnown = null,
                    fullGpu = null,
                    gpuOpCount = null,
                    totalOpCount = null,
                    gpuPercentage = null,
                    errorMessage = null,
                    infoMessage = "Đang chạy restore trên worker thread…",
                )
            }
            try {
                val maxWorkingDim = if (snapshot.improveQualityResize) {
                    RestorationRunner.OPTIMAL_MAX_WORKING_DIMENSION
                } else {
                    null
                }
                executor.restore(snapshot.backend, snapshot.task, snapshot.inputBitmap, maxWorkingDim)
                    .fold(
                        onSuccess = { outcome ->
                            outputTask = snapshot.task
                            val workLabel = if (outcome.workingWidth != null && outcome.workingHeight != null) {
                                "${outcome.workingWidth}×${outcome.workingHeight}"
                            } else {
                                null
                            }
                            _uiState.update {
                                it.copy(
                                    isRunning = false,
                                    cancelRequested = false,
                                    outputBitmap = outcome.bitmap,
                                    workingSizeLabel = workLabel,
                                    elapsedMs = outcome.elapsedMs,
                                    actualBackend = outcome.backend,
                                    fallbackReason = outcome.fallbackReason,
                                    partitionKnown = outcome.partitionKnown,
                                    fullGpu = outcome.fullGpu,
                                    gpuOpCount = outcome.gpuOpCount,
                                    totalOpCount = outcome.totalOpCount,
                                    gpuPercentage = outcome.gpuPercentage,
                                    errorMessage = null,
                                    infoMessage = "Restore hoàn tất.",
                                )
                            }
                        },
                        onFailure = { error ->
                            // Executor phải ném CancellationException, nhưng phòng khi nó
                            // bọc cancellation vào Result thì vẫn xử lý như bị hủy.
                            if (error is CancellationException) throw error
                            _uiState.update {
                                it.copy(
                                    isRunning = false,
                                    cancelRequested = false,
                                    errorMessage = error.toUserMessage(),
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
                        infoMessage = "Đã hủy tác vụ; engine đã được đóng.",
                    )
                }
                throw cancellation
            } finally {
                // Đảm bảo UI không kẹt ở trạng thái "đang chạy" trong mọi nhánh.
                if (_uiState.value.isRunning) {
                    _uiState.update { it.copy(isRunning = false, cancelRequested = false) }
                }
            }
        }
    }

    fun cancel() {
        val job = restoreJob
        if (job == null || !job.isActive) return
        _uiState.update {
            it.copy(cancelRequested = true, infoMessage = "Đang hủy tác vụ…")
        }
        job.cancel()
    }

    /**
     * Lưu ảnh ra vào `Pictures/InstructIR` qua [OutputSaver] (MediaStore, không cần quyền
     * trên API 29+). Chạy trên coroutine của ViewModel; saver tự chuyển sang IO.
     */
    fun saveOutput() {
        val snapshot = _uiState.value
        val bitmap = snapshot.outputBitmap ?: return
        val task = outputTask ?: return
        if (snapshot.isRunning || snapshot.isSaving) return
        val saver = outputSaver
        if (saver == null) {
            _uiState.update {
                it.copy(errorMessage = "Không khởi tạo được bộ lưu ảnh MediaStore.")
            }
            return
        }

        val displayName = buildString {
            append("instructir_")
            append(task.name.lowercase(Locale.US))
            append('_')
            append(TIMESTAMP_FORMAT.format(LocalDateTime.now()))
            append(".png")
        }

        saveJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isSaving = true,
                    errorMessage = null,
                    infoMessage = "Đang lưu ảnh vào MediaStore…",
                )
            }
            try {
                saver.save(bitmap, displayName)
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        infoMessage = "Đã lưu ảnh vào Pictures/InstructIR/$displayName",
                    )
                }
            } catch (cancellation: CancellationException) {
                _uiState.update { it.copy(isSaving = false) }
                throw cancellation
            } catch (error: Exception) {
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        infoMessage = null,
                        errorMessage = "Lưu ảnh thất bại: " +
                            (error.message ?: error::class.java.simpleName),
                    )
                }
            }
        }
    }

    override fun onCleared() {
        restoreJob?.cancel()
        saveJob?.cancel()
        super.onCleared()
    }

    companion object {
        private val TIMESTAMP_FORMAT: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")

        fun factory(context: Context): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val appContext = context.applicationContext
                RestorationViewModel(
                    executor = RestorationRunner(appContext),
                    outputSaver = MediaStoreOutputSaver(appContext),
                )
            }
        }
    }
}

/** Chuyển lỗi kỹ thuật thành thông báo ngắn gọn, không làm lộ stack trace lên UI. */
internal fun Throwable.toUserMessage(): String {
    if (this is OutOfMemoryError) {
        return "Không đủ bộ nhớ để khôi phục ảnh này. Hãy chọn ảnh có độ phân giải thấp hơn."
    }
    val detail = buildString {
        append(message?.takeIf { it.isNotBlank() } ?: "không có thông tin chi tiết")
        // Engine bọc lỗi gốc trong cause (VD "GPU initialization failed" kèm lý do
        // "GPU delegate reports device unsupported") — hiển thị cả lý do gốc.
        val causeMessage = cause?.message
        if (!causeMessage.isNullOrBlank() && !contains(causeMessage)) {
            append(" (").append(causeMessage).append(')')
        }
    }
    if ("TfLiteGpuDelegate" in detail) {
        return "GPU không khởi tạo được model trên thiết bị này. Hãy chọn CPU hoặc AUTO."
    }
    return when (this) {
        is IllegalArgumentException -> "Dữ liệu đầu vào không hợp lệ: $detail"
        is IllegalStateException -> "Engine lỗi: $detail"
        is IOException -> "Không đọc được model/asset của engine: $detail"
        is LinkageError -> "Lỗi native của engine (${this::class.java.simpleName}): $detail"
        else -> "Restore thất bại (${this::class.java.simpleName}): $detail"
    }
}
