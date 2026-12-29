package com.vian.agent.core.tools.skydive

import com.vian.agent.core.skydive.SkydiveDeviceAction
import com.vian.agent.core.skydive.SkydiveDevicePort
import com.vian.agent.core.skydive.SkydiveMediaCommand
import com.vian.agent.core.skydive.SkydiveSafetyVerdict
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

/** Layer-0 快捷通道：直接控制车机媒体播放与多媒体音量（无需切换前台应用）。 */
class CarMediaControlTool(
    private val devicePort: SkydiveDevicePort,
    private val isDriveRestricted: () -> Boolean = { false },
) : Tool {

    override val name: String = "car_media_control"
    override val version: Int = 1
    override val category: String = "car-skydive"
    override val permission: ToolPermission = ToolPermission.Auto

    override val description: String =
        "快速控制车机媒体播放与音量（Layer-0 直达，无需打开音乐页面）。" +
            "command 取值枚举：play_pause | play | pause | next | previous | mute | volume_up | volume_down | volume_set。" +
            "当 command=volume_set 时必须提供整数 volume（范围 0..15）。"

    override val inputSchema: JsonObject = buildJsonObject {
        put("type", "object")
        put(
            "properties",
            buildJsonObject {
                put(
                    "command",
                    buildJsonObject {
                        put("type", "string")
                        put(
                            "description",
                            "play_pause | play | pause | next | previous | mute | volume_up | volume_down | volume_set",
                        )
                    },
                )
                put(
                    "volume",
                    buildJsonObject {
                        put("type", "integer")
                        put("description", "仅当 command=volume_set 时使用，媒体音量整数 0..15")
                    },
                )
            },
        )
        putJsonArray("required") { add("command") }
    }

    override suspend fun execute(args: JsonObject): ToolResult {
        val rawCommand = args.string("command").orEmpty()
        val command = SkydiveMediaCommand.parse(rawCommand)
            ?: return ToolResult.Rejected(
                RejectionReason.InvalidInput,
                "不支持的媒体指令：$rawCommand（可选：play_pause/play/pause/next/previous/mute/volume_up/volume_down/volume_set）",
            )

        val volume = args.int("volume")
        if (command == SkydiveMediaCommand.VOLUME_SET) {
            if (volume == null || volume !in MIN_VOLUME..MAX_VOLUME) {
                return ToolResult.Rejected(
                    RejectionReason.InvalidInput,
                    "volume_set 需要 0..15 之间的整数 volume 参数",
                )
            }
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

        val action = SkydiveDeviceAction.MediaControl(command = command, volume = volume)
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
                put("command", command.wire)
                volume?.let { put("volume", it) }
                if (outcome.detail.isNotBlank()) put("detail", outcome.detail)
                outcome.error?.takeIf { it.isNotBlank() }?.let { put("error", it) }
            },
        )
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull

    private fun JsonObject.int(key: String): Int? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull?.toIntOrNull()

    private companion object {
        const val MIN_VOLUME = 0
        const val MAX_VOLUME = 15
    }
}
