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
import androidx.compose.ui.graphics.Color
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
 * 共享交互控件：实色主钮、发丝描边次钮、语义徽章与现代分段开关。
 * 常规触控目标不低于 72dp，按压反馈 0.97 / 100ms。
 */

private const val PRESS_SCALE = 0.97f
private const val PRESS_DURATION_MS = 100

private val controlShape = RoundedCornerShape(VianSizing.controlCorner)

/** 主按钮：实色强调 + 反白字；禁用退为浅灰容器以保证座舱可读性。 */
@Composable
fun VianPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) PRESS_SCALE else 1f,
        animationSpec = tween(PRESS_DURATION_MS),
        label = "primaryPress",
    )
    Box(
        modifier = modifier
            .scale(scale)
            .heightIn(min = VianSizing.touchTarget)
            .clip(controlShape)
            .background(
                if (enabled) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.surfaceVariant,
            )
            .clickable(
                enabled = enabled,
                role = Role.Button,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = VianSpacing.xl, vertical = VianSpacing.md),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = if (enabled) MaterialTheme.colorScheme.onPrimary else VianTheme.textTertiary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 次按钮：纯色承载面 + 发丝描边。 */
@Composable
fun VianSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    height: Dp = VianSizing.touchTarget,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) PRESS_SCALE else 1f,
        animationSpec = tween(PRESS_DURATION_MS),
        label = "secondaryPress",
    )
    Box(
        modifier = modifier
            .scale(scale)
            .heightIn(min = height)
            .clip(controlShape)
            .background(MaterialTheme.colorScheme.surface)
            .border(
                width = VianSizing.borderWidth,
                color = if (enabled) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.outlineVariant,
                shape = controlShape,
            )
            .clickable(
                enabled = enabled,
                role = Role.Button,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = VianSpacing.lg, vertical = VianSpacing.md),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else VianTheme.textTertiary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 状态标签语义。 */
enum class VianStatusTone { SUCCESS, WARNING, ERROR, INFO, NEUTRAL }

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
            background = extended.infoSurface
            foreground = MaterialTheme.colorScheme.primary
        }
        VianStatusTone.NEUTRAL -> {
            background = MaterialTheme.colorScheme.surfaceVariant
            foreground = MaterialTheme.colorScheme.onSurfaceVariant
        }
    }

    Row(
        modifier = modifier
            .heightIn(min = VianSizing.badgeHeight)
            .clip(CircleShape)
            .background(background)
            .padding(horizontal = VianSizing.badgePadding, vertical = VianSizing.badgeVPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(VianSpacing.sm),
    ) {
        Box(
            Modifier.size(VianSizing.dotSize).clip(CircleShape).background(foreground),
        )
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
            color = foreground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 状态灯：语义色圆点 + 微光晕。 */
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
        modifier = modifier.size(VianSizing.statusHalo).clip(CircleShape).background(color.copy(alpha = 0.18f)),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(VianSizing.dotSize).clip(CircleShape).background(color))
    }
}

/**
 * 现代双态分段开关：用于主题（日间 / 夜间）与语言（中文 / English）。
 * 整条作为单一可点击切换控件，禁用时保留可读状态与原因说明。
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
    val innerShape = RoundedCornerShape(12.dp)
    val colors = MaterialTheme.colorScheme

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(VianSpacing.sm)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .scale(scale)
                .heightIn(min = VianSizing.touchTarget)
                .clip(controlShape)
                .background(colors.surfaceContainer)
                .border(VianSizing.hairline, colors.outlineVariant, controlShape)
                .clickable(
                    enabled = enabled,
                    role = Role.Button,
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = onToggle,
                )
                .semantics { contentDescription = descriptionText }
                .padding(6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 58.dp)
                    .clip(innerShape)
                    .background(if (enabled) colors.surface else colors.surfaceVariant)
                    .border(
                        width = VianSizing.hairline,
                        color = if (enabled) colors.outlineVariant else Color.Transparent,
                        shape = innerShape,
                    )
                    .padding(horizontal = VianSpacing.md),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = currentLabel,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = if (enabled) colors.primary else VianTheme.textTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (enabled) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 58.dp)
                        .clip(innerShape)
                        .padding(horizontal = VianSpacing.md),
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
