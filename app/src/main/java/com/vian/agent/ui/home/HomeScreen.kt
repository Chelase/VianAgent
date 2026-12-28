package com.vian.agent.ui.home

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
import com.vian.agent.R
import com.vian.agent.core.tools.DegradeStatus
import com.vian.agent.data.store.DEFAULT_AGENT_NAME
import com.vian.agent.system.NetworkTransport
import com.vian.agent.system.SystemInfo
import com.vian.agent.system.SystemInfoProvider
import com.vian.agent.ui.browser.BrowserIcons
import com.vian.agent.ui.components.VianBrandBadge
import com.vian.agent.ui.components.VianLabels
import com.vian.agent.ui.components.VianStatusDot
import com.vian.agent.ui.components.VianStatusTone
import com.vian.agent.ui.state.rememberSystemSnapshot
import com.vian.agent.ui.theme.VianSizing
import com.vian.agent.ui.theme.VianSpacing
import com.vian.agent.ui.voice.VoiceMicButton
import com.vian.agent.ui.voice.VoicePhase
import com.vian.agent.ui.voice.VoiceStatusLine
import com.vian.agent.ui.voice.VoiceUiState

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
            .padding(VianSizing.safeZone),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.widthIn(max = VianSizing.contentMaxWidth).fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(VianSpacing.xl),
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(VianSpacing.lg),
            ) {
                if (!driveRestricted) VianBrandBadge(size = 80.dp)
                Text(
                    text = if (driveRestricted) stringResource(R.string.drive_mask_title)
                        else stringResource(
                            R.string.home_greeting,
                            if (agentName == DEFAULT_AGENT_NAME) stringResource(R.string.app_name) else agentName,
                        ),
                    style = MaterialTheme.typography.displayLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(VianSpacing.md),
            ) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(VianSpacing.md, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(VianSpacing.md),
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
                        targetSize = if (driveRestricted) VianSizing.driveMic else VianSizing.driveTarget,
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
                modifier = Modifier.fillMaxWidth().padding(top = VianSpacing.sm),
                horizontalArrangement = Arrangement.spacedBy(VianSpacing.md, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(VianSpacing.md),
            ) {
                if (!driveRestricted) {
                    StatusPill(
                        label = stringResource(R.string.status_drive_mode),
                        value = stringResource(
                            if (driveStateKnown) R.string.status_drive_mode_parked
                            else R.string.status_drive_mode_unknown,
                        ),
                        tone = if (driveStateKnown) VianStatusTone.SUCCESS else VianStatusTone.WARNING,
                    )
                }
                StatusPill(
                    label = stringResource(R.string.label_network),
                    value = VianLabels.networkLabel(info.networkTransport),
                    tone = networkStatusTone(info.networkTransport),
                )
                val level = info.battery.levelPercent
                val (battery, batteryTone) = when {
                    level != null && info.battery.charging == true ->
                        stringResource(R.string.home_charging, level) to VianStatusTone.SUCCESS
                    level != null ->
                        "$level%" to if (level <= 20) VianStatusTone.WARNING else VianStatusTone.INFO
                    snapshot?.batteryStatus == DegradeStatus.PermissionDenied ->
                        stringResource(R.string.home_power_denied) to VianStatusTone.WARNING
                    else ->
                        stringResource(R.string.value_unavailable) to VianStatusTone.NEUTRAL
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

private fun networkStatusTone(transport: NetworkTransport): VianStatusTone = when (transport) {
    NetworkTransport.WIFI,
    NetworkTransport.CELLULAR,
    NetworkTransport.ETHERNET,
    -> VianStatusTone.SUCCESS
    NetworkTransport.OTHER -> VianStatusTone.INFO
    NetworkTransport.NONE,
    NetworkTransport.UNAVAILABLE,
    -> VianStatusTone.WARNING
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
            .heightIn(min = VianSizing.driveTarget)
            .clip(CircleShape)
            .background(colors.surface)
            .border(VianSizing.borderWidth, colors.outline, CircleShape)
            .clickable(
                role = Role.Button,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
            .padding(start = 16.dp, end = 24.dp, top = 12.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(VianSpacing.md),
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
                modifier = Modifier.size(VianSizing.iconSize),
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
            size = VianSizing.chevronSize,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StatusPill(
    label: String,
    value: String,
    tone: VianStatusTone,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(colors.surface)
            .border(VianSizing.hairline, colors.outlineVariant, CircleShape)
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = 18.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(VianSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        VianStatusDot(tone)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(VianSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(VianSpacing.xxs),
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
