package vn.tv3.instructir.yolo

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Chế độ đánh giá YOLO độc lập theo yêu cầu đồ án. */
enum class YoloMode(val displayName: String) {
    DETECTION("Detection"),
    SEGMENTATION("Segmentation"),
}

/**
 * Trạng thái màn hình YOLO Evaluation ở bước A2.
 *
 * Engine YOLO của TV2 chưa bàn giao nên màn hình chỉ là khung, gắn nhãn MOCK rõ ràng và
 * không hiển thị bất kỳ số mAP nào. A6 sẽ thêm mock theo hợp đồng API và overlay box/mask.
 */
data class YoloEvaluationUiState(
    val mode: YoloMode = YoloMode.DETECTION,
    val engineAvailable: Boolean = false,
    val isMock: Boolean = true,
    val statusMessage: String =
        "Chưa có engine YOLO (TV2). Màn hình đang ở khung MOCK, chưa chạy đánh giá.",
)

class YoloEvaluationViewModel : ViewModel() {
    private val _uiState = MutableStateFlow(YoloEvaluationUiState())
    val uiState: StateFlow<YoloEvaluationUiState> = _uiState.asStateFlow()

    fun selectMode(mode: YoloMode) {
        _uiState.update {
            it.copy(
                mode = mode,
                statusMessage = "Đã chọn ${mode.displayName}. " +
                    "Engine thật chưa có; overlay box/mask sẽ được thêm ở A6.",
            )
        }
    }
}
