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

        val store = BrowserDataStore(tempDir)
        assertEquals(SearchEngine.DEFAULT.id, store.preferences.value.searchEngineId)
        assertTrue(store.bookmarks.value.isEmpty())
        assertTrue(store.history.value.isEmpty())
    }
}
