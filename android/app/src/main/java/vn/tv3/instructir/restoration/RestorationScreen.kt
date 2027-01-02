package vn.tv3.instructir.restoration

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import vn.tv1.restoration.RestorationEngine
import vn.tv3.instructir.ui.components.AppCallout
import vn.tv3.instructir.ui.components.AppExpandableSection
import vn.tv3.instructir.ui.components.AppTopBar
import vn.tv3.instructir.ui.components.BackendSelector
import vn.tv3.instructir.ui.components.ErrorState
import vn.tv3.instructir.ui.components.ModelBadge
import vn.tv3.instructir.ui.components.PrimaryActionButton
import vn.tv3.instructir.ui.components.RestorationToolSelector
import vn.tv3.instructir.ui.components.SecondaryActionButton
import vn.tv3.instructir.ui.components.StudioIcons
import vn.tv3.instructir.ui.components.displayName
import vn.tv3.instructir.ui.components.viLabel
import vn.tv3.instructir.ui.theme.AppShapes
import vn.tv3.instructir.ui.theme.AppSpacing
import vn.tv3.instructir.ui.theme.AppTheme

private enum class InlineCompareMode(val label: String) {
    SPLIT("Trượt so sánh"),
    SIDE_BY_SIDE("Song song"),
}

/**
 * Entry point for the Restoration tab: wires ViewModel, bundled test images,
 * and Android Photo Picker (no runtime storage permission needed).
 */
@Composable
fun RestorationRoute(
    onShowMessage: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val factory = remember(context) { RestorationViewModel.factory(context) }
    val viewModel: RestorationViewModel = viewModel(factory = factory)
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    val testImages = rememberTestImages()
    var selectedTestAsset by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(state.infoMessage) {
        val message = state.infoMessage ?: return@LaunchedEffect
        if (message.startsWith("Đã lưu ảnh") || message.startsWith("Đã hủy")) {
            onShowMessage(message)
        }
    }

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
        onClearImage = {
            selectedTestAsset = null
            viewModel.onImageSelected(null)
        },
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
                    viewModel.onImageLoadFailed("Không đọc được ảnh mẫu ${image.fileName}.")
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
    onClearImage: () -> Unit,
    onPickFromLibrary: () -> Unit,
    onTestImageSelected: (TestImage) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    var lastRestoredTask by remember(state.outputBitmap) {
        mutableStateOf(if (state.outputBitmap != null) state.task else null)
    }
    var fullscreenInitialAfter by remember(state.inputBitmap) { mutableStateOf<Boolean?>(null) }

    fullscreenInitialAfter?.let { initiallyAfter ->
        state.inputBitmap?.let { before ->
            ImageComparisonDialog(
                before = before,
                after = state.outputBitmap,
                initiallyAfter = initiallyAfter,
                onDismiss = { fullscreenInitialAfter = null },
            )
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background),
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = AppSpacing.screenHorizontal)
                .padding(top = AppSpacing.md, bottom = AppSpacing.xl),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.lg),
        ) {
            // 1. Clean Top Header
            AppTopBar(
                title = "Restoration",
                badgeText = "InstructIR-7D",
                subtitle = "Khôi phục ảnh AI trên thiết bị",
            )

            // 2. Hero Image Workspace (Empty upload area or Image/Result preview)
            Crossfade(
                targetState = state.inputBitmap != null,
                animationSpec = tween(220),
                label = "workspaceState",
            ) { hasImage ->
                if (!hasImage) {
                    ImagePickerArea(
                        enabled = !state.isRunning,
                        onPickFromLibrary = onPickFromLibrary,
                    )
                } else {
                    ImagePreviewWorkspace(
                        state = state,
                        onPickFromLibrary = onPickFromLibrary,
                        onClearImage = onClearImage,
                        onCancel = onCancel,
                        onOpenFullscreen = { isAfter -> fullscreenInitialAfter = isAfter },
                    )
                }
            }

            // Error callout directly beneath workspace if present
            state.errorMessage?.let { message ->
                ErrorState(message = message)
            }

            // 3. Sample Images strip (right near the image workspace)
            if (testImages.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Hoặc thử ảnh mẫu",
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontWeight = FontWeight.Medium,
                            ),
                            color = colors.textSecondary,
                        )
                        if (state.inputBitmap != null && !state.isRunning) {
                            Text(
                                text = "Chọn từ thư viện",
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = colors.primary,
                                modifier = Modifier
                                    .clip(AppShapes.badge)
                                    .clickable(onClick = onPickFromLibrary)
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }
                    SampleImageList(
                        images = testImages,
                        selectedAssetPath = selectedTestAsset,
                        enabled = !state.isRunning,
                        onSelected = onTestImageSelected,
                    )
                }
            }

            // 4. Photo-editor style 5-mode Restoration Toolbar
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Chế độ khôi phục",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary,
                )
                RestorationToolSelector(
                    selected = state.task,
                    onSelected = onTaskSelected,
                    enabled = !state.isRunning,
                    showDescription = true,
                )
            }

            // 5. Advanced Settings (collapsed by default)
            val resizeSummary = if (state.improveQualityResize) {
                "Tối ưu ${RestorationRunner.OPTIMAL_MAX_WORKING_DIMENSION}px"
            } else {
                "Giữ kích thước gốc"
            }
            AppExpandableSection(
                title = "Tùy chọn nâng cao",
                subtitle = "Backend: ${state.backend.displayName()} · $resizeSummary",
                leadingIcon = StudioIcons.TuneSettings,
                initiallyExpanded = false,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Backend xử lý",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.textPrimary,
                    )
                    BackendSelector(
                        selected = state.backend,
                        onSelected = onBackendSelected,
                        enabled = !state.isRunning,
                    )
                    Text(
                        text = "AUTO thử GPU trước; nếu thiết bị không tương thích, hệ thống tự chuyển CPU và báo rõ lý do.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                    )
                }

                HorizontalDivider(color = colors.borderSubtle)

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
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.textPrimary,
                        )
                        Text(
                            text = "Thu nhỏ ảnh lớn về cạnh dài tối đa " +
                                "${RestorationRunner.OPTIMAL_MAX_WORKING_DIMENSION} px để khớp vùng nhìn mô hình, " +
                                "sau đó phóng lại kích thước gốc.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary,
                        )
                    }
                    Switch(
                        checked = state.improveQualityResize,
                        onCheckedChange = onImproveQualityResizeChanged,
                        enabled = !state.isRunning,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = colors.onPrimaryButton,
                            checkedTrackColor = colors.primaryButton,
                            uncheckedThumbColor = colors.textSecondary,
                            uncheckedTrackColor = colors.surfaceElevated,
                            uncheckedBorderColor = colors.borderSubtle,
                        ),
                    )
                }

                AnimatedVisibility(
                    visible = state.improveQualityResize,
                    enter = expandVertically(tween(180)) + fadeIn(tween(160)),
                    exit = shrinkVertically(tween(160)) + fadeOut(tween(120)),
                ) {
                    AppCallout(
                        body = "Lưu ý: Thu nhỏ rồi phóng lại có thể làm mềm chi tiết nhỏ hoặc chữ sắc nét; " +
                            "ảnh ≤ ${RestorationRunner.OPTIMAL_MAX_WORKING_DIMENSION} px giữ nguyên.",
                        containerColor = colors.warningContainer,
                        contentColor = colors.onWarningContainer,
                        icon = StudioIcons.InfoCircle,
                    )
                }
            }

            // 6. Model Limitations (collapsed by default)
            ModelLimitationsSection()
        }

        // 7. Sticky Bottom Action Bar (thumb-friendly zone right above Bottom Navigation)
        StickyRestorationActionBar(
            state = state,
            taskChangedSinceResult = state.outputBitmap != null &&
                lastRestoredTask != null &&
                state.task != lastRestoredTask,
            onRun = onRun,
            onCancel = onCancel,
            onSave = onSave,
        )
    }
}

/**
 * Single clean empty-state upload workspace — no card-inside-card nesting.
 * Entire area is tappable to pick an image.
 */
@Composable
private fun ImagePickerArea(
    enabled: Boolean,
    onPickFromLibrary: () -> Unit,
) {
    val colors = AppTheme.colors
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.985f else 1f,
        animationSpec = tween(140),
        label = "uploadAreaScale",
    )
    val dashColor = colors.borderSubtle

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(AppShapes.workspace)
            .background(colors.surface)
            .drawBehind {
                val strokeWidth = 1.25.dp.toPx()
                val radius = 22.dp.toPx()
                drawRoundRect(
                    color = dashColor,
                    cornerRadius = CornerRadius(radius, radius),
                    style = Stroke(
                        width = strokeWidth,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f), 0f),
                    ),
                )
            }
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClickLabel = "Chọn ảnh từ thư viện",
                onClick = onPickFromLibrary,
            )
            .padding(horizontal = 24.dp, vertical = 28.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(AppShapes.button)
                    .background(colors.primarySubtle),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = StudioIcons.ImagePlus,
                    contentDescription = null,
                    tint = colors.primary,
                    modifier = Modifier.size(26.dp),
                )
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "Chọn ảnh để bắt đầu",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = "Chọn từ thư viện hoặc thử ảnh mẫu bên dưới",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                    textAlign = TextAlign.Center,
                )
            }
            Spacer(modifier = Modifier.height(2.dp))
            PrimaryActionButton(
                text = "Chọn ảnh từ thư viện",
                onClick = onPickFromLibrary,
                enabled = enabled,
                leadingIcon = StudioIcons.PhotoLibrary,
                height = 48.dp,
            )
        }
    }
}

/**
 * Image-first hero preview canvas with floating overlay controls,
 * smooth interactive before/after comparison slider, and compact real telemetry badges.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ImagePreviewWorkspace(
    state: RestorationUiState,
    onPickFromLibrary: () -> Unit,
    onClearImage: () -> Unit,
    onCancel: () -> Unit,
    onOpenFullscreen: (Boolean) -> Unit,
) {
    val before = state.inputBitmap ?: return
    val after = state.outputBitmap
    val colors = AppTheme.colors
    var compareMode by remember(before, after != null) {
        mutableStateOf(if (after != null) InlineCompareMode.SPLIT else InlineCompareMode.SIDE_BY_SIDE)
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Crossfade(
                targetState = Triple(after != null, compareMode, before),
                animationSpec = tween(220),
                label = "previewModeCrossfade",
            ) { (hasAfter, mode, inputBmp) ->
                when {
                    hasAfter && after != null && mode == InlineCompareMode.SPLIT -> {
                        SplitComparisonView(
                            before = inputBmp,
                            after = after,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    hasAfter && after != null -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            SideBySidePane(
                                label = "Trước",
                                bitmap = inputBmp,
                                onOpen = { onOpenFullscreen(false) },
                                modifier = Modifier.weight(1f),
                            )
                            SideBySidePane(
                                label = "Sau",
                                bitmap = after,
                                onOpen = { onOpenFullscreen(true) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    else -> {
                        SingleImageCanvas(
                            bitmap = inputBmp,
                            enabled = !state.isRunning,
                            onOpen = { onOpenFullscreen(false) },
                        )
                    }
                }
            }

            // Floating resolution pill (top-left, hidden during side-by-side so it doesn't crowd)
            if (!(after != null && compareMode == InlineCompareMode.SIDE_BY_SIDE)) {
                Surface(
                    color = colors.overlayScrim,
                    shape = AppShapes.badge,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(12.dp),
                ) {
                    Text(
                        text = "${before.width}×${before.height}",
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFeatureSettings = "tnum",
                        ),
                        color = colors.overlayContent,
                    )
                }
            }

            // Floating overlay action controls (top-right: replace, fullscreen, remove)
            if (!state.isRunning) {
                Surface(
                    color = colors.overlayScrim,
                    shape = AppShapes.badge,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(10.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OverlayIconAction(
                            icon = StudioIcons.PhotoLibrary,
                            contentDescription = "Đổi ảnh",
                            onClick = onPickFromLibrary,
                        )
                        OverlayIconAction(
                            icon = StudioIcons.ExpandFullscreen,
                            contentDescription = "Xem toàn màn hình",
                            onClick = { onOpenFullscreen(after != null) },
                        )
                        OverlayIconAction(
                            icon = StudioIcons.Trash,
                            contentDescription = "Xóa ảnh",
                            onClick = onClearImage,
                        )
                    }
                }
            }

            // Smooth processing overlay while AI inference runs
            if (state.isRunning) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .clip(AppShapes.workspace)
                        .background(Color(0xC90D0E12)),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(34.dp),
                            color = colors.primary,
                            trackColor = Color(0x33FFFFFF),
                            strokeWidth = 3.dp,
                            strokeCap = StrokeCap.Round,
                        )
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = if (state.cancelRequested) {
                                    "Đang hủy tác vụ…"
                                } else {
                                    "Đang khôi phục ảnh…"
                                },
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = colors.overlayContent,
                                textAlign = TextAlign.Center,
                            )
                            Text(
                                text = state.task.viLabel(),
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xB8F4F5F8),
                                textAlign = TextAlign.Center,
                            )
                        }
                        Surface(
                            onClick = onCancel,
                            enabled = !state.cancelRequested,
                            color = Color(0x29FFFFFF),
                            shape = AppShapes.badge,
                            border = BorderStroke(1.dp, Color(0x40FFFFFF)),
                            modifier = Modifier.heightIn(min = 40.dp),
                        ) {
                            Box(
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 9.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = if (state.cancelRequested) "Đang hủy…" else "Hủy",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = colors.overlayContent,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Result metadata & compare mode toggle row (only when result is ready)
        if (after != null && !state.isRunning) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    InlineCompareMode.entries.forEach { mode ->
                        val active = compareMode == mode
                        Surface(
                            onClick = { compareMode = mode },
                            color = if (active) colors.surfaceSelected else colors.surface,
                            shape = AppShapes.badge,
                            border = BorderStroke(
                                1.dp,
                                if (active) colors.primary.copy(alpha = 0.45f) else colors.borderSubtle,
                            ),
                        ) {
                            Text(
                                text = mode.label,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                ),
                                color = if (active) colors.primary else colors.textSecondary,
                            )
                        }
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    state.elapsedMs?.let { ms ->
                        ModelBadge(
                            text = "$ms ms",
                            containerColor = colors.surfaceElevated,
                            contentColor = colors.textPrimary,
                        )
                    }
                    state.actualBackend?.let { backend ->
                        ModelBadge(
                            text = backend.displayName(),
                            containerColor = if (state.fullGpu == true) {
                                colors.successContainer
                            } else {
                                colors.primarySubtle
                            },
                            contentColor = if (state.fullGpu == true) {
                                colors.onSuccessContainer
                            } else {
                                colors.primary
                            },
                        )
                    }
                }
            }

            state.partitionSummary?.let { summary ->
                Text(
                    text = "Phân vùng: $summary",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                )
            }

            state.workingSizeLabel?.let { workSize ->
                Text(
                    text = "Xử lý trung gian: $workSize → phóng về gốc (${state.sizeSummary ?: ""})",
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = colors.textSecondary,
                )
            }

            state.fallbackReason?.let { reason ->
                val text = when {
                    "Batch size mismatch" in reason ->
                        "GPU không tương thích với model trên thiết bị này. Ảnh đã được khôi phục bằng CPU."
                    "Non-finite model output" in reason ->
                        "GPU trả kết quả không hợp lệ. Ảnh đã được khôi phục bằng CPU."
                    else -> "Đã chuyển sang CPU vì GPU gặp lỗi: ${reason.lineSequence().first()}"
                }
                AppCallout(
                    body = text,
                    containerColor = colors.warningContainer,
                    contentColor = colors.onWarningContainer,
                    icon = StudioIcons.InfoCircle,
                )
            }
        }
    }
}

@Composable
private fun OverlayIconAction(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
) {
    val colors = AppTheme.colors
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(AppShapes.circle)
            .clickable(
                role = Role.Button,
                onClickLabel = contentDescription,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = colors.overlayContent,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun SingleImageCanvas(
    bitmap: Bitmap,
    enabled: Boolean,
    onOpen: () -> Unit,
) {
    val colors = AppTheme.colors
    val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }
    val ratio = (bitmap.width.toFloat() / bitmap.height.coerceAtLeast(1)).coerceIn(0.78f, 1.85f)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(ratio)
            .clip(AppShapes.workspace)
            .background(colors.imageCanvas)
            .clickable(
                enabled = enabled,
                onClickLabel = "Xem ảnh toàn màn hình",
                onClick = onOpen,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            bitmap = imageBitmap,
            contentDescription = "Ảnh đầu vào",
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun SideBySidePane(
    label: String,
    bitmap: Bitmap,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }

    Box(
        modifier = modifier
            .height(210.dp)
            .clip(AppShapes.card)
            .background(colors.imageCanvas)
            .clickable(onClickLabel = "Phóng to ảnh $label", onClick = onOpen),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            bitmap = imageBitmap,
            contentDescription = "Ảnh $label",
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize(),
        )
        Surface(
            color = colors.overlayScrim,
            shape = AppShapes.badge,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(8.dp),
        ) {
            Text(
                text = label,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                style = MaterialTheme.typography.labelSmall,
                color = colors.overlayContent,
            )
        }
    }
}

/**
 * Sticky thumb-zone action bar pinned cleanly above Bottom Navigation.
 */
@Composable
private fun StickyRestorationActionBar(
    state: RestorationUiState,
    taskChangedSinceResult: Boolean,
    onRun: () -> Unit,
    onCancel: () -> Unit,
    onSave: () -> Unit,
) {
    val colors = AppTheme.colors
    Surface(
        color = colors.surface,
        tonalElevation = 0.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider(
                thickness = 1.dp,
                color = colors.borderSubtle.copy(alpha = 0.7f),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = AppSpacing.screenHorizontal, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                when {
                    state.isRunning -> {
                        PrimaryActionButton(
                            text = if (state.cancelRequested) "Đang hủy…" else "Đang khôi phục ảnh…",
                            onClick = {},
                            enabled = false,
                            loading = true,
                            modifier = Modifier.weight(1f),
                        )
                        SecondaryActionButton(
                            text = "Hủy",
                            onClick = onCancel,
                            enabled = !state.cancelRequested,
                            height = AppSpacing.primaryButtonHeight,
                        )
                    }

                    state.outputBitmap != null && !taskChangedSinceResult -> {
                        PrimaryActionButton(
                            text = if (state.isSaving) "Đang lưu ảnh…" else "Lưu ảnh",
                            onClick = onSave,
                            enabled = state.canSave,
                            loading = state.isSaving,
                            leadingIcon = StudioIcons.SaveDownload,
                            modifier = Modifier.weight(1f),
                        )
                        SecondaryActionButton(
                            text = "Chạy lại",
                            onClick = onRun,
                            enabled = state.canRestore,
                            leadingIcon = StudioIcons.AutoFix,
                            height = AppSpacing.primaryButtonHeight,
                        )
                    }

                    state.outputBitmap != null && taskChangedSinceResult -> {
                        PrimaryActionButton(
                            text = "Khôi phục lại",
                            onClick = onRun,
                            enabled = state.canRestore,
                            leadingIcon = StudioIcons.AutoFix,
                            modifier = Modifier.weight(1f),
                        )
                        SecondaryActionButton(
                            text = if (state.isSaving) "Đang lưu…" else "Lưu",
                            onClick = onSave,
                            enabled = state.canSave,
                            loading = state.isSaving,
                            leadingIcon = StudioIcons.SaveDownload,
                            height = AppSpacing.primaryButtonHeight,
                        )
                    }

                    else -> {
                        PrimaryActionButton(
                            text = "Khôi phục ảnh",
                            onClick = onRun,
                            enabled = state.canRestore,
                            leadingIcon = StudioIcons.AutoFix,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Smooth interactive before/after comparison slider (reused in fullscreen dialog).
 */
@Composable
internal fun SplitComparisonView(
    before: Bitmap,
    after: Bitmap,
    modifier: Modifier = Modifier,
    constrainAspectRatio: Boolean = true,
) {
    val colors = AppTheme.colors
    var fraction by remember(before, after) { mutableFloatStateOf(0.5f) }
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    var crossedCenter by remember { mutableStateOf(true) }
    val haptic = LocalHapticFeedback.current
    val beforeImage = remember(before) { before.asImageBitmap() }
    val afterImage = remember(after) { after.asImageBitmap() }
    val ratio = (before.width.toFloat() / before.height.coerceAtLeast(1)).coerceIn(0.78f, 1.85f)

    val containerModifier = if (constrainAspectRatio) {
        modifier.aspectRatio(ratio)
    } else {
        modifier
    }

    Box(
        modifier = containerModifier
            .clip(AppShapes.workspace)
            .background(colors.imageCanvas)
            .onSizeChanged { boxSize = it }
            .pointerInput(Unit) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    if (boxSize.width > 0) {
                        val next = (change.position.x / boxSize.width.toFloat()).coerceIn(0.04f, 0.96f)
                        val nearCenter = next in 0.485f..0.515f
                        if (nearCenter && !crossedCenter) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        crossedCenter = nearCenter
                        fraction = next
                    }
                }
            }
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    if (boxSize.width > 0) {
                        fraction = (offset.x / boxSize.width.toFloat()).coerceIn(0.04f, 0.96f)
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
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

            // After image fills full fitted area
            drawImage(
                image = afterImage,
                srcOffset = IntOffset.Zero,
                srcSize = IntSize(after.width, after.height),
                dstOffset = IntOffset(dstX, dstY),
                dstSize = IntSize(dstW, dstH),
            )

            // Before image clipped to slider position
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

        // Refined vertical divider + circular floating handle
        if (boxSize.width > 0) {
            val dividerX = (boxSize.width * fraction).roundToInt()
            Box(
                modifier = Modifier
                    .offset { IntOffset(dividerX - 1.dp.roundToPx(), 0) }
                    .width(2.dp)
                    .fillMaxHeight()
                    .background(Color.White.copy(alpha = 0.92f)),
            )
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .offset { IntOffset(dividerX - 19.dp.roundToPx(), 0) }
                    .size(38.dp)
                    .clip(AppShapes.circle)
                    .background(Color.White)
                    .semantics { contentDescription = "Thanh kéo so sánh trước và sau" },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = StudioIcons.CompareSlider,
                    contentDescription = null,
                    tint = Color(0xFF16181F),
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        // Compact bottom-corner labels (clear of top-right action buttons)
        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(12.dp)
                .clip(AppShapes.badge)
                .background(colors.overlayScrim),
        ) {
            Text(
                text = "Trước",
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                style = MaterialTheme.typography.labelSmall,
                color = colors.overlayContent,
            )
        }
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(12.dp)
                .clip(AppShapes.badge)
                .background(colors.overlayScrim),
        ) {
            Text(
                text = "Sau",
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                style = MaterialTheme.typography.labelSmall,
                color = colors.primary,
            )
        }
    }
}

@Composable
private fun ModelLimitationsSection() {
    val colors = AppTheme.colors
    AppExpandableSection(
        title = "Giới hạn mô hình",
        subtitle = "InstructIR-7D · 4 lưu ý về phạm vi & độ phân giải",
        leadingIcon = StudioIcons.InfoCircle,
        initiallyExpanded = false,
    ) {
        val notes = listOf(
            "Lệch loại suy thoái (domain gap): " to
                "Mô hình dùng trọng số pretrained gốc, hiệu quả nhất với 5 suy thoái chuẩn (nhiễu hạt, vệt mưa mảnh, sương mù, mờ chuyển động, thiếu sáng). Các hiện tượng khác như giọt nước đọng trên kính hoặc chói phản chiếu sẽ khó xử lý hoàn toàn.",
            "Cửa sổ 256×256 & ảnh độ phân giải cao: " to
                "Mô hình chia ô 256×256 để giữ đúng kích thước gốc khi ghép. Trên ảnh camera rất lớn (2000–4000 px), vùng nhìn mỗi ô nhỏ hơn vệt suy thoái nên hiệu quả giảm và chạy lâu hơn.",
            "Suy thoái hỗn hợp / chọn lệch tác vụ: " to
                "Mỗi lượt áp dụng một embedding cố định; ảnh nhiều suy thoái cùng lúc hoặc chọn sai chế độ có thể ít cải thiện hơn.",
            "Bảo toàn nội dung gốc: " to
                "InstructIR-7D không phải mô hình sinh ảnh nên không tự vẽ lại chi tiết đã mất hoàn toàn do nén nặng hoặc cháy sáng tuyệt đối.",
        )
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            notes.forEach { (lead, body) ->
                Text(
                    text = buildAnnotatedString {
                        append("• ")
                        withStyle(SpanStyle(fontWeight = FontWeight.Medium, color = colors.textPrimary)) {
                            append(lead)
                        }
                        append(body)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                )
            }
        }
    }
}
