package com.vian.agent.core.web

import java.util.Base64
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 必应中国搜索解析与多引擎组合回退测试。
 */
class BingSearchProviderTest {

    private val bing = BingChinaSearchProvider()

    private fun encodeBingU(targetUrl: String): String {
        val b64 = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(targetUrl.toByteArray(Charsets.UTF_8))
        return "a1$b64"
    }

    @Test
    fun parsesBingAlgoResultsWithNestedSitelinksAndCkRedirects() {
        val target1 = "https://www.bilibili.com/video/BV1xx411c7mD?p=1"
        val target2 = "https://zhuanlan.zhihu.com/p/123456"
        val ckUrl1 = "https://cn.bing.com/ck/a?!&amp;&amp;p=abc&amp;u=${encodeBingU(target1)}&amp;ntb=1"
        val html = """
            <ol id="b_results">
              <li class="b_algo" data-id="1">
                <h2><a target="_blank" href="$ckUrl1"><strong>哔哩哔哩</strong> &amp; 车机教程</a></h2>
                <div class="b_caption">
                  <p class="b_lineclamp2">在车机上流畅看 <b>B站</b> 的实用方法。</p>
                  <ul class="b_vList"><li><a href="https://www.bilibili.com/sub">子链接</a></li></ul>
                </div>
              </li>
              <li class="b_algo b_vtl_deeplinks">
                <h2><a href="$target2">知乎专栏文章</a></h2>
                <div class="b_caption"><p>关于 Android Automotive OS 的深度解析&#8230;</p></div>
              </li>
            </ol>
        """.trimIndent()

        val results = bing.parseHtmlResults(html)
        assertEquals(2, results.size)

        assertEquals("哔哩哔哩 & 车机教程", results[0].title)
        assertEquals(target1, results[0].url)
        assertEquals("在车机上流畅看 B站 的实用方法。", results[0].snippet)

        assertEquals("知乎专栏文章", results[1].title)
        assertEquals(target2, results[1].url)
        assertEquals("关于 Android Automotive OS 的深度解析…", results[1].snippet)
    }

    @Test
    fun unwrapsBingCkBase64RedirectUrlsCleanly() {
        val target = "https://developer.android.com/training/cars?hl=zh-cn"
        val wrapped = "https://www.bing.com/ck/a?!&&p=123&u=${encodeBingU(target)}&ntb=1"
        assertEquals(target, bing.unwrapBingRedirect(wrapped))
    }

    @Test
    fun keepsDirectUrlsAndHandlesBrokenLinksSafely() {
        assertEquals("https://example.com/a", bing.unwrapBingRedirect("https://example.com/a"))
        assertEquals("http://192.168.1.1/status", bing.unwrapBingRedirect("http://192.168.1.1/status"))
        assertEquals("", bing.unwrapBingRedirect("javascript:void(0)"))
        assertEquals("", bing.unwrapBingRedirect(""))
    }

    @Test
    fun returnsEmptyWhenBingLayoutChanged() {
        val changed = "<html><body><div class='captcha'>请完成验证</div></body></html>"
        assertTrue(bing.parseHtmlResults(changed).isEmpty())
    }

    @Test
    fun compositeProviderPrefersFirstAndFallsBackOnFailure() = runTest {
        val bingOk = fakeProvider(
            name = "bing_cn",
            outcome = SearchProvider.SearchOutcome.Ok(
                listOf(SearchResult("必应结果", "https://example.com/1", "摘要")),
                "bing_cn",
            ),
        )
        val ddgOk = fakeProvider(
            name = "duckduckgo",
            outcome = SearchProvider.SearchOutcome.Ok(
                listOf(SearchResult("DDG 结果", "https://example.com/2", "摘要")),
                "duckduckgo",
            ),
        )
        val failingBing = fakeProvider(
            name = "bing_cn",
            outcome = SearchProvider.SearchOutcome.NetworkError("timeout"),
        )

        val primaryWins = CompositeSearchProvider(listOf(bingOk, ddgOk)).search("天气", 5)
        assertTrue(primaryWins is SearchProvider.SearchOutcome.Ok)
        assertEquals("bing_cn", (primaryWins as SearchProvider.SearchOutcome.Ok).provider)

        val fallbackWins = CompositeSearchProvider(listOf(failingBing, ddgOk)).search("天气", 5)
        assertTrue(fallbackWins is SearchProvider.SearchOutcome.Ok)
        assertEquals("duckduckgo", (fallbackWins as SearchProvider.SearchOutcome.Ok).provider)
    }

    @Test
    fun compositeProviderReportsCombinedFailureWhenAllFail() = runTest {
        val p1 = fakeProvider("bing_cn", SearchProvider.SearchOutcome.NetworkError("超时"))
        val p2 = fakeProvider("duckduckgo", SearchProvider.SearchOutcome.ParseFailed("改版"))

        val outcome = CompositeSearchProvider(listOf(p1, p2)).search("测试", 5)
        assertTrue(outcome is SearchProvider.SearchOutcome.ParseFailed)
        val reason = (outcome as SearchProvider.SearchOutcome.ParseFailed).reason
        assertTrue(reason.contains("bing_cn"))
        assertTrue(reason.contains("duckduckgo"))
    }

    private fun fakeProvider(
        name: String,
        outcome: SearchProvider.SearchOutcome,
    ): SearchProvider = object : SearchProvider {
        override val name: String = name
        override suspend fun search(query: String, limit: Int): SearchProvider.SearchOutcome = outcome
    }
}
