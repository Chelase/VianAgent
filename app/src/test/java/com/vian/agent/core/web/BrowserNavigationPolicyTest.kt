package com.vian.agent.core.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 浏览器导航与反劫持策略测试。
 */
class BrowserNavigationPolicyTest {

    @Test
    fun userAgentsContainNoWebViewMarker() {
        assertFalse(BrowserNavigationPolicy.DESKTOP_USER_AGENT.contains("; wv)"))
        assertFalse(BrowserNavigationPolicy.MOBILE_USER_AGENT.contains("; wv)"))
        assertTrue(BrowserNavigationPolicy.DESKTOP_USER_AGENT.contains("Chrome/131"))
        assertTrue(BrowserNavigationPolicy.MOBILE_USER_AGENT.contains("Mobile"))
    }

    @Test
    fun allowsHttpHttpsAndAboutBlank() {
        assertEquals(
            BrowserNavigationPolicy.SchemeAction.ALLOW,
            BrowserNavigationPolicy.classifyNavigationUrl("https://www.baidu.com"),
        )
        assertEquals(
            BrowserNavigationPolicy.SchemeAction.ALLOW,
            BrowserNavigationPolicy.classifyNavigationUrl("http://192.168.1.10:8080/"),
        )
        assertEquals(
            BrowserNavigationPolicy.SchemeAction.ALLOW,
            BrowserNavigationPolicy.classifyNavigationUrl("about:blank"),
        )
    }

    @Test
    fun promptsForMailtoAndTel() {
        assertEquals(
            BrowserNavigationPolicy.SchemeAction.EXTERNAL_PROMPT,
            BrowserNavigationPolicy.classifyNavigationUrl("mailto:support@example.com"),
        )
        assertEquals(
            BrowserNavigationPolicy.SchemeAction.EXTERNAL_PROMPT,
            BrowserNavigationPolicy.classifyNavigationUrl("tel:10086"),
        )
    }

    @Test
    fun blocksAppDeeplinkAndUnknownSchemes() {
        listOf(
            "baiduboxapp://easybrowse?url=https://m.baidu.com",
            "zhihu://questions/12345",
            "bilibili://video/12345",
            "intent://scan/#Intent;scheme=zxing;end",
            "weixin://dl/business/?t=abc",
            "tbopen://m.taobao.com/tbopen/index.html",
            "alipays://platformapi/startapp",
            "sinaweibo://detail/123",
            "xhsdiscover://item/123",
            "snssdk1128://aweme/detail/123",
            "amapuri://route/plan/",
            "bdmap://map/direction",
            "tmall://page.tm/appLink",
            "market://details?id=com.example",
            "customscheme://open",
            "",
        ).forEach { url ->
            assertEquals(
                "应拦截唤端链接：$url",
                BrowserNavigationPolicy.SchemeAction.BLOCK_APP_DEEPLINK,
                BrowserNavigationPolicy.classifyNavigationUrl(url),
            )
        }
    }

    @Test
    fun blocksKnownAppHijackScriptsWithoutBlockingNormalResources() {
        assertTrue(BrowserNavigationPolicy.shouldBlockHijackResource("https://pss.bdstatic.com/static/openBox.js"))
        assertTrue(BrowserNavigationPolicy.shouldBlockHijackResource("https://s.bdstatic.com/openjs/invoke.js"))
        assertTrue(BrowserNavigationPolicy.shouldBlockHijackResource("https://cdn.example.com/callapp-lib.min.js"))
        assertTrue(BrowserNavigationPolicy.shouldBlockHijackResource("https://static.zhstatic.com/open-app-banner.js"))

        assertFalse(BrowserNavigationPolicy.shouldBlockHijackResource("https://www.baidu.com/s?wd=test"))
        assertFalse(BrowserNavigationPolicy.shouldBlockHijackResource("https://s1.hdslb.com/bfs/static/player/main.js"))
        assertFalse(BrowserNavigationPolicy.shouldBlockHijackResource("https://cn.bing.com/rp/core.js"))
    }

    @Test
    fun formatsDisplayHostCompactly() {
        assertEquals("baidu.com", BrowserNavigationPolicy.displayHost("https://www.baidu.com/s?wd=1"))
        assertEquals("cn.bing.com", BrowserNavigationPolicy.displayHost("https://cn.bing.com/search?q=car"))
        assertEquals("192.168.1.10:8080", BrowserNavigationPolicy.displayHost("http://192.168.1.10:8080/dashboard"))
        assertEquals("localhost:3000", BrowserNavigationPolicy.displayHost("http://localhost:3000/app"))
        assertEquals("example.com", BrowserNavigationPolicy.displayHost("http://example.com:80/test"))
        assertEquals("example.com", BrowserNavigationPolicy.displayHost("https://example.com:443/test"))
        assertEquals("", BrowserNavigationPolicy.displayHost("about:blank"))
        assertEquals("", BrowserNavigationPolicy.displayHost(""))
    }
}
