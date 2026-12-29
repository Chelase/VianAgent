package com.vian.agent.system.vehicle

import java.io.File
import java.security.KeyStoreException
import javax.crypto.KeyGenerator
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class VehicleProfilesTest {
    @get:Rule val temp = TemporaryFolder()
    private val file by lazy { File(temp.root, "vehicle/profile.json") }
    private val key = KeyGenerator.getInstance("AES").generateKey()
    private val car = "test-vehicle-firmware"
    private val soc = VehicleCandidate(101, "TEST_SOC", "BATTERY_PERCENT")
    private val odo = VehicleCandidate(102, "TEST_ODOMETER", "PERF_ODOMETER", 0.001)
    private fun reopen() = VehicleProfiles(file) { key }
    private fun VehicleProfiles.enable(candidate: VehicleCandidate) {
        observe(car, candidate, 48.0, 48.0)
        observe(car, candidate, 51.0, 51.0)
        assertTrue(activate(car, candidate))
    }

    @Test
    fun twoDistinctMatchingSamplesAndExplicitApprovalSurviveRestarts() {
        val first = reopen()
        first.observe(car, odo, 28641.375, 28641.4)
        assertFalse(first.activate(car, odo))
        val saved = Json.parseToJsonElement(file.readText()).jsonObject
        assertEquals(setOf("profile", "evidence"), saved.keys)
        assertFalse(saved.getValue("profile").toString().contains("28641"))
        val second = reopen()
        assertEquals(1, second.pending(car, odo))
        second.observe(car, odo, 28641.375, 28641.4)
        second.observe(car, odo, 28641.49, 28641.5)
        assertEquals(1, second.pending(car, odo))
        second.observe(car, odo, 28643.125, 28643.1)
        val verified = reopen()
        assertEquals(2, verified.pending(car, odo))
        assertNull(verified.active(car, odo.field))
        assertFalse(verified.activate(car, odo.copy(scale = 1.0)))
        assertTrue(verified.activate(car, odo))
        assertEquals(odo, reopen().active(car, odo.field))
        assertEquals(0, reopen().pending(car, odo))
    }

    @Test
    fun changedReferenceWithoutSignalChangeDoesNotVerify() {
        val profiles = reopen()
        profiles.observe(car, soc, 50.5, 50.0)
        profiles.observe(car, soc, 50.5, 51.0)
        assertFalse(profiles.activate(car, soc))
        profiles.observe(car, soc, 49.5, 50.0)
        profiles.observe(car, soc, 50.5, 50.0)
        assertFalse(profiles.activate(car, soc))
    }

    @Test
    fun inconsistentDeltasRollbackOdometerAndMissingReferencesResetEvidence() {
        val profiles = reopen()
        profiles.observe(car, soc, 15.5, 15.0)
        profiles.observe(car, soc, 17.5, 18.0)
        assertEquals(0, profiles.pending(car, soc))
        profiles.observe(car, odo, 300.0, 300.0)
        profiles.observe(car, odo, 298.0, 298.0)
        assertEquals(0, profiles.pending(car, odo))
        profiles.observe(car, soc, 68.0, 68.0)
        profiles.observe(car, soc, 66.0, Double.NaN)
        assertEquals(0, reopen().pending(car, soc))
    }

    @Test
    fun supportsSevenDisplayFieldsOnlyAndRejectsInvalidUnitsAndBounds() {
        val profiles = reopen()
        for ((field, max) in mapOf(
            "FUEL_PERCENT" to 100.0, "BATTERY_PERCENT" to 100.0, "FUEL_LITERS" to 300.0,
            "EV_RANGE_KM" to 3000.0, "FUEL_RANGE_KM" to 5000.0, "RANGE_KM" to 8000.0,
            "PERF_ODOMETER" to 5_000_000.0,
        )) {
            assertTrue(profiles.accepts(field, 0.0))
            assertTrue(profiles.accepts(field, max))
            for (bad in listOf(-0.1, max + 0.1, Double.NaN, Double.POSITIVE_INFINITY)) {
                assertFalse(profiles.accepts(field, bad))
            }
        }
        for (field in listOf("GEAR_SELECTION", "PARKING_BRAKE_ON", "MOTION_STATE", "SPEED_KMH", "UNKNOWN")) {
            val unsafe = soc.copy(field = field)
            assertFalse(profiles.accepts(field, 0.0))
            profiles.observe(car, unsafe, 0.0, 0.0)
            profiles.observe(car, unsafe, 1.0, 1.0)
            assertFalse(profiles.activate(car, unsafe))
        }
        for (bad in listOf(soc.copy(id = 0), soc.copy(name = ""), soc.copy(scale = 0.001), odo.copy(scale = Double.NaN))) {
            profiles.observe(car, bad, 20.0, 20.0)
            assertEquals(0, profiles.pending(car, bad))
        }
        assertFalse(file.exists())
    }

    @Test
    fun literScaleUsesFinerToleranceThanPercent() {
        val fuel = VehicleCandidate(103, "TEST_FUEL_ML", "FUEL_LITERS", 0.001)
        val profiles = reopen()
        profiles.observe(car, fuel, 32.3, 32.5)
        assertEquals(0, profiles.pending(car, fuel))
        profiles.observe(car, fuel, 31.8, 31.8)
        profiles.observe(car, fuel, 31.6, 31.6)
        assertTrue(profiles.activate(car, fuel))
    }

    @Test
    fun oneLevelRollbackPersistsAndConflictingSignalCannotBeRestored() {
        val profiles = reopen()
        val other = soc.copy(name = "OTHER_SOC", id = 202)
        profiles.enable(odo)
        profiles.enable(soc)
        profiles.enable(other)
        assertEquals(other, reopen().active(car, soc.field))
        assertTrue(profiles.rollback(car, soc.field))
        assertEquals(soc, reopen().active(car, soc.field))
        profiles.enable(other)
        profiles.observe(car, other, 42.0, 65.0)
        assertNull(reopen().active(car, soc.field))
        assertTrue(profiles.rollback(car, soc.field))
        assertEquals(soc, reopen().active(car, soc.field))
        assertTrue(profiles.rollback(car, soc.field))
        assertFalse(profiles.rollback(car, soc.field))
        assertNull(reopen().active(car, soc.field))
        assertEquals(odo, reopen().active(car, odo.field))
    }

    @Test
    fun changedFirmwareInvalidatesHistoryAndPendingPoints() {
        val profiles = reopen()
        profiles.enable(odo)
        profiles.observe(car, soc, 65.0, 65.0)
        val updated = reopen()
        assertNull(updated.active("new-build", odo.field))
        assertEquals(0, updated.pending("new-build", soc))
        assertFalse(updated.rollback("new-build", odo.field))
        assertNull(reopen().active(car, odo.field))
        assertEquals(0, reopen().pending(car, soc))
    }

    @Test
    fun keystoreFailureKeepsOnlyMappingsOnDisk() {
        val profiles = VehicleProfiles(file) { throw KeyStoreException("offline") }
        assertTrue(profiles.observe(car, odo, 19743.0, 19743.0).contains("内存"))
        assertEquals(1, profiles.pending(car, odo))
        assertFalse(file.readText().contains("19743"))
        assertEquals(0, VehicleProfiles(file) { null }.pending(car, odo))
        profiles.observe(car, odo, 19745.0, 19745.0)
        assertTrue(profiles.activate(car, odo))
        assertEquals(odo, VehicleProfiles(file) { null }.active(car, odo.field))
        file.writeText(file.readText().replace("TEST_ODOMETER", "OTHER_ODOMETER"))
        assertNull(VehicleProfiles(file) { null }.active(car, odo.field))
    }

    @Test
    fun tamperingWrongKeysOversizedOrMalformedFilesFailClosed() {
        reopen().enable(soc)
        val wrongKey = KeyGenerator.getInstance("AES").generateKey()
        assertNull(VehicleProfiles(file) { wrongKey }.active(car, soc.field))
        val saved = file.readText()
        file.writeText(saved.substringBefore(",\"evidence\"") + "}")
        assertNull(reopen().active(car, soc.field))
        file.writeText(saved.replace("TEST_SOC", "OTHER_SOC"))
        assertNull(reopen().active(car, soc.field))
        file.writeText("{")
        assertNull(reopen().active(car, soc.field))
        file.writeText("x".repeat(65536))
        assertNull(reopen().active(car, soc.field))
        reopen().enable(soc)
        assertEquals(soc, reopen().active(car, soc.field))
    }

    @Test
    fun failedAtomicWriteNeverReportsSuccessfulActivation() {
        val invalid = File(temp.newFile(), "unwritable.json")
        val profiles = VehicleProfiles(invalid) { key }
        profiles.observe(car, soc, 28.0, 28.0)
        profiles.observe(car, soc, 26.0, 26.0)
        assertFalse(profiles.activate(car, soc))
        assertNull(profiles.active(car, soc.field))
    }
}
