package vn.tv3.instructir.restoration

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import vn.tv1.restoration.RestorationEngine
import vn.tv3.instructir.ui.components.BackendSelector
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
            .padding(horizontal = 20.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            text = "Restoration",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = "Khôi phục ảnh suy thoái bằng engine InstructIR-7D (TV1). " +
                "Inference chạy trên worker thread; engine được tạo/dùng/đóng trên cùng thread.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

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

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Suy thoái", style = MaterialTheme.typography.titleMedium)
                TaskSelector(
                    selected = state.task,
                    onSelected = onTaskSelected,
                    enabled = !state.isRunning,
                )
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
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Button(
                onClick = onRun,
                enabled = !state.isRunning,
                modifier = Modifier.weight(1f),
            ) {
                Text("Chạy restore")
            }
            if (state.isRunning) {
                OutlinedButton(
                    onClick = onCancel,
                    enabled = !state.cancelRequested,
                ) {
                    Text(if (state.cancelRequested) "Đang hủy…" else "Hủy")
                }
            }
        }

        OutlinedButton(
            onClick = onSave,
            enabled = state.canSave,
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (state.isSaving) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
            } else {
                Text("Lưu ảnh vào thư viện")
            }
        }

        StatusCard(state = state)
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
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Ảnh đầu vào", style = MaterialTheme.typography.titleMedium)
            OutlinedButton(
                onClick = onPickFromLibrary,
                enabled = !state.isRunning,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Chọn ảnh từ thư viện")
            }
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
            state.inputBitmap?.let { bitmap ->
                Text(
                    text = "Ảnh vào: ${bitmap.width}×${bitmap.height}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
    }
}

@Composable
private fun ComparisonCard(state: RestorationUiState) {
    val before = state.inputBitmap ?: return
    val after = state.outputBitmap
    var showAfter by remember(before) { mutableStateOf<Boolean?>(null) }
    showAfter?.let { selected ->
        ImageComparisonDialog(before, after, selected, onDismiss = { showAfter = null })
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("So sánh trước / sau", style = MaterialTheme.typography.titleMedium)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PreviewPane(
                    label = "Trước",
                    bitmap = before,
                    onOpen = { showAfter = false },
                    modifier = Modifier.weight(1f),
                )
                PreviewPane(
                    label = "Sau",
                    bitmap = after,
                    onOpen = { showAfter = true },
                    modifier = Modifier.weight(1f),
                )
            }
            Text(
                text = if (after == null) "Chạm ảnh để phóng to. Chạy restore để xem ảnh sau."
                    else "Chạm một ảnh để phóng to và so sánh cùng vị trí.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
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
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(150.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = "Ảnh $label",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().clickable(onClickLabel = "Phóng to", onClick = onOpen),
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
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Trạng thái", style = MaterialTheme.typography.titleMedium)

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (state.isRunning) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                    )
                }
                Text(
                    text = when {
                        state.isRunning && state.cancelRequested -> "Đang hủy tác vụ…"
                        state.isRunning -> "Đang chạy trên worker thread…"
                        state.outputBitmap != null -> "Hoàn tất"
                        state.errorMessage != null -> "Có lỗi"
                        else -> "Sẵn sàng"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
            }

            state.errorMessage?.let { message ->
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "Lỗi: $message",
                        modifier = Modifier.padding(12.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }

            state.infoMessage?.let { message ->
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            val input = state.inputBitmap
            if (input != null) {
                HorizontalDivider()
                InfoRow(
                    label = "Kích thước ảnh",
                    value = state.sizeSummary ?: "${input.width}×${input.height} → —",
                )
            }

            if (state.elapsedMs != null || state.actualBackend != null) {
                HorizontalDivider()
                InfoRow(
                    label = "Thời gian (quanh restore)",
                    value = state.elapsedMs?.let { "$it ms" } ?: "—",
                )
                InfoRow(
                    label = "Backend thực tế",
                    value = state.actualBackend?.displayName() ?: "—",
                )
                state.partitionSummary?.let { summary ->
                    Text(
                        text = "Phân vùng GPU/CPU: $summary",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                state.fallbackReason?.let { reason ->
                    Text(
                        text = when {
                            "Batch size mismatch" in reason ->
                                "GPU không tương thích với model trên thiết bị này. Ảnh đã được khôi phục bằng CPU."
                            "Non-finite model output" in reason ->
                                "GPU trả kết quả không hợp lệ. Ảnh đã được khôi phục bằng CPU."
                            else -> "App đã chuyển sang CPU vì GPU gặp lỗi: ${reason.lineSequence().first()}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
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
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
        )
    }
}
