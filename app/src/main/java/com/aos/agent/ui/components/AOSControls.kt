package com.aos.agent.ui.components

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
import com.aos.agent.ui.theme.AOSSizing
import com.aos.agent.ui.theme.AOSSpacing
import com.aos.agent.ui.theme.AOSTheme

/**
 * 共享交互控件：实色主钮、发丝描边次钮、语义徽章与现代分段开关。
 * 常规触控目标不低于 72dp，按压反馈 0.97 / 100ms。
 */

private const val PRESS_SCALE = 0.97f
private const val PRESS_DURATION_MS = 100

private val controlShape = RoundedCornerShape(AOSSizing.controlCorner)

/** 主按钮：实色强调 + 反白字；禁用退为浅灰容器以保证座舱可读性。 */
@Composable
fun AOSPrimaryButton(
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
            .heightIn(min = AOSSizing.touchTarget)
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
            .padding(horizontal = AOSSpacing.xl, vertical = AOSSpacing.md),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = if (enabled) MaterialTheme.colorScheme.onPrimary else AOSTheme.textTertiary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 次按钮：纯色承载面 + 发丝描边。 */
@Composable
fun AOSSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    height: Dp = AOSSizing.touchTarget,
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
                width = AOSSizing.borderWidth,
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
            .padding(horizontal = AOSSpacing.lg, vertical = AOSSpacing.md),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else AOSTheme.textTertiary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 状态标签语义。 */
enum class AOSStatusTone { SUCCESS, WARNING, ERROR, INFO, NEUTRAL }

@Composable
fun AOSStatusBadge(
    text: String,
    tone: AOSStatusTone,
    modifier: Modifier = Modifier,
) {
    val extended = AOSTheme
    val background: Color
    val foreground: Color
    when (tone) {
        AOSStatusTone.SUCCESS -> {
            background = extended.successSurface
            foreground = extended.statusSuccess
        }
        AOSStatusTone.WARNING -> {
            background = extended.warningSurface
            foreground = extended.statusWarning
        }
        AOSStatusTone.ERROR -> {
            background = extended.errorSurface
            foreground = extended.statusError
        }
        AOSStatusTone.INFO -> {
            background = extended.infoSurface
            foreground = MaterialTheme.colorScheme.primary
        }
        AOSStatusTone.NEUTRAL -> {
            background = MaterialTheme.colorScheme.surfaceVariant
            foreground = MaterialTheme.colorScheme.onSurfaceVariant
        }
    }

    Row(
        modifier = modifier
            .heightIn(min = AOSSizing.badgeHeight)
            .clip(CircleShape)
            .background(background)
            .padding(horizontal = AOSSizing.badgePadding, vertical = AOSSizing.badgeVPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AOSSpacing.sm),
    ) {
        Box(
            Modifier.size(AOSSizing.dotSize).clip(CircleShape).background(foreground),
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
fun AOSStatusDot(tone: AOSStatusTone, modifier: Modifier = Modifier) {
    val extended = AOSTheme
    val color = when (tone) {
        AOSStatusTone.SUCCESS -> extended.statusSuccess
        AOSStatusTone.WARNING -> extended.statusWarning
        AOSStatusTone.ERROR -> extended.statusError
        AOSStatusTone.INFO -> MaterialTheme.colorScheme.primary
        AOSStatusTone.NEUTRAL -> extended.textTertiary
    }
    Box(
        modifier = modifier.size(AOSSizing.statusHalo).clip(CircleShape).background(color.copy(alpha = 0.18f)),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(AOSSizing.dotSize).clip(CircleShape).background(color))
    }
}

/**
 * 现代双态分段开关：用于主题（日间 / 夜间）与语言（中文 / English）。
 * 整条作为单一可点击切换控件，禁用时保留可读状态与原因说明。
 */
@Composable
fun AOSLanguageSwitch(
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

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(AOSSpacing.sm)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .scale(scale)
                .heightIn(min = AOSSizing.touchTarget)
                .clip(controlShape)
                .background(colors.surfaceContainer)
                .border(AOSSizing.hairline, colors.outlineVariant, controlShape)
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
                        width = AOSSizing.hairline,
                        color = if (enabled) colors.outlineVariant else Color.Transparent,
                        shape = innerShape,
                    )
                    .padding(horizontal = AOSSpacing.md),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = currentLabel,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = if (enabled) colors.primary else AOSTheme.textTertiary,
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
                        .padding(horizontal = AOSSpacing.md),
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
            disabledLabel?.let { AOSStatusBadge(text = it, tone = AOSStatusTone.NEUTRAL) }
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
