package com.vian.agent.core.web

import java.net.URLEncoder

/**
 * 浏览器可选搜索引擎。
 *
 * 默认使用必应中国（国内车机网络直连快、桌面排版干净、无强制拉 App 劫持），
 * 同时支持切换到百度、搜狗、Google、DuckDuckGo。
 */
enum class SearchEngine(
    val id: String,
    val labelZh: String,
    val labelEn: String,
    val searchUrlPrefix: String,
    val homeUrl: String,
) {
    BING_CN(
        id = "bing_cn",
        labelZh = "必应中国",
        labelEn = "Bing CN",
        searchUrlPrefix = "https://cn.bing.com/search?q=",
        homeUrl = "https://cn.bing.com",
    ),
    BAIDU(
        id = "baidu",
        labelZh = "百度",
        labelEn = "Baidu",
        searchUrlPrefix = "https://www.baidu.com/s?wd=",
        homeUrl = "https://www.baidu.com",
    ),
    SOGOU(
        id = "sogou",
        labelZh = "搜狗",
        labelEn = "Sogou",
        searchUrlPrefix = "https://www.sogou.com/web?query=",
        homeUrl = "https://www.sogou.com",
    ),
    GOOGLE(
        id = "google",
        labelZh = "Google",
        labelEn = "Google",
        searchUrlPrefix = "https://www.google.com/search?q=",
        homeUrl = "https://www.google.com",
    ),
    DUCKDUCKGO(
        id = "duckduckgo",
        labelZh = "DuckDuckGo",
        labelEn = "DuckDuckGo",
        searchUrlPrefix = "https://duckduckgo.com/?q=",
        homeUrl = "https://duckduckgo.com",
    );

    /** 把关键词编码后拼成当前引擎的搜索页 URL。 */
    fun buildSearchUrl(query: String): String =
        searchUrlPrefix + URLEncoder.encode(query.trim(), "UTF-8")

    companion object {
        val DEFAULT: SearchEngine = BING_CN

        fun fromId(id: String?): SearchEngine {
            val key = id?.trim().orEmpty()
            if (key.isEmpty()) return DEFAULT
            return entries.firstOrNull { it.id.equals(key, ignoreCase = true) } ?: DEFAULT
        }

        fun isSearchUrl(url: String): Boolean {
            val trimmed = url.trim()
            if (trimmed.isEmpty()) return false
            return entries.any { trimmed.startsWith(it.searchUrlPrefix, ignoreCase = true) }
        }
    }
}
