package com.vian.agent.ui.chat

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.LinkInteractionListener
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import com.vian.agent.R
import com.vian.agent.core.moss.MossLiveUiState
import com.vian.agent.core.skydive.SkydiveHudState
import com.vian.agent.core.skydive.SkydivePhase
import com.vian.agent.core.web.UrlExtractor
import com.vian.agent.runtime.RuntimeStatus
import com.vian.agent.ui.browser.BrowserIcons
import com.vian.agent.ui.components.VianBrandBadge
import com.vian.agent.ui.components.VianRowDivider
import com.vian.agent.ui.components.VianStatusDot
import com.vian.agent.ui.components.VianStatusTone
import com.vian.agent.ui.live.MossLiveStatusStrip
import com.vian.agent.ui.live.SkydiveInAppBanner
import com.vian.agent.ui.theme.*
import com.vian.agent.ui.voice.VoiceMicButton
import com.vian.agent.ui.voice.VoicePhase
import com.vian.agent.ui.voice.VoiceStatusLine
import com.vian.agent.ui.voice.VoiceUiState

private val userBubbleShape = RoundedCornerShape(
    topStart = 22.dp,
    topEnd = 22.dp,
    bottomStart = 22.dp,
    bottomEnd = 6.dp,
)

/** 空会话与浏览器起始页一样居中。发出第一条消息后，顶栏吸顶、同一个输入框落到底部。 */
@Composable
fun ChatScreen(
    entries: List<ChatEntry>,
    status: RuntimeStatus,
    busy: Boolean,
    voiceState: VoiceUiState,
    onOpenSettings: () -> Unit,
    onSend: (String) -> Unit,
    onVoiceToggle: () -> Unit,
    onOpenLink: (String) -> Unit = {},
    onClearSession: (() -> Unit)? = null,
    showMossStrip: Boolean = false,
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
    BoxWithConstraints(
        modifier = Modifier.fillMaxSize().background(colors.background),
    ) {
        val compact = maxHeight < VianSizing.touchTarget * 4
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (entries.isNotEmpty() && !compact) {
                ChatTopBar(
                    canSend = status.canSend,
                    showNewSession = onClearSession != null && !busy,
                    onClearSession = { onClearSession?.invoke() },
                )
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(
                        horizontal = VianSpacing.md,
                        vertical = if (entries.isNotEmpty()) VianSpacing.sm else VianSpacing.md,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = VianSizing.contentMaxWidth)
                        .fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    if (skydiveHudState.phase != SkydivePhase.IDLE) {
                        SkydiveInAppBanner(
                            hudState = skydiveHudState,
                            onStop = onStopSkydive,
                            onConfirm = onConfirmSkydive,
                            onSteer = onSteerSkydive,
                            modifier = Modifier.padding(bottom = VianSpacing.sm),
                        )
                    }
                    if (showMossStrip && !compact) {
                        MossLiveStatusStrip(
                            mossState = mossState,
                            configured = mossConfigured,
                            onConnect = onMossConnect,
                            onDisconnect = onMossDisconnect,
                            onToggleMute = onMossToggleMute,
                            onInterrupt = onMossInterrupt,
                            onOpenSettings = onOpenMossSettings,
                            modifier = Modifier.padding(bottom = VianSpacing.sm),
                        )
                    }
                    if (entries.isNotEmpty()) {
                        Messages(
                            entries = entries,
                            onOpenLink = onOpenLink,
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                        )
                        Spacer(Modifier.height(VianSpacing.sm))
                    } else if (!compact) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(VianSpacing.md),
                        ) {
                            VianBrandBadge(size = 52.dp)
                            Text(
                                text = stringResource(R.string.chat_empty_title),
                                style = MaterialTheme.typography.headlineLarge,
                                color = colors.onBackground,
                            )
                        }
                        Spacer(Modifier.height(VianSpacing.lg))
                    }

                    Composer(voiceState, status.canSend && !busy, onSend, onVoiceToggle)

                    if (!status.canSend) {
                        SetupModelChip(
                            onClick = onOpenSettings,
                            modifier = Modifier.padding(top = VianSpacing.md),
                        )
                    } else if (entries.isEmpty() && !compact) {
                        ModelStatusPill(
                            ready = true,
                            containerColor = colors.surface,
                            modifier = Modifier.padding(top = VianSpacing.md),
                        )
                    }
                    VoiceStatusLine(voiceState, Modifier.padding(top = VianSpacing.sm))
                }
            }
        }
    }
}

@Composable
private fun ChatTopBar(
    canSend: Boolean,
    showNewSession: Boolean,
    onClearSession: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(modifier = Modifier.fillMaxWidth().background(colors.surface)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = VianSizing.topBarHeight)
                .padding(horizontal = VianSpacing.lg, vertical = VianSpacing.xs),
            horizontalArrangement = Arrangement.spacedBy(VianSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ModelStatusPill(ready = canSend, containerColor = colors.surfaceContainer)
            Spacer(Modifier.weight(1f))
            if (showNewSession) {
                val interactionSource = remember { MutableInteractionSource() }
                val pressed by interactionSource.collectIsPressedAsState()
                val scale by animateFloatAsState(
                    targetValue = if (pressed) 0.97f else 1f,
                    animationSpec = tween(100),
                    label = "newSessionPress",
                )
                Row(
                    modifier = Modifier
                        .scale(scale)
                        .heightIn(min = VianSizing.touchTarget)
                        .clip(CircleShape)
                        .background(colors.surfaceContainer)
                        .border(VianSizing.hairline, colors.outlineVariant, CircleShape)
                        .clickable(
                            role = Role.Button,
                            interactionSource = interactionSource,
                            indication = null,
                            onClick = onClearSession,
                        )
                        .testTag("chat_new_session")
                        .padding(horizontal = VianSpacing.lg),
                    horizontalArrangement = Arrangement.spacedBy(VianSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BrowserIcons.Plus(tint = colors.primary, size = 18.dp)
                    Text(
                        text = stringResource(R.string.chat_new_session),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.primary,
                        maxLines = 1,
                    )
                }
            }
        }
        VianRowDivider()
    }
}

@Composable
private fun ModelStatusPill(
    ready: Boolean,
    containerColor: Color,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .heightIn(min = VianSizing.badgeHeight)
            .clip(CircleShape)
            .background(containerColor)
            .border(VianSizing.hairline, colors.outlineVariant, CircleShape)
            .padding(horizontal = VianSpacing.md, vertical = VianSpacing.xs),
        horizontalArrangement = Arrangement.spacedBy(VianSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        VianStatusDot(if (ready) VianStatusTone.SUCCESS else VianStatusTone.WARNING)
        Text(
            text = stringResource(if (ready) R.string.chat_model_ready else R.string.chat_model_missing),
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
            color = colors.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SetupModelChip(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .heightIn(min = VianSizing.touchTarget)
            .clip(CircleShape)
            .background(colors.surface)
            .border(VianSizing.hairline, colors.outlineVariant, CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = VianSpacing.lg),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(VianSpacing.sm),
    ) {
        VianStatusDot(VianStatusTone.WARNING)
        Text(
            text = stringResource(R.string.chat_set_up_model),
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = colors.primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        BrowserIcons.Forward(tint = colors.primary, size = 18.dp)
    }
}

@Composable
private fun Composer(
    voiceState: VoiceUiState,
    canSend: Boolean,
    onSend: (String) -> Unit,
    onVoiceToggle: () -> Unit,
) {
    var input by rememberSaveable { mutableStateOf("") }
    var focused by remember { mutableStateOf(false) }
    val enabled = canSend && input.isNotBlank() && voiceState.phase != VoicePhase.LISTENING
    fun submit() {
        if (!enabled || input.isBlank()) return
        onSend(input.trim())
        input = ""
    }

    val colors = MaterialTheme.colorScheme
    val borderColor = if (focused) VianTheme.borderAccent else colors.outline
    val borderWidth = if (focused) 1.5.dp else VianSizing.borderWidth
    val sendInteraction = remember { MutableInteractionSource() }
    val sendPressed by sendInteraction.collectIsPressedAsState()
    val sendScale by animateFloatAsState(
        targetValue = if (sendPressed && enabled) 0.97f else 1f,
        animationSpec = tween(100),
        label = "sendPress",
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(CircleShape)
            .background(colors.surface)
            .border(borderWidth, borderColor, CircleShape)
            .padding(VianSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(VianSpacing.md),
    ) {
        VoiceMicButton(
            phase = voiceState.phase,
            enabled = voiceState.usable || voiceState.needsPermission,
            onClick = onVoiceToggle,
            tonal = true,
        )
        BasicTextField(
            value = input,
            onValueChange = { input = it },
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
                    Modifier.fillMaxWidth().heightIn(min = VianSizing.touchTarget),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (input.isEmpty()) {
                        Text(
                            text = stringResource(R.string.chat_compose_hint),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    field()
                }
            },
        )
        Box(
            modifier = Modifier
                .scale(sendScale)
                .clip(CircleShape)
                .background(if (enabled) colors.primary else colors.surfaceVariant)
                .clickable(
                    enabled = enabled,
                    role = Role.Button,
                    interactionSource = sendInteraction,
                    indication = null,
                    onClick = ::submit,
                )
                .heightIn(min = VianSizing.touchTarget)
                .widthIn(min = VianSizing.touchTarget)
                .padding(horizontal = VianSpacing.lg),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = stringResource(R.string.chat_send),
                color = if (enabled) colors.onPrimary else colors.onSurfaceVariant,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun Messages(
    entries: List<ChatEntry>,
    onOpenLink: (String) -> Unit,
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
        contentPadding = PaddingValues(vertical = VianSpacing.md),
    ) {
        items(entries.size) { index ->
            when (val entry = entries[index]) {
                is ChatEntry.User -> Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = VianSpacing.sm),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    Text(
                        text = entry.text,
                        modifier = Modifier
                            .widthIn(max = VianSizing.contentMaxWidth * 0.8f)
                            .clip(userBubbleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer)
                            .padding(horizontal = VianSpacing.lg, vertical = VianSpacing.md),
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                is ChatEntry.Assistant -> Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = VianSpacing.md),
                    horizontalArrangement = Arrangement.spacedBy(VianSpacing.md),
                    verticalAlignment = Alignment.Top,
                ) {
                    VianBrandBadge(
                        size = 36.dp,
                        tonal = true,
                        modifier = Modifier.padding(top = VianSpacing.xxs),
                    )
                    LinkifiedText(
                        text = entry.text,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                        onOpenLink = onOpenLink,
                    )
                }
                is ChatEntry.Note -> Row(
                    modifier = Modifier
                        .padding(vertical = VianSpacing.xs)
                        .clip(RoundedCornerShape(VianSizing.controlCorner))
                        .background(VianTheme.warningSurface)
                        .padding(horizontal = VianSpacing.md, vertical = VianSpacing.sm),
                    horizontalArrangement = Arrangement.spacedBy(VianSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    VianStatusDot(VianStatusTone.WARNING)
                    Text(
                        text = entry.text,
                        color = VianTheme.statusWarning,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                // 引擎串行发出相邻的调用和结果。只折叠匹配的一对，保留未配对事件。
                is ChatEntry.ToolCalled -> {
                    val next = entries.getOrNull(index + 1) as? ChatEntry.ToolFinished
                    ToolTrace(entry.tool, entry.args, next?.takeIf { it.tool == entry.tool })
                }
                is ChatEntry.ToolFinished -> {
                    val previous = entries.getOrNull(index - 1) as? ChatEntry.ToolCalled
                    if (previous?.tool != entry.tool) ToolTrace(entry.tool, null, entry)
                }
            }
        }
    }
}

@Composable
private fun ToolTrace(tool: String, args: String?, result: ChatEntry.ToolFinished?) {
    var expanded by rememberSaveable(tool) { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val (label, tone) = when (result?.outcome) {
        null -> R.string.chat_sending to VianStatusTone.INFO
        "ok" -> R.string.chat_tool_done to VianStatusTone.SUCCESS
        "timeout" -> R.string.chat_tool_timeout to VianStatusTone.WARNING
        "rejected" -> R.string.chat_tool_rejected to VianStatusTone.WARNING
        "unavailable" -> R.string.chat_tool_unavailable to VianStatusTone.WARNING
        else -> R.string.chat_tool_failed to VianStatusTone.ERROR
    }
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = VianSpacing.xs),
        verticalArrangement = Arrangement.spacedBy(VianSpacing.sm),
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = 56.dp)
                .clip(CircleShape)
                .background(colors.surface)
                .border(VianSizing.hairline, colors.outlineVariant, CircleShape)
                .clickable(role = Role.Button) { expanded = !expanded }
                .padding(horizontal = VianSpacing.md, vertical = VianSpacing.sm),
            horizontalArrangement = Arrangement.spacedBy(VianSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            VianStatusDot(tone)
            Text(
                text = tool,
                modifier = Modifier.weight(1f, fill = false),
                style = MaterialTheme.typography.titleSmall,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = stringResource(label),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                maxLines = 1,
            )
            if (expanded) BrowserIcons.ChevronUp(colors.onSurfaceVariant, size = 18.dp)
            else BrowserIcons.ChevronDown(colors.onSurfaceVariant, size = 18.dp)
        }
        if (expanded) {
            val panelShape = RoundedCornerShape(VianSizing.controlCorner)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(panelShape)
                    .background(colors.surface)
                    .border(VianSizing.hairline, colors.outlineVariant, panelShape)
                    .padding(VianSpacing.md),
                verticalArrangement = Arrangement.spacedBy(VianSpacing.sm),
            ) {
                if (args != null) {
                    Column(verticalArrangement = Arrangement.spacedBy(VianSpacing.xs)) {
                        Text(
                            text = stringResource(R.string.chat_tool_args_label),
                            style = MaterialTheme.typography.labelSmall,
                            color = VianTheme.textTertiary,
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
                            style = MaterialTheme.typography.labelSmall,
                            color = VianTheme.textTertiary,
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
