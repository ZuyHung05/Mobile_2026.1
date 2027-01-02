package vn.tv3.instructir.yolo

import android.graphics.Bitmap
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.util.Locale
import kotlin.math.roundToInt
import vn.tv3.instructir.restoration.ComparisonZoom
import vn.tv3.instructir.ui.components.StudioIcons
import vn.tv3.instructir.ui.theme.AppShapes
import vn.tv3.instructir.ui.theme.AppTheme
import vn.tv3.instructir.ui.theme.DarkAppColors
import vn.tv3.instructir.yolo.contract.Detection
import vn.tv3.instructir.yolo.contract.Segmentation

internal val YOLO_BOX_COLORS = listOf(
    Color(0xFF91A4FF), // Periwinkle Primary
    Color(0xFF52C998), // Emerald Mint
    Color(0xFFF2B86B), // Warm Amber
    Color(0xFFFF7474), // Coral Red
    Color(0xFF56CCF2), // Sky Cyan
)

/**
 * Preview pane showing an image with accurately mapped YOLO bounding boxes or masks.
 * Uses [remember] for ImageBitmap conversion to avoid per-frame wrapper allocations.
 */
@Composable
fun OverlayPreviewPane(
    label: String,
    bitmap: Bitmap?,
    detections: List<Detection>,
    segmentations: List<Segmentation>,
    modifier: Modifier = Modifier,
    isMock: Boolean = false,
    onClick: (() -> Unit)? = null,
    isActiveSlot: Boolean = false,
    badgeText: String? = null,
) {
    val colors = AppTheme.colors
    val imageBitmap = remember(bitmap) { bitmap?.asImageBitmap() }
    val maskBitmaps = remember(segmentations) { segmentations.map { it.mask.asImageBitmap() } }

    val borderColor by animateColorAsState(
        targetValue = if (isActiveSlot) colors.primary else colors.borderSubtle,
        animationSpec = tween(180),
        label = "yoloPaneBorder",
    )

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = if (isActiveSlot) FontWeight.SemiBold else FontWeight.Medium,
                ),
                color = if (isActiveSlot) colors.primary else colors.textSecondary,
            )
            if (bitmap != null) {
                Text(
                    text = "${bitmap.width}×${bitmap.height}",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFeatureSettings = "tnum",
                    ),
                    color = colors.textTertiary,
                )
            }
        }

        val prefix = if (isMock) "MOCK overlay" else "YOLO overlay"
        val overlayDescription = "$prefix $label: ${detections.size} box, ${segmentations.size} mask"
        val clickableModifier = if (onClick != null) {
            Modifier.clickable(
                onClickLabel = if (bitmap != null) "Phóng to overlay $label" else "Chọn ô $label",
                onClick = onClick,
            )
        } else {
            Modifier
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(196.dp)
                .clip(AppShapes.button)
                .background(if (bitmap != null) colors.imageCanvas else colors.surfaceElevated)
                .border(
                    width = if (isActiveSlot) 1.5.dp else 1.dp,
                    color = borderColor,
                    shape = AppShapes.button,
                )
                .then(clickableModifier)
                .semantics { contentDescription = overlayDescription },
            contentAlignment = Alignment.Center,
        ) {
            if (bitmap == null || imageBitmap == null) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(12.dp),
                ) {
                    Icon(
                        imageVector = StudioIcons.ImagePlus,
                        contentDescription = null,
                        tint = if (isActiveSlot) colors.primary else colors.textTertiary,
                        modifier = Modifier.size(22.dp),
                    )
                    Text(
                        text = if (isActiveSlot) "Chạm ảnh để nạp" else "Chưa chọn",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isActiveSlot) colors.primary else colors.textTertiary,
                    )
                }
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
                        image = imageBitmap,
                        srcOffset = IntOffset.Zero,
                        srcSize = IntSize(bitmap.width, bitmap.height),
                        dstOffset = dstOffset,
                        dstSize = dstSize,
                    )

                    segmentations.forEachIndexed { index, segmentation ->
                        val maskImg = maskBitmaps.getOrNull(index) ?: return@forEachIndexed
                        drawImage(
                            image = maskImg,
                            srcOffset = IntOffset.Zero,
                            srcSize = IntSize(segmentation.mask.width, segmentation.mask.height),
                            dstOffset = dstOffset,
                            dstSize = dstSize,
                        )
                    }

                    val boxCorner = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                    val strokePx = 2.dp.toPx()
                    detections.forEach { detection ->
                        val color = YOLO_BOX_COLORS[detection.classId.mod(YOLO_BOX_COLORS.size)]
                        val box = detection.box.toDisplayBox(transform)
                        drawRoundRect(
                            color = color.copy(alpha = 0.12f),
                            topLeft = Offset(box.left, box.top),
                            size = Size(box.width, box.height),
                            cornerRadius = boxCorner,
                        )
                        drawRoundRect(
                            color = color,
                            topLeft = Offset(box.left, box.top),
                            size = Size(box.width, box.height),
                            cornerRadius = boxCorner,
                            style = Stroke(width = strokePx),
                        )
                    }
                }
            }

            val topBadge = badgeText ?: if (isActiveSlot) "Đang chọn" else null
            if (topBadge != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                        .clip(AppShapes.badge)
                        .background(if (isActiveSlot) colors.primaryButton else colors.overlayScrim),
                ) {
                    Text(
                        text = topBadge,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = if (isActiveSlot) colors.onPrimaryButton else colors.overlayContent,
                        maxLines = 1,
                    )
                }
            }

            if (bitmap != null && onClick != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .size(28.dp)
                        .clip(AppShapes.circle)
                        .background(colors.overlayScrim),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = StudioIcons.ExpandFullscreen,
                        contentDescription = "Phóng to",
                        tint = colors.overlayContent,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }
    }
}

/**
 * Fullscreen YOLO overlay inspector supporting pinch-to-zoom, pan, double-tap zoom,
 * Before/After switching with preserved zoom, and overlay visibility toggle.
 */
@Composable
internal fun YoloOverlayDialog(
    beforeBitmap: Bitmap?,
    afterBitmap: Bitmap?,
    beforeDetections: List<Detection>,
    afterDetections: List<Detection>,
    beforeSegmentations: List<Segmentation>,
    afterSegmentations: List<Segmentation>,
    initiallyAfter: Boolean,
    isMock: Boolean,
    onDismiss: () -> Unit,
) {
    val dark = DarkAppColors
    val canShowBefore = beforeBitmap != null
    val canShowAfter = afterBitmap != null
    var showAfter by remember {
        mutableStateOf(
            when {
                initiallyAfter && canShowAfter -> true
                !initiallyAfter && canShowBefore -> false
                canShowAfter -> true
                else -> false
            },
        )
    }
    var showOverlay by remember { mutableStateOf(true) }
    var viewport by remember { mutableStateOf(IntSize.Zero) }

    val activeBitmap = if (showAfter && afterBitmap != null) afterBitmap else beforeBitmap
    val activeImage = remember(activeBitmap) { activeBitmap?.asImageBitmap() }
    val activeDetections = if (showAfter) afterDetections else beforeDetections
    val activeSegmentations = if (showAfter) afterSegmentations else beforeSegmentations
    val activeMaskImages = remember(activeSegmentations) {
        activeSegmentations.map { it.mask.asImageBitmap() }
    }
    val imageSize = IntSize(activeBitmap?.width ?: 1, activeBitmap?.height ?: 1)
    var zoom by remember(viewport, imageSize) { mutableStateOf(ComparisonZoom()) }

    val textMeasurer = rememberTextMeasurer()
    val labelStyle = remember {
        TextStyle(
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color(0xFF0B0E1D),
            fontFeatureSettings = "tnum",
        )
    }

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
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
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
                            OverlayDialogTab(
                                label = "Trước",
                                selected = !showAfter,
                                enabled = canShowBefore,
                                onClick = { showAfter = false },
                                modifier = Modifier.weight(1f),
                            )
                            OverlayDialogTab(
                                label = "Sau",
                                selected = showAfter,
                                enabled = canShowAfter,
                                onClick = { showAfter = true },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    Surface(
                        onClick = { showOverlay = !showOverlay },
                        color = if (showOverlay) dark.surfaceSelected else dark.surfaceElevated,
                        shape = AppShapes.circle,
                        border = BorderStroke(
                            1.dp,
                            if (showOverlay) dark.primary.copy(alpha = 0.5f) else dark.borderSubtle,
                        ),
                        modifier = Modifier.size(44.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (showOverlay) StudioIcons.Visibility else StudioIcons.VisibilityOff,
                                contentDescription = if (showOverlay) "Ẩn overlay" else "Hiện overlay",
                                tint = if (showOverlay) dark.primary else dark.textSecondary,
                                modifier = Modifier.size(20.dp),
                            )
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
                    if (activeBitmap != null && activeImage != null) {
                        Canvas(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    scaleX = zoom.scale
                                    scaleY = zoom.scale
                                    translationX = zoom.offset.x
                                    translationY = zoom.offset.y
                                },
                        ) {
                            val transform = OverlayTransform.fit(
                                imageWidth = activeBitmap.width,
                                imageHeight = activeBitmap.height,
                                displayWidth = size.width,
                                displayHeight = size.height,
                            )
                            if (!transform.isValid) return@Canvas

                            val dstOffset = IntOffset(
                                transform.offsetX.roundToInt(),
                                transform.offsetY.roundToInt(),
                            )
                            val dstSize = IntSize(
                                (activeBitmap.width * transform.scale).roundToInt(),
                                (activeBitmap.height * transform.scale).roundToInt(),
                            )

                            drawImage(
                                image = activeImage,
                                srcOffset = IntOffset.Zero,
                                srcSize = IntSize(activeBitmap.width, activeBitmap.height),
                                dstOffset = dstOffset,
                                dstSize = dstSize,
                            )

                            if (showOverlay) {
                                activeSegmentations.forEachIndexed { idx, segmentation ->
                                    val maskImg = activeMaskImages.getOrNull(idx) ?: return@forEachIndexed
                                    drawImage(
                                        image = maskImg,
                                        srcOffset = IntOffset.Zero,
                                        srcSize = IntSize(segmentation.mask.width, segmentation.mask.height),
                                        dstOffset = dstOffset,
                                        dstSize = dstSize,
                                    )
                                }

                                val padH = 5.dp.toPx()
                                val padV = 2.dp.toPx()
                                val tagCorner = CornerRadius(5.dp.toPx(), 5.dp.toPx())
                                val boxCorner = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                                val strokePx = (2.dp.toPx() / zoom.scale).coerceAtLeast(0.9f)

                                activeDetections.forEach { detection ->
                                    val color = YOLO_BOX_COLORS[detection.classId.mod(YOLO_BOX_COLORS.size)]
                                    val box = detection.box.toDisplayBox(transform)
                                    drawRoundRect(
                                        color = color.copy(alpha = 0.1f),
                                        topLeft = Offset(box.left, box.top),
                                        size = Size(box.width, box.height),
                                        cornerRadius = boxCorner,
                                    )
                                    drawRoundRect(
                                        color = color,
                                        topLeft = Offset(box.left, box.top),
                                        size = Size(box.width, box.height),
                                        cornerRadius = boxCorner,
                                        style = Stroke(width = strokePx),
                                    )

                                    val confText = String.format(Locale.US, "%.0f%%", detection.confidence * 100f)
                                    val tagText = "${detection.label} $confText"
                                    val measured = textMeasurer.measure(tagText, style = labelStyle)
                                    val tagW = measured.size.width + padH * 2f
                                    val tagH = measured.size.height + padV * 2f
                                    val maxTagX = (size.width - tagW).coerceAtLeast(0f)
                                    val tagX = box.left.coerceIn(0f, maxTagX)
                                    val rawTop = box.top - tagH - 2.dp.toPx()
                                    val tagY = if (rawTop >= 0f) {
                                        rawTop
                                    } else {
                                        box.top.coerceIn(0f, (size.height - tagH).coerceAtLeast(0f))
                                    }

                                    drawRoundRect(
                                        color = color,
                                        topLeft = Offset(tagX, tagY),
                                        size = Size(tagW, tagH),
                                        cornerRadius = tagCorner,
                                    )
                                    drawText(
                                        textLayoutResult = measured,
                                        topLeft = Offset(tagX + padH, tagY + padV),
                                    )
                                }

                                activeSegmentations.forEach { seg ->
                                    val color = YOLO_BOX_COLORS[seg.classId.mod(YOLO_BOX_COLORS.size)]
                                    val box = seg.box.toDisplayBox(transform)
                                    val confText = String.format(Locale.US, "%.0f%%", seg.confidence * 100f)
                                    val tagText = "${seg.label} $confText"
                                    val measured = textMeasurer.measure(tagText, style = labelStyle)
                                    val tagW = measured.size.width + padH * 2f
                                    val tagH = measured.size.height + padV * 2f
                                    val maxTagX = (size.width - tagW).coerceAtLeast(0f)
                                    val tagX = box.left.coerceIn(0f, maxTagX)
                                    val rawTop = box.top - tagH - 2.dp.toPx()
                                    val tagY = if (rawTop >= 0f) {
                                        rawTop
                                    } else {
                                        box.top.coerceIn(0f, (size.height - tagH).coerceAtLeast(0f))
                                    }

                                    drawRoundRect(
                                        color = color,
                                        topLeft = Offset(tagX, tagY),
                                        size = Size(tagW, tagH),
                                        cornerRadius = tagCorner,
                                    )
                                    drawText(
                                        textLayoutResult = measured,
                                        topLeft = Offset(tagX + padH, tagY + padV),
                                    )
                                }
                            }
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
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        val objectSummary = buildString {
                            if (isMock) append("MOCK · ")
                            append(if (showAfter) "Sau: " else "Trước: ")
                            append("${activeDetections.size} box · ${activeSegmentations.size} mask")
                            if (!showOverlay) append(" (đã ẩn overlay)")
                        }
                        Text(
                            text = objectSummary,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontFeatureSettings = "tnum",
                            ),
                            color = dark.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 2.dp),
                        )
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
                            Text(
                                text = "${(zoom.scale * 100).roundToInt()}%",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFeatureSettings = "tnum",
                                ),
                                color = dark.textSecondary,
                                modifier = Modifier.padding(start = 6.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OverlayDialogTab(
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
        label = "yoloDialogTabBg",
    )
    val fg by animateColorAsState(
        targetValue = when {
            !enabled -> dark.textTertiary
            selected -> dark.primary
            else -> dark.textSecondary
        },
        animationSpec = tween(160),
        label = "yoloDialogTabFg",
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
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                ),
                color = fg,
                maxLines = 1,
            )
        }
    }
}
