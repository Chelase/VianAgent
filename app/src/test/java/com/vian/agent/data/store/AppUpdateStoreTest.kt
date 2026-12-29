package com.vian.agent.data.store

import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.PreferencesSerializer
import com.vian.agent.core.update.UpdateHistory
import com.vian.agent.core.update.UpdateManifest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AppUpdateStoreTest {
    @get:Rule val temp: TemporaryFolder = TemporaryFolder.builder().assureDeletion().build()

    private suspend fun withStore(block: suspend AppUpdateStore.() -> Unit) {
        val job = SupervisorJob()
        try {
            // Windows 的 File.renameTo 无法覆盖已有文件。使用支持原子替换的 Okio 存储。
            val prefs = PreferenceDataStoreFactory.create(
                storage = OkioStorage(FileSystem.SYSTEM, PreferencesSerializer) {
                    temp.root.resolve("app_update.preferences_pb").toOkioPath()
                },
                scope = CoroutineScope(Dispatchers.IO + job),
            )
            AppUpdateStore(prefs).block()
        } finally {
            // 再次打开同一路径或清理临时目录前，先释放 DataStore 的文件句柄。
            job.cancelAndJoin()
        }
    }

    @Test
    fun freshStoreUsesDefaults() = runBlocking {
        withStore { assertEquals(UpdateHistory(), read()) }
    }

    @Test
    fun optOutAndFullManifestSurviveReopeningAndOfferCanBeCleared() = runBlocking {
        val saved = UpdateHistory(
            enabled = false, localVersion = 10700, checkedAt = 1_800_000_000_000L, failed = true,
            available = UpdateManifest(
                versionCode = 10701,
                versionName = "1.7.1",
                apkUrl = "https://github.com/Chelase/VianAgent/releases/download/v1.7.1/VianAgent-1.7.1.apk",
                sha256 = "a".repeat(64),
                notes = "更新说明\n可关闭 \"自动检查更新\"",
                publishedAt = "2026-12-29T12:00:00Z",
            ),
        )
        val cleared = saved.copy(localVersion = 10701, failed = false, available = null)
        withStore { write(saved) }
        withStore {
            assertEquals(saved, read())
            write(cleared)
        }
        withStore { assertEquals(cleared, read()) }
    }
}
