package com.vian.agent.core.web

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * 进程级浏览器会话注册表。
 *
 * **为什么必须是单例**：Agent 工具（跑在 [com.vian.agent.runtime.AgentRuntime] 里）
 * 和浏览器页（跑在 [com.vian.agent.ui.browser.BrowserViewModel] 里）必须操作
 * **同一个共享会话**（单页 [BrowserController] 或多标签引擎 `BrowserTabManager`）。
 */
object BrowserSessionHolder {

    private val _session = MutableStateFlow<BrowserSession?>(null)

    /** 当前活跃会话。浏览器尚未初始化或已释放时为 null。 */
    val session: StateFlow<BrowserSession?> = _session

    /**
     * 浏览器页不可用的原因（如镜像缺 WebView provider）。
     *
     * 区分"页面还没打开"与"本机根本做不出浏览器"，避免 Agent 干等超时。
     */
    private val _unavailableReason = MutableStateFlow<String?>(null)

    /** 不可用原因；可用时为 null。 */
    val unavailableReason: StateFlow<String?> = _unavailableReason

    /** 浏览器引擎就绪后登记自己。 */
    fun register(session: BrowserSession) {
        _session.value = session
        _unavailableReason.value = null
    }

    /** 浏览器引擎销毁后注销自己（仅当仍指向自身时清空）。 */
    fun unregister(session: BrowserSession) {
        if (_session.value === session) {
            _session.value = null
        }
    }

    /** 本机做不出浏览器时登记原因（探测失败）。 */
    fun markUnavailable(reason: String) {
        _unavailableReason.value = reason
    }

    /** 当前会话，没有则 null。 */
    fun current(): BrowserSession? = _session.value
}
