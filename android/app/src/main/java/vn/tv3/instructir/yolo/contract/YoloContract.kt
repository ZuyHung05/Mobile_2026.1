package vn.tv3.instructir.yolo.contract

import android.graphics.Bitmap
import android.graphics.RectF

/**
 * Bản sao kiểu dữ liệu của hợp đồng API YOLO trong `docs/YOLO_API_DRAFT.md`
 * (draft TV3 gửi TV2, chưa chốt). Đặt trong app để mock và UI có thể biên dịch
 * trước khi module `:yolo-engine` tồn tại.
 *
 * Quy ước (giữ đúng draft):
 * - Mọi tọa độ tính bằng **pixel của ảnh gốc** đưa vào `detect`/`segment`,
 *   gốc ở góc trên-trái, x sang phải, y xuống dưới.
 * - `box` đã clip trong `[0, width] × [0, height]`, `left < right`, `top < bottom`.
 * - `Segmentation.mask` cùng kích thước với ảnh đầu vào, foreground = alpha != 0.
 * - Không phát hiện gì → list rỗng, không trả null.
 *
 * Khi TV2 bàn giao engine thật (B1): giữ nguyên các kiểu này làm biên của app,
 * viết adapter `vn.tv2.yolo.* → vn.tv3.instructir.yolo.contract.*` trong
 * `YoloRunner.DefaultEngineFactory`; ViewModel/overlay không phải sửa.
 */

data class Detection(
    val box: RectF,
    val classId: Int,
    val label: String,
    val confidence: Float,
)

data class Segmentation(
    val box: RectF,
    val classId: Int,
    val label: String,
    val confidence: Float,
    /** Mask cùng kích thước ảnh đầu vào; caller (app) sở hữu và recycle sau khi dùng. */
    val mask: Bitmap,
)

interface YoloEngine : AutoCloseable {
    fun detect(bitmap: Bitmap): List<Detection>

    fun segment(bitmap: Bitmap): List<Segmentation>

    /** Box mAP. Mock A6 chưa tính; engine thật TV2 trả [MapResult] kind = BOX. */
    fun evaluateDetection(samples: List<Sample>): MapResult

    /** Mask mAP. Mock A6 chưa tính; engine thật TV2 trả [MapResult] kind = MASK. */
    fun evaluateSegmentation(samples: List<Sample>): MapResult
}

// ---------------------------------------------------------------------------
// Kiểu bổ sung cho evaluation (mục 3 của docs/YOLO_API_DRAFT.md).
// A6 chưa dùng để hiển thị số (bảng mAP để trống chờ engine thật), nhưng khai
// báo sẵn để B2 chỉ việc nối pipeline, không đổi hợp đồng.
// ---------------------------------------------------------------------------

data class Sample(
    val id: String,
    val before: Bitmap,
    val after: Bitmap,
    val groundTruthBoxes: List<GroundTruthBox> = emptyList(),
    val groundTruthMasks: List<GroundTruthMask> = emptyList(),
)

data class GroundTruthBox(
    val classId: Int,
    val box: RectF,
)

data class GroundTruthMask(
    val classId: Int,
    val mask: Bitmap,
)

enum class MapKind { BOX, MASK }

data class MapResult(
    val kind: MapKind,
    val before: MapMetrics,
    val after: MapMetrics,
    val sampleCount: Int,
    val perClass: List<ClassMapResult> = emptyList(),
    val perDegradation: List<DegradationMapResult> = emptyList(),
)

data class DegradationMapResult(
    val degradation: String,
    val sampleCount: Int,
    val before: MapMetrics,
    val after: MapMetrics,
)

data class MapMetrics(
    val map50: Float,
    val map50_95: Float,
)

data class ClassMapResult(
    val classId: Int,
    val label: String,
    val before: MapMetrics,
    val after: MapMetrics,
    val groundTruthInstances: Int,
)
