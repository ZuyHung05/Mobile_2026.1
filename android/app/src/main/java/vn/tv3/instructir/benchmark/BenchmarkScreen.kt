package vn.tv3.instructir.benchmark

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import vn.tv1.restoration.RestorationEngine
import vn.tv3.instructir.restoration.TestImage
import vn.tv3.instructir.restoration.TestImageGallery
import vn.tv3.instructir.restoration.TestImageRepository
import vn.tv3.instructir.ui.components.StudioCallout
import vn.tv3.instructir.ui.components.StudioCard
import vn.tv3.instructir.ui.components.StudioKeyValueRow
import vn.tv3.instructir.ui.components.StudioMetricTile
import vn.tv3.instructir.ui.components.StudioOutlinedButton
import vn.tv3.instructir.ui.components.StudioPillBadge
import vn.tv3.instructir.ui.components.StudioPrimaryButton
import vn.tv3.instructir.ui.components.TaskSelector
import vn.tv3.instructir.ui.components.displayName

/**
 * Entry point tab Benchmark: tạo ViewModel gắn Context, nạp gallery ảnh test đóng gói,
 * collect StateFlow. Mọi phép đo chạy trong [BenchmarkRunner] trên worker thread.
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
 * Màn hình Benchmark với **3 kịch bản độc lập** và AUTO: Full GPU / Hybrid / CPU-only / AUTO.
 * Mỗi kịch bản có nút chạy riêng và thẻ kết quả riêng; chỉ một kịch bản chạy tại một thời điểm.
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
                    text = "Benchmark",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                StudioPillBadge(
                    text = "5 warm-up + 50 đo",
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = "Đo Full GPU, Hybrid, CPU-only hoặc AUTO. Engine khởi tạo một lần trước khi đo " +
                    "(init không cộng vào latency) → warm-up 5 lần → đo 50 lần → trung bình các lượt đo " +
                    "end-to-end trong engine.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        ConfigCard(
            state = state,
            onTaskSelected = onTaskSelected,
            onImageSelected = onImageSelected,
        )

        state.errorMessage?.let { message ->
            ErrorNotice(message = message)
        }

        state.infoMessage?.let { message ->
            StudioCallout(
                body = message,
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                borderColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.2f),
            )
        }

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

@Composable
private fun ConfigCard(
    state: BenchmarkUiState,
    onTaskSelected: (RestorationEngine.Task) -> Unit,
    onImageSelected: (TestImage) -> Unit,
) {
    StudioCard {
        Text("Cấu hình đo", style = MaterialTheme.typography.titleMedium)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Task", style = MaterialTheme.typography.titleSmall)
            TaskSelector(
                selected = state.task,
                onSelected = onTaskSelected,
                enabled = !state.isRunning,
            )
            Text(
                text = "Backend cố định theo từng kịch bản: Full GPU → GPU, Hybrid → GPU " +
                    "(tự phân loại Hybrid/Full GPU sau khi đo), CPU-only → CPU, AUTO → thử GPU rồi chuyển sang CPU nếu cần.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
        Text("Ảnh test (kích thước)", style = MaterialTheme.typography.titleSmall)
        if (state.testImages.isEmpty()) {
            Text(
                text = "Đang tải danh sách ảnh test…",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            TestImageGallery(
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
                "nhiều patch (engine chia/ghép ảnh)"
            } else {
                "một patch 256×256"
            }
            StudioCallout(
                body = "Ảnh đo: ${image.fileName} · ${image.sizeLabel} · $patchInfo\nTask đang chọn: ${state.task.displayName()}",
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
                borderColor = MaterialTheme.colorScheme.outlineVariant,
            )
        }
    }
}

/** Một kịch bản = nút chạy riêng + thẻ kết quả riêng. */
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
    StudioCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = scenario.label,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            ScenarioStatusBadge(status = scenarioState.status)
        }
        Text(
            text = scenario.description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "Backend yêu cầu: ${scenario.requestedBackend.name}" +
                if (scenario == BenchmarkScenario.HYBRID) {
                    " (kết quả tự phân loại Hybrid/Full GPU/UNKNOWN)"
                } else {
                    ""
                },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            StudioPrimaryButton(
                text = when {
                    isRunning -> "Đang chạy…"
                    scenarioState.status == ScenarioStatus.SUCCESS ->
                        "Chạy lại ${scenario.label}"
                    else -> "Chạy ${scenario.label}"
                },
                onClick = onRun,
                enabled = canRun,
                modifier = Modifier.weight(1f),
            )
            if (isRunning) {
                StudioOutlinedButton(
                    text = if (cancelRequested) "Đang hủy…" else "Hủy",
                    onClick = onCancel,
                    enabled = !cancelRequested,
                    modifier = Modifier.height(52.dp),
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
            if (progressTotal > 0) {
                LinearProgressIndicator(
                    progress = { animatedProgress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(50)),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                )
            } else {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(50)),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                )
            }
            Text(
                text = progressLabel ?: "Đang khởi tạo engine…",
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontFeatureSettings = "tnum",
                ),
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = "Engine được tạo một lần trước khi đo và đóng sau lượt cuối. " +
                    "Hủy có hiệu lực sau lượt restore đang chạy.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        scenarioState.errorMessage?.let { message ->
            ErrorNotice(message = message)
        }

        when (scenarioState.status) {
            ScenarioStatus.SUCCESS -> {
                scenarioState.hybridResultNotice?.let { notice ->
                    HybridConclusionNotice(notice = notice)
                }
                scenarioState.result?.let { result ->
                    ResultDetails(result = result, scenario = scenario)
                }
            }

            ScenarioStatus.PENDING -> PendingNotice(
                reason = scenarioState.pendingReason
                    ?: "Chưa có số liệu xác minh cho kịch bản này.",
            )

            ScenarioStatus.IDLE -> Text(
                text = "Chưa chạy — bấm \"Chạy ${scenario.label}\" để đo.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            ScenarioStatus.ERROR -> Text(
                text = "Lần chạy này không có số liệu trung bình.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            ScenarioStatus.RUNNING -> Unit
        }
    }
}

@Composable
private fun ResultDetails(result: BenchmarkResultUi, scenario: BenchmarkScenario) {
    val colorScheme = MaterialTheme.colorScheme
    HorizontalDivider(color = colorScheme.outlineVariant.copy(alpha = 0.6f))

    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = "Trung bình (ms): ${result.averageLabel}",
            style = MaterialTheme.typography.headlineSmall.copy(
                fontFeatureSettings = "tnum",
            ),
            fontWeight = FontWeight.SemiBold,
            color = colorScheme.primary,
        )
        Text(
            text = result.latencyLabel,
            style = MaterialTheme.typography.bodySmall,
            color = colorScheme.onSurfaceVariant,
        )
    }

    if (result.isMultiPatch) {
        StudioCallout(
            body = "Ảnh nhiều patch (${result.imageWidth}×${result.imageHeight} > " +
                "${BenchmarkOutcome.PATCH_SIZE}×${BenchmarkOutcome.PATCH_SIZE}): " +
                "số liệu là end-to-end latency, không phải latency inference thuần.",
            containerColor = colorScheme.secondaryContainer,
            contentColor = colorScheme.onSecondaryContainer,
            borderColor = colorScheme.secondary.copy(alpha = 0.22f),
        )
    }

    // Thanh phân vùng GPU/CPU trực quan khi có số node thật
    if (result.partitionKnown && result.totalOpCount > 0 && result.gpuOpCount in 0..result.totalOpCount) {
        val ratio = (result.gpuOpCount.toFloat() / result.totalOpCount.toFloat()).coerceIn(0f, 1f)
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Phân vùng GPU/CPU: ${result.partitionDetailLabel}",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontFeatureSettings = "tnum",
                    ),
                    fontWeight = FontWeight.SemiBold,
                    color = colorScheme.onSurface,
                )
                StudioPillBadge(
                    text = result.partitionLabel,
                    containerColor = if (result.fullGpu) {
                        colorScheme.primaryContainer
                    } else {
                        colorScheme.surfaceContainerHigh
                    },
                    contentColor = if (result.fullGpu) {
                        colorScheme.onPrimaryContainer
                    } else {
                        colorScheme.onSurfaceVariant
                    },
                )
            }
            LinearProgressIndicator(
                progress = { ratio },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(50)),
                color = colorScheme.primary,
                trackColor = colorScheme.surfaceContainerHighest,
            )
            StudioKeyValueRow(
                label = "Số node CPU",
                value = (result.totalOpCount - result.gpuOpCount).toString(),
            )
        }
    } else {
        StudioKeyValueRow("Nhãn phân vùng", result.partitionLabel)
        StudioKeyValueRow("Phân vùng GPU/CPU", result.partitionDetailLabel)
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        StudioMetricTile(
            label = "Số lượt đo",
            value = "${result.measuredRuns} (+ ${result.warmupRuns} warm-up)",
            modifier = Modifier.weight(1f),
        )
        StudioMetricTile(
            label = "Khởi tạo engine",
            value = "${result.engineInitMs} ms",
            modifier = Modifier.weight(1f),
        )
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        StudioMetricTile(
            label = "Thiết bị",
            value = result.deviceModel,
            modifier = Modifier.weight(1f),
        )
        StudioMetricTile(
            label = "Backend thực tế",
            value = result.actualBackend.displayName(),
            modifier = Modifier.weight(1f),
        )
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        StudioMetricTile(
            label = "Min / trung vị / max (ms)",
            value = "${result.minMs} / ${result.medianLabel} / ${result.maxMs}",
            modifier = Modifier.weight(1f),
        )
        StudioMetricTile(
            label = "Ảnh đo",
            value = "${result.imageWidth}×${result.imageHeight}",
            modifier = Modifier.weight(1f),
        )
    }

    StudioKeyValueRow("Nhãn thiết bị/backend", result.deviceLabel)
    StudioKeyValueRow("Fallback", result.fallbackReason ?: "Không")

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
        StudioCallout(
            body = notice,
            containerColor = colorScheme.secondaryContainer,
            contentColor = colorScheme.onSecondaryContainer,
            borderColor = colorScheme.secondary.copy(alpha = 0.2f),
        )
    }

    Text(
        text = "Tổng thời gian cả lần chạy (init + warm-up + đo): ${result.totalElapsedMs} ms",
        style = MaterialTheme.typography.labelSmall.copy(
            fontFeatureSettings = "tnum",
        ),
        color = colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun HybridConclusionNotice(notice: String) {
    StudioCallout(
        title = "Kết luận Hybrid (từ số probe của lần đo này)",
        body = notice,
        containerColor = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        borderColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.25f),
    )
}

@Composable
private fun PendingNotice(reason: String) {
    StudioCallout(
        title = "PENDING — chưa có số liệu",
        body = "Không điền số khi chưa xác minh trên cấu hình này.\nLý do: $reason",
        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        borderColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.35f),
    )
}

@Composable
private fun ErrorNotice(message: String) {
    StudioCallout(
        title = "LỖI",
        body = message,
        containerColor = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
    )
}

@Composable
private fun ScenarioStatusBadge(status: ScenarioStatus) {
    val colorScheme = MaterialTheme.colorScheme
    val (text, container, content) = when (status) {
        ScenarioStatus.IDLE -> Triple(
            "CHƯA CHẠY",
            colorScheme.surfaceContainerHigh,
            colorScheme.onSurfaceVariant,
        )
        ScenarioStatus.RUNNING -> Triple(
            "ĐANG CHẠY",
            colorScheme.tertiaryContainer,
            colorScheme.onTertiaryContainer,
        )
        ScenarioStatus.SUCCESS -> Triple(
            "ĐÃ ĐO",
            colorScheme.primaryContainer,
            colorScheme.onPrimaryContainer,
        )
        ScenarioStatus.PENDING -> Triple(
            "PENDING",
            colorScheme.secondaryContainer,
            colorScheme.onSecondaryContainer,
        )
        ScenarioStatus.ERROR -> Triple(
            "LỖI",
            colorScheme.errorContainer,
            colorScheme.onErrorContainer,
        )
    }
    StudioPillBadge(
        text = text,
        containerColor = container,
        contentColor = content,
    )
}
