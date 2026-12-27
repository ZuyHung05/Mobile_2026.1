package vn.tv3.instructir.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        RestorationEngine.Task.values().forEach { task ->
            StudioFilterChip(
                label = task.displayName(),
                selected = task == selected,
                enabled = enabled,
                onClick = { onSelected(task) },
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
            StudioFilterChip(
                label = backend.displayName(),
                selected = backend == selected,
                enabled = enabled,
                onClick = { onSelected(backend) },
            )
        }
    }
}

@Composable
internal fun StudioFilterChip(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    FilterChip(
        modifier = modifier,
        selected = selected,
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(12.dp),
        label = { Text(label, style = MaterialTheme.typography.labelLarge) },
        leadingIcon = if (selected) {
            {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
            }
        } else {
            null
        },
        colors = FilterChipDefaults.filterChipColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f),
            labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
            selectedLeadingIconColor = MaterialTheme.colorScheme.primary,
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = enabled,
            selected = selected,
            borderColor = MaterialTheme.colorScheme.outlineVariant,
            selectedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f),
            borderWidth = 1.dp,
            selectedBorderWidth = 1.dp,
        ),
    )
}
