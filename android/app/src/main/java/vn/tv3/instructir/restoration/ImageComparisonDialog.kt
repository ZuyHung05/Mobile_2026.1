package vn.tv3.instructir.restoration

import android.graphics.Bitmap
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.math.roundToInt
import vn.tv3.instructir.ui.components.StudioIcons
import vn.tv3.instructir.ui.theme.AppShapes
import vn.tv3.instructir.ui.theme.DarkAppColors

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
        val x = if (maxX == 0f) 0f else moved.x.coerceIn(-maxX, maxX)
        val y = if (maxY == 0f) 0f else moved.y.coerceIn(-maxY, maxY)
        return ComparisonZoom(next, Offset(x, y))
    }
}

private enum class DialogCompareMode(val label: String) {
    BEFORE("Trước"),
    AFTER("Sau"),
    SPLIT("Trượt"),
}

@Composable
internal fun ImageComparisonDialog(
    before: Bitmap,
    after: Bitmap?,
    initiallyAfter: Boolean,
    onDismiss: () -> Unit,
) {
    // Fullscreen viewer always uses calm darkroom tokens so image colors stay neutral.
    val dark = DarkAppColors
    var mode by remember {
        mutableStateOf(
            if (initiallyAfter && after != null) DialogCompareMode.AFTER else DialogCompareMode.BEFORE,
        )
    }
    var peekingBefore by remember { mutableStateOf(false) }
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    val imageSize = IntSize(before.width, before.height)
    var zoom by remember(viewport, imageSize) { mutableStateOf(ComparisonZoom()) }

    val showingAfter = after != null && mode == DialogCompareMode.AFTER && !peekingBefore
    val beforeImage = remember(before) { before.asImageBitmap() }
    val afterImage = remember(after) { after?.asImageBitmap() }
    val activeImage = if (showingAfter && afterImage != null) afterImage else beforeImage

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxSize(), color = dark.background) {
            Column(
                modifier = Modifier.safeDrawingPadding(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Surface(
                        color = dark.surface,
                        shape = AppShapes.secondaryButton,
                        border = BorderStroke(1.dp, dark.borderSubtle),
                        modifier = Modifier.weight(1f),
                    ) {
                        Row(
                            modifier = Modifier.padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            DialogSegmentTab(
                                label = DialogCompareMode.BEFORE.label,
                                selected = mode == DialogCompareMode.BEFORE,
                                enabled = true,
                                onClick = { mode = DialogCompareMode.BEFORE },
                                modifier = Modifier.weight(1f),
                            )
                            DialogSegmentTab(
                                label = DialogCompareMode.AFTER.label,
                                selected = mode == DialogCompareMode.AFTER,
                                enabled = after != null,
                                onClick = { mode = DialogCompareMode.AFTER },
                                modifier = Modifier.weight(1f),
                            )
                            if (after != null) {
                                DialogSegmentTab(
                                    label = DialogCompareMode.SPLIT.label,
                                    selected = mode == DialogCompareMode.SPLIT,
                                    enabled = true,
                                    onClick = { mode = DialogCompareMode.SPLIT },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                    Surface(
                        onClick = onDismiss,
                        color = dark.surfaceElevated,
                        shape = AppShapes.circle,
                        border = BorderStroke(1.dp, dark.borderSubtle),
                        modifier = Modifier.size(44.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = StudioIcons.CloseIcon,
                                contentDescription = "Đóng",
                                tint = dark.textPrimary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }

                if (mode == DialogCompareMode.SPLIT && after != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                    ) {
                        SplitComparisonView(
                            before = before,
                            after = after,
                            constrainAspectRatio = false,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    Surface(
                        color = dark.surface,
                        shape = AppShapes.badge,
                        border = BorderStroke(1.dp, dark.borderSubtle),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    ) {
                        Text(
                            text = "Kéo hoặc chạm lên ảnh để so sánh Trước / Sau",
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = dark.textSecondary,
                        )
                    }
                } else {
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
                            }
                            .pointerInput(viewport, imageSize) {
                                detectTapGestures(
                                    onDoubleTap = { tapOffset ->
                                        zoom = if (zoom.scale > 1.05f) {
                                            ComparisonZoom()
                                        } else {
                                            zoom.transform(
                                                viewport = viewport,
                                                image = imageSize,
                                                factor = 2.5f,
                                                centroid = tapOffset,
                                            )
                                        }
                                    },
                                )
                            },
                    ) {
                        Image(
                            bitmap = activeImage,
                            contentDescription = if (showingAfter) "Ảnh sau khôi phục" else "Ảnh trước khôi phục",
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
                        if (peekingBefore) {
                            Surface(
                                color = dark.overlayScrim,
                                shape = AppShapes.badge,
                                border = BorderStroke(1.dp, dark.borderSubtle),
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .padding(top = 12.dp),
                            ) {
                                Text(
                                    text = "Đang xem ảnh gốc (Trước)",
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = dark.textPrimary,
                                )
                            }
                        }
                    }

                    Surface(
                        color = dark.surface,
                        shape = AppShapes.card,
                        border = BorderStroke(1.dp, dark.borderSubtle),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                IconButton(
                                    enabled = zoom.scale > 1f,
                                    onClick = { zoom = zoom.transform(viewport, imageSize, 0.5f) },
                                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                                ) {
                                    Icon(
                                        imageVector = StudioIcons.ZoomOut,
                                        contentDescription = "Thu nhỏ",
                                        tint = if (zoom.scale > 1f) dark.primary else dark.textTertiary,
                                    )
                                }
                                IconButton(
                                    onClick = { zoom = ComparisonZoom() },
                                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                                ) {
                                    Icon(
                                        imageVector = StudioIcons.ResetFit,
                                        contentDescription = "Vừa màn hình",
                                        tint = dark.textPrimary,
                                    )
                                }
                                IconButton(
                                    enabled = zoom.scale < 8f,
                                    onClick = { zoom = zoom.transform(viewport, imageSize, 2f) },
                                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                                ) {
                                    Icon(
                                        imageVector = StudioIcons.ZoomIn,
                                        contentDescription = "Phóng to",
                                        tint = if (zoom.scale < 8f) dark.primary else dark.textTertiary,
                                    )
                                }
                                if (after != null && mode == DialogCompareMode.AFTER) {
                                    Surface(
                                        color = if (peekingBefore) dark.primaryButton else dark.surfaceElevated,
                                        shape = AppShapes.badge,
                                        border = BorderStroke(
                                            1.dp,
                                            if (peekingBefore) dark.primaryButton else dark.borderSubtle,
                                        ),
                                        modifier = Modifier
                                            .padding(start = 6.dp)
                                            .heightIn(min = 44.dp)
                                            .pointerInput(Unit) {
                                                detectTapGestures(
                                                    onPress = {
                                                        peekingBefore = true
                                                        tryAwaitRelease()
                                                        peekingBefore = false
                                                    },
                                                )
                                            },
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Icon(
                                                imageVector = StudioIcons.Visibility,
                                                contentDescription = null,
                                                tint = if (peekingBefore) dark.onPrimaryButton else dark.primary,
                                                modifier = Modifier.size(16.dp),
                                            )
                                            Text(
                                                text = "Giữ xem gốc",
                                                style = MaterialTheme.typography.labelMedium.copy(
                                                    fontWeight = FontWeight.SemiBold,
                                                ),
                                                color = if (peekingBefore) dark.onPrimaryButton else dark.textPrimary,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                            }
                            Text(
                                text = "${(zoom.scale * 100).roundToInt()}% · Chạm đúp để phóng nhanh",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFeatureSettings = "tnum",
                                ),
                                color = dark.textSecondary,
                                modifier = Modifier.padding(bottom = 2.dp),
                            )
                        }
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
    modifier: Modifier = Modifier,
) {
    val dark = DarkAppColors
    val bg by animateColorAsState(
        targetValue = if (selected) dark.surfaceSelected else Color.Transparent,
        animationSpec = tween(160),
        label = "dialogTabBg",
    )
    val fg by animateColorAsState(
        targetValue = when {
            !enabled -> dark.textTertiary
            selected -> dark.primary
            else -> dark.textSecondary
        },
        animationSpec = tween(160),
        label = "dialogTabFg",
    )
    Surface(
        onClick = onClick,
        enabled = enabled,
        color = bg,
        shape = AppShapes.control,
        modifier = modifier.heightIn(min = 40.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                ),
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
