package com.vian.agent.core.web

import java.net.URI

/**
 * 浏览器导航与反劫持策略（纯函数，可在 JVM 单测中完整覆盖）。
 *
 * 解决国内网站在车载 Android WebView 中的两大顽疾：
 * 1. 默认 UA 含 `; wv)` 与移动标识，导致站点返回残缺移动页并反复弹窗拉起原生 App；
 * 2. 百度/知乎/B 站等页面跳转 `baiduboxapp://`、`zhihu://`、`bilibili://`、`intent://`，
 *    WebView 直接加载会触发 `ERR_UNKNOWN_URL_SCHEME` 白屏错误页。
 */
object BrowserNavigationPolicy {

    /** 桌面 Chrome UA，不含 `; wv)` 标记，适配车机横屏大屏。 */
    const val DESKTOP_USER_AGENT =
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    /** 移动 Chrome UA，不含 `; wv)` 标记，供用户按需切换。 */
    const val MOBILE_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 13; Automotive) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    enum class SchemeAction {
        /** 正常在 WebView 内加载。 */
        ALLOW,

        /** 静默拦截应用唤端协议或非标准协议，避免 WebView 跳到错误页。 */
        BLOCK_APP_DEEPLINK,

        /** `mailto:` / `tel:` 等需要用户提示或外部处理的协议。 */
        EXTERNAL_PROMPT,
    }

    /**
     * 判断 WebView 导航目标的协议处理策略。
     *
     * - `http://`、`https://`、`about:blank` 放行；
     * - `mailto:`、`tel:` 返回 [SchemeAction.EXTERNAL_PROMPT]；
     * - 其余自定义协议（如 `baiduboxapp://`、`zhihu://`、`bilibili://`、`intent://`、
     *   `weixin://`、`tbopen://`、`alipays://`、`sinaweibo://`、`xhsdiscover://`、
     *   `snssdk*://`、`amapuri://`、`bdmap://`、`tmall://`、`market://` 等）一律拦截。
     */
    fun classifyNavigationUrl(url: String): SchemeAction {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return SchemeAction.BLOCK_APP_DEEPLINK
        val lower = trimmed.lowercase()
        return when {
            lower == "about:blank" -> SchemeAction.ALLOW
            lower.startsWith("https://") || lower.startsWith("http://") -> SchemeAction.ALLOW
            lower.startsWith("mailto:") || lower.startsWith("tel:") -> SchemeAction.EXTERNAL_PROMPT
            else -> SchemeAction.BLOCK_APP_DEEPLINK
        }
    }

    /**
     * 判断子资源请求是否属于强制拉起原生 App 的劫持脚本。
     *
     * 仅匹配明确用于唤端/下载诱导的脚本路径，避免误杀站点正常业务 JS。
     */
    fun shouldBlockHijackResource(url: String): Boolean {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return false
        val lower = trimmed.lowercase()

        // 百度系唤端脚本（openBox.js / bdstatic openjs / invokeapp）
        if (lower.contains("openbox.js") || lower.contains("/openbox/") || lower.contains("openbox_")) {
            return true
        }
        if (lower.contains("bdstatic.com") &&
            (lower.contains("/openjs/") || lower.contains("invokeapp") || lower.contains("callna"))
        ) {
            return true
        }
        if (lower.contains("mbd.baidu.com") && lower.contains("openbox")) {
            return true
        }

        // 常见第三方唤端 SDK 脚本
        if (HIJACK_SCRIPT_MARKERS.any { lower.contains(it) }) {
            return true
        }

        // 知乎 / B 站 / 字节系独立唤端脚本
        if (lower.contains("zhstatic.com") &&
            (lower.contains("open-app") || lower.contains("openapp") || lower.contains("app-download"))
        ) {
            return true
        }
        if ((lower.contains("hdslb.com") || lower.contains("bilibili.com")) &&
            (lower.contains("openapp") || lower.contains("wakeup-app") || lower.contains("wakeup_app"))
        ) {
            return true
        }
        if ((lower.contains("bytedance.com") || lower.contains("byteimg.com") || lower.contains("snssdk.com")) &&
            (lower.contains("launchapp") || lower.contains("openapp"))
        ) {
            return true
        }

        return false
    }

    /**
     * 提取地址栏未聚焦时显示的紧凑主机名。
     *
     * 去掉 `www.` 前缀和默认端口（http:80 / https:443），保留自定义端口（如 `192.168.1.10:8080`）。
     */
    fun displayHost(url: String): String {
        val trimmed = url.trim()
        if (trimmed.isEmpty() || trimmed.equals("about:blank", ignoreCase = true)) return ""
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return trimmed
        val rawHost = uri.host?.lowercase()?.takeIf { it.isNotBlank() } ?: return trimmed
        val host = if (rawHost.startsWith("www.") && rawHost.indexOf('.', startIndex = 4) > 0) {
            rawHost.removePrefix("www.")
        } else {
            rawHost
        }
        val port = uri.port
        val isDefaultPort = port <= 0 ||
            (uri.scheme.equals("http", ignoreCase = true) && port == 80) ||
            (uri.scheme.equals("https", ignoreCase = true) && port == 443)
        return if (isDefaultPort) host else "$host:$port"
    }

    private val HIJACK_SCRIPT_MARKERS = listOf(
        "callapp-lib",
        "callapp.min.js",
        "callapp.js",
        "openinstall.io/",
        "applink-sdk",
        "wakeapp.min.js",
        "wakeapp.js",
    )
}
