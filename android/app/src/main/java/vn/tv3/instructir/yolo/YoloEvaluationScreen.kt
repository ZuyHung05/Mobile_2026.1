package vn.tv3.instructir.yolo

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import java.util.Locale
import kotlinx.coroutines.launch
import vn.tv1.restoration.RestorationEngine
import vn.tv3.instructir.restoration.ImageLoading
import vn.tv3.instructir.restoration.SampleImageList
import vn.tv3.instructir.restoration.TestImage
import vn.tv3.instructir.restoration.TestImageRepository
import vn.tv3.instructir.restoration.rememberTestImages
import vn.tv3.instructir.ui.components.AppExpandableSection
import vn.tv3.instructir.ui.components.AppProgressBar
import vn.tv3.instructir.ui.components.AppSegmentedControl
import vn.tv3.instructir.ui.components.AppSurfaceCard
import vn.tv3.instructir.ui.components.AppTopBar
import vn.tv3.instructir.ui.components.BackendSelector
import vn.tv3.instructir.ui.components.ErrorState
import vn.tv3.instructir.ui.components.MetricCard
import vn.tv3.instructir.ui.components.ModelBadge
import vn.tv3.instructir.ui.components.PrimaryActionButton
import vn.tv3.instructir.ui.components.RestorationToolSelector
import vn.tv3.instructir.ui.components.SecondaryActionButton
import vn.tv3.instructir.ui.components.StudioIcons
import vn.tv3.instructir.ui.theme.AppShapes
import vn.tv3.instructir.ui.theme.AppSpacing
import vn.tv3.instructir.ui.theme.AppTheme
import vn.tv3.instructir.yolo.contract.MapMetrics
import vn.tv3.instructir.yolo.contract.MapResult

private enum class YoloTab(val label: String) {
    COMPARE("So sánh ảnh"),
    DATASET_MAP("Đánh giá mAP"),
}

private data class DetectedObjectRow(
    val classId: Int,
    val label: String,
    val confidence: Float,
)

/**
 * Entry point for the YOLO Evaluation tab integrating `:yolo-engine` and `:restoration-engine`.
 */
@Composable
fun YoloEvaluationRoute(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val factory = remember(context) { YoloEvaluationViewModel.factory(context) }
    val viewModel: YoloEvaluationViewModel = viewModel(factory = factory)
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    val testImages = rememberTestImages()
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
                        viewModel.onImageLoadFailed(ImageLoading.userMessage(error))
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
                    viewModel.onImageSelected(slot, bitmap, image.suggestedTask)
                    when (slot) {
                        ImageSlot.BEFORE -> selectedBeforeAsset = image.assetPath
                        ImageSlot.AFTER -> selectedAfterAsset = image.assetPath
                    }
                } else {
                    viewModel.onImageLoadFailed("Không đọc được ảnh mẫu ${image.fileName}.")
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
    val colors = AppTheme.colors
    var activeTab by rememberSaveable { mutableStateOf(YoloTab.COMPARE) }
    var dialogInitialAfter by remember { mutableStateOf<Boolean?>(null) }

    dialogInitialAfter?.let { initiallyAfter ->
        YoloOverlayDialog(
            beforeBitmap = state.beforeBitmap,
            afterBitmap = state.afterBitmap,
            beforeDetections = state.beforeDetections,
            afterDetections = state.afterDetections,
            beforeSegmentations = state.beforeSegmentations,
            afterSegmentations = state.afterSegmentations,
            initiallyAfter = initiallyAfter,
            isMock = state.isMock,
            onDismiss = { dialogInitialAfter = null },
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = AppSpacing.screenHorizontal)
            .padding(top = AppSpacing.md, bottom = AppSpacing.xl),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.lg),
    ) {
        AppTopBar(
            title = "YOLO",
            badgeText = if (state.isMock) "MOCK" else "YOLOv8n · LiteRT",
            badgeContainerColor = if (state.isMock) colors.warningContainer else colors.primarySubtle,
            badgeContentColor = if (state.isMock) colors.onWarningContainer else colors.primary,
            subtitle = if (state.isMock) {
                "Nhận diện & phân vùng đối tượng (MOCK)"
            } else {
                "Nhận diện đối tượng & đánh giá COCO mAP"
            },
        )

        AppSegmentedControl(
            items = YoloTab.entries,
            selected = activeTab,
            label = { it.label },
            onSelected = { activeTab = it },
        )

        when (activeTab) {
            YoloTab.COMPARE -> CompareTabContent(
                state = state,
                testImages = testImages,
                selectedTestAsset = selectedTestAsset,
                onModeSelected = onModeSelected,
                onSlotSelected = onSlotSelected,
                onRestoreTaskSelected = onRestoreTaskSelected,
                onPickFromLibrary = onPickFromLibrary,
                onTestImageSelected = onTestImageSelected,
                onRestoreBeforeToAfter = onRestoreBeforeToAfter,
                onRun = onRun,
                onCancel = onCancel,
                onOpenOverlayDialog = { isAfter -> dialogInitialAfter = isAfter },
            )

            YoloTab.DATASET_MAP -> EvaluationTabContent(
                state = state,
                onEvalBackendSelected = onEvalBackendSelected,
                onRunEvaluation = onRunEvaluation,
                onCancel = onCancel,
            )
        }
    }
}

@Composable
private fun CompareTabContent(
    state: YoloEvaluationUiState,
    testImages: List<TestImage>,
    selectedTestAsset: String?,
    onModeSelected: (YoloMode) -> Unit,
    onSlotSelected: (ImageSlot) -> Unit,
    onRestoreTaskSelected: (RestorationEngine.Task) -> Unit,
    onPickFromLibrary: () -> Unit,
    onTestImageSelected: (TestImage) -> Unit,
    onRestoreBeforeToAfter: () -> Unit,
    onRun: () -> Unit,
    onCancel: () -> Unit,
    onOpenOverlayDialog: (Boolean) -> Unit,
) {
    val colors = AppTheme.colors

    // Image-first comparison workspace
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Compact pill mode selector (visually lighter than top tab bar)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Chế độ phân tích",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
                color = colors.textSecondary,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                YoloMode.entries.forEach { mode ->
                    val selected = state.mode == mode
                    Surface(
                        onClick = { if (!state.isBusy) onModeSelected(mode) },
                        enabled = !state.isBusy,
                        color = if (selected) colors.surfaceSelected else colors.surface,
                        shape = AppShapes.badge,
                        border = BorderStroke(
                            1.dp,
                            if (selected) colors.primary.copy(alpha = 0.5f) else colors.borderSubtle,
                        ),
                    ) {
                        Text(
                            text = mode.displayName,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            ),
                            color = if (selected) colors.primary else colors.textSecondary,
                        )
                    }
                }
            }
        }

        // Before / After overlay preview panes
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
                isActiveSlot = state.slot == ImageSlot.BEFORE,
                onClick = {
                    if (state.beforeBitmap != null) {
                        onOpenOverlayDialog(false)
                    } else {
                        onSlotSelected(ImageSlot.BEFORE)
                    }
                },
                modifier = Modifier.weight(1f),
            )
            OverlayPreviewPane(
                label = "Sau",
                bitmap = state.afterBitmap,
                detections = state.afterDetections,
                segmentations = state.afterSegmentations,
                isMock = state.isMock,
                isActiveSlot = state.slot == ImageSlot.AFTER,
                onClick = {
                    if (state.afterBitmap != null) {
                        onOpenOverlayDialog(true)
                    } else {
                        onSlotSelected(ImageSlot.AFTER)
                    }
                },
                modifier = Modifier.weight(1f),
            )
        }

        // Progress indicator when running YOLO or restoring before->after
        if (state.isRunning || state.isRestoringPair) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AppProgressBar()
                Text(
                    text = when {
                        state.cancelRequested -> "Đang hủy tác vụ…"
                        state.isRestoringPair -> "Đang khôi phục Ảnh trước tạo Ảnh sau…"
                        state.isMock -> "Đang chạy MOCK ${state.mode.displayName}…"
                        else -> "Đang chạy ${state.mode.displayName} (YOLOv8n)…"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                )
            }
        }

        state.errorMessage?.let { message ->
            ErrorState(message = message)
        }

        // Primary analysis CTA
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PrimaryActionButton(
                text = if (state.isRunning) "Đang phân tích…" else state.runButtonLabel,
                onClick = onRun,
                enabled = state.canAnalyze,
                loading = state.isRunning,
                leadingIcon = StudioIcons.ScanObject,
                modifier = Modifier.weight(1f),
            )
            if (state.isRunning || state.isRestoringPair) {
                SecondaryActionButton(
                    text = if (state.cancelRequested) "Đang hủy…" else "Hủy",
                    onClick = onCancel,
                    enabled = !state.cancelRequested,
                    height = AppSpacing.primaryButtonHeight,
                )
            }
        }

        if (!state.canAnalyze && !state.isBusy) {
            Text(
                text = "Chọn đủ Ảnh trước và Ảnh sau để chạy phân tích. Chạm vào ảnh để phóng to chi tiết.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
            )
        }
    }

    // Detection / Segmentation Results Card with confidence bars
    AnimatedVisibility(
        visible = state.hasAnalysis,
        enter = expandVertically(tween(220)) + fadeIn(tween(180)),
        exit = shrinkVertically(tween(180)) + fadeOut(tween(120)),
    ) {
        DetectionResultsCard(state = state)
    }

    // Quick restore Before -> After (when Before is loaded)
    if (state.beforeBitmap != null) {
        AppExpandableSection(
            title = "Khôi phục nhanh Ảnh trước → Ảnh sau",
            subtitle = "Chạy InstructIR-7D trực tiếp để tạo ảnh đối chiếu",
            leadingIcon = StudioIcons.SparkleBolt,
            initiallyExpanded = state.afterBitmap == null,
        ) {
            RestorationToolSelector(
                selected = state.restoreTask,
                onSelected = onRestoreTaskSelected,
                enabled = !state.isBusy,
                showDescription = false,
            )
            SecondaryActionButton(
                text = if (state.isRestoringPair) {
                    "Đang khôi phục Ảnh trước…"
                } else {
                    "Tạo Ảnh sau bằng InstructIR-7D"
                },
                onClick = onRestoreBeforeToAfter,
                enabled = state.canRestoreBeforeToAfter,
                loading = state.isRestoringPair,
                leadingIcon = StudioIcons.AutoFix,
                containerColor = colors.surfaceSelected,
                contentColor = colors.primary,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    // Image Source Selector Card
    AppSurfaceCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Chọn ảnh nguồn",
                style = MaterialTheme.typography.titleMedium,
                color = colors.textPrimary,
            )
            Surface(
                onClick = onPickFromLibrary,
                enabled = !state.isBusy,
                color = colors.surfaceElevated,
                shape = AppShapes.badge,
                border = BorderStroke(1.dp, colors.borderSubtle),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = StudioIcons.PhotoLibrary,
                        contentDescription = null,
                        tint = if (!state.isBusy) colors.primary else colors.textTertiary,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "Thư viện",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = if (!state.isBusy) colors.textPrimary else colors.textTertiary,
                    )
                }
            }
        }

        AppSegmentedControl(
            items = ImageSlot.entries,
            selected = state.slot,
            label = { it.displayName },
            enabled = !state.isBusy,
            onSelected = onSlotSelected,
        )

        if (testImages.isEmpty()) {
            Text(
                text = "Đang tải danh sách ảnh mẫu…",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
            )
        } else {
            SampleImageList(
                images = testImages,
                selectedAssetPath = selectedTestAsset,
                enabled = !state.isBusy,
                onSelected = onTestImageSelected,
            )
        }
    }
}

/**
 * Clean, scannable detection/segmentation list with object count delta and confidence bars.
 */
@Composable
private fun DetectionResultsCard(state: YoloEvaluationUiState) {
    val colors = AppTheme.colors
    val beforeRows = remember(state.mode, state.beforeDetections, state.beforeSegmentations) {
        if (state.mode == YoloMode.DETECTION) {
            state.beforeDetections.map { DetectedObjectRow(it.classId, it.label, it.confidence) }
        } else {
            state.beforeSegmentations.map { DetectedObjectRow(it.classId, it.label, it.confidence) }
        }
    }
    val afterRows = remember(state.mode, state.afterDetections, state.afterSegmentations) {
        if (state.mode == YoloMode.DETECTION) {
            state.afterDetections.map { DetectedObjectRow(it.classId, it.label, it.confidence) }
        } else {
            state.afterSegmentations.map { DetectedObjectRow(it.classId, it.label, it.confidence) }
        }
    }
    val unit = if (state.mode == YoloMode.DETECTION) "đối tượng" else "mask"
    val delta = afterRows.size - beforeRows.size
    val deltaSign = if (delta > 0) "+" else ""
    var showAfterList by rememberSaveable { mutableStateOf(true) }
    val activeRows = if (showAfterList) afterRows else beforeRows

    AppSurfaceCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Kết quả ${state.mode.displayName}",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary,
                )
                Text(
                    text = "Trước: ${beforeRows.size} · Sau: ${afterRows.size} $unit",
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = colors.textSecondary,
                )
            }
            ModelBadge(
                text = "$deltaSign$delta",
                containerColor = when {
                    delta > 0 -> colors.successContainer
                    delta < 0 -> colors.warningContainer
                    else -> colors.surfaceElevated
                },
                contentColor = when {
                    delta > 0 -> colors.onSuccessContainer
                    delta < 0 -> colors.onWarningContainer
                    else -> colors.textSecondary
                },
            )
        }

        AppSegmentedControl(
            items = listOf(false, true),
            selected = showAfterList,
            label = { isAfter ->
                if (isAfter) "Sau (${afterRows.size})" else "Trước (${beforeRows.size})"
            },
            onSelected = { showAfterList = it },
        )

        if (activeRows.isEmpty()) {
            Text(
                text = "Không phát hiện đối tượng nào trên ảnh này.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
                modifier = Modifier.padding(vertical = 4.dp),
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                activeRows.forEach { row ->
                    val accent = YOLO_BOX_COLORS[row.classId.mod(YOLO_BOX_COLORS.size)]
                    val confPct = (row.confidence * 100f).coerceIn(0f, 100f)
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(AppShapes.circle)
                                        .background(accent),
                                )
                                Text(
                                    text = row.label,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontWeight = FontWeight.Medium,
                                    ),
                                    color = colors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                text = String.format(Locale.US, "%.0f%%", confPct),
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    fontFeatureSettings = "tnum",
                                ),
                                color = colors.textPrimary,
                            )
                        }
                        AppProgressBar(
                            progress = row.confidence.coerceIn(0f, 1f),
                            height = 4.dp,
                            fillColor = accent,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EvaluationTabContent(
    state: YoloEvaluationUiState,
    onEvalBackendSelected: (RestorationEngine.Backend) -> Unit,
    onRunEvaluation: () -> Unit,
    onCancel: () -> Unit,
) {
    val colors = AppTheme.colors

    AppExpandableSection(
        title = if (state.isMock) "MOCK · MockYoloEngine" else "Thông số mô hình & tập dữ liệu",
        subtitle = if (state.isMock) {
            "Box/mask giả tất định; bảng mAP để trống."
        } else {
            "15 ảnh COCO val2017 · 80 lớp · 640×640 · LiteRT CPU"
        },
        leadingIcon = StudioIcons.InfoCircle,
        initiallyExpanded = false,
    ) {
        Text(
            text = if (state.isMock) {
                "Box/mask giả tất định theo kích thước ảnh. Bảng mAP để trống, không điền số giả."
            } else {
                "YOLOv8n & YOLOv8n-seg FP32 · 80 lớp COCO · input 640×640 · conf=0.25 · iou=0.45 · LiteRT 1.4.2 CPU.\n" +
                    "Tập đánh giá gồm 15 ảnh COCO val2017 (5 suy thoái × 3 ảnh, ground truth thật). " +
                    "Box mAP và Mask mAP tính độc lập theo chuẩn COCO 101-điểm."
            },
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary,
        )
    }

    EvaluationCard(
        state = state,
        onEvalBackendSelected = onEvalBackendSelected,
        onRunEvaluation = onRunEvaluation,
        onCancel = onCancel,
    )
}

@Composable
private fun EvaluationCard(
    state: YoloEvaluationUiState,
    onEvalBackendSelected: (RestorationEngine.Backend) -> Unit,
    onRunEvaluation: () -> Unit,
    onCancel: () -> Unit,
) {
    val colors = AppTheme.colors
    AppSurfaceCard {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "Đánh giá tập dữ liệu (mAP)",
                style = MaterialTheme.typography.titleMedium,
                color = colors.textPrimary,
            )
            Text(
                text = "Chạy RestorationEngine thật trên 15 ảnh COCO val2017 (5 suy thoái × 3 ảnh), " +
                    "tính tách biệt Box mAP và Mask mAP trước/sau khôi phục.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Backend Restoration cho đánh giá",
                style = MaterialTheme.typography.labelMedium,
                color = colors.textSecondary,
            )
            BackendSelector(
                selected = state.evalBackend,
                onSelected = onEvalBackendSelected,
                enabled = !state.isBusy,
            )
        }

        state.errorMessage?.let { message ->
            ErrorState(message = message)
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PrimaryActionButton(
                text = if (state.isEvaluating) {
                    "Đang đánh giá mAP…"
                } else {
                    "Chạy đánh giá (15 mẫu)"
                },
                onClick = onRunEvaluation,
                enabled = !state.isBusy,
                loading = state.isEvaluating,
                leadingIcon = StudioIcons.ScanObject,
                modifier = Modifier.weight(1f),
            )
            if (state.isEvaluating) {
                SecondaryActionButton(
                    text = if (state.cancelRequested) "Đang hủy…" else "Hủy",
                    onClick = onCancel,
                    enabled = !state.cancelRequested,
                    height = AppSpacing.primaryButtonHeight,
                )
            }
        }

        state.evaluationProgress?.let { progress ->
            val rawFrac = if (progress.total > 0) {
                (progress.completed.toFloat() / progress.total.toFloat()).coerceIn(0f, 1f)
            } else {
                0f
            }
            val animatedFrac by animateFloatAsState(
                targetValue = rawFrac,
                animationSpec = tween(220),
                label = "evalProgress",
            )
            AppProgressBar(progress = animatedFrac)
        }

        state.evaluationMessage?.let { message ->
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontFeatureSettings = "tnum",
                ),
                color = colors.textSecondary,
            )
        }

        val outcome = state.evaluationOutcome
        MapTable(
            title = "Box mAP (Detection)",
            result = outcome?.boxMap,
        )
        MapTable(
            title = "Mask mAP (Segmentation)",
            result = outcome?.maskMap,
        )

        Text(
            text = if (outcome != null) {
                "Số mẫu: ${outcome.sampleCount} mẫu · Số lớp GT: ${outcome.boxMap.perClass.size}"
            } else {
                "Số mẫu: chưa chạy"
            },
            style = MaterialTheme.typography.labelSmall.copy(
                fontFeatureSettings = "tnum",
            ),
            color = colors.textTertiary,
        )
    }
}

@Composable
private fun MapTable(
    title: String,
    result: MapResult?,
) {
    val colors = AppTheme.colors
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = colors.background,
        shape = AppShapes.button,
        border = BorderStroke(1.dp, colors.borderSubtle),
    ) {
        Column(modifier = Modifier.padding(vertical = 12.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.textPrimary,
                )
                if (result != null) {
                    val d50 = result.after.map50 - result.before.map50
                    val d95 = result.after.map50_95 - result.before.map50_95
                    val sign50 = if (d50 >= 0) "+" else ""
                    val sign95 = if (d95 >= 0) "+" else ""
                    ModelBadge(
                        text = String.format(Locale.US, "Δ %s%.3f / %s%.3f", sign50, d50, sign95, d95),
                        containerColor = if (d50 >= 0 && d95 >= 0) {
                            colors.successContainer
                        } else {
                            colors.warningContainer
                        },
                        contentColor = if (d50 >= 0 && d95 >= 0) {
                            colors.onSuccessContainer
                        } else {
                            colors.onWarningContainer
                        },
                    )
                }
            }

            if (result != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MetricCard(
                        label = "mAP@50",
                        value = String.format(
                            Locale.US,
                            "%.3f → %.3f",
                            result.before.map50,
                            result.after.map50,
                        ),
                        modifier = Modifier.weight(1f),
                    )
                    MetricCard(
                        label = "mAP@50:95",
                        value = String.format(
                            Locale.US,
                            "%.3f → %.3f",
                            result.before.map50_95,
                            result.after.map50_95,
                        ),
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
                    .background(colors.surfaceElevated)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            ) {
                MapCell("Nhóm", weight = 1.2f, header = true)
                MapCell("Trước (.5 / .5:.95)", weight = 1.4f, header = true)
                MapCell("Sau (.5 / .5:.95)", weight = 1.4f, header = true)
            }
            if (result == null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    MapCell("Tổng hợp", weight = 1.2f)
                    MapCell("—", weight = 1.4f)
                    MapCell("—", weight = 1.4f)
                }
            } else {
                result.perDegradation.forEachIndexed { index, deg ->
                    val rowBg = if (index % 2 == 1) {
                        colors.surfaceElevated.copy(alpha = 0.45f)
                    } else {
                        Color.Transparent
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(rowBg)
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                    ) {
                        MapCell("${deg.degradation} (${deg.sampleCount})", weight = 1.2f)
                        MapCell(formatPair(deg.before), weight = 1.4f, numeric = true)
                        MapCell(formatPair(deg.after), weight = 1.4f, numeric = true)
                    }
                }
                HorizontalDivider(color = colors.borderSubtle)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.primarySubtle)
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                ) {
                    MapCell("Tổng hợp", weight = 1.2f, header = true)
                    MapCell(formatPair(result.before), weight = 1.4f, header = true, numeric = true)
                    MapCell(formatPair(result.after), weight = 1.4f, header = true, numeric = true)
                }
            }
        }
    }
}

private fun formatPair(m: MapMetrics): String =
    String.format(Locale.US, "%.3f / %.3f", m.map50, m.map50_95)

@Composable
private fun RowScope.MapCell(
    text: String,
    weight: Float,
    header: Boolean = false,
    numeric: Boolean = false,
) {
    val colors = AppTheme.colors
    val base = MaterialTheme.typography.bodySmall
    Text(
        text = text,
        modifier = Modifier.weight(weight),
        style = if (numeric) base.copy(fontFeatureSettings = "tnum") else base,
        fontWeight = if (header) FontWeight.SemiBold else FontWeight.Normal,
        color = if (header) colors.textPrimary else colors.textSecondary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}
