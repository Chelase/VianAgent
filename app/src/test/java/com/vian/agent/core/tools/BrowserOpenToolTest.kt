package com.vian.agent.core.tools

import com.vian.agent.core.web.BrowserNavigator
import com.vian.agent.core.web.BrowserSession
import com.vian.agent.core.web.SearchEngine
import com.vian.agent.core.web.TabOwner
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `browser_open` 的行为契约。
 *
 * 重点守住五件事：
 * - **URL 策略**：放行 http/https 与局域网地址，拦住云元数据与非 http(s) scheme；
 * - **搜索引擎**：默认必应中国，且跟随当前会话选中的搜索引擎；
 * - **新标签页**：`new_tab=true` 透传给导航通道或直接新建 Agent 标签页；
 * - **驾驶态不切页**：只排队，停车后才真打开，且状态是 `queued` 不是 `ok`；
 * - **等页面建好 & 不吞异常**：异步等待会话就绪，通道缺失如实报 unavailable。
 */
class BrowserOpenToolTest {

    private data class OpenCall(val url: String, val foreground: Boolean, val newTab: Boolean)

    /** 记录调用参数的假通道（同时覆盖 2 参与 3 参入口）。 */
    private class FakeNavigator(
        private val result: Boolean = true,
    ) : BrowserNavigator {
        val calls = mutableListOf<OpenCall>()

        override suspend fun open(url: String, foreground: Boolean): Boolean {
            calls += OpenCall(url, foreground, newTab = false)
            return result
        }

        override suspend fun open(url: String, foreground: Boolean, newTab: Boolean): Boolean {
            calls += OpenCall(url, foreground, newTab)
            return result
        }
    }

    /** 假会话：模拟浏览器页已建好，可自定义搜索引擎与开新标签页记录。 */
    private class FakeSession(
        override val isAttached: Boolean = true,
        private val engine: SearchEngine = SearchEngine.DEFAULT,
        private val activeId: String? = "tab-1",
    ) : BrowserSession {
        override val isLoading: Boolean = false
        val openedTabs = mutableListOf<Triple<String, TabOwner, Boolean>>()

        override fun currentUrl(): String? = "https://example.com"
        override fun currentTitle(): String? = "T"
        override fun activeSearchEngine(): SearchEngine = engine
        override fun activeTabId(): String? = activeId

        override suspend fun openTab(url: String, owner: TabOwner, activate: Boolean): String {
            openedTabs += Triple(url, owner, activate)
            return "agent-tab-${openedTabs.size}"
        }

        override suspend fun evaluate(script: String, timeoutMillis: Long) =
            BrowserSession.JsOutcome.Ok("{}")
    }

    private fun args(url: String, newTab: Boolean? = null): kotlinx.serialization.json.JsonObject =
        buildJsonObject {
            put("url", url)
            if (newTab != null) put("new_tab", newTab)
        }

    @Test
    fun opensPublicHttpsUrlInForegroundWhenParked() = runTest {
        val navigator = FakeNavigator()
        val tool = BrowserOpenTool({ navigator }, { false }, { FakeSession() })
        val result = tool.execute(args("https://example.com/page"))
        val fields = (result as ToolResult.Ok).fields
        assertEquals("ok", fields["status"]?.jsonPrimitive?.content)
        assertEquals("https://example.com/page", fields["url"]?.jsonPrimitive?.content)
        assertEquals(true, fields["foreground"]?.jsonPrimitive?.content?.toBoolean())
        assertEquals("tab-1", fields["tab_id"]?.jsonPrimitive?.content)
        assertEquals(listOf(OpenCall("https://example.com/page", foreground = true, newTab = false)), navigator.calls)
    }

    @Test
    fun queuesInsteadOfOpeningInForegroundWhileDriving() = runTest {
        val navigator = FakeNavigator()
        val tool = BrowserOpenTool({ navigator }, { true }, { FakeSession() })
        val result = tool.execute(args("https://example.com"))
        val fields = (result as ToolResult.Ok).fields
        assertEquals("queued", fields["status"]?.jsonPrimitive?.content)
        assertEquals(listOf(OpenCall("https://example.com", foreground = false, newTab = false)), navigator.calls)
        assertTrue(
            "应说明停车后才打开：${fields["detail"]?.jsonPrimitive?.content}",
            fields["detail"]?.jsonPrimitive?.content?.contains("停车") == true,
        )
    }

    @Test
    fun addsHttpsToBareDomain() = runTest {
        val navigator = FakeNavigator()
        val tool = BrowserOpenTool({ navigator }, { false }, { FakeSession() })
        tool.execute(args("example.com"))
        assertEquals(listOf(OpenCall("https://example.com", foreground = true, newTab = false)), navigator.calls)
    }

    @Test
    fun treatsNonUrlTextAsSearchQueryUsingBingChinaDefault() = runTest {
        val navigator = FakeNavigator()
        val tool = BrowserOpenTool({ navigator }, { false }, { FakeSession() })
        tool.execute(args("今天天气怎么样"))
        val url = navigator.calls.single().url
        assertTrue("默认应使用必应中国搜索：$url", url.startsWith("https://cn.bing.com/search?q="))
    }

    @Test
    fun respectsActiveSearchEngineFromSession() = runTest {
        val navigator = FakeNavigator()
        val session = FakeSession(engine = SearchEngine.BAIDU)
        val tool = BrowserOpenTool({ navigator }, { false }, { session })
        tool.execute(args("车机导航"))
        val url = navigator.calls.single().url
        assertTrue("应跟随会话的百度搜索引擎：$url", url.startsWith("https://www.baidu.com/s?wd="))
    }

    @Test
    fun allowsPlainHttpUrl() = runTest {
        val navigator = FakeNavigator()
        val tool = BrowserOpenTool({ navigator }, { false }, { FakeSession() })
        val result = tool.execute(args("http://example.com"))
        val fields = (result as ToolResult.Ok).fields
        assertEquals("ok", fields["status"]?.jsonPrimitive?.content)
        assertEquals(listOf(OpenCall("http://example.com", foreground = true, newTab = false)), navigator.calls)
    }

    @Test
    fun allowsLanAndLoopbackAddresses() = runTest {
        val navigator = FakeNavigator()
        val tool = BrowserOpenTool({ navigator }, { false }, { FakeSession() })

        val lanResult = tool.execute(args("192.168.1.10:8080"))
        assertEquals("ok", (lanResult as ToolResult.Ok).fields["status"]?.jsonPrimitive?.content)
        assertEquals("http://192.168.1.10:8080", navigator.calls[0].url)

        val loopbackResult = tool.execute(args("http://127.0.0.1:8000/status"))
        assertEquals("ok", (loopbackResult as ToolResult.Ok).fields["status"]?.jsonPrimitive?.content)
        assertEquals("http://127.0.0.1:8000/status", navigator.calls[1].url)

        val localhostResult = tool.execute(args("localhost:3000"))
        assertEquals("ok", (localhostResult as ToolResult.Ok).fields["status"]?.jsonPrimitive?.content)
        assertEquals("http://localhost:3000", navigator.calls[2].url)
    }

    @Test
    fun rejectsCloudMetadataEndpoints() = runTest {
        val navigator = FakeNavigator()
        val tool = BrowserOpenTool({ navigator }, { false }, { FakeSession() })

        val aws = tool.execute(args("http://169.254.169.254/latest/meta-data/"))
        assertEquals("rejected", (aws as ToolResult.Ok).fields["status"]?.jsonPrimitive?.content)

        val gcp = tool.execute(args("http://metadata.google.internal/computeMetadata/v1/"))
        assertEquals("rejected", (gcp as ToolResult.Ok).fields["status"]?.jsonPrimitive?.content)

        assertTrue("云元数据地址绝不能放行", navigator.calls.isEmpty())
    }

    @Test
    fun rejectsNonHttpSchemes() = runTest {
        val navigator = FakeNavigator()
        val tool = BrowserOpenTool({ navigator }, { false }, { FakeSession() })

        val fileResult = tool.execute(args("file:///etc/hosts"))
        assertEquals("rejected", (fileResult as ToolResult.Ok).fields["status"]?.jsonPrimitive?.content)

        val jsResult = tool.execute(args("javascript:alert(1)"))
        assertEquals("rejected", (jsResult as ToolResult.Ok).fields["status"]?.jsonPrimitive?.content)

        val ftpResult = tool.execute(args("ftp://example.com/archive.zip"))
        assertEquals("rejected", (ftpResult as ToolResult.Ok).fields["status"]?.jsonPrimitive?.content)

        assertTrue("非 http/https 协议绝不能放行", navigator.calls.isEmpty())
    }

    @Test
    fun newTabForwardsFlagToNavigatorWithoutOverwritingUserTab() = runTest {
        val navigator = FakeNavigator()
        val session = FakeSession(activeId = "agent-tab-2")
        val tool = BrowserOpenTool({ navigator }, { false }, { session })
        val result = tool.execute(args("https://example.com/docs", newTab = true))
        val fields = (result as ToolResult.Ok).fields
        assertEquals("ok", fields["status"]?.jsonPrimitive?.content)
        assertEquals(true, fields["new_tab"]?.jsonPrimitive?.content?.toBoolean())
        assertEquals("agent-tab-2", fields["tab_id"]?.jsonPrimitive?.content)
        assertEquals(listOf(OpenCall("https://example.com/docs", foreground = true, newTab = true)), navigator.calls)
    }

    @Test
    fun newTabFallsBackToSessionOpenTabWhenNavigatorIsAbsent() = runTest {
        val session = FakeSession(isAttached = true)
        val tool = BrowserOpenTool({ null }, { false }, { session })
        val result = tool.execute(args("https://example.com/new", newTab = true))
        val fields = (result as ToolResult.Ok).fields
        assertEquals("ok", fields["status"]?.jsonPrimitive?.content)
        assertEquals("agent-tab-1", fields["tab_id"]?.jsonPrimitive?.content)
        assertEquals(true, fields["new_tab"]?.jsonPrimitive?.content?.toBoolean())
        assertEquals(listOf(Triple("https://example.com/new", TabOwner.AGENT, true)), session.openedTabs)
    }

    @Test
    fun reportsUnavailableWhenNoNavigatorIsInjected() = runTest {
        val tool = BrowserOpenTool({ null }, { false }, { FakeSession() })
        val result = tool.execute(args("https://example.com"))
        val fields = (result as ToolResult.Ok).fields
        assertEquals("unavailable", fields["status"]?.jsonPrimitive?.content)
    }

    @Test
    fun reportsUnavailableWhenNavigatorDeclines() = runTest {
        val navigator = FakeNavigator(result = false)
        val tool = BrowserOpenTool({ navigator }, { false }, { FakeSession() })
        val result = tool.execute(args("https://example.com"))
        assertEquals("unavailable", (result as ToolResult.Ok).fields["status"]?.jsonPrimitive?.content)
    }

    @Test
    fun missingUrlIsAnError() = runTest {
        val navigator = FakeNavigator()
        val tool = BrowserOpenTool({ navigator }, { false }, { FakeSession() })
        val result = tool.execute(buildJsonObject { })
        assertTrue(result is ToolResult.Error)
        assertTrue(navigator.calls.isEmpty())
    }

    @Test
    fun reportsLoadingWhenPageHasNotBeenCreatedYet() = runTest {
        val navigator = FakeNavigator()
        val tool = BrowserOpenTool(
            navigator = { navigator },
            isDriveRestricted = { false },
            sessionProvider = { null },
            awaitSessionMs = 200L,
        )
        val result = tool.execute(args("https://example.com"))
        val fields = (result as ToolResult.Ok).fields
        assertEquals("loading", fields["status"]?.jsonPrimitive?.content)
        assertEquals(listOf(OpenCall("https://example.com", foreground = true, newTab = false)), navigator.calls)
    }

    @Test
    fun reportsUnavailableWhenDeviceHasNoBrowserSupport() = runTest {
        val navigator = FakeNavigator()
        val tool = BrowserOpenTool(
            navigator = { navigator },
            isDriveRestricted = { false },
            sessionProvider = { null },
            unavailableReason = { "本机未安装 WebView" },
            awaitSessionMs = 60_000L,
        )
        val result = tool.execute(args("https://example.com"))
        val fields = (result as ToolResult.Ok).fields
        assertEquals("unavailable", fields["status"]?.jsonPrimitive?.content)
        assertEquals(
            "本机未安装 WebView",
            fields["detail"]?.jsonPrimitive?.content,
        )
    }

    @Test
    fun permissionIsAutoSoOpeningDoesNotNeedConfirmation() {
        assertEquals(
            ToolPermission.Auto,
            BrowserOpenTool({ null }, { false }).permission,
        )
    }
}
