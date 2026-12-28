package com.vian.agent.core.web

import android.webkit.WebView
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 浏览器会话控制器：单 WebView 的持有者 + JS 注入封装。
 *
 * 保留供单页测试与工具方法（[decodeJsResult] / [describeError]）复用；
 * 生产多标签页生命周期由 UI 层的 `BrowserTabManager` 直接实现 [BrowserSession]。
 */
class BrowserController : BrowserSession {

    private var webView: WebView? = null
    private val injectLock = Mutex()

    /** 页面是否正在加载。Agent 读页时据此判断"还没加载完"。 */
    @Volatile
    private var loading: Boolean = false

    /**
     * 当前页 URL 与标题的缓存。
     *
     * WebView 的方法只能在主线程调用，因此由主线程的 WebViewClient 回调同步过来。
     */
    @Volatile
    private var pageUrl: String? = null

    @Volatile
    private var pageTitle: String? = null

    fun attach(webView: WebView) {
        this.webView = webView
    }

    /** 由 UI 层的 WebViewClient 回调同步加载态。 */
    fun setLoading(value: Boolean) {
        loading = value
    }

    /** 由 UI 层的 WebViewClient 回调同步当前页信息。必须从主线程调。 */
    fun setPageInfo(url: String?, title: String?) {
        if (url != null) pageUrl = url
        if (title != null) pageTitle = title
    }

    override fun currentUrl(): String? = pageUrl

    override fun currentTitle(): String? = pageTitle

    /** 是否已绑定 WebView。Agent 工具用它判断"浏览器页开没开"。 */
    override val isAttached: Boolean get() = webView != null

    override val isLoading: Boolean get() = loading

    /**
     * 执行 JS 并取回结果。
     *
     * 失败返回结构化原因，不抛异常——调用方（Agent 工具）需要把原因如实转述给模型。
     */
    override suspend fun evaluate(script: String, timeoutMillis: Long): BrowserSession.JsOutcome {
        val target = webView ?: return BrowserSession.JsOutcome.Failed("浏览器页未打开")
        return injectLock.withLock {
            try {
                val deferred = CompletableDeferred<String?>()
                withContext(Dispatchers.Main) {
                    target.evaluateJavascript(script) { raw -> deferred.complete(raw) }
                }
                val raw = withTimeoutOrNull(timeoutMillis) { deferred.await() }
                    ?: return@withLock BrowserSession.JsOutcome.Failed("脚本执行超时（${timeoutMillis}ms）")
                BrowserSession.JsOutcome.Ok(decodeJsResult(raw))
            } catch (error: Throwable) {
                BrowserSession.JsOutcome.Failed("${error.javaClass.simpleName}: ${error.message}")
            }
        }
    }

    override suspend fun goBack(): Boolean {
        val target = webView ?: return false
        return runCatching {
            withContext(Dispatchers.Main) {
                if (target.canGoBack()) {
                    target.goBack()
                    true
                } else {
                    false
                }
            }
        }.getOrDefault(false)
    }

    override suspend fun goForward(): Boolean {
        val target = webView ?: return false
        return runCatching {
            withContext(Dispatchers.Main) {
                if (target.canGoForward()) {
                    target.goForward()
                    true
                } else {
                    false
                }
            }
        }.getOrDefault(false)
    }

    override suspend fun reload(): Boolean {
        val target = webView ?: return false
        return runCatching {
            withContext(Dispatchers.Main) {
                target.reload()
                true
            }
        }.getOrDefault(false)
    }

    /** 释放 WebView。必须显式调用——native 内存不受 maxHeap 限制。 */
    fun release() {
        val target = webView
        webView = null
        loading = false
        target?.apply {
            // 先摘掉 client 再停加载，避免销毁过程中回调进已释放的状态
            webViewClient = android.webkit.WebViewClient()
            stopLoading()
            loadUrl("about:blank")
            (parent as? android.view.ViewGroup)?.removeView(this)
            destroy()
        }
    }

    companion object {
        const val DEFAULT_JS_TIMEOUT_MS = 10_000L

        /**
         * `evaluateJavascript` 返回的是 JSON 字面量：字符串带引号，null 是 "null"。
         * 这里剥掉外层引号并解转义，还原成普通字符串。
         */
        fun decodeJsResult(raw: String?): String {
            if (raw == null) return ""
            if (raw == "null") return ""
            if (raw.length >= 2 && raw.startsWith("\"") && raw.endsWith("\"")) {
                return raw.substring(1, raw.length - 1)
                    .replace("\\n", "\n")
                    .replace("\\t", "\t")
                    .replace("\\\"", "\"")
                    .replace("\\\\", "\\")
            }
            return raw
        }

        /** 把 WebView 的错误码翻译成人能读的原因。 */
        fun describeError(errorCode: Int, description: String): String = when (errorCode) {
            ERROR_HOST_LOOKUP -> "域名解析失败（$description）"
            ERROR_CONNECT -> "连接失败（$description）"
            ERROR_TIMEOUT -> "加载超时（$description）"
            ERROR_IO -> "网络传输中断（$description）"
            ERROR_UNSUPPORTED_SCHEME -> "不支持的协议"
            ERROR_PROXY_AUTH -> "代理认证失败"
            else -> description.ifBlank { "错误码 $errorCode" }
        }

        private const val ERROR_HOST_LOOKUP = -2
        private const val ERROR_CONNECT = -6
        private const val ERROR_TIMEOUT = -8
        private const val ERROR_IO = -7
        private const val ERROR_UNSUPPORTED_SCHEME = -3
        private const val ERROR_PROXY_AUTH = -9
    }
}
