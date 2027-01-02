package vn.tv3.instructir.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import vn.tv3.instructir.ui.theme.AppShapes
import vn.tv3.instructir.ui.theme.AppSpacing
import vn.tv3.instructir.ui.theme.AppTheme
import vn.tv3.instructir.ui.theme.LocalThemeToggle

/**
 * Clean, unified screen header: left-aligned title, subtle model badge + short subtitle,
 * and a circular Dark/Light mode icon button on the right.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppTopBar(
    title: String,
    subtitle: String? = null,
    badgeText: String? = null,
    badgeContainerColor: Color = AppTheme.colors.primarySubtle,
    badgeContentColor: Color = AppTheme.colors.primary,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = AppSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineMedium,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!badgeText.isNullOrBlank() || !subtitle.isNullOrBlank()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    if (!badgeText.isNullOrBlank()) {
                        ModelBadge(
                            text = badgeText,
                            containerColor = badgeContainerColor,
                            contentColor = badgeContentColor,
                        )
                    }
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        ThemeToggleButton()
    }
}

/** Subtle pill badge for model names, run status, and compact telemetry tags. */
@Composable
fun ModelBadge(
    text: String,
    containerColor: Color = AppTheme.colors.primarySubtle,
    contentColor: Color = AppTheme.colors.primary,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        color = containerColor,
        shape = AppShapes.badge,
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelSmall.copy(
                fontFeatureSettings = "tnum",
            ),
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Circular 40dp visual (48dp touch target) theme toggle button with smooth icon crossfade. */
@Composable
fun ThemeToggleButton(modifier: Modifier = Modifier) {
    val onToggle = LocalThemeToggle.current ?: return
    val colors = AppTheme.colors
    val isDark = AppTheme.isDark
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.94f else 1f,
        animationSpec = tween(140),
        label = "themeToggleScale",
    )

    Box(
        modifier = modifier
            .size(AppSpacing.touchTargetMin)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(AppShapes.circle)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClickLabel = if (isDark) "Chuyển sang chế độ sáng" else "Chuyển sang chế độ tối",
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onToggle()
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(AppShapes.circle)
                .background(colors.surfaceElevated)
                .border(1.dp, colors.borderSubtle, AppShapes.circle),
            contentAlignment = Alignment.Center,
        ) {
            Crossfade(
                targetState = isDark,
                animationSpec = tween(200),
                label = "themeToggleIcon",
            ) { dark ->
                Icon(
                    imageVector = if (dark) StudioIcons.Sun else StudioIcons.Moon,
                    contentDescription = if (dark) {
                        "Chuyển sang chế độ sáng"
                    } else {
                        "Chuyển sang chế độ tối"
                    },
                    tint = if (dark) colors.primary else colors.textPrimary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

/** Calm tonal surface container — separated by background tint and subtle 1dp hairline. */
@Composable
fun AppSurfaceCard(
    modifier: Modifier = Modifier,
    containerColor: Color = AppTheme.colors.surface,
    borderColor: Color? = AppTheme.colors.borderSubtle,
    contentPadding: PaddingValues = PaddingValues(AppSpacing.cardPadding),
    verticalSpacing: Dp = AppSpacing.sm,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = AppShapes.card,
        color = containerColor,
        border = borderColor?.let { BorderStroke(1.dp, it) },
        tonalElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier.padding(contentPadding),
            verticalArrangement = Arrangement.spacedBy(verticalSpacing),
            content = content,
        )
    }
}

/** Primary CTA button: 54dp height, 16dp radius, subtle 0.975 press feedback, calm disabled state. */
@Composable
fun PrimaryActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    leadingIcon: ImageVector? = null,
    height: Dp = AppSpacing.primaryButtonHeight,
) {
    val colors = AppTheme.colors
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled && !loading) 0.975f else 1f,
        animationSpec = tween(140),
        label = "primaryBtnScale",
    )
    val bgColor by animateColorAsState(
        targetValue = when {
            loading -> colors.primaryButton.copy(alpha = 0.88f)
            enabled -> colors.primaryButton
            else -> colors.surfaceElevated
        },
        animationSpec = tween(180),
        label = "primaryBtnBg",
    )
    val fgColor by animateColorAsState(
        targetValue = if (enabled || loading) colors.onPrimaryButton else colors.textTertiary,
        animationSpec = tween(180),
        label = "primaryBtnFg",
    )

    Surface(
        onClick = onClick,
        enabled = enabled && !loading,
        interactionSource = interactionSource,
        shape = AppShapes.button,
        color = bgColor,
        contentColor = fgColor,
        modifier = modifier
            .heightIn(min = height)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    color = fgColor,
                    strokeWidth = 2.2.dp,
                    strokeCap = StrokeCap.Round,
                )
                Spacer(modifier = Modifier.width(10.dp))
            } else if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    modifier = Modifier.size(19.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Secondary tonal button with subtle border and 0.98 press scale. */
@Composable
fun SecondaryActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    leadingIcon: ImageVector? = null,
    containerColor: Color = AppTheme.colors.surfaceElevated,
    contentColor: Color = AppTheme.colors.textPrimary,
    height: Dp = AppSpacing.secondaryButtonHeight,
) {
    val colors = AppTheme.colors
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled && !loading) 0.98f else 1f,
        animationSpec = tween(140),
        label = "secondaryBtnScale",
    )
    val fg = if (enabled || loading) contentColor else colors.textTertiary

    Surface(
        onClick = onClick,
        enabled = enabled && !loading,
        interactionSource = interactionSource,
        shape = AppShapes.secondaryButton,
        color = if (enabled || loading) containerColor else colors.surfaceElevated.copy(alpha = 0.6f),
        contentColor = fg,
        border = BorderStroke(1.dp, colors.borderSubtle),
        modifier = modifier
            .heightIn(min = height)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    color = fg,
                    strokeWidth = 2.dp,
                    strokeCap = StrokeCap.Round,
                )
                Spacer(modifier = Modifier.width(8.dp))
            } else if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
            }
            Text(
                text = text,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Smooth segmented control with rounded track and elevated active pill. */
@Composable
fun <T> AppSegmentedControl(
    items: List<T>,
    selected: T,
    label: (T) -> String,
    onSelected: (T) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = AppTheme.colors
    val isDark = AppTheme.isDark
    val haptic = LocalHapticFeedback.current

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = colors.surfaceElevated,
        shape = AppShapes.secondaryButton,
        border = BorderStroke(1.dp, colors.borderSubtle.copy(alpha = 0.8f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items.forEach { item ->
                val isSelected = item == selected
                val bg by animateColorAsState(
                    targetValue = when {
                        isSelected && isDark -> colors.surfaceSelected
                        isSelected -> colors.surface
                        else -> Color.Transparent
                    },
                    animationSpec = tween(180),
                    label = "segBg",
                )
                val fg by animateColorAsState(
                    targetValue = when {
                        !enabled -> colors.textTertiary
                        isSelected && isDark -> colors.primary
                        isSelected -> colors.textPrimary
                        else -> colors.textSecondary
                    },
                    animationSpec = tween(180),
                    label = "segFg",
                )
                Surface(
                    onClick = {
                        if (!isSelected) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelected(item)
                        }
                    },
                    enabled = enabled,
                    color = bg,
                    shape = AppShapes.control,
                    border = if (isSelected) {
                        BorderStroke(
                            1.dp,
                            if (isDark) colors.primary.copy(alpha = 0.28f) else colors.borderSubtle,
                        )
                    } else {
                        null
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 40.dp),
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label(item),
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            ),
                            color = fg,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/** Smooth collapsible disclosure card for advanced settings and model notes. */
@Composable
fun AppExpandableSection(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    badgeText: String? = null,
    leadingIcon: ImageVector? = null,
    initiallyExpanded: Boolean = false,
    containerColor: Color = AppTheme.colors.surface,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = AppTheme.colors
    var expanded by rememberSaveable { mutableStateOf(initiallyExpanded) }
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(200),
        label = "expandChevron",
    )

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = AppShapes.card,
        color = containerColor,
        border = BorderStroke(1.dp, colors.borderSubtle),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(AppShapes.card)
                    .clickable { expanded = !expanded }
                    .heightIn(min = 56.dp)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (leadingIcon != null) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(AppShapes.control)
                            .background(colors.surfaceElevated),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = leadingIcon,
                            contentDescription = null,
                            tint = colors.textSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (!badgeText.isNullOrBlank()) {
                    ModelBadge(
                        text = badgeText,
                        containerColor = colors.surfaceElevated,
                        contentColor = colors.textSecondary,
                    )
                }
                Icon(
                    imageVector = StudioIcons.ChevronDown,
                    contentDescription = if (expanded) "Thu gọn" else "Mở rộng",
                    tint = colors.textSecondary,
                    modifier = Modifier
                        .size(20.dp)
                        .rotate(chevronRotation),
                )
            }
            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(animationSpec = tween(200)) + fadeIn(tween(160)),
                exit = shrinkVertically(animationSpec = tween(170)) + fadeOut(tween(120)),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    content = content,
                )
            }
        }
    }
}

/** Smooth pill-shaped linear progress bar (determinate or gentle indeterminate). */
@Composable
fun AppProgressBar(
    modifier: Modifier = Modifier,
    progress: Float? = null,
    height: Dp = 6.dp,
    fillColor: Color = AppTheme.colors.primary,
    trackColor: Color = AppTheme.colors.surfaceElevated,
) {
    val clamped = progress?.coerceIn(0f, 1f)
    if (clamped != null) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(height)
                .clip(AppShapes.badge)
                .background(trackColor),
        ) {
            if (clamped > 0.005f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(clamped)
                        .fillMaxHeight()
                        .clip(AppShapes.badge)
                        .background(fillColor),
                )
            }
        }
    } else {
        val transition = rememberInfiniteTransition(label = "indetProgress")
        val offset by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1200, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "indetPos",
        )
        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(height)
                .clip(AppShapes.badge)
                .background(trackColor),
        ) {
            Row(modifier = Modifier.fillMaxWidth().fillMaxHeight()) {
                val lead = (offset * 0.65f).coerceAtLeast(0.001f)
                val trail = (0.65f - lead).coerceAtLeast(0.001f)
                Spacer(modifier = Modifier.weight(lead))
                Box(
                    modifier = Modifier
                        .weight(0.35f)
                        .fillMaxHeight()
                        .clip(AppShapes.badge)
                        .background(fillColor),
                )
                Spacer(modifier = Modifier.weight(trail))
            }
        }
    }
}

/** Minimal metric tile with tabular numerals for benchmark & mAP readouts. */
@Composable
fun MetricCard(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: Color = AppTheme.colors.textPrimary,
) {
    val colors = AppTheme.colors
    Surface(
        modifier = modifier,
        color = colors.surfaceElevated,
        shape = AppShapes.secondaryButton,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontFeatureSettings = "tnum",
                ),
                color = valueColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Clean two-column key/value row with tabular numeric formatting. */
@Composable
fun AppKeyValueRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary,
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontWeight = FontWeight.Medium,
                fontFeatureSettings = "tnum",
            ),
            color = colors.textPrimary,
            textAlign = TextAlign.End,
        )
    }
}

/** Semantic callout for info, warning, and error messages. */
@Composable
fun AppCallout(
    body: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    title: String? = null,
    icon: ImageVector? = null,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = containerColor,
        shape = AppShapes.secondaryButton,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top,
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier
                        .padding(top = 1.dp)
                        .size(18.dp),
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                if (title != null) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = contentColor,
                    )
                }
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodySmall,
                    color = contentColor,
                )
            }
        }
    }
}

/** Convenience semantic error banner. */
@Composable
fun ErrorState(
    message: String,
    modifier: Modifier = Modifier,
    title: String = "Đã xảy ra lỗi",
) {
    val colors = AppTheme.colors
    AppCallout(
        title = title,
        body = message,
        containerColor = colors.errorContainer,
        contentColor = colors.onErrorContainer,
        icon = StudioIcons.AlertCircle,
        modifier = modifier,
    )
}
