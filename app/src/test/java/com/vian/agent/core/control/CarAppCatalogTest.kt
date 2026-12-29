package com.vian.agent.core.control

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class CarAppCatalogTest {

    @Test
    fun resolvesVerifiedSgmwCarAppAliases() {
        val cases = mapOf(
            "导航" to ("com.sgmw.navi" to "com.sgmw.navi/.activity.MainActivity"),
            "高德" to ("com.sgmw.navi" to "com.sgmw.navi/.activity.MainActivity"),
            "打开高德导航" to ("com.sgmw.navi" to "com.sgmw.navi/.activity.MainActivity"),
            "音乐" to ("com.sgmw.local.media" to "com.sgmw.local.media/com.sgmw.mediacenter.activity.MainActivity"),
            "QQ音乐" to ("com.sgmw.local.media" to "com.sgmw.local.media/com.sgmw.mediacenter.activity.MainActivity"),
            "空调" to ("com.car.sgmw.hvac" to "com.car.sgmw.hvac/.ui.activity.MainActivity"),
            "车辆设置" to ("com.sgmw.vehiclesettings" to "com.sgmw.vehiclesettings/.ui.main.MainActivity"),
            "系统设置" to ("com.sgmw.systemsettings" to "com.sgmw.systemsettings/.ui.main.HomeActivity"),
            "蓝牙电话" to ("com.sgmw.phone" to "com.sgmw.phone/.activity.MainActivity"),
            "桌面" to ("com.sgmw.launcher" to "com.sgmw.launcher/.MainActivity"),
            "天气" to ("com.sgmw.lingos.weather" to "com.sgmw.lingos.weather/.MainActivity"),
            "Edge" to ("com.microsoft.emmx" to "com.microsoft.emmx/com.microsoft.ruby.Main"),
            "爱奇艺" to ("com.arcvideo.car.iqy.video" to null),
            "B站" to ("com.bilibili.bilithings" to null),
            "抖音" to ("com.ss.android.ugc.aweme" to null),
            "小红书" to ("com.xingin.xhs" to null),
        )

        for ((query, expected) in cases) {
            val resolved = CarAppCatalog.resolve(query)
            assertNotNull("Expected resolve hit for '$query'", resolved)
            assertEquals("Package mismatch for '$query'", expected.first, resolved!!.packageName)
            assertEquals("Activity mismatch for '$query'", expected.second, resolved.launchActivity)
        }
    }

    @Test
    fun resolvesDirectPackageAndComponentStrings() {
        val byPkg = CarAppCatalog.resolve("com.sgmw.navi")
        assertNotNull(byPkg)
        assertEquals("com.sgmw.navi", byPkg!!.packageName)
        assertEquals("com.sgmw.navi/.activity.MainActivity", byPkg.launchActivity)

        val byComp = CarAppCatalog.resolve("com.custom.app/.MainActivity")
        assertNotNull(byComp)
        assertEquals("com.custom.app", byComp!!.packageName)
        assertEquals("com.custom.app/.MainActivity", byComp.launchActivity)
    }

    @Test
    fun prefersDynamicallyDiscoveredInstalledAppsAndFuzzyMatchesLabels() {
        val installed = listOf(
            InstalledAppInfo(
                packageName = "com.netease.cloudmusic.iot",
                label = "网易云音乐车机版",
                launchActivity = "com.netease.cloudmusic.iot/.MainActivity",
            ),
            InstalledAppInfo(
                packageName = "com.autonavi.amapauto",
                label = "高德地图车机版",
                launchActivity = "com.autonavi.amapauto/.MainMapActivity",
            ),
        )

        val netease = CarAppCatalog.resolve("打开网易云音乐", installed)
        assertNotNull(netease)
        assertEquals("com.netease.cloudmusic.iot", netease!!.packageName)
        assertEquals("com.netease.cloudmusic.iot/.MainActivity", netease.launchActivity)

        val amapAuto = CarAppCatalog.resolve("高德地图车机版", installed)
        assertNotNull(amapAuto)
        assertEquals("com.autonavi.amapauto", amapAuto!!.packageName)
        assertEquals("com.autonavi.amapauto/.MainMapActivity", amapAuto.launchActivity)

        assertNull(CarAppCatalog.resolve("不存在的神秘应用XYZ", installed))
    }
}
