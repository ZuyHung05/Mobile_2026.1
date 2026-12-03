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
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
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
import vn.tv3.instructir.ui.components.BackendSelector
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

    val testImages by produceState(initialValue = emptyList<TestImage>(), context) {
        value = TestImageRepository.list(context)
    }
    LaunchedEffect(testImages) {
        if (testImages.isNotEmpty()) viewModel.onTestImagesLoaded(testImages)
    }

    BenchmarkScreen(
        state = state,
        onTaskSelected = viewModel::selectTask,
        onBackendSelected = viewModel::selectBackend,
        onImageSelected = viewModel::selectImage,
        onRun = viewModel::runBenchmark,
        onCancel = viewModel::cancel,
        modifier = modifier,
    )
}

@Composable
fun BenchmarkScreen(
    state: BenchmarkUiState,
    onTaskSelected: (RestorationEngine.Task) -> Unit,
    onBackendSelected: (RestorationEngine.Backend) -> Unit,
    onImageSelected: (TestImage) -> Unit,
    onRun: () -> Unit,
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
            text = "Quy trình đo của đồ án: khởi tạo engine trước (không tính thời gian load " +
                "model vào latency) → warm-up 5 lần → đo 50 lần. Mỗi lượt đo là end-to-end " +
                "ở mức app (tiền xử lý + inference + hậu xử lý trong engine).",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        ConfigCard(
            state = state,
            onTaskSelected = onTaskSelected,
            onBackendSelected = onBackendSelected,
            onImageSelected = onImageSelected,
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Button(
                onClick = onRun,
                enabled = state.canRun,
                modifier = Modifier.weight(1f),
            ) {
                Text(if (state.isRunning) "Đang chạy…" else "Chạy benchmark (5 warm-up + 50 đo)")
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

        if (state.isRunning) {
            RunningCard(state = state)
        }

        state.errorMessage?.let { message ->
            ErrorCard(message = message)
        }

        state.result?.let { result ->
            ResultCard(result = result)
        }

        state.infoMessage?.let { message ->
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        PendingCard()
    }
}

@Composable
private fun ConfigCard(
    state: BenchmarkUiState,
    onTaskSelected: (RestorationEngine.Task) -> Unit,
    onBackendSelected: (RestorationEngine.Backend) -> Unit,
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
            Text("Backend", style = MaterialTheme.typography.titleSmall)
            BackendSelector(
                selected = state.backend,
                onSelected = onBackendSelected,
                enabled = !state.isRunning,
            )
            Text(
                text = "AUTO: thử GPU trước, fallback CPU kèm lý do. Backend thực tế được " +
                    "hiển thị trong kết quả; AUTO fallback CPU không tính là GPU.",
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
                text = "Task đang chọn: ${state.task.displayName()} · " +
                    "Backend đang chọn: ${state.backend.displayName()}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun RunningCard(state: BenchmarkUiState) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                )
                Text(
                    text = state.progressLabel ?: "Đang khởi tạo engine…",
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
    }
}

@Composable
private fun ErrorCard(message: String) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = "Lỗi: $message",
            modifier = Modifier.padding(14.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onErrorContainer,
        )
    }
}

@Composable
private fun ResultCard(result: BenchmarkResultUi) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Kết quả (chạy thật)", style = MaterialTheme.typography.titleMedium)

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

            HorizontalDivider()
            InfoRow("Số lượt đo", "${result.measuredRuns} (+ ${result.warmupRuns} warm-up)")
            InfoRow("Thiết bị", result.deviceModel)
            InfoRow("Nhãn thiết bị/backend", result.deviceLabel)
            InfoRow("Backend thực tế", result.actualBackend.displayName())
            InfoRow(
                label = "Fallback",
                value = result.fallbackReason ?: "Không",
            )
            result.fallbackReason?.let { reason ->
                Text(
                    text = "Lý do fallback: $reason",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            HorizontalDivider()
            InfoRow("Ảnh đo", "${result.imageWidth}×${result.imageHeight}")
            InfoRow(
                "Khởi tạo engine (không tính latency)",
                "${result.engineInitMs} ms",
            )
            InfoRow(
                "Min / trung vị / max (ms)",
                "${result.minMs} / ${result.medianLabel} / ${result.maxMs}",
            )
            Text(
                text = "Tổng thời gian cả lần chạy (init + warm-up + đo): ${result.totalElapsedMs} ms",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun PendingCard() {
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
                text = "Cấu hình chưa xác minh — PENDING",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Text(
                text = "GPU trên điện thoại thật: PENDING",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Text(
                text = "Hybrid/AUTO-GPU trên điện thoại thật: PENDING",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Text(
                text = "Benchmark máy thật (CPU/GPU/Hybrid): PENDING",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Text(
                text = "GPU trên emulator: không khả dụng — engine fail init, app hiển thị " +
                    "lỗi và không ghi số. AUTO fallback CPU không được tính là GPU.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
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
