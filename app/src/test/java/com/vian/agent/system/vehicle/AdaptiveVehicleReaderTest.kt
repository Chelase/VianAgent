package com.vian.agent.system.vehicle

import com.vian.agent.system.vehicle.AdaptiveVehicleReader.Edit
import java.io.File
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AdaptiveVehicleReaderTest {
    @get:Rule val temp = TemporaryFolder()
    private val allowlist = VehiclePropertyAllowlist.parse(
        File("src/main/assets/vehicle/vehicle_properties.json").readText(),
    )
    private val fuel = VehicleCandidate(101, "OEM_FUEL_LITERS", "FUEL_LITERS")
    private val odo = VehicleCandidate(102, "OEM_ODOMETER_KM", "PERF_ODOMETER")
    private val version = "test-local-version"
    private var catalog = VehicleCatalog(version, listOf(fuel, odo), 12, setOf("PERF_ODOMETER"), false)
    private val standard = mutableMapOf<String, VehicleReading>(
        "PERF_VEHICLE_SPEED" to VehicleReading.Number(0.0),
        "GEAR_SELECTION" to VehicleReading.Number(4.0),
        "PERF_ODOMETER" to VehicleReading.Number(100.0),
        "FUEL_LEVEL" to VehicleReading.Number(15000.0),
    )
    private val samples = mutableMapOf(fuel to 22.0, odo to 300.0)
    private val sampled = mutableListOf<VehicleCandidate>()
    private var afterRead: () -> Unit = {}
    private val reader by lazy {
        AdaptiveVehicleReader(
            base = FakeVehicleReader(standard),
            allowlist = allowlist,
            profiles = VehicleProfiles(File(temp.root, "profile.json")) { null },
            discover = { catalog },
            sample = { candidate ->
                sampled += candidate
                samples[candidate].also { afterRead() }
            },
        )
    }
    private val status by lazy { VehicleStatusReader(reader, allowlist) }
    private suspend fun row(candidate: VehicleCandidate) = reader.report()!!.rows.single { it.candidate == candidate }
    private suspend fun observe(candidate: VehicleCandidate, reading: Double) {
        samples[candidate] = reading
        reader.edit(version, candidate, Edit.OBSERVE, reading) { true }
    }

    @Test
    fun discoveryDoesNotExposeFingerprintOrReadValuesAndSampleRequiresMatchingPair() = runTest {
        val discovery = reader.query("discover", null, null)
        assertEquals(JsonPrimitive(2), discovery["candidate_count"])
        assertFalse(discovery.toString().contains(version))
        val list = reader.query("inspect", odo.field, null).getValue("candidates").jsonArray
        assertEquals(JsonPrimitive(odo.id), list.single().jsonObject["candidate_id"])
        assertEquals(JsonPrimitive("unknown_candidate"), reader.query("sample", fuel.field, odo.id)["status"])
        assertEquals(JsonPrimitive("unknown_candidate"), reader.query("sample", odo.field, 999)["status"])
        assertEquals(JsonPrimitive("unknown_operation"), reader.query("activate", fuel.field, fuel.id)["status"])
        assertTrue(sampled.isEmpty())

        val result = reader.query("sample", fuel.field, fuel.id)
        assertEquals(JsonPrimitive(22.0), result["sample"])
        assertEquals(JsonPrimitive("unverified_candidate"), result["status"])
        assertEquals(JsonPrimitive("conflict"), result["baseline_comparison"])
        val evidence = reader.query("validate", fuel.field, fuel.id)
        assertEquals(JsonPrimitive(0), evidence["instrument_checks"])
        assertFalse("sample" in evidence)
        assertEquals(listOf(fuel), sampled)
        assertEquals(15.0, status.read().fuelLiters!!, 0.0)
    }

    @Test
    fun matchingChangingStandardReadingsCannotBecomeIndependentInstrumentEvidence() = runTest {
        catalog = catalog.copy(candidates = listOf(odo))
        for (value in listOf(100.0, 102.0)) {
            standard[odo.field] = VehicleReading.Number(value)
            samples[odo] = value
            reader.compareNext()
        }
        assertEquals(AdaptationRow.Comparison.CHANGED_MATCH, row(odo).comparison)
        assertEquals(0, row(odo).checks)
        reader.edit(version, odo, Edit.ACTIVATE, null) { true }
        assertFalse(row(odo).active)
        samples[odo] = 999.0
        assertEquals(102.0, status.read().odometerKm!!, 0.0)
    }

    @Test
    fun distinctInstrumentReadingsAndExplicitActivationOverrideOnlyTheSelectedFieldUntilRollback() = runTest {
        observe(fuel, 22.0)
        observe(fuel, 22.0)
        reader.edit(version, fuel, Edit.ACTIVATE, null) { true }
        assertEquals(1, row(fuel).checks)
        assertFalse(row(fuel).active)
        observe(fuel, 21.0)
        assertEquals(2, row(fuel).checks)
        assertEquals(15.0, status.read().fuelLiters!!, 0.0)
        reader.edit(version, fuel, Edit.ACTIVATE, null) { true }
        assertTrue(row(fuel).active)
        val verified = status.read()
        assertEquals(21.0, verified.fuelLiters!!, 0.0)
        assertNull(verified.fuelPercent)
        assertEquals(100.0, verified.odometerKm!!, 0.0)
        samples.remove(fuel)
        assertNull(status.read().fuelLiters)
        reader.edit(version, fuel, Edit.ROLLBACK, null) { true }
        assertFalse(row(fuel).active)
        assertEquals(15.0, status.read().fuelLiters!!, 0.0)
    }

    @Test
    fun injectedMotionCandidateCannotReplaceTheTrustedGearOrSpeed() = runTest {
        val gear = VehicleCandidate(103, "OTHER_GEAR", "GEAR_SELECTION")
        catalog = catalog.copy(candidates = listOf(gear))
        observe(gear, 4.0)
        observe(gear, 8.0)
        reader.edit(version, gear, Edit.ACTIVATE, null) { true }
        assertTrue(sampled.isEmpty())
        assertNull(reader.supplemental(gear.field))
        assertEquals(VehicleMotion.Parked, status.readMotion())
        standard[gear.field] = VehicleReading.Number(8.0)
        assertEquals(VehicleMotion.Stopped, status.readMotion())
        standard.remove("PERF_VEHICLE_SPEED")
        assertEquals(VehicleMotion.Unknown, status.readMotion())
    }

    @Test
    fun startingToMoveDuringSamplingOrLosingUiAuthorizationBlocksChanges() = runTest {
        afterRead = { standard["PERF_VEHICLE_SPEED"] = VehicleReading.Number(-0.2) }
        observe(fuel, 22.0)
        assertEquals(VehicleMotion.Moving, status.readMotion())
        assertEquals(0, row(fuel).checks)
        standard["PERF_VEHICLE_SPEED"] = VehicleReading.Number(0.0)
        var allowed = true
        afterRead = { allowed = false }
        reader.edit(version, fuel, Edit.OBSERVE, 22.0) { allowed }
        assertFalse(allowed)
        assertEquals(0, row(fuel).checks)
        afterRead = {}
        observe(fuel, 22.0)
        observe(fuel, 21.0)
        standard["PERF_VEHICLE_SPEED"] = VehicleReading.Number(0.1)
        reader.edit(version, fuel, Edit.ACTIVATE, null) { true }
        assertFalse(row(fuel).active)
    }

    @Test
    fun firmwareChangeInvalidatesSelectionsEvenWhenCandidateIdsAreUnchanged() = runTest {
        observe(odo, 300.0)
        observe(odo, 302.0)
        reader.edit(version, odo, Edit.ACTIVATE, null) { true }
        assertEquals(302.0, status.read().odometerKm!!, 0.0)
        observe(fuel, 22.0)
        catalog = catalog.copy(fingerprint = "new-firmware")
        assertEquals(100.0, status.read().odometerKm!!, 0.0)
        assertFalse(row(odo).active)
        observe(fuel, 21.0) // stale editor still holds the previous version
        assertEquals(0, row(fuel).checks)
    }
}
