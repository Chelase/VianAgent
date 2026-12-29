package com.vian.agent.core.tools

import com.vian.agent.core.skills.SkillRegistry
import java.io.File
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VehicleAdaptationToolsTest {
    private val calls = mutableListOf<Triple<String, String?, Int?>>()
    private val tools = vehicleAdaptationTools { operation, field, candidate ->
        calls += Triple(operation, field, candidate)
        buildJsonObject { put("status", "unverified") }
    }.associateBy { it.name }

    @Test
    fun shippedAdaptationSkillOnlyUsesReadOnlyVehicleTools() {
        val raw = File("src/main/assets/skills/vehicle_adaptation/skill.json").readText()
        val skill = SkillRegistry.parseAll(listOf("asset" to raw)).byId("vehicle_adaptation")!!
        assertEquals(tools.keys + "vehicle_basic", skill.tools.toSet())
        assertEquals("query", skill.permission.wire)
        assertTrue(tools.values.all { it.permission == ToolPermission.Auto })
        assertTrue(tools.values.all { it.inputSchema["additionalProperties"] == JsonPrimitive(false) })
    }

    @Test
    fun routesOnlyTheFixedOperationAndDeclaredArguments() = runTest {
        val empty = JsonObject(emptyMap())
        val query = buildJsonObject { put("field", "FUEL_LITERS") }
        val selection = buildJsonObject {
            put("field", "FUEL_LITERS")
            put("candidate_id", 315)
        }
        for (op in listOf("discover", "diagnose", "inspect")) {
            val result = tools.getValue("vehicle_$op").execute(empty)
            assertTrue(result is ToolResult.Ok)
            assertEquals(Triple(op, null, null), calls.last())
        }
        tools.getValue("vehicle_inspect").execute(query)
        assertEquals(Triple("inspect", "FUEL_LITERS", null), calls.last())
        for (op in listOf("sample", "validate")) {
            val result = tools.getValue("vehicle_$op").execute(selection) as ToolResult.Ok
            assertEquals(JsonPrimitive("unverified"), result.fields["status"])
            assertEquals(Triple(op, "FUEL_LITERS", 315), calls.last())
        }
    }

    @Test
    fun rejectsWriteAttemptsMotionFieldsAndMalformedSelectionsBeforeQuery() = runTest {
        val invalid = listOf(
            "{}",
            """{"candidate_id":12}""",
            """{"field":"FUEL_PERCENT"}""",
            """{"field":"GEAR_SELECTION","candidate_id":12}""",
            """{"field":"SPEED_KMH","candidate_id":12}""",
            """{"field":"VIN","candidate_id":12}""",
            """{"field":"FUEL_PERCENT","candidate_id":12,"reference":60}""",
            """{"field":"FUEL_PERCENT","candidate_id":12,"operation":"activate"}""",
            """{"field":"FUEL_PERCENT","candidate_id":12,"property_id":15}""",
            """{"field":"FUEL_PERCENT","candidate_id":"12"}""",
            """{"field":["FUEL_PERCENT"],"candidate_id":12}""",
            """{"field":"FUEL_PERCENT","candidate_id":0}""",
            """{"field":"FUEL_PERCENT","candidate_id":-1}""",
            """{"field":"FUEL_PERCENT","candidate_id":2147483648}""",
            """{"field":"FUEL_PERCENT","candidate_id":1.5}""",
            """{"field":"FUEL_PERCENT","candidate_id":null}""",
        )
        for (name in listOf("vehicle_sample", "vehicle_validate")) {
            for (input in invalid) {
                val result = tools.getValue(name).execute(Json.parseToJsonElement(input).jsonObject)
                assertEquals(RejectionReason.InvalidInput, (result as ToolResult.Rejected).reason)
            }
        }
        for (tool in tools.values) {
            val result = tool.execute(buildJsonObject { put("script", "noop") })
            assertEquals(RejectionReason.InvalidInput, (result as ToolResult.Rejected).reason)
        }
        assertTrue(calls.isEmpty())
    }
}
