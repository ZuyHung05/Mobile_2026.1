package vn.tv3.instructir.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import vn.tv1.restoration.RestorationEngine
import vn.tv3.instructir.ui.theme.AppShapes
import vn.tv3.instructir.ui.theme.AppTheme

fun RestorationEngine.Task.displayName(): String = when (this) {
    RestorationEngine.Task.DENOISING -> "Denoising"
    RestorationEngine.Task.DERAINING -> "Deraining"
    RestorationEngine.Task.DEHAZING -> "Dehazing"
    RestorationEngine.Task.DEBLURRING -> "Deblurring"
    RestorationEngine.Task.LOW_LIGHT -> "Low-light"
}

/** Vietnamese short label for photo-editor toolbar items. */
fun RestorationEngine.Task.viLabel(): String = when (this) {
    RestorationEngine.Task.DENOISING -> "Khử nhiễu"
    RestorationEngine.Task.DERAINING -> "Xóa mưa"
    RestorationEngine.Task.DEHAZING -> "Khử sương"
    RestorationEngine.Task.DEBLURRING -> "Khử mờ"
    RestorationEngine.Task.LOW_LIGHT -> "Tăng sáng"
}

/** Concise one-line description shown beneath the Restoration tool bar. */
fun RestorationEngine.Task.viDescription(): String = when (this) {
    RestorationEngine.Task.DENOISING -> "Giảm nhiễu hạt và làm sạch chi tiết ảnh."
    RestorationEngine.Task.DERAINING -> "Loại bỏ vệt mưa và làm trong khung hình."
    RestorationEngine.Task.DEHAZING -> "Giảm sương mù, tăng tương phản và độ trong."
    RestorationEngine.Task.DEBLURRING -> "Làm sắc nét vùng ảnh bị mờ do chuyển động."
    RestorationEngine.Task.LOW_LIGHT -> "Cải thiện độ sáng và chi tiết vùng tối."
}

/** Unified vector icon for each restoration mode. */
fun RestorationEngine.Task.toolIcon(): ImageVector = when (this) {
    RestorationEngine.Task.DENOISING -> StudioIcons.TaskDenoise
    RestorationEngine.Task.DERAINING -> StudioIcons.TaskDerain
    RestorationEngine.Task.DEHAZING -> StudioIcons.TaskDehaze
    RestorationEngine.Task.DEBLURRING -> StudioIcons.TaskDeblur
    RestorationEngine.Task.LOW_LIGHT -> StudioIcons.TaskLowLight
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

/**
 * Photo-editor style 5-mode toolbar: evenly distributed single row on standard phones
 * (>= 304dp content width), smoothly falling back to horizontal scroll on narrow screens
 * or large font sizes so Vietnamese labels never clip or wrap awkwardly.
 */
@Composable
fun RestorationToolSelector(
    selected: RestorationEngine.Task,
    onSelected: (RestorationEngine.Task) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    showDescription: Boolean = true,
) {
    val tasks = remember { RestorationEngine.Task.values().toList() }
    val colors = AppTheme.colors

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val useEvenRow = maxWidth >= 304.dp
            if (useEvenRow) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    tasks.forEach { task ->
                        RestorationToolItem(
                            task = task,
                            selected = task == selected,
                            enabled = enabled,
                            onClick = { onSelected(task) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    tasks.forEach { task ->
                        RestorationToolItem(
                            task = task,
                            selected = task == selected,
                            enabled = enabled,
                            onClick = { onSelected(task) },
                            modifier = Modifier.width(66.dp),
                        )
                    }
                }
            }
        }

        if (showDescription) {
            AnimatedContent(
                targetState = selected,
                transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(140)) },
                label = "toolDescription",
            ) { currentTask ->
                Surface(
                    color = colors.surface,
                    shape = AppShapes.control,
                    border = BorderStroke(1.dp, colors.borderSubtle.copy(alpha = 0.7f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = currentTask.toolIcon(),
                            contentDescription = null,
                            tint = colors.primary,
                            modifier = Modifier.size(16.dp),
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text(
                                text = currentTask.viLabel(),
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = colors.textPrimary,
                            )
                            Text(
                                text = currentTask.viDescription(),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RestorationToolItem(
    task: RestorationEngine.Task,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()

    val scale by animateFloatAsState(
        targetValue = when {
            pressed && enabled -> 0.94f
            else -> 1f
        },
        animationSpec = tween(140),
        label = "toolScale",
    )
    val iconBoxBg by animateColorAsState(
        targetValue = if (selected) colors.surfaceSelected else colors.surface,
        animationSpec = tween(180),
        label = "toolBg",
    )
    val iconTint by animateColorAsState(
        targetValue = when {
            !enabled -> colors.textTertiary
            selected -> colors.primary
            else -> colors.textSecondary
        },
        animationSpec = tween(180),
        label = "toolIconTint",
    )
    val labelColor by animateColorAsState(
        targetValue = when {
            !enabled -> colors.textTertiary
            selected -> colors.textPrimary
            else -> colors.textSecondary
        },
        animationSpec = tween(180),
        label = "toolLabelColor",
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) {
            colors.primary.copy(alpha = 0.5f)
        } else {
            colors.borderSubtle.copy(alpha = 0.8f)
        },
        animationSpec = tween(180),
        label = "toolBorder",
    )

    Column(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(AppShapes.secondaryButton)
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = null,
                role = Role.RadioButton,
                onClick = {
                    if (!selected) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onClick()
                    }
                },
            )
            .semantics { this.selected = selected }
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(AppShapes.secondaryButton)
                .background(iconBoxBg)
                .border(
                    width = if (selected) 1.25.dp else 1.dp,
                    color = borderColor,
                    shape = AppShapes.secondaryButton,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = task.toolIcon(),
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(22.dp),
            )
        }
        Text(
            text = task.viLabel(),
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            ),
            color = labelColor,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Box(
            modifier = Modifier
                .width(16.dp)
                .height(2.5.dp)
                .clip(AppShapes.badge)
                .background(if (selected) colors.primary else Color.Transparent),
        )
    }
}

/** Clean segmented selector for CPU / GPU / AUTO execution backend. */
@Composable
fun BackendSelector(
    selected: RestorationEngine.Backend,
    onSelected: (RestorationEngine.Backend) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val options = remember {
        listOf(
            RestorationEngine.Backend.AUTO,
            RestorationEngine.Backend.CPU,
            RestorationEngine.Backend.GPU,
        )
    }
    AppSegmentedControl(
        items = options,
        selected = selected,
        label = { it.displayName() },
        onSelected = onSelected,
        enabled = enabled,
        modifier = modifier,
    )
}
