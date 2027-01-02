package com.vian.agent.data.store

import android.content.Context
import com.vian.agent.core.web.SearchEngine
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/** 浏览器用户偏好设置。 */
data class BrowserPreferences(
    val searchEngineId: String = SearchEngine.DEFAULT.id,
    val desktopMode: Boolean = true,
    val zoomPercent: Int = 100,
    val darkWebPages: Boolean = false,
    val blockAppHijack: Boolean = true,
) {
    val searchEngine: SearchEngine get() = SearchEngine.fromId(searchEngineId)
}

/** 书签条目。 */
data class BookmarkItem(
    val id: String,
    val title: String,
    val url: String,
    val createdAt: Long,
)

/** 浏览历史条目。 */
data class HistoryItem(
    val id: String,
    val title: String,
    val url: String,
    val visitedAt: Long,
)

/** 起始页快捷访问卡片。 */
data class QuickLinkItem(
    val id: String,
    val title: String,
    val url: String,
    val badge: String,
)

/** 文件下载状态。 */
enum class DownloadStatus {
    DOWNLOADING,
    COMPLETED,
    FAILED,
}

/** 下载记录条目。 */
data class DownloadItem(
    val id: String,
    val fileName: String,
    val url: String,
    val localPath: String,
    val mimeType: String,
    val bytesDownloaded: Long,
    val totalBytes: Long,
    val status: DownloadStatus,
    val createdAt: Long,
)

/** 持久化的非无痕标签页状态（用于跨进程重启与覆盖安装恢复）。 */
data class PersistedTab(
    val id: String,
    val url: String,
    val title: String = "",
    val desktopMode: Boolean = false,
    val zoomPercent: Int = 100,
)

/** 持久化的浏览器标签会话快照。 */
data class PersistedTabSession(
    val tabs: List<PersistedTab> = emptyList(),
    val activeTabId: String? = null,
)

/** 可导入/导出的非敏感浏览器配置快照（仅含偏好、书签与快捷导航，不含 Cookie、历史或会话）。 */
data class BrowserConfigSnapshot(
    val preferences: BrowserPreferences = BrowserPreferences(),
    val bookmarks: List<BookmarkItem> = emptyList(),
    val quickLinks: List<QuickLinkItem> = BrowserDataStore.DEFAULT_QUICK_LINKS,
)

/**
 * 浏览器私有本地持久化仓库（偏好设置、书签、历史、快捷方式、下载记录）。
 *
 * 存放在应用私有目录 `filesDir/browser/` 下，每类数据独立 JSON 文件 + 临时文件原子替换写入，
 * 全程线程安全，并支持在纯 JVM 单测中直接传入临时目录 [storageDir] 而不依赖 Android [Context]。
 */
class BrowserDataStore(
    private val storageDir: File,
) {
    constructor(context: Context) : this(File(context.filesDir, "browser"))

    private val lock = Any()

    private val preferencesFile: File get() = File(storageDir, "preferences.json")
    private val bookmarksFile: File get() = File(storageDir, "bookmarks.json")
    private val historyFile: File get() = File(storageDir, "history.json")
    private val quickLinksFile: File get() = File(storageDir, "quick_links.json")
    private val downloadsFile: File get() = File(storageDir, "downloads.json")
    private val tabsFile: File get() = File(storageDir, "tabs.json")

    private val _preferences = MutableStateFlow(readPreferencesFromDisk())
    val preferences: StateFlow<BrowserPreferences> = _preferences.asStateFlow()

    private val _bookmarks = MutableStateFlow(readBookmarksFromDisk())
    val bookmarks: StateFlow<List<BookmarkItem>> = _bookmarks.asStateFlow()

    private val _history = MutableStateFlow(readHistoryFromDisk())
    val history: StateFlow<List<HistoryItem>> = _history.asStateFlow()

    private val _quickLinks = MutableStateFlow(readQuickLinksFromDisk())
    val quickLinks: StateFlow<List<QuickLinkItem>> = _quickLinks.asStateFlow()

    private val _downloads = MutableStateFlow(readDownloadsFromDisk())
    val downloads: StateFlow<List<DownloadItem>> = _downloads.asStateFlow()

    // -------------------------------------------------------------- 偏好设置

    fun loadPreferences(): BrowserPreferences = synchronized(lock) {
        readPreferencesFromDisk().also { _preferences.value = it }
    }

    fun savePreferences(prefs: BrowserPreferences) = synchronized(lock) {
        val sanitized = prefs.copy(
            searchEngineId = SearchEngine.fromId(prefs.searchEngineId).id,
            zoomPercent = prefs.zoomPercent.coerceIn(MIN_ZOOM_PERCENT, MAX_ZOOM_PERCENT),
        )
        atomicWrite(preferencesFile, encodePreferences(sanitized))
        _preferences.value = sanitized
    }

    fun updatePreferences(transform: (BrowserPreferences) -> BrowserPreferences): BrowserPreferences =
        synchronized(lock) {
            val updated = transform(_preferences.value)
            val sanitized = updated.copy(
                searchEngineId = SearchEngine.fromId(updated.searchEngineId).id,
                zoomPercent = updated.zoomPercent.coerceIn(MIN_ZOOM_PERCENT, MAX_ZOOM_PERCENT),
            )
            atomicWrite(preferencesFile, encodePreferences(sanitized))
            _preferences.value = sanitized
            sanitized
        }

    // ------------------------------------------------------------------ 书签

    fun loadBookmarks(): List<BookmarkItem> = synchronized(lock) {
        readBookmarksFromDisk().also { _bookmarks.value = it }
    }

    fun isBookmarked(url: String): Boolean = synchronized(lock) {
        val key = normalizeUrlKey(url)
        if (key.isEmpty()) return false
        _bookmarks.value.any { normalizeUrlKey(it.url) == key }
    }

    fun addBookmark(
        title: String,
        url: String,
        nowMs: Long = System.currentTimeMillis(),
    ): BookmarkItem = synchronized(lock) {
        val cleanUrl = url.trim()
        val cleanTitle = title.trim().ifEmpty { cleanUrl }
        val key = normalizeUrlKey(cleanUrl)
        val current = _bookmarks.value
        val existing = current.firstOrNull { normalizeUrlKey(it.url) == key }
        val item = BookmarkItem(
            id = existing?.id ?: newId(),
            title = cleanTitle,
            url = cleanUrl,
            createdAt = nowMs,
        )
        val updated = buildList {
            add(item)
            current.forEach { if (normalizeUrlKey(it.url) != key) add(it) }
        }
        atomicWrite(bookmarksFile, encodeBookmarks(updated))
        _bookmarks.value = updated
        item
    }

    fun removeBookmark(id: String): Boolean = synchronized(lock) {
        val current = _bookmarks.value
        val updated = current.filterNot { it.id == id }
        if (updated.size == current.size) return false
        atomicWrite(bookmarksFile, encodeBookmarks(updated))
        _bookmarks.value = updated
        true
    }

    fun removeBookmarkByUrl(url: String): Boolean = synchronized(lock) {
        val key = normalizeUrlKey(url)
        val current = _bookmarks.value
        val updated = current.filterNot { normalizeUrlKey(it.url) == key }
        if (updated.size == current.size) return false
        atomicWrite(bookmarksFile, encodeBookmarks(updated))
        _bookmarks.value = updated
        true
    }

    /** 若已收藏则取消并返回 false；若未收藏则添加并返回 true。 */
    fun toggleBookmark(
        title: String,
        url: String,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean = synchronized(lock) {
        if (isBookmarked(url)) {
            removeBookmarkByUrl(url)
            false
        } else {
            addBookmark(title = title, url = url, nowMs = nowMs)
            true
        }
    }

    fun saveBookmarks(items: List<BookmarkItem>) = synchronized(lock) {
        val seenKeys = HashSet<String>()
        val sanitized = items.mapNotNull { item ->
            val cleanUrl = item.url.trim()
            val key = normalizeUrlKey(cleanUrl)
            if (key.isEmpty() || !seenKeys.add(key)) return@mapNotNull null
            BookmarkItem(
                id = item.id.trim().ifEmpty { newId() },
                title = item.title.trim().ifEmpty { cleanUrl },
                url = cleanUrl,
                createdAt = item.createdAt,
            )
        }
        atomicWrite(bookmarksFile, encodeBookmarks(sanitized))
        _bookmarks.value = sanitized
    }

    fun clearBookmarks() = synchronized(lock) {
        atomicWrite(bookmarksFile, encodeBookmarks(emptyList()))
        _bookmarks.value = emptyList()
    }

    // -------------------------------------------------------------- 浏览历史

    fun loadHistory(): List<HistoryItem> = synchronized(lock) {
        readHistoryFromDisk().also { _history.value = it }
    }

    /**
     * 记录一次访问历史。
     *
     * 自动忽略空白、`about:blank` 与 `chrome-error://`；相同 URL 合并去重并刷新时间戳置顶；
     * 最多保留 [MAX_HISTORY_ITEMS]（500）条。
     */
    fun recordHistory(
        title: String,
        url: String,
        nowMs: Long = System.currentTimeMillis(),
    ): HistoryItem? = synchronized(lock) {
        val cleanUrl = url.trim()
        if (cleanUrl.isEmpty() ||
            cleanUrl.equals("about:blank", ignoreCase = true) ||
            cleanUrl.startsWith("chrome-error://", ignoreCase = true)
        ) {
            return null
        }
        val cleanTitle = title.trim().ifEmpty { cleanUrl }
        val key = normalizeUrlKey(cleanUrl)
        val current = _history.value
        val existing = current.firstOrNull { normalizeUrlKey(it.url) == key }
        val item = HistoryItem(
            id = existing?.id ?: newId(),
            title = cleanTitle,
            url = cleanUrl,
            visitedAt = nowMs,
        )
        val updated = buildList {
            add(item)
            current.forEach { if (normalizeUrlKey(it.url) != key) add(it) }
        }.take(MAX_HISTORY_ITEMS)
        atomicWrite(historyFile, encodeHistory(updated))
        _history.value = updated
        item
    }

    fun removeHistory(id: String): Boolean = synchronized(lock) {
        val current = _history.value
        val updated = current.filterNot { it.id == id }
        if (updated.size == current.size) return false
        atomicWrite(historyFile, encodeHistory(updated))
        _history.value = updated
        true
    }

    fun clearHistory() = synchronized(lock) {
        atomicWrite(historyFile, encodeHistory(emptyList()))
        _history.value = emptyList()
    }

    fun searchHistory(query: String, limit: Int = 20): List<HistoryItem> = synchronized(lock) {
        val q = query.trim().lowercase()
        val safeLimit = limit.coerceAtLeast(1)
        if (q.isEmpty()) return _history.value.take(safeLimit)
        _history.value.filter {
            it.title.lowercase().contains(q) || it.url.lowercase().contains(q)
        }.take(safeLimit)
    }

    // -------------------------------------------------------------- 快捷方式

    fun loadQuickLinks(): List<QuickLinkItem> = synchronized(lock) {
        readQuickLinksFromDisk().also { _quickLinks.value = it }
    }

    fun addQuickLink(title: String, url: String, badge: String? = null): QuickLinkItem =
        synchronized(lock) {
            val cleanUrl = url.trim()
            val cleanTitle = title.trim().ifEmpty { cleanUrl }
            val resolvedBadge = badge?.trim()?.takeIf { it.isNotEmpty() }
                ?: cleanTitle.firstOrNull()?.uppercaseChar()?.toString()
                ?: "W"
            val item = QuickLinkItem(
                id = newId(),
                title = cleanTitle,
                url = cleanUrl,
                badge = resolvedBadge.take(2),
            )
            val updated = _quickLinks.value + item
            atomicWrite(quickLinksFile, encodeQuickLinks(updated))
            _quickLinks.value = updated
            item
        }

    fun removeQuickLink(id: String): Boolean = synchronized(lock) {
        val current = _quickLinks.value
        val updated = current.filterNot { it.id == id }
        if (updated.size == current.size) return false
        atomicWrite(quickLinksFile, encodeQuickLinks(updated))
        _quickLinks.value = updated
        true
    }

    fun saveQuickLinks(items: List<QuickLinkItem>) = synchronized(lock) {
        atomicWrite(quickLinksFile, encodeQuickLinks(items))
        _quickLinks.value = items
    }

    fun resetQuickLinks(): List<QuickLinkItem> = synchronized(lock) {
        atomicWrite(quickLinksFile, encodeQuickLinks(DEFAULT_QUICK_LINKS))
        _quickLinks.value = DEFAULT_QUICK_LINKS
        DEFAULT_QUICK_LINKS
    }

    // -------------------------------------------------------------- 下载记录

    fun loadDownloads(): List<DownloadItem> = synchronized(lock) {
        readDownloadsFromDisk().also { _downloads.value = it }
    }

    fun upsertDownload(item: DownloadItem): DownloadItem = synchronized(lock) {
        val current = _downloads.value
        val updated = buildList {
            add(item)
            current.forEach { if (it.id != item.id) add(it) }
        }.sortedByDescending { it.createdAt }.take(MAX_DOWNLOAD_ITEMS)
        atomicWrite(downloadsFile, encodeDownloads(updated))
        _downloads.value = updated
        item
    }

    fun updateDownloadProgress(
        id: String,
        bytesDownloaded: Long,
        totalBytes: Long,
        status: DownloadStatus,
    ): DownloadItem? = synchronized(lock) {
        val current = _downloads.value
        var target: DownloadItem? = null
        val updated = current.map { existing ->
            if (existing.id == id) {
                existing.copy(
                    bytesDownloaded = bytesDownloaded,
                    totalBytes = totalBytes,
                    status = status,
                ).also { target = it }
            } else {
                existing
            }
        }
        val result = target ?: return null
        atomicWrite(downloadsFile, encodeDownloads(updated))
        _downloads.value = updated
        result
    }

    fun removeDownload(id: String): Boolean = synchronized(lock) {
        val current = _downloads.value
        val updated = current.filterNot { it.id == id }
        if (updated.size == current.size) return false
        atomicWrite(downloadsFile, encodeDownloads(updated))
        _downloads.value = updated
        true
    }

    fun clearDownloads() = synchronized(lock) {
        atomicWrite(downloadsFile, encodeDownloads(emptyList()))
        _downloads.value = emptyList()
    }

    // -------------------------------------------------------------- 标签页会话

    /** 读取持久化的非无痕标签会话；文件缺失或损坏时安全返回空会话。 */
    fun loadTabs(): PersistedTabSession = synchronized(lock) {
        readTabsFromDisk()
    }

    /** 持久化非无痕标签会话，自动过滤空白与非 http(s) 地址，并做 fsync 原子写盘。 */
    fun saveTabs(session: PersistedTabSession) = synchronized(lock) {
        val seenIds = HashSet<String>()
        val sanitizedTabs = session.tabs.mapNotNull { tab ->
            val cleanUrl = tab.url.trim()
            if (!isPersistableTabUrl(cleanUrl)) return@mapNotNull null
            val cleanId = tab.id.trim().ifEmpty { newId() }
            if (!seenIds.add(cleanId)) return@mapNotNull null
            PersistedTab(
                id = cleanId,
                url = cleanUrl,
                title = tab.title.trim(),
                desktopMode = tab.desktopMode,
                zoomPercent = tab.zoomPercent.coerceIn(MIN_ZOOM_PERCENT, MAX_ZOOM_PERCENT),
            )
        }.take(MAX_PERSISTED_TABS)
        val resolvedActiveId = session.activeTabId
            ?.trim()
            ?.takeIf { id -> sanitizedTabs.any { it.id == id } }
        val sanitizedSession = PersistedTabSession(
            tabs = sanitizedTabs,
            activeTabId = resolvedActiveId,
        )
        atomicWrite(tabsFile, encodeTabs(sanitizedSession))
    }

    /** 清空持久化的标签页会话。 */
    fun clearTabs() = synchronized(lock) {
        atomicWrite(tabsFile, encodeTabs(PersistedTabSession()))
    }

    // -------------------------------------------------------------- 配置快照导入导出

    /** 导出浏览器偏好、书签与快捷导航快照（不含 Cookie、历史、下载与打开标签）。 */
    fun exportSnapshot(): BrowserConfigSnapshot = synchronized(lock) {
        BrowserConfigSnapshot(
            preferences = _preferences.value,
            bookmarks = _bookmarks.value,
            quickLinks = _quickLinks.value,
        )
    }

    /** 导入浏览器偏好、书签与快捷导航快照（不影响 Cookie、历史与当前标签）。 */
    fun importSnapshot(snapshot: BrowserConfigSnapshot) = synchronized(lock) {
        savePreferences(snapshot.preferences)
        saveBookmarks(snapshot.bookmarks)
        saveQuickLinks(snapshot.quickLinks)
    }

    /** 清理浏览数据（默认清历史，可选同时清下载列表与已打开标签会话）。 */
    fun clearBrowsingData(
        clearHistory: Boolean = true,
        clearDownloads: Boolean = false,
        clearTabs: Boolean = false,
    ) = synchronized(lock) {
        if (clearHistory) clearHistory()
        if (clearDownloads) clearDownloads()
        if (clearTabs) clearTabs()
    }

    // ---------------------------------------------------------- 磁盘读写与编解码

    private fun readPreferencesFromDisk(): BrowserPreferences {
        val text = readFileOrNull(preferencesFile) ?: return BrowserPreferences()
        val obj = parseJsonObject(text) ?: return BrowserPreferences()
        return BrowserPreferences(
            searchEngineId = SearchEngine.fromId(obj.str("searchEngineId")).id,
            desktopMode = obj.bool("desktopMode") ?: true,
            zoomPercent = (obj.int("zoomPercent") ?: 100).coerceIn(MIN_ZOOM_PERCENT, MAX_ZOOM_PERCENT),
            darkWebPages = obj.bool("darkWebPages") ?: false,
            blockAppHijack = obj.bool("blockAppHijack") ?: true,
        )
    }

    private fun readBookmarksFromDisk(): List<BookmarkItem> {
        val text = readFileOrNull(bookmarksFile) ?: return emptyList()
        val array = parseJsonArray(text) ?: return emptyList()
        return array.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val id = obj.str("id") ?: return@mapNotNull null
            val url = obj.str("url") ?: return@mapNotNull null
            BookmarkItem(
                id = id,
                title = obj.str("title") ?: url,
                url = url,
                createdAt = obj.long("createdAt") ?: 0L,
            )
        }
    }

    private fun readHistoryFromDisk(): List<HistoryItem> {
        val text = readFileOrNull(historyFile) ?: return emptyList()
        val array = parseJsonArray(text) ?: return emptyList()
        return array.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val id = obj.str("id") ?: return@mapNotNull null
            val url = obj.str("url") ?: return@mapNotNull null
            HistoryItem(
                id = id,
                title = obj.str("title") ?: url,
                url = url,
                visitedAt = obj.long("visitedAt") ?: 0L,
            )
        }.take(MAX_HISTORY_ITEMS)
    }

    private fun readQuickLinksFromDisk(): List<QuickLinkItem> {
        if (!quickLinksFile.isFile) return DEFAULT_QUICK_LINKS
        val text = readFileOrNull(quickLinksFile) ?: return DEFAULT_QUICK_LINKS
        val array = parseJsonArray(text) ?: return DEFAULT_QUICK_LINKS
        return array.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val id = obj.str("id") ?: return@mapNotNull null
            val url = obj.str("url") ?: return@mapNotNull null
            val title = obj.str("title") ?: url
            QuickLinkItem(
                id = id,
                title = title,
                url = url,
                badge = obj.str("badge") ?: title.firstOrNull()?.toString() ?: "W",
            )
        }
    }

    private fun readDownloadsFromDisk(): List<DownloadItem> {
        val text = readFileOrNull(downloadsFile) ?: return emptyList()
        val array = parseJsonArray(text) ?: return emptyList()
        return array.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val id = obj.str("id") ?: return@mapNotNull null
            val fileName = obj.str("fileName") ?: return@mapNotNull null
            val url = obj.str("url") ?: return@mapNotNull null
            val status = runCatching {
                DownloadStatus.valueOf(obj.str("status") ?: DownloadStatus.FAILED.name)
            }.getOrDefault(DownloadStatus.FAILED)
            DownloadItem(
                id = id,
                fileName = fileName,
                url = url,
                localPath = obj.str("localPath").orEmpty(),
                mimeType = obj.str("mimeType").orEmpty(),
                bytesDownloaded = obj.long("bytesDownloaded") ?: 0L,
                totalBytes = obj.long("totalBytes") ?: -1L,
                status = status,
                createdAt = obj.long("createdAt") ?: 0L,
            )
        }.take(MAX_DOWNLOAD_ITEMS)
    }

    private fun readTabsFromDisk(): PersistedTabSession {
        val text = readFileOrNull(tabsFile) ?: return PersistedTabSession()
        val obj = parseJsonObject(text) ?: return PersistedTabSession()
        val array = obj["tabs"] as? JsonArray ?: return PersistedTabSession()
        val seenIds = HashSet<String>()
        val tabs = array.mapNotNull { elem ->
            val tabObj = elem as? JsonObject ?: return@mapNotNull null
            val id = tabObj.str("id")?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val url = tabObj.str("url")?.trim() ?: return@mapNotNull null
            if (!isPersistableTabUrl(url)) return@mapNotNull null
            if (!seenIds.add(id)) return@mapNotNull null
            PersistedTab(
                id = id,
                url = url,
                title = tabObj.str("title").orEmpty().trim(),
                desktopMode = tabObj.bool("desktopMode") ?: false,
                zoomPercent = (tabObj.int("zoomPercent") ?: 100).coerceIn(MIN_ZOOM_PERCENT, MAX_ZOOM_PERCENT),
            )
        }.take(MAX_PERSISTED_TABS)
        val activeId = obj.str("activeTabId")
            ?.trim()
            ?.takeIf { id -> tabs.any { it.id == id } }
        return PersistedTabSession(tabs = tabs, activeTabId = activeId)
    }

    private fun encodePreferences(prefs: BrowserPreferences): String = buildJsonObject {
        put("searchEngineId", prefs.searchEngineId)
        put("desktopMode", prefs.desktopMode)
        put("zoomPercent", prefs.zoomPercent)
        put("darkWebPages", prefs.darkWebPages)
        put("blockAppHijack", prefs.blockAppHijack)
    }.toString()

    private fun encodeBookmarks(items: List<BookmarkItem>): String = buildJsonArray {
        items.forEach { item ->
            add(
                buildJsonObject {
                    put("id", item.id)
                    put("title", item.title)
                    put("url", item.url)
                    put("createdAt", item.createdAt)
                },
            )
        }
    }.toString()

    private fun encodeHistory(items: List<HistoryItem>): String = buildJsonArray {
        items.forEach { item ->
            add(
                buildJsonObject {
                    put("id", item.id)
                    put("title", item.title)
                    put("url", item.url)
                    put("visitedAt", item.visitedAt)
                },
            )
        }
    }.toString()

    private fun encodeQuickLinks(items: List<QuickLinkItem>): String = buildJsonArray {
        items.forEach { item ->
            add(
                buildJsonObject {
                    put("id", item.id)
                    put("title", item.title)
                    put("url", item.url)
                    put("badge", item.badge)
                },
            )
        }
    }.toString()

    private fun encodeDownloads(items: List<DownloadItem>): String = buildJsonArray {
        items.forEach { item ->
            add(
                buildJsonObject {
                    put("id", item.id)
                    put("fileName", item.fileName)
                    put("url", item.url)
                    put("localPath", item.localPath)
                    put("mimeType", item.mimeType)
                    put("bytesDownloaded", item.bytesDownloaded)
                    put("totalBytes", item.totalBytes)
                    put("status", item.status.name)
                    put("createdAt", item.createdAt)
                },
            )
        }
    }.toString()

    private fun encodeTabs(session: PersistedTabSession): String = buildJsonObject {
        if (session.activeTabId != null) {
            put("activeTabId", session.activeTabId)
        } else {
            put("activeTabId", JsonNull)
        }
        put(
            "tabs",
            buildJsonArray {
                session.tabs.forEach { tab ->
                    add(
                        buildJsonObject {
                            put("id", tab.id)
                            put("url", tab.url)
                            put("title", tab.title)
                            put("desktopMode", tab.desktopMode)
                            put("zoomPercent", tab.zoomPercent)
                        },
                    )
                }
            },
        )
    }.toString()

    private fun readFileOrNull(file: File): String? = runCatching {
        if (!file.isFile) null else file.readText(Charsets.UTF_8)
    }.getOrNull()

    private fun atomicWrite(file: File, content: String) {
        val parent = file.parentFile
        if (parent != null && !parent.exists()) {
            parent.mkdirs()
        }
        val bytes = content.toByteArray(Charsets.UTF_8)
        val tmp = File(file.parentFile, "${file.name}.tmp")
        FileOutputStream(tmp).use { out ->
            out.write(bytes)
            out.flush()
            out.fd.sync()
        }
        try {
            Files.move(
                tmp.toPath(),
                file.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (_: Throwable) {
            try {
                Files.move(
                    tmp.toPath(),
                    file.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                )
            } catch (_: Throwable) {
                FileOutputStream(file).use { out ->
                    out.write(bytes)
                    out.flush()
                    runCatching { out.fd.sync() }
                }
                tmp.delete()
            }
        }
    }

    private fun parseJsonObject(raw: String): JsonObject? =
        runCatching { Json.parseToJsonElement(raw) as? JsonObject }.getOrNull()

    private fun parseJsonArray(raw: String): JsonArray? =
        runCatching { Json.parseToJsonElement(raw) as? JsonArray }.getOrNull()

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull

    private fun JsonObject.bool(key: String): Boolean? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.booleanOrNull

    private fun JsonObject.int(key: String): Int? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.intOrNull

    private fun JsonObject.long(key: String): Long? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.longOrNull

    private fun normalizeUrlKey(url: String): String = url.trim().trimEnd('/').lowercase()

    private fun isPersistableTabUrl(url: String): Boolean =
        (url.startsWith("http://", ignoreCase = true) && url.length > "http://".length) ||
            (url.startsWith("https://", ignoreCase = true) && url.length > "https://".length)

    private fun newId(): String = UUID.randomUUID().toString()

    companion object {
        const val MAX_HISTORY_ITEMS = 500
        const val MAX_DOWNLOAD_ITEMS = 200
        const val MAX_PERSISTED_TABS = 20
        const val MIN_ZOOM_PERCENT = 50
        const val MAX_ZOOM_PERCENT = 200

        val DEFAULT_QUICK_LINKS: List<QuickLinkItem> = listOf(
            QuickLinkItem(id = "ql_bing", title = "必应", url = "https://cn.bing.com", badge = "必"),
            QuickLinkItem(id = "ql_baidu", title = "百度", url = "https://www.baidu.com", badge = "百"),
            QuickLinkItem(id = "ql_bilibili", title = "哔哩哔哩", url = "https://www.bilibili.com", badge = "B"),
            QuickLinkItem(id = "ql_zhihu", title = "知乎", url = "https://www.zhihu.com", badge = "知"),
            QuickLinkItem(id = "ql_github", title = "GitHub", url = "https://github.com", badge = "GH"),
            QuickLinkItem(id = "ql_amap", title = "高德地图", url = "https://ditu.amap.com", badge = "高"),
        )
    }
}
