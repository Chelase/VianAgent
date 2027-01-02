package com.vian.agent.data.store

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

private val Context.carPlayDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "carplay_prefs",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

/** Persisted user preferences for lightweight external CarPlay receiver integration. */
data class CarPlaySettingsSnapshot(
    val preferredPackage: String? = null,
    val customPackage: String = "",
    val observeDiPlayStatus: Boolean = true,
)

/**
 * Private DataStore Preferences (`carplay_prefs`) persisting preferred CarPlay receiver,
 * optional custom OEM/receiver package name, and passive DiPlay observer toggle.
 */
class CarPlaySettingsStore(context: Context) {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val snapshots = appContext.carPlayDataStore.data
        .catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        }
        .map { prefs -> decodeSnapshot(prefs) }

    val settings: StateFlow<CarPlaySettingsSnapshot> = snapshots
        .stateIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            initialValue = CarPlaySettingsSnapshot(),
        )

    /** Reads the latest persisted snapshot directly from DataStore (avoids stale initial value). */
    suspend fun current(): CarPlaySettingsSnapshot = snapshots.first()

    suspend fun setPreferredPackage(pkg: String?) {
        val normalized = pkg?.trim()?.takeIf { it.isNotEmpty() }
        appContext.carPlayDataStore.edit { prefs ->
            if (normalized == null) {
                prefs.remove(KEY_PREFERRED_PACKAGE)
            } else {
                prefs[KEY_PREFERRED_PACKAGE] = normalized
            }
        }
    }

    suspend fun setCustomPackage(pkg: String) {
        val normalized = pkg.trim()
        appContext.carPlayDataStore.edit { prefs ->
            if (normalized.isEmpty()) {
                prefs.remove(KEY_CUSTOM_PACKAGE)
            } else {
                prefs[KEY_CUSTOM_PACKAGE] = normalized
            }
        }
    }

    suspend fun setObserveDiPlayStatus(enabled: Boolean) {
        appContext.carPlayDataStore.edit { prefs ->
            prefs[KEY_OBSERVE_DIPLAY_STATUS] = enabled
        }
    }

    suspend fun saveAll(
        preferredPackage: String?,
        customPackage: String,
        observeDiPlayStatus: Boolean,
    ) {
        val normalizedPreferred = preferredPackage?.trim()?.takeIf { it.isNotEmpty() }
        val normalizedCustom = customPackage.trim()
        appContext.carPlayDataStore.edit { prefs ->
            if (normalizedPreferred == null) {
                prefs.remove(KEY_PREFERRED_PACKAGE)
            } else {
                prefs[KEY_PREFERRED_PACKAGE] = normalizedPreferred
            }
            if (normalizedCustom.isEmpty()) {
                prefs.remove(KEY_CUSTOM_PACKAGE)
            } else {
                prefs[KEY_CUSTOM_PACKAGE] = normalizedCustom
            }
            prefs[KEY_OBSERVE_DIPLAY_STATUS] = observeDiPlayStatus
        }
    }

    private fun decodeSnapshot(prefs: Preferences): CarPlaySettingsSnapshot =
        CarPlaySettingsSnapshot(
            preferredPackage = prefs[KEY_PREFERRED_PACKAGE]?.trim()?.takeIf { it.isNotEmpty() },
            customPackage = prefs[KEY_CUSTOM_PACKAGE]?.trim().orEmpty(),
            observeDiPlayStatus = prefs[KEY_OBSERVE_DIPLAY_STATUS] ?: true,
        )

    private companion object {
        val KEY_PREFERRED_PACKAGE = stringPreferencesKey("preferred_package")
        val KEY_CUSTOM_PACKAGE = stringPreferencesKey("custom_package")
        val KEY_OBSERVE_DIPLAY_STATUS = booleanPreferencesKey("observe_diplay_status")
    }
}
