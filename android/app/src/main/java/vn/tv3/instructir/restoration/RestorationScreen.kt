package vn.tv3.instructir.restoration

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import vn.tv1.restoration.RestorationEngine
import vn.tv3.instructir.ui.components.BackendSelector
import vn.tv3.instructir.ui.components.StudioCallout
import vn.tv3.instructir.ui.components.StudioCard
import vn.tv3.instructir.ui.components.StudioMetricTile
import vn.tv3.instructir.ui.components.StudioOutlinedButton
import vn.tv3.instructir.ui.components.StudioPillBadge
import vn.tv3.instructir.ui.components.StudioPrimaryButton
import vn.tv3.instructir.ui.components.TaskSelector
import vn.tv3.instructir.ui.components.displayName

/**
 * Entry point cho tab Restoration: tạo ViewModel gắn với Context, collect StateFlow,
 * nạp gallery ảnh test đóng gói và nối Photo Picker hệ thống (không cần runtime permission).
 * Giải mã ảnh chạy trên IO; inference chỉ chạy trong [RestorationRunner] trên worker.
 */
@Composable
fun RestorationRoute(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val factory = remember(context) { RestorationViewModel.factory(context) }
    val viewModel: RestorationViewModel = viewModel(factory = factory)
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    val testImages = rememberTestImages()
    var selectedTestAsset by rememberSaveable { mutableStateOf<String?>(null) }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            selectedTestAsset = null
            scope.launch {
                ImageLoading.decode(context, uri, rejectOversized = true).fold(
                    onSuccess = { bitmap -> viewModel.onImageSelected(bitmap) },
                    onFailure = { error -> viewModel.onImageLoadFailed(ImageLoading.userMessage(error)) },
                )
            }
        }
    }

    RestorationScreen(
        state = state,
        testImages = testImages,
        selectedTestAsset = selectedTestAsset,
        onTaskSelected = viewModel::selectTask,
        onBackendSelected = viewModel::selectBackend,
        onImproveQualityResizeChanged = viewModel::setImproveQualityResize,
        onRun = viewModel::runRestore,
        onCancel = viewModel::cancel,
        onSave = viewModel::saveOutput,
        onPickFromLibrary = {
            photoPicker.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
            )
        },
        onTestImageSelected = { image ->
            scope.launch {
                val bitmap = TestImageRepository.load(context, image)
                if (bitmap != null) {
                    selectedTestAsset = image.assetPath
                    viewModel.onImageSelected(bitmap, image.suggestedTask)
                } else {
                    viewModel.onImageLoadFailed("Không đọc được ảnh test ${image.fileName}.")
                }
            }
        },
        modifier = modifier,
    )
}

@Composable
fun RestorationScreen(
    state: RestorationUiState,
    testImages: List<TestImage>,
    selectedTestAsset: String?,
    onTaskSelected: (RestorationEngine.Task) -> Unit,
    onBackendSelected: (RestorationEngine.Backend) -> Unit,
    onImproveQualityResizeChanged: (Boolean) -> Unit,
    onRun: () -> Unit,
    onCancel: () -> Unit,
    onSave: () -> Unit,
    onPickFromLibrary: () -> Unit,
    onTestImageSelected: (TestImage) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Restoration",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                StudioPillBadge(
                    text = "InstructIR-7D",
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            Text(
                text = "Khôi phục ảnh suy thoái trên thiết bị bằng mô hình InstructIR-7D (TV1). " +
                    "Inference chạy trên worker thread; engine được tạo/dùng/đóng trên cùng thread.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        InputImageCard(
            state = state,
            testImages = testImages,
            selectedTestAsset = selectedTestAsset,
            onPickFromLibrary = onPickFromLibrary,
            onTestImageSelected = onTestImageSelected,
        )

        if (state.inputBitmap != null) {
            ComparisonCard(state = state)
        }

        StudioCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Suy thoái", style = MaterialTheme.typography.titleMedium)
                TaskSelector(
                    selected = state.task,
                    onSelected = onTaskSelected,
                    enabled = !state.isRunning,
                )
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Backend", style = MaterialTheme.typography.titleMedium)
                BackendSelector(
                    selected = state.backend,
                    onSelected = onBackendSelected,
                    enabled = !state.isRunning,
                )
                Text(
                    text = "AUTO: thử GPU trước. Nếu GPU gặp lỗi khi khởi tạo hoặc xử lý ảnh, " +
                        "app chuyển sang CPU và báo lý do.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = "Cải thiện chất lượng khôi phục",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "Thu nhỏ ảnh lớn về cạnh dài tối đa " +
                            "${RestorationRunner.OPTIMAL_MAX_WORKING_DIMENSION} px để khớp vùng nhìn của mô hình, " +
                            "khôi phục xong phóng lại đúng kích thước gốc.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = state.improveQualityResize,
                    onCheckedChange = onImproveQualityResizeChanged,
                    enabled = !state.isRunning,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                        checkedTrackColor = MaterialTheme.colorScheme.primary,
                        uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        uncheckedBorderColor = MaterialTheme.colorScheme.outline,
                    ),
                )
            }
            StudioCallout(
                body = "Lưu ý: Tùy chọn này có thể làm giảm độ nét/chất lượng chi tiết gốc của ảnh " +
                    "do bước thu nhỏ rồi phóng to lại (nội suy), nhất là với chữ nhỏ hoặc vùng vốn sắc nét; " +
                    "ảnh ≤ ${RestorationRunner.OPTIMAL_MAX_WORKING_DIMENSION} px giữ nguyên. Mặc định tắt.",
                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                borderColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.35f),
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            StudioPrimaryButton(
                text = if (state.isRunning) "Đang khôi phục…" else "Chạy restore",
                onClick = onRun,
                enabled = !state.isRunning,
                modifier = Modifier.weight(1f),
            )
            if (state.isRunning) {
                StudioOutlinedButton(
                    text = if (state.cancelRequested) "Đang hủy…" else "Hủy",
                    onClick = onCancel,
                    enabled = !state.cancelRequested,
                    modifier = Modifier.height(52.dp),
                )
            }
        }

        StudioOutlinedButton(
            text = "Lưu ảnh vào thư viện",
            onClick = onSave,
            enabled = state.canSave,
            loading = state.isSaving,
            modifier = Modifier.fillMaxWidth(),
        )

        StatusCard(state = state)

        ModelLimitationsCard()
    }
}

@Composable
private fun InputImageCard(
    state: RestorationUiState,
    testImages: List<TestImage>,
    selectedTestAsset: String?,
    onPickFromLibrary: () -> Unit,
    onTestImageSelected: (TestImage) -> Unit,
) {
    StudioCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Ảnh đầu vào", style = MaterialTheme.typography.titleMedium)
            state.inputBitmap?.let { bitmap ->
                StudioPillBadge(
                    text = "${bitmap.width}×${bitmap.height}",
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        StudioOutlinedButton(
            text = "Chọn ảnh từ thư viện",
            onClick = onPickFromLibrary,
            enabled = !state.isRunning,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            text = "Ảnh test đóng gói (chạm để chọn):",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (testImages.isEmpty()) {
            Text(
                text = "Đang tải danh sách ảnh test…",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            TestImageGallery(
                images = testImages,
                selectedAssetPath = selectedTestAsset,
                enabled = !state.isRunning,
                onSelected = onTestImageSelected,
            )
        }
    }
}

@Composable
private fun ComparisonCard(state: RestorationUiState) {
    val before = state.inputBitmap ?: return
    val after = state.outputBitmap
    var showAfterDialog by remember(before) { mutableStateOf<Boolean?>(null) }
    var splitMode by remember(before, after != null) { mutableStateOf(false) }

    showAfterDialog?.let { selected ->
        ImageComparisonDialog(before, after, selected, onDismiss = { showAfterDialog = null })
    }

    StudioCard {
        Text("So sánh trước / sau", style = MaterialTheme.typography.titleMedium)
        if (after != null) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(3.dp),
                ) {
                    CompareModePill(
                        label = "Song song",
                        selected = !splitMode,
                        onClick = { splitMode = false },
                        modifier = Modifier.weight(1f),
                    )
                    CompareModePill(
                        label = "Kéo so sánh",
                        selected = splitMode,
                        onClick = { splitMode = true },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        if (splitMode && after != null) {
            SplitComparisonView(
                before = before,
                after = after,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Kéo thanh trượt ngang để đối chiếu trực tiếp.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { showAfterDialog = true }) {
                    Text("Phóng to")
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PreviewPane(
                    label = "Trước",
                    bitmap = before,
                    onOpen = { showAfterDialog = false },
                    modifier = Modifier.weight(1f),
                )
                PreviewPane(
                    label = "Sau",
                    bitmap = after,
                    onOpen = { showAfterDialog = true },
                    modifier = Modifier.weight(1f),
                )
            }
            Text(
                text = if (after == null) {
                    "Chạm ảnh để phóng to. Chạy restore để xem ảnh sau."
                } else {
                    "Chạm một ảnh để phóng to và so sánh cùng vị trí."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun CompareModePill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bg by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
        animationSpec = tween(150),
        label = "compareModeBg",
    )
    val fg by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = tween(150),
        label = "compareModeFg",
    )
    Surface(
        onClick = onClick,
        color = bg,
        shape = RoundedCornerShape(8.dp),
        modifier = modifier,
    ) {
        Text(
            text = label,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 7.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = fg,
            textAlign = TextAlign.Center,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun SplitComparisonView(
    before: Bitmap,
    after: Bitmap,
    modifier: Modifier = Modifier,
) {
    var fraction by remember(before, after) { mutableFloatStateOf(0.5f) }
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    val beforeImage = remember(before) { before.asImageBitmap() }
    val afterImage = remember(after) { after.asImageBitmap() }
    val ratio = (before.width.toFloat() / before.height.coerceAtLeast(1)).coerceIn(0.75f, 1.85f)

    Box(
        modifier = modifier
            .aspectRatio(ratio)
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
            .onSizeChanged { boxSize = it }
            .pointerInput(Unit) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    if (boxSize.width > 0) {
                        fraction = (change.position.x / boxSize.width.toFloat()).coerceIn(0.03f, 0.97f)
                    }
                }
            },
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val scale = minOf(w / before.width.toFloat(), h / before.height.toFloat())
            val dstW = (before.width * scale).roundToInt()
            val dstH = (before.height * scale).roundToInt()
            val dstX = ((w - dstW) / 2f).roundToInt()
            val dstY = ((h - dstH) / 2f).roundToInt()

            // Ảnh Sau làm nền toàn bộ khung
            drawImage(
                image = afterImage,
                srcOffset = IntOffset.Zero,
                srcSize = IntSize(after.width, after.height),
                dstOffset = IntOffset(dstX, dstY),
                dstSize = IntSize(dstW, dstH),
            )

            // Ảnh Trước cắt theo vị trí thanh trượt
            val splitX = (w * fraction).coerceIn(0f, w)
            val visibleRight = splitX.coerceIn(dstX.toFloat(), (dstX + dstW).toFloat())
            val visibleW = (visibleRight - dstX).roundToInt()
            if (visibleW > 0 && dstW > 0) {
                val srcW = (before.width * (visibleW.toFloat() / dstW.toFloat()))
                    .roundToInt()
                    .coerceIn(1, before.width)
                drawImage(
                    image = beforeImage,
                    srcOffset = IntOffset.Zero,
                    srcSize = IntSize(srcW, before.height),
                    dstOffset = IntOffset(dstX, dstY),
                    dstSize = IntSize(visibleW, dstH),
                )
            }
        }

        // Đường chia dọc + nút kéo
        if (boxSize.width > 0) {
            val dividerX = (boxSize.width * fraction).roundToInt()
            Box(
                modifier = Modifier
                    .offset { IntOffset(dividerX - 1.dp.roundToPx(), 0) }
                    .width(2.dp)
                    .fillMaxHeight()
                    .background(Color.White.copy(alpha = 0.92f)),
            )
            Surface(
                color = MaterialTheme.colorScheme.primary,
                shape = CircleShape,
                border = BorderStroke(2.dp, Color.White),
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .offset { IntOffset(dividerX - 16.dp.roundToPx(), 0) }
                    .size(32.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = "↔",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                }
            }
        }

        Surface(
            color = Color(0xB3070B12),
            shape = RoundedCornerShape(6.dp),
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(8.dp),
        ) {
            Text(
                text = "Trước",
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                style = MaterialTheme.typography.labelSmall,
                color = Color(0xFFF1F5F9),
            )
        }
        Surface(
            color = Color(0xCC0D9488),
            shape = RoundedCornerShape(6.dp),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(8.dp),
        ) {
            Text(
                text = "Sau",
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
            )
        }
    }
}

@Composable
private fun PreviewPane(
    label: String,
    bitmap: Bitmap?,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(164.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f), RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = "Ảnh $label",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(onClickLabel = "Phóng to", onClick = onOpen),
                )
            } else {
                Text(
                    text = "Chưa có",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun StatusCard(state: RestorationUiState) {
    val colorScheme = MaterialTheme.colorScheme
    val (statusLabel, badgeBg, badgeFg) = when {
        state.isRunning && state.cancelRequested ->
            Triple("Đang hủy", colorScheme.tertiaryContainer, colorScheme.onTertiaryContainer)
        state.isRunning ->
            Triple("Đang xử lý", colorScheme.primaryContainer, colorScheme.onPrimaryContainer)
        state.outputBitmap != null ->
            Triple("Hoàn tất", colorScheme.primaryContainer, colorScheme.onPrimaryContainer)
        state.errorMessage != null ->
            Triple("Có lỗi", colorScheme.errorContainer, colorScheme.onErrorContainer)
        else ->
            Triple("Sẵn sàng", colorScheme.surfaceContainerHigh, colorScheme.onSurfaceVariant)
    }

    StudioCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Trạng thái", style = MaterialTheme.typography.titleMedium)
            StudioPillBadge(
                text = statusLabel,
                containerColor = badgeBg,
                contentColor = badgeFg,
            )
        }

        if (state.isRunning) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(50)),
                color = colorScheme.primary,
                trackColor = colorScheme.surfaceContainerHighest,
            )
        }

        state.errorMessage?.let { message ->
            StudioCallout(
                title = "Lỗi",
                body = message,
                containerColor = colorScheme.errorContainer,
                contentColor = colorScheme.onErrorContainer,
            )
        }

        state.infoMessage?.let { message ->
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = colorScheme.onSurfaceVariant,
            )
        }

        val input = state.inputBitmap
        if (input != null) {
            HorizontalDivider(color = colorScheme.outlineVariant.copy(alpha = 0.6f))
            InfoRow(
                label = "Kích thước ảnh",
                value = state.sizeSummary ?: "${input.width}×${input.height} → —",
            )
            state.workingSizeLabel?.let { workSize ->
                InfoRow(
                    label = "Xử lý trung gian",
                    value = "$workSize → phóng về gốc",
                )
            }
        }

        if (state.elapsedMs != null || state.actualBackend != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StudioMetricTile(
                    label = "Thời gian chạy",
                    value = state.elapsedMs?.let { "$it ms" } ?: "—",
                    modifier = Modifier.weight(1f),
                )
                StudioMetricTile(
                    label = "Backend thực tế",
                    value = state.actualBackend?.displayName() ?: "—",
                    modifier = Modifier.weight(1f),
                )
            }
            state.partitionSummary?.let { summary ->
                StudioCallout(
                    body = "Phân vùng GPU/CPU: $summary",
                    containerColor = colorScheme.secondaryContainer,
                    contentColor = colorScheme.onSecondaryContainer,
                    borderColor = colorScheme.secondary.copy(alpha = 0.2f),
                )
            }
            state.fallbackReason?.let { reason ->
                val text = when {
                    "Batch size mismatch" in reason ->
                        "GPU không tương thích với model trên thiết bị này. Ảnh đã được khôi phục bằng CPU."
                    "Non-finite model output" in reason ->
                        "GPU trả kết quả không hợp lệ. Ảnh đã được khôi phục bằng CPU."
                    else -> "App đã chuyển sang CPU vì GPU gặp lỗi: ${reason.lineSequence().first()}"
                }
                StudioCallout(
                    body = text,
                    containerColor = colorScheme.tertiaryContainer,
                    contentColor = colorScheme.onTertiaryContainer,
                    borderColor = colorScheme.tertiary.copy(alpha = 0.3f),
                )
            }
        }
    }
}

@Composable
private fun ModelLimitationsCard() {
    val colorScheme = MaterialTheme.colorScheme
    StudioCard(
        containerColor = colorScheme.secondaryContainer.copy(alpha = 0.72f),
        borderColor = colorScheme.secondary.copy(alpha = 0.22f),
    ) {
        Text(
            text = "Lưu ý về giới hạn của mô hình (InstructIR-7D)",
            style = MaterialTheme.typography.titleMedium,
            color = colorScheme.onSecondaryContainer,
        )
        val notes = listOf(
            "Lệch loại suy thoái (domain gap): " to
                "Mô hình dùng trọng số pretrained gốc (không fine-tune), hiệu quả nhất với 5 suy thoái đúng tập huấn luyện (nhiễu hạt, vệt mưa mảnh, sương mù, mờ chuyển động, thiếu sáng). Các suy thoái khác như giọt nước đọng trên kính, chói/phản chiếu hoặc mờ lệch nét nặng sẽ khó xóa hết.",
            "Độ phân giải ảnh & cửa sổ 256×256: " to
                "Mô hình luôn chia từng ô 256×256 để giữ đúng kích thước gốc khi ghép. Trên ảnh chụp camera rất lớn (2000–4000 px), mỗi ô chỉ thấy vùng rất nhỏ và vệt suy thoái lớn hơn nhiều so với tập ảnh chuẩn (~480–1280 px), nên hiệu quả giảm và chạy lâu hơn.",
            "Suy thoái hỗn hợp / chọn lệch tác vụ: " to
                "Mỗi lượt chỉ áp dụng một embedding tác vụ cố định; ảnh bị nhiều suy thoái cùng lúc hoặc chọn sai tác vụ có thể ít cải thiện hoặc làm mịn nhẹ chi tiết.",
            "Giữ nguyên nội dung gốc: " to
                "InstructIR-7D không phải mô hình sinh ảnh nên không tự vẽ lại chi tiết đã mất hoàn toàn do nén nặng hoặc tối/cháy sáng tuyệt đối.",
        )
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            notes.forEach { (lead, body) ->
                Text(
                    text = buildAnnotatedString {
                        append("• ")
                        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(lead) }
                        append(body)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = colorScheme.onSecondaryContainer,
                )
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontFeatureSettings = "tnum",
            ),
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}
