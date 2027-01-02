package com.vian.agent.data.store

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.vian.agent.core.control.LocalAdbClient
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

private val Context.carControlDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "car_control_prefs",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

/**
 * 车机操控（Car Skydive）端点配置快照。
 *
 * 仅持久化自定义 ADB 主机与端口；视觉/SoM 截图兜底开关出于隐私安全约束不持久化（进程重启自动关闭）。
 */
data class CarControlSettingsSnapshot(
    val adbHost: String = LocalAdbClient.DEFAULT_HOST,
    val adbPort: Int = LocalAdbClient.DEFAULT_PORT,
    val loaded: Boolean = false,
)

/**
 * 车机操控端点私有 DataStore 持久化（`car_control_prefs`）。
 */
class CarControlSettingsStore(
    private val prefs: DataStore<Preferences>,
) {
    constructor(context: Context) : this(context.applicationContext.carControlDataStore)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val snapshots: Flow<CarControlSettingsSnapshot> = prefs.data
        .catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        }
        .map { decodeSnapshot(it) }

    val settings: StateFlow<CarControlSettingsSnapshot> = snapshots
        .stateIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            initialValue = CarControlSettingsSnapshot(loaded = false),
        )

    /** 直接从 DataStore 读取最新持久化快照（避免冷启动首帧未完成前读到默认端口）。 */
    suspend fun current(): CarControlSettingsSnapshot = snapshots.first()

    suspend fun saveAdbEndpoint(host: String, port: Int) {
        val cleanHost = host.trim().ifEmpty { LocalAdbClient.DEFAULT_HOST }
        val validPort = port.coerceIn(1, 65535)
        prefs.edit { values ->
            values[KEY_ADB_HOST] = cleanHost
            values[KEY_ADB_PORT] = validPort
        }
    }

    private fun decodeSnapshot(values: Preferences): CarControlSettingsSnapshot {
        val host = values[KEY_ADB_HOST]?.trim()?.takeIf { it.isNotEmpty() }
            ?: LocalAdbClient.DEFAULT_HOST
        val port = values[KEY_ADB_PORT]?.takeIf { it in 1..65535 }
            ?: LocalAdbClient.DEFAULT_PORT
        return CarControlSettingsSnapshot(
            adbHost = host,
            adbPort = port,
            loaded = true,
        )
    }

    private companion object {
        val KEY_ADB_HOST = stringPreferencesKey("adb_host")
        val KEY_ADB_PORT = intPreferencesKey("adb_port")
    }
}
