package com.vian.agent.ui.voice

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import com.vian.agent.R
import com.vian.agent.ui.components.VianStatusDot
import com.vian.agent.ui.components.VianStatusTone
import com.vian.agent.ui.theme.VianSizing
import com.vian.agent.ui.theme.VianSpacing

/** 首页、输入栏与驾驶遮罩共享同一麦克风。正在聆听或播报时，按钮用于停止或打断。 */
@Composable
fun VoiceMicButton(
    phase: VoicePhase,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    targetSize: Dp = VianSizing.touchTarget,
    tonal: Boolean = false,
) {
    val actionLabel = stringResource(labelOf(phase))
    val colors = MaterialTheme.colorScheme
    val stop = phase == VoicePhase.LISTENING || phase == VoicePhase.SPEAKING
    val activeHalo = stop && enabled
    val background = when {
        !enabled -> colors.surfaceVariant
        tonal && !stop -> colors.primaryContainer
        else -> colors.primary
    }
    val ink = when {
        !enabled -> colors.onSurfaceVariant
        tonal && !stop -> colors.primary
        else -> colors.onPrimary
    }
    Box(
        modifier = modifier
            .size(targetSize)
            .clip(CircleShape)
            .background(if (activeHalo) colors.primary.copy(alpha = 0.14f) else background)
            .border(
                width = VianSizing.hairline,
                color = if (activeHalo) colors.primary.copy(alpha = 0.28f) else Color.Transparent,
                shape = CircleShape,
            )
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = actionLabel },
        contentAlignment = Alignment.Center,
    ) {
        if (activeHalo) {
            Box(
                modifier = Modifier
                    .size(targetSize * 0.80f)
                    .clip(CircleShape)
                    .background(background),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(Modifier.size(targetSize * 0.40f)) {
                    val s = size.minDimension
                    drawRoundRect(
                        color = ink,
                        topLeft = Offset(s * 0.18f, s * 0.18f),
                        size = Size(s * 0.64f, s * 0.64f),
                        cornerRadius = CornerRadius(s * 0.12f),
                    )
                }
            }
        } else {
            Canvas(Modifier.size(targetSize * 0.44f)) {
                val s = size.minDimension
                val stroke = Stroke(width = s * 0.075f, cap = StrokeCap.Round)
                drawRoundRect(
                    color = ink,
                    topLeft = Offset(s * 0.34f, s * 0.06f),
                    size = Size(s * 0.32f, s * 0.52f),
                    cornerRadius = CornerRadius(s * 0.16f),
                    style = stroke,
                )
                drawArc(
                    color = ink, startAngle = 0f, sweepAngle = 180f, useCenter = false,
                    topLeft = Offset(s * 0.18f, s * 0.12f),
                    size = Size(s * 0.64f, s * 0.64f),
                    style = stroke,
                )
                drawLine(ink, Offset(s * 0.5f, s * 0.76f), Offset(s * 0.5f, s * 0.94f), stroke.width, StrokeCap.Round)
                drawLine(ink, Offset(s * 0.37f, s * 0.94f), Offset(s * 0.63f, s * 0.94f), stroke.width, StrokeCap.Round)
            }
        }
    }
}

/** 识别中只在这里显示临时结果，键盘草稿保持独立。空闲且无提示时不占空间。 */
@Composable
fun VoiceStatusLine(state: VoiceUiState, modifier: Modifier = Modifier) {
    val text = when {
        state.phase == VoicePhase.LISTENING && state.partial.isNotBlank() -> state.partial
        state.phase != VoicePhase.IDLE -> stringResource(labelOf(state.phase))
        state.noticeRes != null && state.noticeArg != null -> stringResource(state.noticeRes, state.noticeArg)
        state.noticeRes != null -> stringResource(state.noticeRes)
        !state.usable && state.blockedReasonRes != null -> stringResource(state.blockedReasonRes)
        else -> return
    }
    val tone = when (state.phase) {
        VoicePhase.LISTENING -> VianStatusTone.SUCCESS
        VoicePhase.THINKING, VoicePhase.SPEAKING -> VianStatusTone.INFO
        VoicePhase.WAITING, VoicePhase.IDLE -> VianStatusTone.NEUTRAL
    }
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(VianSpacing.sm),
    ) {
        VianStatusDot(tone)
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = if (state.phase == VoicePhase.LISTENING) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun labelOf(phase: VoicePhase): Int = when (phase) {
    VoicePhase.IDLE -> R.string.voice_action_listen
    VoicePhase.WAITING -> R.string.voice_action_waiting
    VoicePhase.LISTENING -> R.string.voice_action_listening
    VoicePhase.THINKING -> R.string.voice_action_thinking
    VoicePhase.SPEAKING -> R.string.voice_action_speaking
}
