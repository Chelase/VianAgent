package com.vian.agent.ui.home

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vian.agent.R
import com.vian.agent.core.carplay.CarPlayConnectionState
import com.vian.agent.core.carplay.CarPlayUiSnapshot
import com.vian.agent.core.moss.MossLiveConfig
import com.vian.agent.core.moss.MossLiveUiState
import com.vian.agent.core.moss.MossSessionPhase
import com.vian.agent.core.skydive.SkydiveHudState
import com.vian.agent.core.skydive.SkydivePhase
import com.vian.agent.core.tools.DegradeStatus
import com.vian.agent.system.NetworkTransport
import com.vian.agent.system.SystemInfo
import com.vian.agent.system.SystemInfoProvider
import com.vian.agent.system.vehicle.VehicleMotion
import com.vian.agent.system.vehicle.VehicleStatus
import com.vian.agent.ui.browser.BrowserIcons
import com.vian.agent.ui.components.CockpitActionButton
import com.vian.agent.ui.components.CockpitButtonStyle
import com.vian.agent.ui.components.CockpitPanel
import com.vian.agent.ui.components.CockpitSurfaceTone
import com.vian.agent.ui.components.CockpitWell
import com.vian.agent.ui.components.VianBrandBadge
import com.vian.agent.ui.components.VianLabels
import com.vian.agent.ui.components.VianRowDivider
import com.vian.agent.ui.components.VianStatusBadge
import com.vian.agent.ui.components.VianStatusDot
import com.vian.agent.ui.components.VianStatusTone
import com.vian.agent.ui.live.MossAcousticOrb
import com.vian.agent.ui.live.SkydiveInAppBanner
import com.vian.agent.ui.state.rememberSystemSnapshot
import com.vian.agent.ui.theme.VianDataText
import com.vian.agent.ui.theme.VianSizing
import com.vian.agent.ui.theme.VianSpacing
import com.vian.agent.ui.theme.VianTheme

/**
 * Vian Mira 蓝白原生工作台首页：
 * 面向 1920×1080 车机宽屏（可用内容区 1736×912dp）的非对称双区座舱仪表台：
 * - 左侧（~56%）：天蓝微晕 MOSS-Live 声学核心主舞台 + 蓝白宝石光球 + 冷雾蓝实时字幕舱 + 蔚蓝底部操作坞
 * - 右侧（~44%）：双色蓝青能源续航英雄仪表 + 车速/总里程浮白精密双表 + 系统互联状态条
 *
 * 驾驶受限（driveRestricted）时自动切换高对比驾驶聚焦布局，隐藏对话/设置/授权入口，
 * 仅保留声学核心与精简运动/能源读数；所有车辆数据如实呈现，绝不虚构或拼接续航。
 */
@Composable
fun HomeScreen(
    systemInfo: SystemInfo,
    onChatClick: () -> Unit,
    onVoiceClick: () -> Unit,
    assistantName: String = MossLiveConfig.DEFAULT_PERSONA_NAME,
    driveRestricted: Boolean = false,
    vehicleStatus: VehicleStatus = VehicleStatus(),
    onVehiclePermissionClick: (() -> Unit)? = null,
    provider: SystemInfoProvider? = null,
    hasMicPermission: Boolean = true,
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
    carPlaySnapshot: CarPlayUiSnapshot = CarPlayUiSnapshot(),
    onCarPlayClick: (() -> Unit)? = null,
) {
    val info = provider?.let { rememberSystemSnapshot(it, systemInfo) } ?: systemInfo
    val displayName = if (assistantName == MossLiveConfig.DEFAULT_PERSONA_NAME) {
        stringResource(R.string.app_name)
    } else {
        assistantName
    }
    val micEnabled = mossState.isSessionActive ||
        (mossConfigured && (hasMicPermission || !driveRestricted)) ||
        (!mossConfigured && !driveRestricted)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .testTag("home_screen")
            .background(MaterialTheme.colorScheme.background),
    ) {
        val finiteHeight = constraints.hasBoundedHeight && maxHeight != Dp.Infinity
        val widescreen = maxWidth >= 1100.dp && (!finiteHeight || maxHeight >= 680.dp)
        val narrowStack = maxWidth < 520.dp
        val stageHeight = if (finiteHeight) (maxHeight - 40.dp).coerceAtLeast(700.dp) else 820.dp

        Box(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = VianSizing.safeZone, vertical = 20.dp),
        ) {
            if (widescreen) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(stageHeight),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    CoPilotLiveStage(
                        modifier = Modifier
                            .weight(if (driveRestricted) 0.60f else 0.56f)
                            .fillMaxHeight(),
                        displayName = displayName,
                        driveRestricted = driveRestricted,
                        hasMicPermission = hasMicPermission,
                        mossConfigured = mossConfigured,
                        mossState = mossState,
                        micEnabled = micEnabled,
                        skydiveHudState = skydiveHudState,
                        compact = false,
                        onVoiceClick = onVoiceClick,
                        onChatClick = onChatClick,
                        onMossDisconnect = onMossDisconnect,
                        onMossToggleMute = onMossToggleMute,
                        onMossInterrupt = onMossInterrupt,
                        onOpenMossSettings = onOpenMossSettings,
                        onOpenCarControlSettings = onOpenCarControlSettings,
                        onStopSkydive = onStopSkydive,
                        onConfirmSkydive = onConfirmSkydive,
                    )

                    TelemetryInstrumentDeck(
                        modifier = Modifier
                            .weight(if (driveRestricted) 0.40f else 0.44f)
                            .fillMaxHeight(),
                        info = info,
                        vehicleStatus = vehicleStatus,
                        driveRestricted = driveRestricted,
                        mossConfigured = mossConfigured,
                        mossState = mossState,
                        carPlaySnapshot = carPlaySnapshot,
                        fillHeight = true,
                        narrowStack = false,
                        onVehiclePermissionClick = onVehiclePermissionClick,
                        onOpenMossSettings = onOpenMossSettings,
                        onCarPlayClick = onCarPlayClick,
                    )
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    CoPilotLiveStage(
                        modifier = Modifier.fillMaxWidth(),
                        displayName = displayName,
                        driveRestricted = driveRestricted,
                        hasMicPermission = hasMicPermission,
                        mossConfigured = mossConfigured,
                        mossState = mossState,
                        micEnabled = micEnabled,
                        skydiveHudState = skydiveHudState,
                        compact = true,
                        onVoiceClick = onVoiceClick,
                        onChatClick = onChatClick,
                        onMossDisconnect = onMossDisconnect,
                        onMossToggleMute = onMossToggleMute,
                        onMossInterrupt = onMossInterrupt,
                        onOpenMossSettings = onOpenMossSettings,
                        onOpenCarControlSettings = onOpenCarControlSettings,
                        onStopSkydive = onStopSkydive,
                        onConfirmSkydive = onConfirmSkydive,
                    )

                    TelemetryInstrumentDeck(
                        modifier = Modifier.fillMaxWidth(),
                        info = info,
                        vehicleStatus = vehicleStatus,
                        driveRestricted = driveRestricted,
                        mossConfigured = mossConfigured,
                        mossState = mossState,
                        carPlaySnapshot = carPlaySnapshot,
                        fillHeight = false,
                        narrowStack = narrowStack,
                        onVehiclePermissionClick = onVehiclePermissionClick,
                        onOpenMossSettings = onOpenMossSettings,
                        onCarPlayClick = onCarPlayClick,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CoPilotLiveStage(
    displayName: String,
    driveRestricted: Boolean,
    hasMicPermission: Boolean,
    mossConfigured: Boolean,
    mossState: MossLiveUiState,
    micEnabled: Boolean,
    skydiveHudState: SkydiveHudState,
    compact: Boolean,
    onVoiceClick: () -> Unit,
    onChatClick: () -> Unit,
    onMossDisconnect: () -> Unit,
    onMossToggleMute: () -> Unit,
    onMossInterrupt: () -> Unit,
    onOpenMossSettings: (() -> Unit)?,
    onOpenCarControlSettings: (() -> Unit)?,
    onStopSkydive: () -> Unit,
    onConfirmSkydive: (String, Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val extended = VianTheme
    val hasSkydive = skydiveHudState.phase != SkydivePhase.IDLE ||
        skydiveHudState.pendingConfirm != null ||
        !skydiveHudState.lastError.isNullOrBlank()

    // 主舞台始终带有 Mira 蔚蓝柔和顶部晕染；仅工具执行或驾驶模式高警示时切琥珀
    val stageTone = when {
        !mossState.activeToolName.isNullOrBlank() && mossState.isSessionActive -> CockpitSurfaceTone.AMBER
        else -> CockpitSurfaceTone.ACCENT
    }
    val (badgeLabel, badgeTone) = mossBadgeMeta(mossState, mossConfigured)
    val orbActionLabel = stringResource(
        when {
            mossState.isAssistantSpeaking -> R.string.moss_action_interrupt
            mossState.isSessionActive -> R.string.moss_action_stop
            else -> R.string.moss_action_start
        },
    )

    val orbSize = when {
        compact -> if (driveRestricted) 176.dp else 156.dp
        driveRestricted -> 240.dp
        hasSkydive -> 168.dp
        else -> 216.dp
    }

    CockpitPanel(
        modifier = modifier,
        tone = stageTone,
        cornerRadius = VianSizing.panelCorner,
        contentPadding = PaddingValues(VianSizing.panelPadding),
    ) {
        // 顶部栏：双色蔚蓝品牌徽章 + 问候/驾驶标题 + MOSS 状态铭牌
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(VianSpacing.md),
        ) {
            if (!driveRestricted) {
                VianBrandBadge(size = 46.dp, tonal = false)
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = stringResource(
                        if (driveRestricted) R.string.home_driving_eyebrow else R.string.home_copilot_eyebrow,
                    ),
                    style = VianDataText.instrumentLabel,
                    color = if (driveRestricted) extended.amberAccent else colors.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (driveRestricted) {
                        stringResource(R.string.drive_mask_title)
                    } else {
                        stringResource(R.string.home_greeting, displayName)
                    },
                    style = if (compact) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.headlineMedium,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            VianStatusBadge(text = badgeLabel, tone = badgeTone)
        }

        // 中央核心区：天蓝环境晕 + 蓝白声学核心光球 + 实时字幕舱 + 通话控制键
        val centerModifier = if (compact) {
            Modifier
                .fillMaxWidth()
                .padding(vertical = VianSpacing.lg)
        } else {
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(vertical = VianSpacing.md)
        }
        val glowPrimary = colors.primary
        val glowSecondary = colors.secondary
        val glowAlpha = if (extended.isDark) 0.16f else 0.13f

        Column(
            modifier = centerModifier.drawBehind {
                val center = Offset(size.width * 0.5f, size.height * 0.42f)
                val radius = size.minDimension * 0.62f
                drawCircle(
                    brush = Brush.radialGradient(
                        0.0f to glowPrimary.copy(alpha = glowAlpha),
                        0.45f to glowSecondary.copy(alpha = glowAlpha * 0.45f),
                        1.0f to Color.Transparent,
                        center = center,
                        radius = radius,
                    ),
                    radius = radius,
                    center = center,
                )
            },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(VianSpacing.md, Alignment.CenterVertically),
        ) {
            InteractiveAcousticCore(
                mossState = mossState,
                configured = mossConfigured,
                enabled = micEnabled,
                size = orbSize,
                actionLabel = orbActionLabel,
                onClick = {
                    if (!mossConfigured && !driveRestricted && onOpenMossSettings != null) {
                        onOpenMossSettings()
                    } else {
                        onVoiceClick()
                    }
                },
            )

            val phaseHeadline = mossHeadlineText(mossState, mossConfigured)
            Text(
                text = phaseHeadline,
                style = MaterialTheme.typography.titleLarge,
                color = when {
                    mossState.phase == MossSessionPhase.ERROR -> extended.statusError
                    !mossState.activeToolName.isNullOrBlank() && mossState.isSessionActive -> extended.amberAccent
                    mossState.isSessionActive -> colors.primary
                    else -> colors.onSurface
                },
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            LiveCaptionTray(
                mossState = mossState,
                mossConfigured = mossConfigured,
                hasMicPermission = hasMicPermission,
                driveRestricted = driveRestricted,
                modifier = Modifier
                    .widthIn(max = 680.dp)
                    .fillMaxWidth(),
            )

            if (mossState.isSessionActive) {
                val actionMinHeight = if (driveRestricted) VianSizing.driveTarget else VianSizing.touchTarget
                val canToggleMute = mossState.phase == MossSessionPhase.READY ||
                    mossState.phase == MossSessionPhase.PAUSED
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(VianSpacing.md, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(VianSpacing.sm),
                ) {
                    CockpitActionButton(
                        text = stringResource(if (mossState.isMuted) R.string.home_moss_unmute else R.string.home_moss_mute),
                        onClick = onMossToggleMute,
                        enabled = canToggleMute,
                        style = if (mossState.isMuted) CockpitButtonStyle.AMBER else CockpitButtonStyle.SECONDARY,
                        minHeight = actionMinHeight,
                    )
                    if (mossState.isAssistantSpeaking) {
                        CockpitActionButton(
                            text = stringResource(R.string.moss_action_interrupt),
                            onClick = onMossInterrupt,
                            style = CockpitButtonStyle.PRIMARY,
                            minHeight = actionMinHeight,
                        )
                    }
                    CockpitActionButton(
                        text = stringResource(R.string.home_moss_hangup),
                        onClick = onMossDisconnect,
                        style = CockpitButtonStyle.DANGER,
                        minHeight = actionMinHeight,
                    )
                }
            }

            if (hasSkydive) {
                SkydiveInAppBanner(
                    hudState = skydiveHudState,
                    onStop = onStopSkydive,
                    onConfirm = onConfirmSkydive,
                )
            }
        }

        // 底部硬件操作坞（驾驶受限时完全隐藏）
        if (!driveRestricted) {
            VianRowDivider()
            Spacer(modifier = Modifier.height(VianSpacing.md))
            val secondaryAction: Pair<String, () -> Unit>? = when {
                !mossConfigured && onOpenMossSettings != null ->
                    stringResource(R.string.home_moss_configure) to onOpenMossSettings
                onOpenCarControlSettings != null ->
                    stringResource(R.string.home_car_control_entry) to onOpenCarControlSettings
                onOpenMossSettings != null ->
                    stringResource(R.string.home_moss_settings) to onOpenMossSettings
                else -> null
            }
            val secondaryStyle = if (!mossConfigured && onOpenMossSettings != null) {
                CockpitButtonStyle.AMBER
            } else {
                CockpitButtonStyle.SECONDARY
            }

            if (compact) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(VianSpacing.sm),
                ) {
                    CockpitActionButton(
                        text = stringResource(R.string.home_open_chat),
                        onClick = onChatClick,
                        modifier = Modifier.fillMaxWidth(),
                        style = CockpitButtonStyle.PRIMARY,
                        minHeight = 76.dp,
                        leadingIcon = { tint ->
                            Icon(
                                painter = painterResource(R.drawable.ic_nav_chat),
                                contentDescription = null,
                                tint = tint,
                                modifier = Modifier.size(24.dp),
                            )
                        },
                        trailingContent = { tint ->
                            BrowserIcons.Forward(tint = tint, size = 18.dp)
                        },
                    )
                    if (secondaryAction != null) {
                        CockpitActionButton(
                            text = secondaryAction.first,
                            onClick = secondaryAction.second,
                            modifier = Modifier.fillMaxWidth(),
                            style = secondaryStyle,
                            minHeight = 76.dp,
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(VianSpacing.md),
                ) {
                    CockpitActionButton(
                        text = stringResource(R.string.home_open_chat),
                        onClick = onChatClick,
                        modifier = Modifier.weight(if (secondaryAction != null) 1.15f else 1f),
                        style = CockpitButtonStyle.PRIMARY,
                        minHeight = 80.dp,
                        leadingIcon = { tint ->
                            Icon(
                                painter = painterResource(R.drawable.ic_nav_chat),
                                contentDescription = null,
                                tint = tint,
                                modifier = Modifier.size(24.dp),
                            )
                        },
                        trailingContent = { tint ->
                            BrowserIcons.Forward(tint = tint, size = 18.dp)
                        },
                    )
                    if (secondaryAction != null) {
                        CockpitActionButton(
                            text = secondaryAction.first,
                            onClick = secondaryAction.second,
                            modifier = Modifier.weight(0.85f),
                            style = secondaryStyle,
                            minHeight = 80.dp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun InteractiveAcousticCore(
    mossState: MossLiveUiState,
    configured: Boolean,
    enabled: Boolean,
    size: Dp,
    actionLabel: String,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.96f else 1f,
        animationSpec = tween(90),
        label = "homeOrbScale",
    )

    Box(
        modifier = Modifier
            .size(size)
            .scale(scale)
            .alpha(if (enabled) 1f else 0.56f)
            .clip(CircleShape)
            .clickable(
                enabled = enabled,
                role = Role.Button,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
            .semantics { contentDescription = actionLabel },
        contentAlignment = Alignment.Center,
    ) {
        MossAcousticOrb(
            mossState = mossState,
            size = size,
            configured = configured,
            onClick = null,
        )
    }
}

@Composable
private fun LiveCaptionTray(
    mossState: MossLiveUiState,
    mossConfigured: Boolean,
    hasMicPermission: Boolean,
    driveRestricted: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val extended = VianTheme
    val hasUser = mossState.liveUserTranscript.isNotBlank()
    val hasAssistant = mossState.liveAssistantTranscript.isNotBlank()
    val canRequestMic = !hasMicPermission && !driveRestricted

    val singleLineHint = when {
        !mossState.errorMessage.isNullOrBlank() -> mossState.errorMessage
        mossState.isSuspendedByFocus -> stringResource(R.string.moss_status_focus_suspended)
        !mossState.activeToolName.isNullOrBlank() && mossState.isSessionActive ->
            stringResource(R.string.moss_status_tool, mossState.activeToolName)
        mossState.phase == MossSessionPhase.CONNECTING -> stringResource(R.string.moss_status_connecting)
        mossState.phase == MossSessionPhase.RECONNECTING -> stringResource(R.string.moss_status_reconnecting)
        mossState.isMuted && mossState.isSessionActive -> stringResource(R.string.moss_status_muted)
        mossState.phase == MossSessionPhase.PAUSED -> stringResource(R.string.moss_status_paused)
        mossState.isAssistantSpeaking -> stringResource(R.string.moss_status_speaking)
        mossState.isSessionActive -> stringResource(R.string.home_orb_active_hint)
        !mossConfigured -> stringResource(R.string.moss_live_not_configured)
        canRequestMic -> stringResource(R.string.home_mic_permission)
        !hasMicPermission -> stringResource(R.string.moss_live_permission_needed)
        driveRestricted -> stringResource(R.string.home_drive_orb_hint)
        else -> stringResource(R.string.home_orb_tap_hint)
    }

    val borderOverride = when {
        !mossState.errorMessage.isNullOrBlank() -> extended.statusError.copy(alpha = 0.55f)
        !mossState.activeToolName.isNullOrBlank() && mossState.isSessionActive -> extended.amberAccent.copy(alpha = 0.55f)
        mossState.isSessionActive -> colors.primary.copy(alpha = 0.42f)
        !mossConfigured || !hasMicPermission -> extended.amberAccent.copy(alpha = 0.40f)
        else -> colors.primary.copy(alpha = 0.22f)
    }

    CockpitWell(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
        borderColor = borderOverride,
    ) {
        if (hasUser || hasAssistant) {
            Column(verticalArrangement = Arrangement.spacedBy(VianSpacing.xs)) {
                if (hasUser) {
                    Text(
                        text = stringResource(R.string.home_transcript_user_prefix) + mossState.liveUserTranscript.trim(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (hasAssistant) {
                    Text(
                        text = stringResource(R.string.home_transcript_assistant_prefix) + mossState.liveAssistantTranscript.trim(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.primary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        } else {
            Text(
                text = singleLineHint,
                modifier = Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.bodySmall,
                color = when {
                    !mossState.errorMessage.isNullOrBlank() -> extended.statusError
                    !mossState.activeToolName.isNullOrBlank() && mossState.isSessionActive -> extended.amberAccent
                    !mossConfigured || !hasMicPermission -> extended.amberAccent
                    else -> colors.onSurfaceVariant
                },
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun TelemetryInstrumentDeck(
    info: SystemInfo,
    vehicleStatus: VehicleStatus,
    driveRestricted: Boolean,
    mossConfigured: Boolean,
    mossState: MossLiveUiState,
    carPlaySnapshot: CarPlayUiSnapshot,
    fillHeight: Boolean,
    narrowStack: Boolean,
    onVehiclePermissionClick: (() -> Unit)?,
    onOpenMossSettings: (() -> Unit)?,
    onCarPlayClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // 模块 1：能源与续航英雄仪表（驻车/行驶共用，严格如实表达）
        EnergyRangeHeroPanel(
            vehicleStatus = vehicleStatus,
            driveRestricted = driveRestricted,
            narrowStack = narrowStack,
            modifier = if (fillHeight) Modifier.fillMaxWidth().weight(1.22f) else Modifier.fillMaxWidth(),
        )

        // 模块 2：车速与总里程精密双仪表（仅非驾驶受限展示，遵循驾驶安全信息降噪约束）
        if (!driveRestricted) {
            SpeedAndOdometerRow(
                vehicleStatus = vehicleStatus,
                fillHeight = fillHeight,
                narrowStack = narrowStack,
                modifier = if (fillHeight) Modifier.fillMaxWidth().weight(0.86f) else Modifier.fillMaxWidth(),
            )
        }

        // 模块 3：系统互联、MOSS 与 CarPlay 状态条（+ 可选车况授权按钮）
        SystemConnectivityPanel(
            info = info,
            driveRestricted = driveRestricted,
            mossConfigured = mossConfigured,
            mossState = mossState,
            carPlaySnapshot = carPlaySnapshot,
            narrowStack = narrowStack,
            onVehiclePermissionClick = onVehiclePermissionClick,
            onOpenMossSettings = onOpenMossSettings,
            onCarPlayClick = onCarPlayClick,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun EnergyRangeHeroPanel(
    vehicleStatus: VehicleStatus,
    driveRestricted: Boolean,
    narrowStack: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val extended = VianTheme
    val (motionText, motionTone) = motionMeta(vehicleStatus.motion)
    val batteryPercent = vehicleStatus.battery.levelPercent
    val batteryTone = when {
        batteryPercent != null && batteryPercent <= 20 -> VianStatusTone.WARNING
        batteryPercent != null -> VianStatusTone.INFO
        vehicleStatus.battery.unavailableStatus == DegradeStatus.PermissionDenied -> VianStatusTone.WARNING
        else -> VianStatusTone.NEUTRAL
    }

    // 遵循 VianLabels 车况诚实规则：独立呈现纯电/燃油续航，绝不相加；有燃油读数时独立呈现。
    val liters = vehicleStatus.fuelLiters?.let { stringResource(R.string.vehicle_fuel_liters, it) }
    val fuelPct = vehicleStatus.fuelPercent?.let { stringResource(R.string.vehicle_percent, it) }
    val fuelDisplay = if (liters != null && fuelPct != null && !driveRestricted) {
        stringResource(R.string.vehicle_fuel_combined, liters, fuelPct)
    } else {
        fuelPct ?: liters
    }

    data class RangeTileData(val label: String, val value: String, val accent: Color, val highlightValue: Boolean = false)
    val rangeTiles = buildList {
        if (!driveRestricted || batteryPercent == null) {
            vehicleStatus.evRangeKm?.let {
                add(
                    RangeTileData(
                        label = stringResource(R.string.vehicle_ev_range),
                        value = stringResource(R.string.vehicle_distance_km, it),
                        accent = colors.primary,
                        highlightValue = true,
                    ),
                )
            }
        }
        if (!driveRestricted || fuelDisplay == null) {
            vehicleStatus.fuelRangeKm?.let {
                add(
                    RangeTileData(
                        label = stringResource(R.string.vehicle_fuel_range),
                        value = stringResource(R.string.vehicle_distance_km, it),
                        accent = colors.secondary,
                    ),
                )
            }
        }
        if (!driveRestricted && (vehicleStatus.rangeKm != null || (vehicleStatus.evRangeKm == null && vehicleStatus.fuelRangeKm == null))) {
            add(
                RangeTileData(
                    label = stringResource(R.string.vehicle_range),
                    value = vehicleStatus.rangeKm?.let { stringResource(R.string.vehicle_distance_km, it) }
                        ?: missingReasonText(vehicleStatus.missing["RANGE_KM"]?.status),
                    accent = if (vehicleStatus.rangeKm != null) colors.primary else extended.textTertiary,
                    highlightValue = vehicleStatus.rangeKm != null,
                ),
            )
        }
        if (fuelDisplay != null) {
            add(
                RangeTileData(
                    label = stringResource(R.string.vehicle_fuel),
                    value = fuelDisplay,
                    accent = colors.secondary,
                ),
            )
        }
    }

    CockpitPanel(
        modifier = modifier,
        eyebrow = stringResource(R.string.home_energy_eyebrow),
        title = stringResource(R.string.home_energy_title),
        tone = CockpitSurfaceTone.ELEVATED,
        cornerRadius = VianSizing.panelCorner,
        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 20.dp),
        headerTrailing = {
            VianStatusBadge(text = motionText, tone = motionTone)
        },
    ) {
        // 顶部双色蓝青精工装饰线
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(
                    Brush.horizontalGradient(
                        0.0f to colors.primary,
                        0.45f to colors.secondary,
                        1.0f to colors.primaryContainer.copy(alpha = 0.25f),
                    ),
                ),
        )
        Spacer(modifier = Modifier.height(14.dp))

        // 动力电池主读数（绝对不使用设备电池！）
        if (!driveRestricted || batteryPercent != null) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = stringResource(R.string.label_battery_level),
                            style = VianDataText.instrumentLabel,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                        )
                        if (batteryPercent != null) {
                            val formatted = stringResource(R.string.vehicle_percent, batteryPercent)
                            Text(
                                text = styledTelemetryValue(
                                    formatted = formatted,
                                    unitStyle = SpanStyle(
                                        fontSize = 26.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = colors.onSurfaceVariant,
                                    ),
                                ),
                                style = VianDataText.heroMetric,
                                color = if (batteryPercent <= 20) extended.amberAccent else colors.onSurface,
                                maxLines = 1,
                                softWrap = false,
                            )
                        } else {
                            Text(
                                text = missingReasonText(vehicleStatus.battery.unavailableStatus),
                                style = VianDataText.metricCompact,
                                color = if (batteryTone == VianStatusTone.WARNING) {
                                    extended.amberAccent
                                } else {
                                    extended.textTertiary
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                // 皇室蓝→天空青双色刻线能量进度条（低电<=20%转琥珀）
                EnergyPrecisionGauge(
                    progress = batteryPercent?.let { it / 100f },
                    startColor = when {
                        batteryPercent == null -> extended.textTertiary.copy(alpha = 0.25f)
                        batteryPercent <= 20 -> extended.amberAccent
                        else -> colors.primary
                    },
                    endColor = when {
                        batteryPercent == null -> extended.textTertiary.copy(alpha = 0.25f)
                        batteryPercent <= 20 -> extended.amberAccent
                        else -> colors.secondary
                    },
                )
            }
        }

        if (rangeTiles.isNotEmpty()) {
            Spacer(modifier = Modifier.height(16.dp))
            val rows = rangeTiles.chunked(if (narrowStack) 1 else 2)
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                rows.forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        pair.forEach { tile ->
                            CockpitWell(
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .width(3.5.dp)
                                            .height(14.dp)
                                            .clip(RoundedCornerShape(2.dp))
                                            .background(tile.accent),
                                    )
                                    Text(
                                        text = tile.label,
                                        style = VianDataText.instrumentLabel,
                                        color = colors.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = styledTelemetryValue(
                                        formatted = tile.value,
                                        unitStyle = SpanStyle(
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = colors.onSurfaceVariant,
                                        ),
                                    ),
                                    style = VianDataText.metricCompact,
                                    color = if (tile.highlightValue) colors.primary else colors.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EnergyPrecisionGauge(
    progress: Float?,
    startColor: Color,
    endColor: Color,
) {
    val extended = VianTheme
    val trackColor = extended.wellBackground
    val notchColor = extended.panelElevated.copy(alpha = 0.88f)
    val clamped = progress?.coerceIn(0f, 1f) ?: 0f

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(10.dp),
    ) {
        val radius = CornerRadius(size.height * 0.5f, size.height * 0.5f)
        drawRoundRect(color = trackColor, size = size, cornerRadius = radius)
        if (progress != null && clamped > 0f) {
            val fillWidth = (size.width * clamped).coerceAtLeast(size.height)
            drawRoundRect(
                brush = Brush.horizontalGradient(
                    listOf(startColor, endColor),
                    startX = 0f,
                    endX = fillWidth,
                ),
                size = Size(fillWidth, size.height),
                cornerRadius = radius,
            )
        }
        val notchStroke = 2.dp.toPx()
        listOf(0.20f, 0.40f, 0.60f, 0.80f).forEach { mark ->
            val x = size.width * mark
            drawLine(
                color = notchColor,
                start = Offset(x, 0f),
                end = Offset(x, size.height),
                strokeWidth = notchStroke,
            )
        }
    }
}

@Composable
private fun SpeedAndOdometerRow(
    vehicleStatus: VehicleStatus,
    fillHeight: Boolean,
    narrowStack: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val extended = VianTheme
    val speedFormatted = vehicleStatus.speedKmh?.let {
        if (it > 0 && it < 0.1) stringResource(R.string.vehicle_speed_crawling)
        else stringResource(R.string.vehicle_speed_kmh, it)
    } ?: missingReasonText(vehicleStatus.missing["SPEED_KMH"]?.status)

    val odometerFormatted = vehicleStatus.odometerKm?.let {
        stringResource(R.string.vehicle_distance_km, it)
    } ?: missingReasonText(vehicleStatus.missing["PERF_ODOMETER"]?.status)

    val speedCard: @Composable (Modifier) -> Unit = { cardModifier ->
        CockpitPanel(
            modifier = cardModifier,
            tone = CockpitSurfaceTone.PANEL,
            cornerRadius = VianSizing.cardCorner,
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .width(14.dp)
                        .height(3.5.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(
                            if (vehicleStatus.speedKmh != null) {
                                Brush.horizontalGradient(listOf(colors.primary, colors.secondary))
                            } else {
                                Brush.horizontalGradient(listOf(extended.textTertiary, extended.textTertiary))
                            },
                        ),
                )
                Text(
                    text = stringResource(R.string.vehicle_speed),
                    style = VianDataText.instrumentLabel,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = styledTelemetryValue(
                    formatted = speedFormatted,
                    unitStyle = SpanStyle(
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.onSurfaceVariant,
                    ),
                ),
                style = if (vehicleStatus.speedKmh != null) VianDataText.metric else VianDataText.metricCompact,
                color = if (vehicleStatus.speedKmh != null) colors.onSurface else extended.textTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.home_speed_caption),
                style = MaterialTheme.typography.bodySmall,
                color = extended.textTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }

    val odometerCard: @Composable (Modifier) -> Unit = { cardModifier ->
        CockpitPanel(
            modifier = cardModifier,
            tone = CockpitSurfaceTone.PANEL,
            cornerRadius = VianSizing.cardCorner,
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .width(14.dp)
                        .height(3.5.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(
                            if (vehicleStatus.odometerKm != null) colors.secondary else extended.textTertiary,
                        ),
                )
                Text(
                    text = stringResource(R.string.vehicle_odometer),
                    style = VianDataText.instrumentLabel,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = styledTelemetryValue(
                    formatted = odometerFormatted,
                    unitStyle = SpanStyle(
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.onSurfaceVariant,
                    ),
                ),
                style = VianDataText.metricCompact,
                color = if (vehicleStatus.odometerKm != null) colors.onSurface else extended.textTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.home_odometer_caption),
                style = MaterialTheme.typography.bodySmall,
                color = extended.textTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }

    if (narrowStack) {
        Column(
            modifier = modifier,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            speedCard(Modifier.fillMaxWidth())
            odometerCard(Modifier.fillMaxWidth())
        }
    } else {
        Row(
            modifier = modifier,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            val childMod = if (fillHeight) Modifier.weight(1f).fillMaxHeight() else Modifier.weight(1f)
            speedCard(childMod)
            odometerCard(childMod)
        }
    }
}

@Composable
private fun SystemConnectivityPanel(
    info: SystemInfo,
    driveRestricted: Boolean,
    mossConfigured: Boolean,
    mossState: MossLiveUiState,
    carPlaySnapshot: CarPlayUiSnapshot,
    narrowStack: Boolean,
    onVehiclePermissionClick: (() -> Unit)?,
    onOpenMossSettings: (() -> Unit)?,
    onCarPlayClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val (mossStatusText, mossTone) = mossBadgeMeta(mossState, mossConfigured)
    val (carPlayStatusText, carPlayTone) = carPlayStatusMeta(carPlaySnapshot)
    val networkTone = networkStatusTone(info.networkTransport)
    val mossSettingsClick = if (!driveRestricted) onOpenMossSettings else null
    val carPlayClick = if (!driveRestricted) onCarPlayClick else null
    val showCarPlay = !driveRestricted ||
        carPlaySnapshot.connectionState == CarPlayConnectionState.STREAM_ACTIVE ||
        carPlaySnapshot.connectionState == CarPlayConnectionState.APP_LAUNCHED

    val networkWell: @Composable (Modifier) -> Unit = { wellModifier ->
        CockpitWell(
            modifier = wellModifier.heightIn(min = VianSizing.touchTarget),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        ) {
            Text(
                text = stringResource(R.string.label_network),
                style = VianDataText.instrumentLabel,
                color = colors.onSurfaceVariant,
                maxLines = 1,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                VianStatusDot(networkTone)
                Text(
                    text = VianLabels.networkLabel(info.networkTransport),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }

    val mossWell: @Composable (Modifier) -> Unit = { wellModifier ->
        CockpitWell(
            modifier = wellModifier
                .heightIn(min = VianSizing.touchTarget)
                .then(
                    if (mossSettingsClick != null) {
                        Modifier.clickable(role = Role.Button, onClick = mossSettingsClick)
                    } else {
                        Modifier
                    },
                ),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
            borderColor = if (mossSettingsClick != null) colors.primary.copy(alpha = 0.24f) else null,
        ) {
            Text(
                text = stringResource(R.string.home_moss_live_ready),
                style = VianDataText.instrumentLabel,
                color = colors.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    VianStatusDot(mossTone)
                    Text(
                        text = mossStatusText,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (mossSettingsClick != null) {
                    BrowserIcons.Forward(tint = colors.primary, size = 15.dp)
                }
            }
        }
    }

    val carPlayWell: @Composable (Modifier) -> Unit = { wellModifier ->
        val carPlayHighlighted = carPlaySnapshot.connectionState != CarPlayConnectionState.NO_RECEIVER
        CockpitWell(
            modifier = wellModifier
                .testTag("home_carplay_tile")
                .heightIn(min = VianSizing.touchTarget)
                .then(
                    if (carPlayClick != null) {
                        Modifier.clickable(role = Role.Button, onClick = carPlayClick)
                    } else {
                        Modifier
                    },
                ),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
            borderColor = when {
                carPlayHighlighted -> colors.primary.copy(alpha = 0.30f)
                carPlayClick != null -> colors.primary.copy(alpha = 0.18f)
                else -> null
            },
        ) {
            Text(
                text = stringResource(R.string.home_carplay_label),
                style = VianDataText.instrumentLabel,
                color = if (carPlayHighlighted) colors.primary else colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    VianStatusDot(carPlayTone)
                    Text(
                        text = carPlayStatusText,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = if (carPlayHighlighted) colors.onSurface else colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (carPlayClick != null) {
                    BrowserIcons.Forward(
                        tint = if (carPlayHighlighted) colors.primary else colors.onSurfaceVariant,
                        size = 15.dp,
                    )
                }
            }
        }
    }

    CockpitPanel(
        modifier = modifier,
        eyebrow = stringResource(R.string.home_system_eyebrow),
        tone = CockpitSurfaceTone.PANEL,
        cornerRadius = VianSizing.cardCorner,
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
    ) {
        if (narrowStack) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                networkWell(Modifier.fillMaxWidth())
                if (!driveRestricted) mossWell(Modifier.fillMaxWidth())
                if (showCarPlay) carPlayWell(Modifier.fillMaxWidth())
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                networkWell(Modifier.weight(0.85f))
                if (!driveRestricted) mossWell(Modifier.weight(1f))
                if (showCarPlay) carPlayWell(Modifier.weight(1.15f))
            }
        }

        if (!driveRestricted && onVehiclePermissionClick != null) {
            Spacer(modifier = Modifier.height(12.dp))
            CockpitActionButton(
                text = stringResource(R.string.vehicle_permission_action),
                onClick = onVehiclePermissionClick,
                modifier = Modifier.fillMaxWidth(),
                style = CockpitButtonStyle.AMBER,
                minHeight = VianSizing.touchTarget,
            )
        }
    }
}

@Composable
private fun carPlayStatusMeta(snapshot: CarPlayUiSnapshot): Pair<String, VianStatusTone> =
    when (snapshot.connectionState) {
        CarPlayConnectionState.STREAM_ACTIVE ->
            stringResource(R.string.home_carplay_status_stream_active) to VianStatusTone.SUCCESS
        CarPlayConnectionState.APP_LAUNCHED ->
            stringResource(R.string.home_carplay_status_launched) to VianStatusTone.INFO
        CarPlayConnectionState.READY -> {
            val name = snapshot.activeReceiver?.spec?.displayName
                ?: stringResource(R.string.home_carplay_label)
            stringResource(R.string.home_carplay_status_ready, name) to VianStatusTone.INFO
        }
        CarPlayConnectionState.NO_RECEIVER ->
            stringResource(R.string.home_carplay_status_not_installed) to VianStatusTone.NEUTRAL
    }

@Composable
private fun motionMeta(motion: VehicleMotion): Pair<String, VianStatusTone> = when (motion) {
    VehicleMotion.Parked -> stringResource(R.string.status_drive_mode_parked) to VianStatusTone.SUCCESS
    VehicleMotion.Moving -> stringResource(R.string.status_drive_mode_driving) to VianStatusTone.INFO
    VehicleMotion.Stopped -> stringResource(R.string.vehicle_stopped) to VianStatusTone.INFO
    VehicleMotion.Unknown -> stringResource(R.string.status_drive_mode_unknown) to VianStatusTone.WARNING
}

@Composable
private fun missingReasonText(status: DegradeStatus?): String = stringResource(
    when (status) {
        DegradeStatus.PermissionDenied -> R.string.vehicle_access_denied
        DegradeStatus.NoVhal -> R.string.vehicle_no_signal
        DegradeStatus.Unsupported -> R.string.vehicle_unsupported
        else -> R.string.value_unavailable
    },
)

@Composable
private fun mossBadgeMeta(
    state: MossLiveUiState,
    configured: Boolean,
): Pair<String, VianStatusTone> = when {
    !configured && !state.isSessionActive ->
        stringResource(R.string.home_moss_badge_unconfigured) to VianStatusTone.WARNING
    state.phase == MossSessionPhase.ERROR ->
        stringResource(R.string.home_moss_badge_error) to VianStatusTone.ERROR
    state.phase == MossSessionPhase.CONNECTING || state.phase == MossSessionPhase.RECONNECTING ->
        stringResource(R.string.home_moss_badge_connecting) to VianStatusTone.WARNING
    state.isMuted || state.isSuspendedByFocus || state.phase == MossSessionPhase.PAUSED ->
        stringResource(R.string.home_moss_badge_muted) to VianStatusTone.WARNING
    state.isAssistantSpeaking ->
        stringResource(R.string.home_moss_badge_speaking) to VianStatusTone.SUCCESS
    state.isSessionActive ->
        stringResource(R.string.home_moss_badge_live) to VianStatusTone.INFO
    else ->
        stringResource(R.string.home_moss_badge_ready) to VianStatusTone.INFO
}

@Composable
private fun mossHeadlineText(
    state: MossLiveUiState,
    configured: Boolean,
): String = when {
    state.phase == MossSessionPhase.ERROR -> stringResource(R.string.home_moss_badge_error)
    state.phase == MossSessionPhase.CONNECTING -> stringResource(R.string.moss_status_connecting)
    state.phase == MossSessionPhase.RECONNECTING -> stringResource(R.string.moss_status_reconnecting)
    !state.activeToolName.isNullOrBlank() && state.isSessionActive ->
        stringResource(R.string.moss_status_tool, state.activeToolName)
    state.isMuted && state.isSessionActive -> stringResource(R.string.moss_status_muted)
    state.isAssistantSpeaking -> stringResource(R.string.home_moss_badge_speaking)
    state.isSessionActive -> stringResource(R.string.home_moss_badge_live)
    !configured -> stringResource(R.string.home_moss_setup_headline)
    else -> stringResource(R.string.home_moss_live_ready)
}

private fun styledTelemetryValue(
    formatted: String,
    unitStyle: SpanStyle,
): AnnotatedString {
    val splitIdx = formatted.indexOfFirst { it != '.' && it != '-' && it != '<' && !it.isDigit() }
    if (splitIdx <= 0) return AnnotatedString(formatted)
    return buildAnnotatedString {
        append(formatted.substring(0, splitIdx))
        withStyle(unitStyle) {
            append(formatted.substring(splitIdx))
        }
    }
}

private fun networkStatusTone(transport: NetworkTransport): VianStatusTone = when (transport) {
    NetworkTransport.WIFI, NetworkTransport.CELLULAR, NetworkTransport.ETHERNET, NetworkTransport.OTHER -> VianStatusTone.SUCCESS
    NetworkTransport.NONE -> VianStatusTone.WARNING
    NetworkTransport.UNAVAILABLE -> VianStatusTone.NEUTRAL
}
