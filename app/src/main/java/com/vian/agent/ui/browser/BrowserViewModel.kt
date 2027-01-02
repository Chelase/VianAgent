package com.vian.agent.ui.browser

import android.app.Application
import android.content.Context
import android.content.Intent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.vian.agent.R
import com.vian.agent.core.web.SearchEngine
import com.vian.agent.core.web.TabOwner
import com.vian.agent.data.store.BookmarkItem
import com.vian.agent.data.store.BrowserDataStore
import com.vian.agent.data.store.BrowserPreferences
import com.vian.agent.data.store.DownloadItem
import com.vian.agent.data.store.HistoryItem
import com.vian.agent.data.store.QuickLinkItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 浏览器页 ViewModel：持有 [BrowserDataStore] 与多标签引擎 [BrowserTabManager]。
 *
 * 与旧版不同：
 * - 切离浏览器去首页/对话页时 **不销毁 WebView**，多标签与加载状态完整保留，
 *   Agent 也能在对话页直接读取或操作已打开的网页；
 * - 内存紧张时经 [onTrimMemory] 休眠后台标签页；
 * - 仅在 Activity/ViewModel 彻底销毁（[onCleared]）时释放全部 native WebView 资源。
 */
class BrowserViewModel(application: Application) : AndroidViewModel(application) {

    val dataStore = BrowserDataStore(application)

    private var fileChooserLauncher: ((Intent) -> Boolean)? = null

    val tabManager = BrowserTabManager(
        application = application,
        dataStore = dataStore,
        scope = viewModelScope,
        onRequestFileChooser = { intent -> fileChooserLauncher?.invoke(intent) == true },
    )

    val engineState: StateFlow<BrowserEngineState> = tabManager.state
    val preferences: StateFlow<BrowserPreferences> = dataStore.preferences
    val bookmarks: StateFlow<List<BookmarkItem>> = dataStore.bookmarks
    val history: StateFlow<List<HistoryItem>> = dataStore.history
    val quickLinks: StateFlow<List<QuickLinkItem>> = dataStore.quickLinks
    val downloads: StateFlow<List<DownloadItem>> = dataStore.downloads

    /**
     * 行驶中排队的待打开网址（由驾驶态下的 `browser_open` 写入，停车后由浏览器页唯一消费）。
     */
    private val _queuedUrl = MutableStateFlow<String?>(null)
    val queuedUrl: StateFlow<String?> = _queuedUrl.asStateFlow()

    /** 右侧抽屉是否展开与当前标签。 */
    private val _sidebarOpen = MutableStateFlow(false)
    val sidebarOpen: StateFlow<Boolean> = _sidebarOpen.asStateFlow()

    private val _sidebarTab = MutableStateFlow(BrowserSidebarTab.BOOKMARKS)
    val sidebarTab: StateFlow<BrowserSidebarTab> = _sidebarTab.asStateFlow()

    fun registerFileChooser(launcher: ((Intent) -> Boolean)?) {
        fileChooserLauncher = launcher
    }

    fun onFileChooserResult(resultCode: Int, data: Intent?) {
        tabManager.onFileChooserResult(resultCode, data)
    }

    fun enqueueUrl(url: String) {
        _queuedUrl.value = url
    }

    fun takeQueuedUrl(): String? {
        val queued = _queuedUrl.value
        _queuedUrl.value = null
        return queued
    }

    fun attachHost(context: Context) {
        tabManager.attachHost(context)
    }

    fun detachHost(context: Context) {
        tabManager.detachHost(context)
    }

    fun onTrimMemory(level: Int) {
        tabManager.onTrimMemory(level)
    }

    /** 立即将 WebView Cookie 刷盘并持久化当前非无痕标签页（供 onPause/onStop 及安装更新前调用）。 */
    fun flushSession() {
        tabManager.flushSession()
    }

    // -------------------------------------------------------- 导航与标签操作

    fun navigate(input: String) = tabManager.navigate(input)

    fun navigateInNewTab(input: String, owner: TabOwner = TabOwner.USER, incognito: Boolean = false) =
        tabManager.navigateInNewTab(input, owner = owner, incognito = incognito)

    fun newBlankTab(incognito: Boolean = false) = tabManager.newBlankTab(incognito)

    fun selectTab(tabId: String) = tabManager.selectTab(tabId)

    fun closeTab(tabId: String) = tabManager.closeTabByUser(tabId)

    fun goBack() = tabManager.goBackActive()

    fun goForward() = tabManager.goForwardActive()

    fun reloadOrStop() = tabManager.reloadOrStopActive()

    fun goHome() = tabManager.goHomeActive()

    fun toggleDesktopMode() = tabManager.toggleDesktopModeActive()

    // -------------------------------------------------------- 偏好、书签、快捷导航、历史、下载

    fun selectSearchEngine(engine: SearchEngine) = tabManager.setSearchEngine(engine)

    fun zoomIn() = tabManager.adjustZoom(+15)

    fun zoomOut() = tabManager.adjustZoom(-15)

    fun resetZoom() = tabManager.setZoom(100)

    fun setDarkWebPages(enabled: Boolean) = tabManager.setDarkWebPages(enabled)

    fun setBlockAppHijack(enabled: Boolean) = tabManager.setBlockAppHijack(enabled)

    fun clearBrowsingData() = tabManager.clearBrowsingData()

    fun toggleBookmarkActive(): Boolean {
        val tab = engineState.value.activeTab ?: return false
        if (!tab.hasContent || tab.url.isBlank()) return false
        val added = dataStore.toggleBookmark(
            title = tab.title.ifBlank { tab.url },
            url = tab.url,
        )
        val msg = getApplication<Application>().getString(
            if (added) R.string.browser_bookmark_added else R.string.browser_bookmark_removed,
        )
        // 借轻反馈条提示用户
        showTransientNotice(msg)
        return added
    }

    fun isUrlBookmarked(url: String): Boolean = dataStore.isBookmarked(url)

    fun deleteBookmark(id: String) {
        dataStore.removeBookmark(id)
    }

    fun deleteHistory(id: String) {
        dataStore.removeHistory(id)
    }

    fun clearHistory() {
        dataStore.clearHistory()
    }

    fun addQuickLink(title: String, rawUrl: String) {
        val url = com.vian.agent.core.web.BrowserInput.resolve(rawUrl, preferences.value.searchEngine) ?: return
        dataStore.addQuickLink(title = title, url = url)
    }

    fun deleteQuickLink(id: String) {
        dataStore.removeQuickLink(id)
    }

    fun deleteDownload(id: String) {
        dataStore.removeDownload(id)
    }

    // -------------------------------------------------------- 侧边栏、页内查找与 Ego 控制

    fun toggleSidebar(preferredTab: BrowserSidebarTab? = null) {
        if (preferredTab != null) {
            if (_sidebarOpen.value && _sidebarTab.value == preferredTab) {
                _sidebarOpen.value = false
            } else {
                _sidebarTab.value = preferredTab
                _sidebarOpen.value = true
            }
        } else {
            _sidebarOpen.value = !_sidebarOpen.value
        }
    }

    fun selectSidebarTab(tab: BrowserSidebarTab) {
        _sidebarTab.value = tab
    }

    fun closeSidebar() {
        _sidebarOpen.value = false
    }

    fun openFindInPage() = tabManager.openFindInPage()
    fun updateFindQuery(query: String) = tabManager.updateFindQuery(query)
    fun findNext(forward: Boolean) = tabManager.findNext(forward)
    fun closeFindInPage() = tabManager.closeFindInPage()

    fun userTakeOver() = tabManager.userTakeOver()
    fun completeHandoff() = tabManager.completeHandoff()
    fun cancelHandoff() = tabManager.cancelHandoff()
    fun resumeAgentControl() = tabManager.resumeAgentControl()
    fun dismissSnackbar() = tabManager.dismissSnackbar()

    private val _transientNotice = MutableStateFlow<String?>(null)
    val transientNotice: StateFlow<String?> = _transientNotice.asStateFlow()

    fun showTransientNotice(message: String) {
        _transientNotice.value = message
    }

    fun dismissTransientNotice() {
        _transientNotice.value = null
    }

    override fun onCleared() {
        fileChooserLauncher = null
        tabManager.releaseAll()
        super.onCleared()
    }
}
