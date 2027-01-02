package com.vian.agent.data.store

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first

private val Context.themeStore: DataStore<Preferences> by preferencesDataStore(
    name = "theme_prefs",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

/**
 * 蓝白日间 / 深蓝夜航主题偏好的持久化。
 *
 * 主题只有一份真相：存应用私有 DataStore，禁止另建缓存。
 * 默认蓝白日间（Mira Azure-White）；写入后由调用方触发 Activity 重建完成全局换装。
 */
class ThemeStore(
    context: Context,
) {

    private val appContext = context.applicationContext

    /** 同步读取，仅供 Activity onCreate 在 setContentView 前选窗口背景样式；UI 层请走 [isDark]。 */
    fun isDarkBlocking(): Boolean = runBlockingRead()

    suspend fun isDark(): Boolean =
        appContext.themeStore.data
            .catch { error ->
                if (error is IOException) emit(emptyPreferences()) else throw error
            }
            .first()[KEY_DARK_THEME] ?: DEFAULT_DARK

    suspend fun saveDark(dark: Boolean) {
        appContext.themeStore.edit { it[KEY_DARK_THEME] = dark }
    }

    private fun runBlockingRead(): Boolean =
        kotlinx.coroutines.runBlocking { isDark() }

    companion object {
        private val KEY_DARK_THEME = booleanPreferencesKey("dark_theme")

        /** 默认蓝白日间（Mira Azure-White）——Vian 原生蓝白工作台主视觉。 */
        const val DEFAULT_DARK = false
    }
}
