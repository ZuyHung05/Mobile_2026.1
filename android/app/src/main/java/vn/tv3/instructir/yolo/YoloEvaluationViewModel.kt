package vn.tv3.instructir.yolo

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
import vn.tv3.instructir.yolo.contract.Detection
import vn.tv3.instructir.yolo.contract.Segmentation

/** Chế độ đánh giá YOLO độc lập theo yêu cầu đồ án. */
enum class YoloMode(val displayName: String) {
    DETECTION("Detection"),
    SEGMENTATION("Segmentation"),
}

/** Ô ảnh đang nhận lựa chọn từ gallery/Photo Picker. */
enum class ImageSlot(val displayName: String) {
    BEFORE("Ảnh trước"),
    AFTER("Ảnh sau"),
}

/**
 * Trạng thái màn hình YOLO Evaluation (A6).
 *
 * Mọi box/mask hiện có đều do [MockYoloEngine] sinh; UI luôn gắn nhãn MOCK. Bảng mAP
 * không có số: A6 chỉ dựng giao diện chờ engine thật TV2 (không hardcode, không số giả).
 */
data class YoloEvaluationUiState(
    val mode: YoloMode = YoloMode.DETECTION,
    val slot: ImageSlot = ImageSlot.BEFORE,
    val isMock: Boolean = true,
    val beforeBitmap: Bitmap? = null,
    val afterBitmap: Bitmap? = null,
    val beforeDetections: List<Detection> = emptyList(),
    val afterDetections: List<Detection> = emptyList(),
    val beforeSegmentations: List<Segmentation> = emptyList(),
    val afterSegmentations: List<Segmentation> = emptyList(),
    val hasAnalysis: Boolean = false,
    val isRunning: Boolean = false,
    val cancelRequested: Boolean = false,
    val errorMessage: String? = null,
    val infoMessage: String? = null,
    val evaluationMessage: String? = null,
) {
    val canAnalyze: Boolean
        get() = beforeBitmap != null && afterBitmap != null && !isRunning

    /** Nhãn nút chạy, luôn ghi rõ MOCK ở tầng UI. */
    val runButtonLabel: String
        get() = "Chạy ${mode.displayName} (MOCK)"

    /** Tóm tắt kết quả overlay phía "trước"; null khi chưa chạy. */
    val beforeOverlaySummary: String? get() = summaryFor(beforeDetections, beforeSegmentations)

    /** Tóm tắt kết quả overlay phía "sau"; null khi chưa chạy. */
    val afterOverlaySummary: String? get() = summaryFor(afterDetections, afterSegmentations)

    private fun summaryFor(
        detections: List<Detection>,
        segmentations: List<Segmentation>,
    ): String? {
        if (!hasAnalysis) return null
        return when (mode) {
            YoloMode.DETECTION -> buildString {
                append("MOCK · Detection · ").append(detections.size).append(" box")
                if (detections.isEmpty()) {
                    append(" (không có đối tượng giả lập)")
                } else {
                    append(": ")
                    append(
                        detections.joinToString(", ") {
                            "${it.label} ${formatConfidence(it.confidence)}"
                        },
                    )
                }
            }

            YoloMode.SEGMENTATION -> buildString {
                append("MOCK · Segmentation · ").append(segmentations.size).append(" mask")
                if (segmentations.isEmpty()) {
                    append(" (không có đối tượng giả lập)")
                } else {
                    append(": ")
                    append(
                        segmentations.joinToString(", ") {
                            "${it.label} ${formatConfidence(it.confidence)}"
                        },
                    )
                }
            }
        }
    }

    private fun formatConfidence(value: Float): String =
        String.format(Locale.US, "%.2f", value)
}

/**
 * ViewModel cho YOLO Evaluation. Không gọi engine trên UI thread: mọi lần chạy đều
 * giao cho [YoloExecutor] (mặc định [YoloRunner], worker `Dispatchers.Default`).
 * Lỗi được đưa vào [YoloEvaluationUiState.errorMessage] thay vì ném ra Compose.
 *
 * B1: đổi default của [executor] sang runner dùng engine thật TV2; các hàm/state
 * dưới đây giữ nguyên.
 */
class YoloEvaluationViewModel(
    private val executor: YoloExecutor = YoloRunner(),
) : ViewModel() {

    private val _uiState = MutableStateFlow(YoloEvaluationUiState())
    val uiState: StateFlow<YoloEvaluationUiState> = _uiState.asStateFlow()

    private var analysisJob: Job? = null

    fun selectMode(mode: YoloMode) {
        if (_uiState.value.isRunning) return
        _uiState.update {
            it.copy(
                mode = mode,
                // Kết quả của mode cũ không còn tương ứng — xóa để không hiển thị nhầm.
                beforeDetections = emptyList(),
                afterDetections = emptyList(),
                beforeSegmentations = emptyList(),
                afterSegmentations = emptyList(),
                hasAnalysis = false,
                errorMessage = null,
                infoMessage = "Đã chọn ${mode.displayName} (MOCK).",
            )
        }
    }

    fun selectSlot(slot: ImageSlot) {
        if (_uiState.value.isRunning) return
        _uiState.update {
            it.copy(
                slot = slot,
                errorMessage = null,
                infoMessage = "Ô nhận ảnh: ${slot.displayName}.",
            )
        }
    }

    fun onImageSelected(slot: ImageSlot, bitmap: Bitmap?) {
        if (_uiState.value.isRunning) return
        _uiState.update { current ->
            current.copy(
                beforeBitmap = if (slot == ImageSlot.BEFORE) bitmap else current.beforeBitmap,
                afterBitmap = if (slot == ImageSlot.AFTER) bitmap else current.afterBitmap,
                // Đổi một trong hai ảnh làm toàn bộ kết quả cũ không còn đúng — xóa cả
                // hai phía để overlay không bị lệch với ảnh mới.
                beforeDetections = emptyList(),
                afterDetections = emptyList(),
                beforeSegmentations = emptyList(),
                afterSegmentations = emptyList(),
                hasAnalysis = false,
                errorMessage = null,
                infoMessage = "Đã chọn ${slot.displayName}.",
            )
        }
    }

    fun onImageLoadFailed(message: String) {
        if (_uiState.value.isRunning) return
        _uiState.update {
            it.copy(errorMessage = message, infoMessage = null)
        }
    }

    fun runAnalysis() {
        val snapshot = _uiState.value
        if (snapshot.isRunning) return

        val before = snapshot.beforeBitmap
        val after = snapshot.afterBitmap
        if (before == null || after == null) {
            _uiState.update {
                it.copy(
                    errorMessage = "Chưa đủ ảnh: cần chọn cả ảnh trước và ảnh sau " +
                        "trước khi chạy overlay.",
                    infoMessage = null,
                )
            }
            return
        }

        analysisJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isRunning = true,
                    cancelRequested = false,
                    hasAnalysis = false,
                    beforeDetections = emptyList(),
                    afterDetections = emptyList(),
                    beforeSegmentations = emptyList(),
                    afterSegmentations = emptyList(),
                    errorMessage = null,
                    infoMessage = "Đang chạy MOCK ${snapshot.mode.displayName} trên worker thread…",
                )
            }
            val images = listOf(before, after)
            try {
                when (snapshot.mode) {
                    YoloMode.DETECTION -> executor.detectAll(images).fold(
                        onSuccess = { results ->
                            if (results.size != images.size) {
                                showResultError(
                                    "Engine trả về ${results.size} kết quả, cần ${images.size}.",
                                )
                            } else {
                                _uiState.update {
                                    it.copy(
                                        isRunning = false,
                                        cancelRequested = false,
                                        beforeDetections = results[0],
                                        afterDetections = results[1],
                                        hasAnalysis = true,
                                        errorMessage = null,
                                        infoMessage = "MOCK Detection hoàn tất: " +
                                            "${results[0].size} box trước, " +
                                            "${results[1].size} box sau.",
                                    )
                                }
                            }
                        },
                        onFailure = ::showResultFailure,
                    )

                    YoloMode.SEGMENTATION -> executor.segmentAll(images).fold(
                        onSuccess = { results ->
                            if (results.size != images.size) {
                                showResultError(
                                    "Engine trả về ${results.size} kết quả, cần ${images.size}.",
                                )
                            } else {
                                _uiState.update {
                                    it.copy(
                                        isRunning = false,
                                        cancelRequested = false,
                                        beforeSegmentations = results[0],
                                        afterSegmentations = results[1],
                                        hasAnalysis = true,
                                        errorMessage = null,
                                        infoMessage = "MOCK Segmentation hoàn tất: " +
                                            "${results[0].size} mask trước, " +
                                            "${results[1].size} mask sau.",
                                    )
                                }
                            }
                        },
                        onFailure = ::showResultFailure,
                    )
                }
            } catch (cancellation: CancellationException) {
                _uiState.update {
                    it.copy(
                        isRunning = false,
                        cancelRequested = false,
                        hasAnalysis = false,
                        infoMessage = "Đã hủy tác vụ; engine (MOCK) đã được đóng.",
                    )
                }
                throw cancellation
            } finally {
                if (_uiState.value.isRunning) {
                    _uiState.update { it.copy(isRunning = false, cancelRequested = false) }
                }
            }
        }
    }

    fun cancel() {
        val job = analysisJob
        if (job == null || !job.isActive) return
        _uiState.update {
            it.copy(cancelRequested = true, infoMessage = "Đang hủy tác vụ…")
        }
        job.cancel()
    }

    /**
     * A6 chỉ dựng giao diện: chưa có engine thật + dataset (TV2) nên không chạy và
     * tuyệt đối không điền số mAP giả. Bảng mAP giữ "— chờ engine thật".
     */
    fun runEvaluation() {
        if (_uiState.value.isRunning) return
        _uiState.update {
            it.copy(
                evaluationMessage = "Chưa chạy đánh giá: chưa có engine YOLO thật và tập " +
                    "đánh giá từ TV2. Box mAP / mask mAP để trống — không điền số giả.",
                errorMessage = null,
            )
        }
    }

    private fun showResultFailure(error: Throwable) {
        if (error is CancellationException) return
        _uiState.update {
            it.copy(
                isRunning = false,
                cancelRequested = false,
                hasAnalysis = false,
                errorMessage = "Không chạy được overlay MOCK: ${error.toYoloMessage()}",
                infoMessage = null,
            )
        }
    }

    private fun showResultError(message: String) {
        _uiState.update {
            it.copy(
                isRunning = false,
                cancelRequested = false,
                hasAnalysis = false,
                errorMessage = message,
                infoMessage = null,
            )
        }
    }

    override fun onCleared() {
        analysisJob?.cancel()
        super.onCleared()
    }

    companion object {
        fun factory(): ViewModelProvider.Factory = viewModelFactory {
            initializer { YoloEvaluationViewModel(YoloRunner()) }
        }
    }
}

/** Chuyển lỗi kỹ thuật thành thông báo ngắn gọn, không đưa stack trace lên UI. */
internal fun Throwable.toYoloMessage(): String {
    val detail = buildString {
        append(message?.takeIf { it.isNotBlank() } ?: "không có thông tin chi tiết")
        val causeMessage = cause?.message
        if (!causeMessage.isNullOrBlank() && !contains(causeMessage)) {
            append(" (").append(causeMessage).append(')')
        }
    }
    return when (this) {
        is IllegalArgumentException -> "Dữ liệu đầu vào không hợp lệ: $detail"
        is IllegalStateException -> "Engine lỗi: $detail"
        is IOException -> "Không đọc được model/asset của engine: $detail"
        is LinkageError -> "Lỗi native của engine (${this::class.java.simpleName}): $detail"
        else -> "YOLO thất bại (${this::class.java.simpleName}): $detail"
    }
}
