package com.vian.agent.core.tools

import com.vian.agent.core.web.BrowserInput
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
 * 浏览器多标签页管理工具（Ego 协作规则：区分用户标签页与 Agent 标签页）。
 *
 * - `list` / `new` / `switch`：走 `Auto`（免确认）；`new` 创建的是 `TabOwner.AGENT` 标签页。
 * - `close`：默认走 `Auto`，但**受 Ego 规则保护**——若目标标签页归属 `USER` 且未传 `force = true`，
 *   直接返回 `status = "protected"` 拒绝关闭，保护用户正在浏览的页面；
 *   若传入 `force = true`，权限升级为 `Ask`，必须经用户明确确认后才允许关闭用户标签页。
 */
class BrowserTabsTool(
    private val sessionProvider: () -> BrowserSession? = { BrowserSessionHolder.current() },
) : Tool {

    override val name: String = "browser_tabs"
    override val version: Int = 1
    override val category: String = "web"
    override val permission: ToolPermission = ToolPermission.Auto

    override val description: String =
        "管理内置浏览器的多标签页。action 取值：list（列出所有标签页及其 id/title/url/active/owner/loading）、" +
            "new（新建 Agent 标签页，可选 url 与 activate）、switch（按 tab_id 切换活动标签页）、" +
            "close（按 tab_id 关闭标签页）。" +
            "注意：用户打开的标签页（owner=user）受保护，默认禁止关闭（会返回 protected）；" +
            "仅在用户明确要求关闭其标签页时才可带 force=true 发起确认。"

    override val inputSchema: JsonObject = buildJsonObject {
        put("type", "object")
        put("properties", buildJsonObject {
            put("action", buildJsonObject {
                put("type", "string")
                put("description", "list | new | switch | close")
            })
            put("tab_id", buildJsonObject {
                put("type", "string")
                put("description", "switch 或 close 时的目标标签页 ID")
            })
            put("url", buildJsonObject {
                put("type", "string")
                put("description", "new 时可选的初始网址或搜索词；省略则打开起始页")
            })
            put("activate", buildJsonObject {
                put("type", "boolean")
                put("description", "new 时是否立即切换到新建的标签页，默认 true")
            })
            put("force", buildJsonObject {
                put("type", "boolean")
                put("description", "close 时是否请求关闭用户归属的标签页（默认 false；为 true 时触发人工确认）")
            })
        })
        putJsonArray("required") { add("action") }
    }

    override fun permissionFor(args: JsonObject): ToolPermission {
        val action = args.string("action")?.trim()?.lowercase()
        val force = args.bool("force") ?: false
        return when (action) {
            "list", "new", "switch" -> ToolPermission.Auto
            "close" -> if (force) ToolPermission.Ask else ToolPermission.Auto
            else -> ToolPermission.Ask
        }
    }

    override suspend fun execute(args: JsonObject): ToolResult {
        val action = args.string("action")?.trim()?.lowercase().orEmpty()
        if (action.isEmpty()) return ToolResult.Error("缺少 action 参数")

        val session = sessionProvider()
            ?: return degrade("no_session", "浏览器页没有打开。先用 browser_open 打开一个网址")
        if (!session.isAttached) {
            return degrade("no_session", "浏览器页没有打开。先用 browser_open 打开一个网址")
        }

        return when (action) {
            "list" -> handleList(session)
            "new" -> handleNew(session, args)
            "switch" -> handleSwitch(session, args)
            "close" -> handleClose(session, args)
            else -> ToolResult.Error("不支持的 action：$action（可用：list、new、switch、close）")
        }
    }

    private fun handleList(session: BrowserSession): ToolResult {
        val tabs = session.listTabs()
        return ToolResult.Ok(
            buildJsonObject {
                put("status", "ok")
                session.activeTabId()?.let { put("active_tab_id", it) }
                put("count", tabs.size)
                putJsonArray("tabs") {
                    tabs.forEach { tab ->
                        add(
                            buildJsonObject {
                                put("id", tab.id)
                                put("title", tab.title)
                                put("url", tab.url)
                                put("active", tab.active)
                                put("owner", tab.owner.name.lowercase())
                                put("loading", tab.isLoading)
                                if (tab.incognito) put("incognito", true)
                            },
                        )
                    }
                }
            },
        )
    }

    private suspend fun handleNew(session: BrowserSession, args: JsonObject): ToolResult {
        val rawUrl = args.string("url")?.trim().orEmpty()
        val activate = args.bool("activate") ?: true
        val resolved = if (rawUrl.isEmpty()) {
            ""
        } else {
            if (hasDisallowedScheme(rawUrl)) {
                val verdict = UrlGuard.check(rawUrl)
                return ToolResult.Ok(
                    buildJsonObject {
                        put("status", "rejected")
                        put("url", rawUrl)
                        put("detail", if (!verdict.allowed) verdict.reason else "仅允许 http/https 协议")
                    },
                )
            }
            val engine = session.activeSearchEngine()
            val candidate = BrowserInput.resolve(rawUrl, engine)
                ?: return ToolResult.Error("无法解析 url：$rawUrl")
            if (!SearchEngine.isSearchUrl(candidate)) {
                val verdict = UrlGuard.check(candidate)
                if (!verdict.allowed) {
                    return ToolResult.Ok(
                        buildJsonObject {
                            put("status", "rejected")
                            put("url", candidate)
                            put("detail", verdict.reason)
                        },
                    )
                }
            }
            candidate
        }

        val tabId = session.openTab(resolved, TabOwner.AGENT, activate = activate)
            ?: return degrade("unavailable", "无法创建新标签页（可能已达到标签页上限）")

        return ToolResult.Ok(
            buildJsonObject {
                put("status", "ok")
                put("tab_id", tabId)
                put("url", resolved)
                put("owner", TabOwner.AGENT.name.lowercase())
                put("active", activate)
            },
        )
    }

    private suspend fun handleSwitch(session: BrowserSession, args: JsonObject): ToolResult {
        val tabId = args.string("tab_id")?.trim().orEmpty()
        if (tabId.isEmpty()) return ToolResult.Error("switch 需要 tab_id 参数")
        val ok = session.switchTab(tabId)
        if (!ok) {
            return ToolResult.Ok(
                buildJsonObject {
                    put("status", "not_found")
                    put("tab_id", tabId)
                    put("detail", "未找到标签页：$tabId")
                },
            )
        }
        return ToolResult.Ok(
            buildJsonObject {
                put("status", "ok")
                put("tab_id", tabId)
                put("url", session.currentUrl().orEmpty())
                put("title", session.currentTitle().orEmpty())
            },
        )
    }

    private suspend fun handleClose(session: BrowserSession, args: JsonObject): ToolResult {
        val tabId = args.string("tab_id")?.trim().orEmpty()
        if (tabId.isEmpty()) return ToolResult.Error("close 需要 tab_id 参数")
        val force = args.bool("force") ?: false

        val target = session.listTabs().firstOrNull { it.id == tabId }
        if (target != null && target.owner == TabOwner.USER && !force) {
            return ToolResult.Ok(
                buildJsonObject {
                    put("status", "protected")
                    put("tab_id", tabId)
                    put("owner", "user")
                    put("detail", "该标签页归用户所有，受保护不可自动关闭。除非用户明确要求，否则请保留；确需关闭请传入 force=true 触发确认。")
                },
            )
        }

        val closed = session.closeTab(tabId, allowClosingUserTab = force)
        if (!closed) {
            return ToolResult.Ok(
                buildJsonObject {
                    put("status", "not_found")
                    put("tab_id", tabId)
                    put("detail", "未能关闭标签页：$tabId（标签页不存在或不允许关闭）")
                },
            )
        }
        return ToolResult.Ok(
            buildJsonObject {
                put("status", "ok")
                put("closed_tab_id", tabId)
                session.activeTabId()?.let { put("active_tab_id", it) }
            },
        )
    }

    private fun degrade(status: String, detail: String): ToolResult = ToolResult.Ok(
        buildJsonObject {
            put("status", status)
            put("detail", detail)
        },
    )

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
}
