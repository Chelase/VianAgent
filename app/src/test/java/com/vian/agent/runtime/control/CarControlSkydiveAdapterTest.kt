package com.vian.agent.runtime.control

import com.vian.agent.core.control.BootstrapResult
import com.vian.agent.core.control.CarControlBackend
import com.vian.agent.core.control.CapturedScreen
import com.vian.agent.core.control.ControlAction
import com.vian.agent.core.control.ControlActionResult
import com.vian.agent.core.control.ControlBackendMode
import com.vian.agent.core.control.ControlBackendStatus
import com.vian.agent.core.control.InstalledAppInfo
import com.vian.agent.core.control.MediaCommand
import com.vian.agent.core.control.SafetyVerdict
import com.vian.agent.core.control.ScreenInspection
import com.vian.agent.core.control.UiBounds
import com.vian.agent.core.control.UiTreeNode
import com.vian.agent.core.control.UiTreeSnapshot
import com.vian.agent.core.control.UiTreeSource
import com.vian.agent.core.skydive.SkydiveBounds
import com.vian.agent.core.skydive.SkydiveDeviceAction
import com.vian.agent.core.skydive.SkydiveMediaCommand
import com.vian.agent.core.skydive.SkydiveNode
import com.vian.agent.core.skydive.SkydiveSafetyVerdict
import java.util.Base64
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CarControlSkydiveAdapterTest {

    private class FakeCarControlBackend : CarControlBackend {
        var backendStatus = ControlBackendStatus(
            mode = ControlBackendMode.ADB_AND_ACCESSIBILITY,
            adbConnected = true,
            accessibilityConnected = true,
            overlayGranted = true,
            detail = "ADB OK + A11y connected",
        )
        var inspectCalls = mutableListOf<Pair<Boolean, Boolean>>()
        var executedActions = mutableListOf<ControlAction>()
        var nextInspection: ScreenInspection = ScreenInspection(
            snapshot = UiTreeSnapshot(
                topPackage = "com.sgmw.navi",
                topActivity = ".activity.MainActivity",
                displayWidth = 1920,
                displayHeight = 1080,
                nodes = listOf(
                    UiTreeNode(
                        id = 1,
                        className = "android.widget.EditText",
                        packageName = "com.sgmw.navi",
                        text = "去哪儿",
                        contentDesc = "搜索目的地",
                        resourceId = "com.sgmw.navi:id/search",
                        bounds = UiBounds(120, 100, 680, 180),
                        clickable = true,
                        editable = true,
                        scrollable = false,
                        checkable = false,
                        checked = false,
                        enabled = true,
                        focused = false,
                    ),
                ),
                source = UiTreeSource.ACCESSIBILITY,
                timestampMs = 123456L,
                signature = "sig-navi-1",
            ),
            screenshot = CapturedScreen(
                jpegBytes = byteArrayOf(0x01, 0x02, 0x03, 0x04),
                width = 1024,
                height = 576,
                isLikelyBlack = false,
                somAnnotated = true,
            ),
            backendMode = ControlBackendMode.ADB_AND_ACCESSIBILITY,
        )
        var nextSafety: SafetyVerdict = SafetyVerdict.Allow
        var nextResult: ControlActionResult = ControlActionResult(
            success = true,
            summary = "Executed",
            via = "adb",
        )
        var failInspect: Boolean = false

        override suspend fun status(): ControlBackendStatus = backendStatus

        override suspend fun bootstrap(): BootstrapResult = BootstrapResult(
            adbConnected = true,
            overlayGranted = true,
            accessibilityBootstrapped = true,
            accessibilityConnected = true,
            imeEnabled = true,
        )

        override suspend fun inspectScreen(includeScreenshot: Boolean, drawSom: Boolean): ScreenInspection {
            inspectCalls += (includeScreenshot to drawSom)
            if (failInspect) throw IllegalStateException("boom")
            return if (includeScreenshot) nextInspection else nextInspection.copy(screenshot = null)
        }

        override suspend fun execute(action: ControlAction): ControlActionResult {
            executedActions += action
            return nextResult
        }

        override suspend fun captureScreenshot(drawSom: Boolean, nodes: List<UiTreeNode>): CapturedScreen? =
            nextInspection.screenshot

        override suspend fun listInstalledApps(): List<InstalledAppInfo> = emptyList()

        override suspend fun controlMedia(command: MediaCommand, volumeLevel: Int?): ControlActionResult = nextResult

        override fun checkSafety(
            action: ControlAction,
            targetNode: UiTreeNode?,
            topPackage: String?,
            isDriveRestricted: Boolean,
        ): SafetyVerdict = nextSafety

        override fun close() = Unit
    }

    @Test
    fun mapsBackendInfoAndScreenInspectionWithScreenshotHooks() = runTest {
        val backend = FakeCarControlBackend()
        val lifecycleEvents = mutableListOf<String>()
        val adapter = CarControlSkydiveAdapter(
            backend = backend,
            onBeforeScreenshot = { lifecycleEvents += "before" },
            onAfterScreenshot = { lifecycleEvents += "after" },
            safeViewportProvider = { _, _ -> SkydiveBounds(88, 80, 1920, 992) },
        )

        val info = adapter.backendInfo()
        assertTrue(info.available)
        assertEquals("Local ADB + Accessibility", info.modeLabel)
        assertTrue(info.adbReady)
        assertTrue(info.accessibilityReady)
        assertTrue(info.overlayReady)

        // 不截屏时不触发 hide/restore 钩子
        val noShot = adapter.inspectScreen(includeScreenshot = false, drawSom = false)
        assertTrue(lifecycleEvents.isEmpty())
        assertNull(noShot.screenshot)
        assertEquals("com.sgmw.navi", noShot.topPackage)
        assertEquals(1, noShot.nodes.size)
        assertEquals("去哪儿", noShot.nodes[0].text)
        assertEquals(SkydiveBounds(88, 80, 1920, 992), noShot.safeViewport)

        // 截屏时严格包裹 before -> inspect -> after，并把 JPEG 编成标准 Base64
        val withShot = adapter.inspectScreen(includeScreenshot = true, drawSom = true)
        assertEquals(listOf("before", "after"), lifecycleEvents)
        assertNotNull(withShot.screenshot)
        assertEquals(
            Base64.getEncoder().encodeToString(byteArrayOf(0x01, 0x02, 0x03, 0x04)),
            withShot.screenshot!!.jpegBase64,
        )
        assertTrue(withShot.screenshot!!.somAnnotated)
        assertFalse(withShot.screenshot!!.isLikelyBlack)
    }

    @Test
    fun afterScreenshotHookAlwaysRunsEvenWhenInspectThrows() = runTest {
        val backend = FakeCarControlBackend().apply { failInspect = true }
        var restored = false
        val adapter = CarControlSkydiveAdapter(
            backend = backend,
            onBeforeScreenshot = {},
            onAfterScreenshot = { restored = true },
        )

        val threw = runCatching { adapter.inspectScreen(includeScreenshot = true, drawSom = true) }.isFailure
        assertTrue(threw)
        assertTrue(restored)
    }

    @Test
    fun mapsAllActionsAndSafetyVerdictsOneToOne() = runTest {
        val backend = FakeCarControlBackend()
        val adapter = CarControlSkydiveAdapter(backend)
        val node = SkydiveNode(
            id = 7,
            className = "android.widget.Button",
            packageName = "com.sgmw.navi",
            text = "开始导航",
            bounds = SkydiveBounds(10, 20, 110, 80),
            clickable = true,
        )

        val actions: List<SkydiveDeviceAction> = listOf(
            SkydiveDeviceAction.TapElement(7, labelHint = "开始导航"),
            SkydiveDeviceAction.Tap(300, 400),
            SkydiveDeviceAction.LongPress(310, 410, durationMs = 750L),
            SkydiveDeviceAction.Swipe(100, 200, 300, 400, durationMs = 320L),
            SkydiveDeviceAction.InputText("虹桥火车站", elementId = 7, clearFirst = true, submit = true),
            SkydiveDeviceAction.KeyEvent("BACK"),
            SkydiveDeviceAction.LaunchApp("高德导航"),
            SkydiveDeviceAction.OpenUri("androidauto://navi"),
            SkydiveDeviceAction.MediaControl(SkydiveMediaCommand.VOLUME_SET, volume = 9),
            SkydiveDeviceAction.Wait(500L),
        )

        actions.forEach { action ->
            val outcome = adapter.execute(action, resolvedTarget = node)
            assertTrue(outcome.success)
        }

        assertEquals(actions.size, backend.executedActions.size)
        assertEquals(ControlAction.TapElement(7, "开始导航"), backend.executedActions[0])
        assertEquals(ControlAction.Tap(300, 400, "开始导航"), backend.executedActions[1])
        assertEquals(ControlAction.LongPress(310, 410, 750L, "开始导航"), backend.executedActions[2])
        assertEquals(ControlAction.Swipe(100, 200, 300, 400, 320L), backend.executedActions[3])
        assertEquals(ControlAction.InputText("虹桥火车站", 7, clearExisting = true, submit = true), backend.executedActions[4])
        assertEquals(ControlAction.KeyEvent("BACK"), backend.executedActions[5])
        assertEquals(ControlAction.LaunchApp("高德导航"), backend.executedActions[6])
        assertEquals(ControlAction.OpenUri("androidauto://navi"), backend.executedActions[7])
        assertEquals(ControlAction.MediaControl(MediaCommand.VOLUME_SET, 9), backend.executedActions[8])
        assertEquals(ControlAction.Wait(500L), backend.executedActions[9])

        backend.nextSafety = SafetyVerdict.Allow
        assertEquals(SkydiveSafetyVerdict.Allow, adapter.checkSafety(actions[0], node, "com.sgmw.navi", false))

        backend.nextSafety = SafetyVerdict.RequireConfirm("需要确认")
        assertEquals(
            SkydiveSafetyVerdict.RequireConfirm("需要确认"),
            adapter.checkSafety(actions[0], node, "com.sgmw.navi", false),
        )

        backend.nextSafety = SafetyVerdict.Block("DriveRestricted: 禁止驾驶操作")
        assertEquals(
            SkydiveSafetyVerdict.Block("DriveRestricted: 禁止驾驶操作"),
            adapter.checkSafety(actions[0], node, "com.sgmw.navi", true),
        )
    }

    @Test
    fun allowScreenshotsFalseSuppressesScreenshotRequests() = runTest {
        val backend = FakeCarControlBackend()
        val adapter = CarControlSkydiveAdapter(
            backend = backend,
            allowScreenshots = { false },
        )

        val state = adapter.inspectScreen(includeScreenshot = true, drawSom = true)
        assertEquals(listOf(false to false), backend.inspectCalls)
        assertNull(state.screenshot)
    }
}
