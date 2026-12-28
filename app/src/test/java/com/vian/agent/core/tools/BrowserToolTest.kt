package com.vian.agent.core.tools

import com.vian.agent.core.web.AgentControlState
import com.vian.agent.core.web.BrowserSession
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 浏览器读写与操作工具的行为契约。
 *
 * 重点验证：
 * - **降级**：页面没开、还在加载时给结构化状态，不返回空内容冒充成功；
 * - **权限分级**：只读与导航动作放行，改状态的 click/fill/select/press 走人工确认；
 * - **Ego 接管**：用户接管后立即拒执返回 `user_taken_over`；
 * - **操作回执**：带回 `url`、`url_changed`、`new_tab_id`、`dialog` 及操作横幅通知生命周期。
 */
class BrowserToolTest {

    /** 假会话：可配置返回内容、导航结果、Ego 状态与弹窗/对话框回执。 */
    private class FakeSession(
        private val response: String = """{"status":"ok","url":"https://a.com","title":"T","content":"正文"}""",
        override val isAttached: Boolean = true,
        override val isLoading: Boolean = false,
        private var currentTab: String? = "tab-1",
        private val knownTabs: Set<String> = setOf("tab-1", "tab-2"),
        private var url: String = "https://a.com",
        private var state: AgentControlState = AgentControlState.IDLE,
        private val urlAfterEvaluate: String? = null,
        private val popupTabId: String? = null,
        private val dialogMessage: String? = null,
        private val canBack: Boolean = true,
        private val canForward: Boolean = true,
        private val canReload: Boolean = true,
    ) : BrowserSession {
        val scripts = mutableListOf<String>()
        val switchedTabs = mutableListOf<String>()
        val notifiedLabels = mutableListOf<String>()
        var clearedCount = 0
        var backCalled = 0
        var forwardCalled = 0
        var reloadCalled = 0
        private var popupConsumed = false

        override fun currentUrl(): String? = url
        override fun currentTitle(): String? = "T"
        override fun activeTabId(): String? = currentTab
        override fun controlState(): AgentControlState = state

        override suspend fun switchTab(tabId: String): Boolean {
            if (tabId !in knownTabs) return false
            switchedTabs += tabId
            currentTab = tabId
            return true
        }

        override suspend fun goBack(): Boolean {
            backCalled++
            if (!canBack) return false
            url = "https://a.com/prev"
            return true
        }

        override suspend fun goForward(): Boolean {
            forwardCalled++
            if (!canForward) return false
            url = "https://a.com/next"
            return true
        }

        override suspend fun reload(): Boolean {
            reloadCalled++
            return canReload
        }

        override fun notifyAgentAction(label: String) {
            notifiedLabels += label
        }

        override fun clearAgentAction() {
            clearedCount++
        }

        override fun consumeRecentPopupTabId(): String? {
            if (popupConsumed) return null
            popupConsumed = true
            return popupTabId
        }

        override fun lastJsDialogMessage(): String? = dialogMessage

        override suspend fun evaluate(script: String, timeoutMillis: Long): BrowserSession.JsOutcome {
            scripts += script
            urlAfterEvaluate?.let { url = it }
            return BrowserSession.JsOutcome.Ok(response)
        }
    }

    private fun args(vararg pairs: Pair<String, String>): kotlinx.serialization.json.JsonObject =
        buildJsonObject { pairs.forEach { (k, v) -> put(k, v) } }

    // ------------------------------------------------------------ browser_read

    @Test
    fun readReturnsPageContentAndTabIdWhenSessionIsOpen() = runTest {
        val session = FakeSession()
        val result = BrowserReadTool { session }.execute(args())
        val fields = (result as ToolResult.Ok).fields
        assertEquals("ok", fields["status"]?.jsonPrimitive?.content)
        assertEquals("tab-1", fields["tab_id"]?.jsonPrimitive?.content)
        assertEquals("正文", fields["content"]?.jsonPrimitive?.content)
        assertEquals("https://a.com", fields["url"]?.jsonPrimitive?.content)
        assertEquals(false, fields["truncated"]?.jsonPrimitive?.content?.toBoolean())
    }

    @Test
    fun readHonorsMaxCharsAndClampsMinimum() = runTest {
        val longBody = "甲".repeat(1_500)
        val session = FakeSession("""{"status":"ok","url":"https://a.com","title":"长文","content":"$longBody"}""")

        val custom = BrowserReadTool { session }.execute(buildJsonObject { put("max_chars", 700) })
        val customFields = (custom as ToolResult.Ok).fields
        assertEquals(700, customFields["content"]?.jsonPrimitive?.content?.length)
        assertEquals(true, customFields["truncated"]?.jsonPrimitive?.content?.toBoolean())

        // 低于 500 应被夹紧到 500
        val clamped = BrowserReadTool { session }.execute(buildJsonObject { put("max_chars", 10) })
        val clampedFields = (clamped as ToolResult.Ok).fields
        assertEquals(500, clampedFields["content"]?.jsonPrimitive?.content?.length)
        assertEquals(true, clampedFields["truncated"]?.jsonPrimitive?.content?.toBoolean())
    }

    @Test
    fun readSwitchesTabWhenTabIdDiffersFromActive() = runTest {
        val session = FakeSession(currentTab = "tab-1", knownTabs = setOf("tab-1", "tab-2"))
        val result = BrowserReadTool { session }.execute(args("tab_id" to "tab-2"))
        val fields = (result as ToolResult.Ok).fields
        assertEquals("ok", fields["status"]?.jsonPrimitive?.content)
        assertEquals("tab-2", fields["tab_id"]?.jsonPrimitive?.content)
        assertEquals(listOf("tab-2"), session.switchedTabs)
    }

    @Test
    fun readReportsTabNotFoundWhenRequestedTabMissing() = runTest {
        val session = FakeSession(currentTab = "tab-1", knownTabs = setOf("tab-1"))
        val result = BrowserReadTool { session }.execute(args("tab_id" to "tab-missing"))
        val fields = (result as ToolResult.Ok).fields
        assertEquals("tab_not_found", fields["status"]?.jsonPrimitive?.content)
        assertTrue(session.scripts.isEmpty())
    }

    @Test
    fun readDegradesWhenNoSessionIsOpen() = runTest {
        val result = BrowserReadTool { null }.execute(args())
        val fields = (result as ToolResult.Ok).fields
        assertEquals("no_session", fields["status"]?.jsonPrimitive?.content)
        assertTrue(fields["detail"]?.jsonPrimitive?.content?.isNotBlank() == true)
    }

    @Test
    fun readReportsLoadingInsteadOfEmptyContent() = runTest {
        val session = FakeSession(isLoading = true)
        val result = BrowserReadTool { session }.execute(args())
        val fields = (result as ToolResult.Ok).fields
        assertEquals("loading", fields["status"]?.jsonPrimitive?.content)
        assertEquals("", fields["content"]?.jsonPrimitive?.content)
    }

    @Test
    fun readSurfacesScriptFailureDetail() = runTest {
        val failing = object : BrowserSession {
            override val isAttached = true
            override val isLoading = false
            override fun currentUrl(): String? = null
            override fun currentTitle(): String? = null
            override suspend fun evaluate(script: String, timeoutMillis: Long) =
                BrowserSession.JsOutcome.Failed("脚本执行超时")
        }
        val result = BrowserReadTool { failing }.execute(args())
        val fields = (result as ToolResult.Ok).fields
        assertEquals("error", fields["status"]?.jsonPrimitive?.content)
        assertEquals("脚本执行超时", fields["detail"]?.jsonPrimitive?.content)
    }

    // ------------------------------------------------------------ browser_act 权限

    @Test
    fun readOnlyAndNavigationActionsAreAutoPermission() {
        val tool = BrowserActTool()
        listOf("scroll", "wait", "wait_text", "wait_url", "back", "forward", "reload").forEach { action ->
            assertEquals("action=$action 应为 Auto", ToolPermission.Auto, tool.permissionFor(args("action" to action)))
        }
    }

    @Test
    fun mutatingActionsRequireConfirmation() {
        val tool = BrowserActTool()
        listOf("click", "fill", "select", "press", "delete").forEach { action ->
            assertEquals("action=$action 应为 Ask", ToolPermission.Ask, tool.permissionFor(args("action" to action)))
        }
    }

    // ------------------------------------------------------------ browser_act 行为

    @Test
    fun refusesExecutionWhenUserHasTakenOver() = runTest {
        val session = FakeSession(state = AgentControlState.USER_TAKEN_OVER)
        val result = BrowserActTool { session }.execute(args("action" to "scroll", "direction" to "down"))
        val fields = (result as ToolResult.Ok).fields
        assertEquals("user_taken_over", fields["status"]?.jsonPrimitive?.content)
        assertTrue("用户接管时不能执行脚本", session.scripts.isEmpty())
        assertTrue("用户接管时不应发操作横幅通知", session.notifiedLabels.isEmpty())
    }

    @Test
    fun unknownActionIsRejectedWithAvailableList() = runTest {
        val session = FakeSession()
        val result = BrowserActTool { session }.execute(args("action" to "delete"))
        assertTrue(result is ToolResult.Error)
        val cause = (result as ToolResult.Error).cause
        assertTrue(cause.contains("scroll"))
        assertTrue(cause.contains("select"))
        assertTrue(cause.contains("press"))
    }

    @Test
    fun clickRequiresRefSelectorOrText() = runTest {
        val session = FakeSession()
        val result = BrowserActTool { session }.execute(args("action" to "click"))
        assertTrue(result is ToolResult.Error)
    }

    @Test
    fun fillRequiresTextValue() = runTest {
        val session = FakeSession()
        val result = BrowserActTool { session }.execute(args("action" to "fill", "selector" to "#q"))
        assertTrue(result is ToolResult.Error)
    }

    @Test
    fun clickByRefAndTextNotifiesBannerAndReturnsReceipt() = runTest {
        val session = FakeSession(
            response = """{"status":"ok","tag":"BUTTON","label":"登录"}""",
            url = "https://a.com/login",
            urlAfterEvaluate = "https://a.com/home",
            popupTabId = "tab-popup-9",
            dialogMessage = "登录成功",
        )
        val result = BrowserActTool { session }.execute(args("action" to "click", "ref" to "@e3"))
        val fields = (result as ToolResult.Ok).fields
        assertEquals("ok", fields["status"]?.jsonPrimitive?.content)
        assertEquals("BUTTON", fields["tag"]?.jsonPrimitive?.content)
        assertEquals("https://a.com/home", fields["url"]?.jsonPrimitive?.content)
        assertEquals(true, fields["url_changed"]?.jsonPrimitive?.content?.toBoolean())
        assertEquals("tab-popup-9", fields["new_tab_id"]?.jsonPrimitive?.content)
        assertEquals("登录成功", fields["dialog"]?.jsonPrimitive?.content)
        assertEquals(1, session.notifiedLabels.size)
        assertEquals(1, session.clearedCount)
        assertTrue(session.scripts.single().contains("e3"))
    }

    @Test
    fun clickSendsScriptAndReportsSuccess() = runTest {
        val session = FakeSession("""{"status":"ok","tag":"BUTTON","label":"登录"}""")
        val result = BrowserActTool { session }.execute(args("action" to "click", "text" to "登录"))
        val fields = (result as ToolResult.Ok).fields
        assertEquals("ok", fields["status"]?.jsonPrimitive?.content)
        assertEquals("BUTTON", fields["tag"]?.jsonPrimitive?.content)
        assertTrue(session.scripts.single().contains("登录"))
    }

    @Test
    fun fillByRefSelectAndPressWork() = runTest {
        val session = FakeSession("""{"status":"ok","tag":"INPUT"}""")
        val tool = BrowserActTool { session }

        val fillRes = tool.execute(args("action" to "fill", "ref" to "@e1", "text" to "新能源"))
        assertEquals("ok", (fillRes as ToolResult.Ok).fields["status"]?.jsonPrimitive?.content)
        assertTrue(session.scripts[0].contains("e1"))
        assertTrue(session.scripts[0].contains("新能源"))

        val selectRes = tool.execute(args("action" to "select", "ref" to "@e4", "value" to "CN"))
        assertEquals("ok", (selectRes as ToolResult.Ok).fields["status"]?.jsonPrimitive?.content)
        assertTrue(session.scripts[1].contains("e4"))
        assertTrue(session.scripts[1].contains("CN"))

        val pressRes = tool.execute(args("action" to "press", "key" to "Enter", "ref" to "@e1"))
        assertEquals("ok", (pressRes as ToolResult.Ok).fields["status"]?.jsonPrimitive?.content)
        assertTrue(session.scripts[2].contains("Enter"))
        assertEquals(3, session.clearedCount)
    }

    @Test
    fun scrollByDirectionRunsScrollDirectionScript() = runTest {
        val session = FakeSession("""{"status":"ok"}""")
        val result = BrowserActTool { session }.execute(
            buildJsonObject {
                put("action", "scroll")
                put("direction", "down")
                put("amount", 400)
            },
        )
        assertEquals("ok", (result as ToolResult.Ok).fields["status"]?.jsonPrimitive?.content)
        assertTrue(session.scripts.single().contains("400"))
    }

    @Test
    fun backForwardReloadCallSessionNavigationMethods() = runTest {
        val session = FakeSession(url = "https://a.com/current", canBack = true, canForward = false, canReload = true)
        val tool = BrowserActTool { session }

        val backRes = tool.execute(args("action" to "back"))
        val backFields = (backRes as ToolResult.Ok).fields
        assertEquals("ok", backFields["status"]?.jsonPrimitive?.content)
        assertEquals("https://a.com/prev", backFields["url"]?.jsonPrimitive?.content)
        assertEquals(true, backFields["url_changed"]?.jsonPrimitive?.content?.toBoolean())
        assertEquals(1, session.backCalled)

        val fwdRes = tool.execute(args("action" to "forward"))
        assertEquals("unavailable", (fwdRes as ToolResult.Ok).fields["status"]?.jsonPrimitive?.content)
        assertEquals(1, session.forwardCalled)

        val reloadRes = tool.execute(args("action" to "reload"))
        val reloadFields = (reloadRes as ToolResult.Ok).fields
        assertEquals("ok", reloadFields["status"]?.jsonPrimitive?.content)
        assertFalse(reloadFields["url_changed"]?.jsonPrimitive?.content?.toBoolean() ?: true)
        assertEquals(1, session.reloadCalled)
    }

    @Test
    fun clickReportsNotFoundDistinctly() = runTest {
        val session = FakeSession("""{"status":"not_found"}""")
        val result = BrowserActTool { session }.execute(args("action" to "click", "text" to "不存在"))
        val fields = (result as ToolResult.Ok).fields
        assertEquals("not_found", fields["status"]?.jsonPrimitive?.content)
    }

    @Test
    fun actDegradesWhenNoSessionIsOpen() = runTest {
        val result = BrowserActTool { null }.execute(args("action" to "scroll", "to_y" to "100"))
        val fields = (result as ToolResult.Ok).fields
        assertEquals("no_session", fields["status"]?.jsonPrimitive?.content)
    }

    @Test
    fun waitReturnsAsSoonAsSelectorAppears() = runTest {
        var call = 0
        val session = object : BrowserSession {
            override val isAttached = true
            override val isLoading = false
            override fun currentUrl(): String? = "https://a.com"
            override fun currentTitle(): String? = null
            override suspend fun evaluate(script: String, timeoutMillis: Long): BrowserSession.JsOutcome {
                call++
                val body = if (call >= 3) {
                    """{"status":"ok","found":true}"""
                } else {
                    """{"status":"not_found","found":false}"""
                }
                return BrowserSession.JsOutcome.Ok(body)
            }
        }
        val result = BrowserActTool { session }.execute(
            args("action" to "wait", "selector" to "#done", "timeout_ms" to "5000"),
        )
        val fields = (result as ToolResult.Ok).fields
        assertEquals("ok", fields["status"]?.jsonPrimitive?.content)
        assertEquals(3, call)
    }

    @Test
    fun waitTextAndWaitUrlSucceedWhenMatched() = runTest {
        val session = FakeSession("""{"status":"ok","found":true}""")
        val tool = BrowserActTool { session }

        val textRes = tool.execute(args("action" to "wait_text", "text" to "加载完成"))
        assertEquals("ok", (textRes as ToolResult.Ok).fields["status"]?.jsonPrimitive?.content)
        assertTrue(session.scripts[0].contains("加载完成"))

        val urlRes = tool.execute(args("action" to "wait_url", "url_contains" to "/dashboard"))
        assertEquals("ok", (urlRes as ToolResult.Ok).fields["status"]?.jsonPrimitive?.content)
        assertTrue(session.scripts[1].contains("/dashboard"))
    }

    @Test
    fun waitTimesOutWithReadableReason() = runTest {
        val session = FakeSession("""{"status":"not_found","found":false}""")
        val result = BrowserActTool { session }.execute(
            args("action" to "wait", "selector" to "#never", "timeout_ms" to "200"),
        )
        val fields = (result as ToolResult.Ok).fields
        assertEquals("not_found", fields["status"]?.jsonPrimitive?.content)
        assertTrue(fields["detail"]?.jsonPrimitive?.content?.contains("#never") == true)
    }

    // ------------------------------------------------- 经 ToolSystem 的权限闸

    @Test
    fun clickIsRejectedWhenNoConfirmerIsInjected() = runTest {
        val session = FakeSession()
        val system = ToolSystem(confirmer = null)
        system.register(BrowserActTool { session })
        val result = system.execute(
            "browser_act",
            args("action" to "click", "text" to "登录"),
        )
        assertTrue(result is ToolResult.Rejected)
        assertEquals(
            RejectionReason.ApprovalUnavailable,
            (result as ToolResult.Rejected).reason,
        )
        assertTrue(session.scripts.isEmpty())
    }

    @Test
    fun fillIsRejectedWhenNoConfirmerIsInjected() = runTest {
        val session = FakeSession()
        val system = ToolSystem(confirmer = null)
        system.register(BrowserActTool { session })
        val result = system.execute(
            "browser_act",
            args("action" to "fill", "selector" to "#q", "text" to "x"),
        )
        assertTrue(result is ToolResult.Rejected)
        assertEquals(
            RejectionReason.ApprovalUnavailable,
            (result as ToolResult.Rejected).reason,
        )
        assertTrue(session.scripts.isEmpty())
    }

    @Test
    fun scrollAndReloadRunWithoutConfirmation() = runTest {
        val session = FakeSession("""{"status":"ok"}""")
        val system = ToolSystem(confirmer = null)
        system.register(BrowserActTool { session })

        val scrollRes = system.execute("browser_act", args("action" to "scroll", "to_y" to "100"))
        assertTrue(scrollRes is ToolResult.Ok)
        assertEquals(1, session.scripts.size)

        val reloadRes = system.execute("browser_act", args("action" to "reload"))
        assertTrue(reloadRes is ToolResult.Ok)
        assertEquals(1, session.reloadCalled)
    }

    @Test
    fun clickRunsAfterExplicitConfirmation() = runTest {
        val session = FakeSession("""{"status":"ok","tag":"BUTTON"}""")
        var confirmed = false
        val confirmer = ToolConfirmer { _, _ ->
            confirmed = true
            true
        }
        val system = ToolSystem(confirmer = confirmer)
        system.register(BrowserActTool { session })
        val result = system.execute(
            "browser_act",
            args("action" to "click", "text" to "登录"),
        )
        assertTrue(confirmed)
        assertTrue(result is ToolResult.Ok)
        assertEquals(1, session.scripts.size)
    }

    @Test
    fun readToolNeedsNoConfirmation() = runTest {
        val session = FakeSession()
        val system = ToolSystem(confirmer = null)
        system.register(BrowserReadTool { session })
        val result = system.execute("browser_read", args())
        assertTrue(result is ToolResult.Ok)
        assertEquals(1, session.scripts.size)
    }
}
