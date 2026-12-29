package com.vian.agent.core.update

import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class UpdateMonitorTest {
    private val release = UpdateManifest(10701, "1.7.1", "https://github.com/Chelase/VianAgent/a.apk", "a".repeat(64))
    private val available = UpdateOutcome.Available(release)
    private var now = 1_800_000_000_000L
    private var online = true
    private var calls = 0
    private var answer: UpdateOutcome = available
    private var gate: CompletableDeferred<Unit>? = null
    private val checker = object : UpdateChecker {
        override suspend fun check(): UpdateOutcome {
            calls++
            gate?.await()
            return answer
        }
    }
    private val store = object : UpdateStore {
        var history = UpdateHistory()
        override suspend fun read() = history
        override suspend fun write(history: UpdateHistory) {
            this.history = history
        }
    }

    private suspend fun monitor(version: Int = 10700, supported: Boolean = true) =
        UpdateMonitor(version, supported, checker, store, now = { now }, online = { online }).also { it.restore() }

    @Test
    fun successfulCheckThrottlesResumesAndRestartsForAnHour() = runTest {
        val first = monitor()
        assertEquals(true, first.state.value.autoCheckEnabled)
        first.check()
        first.check()
        now += 3_599_999
        val restarted = monitor()
        restarted.check()
        assertEquals(1, calls)
        assertEquals(available, restarted.state.value.outcome)
        now++
        restarted.check()
        assertEquals(2, calls)
    }

    @Test
    fun offlineSkipDoesNotDelayNextCheckAndFailureBacksOffForFifteenMinutes() = runTest {
        val app = monitor()
        online = false
        app.check()
        assertEquals(0, calls)
        online = true
        answer = UpdateOutcome.Failed(UpdateFailure.NETWORK)
        app.check()
        assertNull(app.state.value.outcome)
        assertNull(app.state.value.manualFailure)
        now += 899_999
        val restarted = monitor()
        restarted.check()
        assertEquals(1, calls)
        now++
        restarted.check()
        assertEquals(2, calls)
    }

    @Test
    fun clockRollbackAndAppUpgradeAllowNewChecks() = runTest {
        val app = monitor()
        app.check()
        now--
        app.check()
        assertEquals(2, calls)
        val upgraded = monitor(version = release.versionCode)
        assertFalse(upgraded.state.value.outcome is UpdateOutcome.Available)
        answer = UpdateOutcome.UpToDate
        upgraded.check()
        assertEquals(3, calls)
        assertNull(store.history.available)
    }

    @Test
    fun restoreRevalidatesCachedSourceAndChecksum() = runTest {
        for (invalid in listOf(release.copy(apkUrl = "https://example.org/a.apk"), release.copy(sha256 = ""))) {
            store.history = UpdateHistory(localVersion = 10700, checkedAt = now, available = invalid)
            assertFalse(monitor().state.value.outcome is UpdateOutcome.Available)
        }
    }

    @Test
    fun manualCheckBypassesThrottleAndPersistedOptOut() = runTest {
        val app = monitor()
        app.check()
        app.check(manual = true)
        assertEquals(2, calls)
        app.setEnabled(false)
        now += 3_600_000
        val restarted = monitor()
        assertEquals(false, restarted.state.value.autoCheckEnabled)
        restarted.check()
        assertEquals(2, calls)
        restarted.check(manual = true)
        assertEquals(3, calls)
        assertFalse(store.history.enabled)
        restarted.setEnabled(true)
        restarted.check()
        assertEquals(4, calls)
    }

    @Test
    fun unavailablePreferencesPreventAutomaticTrafficButAllowManualChecks() = runTest {
        val inaccessible = object : UpdateStore {
            override suspend fun read(): UpdateHistory = throw IOException()
            override suspend fun write(history: UpdateHistory) = error("unknown preferences must not be overwritten")
        }
        val app = UpdateMonitor(10700, true, checker, inaccessible)
        app.check()
        assertEquals(0, calls)
        assertNull(app.state.value.autoCheckEnabled)
        app.check(manual = true)
        assertEquals(1, calls)
        assertEquals(available, app.state.value.outcome)
    }

    @Test
    fun unsupportedBuildHasOnlyManualChecks() = runTest {
        val app = monitor(supported = false)
        assertNull(app.state.value.autoCheckEnabled)
        app.check()
        assertEquals(0, calls)
        answer = UpdateOutcome.Failed(UpdateFailure.BAD_MANIFEST)
        app.check(manual = true)
        assertEquals(1, calls)
        assertEquals(answer, app.state.value.outcome)
    }

    @Test
    fun failuresPreserveVerifiedOfferUntilSuccessfulRefresh() = runTest {
        val app = monitor()
        app.check()
        now += 3_600_000
        answer = UpdateOutcome.Failed(UpdateFailure.NETWORK)
        app.check()
        assertEquals(available, app.state.value.outcome)
        assertNull(app.state.value.manualFailure)
        app.check(manual = true)
        assertEquals(UpdateFailure.NETWORK, app.state.value.manualFailure)
        assertEquals(available, app.state.value.outcome)
        assertEquals(available, monitor().state.value.outcome)
        answer = UpdateOutcome.UpToDate
        app.check(manual = true)
        assertNull(app.state.value.manualFailure)
        assertEquals(UpdateOutcome.UpToDate, app.state.value.outcome)
        assertNull(store.history.available)
    }

    @Test
    fun foregroundAndScheduledChecksShareOneRequest() = runTest {
        val app = monitor()
        val pending = CompletableDeferred<Unit>().also { gate = it }
        val checks = List(2) { launch(start = CoroutineStart.UNDISPATCHED) { app.check() } }
        pending.complete(Unit)
        checks.forEach { it.join() }
        assertEquals(1, calls)
        assertEquals(available, app.state.value.outcome)
    }

    @Test
    fun cancelledCheckCanBeRetriedImmediately() = runTest {
        val app = monitor()
        gate = CompletableDeferred()
        val job = launch(start = CoroutineStart.UNDISPATCHED) { app.check() }
        job.cancelAndJoin()
        assertFalse(app.state.value.checking)
        gate = null
        app.check()
        assertEquals(2, calls)
        assertEquals(available, app.state.value.outcome)
    }

    @Test
    fun turningOffAutomaticChecksDiscardsPendingResponse() = runTest {
        val app = monitor()
        val pending = CompletableDeferred<Unit>().also { gate = it }
        val job = launch(start = CoroutineStart.UNDISPATCHED) { app.check() }
        assertEquals(1, calls)
        app.setEnabled(false)
        pending.complete(Unit)
        job.join()
        assertFalse(app.state.value.checking)
        assertNull(app.state.value.outcome)
        assertNull(store.history.available)
        assertFalse(store.history.enabled)
    }
}
