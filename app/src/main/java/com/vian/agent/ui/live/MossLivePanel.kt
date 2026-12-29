package com.vian.agent.ui.live

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vian.agent.core.moss.MossLiveUiState
import com.vian.agent.core.moss.MossSessionPhase
import com.vian.agent.core.skydive.SkydiveHudState
import com.vian.agent.core.skydive.SkydivePhase
import com.vian.agent.ui.components.VianPrimaryButton
import com.vian.agent.ui.components.VianRowDivider
import com.vian.agent.ui.components.VianSecondaryButton
import com.vian.agent.ui.components.VianStatusBadge
import com.vian.agent.ui.components.VianStatusTone
import com.vian.agent.ui.theme.VianDataText
import com.vian.agent.ui.theme.VianSizing
import com.vian.agent.ui.theme.VianSpacing
import com.vian.agent.ui.theme.VianTheme
import kotlin.math.max

/**
 * 首页与对话页共用的 MOSS-Live 全双工实时语音状态条。
 *
 * 严格遵循 Vian「窑瓷」语义色体系与 ≥72dp 车机触控目标要求，所有图标采用轻量化 Canvas 绘制。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MossLiveStatusStrip(
    mossState: MossLiveUiState,
    configured: Boolean,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onToggleMute: () -> Unit,
    onInterrupt: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val extended = VianTheme
    val cardShape = RoundedCornerShape(VianSizing.cardCorner)

    val borderColor = when {
        mossState.phase == MossSessionPhase.ERROR -> extended.statusError.copy(alpha = 0.55f)
        mossState.isAssistantSpeaking -> extended.statusSuccess.copy(alpha = 0.55f)
        mossState.isSessionActive -> colors.primary.copy(alpha = 0.45f)
        else -> colors.outlineVariant
    }

    val (phaseLabel, phaseTone) = mossPhaseMeta(mossState, configured)
    val orbColor = when {
        mossState.phase == MossSessionPhase.ERROR -> extended.statusError
        mossState.isAssistantSpeaking -> extended.statusSuccess
        mossState.isMuted || mossState.isSuspendedByFocus ||
            mossState.phase == MossSessionPhase.CONNECTING ||
            mossState.phase == MossSessionPhase.RECONNECTING ||
            mossState.phase == MossSessionPhase.PAUSED -> extended.statusWarning
        mossState.isSessionActive -> colors.primary
        else -> extended.textTertiary
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(colors.surface)
            .border(VianSizing.hairline, borderColor, cardShape)
            .padding(VianSizing.cardPadding),
        verticalArrangement = Arrangement.spacedBy(VianSpacing.md),
    ) {
        // 顶部：实时语音光球 + 标题与阶段徽章
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(VianSpacing.md),
        ) {
            MossVoiceOrb(
                color = orbColor,
                level = max(mossState.inputLevel, mossState.outputLevel),
                active = mossState.isSessionActive,
                muted = mossState.isMuted,
                speaking = mossState.isAssistantSpeaking,
                size = 56.dp,
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(VianSpacing.xs),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(VianSpacing.sm),
                ) {
                    Text(
                        text = "MOSS 实时语音",
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    VianStatusBadge(text = phaseLabel, tone = phaseTone)
                }

                val subtitleText = when {
                    !mossState.errorMessage.isNullOrBlank() -> mossState.errorMessage
                    !mossState.activeToolName.isNullOrBlank() -> "正在调用工具：${mossState.activeToolName}"
                    mossState.statusMessage.isNotBlank() -> mossState.statusMessage
                    !configured -> "尚未配置 MOSS-Live API Key，点击前往设置后即可开启全双工实时对话"
                    mossState.isSessionActive -> "全双工实时通道运行中，支持随时插话打断与后台控车"
                    else -> "已就绪，点击开启全双工实时语音"
                }
                val subtitleColor = when {
                    !mossState.errorMessage.isNullOrBlank() -> extended.statusError
                    !mossState.activeToolName.isNullOrBlank() -> colors.primary
                    else -> colors.onSurfaceVariant
                }
                Text(
                    text = subtitleText,
                    style = MaterialTheme.typography.bodySmall,
                    color = subtitleColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // 流式转写实时字幕框
        val hasLiveUser = mossState.liveUserTranscript.isNotBlank()
        val hasLiveAssistant = mossState.liveAssistantTranscript.isNotBlank()
        if (hasLiveUser || hasLiveAssistant) {
            val transcriptShape = RoundedCornerShape(VianSizing.controlCorner)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(transcriptShape)
                    .background(colors.surfaceContainer)
                    .border(VianSizing.hairline, colors.outlineVariant, transcriptShape)
                    .padding(VianSpacing.md),
                verticalArrangement = Arrangement.spacedBy(VianSpacing.xs),
            ) {
                if (hasLiveUser) {
                    Text(
                        text = "我：${mossState.liveUserTranscript.trim()}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (hasLiveAssistant) {
                    Text(
                        text = "维安：${mossState.liveAssistantTranscript.trim()}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.primary,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        // 触控操作区（全部 >= 72dp）
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(VianSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(VianSpacing.sm),
        ) {
            if (!configured) {
                VianPrimaryButton(
                    text = "前往配置 MOSS-Live",
                    onClick = onOpenSettings,
                )
            } else if (!mossState.isSessionActive) {
                VianPrimaryButton(
                    text = "开启实时语音",
                    onClick = onConnect,
                )
                VianSecondaryButton(
                    text = "语音设置",
                    onClick = onOpenSettings,
                )
            } else {
                val canToggleMute = mossState.phase == MossSessionPhase.READY ||
                    mossState.phase == MossSessionPhase.PAUSED
                LiveActionButton(
                    text = if (mossState.isMuted) "已静音 · 点此开麦" else "静音",
                    onClick = onToggleMute,
                    enabled = canToggleMute,
                    containerColor = if (mossState.isMuted) extended.warningSurface else colors.surface,
                    contentColor = if (mossState.isMuted) extended.statusWarning else colors.onSurface,
                    borderColor = if (mossState.isMuted) extended.statusWarning else colors.outline,
                    leadingIcon = { tint ->
                        if (mossState.isMuted) {
                            LiveIcons.MicOff(tint = tint, size = 22.dp)
                        } else {
                            LiveIcons.Mic(tint = tint, size = 22.dp)
                        }
                    },
                )

                if (mossState.isAssistantSpeaking) {
                    LiveActionButton(
                        text = "打断播报",
                        onClick = onInterrupt,
                        containerColor = colors.primaryContainer,
                        contentColor = colors.onPrimaryContainer,
                        borderColor = colors.primary.copy(alpha = 0.45f),
                        leadingIcon = { tint ->
                            LiveIcons.StopSquare(tint = tint, size = 18.dp)
                        },
                    )
                }

                LiveActionButton(
                    text = "挂断",
                    onClick = onDisconnect,
                    containerColor = extended.errorSurface,
                    contentColor = extended.statusError,
                    borderColor = extended.statusError.copy(alpha = 0.55f),
                    leadingIcon = { tint ->
                        LiveIcons.CloseCross(tint = tint, size = 18.dp)
                    },
                )
            }
        }
    }
}

/**
 * 应用内 Car Skydive 进度横幅与敏感操作触控确认卡片。
 *
 * 既作为应用内实时控车仪表板，也在未授予悬浮窗权限时充当完整的触控确认与急停降级界面。
 * 当处于空闲且无待确认项或错误时自动不占空间。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SkydiveInAppBanner(
    hudState: SkydiveHudState,
    onStop: () -> Unit,
    onConfirm: (String, Boolean) -> Unit,
    onSteer: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    if (hudState.phase == SkydivePhase.IDLE &&
        hudState.pendingConfirm == null &&
        hudState.lastError.isNullOrBlank()
    ) {
        return
    }

    val colors = MaterialTheme.colorScheme
    val extended = VianTheme
    val cardShape = RoundedCornerShape(VianSizing.cardCorner)

    var showSteerInput by remember(hudState.taskId) { mutableStateOf(false) }
    var steerDraft by remember(hudState.taskId) { mutableStateOf("") }

    val (phaseLabel, phaseTone) = skydivePhaseMeta(hudState.phase)
    val borderColor = when {
        hudState.pendingConfirm != null -> extended.statusWarning
        hudState.phase == SkydivePhase.FAILED -> extended.statusError
        hudState.phase == SkydivePhase.COMPLETED -> extended.statusSuccess.copy(alpha = 0.60f)
        hudState.phase.isActive -> colors.primary.copy(alpha = 0.60f)
        else -> colors.outlineVariant
    }

    val iconTint = when {
        hudState.pendingConfirm != null -> extended.statusWarning
        hudState.phase == SkydivePhase.FAILED -> extended.statusError
        hudState.phase == SkydivePhase.COMPLETED -> extended.statusSuccess
        hudState.phase.isActive -> colors.primary
        else -> colors.onSurfaceVariant
    }
    val iconSurface = when {
        hudState.pendingConfirm != null -> extended.warningSurface
        hudState.phase == SkydivePhase.FAILED -> extended.errorSurface
        hudState.phase == SkydivePhase.COMPLETED -> extended.successSurface
        hudState.phase.isActive -> colors.primaryContainer
        else -> colors.surfaceVariant
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(colors.surface)
            .border(VianSizing.hairline, borderColor, cardShape)
            .padding(VianSizing.cardPadding),
        verticalArrangement = Arrangement.spacedBy(VianSpacing.md),
    ) {
        // 顶部状态头
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(VianSpacing.md),
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(iconSurface),
                contentAlignment = Alignment.Center,
            ) {
                LiveIcons.Reticle(tint = iconTint, size = 26.dp)
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(VianSpacing.xs),
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(VianSpacing.sm),
                    verticalArrangement = Arrangement.spacedBy(VianSpacing.xs),
                ) {
                    Text(
                        text = "Car Skydive 控车",
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    VianStatusBadge(text = phaseLabel, tone = phaseTone)
                    if (hudState.currentStep > 0 && hudState.maxSteps > 0) {
                        VianStatusBadge(
                            text = "第 ${hudState.currentStep}/${hudState.maxSteps} 步",
                            tone = VianStatusTone.INFO,
                        )
                    }
                    if (hudState.backendLabel.isNotBlank()) {
                        VianStatusBadge(
                            text = hudState.backendLabel,
                            tone = VianStatusTone.NEUTRAL,
                        )
                    }
                }

                if (hudState.goal.isNotBlank()) {
                    Text(
                        text = "目标：${hudState.goal}",
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                val statusBody = hudState.statusText.ifBlank { hudState.lastError.orEmpty() }
                if (statusBody.isNotBlank()) {
                    Text(
                        text = statusBody,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (hudState.phase == SkydivePhase.FAILED) extended.statusError
                        else colors.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        // 执行进度条
        if (hudState.phase.isActive && hudState.maxSteps > 0) {
            val targetProgress = (hudState.currentStep.toFloat() / hudState.maxSteps.toFloat())
                .coerceIn(0.06f, 1f)
            val animatedProgress by animateFloatAsState(
                targetValue = targetProgress,
                animationSpec = tween(durationMillis = 240),
                label = "skydiveProgress",
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(CircleShape)
                    .background(colors.surfaceContainer),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(animatedProgress)
                        .height(6.dp)
                        .clip(CircleShape)
                        .background(
                            if (hudState.pendingConfirm != null) extended.statusWarning
                            else colors.primary,
                        ),
                )
            }
        }

        // 敏感操作触控确认卡（仅允许触屏手动点击，绝不接受语音直接放行）
        val confirm = hudState.pendingConfirm
        if (confirm != null) {
            val confirmShape = RoundedCornerShape(VianSizing.controlCorner)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(confirmShape)
                    .background(extended.warningSurface)
                    .border(1.5.dp, extended.statusWarning, confirmShape)
                    .padding(VianSpacing.md),
                verticalArrangement = Arrangement.spacedBy(VianSpacing.sm),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(VianSpacing.sm),
                ) {
                    LiveIcons.WarningTriangle(tint = extended.statusWarning, size = 22.dp)
                    Text(
                        text = "敏感操作确认（需手动点击，不支持语音放行）",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = extended.statusWarning,
                    )
                }
                Text(
                    text = confirm.actionSummary.ifBlank { "确认是否继续执行敏感操作" },
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.onSurface,
                )
                if (confirm.reason.isNotBlank()) {
                    Text(
                        text = confirm.reason,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(VianSpacing.md),
                ) {
                    VianSecondaryButton(
                        text = "取消",
                        onClick = { onConfirm(confirm.id, false) },
                        modifier = Modifier.weight(1f),
                    )
                    VianPrimaryButton(
                        text = "允许执行",
                        onClick = { onConfirm(confirm.id, true) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        // 运行态急停与中途纠偏操作栏
        if (hudState.phase.isActive) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(VianSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(VianSpacing.sm),
            ) {
                LiveActionButton(
                    text = "紧急停止",
                    onClick = onStop,
                    containerColor = extended.errorSurface,
                    contentColor = extended.statusError,
                    borderColor = extended.statusError,
                    leadingIcon = { tint ->
                        LiveIcons.StopSquare(tint = tint, size = 18.dp)
                    },
                )
                if (onSteer != null && hudState.canSteer && confirm == null) {
                    VianSecondaryButton(
                        text = if (showSteerInput) "收起纠偏" else "中途纠偏",
                        onClick = { showSteerInput = !showSteerInput },
                    )
                }
            }

            if (showSteerInput && onSteer != null && hudState.canSteer && confirm == null) {
                VianRowDivider()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(VianSpacing.sm),
                ) {
                    OutlinedTextField(
                        value = steerDraft,
                        onValueChange = { steerDraft = it },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = VianSizing.fieldHeight),
                        label = { Text("输入纠偏指令，例如：别选第一个，选高速优先", style = MaterialTheme.typography.bodySmall) },
                        textStyle = MaterialTheme.typography.bodyMedium,
                        singleLine = true,
                        shape = RoundedCornerShape(VianSizing.controlCorner),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    )
                    VianPrimaryButton(
                        text = "发送纠偏",
                        onClick = {
                            val trimmed = steerDraft.trim()
                            if (trimmed.isNotEmpty()) {
                                onSteer(trimmed)
                                steerDraft = ""
                                showSteerInput = false
                            }
                        },
                        enabled = steerDraft.isNotBlank(),
                    )
                }
            }
        } else if (hudState.currentStep > 0) {
            Text(
                text = "共执行 ${hudState.currentStep} 步",
                style = VianDataText.standard,
                color = colors.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun MossVoiceOrb(
    color: Color,
    level: Float,
    active: Boolean,
    muted: Boolean,
    speaking: Boolean,
    size: Dp,
) {
    val smoothedLevel by animateFloatAsState(
        targetValue = level.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 90),
        label = "mossOrbLevel",
    )
    val pulse = if (active) {
        val transition = rememberInfiniteTransition(label = "mossOrbBreath")
        val animatedPulse by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1200),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "mossOrbPulse",
        )
        animatedPulse
    } else {
        0f
    }

    val effectiveEnergy = if (active) (smoothedLevel * 0.72f + pulse * 0.28f) else 0f

    Box(
        modifier = Modifier.size(size),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(size)) {
            val maxR = this.size.minDimension * 0.5f
            val center = Offset(this.size.width * 0.5f, this.size.height * 0.5f)
            if (active) {
                drawCircle(
                    color = color.copy(alpha = 0.16f + 0.14f * effectiveEnergy),
                    radius = maxR * (0.76f + 0.24f * effectiveEnergy),
                    center = center,
                )
                drawCircle(
                    color = color.copy(alpha = 0.36f),
                    radius = maxR * (0.64f + 0.12f * pulse),
                    center = center,
                    style = Stroke(width = 2.dp.toPx()),
                )
            }
            drawCircle(
                color = color.copy(alpha = if (active) 0.94f else 0.22f),
                radius = maxR * (0.56f + 0.08f * smoothedLevel),
                center = center,
            )
        }

        val glyphTint = if (active) MaterialTheme.colorScheme.onPrimary else color
        when {
            muted -> LiveIcons.MicOff(tint = glyphTint, size = size * 0.36f)
            speaking -> LiveIcons.Waveform(tint = glyphTint, size = size * 0.38f)
            else -> LiveIcons.Mic(tint = glyphTint, size = size * 0.36f)
        }
    }
}

@Composable
private fun LiveActionButton(
    text: String,
    onClick: () -> Unit,
    containerColor: Color,
    contentColor: Color,
    borderColor: Color,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leadingIcon: (@Composable (Color) -> Unit)? = null,
) {
    val shape = RoundedCornerShape(VianSizing.controlCorner)
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.97f else 1f,
        animationSpec = tween(100),
        label = "liveBtnScale",
    )
    val resolvedBg = if (enabled) containerColor else MaterialTheme.colorScheme.surfaceVariant
    val resolvedFg = if (enabled) contentColor else VianTheme.textTertiary
    val resolvedBorder = if (enabled) borderColor else MaterialTheme.colorScheme.outlineVariant

    Row(
        modifier = modifier
            .scale(scale)
            .heightIn(min = VianSizing.touchTarget)
            .clip(shape)
            .background(resolvedBg)
            .border(VianSizing.borderWidth, resolvedBorder, shape)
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
            leadingIcon(resolvedFg)
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = resolvedFg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun mossPhaseMeta(
    state: MossLiveUiState,
    configured: Boolean,
): Pair<String, VianStatusTone> = when {
    !configured && !state.isSessionActive -> "未配置" to VianStatusTone.NEUTRAL
    state.phase == MossSessionPhase.ERROR -> "连接异常" to VianStatusTone.ERROR
    state.phase == MossSessionPhase.CONNECTING -> "连接中" to VianStatusTone.WARNING
    state.phase == MossSessionPhase.RECONNECTING -> "重连中" to VianStatusTone.WARNING
    state.phase == MossSessionPhase.CLOSING -> "断开中" to VianStatusTone.NEUTRAL
    state.isSuspendedByFocus -> "焦点暂停" to VianStatusTone.WARNING
    state.isMuted -> "已静音" to VianStatusTone.WARNING
    state.phase == MossSessionPhase.PAUSED -> "已暂停" to VianStatusTone.WARNING
    state.isAssistantSpeaking -> "正在播报" to VianStatusTone.SUCCESS
    state.isUserSpeaking -> "聆听说话中" to VianStatusTone.INFO
    state.phase == MossSessionPhase.READY -> "已就绪 · 聆听中" to VianStatusTone.INFO
    else -> "待机" to VianStatusTone.NEUTRAL
}

private fun skydivePhaseMeta(phase: SkydivePhase): Pair<String, VianStatusTone> = when (phase) {
    SkydivePhase.IDLE -> "空闲" to VianStatusTone.NEUTRAL
    SkydivePhase.PLANNING -> "规划中" to VianStatusTone.INFO
    SkydivePhase.OBSERVING -> "识屏中" to VianStatusTone.INFO
    SkydivePhase.ACTING -> "执行中" to VianStatusTone.WARNING
    SkydivePhase.WAITING_CONFIRMATION -> "待手动确认" to VianStatusTone.WARNING
    SkydivePhase.STEERING -> "纠偏中" to VianStatusTone.SUCCESS
    SkydivePhase.COMPLETED -> "已完成" to VianStatusTone.SUCCESS
    SkydivePhase.STOPPED -> "已停止" to VianStatusTone.NEUTRAL
    SkydivePhase.FAILED -> "执行失败" to VianStatusTone.ERROR
}

private object LiveIcons {
    @Composable
    fun Mic(tint: Color, size: Dp) {
        Canvas(Modifier.size(size)) {
            val s = this.size.minDimension
            val sw = s * 0.095f
            val stroke = Stroke(width = sw, cap = StrokeCap.Round)
            drawRoundRect(
                color = tint,
                topLeft = Offset(s * 0.34f, s * 0.10f),
                size = Size(s * 0.32f, s * 0.48f),
                cornerRadius = CornerRadius(s * 0.16f, s * 0.16f),
                style = stroke,
            )
            drawArc(
                color = tint,
                startAngle = 0f,
                sweepAngle = 180f,
                useCenter = false,
                topLeft = Offset(s * 0.18f, s * 0.16f),
                size = Size(s * 0.64f, s * 0.60f),
                style = stroke,
            )
            drawLine(tint, Offset(s * 0.50f, s * 0.76f), Offset(s * 0.50f, s * 0.92f), sw, StrokeCap.Round)
            drawLine(tint, Offset(s * 0.36f, s * 0.92f), Offset(s * 0.64f, s * 0.92f), sw, StrokeCap.Round)
        }
    }

    @Composable
    fun MicOff(tint: Color, size: Dp) {
        Canvas(Modifier.size(size)) {
            val s = this.size.minDimension
            val sw = s * 0.095f
            val stroke = Stroke(width = sw, cap = StrokeCap.Round)
            drawRoundRect(
                color = tint,
                topLeft = Offset(s * 0.34f, s * 0.10f),
                size = Size(s * 0.32f, s * 0.48f),
                cornerRadius = CornerRadius(s * 0.16f, s * 0.16f),
                style = stroke,
            )
            drawArc(
                color = tint,
                startAngle = 20f,
                sweepAngle = 140f,
                useCenter = false,
                topLeft = Offset(s * 0.18f, s * 0.16f),
                size = Size(s * 0.64f, s * 0.60f),
                style = stroke,
            )
            drawLine(tint, Offset(s * 0.50f, s * 0.76f), Offset(s * 0.50f, s * 0.92f), sw, StrokeCap.Round)
            drawLine(tint, Offset(s * 0.16f, s * 0.16f), Offset(s * 0.84f, s * 0.84f), sw * 1.15f, StrokeCap.Round)
        }
    }

    @Composable
    fun Waveform(tint: Color, size: Dp) {
        Canvas(Modifier.size(size)) {
            val s = this.size.minDimension
            val sw = s * 0.11f
            val bars = listOf(0.20f to 0.32f, 0.40f to 0.68f, 0.60f to 0.50f, 0.80f to 0.34f)
            bars.forEach { (xRatio, hRatio) ->
                val x = s * xRatio
                val half = s * hRatio * 0.5f
                drawLine(
                    color = tint,
                    start = Offset(x, s * 0.5f - half),
                    end = Offset(x, s * 0.5f + half),
                    strokeWidth = sw,
                    cap = StrokeCap.Round,
                )
            }
        }
    }

    @Composable
    fun StopSquare(tint: Color, size: Dp) {
        Canvas(Modifier.size(size)) {
            val s = this.size.minDimension
            drawRoundRect(
                color = tint,
                topLeft = Offset(s * 0.16f, s * 0.16f),
                size = Size(s * 0.68f, s * 0.68f),
                cornerRadius = CornerRadius(s * 0.16f, s * 0.16f),
            )
        }
    }

    @Composable
    fun CloseCross(tint: Color, size: Dp) {
        Canvas(Modifier.size(size)) {
            val s = this.size.minDimension
            val sw = s * 0.12f
            val pad = s * 0.22f
            drawLine(tint, Offset(pad, pad), Offset(s - pad, s - pad), sw, StrokeCap.Round)
            drawLine(tint, Offset(s - pad, pad), Offset(pad, s - pad), sw, StrokeCap.Round)
        }
    }

    @Composable
    fun Reticle(tint: Color, size: Dp) {
        Canvas(Modifier.size(size)) {
            val s = this.size.minDimension
            val sw = s * 0.09f
            val c = Offset(s * 0.5f, s * 0.5f)
            drawCircle(color = tint, radius = s * 0.30f, center = c, style = Stroke(width = sw))
            drawCircle(color = tint, radius = s * 0.08f, center = c)
            drawLine(tint, Offset(s * 0.5f, s * 0.08f), Offset(s * 0.5f, s * 0.22f), sw, StrokeCap.Round)
            drawLine(tint, Offset(s * 0.5f, s * 0.78f), Offset(s * 0.5f, s * 0.92f), sw, StrokeCap.Round)
            drawLine(tint, Offset(s * 0.08f, s * 0.5f), Offset(s * 0.22f, s * 0.5f), sw, StrokeCap.Round)
            drawLine(tint, Offset(s * 0.78f, s * 0.5f), Offset(s * 0.92f, s * 0.5f), sw, StrokeCap.Round)
        }
    }

    @Composable
    fun WarningTriangle(tint: Color, size: Dp) {
        Canvas(Modifier.size(size)) {
            val s = this.size.minDimension
            val sw = s * 0.095f
            val tri = Path().apply {
                moveTo(s * 0.50f, s * 0.14f)
                lineTo(s * 0.86f, s * 0.82f)
                lineTo(s * 0.14f, s * 0.82f)
                close()
            }
            drawPath(tri, tint, style = Stroke(width = sw, join = StrokeJoin.Round))
            drawLine(tint, Offset(s * 0.50f, s * 0.40f), Offset(s * 0.50f, s * 0.60f), sw, StrokeCap.Round)
            drawCircle(tint, radius = sw * 0.55f, center = Offset(s * 0.50f, s * 0.72f))
        }
    }
}
