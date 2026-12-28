package com.aos.agent.ui.voice

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import com.aos.agent.R
import com.aos.agent.ui.components.AOSSecondaryButton
import com.aos.agent.ui.components.AOSStatusDot
import com.aos.agent.ui.components.AOSStatusTone
import com.aos.agent.ui.theme.AOSSizing
import com.aos.agent.ui.theme.AOSSpacing

/**
 * 行驶受限（CarUxRestrictions=RESTRICTED）全屏语音遮罩。
 *
 * 只放三样东西：状态灯化的大麦克风（≥[AOSSizing.driveTarget]）、它的状态行、返回首页；
 * 文字输入、对话列表、终端一概不出现（`docs/design-agent-handoff.md` 驾驶模式约束）。
 * 语音不可用时不藏也不装可用——按钮保持禁用态，原因走 [VoiceStatusLine]，
 * 因为行驶中"按了没反应又没说为什么"是最坏的一种界面。
 */
@Composable
fun DriveVoiceMask(
    state: VoiceUiState,
    onMicClick: () -> Unit,
    onBackHome: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val statusPillShape = RoundedCornerShape(AOSSizing.cardCorner)
    val showTapPrompt = state.usable && state.phase == VoicePhase.IDLE && state.noticeRes == null
    val hasStatusLine = state.phase != VoicePhase.IDLE || state.noticeRes != null ||
        (!state.usable && state.blockedReasonRes != null)
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
            // 遮罩必须自己吃掉手势：Compose 的命中路径会把事件继续发给被盖住的页面，
            // 实测点到底层页面的"返回"能把遮罩整个跳没——那就不叫遮罩了。
            // 子节点先于父节点收到事件，所以不影响本层的大麦克风与返回首页。
            .pointerInput(Unit) {
                awaitEachGesture {
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        event.changes.forEach { it.consume() }
                    } while (event.changes.any { it.pressed })
                }
            }
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(AOSSizing.safeZone),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = AOSSizing.contentMaxWidth)
                .fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = stringResource(R.string.drive_mask_title),
                style = MaterialTheme.typography.headlineLarge,
                color = colors.onBackground,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(AOSSpacing.xl))
            VoiceMicButton(
                phase = state.phase,
                enabled = state.usable,
                onClick = onMicClick,
                targetSize = AOSSizing.driveMic,
            )
            Spacer(modifier = Modifier.height(AOSSpacing.lg))
            Box(
                modifier = Modifier
                    .widthIn(max = AOSSizing.sidebarWidth * 2)
                    .heightIn(min = AOSSizing.touchTarget),
                contentAlignment = Alignment.Center,
            ) {
                if (showTapPrompt || hasStatusLine) {
                    Box(
                        modifier = Modifier
                            .clip(statusPillShape)
                            .background(colors.surface)
                            .border(AOSSizing.hairline, colors.outlineVariant, statusPillShape)
                            .padding(horizontal = AOSSpacing.lg, vertical = AOSSpacing.sm),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (showTapPrompt) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(AOSSpacing.sm),
                            ) {
                                AOSStatusDot(AOSStatusTone.NEUTRAL)
                                Text(
                                    text = stringResource(R.string.drive_voice_tap_mic),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        } else {
                            VoiceStatusLine(state)
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(AOSSpacing.lg))
            AOSSecondaryButton(
                text = stringResource(R.string.drive_mask_back_home),
                onClick = onBackHome,
                height = AOSSizing.driveTarget,
            )
        }
    }
}
