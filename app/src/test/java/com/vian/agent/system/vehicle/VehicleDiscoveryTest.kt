package com.vian.agent.system.vehicle

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VehicleDiscoveryTest {
    private val property = DiscoveryProperty(
        id = 0x21600200,
        access = 1,
        global = true,
        type = Float::class.javaObjectType,
        changeMode = 1,
    )

    private fun scan(
        name: String,
        prop: DiscoveryProperty = property,
        otherNames: Map<String, Int> = emptyMap(),
    ) = VehicleDiscovery.catalog(
        "device", listOf(prop), mapOf(name to prop.id) + otherNames, emptySet(), false,
    ).candidates

    @Test
    fun scopedNamesProduceEngineeringFieldsAndConservativeUnits() {
        mapOf(
            "POWER_BATTERY_SOC" to "BATTERY_PERCENT",
            "VENDOR_EV_BATTERY_PERCENT" to "BATTERY_PERCENT",
            "BMS_SOC_PCT" to "BATTERY_PERCENT",
            "OEM_FUEL_LEVEL_PERCENT" to "FUEL_PERCENT",
            "FUEL_VOLUME_L" to "FUEL_LITERS",
            "TOTAL_ODOMETER_KM" to "PERF_ODOMETER",
            "CAR_EV_RANGE_KM" to "EV_RANGE_KM",
            "FUEL_RANGE_KM" to "FUEL_RANGE_KM",
            "RANGE_REMAINING_KM" to "RANGE_KM",
        ).forEach { (name, field) ->
            assertEquals(VehicleCandidate(property.id, name, field), scan(name).single())
        }
        assertEquals(0.001, scan("VEHICLE_ODOMETER_M").single().scale, 0.0)
        assertEquals(0.001, scan("FUEL_LEVEL_ML").single().scale, 0.0)
    }

    @Test
    fun noGuessingUnknownUnitsSensitiveFieldsOrDrivingSignals() {
        listOf(
            "ODOMETER", "TRIP_ODOMETER_KM", "RANGE_REMAINING", "FUEL_LEVEL",
            "FUEL_CAPACITY_L", "FUEL_RANGE_PERCENT", "EV_RANGE_MILES", "BATTERY_12V_SOC",
            "EV_BATTERY_LEVEL_WH", "BMS_SOC_TARGET_PERCENT", "VIN", "INFO_VIN", "LOCATION_KM",
            "SPEED_KMH", "VEHICLE_ACTUAL_GEAR_STATUS", "PARKING_BRAKE_ON", "MOTION_STATE",
        ).forEach { name -> assertTrue(name, scan(name).isEmpty()) }
    }

    @Test
    fun rejectAssociatedValidityEvenWhenCompanionPropertyIsInvisible() {
        listOf(
            "VEHICLE_ODOMETER_VALIDITY", "ODOMETER_KM_VALID_FLAG", "ODOMETER_KM_STATUS", "INVALID_ODOMETER_KM",
        ).forEach { flag ->
            assertTrue(flag, scan("VEHICLE_ODOMETER_KM", otherNames = mapOf(flag to 0x21400300)).isEmpty())
        }
        assertTrue(scan("BMS_SOC", otherNames = mapOf("OTHER" to property.id)).isEmpty())
    }

    @Test
    fun rejectUnsafeOrInconsistentConfigsDespiteAnExactNameMatch() {
        listOf(
            property.copy(access = 0), property.copy(access = 2), property.copy(access = 3),
            property.copy(changeMode = 0), property.copy(changeMode = 12), property.copy(global = false),
            property.copy(id = 0x11600200), property.copy(id = 0x25600200), property.copy(id = 0x21400200),
            property.copy(type = String::class.java), property.copy(type = Boolean::class.javaObjectType),
        ).forEach { assertTrue(scan("EV_RANGE_KM", it).isEmpty()) }
        assertEquals(1, scan("EV_RANGE_KM", property.copy(id = 0x21400200, type = Int::class.javaObjectType)).size)
        assertEquals(1, scan("EV_RANGE_KM", property.copy(id = 0x21500200, type = Long::class.javaObjectType)).size)
    }

    @Test
    fun onlyApprovedStandardNamesAndAStableLocalFingerprint() {
        val standard = property.copy(id = 0x11600201)
        val unknown = property.copy(id = 0x11600202)
        val configs = listOf(property, standard, unknown)
        val names = mapOf("EV_BATTERY_LEVEL" to standard.id, "INFO_VIN" to unknown.id, "EV_RANGE_KM" to property.id)
        fun discover(
            properties: List<DiscoveryProperty> = configs,
            software: String = "model-build",
            demo: Boolean = false,
        ) = VehicleDiscovery.catalog(software, properties, names, setOf("EV_BATTERY_LEVEL"), demo)
        val catalog = discover()
        assertEquals(setOf("EV_BATTERY_LEVEL"), catalog.standardNames)
        assertEquals(3, catalog.visibleCount)
        assertEquals(1, catalog.candidates.size)
        assertFalse(catalog.toString().contains("VIN"))
        assertFalse(catalog.toString().contains("model-build"))
        assertEquals(catalog, discover(configs.reversed()))
        assertEquals(64, catalog.fingerprint.length)
        assertNotEquals(catalog.fingerprint, discover(software = "updated").fingerprint)
        assertNotEquals(catalog.fingerprint, discover(demo = true).fingerprint)
        assertNotEquals(catalog.fingerprint, discover(configs.drop(1)).fingerprint)
        assertNotEquals(catalog.fingerprint, discover(configs.drop(1) + property.copy(config = listOf(1))).fingerprint)
        assertTrue(discover(configs + property).candidates.isEmpty())
    }

    @Test
    fun samplingChecksStatusTypeTimeAndScaleBeforeUse() {
        val fuel = scan("FUEL_LEVEL_ML").single()
        val now = 10_000_000_000L
        fun sample(value: Any?) = VehicleDiscovery.decode(property, fuel, 1, now, 0) { value }
        assertEquals(12.5, sample(12_500f)!!, 0.0)
        assertEquals(0.0, sample(0f)!!, 0.0)
        listOf(-1f, Float.NaN, Float.POSITIVE_INFINITY, 12, "12", true, null).forEach { assertNull(sample(it)) }
        val soc = scan("BMS_SOC").single()
        assertNull(VehicleDiscovery.decode(property, soc, 1, now, 0) { 101f })
        assertNull(VehicleDiscovery.decode(property, fuel, 1, now, 1) { error("不可用信号不取值") })
        assertNull(VehicleDiscovery.decode(property, fuel, 0, now, 0) { error("无时间戳") })
        assertNull(VehicleDiscovery.decode(property, fuel, now + 1, now, 0) { error("时间戳异常") })
        val continuous = property.copy(changeMode = 2)
        assertNull(VehicleDiscovery.decode(continuous, fuel, 1, now, 0) { error("连续信号过期") })
        assertEquals(1.0, VehicleDiscovery.decode(continuous, fuel, now, now, 0) { 1000f }!!, 0.0)
    }
}
