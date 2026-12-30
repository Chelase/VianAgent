package com.vian.agent.system.vehicle

import com.vian.agent.core.tools.DegradeStatus
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VehicleStatusTest {
    private val allowlist = VehiclePropertyAllowlist.parse(
        File("src/main/assets/vehicle/vehicle_properties.json").readText(),
    )

    private fun reader(vararg values: Pair<String, Double>) = VehicleStatusReader(
        FakeVehicleReader(values.associate { (name, value) -> name to VehicleReading.Number(value) }),
        allowlist,
    )

    private fun supplemented(vararg values: Pair<String, VehicleReading>): VehicleStatusReader {
        val extras = values.toMap()
        val source = object : VehicleReader, VehicleSupplement {
            override suspend fun read(spec: VehiclePropertySpec): VehicleReading = when (spec.name) {
                "EV_BATTERY_LEVEL", "EV_CURRENT_BATTERY_CAPACITY" -> VehicleReading.Number(150000.0)
                else -> VehicleReading.Missing(DegradeStatus.Unsupported)
            }

            override suspend fun supplemental(name: String): VehicleReading? = extras[name]
        }
        return VehicleStatusReader(source, allowlist)
    }

    @Test
    fun noVehicleServiceMeansUnknownMotionAndNoMeasurements() = runTest {
        val reader = VehicleStatusReader(UnavailableVehicleReader(), allowlist)
        val status = reader.read()
        assertEquals(VehicleMotion.Unknown, status.motion)
        assertEquals(VehicleMotion.Unknown, reader.readMotion())
        assertEquals(DegradeStatus.NoVhal, status.missing["MOTION_STATE"]?.status)
        assertNull(status.speedKmh)
        assertNull(status.battery.levelPercent)
        assertNull(status.fuelLiters)
        assertNull(status.odometerKm)
    }

    @Test
    fun directPercentOverridesPlaceholderAndRangesRemainIndependent() = runTest {
        val status = supplemented(
            "BATTERY_PERCENT" to VehicleReading.Number(64.0),
            "EV_RANGE_KM" to VehicleReading.Number(53.5),
            "FUEL_RANGE_KM" to VehicleReading.Number(431.0),
        ).read()
        assertEquals(64, status.battery.levelPercent)
        assertEquals(53.5, status.evRangeKm!!, 0.0)
        assertEquals(431.0, status.fuelRangeKm!!, 0.0)
        assertNull(status.rangeKm)
        assertNull(status.fuelLiters)
        assertNull(status.fuelPercent)
        assertNull(status.odometerKm)
    }

    @Test
    fun onlyNullSupplementFallsBackToStandardProperties() = runTest {
        val denied = VehicleReading.Missing(DegradeStatus.PermissionDenied, "厂商信号未授权")
        val status = supplemented(
            "BATTERY_PERCENT" to denied,
            "EV_RANGE_KM" to VehicleReading.Number(Double.POSITIVE_INFINITY),
            "FUEL_RANGE_KM" to VehicleReading.Number(-1.0),
        ).read()
        assertEquals(denied, status.missing["BATTERY_PERCENT"])
        assertNull(status.battery.levelPercent)
        assertNull(status.evRangeKm)
        assertNull(status.fuelRangeKm)
        assertEquals(DegradeStatus.Unsupported, status.missing["EV_RANGE_KM"]?.status)
        assertEquals(DegradeStatus.Unsupported, status.missing["FUEL_RANGE_KM"]?.status)
        listOf(-1.0, 100.1, Double.NaN).forEach {
            val failed = supplemented("BATTERY_PERCENT" to VehicleReading.Number(it)).read()
            assertNull(failed.battery.levelPercent)
            assertEquals(DegradeStatus.Unsupported, failed.battery.unavailableStatus)
        }
        assertEquals(100, supplemented().read().battery.levelPercent)
        assertEquals(0, supplemented("BATTERY_PERCENT" to VehicleReading.Number(0.0)).read().battery.levelPercent)
    }

    @Test
    fun snapshotDistinguishesOdometerFromRangeAndConvertsEnergyVolumeAndSpeed() = runTest {
        val status = reader(
            "EV_BATTERY_LEVEL" to 12000.0,
            "EV_CURRENT_BATTERY_CAPACITY" to 20000.0,
            "FUEL_LEVEL" to 15300.0,
            "INFO_FUEL_CAPACITY" to 45000.0,
            "PERF_ODOMETER" to 12345.6,
            "RANGE_REMAINING" to 435000.0,
            "PERF_VEHICLE_SPEED" to 5.0,
        ).read()
        assertEquals(60, status.battery.levelPercent)
        assertEquals(15.3, status.fuelLiters!!, 0.001)
        assertEquals(34, status.fuelPercent)
        assertEquals(12345.6, status.odometerKm!!, 0.001)
        assertEquals(435.0, status.rangeKm!!, 0.001)
        assertEquals(18.0, status.speedKmh!!, 0.001)
        assertEquals(VehicleMotion.Moving, status.motion)
        assertTrue(status.missing.isEmpty())
    }

    @Test
    fun missingOrInvalidInputsNeverStandInForRealZero() = runTest {
        val status = reader(
            "FUEL_LEVEL" to -1.0,
            "PERF_ODOMETER" to Double.POSITIVE_INFINITY,
            "RANGE_REMAINING" to -1.0,
            "PERF_VEHICLE_SPEED" to Double.NaN,
            "GEAR_SELECTION" to 4.0,
        ).read()
        assertNull(status.battery.levelPercent)
        assertNull(status.fuelPercent)
        assertNull(status.fuelLiters)
        assertNull(status.odometerKm)
        assertNull(status.rangeKm)
        assertNull(status.speedKmh)
        assertEquals(VehicleMotion.Unknown, status.motion)
        assertEquals(7, status.missing.size)
        val empty = reader("FUEL_LEVEL" to 0.0, "INFO_FUEL_CAPACITY" to 40000.0).read()
        assertEquals(0, empty.fuelPercent)
        assertEquals(0.0, empty.fuelLiters!!, 0.0)
    }

    @Test
    fun tankCapacityOrOdometerFailureDoesNotHideMeasuredLiters() = runTest {
        val denied = VehicleReading.Missing(DegradeStatus.PermissionDenied)
        val status = VehicleStatusReader(
            FakeVehicleReader(
                mapOf(
                    "FUEL_LEVEL" to VehicleReading.Number(15300.0),
                    "INFO_FUEL_CAPACITY" to denied,
                    "PERF_ODOMETER" to denied,
                ),
            ),
            allowlist,
        ).read()
        assertEquals(15.3, status.fuelLiters!!, 0.001)
        assertNull(status.fuelPercent)
        assertEquals(denied, status.missing["FUEL_PERCENT"])
        assertNull(status.odometerKm)
        assertEquals(denied, status.missing["PERF_ODOMETER"])
        assertNull(reader("FUEL_LEVEL" to 100.0, "INFO_FUEL_CAPACITY" to 0.0).read().fuelPercent)
        assertNull(reader("FUEL_LEVEL" to 100.0, "INFO_FUEL_CAPACITY" to 99.0).read().fuelPercent)
    }

    @Test
    fun movingIncludesReverseAndCreepEvenWhenGearAndBrakeStillSayParked() = runTest {
        for (speed in listOf(-2.0, -0.01, 0.01)) {
            val reader = reader(
                "PERF_VEHICLE_SPEED" to speed,
                "GEAR_SELECTION" to 4.0,
                "PARKING_BRAKE_ON" to 1.0,
            )
            assertEquals(VehicleMotion.Moving, reader.readMotion())
            assertTrue(reader.read().speedKmh!! > 0)
        }
    }

    @Test
    fun stoppedRequiresCorroborationBeforeReportingParked() = runTest {
        val stopped = "PERF_VEHICLE_SPEED" to 0.0
        val park = "GEAR_SELECTION" to 4.0
        val drive = "GEAR_SELECTION" to 8.0
        val neutral = "GEAR_SELECTION" to 1.0
        val brake = "PARKING_BRAKE_ON" to 1.0
        assertEquals(VehicleMotion.Unknown, reader(park, brake).readMotion())
        assertEquals(VehicleMotion.Stopped, reader(stopped).readMotion())
        assertEquals(VehicleMotion.Stopped, reader(stopped, drive, brake).readMotion())
        assertEquals(VehicleMotion.Stopped, reader(stopped, neutral).readMotion())
        assertEquals(VehicleMotion.Parked, reader(stopped, neutral, brake).readMotion())
        assertEquals(VehicleMotion.Parked, reader(stopped, park).readMotion())
    }
}
