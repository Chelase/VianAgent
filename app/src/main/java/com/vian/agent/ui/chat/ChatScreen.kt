package com.vian.agent.ui.chat

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.LinkInteractionListener
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vian.agent.R
import com.vian.agent.core.moss.MossLiveUiState
import com.vian.agent.core.moss.MossSessionPhase
import com.vian.agent.core.skydive.SkydiveHudState
import com.vian.agent.core.skydive.SkydivePhase
import com.vian.agent.core.web.UrlExtractor
import com.vian.agent.runtime.RuntimeStatus
import com.vian.agent.ui.browser.BrowserIcons
import com.vian.agent.ui.components.CockpitActionButton
import com.vian.agent.ui.components.CockpitButtonStyle
import com.vian.agent.ui.components.CockpitPanel
import com.vian.agent.ui.components.CockpitSurfaceTone
import com.vian.agent.ui.components.CockpitWell
import com.vian.agent.ui.components.VianBrandBadge
import com.vian.agent.ui.components.VianRowDivider
import com.vian.agent.ui.components.VianStatusBadge
import com.vian.agent.ui.components.VianStatusDot
import com.vian.agent.ui.components.VianStatusTone
import com.vian.agent.ui.components.cockpitSurface
import com.vian.agent.ui.live.MossAcousticOrb
import com.vian.agent.ui.live.SkydiveInAppBanner
import com.vian.agent.ui.theme.*

private val userMessageShape = RoundedCornerShape(
    topStart = 20.dp,
    topEnd = 20.dp,
    bottomStart = 20.dp,
    bottomEnd = 6.dp,
)

private val commandDockShape = RoundedCornerShape(18.dp)
private val assistantCardShape = RoundedCornerShape(18.dp)
private val dialogueMaxWidth = 980.dp

/**
 * Mira Azure-White / Midnight Sapphire 风格「副驾双舞台控制台」：
 * - 宽屏（>=1100dp，适配 1920x1080 车机 1736×912dp 可用区）：左侧 380dp 冰雾蓝 MOSS-Live 伴随舱 + 右侧白瓷对话主舞台
 * - 窄屏 / 软键盘压缩态：伴随舱自动折叠为顶部紧凑蓝白控制条，保留完整语音、模型状态、工具轨迹与发送体验
 */
@Composable
fun ChatScreen(
    entries: List<ChatEntry>,
    status: RuntimeStatus,
    busy: Boolean,
    onOpenSettings: () -> Unit,
    onSend: (String) -> Unit,
    onVoiceToggle: () -> Unit,
    onOpenLink: (String) -> Unit = {},
    onClearSession: (() -> Unit)? = null,
    hasMicPermission: Boolean = true,
    mossState: MossLiveUiState = MossLiveUiState(),
    mossConfigured: Boolean = false,
    onMossConnect: () -> Unit = {},
    onMossDisconnect: () -> Unit = {},
    onMossToggleMute: () -> Unit = {},
    onMossInterrupt: () -> Unit = {},
    onOpenMossSettings: () -> Unit = onOpenSettings,
    skydiveHudState: SkydiveHudState = SkydiveHudState(),
    onStopSkydive: () -> Unit = {},
    onConfirmSkydive: (String, Boolean) -> Unit = { _, _ -> },
    onSteerSkydive: ((String) -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    var input by rememberSaveable { mutableStateOf("") }
    val messageCount = remember(entries) {
        entries.count { it is ChatEntry.User || it is ChatEntry.Assistant }
    }
    val toolCount = remember(entries) {
        entries.count { it is ChatEntry.ToolCalled }
    }
    val showNewSession = entries.isNotEmpty() && onClearSession != null && !busy

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background),
    ) {
        val compact = maxHeight < VianSizing.touchTarget * 4
        val wideLayout = maxWidth >= 1100.dp && !compact

        if (wideLayout) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = VianSpacing.lg, vertical = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                CoPilotCompanionRail(
                    status = status,
                    busy = busy,
                    messageCount = messageCount,
                    toolCount = toolCount,
                    showNewSession = showNewSession,
                    hasMicPermission = hasMicPermission,
                    mossState = mossState,
                    mossConfigured = mossConfigured,
                    onVoiceToggle = onVoiceToggle,
                    onMossConnect = onMossConnect,
                    onMossDisconnect = onMossDisconnect,
                    onMossToggleMute = onMossToggleMute,
                    onMossInterrupt = onMossInterrupt,
                    onOpenSettings = onOpenSettings,
                    onOpenMossSettings = onOpenMossSettings,
                    onClearSession = { onClearSession?.invoke() },
                    modifier = Modifier
                        .width(VianSizing.chatCompanionWidth)
                        .fillMaxHeight(),
                )

                ConversationStage(
                    entries = entries,
                    status = status,
                    busy = busy,
                    compact = false,
                    messageCount = messageCount,
                    toolCount = toolCount,
                    input = input,
                    onInputChange = { input = it },
                    hasMicPermission = hasMicPermission,
                    mossState = mossState,
                    skydiveHudState = skydiveHudState,
                    onSend = onSend,
                    onVoiceToggle = onVoiceToggle,
                    onOpenLink = onOpenLink,
                    onOpenSettings = onOpenSettings,
                    onStopSkydive = onStopSkydive,
                    onConfirmSkydive = onConfirmSkydive,
                    onSteerSkydive = onSteerSkydive,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                )
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(
                        horizontal = if (compact) VianSpacing.md else VianSpacing.lg,
                        vertical = if (compact) VianSpacing.sm else VianSpacing.md,
                    ),
                verticalArrangement = Arrangement.spacedBy(VianSpacing.sm),
            ) {
                if (!compact) {
                    CompactCompanionBar(
                        status = status,
                        showNewSession = showNewSession,
                        mossState = mossState,
                        mossConfigured = mossConfigured,
                        onOpenSettings = onOpenSettings,
                        onOpenMossSettings = onOpenMossSettings,
                        onMossToggleMute = onMossToggleMute,
                        onMossInterrupt = onMossInterrupt,
                        onMossDisconnect = onMossDisconnect,
                        onClearSession = { onClearSession?.invoke() },
                    )
                }

                ConversationStage(
                    entries = entries,
                    status = status,
                    busy = busy,
                    compact = compact,
                    messageCount = messageCount,
                    toolCount = toolCount,
                    input = input,
                    onInputChange = { input = it },
                    hasMicPermission = hasMicPermission,
                    mossState = mossState,
                    skydiveHudState = skydiveHudState,
                    onSend = onSend,
                    onVoiceToggle = onVoiceToggle,
                    onOpenLink = onOpenLink,
                    onOpenSettings = onOpenSettings,
                    onStopSkydive = onStopSkydive,
                    onConfirmSkydive = onConfirmSkydive,
                    onSteerSkydive = onSteerSkydive,
                    showCompactSetupCta = compact && !status.canSend,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun CoPilotCompanionRail(
    status: RuntimeStatus,
    busy: Boolean,
    messageCount: Int,
    toolCount: Int,
    showNewSession: Boolean,
    hasMicPermission: Boolean,
    mossState: MossLiveUiState,
    mossConfigured: Boolean,
    onVoiceToggle: () -> Unit,
    onMossConnect: () -> Unit,
    onMossDisconnect: () -> Unit,
    onMossToggleMute: () -> Unit,
    onMossInterrupt: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenMossSettings: () -> Unit,
    onClearSession: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val extended = VianTheme
    val (phaseLabelRes, phaseTone) = chatMossPhaseMeta(mossState, mossConfigured)
    val voicePanelTone = when {
        !mossState.activeToolName.isNullOrBlank() && mossState.isSessionActive -> CockpitSurfaceTone.AMBER
        else -> CockpitSurfaceTone.ACCENT
    }
    val orbHint = when {
        !mossConfigured && !mossState.isSessionActive -> stringResource(R.string.chat_companion_orb_hint_unconfigured)
        mossState.isSessionActive -> stringResource(R.string.chat_companion_orb_hint_active)
        else -> stringResource(R.string.chat_companion_orb_hint_idle)
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(VianSpacing.md),
    ) {
        // 模块 1：MOSS-Live 声学副驾模块（Mira 冰蓝通透顶部光晕 + 蓝色边框）
        CockpitPanel(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            tone = voicePanelTone,
            contentPadding = PaddingValues(20.dp),
        ) {
            // 带蓝色精工图标徽章的标题头
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                MiraBlueIconBadge(size = 38.dp) { tint ->
                    ChatGlyphs.AcousticWave(tint = tint, size = 20.dp)
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .width(10.dp)
                                .height(3.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(colors.primary),
                        )
                        Text(
                            text = stringResource(R.string.chat_companion_voice_eyebrow),
                            style = VianDataText.instrumentLabel,
                            color = colors.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = stringResource(R.string.chat_companion_voice_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                VianStatusBadge(text = stringResource(phaseLabelRes), tone = phaseTone)
            }

            Spacer(Modifier.height(14.dp))

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                val auraColor = if (!mossState.activeToolName.isNullOrBlank() && mossState.isSessionActive) {
                    extended.amberAccent
                } else {
                    colors.primary
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .drawBehind {
                            drawCircle(
                                brush = Brush.radialGradient(
                                    0.0f to auraColor.copy(alpha = if (extended.isDark) 0.16f else 0.12f),
                                    0.65f to colors.secondary.copy(alpha = if (extended.isDark) 0.06f else 0.05f),
                                    1.0f to Color.Transparent,
                                    center = center,
                                    radius = size.minDimension * 0.56f,
                                ),
                                radius = size.minDimension * 0.56f,
                                center = center,
                            )
                        }
                        .padding(vertical = VianSpacing.xs),
                    contentAlignment = Alignment.Center,
                ) {
                    MossAcousticOrb(
                        mossState = mossState,
                        size = 136.dp,
                        configured = mossConfigured,
                        contentDescription = stringResource(R.string.chat_companion_orb_desc),
                        onClick = {
                            if (!mossConfigured && !mossState.isSessionActive) {
                                onOpenMossSettings()
                            } else {
                                onVoiceToggle()
                            }
                        },
                    )
                }

                Text(
                    text = orbHint,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )

                // 实时字幕舱（冰雾蓝下沉槽）
                LiveCaptionWell(
                    mossState = mossState,
                    mossConfigured = mossConfigured,
                    hasMicPermission = hasMicPermission,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Spacer(Modifier.height(14.dp))

            // 实体触控语音控制区
            if (mossState.isSessionActive) {
                val canToggleMute = mossState.phase == MossSessionPhase.READY ||
                    mossState.phase == MossSessionPhase.PAUSED
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(VianSpacing.sm),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(VianSpacing.sm),
                    ) {
                        CockpitActionButton(
                            text = stringResource(
                                if (mossState.isMuted) R.string.chat_voice_unmute else R.string.chat_voice_mute,
                            ),
                            onClick = onMossToggleMute,
                            enabled = canToggleMute,
                            style = if (mossState.isMuted) CockpitButtonStyle.AMBER else CockpitButtonStyle.SECONDARY,
                            minHeight = 64.dp,
                            modifier = Modifier.weight(1f),
                        )
                        if (mossState.isAssistantSpeaking) {
                            CockpitActionButton(
                                text = stringResource(R.string.moss_action_interrupt),
                                onClick = onMossInterrupt,
                                style = CockpitButtonStyle.PRIMARY,
                                minHeight = 64.dp,
                                modifier = Modifier.weight(1f),
                            )
                        } else {
                            CockpitActionButton(
                                text = stringResource(R.string.chat_voice_disconnect),
                                onClick = onMossDisconnect,
                                style = CockpitButtonStyle.DANGER,
                                minHeight = 64.dp,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    if (mossState.isAssistantSpeaking) {
                        CockpitActionButton(
                            text = stringResource(R.string.chat_voice_disconnect),
                            onClick = onMossDisconnect,
                            style = CockpitButtonStyle.DANGER,
                            minHeight = 64.dp,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            } else if (!mossConfigured) {
                CockpitActionButton(
                    text = stringResource(R.string.chat_configure_moss),
                    onClick = onOpenMossSettings,
                    style = CockpitButtonStyle.AMBER,
                    minHeight = 68.dp,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                CockpitActionButton(
                    text = stringResource(R.string.moss_action_start),
                    onClick = onMossConnect,
                    style = CockpitButtonStyle.PRIMARY,
                    minHeight = 68.dp,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        // 模块 2：模型引擎与会话控制模块（Mira 结构化侧栏卡片 + 蓝标徽章）
        CockpitPanel(
            modifier = Modifier.fillMaxWidth(),
            tone = CockpitSurfaceTone.PANEL,
            contentPadding = PaddingValues(20.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    MiraBlueIconBadge(size = 34.dp) { tint ->
                        ChatGlyphs.EngineCore(tint = tint, size = 18.dp)
                    }
                    Text(
                        text = stringResource(R.string.chat_engine_eyebrow),
                        style = VianDataText.instrumentLabel,
                        color = colors.primary,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (busy) {
                        VianStatusBadge(text = stringResource(R.string.chat_sending), tone = VianStatusTone.INFO)
                    }
                }

                ModelReadinessTile(
                    status = status,
                    messageCount = messageCount,
                    toolCount = toolCount,
                    onOpenSettings = onOpenSettings,
                )

                if (showNewSession) {
                    CockpitActionButton(
                        text = stringResource(R.string.chat_new_session),
                        onClick = onClearSession,
                        style = CockpitButtonStyle.SECONDARY,
                        minHeight = 64.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("chat_new_session"),
                        leadingIcon = { _ -> BrowserIcons.Plus(tint = colors.primary, size = 18.dp) },
                    )
                }
            }
        }
    }
}

@Composable
private fun LiveCaptionWell(
    mossState: MossLiveUiState,
    mossConfigured: Boolean,
    hasMicPermission: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val extended = VianTheme
    val hasUser = mossState.liveUserTranscript.isNotBlank()
    val hasAssistant = mossState.liveAssistantTranscript.isNotBlank()
    val hasError = !mossState.errorMessage.isNullOrBlank()
    val hasTool = !mossState.activeToolName.isNullOrBlank()

    val borderOverride = when {
        hasError -> extended.statusError.copy(alpha = 0.55f)
        hasTool -> extended.amberAccent.copy(alpha = 0.55f)
        hasUser || hasAssistant || mossState.isSessionActive -> colors.primary.copy(alpha = 0.45f)
        else -> colors.primary.copy(alpha = 0.22f)
    }

    CockpitWell(
        modifier = modifier.heightIn(min = 88.dp),
        contentPadding = PaddingValues(14.dp),
        borderColor = borderOverride,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                VianStatusDot(
                    when {
                        hasError -> VianStatusTone.ERROR
                        hasTool -> VianStatusTone.WARNING
                        else -> VianStatusTone.INFO
                    },
                )
                Text(
                    text = stringResource(R.string.chat_caption_label),
                    style = VianDataText.instrumentLabel,
                    color = colors.primary,
                    maxLines = 1,
                )
            }

            if (hasUser || hasAssistant) {
                if (hasUser) {
                    Text(
                        text = stringResource(R.string.chat_caption_user, mossState.liveUserTranscript.trim()),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurface,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (hasAssistant) {
                    Text(
                        text = stringResource(R.string.chat_caption_assistant, mossState.liveAssistantTranscript.trim()),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.primary,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else {
                val fallbackText = when {
                    hasError -> mossState.errorMessage.orEmpty()
                    hasTool -> stringResource(R.string.moss_status_tool, mossState.activeToolName.orEmpty())
                    !hasMicPermission && !mossState.isSessionActive ->
                        stringResource(R.string.moss_live_permission_needed)
                    !mossConfigured && !mossState.isSessionActive ->
                        stringResource(R.string.chat_caption_unconfigured_hint)
                    mossState.statusMessage.isNotBlank() -> mossState.statusMessage
                    mossState.isSessionActive -> stringResource(R.string.moss_status_listening)
                    else -> stringResource(R.string.chat_caption_idle_hint)
                }
                val fallbackColor = when {
                    hasError -> extended.statusError
                    hasTool -> extended.amberAccent
                    !hasMicPermission && !mossState.isSessionActive -> extended.amberAccent
                    else -> colors.onSurfaceVariant
                }
                Text(
                    text = fallbackText,
                    style = MaterialTheme.typography.bodySmall,
                    color = fallbackColor,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ModelReadinessTile(
    status: RuntimeStatus,
    messageCount: Int,
    toolCount: Int,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val extended = VianTheme
    val availableTools = status.localTools.size + status.mcpTools.size

    if (status.canSend) {
        CockpitWell(
            modifier = modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            borderColor = colors.primary.copy(alpha = 0.22f),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(VianSpacing.sm),
                ) {
                    VianStatusDot(VianStatusTone.SUCCESS)
                    Text(
                        text = stringResource(R.string.chat_model_ready),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.onSurface,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (status.llmDescribe.isNotBlank()) {
                    Text(
                        text = status.llmDescribe,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val tagShape = RoundedCornerShape(8.dp)
                Box(
                    modifier = Modifier
                        .clip(tagShape)
                        .background(colors.primaryContainer)
                        .border(VianSizing.hairline, colors.primary.copy(alpha = 0.22f), tagShape)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = if (messageCount > 0 || toolCount > 0) {
                            stringResource(R.string.chat_engine_telemetry, messageCount, toolCount)
                        } else {
                            stringResource(R.string.chat_engine_capabilities, status.skills.size, availableTools)
                        },
                        style = VianDataText.instrumentLabel,
                        color = colors.onPrimaryContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    } else {
        val interactionSource = remember { MutableInteractionSource() }
        val pressed by interactionSource.collectIsPressedAsState()
        val scale by animateFloatAsState(
            targetValue = if (pressed) 0.98f else 1f,
            animationSpec = tween(90),
            label = "setupModelTileScale",
        )
        Row(
            modifier = modifier
                .fillMaxWidth()
                .scale(scale)
                .heightIn(min = VianSizing.touchTarget)
                .cockpitSurface(
                    tone = CockpitSurfaceTone.WELL,
                    cornerRadius = VianSizing.wellCorner,
                    borderColorOverride = extended.amberAccent.copy(alpha = 0.55f),
                )
                .clickable(
                    role = Role.Button,
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = onOpenSettings,
                )
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(VianSpacing.sm),
        ) {
            VianStatusDot(VianStatusTone.WARNING)
            Text(
                text = stringResource(R.string.chat_set_up_model),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = extended.amberAccent,
                modifier = Modifier.weight(1f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            BrowserIcons.Forward(tint = extended.amberAccent, size = 18.dp)
        }
    }
}

@Composable
private fun CompactCompanionBar(
    status: RuntimeStatus,
    showNewSession: Boolean,
    mossState: MossLiveUiState,
    mossConfigured: Boolean,
    onOpenSettings: () -> Unit,
    onOpenMossSettings: () -> Unit,
    onMossToggleMute: () -> Unit,
    onMossInterrupt: () -> Unit,
    onMossDisconnect: () -> Unit,
    onClearSession: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val extended = VianTheme
    val (phaseLabelRes, phaseTone) = chatMossPhaseMeta(mossState, mossConfigured)

    CockpitPanel(
        modifier = Modifier.fillMaxWidth(),
        tone = CockpitSurfaceTone.ACCENT,
        cornerRadius = VianSizing.cardCorner,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(VianSpacing.sm)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(VianSpacing.sm),
            ) {
                if (status.canSend) {
                    VianStatusBadge(
                        text = stringResource(R.string.chat_model_ready),
                        tone = VianStatusTone.SUCCESS,
                    )
                } else {
                    Row(
                        modifier = Modifier
                            .heightIn(min = 52.dp)
                            .cockpitSurface(
                                tone = CockpitSurfaceTone.WELL,
                                cornerRadius = VianSizing.controlCorner,
                                borderColorOverride = extended.amberAccent.copy(alpha = 0.55f),
                            )
                            .clickable(role = Role.Button, onClick = onOpenSettings)
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(VianSpacing.sm),
                    ) {
                        VianStatusDot(VianStatusTone.WARNING)
                        Text(
                            text = stringResource(R.string.chat_set_up_model),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = extended.amberAccent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        BrowserIcons.Forward(tint = extended.amberAccent, size = 16.dp)
                    }
                }

                VianStatusBadge(
                    text = stringResource(phaseLabelRes),
                    tone = phaseTone,
                    modifier = Modifier.clickable(
                        enabled = !mossConfigured && !mossState.isSessionActive,
                        role = Role.Button,
                        onClick = onOpenMossSettings,
                    ),
                )

                Spacer(Modifier.weight(1f))

                if (showNewSession) {
                    CockpitActionButton(
                        text = stringResource(R.string.chat_new_session),
                        onClick = onClearSession,
                        style = CockpitButtonStyle.SECONDARY,
                        minHeight = 56.dp,
                        modifier = Modifier.testTag("chat_new_session"),
                        leadingIcon = { _ -> BrowserIcons.Plus(tint = colors.primary, size = 16.dp) },
                    )
                }
            }

            if (mossState.isSessionActive) {
                val hasUser = mossState.liveUserTranscript.isNotBlank()
                val hasAssistant = mossState.liveAssistantTranscript.isNotBlank()
                if (hasUser || hasAssistant) {
                    CockpitWell(
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                        borderColor = colors.primary.copy(alpha = 0.35f),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (hasUser) {
                                Text(
                                    text = stringResource(R.string.chat_caption_user, mossState.liveUserTranscript.trim()),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (hasAssistant) {
                                Text(
                                    text = stringResource(
                                        R.string.chat_caption_assistant,
                                        mossState.liveAssistantTranscript.trim(),
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.primary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(VianSpacing.sm),
                ) {
                    val canToggleMute = mossState.phase == MossSessionPhase.READY ||
                        mossState.phase == MossSessionPhase.PAUSED
                    CockpitActionButton(
                        text = stringResource(
                            if (mossState.isMuted) R.string.chat_voice_unmute else R.string.chat_voice_mute,
                        ),
                        onClick = onMossToggleMute,
                        enabled = canToggleMute,
                        style = if (mossState.isMuted) CockpitButtonStyle.AMBER else CockpitButtonStyle.SECONDARY,
                        minHeight = 56.dp,
                        modifier = Modifier.weight(1f),
                    )
                    if (mossState.isAssistantSpeaking) {
                        CockpitActionButton(
                            text = stringResource(R.string.moss_action_interrupt),
                            onClick = onMossInterrupt,
                            style = CockpitButtonStyle.PRIMARY,
                            minHeight = 56.dp,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    CockpitActionButton(
                        text = stringResource(R.string.chat_voice_disconnect),
                        onClick = onMossDisconnect,
                        style = CockpitButtonStyle.DANGER,
                        minHeight = 56.dp,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun ConversationStage(
    entries: List<ChatEntry>,
    status: RuntimeStatus,
    busy: Boolean,
    compact: Boolean,
    messageCount: Int,
    toolCount: Int,
    input: String,
    onInputChange: (String) -> Unit,
    hasMicPermission: Boolean,
    mossState: MossLiveUiState,
    skydiveHudState: SkydiveHudState,
    onSend: (String) -> Unit,
    onVoiceToggle: () -> Unit,
    onOpenLink: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onStopSkydive: () -> Unit,
    onConfirmSkydive: (String, Boolean) -> Unit,
    onSteerSkydive: ((String) -> Unit)?,
    showCompactSetupCta: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val extended = VianTheme
    val horizontalPad = if (compact) VianSpacing.md else VianSpacing.xl
    val stageBackdrop = lerp(
        extended.panelBackground,
        colors.background,
        if (extended.isDark) 0.28f else 0.42f,
    )

    CockpitPanel(
        modifier = modifier,
        tone = CockpitSurfaceTone.PANEL,
        cornerRadius = VianSizing.panelCorner,
        contentPadding = PaddingValues(0.dp),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 顶部 Mira 蓝白精工状态眉条
            if (!compact) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.horizontalGradient(
                                0.0f to lerp(extended.panelBackground, colors.primary, if (extended.isDark) 0.14f else 0.06f),
                                0.55f to extended.panelBackground,
                                1.0f to extended.panelBackground,
                            ),
                        )
                        .heightIn(min = 60.dp)
                        .padding(horizontal = horizontalPad, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .width(3.5.dp)
                            .height(18.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(
                                Brush.verticalGradient(listOf(colors.primary, colors.secondary)),
                            ),
                    )
                    VianStatusDot(
                        when {
                            busy -> VianStatusTone.INFO
                            status.canSend -> VianStatusTone.INFO
                            else -> VianStatusTone.WARNING
                        },
                    )
                    Text(
                        text = stringResource(R.string.chat_console_eyebrow),
                        style = VianDataText.instrumentLabel,
                        color = colors.primary,
                        maxLines = 1,
                    )
                    if (busy) {
                        VianStatusBadge(
                            text = stringResource(R.string.chat_sending),
                            tone = VianStatusTone.INFO,
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    val pillShape = RoundedCornerShape(10.dp)
                    Row(
                        modifier = Modifier
                            .clip(pillShape)
                            .background(colors.primaryContainer)
                            .border(VianSizing.hairline, colors.primary.copy(alpha = 0.24f), pillShape)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(colors.primary),
                        )
                        Text(
                            text = if (entries.isNotEmpty()) {
                                stringResource(R.string.chat_engine_telemetry, messageCount, toolCount)
                            } else {
                                stringResource(R.string.chat_console_ready_tag)
                            },
                            style = VianDataText.instrumentLabel,
                            color = colors.onPrimaryContainer,
                            maxLines = 1,
                        )
                    }
                }
                VianRowDivider()
            }

            // Car Skydive 控车进度与敏感操作触控确认横幅
            if (skydiveHudState.phase != SkydivePhase.IDLE) {
                SkydiveInAppBanner(
                    hudState = skydiveHudState,
                    onStop = onStopSkydive,
                    onConfirm = onConfirmSkydive,
                    onSteer = onSteerSkydive,
                    modifier = Modifier
                        .background(stageBackdrop)
                        .padding(
                            start = horizontalPad,
                            end = horizontalPad,
                            top = VianSpacing.md,
                        ),
                )
            }

            // 中央舞台：冰雾蓝柔底衬托纯白卡片与皇家蓝气泡
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(stageBackdrop),
                contentAlignment = Alignment.Center,
            ) {
                if (entries.isNotEmpty()) {
                    Messages(
                        entries = entries,
                        onOpenLink = onOpenLink,
                        horizontalPadding = horizontalPad,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    WelcomeStage(
                        compact = compact,
                        canSend = status.canSend && !busy,
                        onPromptClick = { prompt ->
                            if (status.canSend && !busy) {
                                onSend(prompt)
                            } else if (!status.canSend) {
                                onOpenSettings()
                            }
                        },
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = horizontalPad),
                    )
                }
            }

            // 底部 Mira 蓝白指令输入底座
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            0.0f to stageBackdrop.copy(alpha = 0.92f),
                            0.30f to extended.panelBackground,
                            1.0f to extended.panelBackground,
                        ),
                    )
                    .padding(
                        start = horizontalPad,
                        end = horizontalPad,
                        top = if (compact) VianSpacing.xs else 14.dp,
                        bottom = if (compact) VianSpacing.sm else 20.dp,
                    ),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(VianSpacing.sm),
            ) {
                if (showCompactSetupCta) {
                    Row(
                        modifier = Modifier
                            .widthIn(max = dialogueMaxWidth)
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .cockpitSurface(
                                tone = CockpitSurfaceTone.WELL,
                                cornerRadius = VianSizing.controlCorner,
                                borderColorOverride = extended.amberAccent.copy(alpha = 0.55f),
                            )
                            .clickable(role = Role.Button, onClick = onOpenSettings)
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(VianSpacing.sm),
                    ) {
                        VianStatusDot(VianStatusTone.WARNING)
                        Text(
                            text = stringResource(R.string.chat_set_up_model),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = extended.amberAccent,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        BrowserIcons.Forward(tint = extended.amberAccent, size = 16.dp)
                    }
                }

                CommandDock(
                    input = input,
                    onInputChange = onInputChange,
                    mossState = mossState,
                    canSend = status.canSend && !busy,
                    onSend = onSend,
                    onVoiceToggle = onVoiceToggle,
                    modifier = Modifier
                        .widthIn(max = dialogueMaxWidth)
                        .fillMaxWidth(),
                )

                ChatMossStatusLine(
                    mossState = mossState,
                    hasMicPermission = hasMicPermission,
                    modifier = Modifier
                        .widthIn(max = dialogueMaxWidth)
                        .fillMaxWidth(),
                )
            }
        }
    }
}

private data class QuickPromptSpec(
    val indexLabel: String,
    val eyebrowRes: Int,
    val promptRes: Int,
)

private val quickStartPrompts = listOf(
    QuickPromptSpec("01", R.string.chat_quick_label_1, R.string.chat_quick_prompt_1),
    QuickPromptSpec("02", R.string.chat_quick_label_2, R.string.chat_quick_prompt_2),
    QuickPromptSpec("03", R.string.chat_quick_label_3, R.string.chat_quick_prompt_3),
    QuickPromptSpec("04", R.string.chat_quick_label_4, R.string.chat_quick_prompt_4),
)

@Composable
private fun WelcomeStage(
    compact: Boolean,
    canSend: Boolean,
    onPromptClick: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme

    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = dialogueMaxWidth)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(vertical = if (compact) VianSpacing.sm else VianSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(if (compact) VianSpacing.md else 28.dp),
        ) {
            // Mira 蓝白精工欢迎页头
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                VianBrandBadge(size = if (compact) 46.dp else 56.dp, tonal = false)
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .width(20.dp)
                                .height(3.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(
                                    Brush.horizontalGradient(listOf(colors.primary, colors.secondary)),
                                ),
                        )
                        Text(
                            text = stringResource(R.string.chat_welcome_eyebrow),
                            style = VianDataText.instrumentLabel,
                            color = colors.primary,
                            maxLines = 1,
                        )
                    }
                    Text(
                        text = stringResource(R.string.chat_empty_title),
                        style = if (compact) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.headlineLarge,
                        color = colors.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!compact) {
                        Text(
                            text = stringResource(R.string.chat_welcome_subtitle),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            // 2×2 Mira 蓝白快捷指令矩阵（纯白卡片 + 柔蓝序号徽章 + 蓝边细节）
            if (!compact) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(VianSpacing.md),
                ) {
                    quickStartPrompts.chunked(2).forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(VianSpacing.md),
                        ) {
                            rowItems.forEach { spec ->
                                val promptText = stringResource(spec.promptRes)
                                QuickPromptCard(
                                    indexLabel = spec.indexLabel,
                                    eyebrow = stringResource(spec.eyebrowRes),
                                    prompt = promptText,
                                    dimmed = !canSend,
                                    onClick = { onPromptClick(promptText) },
                                    modifier = Modifier.weight(1f),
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
private fun QuickPromptCard(
    indexLabel: String,
    eyebrow: String,
    prompt: String,
    dimmed: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.98f else 1f,
        animationSpec = tween(90),
        label = "quickPromptScale",
    )
    val badgeShape = RoundedCornerShape(10.dp)
    val accentAlpha = if (dimmed) 0.65f else 1f

    Column(
        modifier = modifier
            .scale(scale)
            .heightIn(min = 120.dp)
            .cockpitSurface(
                tone = CockpitSurfaceTone.ELEVATED,
                cornerRadius = 18.dp,
                borderColorOverride = colors.primary.copy(alpha = if (dimmed) 0.16f else 0.24f),
            )
            .clickable(
                role = Role.Button,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(badgeShape)
                    .background(colors.primaryContainer)
                    .border(VianSizing.hairline, colors.primary.copy(alpha = 0.24f), badgeShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = indexLabel,
                    style = VianDataText.instrumentLabel.copy(fontWeight = FontWeight.Bold),
                    color = colors.primary.copy(alpha = accentAlpha),
                    maxLines = 1,
                )
            }
            Text(
                text = eyebrow,
                style = VianDataText.instrumentLabel,
                color = colors.primary.copy(alpha = accentAlpha),
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.primaryContainer.copy(alpha = 0.72f)),
                contentAlignment = Alignment.Center,
            ) {
                BrowserIcons.Forward(
                    tint = colors.primary.copy(alpha = accentAlpha),
                    size = 15.dp,
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        Text(
            text = prompt,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
            color = if (dimmed) colors.onSurfaceVariant else colors.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun CommandDock(
    input: String,
    onInputChange: (String) -> Unit,
    mossState: MossLiveUiState,
    canSend: Boolean,
    onSend: (String) -> Unit,
    onVoiceToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val enabled = canSend && input.isNotBlank() && !mossState.isUserSpeaking
    fun submit() {
        if (!enabled || input.isBlank()) return
        onSend(input.trim())
        onInputChange("")
    }

    val colors = MaterialTheme.colorScheme
    val extended = VianTheme
    val borderColor = if (focused) colors.primary else colors.outline
    val borderWidth = if (focused) 2.dp else VianSizing.borderWidth
    val haloShape = RoundedCornerShape(21.dp)

    Box(
        modifier = modifier
            .then(
                if (focused) {
                    Modifier
                        .clip(haloShape)
                        .background(extended.accentGlow.copy(alpha = 0.45f))
                        .padding(3.dp)
                } else {
                    Modifier
                },
            ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(commandDockShape)
                .background(extended.panelElevated)
                .border(borderWidth, borderColor, commandDockShape)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ChatMossMicButton(
                mossState = mossState,
                onClick = onVoiceToggle,
            )

            BasicTextField(
                value = input,
                onValueChange = onInputChange,
                modifier = Modifier
                    .weight(1f)
                    .onFocusChanged { focused = it.isFocused },
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.onSurface),
                cursorBrush = SolidColor(colors.primary),
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { submit() }),
                decorationBox = { field ->
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 64.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (input.isEmpty()) {
                            Text(
                                text = stringResource(R.string.chat_compose_hint),
                                style = MaterialTheme.typography.bodyMedium,
                                color = extended.textTertiary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        field()
                    }
                },
            )

            CockpitActionButton(
                text = stringResource(R.string.chat_send),
                onClick = ::submit,
                style = CockpitButtonStyle.PRIMARY,
                enabled = enabled,
                minHeight = 64.dp,
                modifier = Modifier.widthIn(min = 112.dp),
            )
        }
    }
}

@Composable
private fun ChatMossMicButton(
    mossState: MossLiveUiState,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val extended = VianTheme
    val active = mossState.isSessionActive
    val actionLabel = stringResource(
        when {
            mossState.isAssistantSpeaking -> R.string.moss_action_interrupt
            active -> R.string.moss_action_stop
            else -> R.string.moss_action_start
        },
    )
    val activeBrush = when {
        mossState.phase == MossSessionPhase.ERROR ->
            Brush.verticalGradient(listOf(extended.statusError, extended.statusError))
        !mossState.activeToolName.isNullOrBlank() && active ->
            Brush.verticalGradient(listOf(extended.amberAccent, extended.amberAccent))
        mossState.isAssistantSpeaking ->
            Brush.linearGradient(listOf(colors.primary, colors.secondary))
        else ->
            Brush.linearGradient(listOf(colors.primary, lerp(colors.primary, colors.secondary, 0.35f)))
    }
    val shape = RoundedCornerShape(VianSizing.controlCorner)
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.96f else 1f,
        animationSpec = tween(90),
        label = "micBtnScale",
    )

    val idleBrush = Brush.verticalGradient(
        listOf(
            colors.primaryContainer,
            lerp(colors.primaryContainer, colors.primary, if (extended.isDark) 0.14f else 0.06f),
        ),
    )
    val ink = if (active) colors.onPrimary else colors.primary
    val borderColor = if (active) colors.primary.copy(alpha = 0.50f) else colors.primary.copy(alpha = 0.30f)

    Box(
        modifier = Modifier
            .size(64.dp)
            .scale(scale)
            .clip(shape)
            .background(if (active) activeBrush else idleBrush)
            .border(VianSizing.hairline, borderColor, shape)
            .clickable(
                role = Role.Button,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
            .semantics { contentDescription = actionLabel },
        contentAlignment = Alignment.Center,
    ) {
        if (active) {
            Canvas(Modifier.size(24.dp)) {
                val s = size.minDimension
                drawRoundRect(
                    color = ink,
                    topLeft = Offset(s * 0.16f, s * 0.16f),
                    size = Size(s * 0.68f, s * 0.68f),
                    cornerRadius = CornerRadius(s * 0.16f),
                )
            }
        } else {
            Canvas(Modifier.size(26.dp)) {
                val s = size.minDimension
                val stroke = Stroke(width = s * 0.09f, cap = StrokeCap.Round)
                drawRoundRect(
                    color = ink,
                    topLeft = Offset(s * 0.34f, s * 0.06f),
                    size = Size(s * 0.32f, s * 0.52f),
                    cornerRadius = CornerRadius(s * 0.16f),
                    style = stroke,
                )
                drawArc(
                    color = ink,
                    startAngle = 0f,
                    sweepAngle = 180f,
                    useCenter = false,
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

@Composable
private fun ChatMossStatusLine(
    mossState: MossLiveUiState,
    hasMicPermission: Boolean,
    modifier: Modifier = Modifier,
) {
    val (text, tone) = when {
        !mossState.errorMessage.isNullOrBlank() ->
            mossState.errorMessage to VianStatusTone.ERROR
        mossState.liveUserTranscript.isNotBlank() ->
            mossState.liveUserTranscript.trim() to VianStatusTone.SUCCESS
        mossState.isSuspendedByFocus ->
            stringResource(R.string.moss_status_focus_suspended) to VianStatusTone.WARNING
        !hasMicPermission && mossState.phase == MossSessionPhase.IDLE ->
            stringResource(R.string.moss_live_permission_needed) to VianStatusTone.WARNING
        mossState.isSessionActive ->
            mossState.statusMessage.ifBlank { stringResource(R.string.moss_status_listening) } to VianStatusTone.INFO
        else -> return
    }
    Row(
        modifier = modifier.padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(VianSpacing.sm),
    ) {
        VianStatusDot(tone)
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = when (tone) {
                VianStatusTone.ERROR -> VianTheme.statusError
                VianStatusTone.SUCCESS -> MaterialTheme.colorScheme.primary
                VianStatusTone.WARNING -> VianTheme.amberAccent
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            },
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun Messages(
    entries: List<ChatEntry>,
    onOpenLink: (String) -> Unit,
    horizontalPadding: Dp,
    modifier: Modifier,
) {
    val listState = rememberLazyListState()
    // 切回此页时保留阅读位置，只在有新条目时跟随。流式 token 不重复触发滚动。
    var previousSize by rememberSaveable { mutableStateOf(0) }
    LaunchedEffect(entries.size) {
        if (entries.isNotEmpty() && previousSize != entries.size) {
            previousSize = entries.size
            listState.animateScrollToItem(entries.lastIndex)
        } else if (entries.isEmpty()) {
            previousSize = 0
        }
    }

    LazyColumn(
        modifier = modifier,
        state = listState,
        contentPadding = PaddingValues(horizontal = horizontalPadding, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        items(entries.size) { index ->
            Box(
                modifier = Modifier
                    .widthIn(max = dialogueMaxWidth)
                    .fillMaxWidth(),
            ) {
                when (val entry = entries[index]) {
                    is ChatEntry.User -> UserMessageTile(entry.text)
                    is ChatEntry.Assistant -> AssistantEditorialBlock(
                        text = entry.text,
                        onOpenLink = onOpenLink,
                    )
                    is ChatEntry.Note -> NoteCallout(entry.text)
                    // 引擎串行发出相邻的调用和结果。只折叠匹配的一对，保留未配对事件。
                    is ChatEntry.ToolCalled -> {
                        val next = entries.getOrNull(index + 1) as? ChatEntry.ToolFinished
                        ToolTrace(
                            traceKey = "$index:${entry.tool}",
                            tool = entry.tool,
                            args = entry.args,
                            result = next?.takeIf { it.tool == entry.tool },
                        )
                    }
                    is ChatEntry.ToolFinished -> {
                        val previous = entries.getOrNull(index - 1) as? ChatEntry.ToolCalled
                        if (previous?.tool != entry.tool) {
                            ToolTrace(
                                traceKey = "$index:${entry.tool}",
                                tool = entry.tool,
                                args = null,
                                result = entry,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UserMessageTile(text: String) {
    val colors = MaterialTheme.colorScheme
    val gradientBrush = Brush.linearGradient(
        listOf(
            colors.primary,
            lerp(colors.primary, colors.secondary, 0.25f),
        ),
    )
    val borderBrush = Brush.verticalGradient(
        listOf(
            Color.White.copy(alpha = 0.34f),
            colors.primary.copy(alpha = 0.65f),
        ),
    )
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = VianSpacing.xs),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Text(
            text = text,
            modifier = Modifier
                .widthIn(max = 720.dp)
                .clip(userMessageShape)
                .background(gradientBrush)
                .border(VianSizing.hairline, borderBrush, userMessageShape)
                .padding(horizontal = 22.dp, vertical = 16.dp),
            color = colors.onPrimary,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun AssistantEditorialBlock(
    text: String,
    onOpenLink: (String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val extended = VianTheme
    val railTop = colors.primary
    val railBottom = colors.secondary

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(assistantCardShape)
            .background(extended.panelElevated)
            .border(VianSizing.hairline, colors.outlineVariant, assistantCardShape)
            .drawBehind {
                val railWidth = 3.5.dp.toPx()
                val inset = 14.dp.toPx()
                drawRoundRect(
                    brush = Brush.verticalGradient(listOf(railTop, railBottom)),
                    topLeft = Offset(12.dp.toPx(), inset),
                    size = Size(railWidth, (size.height - inset * 2f).coerceAtLeast(16.dp.toPx())),
                    cornerRadius = CornerRadius(railWidth * 0.5f, railWidth * 0.5f),
                )
            }
            .padding(start = 28.dp, end = 22.dp, top = 16.dp, bottom = 18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            VianBrandBadge(size = 32.dp, tonal = false)
            Text(
                text = stringResource(R.string.chat_assistant_badge),
                style = VianDataText.instrumentLabel,
                color = colors.primary,
                maxLines = 1,
            )
        }
        LinkifiedText(
            text = text,
            color = colors.onSurface,
            modifier = Modifier.fillMaxWidth(),
            onOpenLink = onOpenLink,
        )
    }
}

@Composable
private fun NoteCallout(text: String) {
    val extended = VianTheme
    CockpitWell(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        borderColor = extended.amberAccent.copy(alpha = 0.50f),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(VianSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            VianStatusDot(VianStatusTone.WARNING)
            Text(
                text = text,
                color = extended.amberAccent,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun ToolTrace(
    traceKey: String,
    tool: String,
    args: String?,
    result: ChatEntry.ToolFinished?,
) {
    var expanded by rememberSaveable(traceKey) { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val (label, tone) = when (result?.outcome) {
        null -> R.string.chat_sending to VianStatusTone.INFO
        "ok" -> R.string.chat_tool_done to VianStatusTone.SUCCESS
        "timeout" -> R.string.chat_tool_timeout to VianStatusTone.WARNING
        "rejected" -> R.string.chat_tool_rejected to VianStatusTone.WARNING
        "unavailable" -> R.string.chat_tool_unavailable to VianStatusTone.WARNING
        else -> R.string.chat_tool_failed to VianStatusTone.ERROR
    }

    CockpitWell(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = VianSizing.wellCorner,
        contentPadding = PaddingValues(0.dp),
        borderColor = colors.primary.copy(alpha = 0.24f),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 58.dp)
                .clickable(role = Role.Button) { expanded = !expanded }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            VianStatusDot(tone)
            Text(
                text = tool,
                modifier = Modifier.weight(1f),
                style = VianDataText.standard.copy(fontWeight = FontWeight.SemiBold),
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            VianStatusBadge(text = stringResource(label), tone = tone)
            if (expanded) BrowserIcons.ChevronUp(colors.primary, size = 18.dp)
            else BrowserIcons.ChevronDown(colors.primary, size = 18.dp)
        }

        if (expanded) {
            VianRowDivider()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (args != null) {
                    Column(verticalArrangement = Arrangement.spacedBy(VianSpacing.xs)) {
                        Text(
                            text = stringResource(R.string.chat_tool_args_label),
                            style = VianDataText.instrumentLabel,
                            color = colors.primary,
                        )
                        Text(
                            text = args,
                            style = VianDataText.standard,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
                if (args != null && result != null) {
                    VianRowDivider()
                }
                if (result != null) {
                    Column(verticalArrangement = Arrangement.spacedBy(VianSpacing.xs)) {
                        Text(
                            text = stringResource(R.string.chat_tool_result_label),
                            style = VianDataText.instrumentLabel,
                            color = colors.primary,
                        )
                        Text(
                            text = result.payload.take(240),
                            style = VianDataText.standard,
                            color = colors.onSurface,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MiraBlueIconBadge(
    size: Dp,
    icon: @Composable (Color) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = Modifier
            .size(size)
            .clip(shape)
            .background(colors.primaryContainer)
            .border(VianSizing.hairline, colors.primary.copy(alpha = 0.24f), shape),
        contentAlignment = Alignment.Center,
    ) {
        icon(colors.primary)
    }
}

private object ChatGlyphs {
    @Composable
    fun AcousticWave(tint: Color, size: Dp) {
        Canvas(Modifier.size(size)) {
            val s = this.size.minDimension
            val sw = s * 0.11f
            val bars = listOf(0.18f to 0.34f, 0.39f to 0.72f, 0.61f to 0.54f, 0.82f to 0.36f)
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
    fun EngineCore(tint: Color, size: Dp) {
        Canvas(Modifier.size(size)) {
            val s = this.size.minDimension
            val sw = s * 0.095f
            val stroke = Stroke(width = sw, cap = StrokeCap.Round)
            drawRoundRect(
                color = tint,
                topLeft = Offset(s * 0.24f, s * 0.24f),
                size = Size(s * 0.52f, s * 0.52f),
                cornerRadius = CornerRadius(s * 0.12f, s * 0.12f),
                style = stroke,
            )
            drawCircle(color = tint, radius = s * 0.10f, center = Offset(s * 0.5f, s * 0.5f))
            listOf(0.38f, 0.62f).forEach { r ->
                drawLine(tint, Offset(s * r, s * 0.08f), Offset(s * r, s * 0.22f), sw, StrokeCap.Round)
                drawLine(tint, Offset(s * r, s * 0.78f), Offset(s * r, s * 0.92f), sw, StrokeCap.Round)
                drawLine(tint, Offset(s * 0.08f, s * r), Offset(s * 0.22f, s * r), sw, StrokeCap.Round)
                drawLine(tint, Offset(s * 0.78f, s * r), Offset(s * 0.92f, s * r), sw, StrokeCap.Round)
            }
        }
    }
}

private fun chatMossPhaseMeta(
    state: MossLiveUiState,
    configured: Boolean,
): Pair<Int, VianStatusTone> = when {
    !configured && !state.isSessionActive -> R.string.chat_voice_phase_unconfigured to VianStatusTone.NEUTRAL
    state.phase == MossSessionPhase.ERROR -> R.string.chat_voice_phase_error to VianStatusTone.ERROR
    state.phase == MossSessionPhase.CONNECTING -> R.string.chat_voice_phase_connecting to VianStatusTone.WARNING
    state.phase == MossSessionPhase.RECONNECTING -> R.string.chat_voice_phase_reconnecting to VianStatusTone.WARNING
    state.isMuted -> R.string.chat_voice_phase_muted to VianStatusTone.WARNING
    state.isSuspendedByFocus || state.phase == MossSessionPhase.PAUSED ->
        R.string.chat_voice_phase_paused to VianStatusTone.WARNING
    state.isAssistantSpeaking -> R.string.chat_voice_phase_speaking to VianStatusTone.SUCCESS
    state.isSessionActive -> R.string.chat_voice_phase_listening to VianStatusTone.INFO
    else -> R.string.chat_voice_phase_idle to VianStatusTone.NEUTRAL
}

/** 仅助手正文中的 HTTP(S) 地址可点。UrlExtractor 负责守卫校验，宿主负责内置浏览器接管。 */
@Composable
private fun LinkifiedText(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
    onOpenLink: (String) -> Unit,
) {
    val links = remember(text) { UrlExtractor.extract(text) }
    val linkColor = MaterialTheme.colorScheme.primary
    // 回调每次重组都是新实例。用 rememberUpdatedState 兜住。
    val currentOpen by rememberUpdatedState(onOpenLink)
    val annotated = remember(text, links, linkColor) {
        buildAnnotatedString {
            var cursor = 0
            links.forEach { link ->
                if (link.start > cursor) append(text.substring(cursor, link.start))
                withLink(LinkAnnotation.Url(
                    url = link.url,
                    styles = TextLinkStyles(
                        style = SpanStyle(
                            color = linkColor,
                            textDecoration = TextDecoration.Underline,
                        ),
                    ),
                    // 默认行为是交给系统开外部浏览器；车机上应该在内置浏览器里打开
                    linkInteractionListener = LinkInteractionListener { annotation ->
                        val target = (annotation as? LinkAnnotation.Url)?.url
                        if (target != null) currentOpen(target)
                    },
                )) {
                    append(link.url)
                }
                cursor = link.end
            }
            if (cursor < text.length) append(text.substring(cursor))
        }
    }
    Text(
        text = annotated,
        style = MaterialTheme.typography.bodyMedium,
        color = color,
        modifier = modifier,
    )
}
