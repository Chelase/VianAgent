package com.vian.agent.core.control

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ControlSafetyGuardTest {

    private fun node(
        text: String = "",
        desc: String = "",
        resId: String = "",
        pkg: String = "com.sgmw.launcher",
    ) = UiTreeNode(
        id = 1,
        className = "android.widget.Button",
        packageName = pkg,
        text = text,
        contentDesc = desc,
        resourceId = resId,
        bounds = UiBounds(100, 100, 300, 180),
        clickable = true,
        editable = false,
        scrollable = false,
        checkable = false,
        checked = false,
        enabled = true,
        focused = false,
    )

    @Test
    fun hardBlocksDestructiveAndPrivilegedShellCommands() {
        val dangerous = listOf(
            "reboot",
            "su -c id",
            "dd if=/dev/zero of=/dev/block/sda",
            "rm -rf /data/local/tmp",
            "fastboot reboot",
            "pm uninstall com.sgmw.navi",
            "pm disable-user com.android.systemui",
            "cmd car_service set-power off",
            "service call car_service 1 i32 1",
            "input tap 100 100; reboot",
            "echo hi && su",
            "echo $(id)",
        )
        for (cmd in dangerous) {
            val verdict = ControlSafetyGuard.evaluateRawShell(cmd)
            assertTrue("Expected Block for '$cmd', got $verdict", verdict is SafetyVerdict.Block)
        }

        assertEquals(SafetyVerdict.Allow, ControlSafetyGuard.evaluateRawShell("input tap 500 500"))
        assertEquals(SafetyVerdict.Allow, ControlSafetyGuard.evaluateRawShell("dumpsys window displays"))
    }

    @Test
    fun hardBlocksVehicleSafetyAndDestructiveUiTargets() {
        val blockedLabels = listOf("恢复出厂设置", "电子手刹", "关闭ESP", "卸载应用", "重启车机", "Factory Reset")
        for (label in blockedLabels) {
            val verdict = ControlSafetyGuard.evaluate(
                action = ControlAction.TapElement(1, label),
                targetNode = node(text = label, pkg = "com.sgmw.vehiclesettings"),
                topPackage = "com.sgmw.vehiclesettings",
                isDriveRestricted = false,
            )
            assertTrue("Expected Block for '$label', got $verdict", verdict is SafetyVerdict.Block)
        }

        assertTrue(ControlSafetyGuard.evaluate(ControlAction.KeyEvent("POWER")) is SafetyVerdict.Block)
        assertTrue(ControlSafetyGuard.evaluate(ControlAction.KeyEvent("26")) is SafetyVerdict.Block)
        assertTrue(ControlSafetyGuard.evaluate(ControlAction.OpenUri("file:///dev/block/sda")) is SafetyVerdict.Block)
    }

    @Test
    fun sensitiveActionsRequireConfirmWhenParkedAndBlockWhenDriving() {
        val sensitiveCases = listOf(
            Triple(ControlAction.OpenUri("tel:10086"), null, "com.sgmw.phone"),
            Triple(ControlAction.LaunchApp("电话"), null, "com.sgmw.launcher"),
            Triple(ControlAction.TapElement(1, "拨打"), node(text = "拨打", pkg = "com.sgmw.phone"), "com.sgmw.phone"),
            Triple(ControlAction.TapElement(1, "发送"), node(text = "发送", pkg = "com.tencent.mm"), "com.tencent.mm"),
            Triple(ControlAction.TapElement(1, "立即支付"), node(text = "立即支付", pkg = "com.xingin.xhs"), "com.xingin.xhs"),
            Triple(ControlAction.TapElement(1, "删除记录"), node(text = "删除记录", pkg = "com.sgmw.navi"), "com.sgmw.navi"),
            Triple(ControlAction.TapElement(1, "车门锁"), node(text = "车门锁", pkg = "com.sgmw.vehiclesettings"), "com.sgmw.vehiclesettings"),
            Triple(ControlAction.InputText("123456", elementId = 1), node(text = "请输入支付密码", pkg = "com.xingin.xhs"), "com.xingin.xhs"),
        )

        for ((action, target, topPkg) in sensitiveCases) {
            val parkedVerdict = ControlSafetyGuard.evaluate(
                action = action,
                targetNode = target,
                topPackage = topPkg,
                isDriveRestricted = false,
            )
            assertTrue(
                "Expected RequireConfirm while parked for $action, got $parkedVerdict",
                parkedVerdict is SafetyVerdict.RequireConfirm,
            )

            val drivingVerdict = ControlSafetyGuard.evaluate(
                action = action,
                targetNode = target,
                topPackage = topPkg,
                isDriveRestricted = true,
            )
            assertTrue(
                "Expected Block(DriveRestricted) while driving for $action, got $drivingVerdict",
                drivingVerdict is SafetyVerdict.Block && drivingVerdict.reason.startsWith("DriveRestricted"),
            )
        }
    }

    @Test
    fun safeInfotainmentActionsAreAllowed() {
        val safeActions = listOf(
            ControlAction.LaunchApp("高德导航"),
            ControlAction.LaunchApp("音乐"),
            ControlAction.LaunchApp("天气"),
            ControlAction.LaunchApp("空调"),
            ControlAction.LaunchApp("桌面"),
            ControlAction.MediaControl(MediaCommand.PLAY_PAUSE),
            ControlAction.MediaControl(MediaCommand.NEXT),
            ControlAction.MediaControl(MediaCommand.VOLUME_UP),
            ControlAction.KeyEvent("HOME"),
            ControlAction.KeyEvent("BACK"),
            ControlAction.Swipe(500, 800, 500, 200),
            ControlAction.Wait(400L),
            ControlAction.InputText("天安门广场", elementId = 1),
            ControlAction.TapElement(1, "开始导航"),
        )

        for (action in safeActions) {
            assertEquals(
                "Expected Allow while parked for $action",
                SafetyVerdict.Allow,
                ControlSafetyGuard.evaluate(action, targetNode = node(text = "开始导航", pkg = "com.sgmw.navi"), isDriveRestricted = false),
            )
            assertEquals(
                "Expected Allow while driving for $action",
                SafetyVerdict.Allow,
                ControlSafetyGuard.evaluate(action, targetNode = node(text = "开始导航", pkg = "com.sgmw.navi"), isDriveRestricted = true),
            )
        }
    }
}
