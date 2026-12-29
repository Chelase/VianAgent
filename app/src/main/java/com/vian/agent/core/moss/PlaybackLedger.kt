package com.vian.agent.core.moss

import kotlin.math.roundToInt

/** 与下行二进制音频帧 FIFO 配对的 `response.audio.context` 引用。 */
data class AudioContextRef(
    val runId: String,
    val turnId: String,
    val chunkId: String,
)

/** 已排入本地播放队列的一块 PCM16 48kHz 音频及其帧区间 `[startFrame, endFrame)`。 */
data class QueuedAudioChunk(
    val ref: AudioContextRef,
    val pcm: ByteArray,
    val startFrame: Long,
    val endFrame: Long,
    val generation: Long,
) {
    override fun equals(other: Any?): Boolean =
        this === other || (
            other is QueuedAudioChunk &&
                ref == other.ref &&
                startFrame == other.startFrame &&
                endFrame == other.endFrame &&
                generation == other.generation &&
                pcm.contentEquals(other.pcm)
            )

    override fun hashCode(): Int {
        var result = ref.hashCode()
        result = 31 * result + pcm.contentHashCode()
        result = 31 * result + startFrame.hashCode()
        result = 31 * result + endFrame.hashCode()
        result = 31 * result + generation.hashCode()
        return result
    }
}

/** 停止某一路 run 时的回执与残留队列结算结果。 */
data class StopRunOutcome(
    val receiptEvents: List<String>,
    val partialMs: Int,
    val remainingOtherRunChunks: List<QueuedAudioChunk>,
    val completedRunIds: Set<String>,
)

/** 轮询播放进度时的回执结果。 */
data class PollPlayedOutcome(
    val receiptEvents: List<String>,
    val completedRunIds: Set<String>,
)

/**
 * 客户端播放回执账本（`playback: "client"` 精确记账，纯 Kotlin）。
 *
 * 关键不变量：
 * 1. 下行二进制帧不带 tag，必须与 `response.audio.context` FIFO 严格配对；已 stop 的 run 丢弃后续帧。
 * 2. 只有硬件真正播放过 `endFrame` 才发 `playback.chunk.completed`；`response.audio.done` 到达且该 run
 *    无未确认块时发 `playback.completed`（含零音频回复）。
 * 3. 打断（`response.audio.stop`）时：先结算已经完整播完的队首块，再仅统计**当前未完成头块**已播毫秒数
 *    作为 `played_audio_ms`（绝不累加已确认块或未播队列）；并递增 [generation] 拒绝过期代数块。
 */
class PlaybackLedger(
    private val sampleRate: Int = MossLiveConfig.OUTPUT_SAMPLE_RATE,
) {
    private val pendingContexts = ArrayDeque<AudioContextRef>()
    private val queuedChunks = ArrayDeque<QueuedAudioChunk>()
    private val finishedRuns = hashSetOf<String>()
    private val completedRuns = hashSetOf<String>()
    private val stoppedRuns = hashSetOf<String>()
    private val outstandingByRun = hashMapOf<String, Int>()
    private val acknowledgedKeys = hashSetOf<String>()
    private val turnByRun = hashMapOf<String, String>()

    private var baselineFrames: Long = 0L
    private var fedFrames: Long = 0L

    var generation: Long = 0L
        private set

    val hasPendingContexts: Boolean get() = pendingContexts.isNotEmpty()
    val hasQueuedChunks: Boolean get() = queuedChunks.isNotEmpty()
    val hasActiveRuns: Boolean
        get() = outstandingByRun.values.any { it > 0 }

    fun hasStopped(runId: String): Boolean = runId in stoppedRuns
    fun hasOutstanding(runId: String): Boolean = (outstandingByRun[runId] ?: 0) > 0
    fun turnFor(runId: String): String? = turnByRun[runId]

    /** 在播放器 `setup()` 或 `flush()` 后对齐硬件基准帧与预填充静音帧。 */
    fun resetFrameCursor(baselineFrames: Long, prerollFrames: Long = 0L) {
        this.baselineFrames = baselineFrames
        this.fedFrames = prerollFrames.coerceAtLeast(0L)
    }

    /** `response.audio.started`：允许同一 run 重新开始。 */
    fun onAudioStarted(runId: String, turnId: String = "") {
        stoppedRuns.remove(runId)
        if (turnId.isNotEmpty()) turnByRun[runId] = turnId
    }

    /** `response.audio.context`：入队等待对应二进制音频帧。 */
    fun onContext(ref: AudioContextRef) {
        pendingContexts.addLast(ref)
    }

    /**
     * 收到下行二进制 PCM16 帧：与队首 context 配对并分配帧区间 `[startFrame, endFrame)`。
     * 无配对 context 或对应 run 已停止时返回 null（调用方直接丢弃）。
     */
    fun onAudioFrame(pcm: ByteArray): QueuedAudioChunk? {
        if (pendingContexts.isEmpty()) return null
        val ref = pendingContexts.removeFirst()
        if (ref.runId in stoppedRuns) return null
        turnByRun[ref.runId] = ref.turnId
        outstandingByRun[ref.runId] = (outstandingByRun[ref.runId] ?: 0) + 1
        val frames = (pcm.size / 2).toLong()
        val start = fedFrames
        val end = start + frames
        fedFrames = end
        val chunk = QueuedAudioChunk(
            ref = ref,
            pcm = pcm,
            startFrame = start,
            endFrame = end,
            generation = generation,
        )
        if (frames > 0L) {
            queuedChunks.addLast(chunk)
        }
        return chunk
    }

    /** 确认空帧（0 帧）或直接标记单块已播完。 */
    fun onChunkPlayed(chunk: QueuedAudioChunk): PollPlayedOutcome {
        val events = mutableListOf<String>()
        val completed = linkedSetOf<String>()
        ackChunkInto(chunk.ref, events, completed)
        return PollPlayedOutcome(events, completed)
    }

    /** 根据硬件累计已播帧数 [currentPlayedFrames] 结算所有已消费完成的块。 */
    fun pollPlayed(currentPlayedFrames: Long): PollPlayedOutcome {
        val consumed = (currentPlayedFrames - baselineFrames).coerceAtLeast(0L)
        val events = mutableListOf<String>()
        val completed = linkedSetOf<String>()
        while (queuedChunks.isNotEmpty()) {
            val head = queuedChunks.first()
            if (head.generation != generation) {
                queuedChunks.removeFirst()
                continue
            }
            if (head.endFrame > consumed) break
            queuedChunks.removeFirst()
            if (head.ref.runId in stoppedRuns) continue
            ackChunkInto(head.ref, events, completed)
        }
        return PollPlayedOutcome(events, completed)
    }

    /** `response.audio.done`：服务端已发完该 run 全部音频；若已全部播完则立刻返回 `playback.completed`。 */
    fun onAudioDone(runId: String, turnId: String): PollPlayedOutcome {
        finishedRuns.add(runId)
        val events = mutableListOf<String>()
        val completed = linkedSetOf<String>()
        maybeDrainRun(runId, turnId, events, completed)
        return PollPlayedOutcome(events, completed)
    }

    /**
     * 停止 [runId]（服务端 `response.audio.stop` 或本地播放错误/焦点丢失）：
     * 1. 先结算 [playedFramesAtStop] 之前已完整播完的队首块；
     * 2. 仅统计当前未完成头块属于 [runId] 时的已播毫秒数 [StopRunOutcome.partialMs]；
     * 3. 清空队列并递增 [generation]，保留其他 run 的未播块供重新喂入；
     * 4. 若该 run 尚未停止也尚未完成，产出 `playback.stopped`。
     */
    fun onAudioStop(
        runId: String,
        turnId: String,
        playedFramesAtStop: Long,
        reason: String = "interrupted",
    ): StopRunOutcome {
        val consumed = (playedFramesAtStop - baselineFrames).coerceAtLeast(0L)
        val events = mutableListOf<String>()
        val completed = linkedSetOf<String>()

        while (queuedChunks.isNotEmpty()) {
            val head = queuedChunks.first()
            if (head.generation != generation) {
                queuedChunks.removeFirst()
                continue
            }
            if (head.endFrame > consumed) break
            queuedChunks.removeFirst()
            if (head.ref.runId in stoppedRuns) continue
            ackChunkInto(head.ref, events, completed)
        }

        var partialMs = 0
        val head = queuedChunks.firstOrNull()
        if (head != null &&
            head.generation == generation &&
            head.ref.runId == runId &&
            consumed > head.startFrame
        ) {
            val playedInHead = (consumed - head.startFrame).coerceAtMost(head.endFrame - head.startFrame)
            partialMs = (playedInHead.toDouble() / sampleRate * 1000.0).roundToInt()
        }

        val remainingOther = queuedChunks.filter { it.generation == generation && it.ref.runId != runId }
        queuedChunks.clear()
        generation++

        val alreadySettled = runId in stoppedRuns || runId in completedRuns
        stoppedRuns.add(runId)
        outstandingByRun[runId] = 0
        finishedRuns.remove(runId)

        if (!alreadySettled) {
            events.add(
                MossProtocol.buildPlaybackStopped(
                    runId = runId,
                    turnId = turnId,
                    playedAudioMs = partialMs,
                    reason = reason,
                ),
            )
        }

        return StopRunOutcome(
            receiptEvents = events,
            partialMs = partialMs,
            remainingOtherRunChunks = remainingOther,
            completedRunIds = completed,
        )
    }

    /** 在硬件 `flush()` + 预填充后，将非目标 run 的剩余音频块按新游标重新排入队列。 */
    fun requeueOtherRunChunks(
        chunks: List<QueuedAudioChunk>,
        newBaselineFrames: Long,
        newPrerollFrames: Long,
    ): List<QueuedAudioChunk> {
        resetFrameCursor(newBaselineFrames, newPrerollFrames)
        val requeued = mutableListOf<QueuedAudioChunk>()
        for (chunk in chunks) {
            if (chunk.ref.runId in stoppedRuns) continue
            val frames = (chunk.pcm.size / 2).toLong()
            if (frames <= 0L) continue
            val start = fedFrames
            val end = start + frames
            fedFrames = end
            val fresh = chunk.copy(
                startFrame = start,
                endFrame = end,
                generation = generation,
            )
            queuedChunks.addLast(fresh)
            requeued.add(fresh)
        }
        return requeued
    }

    /** 校验某块是否仍属于当前清除代数，防止清空前的旧缓冲混入下一轮播报。 */
    fun isGenerationCurrent(chunkGeneration: Long): Boolean = chunkGeneration == generation

    fun reset() {
        pendingContexts.clear()
        queuedChunks.clear()
        finishedRuns.clear()
        completedRuns.clear()
        stoppedRuns.clear()
        outstandingByRun.clear()
        acknowledgedKeys.clear()
        turnByRun.clear()
        baselineFrames = 0L
        fedFrames = 0L
        generation++
    }

    private fun ackChunkInto(
        ref: AudioContextRef,
        events: MutableList<String>,
        completed: MutableSet<String>,
    ) {
        val key = "${ref.runId}/${ref.turnId}/${ref.chunkId}"
        if (!acknowledgedKeys.add(key)) return
        events.add(MossProtocol.buildPlaybackChunkCompleted(ref.runId, ref.turnId, ref.chunkId))
        val left = ((outstandingByRun[ref.runId] ?: 1) - 1).coerceAtLeast(0)
        outstandingByRun[ref.runId] = left
        maybeDrainRun(ref.runId, ref.turnId, events, completed)
    }

    private fun maybeDrainRun(
        runId: String,
        turnId: String,
        events: MutableList<String>,
        completed: MutableSet<String>,
    ) {
        if (runId in finishedRuns &&
            (outstandingByRun[runId] ?: 0) <= 0 &&
            runId !in completedRuns &&
            runId !in stoppedRuns
        ) {
            completedRuns.add(runId)
            completed.add(runId)
            events.add(MossProtocol.buildPlaybackCompleted(runId, turnId))
        }
    }
}
