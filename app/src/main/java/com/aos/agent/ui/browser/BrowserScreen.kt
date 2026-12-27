package com.aos.agent.ui.browser

import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aos.agent.R
import com.aos.agent.core.web.TabOwner
import com.aos.agent.ui.components.AOSCard
import com.aos.agent.ui.theme.AOSSizing
import com.aos.agent.ui.theme.AOSSpacing
import kotlinx.coroutines.delay

/**
 * 车机旗舰级人机共享浏览器（Chrome 标签顶栏 + Edge 起始页与右侧边栏 + Ego 人机协作）。
 *
 * 布局彻底移除旧版底部悬浮栏与冗余 AOSPageHeader，最大化宽屏网页可视区（约 88% 高度）；
 * 严守硬件裁剪不变量：容器 `.clipToBounds()` + 每个 WebView `LAYER_TYPE_HARDWARE`（commit c2a9325）。
 */
@Composable
fun BrowserScreen(
    viewModel: BrowserViewModel,
    onBackClick: () -> Unit,
    initialUrl: String? = null,
    initialUrlNewTab: Boolean = false,
    onUrlConsumed: () -> Unit = {},
    /** 是否显示「← 返回对话」快捷药丸（由对话页点击链接或 Agent 开页进入时开启）。 */
    showReturnToChat: Boolean = false,
    /** 行驶中：排队中的网址不能加载，等停车后由宿主切进来再打开。 */
    driveRestricted: Boolean = false,
    /** 浏览器「更多」菜单中的截图回调（替代原先遮挡网页右下角的悬浮截图键）。 */
    onCapture: (() -> Unit)? = null,
    /** AI 伴读侧边栏向对话页发送带网页上下文的提问。 */
    onAskAiAboutPage: ((String) -> Unit)? = null,
) {
    val engineState by viewModel.engineState.collectAsStateWithLifecycle()
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val bookmarks by viewModel.bookmarks.collectAsStateWithLifecycle()
    val history by viewModel.history.collectAsStateWithLifecycle()
    val quickLinks by viewModel.quickLinks.collectAsStateWithLifecycle()
    val downloads by viewModel.downloads.collectAsStateWithLifecycle()
    val queuedUrl by viewModel.queuedUrl.collectAsStateWithLifecycle()
    val sidebarOpen by viewModel.sidebarOpen.collectAsStateWithLifecycle()
    val sidebarTab by viewModel.sidebarTab.collectAsStateWithLifecycle()
    val transientNotice by viewModel.transientNotice.collectAsStateWithLifecycle()
    val context = LocalContext.current

    // 绑定当前 Activity Context 以便 HTML <select> 与输入法可用；离页仅解绑 Context，保留 WebView 存活
    DisposableEffect(context) {
        viewModel.attachHost(context)
        onDispose { viewModel.detachHost(context) }
    }

    // 全屏视频优先退出全屏；有网页历史时系统 Back 先后退一步，退无可退再交给外壳返回首页
    BackHandler(enabled = engineState.fullscreenVideo != null) {
        viewModel.tabManager.exitFullscreen()
    }
    BackHandler(enabled = engineState.fullscreenVideo == null && engineState.activeTab?.canGoBack == true) {
        viewModel.goBack()
    }

    // 从聊天点链接或 Agent 开页进来的：等引擎就绪后立即消费
    LaunchedEffect(initialUrl, initialUrlNewTab, engineState.initialized) {
        val url = initialUrl ?: return@LaunchedEffect
        if (!engineState.initialized || engineState.unavailableReason != null) return@LaunchedEffect
        if (initialUrlNewTab) {
            viewModel.navigateInNewTab(url, owner = TabOwner.AGENT)
        } else {
            viewModel.navigate(url)
        }
        onUrlConsumed()
    }

    // 行驶中排队的网址：停车后由浏览器页唯一消费
    LaunchedEffect(queuedUrl, engineState.initialized, driveRestricted) {
        val queued = queuedUrl ?: return@LaunchedEffect
        if (driveRestricted || !engineState.initialized || engineState.unavailableReason != null) {
            return@LaunchedEffect
        }
        viewModel.navigate(queued)
        viewModel.takeQueuedUrl()
    }

    // 轻反馈条 2.8 秒后自动淡出
    val activeSnackbar = engineState.snackbarMessage ?: transientNotice
    LaunchedEffect(activeSnackbar) {
        if (activeSnackbar != null) {
            delay(2_800L)
            viewModel.dismissSnackbar()
            viewModel.dismissTransientNotice()
        }
    }

    val frameShape = RoundedCornerShape(AOSSizing.cardCorner)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clip(frameShape)
            .background(MaterialTheme.colorScheme.surface)
            .border(AOSSizing.borderWidth, MaterialTheme.colorScheme.outlineVariant, frameShape),
    ) {
        val unavailableReason = engineState.unavailableReason
        when {
            unavailableReason != null -> UnavailableNotice(unavailableReason)
            !engineState.initialized || engineState.activeTab == null -> StartingNotice()
            else -> {
                BrowserMainContent(
                    viewModel = viewModel,
                    engineState = engineState,
                    activeTab = engineState.activeTab!!,
                    preferences = preferences,
                    bookmarks = bookmarks,
                    history = history,
                    quickLinks = quickLinks,
                    downloads = downloads,
                    sidebarOpen = sidebarOpen,
                    sidebarTab = sidebarTab,
                    showReturnToChat = showReturnToChat,
                    onBackClick = onBackClick,
                    onCapture = onCapture,
                    onAskAiAboutPage = onAskAiAboutPage,
                )
            }
        }

        // 底部轻反馈条
        if (activeSnackbar != null) {
            BrowserSnackbarBanner(
                message = activeSnackbar,
                onDismiss = {
                    viewModel.dismissSnackbar()
                    viewModel.dismissTransientNotice()
                },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }

        // HTML5 全屏视频承载层（覆盖整个浏览器面板）
        engineState.fullscreenVideo?.let { fs ->
            FullscreenVideoOverlay(state = fs)
        }

        // SSL 警告弹窗
        engineState.sslWarning?.let { warning ->
            SslWarningDialog(state = warning)
        }

        // JS alert / confirm / prompt 弹窗
        engineState.jsDialog?.let { dialog ->
            JsWebDialog(dialog = dialog)
        }
    }
}

@Composable
private fun BrowserMainContent(
    viewModel: BrowserViewModel,
    engineState: BrowserEngineState,
    activeTab: TabUiModel,
    preferences: com.aos.agent.data.store.BrowserPreferences,
    bookmarks: List<com.aos.agent.data.store.BookmarkItem>,
    history: List<com.aos.agent.data.store.HistoryItem>,
    quickLinks: List<com.aos.agent.data.store.QuickLinkItem>,
    downloads: List<com.aos.agent.data.store.DownloadItem>,
    sidebarOpen: Boolean,
    sidebarTab: BrowserSidebarTab,
    showReturnToChat: Boolean,
    onBackClick: () -> Unit,
    onCapture: (() -> Unit)?,
    onAskAiAboutPage: ((String) -> Unit)?,
) {
    var omniboxEditing by remember { mutableStateOf(false) }
    var omniboxDraft by remember { mutableStateOf(TextFieldValue("")) }
    var overflowExpanded by remember { mutableStateOf(false) }
    var addQuickLinkVisible by remember { mutableStateOf(false) }

    // 切换标签页时退出地址栏编辑态
    LaunchedEffect(activeTab.id) {
        omniboxEditing = false
    }

    BackHandler(enabled = omniboxEditing) {
        omniboxEditing = false
    }

    val isBookmarked = remember(activeTab.url, bookmarks) {
        activeTab.hasContent && activeTab.url.isNotBlank() && viewModel.isUrlBookmarked(activeTab.url)
    }

    fun submitOmnibox(raw: String) {
        omniboxEditing = false
        if (raw.isNotBlank()) {
            viewModel.navigate(raw)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // 顶部 Chrome/Edge/Ego 双行外壳
        BrowserTopChrome(
            tabs = engineState.tabs,
            activeTab = activeTab,
            controlState = engineState.controlState,
            showReturnToChat = showReturnToChat,
            isBookmarked = isBookmarked,
            sidebarOpen = sidebarOpen,
            omniboxEditing = omniboxEditing,
            omniboxDraft = omniboxDraft,
            overflowMenuExpanded = overflowExpanded,
            onSelectTab = viewModel::selectTab,
            onCloseTab = viewModel::closeTab,
            onNewTab = { viewModel.newBlankTab(incognito = false) },
            onReturnToChat = onBackClick,
            onAgentPillClick = { viewModel.toggleSidebar(BrowserSidebarTab.AI) },
            onGoBack = viewModel::goBack,
            onGoForward = viewModel::goForward,
            onReloadOrStop = viewModel::reloadOrStop,
            onGoHome = {
                omniboxEditing = false
                viewModel.goHome()
            },
            onOmniboxStartEdit = {
                val current = if (activeTab.hasContent) activeTab.url else ""
                omniboxDraft = TextFieldValue(
                    text = current,
                    selection = TextRange(0, current.length),
                )
                omniboxEditing = true
            },
            onOmniboxDraftChange = { omniboxDraft = it },
            onOmniboxSubmit = ::submitOmnibox,
            onOmniboxClear = {
                if (omniboxDraft.text.isEmpty()) {
                    omniboxEditing = false
                } else {
                    omniboxDraft = TextFieldValue("")
                }
            },
            onToggleBookmark = { viewModel.toggleBookmarkActive() },
            onToggleDesktopMode = viewModel::toggleDesktopMode,
            onToggleSidebar = { viewModel.toggleSidebar() },
            onToggleOverflowMenu = { overflowExpanded = !overflowExpanded },
            overflowMenuContent = {
                BrowserOverflowMenu(
                    expanded = overflowExpanded,
                    preferences = preferences,
                    zoomPercent = activeTab.zoomPercent,
                    hasContent = activeTab.hasContent,
                    onDismiss = { overflowExpanded = false },
                    onNewIncognitoTab = { viewModel.newBlankTab(incognito = true) },
                    onOpenFindInPage = viewModel::openFindInPage,
                    onZoomIn = viewModel::zoomIn,
                    onZoomOut = viewModel::zoomOut,
                    onResetZoom = viewModel::resetZoom,
                    onToggleDarkWebPages = viewModel::setDarkWebPages,
                    onToggleBlockHijack = viewModel::setBlockAppHijack,
                    onSelectSearchEngine = viewModel::selectSearchEngine,
                    onCapture = onCapture,
                    onClearData = viewModel::clearBrowsingData,
                )
            },
        )

        // Ego 人机协作横幅（仅在 Agent 活动 / 请求人工接管 / 用户已接管时展开）
        EgoCollaborationBanner(
            controlState = engineState.controlState,
            actionLabel = engineState.agentActionLabel,
            handoffReason = engineState.handoffReason,
            onTakeOver = viewModel::userTakeOver,
            onCompleteHandoff = viewModel::completeHandoff,
            onCancelHandoff = viewModel::cancelHandoff,
            onResumeAgent = viewModel::resumeAgentControl,
        )

        // 主体区：左侧全幅 WebView/起始页/错误页 + 右侧 Edge 风格滑入边栏
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            Row(modifier = Modifier.fillMaxSize()) {
                // WebView 承载区：必须保留 .clipToBounds() 防止车机硬件合成越界绘制！
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clipToBounds()
                        .background(MaterialTheme.colorScheme.background),
                ) {
                    val webView = engineState.activeWebView
                    if (webView != null) {
                        WebViewPane(webView = webView)
                    }

                    // 未加载真实网页时覆盖 Edge 风格起始页
                    if (!activeTab.hasContent) {
                        BrowserStartPage(
                            incognito = activeTab.incognito,
                            searchEngine = preferences.searchEngine,
                            quickLinks = quickLinks,
                            bookmarks = bookmarks,
                            recentHistory = history,
                            onSearchOrNavigate = { input ->
                                omniboxEditing = false
                                viewModel.navigate(input)
                            },
                            onSelectSearchEngine = viewModel::selectSearchEngine,
                            onAddQuickLinkClick = { addQuickLinkVisible = true },
                            onDeleteQuickLink = viewModel::deleteQuickLink,
                        )
                    }

                    // 主文档加载失败或被安全守卫拦截时覆盖 Kiln Porcelain 原生错误页
                    val pageError = activeTab.error
                    if (pageError != null) {
                        BrowserErrorOverlay(
                            error = pageError,
                            onRetry = viewModel::reloadOrStop,
                            onGoHome = viewModel::goHome,
                        )
                    }

                    // 页内查找悬浮条
                    if (engineState.findVisible) {
                        FindInPageBar(
                            query = engineState.findQuery,
                            activeMatch = engineState.findActiveMatch,
                            totalMatches = engineState.findTotalMatches,
                            onQueryChange = viewModel::updateFindQuery,
                            onPrev = { viewModel.findNext(forward = false) },
                            onNext = { viewModel.findNext(forward = true) },
                            onClose = viewModel::closeFindInPage,
                            modifier = Modifier.align(Alignment.TopEnd),
                        )
                    }
                }

                // 右侧滑入边栏（与网页并排，不遮蔽左侧内容）
                AnimatedVisibility(
                    visible = sidebarOpen,
                    enter = slideInHorizontally(initialOffsetX = { it }) + fadeIn(),
                    exit = slideOutHorizontally(targetOffsetX = { it }) + fadeOut(),
                ) {
                    BrowserSidebar(
                        selectedTab = sidebarTab,
                        activeTab = activeTab,
                        bookmarks = bookmarks,
                        history = history,
                        downloads = downloads,
                        onSelectTab = viewModel::selectSidebarTab,
                        onClose = viewModel::closeSidebar,
                        onOpenUrl = { url, inNewTab ->
                            if (inNewTab) viewModel.navigateInNewTab(url) else viewModel.navigate(url)
                        },
                        onDeleteBookmark = viewModel::deleteBookmark,
                        onDeleteHistory = viewModel::deleteHistory,
                        onClearHistory = viewModel::clearHistory,
                        onDeleteDownload = viewModel::deleteDownload,
                        onAskAiAboutPage = { prompt ->
                            viewModel.closeSidebar()
                            onAskAiAboutPage?.invoke(prompt)
                        },
                    )
                }
            }

            // Omnibox 聚焦输入时的下拉联想覆盖层（悬于主体区顶部）
            if (omniboxEditing && omniboxDraft.text.isNotBlank()) {
                OmniboxSuggestionsDropdown(
                    query = omniboxDraft.text,
                    engine = preferences.searchEngine,
                    bookmarks = bookmarks,
                    history = history,
                    onSelect = ::submitOmnibox,
                    onDismiss = { omniboxEditing = false },
                    modifier = Modifier.align(Alignment.TopCenter),
                )
            }
        }
    }

    if (addQuickLinkVisible) {
        AddQuickLinkDialog(
            onDismiss = { addQuickLinkVisible = false },
            onSave = { title, url ->
                addQuickLinkVisible = false
                viewModel.addQuickLink(title, url)
            },
        )
    }
}

/**
 * Compose ↔ WebView 桥接。
 *
 * 使用 `key(webView)` 保证切标签或休眠恢复后绑定最新存活实例；
 * 挂载前先从旧父容器摘除、卸载时同步摘除，彻底杜绝 `child already has a parent` 崩溃；
 * 强制 `LAYER_TYPE_HARDWARE` 防止车机越界覆盖左侧导航轨或顶栏（commit c2a9325）。
 */
@Composable
private fun WebViewPane(webView: WebView) {
    key(webView) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = {
                (webView.parent as? ViewGroup)?.removeView(webView)
                webView.apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                    setLayerType(View.LAYER_TYPE_HARDWARE, null)
                }
            },
            onRelease = { view ->
                (view.parent as? ViewGroup)?.removeView(view)
            },
        )
    }
}

@Composable
private fun StartingNotice() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(
            text = stringResource(R.string.browser_starting),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun UnavailableNotice(reason: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        AOSCard(modifier = Modifier.fillMaxWidth(0.6f)) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = stringResource(R.string.browser_unavailable),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(AOSSpacing.sm))
                Text(
                    text = reason,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
