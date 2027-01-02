package com.vian.agent.data.store

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.vian.agent.core.moss.MossAudioRoutingMode
import com.vian.agent.core.moss.MossLiveConfig
import com.vian.agent.core.moss.MossScenarioPreset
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

private val Context.mossSettingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "moss_live_prefs",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

/**
 * MOSS-Live 语音配置快照（`toString` 隐去 API Key）。
 *
 * [loaded] 为 `false` 表示磁盘首帧尚未加载完毕，界面表单不得在此前用空草稿覆盖已保存的密钥。
 */
data class MossSettingsSnapshot(
    val config: MossLiveConfig = MossLiveConfig(),
    val loaded: Boolean = false,
)

/**
 * MOSS-Live 1.1 独立私有 DataStore 持久化。
 *
 * 与 `LlmConfigStore` 一致，使用应用私有 DataStore Preferences；
 * API Key 仅存于此私有存储与 WebSocket/HTTP `Authorization` 请求头中，绝不打印日志。
 * 旧版持久化中的遗留键（如 `voice_engine_mode`）在反序列化时自动忽略，保证向后兼容。
 */
class MossSettingsStore(context: Context) {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val snapshots: Flow<MossSettingsSnapshot> = appContext.mossSettingsDataStore.data
        .catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        }
        .map { prefs -> decodeSnapshot(prefs) }

    val settings: StateFlow<MossSettingsSnapshot> = snapshots
        .stateIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            initialValue = MossSettingsSnapshot(loaded = false),
        )

    /** 直接从 DataStore 读取最新已加载快照（避免冷启动首帧未完成时读到空初始值）。 */
    suspend fun current(): MossSettingsSnapshot = snapshots.first()

    suspend fun saveConfig(config: MossLiveConfig) {
        appContext.mossSettingsDataStore.edit { prefs ->
            prefs[KEY_API_KEY] = config.apiKey.trim()
            prefs[KEY_ENDPOINT_URL] = config.endpointUrl.trim().ifEmpty { MossLiveConfig.DEFAULT_ENDPOINT_URL }
            prefs[KEY_VOICES_URL] = config.voicesUrl.trim().ifEmpty { MossLiveConfig.DEFAULT_VOICES_URL }
            prefs[KEY_VOICE_ID] = config.voiceId.trim()
            prefs[KEY_VOICE_NAME] = config.voiceName.trim()
            prefs[KEY_SPEED] = config.speed.coerceIn(0.5f, 1.5f)
            prefs[KEY_VOLUME_DB] = config.volumeDb.coerceIn(-20.0f, 16.0f)
            prefs[KEY_SCENARIO] = config.scenario.wireValue
            prefs[KEY_IDLE_TIMEOUT_S] = if (config.idleTimeoutS in 5..60) config.idleTimeoutS else 0
            prefs[KEY_REPLY_LANGUAGE] = config.replyLanguage.trim().ifEmpty { "zh" }
            prefs[KEY_AEC_ENABLED] = config.aecEnabled
            prefs[KEY_NS_ENABLED] = config.nsEnabled
            prefs[KEY_AGC_ENABLED] = config.agcEnabled
            prefs[KEY_AUDIO_ROUTING] = config.audioRouting.name
            prefs[KEY_FORCE_COMM_MODE] = config.forceCommunicationMode
            prefs[KEY_CAPTURE_VOICE_RECOG] = config.captureVoiceRecognition
            prefs[KEY_PERSONA_NAME] = config.personaName.trim().ifEmpty { MossLiveConfig.DEFAULT_PERSONA_NAME }
            prefs[KEY_PERSONA_PROMPT] = config.personaPrompt
            prefs[KEY_INSTRUCTIONS] = config.instructions
            prefs[KEY_TIME_ZONE] = config.timeZone.trim().ifEmpty { MossLiveConfig.DEFAULT_TIME_ZONE }
        }
    }

    suspend fun setApiKey(apiKey: String) {
        appContext.mossSettingsDataStore.edit { it[KEY_API_KEY] = apiKey.trim() }
    }

    suspend fun clearApiKey() {
        appContext.mossSettingsDataStore.edit { it.remove(KEY_API_KEY) }
    }

    suspend fun setVoice(voiceId: String, voiceName: String) {
        appContext.mossSettingsDataStore.edit {
            it[KEY_VOICE_ID] = voiceId.trim()
            it[KEY_VOICE_NAME] = voiceName.trim()
        }
    }

    suspend fun setOutputTuning(speed: Float, volumeDb: Float) {
        appContext.mossSettingsDataStore.edit {
            it[KEY_SPEED] = speed.coerceIn(0.5f, 1.5f)
            it[KEY_VOLUME_DB] = volumeDb.coerceIn(-20.0f, 16.0f)
        }
    }

    suspend fun setScenario(scenario: MossScenarioPreset) {
        appContext.mossSettingsDataStore.edit { it[KEY_SCENARIO] = scenario.wireValue }
    }

    suspend fun setIdleTimeoutS(seconds: Int) {
        appContext.mossSettingsDataStore.edit {
            it[KEY_IDLE_TIMEOUT_S] = if (seconds in 5..60) seconds else 0
        }
    }

    suspend fun setReplyLanguage(language: String) {
        appContext.mossSettingsDataStore.edit {
            it[KEY_REPLY_LANGUAGE] = language.trim().ifEmpty { "zh" }
        }
    }

    suspend fun setAudioProcessing(aec: Boolean, ns: Boolean, agc: Boolean) {
        appContext.mossSettingsDataStore.edit {
            it[KEY_AEC_ENABLED] = aec
            it[KEY_NS_ENABLED] = ns
            it[KEY_AGC_ENABLED] = agc
        }
    }

    suspend fun setAudioRouting(
        routing: MossAudioRoutingMode,
        forceCommunicationMode: Boolean,
        captureVoiceRecognition: Boolean = false,
    ) {
        appContext.mossSettingsDataStore.edit {
            it[KEY_AUDIO_ROUTING] = routing.name
            it[KEY_FORCE_COMM_MODE] = forceCommunicationMode
            it[KEY_CAPTURE_VOICE_RECOG] = captureVoiceRecognition
        }
    }

    suspend fun setPersona(name: String, prompt: String, instructions: String) {
        appContext.mossSettingsDataStore.edit {
            it[KEY_PERSONA_NAME] = name.trim().ifEmpty { MossLiveConfig.DEFAULT_PERSONA_NAME }
            it[KEY_PERSONA_PROMPT] = prompt
            it[KEY_INSTRUCTIONS] = instructions
        }
    }

    private fun decodeSnapshot(prefs: Preferences): MossSettingsSnapshot {
        val routing = prefs[KEY_AUDIO_ROUTING]
            ?.let { raw -> MossAudioRoutingMode.entries.firstOrNull { it.name == raw } }
            ?: MossAudioRoutingMode.CAR_ASSISTANT

        val config = MossLiveConfig(
            apiKey = prefs[KEY_API_KEY].orEmpty(),
            endpointUrl = prefs[KEY_ENDPOINT_URL]?.takeIf { it.isNotBlank() }
                ?: MossLiveConfig.DEFAULT_ENDPOINT_URL,
            voicesUrl = prefs[KEY_VOICES_URL]?.takeIf { it.isNotBlank() }
                ?: MossLiveConfig.DEFAULT_VOICES_URL,
            voiceId = prefs[KEY_VOICE_ID].orEmpty(),
            voiceName = prefs[KEY_VOICE_NAME].orEmpty(),
            speed = (prefs[KEY_SPEED] ?: 1.0f).coerceIn(0.5f, 1.5f),
            volumeDb = (prefs[KEY_VOLUME_DB] ?: 0.0f).coerceIn(-20.0f, 16.0f),
            scenario = MossScenarioPreset.fromWire(prefs[KEY_SCENARIO]),
            idleTimeoutS = (prefs[KEY_IDLE_TIMEOUT_S] ?: 0).let { if (it in 5..60) it else 0 },
            replyLanguage = prefs[KEY_REPLY_LANGUAGE]?.takeIf { it.isNotBlank() } ?: "zh",
            aecEnabled = prefs[KEY_AEC_ENABLED] ?: true,
            nsEnabled = prefs[KEY_NS_ENABLED] ?: true,
            agcEnabled = prefs[KEY_AGC_ENABLED] ?: true,
            audioRouting = routing,
            forceCommunicationMode = prefs[KEY_FORCE_COMM_MODE] ?: false,
            captureVoiceRecognition = prefs[KEY_CAPTURE_VOICE_RECOG] ?: false,
            personaName = prefs[KEY_PERSONA_NAME]?.takeIf { it.isNotBlank() }
                ?: MossLiveConfig.DEFAULT_PERSONA_NAME,
            personaPrompt = prefs[KEY_PERSONA_PROMPT] ?: MossLiveConfig.DEFAULT_PERSONA_PROMPT,
            instructions = prefs[KEY_INSTRUCTIONS] ?: MossLiveConfig.DEFAULT_INSTRUCTIONS,
            timeZone = prefs[KEY_TIME_ZONE]?.takeIf { it.isNotBlank() }
                ?: MossLiveConfig.DEFAULT_TIME_ZONE,
        )
        return MossSettingsSnapshot(config = config, loaded = true)
    }

    private companion object {
        val KEY_API_KEY = stringPreferencesKey("api_key")
        val KEY_ENDPOINT_URL = stringPreferencesKey("endpoint_url")
        val KEY_VOICES_URL = stringPreferencesKey("voices_url")
        val KEY_VOICE_ID = stringPreferencesKey("voice_id")
        val KEY_VOICE_NAME = stringPreferencesKey("voice_name")
        val KEY_SPEED = floatPreferencesKey("speed")
        val KEY_VOLUME_DB = floatPreferencesKey("volume_db")
        val KEY_SCENARIO = stringPreferencesKey("scenario")
        val KEY_IDLE_TIMEOUT_S = intPreferencesKey("idle_timeout_s")
        val KEY_REPLY_LANGUAGE = stringPreferencesKey("reply_language")
        val KEY_AEC_ENABLED = booleanPreferencesKey("aec_enabled")
        val KEY_NS_ENABLED = booleanPreferencesKey("ns_enabled")
        val KEY_AGC_ENABLED = booleanPreferencesKey("agc_enabled")
        val KEY_AUDIO_ROUTING = stringPreferencesKey("audio_routing")
        val KEY_FORCE_COMM_MODE = booleanPreferencesKey("force_comm_mode")
        val KEY_CAPTURE_VOICE_RECOG = booleanPreferencesKey("capture_voice_recognition")
        val KEY_PERSONA_NAME = stringPreferencesKey("persona_name")
        val KEY_PERSONA_PROMPT = stringPreferencesKey("persona_prompt")
        val KEY_INSTRUCTIONS = stringPreferencesKey("instructions")
        val KEY_TIME_ZONE = stringPreferencesKey("time_zone")
    }
}
