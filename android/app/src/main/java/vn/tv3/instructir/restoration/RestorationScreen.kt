package vn.tv3.instructir.restoration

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
import vn.tv3.instructir.ui.components.BackendSelector
import vn.tv3.instructir.ui.components.TaskSelector
import vn.tv3.instructir.ui.components.displayName

/**
 * Entry point cho tab Restoration: tạo ViewModel gắn với Context và collect StateFlow.
 * Màn hình thuần trạng thái [RestorationScreen] bên dưới sẽ được A3 điền UI đầy đủ
 * (chọn ảnh, so sánh trước/sau, lưu MediaStore) mà không cần đổi tầng nền.
 */
@Composable
fun RestorationRoute(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val factory = remember(context) { RestorationViewModel.factory(context) }
    val viewModel: RestorationViewModel = viewModel(factory = factory)
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    RestorationScreen(
        state = state,
        onTaskSelected = viewModel::selectTask,
        onBackendSelected = viewModel::selectBackend,
        onRun = viewModel::runRestore,
        onCancel = viewModel::cancel,
        modifier = modifier,
    )
}

@Composable
fun RestorationScreen(
    state: RestorationUiState,
    onTaskSelected: (RestorationEngine.Task) -> Unit,
    onBackendSelected: (RestorationEngine.Backend) -> Unit,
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
            text = "Restoration",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = "Khôi phục ảnh suy thoái bằng engine InstructIR-7D (TV1). " +
                "Toàn bộ vòng đời engine chạy trên worker thread.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer,
            ),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "A2 · Khung màn hình + tầng nền",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Text(
                    text = "A3 sẽ bổ sung chọn ảnh (Photo Picker + ảnh mẫu), so sánh trước/sau, " +
                        "hiển thị thời gian và nút lưu ảnh. Ở bước này chưa có ảnh đầu vào.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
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
                    text = "AUTO: thử GPU trước, nếu không khởi tạo được sẽ fallback CPU " +
                        "và hiển thị lý do. Backend thực tế luôn được báo lại sau khi chạy.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        StatusCard(state = state)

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

        Text(
            text = "Kiểm tra đường lỗi: ở A2 chưa có ảnh đầu vào. Bấm “Chạy restore” " +
                "sẽ hiển thị lỗi ảnh null ngay trên màn hình thay vì crash.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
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
                InfoRow(
                    label = "Fallback",
                    value = state.fallbackReason ?: if (state.actualBackend != null) "Không" else "—",
                )
                state.fallbackReason?.let { reason ->
                    Text(
                        text = "Lý do fallback: $reason",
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
