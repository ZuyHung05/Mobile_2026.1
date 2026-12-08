package vn.tv3.instructir.yolo

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import vn.tv3.instructir.yolo.contract.Detection
import vn.tv3.instructir.yolo.contract.MapResult
import vn.tv3.instructir.yolo.contract.Sample
import vn.tv3.instructir.yolo.contract.Segmentation
import vn.tv3.instructir.yolo.contract.YoloEngine

/**
 * Engine YOLO GIẢ để hoàn thiện UI trước khi TV2 bàn giao `:yolo-engine`.
 *
 * - `detect`/`segment` trả box/mask giả **tất định theo kích thước ảnh** (cùng ảnh →
 *   cùng kết quả), tọa độ pixel ảnh gốc, không đọc nội dung pixel.
 * - Giữ đúng lifecycle của hợp đồng: tạo/dùng/đóng cùng một thread; gọi sau `close()`
 *   ném [IllegalStateException]; `close()` idempotent.
 * - `evaluate*` **không tính mAP giả**: ném [UnsupportedOperationException]. UI A6 để
 *   bảng mAP trống "— chờ engine thật", không điền số.
 *
 * Mọi kết quả từ engine này đều được UI gắn nhãn MOCK.
 */
class MockYoloEngine : YoloEngine {

    private val ownerThread: Thread = Thread.currentThread()
    private var closed: Boolean = false

    override fun detect(bitmap: Bitmap): List<Detection> {
        checkUsable()
        validateInput(bitmap)
        return MockYoloGeometry.detectionBoxes(bitmap.width, bitmap.height).map { box ->
            Detection(
                box = box.toRectF(),
                classId = box.classId,
                label = box.label,
                confidence = box.confidence,
            )
        }
    }

    override fun segment(bitmap: Bitmap): List<Segmentation> {
        checkUsable()
        validateInput(bitmap)
        return MockYoloGeometry.segmentationBoxes(bitmap.width, bitmap.height).map { box ->
            val mask = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
            drawMockMask(mask, box)
            Segmentation(
                box = box.toRectF(),
                classId = box.classId,
                label = box.label,
                confidence = box.confidence,
                mask = mask,
            )
        }
    }

    override fun evaluateDetection(samples: List<Sample>): MapResult {
        checkUsable()
        throw unsupportedEvaluation()
    }

    override fun evaluateSegmentation(samples: List<Sample>): MapResult {
        checkUsable()
        throw unsupportedEvaluation()
    }

    override fun close() {
        checkOwnerThread()
        // Idempotent: gọi lại là no-op, không ném lỗi.
        closed = true
    }

    private fun unsupportedEvaluation(): UnsupportedOperationException =
        UnsupportedOperationException(
            "MockYoloEngine không tính mAP. mAP box/mask để trống chờ engine thật TV2.",
        )

    private fun checkUsable() {
        checkOwnerThread()
        if (closed) {
            throw IllegalStateException("Engine is closed")
        }
    }

    private fun checkOwnerThread() {
        if (Thread.currentThread() !== ownerThread) {
            throw IllegalStateException(
                "YoloEngine phải được tạo/dùng/đóng trên cùng một thread " +
                    "(owner=${ownerThread.name}, current=${Thread.currentThread().name}).",
            )
        }
    }

    private fun validateInput(bitmap: Bitmap) {
        require(!bitmap.isRecycled) { "Bitmap đầu vào đã bị recycle." }
        require(bitmap.width > 0 && bitmap.height > 0) {
            "Bitmap đầu vào rỗng: ${bitmap.width}×${bitmap.height}."
        }
    }

    private fun MockBox.toRectF(): RectF = RectF(left, top, right, bottom)

    private fun drawMockMask(mask: Bitmap, box: MockBox) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = when (box.classId) {
                0 -> Color.argb(110, 21, 101, 192)
                1 -> Color.argb(110, 46, 125, 50)
                else -> Color.argb(110, 198, 40, 40)
            }
            style = Paint.Style.FILL
        }
        Canvas(mask).drawOval(
            RectF(box.left, box.top, box.right, box.bottom),
            paint,
        )
    }
}
