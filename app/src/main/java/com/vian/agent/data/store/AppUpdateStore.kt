package com.vian.agent.data.store

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.vian.agent.core.update.UpdateDecision
import com.vian.agent.core.update.UpdateHistory
import com.vian.agent.core.update.UpdateStore
import java.io.IOException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private val Context.updatePrefs by preferencesDataStore(
    name = "app_update",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

class AppUpdateStore(private val prefs: DataStore<Preferences>) : UpdateStore {
    constructor(context: Context) : this(context.applicationContext.updatePrefs)

    private val enabled = booleanPreferencesKey("enabled")
    private val localVersion = intPreferencesKey("local_version")
    private val checkedAt = longPreferencesKey("checked_at")
    private val failed = booleanPreferencesKey("failed")
    private val manifest = stringPreferencesKey("available")

    override suspend fun read(): UpdateHistory {
        val values = prefs.data
            .catch { error ->
                if (error is IOException) emit(emptyPreferences()) else throw error
            }
            .first()
        return UpdateHistory(
            enabled = values[enabled] ?: true,
            localVersion = values[localVersion] ?: 0,
            checkedAt = values[checkedAt] ?: 0L,
            failed = values[failed] ?: false,
            available = values[manifest]?.let(UpdateDecision::parse),
        )
    }

    override suspend fun write(history: UpdateHistory) {
        prefs.edit { values ->
            values[enabled] = history.enabled
            values[localVersion] = history.localVersion
            values[checkedAt] = history.checkedAt
            values[failed] = history.failed
            val offer = history.available
            if (offer == null) {
                values.remove(manifest)
            } else {
                values[manifest] = buildJsonObject {
                    put("versionCode", offer.versionCode)
                    put("versionName", offer.versionName)
                    put("apkUrl", offer.apkUrl)
                    put("sha256", offer.sha256)
                    put("notes", offer.notes)
                    put("publishedAt", offer.publishedAt)
                }.toString()
            }
        }
    }
}
