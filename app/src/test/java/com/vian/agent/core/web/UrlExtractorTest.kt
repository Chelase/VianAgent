package com.vian.agent.core.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 聊天里的链接抽取测试：与 [UrlGuard] 策略一致，提取合法 http/https（含局域网）并过滤云元数据。
 */
class UrlExtractorTest {

    @Test
    fun extractsPlainHttpsLink() {
        val links = UrlExtractor.extract("详见 https://example.com 这个页面")
        assertEquals(1, links.size)
        assertEquals("https://example.com", links[0].url)
    }

    @Test
    fun extractsMultipleHttpAndHttpsLinks() {
        val links = UrlExtractor.extract("甲 https://a.com 与 乙 http://b.org/x")
        assertEquals(2, links.size)
        assertEquals("https://a.com", links[0].url)
        assertEquals("http://b.org/x", links[1].url)
    }

    @Test
    fun extractsLanAndLocalhostLinks() {
        val links = UrlExtractor.extract("面板地址 http://192.168.1.10:8080/status 或 http://localhost:3000。")
        assertEquals(2, links.size)
        assertEquals("http://192.168.1.10:8080/status", links[0].url)
        assertEquals("http://localhost:3000", links[1].url)
    }

    @Test
    fun excludesChinesePunctuationFromUrl() {
        val links = UrlExtractor.extract("参考 https://zh.wikipedia.org/wiki/车机。")
        assertEquals(1, links.size)
        assertTrue(links[0].url.endsWith("/车机"))
        assertTrue(!links[0].url.contains("。"))
    }

    @Test
    fun extractsLinkAdjacentToChineseText() {
        val links = UrlExtractor.extract("见http://192.168.208.65/admin详情")
        assertEquals(1, links.size)
        assertEquals("http://192.168.208.65/admin详情", links[0].url)
    }

    @Test
    fun rejectsCloudMetadataLinks() {
        assertTrue(UrlExtractor.extract("http://169.254.169.254/latest/meta-data/").isEmpty())
        assertTrue(UrlExtractor.extract("https://169.254.170.2/v2/credentials").isEmpty())
        assertTrue(UrlExtractor.extract("http://metadata.google.internal/").isEmpty())
    }

    @Test
    fun ignoresNonHttpSchemes() {
        assertTrue(UrlExtractor.extract("file:///etc/passwd javascript:alert(1) ftp://example.com").isEmpty())
    }

    @Test
    fun extractsLinkWithPathAndQuery() {
        val links = UrlExtractor.extract("看 https://example.com/a/b?q=1&r=2 吧")
        assertEquals(1, links.size)
        assertTrue(links[0].url.startsWith("https://example.com/a/b"))
    }

    @Test
    fun reportsPositionsSoCallerCanSplitText() {
        val text = "看 https://example.com 结束"
        val link = UrlExtractor.extract(text).single()
        assertEquals("看 ", text.substring(0, link.start))
        assertEquals(" 结束", text.substring(link.end))
    }

    @Test
    fun handlesNoLinks() {
        assertTrue(UrlExtractor.extract("没有链接的普通回答").isEmpty())
        assertTrue(UrlExtractor.extract("").isEmpty())
    }
}
