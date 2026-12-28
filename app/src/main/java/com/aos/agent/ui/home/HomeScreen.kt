package com.aos.agent.ui.home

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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aos.agent.R
import com.aos.agent.core.tools.DegradeStatus
import com.aos.agent.data.store.DEFAULT_AGENT_NAME
import com.aos.agent.system.NetworkTransport
import com.aos.agent.system.SystemInfo
import com.aos.agent.system.SystemInfoProvider
import com.aos.agent.ui.browser.BrowserIcons
import com.aos.agent.ui.components.AOSBrandBadge
import com.aos.agent.ui.components.AOSLabels
import com.aos.agent.ui.components.AOSStatusDot
import com.aos.agent.ui.components.AOSStatusTone
import com.aos.agent.ui.state.rememberSystemSnapshot
import com.aos.agent.ui.theme.AOSSizing
import com.aos.agent.ui.theme.AOSSpacing
import com.aos.agent.ui.voice.VoiceMicButton
import com.aos.agent.ui.voice.VoicePhase
import com.aos.agent.ui.voice.VoiceStatusLine
import com.aos.agent.ui.voice.VoiceUiState

/** 首页只有对话与语音两个动作。驾驶受限时不提供键盘入口或系统授权弹窗。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    systemInfo: SystemInfo,
    onChatClick: () -> Unit,
    onVoiceClick: () -> Unit,
    agentName: String = DEFAULT_AGENT_NAME,
    driveRestricted: Boolean = false,
    driveStateKnown: Boolean = true,
    provider: SystemInfoProvider? = null,
    voiceState: VoiceUiState = VoiceUiState(),
) {
    val snapshot = provider?.let { rememberSystemSnapshot(it, systemInfo) }
    val info = snapshot?.info ?: systemInfo
    val canRequestMic = voiceState.needsPermission && !driveRestricted
    Box(
        modifier = Modifier
            .fillMaxSize()
            .testTag("home_screen")
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(AOSSizing.safeZone),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.widthIn(max = AOSSizing.contentMaxWidth).fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(AOSSpacing.xl),
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(AOSSpacing.lg),
            ) {
                if (!driveRestricted) AOSBrandBadge(size = 80.dp)
                Text(
                    text = if (driveRestricted) stringResource(R.string.drive_mask_title)
                        else stringResource(R.string.home_greeting, agentName),
                    style = MaterialTheme.typography.displayLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(AOSSpacing.md),
            ) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(AOSSpacing.md, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(AOSSpacing.md),
                ) {
                    if (!driveRestricted) {
                        OpenChatButton(
                            onClick = onChatClick,
                            modifier = Modifier.align(Alignment.CenterVertically),
                        )
                    }
                    VoiceMicButton(
                        phase = voiceState.phase,
                        enabled = voiceState.usable || canRequestMic,
                        onClick = onVoiceClick,
                        modifier = Modifier.align(Alignment.CenterVertically),
                        targetSize = if (driveRestricted) AOSSizing.driveMic else AOSSizing.driveTarget,
                    )
                }
                if (!voiceState.usable) {
                    val reason = when {
                        canRequestMic -> R.string.home_mic_permission
                        voiceState.needsPermission -> R.string.voice_err_permission
                        else -> voiceState.blockedReasonRes ?: R.string.voice_err_no_service
                    }
                    Text(
                        text = stringResource(reason),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                } else if (voiceState.phase != VoicePhase.IDLE || voiceState.suspendedByFocus || voiceState.noticeRes != null) {
                    VoiceStatusLine(voiceState)
                }
            }
            FlowRow(
                modifier = Modifier.fillMaxWidth().padding(top = AOSSpacing.sm),
                horizontalArrangement = Arrangement.spacedBy(AOSSpacing.md, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(AOSSpacing.md),
            ) {
                if (!driveRestricted) {
                    StatusPill(
                        label = stringResource(R.string.status_drive_mode),
                        value = stringResource(
                            if (driveStateKnown) R.string.status_drive_mode_parked
                            else R.string.status_drive_mode_unknown,
                        ),
                        tone = if (driveStateKnown) AOSStatusTone.SUCCESS else AOSStatusTone.WARNING,
                    )
                }
                StatusPill(
                    label = stringResource(R.string.label_network),
                    value = AOSLabels.networkLabel(info.networkTransport),
                    tone = networkStatusTone(info.networkTransport),
                )
                val level = info.battery.levelPercent
                val (battery, batteryTone) = when {
                    level != null && info.battery.charging == true ->
                        stringResource(R.string.home_charging, level) to AOSStatusTone.SUCCESS
                    level != null ->
                        "$level%" to if (level <= 20) AOSStatusTone.WARNING else AOSStatusTone.INFO
                    snapshot?.batteryStatus == DegradeStatus.PermissionDenied ->
                        stringResource(R.string.home_power_denied) to AOSStatusTone.WARNING
                    else ->
                        stringResource(R.string.value_unavailable) to AOSStatusTone.NEUTRAL
                }
                StatusPill(
                    label = stringResource(R.string.label_battery_level),
                    value = battery,
                    tone = batteryTone,
                )
            }
        }
    }
}

private fun networkStatusTone(transport: NetworkTransport): AOSStatusTone = when (transport) {
    NetworkTransport.WIFI,
    NetworkTransport.CELLULAR,
    NetworkTransport.ETHERNET,
    -> AOSStatusTone.SUCCESS
    NetworkTransport.OTHER -> AOSStatusTone.INFO
    NetworkTransport.NONE,
    NetworkTransport.UNAVAILABLE,
    -> AOSStatusTone.WARNING
}

@Composable
private fun OpenChatButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = tween(100),
        label = "openChatPress",
    )
    Row(
        modifier = modifier
            .scale(scale)
            .widthIn(min = 340.dp, max = 440.dp)
            .heightIn(min = AOSSizing.driveTarget)
            .clip(CircleShape)
            .background(colors.surface)
            .border(AOSSizing.borderWidth, colors.outline, CircleShape)
            .clickable(
                role = Role.Button,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
            .padding(start = 16.dp, end = 24.dp, top = 12.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(AOSSpacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(CircleShape)
                .background(colors.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_nav_chat),
                contentDescription = null,
                modifier = Modifier.size(AOSSizing.iconSize),
                tint = colors.primary,
            )
        }
        Text(
            text = stringResource(R.string.home_open_chat),
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            color = colors.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        BrowserIcons.Forward(
            tint = colors.primary,
            size = AOSSizing.chevronSize,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StatusPill(
    label: String,
    value: String,
    tone: AOSStatusTone,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(colors.surface)
            .border(AOSSizing.hairline, colors.outlineVariant, CircleShape)
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = 18.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(AOSSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AOSStatusDot(tone)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(AOSSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(AOSSpacing.xxs),
        ) {
            Text(
                text = label,
                modifier = Modifier.align(Alignment.CenterVertically),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
            Text(
                text = value,
                modifier = Modifier.align(Alignment.CenterVertically),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = colors.onSurface,
            )
        }
    }
}
