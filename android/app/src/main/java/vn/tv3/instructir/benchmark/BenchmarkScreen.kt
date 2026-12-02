package vn.tv3.instructir.benchmark

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import vn.tv1.restoration.RestorationEngine
import vn.tv3.instructir.ui.components.BackendSelector
import vn.tv3.instructir.ui.components.TaskSelector

/** Entry point tab Benchmark. A4 sẽ thay khung này bằng quy trình đo thật. */
@Composable
fun BenchmarkRoute(modifier: Modifier = Modifier) {
    val viewModel: BenchmarkViewModel = viewModel()
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    BenchmarkScreen(
        state = state,
        onTaskSelected = viewModel::selectTask,
        onBackendSelected = viewModel::selectBackend,
        modifier = modifier,
    )
}

@Composable
fun BenchmarkScreen(
    state: BenchmarkUiState,
    onTaskSelected: (RestorationEngine.Task) -> Unit,
    onBackendSelected: (RestorationEngine.Backend) -> Unit,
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
            text = "Đo thời gian restore theo đúng quy trình của đồ án: warm-up 5 lần, " +
                "sau đó đo 50 lần. Không tính thời gian load model/UI.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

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
                    text = "A4 · Chưa triển khai đo",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
                Text(
                    text = "Khung A2 chỉ giữ cấu hình chọn task/backend. Mọi số liệu benchmark " +
                        "sẽ lấy từ lần chạy thật ở A4; không hardcode số.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Cấu hình đo", style = MaterialTheme.typography.titleMedium)
                Text("Task", style = MaterialTheme.typography.titleSmall)
                TaskSelector(selected = state.task, onSelected = onTaskSelected)
                Text("Backend", style = MaterialTheme.typography.titleSmall)
                BackendSelector(selected = state.backend, onSelected = onBackendSelected)
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("Kết quả", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = state.statusMessage,
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = state.pendingMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "Trung bình (ms): — · Số lượt đo: — · Thiết bị: —",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }

        Button(
            onClick = {},
            enabled = false,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Chạy benchmark (A4)")
        }
    }
}
