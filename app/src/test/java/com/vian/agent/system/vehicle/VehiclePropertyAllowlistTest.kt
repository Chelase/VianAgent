package com.vian.agent.system.vehicle

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VehiclePropertyAllowlistTest {

    private fun shippedAsset(): String =
        File("src/main/assets/vehicle/vehicle_properties.json").readText()

    @Test
    fun shippedAllowlistParses() {
        val allowlist = VehiclePropertyAllowlist.parse(shippedAsset())

        assertTrue("可用字段不该为空", allowlist.readable.isNotEmpty())
        assertTrue(allowlist.names.contains("PERF_VEHICLE_SPEED"))
        assertEquals("m/s", allowlist.spec("PERF_VEHICLE_SPEED")?.unit)
        assertEquals("dangerous", allowlist.spec("PERF_VEHICLE_SPEED")?.protection)
    }

    @Test
    fun vehicleReadPermissionsAndUnitsMatchTheManifestAndPropertyContract() {
        val allowlist = VehiclePropertyAllowlist.parse(shippedAsset())
        val manifest = File("src/main/AndroidManifest.xml").readText()
        allowlist.readable.forEach { spec ->
            assertTrue("Manifest 漏声明 ${spec.permission}", manifest.contains("android:name=\"${spec.permission}\""))
        }
        fun checkField(name: String, permission: String, unit: String?) {
            val spec = requireNotNull(allowlist.spec(name))
            assertEquals("android.car.permission.$permission", spec.permission)
            assertEquals(unit, spec.unit)
        }
        checkField("PERF_ODOMETER", "CAR_MILEAGE_3P", "km")
        checkField("GEAR_SELECTION", "CAR_POWERTRAIN", null)
        checkField("PARKING_BRAKE_ON", "CAR_POWERTRAIN", null)
        checkField("FUEL_LEVEL", "CAR_ENERGY", "mL")
        checkField("INFO_FUEL_CAPACITY", "CAR_INFO", "mL")
        checkField("EV_BATTERY_LEVEL", "CAR_ENERGY", "Wh")
        checkField("EV_CURRENT_BATTERY_CAPACITY", "CAR_ENERGY", "Wh")
        checkField("INFO_EV_BATTERY_CAPACITY", "CAR_INFO", "Wh")
        checkField("RANGE_REMAINING", "CAR_ENERGY", "m")
        assertEquals(
            setOf("CAR_SPEED", "CAR_ENERGY", "CAR_MILEAGE_3P"),
            allowlist.readable.filter { it.protection == "dangerous" }
                .map { it.permission.substringAfterLast('.') }.toSet(),
        )
    }

    /** 写属性与特权只读属性都不该进可用集，且原因要留下来可观测。 */
    @Test
    fun writeAndPrivilegedEntriesAreSkippedWithReason() {
        val allowlist = VehiclePropertyAllowlist.parse(shippedAsset())

        assertNull(allowlist.spec("HVAC_TEMPERATURE_SET"))
        assertNull(allowlist.spec("TIRE_PRESSURE"))
        assertTrue(allowlist.skipped.any { it.name == "HVAC_TEMPERATURE_SET" && it.reason.contains("写属性") })
        assertTrue(allowlist.skipped.any { it.name == "TIRE_PRESSURE" && it.reason.contains("签名") })
    }

    @Test
    fun privilegedReadBecomesAvailableOnlyWhenSystemSigned() {
        val allowlist = VehiclePropertyAllowlist.parse(shippedAsset(), allowPrivilegedRead = true)

        assertTrue(allowlist.names.contains("TIRE_PRESSURE"))
        assertNull("写属性即使开了特权读取也不注册", allowlist.spec("HVAC_TEMPERATURE_SET"))
    }

    @Test
    fun malformedEntriesAreSkippedNotFatal() {
        val raw = """
            {"properties":[
              {"name":"GOOD","category":"VEHICLE_INFO","permission":"p","protection":"normal","access":"read","description":"d"},
              {"name":"NO_CATEGORY","permission":"p","protection":"normal","access":"read","description":"d"},
              {"name":"BAD_ACCESS","category":"c","permission":"p","protection":"normal","access":"toggle","description":"d"},
              {"permission":"p","category":"c","protection":"normal","access":"read","description":"d"}
            ]}
        """.trimIndent()

        val allowlist = VehiclePropertyAllowlist.parse(raw)

        assertEquals(listOf("GOOD"), allowlist.readable.map { it.name })
        assertEquals(3, allowlist.skipped.size)
    }

    @Test
    fun nonObjectRootDegradesToEmpty() {
        assertEquals(emptyList<VehiclePropertySpec>(), VehiclePropertyAllowlist.parse("[1,2]").readable)
    }
}
