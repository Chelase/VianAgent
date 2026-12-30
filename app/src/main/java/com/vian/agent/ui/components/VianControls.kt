package com.vian.agent.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vian.agent.ui.theme.VianSizing
import com.vian.agent.ui.theme.VianSpacing
import com.vian.agent.ui.theme.VianTheme

/**
 * Vian Mira 蓝白原生交互控件：
 * 14dp 几何倒角、鲜明皇室蓝强调、冷雾蓝下沉轨道、>=72dp 车规触控目标与 0.97 / 90ms 实体按压回弹。
 */

private const val PRESS_SCALE = 0.97f
private const val PRESS_DURATION_MS = 90

private val controlShape = RoundedCornerShape(VianSizing.controlCorner)

/** 座舱动作按钮视觉语义。 */
enum class CockpitButtonStyle {
    /** Mira 皇室蓝渐变实色主触发按钮。 */
    PRIMARY,
    /** 纯白/深蓝精工次按钮（雾钴蓝边框与蓝调图标）。 */
    SECONDARY,
    /** 冷雾浅蓝下沉槽内轻按钮。 */
    SUBTLE,
    /** 琥珀警告/配置提示按钮。 */
    AMBER,
    /** 危险/急停/挂断按钮。 */
    DANGER,
}

/**
 * 车规精工动作按钮：统一支持图标、尾部状态内容与五种座舱语义样式。
 */
@Composable
fun CockpitActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: CockpitButtonStyle = CockpitButtonStyle.SECONDARY,
    enabled: Boolean = true,
    minHeight: Dp = VianSizing.touchTarget,
    leadingIcon: (@Composable (Color) -> Unit)? = null,
    trailingContent: (@Composable (Color) -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val extended = VianTheme
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) PRESS_SCALE else 1f,
        animationSpec = tween(PRESS_DURATION_MS),
        label = "cockpitBtnScale",
    )

    val contentColor = if (!enabled) {
        extended.textTertiary
    } else {
        when (style) {
            CockpitButtonStyle.PRIMARY -> colors.onPrimary
            CockpitButtonStyle.SECONDARY -> colors.onSurface
            CockpitButtonStyle.SUBTLE -> colors.primary
            CockpitButtonStyle.AMBER -> extended.amberAccent
            CockpitButtonStyle.DANGER -> extended.statusError
        }
    }
    val iconColor = if (!enabled) {
        extended.textTertiary
    } else if (style == CockpitButtonStyle.SECONDARY) {
        colors.primary
    } else {
        contentColor
    }

    val fillBrush = if (!enabled) {
        Brush.verticalGradient(listOf(extended.wellBackground, extended.wellBackground))
    } else {
        when (style) {
            CockpitButtonStyle.PRIMARY -> Brush.verticalGradient(
                listOf(
                    lerp(colors.primary, colors.secondary, if (extended.isDark) 0.20f else 0.14f),
                    lerp(colors.primary, colors.onPrimaryContainer, if (extended.isDark) 0.0f else 0.12f),
                ),
            )
            CockpitButtonStyle.SECONDARY -> Brush.verticalGradient(
                listOf(
                    extended.panelElevated,
                    lerp(extended.panelElevated, colors.primaryContainer, if (extended.isDark) 0.10f else 0.22f),
                ),
            )
            CockpitButtonStyle.SUBTLE -> Brush.verticalGradient(
                listOf(colors.primaryContainer.copy(alpha = 0.72f), extended.wellBackground),
            )
            CockpitButtonStyle.AMBER -> Brush.verticalGradient(
                listOf(
                    lerp(extended.amberSurface, extended.amberAccent, 0.10f),
                    extended.amberSurface,
                ),
            )
            CockpitButtonStyle.DANGER -> Brush.verticalGradient(
                listOf(
                    lerp(extended.errorSurface, extended.statusError, 0.10f),
                    extended.errorSurface,
                ),
            )
        }
    }

    val borderBrush = if (!enabled) {
        Brush.verticalGradient(listOf(colors.outlineVariant, colors.outlineVariant))
    } else {
        when (style) {
            CockpitButtonStyle.PRIMARY -> Brush.verticalGradient(
                listOf(Color.White.copy(alpha = 0.36f), colors.primary),
            )
            CockpitButtonStyle.SECONDARY -> Brush.verticalGradient(
                listOf(colors.primary.copy(alpha = if (extended.isDark) 0.34f else 0.28f), colors.outline),
            )
            CockpitButtonStyle.SUBTLE -> Brush.verticalGradient(
                listOf(colors.primary.copy(alpha = 0.24f), colors.outlineVariant),
            )
            CockpitButtonStyle.AMBER -> Brush.verticalGradient(
                listOf(extended.amberAccent.copy(alpha = 0.72f), extended.amberAccent.copy(alpha = 0.38f)),
            )
            CockpitButtonStyle.DANGER -> Brush.verticalGradient(
                listOf(extended.statusError.copy(alpha = 0.70f), extended.statusError.copy(alpha = 0.36f)),
            )
        }
    }

    Row(
        modifier = modifier
            .scale(scale)
            .heightIn(min = minHeight)
            .clip(controlShape)
            .background(fillBrush)
            .border(VianSizing.borderWidth, borderBrush, controlShape)
            .clickable(
                enabled = enabled,
                role = Role.Button,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = VianSpacing.lg, vertical = VianSpacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(VianSpacing.sm, Alignment.CenterHorizontally),
    ) {
        if (leadingIcon != null) {
            leadingIcon(iconColor)
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (trailingContent != null) {
            trailingContent(iconColor)
        }
    }
}

/** 主按钮：Mira 蔚蓝渐变实色主触发钮（保留签名兼容所有既有调用）。 */
@Composable
fun VianPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    CockpitActionButton(
        text = text,
        onClick = onClick,
        modifier = modifier,
        style = CockpitButtonStyle.PRIMARY,
        enabled = enabled,
        minHeight = VianSizing.touchTarget,
    )
}

/** 次按钮：纯白/深蓝雾钴蓝描边次按钮（保留签名兼容所有既有调用）。 */
@Composable
fun VianSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    height: Dp = VianSizing.touchTarget,
) {
    CockpitActionButton(
        text = text,
        onClick = onClick,
        modifier = modifier,
        style = CockpitButtonStyle.SECONDARY,
        enabled = enabled,
        minHeight = height,
    )
}

/**
 * Mira 风格分段选择器：冷雾浅蓝下沉轨道 + 鲜明皇室蔚蓝实色选中滑块 + 纯白高亮字。
 * 适用于主题（蓝白日间 / 深蓝夜航）、语言、模式与预设切换。
 */
@Composable
fun <T> CockpitSegmentedSelector(
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    label: (T) -> String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    minHeight: Dp = VianSizing.touchTarget,
) {
    val colors = MaterialTheme.colorScheme
    val extended = VianTheme
    val innerShape = RoundedCornerShape(10.dp)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = minHeight)
            .cockpitSurface(tone = CockpitSurfaceTone.WELL, cornerRadius = VianSizing.controlCorner)
            .selectableGroup()
            .padding(5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        options.forEach { option ->
            val isSelected = option == selected
            val interactionSource = remember { MutableInteractionSource() }
            val pressed by interactionSource.collectIsPressedAsState()
            val scale by animateFloatAsState(
                targetValue = if (pressed && enabled) 0.98f else 1f,
                animationSpec = tween(PRESS_DURATION_MS),
                label = "segmentScale",
            )
            val activeBg = Brush.verticalGradient(
                listOf(
                    lerp(colors.primary, colors.secondary, if (extended.isDark) 0.22f else 0.14f),
                    colors.primary,
                ),
            )
            val activeBorder = Brush.verticalGradient(
                listOf(Color.White.copy(alpha = 0.34f), colors.primary),
            )

            Box(
                modifier = Modifier
                    .weight(1f)
                    .scale(scale)
                    .heightIn(min = (minHeight - 10.dp).coerceAtLeast(56.dp))
                    .clip(innerShape)
                    .then(
                        if (isSelected && enabled) {
                            Modifier
                                .background(activeBg)
                                .border(VianSizing.hairline, activeBorder, innerShape)
                        } else if (isSelected) {
                            Modifier.background(extended.panelBackground)
                        } else {
                            Modifier
                        },
                    )
                    .selectable(
                        selected = isSelected,
                        enabled = enabled,
                        role = Role.Tab,
                        interactionSource = interactionSource,
                        indication = null,
                        onClick = { if (!isSelected) onSelect(option) },
                    )
                    .padding(horizontal = VianSpacing.md, vertical = VianSpacing.sm),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label(option),
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                    ),
                    color = when {
                        !enabled -> extended.textTertiary
                        isSelected -> colors.onPrimary
                        else -> colors.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** 状态标签语义。 */
enum class VianStatusTone { SUCCESS, WARNING, ERROR, INFO, NEUTRAL }

/** 车规精工状态铭牌：10dp 倒角 + 语义微边框 + 状态光点。 */
@Composable
fun VianStatusBadge(
    text: String,
    tone: VianStatusTone,
    modifier: Modifier = Modifier,
) {
    val extended = VianTheme
    val background: Color
    val foreground: Color
    when (tone) {
        VianStatusTone.SUCCESS -> {
            background = extended.successSurface
            foreground = extended.statusSuccess
        }
        VianStatusTone.WARNING -> {
            background = extended.warningSurface
            foreground = extended.statusWarning
        }
        VianStatusTone.ERROR -> {
            background = extended.errorSurface
            foreground = extended.statusError
        }
        VianStatusTone.INFO -> {
            background = MaterialTheme.colorScheme.primaryContainer
            foreground = extended.statusInfo
        }
        VianStatusTone.NEUTRAL -> {
            background = extended.wellBackground
            foreground = MaterialTheme.colorScheme.onSurfaceVariant
        }
    }

    val badgeShape = RoundedCornerShape(VianSizing.badgeCorner)
    val borderColor = if (tone == VianStatusTone.NEUTRAL) {
        MaterialTheme.colorScheme.outlineVariant
    } else {
        foreground.copy(alpha = 0.28f)
    }

    Row(
        modifier = modifier
            .heightIn(min = VianSizing.badgeHeight)
            .clip(badgeShape)
            .background(background)
            .border(VianSizing.hairline, borderColor, badgeShape)
            .padding(horizontal = VianSizing.badgePadding, vertical = VianSizing.badgeVPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(VianSpacing.sm),
    ) {
        Box(
            Modifier.size(VianSizing.dotSize).clip(CircleShape).background(foreground),
        )
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = foreground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 状态灯：语义色圆点 + 光学微晕。 */
@Composable
fun VianStatusDot(tone: VianStatusTone, modifier: Modifier = Modifier) {
    val extended = VianTheme
    val color = when (tone) {
        VianStatusTone.SUCCESS -> extended.statusSuccess
        VianStatusTone.WARNING -> extended.statusWarning
        VianStatusTone.ERROR -> extended.statusError
        VianStatusTone.INFO -> MaterialTheme.colorScheme.primary
        VianStatusTone.NEUTRAL -> extended.textTertiary
    }
    Box(
        modifier = modifier.size(VianSizing.statusHalo).clip(CircleShape).background(color.copy(alpha = 0.20f)),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(VianSizing.dotSize).clip(CircleShape).background(color))
    }
}

/**
 * 双态实体拨片切换器：用于语言（中文 / English）等双态偏好切换。
 * 保留既有签名，采用 Mira 冷雾蓝轨道 + 皇室蓝高亮滑块。
 */
@Composable
fun VianLanguageSwitch(
    currentLabel: String,
    targetLabel: String,
    description: String,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    disabledLabel: String? = null,
    disabledReason: String? = null,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) PRESS_SCALE else 1f,
        animationSpec = tween(PRESS_DURATION_MS),
        label = "segmentedSwitchScale",
    )
    val descriptionText = if (enabled) description else (disabledReason ?: description)
    val innerShape = RoundedCornerShape(10.dp)
    val colors = MaterialTheme.colorScheme
    val extended = VianTheme
    val activeBg = Brush.verticalGradient(
        listOf(
            lerp(colors.primary, colors.secondary, if (extended.isDark) 0.22f else 0.14f),
            colors.primary,
        ),
    )

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(VianSpacing.sm)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .scale(scale)
                .heightIn(min = VianSizing.touchTarget)
                .cockpitSurface(tone = CockpitSurfaceTone.WELL, cornerRadius = VianSizing.controlCorner)
                .clickable(
                    enabled = enabled,
                    role = Role.Button,
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = onToggle,
                )
                .semantics { contentDescription = descriptionText }
                .padding(5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 60.dp)
                    .clip(innerShape)
                    .then(
                        if (enabled) {
                            Modifier
                                .background(activeBg)
                                .border(
                                    width = VianSizing.hairline,
                                    brush = Brush.verticalGradient(
                                        listOf(Color.White.copy(alpha = 0.34f), colors.primary),
                                    ),
                                    shape = innerShape,
                                )
                        } else {
                            Modifier.background(extended.panelBackground)
                        },
                    )
                    .padding(horizontal = VianSpacing.md, vertical = VianSpacing.sm),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = currentLabel,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = if (enabled) colors.onPrimary else extended.textTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (enabled) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 60.dp)
                        .clip(innerShape)
                        .padding(horizontal = VianSpacing.md, vertical = VianSpacing.sm),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = targetLabel,
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (!enabled) {
            disabledLabel?.let { VianStatusBadge(text = it, tone = VianStatusTone.NEUTRAL) }
            disabledReason?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
    }
}
