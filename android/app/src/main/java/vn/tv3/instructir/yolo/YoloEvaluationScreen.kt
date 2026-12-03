package vn.tv3.instructir.yolo

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import vn.tv3.instructir.restoration.ImageLoading
import vn.tv3.instructir.restoration.TestImage
import vn.tv3.instructir.restoration.TestImageGallery
import vn.tv3.instructir.restoration.TestImageRepository

/**
 * Entry point tab YOLO Evaluation: tạo ViewModel, nạp gallery ảnh test đóng gói, nối
 * Photo Picker (không cần runtime permission) cho ô ảnh trước/sau đang chọn.
 *
 * Chọn ảnh chạy trên IO; detect/segment chạy trong [YoloRunner] trên worker
 * `Dispatchers.Default`. A6 dùng [MockYoloEngine] — UI gắn nhãn MOCK, mAP để trống.
 */
@Composable
fun YoloEvaluationRoute(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val factory = remember { YoloEvaluationViewModel.factory() }
    val viewModel: YoloEvaluationViewModel = viewModel(factory = factory)
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    val testImages by produceState(initialValue = emptyList<TestImage>(), context) {
        value = TestImageRepository.list(context)
    }
    var selectedBeforeAsset by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedAfterAsset by rememberSaveable { mutableStateOf<String?>(null) }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            val slot = viewModel.uiState.value.slot
            scope.launch {
                ImageLoading.decode(context, uri).fold(
                    onSuccess = { bitmap ->
                        viewModel.onImageSelected(slot, bitmap)
                        when (slot) {
                            ImageSlot.BEFORE -> selectedBeforeAsset = null
                            ImageSlot.AFTER -> selectedAfterAsset = null
                        }
                    },
                    onFailure = { error ->
                        viewModel.onImageLoadFailed(
                            "Không đọc được ảnh đã chọn: " +
                                (error.message ?: error::class.java.simpleName),
                        )
                    },
                )
            }
        }
    }

    YoloEvaluationScreen(
        state = state,
        testImages = testImages,
        selectedTestAsset = when (state.slot) {
            ImageSlot.BEFORE -> selectedBeforeAsset
            ImageSlot.AFTER -> selectedAfterAsset
        },
        onModeSelected = viewModel::selectMode,
        onSlotSelected = viewModel::selectSlot,
        onPickFromLibrary = {
            photoPicker.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
            )
        },
        onTestImageSelected = { image ->
            val slot = viewModel.uiState.value.slot
            scope.launch {
                val bitmap = TestImageRepository.load(context, image)
                if (bitmap != null) {
                    viewModel.onImageSelected(slot, bitmap)
                    when (slot) {
                        ImageSlot.BEFORE -> selectedBeforeAsset = image.assetPath
                        ImageSlot.AFTER -> selectedAfterAsset = image.assetPath
                    }
                } else {
                    viewModel.onImageLoadFailed("Không đọc được ảnh test ${image.fileName}.")
                }
            }
        },
        onRun = viewModel::runAnalysis,
        onCancel = viewModel::cancel,
        onRunEvaluation = viewModel::runEvaluation,
        modifier = modifier,
    )
}

@Composable
fun YoloEvaluationScreen(
    state: YoloEvaluationUiState,
    testImages: List<TestImage>,
    selectedTestAsset: String?,
    onModeSelected: (YoloMode) -> Unit,
    onSlotSelected: (ImageSlot) -> Unit,
    onPickFromLibrary: () -> Unit,
    onTestImageSelected: (TestImage) -> Unit,
    onRun: () -> Unit,
    onCancel: () -> Unit,
    onRunEvaluation: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "YOLO Evaluation",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.SemiBold,
            )
            MockBadge()
        }
        Text(
            text = "Đánh giá Detection hoặc Segmentation độc lập trên ảnh trước/sau khôi phục. " +
                "Engine YOLO thật do TV2 bàn giao; A6 dùng mock để hoàn thiện UI.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        MockInfoCard()

        ModeCard(state = state, onModeSelected = onModeSelected)

        ImageAndOverlayCard(
            state = state,
            testImages = testImages,
            selectedTestAsset = selectedTestAsset,
            onSlotSelected = onSlotSelected,
            onPickFromLibrary = onPickFromLibrary,
            onTestImageSelected = onTestImageSelected,
            onRun = onRun,
            onCancel = onCancel,
        )

        StatusCard(state = state)

        EvaluationCard(state = state, onRunEvaluation = onRunEvaluation)
    }
}

@Composable
private fun MockBadge() {
    Surface(
        color = MaterialTheme.colorScheme.tertiaryContainer,
        shape = RoundedCornerShape(50),
    ) {
        Text(
            text = "MOCK",
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onTertiaryContainer,
        )
    }
}

@Composable
private fun MockInfoCard() {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
        ),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "MOCK · MockYoloEngine",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Text(
                text = "Box/mask giả tất định theo kích thước ảnh (cùng ảnh → cùng kết quả). " +
                    "Chưa có engine YOLO thật; bảng mAP để trống, không điền số giả.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}

@Composable
private fun ModeCard(
    state: YoloEvaluationUiState,
    onModeSelected: (YoloMode) -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Chế độ đánh giá", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                YoloMode.entries.forEach { mode ->
                    FilterChip(
                        selected = state.mode == mode,
                        onClick = { onModeSelected(mode) },
                        label = { Text(mode.displayName) },
                        enabled = !state.isRunning,
                    )
                }
            }
            Text(
                text = "Đang chọn: ${state.mode.displayName} (MOCK)",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

@Composable
private fun ImageAndOverlayCard(
    state: YoloEvaluationUiState,
    testImages: List<TestImage>,
    selectedTestAsset: String?,
    onSlotSelected: (ImageSlot) -> Unit,
    onPickFromLibrary: () -> Unit,
    onTestImageSelected: (TestImage) -> Unit,
    onRun: () -> Unit,
    onCancel: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Ảnh trước / sau và overlay", style = MaterialTheme.typography.titleMedium)
            Text(
                text = "Chọn ô nhận ảnh, sau đó chọn từ thư viện hoặc ảnh test đóng gói.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ImageSlot.entries.forEach { slot ->
                    FilterChip(
                        selected = state.slot == slot,
                        onClick = { onSlotSelected(slot) },
                        label = { Text(slot.displayName) },
                        enabled = !state.isRunning,
                    )
                }
            }
            OutlinedButton(
                onClick = onPickFromLibrary,
                enabled = !state.isRunning,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Chọn ảnh từ thư viện")
            }
            Text(
                text = "Ảnh test đóng gói (chạm để chọn cho ô đang chọn):",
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

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OverlayPreviewPane(
                    label = "Trước",
                    bitmap = state.beforeBitmap,
                    detections = state.beforeDetections,
                    segmentations = state.beforeSegmentations,
                    modifier = Modifier.weight(1f),
                )
                OverlayPreviewPane(
                    label = "Sau",
                    bitmap = state.afterBitmap,
                    detections = state.afterDetections,
                    segmentations = state.afterSegmentations,
                    modifier = Modifier.weight(1f),
                )
            }

            state.beforeOverlaySummary?.let { summary ->
                Text(
                    text = "Trước: $summary",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            state.afterOverlaySummary?.let { summary ->
                Text(
                    text = "Sau: $summary",
                    style = MaterialTheme.typography.bodySmall,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Button(
                    onClick = onRun,
                    enabled = state.canAnalyze,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(state.runButtonLabel)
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
            if (!state.canAnalyze && !state.isRunning) {
                Text(
                    text = "Cần chọn đủ ảnh trước và ảnh sau để chạy overlay (MOCK).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun StatusCard(state: YoloEvaluationUiState) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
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
                        state.isRunning -> "Đang chạy MOCK trên worker thread…"
                        state.hasAnalysis -> "Đã có overlay MOCK"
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
        }
    }
}

@Composable
private fun EvaluationCard(
    state: YoloEvaluationUiState,
    onRunEvaluation: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Đánh giá tập dữ liệu (mAP)", style = MaterialTheme.typography.titleMedium)
            Text(
                text = "A6 mới dựng giao diện. Chưa có engine YOLO thật + dataset từ TV2 nên " +
                    "chưa thể chạy đánh giá; bảng mAP để trống, không điền số giả.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(
                onClick = onRunEvaluation,
                enabled = !state.isRunning,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Chạy đánh giá")
            }
            state.evaluationMessage?.let { message ->
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            HorizontalDivider()
            MapTable(title = "Box mAP (Detection) — chờ engine thật")
            HorizontalDivider()
            MapTable(title = "Mask mAP (Segmentation) — chờ engine thật")
            Text(
                text = "Số mẫu: — chờ engine thật",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun MapTable(title: String) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Row(modifier = Modifier.fillMaxWidth()) {
            MapCell("", weight = 0.9f, header = true)
            MapCell("mAP@0.5", weight = 1.2f, header = true)
            MapCell("mAP@0.5:0.95", weight = 1.4f, header = true)
        }
        MapRow(label = "Trước")
        MapRow(label = "Sau")
    }
}

@Composable
private fun MapRow(label: String) {
    Row(modifier = Modifier.fillMaxWidth()) {
        MapCell(label, weight = 0.9f)
        MapCell("— chờ engine thật", weight = 1.2f)
        MapCell("— chờ engine thật", weight = 1.4f)
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.MapCell(
    text: String,
    weight: Float,
    header: Boolean = false,
) {
    Text(
        text = text,
        modifier = Modifier.weight(weight),
        style = MaterialTheme.typography.bodySmall,
        fontWeight = if (header) FontWeight.Medium else FontWeight.Normal,
        color = if (header) {
            MaterialTheme.colorScheme.onSurfaceVariant
        } else {
            MaterialTheme.colorScheme.onSurface
        },
    )
}
