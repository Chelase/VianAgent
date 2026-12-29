package com.vian.agent.core.tools.skydive

import com.vian.agent.core.skydive.SkydiveController
import com.vian.agent.core.tools.RejectionReason
import com.vian.agent.core.tools.Tool
import com.vian.agent.core.tools.ToolPermission
import com.vian.agent.core.tools.ToolResult
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * Car Skydive 多步闭环屏幕操控工具。
 *
 * 覆写 [timeoutMillis] = 120s，允许在车机上完成多步观察-点击-输入-验证闭环。
 * 敏感操作的安全拦截、行驶中 fail-closed 及驻车触屏确认均在 [SkydiveController] /
 * `SkydiveEngine` 内部强制执行。
 */
class CarSkydiveDoTool(
    private val controller: SkydiveController,
    private val isDriveRestricted: () -> Boolean = { false },
) : Tool {

    override val name: String = "car_skydive_do"
    override val version: Int = 1
    override val category: String = "car-skydive"
    override val permission: ToolPermission = ToolPermission.Auto
    override val timeoutMillis: Long = DEFAULT_SKYDIVE_TIMEOUT_MS

    override val description: String =
        "在车机屏幕上执行多步界面自动化任务（Car Skydive 闭环：观察语义树/按需截图 -> 操作 -> 验证）。" +
            "适用于打开应用并完成搜索、点歌、发起导航、切换页面等跨应用操作。" +
            "如果只是单纯打开某个应用或控制音乐播放/音量，请优先使用更快的 car_launch_app 或 car_media_control。" +
            "敏感操作会受车机安全闸保护（驾驶中自动拦截，驻车需车主触屏确认）。"

    override val inputSchema: JsonObject = buildJsonObject {
        put("type", "object")
        put(
            "properties",
            buildJsonObject {
                put(
                    "goal",
                    buildJsonObject {
                        put("type", "string")
                        put("description", "清晰的目标描述，例如：打开高德导航搜索虹桥火车站并开始导航")
                    },
                )
                put(
                    "app_hint",
                    buildJsonObject {
                        put("type", "string")
                        put("description", "可选的目标应用中文名或包名提示，如 高德导航、QQ音乐、空调")
                    },
                )
            },
        )
        putJsonArray("required") { add("goal") }
    }

    override suspend fun execute(args: JsonObject): ToolResult {
        val goal = args.string("goal")?.trim().orEmpty()
        if (goal.isEmpty()) {
            return ToolResult.Rejected(RejectionReason.InvalidInput, "car_skydive_do 缺少有效的 goal 参数")
        }
        val appHint = args.string("app_hint")?.trim()?.takeIf { it.isNotEmpty() }

        val result = controller.runTask(
            goal = goal,
            appHint = appHint,
            isDriveRestricted = isDriveRestricted(),
        )
        return ToolResult.Ok(
            buildJsonObject {
                put(
                    "status",
                    when {
                        result.success -> "completed"
                        result.stoppedByUser -> "stopped"
                        result.needsUserInput -> "needs_user_input"
                        else -> "failed"
                    },
                )
                put("success", result.success)
                put("stopped_by_user", result.stoppedByUser)
                put("needs_user_input", result.needsUserInput)
                put("summary", result.summary)
                put("steps_taken", result.stepsTaken)
                if (result.lastApp.isNotBlank()) put("last_app", result.lastApp)
                result.error?.takeIf { it.isNotBlank() }?.let { put("error", it) }
            },
        )
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull

    companion object {
        const val DEFAULT_SKYDIVE_TIMEOUT_MS = 120_000L
    }
}
