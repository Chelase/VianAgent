package com.vian.agent.core.moss

import kotlin.math.sqrt

/**
 * 16 kHz 单声道 PCM16 麦克风采集端口（纯 Kotlin 接口）。
 *
 * 实现方负责将原始读取块重分帧为严格 640 字节（20ms）的 PCM16 LE 帧并通过 [onFrame] 回调。
 */
interface MossPcmCapturer {
    val isRunning: Boolean

    /** 启动采集；返回 false 表示权限缺失或麦克风不可用（已通过 [onError] 上报原因）。 */
    fun start(
        config: MossLiveConfig,
        onFrame: (ByteArray) -> Unit,
        onError: (String) -> Unit,
    ): Boolean

    fun stop()

    fun release()
}

/**
 * 48 kHz 单声道 PCM16 播放端口（纯 Kotlin 接口）。
 *
 * MOSS-Live `playback: "client"` 要求按硬件真实消费进度回执，因此端口显式暴露 [getPlayedFrames]
 * 与原子清空 [flush]（返回清空瞬间的累计已播帧数，供 [PlaybackLedger] 计算精准 `partialMs`）。
 */
interface MossPcmPlayer {
    fun setup(config: MossLiveConfig): Boolean

    /** 写入静音预填充（如 80ms = 3840 帧），返回实际写入的帧数；单测默认返回 0。 */
    fun feedPreroll(): Int = 0

    /** 喂入一段 48kHz 单声道 PCM16 LE 数据；返回 false 时会话需上报 `playback_error` 防服务端超时。 */
    fun feed(pcm48kMono: ByteArray): Boolean

    /** 返回自 [setup] 以来的单调累计已播帧数（跨 [flush] 保持单调不倒退）。 */
    fun getPlayedFrames(): Long

    /** 立即清空硬件与待写队列并递增清除代数，返回清空瞬间的单调已播帧数。 */
    fun flush(): Long

    fun release()
}

/**
 * 会话级音频焦点与离线唤醒让路协调器（纯 Kotlin 接口）。
 *
 * Android 实现封装 `AndroidVoiceFocus` 与 `WakeWordGate.paused`：
 * - [acquire] 期间常驻唤醒（Vosk）必须让路，防止同进程两路 `AudioRecord` 抢麦；
 * - 焦点丢失时会话挂起但不交还焦点，等待系统回 `GAIN` 自动恢复。
 */
interface MossFocusController {
    fun acquire(
        config: MossLiveConfig,
        onFocusLost: () -> Unit,
        onFocusGained: () -> Unit,
    ): Boolean

    fun release()

    object NoOp : MossFocusController {
        override fun acquire(
            config: MossLiveConfig,
            onFocusLost: () -> Unit,
            onFocusGained: () -> Unit,
        ): Boolean = true

        override fun release() = Unit
    }
}

/** 计算 PCM16 LE 音频帧的归一化 RMS 音量（0f..1f），供实时语音光球动效使用。 */
fun computePcm16Level(pcm: ByteArray): Float {
    val samples = pcm.size / 2
    if (samples <= 0) return 0f
    var sumSquares = 0.0
    var i = 0
    while (i + 1 < pcm.size) {
        val lo = pcm[i].toInt() and 0xFF
        val hi = pcm[i + 1].toInt()
        val sample = ((hi shl 8) or lo).toShort().toDouble() / 32768.0
        sumSquares += sample * sample
        i += 2
    }
    val rms = sqrt(sumSquares / samples)
    return (rms * 6.0).toFloat().coerceIn(0f, 1f)
}
