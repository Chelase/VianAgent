package com.vian.agent.ui.browser

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Application
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.content.MutableContextWrapper
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Looper
import android.os.Message
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.SslErrorHandler
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import com.vian.agent.R
import com.vian.agent.core.web.AgentControlState
import com.vian.agent.core.web.BrowserController
import com.vian.agent.core.web.BrowserInput
import com.vian.agent.core.web.BrowserNavigationPolicy
import com.vian.agent.core.web.BrowserSession
import com.vian.agent.core.web.BrowserSessionHolder
import com.vian.agent.core.web.HandoffResult
import com.vian.agent.core.web.SearchEngine
import com.vian.agent.core.web.TabOwner
import com.vian.agent.core.web.TabSummary
import com.vian.agent.core.web.UrlGuard
import com.vian.agent.core.web.WebCapability
import com.vian.agent.data.store.BrowserDataStore
import com.vian.agent.data.store.DownloadItem
import com.vian.agent.data.store.DownloadStatus
import com.vian.agent.data.store.PersistedTab
import com.vian.agent.data.store.PersistedTabSession
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/** 主文档加载失败时的结构化错误，用于渲染 Kiln Porcelain 原生错误页。 */
data class BrowserPageError(
    val errorCode: Int,
    val description: String,
    val readableReason: String,
    val failingUrl: String,
)

/** JS alert / confirm / prompt 弹窗状态（由 Compose 对话框承载）。 */
sealed interface JsDialogState {
    data class Alert(
        val message: String,
        val url: String,
        val onConfirm: () -> Unit,
    ) : JsDialogState

    data class Confirm(
        val message: String,
        val url: String,
        val onResult: (Boolean) -> Unit,
    ) : JsDialogState

    data class Prompt(
        val message: String,
        val defaultValue: String,
        val url: String,
        val onResult: (String?) -> Unit,
    ) : JsDialogState
}

/** SSL 证书警告状态：绝不静默放行，交由用户确认。 */
data class SslWarningState(
    val url: String,
    val errorDescription: String,
    val onProceed: () -> Unit,
    val onCancel: () -> Unit,
)

/** HTML5 全屏视频承载态。 */
data class FullscreenVideoState(
    val view: View,
    val onExit: () -> Unit,
)

/** 单个标签页的不可变 UI 快照。 */
data class TabUiModel(
    val id: String,
    val title: String = "",
    val url: String = "",
    val isLoading: Boolean = false,
    val progress: Int = 0,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val error: BrowserPageError? = null,
    val hasContent: Boolean = false,
    val owner: TabOwner = TabOwner.USER,
    val desktopMode: Boolean = true,
    val incognito: Boolean = false,
    val zoomPercent: Int = 100,
    val favicon: Bitmap? = null,
    val isHibernated: Boolean = false,
)

/** 多标签浏览器引擎整体状态快照。 */
data class BrowserEngineState(
    val initialized: Boolean = false,
    val unavailableReason: String? = null,
    val tabs: List<TabUiModel> = emptyList(),
    val activeTabId: String? = null,
    val activeWebView: WebView? = null,
    val controlState: AgentControlState = AgentControlState.IDLE,
    val agentActionLabel: String? = null,
    val handoffReason: String? = null,
    val jsDialog: JsDialogState? = null,
    val sslWarning: SslWarningState? = null,
    val fullscreenVideo: FullscreenVideoState? = null,
    val snackbarMessage: String? = null,
    val findVisible: Boolean = false,
    val findQuery: String = "",
    val findActiveMatch: Int = 0,
    val findTotalMatches: Int = 0,
) {
    val activeTab: TabUiModel?
        get() = tabs.firstOrNull { it.id == activeTabId } ?: tabs.firstOrNull()
}

/**
 * 车机多标签人机共享 WebView 引擎（实现 [BrowserSession]）。
 *
 * 核心能力与硬件不变量：
 * 1. **跨导航存活**：挂在 [BrowserViewModel] 上，在浏览器与对话/首页之间切换不销毁活动标签，
 *    页面状态不丢，且 Agent 在对话页也能直接读取/操作标签页；仅在 [releaseAll]（ViewModel 销毁）释放全部实例。
 * 2. **LRU WebView 池**：最多 10 个标签页，同时最多保活 4 个真实 [WebView] 实例；超出上限或收到
 *    `onTrimMemory` 时把后台标签 `saveState(Bundle)` 休眠并销毁 native 实例，切回时自动重建并恢复。
 * 3. **硬件离屏层防越界绘制**：每个 WebView 强制 `setLayerType(View.LAYER_TYPE_HARDWARE, null)`，
 *    配合容器 `.clipToBounds()` 彻底避免在车机上覆盖左侧导航轨或顶栏（commit c2a9325）。
 * 4. **国内站点兼容**：桌面 Chrome UA（无 `; wv)`）、拦截 `baiduboxapp://`/`zhihu://`/`bilibili://`/`intent://`
 *    唤端跳转与劫持脚本、支持 `target="_blank"` 开新标签、3P Cookie、混合内容、HTML5 全屏、文件上传、下载。
 * 5. **Ego 人机协作**：标签归属（USER / AGENT）、操作通知横幅、一键接管（USER_TAKEN_OVER）、
 *    `requestHandoff` 挂起等待人工完成登录/验证码/支付。
 */
class BrowserTabManager(
    private val application: Application,
    private val dataStore: BrowserDataStore,
    private val scope: CoroutineScope,
    private val onRequestFileChooser: (Intent) -> Boolean,
) : BrowserSession {

    private class ManagedTab(
        val id: String,
        var title: String = "",
        var url: String = "",
        var isLoading: Boolean = false,
        var progress: Int = 0,
        var canGoBack: Boolean = false,
        var canGoForward: Boolean = false,
        var error: BrowserPageError? = null,
        var mainFrameErrorUrl: String? = null,
        var hasContent: Boolean = false,
        val owner: TabOwner = TabOwner.USER,
        var desktopMode: Boolean = true,
        val incognito: Boolean = false,
        var zoomPercent: Int = 100,
        var favicon: Bitmap? = null,
        var lastActiveAt: Long = System.nanoTime(),
        var webView: WebView? = null,
        var contextWrapper: MutableContextWrapper? = null,
        var savedState: Bundle? = null,
    ) {
        fun toUiModel(): TabUiModel = TabUiModel(
            id = id,
            title = title,
            url = url,
            isLoading = isLoading,
            progress = progress,
            canGoBack = canGoBack,
            canGoForward = canGoForward,
            error = error,
            hasContent = hasContent,
            owner = owner,
            desktopMode = desktopMode,
            incognito = incognito,
            zoomPercent = zoomPercent,
            favicon = favicon,
            isHibernated = webView == null && (savedState != null || (hasContent && url.isNotBlank())),
        )

        fun toSummary(activeId: String?): TabSummary = TabSummary(
            id = id,
            title = title,
            url = url,
            active = id == activeId,
            owner = owner,
            isLoading = isLoading,
            incognito = incognito,
        )
    }

    private val appContext: Context = application.applicationContext
    private val tabCounter = AtomicInteger(0)
    private val injectLock = Mutex()
    private val downloadClient by lazy { OkHttpClient() }

    private val tabs = mutableListOf<ManagedTab>()
    private var activeTabIdInternal: String? = null
    private var hostActivityContext: Context? = null
    private var initialized = false
    private var unavailableReasonInternal: String? = null

    private var customViewCallback: WebChromeClient.CustomViewCallback? = null
    private var pendingFileCallback: ValueCallback<Array<Uri>>? = null
    private var pendingHandoff: CompletableDeferred<HandoffResult>? = null

    @Volatile
    private var recentPopupTabId: String? = null

    @Volatile
    private var lastJsDialogText: String? = null

    @Volatile
    private var lastPersistedSession: PersistedTabSession? = null

    @Volatile
    private var controlStateInternal: AgentControlState = AgentControlState.IDLE

    private var agentActionLabelInternal: String? = null
    private var handoffReasonInternal: String? = null
    private var jsDialogInternal: JsDialogState? = null
    private var sslWarningInternal: SslWarningState? = null
    private var fullscreenVideoInternal: FullscreenVideoState? = null
    private var snackbarInternal: String? = null
    private var findVisibleInternal: Boolean = false
    private var findQueryInternal: String = ""
    private var findActiveMatchInternal: Int = 0
    private var findTotalMatchesInternal: Int = 0

    private val _state = MutableStateFlow(BrowserEngineState())
    val state: StateFlow<BrowserEngineState> = _state.asStateFlow()

    // -------------------------------------------------------- 生命周期与宿主绑定

    /**
     * 绑定当前可见的 Activity Context，并幂等完成首次 WebView 能力探测与默认标签创建。
     * 必须在主线程调用。
     */
    fun attachHost(activityContext: Context) {
        hostActivityContext = activityContext
        tabs.forEach { it.contextWrapper?.baseContext = activityContext }

        if (initialized) {
            // 确保当前活动标签拥有存活的 WebView（如内存紧张后切回）
            activeManagedTab()?.let { tab ->
                if (tab.webView == null && unavailableReasonInternal == null) {
                    ensureWebView(tab)
                }
            }
            publishState()
            return
        }

        val persisted = dataStore.loadTabs()
        val restoredSavedTabs = persisted.tabs.take(MAX_TABS)
        if (restoredSavedTabs.isNotEmpty()) {
            syncTabCounter(restoredSavedTabs.map { it.id })
            val restoredTabs = restoredSavedTabs.map { saved ->
                ManagedTab(
                    id = saved.id,
                    title = saved.title.ifBlank { BrowserNavigationPolicy.displayHost(saved.url) },
                    url = saved.url,
                    hasContent = true,
                    owner = TabOwner.USER,
                    desktopMode = saved.desktopMode,
                    incognito = false,
                    zoomPercent = saved.zoomPercent.coerceIn(
                        BrowserDataStore.MIN_ZOOM_PERCENT,
                        BrowserDataStore.MAX_ZOOM_PERCENT,
                    ),
                )
            }
            val activeTab = restoredTabs.firstOrNull { it.id == persisted.activeTabId } ?: restoredTabs.first()
            val wrapper = MutableContextWrapper(activityContext)
            activeTab.contextWrapper = wrapper
            val probe = WebCapability.probe(wrapper) { configureWebView(it, activeTab) }
            val probedWebView = probe.webView
            if (probedWebView == null) {
                val reason = (probe.availability as? WebCapability.Availability.Unavailable)?.reason
                    ?: appContext.getString(R.string.browser_unavailable)
                unavailableReasonInternal = reason
                initialized = true
                BrowserSessionHolder.markUnavailable(reason)
                publishState()
                return
            }

            activeTab.webView = probedWebView
            activeTab.lastActiveAt = System.nanoTime()
            tabs.addAll(restoredTabs)
            activeTabIdInternal = activeTab.id
            initialized = true
            lastPersistedSession = buildPersistedSession()
            BrowserSessionHolder.register(this)
            loadUrlInTab(activeTab, activeTab.url)
            return
        }

        val wrapper = MutableContextWrapper(activityContext)
        val prefs = dataStore.preferences.value
        val firstTab = ManagedTab(
            id = nextTabId(),
            owner = TabOwner.USER,
            desktopMode = prefs.desktopMode,
            incognito = false,
            zoomPercent = prefs.zoomPercent,
            contextWrapper = wrapper,
        )
        val probe = WebCapability.probe(wrapper) { configureWebView(it, firstTab) }
        val probedWebView = probe.webView
        if (probedWebView == null) {
            val reason = (probe.availability as? WebCapability.Availability.Unavailable)?.reason
                ?: appContext.getString(R.string.browser_unavailable)
            unavailableReasonInternal = reason
            initialized = true
            BrowserSessionHolder.markUnavailable(reason)
            publishState()
            return
        }

        firstTab.webView = probedWebView
        tabs.add(firstTab)
        activeTabIdInternal = firstTab.id
        initialized = true
        lastPersistedSession = PersistedTabSession()
        BrowserSessionHolder.register(this)
        publishState()
    }

    /** 立即将 Chromium 内存中的 Cookie 刷盘，避免覆盖安装或强杀丢登录态。 */
    fun flushCookies() {
        runCatching { CookieManager.getInstance().flush() }
    }

    /** 刷盘 Cookie 并同步持久化当前所有非无痕标签页，供退后台 / 安装更新 / 销毁前调用。 */
    fun flushSession() {
        flushCookies()
        persistTabs(force = true)
    }

    /** 浏览器页离开前台组合时解绑 Activity 引用，防止主题重建/页面切换泄露 Activity，但保留 WebView 存活。 */
    fun detachHost(activityContext: Context) {
        flushSession()
        if (hostActivityContext === activityContext) {
            hostActivityContext = null
            tabs.forEach { it.contextWrapper?.baseContext = appContext }
        }
        // 全屏视频离开时主动退出
        if (fullscreenVideoInternal != null) {
            exitFullscreen()
        }
    }

    /** 收到系统内存压力时，休眠所有非活动标签页的 WebView，保活当前活动标签。 */
    fun onTrimMemory(level: Int) {
        if (level < ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) return
        scope.launch(Dispatchers.Main.immediate) {
            flushSession()
            val activeId = activeTabIdInternal
            var changed = false
            tabs.forEach { tab ->
                if (tab.id != activeId && tab.webView != null) {
                    hibernateTab(tab)
                    changed = true
                }
            }
            if (changed) publishState()
        }
    }

    /** ViewModel 销毁时彻底释放全部 WebView 与挂起状态。 */
    fun releaseAll() {
        if (initialized && unavailableReasonInternal == null) {
            flushSession()
        } else {
            flushCookies()
        }
        BrowserSessionHolder.unregister(this)
        pendingHandoff?.complete(HandoffResult.Unavailable("浏览器已关闭"))
        pendingHandoff = null
        pendingFileCallback?.onReceiveValue(null)
        pendingFileCallback = null
        customViewCallback = null
        fullscreenVideoInternal = null
        jsDialogInternal = null
        sslWarningInternal = null

        tabs.forEach { tab ->
            destroyWebView(tab.webView)
            tab.webView = null
            tab.savedState = null
            tab.contextWrapper = null
        }
        tabs.clear()
        activeTabIdInternal = null
        initialized = false
        lastPersistedSession = null
        publishState()
    }

    // -------------------------------------------------------- 用户侧导航与标签管理

    fun navigate(input: String) {
        val tab = activeManagedTab() ?: return
        val engine = dataStore.preferences.value.searchEngine
        val resolved = BrowserInput.resolve(input, engine) ?: return
        loadUrlInTab(tab, resolved)
    }

    fun navigateInNewTab(input: String, owner: TabOwner = TabOwner.USER, incognito: Boolean = false) {
        val engine = dataStore.preferences.value.searchEngine
        val resolved = if (input.isBlank()) "" else BrowserInput.resolve(input, engine).orEmpty()
        createTabInternal(url = resolved, owner = owner, incognito = incognito, activate = true)
    }

    fun newBlankTab(incognito: Boolean = false) {
        createTabInternal(url = "", owner = TabOwner.USER, incognito = incognito, activate = true)
    }

    fun selectTab(tabId: String) {
        val target = tabs.firstOrNull { it.id == tabId } ?: return
        if (activeTabIdInternal == target.id && target.webView != null) return
        activeTabIdInternal = target.id
        target.lastActiveAt = System.nanoTime()
        if (findVisibleInternal) closeFindInPage()
        ensureWebView(target)
        flushCookies()
        persistTabs()
        publishState()
    }

    fun closeTabByUser(tabId: String) {
        closeTabInternal(tabId, allowClosingUserTab = true)
    }

    fun goBackActive() {
        val tab = activeManagedTab() ?: return
        val view = tab.webView ?: return
        if (view.canGoBack()) {
            tab.error = null
            tab.mainFrameErrorUrl = null
            view.goBack()
        }
    }

    fun goForwardActive() {
        val tab = activeManagedTab() ?: return
        val view = tab.webView ?: return
        if (view.canGoForward()) {
            tab.error = null
            tab.mainFrameErrorUrl = null
            view.goForward()
        }
    }

    fun reloadOrStopActive() {
        val tab = activeManagedTab() ?: return
        val view = ensureWebView(tab) ?: return
        if (tab.isLoading) {
            view.stopLoading()
            tab.isLoading = false
            tab.progress = 0
            publishState()
        } else {
            val retryUrl = tab.error?.failingUrl?.takeIf { it.isNotBlank() } ?: tab.url
            if (retryUrl.isNotBlank() &&
                (tab.error?.errorCode == ERROR_GUARD_BLOCKED || view.url.orEmpty().startsWith("chrome-error://"))
            ) {
                loadUrlInTab(tab, retryUrl)
            } else if (retryUrl.isNotBlank()) {
                tab.error = null
                tab.mainFrameErrorUrl = null
                view.reload()
                publishState()
            }
        }
    }

    fun goHomeActive() {
        val tab = activeManagedTab() ?: return
        tab.webView?.stopLoading()
        tab.hasContent = false
        tab.isLoading = false
        tab.progress = 0
        tab.error = null
        tab.mainFrameErrorUrl = null
        tab.title = ""
        tab.url = ""
        tab.favicon = null
        if (findVisibleInternal) closeFindInPage()
        flushCookies()
        persistTabs()
        publishState()
    }

    fun toggleDesktopModeActive() {
        val tab = activeManagedTab() ?: return
        val next = !tab.desktopMode
        tab.desktopMode = next
        dataStore.updatePreferences { it.copy(desktopMode = next) }
        tab.webView?.let { wv ->
            wv.settings.userAgentString = if (next) {
                BrowserNavigationPolicy.DESKTOP_USER_AGENT
            } else {
                BrowserNavigationPolicy.MOBILE_USER_AGENT
            }
            if (tab.hasContent && tab.url.isNotBlank()) {
                wv.loadUrl(tab.url)
            }
        }
        persistTabs()
        publishState()
    }

    fun adjustZoom(delta: Int) {
        val tab = activeManagedTab() ?: return
        val next = (tab.zoomPercent + delta).coerceIn(BrowserDataStore.MIN_ZOOM_PERCENT, BrowserDataStore.MAX_ZOOM_PERCENT)
        setZoom(next)
    }

    fun setZoom(percent: Int) {
        val clamped = percent.coerceIn(BrowserDataStore.MIN_ZOOM_PERCENT, BrowserDataStore.MAX_ZOOM_PERCENT)
        dataStore.updatePreferences { it.copy(zoomPercent = clamped) }
        tabs.forEach { tab ->
            tab.zoomPercent = clamped
            tab.webView?.settings?.textZoom = clamped
        }
        persistTabs()
        publishState()
    }

    fun setDarkWebPages(enabled: Boolean) {
        dataStore.updatePreferences { it.copy(darkWebPages = enabled) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            tabs.forEach { tab ->
                tab.webView?.settings?.isAlgorithmicDarkeningAllowed = enabled
            }
        }
        publishState()
    }

    fun setBlockAppHijack(enabled: Boolean) {
        dataStore.updatePreferences { it.copy(blockAppHijack = enabled) }
        publishState()
    }

    fun setSearchEngine(engine: SearchEngine) {
        dataStore.updatePreferences { it.copy(searchEngineId = engine.id) }
        publishState()
    }

    fun clearBrowsingData() {
        tabs.forEach { tab ->
            tab.webView?.clearCache(true)
        }
        runCatching { WebStorage.getInstance().deleteAllData() }
        runCatching {
            val cm = CookieManager.getInstance()
            cm.removeAllCookies(null)
            cm.flush()
        }
        dataStore.clearBrowsingData(clearHistory = true, clearDownloads = false, clearTabs = true)
        lastPersistedSession = PersistedTabSession()
        if (initialized && unavailableReasonInternal == null) {
            if (findVisibleInternal) closeFindInPage()
            tabs.forEach { tab ->
                destroyWebView(tab.webView)
                tab.webView = null
                tab.savedState = null
                tab.contextWrapper = null
            }
            tabs.clear()
            val prefs = dataStore.preferences.value
            val replacement = ManagedTab(
                id = nextTabId(),
                owner = TabOwner.USER,
                desktopMode = prefs.desktopMode,
                incognito = false,
                zoomPercent = prefs.zoomPercent,
            )
            tabs.add(replacement)
            activeTabIdInternal = replacement.id
            ensureWebView(replacement, autoLoadUrl = false)
        }
        showSnackbar(appContext.getString(R.string.browser_data_cleared))
    }

    // -------------------------------------------------------- 页内查找

    fun openFindInPage() {
        findVisibleInternal = true
        publishState()
    }

    fun updateFindQuery(query: String) {
        findQueryInternal = query
        val wv = activeManagedTab()?.webView
        if (query.isEmpty()) {
            wv?.clearMatches()
            findActiveMatchInternal = 0
            findTotalMatchesInternal = 0
        } else {
            wv?.findAllAsync(query)
        }
        publishState()
    }

    fun findNext(forward: Boolean) {
        if (findQueryInternal.isBlank()) return
        activeManagedTab()?.webView?.findNext(forward)
    }

    fun closeFindInPage() {
        findVisibleInternal = false
        findQueryInternal = ""
        findActiveMatchInternal = 0
        findTotalMatchesInternal = 0
        activeManagedTab()?.webView?.clearMatches()
        publishState()
    }

    // -------------------------------------------------------- Ego 人机协作控制

    fun userTakeOver() {
        controlStateInternal = AgentControlState.USER_TAKEN_OVER
        agentActionLabelInternal = null
        handoffReasonInternal = null
        pendingHandoff?.complete(HandoffResult.Cancelled("用户已主动接管浏览器"))
        pendingHandoff = null
        publishState()
    }

    fun completeHandoff(note: String = "") {
        val deferred = pendingHandoff
        pendingHandoff = null
        controlStateInternal = AgentControlState.IDLE
        handoffReasonInternal = null
        deferred?.complete(HandoffResult.Completed(note))
        publishState()
    }

    fun cancelHandoff(reason: String = "用户取消人工接管") {
        val deferred = pendingHandoff
        pendingHandoff = null
        controlStateInternal = AgentControlState.IDLE
        handoffReasonInternal = null
        deferred?.complete(HandoffResult.Cancelled(reason))
        publishState()
    }

    fun resumeAgentControl() {
        if (controlStateInternal == AgentControlState.USER_TAKEN_OVER) {
            controlStateInternal = AgentControlState.IDLE
            agentActionLabelInternal = null
            publishState()
        }
    }

    fun dismissSnackbar() {
        if (snackbarInternal != null) {
            snackbarInternal = null
            publishState()
        }
    }

    fun exitFullscreen() {
        val cb = customViewCallback
        customViewCallback = null
        fullscreenVideoInternal = null
        runCatching { cb?.onCustomViewHidden() }
        publishState()
    }

    fun onFileChooserResult(resultCode: Int, data: Intent?) {
        val cb = pendingFileCallback ?: return
        pendingFileCallback = null
        val uris = if (resultCode == Activity.RESULT_OK) {
            WebChromeClient.FileChooserParams.parseResult(resultCode, data)
        } else {
            null
        }
        cb.onReceiveValue(uris)
    }

    // -------------------------------------------------------- BrowserSession 协议实现

    override val isAttached: Boolean
        get() = _state.value.let { it.initialized && it.unavailableReason == null && it.tabs.isNotEmpty() }

    override val isLoading: Boolean
        get() = _state.value.activeTab?.isLoading == true

    override fun currentUrl(): String? =
        _state.value.activeTab?.url?.takeIf { it.isNotBlank() }

    override fun currentTitle(): String? =
        _state.value.activeTab?.title?.takeIf { it.isNotBlank() }

    override suspend fun evaluate(script: String, timeoutMillis: Long): BrowserSession.JsOutcome {
        return injectLock.withLock {
            val target = withContext(Dispatchers.Main.immediate) {
                activeManagedTab()?.let { ensureWebView(it) }
            } ?: return@withLock BrowserSession.JsOutcome.Failed("浏览器页未打开")

            try {
                val deferred = CompletableDeferred<String?>()
                withContext(Dispatchers.Main) {
                    target.evaluateJavascript(script) { raw -> deferred.complete(raw) }
                }
                val raw = withTimeoutOrNull(timeoutMillis) { deferred.await() }
                    ?: return@withLock BrowserSession.JsOutcome.Failed("脚本执行超时（${timeoutMillis}ms）")
                BrowserSession.JsOutcome.Ok(BrowserController.decodeJsResult(raw))
            } catch (error: Throwable) {
                BrowserSession.JsOutcome.Failed("${error.javaClass.simpleName}: ${error.message}")
            }
        }
    }

    override fun listTabs(): List<TabSummary> {
        val snap = _state.value
        val activeId = snap.activeTabId
        return snap.tabs.map {
            TabSummary(
                id = it.id,
                title = it.title,
                url = it.url,
                active = it.id == activeId,
                owner = it.owner,
                isLoading = it.isLoading,
                incognito = it.incognito,
            )
        }
    }

    override fun activeTabId(): String? = _state.value.activeTabId

    override suspend fun openTab(url: String, owner: TabOwner, activate: Boolean): String? =
        withContext(Dispatchers.Main) {
            if (!initialized || unavailableReasonInternal != null) return@withContext null
            createTabInternal(url = url, owner = owner, incognito = false, activate = activate)
        }

    override suspend fun switchTab(tabId: String): Boolean =
        withContext(Dispatchers.Main) {
            val exists = tabs.any { it.id == tabId }
            if (!exists) return@withContext false
            selectTab(tabId)
            true
        }

    override suspend fun closeTab(tabId: String, allowClosingUserTab: Boolean): Boolean =
        withContext(Dispatchers.Main) {
            closeTabInternal(tabId, allowClosingUserTab)
        }

    override suspend fun goBack(): Boolean =
        withContext(Dispatchers.Main) {
            val view = activeManagedTab()?.let { ensureWebView(it) } ?: return@withContext false
            if (!view.canGoBack()) return@withContext false
            goBackActive()
            true
        }

    override suspend fun goForward(): Boolean =
        withContext(Dispatchers.Main) {
            val view = activeManagedTab()?.let { ensureWebView(it) } ?: return@withContext false
            if (!view.canGoForward()) return@withContext false
            goForwardActive()
            true
        }

    override suspend fun reload(): Boolean =
        withContext(Dispatchers.Main) {
            val tab = activeManagedTab() ?: return@withContext false
            if (!tab.hasContent && tab.url.isBlank()) return@withContext false
            val view = ensureWebView(tab) ?: return@withContext false
            tab.error = null
            tab.mainFrameErrorUrl = null
            view.reload()
            publishState()
            true
        }

    override fun controlState(): AgentControlState = controlStateInternal

    override fun notifyAgentAction(label: String) {
        scope.launch(Dispatchers.Main.immediate) {
            // 若用户已主动接管，不覆盖接管态
            if (controlStateInternal == AgentControlState.USER_TAKEN_OVER) return@launch
            controlStateInternal = AgentControlState.AGENT_ACTIVE
            agentActionLabelInternal = label
            publishState()
        }
    }

    override fun clearAgentAction() {
        scope.launch(Dispatchers.Main.immediate) {
            if (controlStateInternal == AgentControlState.AGENT_ACTIVE) {
                controlStateInternal = AgentControlState.IDLE
                agentActionLabelInternal = null
                publishState()
            }
        }
    }

    override suspend fun requestHandoff(reason: String, timeoutMs: Long): HandoffResult {
        val deferred = withContext(Dispatchers.Main) {
            pendingHandoff?.complete(HandoffResult.Cancelled("已被新的接管请求取代"))
            val next = CompletableDeferred<HandoffResult>()
            pendingHandoff = next
            controlStateInternal = AgentControlState.WAITING_FOR_USER
            handoffReasonInternal = reason
            agentActionLabelInternal = null
            publishState()
            next
        }
        val outcome = withTimeoutOrNull(timeoutMs) { deferred.await() }
        if (outcome != null) return outcome

        withContext(Dispatchers.Main) {
            if (pendingHandoff === deferred) {
                pendingHandoff = null
                controlStateInternal = AgentControlState.IDLE
                handoffReasonInternal = null
                publishState()
            }
        }
        return HandoffResult.TimedOut("等待人工操作超时（${timeoutMs / 1000}秒）")
    }

    override fun consumeRecentPopupTabId(): String? {
        val id = recentPopupTabId
        recentPopupTabId = null
        return id
    }

    override fun lastJsDialogMessage(): String? = lastJsDialogText

    override fun activeSearchEngine(): SearchEngine = dataStore.preferences.value.searchEngine

    // -------------------------------------------------------- 内部多标签与 LRU WebView 池

    private fun activeManagedTab(): ManagedTab? =
        tabs.firstOrNull { it.id == activeTabIdInternal } ?: tabs.firstOrNull()

    private fun createTabInternal(
        url: String,
        owner: TabOwner,
        incognito: Boolean,
        activate: Boolean,
    ): String? {
        if (unavailableReasonInternal != null) return null
        if (tabs.size >= MAX_TABS) {
            showSnackbar(appContext.getString(R.string.browser_tab_limit_reached, MAX_TABS))
            return null
        }

        val prefs = dataStore.preferences.value
        val newTab = ManagedTab(
            id = nextTabId(),
            owner = owner,
            desktopMode = prefs.desktopMode,
            incognito = incognito,
            zoomPercent = prefs.zoomPercent,
        )
        tabs.add(newTab)
        if (activate || activeTabIdInternal == null) {
            activeTabIdInternal = newTab.id
            newTab.lastActiveAt = System.nanoTime()
            ensureWebView(newTab)
        } else if (liveWebViewCount() < MAX_LIVE_WEBVIEWS && url.isNotBlank()) {
            ensureWebView(newTab)
        }

        if (url.isNotBlank()) {
            loadUrlInTab(newTab, url)
        } else {
            persistTabs()
            publishState()
        }
        return newTab.id
    }

    private fun closeTabInternal(tabId: String, allowClosingUserTab: Boolean): Boolean {
        val index = tabs.indexOfFirst { it.id == tabId }
        if (index < 0) return false
        val target = tabs[index]
        if (target.owner == TabOwner.USER && !allowClosingUserTab) {
            return false
        }

        flushCookies()
        destroyWebView(target.webView)
        target.webView = null
        target.savedState = null
        target.contextWrapper = null
        tabs.removeAt(index)

        if (tabs.isEmpty()) {
            val prefs = dataStore.preferences.value
            val replacement = ManagedTab(
                id = nextTabId(),
                owner = TabOwner.USER,
                desktopMode = prefs.desktopMode,
                incognito = false,
                zoomPercent = prefs.zoomPercent,
            )
            tabs.add(replacement)
            activeTabIdInternal = replacement.id
            ensureWebView(replacement)
        } else if (activeTabIdInternal == tabId) {
            val nextIndex = index.coerceAtMost(tabs.lastIndex)
            val nextTab = tabs[nextIndex]
            activeTabIdInternal = nextTab.id
            nextTab.lastActiveAt = System.nanoTime()
            ensureWebView(nextTab)
        }

        persistTabs()
        publishState()
        return true
    }

    private fun loadUrlInTab(tab: ManagedTab, url: String) {
        if (!SearchEngine.isSearchUrl(url)) {
            val verdict = UrlGuard.check(url)
            if (!verdict.allowed) {
                tab.hasContent = true
                tab.isLoading = false
                tab.progress = 0
                tab.url = url
                tab.error = BrowserPageError(
                    errorCode = ERROR_GUARD_BLOCKED,
                    description = verdict.decision.name,
                    readableReason = verdict.reason,
                    failingUrl = url,
                )
                tab.mainFrameErrorUrl = url
                publishState()
                return
            }
        }

        tab.error = null
        tab.mainFrameErrorUrl = null
        tab.hasContent = true
        tab.url = url
        val view = ensureWebView(tab, autoLoadUrl = false)
        if (view != null) {
            view.loadUrl(url)
        }
        persistTabs()
        publishState()
    }

    private fun liveWebViewCount(): Int = tabs.count { it.webView != null }

    /**
     * 确保目标标签拥有存活的 WebView；若超出 LRU 上限（4），先休眠最久未使用的后台标签。
     */
    private fun ensureWebView(tab: ManagedTab, autoLoadUrl: Boolean = true): WebView? {
        tab.webView?.let { existing ->
            tab.lastActiveAt = System.nanoTime()
            return existing
        }
        if (unavailableReasonInternal != null) return null

        // LRU 淘汰后台标签：严格控制最多 MAX_LIVE_WEBVIEWS 个原生 Chromium 实例
        while (liveWebViewCount() >= MAX_LIVE_WEBVIEWS) {
            val victim = tabs
                .filter { it.id != tab.id && it.id != activeTabIdInternal && it.webView != null }
                .minByOrNull { it.lastActiveAt }
                ?: break
            hibernateTab(victim)
        }

        val wrapper = MutableContextWrapper(hostActivityContext ?: appContext)
        val probe = WebCapability.probe(wrapper) { configureWebView(it, tab) }
        val created = probe.webView ?: run {
            showSnackbar(appContext.getString(R.string.browser_unavailable))
            return null
        }

        tab.contextWrapper = wrapper
        tab.webView = created
        tab.lastActiveAt = System.nanoTime()

        val stateToRestore = tab.savedState
        if (stateToRestore != null) {
            tab.savedState = null
            val restored = created.restoreState(stateToRestore)
            if (autoLoadUrl && restored == null && tab.hasContent && tab.url.isNotBlank()) {
                created.loadUrl(tab.url)
            }
        } else if (autoLoadUrl && tab.hasContent && tab.url.isNotBlank()) {
            val verdict = if (SearchEngine.isSearchUrl(tab.url)) null else UrlGuard.check(tab.url)
            if (verdict != null && !verdict.allowed) {
                tab.isLoading = false
                tab.progress = 0
                tab.error = BrowserPageError(
                    errorCode = ERROR_GUARD_BLOCKED,
                    description = verdict.decision.name,
                    readableReason = verdict.reason,
                    failingUrl = tab.url,
                )
                tab.mainFrameErrorUrl = tab.url
            } else {
                created.loadUrl(tab.url)
            }
        }
        return created
    }

    private fun hibernateTab(tab: ManagedTab) {
        val wv = tab.webView ?: return
        val bundle = Bundle()
        runCatching { wv.saveState(bundle) }
        tab.savedState = bundle
        tab.isLoading = false
        tab.progress = 0
        destroyWebView(wv)
        tab.webView = null
        tab.contextWrapper = null
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView(webView: WebView, tab: ManagedTab) {
        val prefs = dataStore.preferences.value
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            @Suppress("DEPRECATION")
            databaseEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            textZoom = tab.zoomPercent
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            cacheMode = if (tab.incognito) WebSettings.LOAD_NO_CACHE else WebSettings.LOAD_DEFAULT
            javaScriptCanOpenWindowsAutomatically = true
            setSupportMultipleWindows(true)
            userAgentString = if (tab.desktopMode) {
                BrowserNavigationPolicy.DESKTOP_USER_AGENT
            } else {
                BrowserNavigationPolicy.MOBILE_USER_AGENT
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                isAlgorithmicDarkeningAllowed = prefs.darkWebPages
            }
        }

        runCatching {
            val cm = CookieManager.getInstance()
            cm.setAcceptCookie(true)
            cm.setAcceptThirdPartyCookies(webView, !tab.incognito)
        }

        // 车机硬件离屏层（commit c2a9325）：禁止 WebView 越界绘制覆盖左侧导航轨或顶栏
        webView.setLayerType(View.LAYER_TYPE_HARDWARE, null)

        webView.setFindListener { activeMatchOrdinal, numberOfMatches, _ ->
            if (tab.id == activeTabIdInternal) {
                findActiveMatchInternal = activeMatchOrdinal
                findTotalMatchesInternal = numberOfMatches
                publishState()
            }
        }

        webView.webViewClient = createWebViewClient(tab)
        webView.webChromeClient = createWebChromeClient(tab)
        webView.setDownloadListener { url, userAgent, contentDisposition, mimetype, contentLength ->
            startDownload(url, userAgent, contentDisposition, mimetype, contentLength)
        }
    }

    private fun createWebViewClient(tab: ManagedTab): WebViewClient = object : WebViewClient() {

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val targetUrl = request.url?.toString().orEmpty()
            return when (BrowserNavigationPolicy.classifyNavigationUrl(targetUrl)) {
                BrowserNavigationPolicy.SchemeAction.ALLOW -> {
                    if (targetUrl.equals("about:blank", ignoreCase = true) || SearchEngine.isSearchUrl(targetUrl)) {
                        false
                    } else {
                        val verdict = UrlGuard.check(targetUrl)
                        if (!verdict.allowed) {
                            showSnackbar(verdict.reason)
                            true
                        } else {
                            false
                        }
                    }
                }
                BrowserNavigationPolicy.SchemeAction.BLOCK_APP_DEEPLINK -> {
                    showSnackbar(appContext.getString(R.string.browser_deeplink_blocked))
                    true
                }
                BrowserNavigationPolicy.SchemeAction.EXTERNAL_PROMPT -> {
                    val scheme = request.url?.scheme.orEmpty()
                    showSnackbar(appContext.getString(R.string.browser_external_link_blocked, scheme))
                    true
                }
            }
        }

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            if (!dataStore.preferences.value.blockAppHijack) return null
            val url = request.url?.toString().orEmpty()
            if (BrowserNavigationPolicy.shouldBlockHijackResource(url)) {
                return WebResourceResponse(
                    "text/plain",
                    "utf-8",
                    204,
                    "No Content",
                    emptyMap(),
                    ByteArrayInputStream(ByteArray(0)),
                )
            }
            return null
        }

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            if (url.startsWith("chrome-error://", ignoreCase = true)) {
                return
            }
            tab.url = url
            tab.hasContent = true
            tab.isLoading = true
            tab.progress = 5
            tab.error = null
            tab.mainFrameErrorUrl = null
            if (favicon != null) tab.favicon = favicon
            publishState()
        }

        override fun onPageFinished(view: WebView, url: String) {
            tab.isLoading = false
            tab.progress = 100
            tab.canGoBack = view.canGoBack()
            tab.canGoForward = view.canGoForward()

            val isErrorPage = url.startsWith("chrome-error://", ignoreCase = true) ||
                (tab.mainFrameErrorUrl != null && tab.mainFrameErrorUrl == url)
            if (!isErrorPage) {
                if (url.isNotBlank() && !url.equals("about:blank", ignoreCase = true)) {
                    tab.url = url
                }
                val pageTitle = view.title.orEmpty().trim()
                if (pageTitle.isNotBlank()) {
                    tab.title = pageTitle
                } else if (tab.url.isNotBlank()) {
                    tab.title = BrowserNavigationPolicy.displayHost(tab.url)
                }
                if (!tab.incognito && tab.hasContent && isPersistableUrl(tab.url)) {
                    dataStore.recordHistory(title = tab.title, url = tab.url)
                    flushCookies()
                    persistTabs()
                }
            }
            publishState()
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
            val previousUrl = tab.url
            if (!url.startsWith("chrome-error://", ignoreCase = true) && !url.equals("about:blank", ignoreCase = true)) {
                tab.url = url
            }
            tab.canGoBack = view.canGoBack()
            tab.canGoForward = view.canGoForward()
            if (!tab.incognito && tab.hasContent && isPersistableUrl(tab.url)) {
                if (tab.url != previousUrl) {
                    flushCookies()
                }
                persistTabs()
            }
            publishState()
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (!request.isForMainFrame) return
            val failingUrl = request.url?.toString().orEmpty()
            val desc = error.description?.toString().orEmpty()
            // 快速切页或拦截跳转引起的 ERR_ABORTED 不应展示错误页
            if (desc.contains("ERR_ABORTED", ignoreCase = true)) return

            tab.isLoading = false
            tab.progress = 100
            tab.mainFrameErrorUrl = failingUrl
            tab.error = BrowserPageError(
                errorCode = error.errorCode,
                description = desc,
                readableReason = BrowserController.describeError(error.errorCode, desc),
                failingUrl = failingUrl,
            )
            publishState()
        }

        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
            // 绝不静默放行 SSL 错误；交给用户明确决定
            val desc = when (error.primaryError) {
                SslError.SSL_EXPIRED -> "证书已过期"
                SslError.SSL_IDMISMATCH -> "域名与证书不匹配"
                SslError.SSL_UNTRUSTED -> "不受信任的证书颁发机构"
                SslError.SSL_NOTYETVALID -> "证书尚未生效"
                else -> "证书校验失败 (${error.primaryError})"
            }
            sslWarningInternal = SslWarningState(
                url = error.url.orEmpty().ifBlank { tab.url },
                errorDescription = desc,
                onProceed = {
                    sslWarningInternal = null
                    handler.proceed()
                    publishState()
                },
                onCancel = {
                    sslWarningInternal = null
                    handler.cancel()
                    publishState()
                },
            )
            publishState()
        }
    }

    private fun createWebChromeClient(tab: ManagedTab): WebChromeClient = object : WebChromeClient() {

        override fun onProgressChanged(view: WebView, newProgress: Int) {
            // 修复 WebView 空载卡在 10% 进度条的问题
            if (!tab.hasContent && tab.url.isBlank()) {
                return
            }
            if (!tab.hasContent && view.url.equals("about:blank", ignoreCase = true)) {
                return
            }
            tab.progress = newProgress
            tab.isLoading = newProgress in 1..99
            publishState()
        }

        override fun onReceivedTitle(view: WebView, title: String?) {
            if (!title.isNullOrBlank() && !title.startsWith("about:blank")) {
                tab.title = title
                if (!tab.incognito && tab.hasContent && isPersistableUrl(tab.url)) {
                    persistTabs()
                }
                publishState()
            }
        }

        override fun onReceivedIcon(view: WebView, icon: Bitmap?) {
            if (icon != null) {
                tab.favicon = icon
                publishState()
            }
        }

        override fun onCreateWindow(
            view: WebView,
            isDialog: Boolean,
            isUserGesture: Boolean,
            resultMsg: Message?,
        ): Boolean {
            val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
            if (tabs.size >= MAX_TABS) {
                showSnackbar(appContext.getString(R.string.browser_tab_limit_reached, MAX_TABS))
                return false
            }
            val newTab = ManagedTab(
                id = nextTabId(),
                owner = tab.owner,
                desktopMode = tab.desktopMode,
                incognito = tab.incognito,
                zoomPercent = tab.zoomPercent,
                hasContent = true,
            )
            tabs.add(newTab)
            activeTabIdInternal = newTab.id
            newTab.lastActiveAt = System.nanoTime()
            val newWebView = ensureWebView(newTab) ?: run {
                tabs.remove(newTab)
                return false
            }
            recentPopupTabId = newTab.id
            transport.webView = newWebView
            resultMsg.sendToTarget()
            persistTabs()
            publishState()
            return true
        }

        override fun onCloseWindow(window: WebView) {
            val ownerTab = tabs.firstOrNull { it.webView === window } ?: return
            closeTabInternal(ownerTab.id, allowClosingUserTab = true)
        }

        override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
            if (view == null) {
                callback?.onCustomViewHidden()
                return
            }
            customViewCallback?.onCustomViewHidden()
            customViewCallback = callback
            fullscreenVideoInternal = FullscreenVideoState(
                view = view,
                onExit = { exitFullscreen() },
            )
            publishState()
        }

        override fun onHideCustomView() {
            customViewCallback = null
            fullscreenVideoInternal = null
            publishState()
        }

        override fun onShowFileChooser(
            webView: WebView?,
            filePathCallback: ValueCallback<Array<Uri>>?,
            fileChooserParams: FileChooserParams?,
        ): Boolean {
            if (filePathCallback == null) return false
            // 先释放上次未完成的回调，否则 WebView 会永久忽略后续文件选择点击
            pendingFileCallback?.onReceiveValue(null)
            pendingFileCallback = filePathCallback
            val intent = runCatching { fileChooserParams?.createIntent() }.getOrNull()
                ?: Intent(Intent.ACTION_GET_CONTENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                }
            val launched = onRequestFileChooser(intent)
            if (!launched) {
                pendingFileCallback?.onReceiveValue(null)
                pendingFileCallback = null
                return false
            }
            return true
        }

        override fun onJsAlert(view: WebView?, url: String?, message: String?, result: JsResult?): Boolean {
            val text = message.orEmpty()
            lastJsDialogText = text
            jsDialogInternal = JsDialogState.Alert(
                message = text,
                url = url.orEmpty(),
                onConfirm = {
                    jsDialogInternal = null
                    result?.confirm()
                    publishState()
                },
            )
            publishState()
            return true
        }

        override fun onJsConfirm(view: WebView?, url: String?, message: String?, result: JsResult?): Boolean {
            val text = message.orEmpty()
            lastJsDialogText = text
            jsDialogInternal = JsDialogState.Confirm(
                message = text,
                url = url.orEmpty(),
                onResult = { confirmed ->
                    jsDialogInternal = null
                    if (confirmed) result?.confirm() else result?.cancel()
                    publishState()
                },
            )
            publishState()
            return true
        }

        override fun onJsPrompt(
            view: WebView?,
            url: String?,
            message: String?,
            defaultValue: String?,
            result: JsPromptResult?,
        ): Boolean {
            val text = message.orEmpty()
            lastJsDialogText = text
            jsDialogInternal = JsDialogState.Prompt(
                message = text,
                defaultValue = defaultValue.orEmpty(),
                url = url.orEmpty(),
                onResult = { value ->
                    jsDialogInternal = null
                    if (value != null) result?.confirm(value) else result?.cancel()
                    publishState()
                },
            )
            publishState()
            return true
        }
    }

    private fun startDownload(
        url: String,
        userAgent: String?,
        contentDisposition: String?,
        mimetype: String?,
        contentLength: Long,
    ) {
        val verdict = UrlGuard.check(url)
        if (!verdict.allowed) {
            showSnackbar(verdict.reason)
            return
        }

        val fileName = URLUtil.guessFileName(url, contentDisposition, mimetype)
        val dir = appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: File(appContext.filesDir, "downloads")
        dir.mkdirs()
        val targetFile = resolveUniqueFile(dir, fileName)
        val downloadId = UUID.randomUUID().toString()
        val cookie = runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()

        val initial = DownloadItem(
            id = downloadId,
            fileName = targetFile.name,
            url = url,
            localPath = targetFile.absolutePath,
            mimeType = mimetype.orEmpty(),
            bytesDownloaded = 0L,
            totalBytes = contentLength.coerceAtLeast(0L),
            status = DownloadStatus.DOWNLOADING,
            createdAt = System.currentTimeMillis(),
        )
        dataStore.upsertDownload(initial)
        showSnackbar(appContext.getString(R.string.browser_download_started, targetFile.name))

        scope.launch(Dispatchers.IO) {
            try {
                val requestBuilder = Request.Builder().url(url)
                if (!userAgent.isNullOrBlank()) requestBuilder.header("User-Agent", userAgent)
                if (!cookie.isNullOrBlank()) requestBuilder.header("Cookie", cookie)

                downloadClient.newCall(requestBuilder.build()).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IllegalStateException("HTTP ${response.code}")
                    }
                    val body = response.body ?: throw IllegalStateException("Empty body")
                    val total = body.contentLength().takeIf { it > 0L } ?: contentLength.coerceAtLeast(0L)
                    var downloaded = 0L
                    var lastReport = 0L
                    body.byteStream().use { input ->
                        FileOutputStream(targetFile).use { output ->
                            val buffer = ByteArray(16 * 1024)
                            while (true) {
                                val read = input.read(buffer)
                                if (read < 0) break
                                output.write(buffer, 0, read)
                                downloaded += read
                                if (downloaded - lastReport >= 128 * 1024) {
                                    lastReport = downloaded
                                    dataStore.updateDownloadProgress(
                                        id = downloadId,
                                        bytesDownloaded = downloaded,
                                        totalBytes = total,
                                        status = DownloadStatus.DOWNLOADING,
                                    )
                                }
                            }
                        }
                    }
                    dataStore.updateDownloadProgress(
                        id = downloadId,
                        bytesDownloaded = downloaded,
                        totalBytes = if (total > 0L) total else downloaded,
                        status = DownloadStatus.COMPLETED,
                    )
                    withContext(Dispatchers.Main) {
                        showSnackbar(appContext.getString(R.string.browser_download_done, targetFile.name))
                    }
                }
            } catch (_: Throwable) {
                runCatching { targetFile.delete() }
                dataStore.updateDownloadProgress(
                    id = downloadId,
                    bytesDownloaded = 0L,
                    totalBytes = contentLength.coerceAtLeast(0L),
                    status = DownloadStatus.FAILED,
                )
                withContext(Dispatchers.Main) {
                    showSnackbar(appContext.getString(R.string.browser_download_failed, targetFile.name))
                }
            }
        }
    }

    private fun resolveUniqueFile(dir: File, rawName: String): File {
        val clean = rawName.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "download.bin" }
        var candidate = File(dir, clean)
        if (!candidate.exists()) return candidate
        val dot = clean.lastIndexOf('.')
        val stem = if (dot > 0) clean.substring(0, dot) else clean
        val ext = if (dot > 0) clean.substring(dot) else ""
        var i = 1
        while (candidate.exists()) {
            candidate = File(dir, "$stem ($i)$ext")
            i++
        }
        return candidate
    }

    private fun destroyWebView(webView: WebView?) {
        webView ?: return
        runCatching {
            webView.webViewClient = WebViewClient()
            webView.webChromeClient = WebChromeClient()
            webView.setFindListener(null)
            webView.setDownloadListener(null)
            webView.stopLoading()
            webView.onPause()
            webView.loadUrl("about:blank")
            (webView.parent as? ViewGroup)?.removeView(webView)
            webView.destroy()
        }
    }

    private fun showSnackbar(message: String) {
        snackbarInternal = message
        publishState()
    }

    private fun publishState() {
        val active = activeManagedTab()
        _state.value = BrowserEngineState(
            initialized = initialized,
            unavailableReason = unavailableReasonInternal,
            tabs = tabs.map { it.toUiModel() },
            activeTabId = active?.id,
            activeWebView = active?.webView,
            controlState = controlStateInternal,
            agentActionLabel = agentActionLabelInternal,
            handoffReason = handoffReasonInternal,
            jsDialog = jsDialogInternal,
            sslWarning = sslWarningInternal,
            fullscreenVideo = fullscreenVideoInternal,
            snackbarMessage = snackbarInternal,
            findVisible = findVisibleInternal,
            findQuery = findQueryInternal,
            findActiveMatch = findActiveMatchInternal,
            findTotalMatches = findTotalMatchesInternal,
        )
    }

    private fun persistTabs(force: Boolean = false) {
        if (!initialized || unavailableReasonInternal != null) return
        val session = buildPersistedSession()
        if (!force && session == lastPersistedSession) return
        dataStore.saveTabs(session)
        lastPersistedSession = session
    }

    private fun buildPersistedSession(): PersistedTabSession {
        val persistedTabs: List<PersistedTab>
        val activeId: String?
        if (Looper.myLooper() == Looper.getMainLooper()) {
            persistedTabs = tabs.mapNotNull { tab ->
                if (tab.incognito || !tab.hasContent || !isPersistableUrl(tab.url)) {
                    return@mapNotNull null
                }
                PersistedTab(
                    id = tab.id,
                    url = tab.url.trim(),
                    title = tab.title.trim(),
                    desktopMode = tab.desktopMode,
                    zoomPercent = tab.zoomPercent,
                )
            }
            activeId = activeTabIdInternal
        } else {
            val snap = _state.value
            persistedTabs = snap.tabs.mapNotNull { tab ->
                if (tab.incognito || !tab.hasContent || !isPersistableUrl(tab.url)) {
                    return@mapNotNull null
                }
                PersistedTab(
                    id = tab.id,
                    url = tab.url.trim(),
                    title = tab.title.trim(),
                    desktopMode = tab.desktopMode,
                    zoomPercent = tab.zoomPercent,
                )
            }
            activeId = snap.activeTabId
        }
        val resolvedActive = activeId?.takeIf { id -> persistedTabs.any { it.id == id } }
        return PersistedTabSession(tabs = persistedTabs, activeTabId = resolvedActive)
    }

    private fun isPersistableUrl(url: String): Boolean {
        val trimmed = url.trim()
        return (trimmed.startsWith("http://", ignoreCase = true) && trimmed.length > "http://".length) ||
            (trimmed.startsWith("https://", ignoreCase = true) && trimmed.length > "https://".length)
    }

    private fun syncTabCounter(restoredIds: Collection<String>) {
        var maxNum = tabCounter.get()
        for (id in restoredIds) {
            val num = id.removePrefix("tab-").toIntOrNull()
            if (num != null && num > maxNum) {
                maxNum = num
            }
        }
        tabCounter.set(maxNum)
    }

    private fun nextTabId(): String {
        var candidate: String
        do {
            candidate = "tab-${tabCounter.incrementAndGet()}"
        } while (tabs.any { it.id == candidate })
        return candidate
    }

    companion object {
        const val MAX_TABS = 10
        const val MAX_LIVE_WEBVIEWS = 4
        private const val ERROR_GUARD_BLOCKED = -100
    }
}
