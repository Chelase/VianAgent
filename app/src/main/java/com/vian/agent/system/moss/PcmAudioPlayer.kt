package com.vian.agent.system.moss

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Process
import android.util.Log
import com.vian.agent.core.moss.MossAudioRoutingMode
import com.vian.agent.core.moss.MossLiveConfig
import com.vian.agent.core.moss.MossPcmPlayer
import com.vian.agent.core.moss.computePcm16Level
import java.util.concurrent.LinkedBlockingQueue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Android 48 kHz 单声道 PCM16 流式播放器（移植并原生 Kotlin 化自 VoxAgent `FlutterPcmSoundPlugin`）。
 *
 * 车机与实时打断关键机制：
 * - `AudioAttributes` 默认走 `USAGE_ASSISTANT` + `CONTENT_TYPE_SPEECH`（映射车机 `VOICE_COMMAND` 上下文，
 *   可经设置切换为 `USAGE_VOICE_COMMUNICATION`）；
 * - 6 倍最小缓冲降低高负载爆音/underrun；每次建轨/清空后支持 80ms（3840 帧）静音预填充；
 * - [playedBase] + `playbackHeadPosition & 0xFFFFFFFFL` 跨清空保持单调已播帧计数；
 * - [clearGeneration] 代数隔离：清空瞬间递增代数，后台播放线程丢弃旧代数缓冲，彻底杜绝打断残留音频串句。
 */
class PcmAudioPlayer : MossPcmPlayer {

    private data class TaggedBuffer(
        val data: ByteArray,
        val generation: Long,
    )

    private val queueLock = Any()
    private val trackLock = Any()
    private val samples = LinkedBlockingQueue<TaggedBuffer>()

    private val _outputLevel = MutableStateFlow(0f)
    val outputLevel: StateFlow<Float> = _outputLevel.asStateFlow()

    @Volatile
    private var shouldCleanup = false

    @Volatile
    private var clearGeneration = 0L

    private var audioTrack: AudioTrack? = null
    private var playbackThread: Thread? = null
    private var playedBase = 0L
    private var didSetup = false

    override fun setup(config: MossLiveConfig): Boolean {
        release()
        val minBuffer = AudioTrack.getMinBufferSize(
            MossLiveConfig.OUTPUT_SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBuffer <= 0) {
            Log.w(TAG, "AudioTrack invalid minBuffer=$minBuffer")
            return false
        }
        val bufferBytes = maxOf(minBuffer * BUFFER_SIZE_MULTIPLIER, minBuffer)
        val usage = when (config.audioRouting) {
            MossAudioRoutingMode.CAR_ASSISTANT -> AudioAttributes.USAGE_ASSISTANT
            MossAudioRoutingMode.VOICE_COMMUNICATION -> AudioAttributes.USAGE_VOICE_COMMUNICATION
        }

        val track = runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(usage)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(MossLiveConfig.OUTPUT_SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build(),
                )
                .setBufferSizeInBytes(bufferBytes)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        }.getOrNull()

        if (track == null || track.state != AudioTrack.STATE_INITIALIZED) {
            Log.w(TAG, "AudioTrack initialization failed")
            runCatching { track?.release() }
            return false
        }

        synchronized(queueLock) {
            samples.clear()
            clearGeneration++
        }
        synchronized(trackLock) {
            audioTrack = track
            playedBase = 0L
            shouldCleanup = false
            didSetup = true
        }

        playbackThread = Thread(::playbackLoop, "MossPcmPlayback").apply {
            priority = Thread.MAX_PRIORITY
            isDaemon = true
            start()
        }
        return true
    }

    override fun feedPreroll(): Int {
        if (!didSetup) return 0
        val prerollBytes = ByteArray(MossLiveConfig.PREROLL_FRAMES * BYTES_PER_FRAME)
        return if (feed(prerollBytes)) MossLiveConfig.PREROLL_FRAMES else 0
    }

    override fun feed(pcm48kMono: ByteArray): Boolean {
        if (!didSetup || shouldCleanup) return false
        if (pcm48kMono.isEmpty()) return true
        synchronized(queueLock) {
            val gen = clearGeneration
            var offset = 0
            while (offset < pcm48kMono.size) {
                val len = minOf(MAX_CHUNK_BYTES, pcm48kMono.size - offset)
                val slice = pcm48kMono.copyOfRange(offset, offset + len)
                samples.offer(TaggedBuffer(slice, gen))
                offset += len
            }
        }
        return true
    }

    override fun getPlayedFrames(): Long = synchronized(trackLock) {
        val track = audioTrack
        if (track == null) {
            playedBase
        } else {
            playedBase + (track.playbackHeadPosition.toLong() and 0xFFFFFFFFL)
        }
    }

    override fun flush(): Long {
        synchronized(queueLock) {
            samples.clear()
            clearGeneration++
        }
        _outputLevel.value = 0f
        return synchronized(trackLock) {
            val track = audioTrack
            if (track != null) {
                runCatching {
                    playedBase += (track.playbackHeadPosition.toLong() and 0xFFFFFFFFL)
                    track.pause()
                    track.flush()
                    track.play()
                }
            }
            playedBase
        }
    }

    override fun release() {
        shouldCleanup = true
        synchronized(queueLock) {
            samples.clear()
            clearGeneration++
        }
        val thread = playbackThread
        playbackThread = null
        if (thread != null && thread !== Thread.currentThread()) {
            thread.interrupt()
            runCatching { thread.join(1_000L) }
        }
        synchronized(trackLock) {
            val track = audioTrack
            audioTrack = null
            didSetup = false
            if (track != null) {
                runCatching { track.stop() }
                runCatching { track.flush() }
                runCatching { track.release() }
            }
        }
        _outputLevel.value = 0f
    }

    private fun playbackLoop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
        synchronized(trackLock) {
            runCatching { audioTrack?.play() }
        }
        while (!shouldCleanup) {
            val tagged = try {
                samples.take()
            } catch (_: InterruptedException) {
                if (shouldCleanup) break
                continue
            }
            var wrote = false
            synchronized(trackLock) {
                val track = audioTrack
                if (shouldCleanup || track == null) return@synchronized
                if (tagged.generation != clearGeneration) return@synchronized
                runCatching {
                    track.write(tagged.data, 0, tagged.data.size, AudioTrack.WRITE_BLOCKING)
                    wrote = true
                }
            }
            if (wrote) {
                _outputLevel.value = computePcm16Level(tagged.data)
            }
        }
        synchronized(trackLock) {
            val track = audioTrack
            audioTrack = null
            didSetup = false
            if (track != null) {
                runCatching { track.stop() }
                runCatching { track.flush() }
                runCatching { track.release() }
            }
        }
        _outputLevel.value = 0f
    }

    private companion object {
        const val TAG = "VianMossPlayer"
        const val BYTES_PER_FRAME = 2
        const val MAX_FRAMES_PER_BUFFER = 200
        const val MAX_CHUNK_BYTES = MAX_FRAMES_PER_BUFFER * BYTES_PER_FRAME // 400B (~4.2ms @ 48kHz)
        const val BUFFER_SIZE_MULTIPLIER = 6
    }
}
