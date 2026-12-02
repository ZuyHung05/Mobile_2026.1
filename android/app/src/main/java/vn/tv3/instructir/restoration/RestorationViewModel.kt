package vn.tv3.instructir.restoration

import android.content.Context
import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import java.io.IOException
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
    val isRunning: Boolean = false,
    val cancelRequested: Boolean = false,
    val errorMessage: String? = null,
    val infoMessage: String? = null,
    val elapsedMs: Long? = null,
    val actualBackend: RestorationEngine.Backend? = null,
    val fallbackReason: String? = null,
) {
    /** Chỉ cho chạy khi có ảnh và không có tác vụ nào đang chạy. */
    val canRestore: Boolean
        get() = inputBitmap != null && !isRunning
}

/**
 * ViewModel cho Restoration. Không bao giờ gọi engine trên UI thread: mọi lần chạy đều
 * được giao cho [RestoreExecutor] (mặc định là [RestorationRunner], worker `Dispatchers.Default`).
 * Lỗi được đưa vào [RestorationUiState.errorMessage] thay vì ném ra Compose.
 */
class RestorationViewModel(
    private val executor: RestoreExecutor,
) : ViewModel() {

    private val _uiState = MutableStateFlow(RestorationUiState())
    val uiState: StateFlow<RestorationUiState> = _uiState.asStateFlow()

    private var restoreJob: Job? = null

    fun onImageSelected(bitmap: Bitmap?) {
        if (_uiState.value.isRunning) return
        _uiState.update {
            it.copy(
                inputBitmap = bitmap,
                outputBitmap = null,
                elapsedMs = null,
                actualBackend = null,
                fallbackReason = null,
                errorMessage = null,
                infoMessage = bitmap?.let { "Đã chọn ảnh đầu vào." },
            )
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
                    elapsedMs = null,
                    actualBackend = null,
                    fallbackReason = null,
                    errorMessage = null,
                    infoMessage = "Đang chạy restore trên worker thread…",
                )
            }
            try {
                executor.restore(snapshot.backend, snapshot.task, snapshot.inputBitmap)
                    .fold(
                        onSuccess = { outcome ->
                            _uiState.update {
                                it.copy(
                                    isRunning = false,
                                    cancelRequested = false,
                                    outputBitmap = outcome.bitmap,
                                    elapsedMs = outcome.elapsedMs,
                                    actualBackend = outcome.backend,
                                    fallbackReason = outcome.fallbackReason,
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

    override fun onCleared() {
        restoreJob?.cancel()
        super.onCleared()
    }

    companion object {
        fun factory(context: Context): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                RestorationViewModel(RestorationRunner(context.applicationContext))
            }
        }
    }
}

/** Chuyển lỗi kỹ thuật thành thông báo ngắn gọn, không làm lộ stack trace lên UI. */
internal fun Throwable.toUserMessage(): String {
    val detail = message?.takeIf { it.isNotBlank() } ?: "không có thông tin chi tiết"
    return when (this) {
        is IllegalArgumentException -> "Dữ liệu đầu vào không hợp lệ: $detail"
        is IllegalStateException -> "Engine lỗi: $detail"
        is IOException -> "Không đọc được model/asset của engine: $detail"
        is LinkageError -> "Lỗi native của engine (${this::class.java.simpleName}): $detail"
        else -> "Restore thất bại (${this::class.java.simpleName}): $detail"
    }
}
