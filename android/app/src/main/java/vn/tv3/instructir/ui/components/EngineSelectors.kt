package vn.tv3.instructir.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import vn.tv1.restoration.RestorationEngine

fun RestorationEngine.Task.displayName(): String = when (this) {
    RestorationEngine.Task.DENOISING -> "Denoising"
    RestorationEngine.Task.DERAINING -> "Deraining"
    RestorationEngine.Task.DEHAZING -> "Dehazing"
    RestorationEngine.Task.DEBLURRING -> "Deblurring"
    RestorationEngine.Task.LOW_LIGHT -> "Low-light"
}

fun RestorationEngine.Backend.displayName(): String = when (this) {
    RestorationEngine.Backend.CPU -> "CPU"
    RestorationEngine.Backend.GPU -> "GPU"
    RestorationEngine.Backend.AUTO -> "AUTO"
}

fun RestorationEngine.Task.assetName(): String = when (this) {
    RestorationEngine.Task.DENOISING -> "denoising"
    RestorationEngine.Task.DERAINING -> "deraining"
    RestorationEngine.Task.DEHAZING -> "dehazing"
    RestorationEngine.Task.DEBLURRING -> "deblurring"
    RestorationEngine.Task.LOW_LIGHT -> "low_light"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TaskSelector(
    selected: RestorationEngine.Task,
    onSelected: (RestorationEngine.Task) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        RestorationEngine.Task.values().forEach { task ->
            FilterChip(
                selected = task == selected,
                onClick = { onSelected(task) },
                enabled = enabled,
                label = { Text(task.displayName()) },
            )
        }
    }
}

/** Hàng chip chọn backend CPU / GPU / AUTO. */
@Composable
fun BackendSelector(
    selected: RestorationEngine.Backend,
    onSelected: (RestorationEngine.Backend) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        RestorationEngine.Backend.values().forEach { backend ->
            FilterChip(
                selected = backend == selected,
                onClick = { onSelected(backend) },
                enabled = enabled,
                label = { Text(backend.displayName()) },
            )
        }
    }
}
