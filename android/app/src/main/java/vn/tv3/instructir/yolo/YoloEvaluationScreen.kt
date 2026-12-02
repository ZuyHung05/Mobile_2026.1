package vn.tv3.instructir.yolo

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel

/**
 * Entry point tab YOLO Evaluation. A2 chỉ dựng khung; A6 sẽ thay bằng mock đánh dấu MOCK
 * và sau đó là engine thật của TV2.
 */
@Composable
fun YoloEvaluationRoute(modifier: Modifier = Modifier) {
    val viewModel: YoloEvaluationViewModel = viewModel()
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    YoloEvaluationScreen(
        state = state,
        onModeSelected = viewModel::selectMode,
        modifier = modifier,
    )
}

@Composable
fun YoloEvaluationScreen(
    state: YoloEvaluationUiState,
    onModeSelected: (YoloMode) -> Unit,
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
                "Engine YOLO do TV2 bàn giao.",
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
                    text = "MOCK · Chưa có engine thật",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
                Text(
                    text = "Khung màn hình A2. Chưa có dữ liệu detect/segment và không hiển thị " +
                        "số mAP nào. A6 sẽ dựng mock theo hợp đồng API YOLO; khi TV2 bàn giao " +
                        "chỉ cần thay mock bằng engine thật.",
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
                Text("Chế độ đánh giá", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    YoloMode.entries.forEach { mode ->
                        FilterChip(
                            selected = state.mode == mode,
                            onClick = { onModeSelected(mode) },
                            label = { Text(mode.displayName) },
                        )
                    }
                }
                Text(
                    text = "Trạng thái: ${state.statusMessage}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text("Kết quả mAP", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "Box mAP: — (chờ engine thật)",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = "Mask mAP: — (chờ engine thật)",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = "Không điền số giả. Bảng mAP trước/sau sẽ có dữ liệu khi TV2 bàn giao.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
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
