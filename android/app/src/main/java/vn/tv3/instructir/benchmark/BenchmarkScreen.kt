package vn.tv3.instructir.benchmark

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import java.util.Locale
import vn.tv1.restoration.RestorationEngine
import vn.tv3.instructir.restoration.SampleImageList
import vn.tv3.instructir.restoration.TestImage
import vn.tv3.instructir.restoration.TestImageRepository
import vn.tv3.instructir.ui.components.AppCallout
import vn.tv3.instructir.ui.components.AppKeyValueRow
import vn.tv3.instructir.ui.components.AppProgressBar
import vn.tv3.instructir.ui.components.AppSurfaceCard
import vn.tv3.instructir.ui.components.AppTopBar
import vn.tv3.instructir.ui.components.ErrorState
import vn.tv3.instructir.ui.components.MetricCard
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

/**
 * Entry point for the Benchmark tab. All runs execute on a worker thread inside [BenchmarkRunner].
 */
@Composable
fun BenchmarkRoute(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val factory = remember(context) { BenchmarkViewModel.factory(context) }
    val viewModel: BenchmarkViewModel = viewModel(factory = factory)
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(context, viewModel) {
        viewModel.onTestImagesLoaded(TestImageRepository.list(context))
    }

    BenchmarkScreen(
        state = state,
        onTaskSelected = viewModel::selectTask,
        onImageSelected = viewModel::selectImage,
        onRunScenario = viewModel::runBenchmark,
        onCancel = viewModel::cancel,
        modifier = modifier,
    )
}

/**
 * Minimalist developer-tool Benchmark screen for Full GPU, Hybrid, CPU-only, and AUTO scenarios.
 */
@Composable
fun BenchmarkScreen(
    state: BenchmarkUiState,
    onTaskSelected: (RestorationEngine.Task) -> Unit,
    onImageSelected: (TestImage) -> Unit,
    onRunScenario: (BenchmarkScenario) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    val measuredEntries = remember(state.scenarioStates) {
        BenchmarkScenario.displayOrder.mapNotNull { scenario ->
            val st = state.scenarioState(scenario)
            val result = st.result
            if (st.status == ScenarioStatus.SUCCESS && result != null) {
                scenario to result
            } else {
                null
            }
        }.sortedBy { it.second.averageMs }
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
            title = "Benchmark",
            badgeText = "5 warm-up + 50 đo",
            subtitle = "Đo độ trễ end-to-end trên thiết bị",
        )

        ConfigCard(
            state = state,
            onTaskSelected = onTaskSelected,
            onImageSelected = onImageSelected,
        )

        state.errorMessage?.let { message ->
            ErrorState(message = message)
        }

        state.infoMessage?.let { message ->
            AppCallout(
                body = message,
                containerColor = colors.surfaceElevated,
                contentColor = colors.textPrimary,
                icon = StudioIcons.InfoCircle,
            )
        }

        AnimatedVisibility(
            visible = measuredEntries.isNotEmpty(),
            enter = expandVertically(tween(220)) + fadeIn(tween(200)),
            exit = shrinkVertically(tween(180)) + fadeOut(tween(140)),
        ) {
            BenchmarkComparisonSummaryCard(entries = measuredEntries)
        }

        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                text = "Kịch bản đo hiệu năng",
                style = MaterialTheme.typography.titleMedium,
                color = colors.textPrimary,
            )
            BenchmarkScenario.displayOrder.forEach { scenario ->
                val scenarioState = state.scenarioState(scenario)
                val isRunning = state.runningScenario == scenario
                ScenarioCard(
                    scenario = scenario,
                    scenarioState = scenarioState,
                    isRunning = isRunning,
                    cancelRequested = state.cancelRequested,
                    progressCompleted = if (isRunning) state.progressCompleted else 0,
                    progressTotal = if (isRunning) state.progressTotal else 0,
                    progressLabel = if (isRunning) {
                        state.progressLabel ?: "Đang khởi tạo engine…"
                    } else {
                        null
                    },
                    canRun = state.canRunScenario(scenario),
                    onRun = { onRunScenario(scenario) },
                    onCancel = onCancel,
                )
            }
        }
    }
}

@Composable
private fun ConfigCard(
    state: BenchmarkUiState,
    onTaskSelected: (RestorationEngine.Task) -> Unit,
    onImageSelected: (TestImage) -> Unit,
) {
    val colors = AppTheme.colors
    AppSurfaceCard {
        Text(
            text = "Cấu hình đo",
            style = MaterialTheme.typography.titleMedium,
            color = colors.textPrimary,
        )
        RestorationToolSelector(
            selected = state.task,
            onSelected = onTaskSelected,
            enabled = !state.isRunning,
            showDescription = false,
        )
        HorizontalDivider(color = colors.borderSubtle)
        if (state.testImages.isEmpty()) {
            Text(
                text = "Đang tải danh sách ảnh mẫu…",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
            )
        } else {
            SampleImageList(
                images = state.testImages,
                selectedAssetPath = state.selectedImage?.assetPath,
                enabled = !state.isRunning,
                onSelected = onImageSelected,
            )
        }
        state.selectedImage?.let { image ->
            val patchInfo = if (image.width > BenchmarkOutcome.PATCH_SIZE ||
                image.height > BenchmarkOutcome.PATCH_SIZE
            ) {
                "nhiều patch"
            } else {
                "1 patch"
            }
            Text(
                text = "${image.fileName} · ${image.sizeLabel} · $patchInfo · ${state.task.viLabel()}",
                style = MaterialTheme.typography.bodySmall.copy(
                    fontFeatureSettings = "tnum",
                ),
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Clean horizontal bar comparison chart across all completed scenarios. */
@Composable
private fun BenchmarkComparisonSummaryCard(
    entries: List<Pair<BenchmarkScenario, BenchmarkResultUi>>,
) {
    val colors = AppTheme.colors
    val fastestMs = entries.firstOrNull()?.second?.averageMs ?: 0.0
    val slowestMs = entries.lastOrNull()?.second?.averageMs ?: 0.0
    val maxMs = slowestMs.coerceAtLeast(1.0)
    val canShowSpeedup = entries.size >= 2 && fastestMs > 0.0 && slowestMs > fastestMs

    AppSurfaceCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "So sánh tốc độ",
                style = MaterialTheme.typography.titleMedium,
                color = colors.textPrimary,
            )
            ModelBadge(
                text = "${entries.size} kịch bản",
                containerColor = colors.primarySubtle,
                contentColor = colors.primary,
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            entries.forEachIndexed { index, (scenario, result) ->
                val isFastest = index == 0
                val fraction = (result.averageMs / maxMs).toFloat().coerceIn(0.06f, 1f)
                val animatedFraction by animateFloatAsState(
                    targetValue = fraction,
                    animationSpec = tween(250),
                    label = "benchBar_${scenario.name}",
                )
                val badgeLabel = if (
                    result.actualBackend == RestorationEngine.Backend.CPU &&
                    result.deviceLabel.contains("Emulator", ignoreCase = true)
                ) {
                    result.deviceLabel
                } else {
                    result.partitionLabel
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = scenario.label,
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            ModelBadge(
                                text = badgeLabel,
                                containerColor = if (isFastest) {
                                    colors.primarySubtle
                                } else {
                                    colors.surfaceElevated
                                },
                                contentColor = if (isFastest) {
                                    colors.primary
                                } else {
                                    colors.textSecondary
                                },
                            )
                            if (isFastest && canShowSpeedup) {
                                val speedup = slowestMs / fastestMs
                                ModelBadge(
                                    text = String.format(Locale.US, "%.1f× nhanh hơn", speedup),
                                    containerColor = colors.successContainer,
                                    contentColor = colors.onSuccessContainer,
                                )
                            }
                        }
                        Text(
                            text = "${result.averageLabel} ms",
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontWeight = FontWeight.SemiBold,
                                fontFeatureSettings = "tnum",
                            ),
                            color = if (isFastest) colors.primary else colors.textPrimary,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(AppShapes.badge)
                            .background(colors.surfaceElevated),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(animatedFraction)
                                .fillMaxHeight()
                                .clip(AppShapes.badge)
                                .background(
                                    if (isFastest) colors.primary else colors.success,
                                ),
                        )
                    }
                }
            }
        }
    }
}

private fun BenchmarkScenario.shortSummary(): String = when (this) {
    BenchmarkScenario.FULL_GPU -> "Yêu cầu chạy toàn bộ trên GPU delegate (không fallback CPU)."
    BenchmarkScenario.HYBRID -> "Đo phân vùng GPU/CPU thực tế do delegate tự quyết định."
    BenchmarkScenario.CPU_ONLY -> "Chạy hoàn toàn trên CPU để làm mốc đối chiếu."
    BenchmarkScenario.AUTO -> "Ưu tiên GPU, tự chuyển sang CPU nếu GPU gặp lỗi."
}

@Composable
private fun ScenarioCard(
    scenario: BenchmarkScenario,
    scenarioState: ScenarioUiState,
    isRunning: Boolean,
    cancelRequested: Boolean,
    progressCompleted: Int,
    progressTotal: Int,
    progressLabel: String?,
    canRun: Boolean,
    onRun: () -> Unit,
    onCancel: () -> Unit,
) {
    val colors = AppTheme.colors
    var showMethodology by rememberSaveable(scenario.name) { mutableStateOf(false) }
    val methodChevron by animateFloatAsState(
        targetValue = if (showMethodology) 180f else 0f,
        animationSpec = tween(180),
        label = "methodChevron_${scenario.name}",
    )

    AppSurfaceCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = scenario.label,
                style = MaterialTheme.typography.titleMedium,
                color = colors.textPrimary,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            ModelBadge(
                text = scenario.requestedBackend.name,
                containerColor = colors.surfaceElevated,
                contentColor = colors.textSecondary,
            )
            ScenarioStatusBadge(status = scenarioState.status)
        }

        Text(
            text = scenario.shortSummary(),
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary,
        )

        Row(
            modifier = Modifier
                .clip(AppShapes.control)
                .clickable { showMethodology = !showMethodology }
                .heightIn(min = 34.dp)
                .padding(end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = if (showMethodology) "Ẩn chi tiết cách đo" else "Chi tiết cách đo",
                style = MaterialTheme.typography.labelMedium,
                color = colors.primary,
            )
            Icon(
                imageVector = StudioIcons.ChevronDown,
                contentDescription = null,
                tint = colors.primary,
                modifier = Modifier
                    .size(16.dp)
                    .rotate(methodChevron),
            )
        }

        AnimatedVisibility(
            visible = showMethodology,
            enter = expandVertically(tween(180)) + fadeIn(tween(150)),
            exit = shrinkVertically(tween(150)) + fadeOut(tween(100)),
        ) {
            Text(
                text = scenario.description,
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (scenarioState.status == ScenarioStatus.SUCCESS && !isRunning) {
                SecondaryActionButton(
                    text = "Chạy lại ${scenario.label}",
                    onClick = onRun,
                    enabled = canRun,
                    leadingIcon = StudioIcons.Play,
                    modifier = Modifier.weight(1f),
                    height = 50.dp,
                )
            } else {
                PrimaryActionButton(
                    text = if (isRunning) "Đang đo ${scenario.label}…" else "Chạy ${scenario.label}",
                    onClick = onRun,
                    enabled = canRun,
                    loading = isRunning,
                    leadingIcon = StudioIcons.Play,
                    modifier = Modifier.weight(1f),
                    height = 50.dp,
                )
            }
            if (isRunning) {
                SecondaryActionButton(
                    text = if (cancelRequested) "Đang hủy…" else "Hủy",
                    onClick = onCancel,
                    enabled = !cancelRequested,
                    height = 50.dp,
                )
            }
        }

        if (isRunning) {
            val targetProgress = if (progressTotal > 0) {
                (progressCompleted.toFloat() / progressTotal.toFloat()).coerceIn(0f, 1f)
            } else {
                0f
            }
            val animatedProgress by animateFloatAsState(
                targetValue = targetProgress,
                animationSpec = tween(200),
                label = "benchProgress",
            )
            AppProgressBar(
                progress = if (progressTotal > 0) animatedProgress else null,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = progressLabel ?: "Đang khởi tạo engine…",
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontWeight = FontWeight.Medium,
                        fontFeatureSettings = "tnum",
                    ),
                    color = colors.textPrimary,
                )
                if (progressTotal > 0) {
                    Text(
                        text = "${(targetProgress * 100).toInt()}%",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontFeatureSettings = "tnum",
                        ),
                        color = colors.primary,
                    )
                }
            }
            Text(
                text = "Hủy có hiệu lực sau lượt restore đang chạy.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textTertiary,
            )
        }

        scenarioState.errorMessage?.let { message ->
            ErrorState(message = message)
        }

        when (scenarioState.status) {
            ScenarioStatus.SUCCESS -> {
                scenarioState.hybridResultNotice?.let { notice ->
                    AppCallout(
                        title = "Kết luận Hybrid",
                        body = notice,
                        containerColor = colors.surfaceElevated,
                        contentColor = colors.textPrimary,
                        icon = StudioIcons.InfoCircle,
                    )
                }
                scenarioState.result?.let { result ->
                    ResultDetails(result = result, scenario = scenario)
                }
            }

            ScenarioStatus.PENDING -> AppCallout(
                title = "PENDING — chưa có số liệu",
                body = "Không điền số khi chưa xác minh trên cấu hình này.\nLý do: " +
                    (scenarioState.pendingReason ?: "Chưa có số liệu xác minh cho kịch bản này."),
                containerColor = colors.warningContainer,
                contentColor = colors.onWarningContainer,
                icon = StudioIcons.InfoCircle,
            )

            ScenarioStatus.IDLE -> Text(
                text = "Chưa đo — bấm nút phía trên để bắt đầu.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textTertiary,
            )

            ScenarioStatus.ERROR -> Text(
                text = "Lần chạy này không có số liệu trung bình.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textTertiary,
            )

            ScenarioStatus.RUNNING -> Unit
        }
    }
}

@Composable
private fun ResultDetails(result: BenchmarkResultUi, scenario: BenchmarkScenario) {
    val colors = AppTheme.colors
    var showTechDetails by rememberSaveable(scenario.name) { mutableStateOf(false) }
    val techChevron by animateFloatAsState(
        targetValue = if (showTechDetails) 180f else 0f,
        animationSpec = tween(180),
        label = "techChevron_${scenario.name}",
    )

    HorizontalDivider(color = colors.borderSubtle)

    // Prominent tabular latency readout
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Bottom,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = result.averageLabel,
                    style = MaterialTheme.typography.displaySmall,
                    color = colors.primary,
                )
                Text(
                    text = "ms",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textSecondary,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
            }
            Text(
                text = if (result.isMultiPatch) {
                    "Trung bình · nhiều patch · end-to-end"
                } else {
                    "Trung bình · end-to-end"
                },
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
            )
        }
        val fps = if (result.averageMs > 0.0) 1000.0 / result.averageMs else 0.0
        if (fps > 0.0) {
            ModelBadge(
                text = String.format(Locale.US, "%.2f FPS", fps),
                containerColor = colors.surfaceElevated,
                contentColor = colors.textPrimary,
            )
        }
    }

    // GPU/CPU partition indicator when real op counts exist
    if (result.partitionKnown && result.totalOpCount > 0 && result.gpuOpCount in 0..result.totalOpCount) {
        val ratio = (result.gpuOpCount.toFloat() / result.totalOpCount.toFloat()).coerceIn(0f, 1f)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = result.partitionDetailLabel,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.Medium,
                        fontFeatureSettings = "tnum",
                    ),
                    color = colors.textPrimary,
                    modifier = Modifier.weight(1f),
                )
                ModelBadge(
                    text = result.partitionLabel,
                    containerColor = if (result.fullGpu) colors.successContainer else colors.surfaceElevated,
                    contentColor = if (result.fullGpu) colors.onSuccessContainer else colors.textSecondary,
                )
            }
            AppProgressBar(progress = ratio, height = 6.dp)
            AppKeyValueRow(
                label = "Số node CPU",
                value = (result.totalOpCount - result.gpuOpCount).toString(),
            )
        }
    } else {
        AppKeyValueRow("Phân vùng", result.partitionLabel)
    }

    // Clean 2×2 core metric grid
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        MetricCard(
            label = "Min / trung vị / max",
            value = "${result.minMs} / ${result.medianLabel} / ${result.maxMs} ms",
            modifier = Modifier.weight(1f),
        )
        MetricCard(
            label = "Khởi tạo engine",
            value = "${result.engineInitMs} ms",
            modifier = Modifier.weight(1f),
        )
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        MetricCard(
            label = "Backend thực tế",
            value = result.actualBackend.displayName(),
            modifier = Modifier.weight(1f),
        )
        MetricCard(
            label = "Thiết bị",
            value = result.deviceModel,
            modifier = Modifier.weight(1f),
        )
    }

    result.fallbackReason?.let { reason ->
        AppCallout(
            title = "Fallback CPU",
            body = reason,
            containerColor = colors.warningContainer,
            contentColor = colors.onWarningContainer,
            icon = StudioIcons.InfoCircle,
        )
    }

    // Collapsible technical specifications
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(AppShapes.control)
            .clickable { showTechDetails = !showTechDetails }
            .heightIn(min = 42.dp)
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "Thông số kỹ thuật",
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = colors.primary,
        )
        Icon(
            imageVector = StudioIcons.ChevronDown,
            contentDescription = if (showTechDetails) "Thu gọn" else "Mở rộng",
            tint = colors.primary,
            modifier = Modifier
                .size(18.dp)
                .rotate(techChevron),
        )
    }

    AnimatedVisibility(
        visible = showTechDetails,
        enter = expandVertically(tween(180)) + fadeIn(tween(160)),
        exit = shrinkVertically(tween(160)) + fadeOut(tween(120)),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AppKeyValueRow("Nhãn thiết bị/backend", result.deviceLabel)
            AppKeyValueRow("Số lượt đo", "${result.measuredRuns} (+ ${result.warmupRuns} warm-up)")
            AppKeyValueRow("Ảnh đo", "${result.imageWidth}×${result.imageHeight}")
            AppKeyValueRow("Phân vùng GPU/CPU", result.partitionDetailLabel)
            AppKeyValueRow("Fallback", result.fallbackReason ?: "Không")
            AppKeyValueRow("Tổng thời gian chạy", "${result.totalElapsedMs} ms")

            Text(
                text = result.latencyLabel,
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
            )

            if (result.isMultiPatch) {
                AppCallout(
                    body = "Ảnh nhiều patch (${result.imageWidth}×${result.imageHeight} > " +
                        "${BenchmarkOutcome.PATCH_SIZE}×${BenchmarkOutcome.PATCH_SIZE}): " +
                        "số liệu là end-to-end latency, không phải latency inference thuần.",
                    containerColor = colors.surfaceElevated,
                    contentColor = colors.textSecondary,
                    icon = StudioIcons.InfoCircle,
                )
            }

            if (result.actualBackend == RestorationEngine.Backend.GPU &&
                scenario != BenchmarkScenario.HYBRID
            ) {
                val notice = when {
                    !result.partitionKnown ->
                        "Engine xác nhận GPU delegate khởi tạo thành công, nhưng probe native không " +
                            "đo được phân vùng graph trên thiết bị này. Số đo này không khẳng định " +
                            "Full GPU hay Hybrid; nhãn khẳng định chỉ xuất hiện khi engine trả " +
                            "partitionKnown=true."
                    result.fullGpu ->
                        "Engine xác nhận toàn bộ op chạy GPU delegate (partitionKnown=true, " +
                            "fullGpu=true)."
                    else ->
                        "Engine xác nhận phân vùng lai: ${result.partitionDetailLabel}. Đây là số " +
                            "Hybrid thật của lần chạy GPU này; thẻ Hybrid chạy cùng cấu hình GPU và tự " +
                            "phân loại kết quả tương tự."
                }
                AppCallout(
                    body = notice,
                    containerColor = colors.surfaceElevated,
                    contentColor = colors.textSecondary,
                    icon = StudioIcons.InfoCircle,
                )
            }
        }
    }
}

@Composable
private fun ScenarioStatusBadge(status: ScenarioStatus) {
    val colors = AppTheme.colors
    val (text, container, content) = when (status) {
        ScenarioStatus.IDLE -> Triple("Chưa đo", colors.surfaceElevated, colors.textSecondary)
        ScenarioStatus.RUNNING -> Triple("Đang chạy", colors.primarySubtle, colors.primary)
        ScenarioStatus.SUCCESS -> Triple("Đã đo", colors.successContainer, colors.onSuccessContainer)
        ScenarioStatus.PENDING -> Triple("Pending", colors.warningContainer, colors.onWarningContainer)
        ScenarioStatus.ERROR -> Triple("Lỗi", colors.errorContainer, colors.onErrorContainer)
    }
    ModelBadge(
        text = text,
        containerColor = container,
        contentColor = content,
    )
}
