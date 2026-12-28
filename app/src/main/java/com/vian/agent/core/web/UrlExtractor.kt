package com.vian.agent.core.web

import java.net.URI

/**
 * 从文本里抽出可点击的 URL。
 *
 * 聊天里的回答常带链接，用户应该能直接点开进内置浏览器，而不是手动抄到地址栏。
 * 与 [UrlGuard] 保持一致：放行合法的 `http://` 与 `https://`（含公网与局域网地址），
 * 自动过滤非法协议与云元数据地址（如 `169.254.169.254`、`metadata.google.internal`）。
 */
object UrlExtractor {

    /** 抽出的一个链接及其在原文本中的位置。 */
    data class Link(val url: String, val start: Int, val end: Int)

    /**
     * 抽出文本中的 http/https 链接，并逐条过 [UrlGuard]。
     */
    fun extract(text: String): List<Link> {
        val links = mutableListOf<Link>()
        var index = 0
        while (index < text.length) {
            val match = findNextScheme(text, index) ?: break
            val start = match.first
            val schemeLen = match.second
            if (start > 0 && isAsciiSchemePrefixChar(text[start - 1])) {
                index = start + schemeLen
                continue
            }
            val end = findUrlEnd(text, start)
            if (end <= start + schemeLen) {
                index = start + schemeLen
                continue
            }
            val candidate = text.substring(start, end)
            val normalized = normalize(candidate)
            if (normalized != null && UrlGuard.check(normalized).allowed) {
                links += Link(normalized, start, end)
            }
            index = end
        }
        return links
    }

    private fun findNextScheme(text: String, fromIndex: Int): Pair<Int, Int>? {
        val httpsIdx = text.indexOf(HTTPS_SCHEME, fromIndex, ignoreCase = true)
        val httpIdx = text.indexOf(HTTP_SCHEME, fromIndex, ignoreCase = true)
        return when {
            httpsIdx < 0 && httpIdx < 0 -> null
            httpsIdx < 0 -> httpIdx to HTTP_SCHEME.length
            httpIdx < 0 -> httpsIdx to HTTPS_SCHEME.length
            httpsIdx <= httpIdx -> httpsIdx to HTTPS_SCHEME.length
            else -> httpIdx to HTTP_SCHEME.length
        }
    }

    private fun isAsciiSchemePrefixChar(ch: Char): Boolean =
        ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9' || ch == '+' || ch == '-' || ch == '.'

    /**
     * URL 的结束位置。
     *
     * 遇到空白和常见的 URL 终止符就停。中文标点也算终止符——模型输出常写成
     * "见 https://example.com。"，句号不该进 URL。
     */
    private fun findUrlEnd(text: String, start: Int): Int {
        var index = start
        while (index < text.length) {
            val ch = text[index]
            if (ch.isWhitespace() || ch in TERMINATORS) break
            index++
        }
        // 去掉结尾的标点与未配对右括号
        while (index > start) {
            val last = text[index - 1]
            if (last in TRAILING) {
                index--
            } else if (last == ')') {
                val slice = text.substring(start, index)
                val opens = slice.count { it == '(' }
                val closes = slice.count { it == ')' }
                if (closes > opens) index-- else break
            } else {
                break
            }
        }
        return index
    }

    /**
     * 规范化 URL。解析不了或不是 http/https 就返回 null。
     */
    private fun normalize(raw: String): String? = runCatching {
        val uri = URI(raw)
        val scheme = uri.scheme
        if (!scheme.equals("https", ignoreCase = true) && !scheme.equals("http", ignoreCase = true)) {
            return null
        }
        if (uri.host.isNullOrBlank()) return null
        uri.toString()
    }.getOrNull()

    private const val HTTPS_SCHEME = "https://"
    private const val HTTP_SCHEME = "http://"

    /** URL 内部不应出现的字符。 */
    private val TERMINATORS = charArrayOf('"', '\'', '<', '>', '`', ' ', '\n', '\r', '\t', '（', '）', '【', '】', '，', '。', '；', '：', '、')

    /** URL 结尾可能被误收的标点。 */
    private val TRAILING = charArrayOf('.', ',', ';', ':', '!', '?', '，', '。', '；', '：')
}
