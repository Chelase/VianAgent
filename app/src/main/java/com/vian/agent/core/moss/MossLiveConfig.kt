package com.vian.agent.core.moss

/**
 * 语音交互引擎模式：
 * - [CLASSIC]：既有系统 ASR + AgentEngine + 系统 TTS 链路（默认，离线/无 Key 可用）。
 * - [MOSS_LIVE]：MOSS-Live 1.1 全双工实时语音链路（显式选择并填写 API Key 后启用）。
 */
enum class VoiceEngineMode {
    CLASSIC,
    MOSS_LIVE,
}

/** MOSS-Live `session.scenario.preset` 枚举。 */
enum class MossScenarioPreset(val wireValue: String) {
    EAGER("eager"),
    NORMAL("normal"),
    CAUTIOUS("cautious"),
    ;

    companion object {
        fun fromWire(value: String?): MossScenarioPreset =
            entries.firstOrNull { it.wireValue.equals(value?.trim(), ignoreCase = true) }
                ?: NORMAL
    }
}

/**
 * 车机音频路由策略：
 * - [CAR_ASSISTANT]：车机推荐默认，AudioTrack 使用 `USAGE_ASSISTANT` 走 AAOS `VOICE_COMMAND` 上下文，
 *   避免与蓝牙通话（`CALL`）抢占。
 * - [VOICE_COMMUNICATION]：通信通路（`USAGE_VOICE_COMMUNICATION`），供真车调优硬件 AEC 时切换。
 */
enum class MossAudioRoutingMode {
    CAR_ASSISTANT,
    VOICE_COMMUNICATION,
}

/** `GET /v1/audio/voices` 音色条目。 */
data class MossVoiceItem(
    val id: String,
    val name: String,
    val description: String = "",
    val previewUrl: String = "",
)

/** MOSS 公开目录常用中文音色列表（首次打开选音色时无需等网络即可展示）。 */
val kCuratedMossVoices: List<MossVoiceItem> = listOf(
    MossVoiceItem(id = "6c3152b1-1d4f-4e49-ade3-09f447712fec", name = "暖暖"),
    MossVoiceItem(id = "6cc93520-3207-4f7a-bca9-2d560b9c306b", name = "沐沐"),
    MossVoiceItem(id = "f53180a9-48d4-471e-acb4-93982edc7466", name = "温柔女生"),
    MossVoiceItem(id = "92976e8a-860d-4dc6-86f9-856b5cb14f3f", name = "青年音"),
    MossVoiceItem(id = "b29f313f-c303-4dcf-bf98-aa9e5921b796", name = "大叔"),
    MossVoiceItem(id = "1cc3a7de-9d9f-5068-84c5-88e3801923ba", name = "治愈"),
)

/**
 * MOSS-Live 1.1 运行配置。
 *
 * [apiKey] 为敏感凭据：[toString] 与 [maskedSummary] 永不输出明文 Key。
 */
data class MossLiveConfig(
    val apiKey: String = "",
    val endpointUrl: String = DEFAULT_ENDPOINT_URL,
    val voicesUrl: String = DEFAULT_VOICES_URL,
    val voiceId: String = "",
    val voiceName: String = "",
    val speed: Float = 1.0f,
    val volumeDb: Float = 0.0f,
    val scenario: MossScenarioPreset = MossScenarioPreset.NORMAL,
    val idleTimeoutS: Int = 0,
    val replyLanguage: String = "zh",
    val aecEnabled: Boolean = true,
    val nsEnabled: Boolean = true,
    val agcEnabled: Boolean = true,
    val audioRouting: MossAudioRoutingMode = MossAudioRoutingMode.CAR_ASSISTANT,
    val forceCommunicationMode: Boolean = false,
    val captureVoiceRecognition: Boolean = false,
    val personaName: String = DEFAULT_PERSONA_NAME,
    val personaPrompt: String = DEFAULT_PERSONA_PROMPT,
    val instructions: String = DEFAULT_INSTRUCTIONS,
    val timeZone: String = DEFAULT_TIME_ZONE,
) {
    val isConfigured: Boolean
        get() = apiKey.trim().isNotEmpty() && endpointUrl.trim().isNotEmpty()

    /** 脱敏摘要，可用于诊断与日志展示。 */
    fun maskedSummary(): String {
        val key = apiKey.trim()
        val maskedKey = when {
            key.isEmpty() -> "(unset)"
            key.length <= 4 -> "****"
            else -> "****${key.takeLast(4)}"
        }
        return "endpoint=${endpointUrl.trim()} key=$maskedKey voice=${voiceName.ifBlank { voiceId.ifBlank { "default" } }}"
    }

    override fun toString(): String =
        "MossLiveConfig(${maskedSummary()}, scenario=${scenario.wireValue}, lang=$replyLanguage, " +
            "routing=$audioRouting, aec=$aecEnabled, ns=$nsEnabled, agc=$agcEnabled)"

    companion object {
        const val DEFAULT_ENDPOINT_URL = "wss://api.mosi.cn/v1/realtime?model=moss-live-1.1"
        const val DEFAULT_VOICES_URL = "https://api.mosi.cn/v1/audio/voices"
        const val DEFAULT_PERSONA_NAME = "维安"
        const val DEFAULT_PERSONA_PROMPT =
            "你是车载智能语音助手维安，风格简洁、自然、安全可靠，用口语化中文与驾驶员交流。"
        const val DEFAULT_INSTRUCTIONS =
            "回答简短自然，适合驾驶场景收听，避免冗长列表与表情符号；" +
                "需要操控车机应用、查询车辆信息或联网搜索时优先调用工具；" +
                "涉及敏感或高危操作必须等待用户屏幕点击确认，口头说好的不算确认。"
        const val DEFAULT_TIME_ZONE = "Asia/Shanghai"

        const val INPUT_SAMPLE_RATE = 16_000
        const val OUTPUT_SAMPLE_RATE = 48_000
        const val INPUT_CHANNELS = 1
        const val OUTPUT_CHANNELS = 1
        const val INPUT_FRAME_MS = 20L
        const val INPUT_FRAME_BYTES = 640 // 16kHz * 1ch * 2B * 20ms
        const val PREROLL_MS = 80
        const val PREROLL_FRAMES = OUTPUT_SAMPLE_RATE * PREROLL_MS / 1000 // 3840

        const val CONNECT_TIMEOUT_MS = 20_000L
        const val PING_INTERVAL_MS = 20_000L
        const val ATTACH_TIMEOUT_MS = 15_000L
        const val CHANGE_VOICE_TIMEOUT_MS = 8_000L
        const val CONFIG_TIMEOUT_MS = 15_000L
        const val CLOSE_WAIT_TIMEOUT_MS = 5_000L
        const val PLAYBACK_POLL_INTERVAL_MS = 50L
        const val TOOL_BATCH_DELAY_MS = 40L
        const val ASYNC_TOOL_HOLD_TIMEOUT_MS = 90_000L
        const val MAX_RECONNECT_ATTEMPTS = 5
    }
}
