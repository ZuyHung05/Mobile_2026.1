package vn.tv3.instructir.restoration

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.math.roundToInt

internal data class ComparisonZoom(val scale: Float = 1f, val offset: Offset = Offset.Zero) {
    fun transform(
        viewport: IntSize,
        image: IntSize,
        factor: Float,
        pan: Offset = Offset.Zero,
        centroid: Offset = Offset(viewport.width / 2f, viewport.height / 2f),
    ): ComparisonZoom {
        val next = (scale * factor).coerceIn(1f, 8f)
        if (next == 1f || viewport.width == 0 || viewport.height == 0) return ComparisonZoom()
        val fit = minOf(viewport.width.toFloat() / image.width, viewport.height.toFloat() / image.height)
        val maxX = ((image.width * fit * next - viewport.width) / 2f).coerceAtLeast(0f)
        val maxY = ((image.height * fit * next - viewport.height) / 2f).coerceAtLeast(0f)
        val anchor = centroid - Offset(viewport.width / 2f, viewport.height / 2f)
        val moved = anchor + (offset - anchor) * (next / scale) + pan
        // Offset phân biệt -0f và 0f; giữ trục không thể kéo ở đúng tâm.
        val x = if (maxX == 0f) 0f else moved.x.coerceIn(-maxX, maxX)
        val y = if (maxY == 0f) 0f else moved.y.coerceIn(-maxY, maxY)
        return ComparisonZoom(next, Offset(x, y))
    }
}

@Composable
internal fun ImageComparisonDialog(before: Bitmap, after: Bitmap?, initiallyAfter: Boolean, onDismiss: () -> Unit) {
    var showAfter by remember { mutableStateOf(initiallyAfter) }
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    val imageSize = IntSize(before.width, before.height)
    var zoom by remember(viewport, imageSize) { mutableStateOf(ComparisonZoom()) }
    val bitmap = if (showAfter && after != null) after else before
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    FilterChip(selected = !showAfter, onClick = { showAfter = false }, label = { Text("Trước") })
                    FilterChip(
                        selected = showAfter,
                        enabled = after != null,
                        onClick = { showAfter = true },
                        label = { Text("Sau") },
                    )
                    TextButton(onClick = onDismiss) { Text("Đóng") }
                }
                Box(
                    Modifier.fillMaxWidth().weight(1f).clipToBounds()
                        .onSizeChanged { viewport = it }
                        .pointerInput(viewport, imageSize) {
                            detectTransformGestures { centroid, pan, factor, _ ->
                                zoom = zoom.transform(viewport, imageSize, factor, pan, centroid)
                            }
                        },
                ) {
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = if (showAfter) "Ảnh sau khôi phục" else "Ảnh trước khôi phục",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize().graphicsLayer {
                            scaleX = zoom.scale
                            scaleY = zoom.scale
                            translationX = zoom.offset.x
                            translationY = zoom.offset.y
                        },
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        enabled = zoom.scale > 1f,
                        onClick = { zoom = zoom.transform(viewport, imageSize, 0.5f) },
                    ) { Text("Thu nhỏ") }
                    TextButton(onClick = { zoom = ComparisonZoom() }) {
                        Text("Vừa màn hình")
                    }
                    TextButton(
                        enabled = zoom.scale < 8f,
                        onClick = { zoom = zoom.transform(viewport, imageSize, 2f) },
                    ) { Text("Phóng to") }
                }
                Text("${(zoom.scale * 100).roundToInt()}% so với khung", Modifier.padding(bottom = 8.dp))
            }
        }
    }
}
