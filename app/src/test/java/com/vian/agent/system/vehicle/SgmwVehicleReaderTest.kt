package com.vian.agent.system.vehicle

import com.vian.agent.core.tools.DegradeStatus
import android.car.VehicleGear
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class SgmwVehicleReaderTest {
    private val allowlist = VehiclePropertyAllowlist.parse(
        File("src/main/assets/vehicle/vehicle_properties.json").readText(),
    )
    private val profile = BundledProfile(File("src/main/assets/vehicle/profiles/sgmw-f511c.json").readText())
    private val missing = VehicleReading.Missing(DegradeStatus.NoVhal)
    private val sample = mapOf(
        "POWER_BATTERY_SOC" to 63.0, "BATTERY_SOC" to 61.5,
        "EV_REMAINING_ODOMETER" to 84.0, "FUEL_VEHICLE_REMAINING_ODOMETER" to 328.0,
        "VEHICLE_ODOMETER" to 24569.25, "VEHICLE_ODOMETER_VALIDITY" to 0.0,
        "DISPLAYED_VEHICLE_SPEED" to 0.0, "VEHICLE_SPEED_AVERAGE_DRIVEN_ABS" to 0.0,
        "VEHICLE_SPEED_AVERAGE_DRIVEN_VALIDITY_ABS" to 0.0,
        "VEHICLE_ACTUAL_GEAR_STATUS" to 10.0, "VEHICLE_ACTUAL_GEAR_STATUS_VALIDITY" to 0.0,
        "ELECTRIC_PARK_BRAKE_STATUS" to 2.0,
    )

    private suspend fun status(vararg edits: Pair<String, Double?>): VehicleStatus {
        val values = sample + edits
        val source = BundledVehicleReader(UnavailableVehicleReader(), { profile }) { key ->
            values[key.name]?.let { VehicleReading.Number(it) } ?: missing
        }
        return VehicleStatusReader(source, allowlist).read()
    }

    @Test
    fun bundledProfileRequiresDemoAndBothDeviceMarkers() {
        val constants = mapOf("VEHICLE_ODOMETER" to 559939738, "VEHICLE_ACTUAL_GEAR_STATUS" to 557842502)
        assertTrue(profile.matches(true, constants::get))
        assertFalse(profile.matches(false, constants::get))
        assertFalse(profile.matches(true) { 559939738 })
        assertFalse(profile.matches(true) { null })
    }

    @Test
    fun alreadyBundledSignalCannotServeAsItsOwnComparison() = runTest {
        val soc = VehicleCandidate(559939647, "POWER_BATTERY_SOC", "BATTERY_PERCENT")
        val fuel = VehicleCandidate(100, "FUEL_PERCENT", "FUEL_PERCENT")
        val catalog = VehicleCatalog("current", listOf(soc, fuel), 2, emptySet(), true)
        val reader = BundledVehicleReader(UnavailableVehicleReader(), { profile }) { error("not a sample") }
        assertEquals(listOf(fuel), reader.excludeBundled(catalog).candidates)
    }

    @Test
    fun configuredGearEnumsMatchAndroidAndSocFallbackRequiresUnsupported() = runTest {
        for ((oem, actual) in mapOf(10 to VehicleGear.GEAR_PARK, 11 to VehicleGear.GEAR_DRIVE,
            12 to VehicleGear.GEAR_DRIVE, 13 to VehicleGear.GEAR_NEUTRAL, 14 to VehicleGear.GEAR_REVERSE)) {
            assertEquals(VehicleReading.Number(actual.toDouble()), profile.read("GEAR_SELECTION") {
                VehicleReading.Number(if (it.name.endsWith("VALIDITY")) 0.0 else oem.toDouble())
            })
        }
        assertEquals(VehicleReading.Number(60.0), profile.read("BATTERY_PERCENT") {
            if (it.name == "BATTERY_SOC") VehicleReading.Number(60.0)
            else VehicleReading.Missing(DegradeStatus.Unsupported)
        })
        assertNull(status("POWER_BATTERY_SOC" to null).battery.levelPercent)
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
        val driving = status("DISPLAYED_VEHICLE_SPEED" to 36.0)
        assertEquals(36.0, driving.speedKmh!!, 0.001)
        assertEquals(VehicleMotion.Moving, driving.motion)
        assertEquals(VehicleMotion.Moving, status("VEHICLE_SPEED_AVERAGE_DRIVEN_ABS" to 0.2).motion)
        assertEquals(VehicleMotion.Stopped, status("VEHICLE_ACTUAL_GEAR_STATUS" to 12.0).motion)
        assertEquals(VehicleMotion.Stopped, status("VEHICLE_ACTUAL_GEAR_STATUS" to 14.0).motion)
        assertEquals(VehicleMotion.Parked, status("VEHICLE_ACTUAL_GEAR_STATUS" to 13.0).motion)
        assertEquals(VehicleMotion.Stopped, status(
            "VEHICLE_ACTUAL_GEAR_STATUS" to 13.0, "ELECTRIC_PARK_BRAKE_STATUS" to 4.0,
        ).motion)
    }

    @Test
    fun missingOrInvalidSignalsCannotConfirmParking() = runTest {
        assertEquals(VehicleMotion.Stopped, status("VEHICLE_ACTUAL_GEAR_STATUS_VALIDITY" to 1.0).motion)
        assertEquals(VehicleMotion.Stopped, status("VEHICLE_ACTUAL_GEAR_STATUS" to 0.0).motion)
        assertEquals(VehicleMotion.Unknown, status("VEHICLE_SPEED_AVERAGE_DRIVEN_VALIDITY_ABS" to null).motion)
        val bad = status("VEHICLE_ODOMETER_VALIDITY" to 1.0, "POWER_BATTERY_SOC" to 101.0)
        assertNull(bad.odometerKm)
        assertNull(bad.battery.levelPercent)
    }

    @Test
    fun regularVehicleNeverTouchesVendorApi() = runTest {
        val raw = FakeVehicleReader(mapOf(
            "EV_BATTERY_LEVEL" to VehicleReading.Number(40000.0),
            "EV_CURRENT_BATTERY_CAPACITY" to VehicleReading.Number(80000.0),
        ))
        val standard = BundledVehicleReader(raw, { null }) { error("unexpected vendor property") }
        assertEquals(50, VehicleStatusReader(standard, allowlist).read().battery.levelPercent)
    }
}
