package vn.tv3.instructir.yolo

import android.graphics.RectF

/**
 * Phép biến đổi từ hệ tọa độ **pixel ảnh gốc** (engine trả về) sang hệ tọa độ
 * **canvas hiển thị** khi ảnh được vẽ vừa khung và giữ tỷ lệ (tương đương
 * `ContentScale.Fit`): scale = min(displayW / imageW, displayH / imageH), phần dư
 * được căn giữa theo trục còn lại.
 *
 * Tách khỏi android.graphics để unit test JVM thuần (không Robolectric) kiểm tra
 * được phép scale/căn giữa. UI dùng cùng một transform cho cả ảnh, box và mask nên
 * box/mask luôn khớp với ảnh đang hiển thị.
 */
data class OverlayTransform(
    val scale: Float,
    val offsetX: Float,
    val offsetY: Float,
) {
    val isValid: Boolean get() = scale > 0f

    fun mapX(imageX: Float): Float = offsetX + imageX * scale

    fun mapY(imageY: Float): Float = offsetY + imageY * scale

    fun mapBox(left: Float, top: Float, right: Float, bottom: Float): DisplayBox =
        DisplayBox(
            left = mapX(left),
            top = mapY(top),
            right = mapX(right),
            bottom = mapY(bottom),
        )

    companion object {
        /** Kích thước không hợp lệ (0/âm) → transform không hợp lệ, UI bỏ qua vẽ. */
        fun fit(
            imageWidth: Int,
            imageHeight: Int,
            displayWidth: Float,
            displayHeight: Float,
        ): OverlayTransform {
            if (imageWidth <= 0 || imageHeight <= 0 ||
                displayWidth <= 0f || displayHeight <= 0f
            ) {
                return OverlayTransform(scale = 0f, offsetX = 0f, offsetY = 0f)
            }
            val scale = minOf(
                displayWidth / imageWidth.toFloat(),
                displayHeight / imageHeight.toFloat(),
            )
            return OverlayTransform(
                scale = scale,
                offsetX = (displayWidth - imageWidth * scale) / 2f,
                offsetY = (displayHeight - imageHeight * scale) / 2f,
            )
        }
    }
}

/**
 * Chuyển `RectF` của engine (hệ pixel ảnh gốc) sang box hiển thị, không tự làm tròn
 * để giữ đúng tỷ lệ. UI dùng cho overlay; phép biến đổi có unit test ở
 * `app/src/test/.../yolo/OverlayTransformTest.kt`.
 */
internal fun RectF.toDisplayBox(transform: OverlayTransform): DisplayBox =
    transform.mapBox(left, top, right, bottom)

/** Box trong hệ tọa độ canvas hiển thị (pixel màn hình). */
data class DisplayBox(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
}
