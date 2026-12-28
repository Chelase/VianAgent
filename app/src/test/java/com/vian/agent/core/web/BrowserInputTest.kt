package com.vian.agent.core.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 地址栏输入解析与搜索引擎枚举的纯逻辑测试。
 */
class BrowserInputTest {

    @Test
    fun explicitSchemesAreUsedAsIs() {
        assertEquals("https://example.com", BrowserInput.resolve("https://example.com"))
        assertEquals("http://example.com", BrowserInput.resolve("http://example.com"))
        assertEquals("http://192.168.1.1:8080", BrowserInput.resolve("http://192.168.1.1:8080"))
    }

    @Test
    fun nonHttpSchemesPassThroughForUrlGuardRejection() {
        assertEquals("file:///etc/passwd", BrowserInput.resolve("file:///etc/passwd"))
        assertEquals("javascript:alert(1)", BrowserInput.resolve("javascript:alert(1)"))
        assertEquals("ftp://example.com", BrowserInput.resolve("ftp://example.com"))
    }

    @Test
    fun localAndIpHostsGetHttpPrefix() {
        assertEquals("http://localhost", BrowserInput.resolve("localhost"))
        assertEquals("http://localhost:8080/api", BrowserInput.resolve("localhost:8080/api"))
        assertEquals("http://127.0.0.1", BrowserInput.resolve("127.0.0.1"))
        assertEquals("http://192.168.208.65:8080", BrowserInput.resolve("192.168.208.65:8080"))
        assertEquals("http://10.0.0.1/admin", BrowserInput.resolve("10.0.0.1/admin"))
        assertEquals("http://[::1]:3000", BrowserInput.resolve("[::1]:3000"))
        assertEquals("http://printer.local", BrowserInput.resolve("printer.local"))
        assertEquals("http://router.lan/status", BrowserInput.resolve("router.lan/status"))
        assertEquals("http://nas:8080", BrowserInput.resolve("nas:8080"))
    }

    @Test
    fun publicHostnameGetsHttpsPrefix() {
        assertEquals("https://example.com", BrowserInput.resolve("example.com"))
        assertEquals("https://www.example.com/path", BrowserInput.resolve("www.example.com/path"))
        assertEquals("https://bilibili.com", BrowserInput.resolve("bilibili.com"))
    }

    @Test
    fun naturalLanguageBecomesBingChinaSearchByDefault() {
        val resolved = BrowserInput.resolve("今天天气怎么样")!!
        assertEquals("https://cn.bing.com/search?q=", BrowserInput.SEARCH_PREFIX)
        assertTrue("默认应使用必应中国：$resolved", resolved.startsWith(BrowserInput.SEARCH_PREFIX))
        assertTrue("应编码查询词：$resolved", resolved.contains("%"))
        assertTrue(SearchEngine.isSearchUrl(resolved))
    }

    @Test
    fun supportsSwitchableSearchEngines() {
        val baidu = BrowserInput.resolve("新能源汽车", SearchEngine.BAIDU)!!
        assertTrue(baidu.startsWith("https://www.baidu.com/s?wd="))
        assertTrue(SearchEngine.isSearchUrl(baidu))

        val sogou = BrowserInput.resolve("车机导航", SearchEngine.SOGOU)!!
        assertTrue(sogou.startsWith("https://www.sogou.com/web?query="))

        val google = BrowserInput.resolve("android automotive", SearchEngine.GOOGLE)!!
        assertTrue(google.startsWith("https://www.google.com/search?q="))

        val ddg = BrowserInput.resolve("privacy browser", SearchEngine.DUCKDUCKGO)!!
        assertTrue(ddg.startsWith("https://duckduckgo.com/?q="))

        assertEquals(SearchEngine.BING_CN, SearchEngine.DEFAULT)
        assertEquals(SearchEngine.BAIDU, SearchEngine.fromId("baidu"))
        assertEquals(SearchEngine.BING_CN, SearchEngine.fromId("unknown_id"))
        assertEquals(SearchEngine.BING_CN, SearchEngine.fromId(null))
        assertFalse(SearchEngine.isSearchUrl("https://example.com"))
    }

    @Test
    fun queryWithSpacesAndNumbersAreSearched() {
        val query = BrowserInput.resolve("how to cook rice")!!
        assertTrue(query.startsWith(BrowserInput.SEARCH_PREFIX))

        val decimal = BrowserInput.resolve("3.14")!!
        assertTrue("纯小数应走搜索而非域名：$decimal", decimal.startsWith(BrowserInput.SEARCH_PREFIX))

        val time = BrowserInput.resolve("12:30")!!
        assertTrue("时间不应误判为 host:port：$time", time.startsWith(BrowserInput.SEARCH_PREFIX))
    }

    @Test
    fun blankInputIsRejected() {
        assertEquals(null, BrowserInput.resolve(""))
        assertEquals(null, BrowserInput.resolve("   "))
    }

    @Test
    fun hostDetectionRejectsSentencesAndTrailingDots() {
        assertFalse(BrowserInput.looksLikeHost("今天天气怎么样"))
        assertFalse(BrowserInput.looksLikeHost("what is the weather today"))
        assertFalse(BrowserInput.looksLikeHost("example.com."))
        assertFalse(BrowserInput.looksLikeHost(".com"))
        assertFalse(BrowserInput.looksLikeHost("3.14"))
        assertFalse(BrowserInput.isLocalOrIpHost("example.com"))
        assertFalse(BrowserInput.isLocalOrIpHost("12:30"))
    }

    @Test
    fun hostDetectionAcceptsRealAndLocalHosts() {
        assertTrue(BrowserInput.looksLikeHost("example.com"))
        assertTrue(BrowserInput.looksLikeHost("zh.wikipedia.org"))
        assertTrue(BrowserInput.looksLikeHost("developer.android.com"))
        assertTrue(BrowserInput.isLocalOrIpHost("localhost:8080"))
        assertTrue(BrowserInput.isLocalOrIpHost("192.168.1.1"))
        assertTrue(BrowserInput.isLocalOrIpHost("[::1]"))
        assertTrue(BrowserInput.isLocalOrIpHost("nas.local"))
    }
}
