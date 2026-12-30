package com.vian.agent.ui.live

import android.provider.Settings
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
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
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vian.agent.core.moss.MossLiveUiState
import com.vian.agent.core.moss.MossSessionPhase
import com.vian.agent.core.skydive.SkydiveHudState
import com.vian.agent.core.skydive.SkydivePhase
import com.vian.agent.ui.components.CockpitActionButton
import com.vian.agent.ui.components.CockpitButtonStyle
import com.vian.agent.ui.components.CockpitPanel
import com.vian.agent.ui.components.CockpitSurfaceTone
import com.vian.agent.ui.components.CockpitWell
import com.vian.agent.ui.components.VianPrimaryButton
import com.vian.agent.ui.components.VianRowDivider
import com.vian.agent.ui.components.VianSecondaryButton
import com.vian.agent.ui.components.VianStatusBadge
import com.vian.agent.ui.components.VianStatusTone
import com.vian.agent.ui.theme.VianDataText
import com.vian.agent.ui.theme.VianSizing
import com.vian.agent.ui.theme.VianSpacing
import com.vian.agent.ui.theme.VianTheme
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * Vian Mira 蓝白声学核心光球（[MossLiveUiState] 快捷入口）。
 *
 * 纯 Compose Canvas 绘制的皇室蔚蓝 + 天空青 + 瓷白镜面光学核心，
 * 自动适配 64dp（状态条）~ 240dp（首页主视觉 / 驾驶遮罩），
 * 并遵守系统动画缩放开关（关闭动画时自动降级为静默精密刻度环）。
 */
@Composable
fun MossAcousticOrb(
    mossState: MossLiveUiState,
    modifier: Modifier = Modifier,
    size: Dp = 180.dp,
    configured: Boolean = true,
    contentDescription: String? = null,
    onClick: (() -> Unit)? = null,
) {
    MossAcousticOrb(
        phase = mossState.phase,
        modifier = modifier,
        size = size,
        inputLevel = mossState.inputLevel,
        outputLevel = mossState.outputLevel,
        isUserSpeaking = mossState.isUserSpeaking,
        isAssistantSpeaking = mossState.isAssistantSpeaking,
        isMuted = mossState.isMuted,
        isSuspendedByFocus = mossState.isSuspendedByFocus,
        activeToolName = mossState.activeToolName,
        configured = configured,
        contentDescription = contentDescription,
        onClick = onClick,
    )
}

/**
 * Vian Mira 蓝白声学核心光球（显式状态参数版）。
 *
 * 视觉状态机：
 * - IDLE：皇室蓝→天空青光学宝石核心 + 柔和冰蓝呼吸同心环 + 精密刻度圈
 * - CONNECTING / RECONNECTING：皇室蓝→天空青旋转扫描雷达弧 + 反向虚线内环
 * - READY / LISTENING：同心蓝青声波扩散脉冲环（随 inputLevel 灵敏起伏）
 * - SPEAKING：双层蓝青谐波正弦波纹环 + 核心 5 段动态均衡器
 * - ACTIVE TOOL：外围琥珀轨道双弧 + 蔚蓝核心靶标
 * - MUTED / PAUSED / FOCUS SUSPENDED：虚线静默环 + 冷蓝灰核心
 * - ERROR：深红双环警报 + 警示图标
 */
@Composable
fun MossAcousticOrb(
    phase: MossSessionPhase,
    modifier: Modifier = Modifier,
    size: Dp = 180.dp,
    inputLevel: Float = 0f,
    outputLevel: Float = 0f,
    isUserSpeaking: Boolean = false,
    isAssistantSpeaking: Boolean = false,
    isMuted: Boolean = false,
    isSuspendedByFocus: Boolean = false,
    activeToolName: String? = null,
    configured: Boolean = true,
    contentDescription: String? = null,
    onClick: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val extended = VianTheme
    val motionEnabled = rememberAnimationsEnabled()

    val isActiveSession = phase == MossSessionPhase.CONNECTING ||
        phase == MossSessionPhase.READY ||
        phase == MossSessionPhase.PAUSED ||
        phase == MossSessionPhase.RECONNECTING
    val isConnecting = phase == MossSessionPhase.CONNECTING || phase == MossSessionPhase.RECONNECTING
    val isError = phase == MossSessionPhase.ERROR
    val isSubdued = isMuted || isSuspendedByFocus || phase == MossSessionPhase.PAUSED
    val hasActiveTool = !activeToolName.isNullOrBlank() && isActiveSession
    val isJewelLit = !isError && !isSubdued && (configured || isActiveSession)

    val smoothedInput by animateFloatAsState(
        targetValue = inputLevel.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 85),
        label = "orbInputLevel",
    )
    val smoothedOutput by animateFloatAsState(
        targetValue = outputLevel.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 85),
        label = "orbOutputLevel",
    )

    val needsMotion = motionEnabled && (configured || isActiveSession || isError)
    val breathPhase: Float
    val sweepDeg: Float
    val ripplePhase: Float
    val harmonicRad: Float

    if (needsMotion) {
        val transition = rememberInfiniteTransition(label = "mossAcousticOrbMotion")
        val breath by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 3400, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "orbBreath",
        )
        val sweep by transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1900, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "orbSweep",
        )
        val ripple by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2100, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "orbRipple",
        )
        val harmonic by transition.animateFloat(
            initialValue = 0f,
            targetValue = (2.0 * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1500, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "orbHarmonic",
        )
        breathPhase = breath
        sweepDeg = sweep
        ripplePhase = ripple
        harmonicRad = harmonic
    } else {
        breathPhase = 0.45f
        sweepDeg = -45f
        ripplePhase = 0.35f
        harmonicRad = 0f
    }

    val primaryColor = when {
        isError -> extended.statusError
        isSubdued -> extended.textTertiary
        else -> colors.primary
    }
    val secondaryColor = when {
        isError -> extended.statusError
        hasActiveTool -> extended.amberAccent
        isSuspendedByFocus -> extended.amberAccent
        isSubdued -> colors.outline
        else -> colors.secondary
    }

    val energy = when {
        isAssistantSpeaking -> max(smoothedOutput, 0.28f + 0.22f * breathPhase)
        isUserSpeaking -> max(smoothedInput, 0.28f + 0.18f * breathPhase)
        isActiveSession && !isSubdued -> max(smoothedInput, 0.16f + 0.14f * breathPhase)
        else -> 0f
    }

    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed && onClick != null) 0.96f else 1f,
        animationSpec = tween(90),
        label = "orbPressScale",
    )

    val interactiveModifier = if (onClick != null) {
        Modifier
            .scale(pressScale)
            .clip(CircleShape)
            .clickable(
                role = Role.Button,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
    } else {
        Modifier
    }
    val semanticsModifier = if (contentDescription != null) {
        Modifier.semantics { this.contentDescription = contentDescription }
    } else {
        Modifier
    }

    val coreStart = when {
        isError -> lerp(extended.statusError, Color.White, 0.16f)
        isSubdued -> extended.panelElevated
        isJewelLit -> lerp(colors.secondary, colors.primary, 0.45f)
        else -> colors.primaryContainer
    }
    val coreEnd = when {
        isError -> extended.statusError
        isSubdued -> extended.wellBackground
        isJewelLit -> if (extended.isDark) colors.primary else lerp(colors.primary, colors.onPrimaryContainer, 0.16f)
        else -> lerp(colors.primaryContainer, colors.primary, 0.20f)
    }
    val dialTickColor = colors.outline
    val isDark = extended.isDark
    val denseTicks = size >= 96.dp

    Box(
        modifier = modifier
            .size(size)
            .then(interactiveModifier)
            .then(semanticsModifier),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(size)) {
            val maxR = this.size.minDimension * 0.5f
            val center = Offset(this.size.width * 0.5f, this.size.height * 0.5f)
            val strokeThin = (maxR * 0.015f).coerceAtLeast(1.dp.toPx())
            val strokeMed = (maxR * 0.025f).coerceAtLeast(1.5.dp.toPx())

            // 1. 多层冰蓝/天青径向光学晕
            val ambientAlpha = when {
                isError -> if (isDark) 0.26f else 0.18f
                isActiveSession && !isSubdued -> (if (isDark) 0.28f else 0.22f) + 0.14f * energy
                configured -> (if (isDark) 0.18f else 0.16f) + 0.07f * breathPhase
                else -> if (isDark) 0.10f else 0.11f
            }
            drawCircle(
                brush = Brush.radialGradient(
                    0.0f to primaryColor.copy(alpha = ambientAlpha * 1.15f),
                    0.50f to secondaryColor.copy(alpha = ambientAlpha * 0.58f),
                    0.82f to primaryColor.copy(alpha = ambientAlpha * 0.16f),
                    1.0f to Color.Transparent,
                    center = center,
                    radius = maxR,
                ),
                radius = maxR,
                center = center,
            )

            // 2. 外圈蓝调精密仪表刻度环（36 格 / 小尺寸 12 格）
            val dialR = maxR * 0.90f
            drawCircle(
                color = primaryColor.copy(alpha = if (isActiveSession) 0.34f else 0.22f),
                radius = dialR,
                center = center,
                style = Stroke(width = strokeThin),
            )
            val tickCount = if (denseTicks) 36 else 12
            val stepDeg = 360f / tickCount
            for (i in 0 until tickCount) {
                val isCardinal = i % (tickCount / 4) == 0
                val rad = (i * stepDeg - 90f) * (PI / 180.0)
                val innerRatio = if (isCardinal) 0.825f else 0.865f
                val cosA = cos(rad).toFloat()
                val sinA = sin(rad).toFloat()
                drawLine(
                    color = if (isCardinal) {
                        primaryColor.copy(alpha = if (isActiveSession) 0.85f else 0.58f)
                    } else {
                        dialTickColor.copy(alpha = if (isDark) 0.55f else 0.65f)
                    },
                    start = Offset(center.x + maxR * innerRatio * cosA, center.y + maxR * innerRatio * sinA),
                    end = Offset(center.x + dialR * cosA, center.y + dialR * sinA),
                    strokeWidth = if (isCardinal) strokeMed * 0.90f else strokeThin,
                    cap = StrokeCap.Round,
                )
            }

            // 3. 动态声学环 / 谐波环 / 扫描雷达
            when {
                isError -> {
                    val pulseR = maxR * (0.68f + 0.04f * breathPhase)
                    drawCircle(
                        color = primaryColor.copy(alpha = 0.72f),
                        radius = pulseR,
                        center = center,
                        style = Stroke(width = strokeMed),
                    )
                    drawCircle(
                        color = primaryColor.copy(alpha = 0.32f),
                        radius = maxR * 0.78f,
                        center = center,
                        style = Stroke(width = strokeThin),
                    )
                }

                isConnecting -> {
                    val radarR = maxR * 0.74f
                    val radarRectSize = Size(radarR * 2f, radarR * 2f)
                    val radarTopLeft = Offset(center.x - radarR, center.y - radarR)
                    rotate(degrees = sweepDeg, pivot = center) {
                        drawArc(
                            brush = Brush.sweepGradient(
                                0.0f to Color.Transparent,
                                0.64f to Color.Transparent,
                                0.86f to primaryColor.copy(alpha = 0.68f),
                                1.0f to secondaryColor,
                                center = center,
                            ),
                            startAngle = 0f,
                            sweepAngle = 360f,
                            useCenter = false,
                            topLeft = radarTopLeft,
                            size = radarRectSize,
                            style = Stroke(width = strokeMed * 1.35f, cap = StrokeCap.Round),
                        )
                        drawCircle(
                            color = secondaryColor,
                            radius = strokeMed * 1.30f,
                            center = Offset(center.x + radarR, center.y),
                        )
                    }
                    rotate(degrees = -sweepDeg * 0.6f, pivot = center) {
                        drawCircle(
                            color = primaryColor.copy(alpha = 0.38f),
                            radius = maxR * 0.61f,
                            center = center,
                            style = Stroke(
                                width = strokeThin,
                                pathEffect = PathEffect.dashPathEffect(
                                    floatArrayOf(maxR * 0.09f, maxR * 0.07f),
                                ),
                            ),
                        )
                    }
                }

                isSubdued -> {
                    drawCircle(
                        color = primaryColor.copy(alpha = 0.55f),
                        radius = maxR * 0.70f,
                        center = center,
                        style = Stroke(
                            width = strokeMed,
                            pathEffect = PathEffect.dashPathEffect(
                                floatArrayOf(maxR * 0.08f, maxR * 0.07f),
                            ),
                        ),
                    )
                    if (isSuspendedByFocus) {
                        drawArc(
                            color = secondaryColor.copy(alpha = 0.82f),
                            startAngle = -60f,
                            sweepAngle = 120f,
                            useCenter = false,
                            topLeft = Offset(center.x - maxR * 0.78f, center.y - maxR * 0.78f),
                            size = Size(maxR * 1.56f, maxR * 1.56f),
                            style = Stroke(width = strokeThin * 1.2f, cap = StrokeCap.Round),
                        )
                    }
                }

                isAssistantSpeaking -> {
                    drawHarmonicRing(
                        center = center,
                        baseRadius = maxR * (0.67f + 0.05f * energy),
                        amplitude = maxR * (0.032f + 0.052f * energy),
                        lobes = 4,
                        phaseRad = harmonicRad,
                        color = primaryColor.copy(alpha = 0.85f),
                        strokeWidth = strokeMed,
                    )
                    drawHarmonicRing(
                        center = center,
                        baseRadius = maxR * (0.76f + 0.06f * energy),
                        amplitude = maxR * (0.025f + 0.044f * energy),
                        lobes = 6,
                        phaseRad = -harmonicRad * 1.25f,
                        color = secondaryColor.copy(alpha = 0.65f),
                        strokeWidth = strokeThin * 1.35f,
                    )
                }

                isActiveSession -> {
                    // 聆听态：皇室蓝 + 天空青同心扩散声波环
                    val p1 = ripplePhase
                    val p2 = (ripplePhase + 0.5f) % 1f
                    listOf(p1 to primaryColor, p2 to secondaryColor).forEach { (p, ringColor) ->
                        val r = maxR * (0.52f + 0.34f * p)
                        val alpha = (1f - p) * (if (isUserSpeaking) 0.78f else 0.52f)
                        drawCircle(
                            color = ringColor.copy(alpha = alpha),
                            radius = r,
                            center = center,
                            style = Stroke(width = strokeMed * (1f - 0.35f * p)),
                        )
                    }
                    val activeArcR = maxR * (0.62f + 0.07f * smoothedInput)
                    val arcSpan = 64f + 56f * smoothedInput
                    val arcBox = Size(activeArcR * 2f, activeArcR * 2f)
                    val arcTopLeft = Offset(center.x - activeArcR, center.y - activeArcR)
                    drawArc(
                        color = primaryColor.copy(alpha = 0.86f),
                        startAngle = -90f - arcSpan * 0.5f,
                        sweepAngle = arcSpan,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcBox,
                        style = Stroke(width = strokeMed * 1.15f, cap = StrokeCap.Round),
                    )
                    drawArc(
                        color = secondaryColor.copy(alpha = 0.86f),
                        startAngle = 90f - arcSpan * 0.5f,
                        sweepAngle = arcSpan,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcBox,
                        style = Stroke(width = strokeMed * 1.15f, cap = StrokeCap.Round),
                    )
                }

                else -> {
                    // 待机态：柔和冰蓝 + 天青双同心呼吸光环
                    val innerHaloR = maxR * (0.63f + 0.035f * breathPhase)
                    val outerHaloR = maxR * (0.76f + 0.025f * (1f - breathPhase))
                    drawCircle(
                        color = primaryColor.copy(alpha = if (configured) 0.34f + 0.18f * breathPhase else 0.24f),
                        radius = innerHaloR,
                        center = center,
                        style = Stroke(width = strokeMed * 0.85f),
                    )
                    drawCircle(
                        color = secondaryColor.copy(alpha = if (configured) 0.22f + 0.12f * breathPhase else 0.14f),
                        radius = outerHaloR,
                        center = center,
                        style = Stroke(width = strokeThin),
                    )
                }
            }

            // 活跃工具调用叠加外围琥珀双轨道弧
            if (hasActiveTool) {
                val toolR = maxR * 0.81f
                val toolSize = Size(toolR * 2f, toolR * 2f)
                val toolTopLeft = Offset(center.x - toolR, center.y - toolR)
                rotate(degrees = sweepDeg * 0.85f, pivot = center) {
                    drawArc(
                        color = extended.amberAccent.copy(alpha = 0.92f),
                        startAngle = -35f,
                        sweepAngle = 70f,
                        useCenter = false,
                        topLeft = toolTopLeft,
                        size = toolSize,
                        style = Stroke(width = strokeMed * 1.3f, cap = StrokeCap.Round),
                    )
                    drawArc(
                        color = extended.amberAccent.copy(alpha = 0.92f),
                        startAngle = 145f,
                        sweepAngle = 70f,
                        useCenter = false,
                        topLeft = toolTopLeft,
                        size = toolSize,
                        style = Stroke(width = strokeMed * 1.3f, cap = StrokeCap.Round),
                    )
                }
            }

            // 4. 蓝白光学宝石核心圆盘 + 瓷白镜面高光
            val coreR = maxR * (0.47f + 0.035f * energy)
            drawCircle(
                brush = Brush.linearGradient(
                    colors = listOf(coreStart, coreEnd),
                    start = Offset(center.x - coreR * 0.65f, center.y - coreR),
                    end = Offset(center.x + coreR * 0.65f, center.y + coreR),
                ),
                radius = coreR,
                center = center,
            )
            // 左上瓷白光学镜面反光（仅宝石点亮或报错态）
            if (isJewelLit || isError) {
                val gleamCenter = Offset(center.x - coreR * 0.28f, center.y - coreR * 0.30f)
                drawCircle(
                    brush = Brush.radialGradient(
                        0.0f to Color.White.copy(alpha = if (isDark) 0.34f else 0.42f),
                        0.60f to Color.White.copy(alpha = 0.08f),
                        1.0f to Color.Transparent,
                        center = gleamCenter,
                        radius = coreR * 0.85f,
                    ),
                    radius = coreR,
                    center = center,
                )
            }
            // 精密宝石外圈高光描边
            drawCircle(
                brush = Brush.verticalGradient(
                    0.0f to Color.White.copy(alpha = if (isJewelLit) 0.72f else 0.40f),
                    0.5f to primaryColor.copy(alpha = if (isJewelLit) 0.50f else 0.32f),
                    1.0f to primaryColor.copy(alpha = if (isJewelLit) 0.85f else 0.24f),
                    startY = center.y - coreR,
                    endY = center.y + coreR,
                ),
                radius = coreR,
                center = center,
                style = Stroke(width = strokeMed),
            )
        }

        // 5. 核心精密矢量图标 / 实时均衡器
        val glyphSize = size * 0.26f
        val glyphTint = when {
            isError -> colors.onError
            isSubdued -> extended.textTertiary
            isJewelLit -> colors.onPrimary
            else -> colors.primary
        }

        when {
            isError -> LiveIcons.WarningTriangle(tint = glyphTint, size = glyphSize)
            hasActiveTool -> LiveIcons.Reticle(tint = glyphTint, size = glyphSize)
            isMuted -> LiveIcons.MicOff(tint = glyphTint, size = glyphSize)
            isAssistantSpeaking -> LiveIcons.AnimatedWaveform(
                tint = glyphTint,
                size = glyphSize * 1.12f,
                phaseRad = harmonicRad,
                level = max(smoothedOutput, 0.35f),
            )
            else -> LiveIcons.Mic(tint = glyphTint, size = glyphSize)
        }
    }
}

private fun DrawScope.drawHarmonicRing(
    center: Offset,
    baseRadius: Float,
    amplitude: Float,
    lobes: Int,
    phaseRad: Float,
    color: Color,
    strokeWidth: Float,
) {
    val steps = 72
    val path = Path()
    for (i in 0..steps) {
        val theta = (i.toFloat() / steps.toFloat()) * (2.0 * PI).toFloat()
        val modulation = sin(lobes * theta + phaseRad) * 0.65f + cos((lobes - 1) * theta - phaseRad * 0.7f) * 0.35f
        val r = baseRadius + amplitude * modulation
        val x = center.x + r * cos(theta)
        val y = center.y + r * sin(theta)
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
    drawPath(path = path, color = color, style = Stroke(width = strokeWidth))
}

@Composable
private fun rememberAnimationsEnabled(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) > 0f
        }.getOrDefault(true)
    }
}

/**
 * 首页与对话页共用的 MOSS-Live 全双工实时语音状态条（保留既有函数签名）。
 * 底层采用 Mira 蓝白精工面板 + [MossAcousticOrb] + 冷雾蓝字幕舱 + 实体硬件动作键。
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

    val panelTone = when {
        !mossState.activeToolName.isNullOrBlank() && mossState.isSessionActive -> CockpitSurfaceTone.AMBER
        else -> CockpitSurfaceTone.ACCENT
    }
    val (phaseLabel, phaseTone) = mossPhaseMeta(mossState, configured)

    CockpitPanel(
        modifier = modifier.fillMaxWidth(),
        tone = panelTone,
        cornerRadius = VianSizing.cardCorner,
        contentPadding = PaddingValues(VianSizing.cardPadding),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(VianSpacing.md)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(VianSpacing.md),
            ) {
                MossAcousticOrb(
                    mossState = mossState,
                    size = 68.dp,
                    configured = configured,
                    onClick = if (configured) {
                        if (mossState.isSessionActive) onToggleMute else onConnect
                    } else {
                        onOpenSettings
                    },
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
                        !mossState.activeToolName.isNullOrBlank() -> extended.amberAccent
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

            // 流式转写实时字幕舱（冷雾蓝下沉仪表槽）
            val hasLiveUser = mossState.liveUserTranscript.isNotBlank()
            val hasLiveAssistant = mossState.liveAssistantTranscript.isNotBlank()
            if (hasLiveUser || hasLiveAssistant) {
                CockpitWell(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(VianSpacing.md),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(VianSpacing.xs)) {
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
                    CockpitActionButton(
                        text = if (mossState.isMuted) "已静音 · 点此开麦" else "静音",
                        onClick = onToggleMute,
                        enabled = canToggleMute,
                        style = if (mossState.isMuted) CockpitButtonStyle.AMBER else CockpitButtonStyle.SECONDARY,
                        leadingIcon = { tint ->
                            if (mossState.isMuted) {
                                LiveIcons.MicOff(tint = tint, size = 22.dp)
                            } else {
                                LiveIcons.Mic(tint = tint, size = 22.dp)
                            }
                        },
                    )

                    if (mossState.isAssistantSpeaking) {
                        CockpitActionButton(
                            text = "打断播报",
                            onClick = onInterrupt,
                            style = CockpitButtonStyle.PRIMARY,
                            leadingIcon = { tint ->
                                LiveIcons.StopSquare(tint = tint, size = 18.dp)
                            },
                        )
                    }

                    CockpitActionButton(
                        text = "挂断",
                        onClick = onDisconnect,
                        style = CockpitButtonStyle.DANGER,
                        leadingIcon = { tint ->
                            LiveIcons.CloseCross(tint = tint, size = 18.dp)
                        },
                    )
                }
            }
        }
    }
}

/**
 * 应用内 Car Skydive 进度横幅与敏感操作触控确认卡片（保留既有函数签名）。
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

    var showSteerInput by remember(hudState.taskId) { mutableStateOf(false) }
    var steerDraft by remember(hudState.taskId) { mutableStateOf("") }

    val (phaseLabel, phaseTone) = skydivePhaseMeta(hudState.phase)
    val panelTone = when {
        hudState.pendingConfirm != null -> CockpitSurfaceTone.AMBER
        hudState.phase.isActive -> CockpitSurfaceTone.ACCENT
        else -> CockpitSurfaceTone.PANEL
    }
    val iconTint = when {
        hudState.pendingConfirm != null -> extended.amberAccent
        hudState.phase == SkydivePhase.FAILED -> extended.statusError
        hudState.phase == SkydivePhase.COMPLETED -> extended.statusSuccess
        hudState.phase.isActive -> colors.primary
        else -> colors.onSurfaceVariant
    }
    val iconSurface = when {
        hudState.pendingConfirm != null -> extended.amberSurface
        hudState.phase == SkydivePhase.FAILED -> extended.errorSurface
        hudState.phase == SkydivePhase.COMPLETED -> extended.successSurface
        hudState.phase.isActive -> colors.primaryContainer
        else -> extended.wellBackground
    }

    CockpitPanel(
        modifier = modifier.fillMaxWidth(),
        tone = panelTone,
        cornerRadius = VianSizing.cardCorner,
        contentPadding = PaddingValues(VianSizing.cardPadding),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(VianSpacing.md)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(VianSpacing.md),
            ) {
                val badgeShape = RoundedCornerShape(VianSizing.controlCorner)
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(badgeShape)
                        .background(iconSurface)
                        .border(VianSizing.hairline, iconTint.copy(alpha = 0.35f), badgeShape),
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

            // 精工执行进度条（双色蓝青渐变）
            if (hudState.phase.isActive && hudState.maxSteps > 0) {
                val targetProgress = (hudState.currentStep.toFloat() / hudState.maxSteps.toFloat())
                    .coerceIn(0.06f, 1f)
                val animatedProgress by animateFloatAsState(
                    targetValue = targetProgress,
                    animationSpec = tween(durationMillis = 240),
                    label = "skydiveProgress",
                )
                val trackShape = RoundedCornerShape(3.dp)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(trackShape)
                        .background(extended.wellBackground),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(animatedProgress)
                            .height(6.dp)
                            .clip(trackShape)
                            .background(
                                if (hudState.pendingConfirm != null) {
                                    Brush.horizontalGradient(listOf(extended.amberAccent, extended.amberAccent))
                                } else {
                                    Brush.horizontalGradient(listOf(colors.primary, colors.secondary))
                                },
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
                        .background(extended.amberSurface)
                        .border(1.5.dp, extended.amberAccent, confirmShape)
                        .padding(VianSpacing.md),
                    verticalArrangement = Arrangement.spacedBy(VianSpacing.sm),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(VianSpacing.sm),
                    ) {
                        LiveIcons.WarningTriangle(tint = extended.amberAccent, size = 22.dp)
                        Text(
                            text = "敏感操作确认（需手动点击，不支持语音放行）",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = extended.amberAccent,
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
                    CockpitActionButton(
                        text = "紧急停止",
                        onClick = onStop,
                        style = CockpitButtonStyle.DANGER,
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
    fun AnimatedWaveform(tint: Color, size: Dp, phaseRad: Float, level: Float) {
        Canvas(Modifier.size(size)) {
            val s = this.size.minDimension
            val sw = s * 0.095f
            val xs = listOf(0.16f, 0.33f, 0.50f, 0.67f, 0.84f)
            val baseHeights = listOf(0.28f, 0.52f, 0.68f, 0.52f, 0.28f)
            xs.forEachIndexed { idx, xRatio ->
                val wave = 0.5f + 0.5f * sin(phaseRad * 1.5f + idx * 1.15f)
                val hRatio = (baseHeights[idx] * (0.55f + 0.65f * level * wave)).coerceIn(0.18f, 0.86f)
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
