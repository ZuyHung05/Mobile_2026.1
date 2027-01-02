package vn.tv3.instructir.yolo

/**
 * Hình học box giả của [MockYoloEngine], tách riêng khỏi android.graphics để unit
 * test JVM thuần (không cần Robolectric) kiểm tra được tính tất định và biên.
 *
 * Kết quả **chỉ phụ thuộc kích thước ảnh** (đúng ghi chú B1 của draft: "kết quả tất
 * định theo kích thước ảnh"), không đọc nội dung pixel — nên ảnh HARDWARE cũng chạy
 * được và cùng một ảnh luôn cho cùng box/mask.
 */
internal data class MockBox(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val classId: Int,
    val label: String,
    val confidence: Float,
)

internal object MockYoloGeometry {

    /** Class labels giả lập; không phải danh sách COCO thật của TV2. */
    val CLASS_LABELS: List<String> = listOf("mock_person", "mock_car", "mock_bicycle")

    private data class Shape(
        val leftFraction: Float,
        val topFraction: Float,
        val rightFraction: Float,
        val bottomFraction: Float,
        val classId: Int,
        val confidence: Float,
    )

    private val SHAPES = listOf(
        Shape(0.08f, 0.12f, 0.52f, 0.66f, classId = 0, confidence = 0.91f),
        Shape(0.55f, 0.30f, 0.90f, 0.62f, classId = 1, confidence = 0.78f),
        Shape(0.26f, 0.52f, 0.72f, 0.90f, classId = 2, confidence = 0.64f),
    )

    /** Segmentation dùng 2 mask (bỏ shape giữa) để overlay mask dễ nhìn. */
    private val SEGMENTATION_SHAPE_INDEXES = listOf(0, 2)

    /**
     * Ảnh rất lớn chỉ trả 1 mask: mỗi mask cùng kích thước ảnh gốc nên 2 mask ARGB_8888
     * cho ảnh > 4 MP sẽ tốn quá nhiều bộ nhớ. Số mask vẫn tất định theo kích thước.
     */
    private const val LARGE_IMAGE_PIXELS = 4_000_000

    fun detectionBoxes(width: Int, height: Int): List<MockBox> =
        SHAPES.map { it.toBox(width, height) }

    fun segmentationBoxes(width: Int, height: Int): List<MockBox> {
        require(width > 0 && height > 0) { "Kích thước ảnh phải > 0: ${width}×$height" }
        val indexes = if (width.toLong() * height > LARGE_IMAGE_PIXELS) {
            listOf(0)
        } else {
            SEGMENTATION_SHAPE_INDEXES
        }
        return indexes.map { SHAPES[it].toBox(width, height) }
    }

    private fun Shape.toBox(width: Int, height: Int): MockBox {
        require(width > 0 && height > 0) { "Kích thước ảnh phải > 0: ${width}×$height" }
        return MockBox(
            left = leftFraction * width,
            top = topFraction * height,
            right = rightFraction * width,
            bottom = bottomFraction * height,
            classId = classId,
            label = CLASS_LABELS[classId],
            confidence = confidence,
        )
    }
}
