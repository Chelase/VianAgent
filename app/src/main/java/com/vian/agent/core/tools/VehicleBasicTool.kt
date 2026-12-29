package com.vian.agent.core.tools

import com.vian.agent.system.vehicle.VehiclePropertyAllowlist
import com.vian.agent.system.vehicle.VehicleReading
import com.vian.agent.system.vehicle.VehicleReader
import com.vian.agent.system.vehicle.VehicleStatusReader
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * 面向日常查询的车况工具。适配候选由独立的只读工具提供。
 *
 * 刻意不做成 CarToolForge 那种按数据类型泛型展开的 `getStringProperty` /
 * `setIntProperty` 工具族——那会把"选哪个工具"的负担压给模型（他们自述需要
 * >20B 模型才好用）。原始字段受 allowlist 限制，派生值复用主页的换算规则。
 */
class VehicleBasicTool(
    allowlist: VehiclePropertyAllowlist,
    reader: VehicleReader,
) : Tool {
    private val status = VehicleStatusReader(reader, allowlist)
    override val name: String = "vehicle_basic"
    override val version: Int = 1
    override val category: String = "car-property"
    override val permission: ToolPermission = ToolPermission.Auto

    override val description: String = buildString {
        append("实时查询车况。优先使用电量 BATTERY_PERCENT、油量 FUEL_LITERS/FUEL_PERCENT、")
        append("总里程 PERF_ODOMETER、续航 RANGE_KM、车速 SPEED_KMH 和 MOTION_STATE")
        append("（parked 驻车，moving 行驶中，stopped 静止但未确认驻车）。")
        if ("EV_RANGE_KM" in status.units) {
            append("查续航时同时查纯电 EV_RANGE_KM 和燃油 FUEL_RANGE_KM，分开报告，不相加或换算成油量。")
        }
        append("当前可用字段：")
        if (status.units.isEmpty()) {
            append("（无）")
        } else {
            status.units.forEach { (name, unit) ->
                append(name)
                append("[")
                append(unit ?: "无单位")
                append("] ")
            }
        }
        append("读不到的字段会返回 {status, detail}，不要把缺失当成 0 或空。")
    }

    override val inputSchema: JsonObject = buildJsonObject {
        put("type", "object")
        put(
            "properties",
            buildJsonObject {
                put(
                    "fields",
                    buildJsonObject {
                        put("type", "array")
                        put("description", "可选；省略则返回全部可用字段。可选值：${status.units.keys.sorted()}")
                        put("items", buildJsonObject { put("type", "string") })
                    },
                )
            },
        )
    }

    override suspend fun execute(args: JsonObject): ToolResult {
        val readings = status.readFields(requestedNames(args))
        val fields = buildJsonObject {
            readings.forEach { (name, reading) ->
                put(name, field(reading, status.units[name]))
            }
        }
        return ToolResult.Ok(fields)
    }

    private fun requestedNames(args: JsonObject): List<String> {
        val requested = (args["fields"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNullSafe() }
            ?.map { it.uppercase() }
            ?.distinct()
            .orEmpty()
        return if (requested.isEmpty()) status.units.keys.toList() else requested
    }

    private fun field(reading: VehicleReading, unit: String?): JsonObject = when (reading) {
        is VehicleReading.Number -> buildJsonObject {
            put("status", "ok")
            put("value", reading.value)
            unit?.let { put("unit", it) }
        }

        is VehicleReading.Text -> buildJsonObject {
            put("status", "ok")
            put("value", reading.value)
            unit?.let { put("unit", it) }
        }

        is VehicleReading.Missing -> degradedField(reading.status, reading.detail)
    }

    private fun JsonPrimitive.contentOrNullSafe(): String? =
        if (this is kotlinx.serialization.json.JsonNull) null else content
}
