package com.vian.agent.core.control

/**
 * Pure-Kotlin car application alias & fuzzy resolver.
 *
 * Pre-seeded with verified SGMW / LingOS car head-unit packages and common Chinese IVI apps,
 * and dynamically enriched by [InstalledAppInfo] discovered via PackageManager / ADB.
 */
object CarAppCatalog {

    data class CatalogEntry(
        val packageName: String,
        val launchActivity: String?,
        val displayName: String,
        val aliases: List<String>,
    )

    data class ResolvedApp(
        val packageName: String,
        val launchActivity: String?,
        val displayName: String,
        val matchedBy: String,
    )

    val defaultEntries: List<CatalogEntry> = listOf(
        CatalogEntry(
            packageName = "com.sgmw.navi",
            launchActivity = "com.sgmw.navi/.activity.MainActivity",
            displayName = "导航",
            aliases = listOf("导航", "高德", "高德地图", "高德导航", "地图", "车机导航", "navi", "nav", "map", "navigation", "amap"),
        ),
        CatalogEntry(
            packageName = "com.autonavi.amapauto",
            launchActivity = null,
            displayName = "高德地图车机版",
            aliases = listOf("高德地图车机版", "高德车机", "amapauto", "autonavi"),
        ),
        CatalogEntry(
            packageName = "com.baidu.BaiduMap.auto",
            launchActivity = null,
            displayName = "百度地图",
            aliases = listOf("百度地图", "百度导航", "baidumap"),
        ),
        CatalogEntry(
            packageName = "com.sgmw.local.media",
            launchActivity = "com.sgmw.local.media/com.sgmw.mediacenter.activity.MainActivity",
            displayName = "音乐",
            aliases = listOf("音乐", "qq音乐", "媒体", "媒体中心", "听歌", "放歌", "蓝牙音乐", "电台", "music", "media", "qqmusic"),
        ),
        CatalogEntry(
            packageName = "com.car.sgmw.hvac",
            launchActivity = "com.car.sgmw.hvac/.ui.activity.MainActivity",
            displayName = "空调",
            aliases = listOf("空调", "暖风", "冷风", "制冷", "制热", "除霜", "座椅加热", "座椅通风", "hvac", "ac", "climate"),
        ),
        CatalogEntry(
            packageName = "com.sgmw.vehiclesettings",
            launchActivity = "com.sgmw.vehiclesettings/.ui.main.MainActivity",
            displayName = "车辆设置",
            aliases = listOf("车辆设置", "车控", "车辆", "汽车设置", "车辆控制", "驾驶设置", "vehicle settings", "car settings", "vehicle"),
        ),
        CatalogEntry(
            packageName = "com.sgmw.systemsettings",
            launchActivity = "com.sgmw.systemsettings/.ui.main.HomeActivity",
            displayName = "系统设置",
            aliases = listOf("系统设置", "设置", "wifi设置", "蓝牙设置", "显示设置", "声音设置", "system settings", "settings"),
        ),
        CatalogEntry(
            packageName = "com.sgmw.phone",
            launchActivity = "com.sgmw.phone/.activity.MainActivity",
            displayName = "蓝牙电话",
            aliases = listOf("电话", "蓝牙电话", "拨号", "通话", "联系人", "phone", "call", "dialer"),
        ),
        CatalogEntry(
            packageName = "com.sgmw.launcher",
            launchActivity = "com.sgmw.launcher/.MainActivity",
            displayName = "桌面",
            aliases = listOf("桌面", "主页", "首页", "主屏幕", "home", "launcher", "desktop"),
        ),
        CatalogEntry(
            packageName = "com.sgmw.lingos.weather",
            launchActivity = "com.sgmw.lingos.weather/.MainActivity",
            displayName = "天气",
            aliases = listOf("天气", "天气预报", "weather"),
        ),
        CatalogEntry(
            packageName = "com.microsoft.emmx",
            launchActivity = "com.microsoft.emmx/com.microsoft.ruby.Main",
            displayName = "Edge浏览器",
            aliases = listOf("浏览器", "edge", "edge浏览器", "微软浏览器", "网页", "browser"),
        ),
        CatalogEntry(
            packageName = "com.arcvideo.car.iqy.video",
            launchActivity = null,
            displayName = "爱奇艺",
            aliases = listOf("爱奇艺", "iqiyi", "iqy", "奇异果"),
        ),
        CatalogEntry(
            packageName = "com.bilibili.bilithings",
            launchActivity = null,
            displayName = "哔哩哔哩",
            aliases = listOf("b站", "哔哩哔哩", "bilibili", "bili"),
        ),
        CatalogEntry(
            packageName = "com.ss.android.ugc.aweme",
            launchActivity = null,
            displayName = "抖音",
            aliases = listOf("抖音", "短视频", "douyin", "tiktok"),
        ),
        CatalogEntry(
            packageName = "com.xingin.xhs",
            launchActivity = null,
            displayName = "小红书",
            aliases = listOf("小红书", "xhs", "xiaohongshu", "rednote"),
        ),
        CatalogEntry(
            packageName = "com.huxiu.incar",
            launchActivity = null,
            displayName = "虎嗅",
            aliases = listOf("虎嗅", "huxiu"),
        ),
        CatalogEntry(
            packageName = "cn.etouch.ecalendar.chancar",
            launchActivity = null,
            displayName = "日历",
            aliases = listOf("日历", "万年历", "黄历", "calendar"),
        ),
        CatalogEntry(
            packageName = "com.sgmw.appstore",
            launchActivity = null,
            displayName = "应用商店",
            aliases = listOf("应用商店", "应用市场", "appstore", "store"),
        ),
        CatalogEntry(
            packageName = "com.sgmw.scene",
            launchActivity = null,
            displayName = "场景模式",
            aliases = listOf("场景模式", "场景", "小憩模式", "露营模式", "scene"),
        ),
        CatalogEntry(
            packageName = "com.sgmw.local.video",
            launchActivity = null,
            displayName = "本地视频",
            aliases = listOf("本地视频", "usb视频", "u盘视频", "local video"),
        ),
        CatalogEntry(
            packageName = "com.sgmw.dlna",
            launchActivity = null,
            displayName = "无线投屏",
            aliases = listOf("投屏", "无线投屏", "dlna"),
        ),
        CatalogEntry(
            packageName = "com.shihab.diplay",
            launchActivity = null,
            displayName = "DiPlay",
            aliases = listOf("carplay", "car play", "diplay", "苹果互联", "苹果carplay"),
        ),
        CatalogEntry(
            packageName = "com.shihab.diplay.hudtest",
            launchActivity = null,
            displayName = "DiPlay Test",
            aliases = listOf("diplay test", "diplay phone", "diplay hudtest", "carplay", "car play", "diplay", "苹果互联", "苹果carplay"),
        ),
        CatalogEntry(
            packageName = "cn.manstep.phonemirrorBox",
            launchActivity = null,
            displayName = "AutoKit",
            aliases = listOf("autokit", "carlinkit", "车连易", "carplay", "car play", "苹果互联", "苹果carplay"),
        ),
    )

    private val PACKAGE_REGEX = Regex("""^[a-zA-Z][a-zA-Z0-9_]*(\.[a-zA-Z0-9_]+)+$""")

    fun resolve(
        query: String,
        installedApps: List<InstalledAppInfo> = emptyList(),
    ): ResolvedApp? {
        val raw = query.trim()
        if (raw.isEmpty()) return null

        val installedByPkg = installedApps.associateBy { it.packageName }

        // 1. Direct component syntax: "pkg/activity"
        if ('/' in raw) {
            val pkg = raw.substringBefore('/').trim()
            if (PACKAGE_REGEX.matches(pkg)) {
                val installed = installedByPkg[pkg]
                val catalog = defaultEntries.firstOrNull { it.packageName == pkg }
                return ResolvedApp(
                    packageName = pkg,
                    launchActivity = raw,
                    displayName = installed?.label?.ifBlank { null } ?: catalog?.displayName ?: pkg,
                    matchedBy = "component",
                )
            }
        }

        // 2. Direct package name syntax: "com.foo.bar"
        if (PACKAGE_REGEX.matches(raw)) {
            val installed = installedByPkg[raw]
            val catalog = defaultEntries.firstOrNull { it.packageName == raw }
            return ResolvedApp(
                packageName = raw,
                launchActivity = installed?.launchActivity ?: catalog?.launchActivity,
                displayName = installed?.label?.ifBlank { null } ?: catalog?.displayName ?: raw,
                matchedBy = "package",
            )
        }

        val normalized = normalizeQuery(raw)
        if (normalized.isEmpty()) return null

        // 3. Exact alias match against catalog (prefer actually installed app when list provided).
        val exactCatalogMatches = defaultEntries.filter { entry ->
            entry.displayName.lowercase() == normalized ||
                entry.aliases.any { it.lowercase() == normalized }
        }
        if (exactCatalogMatches.isNotEmpty()) {
            val picked = exactCatalogMatches.firstOrNull { it.packageName in installedByPkg }
                ?: exactCatalogMatches.first()
            return toResolved(picked, installedByPkg[picked.packageName], "catalog_alias")
        }

        // 4. Exact or contains match against dynamically discovered installed app labels.
        if (installedApps.isNotEmpty()) {
            installedApps.firstOrNull { it.label.trim().lowercase() == normalized }?.let { app ->
                val catalog = defaultEntries.firstOrNull { it.packageName == app.packageName }
                return ResolvedApp(
                    packageName = app.packageName,
                    launchActivity = app.launchActivity ?: catalog?.launchActivity,
                    displayName = app.label.ifBlank { app.packageName },
                    matchedBy = "installed_exact",
                )
            }

            installedApps.firstOrNull { app ->
                val lbl = app.label.trim().lowercase()
                lbl.isNotEmpty() && (lbl.contains(normalized) || normalized.contains(lbl))
            }?.let { app ->
                val catalog = defaultEntries.firstOrNull { it.packageName == app.packageName }
                return ResolvedApp(
                    packageName = app.packageName,
                    launchActivity = app.launchActivity ?: catalog?.launchActivity,
                    displayName = app.label.ifBlank { app.packageName },
                    matchedBy = "installed_fuzzy",
                )
            }
        }

        // 5. Substring alias match against catalog (e.g. "打开高德导航" -> "高德导航").
        val bestCatalog = defaultEntries
            .mapNotNull { entry ->
                val bestAliasLen = entry.aliases
                    .asSequence()
                    .map { it.lowercase() }
                    .filter { alias -> normalized.contains(alias) || alias.contains(normalized) }
                    .maxOfOrNull { it.length }
                    ?: return@mapNotNull null
                val installedBonus = if (entry.packageName in installedByPkg) 100 else 0
                Triple(entry, bestAliasLen + installedBonus, bestAliasLen)
            }
            .maxByOrNull { it.second }
            ?.first

        if (bestCatalog != null) {
            return toResolved(bestCatalog, installedByPkg[bestCatalog.packageName], "catalog_fuzzy")
        }

        // 6. Token match on installed package name segments.
        if (installedApps.isNotEmpty()) {
            installedApps.firstOrNull { app ->
                app.packageName.lowercase().split('.').any { seg ->
                    seg.length >= 3 && (seg == normalized || normalized.contains(seg))
                }
            }?.let { app ->
                return ResolvedApp(
                    packageName = app.packageName,
                    launchActivity = app.launchActivity,
                    displayName = app.label.ifBlank { app.packageName },
                    matchedBy = "installed_pkg_token",
                )
            }
        }

        return null
    }

    private fun toResolved(
        entry: CatalogEntry,
        installed: InstalledAppInfo?,
        matchedBy: String,
    ): ResolvedApp = ResolvedApp(
        packageName = entry.packageName,
        launchActivity = installed?.launchActivity ?: entry.launchActivity,
        displayName = installed?.label?.ifBlank { null } ?: entry.displayName,
        matchedBy = matchedBy,
    )

    private fun normalizeQuery(raw: String): String {
        var s = raw.trim().lowercase()
        val prefixes = listOf("打开", "启动", "切换到", "进入", "帮我打开", "open ", "launch ", "start ")
        for (p in prefixes) {
            if (s.startsWith(p) && s.length > p.length) {
                s = s.removePrefix(p).trim()
            }
        }
        return s
    }
}
