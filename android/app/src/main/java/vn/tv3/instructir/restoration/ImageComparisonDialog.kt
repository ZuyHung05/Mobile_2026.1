package vn.tv3.instructir.restoration

import android.graphics.Bitmap
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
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
internal fun ImageComparisonDialog(
    before: Bitmap,
    after: Bitmap?,
    initiallyAfter: Boolean,
    onDismiss: () -> Unit,
) {
    var showAfter by remember { mutableStateOf(initiallyAfter) }
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    val imageSize = IntSize(before.width, before.height)
    var zoom by remember(viewport, imageSize) { mutableStateOf(ComparisonZoom()) }
    val bitmap = if (showAfter && after != null) after else before

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxSize(), color = Color(0xFF070B12)) {
            Column(
                modifier = Modifier.safeDrawingPadding(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Surface(
                        color = Color(0xFF151F33),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, Color(0xFF23314A)),
                    ) {
                        Row(modifier = Modifier.padding(3.dp)) {
                            DialogSegmentTab(
                                label = "Trước",
                                selected = !showAfter,
                                enabled = true,
                                onClick = { showAfter = false },
                            )
                            DialogSegmentTab(
                                label = "Sau",
                                selected = showAfter,
                                enabled = after != null,
                                onClick = { showAfter = true },
                            )
                        }
                    }
                    Surface(
                        onClick = onDismiss,
                        color = Color(0xFF151F33),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, Color(0xFF23314A)),
                    ) {
                        Text(
                            text = "Đóng",
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            style = MaterialTheme.typography.labelLarge,
                            color = Color(0xFFF1F5F9),
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .clipToBounds()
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
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = zoom.scale
                                scaleY = zoom.scale
                                translationX = zoom.offset.x
                                translationY = zoom.offset.y
                            },
                    )
                }

                Surface(
                    color = Color(0xFF11192A),
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, Color(0xFF23314A)),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            TextButton(
                                enabled = zoom.scale > 1f,
                                onClick = { zoom = zoom.transform(viewport, imageSize, 0.5f) },
                            ) {
                                Text("Thu nhỏ", color = if (zoom.scale > 1f) Color(0xFF2DD4BF) else Color(0xFF475569))
                            }
                            TextButton(onClick = { zoom = ComparisonZoom() }) {
                                Text("Vừa màn hình", color = Color(0xFFF1F5F9))
                            }
                            TextButton(
                                enabled = zoom.scale < 8f,
                                onClick = { zoom = zoom.transform(viewport, imageSize, 2f) },
                            ) {
                                Text("Phóng to", color = if (zoom.scale < 8f) Color(0xFF2DD4BF) else Color(0xFF475569))
                            }
                        }
                        Text(
                            text = "${(zoom.scale * 100).roundToInt()}% so với khung",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFeatureSettings = "tnum",
                            ),
                            color = Color(0xFF94A3B8),
                            modifier = Modifier.padding(bottom = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DialogSegmentTab(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val bg by animateColorAsState(
        targetValue = if (selected) Color(0xFF2DD4BF) else Color.Transparent,
        animationSpec = tween(150),
        label = "dialogTabBg",
    )
    val fg by animateColorAsState(
        targetValue = when {
            !enabled -> Color(0xFF475569)
            selected -> Color(0xFF042F2E)
            else -> Color(0xFFCBD5E1)
        },
        animationSpec = tween(150),
        label = "dialogTabFg",
    )
    Surface(
        onClick = onClick,
        enabled = enabled,
        color = bg,
        shape = RoundedCornerShape(9.dp),
    ) {
        Text(
            text = label,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = fg,
        )
    }
}
