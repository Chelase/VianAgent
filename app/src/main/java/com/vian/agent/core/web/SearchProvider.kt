package com.vian.agent.core.web

import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * 搜索引擎适配：关键词 → 结果列表。
 *
 * 默认链以必应中国（`cn.bing.com`）为首选，失败时自动回退到 DuckDuckGo。
 * HTML 端点结构可能随时变化——解析失败必须报 [SearchOutcome.ParseFailed]，
 * 不能返回空列表冒充"没找到"。
 */
interface SearchProvider {
    val name: String

    suspend fun search(query: String, limit: Int): SearchOutcome

    sealed interface SearchOutcome {
        data class Ok(val results: List<SearchResult>, val provider: String) : SearchOutcome

        /** 端点通了但解析不出条目：多半是页面结构变了或被风控拦截。 */
        data class ParseFailed(val reason: String) : SearchOutcome

        /** 网络层失败。 */
        data class NetworkError(val reason: String) : SearchOutcome
    }

    companion object {
        /** 默认多引擎搜索链：必应中国优先，失败时降级 DuckDuckGo。 */
        fun defaultChain(client: OkHttpClient = defaultSearchClient()): SearchProvider =
            CompositeSearchProvider(
                listOf(
                    BingChinaSearchProvider(client),
                    DuckDuckGoSearchProvider(client),
                ),
            )
    }
}

data class SearchResult(
    val title: String,
    val url: String,
    val snippet: String,
)

/**
 * 必应中国（cn.bing.com）搜索实现。
 *
 * 国内车机网络直连延迟低，支持解析 `<li class="b_algo">` 标题/摘要并解开
 * Bing `/ck/a?...&u=a1<base64>` 跳转链接。
 */
class BingChinaSearchProvider(
    private val client: OkHttpClient = defaultSearchClient(),
) : SearchProvider {

    override val name: String = "bing_cn"

    override suspend fun search(query: String, limit: Int): SearchProvider.SearchOutcome {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return SearchProvider.SearchOutcome.NetworkError("搜索词为空")

        val safeLimit = limit.coerceAtLeast(1)
        return when (val fetched = withContext(Dispatchers.IO) { fetch(trimmed) }) {
            is FetchResult.Failure -> SearchProvider.SearchOutcome.NetworkError("必应中国 ${fetched.reason}")
            is FetchResult.Success -> {
                val results = parseHtmlResults(fetched.body)
                if (results.isNotEmpty()) {
                    SearchProvider.SearchOutcome.Ok(results.take(safeLimit), name)
                } else {
                    SearchProvider.SearchOutcome.ParseFailed(
                        "必应中国返回的页面结构已变化或触发验证，无法解析搜索结果",
                    )
                }
            }
        }
    }

    private fun fetch(query: String): FetchResult {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val request = Request.Builder()
            .url("$ENDPOINT?q=$encoded&setlang=zh-Hans&cc=CN")
            .header("User-Agent", BrowserNavigationPolicy.DESKTOP_USER_AGENT)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
            .build()
        return runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@use FetchResult.Failure("HTTP ${response.code}")
                }
                val body = response.body?.string()
                if (body.isNullOrEmpty()) {
                    FetchResult.Failure("响应体为空")
                } else {
                    FetchResult.Success(body)
                }
            }
        }.getOrElse { error ->
            FetchResult.Failure("${error.javaClass.simpleName}: ${error.message}")
        }
    }

    /**
     * 解析必应中国搜索结果页中的 `<li class="b_algo">` 区块。
     *
     * 用标签深度追踪提取完整 `<li>...</li>`，避免内部子链接列表 `<ul><li>` 提前截断正文。
     */
    internal fun parseHtmlResults(html: String): List<SearchResult> {
        if (html.isBlank()) return emptyList()
        val blocks = extractAlgoBlocks(html)
        val seenUrls = LinkedHashSet<String>()
        val results = mutableListOf<SearchResult>()

        for (block in blocks) {
            val h2Match = H2_REGEX.find(block) ?: continue
            val anchorMatch = ANCHOR_REGEX.find(h2Match.groupValues[1]) ?: continue
            val attrs = anchorMatch.groupValues[1]
            val href = HREF_REGEX.find(attrs)?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } }
                ?: continue
            val url = unwrapBingRedirect(href)
            if (!url.startsWith("http://") && !url.startsWith("https://")) continue
            val title = cleanHtmlText(anchorMatch.groupValues[2])
            if (title.isEmpty()) continue
            if (!seenUrls.add(url)) continue

            val snippet = extractSnippet(block)
            results += SearchResult(title = title, url = url, snippet = snippet)
        }
        return results
    }

    /**
     * 解开 Bing 跳转链接：`https://www.bing.com/ck/a?...&u=a1<url-safe-base64>&ntb=1`。
     *
     * 直接 URL 原样返回；解码失败时若原链本身是 http(s) 则回退保留，否则返回空串。
     */
    internal fun unwrapBingRedirect(href: String): String {
        val decodedHref = decodeHtmlEntities(href.trim())
        if (decodedHref.isEmpty()) return ""
        val normalized = if (decodedHref.startsWith("//")) "https:$decodedHref" else decodedHref
        val lower = normalized.lowercase()
        if (!lower.contains("bing.com/ck/a")) {
            return if (lower.startsWith("http://") || lower.startsWith("https://")) normalized else ""
        }

        val uMatch = U_PARAM_REGEX.find(normalized) ?: return normalized
        var rawParam = uMatch.groupValues[1]
        if (rawParam.contains('%')) {
            rawParam = runCatching { URLDecoder.decode(rawParam, "UTF-8") }.getOrDefault(rawParam)
        }
        val b64Payload = if (rawParam.startsWith("a1") && rawParam.length > 2) {
            rawParam.substring(2)
        } else {
            rawParam
        }
        val standardB64 = b64Payload.replace('-', '+').replace('_', '/')
        val padLen = (4 - standardB64.length % 4) % 4
        val padded = standardB64 + "=".repeat(padLen)

        val unwrapped = runCatching {
            String(Base64.getDecoder().decode(padded), Charsets.UTF_8).trim()
        }.getOrNull()

        return if (unwrapped != null &&
            (unwrapped.startsWith("http://") || unwrapped.startsWith("https://"))
        ) {
            unwrapped
        } else {
            normalized
        }
    }

    private fun extractAlgoBlocks(html: String): List<String> {
        val blocks = mutableListOf<String>()
        var cursor = 0
        while (cursor < html.length) {
            val match = ALGO_LI_OPEN_REGEX.find(html, cursor) ?: break
            val blockStart = match.range.first
            var pos = match.range.last + 1
            var depth = 1
            while (pos < html.length && depth > 0) {
                val tag = LI_TAG_REGEX.find(html, pos) ?: break
                if (tag.value.startsWith("</")) {
                    depth--
                } else {
                    depth++
                }
                pos = tag.range.last + 1
            }
            val blockEnd = if (depth == 0) pos else html.length
            blocks += html.substring(blockStart, blockEnd)
            cursor = blockEnd
        }
        return blocks
    }

    private fun extractSnippet(block: String): String {
        val captionBody = CAPTION_REGEX.find(block)?.groupValues?.get(1)
        val raw = captionBody?.let { P_REGEX.find(it)?.groupValues?.get(1) }
            ?: LINECLAMP_P_REGEX.find(block)?.groupValues?.get(1)
            ?: SNIPPET_DIV_REGEX.find(block)?.groupValues?.get(1)
            ?: P_REGEX.find(block)?.groupValues?.get(1)
            ?: ""
        return cleanHtmlText(raw)
    }

    private sealed interface FetchResult {
        data class Success(val body: String) : FetchResult
        data class Failure(val reason: String) : FetchResult
    }

    private companion object {
        const val ENDPOINT = "https://cn.bing.com/search"

        val ALGO_LI_OPEN_REGEX = Regex(
            """<li\b[^>]*\bclass\s*=\s*["'][^"']*\bb_algo\b[^"']*["'][^>]*>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
        val LI_TAG_REGEX = Regex(
            """</?li\b[^>]*>""",
            setOf(RegexOption.IGNORE_CASE),
        )
        val H2_REGEX = Regex(
            """<h2\b[^>]*>(.*?)</h2>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
        val ANCHOR_REGEX = Regex(
            """<a\b([^>]*)>(.*?)</a>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
        val HREF_REGEX = Regex(
            """\bhref\s*=\s*(?:"([^"]*)"|'([^']*)')""",
            setOf(RegexOption.IGNORE_CASE),
        )
        val CAPTION_REGEX = Regex(
            """<div\b[^>]*\bclass\s*=\s*["'][^"']*\bb_caption\b[^"']*["'][^>]*>(.*?)</div>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
        val LINECLAMP_P_REGEX = Regex(
            """<p\b[^>]*\bclass\s*=\s*["'][^"']*\bb_lineclamp[^"']*["'][^>]*>(.*?)</p>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
        val SNIPPET_DIV_REGEX = Regex(
            """<div\b[^>]*\bclass\s*=\s*["'][^"']*\bb_snippet[^"']*["'][^>]*>(.*?)</div>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
        val P_REGEX = Regex(
            """<p\b[^>]*>(.*?)</p>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
        val U_PARAM_REGEX = Regex("""(?:[?&])u=([^&#]+)""", RegexOption.IGNORE_CASE)
    }
}

/**
 * 多搜索引擎组合回退：依次尝试 [providers]，首个返回非空结果即胜出。
 *
 * 默认顺序为必应中国 → DuckDuckGo，兼顾国内直连速度与弱网/海外容灾。
 */
class CompositeSearchProvider(
    private val providers: List<SearchProvider> = listOf(
        BingChinaSearchProvider(),
        DuckDuckGoSearchProvider(),
    ),
) : SearchProvider {

    override val name: String =
        providers.joinToString("+") { it.name }.ifEmpty { "composite" }

    override suspend fun search(query: String, limit: Int): SearchProvider.SearchOutcome {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return SearchProvider.SearchOutcome.NetworkError("搜索词为空")
        if (providers.isEmpty()) return SearchProvider.SearchOutcome.NetworkError("未配置搜索引擎")

        val errors = mutableListOf<String>()
        var sawParseFailed = false

        for (provider in providers) {
            when (val outcome = provider.search(trimmed, limit)) {
                is SearchProvider.SearchOutcome.Ok -> {
                    if (outcome.results.isNotEmpty()) return outcome
                    sawParseFailed = true
                    errors += "${provider.name}: 返回空结果"
                }

                is SearchProvider.SearchOutcome.ParseFailed -> {
                    sawParseFailed = true
                    errors += "${provider.name}: ${outcome.reason}"
                }

                is SearchProvider.SearchOutcome.NetworkError -> {
                    errors += "${provider.name}: ${outcome.reason}"
                }
            }
        }

        val summary = errors.joinToString("；")
        return if (sawParseFailed) {
            SearchProvider.SearchOutcome.ParseFailed(summary)
        } else {
            SearchProvider.SearchOutcome.NetworkError(summary)
        }
    }
}

/**
 * DuckDuckGo 搜索。
 *
 * 两个端点：主用 `html.duckduckgo.com/html/`，条目不够时降级 `lite.duckduckgo.com/lite/`。
 * 两个端点都要求带桌面 UA，否则会被当成异常流量。
 */
class DuckDuckGoSearchProvider(
    private val client: OkHttpClient = defaultSearchClient(),
) : SearchProvider {

    override val name: String = "duckduckgo"

    override suspend fun search(query: String, limit: Int): SearchProvider.SearchOutcome {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return SearchProvider.SearchOutcome.NetworkError("搜索词为空")

        return when (val html = withContext(Dispatchers.IO) { fetch(HTML_ENDPOINT, trimmed) }) {
            is FetchResult.Failure -> {
                // 主端点连不上时不再试 lite：两个端点同在 duckduckgo.com，
                // 网络不通时 lite 必然也不通，重试只是把等待翻倍（车上等 40 秒不可接受）。
                SearchProvider.SearchOutcome.NetworkError("主端点 ${html.reason}")
            }

            is FetchResult.Success -> {
                val results = parseHtmlResults(html.body)
                if (results.isNotEmpty()) {
                    return SearchProvider.SearchOutcome.Ok(results.take(limit), name)
                }

                // 主端点通了但没解析出条目：可能结构变了，也可能是被限流。降级 lite 再试一次，
                // 两次都空才报解析失败——避免把"拦截"误报成"结构变了"。
                val lite = withContext(Dispatchers.IO) { fetch(LITE_ENDPOINT, trimmed) }
                if (lite is FetchResult.Success) {
                    val liteResults = parseLiteResults(lite.body)
                    if (liteResults.isNotEmpty()) {
                        return SearchProvider.SearchOutcome.Ok(liteResults.take(limit), "$name-lite")
                    }
                }
                SearchProvider.SearchOutcome.ParseFailed(
                    "DuckDuckGo 返回的页面结构已变化，无法解析搜索结果（可能是被限流或改版）",
                )
            }
        }
    }

    private fun fetch(endpoint: String, query: String): FetchResult {
        val request = Request.Builder()
            .url("$endpoint?q=${URLEncoder.encode(query, "UTF-8")}")
            .header("User-Agent", BrowserNavigationPolicy.DESKTOP_USER_AGENT)
            .header("Accept", "text/html,application/xhtml+xml")
            .build()
        return runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@use FetchResult.Failure("HTTP ${response.code}")
                }
                val body = response.body?.string()
                if (body.isNullOrEmpty()) {
                    FetchResult.Failure("响应体为空")
                } else {
                    FetchResult.Success(body)
                }
            }
        }.getOrElse { error ->
            // 保留异常类型与原因，排查时能看出是超时、DNS 还是连接被拒
            FetchResult.Failure("${error.javaClass.simpleName}: ${error.message}")
        }
    }

    private sealed interface FetchResult {
        data class Success(val body: String) : FetchResult
        data class Failure(val reason: String) : FetchResult
    }

    /** 主端点解析：`result__a` 是标题链接，`result__snippet` 是摘要。 */
    internal fun parseHtmlResults(html: String): List<SearchResult> {
        val anchorPattern = Regex(
            "<a[^>]*class=\"result__a\"[^>]*href=\"([^\"]+)\"[^>]*>(.*?)</a>",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
        val snippetPattern = Regex(
            "<a[^>]*class=\"result__snippet\"[^>]*>(.*?)</a>",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
        val snippets = snippetPattern.findAll(html).map { match ->
            decodeHtmlEntities(stripHtmlTags(match.groupValues[1])).trim()
        }.toList()

        return anchorPattern.findAll(html).mapIndexed { index, match ->
            SearchResult(
                title = decodeHtmlEntities(stripHtmlTags(match.groupValues[2])).trim(),
                url = unwrapRedirect(match.groupValues[1]),
                snippet = snippets.getOrNull(index).orEmpty(),
            )
        }.filter { it.url.isNotEmpty() && it.title.isNotEmpty() }.toList()
    }

    /** lite 端点解析：结构与主端点不同，链接直接在 `<a>` 上。 */
    internal fun parseLiteResults(html: String): List<SearchResult> {
        val linkPattern = Regex(
            "<a[^>]*rel=\"nofollow\"[^>]*href=\"([^\"]+)\"[^>]*>(.*?)</a>",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
        val snippetPattern = Regex(
            "<td[^>]*class=\"result-snippet\"[^>]*>(.*?)</td>",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
        val snippets = snippetPattern.findAll(html).map { match ->
            decodeHtmlEntities(stripHtmlTags(match.groupValues[1])).trim()
        }.toList()

        return linkPattern.findAll(html).mapIndexed { index, match ->
            val href = decodeHtmlEntities(match.groupValues[1]).trim()
            SearchResult(
                title = decodeHtmlEntities(stripHtmlTags(match.groupValues[2])).trim(),
                url = unwrapRedirect(href),
                snippet = snippets.getOrNull(index).orEmpty(),
            )
        }.filter { it.url.startsWith("http") && it.title.isNotEmpty() }.toList()
    }

    /**
     * 解开 DDG 的跳转链接：`//duckduckgo.com/l/?uddg=<urlencoded>&rut=...`
     * 直接用会拿到跳转页而不是目标站。
     */
    internal fun unwrapRedirect(href: String): String {
        val raw = decodeHtmlEntities(href.trim())
        if (raw.startsWith("http") && !raw.contains("duckduckgo.com/l/")) return raw
        val marker = "uddg="
        val index = raw.indexOf(marker)
        if (index < 0) return if (raw.startsWith("http")) raw else ""
        val tail = raw.substring(index + marker.length)
        val end = tail.indexOf('&')
        val encoded = if (end >= 0) tail.substring(0, end) else tail
        return runCatching { URLDecoder.decode(encoded, "UTF-8") }.getOrDefault("")
    }

    private companion object {
        const val HTML_ENDPOINT = "https://html.duckduckgo.com/html/"
        const val LITE_ENDPOINT = "https://lite.duckduckgo.com/lite/"
    }
}

/**
 * 显式超时，不依赖 OkHttp 默认值。
 *
 * 车机上弱网是常态，默认超时会让 Agent 长时间无响应；15 秒是权衡：
 * 够慢网完成一次请求，又不至于让用户以为死机。
 */
internal fun defaultSearchClient(): OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(8, TimeUnit.SECONDS)
    .readTimeout(12, TimeUnit.SECONDS)
    .callTimeout(15, TimeUnit.SECONDS)
    .retryOnConnectionFailure(false)
    .build()

private val HTML_TAG_REGEX = Regex("<[^>]*>")
private val NUMERIC_ENTITY_REGEX = Regex("&#(?:x([0-9a-fA-F]+)|([0-9]+));")
private val MULTI_SPACE_REGEX = Regex("\\s+")

internal fun stripHtmlTags(html: String): String = html.replace(HTML_TAG_REGEX, "")

internal fun decodeHtmlEntities(text: String): String {
    val named = text
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#x27;", "'")
        .replace("&#39;", "'")
        .replace("&apos;", "'")
        .replace("&nbsp;", " ")
        .replace("&middot;", "·")
        .replace("&mdash;", "—")
        .replace("&ndash;", "–")
        .replace("&hellip;", "…")
        .replace("&ldquo;", "“")
        .replace("&rdquo;", "”")
    return NUMERIC_ENTITY_REGEX.replace(named) { m ->
        val code = if (m.groupValues[1].isNotEmpty()) {
            m.groupValues[1].toIntOrNull(16)
        } else {
            m.groupValues[2].toIntOrNull(10)
        }
        if (code != null && Character.isValidCodePoint(code)) {
            String(Character.toChars(code))
        } else {
            m.value
        }
    }
}

private fun cleanHtmlText(html: String): String =
    decodeHtmlEntities(stripHtmlTags(html)).replace(MULTI_SPACE_REGEX, " ").trim()

/** 把结果转成工具输出结构。 */
internal fun searchResultsToJson(
    query: String,
    provider: String,
    results: List<SearchResult>,
): JsonObject = buildJsonObject {
    put("status", "ok")
    put("query", query)
    put("provider", provider)
    put("total", results.size)
    putJsonArray("results") {
        results.forEach { result ->
            add(
                buildJsonObject {
                    put("title", result.title)
                    put("url", result.url)
                    put("snippet", result.snippet)
                },
            )
        }
    }
}
