package vn.tv3.instructir.restoration

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
internal fun rememberTestImages(): List<TestImage> {
    val context = LocalContext.current
    var images by remember(context) { mutableStateOf(emptyList<TestImage>()) }
    LaunchedEffect(context) {
        images = TestImageRepository.list(context)
    }
    return images
}

/**
 * Gallery ảnh test đóng gói: mỗi ảnh là một card bấm được, có thumbnail + tên file +
 * kích thước thật. Dùng FlowRow thay vì cuộn ngang để cả 5 ảnh đều nhìn thấy (và bấm
 * được bằng uiautomator mà không cần vuốt ngang).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TestImageGallery(
    images: List<TestImage>,
    selectedAssetPath: String?,
    enabled: Boolean,
    onSelected: (TestImage) -> Unit,
    modifier: Modifier = Modifier,
) {
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        maxItemsInEachRow = 3,
    ) {
        images.forEach { image ->
            TestImageTile(
                image = image,
                selected = image.assetPath == selectedAssetPath,
                enabled = enabled,
                onClick = { onSelected(image) },
            )
        }
    }
}

@Composable
private fun TestImageTile(
    image: TestImage,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    var thumbnail by remember(context, image.assetPath) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(context, image.assetPath) {
        thumbnail = TestImageRepository.loadThumbnail(context, image)?.asImageBitmap()
    }
    Card(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.width(112.dp),
        colors = if (selected) {
            CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        } else {
            CardDefaults.cardColors()
        },
    ) {
        Column(
            modifier = Modifier.padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                thumbnail?.let { bitmap ->
                    Image(
                        bitmap = bitmap,
                        contentDescription = "Ảnh test ${image.fileName}",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            Text(
                text = image.fileName,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = image.sizeLabel,
                style = MaterialTheme.typography.labelSmall,
                color = if (selected) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
    }
}
