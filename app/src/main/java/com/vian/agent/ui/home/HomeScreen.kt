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
import com.vian.agent.core.moss.MossLiveUiState
import com.vian.agent.core.skydive.SkydiveHudState
import com.vian.agent.core.skydive.SkydivePhase
import com.vian.agent.data.store.DEFAULT_AGENT_NAME
import com.vian.agent.system.NetworkTransport
import com.vian.agent.system.SystemInfo
import com.vian.agent.system.SystemInfoProvider
import com.vian.agent.system.vehicle.VehicleStatus
import com.vian.agent.ui.browser.BrowserIcons
import com.vian.agent.ui.components.VianBrandBadge
import com.vian.agent.ui.components.VianLabels
import com.vian.agent.ui.components.VianSecondaryButton
import com.vian.agent.ui.components.VianStatusDot
import com.vian.agent.ui.components.VianStatusTone
import com.vian.agent.ui.live.MossLiveStatusStrip
import com.vian.agent.ui.live.SkydiveInAppBanner
import com.vian.agent.ui.state.rememberSystemSnapshot
import com.vian.agent.ui.theme.VianSizing
import com.vian.agent.ui.theme.VianSpacing
import com.vian.agent.ui.voice.VoiceMicButton
import com.vian.agent.ui.voice.VoicePhase
import com.vian.agent.ui.voice.VoiceStatusLine
import com.vian.agent.ui.voice.VoiceUiState

/** 车辆运动状态和系统交互限制分别展示。驾驶受限时不提供键盘入口或系统授权弹窗。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    systemInfo: SystemInfo,
    onChatClick: () -> Unit,
    onVoiceClick: () -> Unit,
    agentName: String = DEFAULT_AGENT_NAME,
    driveRestricted: Boolean = false,
    vehicleStatus: VehicleStatus = VehicleStatus(),
    onVehiclePermissionClick: (() -> Unit)? = null,
    provider: SystemInfoProvider? = null,
    voiceState: VoiceUiState = VoiceUiState(),
    mossLiveMode: Boolean = false,
    mossConfigured: Boolean = false,
    mossState: MossLiveUiState = MossLiveUiState(),
    skydiveHudState: SkydiveHudState = SkydiveHudState(),
    onMossConnect: () -> Unit = {},
    onMossDisconnect: () -> Unit = {},
    onMossToggleMute: () -> Unit = {},
    onMossInterrupt: () -> Unit = {},
    onOpenMossSettings: (() -> Unit)? = null,
    onOpenCarControlSettings: (() -> Unit)? = null,
    onStopSkydive: () -> Unit = {},
    onConfirmSkydive: (String, Boolean) -> Unit = { _, _ -> },
) {
    val info = provider?.let { rememberSystemSnapshot(it, systemInfo) } ?: systemInfo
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
                VianLabels.vehicleLabels(vehicleStatus, restricted = driveRestricted).forEach { item ->
                    StatusPill(label = item.label, value = item.value, tone = item.tone)
                }
                StatusPill(
                    label = stringResource(R.string.label_network),
                    value = VianLabels.networkLabel(info.networkTransport),
                    tone = networkStatusTone(info.networkTransport),
                )
            }
            if (!driveRestricted && onVehiclePermissionClick != null) {
                VianSecondaryButton(
                    text = stringResource(R.string.vehicle_permission_action),
                    onClick = onVehiclePermissionClick,
                )
            }
            if (skydiveHudState.phase != SkydivePhase.IDLE) {
                SkydiveInAppBanner(
                    hudState = skydiveHudState,
                    onStop = onStopSkydive,
                    onConfirm = onConfirmSkydive,
                )
            }
            if (!driveRestricted && (mossLiveMode || mossState.isSessionActive)) {
                MossLiveStatusStrip(
                    mossState = mossState,
                    configured = mossConfigured,
                    onConnect = onMossConnect,
                    onDisconnect = onMossDisconnect,
                    onToggleMute = onMossToggleMute,
                    onInterrupt = onMossInterrupt,
                    onOpenSettings = { onOpenMossSettings?.invoke() },
                )
            } else if (!driveRestricted && (onOpenMossSettings != null || onOpenCarControlSettings != null)) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(VianSpacing.md, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(VianSpacing.sm),
                ) {
                    if (onOpenMossSettings != null) {
                        VianSecondaryButton(
                            text = stringResource(R.string.home_moss_live_ready),
                            onClick = onOpenMossSettings,
                        )
                    }
                    if (onOpenCarControlSettings != null) {
                        VianSecondaryButton(
                            text = stringResource(R.string.home_car_control_entry),
                            onClick = onOpenCarControlSettings,
                        )
                    }
                }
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
