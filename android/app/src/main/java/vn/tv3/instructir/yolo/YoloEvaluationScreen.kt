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
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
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
import java.util.Locale
import kotlinx.coroutines.launch
import vn.tv1.restoration.RestorationEngine
import vn.tv3.instructir.restoration.ImageLoading
import vn.tv3.instructir.restoration.TestImage
import vn.tv3.instructir.restoration.TestImageGallery
import vn.tv3.instructir.restoration.TestImageRepository
import vn.tv3.instructir.ui.components.BackendSelector
import vn.tv3.instructir.ui.components.TaskSelector
import vn.tv3.instructir.yolo.contract.MapMetrics
import vn.tv3.instructir.yolo.contract.MapResult

/**
 * Entry point tab YOLO Evaluation: tích hợp trực tiếp `:yolo-engine` (TV2) và `:restoration-engine` (TV1).
 */
@Composable
fun YoloEvaluationRoute(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val factory = remember(context) { YoloEvaluationViewModel.factory(context) }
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
        onRestoreTaskSelected = viewModel::selectRestoreTask,
        onEvalBackendSelected = viewModel::selectEvalBackend,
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
        onRestoreBeforeToAfter = viewModel::restoreBeforeToAfter,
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
    onRestoreTaskSelected: (RestorationEngine.Task) -> Unit,
    onEvalBackendSelected: (RestorationEngine.Backend) -> Unit,
    onPickFromLibrary: () -> Unit,
    onTestImageSelected: (TestImage) -> Unit,
    onRestoreBeforeToAfter: () -> Unit,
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
            EngineBadge(isMock = state.isMock)
        }
        Text(
            text = if (state.isMock) {
                "Đánh giá Detection hoặc Segmentation độc lập trên ảnh trước/sau khôi phục (MOCK)."
            } else {
                "Chạy YOLOv8n (Detection) và YOLOv8n-seg (Segmentation) độc lập trên LiteRT CPU " +
                    "cùng bộ tính COCO Box mAP & Mask mAP thực tế của TV2."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        EngineInfoCard(isMock = state.isMock)

        ModeCard(state = state, onModeSelected = onModeSelected)

        ImageAndOverlayCard(
            state = state,
            testImages = testImages,
            selectedTestAsset = selectedTestAsset,
            onSlotSelected = onSlotSelected,
            onRestoreTaskSelected = onRestoreTaskSelected,
            onPickFromLibrary = onPickFromLibrary,
            onTestImageSelected = onTestImageSelected,
            onRestoreBeforeToAfter = onRestoreBeforeToAfter,
            onRun = onRun,
            onCancel = onCancel,
        )

        StatusCard(state = state)

        EvaluationCard(
            state = state,
            onEvalBackendSelected = onEvalBackendSelected,
            onRunEvaluation = onRunEvaluation,
            onCancel = onCancel,
        )
    }
}

@Composable
private fun EngineBadge(isMock: Boolean) {
    Surface(
        color = if (isMock) {
            MaterialTheme.colorScheme.tertiaryContainer
        } else {
            MaterialTheme.colorScheme.primaryContainer
        },
        shape = RoundedCornerShape(50),
    ) {
        Text(
            text = if (isMock) "MOCK" else "YOLOv8n · LiteRT",
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = if (isMock) {
                MaterialTheme.colorScheme.onTertiaryContainer
            } else {
                MaterialTheme.colorScheme.onPrimaryContainer
            },
        )
    }
}

@Composable
private fun EngineInfoCard(isMock: Boolean) {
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
                text = if (isMock) "MOCK · MockYoloEngine" else "TV2 · :yolo-engine (YOLOv8n & YOLOv8n-seg FP32)",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Text(
                text = if (isMock) {
                    "Box/mask giả tất định theo kích thước ảnh. Bảng mAP để trống, không điền số giả."
                } else {
                    "80 lớp COCO · input 640×640 · conf=0.25 · iou=0.45 · LiteRT 1.4.2 CPU. " +
                        "Box mAP và Mask mAP tính độc lập theo chuẩn COCO 101-điểm."
                },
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
                        enabled = !state.isBusy,
                    )
                }
            }
            Text(
                text = if (state.isMock) {
                    "Đang chọn: ${state.mode.displayName} (MOCK)"
                } else {
                    "Đang chọn: ${state.mode.displayName}"
                },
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
    onRestoreTaskSelected: (RestorationEngine.Task) -> Unit,
    onPickFromLibrary: () -> Unit,
    onTestImageSelected: (TestImage) -> Unit,
    onRestoreBeforeToAfter: () -> Unit,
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
                text = "Chọn Ảnh trước (có thể bấm Khôi phục để tạo Ảnh sau ngay bằng InstructIR) hoặc chọn thủ công cả hai ảnh.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ImageSlot.entries.forEach { slot ->
                    FilterChip(
                        selected = state.slot == slot,
                        onClick = { onSlotSelected(slot) },
                        label = { Text(slot.displayName) },
                        enabled = !state.isBusy,
                    )
                }
            }
            OutlinedButton(
                onClick = onPickFromLibrary,
                enabled = !state.isBusy,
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
                    enabled = !state.isBusy,
                    onSelected = onTestImageSelected,
                )
            }

            if (state.beforeBitmap != null) {
                Text(
                    text = "Khôi phục nhanh Ảnh trước → Ảnh sau (chọn tác vụ InstructIR):",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TaskSelector(
                    selected = state.restoreTask,
                    onSelected = onRestoreTaskSelected,
                    enabled = !state.isBusy,
                )
                FilledTonalButton(
                    onClick = onRestoreBeforeToAfter,
                    enabled = state.canRestoreBeforeToAfter,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        if (state.isRestoringPair) {
                            "Đang khôi phục Ảnh trước…"
                        } else {
                            "Khôi phục Ảnh trước → Ảnh sau"
                        },
                    )
                }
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
                    isMock = state.isMock,
                    modifier = Modifier.weight(1f),
                )
                OverlayPreviewPane(
                    label = "Sau",
                    bitmap = state.afterBitmap,
                    detections = state.afterDetections,
                    segmentations = state.afterSegmentations,
                    isMock = state.isMock,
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
                if (state.isRunning || state.isRestoringPair) {
                    OutlinedButton(
                        onClick = onCancel,
                        enabled = !state.cancelRequested,
                    ) {
                        Text(if (state.cancelRequested) "Đang hủy…" else "Hủy")
                    }
                }
            }
            if (!state.canAnalyze && !state.isBusy) {
                Text(
                    text = "Cần đủ Ảnh trước và Ảnh sau để chạy ${state.mode.displayName}.",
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
                if (state.isBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                    )
                }
                Text(
                    text = when {
                        state.isBusy && state.cancelRequested -> "Đang hủy tác vụ…"
                        state.isRestoringPair -> "Đang chạy RestorationEngine tạo Ảnh sau…"
                        state.isEvaluating -> "Đang chạy đánh giá mAP trên tập COCO…"
                        state.isRunning -> if (state.isMock) {
                            "Đang chạy MOCK trên worker thread…"
                        } else {
                            "Đang chạy ${state.mode.displayName} (YOLOv8n) trên worker thread…"
                        }
                        state.hasAnalysis -> if (state.isMock) "Đã có overlay MOCK" else "Đã có kết quả overlay"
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
    onEvalBackendSelected: (RestorationEngine.Backend) -> Unit,
    onRunEvaluation: () -> Unit,
    onCancel: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Đánh giá tập dữ liệu (mAP)", style = MaterialTheme.typography.titleMedium)
            Text(
                text = "Chạy RestorationEngine thật trên 15 ảnh COCO val2017 (5 suy thoái × 3 ảnh, ground truth thật), " +
                    "rồi tính tách biệt Box mAP và Mask mAP trước/sau khôi phục.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Text(
                text = "Backend Restoration cho đánh giá:",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            BackendSelector(
                selected = state.evalBackend,
                onSelected = onEvalBackendSelected,
                enabled = !state.isBusy,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = onRunEvaluation,
                    enabled = !state.isBusy,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        if (state.isEvaluating) {
                            "Đang đánh giá mAP…"
                        } else {
                            "Chạy đánh giá (15 mẫu · 5 suy thoái)"
                        },
                    )
                }
                if (state.isEvaluating) {
                    OutlinedButton(
                        onClick = onCancel,
                        enabled = !state.cancelRequested,
                    ) {
                        Text(if (state.cancelRequested) "Đang hủy…" else "Hủy")
                    }
                }
            }

            state.evaluationProgress?.let { progress ->
                val frac = if (progress.total > 0) {
                    progress.completed.toFloat() / progress.total.toFloat()
                } else {
                    0f
                }
                LinearProgressIndicator(
                    progress = { frac.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            state.evaluationMessage?.let { message ->
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            val outcome = state.evaluationOutcome
            HorizontalDivider()
            MapTable(
                title = "Box mAP (Detection)",
                result = outcome?.boxMap,
            )
            HorizontalDivider()
            MapTable(
                title = "Mask mAP (Segmentation)",
                result = outcome?.maskMap,
            )

            Text(
                text = if (outcome != null) {
                    "Số mẫu: ${outcome.sampleCount} mẫu · Số lớp GT: ${outcome.boxMap.perClass.size}"
                } else {
                    "Số mẫu: — chưa chạy"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun MapTable(
    title: String,
    result: MapResult?,
) {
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
            MapCell("Nhóm", weight = 1.2f, header = true)
            MapCell("Trước (.5 / .5:.95)", weight = 1.4f, header = true)
            MapCell("Sau (.5 / .5:.95)", weight = 1.4f, header = true)
        }
        if (result == null) {
            Row(modifier = Modifier.fillMaxWidth()) {
                MapCell("Tổng hợp", weight = 1.2f)
                MapCell("— chưa chạy", weight = 1.4f)
                MapCell("— chưa chạy", weight = 1.4f)
            }
        } else {
            result.perDegradation.forEach { deg ->
                Row(modifier = Modifier.fillMaxWidth()) {
                    MapCell("${deg.degradation} (${deg.sampleCount})", weight = 1.2f)
                    MapCell(formatPair(deg.before), weight = 1.4f)
                    MapCell(formatPair(deg.after), weight = 1.4f)
                }
            }
            HorizontalDivider()
            Row(modifier = Modifier.fillMaxWidth()) {
                MapCell("Tổng hợp", weight = 1.2f, header = true)
                MapCell(formatPair(result.before), weight = 1.4f, header = true)
                MapCell(formatPair(result.after), weight = 1.4f, header = true)
            }
        }
    }
}

private fun formatPair(m: MapMetrics): String =
    String.format(Locale.US, "%.3f / %.3f", m.map50, m.map50_95)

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
        fontWeight = if (header) FontWeight.SemiBold else FontWeight.Normal,
        color = if (header) {
            MaterialTheme.colorScheme.onSurface
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
    )
}
