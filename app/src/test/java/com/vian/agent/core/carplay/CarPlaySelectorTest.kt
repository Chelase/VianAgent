package com.vian.agent.core.carplay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CarPlaySelectorTest {

    private fun info(
        spec: CarPlayReceiverSpec,
        state: ReceiverInstallState,
    ) = CarPlayReceiverInfo(spec = spec, state = state)

    private fun customSpec(pkg: String = "com.oem.carplay", name: String = pkg) =
        CarPlayReceiverSpec(packageName = pkg, displayName = name, supportsEmbedMap = false)

    @Test
    fun autoSelectFollowsPriorityOrderEvenWhenInputUnsorted() {
        val custom = info(customSpec(), ReceiverInstallState.READY)
        val autoKit = info(KnownCarPlayReceivers.AUTOKIT, ReceiverInstallState.READY)
        val diPlayTest = info(KnownCarPlayReceivers.DIPLAY_TEST, ReceiverInstallState.READY)
        val diPlay = info(KnownCarPlayReceivers.DIPLAY, ReceiverInstallState.READY)

        // All ready in reverse order -> DiPlay wins.
        val pick1 = CarPlaySelector.resolveActiveReceiver(
            receivers = listOf(custom, autoKit, diPlayTest, diPlay),
            preferredPackage = null,
        )
        assertEquals(KnownCarPlayReceivers.DIPLAY.packageName, pick1?.spec?.packageName)

        // DiPlay not installed -> DiPlay Test wins.
        val pick2 = CarPlaySelector.resolveActiveReceiver(
            receivers = listOf(
                custom,
                autoKit,
                diPlayTest,
                info(KnownCarPlayReceivers.DIPLAY, ReceiverInstallState.NOT_INSTALLED),
            ),
            preferredPackage = "   ",
        )
        assertEquals(KnownCarPlayReceivers.DIPLAY_TEST.packageName, pick2?.spec?.packageName)

        // DiPlay disabled, DiPlay Test launch unavailable -> AutoKit wins.
        val pick3 = CarPlaySelector.resolveActiveReceiver(
            receivers = listOf(
                custom,
                autoKit,
                info(KnownCarPlayReceivers.DIPLAY_TEST, ReceiverInstallState.LAUNCH_UNAVAILABLE),
                info(KnownCarPlayReceivers.DIPLAY, ReceiverInstallState.DISABLED),
            ),
            preferredPackage = null,
        )
        assertEquals(KnownCarPlayReceivers.AUTOKIT.packageName, pick3?.spec?.packageName)

        // Only Custom ready -> Custom wins.
        val pick4 = CarPlaySelector.resolveActiveReceiver(
            receivers = listOf(
                info(KnownCarPlayReceivers.DIPLAY, ReceiverInstallState.NOT_INSTALLED),
                info(KnownCarPlayReceivers.DIPLAY_TEST, ReceiverInstallState.NOT_INSTALLED),
                info(KnownCarPlayReceivers.AUTOKIT, ReceiverInstallState.DISABLED),
                custom,
            ),
            preferredPackage = null,
        )
        assertEquals("com.oem.carplay", pick4?.spec?.packageName)
    }

    @Test
    fun autoSelectReturnsNullWhenNoReceiverReady() {
        val receivers = listOf(
            info(KnownCarPlayReceivers.DIPLAY, ReceiverInstallState.NOT_INSTALLED),
            info(KnownCarPlayReceivers.DIPLAY_TEST, ReceiverInstallState.DISABLED),
            info(KnownCarPlayReceivers.AUTOKIT, ReceiverInstallState.LAUNCH_UNAVAILABLE),
        )
        assertNull(CarPlaySelector.resolveActiveReceiver(receivers, preferredPackage = null))
    }

    @Test
    fun preferredPackageOverridesAutoPriorityWhenReady() {
        val receivers = listOf(
            info(KnownCarPlayReceivers.DIPLAY, ReceiverInstallState.READY),
            info(KnownCarPlayReceivers.AUTOKIT, ReceiverInstallState.READY),
        )
        val selected = CarPlaySelector.resolveActiveReceiver(
            receivers = receivers,
            preferredPackage = "  ${KnownCarPlayReceivers.AUTOKIT.packageName}  ",
        )
        assertNotNull(selected)
        assertEquals(KnownCarPlayReceivers.AUTOKIT.packageName, selected!!.spec.packageName)
        assertTrue(selected.isReady)
    }

    @Test
    fun preferredPackageReturnsUnavailableKnownOrCustomEntrySoUiExplainsReason() {
        val customDisabled = info(customSpec("com.oem.carplay"), ReceiverInstallState.DISABLED)
        val autoKitMissing = info(KnownCarPlayReceivers.AUTOKIT, ReceiverInstallState.NOT_INSTALLED)
        val receivers = listOf(
            info(KnownCarPlayReceivers.DIPLAY, ReceiverInstallState.READY),
            autoKitMissing,
            customDisabled,
        )

        val pickedKnown = CarPlaySelector.resolveActiveReceiver(
            receivers = receivers,
            preferredPackage = KnownCarPlayReceivers.AUTOKIT.packageName,
        )
        assertEquals(autoKitMissing, pickedKnown)
        assertFalse(pickedKnown!!.isReady)

        val pickedCustom = CarPlaySelector.resolveActiveReceiver(
            receivers = receivers,
            preferredPackage = "com.oem.carplay",
        )
        assertEquals(customDisabled, pickedCustom)
        assertEquals(ReceiverInstallState.DISABLED, pickedCustom!!.state)
    }

    @Test
    fun stalePreferredPackageAbsentFromListFallsBackToAutoPriority() {
        val diPlayTest = info(KnownCarPlayReceivers.DIPLAY_TEST, ReceiverInstallState.READY)
        val autoKit = info(KnownCarPlayReceivers.AUTOKIT, ReceiverInstallState.READY)

        val picked = CarPlaySelector.resolveActiveReceiver(
            receivers = listOf(autoKit, diPlayTest),
            preferredPackage = "com.removed.custom.carplay",
        )
        assertEquals(diPlayTest, picked)
    }

    @Test
    fun buildCandidateListTrimsAndDeduplicatesCustomPackage() {
        val known = listOf(
            info(KnownCarPlayReceivers.DIPLAY, ReceiverInstallState.READY),
            info(KnownCarPlayReceivers.DIPLAY_TEST, ReceiverInstallState.NOT_INSTALLED),
            info(KnownCarPlayReceivers.AUTOKIT, ReceiverInstallState.NOT_INSTALLED),
        )

        // Blank custom package adds nothing.
        val blankList = CarPlaySelector.buildCandidateList(known, "   ", ReceiverInstallState.READY)
        assertEquals(3, blankList.size)

        // Custom matching known package (with surrounding whitespace) is deduplicated.
        val dupList = CarPlaySelector.buildCandidateList(
            knownStatuses = known,
            customPackage = "  com.shihab.diplay  ",
            customStatus = ReceiverInstallState.DISABLED,
        )
        assertEquals(3, dupList.size)
        assertEquals(ReceiverInstallState.READY, dupList.first().state)

        // Distinct custom package is trimmed and appended with explicit status.
        val withCustom = CarPlaySelector.buildCandidateList(
            knownStatuses = known,
            customPackage = "  com.oem.carplay  ",
            customStatus = ReceiverInstallState.READY,
        )
        assertEquals(4, withCustom.size)
        val added = withCustom.last()
        assertEquals("com.oem.carplay", added.spec.packageName)
        assertEquals("com.oem.carplay", added.spec.displayName)
        assertFalse(added.spec.supportsEmbedMap)
        assertEquals(ReceiverInstallState.READY, added.state)

        // Null customStatus falls back honestly to NOT_INSTALLED.
        val nullStatus = CarPlaySelector.buildCandidateList(
            knownStatuses = known,
            customPackage = "com.unknown.box",
            customStatus = null,
            customDisplayName = "OEM CarPlay",
        )
        assertEquals(4, nullStatus.size)
        assertEquals("OEM CarPlay", nullStatus.last().spec.displayName)
        assertEquals(ReceiverInstallState.NOT_INSTALLED, nullStatus.last().state)
    }

    @Test
    fun deriveConnectionStateStrictlyDistinguishesLaunchedFromStreamActive() {
        val diPlayReady = info(KnownCarPlayReceivers.DIPLAY, ReceiverInstallState.READY)
        val diPlayDisabled = info(KnownCarPlayReceivers.DIPLAY, ReceiverInstallState.DISABLED)

        // Missing or non-ready receiver is always NO_RECEIVER even if streamActiveObserved is stale true.
        assertEquals(
            CarPlayConnectionState.NO_RECEIVER,
            CarPlaySelector.deriveConnectionState(
                activeReceiver = null,
                lastLaunchedPackage = KnownCarPlayReceivers.DIPLAY.packageName,
                streamActiveObserved = true,
            ),
        )
        assertEquals(
            CarPlayConnectionState.NO_RECEIVER,
            CarPlaySelector.deriveConnectionState(
                activeReceiver = diPlayDisabled,
                lastLaunchedPackage = KnownCarPlayReceivers.DIPLAY.packageName,
                streamActiveObserved = true,
            ),
        )

        // Ready receiver, not launched, no stream signal -> READY.
        assertEquals(
            CarPlayConnectionState.READY,
            CarPlaySelector.deriveConnectionState(
                activeReceiver = diPlayReady,
                lastLaunchedPackage = null,
                streamActiveObserved = false,
            ),
        )

        // Ready receiver, DIFFERENT package was launched -> stays READY.
        assertEquals(
            CarPlayConnectionState.READY,
            CarPlaySelector.deriveConnectionState(
                activeReceiver = diPlayReady,
                lastLaunchedPackage = KnownCarPlayReceivers.AUTOKIT.packageName,
                streamActiveObserved = false,
            ),
        )

        // Ready receiver launched without verified stream signal -> APP_LAUNCHED (never STREAM_ACTIVE).
        assertEquals(
            CarPlayConnectionState.APP_LAUNCHED,
            CarPlaySelector.deriveConnectionState(
                activeReceiver = diPlayReady,
                lastLaunchedPackage = KnownCarPlayReceivers.DIPLAY.packageName,
                streamActiveObserved = false,
            ),
        )

        // Only when streamActiveObserved == true does state become STREAM_ACTIVE.
        assertEquals(
            CarPlayConnectionState.STREAM_ACTIVE,
            CarPlaySelector.deriveConnectionState(
                activeReceiver = diPlayReady,
                lastLaunchedPackage = null,
                streamActiveObserved = true,
            ),
        )
        assertEquals(
            CarPlayConnectionState.STREAM_ACTIVE,
            CarPlaySelector.deriveConnectionState(
                activeReceiver = diPlayReady,
                lastLaunchedPackage = KnownCarPlayReceivers.DIPLAY.packageName,
                streamActiveObserved = true,
            ),
        )
    }

    @Test
    fun defaultCapabilitiesAreHonestUnknownAndReceiverHelpersAreConsistent() {
        val defaultCaps = CarPlayCapabilities()
        assertEquals(CapabilitySupport.UNKNOWN, defaultCaps.usbHost)
        assertEquals(CapabilitySupport.UNKNOWN, defaultCaps.bluetooth)
        assertEquals(CapabilitySupport.UNKNOWN, defaultCaps.wifi)
        assertEquals(CapabilitySupport.UNKNOWN, defaultCaps.wifi5Ghz)
        assertFalse(defaultCaps.embedMapSupported)

        val defaultSnapshot = CarPlayUiSnapshot()
        assertEquals(CarPlayConnectionState.NO_RECEIVER, defaultSnapshot.connectionState)
        assertFalse(defaultSnapshot.streamActiveObserved)
        assertNull(defaultSnapshot.activeReceiver)
        assertNull(defaultSnapshot.preferredPackage)

        assertTrue(info(KnownCarPlayReceivers.DIPLAY, ReceiverInstallState.READY).isReady)
        assertTrue(info(KnownCarPlayReceivers.DIPLAY, ReceiverInstallState.READY).isInstalled)
        assertFalse(info(KnownCarPlayReceivers.DIPLAY, ReceiverInstallState.DISABLED).isReady)
        assertTrue(info(KnownCarPlayReceivers.DIPLAY, ReceiverInstallState.DISABLED).isInstalled)
        assertFalse(info(KnownCarPlayReceivers.DIPLAY, ReceiverInstallState.LAUNCH_UNAVAILABLE).isReady)
        assertTrue(info(KnownCarPlayReceivers.DIPLAY, ReceiverInstallState.LAUNCH_UNAVAILABLE).isInstalled)
        assertFalse(info(KnownCarPlayReceivers.DIPLAY, ReceiverInstallState.NOT_INSTALLED).isReady)
        assertFalse(info(KnownCarPlayReceivers.DIPLAY, ReceiverInstallState.NOT_INSTALLED).isInstalled)

        assertEquals(KnownCarPlayReceivers.DIPLAY, KnownCarPlayReceivers.findByPackage("com.shihab.diplay"))
        assertEquals(KnownCarPlayReceivers.DIPLAY_TEST, KnownCarPlayReceivers.findByPackage("com.shihab.diplay.hudtest"))
        assertEquals(KnownCarPlayReceivers.AUTOKIT, KnownCarPlayReceivers.findByPackage("cn.manstep.phonemirrorBox"))
        assertNull(KnownCarPlayReceivers.findByPackage("com.example.unknown"))
    }
}
