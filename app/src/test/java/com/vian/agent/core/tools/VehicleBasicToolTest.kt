package com.vian.agent.core.tools

import com.vian.agent.system.vehicle.FakeVehicleReader
import com.vian.agent.system.vehicle.UnavailableVehicleReader
import com.vian.agent.system.vehicle.VehiclePropertyAllowlist
import com.vian.agent.system.vehicle.VehiclePropertySpec
import com.vian.agent.system.vehicle.VehicleReading
import com.vian.agent.system.vehicle.VehicleReader
import com.vian.agent.system.vehicle.VehicleSupplement
import java.io.File
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VehicleBasicToolTest {

    private val allowlist = VehiclePropertyAllowlist.parse(
        File("src/main/assets/vehicle/vehicle_properties.json").readText(),
    )

    private fun fieldsOf(result: ToolResult): JsonObject = (result as ToolResult.Ok).fields

    private fun statusOf(fields: JsonObject, name: String): String? =
        ((fields[name] as? JsonObject)?.get("status") as? JsonPrimitive)?.content

    private fun valueOf(fields: JsonObject, name: String): String? =
        ((fields[name] as? JsonObject)?.get("value"))?.let { (it as? JsonPrimitive)?.content }

    @Test
    fun descriptionListsUnitsSoTheModelNeedNotGuess() {
        val tool = VehicleBasicTool(allowlist, UnavailableVehicleReader())

        assertTrue(tool.description.contains("SPEED[m/s]"))
        assertTrue(tool.description.contains("不要把缺失当成 0"))
    }

    @Test
    fun omittedFieldsArgumentReturnsEverythingReadable() = runTest {
        val tool = VehicleBasicTool(allowlist, FakeVehicleReader(emptyMap()))

        val fields = fieldsOf(tool.execute(buildJsonObject { }))

        assertEquals(
            allowlist.names + setOf("BATTERY_PERCENT", "FUEL_LITERS", "FUEL_PERCENT", "RANGE_KM", "SPEED_KMH", "MOTION_STATE"),
            fields.keys,
        )
        assertFalse("特权字段不该出现", fields.containsKey("TIRE_PRESSURE"))
    }

    @Test
    fun supplementalFieldsAreOnlyAdvertisedWhenSourceSupportsThem() = runTest {
        val ordinary = VehicleBasicTool(allowlist, UnavailableVehicleReader())
        assertFalse(ordinary.description.contains("EV_RANGE_KM"))
        val fields = fieldsOf(ordinary.execute(buildJsonObject { putJson("fields", "EV_RANGE_KM", "FUEL_RANGE_KM") }))
        assertEquals("unsupported", statusOf(fields, "EV_RANGE_KM"))
        assertEquals("unsupported", statusOf(fields, "FUEL_RANGE_KM"))
        val extra = object : VehicleReader, VehicleSupplement {
            override suspend fun read(spec: VehiclePropertySpec): VehicleReading =
                error("分项续航和电量百分比应直接取自厂商数据")

            override suspend fun supplemental(name: String): VehicleReading = when (name) {
                "EV_RANGE_KM" -> VehicleReading.Number(40.0)
                "FUEL_RANGE_KM" -> VehicleReading.Number(0.0)
                "BATTERY_PERCENT" -> VehicleReading.Number(60.0)
                else -> error("禁止透传未注册字段 $name")
            }
        }
        val tool = VehicleBasicTool(allowlist, extra)
        assertTrue(tool.description.contains("EV_RANGE_KM[km]"))
        assertTrue(tool.description.contains("FUEL_RANGE_KM[km]"))
        val result = fieldsOf(tool.execute(buildJsonObject {
            putJson("fields", "BATTERY_PERCENT", "EV_RANGE_KM", "FUEL_RANGE_KM", "NOT_ALLOWED")
        }))
        assertEquals("60.0", valueOf(result, "BATTERY_PERCENT"))
        assertEquals("40.0", valueOf(result, "EV_RANGE_KM"))
        assertEquals("0.0", valueOf(result, "FUEL_RANGE_KM"))
        assertEquals("unsupported", statusOf(result, "NOT_ALLOWED"))
    }

    @Test
    fun rawAndDerivedFieldsUseOneReadingPerSourceAndQuery() = runTest {
        val calls = mutableListOf<String>()
        val reader = object : VehicleReader {
            override suspend fun read(spec: VehiclePropertySpec): VehicleReading.Number {
                calls += spec.name
                return VehicleReading.Number(
                    when (spec.name) {
                        "FUEL_LEVEL" -> 12500.0
                        "INFO_FUEL_CAPACITY" -> 50000.0
                        "PERF_VEHICLE_SPEED" -> -10.0
                        "EV_BATTERY_LEVEL" -> 7500.0
                        "EV_CURRENT_BATTERY_CAPACITY" -> 10000.0
                        "RANGE_REMAINING" -> 325500.0
                        else -> error("多读了 ${spec.name}")
                    },
                )
            }
        }
        val tool = VehicleBasicTool(allowlist, reader)
        val query = buildJsonObject {
            putJson(
                "fields", "fuel_liters", "FUEL_PERCENT", "FUEL_LEVEL", "PERF_VEHICLE_SPEED", "MOTION_STATE",
                "SPEED_KMH", "EV_BATTERY_LEVEL", "BATTERY_PERCENT", "RANGE_KM",
            )
        }
        val fields = fieldsOf(tool.execute(query))
        assertEquals("12.5", valueOf(fields, "FUEL_LITERS"))
        assertEquals("25.0", valueOf(fields, "FUEL_PERCENT"))
        assertEquals("12500.0", valueOf(fields, "FUEL_LEVEL"))
        assertEquals("-10.0", valueOf(fields, "PERF_VEHICLE_SPEED"))
        assertEquals("36.0", valueOf(fields, "SPEED_KMH"))
        assertEquals("moving", valueOf(fields, "MOTION_STATE"))
        assertEquals("7500.0", valueOf(fields, "EV_BATTERY_LEVEL"))
        assertEquals("75.0", valueOf(fields, "BATTERY_PERCENT"))
        assertEquals("325.5", valueOf(fields, "RANGE_KM"))
        assertEquals(6, calls.size)
        assertEquals(6, calls.distinct().size)
        tool.execute(query)
        assertEquals(12, calls.size)
    }

    @Test
    fun missingSpeedAndInvalidNumbersStayUnavailable() = runTest {
        val reader = FakeVehicleReader(
            mapOf(
                "PERF_VEHICLE_SPEED" to VehicleReading.Missing(DegradeStatus.PermissionDenied),
                "GEAR_SELECTION" to VehicleReading.Number(4.0),
                "FUEL_LEVEL" to VehicleReading.Number(Double.NaN),
                "PERF_ODOMETER" to VehicleReading.Number(-1.0),
            ),
        )
        val fields = fieldsOf(VehicleBasicTool(allowlist, reader).execute(buildJsonObject {}))
        assertEquals("permission_denied", statusOf(fields, "SPEED_KMH"))
        assertEquals("permission_denied", statusOf(fields, "MOTION_STATE"))
        listOf("PERF_ODOMETER", "FUEL_LEVEL", "FUEL_LITERS", "FUEL_PERCENT").forEach {
            assertEquals("unsupported", statusOf(fields, it))
            assertFalse((fields[it] as JsonObject).containsKey("value"))
        }
    }

    @Test
    fun configuredBatteryPercentIsNeverLabelledAsWattHours() = runTest {
        val custom = VehiclePropertyAllowlist.parse(
            """{"battery_level_unit":"percent","properties":[
                {"name":"EV_BATTERY_LEVEL","category":"ENERGY_MANAGEMENT","permission":"p",
                "protection":"dangerous","access":"read","unit":"Wh","description":"剩余电量"}
            ]}""",
        )
        val reader = FakeVehicleReader(mapOf("EV_BATTERY_LEVEL" to VehicleReading.Number(65.0)))
        val tool = VehicleBasicTool(custom, reader)
        val fields = fieldsOf(tool.execute(buildJsonObject {}))
        assertTrue(tool.description.contains("EV_BATTERY_LEVEL[%]"))
        assertEquals("%", ((fields["EV_BATTERY_LEVEL"] as JsonObject)["unit"] as JsonPrimitive).content)
        assertEquals("65.0", valueOf(fields, "BATTERY_PERCENT"))
    }

    @Test
    fun valuesComeBackWithStatusAndUnit() = runTest {
        val reader = FakeVehicleReader(
            mapOf(
                "PERF_VEHICLE_SPEED" to VehicleReading.Number(12.5),
                "EV_BATTERY_LEVEL" to VehicleReading.Number(68.0),
            ),
        )

        val fields = fieldsOf(
            VehicleBasicTool(allowlist, reader).execute(
                buildJsonObject {
                    putJson("fields", "PERF_VEHICLE_SPEED", "EV_BATTERY_LEVEL")
                },
            ),
        )

        assertEquals("ok", statusOf(fields, "PERF_VEHICLE_SPEED"))
        assertEquals("12.5", valueOf(fields, "PERF_VEHICLE_SPEED"))
        assertEquals("m/s", ((fields["PERF_VEHICLE_SPEED"] as JsonObject)["unit"] as JsonPrimitive).content)
        assertEquals("68.0", valueOf(fields, "EV_BATTERY_LEVEL"))
    }

    /** 缺权限/无 VHAL 必须报成结构化状态，而不是一段 "Unavailable" 文本。 */
    @Test
    fun missingReadingsStayStructured() = runTest {
        val tool = VehicleBasicTool(allowlist, UnavailableVehicleReader(DegradeStatus.PermissionDenied, "未授予 CAR_SPEED"))

        val fields = fieldsOf(tool.execute(buildJsonObject { putJson("fields", "PERF_VEHICLE_SPEED") }))

        assertEquals("permission_denied", statusOf(fields, "PERF_VEHICLE_SPEED"))
        assertEquals("未授予 CAR_SPEED", ((fields["PERF_VEHICLE_SPEED"] as JsonObject)["detail"] as JsonPrimitive).content)
    }

    /** 父计划 Step 3 的核心验收：allowlist 少一条，字段就结构化降级，代码零改动。 */
    @Test
    fun droppingAnAllowlistEntryDegradesThatFieldOnly() = runTest {
        val twoFields = """
            {"properties":[
              {"name":"EV_BATTERY_LEVEL","category":"ENERGY_MANAGEMENT","permission":"p",
               "protection":"dangerous","access":"read","unit":"percent","description":"剩余电量"}
            ]}
        """.trimIndent()
        val tool = VehicleBasicTool(
            VehiclePropertyAllowlist.parse(twoFields),
            FakeVehicleReader(mapOf("EV_BATTERY_LEVEL" to VehicleReading.Number(68.0))),
        )

        val fields = fieldsOf(tool.execute(buildJsonObject { putJson("fields", "PERF_VEHICLE_SPEED", "EV_BATTERY_LEVEL") }))

        assertEquals("allowlist 里删掉的字段只能报 unsupported", "unsupported", statusOf(fields, "PERF_VEHICLE_SPEED"))
        assertEquals("ok", statusOf(fields, "EV_BATTERY_LEVEL"))
    }

    private fun kotlinx.serialization.json.JsonObjectBuilder.putJson(key: String, vararg values: String) {
        put(
            key,
            JsonArray(values.map { JsonPrimitive(it) }),
        )
    }
}
