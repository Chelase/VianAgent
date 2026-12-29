package com.vian.agent.core.tools.skydive

import com.vian.agent.core.skydive.SkydiveDeviceAction
import com.vian.agent.core.skydive.SkydiveDevicePort
import com.vian.agent.core.skydive.SkydiveSafetyVerdict
import com.vian.agent.core.tools.RejectionReason
import com.vian.agent.core.tools.Tool
import com.vian.agent.core.tools.ToolPermission
import com.vian.agent.core.tools.ToolResult
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/** Layer-0 快捷通道：直达启动车机应用或深链 URI，无需进入多步点击循环。 */
class CarAppLaunchTool(
    private val devicePort: SkydiveDevicePort,
    private val isDriveRestricted: () -> Boolean = { false },
) : Tool {

    override val name: String = "car_launch_app"
    override val version: Int = 1
    override val category: String = "car-skydive"
    override val permission: ToolPermission = ToolPermission.Auto

    override val description: String =
        "快速打开车机上的指定应用或深链 URI（Layer-0 直达，比模拟点击更快更稳）。" +
            "支持传中文名或包名（如 高德导航、QQ音乐、空调、车辆设置、系统设置、蓝牙电话、桌面、天气、浏览器、B站、爱奇艺），或传 uri 参数。"

    override val inputSchema: JsonObject = buildJsonObject {
        put("type", "object")
        put(
            "properties",
            buildJsonObject {
                put(
                    "app",
                    buildJsonObject {
                        put("type", "string")
                        put("description", "应用中文名、简称或完整包名/组件名，如 高德导航、QQ音乐、com.sgmw.navi")
                    },
                )
                put(
                    "uri",
                    buildJsonObject {
                        put("type", "string")
                        put("description", "可选深链 URI（与 app 二选一，优先于 app），如 androidauto:// 或 https://")
                    },
                )
            },
        )
    }

    override suspend fun execute(args: JsonObject): ToolResult {
        val uri = args.string("uri")?.trim()?.takeIf { it.isNotEmpty() }
        val app = args.string("app")?.trim()?.takeIf { it.isNotEmpty() }
        if (uri == null && app == null) {
            return ToolResult.Rejected(RejectionReason.InvalidInput, "car_launch_app 需要提供 app 或 uri 至少一个参数")
        }

        val action: SkydiveDeviceAction = if (uri != null) {
            SkydiveDeviceAction.OpenUri(uri)
        } else {
            SkydiveDeviceAction.LaunchApp(app!!)
        }

        val backend = devicePort.backendInfo()
        if (!backend.available) {
            return ToolResult.Ok(
                buildJsonObject {
                    put("status", "unavailable")
                    put("detail", backend.detail.ifBlank { "车机控制后端不可用" })
                },
            )
        }

        val driving = isDriveRestricted()
        when (val verdict = devicePort.checkSafety(action = action, isDriveRestricted = driving)) {
            SkydiveSafetyVerdict.Allow -> Unit
            is SkydiveSafetyVerdict.Block ->
                return ToolResult.Rejected(RejectionReason.Forbidden, verdict.reason)

            is SkydiveSafetyVerdict.RequireConfirm -> {
                val reason = if (driving) RejectionReason.DriveRestricted else RejectionReason.ApprovalUnavailable
                return ToolResult.Rejected(reason, verdict.reason)
            }
        }

        val outcome = devicePort.execute(action)
        return ToolResult.Ok(
            buildJsonObject {
                put("status", if (outcome.success) "ok" else "error")
                put("success", outcome.success)
                if (uri != null) put("uri", uri) else put("app", app!!)
                if (outcome.detail.isNotBlank()) put("detail", outcome.detail)
                outcome.error?.takeIf { it.isNotBlank() }?.let { put("error", it) }
            },
        )
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull
}
