package com.vian.agent.core.tools.skydive

import com.vian.agent.core.skydive.SkydiveDevicePort
import com.vian.agent.core.tools.Tool
import com.vian.agent.core.tools.ToolPermission
import com.vian.agent.core.tools.ToolResult
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** 只读检查当前车机前台应用、剪枝后的界面语义元素与控制后端状态。 */
class CarSkydiveInspectTool(
    private val devicePort: SkydiveDevicePort,
) : Tool {

    override val name: String = "car_skydive_inspect"
    override val version: Int = 1
    override val category: String = "car-skydive"
    override val permission: ToolPermission = ToolPermission.Auto

    override val description: String =
        "只读查看车机当前前台应用、屏幕尺寸、剪枝后的可交互界面元素列表，以及本地 ADB / 无障碍控制后端状态。"

    override val inputSchema: JsonObject = buildJsonObject {
        put("type", "object")
        put(
            "properties",
            buildJsonObject {
                put(
                    "max_elements",
                    buildJsonObject {
                        put("type", "integer")
                        put("description", "可选，最多返回的界面元素数量，默认 40，范围 1..100")
                    },
                )
            },
        )
    }

    override suspend fun execute(args: JsonObject): ToolResult {
        val maxElements = (args.int("max_elements") ?: DEFAULT_MAX_ELEMENTS).coerceIn(1, MAX_ELEMENTS_CAP)
        val backend = devicePort.backendInfo()
        if (!backend.available) {
            return ToolResult.Ok(
                buildJsonObject {
                    put("status", "unavailable")
                    put("backend", backendJson(backend))
                },
            )
        }

        val screen = devicePort.inspectScreen(includeScreenshot = false, drawSom = false)
        val nodes = screen.nodes.take(maxElements)
        return ToolResult.Ok(
            buildJsonObject {
                put("status", "ok")
                put("backend", backendJson(backend))
                put("top_package", screen.topPackage)
                if (screen.topActivity.isNotBlank()) put("top_activity", screen.topActivity)
                put("display_width", screen.displayWidth)
                put("display_height", screen.displayHeight)
                screen.safeViewport?.takeIf { !it.isEmpty }?.let { vp ->
                    put(
                        "safe_viewport",
                        buildJsonObject {
                            put("left", vp.left)
                            put("top", vp.top)
                            put("right", vp.right)
                            put("bottom", vp.bottom)
                        },
                    )
                }
                put("source", screen.source)
                put("total_elements", screen.nodes.size)
                put("returned_elements", nodes.size)
                putJsonArray("elements") {
                    nodes.forEach { node ->
                        add(
                            buildJsonObject {
                                put("id", node.id)
                                put("role", node.shortClassName)
                                put("label", node.label)
                                if (node.text.isNotBlank()) put("text", node.text.take(80))
                                if (node.contentDesc.isNotBlank()) put("desc", node.contentDesc.take(80))
                                if (node.shortResourceId.isNotBlank()) put("resource_id", node.shortResourceId)
                                put(
                                    "bounds",
                                    buildJsonObject {
                                        put("left", node.bounds.left)
                                        put("top", node.bounds.top)
                                        put("right", node.bounds.right)
                                        put("bottom", node.bounds.bottom)
                                        put("center_x", node.bounds.centerX)
                                        put("center_y", node.bounds.centerY)
                                    },
                                )
                                put("clickable", node.clickable)
                                put("editable", node.editable)
                                put("scrollable", node.scrollable)
                                if (node.checkable) put("checked", node.checked)
                                if (node.focused) put("focused", true)
                            },
                        )
                    }
                }
            },
        )
    }

    private fun backendJson(backend: com.vian.agent.core.skydive.SkydiveBackendInfo): JsonObject = buildJsonObject {
        put("available", backend.available)
        put("mode", backend.modeLabel)
        if (backend.detail.isNotBlank()) put("detail", backend.detail)
        put("adb_ready", backend.adbReady)
        put("accessibility_ready", backend.accessibilityReady)
        put("overlay_ready", backend.overlayReady)
    }

    private fun JsonObject.int(key: String): Int? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull?.toIntOrNull()

    private companion object {
        const val DEFAULT_MAX_ELEMENTS = 40
        const val MAX_ELEMENTS_CAP = 100
    }
}
