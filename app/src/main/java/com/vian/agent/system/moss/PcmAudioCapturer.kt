package com.vian.agent.system.moss

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.os.Process
import android.util.Log
import androidx.core.content.ContextCompat
import com.vian.agent.core.moss.MossLiveConfig
import com.vian.agent.core.moss.MossPcmCapturer
import com.vian.agent.core.moss.computePcm16Level
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Android 16 kHz 单声道 PCM16 实时麦克风采集器。
 *
 * - 将 `AudioRecord` 原始块严格重分帧为 640 字节（20ms），匹配 MOSS-Live `tagged-v1` 上行契约；
 * - 按配置挂载硬件/系统 `AcousticEchoCanceler`、`NoiseSuppressor`、`AutomaticGainControl`；
 * - 默认优先 `VOICE_COMMUNICATION`（便于车机 DSP 触发硬件 AEC），支持切换或自动回退到 `VOICE_RECOGNITION`。
 */
class PcmAudioCapturer(
    context: Context,
) : MossPcmCapturer {

    private val appContext = context.applicationContext
    private val running = AtomicBoolean(false)
    private val _inputLevel = MutableStateFlow(0f)
    val inputLevel: StateFlow<Float> = _inputLevel.asStateFlow()

    @Volatile
    private var activeRecord: AudioRecord? = null
    private var captureThread: Thread? = null

    override val isRunning: Boolean get() = running.get()

    @SuppressLint("MissingPermission")
    override fun start(
        config: MossLiveConfig,
        onFrame: (ByteArray) -> Unit,
        onError: (String) -> Unit,
    ): Boolean {
        stop()
        if (!hasRecordPermission()) {
            onError("需要麦克风权限才能启用 MOSS-Live 语音")
            return false
        }

        val minBuf = AudioRecord.getMinBufferSize(
            MossLiveConfig.INPUT_SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBuf <= 0) {
            onError("本机不支持 16kHz PCM 录音")
            return false
        }
        val bufferBytes = maxOf(minBuf * 2, MossLiveConfig.INPUT_FRAME_BYTES * 8)
        val primarySource = if (config.captureVoiceRecognition) {
            MediaRecorder.AudioSource.VOICE_RECOGNITION
        } else {
            MediaRecorder.AudioSource.VOICE_COMMUNICATION
        }
        val fallbackSource = if (primarySource == MediaRecorder.AudioSource.VOICE_COMMUNICATION) {
            MediaRecorder.AudioSource.VOICE_RECOGNITION
        } else {
            MediaRecorder.AudioSource.VOICE_COMMUNICATION
        }

        val record = createInitializedRecord(primarySource, bufferBytes)
            ?: createInitializedRecord(fallbackSource, bufferBytes)
            ?: run {
                onError("麦克风初始化失败或正被其他应用占用")
                return false
            }

        var aec: AcousticEchoCanceler? = null
        var ns: NoiseSuppressor? = null
        var agc: AutomaticGainControl? = null
        val sessionId = record.audioSessionId
        if (config.aecEnabled && AcousticEchoCanceler.isAvailable()) {
            aec = runCatching { AcousticEchoCanceler.create(sessionId)?.apply { enabled = true } }.getOrNull()
        }
        if (config.nsEnabled && NoiseSuppressor.isAvailable()) {
            ns = runCatching { NoiseSuppressor.create(sessionId)?.apply { enabled = true } }.getOrNull()
        }
        if (config.agcEnabled && AutomaticGainControl.isAvailable()) {
            agc = runCatching { AutomaticGainControl.create(sessionId)?.apply { enabled = true } }.getOrNull()
        }

        try {
            record.startRecording()
            if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                throw IllegalStateException("recording_state_not_active")
            }
        } catch (e: Throwable) {
            Log.w(TAG, "AudioRecord startRecording failed: ${e.javaClass.simpleName}")
            runCatching { aec?.release() }
            runCatching { ns?.release() }
            runCatching { agc?.release() }
            runCatching { record.release() }
            onError("麦克风启动失败，可能正被其他语音服务占用")
            return false
        }

        activeRecord = record
        running.set(true)
        captureThread = Thread(
            {
                captureLoop(record, aec, ns, agc, onFrame, onError)
            },
            "MossPcmCapture",
        ).apply {
            isDaemon = true
            start()
        }
        return true
    }

    override fun stop() {
        running.set(false)
        val record = activeRecord
        activeRecord = null
        if (record != null) {
            runCatching { record.stop() }
        }
        val thread = captureThread
        captureThread = null
        if (thread != null && thread !== Thread.currentThread()) {
            thread.interrupt()
            runCatching { thread.join(500L) }
        }
        _inputLevel.value = 0f
    }

    override fun release() {
        stop()
    }

    @SuppressLint("MissingPermission")
    private fun createInitializedRecord(source: Int, bufferBytes: Int): AudioRecord? =
        runCatching {
            val rec = AudioRecord(
                source,
                MossLiveConfig.INPUT_SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferBytes,
            )
            if (rec.state == AudioRecord.STATE_INITIALIZED) {
                rec
            } else {
                rec.release()
                null
            }
        }.getOrNull()

    private fun captureLoop(
        record: AudioRecord,
        aec: AcousticEchoCanceler?,
        ns: NoiseSuppressor?,
        agc: AutomaticGainControl?,
        onFrame: (ByteArray) -> Unit,
        onError: (String) -> Unit,
    ) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val readBuf = ByteArray(MossLiveConfig.INPUT_FRAME_BYTES * 2)
        val frameBuf = ByteArray(MossLiveConfig.INPUT_FRAME_BYTES)
        var frameOffset = 0
        try {
            while (running.get()) {
                val read = record.read(readBuf, 0, readBuf.size)
                if (read == AudioRecord.ERROR_INVALID_OPERATION || read == AudioRecord.ERROR_BAD_VALUE) {
                    if (running.get()) onError("麦克风读取异常，请重试")
                    break
                }
                if (read <= 0) continue

                var cursor = 0
                while (cursor < read) {
                    val toCopy = minOf(MossLiveConfig.INPUT_FRAME_BYTES - frameOffset, read - cursor)
                    readBuf.copyInto(frameBuf, destinationOffset = frameOffset, startIndex = cursor, endIndex = cursor + toCopy)
                    frameOffset += toCopy
                    cursor += toCopy
                    if (frameOffset == MossLiveConfig.INPUT_FRAME_BYTES) {
                        val completed = frameBuf.copyOf()
                        frameOffset = 0
                        _inputLevel.value = computePcm16Level(completed)
                        onFrame(completed)
                    }
                }
            }
        } catch (e: Throwable) {
            if (running.get()) {
                Log.w(TAG, "Capture loop interrupted: ${e.javaClass.simpleName}")
                onError("麦克风采集意外中断")
            }
        } finally {
            running.set(false)
            _inputLevel.value = 0f
            runCatching { record.stop() }
            runCatching { record.release() }
            runCatching { aec?.release() }
            runCatching { ns?.release() }
            runCatching { agc?.release() }
        }
    }

    private fun hasRecordPermission(): Boolean =
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    private companion object {
        const val TAG = "VianMossCapture"
    }
}
