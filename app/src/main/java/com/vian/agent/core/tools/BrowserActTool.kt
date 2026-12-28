package com.vian.agent.core.tools

import com.vian.agent.core.web.AgentControlState
import com.vian.agent.core.web.BrowserScripts
import com.vian.agent.core.web.BrowserSession
import com.vian.agent.core.web.BrowserSessionHolder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * 操作当前浏览器页面：按 `@eN` 引用/选择器/文本点击、填写、选择下拉框、按键、滚动、等待、前进后退刷新。
 *
 * **按动作细分权限**：
 *
 * | 动作 | 权限 | 理由 |
 * |---|---|---|
 * | `scroll` / `wait` / `wait_text` / `wait_url` / `back` / `forward` / `reload` | Auto | 只读视口/导航动作，不修改远端业务数据 |
 * | `click` / `fill` / `select` / `press` | Ask | 可能触发提交、支付、下单或改变页面表单状态，必须人工确认 |
 *
 * **Ego 接管约束**：执行前先检查 [BrowserSession.controlState]；若为
 * [AgentControlState.USER_TAKEN_OVER]，立即拒执并返回 `user_taken_over`，
 * 绝不和用户抢页面控制权。执行期间调用 [BrowserSession.notifyAgentAction] 告知界面横幅，
 * 并在 `finally` 中安全清理。
 */
class BrowserActTool(
    private val sessionProvider: () -> BrowserSession? = { BrowserSessionHolder.current() },
) : Tool {

    override val name: String = "browser_act"
    override val version: Int = 2
    override val category: String = "web"
    override val permission: ToolPermission = ToolPermission.Ask

    override val description: String =
        "操作内置浏览器当前打开的页面。推荐先用 browser_snapshot 获取 @e1/@e2 元素引用，再传入 ref 精准操作。" +
            "Auto 免确认动作：scroll（按 direction=up/down/left/right/top/bottom、selector 或 to_y 滚动）、" +
            "wait（等选择器出现）、wait_text（等文本出现）、wait_url（等 URL 包含子串）、back（后退）、forward（前进）、reload（刷新）。" +
            "Ask 需确认动作：click（按 ref/selector/text 点击）、fill（按 ref/selector/label 填写 text）、" +
            "select（按 ref/selector 选中下拉项 value）、press（发送按键 key 如 Enter/Tab/Escape）。" +
            "若返回 status=user_taken_over，说明用户已接管浏览器，必须立刻停止操作并等待用户指示。"

    override val inputSchema: JsonObject = buildJsonObject {
        put("type", "object")
        put("properties", buildJsonObject {
            put("action", buildJsonObject {
                put("type", "string")
                put("description", "click | fill | select | press | scroll | wait | wait_text | wait_url | back | forward | reload")
            })
            put("ref", buildJsonObject {
                put("type", "string")
                put("description", "来自 browser_snapshot 的元素引用，如 @e3 或 e3（优先于 selector/text）")
            })
            put("selector", buildJsonObject {
                put("type", "string")
                put("description", "CSS 选择器，如 button.submit、#search-input")
            })
            put("text", buildJsonObject {
                put("type", "string")
                put("description", "click 时为元素可见文本；fill 时为要填入的值；wait_text 时为等待出现的文本")
            })
            put("label", buildJsonObject {
                put("type", "string")
                put("description", "fill 时用于按字段名/占位符定位输入框，如 email、搜索")
            })
            put("value", buildJsonObject {
                put("type", "string")
                put("description", "select 时要选中的选项值或显示文本")
            })
            put("key", buildJsonObject {
                put("type", "string")
                put("description", "press 时发送的按键名，如 Enter、Tab、Escape、ArrowDown")
            })
            put("direction", buildJsonObject {
                put("type", "string")
                put("description", "scroll 方向：up | down | left | right | top | bottom")
            })
            put("amount", buildJsonObject {
                put("type", "integer")
                put("description", "scroll 按方向滚动的像素数，默认 600，范围 50-5000")
            })
            put("to_y", buildJsonObject {
                put("type", "integer")
                put("description", "scroll 时滚动到的绝对纵坐标（像素）")
            })
            put("url_contains", buildJsonObject {
                put("type", "string")
                put("description", "wait_url 时等待当前 URL 包含的子串")
            })
            put("timeout_ms", buildJsonObject {
                put("type", "integer")
                put("description", "wait / wait_text / wait_url 的超时毫秒数，默认 5000，上限 20000")
            })
        })
        putJsonArray("required") { add("action") }
    }

    override fun permissionFor(args: JsonObject): ToolPermission {
        // 只读与无害导航动作直接放行；会修改页面/表单状态的动作必须人工确认
        return when (args.string("action")?.trim()?.lowercase()) {
            "scroll", "wait", "wait_text", "wait_url", "back", "forward", "reload" -> ToolPermission.Auto
            else -> ToolPermission.Ask
        }
    }

    override suspend fun execute(args: JsonObject): ToolResult {
        val action = args.string("action")?.trim()?.lowercase().orEmpty()
        if (action.isEmpty()) return ToolResult.Error("缺少 action 参数")

        val session = sessionProvider()
            ?: return degrade("no_session", "浏览器页没有打开。先用 browser_open 打开一个网址，再操作页面")
        if (!session.isAttached) {
            return degrade("no_session", "浏览器页没有打开。先用 browser_open 打开一个网址，再操作页面")
        }

        // Ego 接管优先闸：用户接管控制权后立即让出，绝不执行任何动作
        if (session.controlState() == AgentControlState.USER_TAKEN_OVER) {
            return userTakenOverResult(session)
        }

        if (action !in SUPPORTED_ACTIONS) {
            return ToolResult.Error(
                "不支持的 action：$action（可用：click、fill、select、press、scroll、wait、wait_text、wait_url、back、forward、reload）",
            )
        }

        val actionLabel = describeAction(action, args)
        val urlBefore = session.currentUrl().orEmpty()

        return try {
            session.notifyAgentAction(actionLabel)
            when (action) {
                "click" -> actClick(session, args, urlBefore)
                "fill" -> actFill(session, args, urlBefore)
                "select" -> actSelect(session, args, urlBefore)
                "press" -> actPress(session, args, urlBefore)
                "scroll" -> actScroll(session, args, urlBefore)
                "wait" -> actWait(session, args, urlBefore)
                "wait_text" -> actWaitText(session, args, urlBefore)
                "wait_url" -> actWaitUrl(session, args, urlBefore)
                "back" -> actNav(session, "back", urlBefore) { session.goBack() }
                "forward" -> actNav(session, "forward", urlBefore) { session.goForward() }
                "reload" -> actNav(session, "reload", urlBefore) { session.reload() }
                else -> ToolResult.Error("不支持的 action：$action")
            }
        } finally {
            // 若执行途中用户点击了"立即接管"，切勿把 USER_TAKEN_OVER 清回 IDLE
            if (session.controlState() != AgentControlState.USER_TAKEN_OVER) {
                session.clearAgentAction()
            }
        }
    }

    private suspend fun actClick(session: BrowserSession, args: JsonObject, urlBefore: String): ToolResult {
        val ref = args.string("ref")?.trim()?.takeIf { it.isNotEmpty() }
        val selector = args.string("selector")?.trim()?.takeIf { it.isNotEmpty() }
        val text = args.string("text")?.trim()?.takeIf { it.isNotEmpty() }
        if (ref == null && selector == null && text == null) {
            return ToolResult.Error("click 需要 ref、selector 或 text 至少一个")
        }
        val outcome = session.evaluate(
            BrowserScripts.clickRef(ref, selector, text),
            JS_TIMEOUT_MS,
        )
        return actOutcome(session, outcome, "点击", urlBefore)
    }

    private suspend fun actFill(session: BrowserSession, args: JsonObject, urlBefore: String): ToolResult {
        val value = args.string("text")
            ?: return ToolResult.Error("fill 需要 text 参数作为要填入的值")
        val ref = args.string("ref")?.trim()?.takeIf { it.isNotEmpty() }
        val selector = args.string("selector")?.trim()?.takeIf { it.isNotEmpty() }
        val label = args.string("label")?.trim()?.takeIf { it.isNotEmpty() }
        if (ref == null && selector == null && label == null) {
            return ToolResult.Error("fill 需要 ref、selector 或 label 至少一个")
        }
        val outcome = session.evaluate(
            BrowserScripts.fillRef(ref, selector, value, label),
            JS_TIMEOUT_MS,
        )
        return actOutcome(session, outcome, "填写", urlBefore)
    }

    private suspend fun actSelect(session: BrowserSession, args: JsonObject, urlBefore: String): ToolResult {
        val ref = args.string("ref")?.trim()?.takeIf { it.isNotEmpty() }
        val selector = args.string("selector")?.trim()?.takeIf { it.isNotEmpty() }
        if (ref == null && selector == null) {
            return ToolResult.Error("select 需要 ref 或 selector 至少一个")
        }
        val value = args.string("value") ?: args.string("text")
        if (value.isNullOrBlank()) {
            return ToolResult.Error("select 需要 value 参数指定要选中的选项")
        }
        val outcome = session.evaluate(
            BrowserScripts.selectOption(ref, selector, value),
            JS_TIMEOUT_MS,
        )
        return actOutcome(session, outcome, "选择", urlBefore)
    }

    private suspend fun actPress(session: BrowserSession, args: JsonObject, urlBefore: String): ToolResult {
        val key = args.string("key")?.trim().orEmpty()
        if (key.isEmpty()) return ToolResult.Error("press 需要 key 参数（如 Enter、Tab、Escape）")
        val ref = args.string("ref")?.trim()?.takeIf { it.isNotEmpty() }
        val selector = args.string("selector")?.trim()?.takeIf { it.isNotEmpty() }
        val outcome = session.evaluate(
            BrowserScripts.pressKey(key, ref, selector),
            JS_TIMEOUT_MS,
        )
        return actOutcome(session, outcome, "按键", urlBefore)
    }

    private suspend fun actScroll(session: BrowserSession, args: JsonObject, urlBefore: String): ToolResult {
        val direction = args.string("direction")?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        if (direction != null) {
            if (direction !in SCROLL_DIRECTIONS) {
                return ToolResult.Error("不支持的 direction：$direction（可用：up、down、left、right、top、bottom）")
            }
            val amount = (args.int("amount") ?: DEFAULT_SCROLL_AMOUNT).coerceIn(MIN_SCROLL_AMOUNT, MAX_SCROLL_AMOUNT)
            val outcome = session.evaluate(
                BrowserScripts.scrollDirection(direction, amount),
                JS_TIMEOUT_MS,
            )
            return actOutcome(session, outcome, "滚动", urlBefore)
        }
        val selector = args.string("selector")
        val toY = args.int("to_y")
        if (selector.isNullOrBlank() && toY == null) {
            return ToolResult.Error("scroll 需要 direction、selector 或 to_y 至少一个")
        }
        val outcome = session.evaluate(
            BrowserScripts.scroll(selector, toY),
            JS_TIMEOUT_MS,
        )
        return actOutcome(session, outcome, "滚动", urlBefore)
    }

    /**
     * 等选择器出现。
     *
     * **轮询在宿主做，不在脚本里 await**：注入的脚本不能长时间阻塞，
     * 否则 WebView 的事件循环被卡住，页面自身也动不了。
     */
    private suspend fun actWait(session: BrowserSession, args: JsonObject, urlBefore: String): ToolResult {
        val selector = args.string("selector")?.trim().orEmpty()
        if (selector.isEmpty()) return ToolResult.Error("wait 需要 selector 参数")
        val timeout = (args.int("timeout_ms") ?: DEFAULT_WAIT_MS).coerceIn(100, MAX_WAIT_MS)
        return pollUntilTrue(
            session = session,
            script = BrowserScripts.waitFor(selector),
            timeoutMs = timeout,
            urlBefore = urlBefore,
            timeoutDetail = "等待 $selector 超过 ${timeout}ms 仍未出现",
        )
    }

    private suspend fun actWaitText(session: BrowserSession, args: JsonObject, urlBefore: String): ToolResult {
        val text = args.string("text")?.trim().orEmpty()
        if (text.isEmpty()) return ToolResult.Error("wait_text 需要 text 参数")
        val timeout = (args.int("timeout_ms") ?: DEFAULT_WAIT_MS).coerceIn(100, MAX_WAIT_MS)
        return pollUntilTrue(
            session = session,
            script = BrowserScripts.waitForText(text),
            timeoutMs = timeout,
            urlBefore = urlBefore,
            timeoutDetail = "等待文本「$text」超过 ${timeout}ms 仍未出现",
        )
    }

    private suspend fun actWaitUrl(session: BrowserSession, args: JsonObject, urlBefore: String): ToolResult {
        val fragment = args.string("url_contains")?.trim().orEmpty()
        if (fragment.isEmpty()) return ToolResult.Error("wait_url 需要 url_contains 参数")
        val timeout = (args.int("timeout_ms") ?: DEFAULT_WAIT_MS).coerceIn(100, MAX_WAIT_MS)
        return pollUntilTrue(
            session = session,
            script = BrowserScripts.waitForUrlContains(fragment),
            timeoutMs = timeout,
            urlBefore = urlBefore,
            timeoutDetail = "等待 URL 包含「$fragment」超过 ${timeout}ms 仍未满足",
        )
    }

    private suspend fun pollUntilTrue(
        session: BrowserSession,
        script: String,
        timeoutMs: Int,
        urlBefore: String,
        timeoutDetail: String,
    ): ToolResult {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (true) {
            if (session.controlState() == AgentControlState.USER_TAKEN_OVER) {
                return userTakenOverResult(session)
            }
            when (val outcome = session.evaluate(script, JS_TIMEOUT_MS)) {
                is BrowserSession.JsOutcome.Failed -> return degrade("error", outcome.reason)
                is BrowserSession.JsOutcome.Ok -> if (BrowserScripts.parseWait(outcome.value)) {
                    val urlAfter = session.currentUrl().orEmpty()
                    val urlChanged = urlBefore != urlAfter && urlAfter.isNotEmpty()
                    val popupTabId = session.consumeRecentPopupTabId()
                    val dialog = session.lastJsDialogMessage()
                    return ToolResult.Ok(
                        buildJsonObject {
                            put("status", "ok")
                            put("found", true)
                            put("url", urlAfter)
                            put("url_changed", urlChanged)
                            popupTabId?.takeIf { it.isNotBlank() }?.let { put("new_tab_id", it) }
                            dialog?.takeIf { it.isNotBlank() }?.let { put("dialog", it) }
                        },
                    )
                }
            }
            if (System.currentTimeMillis() >= deadline) {
                return degrade("not_found", timeoutDetail)
            }
            kotlinx.coroutines.delay(POLL_INTERVAL_MS)
        }
    }

    private suspend fun actNav(
        session: BrowserSession,
        actionName: String,
        urlBefore: String,
        op: suspend () -> Boolean,
    ): ToolResult {
        val ok = op()
        if (!ok) {
            val detail = when (actionName) {
                "back" -> "当前标签页没有可后退的历史记录"
                "forward" -> "当前标签页没有可前进的历史记录"
                else -> "当前标签页无法刷新"
            }
            return degrade("unavailable", detail)
        }
        val urlAfter = session.currentUrl().orEmpty()
        val urlChanged = urlBefore != urlAfter && urlAfter.isNotEmpty()
        val popupTabId = session.consumeRecentPopupTabId()
        val dialog = session.lastJsDialogMessage()
        return ToolResult.Ok(
            buildJsonObject {
                put("status", "ok")
                put("action", actionName)
                put("url", urlAfter)
                put("url_changed", urlChanged)
                popupTabId?.takeIf { it.isNotBlank() }?.let { put("new_tab_id", it) }
                dialog?.takeIf { it.isNotBlank() }?.let { put("dialog", it) }
            },
        )
    }

    private fun actOutcome(
        session: BrowserSession,
        outcome: BrowserSession.JsOutcome,
        actionName: String,
        urlBefore: String,
    ): ToolResult = when (outcome) {
        is BrowserSession.JsOutcome.Failed -> degrade("error", outcome.reason)
        is BrowserSession.JsOutcome.Ok -> when (val parsed = BrowserScripts.parseAct(outcome.value)) {
            is BrowserScripts.ActResult.Ok -> {
                val urlAfter = session.currentUrl().orEmpty()
                val urlChanged = urlBefore != urlAfter && urlAfter.isNotEmpty()
                val popupTabId = session.consumeRecentPopupTabId()
                val dialog = session.lastJsDialogMessage()
                ToolResult.Ok(
                    buildJsonObject {
                        put("status", "ok")
                        put("action", actionName)
                        parsed.tag?.let { put("tag", it) }
                        parsed.label?.let { put("label", it) }
                        put("url", urlAfter)
                        put("url_changed", urlChanged)
                        popupTabId?.takeIf { it.isNotBlank() }?.let { put("new_tab_id", it) }
                        dialog?.takeIf { it.isNotBlank() }?.let { put("dialog", it) }
                    },
                )
            }

            is BrowserScripts.ActResult.NotFound -> degrade("not_found", parsed.reason)
            is BrowserScripts.ActResult.Failed -> degrade("error", parsed.reason)
        }
    }

    private fun userTakenOverResult(session: BrowserSession): ToolResult = ToolResult.Ok(
        buildJsonObject {
            put("status", "user_taken_over")
            put("url", session.currentUrl().orEmpty())
            put("detail", "用户已接管浏览器控制权。请立刻停止后续页面操作，向用户说明当前状态并等待用户指示或恢复协助。")
        },
    )

    private fun describeAction(action: String, args: JsonObject): String {
        val target = args.string("ref")?.takeIf { it.isNotBlank() }
            ?: args.string("text")?.takeIf { it.isNotBlank() }
            ?: args.string("label")?.takeIf { it.isNotBlank() }
            ?: args.string("selector")?.takeIf { it.isNotBlank() }
        return when (action) {
            "click" -> "点击 ${target ?: "页面元素"}"
            "fill" -> "填写 ${args.string("ref") ?: args.string("label") ?: args.string("selector") ?: "输入框"}"
            "select" -> "选择选项 ${args.string("value") ?: args.string("text") ?: ""}".trim()
            "press" -> "按下 ${args.string("key") ?: "按键"}"
            "scroll" -> "滚动页面"
            "wait" -> "等待元素 ${args.string("selector") ?: ""}".trim()
            "wait_text" -> "等待文本 ${args.string("text") ?: ""}".trim()
            "wait_url" -> "等待页面跳转"
            "back" -> "返回上一页"
            "forward" -> "前进下一页"
            "reload" -> "刷新页面"
            else -> action
        }.take(60)
    }

    private fun degrade(status: String, detail: String): ToolResult = ToolResult.Ok(
        buildJsonObject {
            put("status", status)
            put("detail", detail)
        },
    )

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is kotlinx.serialization.json.JsonNull }?.contentOrNull

    private fun JsonObject.int(key: String): Int? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()

    private companion object {
        val SUPPORTED_ACTIONS = setOf(
            "click", "fill", "select", "press",
            "scroll", "wait", "wait_text", "wait_url",
            "back", "forward", "reload",
        )
        val SCROLL_DIRECTIONS = setOf("up", "down", "left", "right", "top", "bottom")
        const val JS_TIMEOUT_MS = 10_000L
        const val DEFAULT_WAIT_MS = 5_000
        const val MAX_WAIT_MS = 20_000
        const val POLL_INTERVAL_MS = 300L
        const val DEFAULT_SCROLL_AMOUNT = 600
        const val MIN_SCROLL_AMOUNT = 50
        const val MAX_SCROLL_AMOUNT = 5_000
    }
}
