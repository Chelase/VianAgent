package com.vian.agent.core.tools

import com.vian.agent.core.web.BrowserSession
import com.vian.agent.core.web.BrowserSessionHolder
import com.vian.agent.core.web.HandoffResult
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * 人工接管协作工具（灵感来自 Ego Browser `task.handOff()`）。
 *
 * 当 Agent 在浏览过程中遇到登录、扫码、验证码、双因素认证或支付等敏感/人机验证步骤时，
 * 绝不向用户索要密码，而是调用本工具在浏览器顶部弹出清晰的人工接管横幅，
 * 等待用户亲手完成并点击「我已完成，交回 Agent」后，沿用已登录的浏览器会话无缝继续。
 */
class BrowserHandoffTool(
    private val sessionProvider: () -> BrowserSession? = { BrowserSessionHolder.current() },
) : Tool {

    override val name: String = "browser_handoff"
    override val version: Int = 1
    override val category: String = "web"
    override val permission: ToolPermission = ToolPermission.Auto

    override val description: String =
        "在遇到账号登录、扫码、验证码（CAPTCHA）、2FA 或支付等需用户亲手完成的步骤时，" +
            "请求用户接管当前浏览器页面。切勿直接向用户索要密码或验证码。" +
            "浏览器顶部会展示清晰指引横幅，等待用户点击「我已完成」或「取消」，" +
            "完成后返回 completed 与更新后的 url/title，Agent 可沿用该登录态无缝继续。"

    override val inputSchema: JsonObject = buildJsonObject {
        put("type", "object")
        put("properties", buildJsonObject {
            put("reason", buildJsonObject {
                put("type", "string")
                put("description", "给用户的简明操作指引，如「请扫码登录账号」「请完成滑动验证码」「请确认支付」")
            })
            put("timeout_sec", buildJsonObject {
                put("type", "integer")
                put("description", "等待用户完成的超时秒数，默认 120，范围 15-300")
            })
        })
        putJsonArray("required") { add("reason") }
    }

    override suspend fun execute(args: JsonObject): ToolResult {
        val reason = args.string("reason")?.trim().orEmpty()
        if (reason.isEmpty()) return ToolResult.Error("缺少 reason 参数")

        val session = sessionProvider()
            ?: return ToolResult.Ok(
                buildJsonObject {
                    put("status", "no_session")
                    put("detail", "浏览器页没有打开，无法移交给用户操作。先用 browser_open 打开页面")
                },
            )
        if (!session.isAttached) {
            return ToolResult.Ok(
                buildJsonObject {
                    put("status", "no_session")
                    put("detail", "浏览器页没有打开，无法移交给用户操作。先用 browser_open 打开页面")
                },
            )
        }

        val timeoutSec = (args.int("timeout_sec") ?: DEFAULT_TIMEOUT_SEC)
            .coerceIn(MIN_TIMEOUT_SEC, MAX_TIMEOUT_SEC)
        val timeoutMs = timeoutSec * 1_000L

        return when (val outcome = session.requestHandoff(reason, timeoutMs)) {
            is HandoffResult.Completed -> ToolResult.Ok(
                buildJsonObject {
                    put("status", "completed")
                    session.activeTabId()?.let { put("tab_id", it) }
                    put("url", session.currentUrl().orEmpty())
                    put("title", session.currentTitle().orEmpty())
                    if (outcome.note.isNotBlank()) put("note", outcome.note)
                },
            )

            is HandoffResult.Cancelled -> ToolResult.Ok(
                buildJsonObject {
                    put("status", "cancelled")
                    session.activeTabId()?.let { put("tab_id", it) }
                    put("url", session.currentUrl().orEmpty())
                    put("title", session.currentTitle().orEmpty())
                    put("detail", outcome.reason)
                },
            )

            is HandoffResult.TimedOut -> ToolResult.Ok(
                buildJsonObject {
                    put("status", "timeout")
                    session.activeTabId()?.let { put("tab_id", it) }
                    put("url", session.currentUrl().orEmpty())
                    put("title", session.currentTitle().orEmpty())
                    put("detail", outcome.reason)
                },
            )

            is HandoffResult.Unavailable -> ToolResult.Ok(
                buildJsonObject {
                    put("status", "unavailable")
                    session.activeTabId()?.let { put("tab_id", it) }
                    put("url", session.currentUrl().orEmpty())
                    put("title", session.currentTitle().orEmpty())
                    put("detail", outcome.reason)
                },
            )
        }
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is kotlinx.serialization.json.JsonNull }?.contentOrNull

    private fun JsonObject.int(key: String): Int? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()

    private companion object {
        const val DEFAULT_TIMEOUT_SEC = 120
        const val MIN_TIMEOUT_SEC = 15
        const val MAX_TIMEOUT_SEC = 300
    }
}
