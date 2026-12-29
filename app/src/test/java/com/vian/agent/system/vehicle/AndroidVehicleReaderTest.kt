package com.vian.agent.system.vehicle

import com.vian.agent.core.tools.DegradeStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AndroidVehicleReaderTest {
    @Test
    fun rejectDemoSourceBeforeReadingAnyRawValue() {
        val demo = isDemoIdentity("Toy Vehicle", "Speedy Model")
        assertTrue(demo)
        assertTrue(isDemoIdentity(" toy vehicle ", null))
        assertTrue(isDemoIdentity(null, "Speedy Model"))
        assertFalse(isDemoIdentity("Manufacturer", "Speedy Model Pro"))
        assertFalse(isDemoIdentity(null, null))

        listOf(
            "EV_BATTERY_LEVEL", "FUEL_LEVEL", "PERF_ODOMETER", "RANGE_REMAINING",
            "GEAR_SELECTION", "PARKING_BRAKE_ON", "PERF_VEHICLE_SPEED", "INFO_MODEL",
        ).forEach { name ->
            val result = readStandardProperty(demo, name) { error("不应读取演示数据 $name") }
            assertTrue(result is VehicleReading.Missing)
            assertEquals(DegradeStatus.NoVhal, (result as VehicleReading.Missing).status)
            assertTrue(result.detail.orEmpty().contains("演示"))
        }
        val fullTank = VehicleReading.Number(15000.0)
        assertEquals(fullTank, readStandardProperty(false, "FUEL_LEVEL") { fullTank })
    }

    @Test
    fun unavailableAndErrorStatusNeverAccessTheValue() {
        for (status in listOf(1, 2, 3, 8, 99)) {
            val reading = decodeVehicleProperty("FUEL_LEVEL", status, 0L, 0L) { error("占位值不能使用") }
            assertEquals(DegradeStatus.NoVhal, (reading as VehicleReading.Missing).status)
        }
    }

    @Test
    fun discardStaleSpeedButKeepValidOnChangeProperties() {
        val now = 30_000_000_000L
        fun speed(timestamp: Long) = decodeVehicleProperty("PERF_VEHICLE_SPEED", 0, timestamp, now) { -1.5f }
        assertTrue(speed(0L) is VehicleReading.Missing)
        assertTrue(speed(now + 1) is VehicleReading.Missing)
        assertTrue(speed(now - 5_000_000_001L) is VehicleReading.Missing)
        assertEquals(VehicleReading.Number(-1.5), speed(now - 1_000_000L))
        val brake = decodeVehicleProperty("PARKING_BRAKE_ON", 0, 1L, now) { true }
        assertEquals(VehicleReading.Number(1.0), brake)
        val displayed = decodeVehicleProperty("DISPLAYED_VEHICLE_SPEED", 0, 1L, now) { 12f }
        assertEquals(VehicleReading.Number(12.0), displayed)
        val wrongType = decodeVehicleProperty("VEHICLE_ODOMETER_VALIDITY", 0, 1L, now) { false }
        assertTrue(wrongType is VehicleReading.Missing)
    }

    @Test
    fun validZeroSurvivesButMissingAndNonFiniteSamplesDoNot() {
        fun fuel(raw: Any?) = decodeVehicleProperty("FUEL_LEVEL", 0, 1L, 2L) { raw }
        assertEquals(VehicleReading.Number(0.0), fuel(0f))
        assertTrue(fuel(null) is VehicleReading.Missing)
        assertTrue(fuel(Float.NaN) is VehicleReading.Missing)
        assertTrue(fuel(Double.POSITIVE_INFINITY) is VehicleReading.Missing)
        assertTrue(fuel(false) is VehicleReading.Missing)
    }
}
