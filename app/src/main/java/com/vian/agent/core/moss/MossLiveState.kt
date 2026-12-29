package com.vian.agent.core.moss

/** MOSS-Live 会话生命周期阶段。 */
enum class MossSessionPhase {
    IDLE,
    CONNECTING,
    READY,
    PAUSED,
    RECONNECTING,
    CLOSING,
    ERROR,
}

/** 实时语音对话字幕角色。 */
enum class MossTranscriptRole {
    USER,
    ASSISTANT,
    SYSTEM,
}

/** 一条已落库或流式更新中的对话转写记录。 */
data class MossTranscriptItem(
    val id: String,
    val role: MossTranscriptRole,
    val text: String,
    val isFinal: Boolean,
    val isInterrupted: Boolean = false,
    val timestampMs: Long,
    val runId: String? = null,
    val turnId: String? = null,
)

/** MOSS-Live 界面观察的不可变状态快照。 */
data class MossLiveUiState(
    val phase: MossSessionPhase = MossSessionPhase.IDLE,
    val sessionId: String? = null,
    val actualModelId: String? = null,
    val isMicActive: Boolean = false,
    val isMuted: Boolean = false,
    val isSuspendedByFocus: Boolean = false,
    val isUserSpeaking: Boolean = false,
    val isAssistantSpeaking: Boolean = false,
    val inputLevel: Float = 0f,
    val outputLevel: Float = 0f,
    val liveUserTranscript: String = "",
    val liveAssistantTranscript: String = "",
    val transcripts: List<MossTranscriptItem> = emptyList(),
    val activeToolName: String? = null,
    val statusMessage: String = "",
    val errorMessage: String? = null,
    val usageAudioMs: Long = 0L,
) {
    /** 只要实时会话处于连接/就绪/待机/重连任一活动态即 true，用于通知 `WakeWordGate` 让路与界面态展示。 */
    val isSessionActive: Boolean
        get() = phase == MossSessionPhase.CONNECTING ||
            phase == MossSessionPhase.READY ||
            phase == MossSessionPhase.PAUSED ||
            phase == MossSessionPhase.RECONNECTING
}
