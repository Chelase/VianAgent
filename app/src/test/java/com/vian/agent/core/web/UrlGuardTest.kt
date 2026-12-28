package com.vian.agent.core.web

import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * URL 守卫测试：验证放行 http/https 与局域网/回环 IP，同时严守协议边界与云元数据禁区。
 */
class UrlGuardTest {

    @Test
    fun rejectsNonHttpSchemes() {
        listOf(
            "ftp://example.com",
            "file:///etc/passwd",
            "content://media/external/file/1",
            "javascript:alert(1)",
            "data:text/html,<h1>hi</h1>",
            "baiduboxapp://easybrowse?url=https://baidu.com",
            "intent://scan/#Intent;end",
            "zhihu://questions/123",
        ).forEach { url ->
            val verdict = UrlGuard.check(url)
            assertFalse("应拒绝 $url，实际 ${verdict.reason}", verdict.allowed)
            assertEquals(UrlGuard.Decision.UNSUPPORTED_SCHEME, verdict.decision)
        }
    }

    @Test
    fun allowsHttpAndHttpsForPublicAndLanAndLoopback() {
        listOf(
            "https://example.com",
            "http://example.com",
            "https://cn.bing.com/search?q=test",
            "http://localhost/",
            "http://localhost:8080/api",
            "https://localhost:8443/",
            "http://127.0.0.1/",
            "http://127.0.0.1:3000/dashboard",
            "http://192.168.1.1/",
            "http://192.168.208.65:8080/status",
            "http://10.0.0.1/",
            "http://172.16.0.1/",
            "http://172.31.255.254/",
            "http://printer.local/",
            "http://router.lan/",
            "http://[::1]:8080/",
            "https://8.8.8.8/",
            "https://zh.wikipedia.org/wiki/Android",
        ).forEach { url ->
            val verdict = UrlGuard.check(url)
            assertTrue("应放行 $url，实际 ${verdict.reason}", verdict.allowed)
        }
    }

    @Test
    fun rejectsCloudMetadataEndpoints() {
        listOf(
            "http://169.254.169.254/latest/meta-data/",
            "https://169.254.169.254/latest/meta-data/",
            "http://169.254.169.254./latest/meta-data/",
            "http://169.254.170.2/v2/credentials",
            "http://metadata.google.internal/computeMetadata/v1/",
            "https://metadata.google.internal/",
            "http://metadata.google.internal./",
            "http://[fd00:ec2::254]/latest/meta-data/",
            "http://[::ffff:169.254.169.254]/latest/meta-data/",
            "http://2852039166/latest/meta-data/",
            "http://0xa9fea9fe/latest/meta-data/",
        ).forEach { url ->
            val verdict = UrlGuard.check(url)
            assertFalse("应拒绝云元数据地址 $url", verdict.allowed)
            assertEquals(UrlGuard.Decision.CLOUD_METADATA, verdict.decision)
        }
    }

    @Test
    fun rejectsMalformedUrls() {
        listOf("", "   ", "not a url", "https://", "http://", "://example.com").forEach { url ->
            val verdict = UrlGuard.check(url)
            assertFalse("应拒绝 '$url'", verdict.allowed)
            assertEquals(UrlGuard.Decision.MALFORMED, verdict.decision)
        }
    }

    @Test
    fun rejectsOverlongUrlAbove4096Chars() {
        val within = "https://example.com/" + "a".repeat(3000)
        assertTrue("3020 字符 URL 应在 4096 上限内放行", UrlGuard.check(within).allowed)

        val over = "https://example.com/" + "a".repeat(4100)
        val verdict = UrlGuard.check(over)
        assertFalse("超 4096 字符 URL 应拒绝", verdict.allowed)
        assertEquals(UrlGuard.Decision.MALFORMED, verdict.decision)
    }

    @Test
    fun identifiesInsecureHttpAndLocalOrLan() {
        assertTrue(UrlGuard.isInsecureHttp("http://example.com"))
        assertTrue(UrlGuard.isInsecureHttp("HTTP://192.168.1.1"))
        assertFalse(UrlGuard.isInsecureHttp("https://example.com"))

        assertTrue(UrlGuard.isLocalOrLan("http://localhost:8080"))
        assertTrue(UrlGuard.isLocalOrLan("http://127.0.0.1/"))
        assertTrue(UrlGuard.isLocalOrLan("http://192.168.208.65:8080/"))
        assertTrue(UrlGuard.isLocalOrLan("http://10.0.0.5/"))
        assertTrue(UrlGuard.isLocalOrLan("http://172.16.0.1/"))
        assertTrue(UrlGuard.isLocalOrLan("http://printer.local/"))
        assertTrue(UrlGuard.isLocalOrLan("http://router.lan/"))
        assertTrue(UrlGuard.isLocalOrLan("http://[::1]:3000/"))
        assertFalse(UrlGuard.isLocalOrLan("https://cn.bing.com"))
        assertFalse(UrlGuard.isLocalOrLan("https://8.8.8.8"))
    }

    @Test
    fun dnsResolvingToCloudMetadataIsRejected() {
        val resolver: (String) -> List<InetAddress> = { listOf(InetAddress.getByName("169.254.169.254")) }
        val verdict = UrlGuard.checkWithDns("https://sneaky.example.com/", resolver)
        assertFalse("解析到云元数据地址应被拒", verdict.allowed)
        assertEquals(UrlGuard.Decision.CLOUD_METADATA, verdict.decision)
    }

    @Test
    fun dnsResolvingToPublicOrLanAddressIsAllowed() {
        val publicResolver: (String) -> List<InetAddress> = { listOf(InetAddress.getByName("93.184.216.34")) }
        assertTrue(UrlGuard.checkWithDns("https://example.com/", publicResolver).allowed)

        val lanResolver: (String) -> List<InetAddress> = { listOf(InetAddress.getByName("192.168.1.10")) }
        assertTrue(UrlGuard.checkWithDns("http://nas.local/", lanResolver).allowed)
    }

    @Test
    fun identifiesPublicAddressRanges() {
        assertFalse(UrlGuard.isPublicAddress(InetAddress.getByName("127.0.0.1")))
        assertFalse(UrlGuard.isPublicAddress(InetAddress.getByName("10.0.0.1")))
        assertFalse(UrlGuard.isPublicAddress(InetAddress.getByName("192.168.0.1")))
        assertFalse(UrlGuard.isPublicAddress(InetAddress.getByName("169.254.169.254")))
        assertFalse(UrlGuard.isPublicAddress(InetAddress.getByName("100.64.0.1")))
        assertFalse(UrlGuard.isPublicAddress(InetAddress.getByName("::1")))
        assertTrue(UrlGuard.isPublicAddress(InetAddress.getByName("8.8.8.8")))
        assertTrue(UrlGuard.isPublicAddress(InetAddress.getByName("93.184.216.34")))
    }

    @Test
    fun normalizesInternationalHostnames() {
        assertEquals("xn--fsqu00a.com", UrlGuard.normalizeHost("例子.com"))
    }
}
