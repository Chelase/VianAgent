package com.vian.agent.system.backup

import android.content.Context
import android.net.Uri
import com.vian.agent.core.backup.BackupDecodeResult
import com.vian.agent.core.backup.BackupFailureReason
import com.vian.agent.core.backup.BrowserBackupSnapshot
import com.vian.agent.core.backup.BrowserBookmarkBackup
import com.vian.agent.core.backup.BrowserPreferencesBackup
import com.vian.agent.core.backup.BrowserQuickLinkBackup
import com.vian.agent.core.backup.ConfigBackupCodec
import com.vian.agent.core.backup.LlmConfigSnapshot
import com.vian.agent.core.backup.LlmProfileBackup
import com.vian.agent.core.backup.VianBackupPayload
import com.vian.agent.core.llm.LlmConfig
import com.vian.agent.core.llm.LlmProfile
import com.vian.agent.core.moss.MossLiveConfig
import com.vian.agent.data.store.BookmarkItem
import com.vian.agent.data.store.BrowserConfigSnapshot
import com.vian.agent.data.store.BrowserDataStore
import com.vian.agent.data.store.BrowserPreferences
import com.vian.agent.data.store.CarControlSettingsStore
import com.vian.agent.data.store.CarPlaySettingsStore
import com.vian.agent.data.store.LlmConfigStore
import com.vian.agent.data.store.LlmProfileStore
import com.vian.agent.data.store.McpServerStore
import com.vian.agent.data.store.MossSettingsStore
import com.vian.agent.data.store.QuickLinkItem
import com.vian.agent.data.store.ThemeStore
import com.vian.agent.system.llm.LlmStateMirror
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/** 导入加密配置备份后的结构化恢复摘要（不含任何明文密钥）。 */
data class BackupImportSummary(
    val llmRestored: Boolean,
    val llmProfilesCount: Int,
    val mossRestored: Boolean,
    val mcpServersCount: Int,
    val carPlayRestored: Boolean,
    val adbEndpointRestored: Boolean,
    val browserRestored: Boolean = false,
    val themeChanged: Boolean,
    val restoredDarkTheme: Boolean?,
    val exportedAtEpochMs: Long,
) {
    val totalSectionsRestored: Int
        get() = listOf(
            llmRestored,
            llmProfilesCount > 0,
            mossRestored,
            mcpServersCount > 0,
            carPlayRestored,
            adbEndpointRestored,
            browserRestored,
            restoredDarkTheme != null,
        ).count { it }
}

sealed interface BackupImportOutcome {
    data class Success(val summary: BackupImportSummary) : BackupImportOutcome
    data class Failure(
        val reason: BackupFailureReason,
        val detail: String = "",
    ) : BackupImportOutcome
}

/**
 * 本机口令加密配置备份/恢复管理器。
 *
 * 覆盖所有应用私有配置仓库：LLM 当前配置与档案、MOSS-Live 配置、MCP 服务列表、
 * CarPlay 偏好、Car Skydive 自定义 ADB 端点与深浅色主题。
 * 浏览器 Cookie/LocalStorage 属于 WebView 沙箱内部状态，无法跨卸载导出。
 */
class VianConfigBackupManager(context: Context) {

    private val appContext = context.applicationContext

    suspend fun exportEncrypted(
        passphrase: String,
        browserDataStore: BrowserDataStore? = null,
    ): Result<ByteArray> = withContext(Dispatchers.IO) {
        if (passphrase.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("备份口令不能为空"))
        }
        runCatching {
            val llmStore = LlmConfigStore(appContext)
            val profileStore = LlmProfileStore(appContext)
            val mossStore = MossSettingsStore(appContext)
            val mcpStore = McpServerStore(appContext)
            val carPlayStore = CarPlaySettingsStore(appContext)
            val carControlStore = CarControlSettingsStore(appContext)
            val themeStore = ThemeStore(appContext)
            val browserStore = browserDataStore ?: BrowserDataStore(appContext)

            val llm = llmStore.current()?.let { cfg ->
                LlmConfigSnapshot(
                    baseUrl = cfg.baseUrl,
                    model = cfg.model,
                    apiKey = cfg.apiKey,
                    extraHeaders = cfg.extraHeaders,
                )
            }
            val profiles = profileStore.profiles().map { p ->
                LlmProfileBackup(
                    name = p.name,
                    baseUrl = p.baseUrl,
                    model = p.model,
                    apiKey = p.apiKey,
                )
            }
            val activeProfile = profileStore.activeProfile()
            val mossConfig = mossStore.current().config.takeIf { it != MossLiveConfig() }
            val mcpServers = mcpStore.servers()
            val carPlay = carPlayStore.current()
            val carControl = carControlStore.current()
            val darkTheme = themeStore.isDark()
            val browserSnap = browserStore.exportSnapshot()
            val browserBackup = BrowserBackupSnapshot(
                preferences = BrowserPreferencesBackup(
                    searchEngineId = browserSnap.preferences.searchEngineId,
                    desktopMode = browserSnap.preferences.desktopMode,
                    zoomPercent = browserSnap.preferences.zoomPercent,
                    darkWebPages = browserSnap.preferences.darkWebPages,
                    blockAppHijack = browserSnap.preferences.blockAppHijack,
                ),
                bookmarks = browserSnap.bookmarks.map { b ->
                    BrowserBookmarkBackup(
                        id = b.id,
                        title = b.title,
                        url = b.url,
                        createdAt = b.createdAt,
                    )
                },
                quickLinks = browserSnap.quickLinks.map { q ->
                    BrowserQuickLinkBackup(
                        id = q.id,
                        title = q.title,
                        url = q.url,
                        badge = q.badge,
                    )
                },
            )

            val payload = VianBackupPayload(
                schemaVersion = ConfigBackupCodec.CURRENT_SCHEMA_VERSION,
                exportedAtEpochMs = System.currentTimeMillis(),
                llmConfig = llm,
                llmProfiles = profiles,
                activeProfileName = activeProfile,
                mossConfig = mossConfig,
                mcpServers = mcpServers,
                carPlayPreferredPackage = carPlay.preferredPackage,
                carPlayCustomPackage = carPlay.customPackage,
                carPlayObserveDiPlay = carPlay.observeDiPlayStatus,
                adbHost = carControl.adbHost,
                adbPort = carControl.adbPort,
                darkTheme = darkTheme,
                browserConfig = browserBackup,
            )
            ConfigBackupCodec.encode(payload, passphrase)
        }
    }

    suspend fun importEncrypted(
        bytes: ByteArray,
        passphrase: String,
        browserDataStore: BrowserDataStore? = null,
    ): BackupImportOutcome = withContext(NonCancellable + Dispatchers.IO) {
        when (val decoded = ConfigBackupCodec.decode(bytes, passphrase)) {
            is BackupDecodeResult.Failure -> BackupImportOutcome.Failure(decoded.reason, decoded.detail)
            is BackupDecodeResult.Success -> restorePayload(decoded.payload, browserDataStore)
        }
    }

    private suspend fun restorePayload(
        payload: VianBackupPayload,
        browserDataStore: BrowserDataStore?,
    ): BackupImportOutcome {
        return try {
            val llmStore = LlmConfigStore(appContext)
            val profileStore = LlmProfileStore(appContext)
            val mossStore = MossSettingsStore(appContext)
            val mcpStore = McpServerStore(appContext)
            val carPlayStore = CarPlaySettingsStore(appContext)
            val carControlStore = CarControlSettingsStore(appContext)
            val themeStore = ThemeStore(appContext)

            var llmRestored = false
            payload.llmConfig?.let { llm ->
                llmStore.save(
                    LlmConfig(
                        baseUrl = llm.baseUrl.trim(),
                        model = llm.model.trim(),
                        apiKey = llm.apiKey.trim(),
                        extraHeaders = llm.extraHeaders,
                    ),
                )
                llmRestored = true
            }

            if (payload.llmProfiles.isNotEmpty()) {
                profileStore.save(
                    payload.llmProfiles.map { p ->
                        LlmProfile(
                            name = p.name,
                            baseUrl = p.baseUrl,
                            model = p.model,
                            apiKey = p.apiKey,
                        )
                    },
                )
            }
            if (llmRestored || payload.activeProfileName != null) {
                profileStore.saveActiveProfile(payload.activeProfileName)
            }
            if (llmRestored || payload.llmProfiles.isNotEmpty()) {
                LlmStateMirror(appContext).refresh()
            }

            var mossRestored = false
            payload.mossConfig?.let { moss ->
                mossStore.saveConfig(moss)
                mossRestored = true
            }

            if (payload.mcpServers.isNotEmpty()) {
                mcpStore.save(payload.mcpServers)
            }

            var carPlayRestored = false
            if (payload.carPlayPreferredPackage != null ||
                payload.carPlayCustomPackage != null ||
                payload.carPlayObserveDiPlay != null
            ) {
                val existing = carPlayStore.current()
                carPlayStore.saveAll(
                    preferredPackage = payload.carPlayPreferredPackage,
                    customPackage = payload.carPlayCustomPackage ?: existing.customPackage,
                    observeDiPlayStatus = payload.carPlayObserveDiPlay ?: existing.observeDiPlayStatus,
                )
                carPlayRestored = true
            }

            var adbRestored = false
            if (payload.adbHost != null && payload.adbPort != null) {
                carControlStore.saveAdbEndpoint(payload.adbHost, payload.adbPort)
                adbRestored = true
            }

            var browserRestored = false
            payload.browserConfig?.let { browser ->
                val store = browserDataStore ?: BrowserDataStore(appContext)
                val existingPrefs = store.loadPreferences()
                val restoredPrefs = browser.preferences?.let { p ->
                    BrowserPreferences(
                        searchEngineId = p.searchEngineId,
                        desktopMode = p.desktopMode,
                        zoomPercent = p.zoomPercent,
                        darkWebPages = p.darkWebPages,
                        blockAppHijack = p.blockAppHijack,
                    )
                } ?: existingPrefs
                store.importSnapshot(
                    BrowserConfigSnapshot(
                        preferences = restoredPrefs,
                        bookmarks = browser.bookmarks.map { b ->
                            BookmarkItem(
                                id = b.id,
                                title = b.title,
                                url = b.url,
                                createdAt = b.createdAt,
                            )
                        },
                        quickLinks = browser.quickLinks.map { q ->
                            QuickLinkItem(
                                id = q.id,
                                title = q.title,
                                url = q.url,
                                badge = q.badge,
                            )
                        },
                    ),
                )
                browserRestored = true
            }

            var themeChanged = false
            val previousDark = themeStore.isDark()
            payload.darkTheme?.let { dark ->
                themeStore.saveDark(dark)
                themeChanged = dark != previousDark
            }

            BackupImportOutcome.Success(
                BackupImportSummary(
                    llmRestored = llmRestored,
                    llmProfilesCount = payload.llmProfiles.size,
                    mossRestored = mossRestored,
                    mcpServersCount = payload.mcpServers.size,
                    carPlayRestored = carPlayRestored,
                    adbEndpointRestored = adbRestored,
                    browserRestored = browserRestored,
                    themeChanged = themeChanged,
                    restoredDarkTheme = payload.darkTheme,
                    exportedAtEpochMs = payload.exportedAtEpochMs,
                ),
            )
        } catch (error: Throwable) {
            BackupImportOutcome.Failure(
                BackupFailureReason.CORRUPT_FILE,
                "恢复配置时写入失败：${error.message ?: error.javaClass.simpleName}",
            )
        }
    }

    suspend fun writeToUri(uri: Uri, bytes: ByteArray): Result<Unit> =
        writeToUri(appContext, uri, bytes)

    suspend fun readFromUri(uri: Uri): Result<ByteArray> =
        readFromUri(appContext, uri)

    fun suggestedFileName(nowEpochMs: Long = System.currentTimeMillis()): String {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date(nowEpochMs))
        return "vian-config-$stamp$FILE_EXTENSION"
    }

    companion object {
        const val FILE_EXTENSION = ".vianbackup"
        const val MIME_TYPE = "application/octet-stream"
        private const val MAX_BACKUP_FILE_BYTES = 2 * 1024 * 1024

        suspend fun writeToUri(
            context: Context,
            uri: Uri,
            bytes: ByteArray,
        ): Result<Unit> = withContext(Dispatchers.IO) {
            runCatching {
                val resolver = context.applicationContext.contentResolver
                val out = runCatching { resolver.openOutputStream(uri, "wt") }.getOrNull()
                    ?: resolver.openOutputStream(uri, "w")
                    ?: throw IOException("无法打开导出目标文件")
                out.use { stream ->
                    stream.write(bytes)
                    stream.flush()
                }
            }
        }

        suspend fun readFromUri(
            context: Context,
            uri: Uri,
        ): Result<ByteArray> = withContext(Dispatchers.IO) {
            runCatching {
                val resolver = context.applicationContext.contentResolver
                val input = resolver.openInputStream(uri)
                    ?: throw IOException("无法读取所选备份文件")
                input.use { stream ->
                    val buffer = ByteArray(16 * 1024)
                    val out = ByteArrayOutputStream()
                    var total = 0
                    while (true) {
                        val read = stream.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > MAX_BACKUP_FILE_BYTES) {
                            throw IOException("文件过大（超过 2 MB），不是有效的 Vian 配置备份")
                        }
                        out.write(buffer, 0, read)
                    }
                    out.toByteArray()
                }
            }
        }
    }
}
