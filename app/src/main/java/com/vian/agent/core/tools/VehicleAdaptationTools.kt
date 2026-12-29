package com.vian.agent.core.tools

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private val displayFields = setOf(
    "BATTERY_PERCENT", "FUEL_PERCENT", "FUEL_LITERS", "PERF_ODOMETER",
    "EV_RANGE_KM", "FUEL_RANGE_KM", "RANGE_KM",
)

private enum class Arguments(val keys: Set<String>) {
    None(emptySet()),
    Filter(setOf("field")),
    Candidate(setOf("field", "candidate_id")),
}

/** 只向模型提供查询能力。候选编号必须由查询层再次与当前车机的字段清单核对。 */
internal fun vehicleAdaptationTools(
    query: suspend (operation: String, field: String?, candidateId: Int?) -> JsonObject,
): List<Tool> = listOf(
    AdaptationTool("discover", "发现本机可见的车辆属性及展示候选。发现字段不代表已验证。", Arguments.None, query),
    AdaptationTool("inspect", "列出车况候选及编号，可按展示字段 field 筛选。", Arguments.Filter, query),
    AdaptationTool("sample", "按当前候选编号与字段只读采样。候选读数仅供比对，实际车况用 vehicle_basic。", Arguments.Candidate, query),
    AdaptationTool("validate", "查看指定候选的仪表核对进度，不能录入参考值或启用配置。", Arguments.Candidate, query),
    AdaptationTool("diagnose", "诊断本车适配情况，查询可用性与本地映射状态。", Arguments.None, query),
)

private class AdaptationTool(
    private val operation: String,
    override val description: String,
    private val arguments: Arguments,
    private val query: suspend (String, String?, Int?) -> JsonObject,
) : Tool {
    override val name = "vehicle_$operation"
    override val version = 1
    override val category = "car-property"
    override val permission = ToolPermission.Auto
    override val inputSchema = buildJsonObject {
        put("type", "object")
        put("additionalProperties", false)
        put("properties", buildJsonObject {
            if (arguments != Arguments.None) {
                put("field", buildJsonObject {
                    put("type", "string")
                    put("enum", JsonArray(displayFields.map { JsonPrimitive(it) }))
                })
            }
            if (arguments == Arguments.Candidate) {
                put("candidate_id", buildJsonObject {
                    put("type", "integer")
                    put("minimum", 1)
                    put("maximum", Int.MAX_VALUE)
                    put("description", "从 vehicle_inspect 取得的本车候选编号，与 field 配对使用")
                })
            }
        })
        if (arguments == Arguments.Candidate) {
            put("required", JsonArray(arguments.keys.map { JsonPrimitive(it) }))
        }
    }

    override suspend fun execute(args: JsonObject): ToolResult {
        if (!arguments.keys.containsAll(args.keys)) return invalid("含不支持的参数")
        val field = (args["field"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        if (("field" in args || arguments == Arguments.Candidate) && (field == null || field !in displayFields)) {
            return invalid("请使用 vehicle_inspect 列出的展示字段")
        }
        val candidateId = (args["candidate_id"] as? JsonPrimitive)
            ?.takeUnless { it.isString }?.content?.toIntOrNull()
        if (arguments == Arguments.Candidate && (candidateId == null || candidateId <= 0)) {
            return invalid("请使用 vehicle_inspect 返回的正整数 candidate_id")
        }
        return ToolResult.Ok(query(operation, field, candidateId))
    }

    private fun invalid(message: String) = ToolResult.Rejected(RejectionReason.InvalidInput, message)
}
