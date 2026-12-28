package com.vian.agent.core.tools

import com.vian.agent.core.web.BrowserScripts
import com.vian.agent.core.web.BrowserSession
import com.vian.agent.core.web.BrowserSessionHolder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * 抓取当前页面紧凑的交互元素树（`@e1`, `@e2`... 引用），灵感来自 agent-browser `snapshot -i`。
 *
 * **只读**（仅标记 `data-vian-ref` 供后续 `browser_act(ref="@eN")` 精准定位，不改动页面业务状态），
 * 因此 `permission = Auto`。同时附带当前 `tab_id` 与所有打开标签页摘要，便于 Agent 一次看清上下文。
 */
class BrowserSnapshotTool(
    private val sessionProvider: () -> BrowserSession? = { BrowserSessionHolder.current() },
) : Tool {

    override val name: String = "browser_snapshot"
    override val version: Int = 1
    override val category: String = "web"
    override val permission: ToolPermission = ToolPermission.Auto

    override val description: String =
        "抓取内置浏览器当前页面的可交互元素快照，返回带 @e1、@e2 引用的紧凑元素树、" +
            "当前 tab_id/url/title、节点数量以及所有打开标签页摘要。" +
            "在调用 browser_act 执行点击/填写/选择前，先调用本工具获取元素 @eN 引用，可大幅提升操作准确率。" +
            "页面未打开返回 no_session，加载中返回 loading。"

    override val inputSchema: JsonObject = buildJsonObject {
        put("type", "object")
        put("properties", buildJsonObject {
            put("interactive_only", buildJsonObject {
                put("type", "boolean")
                put("description", "是否仅返回可交互元素（链接、按钮、输入框等），默认 true")
            })
            put("viewport_only", buildJsonObject {
                put("type", "boolean")
                put("description", "是否仅返回当前视口内可见元素，默认 true")
            })
            put("include_urls", buildJsonObject {
                put("type", "boolean")
                put("description", "链接元素是否附带目标 href，默认 true")
            })
            put("selector", buildJsonObject {
                put("type", "string")
                put("description", "可选，限定只扫描该 CSS 选择器对应的子树")
            })
            put("max_nodes", buildJsonObject {
                put("type", "integer")
                put("description", "最多返回的元素节点数，默认 120，范围 10-300")
            })
        })
    }

    override suspend fun execute(args: JsonObject): ToolResult {
        val session = sessionProvider()
            ?: return ToolResult.Ok(
                buildJsonObject {
                    put("status", "no_session")
                    put("detail", "浏览器页没有打开。先用 browser_open 打开一个网址，再获取页面快照")
                    put("tree", "")
                    put("node_count", 0)
                },
            )
        if (!session.isAttached) {
            return ToolResult.Ok(
                buildJsonObject {
                    put("status", "no_session")
                    put("detail", "浏览器页没有打开。先用 browser_open 打开一个网址，再获取页面快照")
                    put("tree", "")
                    put("node_count", 0)
                },
            )
        }

        val interactiveOnly = args.bool("interactive_only") ?: true
        val viewportOnly = args.bool("viewport_only") ?: true
        val includeUrls = args.bool("include_urls") ?: true
        val rootSelector = args.string("selector")?.trim()?.takeIf { it.isNotEmpty() }
        val maxNodes = (args.int("max_nodes") ?: DEFAULT_MAX_NODES).coerceIn(MIN_MAX_NODES, MAX_MAX_NODES)

        val script = BrowserScripts.snapshot(
            interactiveOnly = interactiveOnly,
            viewportOnly = viewportOnly,
            includeUrls = includeUrls,
            rootSelector = rootSelector,
            maxNodes = maxNodes,
        )

        var lastDetail = "页面尚未渲染出内容"
        var attempt = 0
        while (attempt < SNAPSHOT_RETRIES) {
            attempt++
            if (session.isLoading) {
                lastDetail = "页面还在加载，稍后重试"
                kotlinx.coroutines.delay(RETRY_INTERVAL_MS)
                continue
            }
            val outcome = session.evaluate(script, JS_TIMEOUT_MS)
            if (outcome is BrowserSession.JsOutcome.Failed) {
                return ToolResult.Ok(
                    buildJsonObject {
                        put("status", "error")
                        session.activeTabId()?.let { put("tab_id", it) }
                        put("detail", outcome.reason)
                        put("tree", "")
                        put("node_count", 0)
                    },
                )
            }
            when (val parsed = BrowserScripts.parseSnapshot((outcome as BrowserSession.JsOutcome.Ok).value)) {
                is BrowserScripts.SnapshotResult.Failed -> return ToolResult.Ok(
                    buildJsonObject {
                        put("status", "error")
                        session.activeTabId()?.let { put("tab_id", it) }
                        put("detail", parsed.reason)
                        put("tree", "")
                        put("node_count", 0)
                    },
                )

                is BrowserScripts.SnapshotResult.Loading -> {
                    lastDetail = parsed.reason
                    kotlinx.coroutines.delay(RETRY_INTERVAL_MS)
                }

                is BrowserScripts.SnapshotResult.Ok -> return ToolResult.Ok(
                    buildJsonObject {
                        put("status", "ok")
                        session.activeTabId()?.let { put("tab_id", it) }
                        put("url", parsed.url)
                        put("title", parsed.title)
                        put("tree", parsed.tree)
                        put("node_count", parsed.nodeCount)
                        put("truncated", parsed.truncated)
                        putTabsSummary(session)
                    },
                )
            }
        }

        return ToolResult.Ok(
            buildJsonObject {
                put("status", "loading")
                session.activeTabId()?.let { put("tab_id", it) }
                put("url", session.currentUrl().orEmpty())
                put("detail", lastDetail)
                put("tree", "")
                put("node_count", 0)
                putTabsSummary(session)
            },
        )
    }

    private fun kotlinx.serialization.json.JsonObjectBuilder.putTabsSummary(session: BrowserSession) {
        putJsonArray("tabs") {
            session.listTabs().forEach { tab ->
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
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is kotlinx.serialization.json.JsonNull }?.contentOrNull

    private fun JsonObject.int(key: String): Int? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()

    private fun JsonObject.bool(key: String): Boolean? {
        val primitive = this[key] as? JsonPrimitive ?: return null
        if (primitive is kotlinx.serialization.json.JsonNull) return null
        return primitive.booleanOrNull ?: primitive.contentOrNull?.lowercase()?.toBooleanStrictOrNull()
    }

    private companion object {
        const val DEFAULT_MAX_NODES = 120
        const val MIN_MAX_NODES = 10
        const val MAX_MAX_NODES = 300
        const val JS_TIMEOUT_MS = 10_000L
        const val SNAPSHOT_RETRIES = 4
        const val RETRY_INTERVAL_MS = 300L
    }
}
