package com.vian.agent.core.tools

import com.vian.agent.core.web.BrowserScripts
import com.vian.agent.core.web.BrowserSession
import com.vian.agent.core.web.BrowserSessionHolder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/**
 * 读当前（或指定标签页）浏览器页面的正文。
 *
 * **只读**，不点不填不提交，所以 `permission = Auto`。
 *
 * 页面没打开时返回结构化降级（`status = no_session`），不抛异常——
 * 模型据此知道"是没开浏览器"还是"页面确实是空的"，两者的下一步动作不同。
 */
class BrowserReadTool(
    private val sessionProvider: () -> BrowserSession? = { BrowserSessionHolder.current() },
) : Tool {

    override val name: String = "browser_read"
    override val version: Int = 1
    override val category: String = "web"
    override val permission: ToolPermission = ToolPermission.Auto

    override val description: String =
        "读取内置浏览器当前或指定标签页的正文，返回 tab_id、标题、URL、正文与是否截断。" +
            "只能读已经打开的页面——页面没开时先用 browser_open 打开它。" +
            "页面仍在加载时返回 loading 状态，不会返回空内容冒充成功。"

    override val inputSchema: JsonObject = buildJsonObject {
        put("type", "object")
        put("properties", buildJsonObject {
            put("max_chars", buildJsonObject {
                put("type", "integer")
                put("description", "最多返回多少字符，默认 8000，范围 500-20000")
            })
            put("tab_id", buildJsonObject {
                put("type", "string")
                put("description", "可选，要读取的标签页 ID（来自 browser_tabs / browser_snapshot）；省略则读当前活动标签页")
            })
        })
    }

    override suspend fun execute(args: JsonObject): ToolResult {
        val session = sessionProvider()
            ?: return ToolResult.Ok(
                buildJsonObject {
                    put("status", "no_session")
                    put("detail", "浏览器页没有打开。先用 browser_open 打开一个网址，再读它的正文")
                    put("content", "")
                },
            )
        if (!session.isAttached) {
            return ToolResult.Ok(
                buildJsonObject {
                    put("status", "no_session")
                    put("detail", "浏览器页没有打开。先用 browser_open 打开一个网址，再读它的正文")
                    put("content", "")
                },
            )
        }

        val maxChars = (args.int("max_chars") ?: DEFAULT_MAX_CHARS).coerceIn(MIN_MAX_CHARS, MAX_MAX_CHARS)
        val requestedTabId = args.string("tab_id")?.trim()?.takeIf { it.isNotEmpty() }
        if (requestedTabId != null && requestedTabId != session.activeTabId()) {
            if (!session.switchTab(requestedTabId)) {
                return ToolResult.Ok(
                    buildJsonObject {
                        put("status", "tab_not_found")
                        put("tab_id", requestedTabId)
                        put("detail", "未找到标签页：$requestedTabId，请先用 browser_tabs(action=\"list\") 查看可用标签页")
                        put("content", "")
                    },
                )
            }
        }

        // 页面还在加载时如实报 loading——返回半截正文比明说"还在加载"更糟。
        // 但 onPageFinished 与 DOM 渲染完成之间有间隙，这段间隙里读到的是
        // 空 body。所以在宿主侧重试几次，覆盖这个间隙。
        var lastDetail = "页面尚未渲染出内容"
        var attempt = 0
        while (attempt < READ_RETRIES) {
            attempt++
            if (session.isLoading) {
                lastDetail = "页面还在加载，稍后重试"
                kotlinx.coroutines.delay(RETRY_INTERVAL_MS)
                continue
            }
            val outcome = session.evaluate(BrowserScripts.readPage(), JS_TIMEOUT_MS)
            if (outcome is BrowserSession.JsOutcome.Failed) {
                return ToolResult.Ok(
                    buildJsonObject {
                        put("status", "error")
                        session.activeTabId()?.let { put("tab_id", it) }
                        put("detail", outcome.reason)
                        put("content", "")
                    },
                )
            }
            val parsed = BrowserScripts.parseRead((outcome as BrowserSession.JsOutcome.Ok).value, maxChars)
            when (parsed) {
                is BrowserScripts.ReadResult.Failed -> return ToolResult.Ok(
                    buildJsonObject {
                        put("status", "error")
                        session.activeTabId()?.let { put("tab_id", it) }
                        put("detail", parsed.reason)
                        put("content", "")
                    },
                )

                // 页面还在渲染：让模型知道"稍后重试"，而不是"页面是空的"
                is BrowserScripts.ReadResult.Loading -> {
                    lastDetail = parsed.reason
                    kotlinx.coroutines.delay(RETRY_INTERVAL_MS)
                }

                is BrowserScripts.ReadResult.Ok -> return ToolResult.Ok(
                    buildJsonObject {
                        put("status", "ok")
                        session.activeTabId()?.let { put("tab_id", it) }
                        put("url", parsed.url)
                        put("title", parsed.title)
                        put("content", parsed.content)
                        put("truncated", parsed.truncated)
                    },
                )
            }
        }
        // 重试用完仍未就绪：如实报 loading，不返回空内容冒充成功
        return ToolResult.Ok(
            buildJsonObject {
                put("status", "loading")
                session.activeTabId()?.let { put("tab_id", it) }
                put("url", session.currentUrl().orEmpty())
                put("detail", lastDetail)
                put("content", "")
            },
        )
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is kotlinx.serialization.json.JsonNull }?.contentOrNull

    private fun JsonObject.int(key: String): Int? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()

    private companion object {
        const val DEFAULT_MAX_CHARS = BrowserScripts.MAX_CONTENT_CHARS
        const val MIN_MAX_CHARS = 500
        const val MAX_MAX_CHARS = 20_000
        const val JS_TIMEOUT_MS = 10_000L
        const val READ_RETRIES = 4
        const val RETRY_INTERVAL_MS = 300L
    }
}
