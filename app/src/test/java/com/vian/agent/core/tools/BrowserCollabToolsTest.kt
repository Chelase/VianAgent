package com.vian.agent.core.tools

import com.vian.agent.core.web.BrowserSession
import com.vian.agent.core.web.HandoffResult
import com.vian.agent.core.web.SearchEngine
import com.vian.agent.core.web.TabOwner
import com.vian.agent.core.web.TabSummary
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 协作浏览器新增工具（`browser_snapshot`、`browser_tabs`、`browser_handoff`）单元测试。
 */
class BrowserCollabToolsTest {

    private class FakeCollabSession(
        override val isAttached: Boolean = true,
        override val isLoading: Boolean = false,
        private val evalOutcome: BrowserSession.JsOutcome = BrowserSession.JsOutcome.Ok(
            """{"status":"ok","url":"https://cn.bing.com","title":"必应","tree":"@e1 [input type=\"text\"] placeholder=\"搜索\"\n@e2 [button] \"搜索\"","nodeCount":2,"truncated":false}""",
        ),
        initialTabs: List<TabSummary> = listOf(
            TabSummary("user-1", "百度", "https://www.baidu.com", active = true, owner = TabOwner.USER, isLoading = false),
            TabSummary("agent-2", "必应", "https://cn.bing.com", active = false, owner = TabOwner.AGENT, isLoading = false),
        ),
        private val handoffOutcome: HandoffResult = HandoffResult.Completed("已扫码登录"),
        private val engine: SearchEngine = SearchEngine.BING_CN,
    ) : BrowserSession {
        val tabs = initialTabs.toMutableList()
        val scripts = mutableListOf<String>()
        val closedCalls = mutableListOf<Pair<String, Boolean>>()
        var lastHandoffReason: String? = null
        var lastHandoffTimeoutMs: Long? = null
        var urlAfterHandoff: String? = null
        var titleAfterHandoff: String? = null

        override fun currentUrl(): String? = tabs.firstOrNull { it.active }?.url
        override fun currentTitle(): String? = tabs.firstOrNull { it.active }?.title
        override fun activeTabId(): String? = tabs.firstOrNull { it.active }?.id
        override fun listTabs(): List<TabSummary> = tabs.toList()
        override fun activeSearchEngine(): SearchEngine = engine

        override suspend fun evaluate(script: String, timeoutMillis: Long): BrowserSession.JsOutcome {
            scripts += script
            return evalOutcome
        }

        override suspend fun openTab(url: String, owner: TabOwner, activate: Boolean): String {
            val id = "agent-${tabs.size + 1}"
            if (activate) {
                for (i in tabs.indices) tabs[i] = tabs[i].copy(active = false)
            }
            tabs += TabSummary(id, if (url.isEmpty()) "新标签页" else url, url, active = activate, owner = owner, isLoading = false)
            return id
        }

        override suspend fun switchTab(tabId: String): Boolean {
            if (tabs.none { it.id == tabId }) return false
            for (i in tabs.indices) {
                tabs[i] = tabs[i].copy(active = tabs[i].id == tabId)
            }
            return true
        }

        override suspend fun closeTab(tabId: String, allowClosingUserTab: Boolean): Boolean {
            closedCalls += tabId to allowClosingUserTab
            val target = tabs.firstOrNull { it.id == tabId } ?: return false
            if (target.owner == TabOwner.USER && !allowClosingUserTab) return false
            tabs.remove(target)
            if (target.active && tabs.isNotEmpty()) {
                tabs[0] = tabs[0].copy(active = true)
            }
            return true
        }

        override suspend fun requestHandoff(reason: String, timeoutMs: Long): HandoffResult {
            lastHandoffReason = reason
            lastHandoffTimeoutMs = timeoutMs
            val activeIndex = tabs.indexOfFirst { it.active }
            if (activeIndex >= 0 && (urlAfterHandoff != null || titleAfterHandoff != null)) {
                val cur = tabs[activeIndex]
                tabs[activeIndex] = cur.copy(
                    url = urlAfterHandoff ?: cur.url,
                    title = titleAfterHandoff ?: cur.title,
                )
            }
            return handoffOutcome
        }
    }

    // ------------------------------------------------------------ browser_snapshot

    @Test
    fun snapshotReturnsInteractiveTreeAndTabsSummary() = runTest {
        val session = FakeCollabSession()
        val tool = BrowserSnapshotTool { session }
        assertEquals(ToolPermission.Auto, tool.permission)

        val result = tool.execute(
            buildJsonObject {
                put("interactive_only", true)
                put("viewport_only", false)
                put("selector", "#main")
            },
        )
        val fields = (result as ToolResult.Ok).fields
        assertEquals("ok", fields["status"]?.jsonPrimitive?.content)
        assertEquals("user-1", fields["tab_id"]?.jsonPrimitive?.content)
        assertEquals("https://cn.bing.com", fields["url"]?.jsonPrimitive?.content)
        assertEquals("必应", fields["title"]?.jsonPrimitive?.content)
        assertEquals(2, fields["node_count"]?.jsonPrimitive?.content?.toInt())
        assertEquals(false, fields["truncated"]?.jsonPrimitive?.content?.toBoolean())
        assertTrue(fields["tree"]?.jsonPrimitive?.content?.contains("@e1") == true)

        val tabsArray = fields["tabs"]!!.jsonArray
        assertEquals(2, tabsArray.size)
        assertEquals("user", tabsArray[0].jsonObject["owner"]?.jsonPrimitive?.content)
        assertEquals("agent", tabsArray[1].jsonObject["owner"]?.jsonPrimitive?.content)
        assertTrue(session.scripts.single().contains("#main"))
    }

    @Test
    fun snapshotDegradesOnNoSessionLoadingAndError() = runTest {
        val noSession = BrowserSnapshotTool { null }.execute(buildJsonObject { })
        assertEquals("no_session", (noSession as ToolResult.Ok).fields["status"]?.jsonPrimitive?.content)

        val loading = BrowserSnapshotTool { FakeCollabSession(isLoading = true) }.execute(buildJsonObject { })
        assertEquals("loading", (loading as ToolResult.Ok).fields["status"]?.jsonPrimitive?.content)

        val failed = BrowserSnapshotTool {
            FakeCollabSession(evalOutcome = BrowserSession.JsOutcome.Failed("WebView 已销毁"))
        }.execute(buildJsonObject { })
        assertEquals("error", (failed as ToolResult.Ok).fields["status"]?.jsonPrimitive?.content)
        assertEquals("WebView 已销毁", failed.fields["detail"]?.jsonPrimitive?.content)
    }

    // ------------------------------------------------------------ browser_tabs

    @Test
    fun tabsListReturnsAllTabsWithMetadata() = runTest {
        val session = FakeCollabSession()
        val result = BrowserTabsTool { session }.execute(buildJsonObject { put("action", "list") })
        val fields = (result as ToolResult.Ok).fields
        assertEquals("ok", fields["status"]?.jsonPrimitive?.content)
        assertEquals("user-1", fields["active_tab_id"]?.jsonPrimitive?.content)
        assertEquals(2, fields["count"]?.jsonPrimitive?.content?.toInt())
        val first = fields["tabs"]!!.jsonArray[0].jsonObject
        assertEquals("user-1", first["id"]?.jsonPrimitive?.content)
        assertEquals("user", first["owner"]?.jsonPrimitive?.content)
        assertEquals(true, first["active"]?.jsonPrimitive?.content?.toBoolean())
    }

    @Test
    fun tabsNewCreatesAgentTabWithUrlGuardAndSearchResolution() = runTest {
        val session = FakeCollabSession()
        val tool = BrowserTabsTool { session }

        // 合法局域网地址应补 http:// 并新建 Agent 标签页
        val lan = tool.execute(buildJsonObject {
            put("action", "new")
            put("url", "192.168.1.5:8080")
        })
        val lanFields = (lan as ToolResult.Ok).fields
        assertEquals("ok", lanFields["status"]?.jsonPrimitive?.content)
        assertEquals("http://192.168.1.5:8080", lanFields["url"]?.jsonPrimitive?.content)
        assertEquals("agent", lanFields["owner"]?.jsonPrimitive?.content)

        // 云元数据地址必须被拒绝
        val blocked = tool.execute(buildJsonObject {
            put("action", "new")
            put("url", "http://169.254.169.254/latest/meta-data/")
        })
        assertEquals("rejected", (blocked as ToolResult.Ok).fields["status"]?.jsonPrimitive?.content)
    }

    @Test
    fun tabsSwitchChangesActiveTabAndHandlesMissingId() = runTest {
        val session = FakeCollabSession()
        val tool = BrowserTabsTool { session }

        val ok = tool.execute(buildJsonObject {
            put("action", "switch")
            put("tab_id", "agent-2")
        })
        val okFields = (ok as ToolResult.Ok).fields
        assertEquals("ok", okFields["status"]?.jsonPrimitive?.content)
        assertEquals("https://cn.bing.com", okFields["url"]?.jsonPrimitive?.content)

        val missing = tool.execute(buildJsonObject {
            put("action", "switch")
            put("tab_id", "unknown")
        })
        assertEquals("not_found", (missing as ToolResult.Ok).fields["status"]?.jsonPrimitive?.content)
    }

    @Test
    fun tabsCloseProtectsUserTabUnlessForceConfirmed() = runTest {
        val session = FakeCollabSession()
        val tool = BrowserTabsTool { session }

        // 1. 直接关闭 Agent 标签页：Auto 放行
        assertEquals(
            ToolPermission.Auto,
            tool.permissionFor(buildJsonObject {
                put("action", "close")
                put("tab_id", "agent-2")
            }),
        )
        val closeAgent = tool.execute(buildJsonObject {
            put("action", "close")
            put("tab_id", "agent-2")
        })
        assertEquals("ok", (closeAgent as ToolResult.Ok).fields["status"]?.jsonPrimitive?.content)
        assertEquals("agent-2", closeAgent.fields["closed_tab_id"]?.jsonPrimitive?.content)

        // 2. 不带 force 关闭 USER 标签页：Ego 规则拒绝返回 protected，不调用 closeTab
        val closeUserProtected = tool.execute(buildJsonObject {
            put("action", "close")
            put("tab_id", "user-1")
        })
        val protectedFields = (closeUserProtected as ToolResult.Ok).fields
        assertEquals("protected", protectedFields["status"]?.jsonPrimitive?.content)
        assertTrue(session.closedCalls.none { it.first == "user-1" })

        // 3. 带 force=true 关闭 USER 标签页：权限升级为 Ask（无确认器时 fail-closed）
        val forceArgs = buildJsonObject {
            put("action", "close")
            put("tab_id", "user-1")
            put("force", true)
        }
        assertEquals(ToolPermission.Ask, tool.permissionFor(forceArgs))
        val unconfirmedSystem = ToolSystem(confirmer = null).apply { register(tool) }
        val rejected = unconfirmedSystem.execute("browser_tabs", forceArgs)
        assertTrue(rejected is ToolResult.Rejected)
        assertEquals(RejectionReason.ApprovalUnavailable, (rejected as ToolResult.Rejected).reason)

        // 4. 经用户明确确认后，force=true 允许关闭 USER 标签页
        val confirmedSystem = ToolSystem(confirmer = ToolConfirmer { _, _ -> true }).apply { register(tool) }
        val closed = confirmedSystem.execute("browser_tabs", forceArgs)
        assertEquals("ok", (closed as ToolResult.Ok).fields["status"]?.jsonPrimitive?.content)
        assertTrue(session.closedCalls.any { it == ("user-1" to true) })
    }

    // ------------------------------------------------------------ browser_handoff

    @Test
    fun handoffCompletesAndReturnsUpdatedPageState() = runTest {
        val session = FakeCollabSession(handoffOutcome = HandoffResult.Completed("已登录")).apply {
            urlAfterHandoff = "https://www.baidu.com/home"
            titleAfterHandoff = "已登录主页"
        }
        val tool = BrowserHandoffTool { session }
        assertEquals(ToolPermission.Auto, tool.permission)

        val result = tool.execute(
            buildJsonObject {
                put("reason", "请扫码登录账号")
                put("timeout_sec", 90)
            },
        )
        val fields = (result as ToolResult.Ok).fields
        assertEquals("completed", fields["status"]?.jsonPrimitive?.content)
        assertEquals("https://www.baidu.com/home", fields["url"]?.jsonPrimitive?.content)
        assertEquals("已登录主页", fields["title"]?.jsonPrimitive?.content)
        assertEquals("已登录", fields["note"]?.jsonPrimitive?.content)
        assertEquals("请扫码登录账号", session.lastHandoffReason)
        assertEquals(90_000L, session.lastHandoffTimeoutMs)
    }

    @Test
    fun handoffClampsTimeoutAndMapsCancelledTimeoutUnavailableNoSession() = runTest {
        // 超时下界夹紧到 15s，上界夹紧到 300s
        val cancelSession = FakeCollabSession(handoffOutcome = HandoffResult.Cancelled("用户取消"))
        val cancelled = BrowserHandoffTool { cancelSession }.execute(
            buildJsonObject {
                put("reason", "请验证")
                put("timeout_sec", 5)
            },
        )
        assertEquals("cancelled", (cancelled as ToolResult.Ok).fields["status"]?.jsonPrimitive?.content)
        assertEquals(15_000L, cancelSession.lastHandoffTimeoutMs)

        val timeoutSession = FakeCollabSession(handoffOutcome = HandoffResult.TimedOut("超时未确认"))
        val timedOut = BrowserHandoffTool { timeoutSession }.execute(
            buildJsonObject {
                put("reason", "请验证")
                put("timeout_sec", 999)
            },
        )
        assertEquals("timeout", (timedOut as ToolResult.Ok).fields["status"]?.jsonPrimitive?.content)
        assertEquals(300_000L, timeoutSession.lastHandoffTimeoutMs)

        val unavailableSession = FakeCollabSession(handoffOutcome = HandoffResult.Unavailable("不支持接管"))
        val unavailable = BrowserHandoffTool { unavailableSession }.execute(
            buildJsonObject { put("reason", "请登录") },
        )
        assertEquals("unavailable", (unavailable as ToolResult.Ok).fields["status"]?.jsonPrimitive?.content)

        val noSession = BrowserHandoffTool { null }.execute(buildJsonObject { put("reason", "请登录") })
        assertEquals("no_session", (noSession as ToolResult.Ok).fields["status"]?.jsonPrimitive?.content)

        val missingReason = BrowserHandoffTool { cancelSession }.execute(buildJsonObject { })
        assertTrue(missingReason is ToolResult.Error)
        assertFalse(missingReason is ToolResult.Ok)
    }
}
