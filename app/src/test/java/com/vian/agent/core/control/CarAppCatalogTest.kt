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

    @Test
    fun resolvesCarPlayAndDiPlayAliasesWithInstalledPreference() {
        val defaultCarPlay = CarAppCatalog.resolve("CarPlay")
        assertNotNull(defaultCarPlay)
        assertEquals("com.shihab.diplay", defaultCarPlay!!.packageName)

        val diPlay = CarAppCatalog.resolve("打开 DiPlay")
        assertNotNull(diPlay)
        assertEquals("com.shihab.diplay", diPlay!!.packageName)

        val appleLink = CarAppCatalog.resolve("苹果互联")
        assertNotNull(appleLink)
        assertEquals("com.shihab.diplay", appleLink!!.packageName)

        val appleCarPlay = CarAppCatalog.resolve("苹果CarPlay")
        assertNotNull(appleCarPlay)
        assertEquals("com.shihab.diplay", appleCarPlay!!.packageName)

        val autoKitDirect = CarAppCatalog.resolve("AutoKit")
        assertNotNull(autoKitDirect)
        assertEquals("cn.manstep.phonemirrorBox", autoKitDirect!!.packageName)

        // When only AutoKit is installed, generic "CarPlay" / "苹果互联" resolves to AutoKit.
        val onlyAutoKitInstalled = listOf(
            InstalledAppInfo(
                packageName = "cn.manstep.phonemirrorBox",
                label = "AutoKit",
                launchActivity = "cn.manstep.phonemirrorBox/.MainActivity",
            ),
        )
        val carPlayToAutoKit = CarAppCatalog.resolve("打开CarPlay", onlyAutoKitInstalled)
        assertNotNull(carPlayToAutoKit)
        assertEquals("cn.manstep.phonemirrorBox", carPlayToAutoKit!!.packageName)
        assertEquals("cn.manstep.phonemirrorBox/.MainActivity", carPlayToAutoKit.launchActivity)

        val appleLinkToAutoKit = CarAppCatalog.resolve("苹果互联", onlyAutoKitInstalled)
        assertNotNull(appleLinkToAutoKit)
        assertEquals("cn.manstep.phonemirrorBox", appleLinkToAutoKit!!.packageName)

        // When DiPlay Test is installed, "DiPlay" resolves to com.shihab.diplay.hudtest.
        val onlyDiPlayTestInstalled = listOf(
            InstalledAppInfo(
                packageName = "com.shihab.diplay.hudtest",
                label = "DiPlay",
                launchActivity = "com.shihab.diplay.hudtest/com.shilapi.xcertplay.DiPlayActivity",
            ),
        )
        val diPlayToTest = CarAppCatalog.resolve("DiPlay", onlyDiPlayTestInstalled)
        assertNotNull(diPlayToTest)
        assertEquals("com.shihab.diplay.hudtest", diPlayToTest!!.packageName)
        assertEquals(
            "com.shihab.diplay.hudtest/com.shilapi.xcertplay.DiPlayActivity",
            diPlayToTest.launchActivity,
        )
    }
}
