package com.vian.agent.system.vehicle

import com.vian.agent.core.tools.DegradeStatus
import com.vian.agent.system.vehicle.SgmwSignal.*
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class SgmwVehicleReaderTest {
    private val allowlist = VehiclePropertyAllowlist.parse(
        File("src/main/assets/vehicle/vehicle_properties.json").readText(),
    )
    private val missing = VehicleReading.Missing(DegradeStatus.NoVhal)
    private val sample = mapOf(
        POWER_BATTERY_SOC to 63.0, BATTERY_SOC to 61.5,
        EV_REMAINING_ODOMETER to 84.0, FUEL_VEHICLE_REMAINING_ODOMETER to 328.0,
        VEHICLE_ODOMETER to 24569.25, VEHICLE_ODOMETER_VALIDITY to 0.0,
        DISPLAYED_VEHICLE_SPEED to 0.0, VEHICLE_SPEED_AVERAGE_DRIVEN_ABS to 0.0,
        VEHICLE_SPEED_AVERAGE_DRIVEN_VALIDITY_ABS to 0.0,
        VEHICLE_ACTUAL_GEAR_STATUS to 10.0, VEHICLE_ACTUAL_GEAR_STATUS_VALIDITY to 0.0,
        ELECTRIC_PARK_BRAKE_STATUS to 2.0,
    )

    private suspend fun status(vararg edits: Pair<SgmwSignal, Double?>): VehicleStatus {
        val values = sample + edits
        val source = SgmwVehicleReader(UnavailableVehicleReader(), { true }) { key ->
            values[key]?.let { VehicleReading.Number(it) } ?: missing
        }
        return VehicleStatusReader(source, allowlist).read()
    }

    @Test
    fun parkedAndSeparateRangesDoNotImplyFuelVolume() = runTest {
        val actual = status()
        assertEquals(VehicleMotion.Parked, actual.motion)
        assertEquals(63, actual.battery.levelPercent)
        assertEquals(24569.25, actual.odometerKm!!, 0.001)
        assertEquals(84.0, actual.evRangeKm!!, 0.001)
        assertEquals(328.0, actual.fuelRangeKm!!, 0.001)
        assertNull(actual.rangeKm)
        assertNull(actual.fuelLiters)
        assertNull(actual.fuelPercent)
    }

    @Test
    fun motionWinsOverStaleParkAndRoundedDisplay() = runTest {
        val driving = status(DISPLAYED_VEHICLE_SPEED to 36.0)
        assertEquals(36.0, driving.speedKmh!!, 0.001)
        assertEquals(VehicleMotion.Moving, driving.motion)
        assertEquals(VehicleMotion.Moving, status(VEHICLE_SPEED_AVERAGE_DRIVEN_ABS to 0.2).motion)
        assertEquals(VehicleMotion.Stopped, status(VEHICLE_ACTUAL_GEAR_STATUS to 12.0).motion)
        assertEquals(VehicleMotion.Stopped, status(VEHICLE_ACTUAL_GEAR_STATUS to 14.0).motion)
        assertEquals(VehicleMotion.Parked, status(VEHICLE_ACTUAL_GEAR_STATUS to 13.0).motion)
        assertEquals(VehicleMotion.Stopped, status(
            VEHICLE_ACTUAL_GEAR_STATUS to 13.0, ELECTRIC_PARK_BRAKE_STATUS to 4.0,
        ).motion)
    }

    @Test
    fun missingOrInvalidSignalsCannotConfirmParking() = runTest {
        assertEquals(VehicleMotion.Stopped, status(VEHICLE_ACTUAL_GEAR_STATUS_VALIDITY to 1.0).motion)
        assertEquals(VehicleMotion.Stopped, status(VEHICLE_ACTUAL_GEAR_STATUS to 0.0).motion)
        assertEquals(VehicleMotion.Unknown, status(VEHICLE_SPEED_AVERAGE_DRIVEN_VALIDITY_ABS to null).motion)
        val bad = status(VEHICLE_ODOMETER_VALIDITY to 1.0, POWER_BATTERY_SOC to 101.0)
        assertNull(bad.odometerKm)
        assertNull(bad.battery.levelPercent)
    }

    @Test
    fun regularVehicleNeverTouchesVendorApi() = runTest {
        val raw = FakeVehicleReader(mapOf(
            "EV_BATTERY_LEVEL" to VehicleReading.Number(40000.0),
            "EV_CURRENT_BATTERY_CAPACITY" to VehicleReading.Number(80000.0),
        ))
        val standard = SgmwVehicleReader(raw, { false }) { error("unexpected vendor property") }
        assertEquals(50, VehicleStatusReader(standard, allowlist).read().battery.levelPercent)
    }
}
