package com.vian.agent.data.store

import com.vian.agent.core.web.SearchEngine
import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * [BrowserDataStore] 纯 JVM 持久化单测（基于临时目录，不依赖 Android Context）。
 */
class BrowserDataStoreTest {

    private lateinit var tempDir: File

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("browser_store_test").toFile()
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun loadsDefaultsAndPersistsPreferences() {
        val store = BrowserDataStore(tempDir)
        val initial = store.preferences.value
        assertEquals(SearchEngine.BING_CN.id, initial.searchEngineId)
        assertTrue(initial.desktopMode)
        assertEquals(100, initial.zoomPercent)
        assertFalse(initial.darkWebPages)
        assertTrue(initial.blockAppHijack)

        store.updatePreferences {
            it.copy(
                searchEngineId = SearchEngine.BAIDU.id,
                desktopMode = false,
                zoomPercent = 125,
                darkWebPages = true,
                blockAppHijack = false,
            )
        }

        // 重新打开实例验证磁盘持久化
        val reopened = BrowserDataStore(tempDir)
        val loaded = reopened.preferences.value
        assertEquals(SearchEngine.BAIDU, loaded.searchEngine)
        assertFalse(loaded.desktopMode)
        assertEquals(125, loaded.zoomPercent)
        assertTrue(loaded.darkWebPages)
        assertFalse(loaded.blockAppHijack)
    }

    @Test
    fun managesBookmarksWithDedupeAndToggle() {
        val store = BrowserDataStore(tempDir)
        assertFalse(store.isBookmarked("https://cn.bing.com"))

        val added = store.toggleBookmark("必应", "https://cn.bing.com", nowMs = 1000L)
        assertTrue(added)
        assertTrue(store.isBookmarked("https://cn.bing.com/"))
        assertEquals(1, store.bookmarks.value.size)

        // 重复添加同一 URL 应更新而非重复
        store.addBookmark("必应中国", "https://cn.bing.com/", nowMs = 2000L)
        assertEquals(1, store.bookmarks.value.size)
        assertEquals("必应中国", store.bookmarks.value.first().title)

        // 再次打开仍存在
        val reopened = BrowserDataStore(tempDir)
        assertTrue(reopened.isBookmarked("https://cn.bing.com"))

        // toggle 取消收藏
        val stillBookmarked = reopened.toggleBookmark("必应中国", "https://cn.bing.com")
        assertFalse(stillBookmarked)
        assertTrue(reopened.bookmarks.value.isEmpty())
    }

    @Test
    fun historyDedupesByUrlAndCapsAt500() {
        val store = BrowserDataStore(tempDir)
        assertNull(store.recordHistory("空白", "about:blank"))
        assertNull(store.recordHistory("错误", "chrome-error://chromewebdata/"))

        store.recordHistory("第一页", "https://a.com", nowMs = 100L)
        store.recordHistory("第二页", "https://b.com", nowMs = 200L)
        store.recordHistory("第一页更新", "https://a.com/", nowMs = 300L)

        assertEquals(2, store.history.value.size)
        assertEquals("第一页更新", store.history.value[0].title)
        assertEquals(300L, store.history.value[0].visitedAt)

        // 超过 500 条时只保留最新 500 条
        for (i in 1..520) {
            store.recordHistory("Page $i", "https://site.example/$i", nowMs = 1000L + i)
        }
        assertEquals(BrowserDataStore.MAX_HISTORY_ITEMS, store.history.value.size)
        assertEquals("Page 520", store.history.value.first().title)

        val searched = store.searchHistory("Page 519")
        assertEquals(1, searched.size)
        assertEquals("https://site.example/519", searched.first().url)

        val reopened = BrowserDataStore(tempDir)
        assertEquals(BrowserDataStore.MAX_HISTORY_ITEMS, reopened.history.value.size)
    }

    @Test
    fun providesDefaultQuickLinksAndPersistsEdits() {
        val store = BrowserDataStore(tempDir)
        val defaults = store.quickLinks.value
        assertEquals(6, defaults.size)
        assertEquals("必应", defaults[0].title)
        assertEquals("https://cn.bing.com", defaults[0].url)

        val added = store.addQuickLink("内网面板", "http://192.168.1.1:8080")
        assertEquals("内", added.badge)
        assertEquals(7, store.quickLinks.value.size)

        assertTrue(store.removeQuickLink(added.id))
        assertEquals(6, store.quickLinks.value.size)

        // 清空快捷方式后重启应保持空列表（不意外回填默认）
        store.saveQuickLinks(emptyList())
        val reopened = BrowserDataStore(tempDir)
        assertTrue(reopened.quickLinks.value.isEmpty())

        reopened.resetQuickLinks()
        assertEquals(6, reopened.quickLinks.value.size)
    }

    @Test
    fun tracksDownloadsAndProgressPersistence() {
        val store = BrowserDataStore(tempDir)
        val item = DownloadItem(
            id = "dl-1",
            fileName = "manual.pdf",
            url = "https://example.com/manual.pdf",
            localPath = "/data/manual.pdf",
            mimeType = "application/pdf",
            bytesDownloaded = 512L,
            totalBytes = 1024L,
            status = DownloadStatus.DOWNLOADING,
            createdAt = 5000L,
        )
        store.upsertDownload(item)
        assertEquals(1, store.downloads.value.size)

        val updated = store.updateDownloadProgress(
            id = "dl-1",
            bytesDownloaded = 1024L,
            totalBytes = 1024L,
            status = DownloadStatus.COMPLETED,
        )
        assertNotNull(updated)
        assertEquals(DownloadStatus.COMPLETED, updated!!.status)

        val reopened = BrowserDataStore(tempDir)
        assertEquals(1, reopened.downloads.value.size)
        assertEquals(1024L, reopened.downloads.value.first().bytesDownloaded)
        assertEquals(DownloadStatus.COMPLETED, reopened.downloads.value.first().status)
    }

    @Test
    fun recoversGracefullyFromCorruptJsonFiles() {
        File(tempDir, "preferences.json").writeText("{not valid json")
        File(tempDir, "bookmarks.json").writeText("corrupted")
        File(tempDir, "history.json").writeText("12345")
        File(tempDir, "tabs.json").writeText("{truncated")

        val store = BrowserDataStore(tempDir)
        assertEquals(SearchEngine.DEFAULT.id, store.preferences.value.searchEngineId)
        assertTrue(store.bookmarks.value.isEmpty())
        assertTrue(store.history.value.isEmpty())
        assertEquals(PersistedTabSession(), store.loadTabs())
    }

    @Test
    fun savesAndLoadsPersistedTabsWithActiveId() {
        val store = BrowserDataStore(tempDir)
        assertEquals(PersistedTabSession(), store.loadTabs())

        val session = PersistedTabSession(
            tabs = listOf(
                PersistedTab(
                    id = "tab-1",
                    url = "https://www.bilibili.com",
                    title = "哔哩哔哩",
                    desktopMode = true,
                    zoomPercent = 115,
                ),
                PersistedTab(
                    id = "tab-2",
                    url = "http://192.168.1.10:8080/dashboard",
                    title = "内网监控",
                    desktopMode = false,
                    zoomPercent = 350, // 超出上限应被钳制到 MAX_ZOOM_PERCENT
                ),
            ),
            activeTabId = "tab-2",
        )
        store.saveTabs(session)

        val reopened = BrowserDataStore(tempDir)
        val loaded = reopened.loadTabs()
        assertEquals(2, loaded.tabs.size)
        assertEquals("tab-2", loaded.activeTabId)
        assertEquals("tab-1", loaded.tabs[0].id)
        assertEquals("https://www.bilibili.com", loaded.tabs[0].url)
        assertEquals("哔哩哔哩", loaded.tabs[0].title)
        assertTrue(loaded.tabs[0].desktopMode)
        assertEquals(115, loaded.tabs[0].zoomPercent)

        assertEquals("tab-2", loaded.tabs[1].id)
        assertEquals("http://192.168.1.10:8080/dashboard", loaded.tabs[1].url)
        assertFalse(loaded.tabs[1].desktopMode)
        assertEquals(BrowserDataStore.MAX_ZOOM_PERCENT, loaded.tabs[1].zoomPercent)
    }

    @Test
    fun filtersNonHttpUrlsAndInvalidActiveTabWhenSavingTabs() {
        val store = BrowserDataStore(tempDir)
        store.saveTabs(
            PersistedTabSession(
                tabs = listOf(
                    PersistedTab(id = "tab-blank", url = ""),
                    PersistedTab(id = "tab-about", url = "about:blank"),
                    PersistedTab(id = "tab-err", url = "chrome-error://chromewebdata/"),
                    PersistedTab(id = "tab-js", url = "javascript:alert(1)"),
                    PersistedTab(id = "tab-file", url = "file:///etc/hosts"),
                    PersistedTab(id = "tab-data", url = "data:text/html,hi"),
                    PersistedTab(id = "tab-bare", url = "https://"),
                    PersistedTab(id = "tab-ok", url = "  https://github.com/vian  ", title = "  GitHub  "),
                    PersistedTab(id = "tab-ok", url = "https://duplicate.example"), // 重复 id 应去重
                ),
                activeTabId = "tab-about",
            ),
        )

        val loaded = BrowserDataStore(tempDir).loadTabs()
        assertEquals(1, loaded.tabs.size)
        assertEquals("tab-ok", loaded.tabs[0].id)
        assertEquals("https://github.com/vian", loaded.tabs[0].url)
        assertEquals("GitHub", loaded.tabs[0].title)
        assertNull(loaded.activeTabId)
    }

    @Test
    fun clearsTabsWhenClearingBrowsingData() {
        val store = BrowserDataStore(tempDir)
        store.recordHistory("Example", "https://example.com", nowMs = 1000L)
        store.saveTabs(
            PersistedTabSession(
                tabs = listOf(PersistedTab(id = "tab-1", url = "https://example.com", title = "Example")),
                activeTabId = "tab-1",
            ),
        )
        assertEquals(1, store.loadTabs().tabs.size)

        store.clearBrowsingData(clearHistory = true, clearDownloads = false, clearTabs = true)

        val reopened = BrowserDataStore(tempDir)
        assertTrue(reopened.history.value.isEmpty())
        assertTrue(reopened.loadTabs().tabs.isEmpty())
        assertNull(reopened.loadTabs().activeTabId)
    }

    @Test
    fun recoversTabsFromPartiallyCorruptJson() {
        File(tempDir, "tabs.json").writeText(
            """
            {
              "activeTabId": "tab-valid",
              "tabs": [
                "bad-entry",
                {"id": "", "url": "https://missing-id.example"},
                {"id": "tab-bad-scheme", "url": "javascript:void(0)"},
                {"id": "tab-valid", "url": "https://zhihu.com", "title": "知乎", "desktopMode": true, "zoomPercent": 110}
              ]
            }
            """.trimIndent(),
        )

        val loaded = BrowserDataStore(tempDir).loadTabs()
        assertEquals(1, loaded.tabs.size)
        assertEquals("tab-valid", loaded.activeTabId)
        assertEquals("https://zhihu.com", loaded.tabs[0].url)
        assertEquals("知乎", loaded.tabs[0].title)
        assertTrue(loaded.tabs[0].desktopMode)
        assertEquals(110, loaded.tabs[0].zoomPercent)
    }

    @Test
    fun atomicWriteLeavesNoTempFilesAndPreservesIntegrityAcrossUpdates() {
        val store = BrowserDataStore(tempDir)
        repeat(20) { index ->
            store.saveTabs(
                PersistedTabSession(
                    tabs = listOf(
                        PersistedTab(
                            id = "tab-$index",
                            url = "https://example.com/page/$index",
                            title = "Page $index",
                            desktopMode = index % 2 == 0,
                            zoomPercent = 100 + (index % 4) * 15,
                        ),
                    ),
                    activeTabId = "tab-$index",
                ),
            )
        }

        val leftoverTmp = tempDir.listFiles()?.filter { it.name.endsWith(".tmp") }.orEmpty()
        assertTrue("Expected no leftover .tmp files, found: $leftoverTmp", leftoverTmp.isEmpty())

        val loaded = BrowserDataStore(tempDir).loadTabs()
        assertEquals(1, loaded.tabs.size)
        assertEquals("tab-19", loaded.activeTabId)
        assertEquals("https://example.com/page/19", loaded.tabs[0].url)
    }

    @Test
    fun exportsAndImportsConfigSnapshotWithoutTouchingHistoryOrTabs() {
        val source = BrowserDataStore(tempDir)
        source.savePreferences(
            BrowserPreferences(
                searchEngineId = SearchEngine.GOOGLE.id,
                desktopMode = false,
                zoomPercent = 130,
                darkWebPages = true,
                blockAppHijack = false,
            ),
        )
        source.addBookmark("GitHub", "https://github.com", nowMs = 100L)
        source.saveQuickLinks(
            listOf(QuickLinkItem(id = "q1", title = "Docs", url = "https://docs.example.com", badge = "D")),
        )
        source.recordHistory("Secret History", "https://private.example.com", nowMs = 200L)
        source.saveTabs(
            PersistedTabSession(
                tabs = listOf(PersistedTab(id = "tab-1", url = "https://private.example.com")),
                activeTabId = "tab-1",
            ),
        )

        val snapshot = source.exportSnapshot()

        val targetDir = Files.createTempDirectory("browser_store_import_test").toFile()
        try {
            val target = BrowserDataStore(targetDir)
            target.recordHistory("Existing Target History", "https://target.example.com", nowMs = 300L)
            target.importSnapshot(snapshot)

            val reopened = BrowserDataStore(targetDir)
            assertEquals(SearchEngine.GOOGLE, reopened.preferences.value.searchEngine)
            assertFalse(reopened.preferences.value.desktopMode)
            assertEquals(130, reopened.preferences.value.zoomPercent)
            assertTrue(reopened.preferences.value.darkWebPages)
            assertFalse(reopened.preferences.value.blockAppHijack)
            assertEquals(1, reopened.bookmarks.value.size)
            assertEquals("https://github.com", reopened.bookmarks.value.first().url)
            assertEquals(1, reopened.quickLinks.value.size)
            assertEquals("https://docs.example.com", reopened.quickLinks.value.first().url)
            // 历史和标签页不应被配置快照覆盖或带入
            assertEquals(1, reopened.history.value.size)
            assertEquals("https://target.example.com", reopened.history.value.first().url)
            assertTrue(reopened.loadTabs().tabs.isEmpty())
        } finally {
            targetDir.deleteRecursively()
        }
    }
}
