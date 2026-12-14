package vn.tv3.instructir.benchmark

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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import vn.tv1.restoration.RestorationEngine
import vn.tv3.instructir.restoration.TestImage
import vn.tv3.instructir.restoration.TestImageGallery
import vn.tv3.instructir.restoration.TestImageRepository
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
            .padding(horizontal = 20.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            text = "Benchmark",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = "Đo Full GPU, Hybrid, CPU-only hoặc AUTO. Full GPU và Hybrid " +
                "cùng chạy cấu hình GPU; Hybrid tự phân loại kết quả từ số probe (Hybrid thật / " +
                "tương đương Full GPU / chưa xác định). Mỗi lần chạy dùng đúng quy trình của đồ " +
                "án: khởi tạo engine một lần trước khi đo (init không cộng vào latency) → warm-up " +
                "5 lần → đo 50 lần → trung bình các lượt đo. Mỗi lượt đo là end-to-end ở mức app " +
                "(tiền xử lý + inference + hậu xử lý trong engine).",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        ConfigCard(
            state = state,
            onTaskSelected = onTaskSelected,
            onImageSelected = onImageSelected,
        )

        state.errorMessage?.let { message ->
            ErrorNotice(message = message)
        }

        state.infoMessage?.let { message ->
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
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
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Cấu hình đo", style = MaterialTheme.typography.titleMedium)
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

            HorizontalDivider()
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
                Text(
                    text = "Ảnh đo: ${image.fileName} · ${image.sizeLabel} · " +
                        if (image.width > BenchmarkOutcome.PATCH_SIZE ||
                        image.height > BenchmarkOutcome.PATCH_SIZE
                    ) {
                        "nhiều patch (engine chia/ghép ảnh)"
                    } else {
                        "một patch 256×256"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
            }
            Text(
                text = "Task đang chọn: ${state.task.displayName()}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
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
    progressLabel: String?,
    canRun: Boolean,
    onRun: () -> Unit,
    onCancel: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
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
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Button(
                    onClick = onRun,
                    enabled = canRun,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        when {
                            isRunning -> "Đang chạy…"
                            scenarioState.status == ScenarioStatus.SUCCESS ->
                                "Chạy lại ${scenario.label}"
                            else -> "Chạy ${scenario.label}"
                        },
                    )
                }
                if (isRunning) {
                    OutlinedButton(
                        onClick = onCancel,
                        enabled = !cancelRequested,
                    ) {
                        Text(if (cancelRequested) "Đang hủy…" else "Hủy")
                    }
                }
            }

            if (isRunning) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                    )
                    Text(
                        text = progressLabel ?: "Đang khởi tạo engine…",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                    )
                }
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
}

@Composable
private fun ResultDetails(result: BenchmarkResultUi, scenario: BenchmarkScenario) {
    HorizontalDivider()
    Text(
        text = "Trung bình (ms): ${result.averageLabel}",
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.SemiBold,
    )
    Text(
        text = result.latencyLabel,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (result.isMultiPatch) {
        Surface(
            color = MaterialTheme.colorScheme.secondaryContainer,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = "Ảnh nhiều patch (${result.imageWidth}×${result.imageHeight} > " +
                    "${BenchmarkOutcome.PATCH_SIZE}×${BenchmarkOutcome.PATCH_SIZE}): " +
                    "số liệu là end-to-end latency, không phải latency inference thuần.",
                modifier = Modifier.padding(12.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }

    InfoRow("Số lượt đo", "${result.measuredRuns} (+ ${result.warmupRuns} warm-up)")
    InfoRow("Thiết bị", result.deviceModel)
    InfoRow("Nhãn thiết bị/backend", result.deviceLabel)
    InfoRow("Backend thực tế", result.actualBackend.displayName())
    InfoRow("Nhãn phân vùng", result.partitionLabel)
    InfoRow("Phân vùng GPU/CPU", result.partitionDetailLabel)
    if (result.partitionKnown && result.totalOpCount > 0 && result.gpuOpCount in 0..result.totalOpCount) {
        InfoRow("Số node CPU", (result.totalOpCount - result.gpuOpCount).toString())
    }
    // Thẻ Hybrid có dòng kết luận riêng (hybridResultNotice); các thẻ GPU khác giữ cảnh báo
    // chung theo đúng nhãn phân vùng của engine.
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
        Surface(
            color = MaterialTheme.colorScheme.secondaryContainer,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = notice,
                modifier = Modifier.padding(12.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
    InfoRow("Fallback", result.fallbackReason ?: "Không")
    InfoRow(
        "Khởi tạo engine (không tính latency)",
        "${result.engineInitMs} ms",
    )
    InfoRow(
        "Min / trung vị / max (ms)",
        "${result.minMs} / ${result.medianLabel} / ${result.maxMs}",
    )
    InfoRow("Ảnh đo", "${result.imageWidth}×${result.imageHeight}")
    Text(
        text = "Tổng thời gian cả lần chạy (init + warm-up + đo): ${result.totalElapsedMs} ms",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/**
 * Dòng kết luận trung thực của thẻ Hybrid: chỉ dựa trên số probe của lần đo thật
 * (Hybrid thật / tương đương Full GPU / chưa xác định / CPU fallback).
 */
@Composable
private fun HybridConclusionNotice(notice: String) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "Kết luận Hybrid (từ số probe của lần đo này)",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Text(
                text = notice,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}

@Composable
private fun PendingNotice(reason: String) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "PENDING — chưa có số liệu",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Text(
                text = "Không điền số khi chưa xác minh trên cấu hình này.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Text(
                text = "Lý do: $reason",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}

@Composable
private fun ErrorNotice(message: String) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = "LỖI: $message",
            modifier = Modifier.padding(14.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onErrorContainer,
        )
    }
}

@Composable
private fun ScenarioStatusBadge(status: ScenarioStatus) {
    val colorScheme = MaterialTheme.colorScheme
    val (text, container, content) = when (status) {
        ScenarioStatus.IDLE -> Triple(
            "CHƯA CHẠY",
            colorScheme.surfaceVariant,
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
    Surface(color = container, shape = RoundedCornerShape(50)) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = content,
        )
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
        )
    }
}
