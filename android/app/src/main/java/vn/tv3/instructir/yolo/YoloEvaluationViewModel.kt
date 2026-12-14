package vn.tv3.instructir.yolo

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
import vn.tv3.instructir.restoration.RestorationRunner
import vn.tv3.instructir.restoration.RestoreExecutor
import vn.tv3.instructir.ui.components.displayName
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
 * Trạng thái màn hình YOLO Evaluation đã tích hợp `:yolo-engine` (TV2) và `:restoration-engine` (TV1).
 */
data class YoloEvaluationUiState(
    val mode: YoloMode = YoloMode.DETECTION,
    val slot: ImageSlot = ImageSlot.BEFORE,
    val isMock: Boolean = false,
    val restoreTask: RestorationEngine.Task = RestorationEngine.Task.DEBLURRING,
    val evalBackend: RestorationEngine.Backend = RestorationEngine.Backend.AUTO,
    val beforeBitmap: Bitmap? = null,
    val afterBitmap: Bitmap? = null,
    val beforeDetections: List<Detection> = emptyList(),
    val afterDetections: List<Detection> = emptyList(),
    val beforeSegmentations: List<Segmentation> = emptyList(),
    val afterSegmentations: List<Segmentation> = emptyList(),
    val hasAnalysis: Boolean = false,
    val isRestoringPair: Boolean = false,
    val isRunning: Boolean = false,
    val isEvaluating: Boolean = false,
    val cancelRequested: Boolean = false,
    val errorMessage: String? = null,
    val infoMessage: String? = null,
    val evaluationProgress: EvaluationProgress? = null,
    val evaluationOutcome: EvaluationOutcome? = null,
    val evaluationMessage: String? = null,
) {
    val isBusy: Boolean
        get() = isRunning || isRestoringPair || isEvaluating

    val canAnalyze: Boolean
        get() = beforeBitmap != null && afterBitmap != null && !isBusy

    val canRestoreBeforeToAfter: Boolean
        get() = beforeBitmap != null && !isBusy

    val runButtonLabel: String
        get() = if (isMock) "Chạy ${mode.displayName} (MOCK)" else "Chạy ${mode.displayName}"

    val beforeOverlaySummary: String? get() = summaryFor(beforeDetections, beforeSegmentations)

    val afterOverlaySummary: String? get() = summaryFor(afterDetections, afterSegmentations)

    private fun summaryFor(
        detections: List<Detection>,
        segmentations: List<Segmentation>,
    ): String? {
        if (!hasAnalysis) return null
        val prefix = if (isMock) "MOCK · " else ""
        return when (mode) {
            YoloMode.DETECTION -> buildString {
                append(prefix).append("Detection · ").append(detections.size).append(" box")
                if (detections.isEmpty()) {
                    append(" (không phát hiện đối tượng)")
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
                append(prefix).append("Segmentation · ").append(segmentations.size).append(" mask")
                if (segmentations.isEmpty()) {
                    append(" (không phát hiện đối tượng)")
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
 * ViewModel cho YOLO Evaluation:
 * - Chạy Detection hoặc Segmentation độc lập trên worker `Dispatchers.Default` qua [YoloExecutor].
 * - Hỗ trợ khôi phục nhanh Ảnh trước → Ảnh sau bằng [RestoreExecutor] (`:restoration-engine`).
 * - Điều phối chạy đánh giá Box mAP & Mask mAP thực tế qua [EvaluationExecutor].
 */
class YoloEvaluationViewModel(
    private val executor: YoloExecutor = YoloRunner(),
    private val restoreExecutor: RestoreExecutor? = null,
    private val evaluationExecutor: EvaluationExecutor? = null,
    isMock: Boolean = false,
) : ViewModel() {

    private val _uiState = MutableStateFlow(YoloEvaluationUiState(isMock = isMock))
    val uiState: StateFlow<YoloEvaluationUiState> = _uiState.asStateFlow()

    private var activeJob: Job? = null

    fun selectMode(mode: YoloMode) {
        if (_uiState.value.isBusy) return
        _uiState.update {
            it.copy(
                mode = mode,
                beforeDetections = emptyList(),
                afterDetections = emptyList(),
                beforeSegmentations = emptyList(),
                afterSegmentations = emptyList(),
                hasAnalysis = false,
                errorMessage = null,
                infoMessage = if (it.isMock) {
                    "Đã chọn ${mode.displayName} (MOCK)."
                } else {
                    "Đã chọn chế độ ${mode.displayName}."
                },
            )
        }
    }

    fun selectSlot(slot: ImageSlot) {
        if (_uiState.value.isBusy) return
        _uiState.update {
            it.copy(
                slot = slot,
                errorMessage = null,
                infoMessage = "Ô nhận ảnh: ${slot.displayName}.",
            )
        }
    }

    fun selectRestoreTask(task: RestorationEngine.Task) {
        if (_uiState.value.isBusy) return
        _uiState.update { it.copy(restoreTask = task, errorMessage = null) }
    }

    fun selectEvalBackend(backend: RestorationEngine.Backend) {
        if (_uiState.value.isBusy) return
        _uiState.update { it.copy(evalBackend = backend, errorMessage = null) }
    }

    fun onImageSelected(slot: ImageSlot, bitmap: Bitmap?, suggestedTask: RestorationEngine.Task? = null) {
        if (_uiState.value.isBusy) return
        _uiState.update { current ->
            current.copy(
                restoreTask = if (slot == ImageSlot.BEFORE && suggestedTask != null) suggestedTask else current.restoreTask,
                beforeBitmap = if (slot == ImageSlot.BEFORE) bitmap else current.beforeBitmap,
                afterBitmap = if (slot == ImageSlot.AFTER) bitmap else current.afterBitmap,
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
        if (_uiState.value.isBusy) return
        _uiState.update {
            it.copy(errorMessage = message, infoMessage = null)
        }
    }

    /** Chạy `:restoration-engine` thật trên Ảnh trước để điền tự động vào Ảnh sau. */
    fun restoreBeforeToAfter() {
        val snapshot = _uiState.value
        if (snapshot.isBusy) return
        val before = snapshot.beforeBitmap
        if (before == null) {
            _uiState.update {
                it.copy(errorMessage = "Cần chọn Ảnh trước trước khi khôi phục.", infoMessage = null)
            }
            return
        }
        val runner = restoreExecutor
        if (runner == null) {
            _uiState.update {
                it.copy(errorMessage = "Chưa cấu hình RestorationRunner.", infoMessage = null)
            }
            return
        }

        activeJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isRestoringPair = true,
                    cancelRequested = false,
                    hasAnalysis = false,
                    beforeDetections = emptyList(),
                    afterDetections = emptyList(),
                    beforeSegmentations = emptyList(),
                    afterSegmentations = emptyList(),
                    errorMessage = null,
                    infoMessage = "Đang khôi phục Ảnh trước (${snapshot.restoreTask.displayName()} · ${snapshot.evalBackend.displayName()})…",
                )
            }
            try {
                runner.restore(snapshot.evalBackend, snapshot.restoreTask, before).fold(
                    onSuccess = { outcome ->
                        val backendNote = if (outcome.fallbackReason != null) {
                            "${outcome.backend.displayName()} (fallback)"
                        } else {
                            outcome.backend.displayName()
                        }
                        _uiState.update {
                            it.copy(
                                isRestoringPair = false,
                                cancelRequested = false,
                                afterBitmap = outcome.bitmap,
                                errorMessage = null,
                                infoMessage = "Đã khôi phục xong Ảnh sau ($backendNote · ${outcome.elapsedMs} ms). Có thể chạy Detection/Segmentation ngay.",
                            )
                        }
                    },
                    onFailure = { error ->
                        _uiState.update {
                            it.copy(
                                isRestoringPair = false,
                                cancelRequested = false,
                                errorMessage = "Khôi phục Ảnh trước thất bại: ${error.toYoloMessage()}",
                                infoMessage = null,
                            )
                        }
                    },
                )
            } catch (cancellation: CancellationException) {
                _uiState.update {
                    it.copy(
                        isRestoringPair = false,
                        cancelRequested = false,
                        infoMessage = "Đã hủy khôi phục Ảnh trước.",
                    )
                }
                throw cancellation
            } finally {
                if (_uiState.value.isRestoringPair) {
                    _uiState.update { it.copy(isRestoringPair = false, cancelRequested = false) }
                }
            }
        }
    }

    fun runAnalysis() {
        val snapshot = _uiState.value
        if (snapshot.isBusy) return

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

        val tag = if (snapshot.isMock) "MOCK " else ""
        activeJob = viewModelScope.launch {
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
                    infoMessage = "Đang chạy ${tag}${snapshot.mode.displayName} trên worker thread…",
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
                                        infoMessage = "${tag}Detection hoàn tất: " +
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
                                        infoMessage = "${tag}Segmentation hoàn tất: " +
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
                val closedMsg = if (snapshot.isMock) {
                    "Đã hủy tác vụ; engine (MOCK) đã được đóng."
                } else {
                    "Đã hủy tác vụ; YoloEngine đã được đóng."
                }
                _uiState.update {
                    it.copy(
                        isRunning = false,
                        cancelRequested = false,
                        hasAnalysis = false,
                        infoMessage = closedMsg,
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

    /** Chạy luồng đánh giá mAP thật: RestorationEngine (TV1) -> YoloEngine (TV2) -> Box/Mask mAP. */
    fun runEvaluation() {
        val snapshot = _uiState.value
        if (snapshot.isBusy) return

        val evalRunner = evaluationExecutor
        if (evalRunner == null || snapshot.isMock) {
            _uiState.update {
                it.copy(
                    evaluationMessage = "Chưa chạy đánh giá: chưa có engine YOLO thật và tập " +
                        "đánh giá từ TV2. Box mAP / mask mAP để trống — không điền số giả.",
                    errorMessage = null,
                )
            }
            return
        }

        activeJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isEvaluating = true,
                    cancelRequested = false,
                    evaluationProgress = null,
                    evaluationMessage = "Đang khởi tạo RestorationEngine & YoloEngine…",
                    infoMessage = null,
                    errorMessage = null,
                )
            }
            try {
                evalRunner.evaluate(
                    backend = snapshot.evalBackend,
                    onProgress = { progress ->
                        _uiState.update {
                            it.copy(
                                evaluationProgress = progress,
                                evaluationMessage = "Mẫu ${progress.completed}/${progress.total} (${progress.currentDegradation}): ${progress.currentSampleId}",
                            )
                        }
                    },
                ).fold(
                    onSuccess = { outcome ->
                        val backendLabel = if (outcome.fallbackReason != null) {
                            "${outcome.requestedBackend.displayName()} → ${outcome.actualBackend.displayName()} (${outcome.fallbackReason})"
                        } else {
                            outcome.actualBackend.displayName()
                        }
                        val sec = String.format(Locale.US, "%.1f", outcome.elapsedMs / 1000.0)
                        _uiState.update {
                            it.copy(
                                isEvaluating = false,
                                cancelRequested = false,
                                evaluationProgress = null,
                                evaluationOutcome = outcome,
                                evaluationMessage = "Đánh giá hoàn tất ${outcome.sampleCount} mẫu trong ${sec}s · Restoration backend: $backendLabel",
                                errorMessage = null,
                            )
                        }
                    },
                    onFailure = { error ->
                        _uiState.update {
                            it.copy(
                                isEvaluating = false,
                                cancelRequested = false,
                                evaluationProgress = null,
                                evaluationMessage = null,
                                errorMessage = "Đánh giá mAP thất bại: ${error.toYoloMessage()}",
                            )
                        }
                    },
                )
            } catch (cancellation: CancellationException) {
                _uiState.update {
                    it.copy(
                        isEvaluating = false,
                        cancelRequested = false,
                        evaluationProgress = null,
                        evaluationMessage = "Đã hủy đánh giá mAP; cả hai engine đã được đóng an toàn.",
                    )
                }
                throw cancellation
            } finally {
                if (_uiState.value.isEvaluating) {
                    _uiState.update {
                        it.copy(
                            isEvaluating = false,
                            cancelRequested = false,
                            evaluationProgress = null,
                        )
                    }
                }
            }
        }
    }

    fun cancel() {
        val job = activeJob
        if (job == null || !job.isActive) return
        _uiState.update {
            it.copy(cancelRequested = true, infoMessage = null)
        }
        job.cancel()
    }

    private fun showResultFailure(error: Throwable) {
        if (error is CancellationException) return
        val label = if (_uiState.value.isMock) "overlay MOCK" else "YOLO"
        _uiState.update {
            it.copy(
                isRunning = false,
                cancelRequested = false,
                hasAnalysis = false,
                errorMessage = "Không chạy được $label: ${error.toYoloMessage()}",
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
        activeJob?.cancel()
        super.onCleared()
    }

    companion object {
        fun factory(context: Context): ViewModelProvider.Factory = viewModelFactory {
            val appCtx = context.applicationContext
            initializer {
                YoloEvaluationViewModel(
                    executor = YoloRunner(appCtx),
                    restoreExecutor = RestorationRunner(appCtx),
                    evaluationExecutor = AssetDatasetEvaluationRunner(appCtx),
                    isMock = false,
                )
            }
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
