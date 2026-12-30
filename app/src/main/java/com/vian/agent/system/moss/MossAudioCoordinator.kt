package com.vian.agent.system.moss

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.vian.agent.core.moss.MossFocusController
import com.vian.agent.core.moss.MossLiveConfig

/**
 * MOSS-Live 车机音频焦点协调器。
 *
 * 车机关键约束：
 * 1. 使用单份可复用会话焦点（`USAGE_ASSISTANT` + `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK`），
 *    避免与车机 `CarAudioService` 的通话上下文冲突；成对持有并在释放时归还；
 * 2. 默认不强切 `AudioManager.MODE_IN_COMMUNICATION`（避免 AAOS 车机误劫持蓝牙通话路由），
 *    仅在用户或工程师模式显式开启 `config.forceCommunicationMode == true` 时切换并在释放时还原。
 */
class MossAudioCoordinator(
    context: Context,
) : MossFocusController {

    private val audioManager = context.applicationContext.getSystemService(AudioManager::class.java)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val stateLock = Any()

    private var focusRequest: AudioFocusRequest? = null
    private var previousAudioMode: Int? = null

    override fun acquire(
        config: MossLiveConfig,
        onFocusLost: () -> Unit,
        onFocusGained: () -> Unit,
    ): Boolean = synchronized(stateLock) {
        val granted = claimAudioFocusLocked(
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
            val held = focusRequest
            focusRequest = null
            if (held != null) {
                runCatching { audioManager?.abandonAudioFocusRequest(held) }
            }
        }
    }

    private fun claimAudioFocusLocked(
        onLost: () -> Unit,
        onGained: () -> Unit,
    ): Boolean {
        if (focusRequest != null) return true
        val listener = AudioManager.OnAudioFocusChangeListener { change ->
            when (change) {
                AudioManager.AUDIOFOCUS_LOSS,
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK,
                -> mainHandler.post(onLost)

                AudioManager.AUDIOFOCUS_GAIN -> mainHandler.post(onGained)
                else -> Unit
            }
        }
        val built = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setWillPauseWhenDucked(false)
            .setOnAudioFocusChangeListener(listener)
            .build()
        focusRequest = built
        val result = runCatching { audioManager?.requestAudioFocus(built) }.getOrNull()
        return result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private companion object {
        const val TAG = "VianMossAudioCoord"
    }
}
