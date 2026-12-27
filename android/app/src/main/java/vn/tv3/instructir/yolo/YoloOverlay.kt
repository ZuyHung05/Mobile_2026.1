package vn.tv3.instructir.yolo

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import vn.tv3.instructir.yolo.contract.Detection
import vn.tv3.instructir.yolo.contract.Segmentation

private val BOX_COLORS = listOf(
    Color(0xFF38BDF8),
    Color(0xFF2DD4BF),
    Color(0xFFFB7185),
    Color(0xFFFBBF24),
)

/**
 * Một pane ảnh trước/sau có overlay box hoặc mask. Ảnh được vẽ vừa khung, giữ tỷ lệ;
 * box/mask dùng **cùng** [OverlayTransform] với ảnh nên tọa độ pixel ảnh gốc luôn khớp.
 */
@Composable
fun OverlayPreviewPane(
    label: String,
    bitmap: Bitmap?,
    detections: List<Detection>,
    segmentations: List<Segmentation>,
    modifier: Modifier = Modifier,
    isMock: Boolean = false,
) {
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val prefix = if (isMock) "MOCK overlay" else "YOLO overlay"
        val overlayDescription = "$prefix $label: ${detections.size} box, " +
            "${segmentations.size} mask"
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp)
                .height(168.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                .border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                    shape = RoundedCornerShape(14.dp),
                )
                .semantics { contentDescription = overlayDescription },
            contentAlignment = Alignment.Center,
        ) {
            if (bitmap == null) {
                Text(
                    text = "Chưa chọn",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val transform = OverlayTransform.fit(
                        imageWidth = bitmap.width,
                        imageHeight = bitmap.height,
                        displayWidth = size.width,
                        displayHeight = size.height,
                    )
                    if (!transform.isValid) return@Canvas

                    val dstOffset = IntOffset(
                        transform.offsetX.roundToInt(),
                        transform.offsetY.roundToInt(),
                    )
                    val dstSize = IntSize(
                        (bitmap.width * transform.scale).roundToInt(),
                        (bitmap.height * transform.scale).roundToInt(),
                    )

                    drawImage(
                        image = bitmap.asImageBitmap(),
                        srcOffset = IntOffset.Zero,
                        srcSize = IntSize(bitmap.width, bitmap.height),
                        dstOffset = dstOffset,
                        dstSize = dstSize,
                    )

                    // Mask có alpha sẵn (foreground alpha != 0) — vẽ đè đúng khung ảnh.
                    segmentations.forEach { segmentation ->
                        drawImage(
                            image = segmentation.mask.asImageBitmap(),
                            srcOffset = IntOffset.Zero,
                            srcSize = IntSize(segmentation.mask.width, segmentation.mask.height),
                            dstOffset = dstOffset,
                            dstSize = dstSize,
                        )
                    }

                    detections.forEach { detection ->
                        val box = detection.box.toDisplayBox(transform)
                        drawRect(
                            color = BOX_COLORS[detection.classId.mod(BOX_COLORS.size)],
                            topLeft = Offset(box.left, box.top),
                            size = Size(box.width, box.height),
                            style = Stroke(width = 2.5.dp.toPx()),
                        )
                    }
                }
            }
        }
        if (bitmap != null) {
            Text(
                text = "${bitmap.width}×${bitmap.height}",
                modifier = Modifier.padding(top = 4.dp),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFeatureSettings = "tnum",
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
