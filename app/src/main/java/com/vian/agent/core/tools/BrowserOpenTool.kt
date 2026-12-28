package com.vian.agent.core.tools

import com.vian.agent.core.web.BrowserInput
import com.vian.agent.core.web.BrowserNavigator
import com.vian.agent.core.web.BrowserSession
import com.vian.agent.core.web.BrowserSessionHolder
import com.vian.agent.core.web.SearchEngine
import com.vian.agent.core.web.TabOwner
import com.vian.agent.core.web.UrlGuard
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * 让 Agent 打开一个新页面。
 *
 * **这是 `browser_read` / `browser_snapshot` / `browser_act` 的前置**：那些工具只能操作
 * 已经打开的页面，没有这一步，Agent 就只能等用户手工导航。
 *
 * 权限说明：走 `Auto`（免确认）。开页面不改数据、不提交表单，
 * URL 必须过 [UrlGuard]（允许 http/https 及局域网地址，拦截非 http(s) scheme 与云元数据地址）。
 * 支持 `new_tab = true` 新开 Agent 专属标签页，不覆盖用户当前正在看的标签页。
 *
 * **驾驶态不真加载**：开车时切页是危险动作，界面层会把 URL 记下来，
 * 停车后再打开。本工具照常返回成功，但如实说明"已排队，停车后打开"。
 */
class BrowserOpenTool(
    private val navigator: () -> BrowserNavigator?,
    private val isDriveRestricted: () -> Boolean = { false },
    /** 浏览器会话来源：用来判断页面是否已建好、获取当前搜索引擎与标签页。 */
    private val sessionProvider: () -> BrowserSession? = { BrowserSessionHolder.current() },
    /** 本机做不出浏览器时的原因（如镜像缺 WebView provider）。 */
    private val unavailableReason: () -> String? = { BrowserSessionHolder.unavailableReason.value },
    /** 等页面建好的上限。超时就如实报 loading，不假装已经能读。 */
    private val awaitSessionMs: Long = DEFAULT_AWAIT_SESSION_MS,
) : Tool {

    override val name: String = "browser_open"
    override val version: Int = 1
    override val category: String = "web"
    override val permission: ToolPermission = ToolPermission.Auto

    override val description: String =
        "在内置浏览器里打开一个网址。url 可以是完整 http/https 地址、域名（如 example.com）、" +
            "局域网地址（如 192.168.1.1:8080）；不是网址的文本会按当前搜索引擎（默认必应中国）搜索。" +
            "设 new_tab=true 可新建 Agent 标签页打开而不覆盖用户当前标签页。" +
            "打开后用 browser_read 读正文、用 browser_snapshot 看可交互元素、用 browser_act 操作页面。" +
            "行驶中不能切页，会先记下来、停车后自动打开。"

    override val inputSchema: JsonObject = buildJsonObject {
        put("type", "object")
        put("properties", buildJsonObject {
            put("url", buildJsonObject {
                put("type", "string")
                put("description", "要打开的网址、域名、局域网地址或搜索词，如 https://example.com、192.168.1.1")
            })
            put("new_tab", buildJsonObject {
                put("type", "boolean")
                put("description", "是否在新标签页打开（默认 false）。为 true 时保留用户当前标签页，创建 Agent 专属标签页并切换过去")
            })
        })
        putJsonArray("required") { add("url") }
    }

    override suspend fun execute(args: JsonObject): ToolResult {
        val raw = args.string("url")?.trim().orEmpty()
        if (raw.isEmpty()) return ToolResult.Error("缺少 url 参数")
        val newTab = args.bool("new_tab") ?: false

        // 显式非 http(s) scheme 直接交由 UrlGuard 拒绝，绝不悄悄当成搜索词放行
        if (hasDisallowedScheme(raw)) {
            val verdict = UrlGuard.check(raw)
            return ToolResult.Ok(
                buildJsonObject {
                    put("status", "rejected")
                    put("detail", if (!verdict.allowed) verdict.reason else "仅允许 http/https 协议")
                    put("url", raw)
                },
            )
        }

        val engine = sessionProvider()?.activeSearchEngine() ?: SearchEngine.DEFAULT
        val resolved = BrowserInput.resolve(raw, engine) ?: return ToolResult.Error("无法解析 url：$raw")
        if (!SearchEngine.isSearchUrl(resolved)) {
            val verdict = UrlGuard.check(resolved)
            if (!verdict.allowed) {
                return ToolResult.Ok(
                    buildJsonObject {
                        put("status", "rejected")
                        put("detail", verdict.reason)
                        put("url", resolved)
                    },
                )
            }
        }

        val driving = isDriveRestricted()
        val channel = navigator()

        // 停车态 + 请求新开标签页且没有注入导航通道、但会话已就绪时，直接经会话开 Agent 标签页
        if (channel == null) {
            val existing = sessionProvider()
            if (newTab && !driving && existing?.isAttached == true) {
                return try {
                    val tabId = existing.openTab(resolved, TabOwner.AGENT, activate = true)
                    if (tabId != null) {
                        ToolResult.Ok(
                            buildJsonObject {
                                put("status", "ok")
                                put("url", resolved)
                                put("foreground", true)
                                put("new_tab", true)
                                put("tab_id", tabId)
                            },
                        )
                    } else {
                        ToolResult.Ok(
                            buildJsonObject {
                                put("status", "unavailable")
                                put("detail", "无法创建新标签页（可能已达标签页上限）")
                                put("url", resolved)
                            },
                        )
                    }
                } catch (error: Throwable) {
                    ToolResult.Error("打开失败：${error.javaClass.simpleName}")
                }
            }
            return ToolResult.Ok(
                buildJsonObject {
                    put("status", "unavailable")
                    put("detail", "浏览器页不可用，无法打开新页面")
                    put("url", resolved)
                },
            )
        }

        return try {
            val opened = channel.open(resolved, foreground = !driving, newTab = newTab)
            if (!opened) {
                ToolResult.Ok(
                    buildJsonObject {
                        put("status", "unavailable")
                        put("detail", "浏览器页没有响应，未能打开新页面")
                        put("url", resolved)
                    },
                )
            } else if (driving) {
                // 驾驶态只排队，页面还没建：如实说明，不能让模型以为已经打开
                ToolResult.Ok(
                    buildJsonObject {
                        put("status", "queued")
                        put("url", resolved)
                        put("foreground", false)
                        if (newTab) put("new_tab", true)
                        put("detail", "行驶中已记录该网址，停车后自动打开")
                    },
                )
            } else if (!awaitSession()) {
                // 页面还没建好：先看是不是本机根本做不出浏览器——
                // 那种情况等再久也没用，要立刻如实说明，别让模型干等。
                val unsupported = unavailableReason()
                ToolResult.Ok(
                    buildJsonObject {
                        put("status", if (unsupported != null) "unavailable" else "loading")
                        put("url", resolved)
                        put(
                            "detail",
                            unsupported ?: "浏览器页还没就绪，稍后再用 browser_read 读",
                        )
                    },
                )
            } else {
                ToolResult.Ok(
                    buildJsonObject {
                        put("status", "ok")
                        put("url", resolved)
                        put("foreground", true)
                        if (newTab) put("new_tab", true)
                        sessionProvider()?.activeTabId()?.let { put("tab_id", it) }
                    },
                )
            }
        } catch (error: Throwable) {
            ToolResult.Error("打开失败：${error.javaClass.simpleName}")
        }
    }

    /**
     * 等浏览器页建好（WebView 已创建并登记会话）。
     *
     * **必须等**：开页是异步的——界面层切页 → 建 WebView → 登记会话，
     * 这一串发生在主线程的下一帧。不等就直接返回，模型紧接着调
     * `browser_read` 只会拿到 `no_session`，然后重复调用 `browser_open`
     * 触发工具循环保护。
     *
     * 页面已经在开着时立刻返回——会话已存在。
     */
    private suspend fun awaitSession(): Boolean {
        val deadline = System.currentTimeMillis() + awaitSessionMs
        while (System.currentTimeMillis() < deadline) {
            if (sessionProvider()?.isAttached == true) return true
            // 本机根本做不出浏览器：等再久也没用，立刻放弃
            if (unavailableReason() != null) return false
            kotlinx.coroutines.delay(POLL_INTERVAL_MS)
        }
        return sessionProvider()?.isAttached == true
    }

    private fun hasDisallowedScheme(raw: String): Boolean {
        val lower = raw.lowercase()
        if (lower.startsWith("http://") || lower.startsWith("https://")) return false
        if (lower.startsWith("javascript:") || lower.startsWith("data:") ||
            lower.startsWith("file:") || lower.startsWith("content:") ||
            lower.startsWith("blob:") || lower.startsWith("about:") ||
            lower.startsWith("chrome:")
        ) return true
        val schemeIdx = lower.indexOf("://")
        if (schemeIdx > 0) {
            val scheme = lower.substring(0, schemeIdx)
            return scheme.all { it.isLetterOrDigit() || it == '+' || it == '-' || it == '.' }
        }
        return false
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is kotlinx.serialization.json.JsonNull }?.contentOrNull

    private fun JsonObject.bool(key: String): Boolean? {
        val primitive = this[key] as? JsonPrimitive ?: return null
        if (primitive is kotlinx.serialization.json.JsonNull) return null
        return primitive.booleanOrNull ?: primitive.contentOrNull?.lowercase()?.toBooleanStrictOrNull()
    }

    private companion object {
        const val DEFAULT_AWAIT_SESSION_MS = 8_000L
        const val POLL_INTERVAL_MS = 150L
    }
}
