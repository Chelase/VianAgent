package com.vian.agent.system.moss

import android.content.Context
import android.media.AudioManager
import android.util.Log
import com.vian.agent.core.moss.MossFocusController
import com.vian.agent.core.moss.MossLiveConfig
import com.vian.agent.core.voice.VoiceFocusHandle
import com.vian.agent.core.voice.WakeWordGate
import com.vian.agent.system.voice.AndroidVoiceFocus

/**
 * MOSS-Live 车机音频焦点与离线唤醒（Vosk KWS）协调器。
 *
 * 车机关键约束：
 * 1. 复用既有单份会话焦点 [AndroidVoiceFocus]（`USAGE_ASSISTANT` + `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK`），
 *    避免与车机 `CarAudioService` 的通话上下文冲突；
 * 2. MOSS-Live 持有麦克风期间将 [WakeWordGate.paused] 置 true，强制 `AgentForegroundService` 中的
 *    `VoskWakeWordEngine` 释放 `AudioRecord`，退出会话时安全恢复；
 * 3. 默认不强切 `AudioManager.MODE_IN_COMMUNICATION`（避免 AAOS 车机误劫持蓝牙通话路由），
 *    仅在用户或工程师模式显式开启 `config.forceCommunicationMode == true` 时切换并在释放时还原。
 */
class MossAudioCoordinator(
    context: Context,
    private val voiceFocus: VoiceFocusHandle = AndroidVoiceFocus(context),
) : MossFocusController {

    private val audioManager = context.applicationContext.getSystemService(AudioManager::class.java)
    private val stateLock = Any()

    private var holdingWakePause = false
    private var previousAudioMode: Int? = null

    override fun acquire(
        config: MossLiveConfig,
        onFocusLost: () -> Unit,
        onFocusGained: () -> Unit,
    ): Boolean = synchronized(stateLock) {
        if (!holdingWakePause) {
            WakeWordGate.paused.value = true
            holdingWakePause = true
        }
        val granted = voiceFocus.claim(
            onLost = onFocusLost,
            onGained = onFocusGained,
        )
        if (config.forceCommunicationMode && audioManager != null && previousAudioMode == null) {
            runCatching {
                val current = audioManager.mode
                if (current != AudioManager.MODE_IN_COMMUNICATION) {
                    previousAudioMode = current
                    audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
                }
            }.onFailure {
                Log.w(TAG, "Failed to switch AudioManager mode: ${it.javaClass.simpleName}")
                previousAudioMode = null
            }
        }
        granted
    }

    override fun release() {
        synchronized(stateLock) {
            val savedMode = previousAudioMode
            previousAudioMode = null
            if (savedMode != null && audioManager != null) {
                runCatching { audioManager.mode = savedMode }
                    .onFailure { Log.w(TAG, "Failed to restore AudioManager mode: ${it.javaClass.simpleName}") }
            }
            voiceFocus.release()
            if (holdingWakePause) {
                holdingWakePause = false
                WakeWordGate.paused.value = false
            }
        }
    }

    private companion object {
        const val TAG = "VianMossAudioCoord"
    }
}
