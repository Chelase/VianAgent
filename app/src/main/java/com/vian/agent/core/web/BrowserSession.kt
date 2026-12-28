package com.vian.agent.core.web

/** 标签页归属：区分用户自行打开的标签页与 Agent 协作创建的标签页（Ego 协作保护边界）。 */
enum class TabOwner {
    USER,
    AGENT,
}

/** 人机共享浏览器的当前控制权状态。 */
enum class AgentControlState {
    /** 空闲，无人机协作中的自动化动作。 */
    IDLE,

    /** Agent 正在主动操作页面（UI 展示操作提示与“立即接管”按钮）。 */
    AGENT_ACTIVE,

    /** Agent 遇到登录/扫码/验证码/支付，已请求人工接管并等待用户完成。 */
    WAITING_FOR_USER,

    /** 用户已主动接管浏览器控制权，Agent 必须暂停页面写操作直到恢复。 */
    USER_TAKEN_OVER,
}

/** 标签页摘要信息，供 Agent 与 UI 展示多标签状态。 */
data class TabSummary(
    val id: String,
    val title: String,
    val url: String,
    val active: Boolean,
    val owner: TabOwner,
    val isLoading: Boolean,
    val incognito: Boolean = false,
)

/** 人工接管（Handoff）等待结果。 */
sealed interface HandoffResult {
    data class Completed(val note: String = "") : HandoffResult
    data class Cancelled(val reason: String) : HandoffResult
    data class TimedOut(val reason: String) : HandoffResult
    data class Unavailable(val reason: String) : HandoffResult
}

/**
 * 浏览器会话接口。
 *
 * Agent 工具只依赖这个接口，不依赖具体的 WebView 或 [BrowserController]——
 * 这样 JVM 单测能直接注入假实现，真实运行期由多标签引擎 [com.vian.agent.ui.browser.BrowserTabManager]
 * 或单页 [BrowserController] 提供实现。
 */
interface BrowserSession {

    /** 是否已绑定页面。Agent 工具据此判断"浏览器页开没开"。 */
    val isAttached: Boolean

    /** 当前页 URL。没有页面时为 null。 */
    fun currentUrl(): String?

    /** 当前页标题。没有页面时为 null。 */
    fun currentTitle(): String?

    /**
     * 执行 JS 并取回原始结果。
     *
     * 返回 [JsOutcome.Failed] 而不抛异常——失败原因要如实转述给模型。
     */
    suspend fun evaluate(
        script: String,
        timeoutMillis: Long = BrowserController.DEFAULT_JS_TIMEOUT_MS,
    ): JsOutcome

    /** 是否正在加载。 */
    val isLoading: Boolean

    /** 列出当前打开的全部标签页。 */
    fun listTabs(): List<TabSummary> = emptyList()

    /** 当前激活标签页 ID；未打开标签时为 null。 */
    fun activeTabId(): String? = null

    /** 打开新标签页并返回其 ID；不支持多标签或失败时返回 null。 */
    suspend fun openTab(
        url: String,
        owner: TabOwner = TabOwner.AGENT,
        activate: Boolean = true,
    ): String? = null

    /** 切换到指定标签页。 */
    suspend fun switchTab(tabId: String): Boolean = false

    /**
     * 关闭指定标签页。
     *
     * 默认遵循 Ego 保护规则：不关闭用户标签页，除非 [allowClosingUserTab] 为 true。
     */
    suspend fun closeTab(tabId: String, allowClosingUserTab: Boolean = false): Boolean = false

    /** 当前标签页后退一步。 */
    suspend fun goBack(): Boolean = false

    /** 当前标签页前进一步。 */
    suspend fun goForward(): Boolean = false

    /** 重新加载当前标签页。 */
    suspend fun reload(): Boolean = false

    /** 当前人机控制权状态。 */
    fun controlState(): AgentControlState = AgentControlState.IDLE

    /** 通知 UI 展示 Agent 当前正在执行的页面动作标签。 */
    fun notifyAgentAction(label: String) {}

    /** 清除 Agent 动作状态横幅（若已被用户接管，实现可保持接管态）。 */
    fun clearAgentAction() {}

    /** 请求用户完成登录/验证码/支付等需要人工介入的操作，并挂起等待结果。 */
    suspend fun requestHandoff(reason: String, timeoutMs: Long = 120_000L): HandoffResult =
        HandoffResult.Unavailable("不支持人工接管")

    /** 消费最近一次由页面 `target="_blank"` / `window.open` 触发创建的新标签页 ID。 */
    fun consumeRecentPopupTabId(): String? = null

    /** 最近一次 JS alert/confirm/prompt 弹窗的文本消息，供操作回执使用。 */
    fun lastJsDialogMessage(): String? = null

    /** 当前浏览器配置的默认搜索引擎。 */
    fun activeSearchEngine(): SearchEngine = SearchEngine.DEFAULT

    /** JS 执行结果。 */
    sealed interface JsOutcome {
        data class Ok(val value: String) : JsOutcome
        data class Failed(val reason: String) : JsOutcome
    }
}
