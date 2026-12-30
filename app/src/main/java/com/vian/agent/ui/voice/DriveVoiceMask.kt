package com.vian.agent.ui.voice

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vian.agent.R
import com.vian.agent.core.moss.MossLiveUiState
import com.vian.agent.core.moss.MossSessionPhase
import com.vian.agent.ui.components.CockpitActionButton
import com.vian.agent.ui.components.CockpitButtonStyle
import com.vian.agent.ui.components.CockpitPanel
import com.vian.agent.ui.components.CockpitSurfaceTone
import com.vian.agent.ui.components.CockpitWell
import com.vian.agent.ui.components.VianStatusDot
import com.vian.agent.ui.components.VianStatusTone
import com.vian.agent.ui.live.MossAcousticOrb
import com.vian.agent.ui.theme.VianDataText
import com.vian.agent.ui.theme.VianSizing
import com.vian.agent.ui.theme.VianSpacing
import com.vian.agent.ui.theme.VianTheme

/**
 * 行驶受限（CarUxRestrictions=RESTRICTED）全屏 MOSS-Live 语音驾驶遮罩。
 *
 * 采用 Mira 蓝白/深蓝高对比驾驶聚焦语言：
 * 只呈现三项车规安全元素——220dp 蓝白声学核心、冷雾蓝状态/实时字幕槽、88dp 返回首页按钮；
 * 拦截所有底层手势并禁用文字输入与非驾驶界面。
 */
@Composable
fun DriveVoiceMask(
    mossState: MossLiveUiState,
    mossConfigured: Boolean,
    hasMicPermission: Boolean,
    onMicClick: () -> Unit,
    onBackHome: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val extended = VianTheme
    val micEnabled = mossState.isSessionActive || (mossConfigured && hasMicPermission)
    val (statusText, statusTone) = driveStatusOf(
        mossState = mossState,
        mossConfigured = mossConfigured,
        hasMicPermission = hasMicPermission,
    )
    val actionLabel = stringResource(
        when {
            mossState.isAssistantSpeaking -> R.string.moss_action_interrupt
            mossState.isSessionActive -> R.string.moss_action_stop
            else -> R.string.moss_action_start
        },
    )
    val panelTone = when {
        !mossState.activeToolName.isNullOrBlank() && mossState.isSessionActive -> CockpitSurfaceTone.AMBER
        else -> CockpitSurfaceTone.ACCENT
    }
    val glowPrimary = colors.primary
    val glowSecondary = colors.secondary

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
            // 遮罩必须自己吃掉手势，防止底层页面收到误触。
            // 子节点先于父节点收到事件，不影响本层的声学核心与返回首页按钮。
            .pointerInput(Unit) {
                awaitEachGesture {
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        event.changes.forEach { it.consume() }
                    } while (event.changes.any { it.pressed })
                }
            }
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(VianSizing.safeZone),
        contentAlignment = Alignment.Center,
    ) {
        CockpitPanel(
            modifier = Modifier
                .widthIn(max = 860.dp)
                .fillMaxWidth(),
            tone = panelTone,
            cornerRadius = VianSizing.panelCorner,
            contentPadding = PaddingValues(horizontal = 40.dp, vertical = 36.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .drawBehind {
                        val center = Offset(size.width * 0.5f, size.height * 0.44f)
                        val radius = size.minDimension * 0.55f
                        drawCircle(
                            brush = Brush.radialGradient(
                                0.0f to glowPrimary.copy(alpha = if (extended.isDark) 0.16f else 0.12f),
                                0.5f to glowSecondary.copy(alpha = if (extended.isDark) 0.08f else 0.06f),
                                1.0f to Color.Transparent,
                                center = center,
                                radius = radius,
                            ),
                            radius = radius,
                            center = center,
                        )
                    },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = stringResource(R.string.home_driving_eyebrow),
                    style = VianDataText.instrumentLabel,
                    color = extended.amberAccent,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(VianSpacing.xs))
                Text(
                    text = stringResource(R.string.drive_mask_title),
                    style = MaterialTheme.typography.headlineLarge,
                    color = colors.onSurface,
                    textAlign = TextAlign.Center,
                )

                Spacer(modifier = Modifier.height(VianSpacing.xl))

                val interactionSource = remember { MutableInteractionSource() }
                val pressed by interactionSource.collectIsPressedAsState()
                val scale by animateFloatAsState(
                    targetValue = if (pressed && micEnabled) 0.96f else 1f,
                    animationSpec = tween(90),
                    label = "driveOrbScale",
                )
                Box(
                    modifier = Modifier
                        .size(220.dp)
                        .scale(scale)
                        .alpha(if (micEnabled) 1f else 0.52f)
                        .clip(CircleShape)
                        .clickable(
                            enabled = micEnabled,
                            role = Role.Button,
                            interactionSource = interactionSource,
                            indication = null,
                            onClick = onMicClick,
                        )
                        .semantics { contentDescription = actionLabel },
                    contentAlignment = Alignment.Center,
                ) {
                    MossAcousticOrb(
                        mossState = mossState,
                        size = 220.dp,
                        configured = mossConfigured,
                        onClick = null,
                    )
                }

                Spacer(modifier = Modifier.height(VianSpacing.lg))

                CockpitWell(
                    modifier = Modifier
                        .widthIn(max = 680.dp)
                        .fillMaxWidth()
                        .heightIn(min = VianSizing.touchTarget),
                    contentPadding = PaddingValues(horizontal = 24.dp, vertical = 16.dp),
                    borderColor = when (statusTone) {
                        VianStatusTone.ERROR -> extended.statusError.copy(alpha = 0.55f)
                        VianStatusTone.WARNING -> extended.amberAccent.copy(alpha = 0.50f)
                        VianStatusTone.SUCCESS, VianStatusTone.INFO -> colors.primary.copy(alpha = 0.40f)
                        VianStatusTone.NEUTRAL -> colors.primary.copy(alpha = 0.22f)
                    },
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(VianSpacing.sm, Alignment.CenterHorizontally),
                    ) {
                        VianStatusDot(statusTone)
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.bodyLarge,
                            color = when (statusTone) {
                                VianStatusTone.ERROR -> extended.statusError
                                VianStatusTone.WARNING -> extended.amberAccent
                                VianStatusTone.SUCCESS, VianStatusTone.INFO -> colors.onSurface
                                VianStatusTone.NEUTRAL -> colors.onSurfaceVariant
                            },
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Spacer(modifier = Modifier.height(VianSpacing.xl))

                CockpitActionButton(
                    text = stringResource(R.string.drive_mask_back_home),
                    onClick = onBackHome,
                    style = CockpitButtonStyle.SECONDARY,
                    minHeight = VianSizing.driveTarget,
                    modifier = Modifier.widthIn(min = 280.dp),
                )
            }
        }
    }
}

@Composable
private fun driveStatusOf(
    mossState: MossLiveUiState,
    mossConfigured: Boolean,
    hasMicPermission: Boolean,
): Pair<String, VianStatusTone> = when {
    !mossConfigured && !mossState.isSessionActive ->
        stringResource(R.string.moss_live_not_configured) to VianStatusTone.WARNING
    !hasMicPermission && !mossState.isSessionActive ->
        stringResource(R.string.moss_live_permission_needed) to VianStatusTone.WARNING
    !mossState.errorMessage.isNullOrBlank() ->
        mossState.errorMessage to VianStatusTone.ERROR
    mossState.isSuspendedByFocus ->
        stringResource(R.string.moss_status_focus_suspended) to VianStatusTone.WARNING
    mossState.phase == MossSessionPhase.CONNECTING ->
        stringResource(R.string.moss_status_connecting) to VianStatusTone.WARNING
    mossState.phase == MossSessionPhase.RECONNECTING ->
        stringResource(R.string.moss_status_reconnecting) to VianStatusTone.WARNING
    !mossState.activeToolName.isNullOrBlank() ->
        stringResource(R.string.moss_status_tool, mossState.activeToolName) to VianStatusTone.INFO
    mossState.isMuted && mossState.isSessionActive ->
        stringResource(R.string.moss_status_muted) to VianStatusTone.WARNING
    mossState.phase == MossSessionPhase.PAUSED ->
        stringResource(R.string.moss_status_paused) to VianStatusTone.WARNING
    mossState.isAssistantSpeaking ->
        mossState.liveAssistantTranscript.trim().ifBlank { stringResource(R.string.moss_status_speaking) } to VianStatusTone.SUCCESS
    mossState.isSessionActive ->
        mossState.liveUserTranscript.trim().ifBlank { stringResource(R.string.moss_status_listening) } to VianStatusTone.INFO
    else ->
        stringResource(R.string.drive_voice_tap_mic) to VianStatusTone.NEUTRAL
}
