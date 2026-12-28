package com.vian.agent.ui.browser

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vian.agent.R
import com.vian.agent.core.web.AgentControlState
import com.vian.agent.core.web.BrowserInput
import com.vian.agent.core.web.BrowserNavigationPolicy
import com.vian.agent.core.web.SearchEngine
import com.vian.agent.core.web.TabOwner
import com.vian.agent.core.web.UrlGuard
import com.vian.agent.data.store.BookmarkItem
import com.vian.agent.data.store.HistoryItem
import com.vian.agent.ui.theme.VianSizing
import com.vian.agent.ui.theme.VianSpacing
import com.vian.agent.ui.theme.VianTheme

@Composable
internal fun SearchEngine.localizedLabel(): String {
    val isZh = LocalConfiguration.current.locales[0]?.language?.equals("zh", ignoreCase = true) != false
    return if (isZh) labelZh else labelEn
}

/**
 * 浏览器顶部双行 Chrome / Edge / Ego 外壳：
 * - 第 1 行：Chrome 风格标签栏（含 Ego Agent 标记、无痕标记、新建 `+`、Agent 状态药丸、返回对话入口）
 * - 第 2 行：统一导航与地址栏（后退 / 前进 / 刷新或停止 / 主页 + 内联可编辑 Omnibox + 星标 + PC/手机切换 + 侧边栏 + 更多）
 * - 底缘 3dp 进度线（仅真实加载 1..99% 时显现，绝不卡死在 10%）
 */
@Composable
internal fun BrowserTopChrome(
    tabs: List<TabUiModel>,
    activeTab: TabUiModel,
    controlState: AgentControlState,
    showReturnToChat: Boolean,
    isBookmarked: Boolean,
    sidebarOpen: Boolean,
    omniboxEditing: Boolean,
    omniboxDraft: TextFieldValue,
    overflowMenuExpanded: Boolean,
    onSelectTab: (String) -> Unit,
    onCloseTab: (String) -> Unit,
    onNewTab: () -> Unit,
    onReturnToChat: () -> Unit,
    onAgentPillClick: () -> Unit,
    onGoBack: () -> Unit,
    onGoForward: () -> Unit,
    onReloadOrStop: () -> Unit,
    onGoHome: () -> Unit,
    onOmniboxStartEdit: () -> Unit,
    onOmniboxDraftChange: (TextFieldValue) -> Unit,
    onOmniboxSubmit: (String) -> Unit,
    onOmniboxClear: () -> Unit,
    onToggleBookmark: () -> Unit,
    onToggleDesktopMode: () -> Unit,
    onToggleSidebar: () -> Unit,
    onToggleOverflowMenu: () -> Unit,
    overflowMenuContent: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface),
    ) {
        // 第 1 行：Chrome 风格标签栏（48dp）
        BrowserTabStrip(
            tabs = tabs,
            activeTabId = activeTab.id,
            controlState = controlState,
            showReturnToChat = showReturnToChat,
            onSelectTab = onSelectTab,
            onCloseTab = onCloseTab,
            onNewTab = onNewTab,
            onReturnToChat = onReturnToChat,
            onAgentPillClick = onAgentPillClick,
        )

        // 第 2 行：统一导航 + Omnibox 工具栏（60dp）+ 底缘进度线
        Box(modifier = Modifier.fillMaxWidth()) {
            BrowserToolbarRow(
                activeTab = activeTab,
                isBookmarked = isBookmarked,
                sidebarOpen = sidebarOpen,
                omniboxEditing = omniboxEditing,
                omniboxDraft = omniboxDraft,
                overflowMenuExpanded = overflowMenuExpanded,
                onGoBack = onGoBack,
                onGoForward = onGoForward,
                onReloadOrStop = onReloadOrStop,
                onGoHome = onGoHome,
                onOmniboxStartEdit = onOmniboxStartEdit,
                onOmniboxDraftChange = onOmniboxDraftChange,
                onOmniboxSubmit = onOmniboxSubmit,
                onOmniboxClear = onOmniboxClear,
                onToggleBookmark = onToggleBookmark,
                onToggleDesktopMode = onToggleDesktopMode,
                onToggleSidebar = onToggleSidebar,
                onToggleOverflowMenu = onToggleOverflowMenu,
                overflowMenuContent = overflowMenuContent,
            )

            // 底缘发丝分隔线
            HorizontalDivider(
                modifier = Modifier.align(Alignment.BottomCenter),
                thickness = VianSizing.hairline,
                color = MaterialTheme.colorScheme.outlineVariant,
            )

            // 仅真实加载 1..99% 时覆盖在工具栏底缘的 3dp 进度条，不占位跳动
            if (activeTab.isLoading && activeTab.progress in 1..99) {
                LinearProgressIndicator(
                    progress = { activeTab.progress / 100f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .align(Alignment.BottomCenter),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = Color.Transparent,
                )
            }
        }
    }
}

@Composable
private fun BrowserTabStrip(
    tabs: List<TabUiModel>,
    activeTabId: String,
    controlState: AgentControlState,
    showReturnToChat: Boolean,
    onSelectTab: (String) -> Unit,
    onCloseTab: (String) -> Unit,
    onNewTab: () -> Unit,
    onReturnToChat: () -> Unit,
    onAgentPillClick: () -> Unit,
) {
    val scrollState = rememberScrollState()
    val newTabDesc = stringResource(R.string.browser_new_tab)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(start = VianSpacing.sm, end = VianSpacing.sm, top = 6.dp),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(VianSpacing.xs),
    ) {
        // 可横向滚动的标签页 + 新建 `+`
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .horizontalScroll(scrollState),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            tabs.forEach { tab ->
                BrowserTabChip(
                    tab = tab,
                    active = tab.id == activeTabId,
                    onClick = { onSelectTab(tab.id) },
                    onClose = { onCloseTab(tab.id) },
                )
            }

            // 紧随标签页的 `+` 新建按钮
            Box(
                modifier = Modifier
                    .padding(start = 4.dp, bottom = 4.dp)
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.65f))
                    .border(VianSizing.hairline, MaterialTheme.colorScheme.outlineVariant, CircleShape)
                    .clickable(onClick = onNewTab)
                    .semantics { contentDescription = newTabDesc }
                    .testTag("browser_new_tab"),
                contentAlignment = Alignment.Center,
            ) {
                BrowserIcons.Plus(tint = MaterialTheme.colorScheme.onSurfaceVariant, size = 16.dp)
            }
        }

        // 右侧固定区：Ego 状态药丸 + 返回对话按钮
        Row(
            modifier = Modifier.padding(bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(VianSpacing.xs),
        ) {
            if (controlState != AgentControlState.IDLE) {
                AgentControlStatusPill(controlState = controlState, onClick = onAgentPillClick)
            }
            if (showReturnToChat) {
                ReturnToChatPill(onClick = onReturnToChat)
            }
        }
    }
}

@Composable
private fun BrowserTabChip(
    tab: TabUiModel,
    active: Boolean,
    onClick: () -> Unit,
    onClose: () -> Unit,
) {
    val tabShape = RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp)
    val closeDesc = stringResource(R.string.browser_close_tab)
    val fallbackTitle = stringResource(
        if (tab.incognito) R.string.browser_incognito_tab else R.string.browser_new_tab,
    )
    val displayTitle = tab.title.ifBlank {
        BrowserNavigationPolicy.displayHost(tab.url).ifBlank { fallbackTitle }
    }

    val containerBg = when {
        active -> MaterialTheme.colorScheme.surface
        else -> Color.Transparent
    }
    val textColor = when {
        active -> MaterialTheme.colorScheme.onSurface
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Row(
        modifier = Modifier
            .widthIn(min = 152.dp, max = 236.dp)
            .height(42.dp)
            .clip(tabShape)
            .background(containerBg)
            .then(
                if (active) {
                    Modifier.border(
                        width = VianSizing.hairline,
                        color = MaterialTheme.colorScheme.outlineVariant,
                        shape = tabShape,
                    )
                } else {
                    Modifier
                },
            )
            .clickable(onClick = onClick)
            .padding(start = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // 图标槽：加载转圈 / 无痕 / Ego Agent / 站点 favicon / 默认地球
        Box(modifier = Modifier.size(18.dp), contentAlignment = Alignment.Center) {
            when {
                tab.isLoading -> CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary,
                )
                tab.incognito -> BrowserIcons.Incognito(
                    tint = MaterialTheme.colorScheme.primary,
                    size = 16.dp,
                )
                tab.owner == TabOwner.AGENT -> BrowserIcons.Sparkle(
                    tint = MaterialTheme.colorScheme.primary,
                    size = 16.dp,
                )
                tab.favicon != null -> Image(
                    bitmap = tab.favicon.asImageBitmap(),
                    contentDescription = null,
                    modifier = Modifier.size(16.dp).clip(RoundedCornerShape(3.dp)),
                )
                else -> BrowserIcons.Globe(
                    tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    size = 15.dp,
                )
            }
        }

        // 标题
        Text(
            text = displayTitle,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            ),
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )

        // Ego Agent 轻角标（若标签归 Agent 所有且已加载 favicon）
        if (tab.owner == TabOwner.AGENT) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer)
                    .padding(horizontal = 5.dp, vertical = 1.dp),
            ) {
                Text(
                    text = stringResource(R.string.browser_tab_agent_badge),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                )
            }
        }

        // 关闭按钮
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .clickable(onClick = onClose)
                .semantics { contentDescription = closeDesc },
            contentAlignment = Alignment.Center,
        ) {
            BrowserIcons.Close(
                tint = if (active) MaterialTheme.colorScheme.onSurfaceVariant else VianTheme.textTertiary,
                size = 13.dp,
            )
        }
    }
}

@Composable
private fun AgentControlStatusPill(
    controlState: AgentControlState,
    onClick: () -> Unit,
) {
    val extended = VianTheme
    val bg: Color
    val fg: Color
    val textRes: Int
    when (controlState) {
        AgentControlState.AGENT_ACTIVE -> {
            bg = extended.infoSurface
            fg = MaterialTheme.colorScheme.primary
            textRes = R.string.browser_agent_pill_active
        }
        AgentControlState.WAITING_FOR_USER -> {
            bg = extended.warningSurface
            fg = extended.statusWarning
            textRes = R.string.browser_agent_pill_handoff
        }
        AgentControlState.USER_TAKEN_OVER -> {
            bg = MaterialTheme.colorScheme.surface
            fg = MaterialTheme.colorScheme.onSurfaceVariant
            textRes = R.string.browser_agent_pill_taken_over
        }
        AgentControlState.IDLE -> return
    }

    Row(
        modifier = Modifier
            .height(34.dp)
            .clip(CircleShape)
            .background(bg)
            .border(VianSizing.hairline, fg.copy(alpha = 0.35f), CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        BrowserIcons.Sparkle(tint = fg, size = 13.dp)
        Text(
            text = stringResource(textRes),
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            maxLines = 1,
        )
    }
}

@Composable
private fun ReturnToChatPill(onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .height(34.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surface)
            .border(VianSizing.hairline, MaterialTheme.colorScheme.outline, CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        BrowserIcons.Back(tint = MaterialTheme.colorScheme.primary, size = 15.dp)
        Text(
            text = stringResource(R.string.browser_return_chat),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
        )
    }
}

@Composable
private fun BrowserToolbarRow(
    activeTab: TabUiModel,
    isBookmarked: Boolean,
    sidebarOpen: Boolean,
    omniboxEditing: Boolean,
    omniboxDraft: TextFieldValue,
    overflowMenuExpanded: Boolean,
    onGoBack: () -> Unit,
    onGoForward: () -> Unit,
    onReloadOrStop: () -> Unit,
    onGoHome: () -> Unit,
    onOmniboxStartEdit: () -> Unit,
    onOmniboxDraftChange: (TextFieldValue) -> Unit,
    onOmniboxSubmit: (String) -> Unit,
    onOmniboxClear: () -> Unit,
    onToggleBookmark: () -> Unit,
    onToggleDesktopMode: () -> Unit,
    onToggleSidebar: () -> Unit,
    onToggleOverflowMenu: () -> Unit,
    overflowMenuContent: @Composable () -> Unit,
) {
    val backDesc = stringResource(R.string.browser_back)
    val forwardDesc = stringResource(R.string.browser_forward)
    val reloadOrStopDesc = stringResource(if (activeTab.isLoading) R.string.browser_stop else R.string.browser_reload)
    val homeDesc = stringResource(R.string.browser_home)
    val sidebarDesc = stringResource(R.string.browser_sidebar_toggle)
    val moreDesc = stringResource(R.string.browser_more_menu)
    val modeDesc = stringResource(R.string.browser_mode_toggle_desc)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(60.dp)
            .padding(horizontal = VianSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        // 左侧导航键簇：后退、前进、刷新/停止、主页
        ToolbarIconButton(
            description = backDesc,
            enabled = activeTab.canGoBack,
            onClick = onGoBack,
            testTag = "browser_btn_back",
        ) { tint ->
            BrowserIcons.Back(tint = tint, size = 20.dp)
        }
        ToolbarIconButton(
            description = forwardDesc,
            enabled = activeTab.canGoForward,
            onClick = onGoForward,
            testTag = "browser_btn_forward",
        ) { tint ->
            BrowserIcons.Forward(tint = tint, size = 20.dp)
        }
        ToolbarIconButton(
            description = reloadOrStopDesc,
            enabled = activeTab.hasContent || activeTab.isLoading,
            onClick = onReloadOrStop,
            testTag = "browser_btn_reload",
        ) { tint ->
            if (activeTab.isLoading) {
                BrowserIcons.Close(tint = tint, size = 18.dp)
            } else {
                BrowserIcons.Reload(tint = tint, size = 20.dp)
            }
        }
        ToolbarIconButton(
            description = homeDesc,
            enabled = true,
            onClick = onGoHome,
            testTag = "browser_btn_home",
        ) { tint ->
            BrowserIcons.Home(tint = tint, size = 20.dp)
        }

        Spacer(Modifier.width(4.dp))

        // 中央 Omnibox（单击即编辑，无需额外「输入」按钮）
        BrowserOmnibox(
            activeTab = activeTab,
            isBookmarked = isBookmarked,
            editing = omniboxEditing,
            draft = omniboxDraft,
            onStartEdit = onOmniboxStartEdit,
            onDraftChange = onOmniboxDraftChange,
            onSubmit = onOmniboxSubmit,
            onClear = onOmniboxClear,
            onToggleBookmark = onToggleBookmark,
            modifier = Modifier.weight(1f),
        )

        Spacer(Modifier.width(4.dp))

        // 右侧工具簇：PC/手机 快速切换芯片 + 侧边栏 + 更多菜单
        Row(
            modifier = Modifier
                .height(42.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(
                    if (activeTab.desktopMode) MaterialTheme.colorScheme.surfaceVariant
                    else MaterialTheme.colorScheme.primaryContainer,
                )
                .border(
                    width = VianSizing.hairline,
                    color = MaterialTheme.colorScheme.outlineVariant,
                    shape = RoundedCornerShape(12.dp),
                )
                .clickable(onClick = onToggleDesktopMode)
                .semantics { contentDescription = modeDesc }
                .testTag("browser_btn_ua_mode")
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            val modeTint = if (activeTab.desktopMode) {
                MaterialTheme.colorScheme.onSurfaceVariant
            } else {
                MaterialTheme.colorScheme.primary
            }
            if (activeTab.desktopMode) {
                BrowserIcons.Desktop(tint = modeTint, size = 16.dp)
            } else {
                BrowserIcons.Mobile(tint = modeTint, size = 16.dp)
            }
            Text(
                text = stringResource(
                    if (activeTab.desktopMode) R.string.browser_mode_desktop else R.string.browser_mode_mobile,
                ),
                style = MaterialTheme.typography.labelSmall,
                color = modeTint,
                maxLines = 1,
            )
        }

        ToolbarIconButton(
            description = sidebarDesc,
            enabled = true,
            highlighted = sidebarOpen,
            onClick = onToggleSidebar,
            testTag = "browser_btn_sidebar",
        ) { tint ->
            BrowserIcons.Sidebar(tint = tint, active = sidebarOpen, size = 20.dp)
        }

        Box {
            ToolbarIconButton(
                description = moreDesc,
                enabled = true,
                highlighted = overflowMenuExpanded,
                onClick = onToggleOverflowMenu,
                testTag = "browser_btn_more",
            ) { tint ->
                BrowserIcons.MoreVert(tint = tint, size = 20.dp)
            }
            overflowMenuContent()
        }
    }
}

@Composable
private fun BrowserOmnibox(
    activeTab: TabUiModel,
    isBookmarked: Boolean,
    editing: Boolean,
    draft: TextFieldValue,
    onStartEdit: () -> Unit,
    onDraftChange: (TextFieldValue) -> Unit,
    onSubmit: (String) -> Unit,
    onClear: () -> Unit,
    onToggleBookmark: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val pillShape = RoundedCornerShape(24.dp)
    val focusRequester = remember { FocusRequester() }
    val addressHint = stringResource(R.string.browser_address_hint)
    val clearDesc = stringResource(R.string.browser_omnibox_clear)
    val bookmarkDesc = stringResource(
        if (isBookmarked) R.string.browser_bookmark_remove else R.string.browser_bookmark_add,
    )

    LaunchedEffect(editing) {
        if (editing) {
            runCatching { focusRequester.requestFocus() }
        }
    }

    val isLan = activeTab.hasContent && UrlGuard.isLocalOrLan(activeTab.url)
    val isHttp = activeTab.hasContent && UrlGuard.isInsecureHttp(activeTab.url)
    val isHttps = activeTab.hasContent && activeTab.url.startsWith("https://", ignoreCase = true)

    val containerColor = if (editing) {
        MaterialTheme.colorScheme.surface
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }
    val borderColor = if (editing) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }

    Row(
        modifier = modifier
            .height(46.dp)
            .clip(pillShape)
            .background(containerColor)
            .border(width = if (editing) 1.5.dp else VianSizing.hairline, color = borderColor, shape = pillShape)
            .then(
                if (!editing) {
                    Modifier.clickable(onClick = onStartEdit)
                } else {
                    Modifier
                },
            )
            .testTag("browser_omnibox")
            .padding(start = 14.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // 左侧安全/协议/搜索指示符
        when {
            editing || !activeTab.hasContent -> {
                BrowserIcons.Search(tint = MaterialTheme.colorScheme.onSurfaceVariant, size = 18.dp)
            }
            isLan -> {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(VianTheme.infoSurface)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    BrowserIcons.Lan(tint = MaterialTheme.colorScheme.primary, size = 14.dp)
                    Text(
                        text = stringResource(R.string.browser_security_lan),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            isHttp -> {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(VianTheme.warningSurface)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    BrowserIcons.Warning(tint = VianTheme.statusWarning, size = 14.dp)
                    Text(
                        text = "HTTP",
                        style = MaterialTheme.typography.labelMedium,
                        color = VianTheme.statusWarning,
                    )
                }
            }
            isHttps -> {
                BrowserIcons.Lock(tint = VianTheme.statusSuccess, size = 17.dp)
            }
            else -> {
                BrowserIcons.Globe(tint = MaterialTheme.colorScheme.onSurfaceVariant, size = 17.dp)
            }
        }

        // 中央输入/显示区
        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (editing) {
                if (draft.text.isEmpty()) {
                    Text(
                        text = addressHint,
                        style = MaterialTheme.typography.bodySmall,
                        color = VianTheme.textTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = draft,
                    onValueChange = onDraftChange,
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                        .testTag("browser_omnibox_input"),
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodySmall.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(
                        onGo = { onSubmit(draft.text) },
                    ),
                )
            } else {
                val host = BrowserNavigationPolicy.displayHost(activeTab.url)
                val shown = when {
                    !activeTab.hasContent || activeTab.url.isBlank() -> addressHint
                    host.isNotBlank() -> host
                    else -> activeTab.url
                }
                val isPlaceholder = !activeTab.hasContent || activeTab.url.isBlank()
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = shown,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontWeight = if (isPlaceholder) FontWeight.Normal else FontWeight.Medium,
                        ),
                        color = if (isPlaceholder) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!isPlaceholder && activeTab.title.isNotBlank() && activeTab.title != host) {
                        Text(
                            text = "· ${activeTab.title}",
                            style = MaterialTheme.typography.labelSmall,
                            color = VianTheme.textTertiary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        // 右侧内嵌动作：编辑态清空/退出编辑 + 前往；浏览态星标收藏
        if (editing) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onClear)
                    .semantics { contentDescription = clearDesc },
                contentAlignment = Alignment.Center,
            ) {
                BrowserIcons.Close(tint = MaterialTheme.colorScheme.onSurfaceVariant, size = 14.dp)
            }
            Box(
                modifier = Modifier
                    .height(34.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary)
                    .clickable { onSubmit(draft.text) }
                    .testTag("browser_omnibox_go")
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.action_go),
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onPrimary,
                    maxLines = 1,
                )
            }
        } else if (activeTab.hasContent && activeTab.url.isNotBlank()) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onToggleBookmark)
                    .semantics { contentDescription = bookmarkDesc }
                    .testTag("browser_btn_bookmark"),
                contentAlignment = Alignment.Center,
            ) {
                BrowserIcons.Star(
                    tint = if (isBookmarked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    filled = isBookmarked,
                    size = 19.dp,
                )
            }
        }
    }
}

/**
 * Omnibox 聚焦输入时的下拉联想卡片（搜索提示 + 书签匹配 + 历史匹配）。
 */
@Composable
internal fun OmniboxSuggestionsDropdown(
    query: String,
    engine: SearchEngine,
    bookmarks: List<BookmarkItem>,
    history: List<HistoryItem>,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val trimmed = query.trim()
    if (trimmed.isEmpty()) return

    val matchingBookmarks = remember(trimmed, bookmarks) {
        bookmarks.filter {
            it.title.contains(trimmed, ignoreCase = true) || it.url.contains(trimmed, ignoreCase = true)
        }.take(4)
    }
    val matchingHistory = remember(trimmed, history, matchingBookmarks) {
        val bookmarkUrls = matchingBookmarks.map { it.url }.toSet()
        history.filter {
            it.url !in bookmarkUrls &&
                (it.title.contains(trimmed, ignoreCase = true) || it.url.contains(trimmed, ignoreCase = true))
        }.take(4)
    }

    val isHost = BrowserInput.looksLikeHost(trimmed) ||
        trimmed.startsWith("http://", ignoreCase = true) ||
        trimmed.startsWith("https://", ignoreCase = true)
    val engineName = engine.localizedLabel()

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 180.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(VianSizing.cardCorner))
            .background(MaterialTheme.colorScheme.surface)
            .border(VianSizing.borderWidth, MaterialTheme.colorScheme.outline, RoundedCornerShape(VianSizing.cardCorner))
            .padding(vertical = 6.dp),
    ) {
        // 第 1 条：直接访问或使用当前搜索引擎搜索
        SuggestionRow(
            leading = {
                if (isHost) {
                    BrowserIcons.Globe(tint = MaterialTheme.colorScheme.primary, size = 18.dp)
                } else {
                    BrowserIcons.Search(tint = MaterialTheme.colorScheme.primary, size = 18.dp)
                }
            },
            primary = if (isHost) {
                trimmed
            } else {
                stringResource(R.string.browser_omnibox_search_with, engineName, trimmed)
            },
            secondary = if (isHost) stringResource(R.string.action_go) else engineName,
            onClick = { onSelect(trimmed) },
        )

        if (matchingBookmarks.isNotEmpty() || matchingHistory.isNotEmpty()) {
            HorizontalDivider(
                modifier = Modifier.padding(vertical = 4.dp),
                color = MaterialTheme.colorScheme.outlineVariant,
            )
        }

        matchingBookmarks.forEach { item ->
            SuggestionRow(
                leading = { BrowserIcons.Star(tint = MaterialTheme.colorScheme.primary, filled = true, size = 16.dp) },
                primary = item.title.ifBlank { BrowserNavigationPolicy.displayHost(item.url) },
                secondary = BrowserNavigationPolicy.displayHost(item.url),
                onClick = { onSelect(item.url) },
            )
        }

        matchingHistory.forEach { item ->
            SuggestionRow(
                leading = { BrowserIcons.History(tint = MaterialTheme.colorScheme.onSurfaceVariant, size = 16.dp) },
                primary = item.title.ifBlank { BrowserNavigationPolicy.displayHost(item.url) },
                secondary = BrowserNavigationPolicy.displayHost(item.url),
                onClick = { onSelect(item.url) },
            )
        }
    }
}

@Composable
private fun SuggestionRow(
    leading: @Composable () -> Unit,
    primary: String,
    secondary: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = VianSpacing.md, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        leading()
        Text(
            text = primary,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = secondary,
            style = MaterialTheme.typography.labelSmall,
            color = VianTheme.textTertiary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun ToolbarIconButton(
    description: String,
    enabled: Boolean,
    highlighted: Boolean = false,
    testTag: String? = null,
    onClick: () -> Unit,
    icon: @Composable (tint: Color) -> Unit,
) {
    val bg = when {
        highlighted -> MaterialTheme.colorScheme.primaryContainer
        else -> Color.Transparent
    }
    val tint = when {
        !enabled -> VianTheme.textTertiary.copy(alpha = 0.42f)
        highlighted -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurface
    }
    Box(
        modifier = Modifier
            .size(46.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .clickable(enabled = enabled, onClick = onClick)
            .semantics { contentDescription = description }
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        icon(tint)
    }
}
