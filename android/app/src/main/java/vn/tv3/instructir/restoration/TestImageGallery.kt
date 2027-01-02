package vn.tv3.instructir.restoration

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import vn.tv3.instructir.ui.components.StudioIcons
import vn.tv3.instructir.ui.components.viLabel
import vn.tv3.instructir.ui.theme.AppShapes
import vn.tv3.instructir.ui.theme.AppTheme

@Composable
internal fun rememberTestImages(): List<TestImage> {
    val context = LocalContext.current
    var images by remember(context) { mutableStateOf(TestImageRepository.peekCached()) }
    LaunchedEffect(context) {
        if (images.isEmpty()) {
            images = TestImageRepository.list(context)
        }
    }
    return images
}

/**
 * Horizontal thumbnail strip for bundled sample images (72dp rounded square tiles).
 */
@Composable
fun SampleImageList(
    images: List<TestImage>,
    selectedAssetPath: String?,
    enabled: Boolean,
    onSelected: (TestImage) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
) {
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(items = images, key = { it.assetPath }) { image ->
            SampleImageTile(
                image = image,
                selected = image.assetPath == selectedAssetPath,
                enabled = enabled,
                onClick = { onSelected(image) },
            )
        }
    }
}

@Composable
private fun SampleImageTile(
    image: TestImage,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    val colors = AppTheme.colors
    val haptic = LocalHapticFeedback.current
    var thumbnail by remember(context, image.assetPath) {
        mutableStateOf(TestImageRepository.peekCachedThumbnail(image.assetPath)?.asImageBitmap())
    }
    LaunchedEffect(context, image.assetPath) {
        if (thumbnail == null) {
            thumbnail = TestImageRepository.loadThumbnail(context, image)?.asImageBitmap()
        }
    }

    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.95f else 1f,
        animationSpec = tween(140),
        label = "sampleThumbScale",
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) colors.primary else colors.borderSubtle,
        animationSpec = tween(180),
        label = "sampleThumbBorder",
    )

    Column(
        modifier = Modifier
            .width(74.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(AppShapes.thumbnail)
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                },
            )
            .semantics { this.selected = selected },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(72.dp)
                .clip(AppShapes.thumbnail)
                .background(colors.imageCanvas)
                .border(
                    width = if (selected) 2.dp else 1.dp,
                    color = borderColor,
                    shape = AppShapes.thumbnail,
                ),
            contentAlignment = Alignment.Center,
        ) {
            thumbnail?.let { bitmap ->
                Image(
                    bitmap = bitmap,
                    contentDescription = "Ảnh mẫu ${image.suggestedTask?.viLabel() ?: image.fileName}",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (selected) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(5.dp)
                        .size(20.dp)
                        .clip(AppShapes.circle)
                        .background(colors.primaryButton),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = StudioIcons.Check,
                        contentDescription = "Đang chọn",
                        tint = colors.onPrimaryButton,
                        modifier = Modifier.size(12.dp),
                    )
                }
            }
        }
        Text(
            text = image.suggestedTask?.viLabel() ?: image.fileName,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            ),
            color = if (selected) colors.textPrimary else colors.textSecondary,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
