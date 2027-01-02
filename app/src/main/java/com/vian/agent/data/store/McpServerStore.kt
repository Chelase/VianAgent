package com.vian.agent.data.store

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.vian.agent.core.tools.mcp.McpServerConfig
import com.vian.agent.core.tools.mcp.McpServerConfigCodec
import com.vian.agent.core.tools.mcp.McpServerConfigSource
import java.io.IOException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first

private val Context.mcpServerDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "mcp_servers",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

/**
 * MCP server 配置的私有持久化。
 *
 * 整个列表以一段 JSON 存在首选项里（条目数量很小，不值得建表）；
 * token 与 LLM apiKey 同级：只出现在这里与请求头，日志走 [McpServerConfig.toString] 的掩码形态。
 */
class McpServerStore(
    context: Context,
) : McpServerConfigSource {

    private val appContext = context.applicationContext

    override suspend fun servers(): List<McpServerConfig> {
        val prefs = appContext.mcpServerDataStore.data
            .catch { error ->
                if (error is IOException) emit(emptyPreferences()) else throw error
            }
            .first()
        return McpServerConfigCodec.decode(prefs[KEY_SERVERS])
    }

    suspend fun save(configs: List<McpServerConfig>) {
        appContext.mcpServerDataStore.edit { prefs ->
            if (configs.isEmpty()) {
                prefs.remove(KEY_SERVERS)
            } else {
                prefs[KEY_SERVERS] = McpServerConfigCodec.encode(configs)
            }
        }
    }

    suspend fun clear() {
        appContext.mcpServerDataStore.edit { it.clear() }
    }

    private companion object {
        val KEY_SERVERS = stringPreferencesKey("servers")
    }
}
