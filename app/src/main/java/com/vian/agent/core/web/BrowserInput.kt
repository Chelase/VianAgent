package com.vian.agent.core.web

/**
 * 地址栏输入解析：把用户输入解析成要加载的 URL。
 *
 * 抽成纯函数是为了能单测——"这是网址还是搜索词"的判断最容易出错，
 * 判错就是白屏，而白屏在车上很难排查。
 */
object BrowserInput {

    const val SEARCH_PREFIX = "https://cn.bing.com/search?q="

    /**
     * 解析用户输入。无法解析时返回 null（调用方应忽略这次输入）。
     *
     * 规则：
     * - 显式 `http://` / `https://` 原样使用；
     * - 显式其他 URI 协议（如 `file://`、`ftp://`、`javascript:`）原样透传给 [UrlGuard] 拦截，
     *   避免把非法协议误当搜索词发往搜索引擎；
     * - `localhost`、IPv4、`[IPv6]`、局域网域名（`*.local` / `*.lan`）或带端口的本机/内网主机补 `http://`；
     * - 公网域名补 `https://`；
     * - 其余当搜索词，用指定搜索引擎 [engine] 构造搜索 URL。
     */
    fun resolve(input: String, engine: SearchEngine = SearchEngine.DEFAULT): String? {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return null
        return when {
            trimmed.startsWith("https://", ignoreCase = true) -> trimmed
            trimmed.startsWith("http://", ignoreCase = true) -> trimmed
            hasExplicitNonHttpScheme(trimmed) -> trimmed
            isLocalOrIpHost(trimmed) -> "http://$trimmed"
            looksLikeHost(trimmed) -> "https://$trimmed"
            else -> engine.buildSearchUrl(trimmed)
        }
    }

    /**
     * 判断输入是否像主机名或本机/局域网地址（含公网域名、IP、localhost、host:port）。
     */
    fun looksLikeHost(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() } || trimmed.contains("://")) {
            return false
        }
        if (isLocalOrIpHost(trimmed)) return true

        val authority = extractAuthority(trimmed)
        if (authority.isEmpty()) return false
        val (host, _) = splitHostAndPort(authority) ?: return false
        if (host.isEmpty() || host.contains('@')) return false
        if (host.startsWith('.') || host.endsWith('.') || !host.contains('.') || host.contains("..")) {
            return false
        }
        if (host.any { it in ILLEGAL_HOST_CHARS }) return false

        val labels = host.split('.')
        if (labels.any { it.isEmpty() }) return false
        val tld = labels.last()
        // 避免把 "3.14" 或 "v1.2" 这类数字/版本号误判成域名
        return tld.length >= 2 && tld.any { it.isLetter() }
    }

    /**
     * 判断输入是否指向本机、IP 字面量或局域网主机（应默认补 `http://` 而非 `https://`）。
     */
    fun isLocalOrIpHost(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() } || trimmed.contains("://")) {
            return false
        }
        val authority = extractAuthority(trimmed)
        if (authority.isEmpty()) return false

        // [IPv6] 或 [IPv6]:port
        if (authority.startsWith('[')) {
            val close = authority.indexOf(']')
            if (close <= 1) return false
            val ipv6 = authority.substring(1, close)
            if (!ipv6.contains(':') || !ipv6.all { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' || it == ':' || it == '.' }) {
                return false
            }
            val rest = authority.substring(close + 1)
            if (rest.isEmpty()) return true
            if (!rest.startsWith(':')) return false
            return isValidPort(rest.substring(1))
        }

        val (host, port) = splitHostAndPort(authority) ?: return false
        val lower = host.lowercase()
        if (lower.isEmpty()) return false

        if (lower == "localhost" || lower.endsWith(".localhost")) return true
        if ((lower.endsWith(".local") && lower.length > ".local".length) ||
            (lower.endsWith(".lan") && lower.length > ".lan".length) ||
            (lower.endsWith(".home.arpa") && lower.length > ".home.arpa".length) ||
            (lower.endsWith(".internal") && lower.length > ".internal".length)
        ) {
            return true
        }
        if (isIpv4Literal(lower)) return true

        // 单段主机名 + 合法端口（如 nas:8080、router:80）；要求含字母，避免把时间 "12:30" 当主机
        if (port != null && !lower.contains('.')) {
            val validLabel = lower.all { it.isLetterOrDigit() || it == '-' } &&
                !lower.startsWith('-') && !lower.endsWith('-') &&
                lower.any { it.isLetter() }
            if (validLabel) return true
        }

        return false
    }

    private fun extractAuthority(text: String): String {
        val slash = text.indexOf('/')
        val query = text.indexOf('?')
        val hash = text.indexOf('#')
        val cut = listOf(slash, query, hash).filter { it >= 0 }.minOrNull() ?: text.length
        return text.substring(0, cut)
    }

    private fun splitHostAndPort(authority: String): Pair<String, Int?>? {
        val colon = authority.indexOf(':')
        if (colon < 0) return authority to null
        // 多个冒号且无方括号，不是合法 host:port
        if (authority.indexOf(':', startIndex = colon + 1) >= 0) return null
        val host = authority.substring(0, colon)
        val portStr = authority.substring(colon + 1)
        if (!isValidPort(portStr)) return null
        return host to portStr.toInt()
    }

    private fun isValidPort(portStr: String): Boolean {
        if (portStr.isEmpty() || portStr.length > 5 || !portStr.all(Char::isDigit)) return false
        val port = portStr.toIntOrNull() ?: return false
        return port in 1..65535
    }

    private fun isIpv4Literal(host: String): Boolean {
        val parts = host.split('.')
        if (parts.size != 4) return false
        return parts.all { part ->
            part.isNotEmpty() && part.length <= 3 && part.all(Char::isDigit) && (part.toIntOrNull() in 0..255)
        }
    }

    private fun hasExplicitNonHttpScheme(text: String): Boolean {
        if (text.any { it.isWhitespace() }) return false
        val schemeSep = text.indexOf("://")
        if (schemeSep > 0) {
            val scheme = text.substring(0, schemeSep)
            val validScheme = scheme[0].isLetter() &&
                scheme.all { it.isLetterOrDigit() || it == '+' || it == '.' || it == '-' }
            if (validScheme) return true
        }
        val lower = text.lowercase()
        return EXPLICIT_COLON_SCHEMES.any { lower.startsWith(it) }
    }

    private val EXPLICIT_COLON_SCHEMES = listOf(
        "javascript:",
        "data:",
        "vbscript:",
        "file:",
        "content:",
        "blob:",
        "about:",
    )

    private val ILLEGAL_HOST_CHARS = charArrayOf('<', '>', '"', '\'', '\\', ',', ';', '!', '?', '(', ')', '[', ']', '{', '}')
}
