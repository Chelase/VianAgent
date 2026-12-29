package com.vian.agent.core.moss

import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * MOSS-Live 1.1 全双工实时语音会话状态机（纯 Kotlin，零 `android.*` 依赖）。
 *
 * 完整覆盖协议生命周期：
 * 1. 握手：WS(Authorization Bearer) -> `attach_session` -> 可选 `change_voice`(8s 软超时回退) ->
 *    `media.mode(tagged-v1)` + `media.configure(playback=client)` + `session.update` ->
 *    双闸门等待 `session.updated` 与 `media.configured` 均成功(15s) ->
 *    `media.output.configure` + `client_context.update` + 焦点/播放/采集就绪 + 20ms 上行节拍器。
 * 2. 播放与打断：50ms 硬件进度轮询回执 `playback.chunk.completed` / `playback.completed`；
 *    `response.audio.stop` 立即清空硬件队列并按精确头块 `partialMs` 回传 `playback.stopped`；
 *    `response.interrupted` 用实际听到的文本覆写助手字幕。
 * 3. 工具调用：`(call_id, revision)` 去重、单轮同参第 3 次循环保护、同步/异步工具执行、
 *    `conversation.item.created` 后 40ms 合批 `response.create(call_ids)`、
 *    `response.function_call.cancel_requested` 取消丢弃、后台里程碑 `bg_...` 注入播报。
 * 4. 焦点与重连：焦点丢失挂起麦克风与播放但保活 WS，焦点恢复自动续听；
 *    指数退避重连（1/2/4/8/16s，最多 5 次），401/403 致命失败，1008 恢复降级一次新会话，
 *    `session.closing(reconnect=false)` / `session.closed` 不静默重连。
 */
class MossLiveSession(
    private val scope: CoroutineScope,
    private val transport: MossWebSocketTransport,
    private val capturer: MossPcmCapturer,
    private val player: MossPcmPlayer,
    private val focusController: MossFocusController = MossFocusController.NoOp,
    private val toolExecutor: MossToolExecutor = MossToolExecutor.Empty,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val asyncToolHoldTimeoutMs: Long = MossLiveConfig.ASYNC_TOOL_HOLD_TIMEOUT_MS,
) {
    private val _state = MutableStateFlow(MossLiveUiState())
    val state: StateFlow<MossLiveUiState> = _state.asStateFlow()

    private val lock = Any()
    private val ledger = PlaybackLedger()
    private val micQueue = ConcurrentLinkedQueue<ByteArray>()
    private val silenceFrame = MossProtocol.silenceFrame640()

    private var config: MossLiveConfig = MossLiveConfig()
    private var connection: MossWebSocketConnection? = null
    private var epoch: Long = 0L

    private var savedSessionId: String? = null
    private var actualModelId: String? = null
    private var userStopping: Boolean = false
    private var noAutoReconnect: Boolean = false
    private var fatalError: String? = null
    private var reconnectAttempts: Int = 0
    private var recoverRequested: Boolean = false
    private var recoverTriedFresh: Boolean = false

    // 握手双闸门状态
    private var awaitingAttach: Boolean = false
    private var awaitingVoice: Boolean = false
    private var awaitingSessionUpdated: Boolean = false
    private var awaitingMediaConfigured: Boolean = false
    private var readyStarted: Boolean = false
    private var serverPaused: Boolean = false

    // 音频状态
    private var micRunning: Boolean = false
    private var muted: Boolean = false
    private var suspendedByFocus: Boolean = false
    private var focusHeld: Boolean = false
    @Volatile
    private var lastLevelNotifyMs: Long = 0L

    // 协程任务句柄
    private var connectJob: Job? = null
    private var eventJob: Job? = null
    private var pingJob: Job? = null
    private var attachTimerJob: Job? = null
    private var voiceTimerJob: Job? = null
    private var configTimerJob: Job? = null
    private var uploadJob: Job? = null
    private var playbackPollJob: Job? = null
    private var reconnectJob: Job? = null
    private var toolFlushJob: Job? = null
    private var closedSignal: CompletableDeferred<Unit>? = null

    // 对话 / 回合 / 播放追踪
    private var seqCounter: Long = 0L
    private var eventCounter: Long = 0L
    private val activeRuns = linkedMapOf<String, String>() // runId -> turnId
    private val playingRuns = linkedSetOf<String>()
    private val stoppingRuns = linkedSetOf<String>()
    private val runToTranscriptId = hashMapOf<String, String>()
    private val turnToUserTranscriptId = hashMapOf<String, String>()
    private val transcripts = mutableListOf<MossTranscriptItem>()

    // 文本/图片/后台事件待确认映射
    private data class PendingItemRequest(
        val eventId: String,
        val instructions: String,
        val interrupt: Boolean,
    )

    private val pendingItemRequests = hashMapOf<String, PendingItemRequest>()

    // 工具调用追踪（去重 / 取消 / 循环保护 / 40ms 合批）
    private val handledToolKeys = linkedSetOf<String>()
    private val cancelledCallIds = linkedSetOf<String>()
    private val recentToolLoopKeys = ArrayDeque<String>()
    private val activeToolJobs = hashMapOf<String, Job>()
    private val activeToolNames = linkedMapOf<String, String>()
    private val pendingToolOutputs = linkedSetOf<String>()
    private val ackedToolCalls = mutableListOf<String>()

    // ---- Public API ----

    /** 使用 [config] 启动（或重启）一条 MOSS-Live 实时语音会话。 */
    fun connect(config: MossLiveConfig) {
        val trimmedKey = config.apiKey.trim()
        val trimmedUrl = config.endpointUrl.trim()
        synchronized(lock) {
            this.config = config
            if (trimmedKey.isEmpty() || trimmedUrl.isEmpty()) {
                failLocked("请先在设置中填写 MOSS API Key 与服务地址")
                return
            }
            userStopping = false
            noAutoReconnect = false
            fatalError = null
            reconnectAttempts = 0
            recoverTriedFresh = false
            savedSessionId = null
            cancelAllJobsLocked()
            teardownAudioLocked(releaseFocus = true)
            resetSessionTransientLocked()
            val targetEpoch = ++epoch
            startConnectLocked(targetEpoch, recover = false)
        }
    }

    /** 优雅挂断：停止音频与上传 -> 发送 `session.close` -> 最多等待 5 秒 `session.closed` -> 关闭连接并归零状态。 */
    suspend fun disconnect() {
        val signal: CompletableDeferred<Unit>
        val socketToClose: MossWebSocketConnection?
        synchronized(lock) {
            if (userStopping && _state.value.phase == MossSessionPhase.IDLE) return
            userStopping = true
            reconnectJob?.cancel()
            reconnectJob = null
            cancelHandshakeTimersLocked()
            teardownAudioLocked(releaseFocus = true)
            socketToClose = connection
            signal = closedSignal ?: CompletableDeferred<Unit>().also { closedSignal = it }
            updateUiLocked(
                phase = MossSessionPhase.CLOSING,
                isMicActive = false,
                isAssistantSpeaking = false,
                isUserSpeaking = false,
                inputLevel = 0f,
                outputLevel = 0f,
                statusMessage = "正在结束实时通话…",
            )
            if (socketToClose != null && socketToClose.isOpen) {
                socketToClose.sendText(MossProtocol.buildSessionClose())
            } else {
                signal.complete(Unit)
            }
        }

        if (socketToClose != null && socketToClose.isOpen) {
            withTimeoutOrNull(MossLiveConfig.CLOSE_WAIT_TIMEOUT_MS) {
                signal.await()
            }
        }

        synchronized(lock) {
            epoch++
            cancelAllJobsLocked()
            val conn = connection
            connection = null
            conn?.close(1000, "client_disconnect")
            closedSignal = null
            resetSessionTransientLocked()
            savedSessionId = null
            userStopping = false
            noAutoReconnect = false
            fatalError = null
            updateUiLocked(
                phase = MossSessionPhase.IDLE,
                sessionId = null,
                isMicActive = false,
                isSuspendedByFocus = false,
                isUserSpeaking = false,
                isAssistantSpeaking = false,
                inputLevel = 0f,
                outputLevel = 0f,
                liveUserTranscript = "",
                liveAssistantTranscript = "",
                activeToolName = null,
                statusMessage = "通话已结束",
                errorMessage = null,
            )
        }
    }

    /** 在线更新配置（音色、语速/音量、人设与指令变更即时下发，未连接时仅保存配置）。 */
    fun updateConfig(newConfig: MossLiveConfig) {
        synchronized(lock) {
            val prev = this.config
            this.config = newConfig
            val conn = connection
            if (!readyStarted || conn == null || !conn.isOpen) return

            if (newConfig.voiceId.isNotBlank() && newConfig.voiceId != prev.voiceId) {
                sendTextLocked(MossProtocol.buildChangeVoice(newConfig.voiceId))
            }
            if (newConfig.speed != prev.speed || newConfig.volumeDb != prev.volumeDb) {
                sendTextLocked(MossProtocol.buildMediaOutputConfigure(newConfig.speed, newConfig.volumeDb))
            }
            if (newConfig.personaName != prev.personaName ||
                newConfig.personaPrompt != prev.personaPrompt ||
                newConfig.instructions != prev.instructions ||
                newConfig.scenario != prev.scenario ||
                newConfig.replyLanguage != prev.replyLanguage ||
                newConfig.idleTimeoutS != prev.idleTimeoutS
            ) {
                sendTextLocked(MossProtocol.buildSessionUpdate(newConfig, toolExecutor.definitions))
            }
        }
    }

    /** 静音切换：静音时停止上传音频并同步 `mic_state`。 */
    fun setMuted(muted: Boolean) {
        synchronized(lock) {
            if (this.muted == muted) return
            this.muted = muted
            micQueue.clear()
            if (readyStarted) {
                val effectiveMic = micRunning && !muted && !suspendedByFocus
                sendTextLocked(MossProtocol.buildMicState(effectiveMic))
            }
            updateUiLocked(
                isMuted = muted,
                isMicActive = readyStarted && micRunning && !muted && !suspendedByFocus,
                inputLevel = if (muted) 0f else _state.value.inputLevel,
            )
        }
    }

    /** 主动打断当前助手回复（仅发 `response.cancel`，不影响进行中的异步工具任务）。 */
    fun cancelResponse() {
        synchronized(lock) {
            if (!readyStarted) return
            val runId = activeRuns.keys.lastOrNull() ?: playingRuns.lastOrNull() ?: return
            sendTextLocked(MossProtocol.buildResponseCancel(runId = runId))
        }
    }

    /** 在实时会话中发送文字消息（创建 item 后等 `conversation.item.created` 再触发 `response.create`）。 */
    fun sendTextMessage(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return false
        synchronized(lock) {
            val conn = connection
            if (!readyStarted || conn == null || !conn.isOpen) return false
            recentToolLoopKeys.clear()
            val itemId = nextItemId("u")
            transcripts += MossTranscriptItem(
                id = "local_${++seqCounter}",
                role = MossTranscriptRole.USER,
                text = trimmed,
                isFinal = true,
                timestampMs = clockMs(),
            )
            pendingItemRequests[itemId] = PendingItemRequest(
                eventId = nextEventId(),
                instructions = DEFAULT_TEXT_REPLY_INSTRUCTIONS,
                interrupt = true,
            )
            val sent = sendTextLocked(MossProtocol.buildUserTextItemCreate(itemId, trimmed))
            if (!sent) {
                pendingItemRequests.remove(itemId)
                return false
            }
            updateUiLocked(transcripts = transcripts.toList())
            return true
        }
    }

    /** 在实时会话中发送截图/图片（支持纯 base64 或 `data:image/...` URL）。 */
    fun sendImageMessage(
        text: String,
        jpegBase64: String,
        mimeType: String = "image/jpeg",
    ): Boolean {
        if (jpegBase64.isBlank()) return false
        synchronized(lock) {
            val conn = connection
            if (!readyStarted || conn == null || !conn.isOpen) return false
            recentToolLoopKeys.clear()
            val itemId = nextItemId("img")
            val label = text.trim().ifEmpty { "发送了一张图片" }
            transcripts += MossTranscriptItem(
                id = "local_${++seqCounter}",
                role = MossTranscriptRole.USER,
                text = label,
                isFinal = true,
                timestampMs = clockMs(),
            )
            pendingItemRequests[itemId] = PendingItemRequest(
                eventId = nextEventId(),
                instructions = DEFAULT_IMAGE_REPLY_INSTRUCTIONS,
                interrupt = true,
            )
            val sent = sendTextLocked(
                MossProtocol.buildUserImageItemCreate(
                    itemId = itemId,
                    jpegBase64 = jpegBase64,
                    caption = text,
                    mimeType = mimeType,
                ),
            )
            if (!sent) {
                pendingItemRequests.remove(itemId)
                return false
            }
            updateUiLocked(transcripts = transcripts.toList())
            return true
        }
    }

    /**
     * 注入后台任务/Skydive 关键节点播报（`bg_...` 消息 -> 等 `conversation.item.created` -> `response.create(interrupt=false)`）。
     */
    fun injectBackgroundMilestone(
        id: String,
        summary: String,
        instructions: String = DEFAULT_BG_MILESTONE_INSTRUCTIONS,
    ): Boolean {
        val trimmed = summary.trim()
        if (trimmed.isEmpty()) return false
        synchronized(lock) {
            val conn = connection
            if (!readyStarted || userStopping || conn == null || !conn.isOpen) return false
            val rawId = id.trim().replace(Regex("[^A-Za-z0-9_-]"), "_").take(40)
            val itemId = if (rawId.startsWith("bg_")) rawId else "bg_${rawId.ifEmpty { (++seqCounter).toString() }}"
            pendingItemRequests[itemId] = PendingItemRequest(
                eventId = nextEventId(),
                instructions = instructions,
                interrupt = false,
            )
            val sent = sendTextLocked(MossProtocol.buildBackgroundMilestoneItemCreate(itemId, trimmed))
            if (!sent) {
                pendingItemRequests.remove(itemId)
                return false
            }
            return true
        }
    }

    /** 直接原样朗读（`response.create.speech`）。 */
    fun announceSpeech(speech: String, interrupt: Boolean = false): Boolean {
        val trimmed = speech.trim()
        if (trimmed.isEmpty()) return false
        synchronized(lock) {
            val conn = connection
            if (!readyStarted || conn == null || !conn.isOpen) return false
            return sendTextLocked(
                MossProtocol.buildResponseCreateSpeech(
                    speech = trimmed,
                    eventId = nextEventId(),
                    interrupt = interrupt,
                ),
            )
        }
    }

    /** 主动取消挂起的服务端异步工具任务（`session.tool_task.cancel`）。 */
    fun cancelToolTask(taskId: String, expectedRevision: Int): Boolean {
        if (taskId.isBlank()) return false
        synchronized(lock) {
            val conn = connection
            if (!readyStarted || conn == null || !conn.isOpen) return false
            return sendTextLocked(MossProtocol.buildToolTaskCancel(taskId, expectedRevision))
        }
    }

    /**
     * 音频焦点被导航播报/车载电话抢走：静音上行、立刻清空播放并回传 `playback.stopped(focus_lost)`，
     * **保持 WebSocket 与焦点请求不断开**，待焦点归还后自动续听。
     */
    fun onAudioFocusLost() {
        synchronized(lock) {
            if (suspendedByFocus) return
            suspendedByFocus = true
            micQueue.clear()
            if (readyStarted) {
                sendTextLocked(MossProtocol.buildMicState(false))
                val runsToStop = (playingRuns + activeRuns.keys).distinct()
                if (runsToStop.isNotEmpty()) {
                    val playedAtStop = runCatching { player.flush() }.getOrDefault(0L)
                    for (runId in runsToStop) {
                        val turnId = activeRuns[runId] ?: ledger.turnFor(runId).orEmpty()
                        val outcome = ledger.onAudioStop(
                            runId = runId,
                            turnId = turnId,
                            playedFramesAtStop = playedAtStop,
                            reason = "focus_lost",
                        )
                        outcome.receiptEvents.forEach(::sendTextLocked)
                        sendTextLocked(MossProtocol.buildResponseCancel(runId = runId))
                        playingRuns.remove(runId)
                    }
                    val newBaseline = runCatching { player.getPlayedFrames() }.getOrDefault(playedAtStop)
                    val newPreroll = runCatching { player.feedPreroll() }.getOrDefault(0)
                    ledger.resetFrameCursor(newBaseline, newPreroll.toLong())
                    playbackPollJob?.cancel()
                    playbackPollJob = null
                }
            }
            updateUiLocked(
                isSuspendedByFocus = true,
                isMicActive = false,
                isAssistantSpeaking = false,
                inputLevel = 0f,
                outputLevel = 0f,
                statusMessage = "音频焦点被占用，已暂停收音与播报",
            )
        }
    }

    /** 系统归还音频焦点：取消静音并恢复 20ms 上行。 */
    fun onAudioFocusGained() {
        synchronized(lock) {
            if (!suspendedByFocus) return
            suspendedByFocus = false
            val effectiveMic = readyStarted && micRunning && !muted
            if (readyStarted) {
                sendTextLocked(MossProtocol.buildMicState(effectiveMic))
            }
            updateUiLocked(
                isSuspendedByFocus = false,
                isMicActive = effectiveMic,
                statusMessage = if (serverPaused) "已进入待机，说话或输入即可唤醒" else "正在聆听",
            )
        }
    }

    fun clearTranscripts() {
        synchronized(lock) {
            transcripts.clear()
            runToTranscriptId.clear()
            turnToUserTranscriptId.clear()
            updateUiLocked(
                transcripts = emptyList(),
                liveUserTranscript = "",
                liveAssistantTranscript = "",
            )
        }
    }

    /** 非挂起释放（如 Service/Activity 销毁时调用）。 */
    fun release() {
        synchronized(lock) {
            userStopping = true
            epoch++
            cancelAllJobsLocked()
            teardownAudioLocked(releaseFocus = true)
            val conn = connection
            connection = null
            conn?.close(1000, "release")
            closedSignal?.complete(Unit)
            closedSignal = null
            resetSessionTransientLocked()
            updateUiLocked(
                phase = MossSessionPhase.IDLE,
                isMicActive = false,
                isSuspendedByFocus = false,
                isUserSpeaking = false,
                isAssistantSpeaking = false,
                inputLevel = 0f,
                outputLevel = 0f,
                activeToolName = null,
            )
        }
    }

    // ---- Connection & Handshake ----

    private fun startConnectLocked(targetEpoch: Long, recover: Boolean) {
        val currentCfg = config
        updateUiLocked(
            phase = if (recover) MossSessionPhase.RECONNECTING else MossSessionPhase.CONNECTING,
            statusMessage = if (recover) "正在恢复实时会话…" else "正在连接 MOSS-Live…",
            errorMessage = null,
        )
        connectJob?.cancel()
        connectJob = scope.launch {
            val conn = try {
                transport.connect(
                    url = currentCfg.endpointUrl.trim(),
                    apiKey = currentCfg.apiKey.trim(),
                    connectTimeoutMs = MossLiveConfig.CONNECT_TIMEOUT_MS,
                )
            } catch (error: Throwable) {
                synchronized(lock) {
                    if (targetEpoch != epoch || userStopping) return@launch
                    onConnectErrorLocked(targetEpoch, error, recover)
                }
                return@launch
            }

            synchronized(lock) {
                if (targetEpoch != epoch || userStopping) {
                    conn.close(1000, "stale_connect")
                    return@launch
                }
                connection = conn
                recoverRequested = recover && !savedSessionId.isNullOrBlank()
                awaitingAttach = true
                startEventCollectorLocked(conn, targetEpoch)
                startPingTimerLocked(targetEpoch)
                armAttachTimerLocked(targetEpoch)
                sendTextLocked(
                    MossProtocol.buildAttachSession(
                        sessionId = if (recoverRequested) savedSessionId else null,
                    ),
                )
            }
        }
    }

    private fun onConnectErrorLocked(targetEpoch: Long, error: Throwable, recover: Boolean) {
        if (targetEpoch != epoch) return
        val status = (error as? MossConnectException)?.httpStatusCode
        when (status) {
            401, 403 -> failLocked("MOSS API Key 无效或无权限（HTTP $status）")
            429 -> scheduleReconnectLocked(
                recover = recover,
                note = "实时会话并发名额已满（最多 3 路），正在重试…",
                exhaustedMessage = "当前账号实时会话已达上限（最多 3 路），请结束其他设备会话后重试。",
            )

            else -> {
                if (recover) {
                    scheduleReconnectLocked(
                        recover = true,
                        note = "网络异常，正在重连…",
                    )
                } else {
                    failLocked(error.message?.takeIf { it.isNotBlank() } ?: "无法连接到 MOSS 实时服务")
                }
            }
        }
    }

    private fun startEventCollectorLocked(conn: MossWebSocketConnection, targetEpoch: Long) {
        eventJob?.cancel()
        eventJob = scope.launch {
            conn.events.collect { socketEvent ->
                synchronized(lock) {
                    if (targetEpoch != epoch) return@collect
                    when (socketEvent) {
                        is MossSocketEvent.TextMessage -> handleServerTextLocked(socketEvent.text, targetEpoch)
                        is MossSocketEvent.BinaryMessage -> handleServerBinaryLocked(socketEvent.bytes, targetEpoch)
                        is MossSocketEvent.Closed -> onSocketClosedLocked(targetEpoch, socketEvent.code, socketEvent.reason)
                        is MossSocketEvent.Failure -> onSocketFailureLocked(targetEpoch, socketEvent)
                    }
                }
            }
        }
    }

    private fun startPingTimerLocked(targetEpoch: Long) {
        pingJob?.cancel()
        pingJob = scope.launch {
            while (isActive) {
                delay(MossLiveConfig.PING_INTERVAL_MS)
                synchronized(lock) {
                    if (targetEpoch != epoch) return@launch
                    val conn = connection
                    if (conn != null && conn.isOpen) {
                        sendTextLocked(MossProtocol.buildPing(clockMs()))
                    }
                }
            }
        }
    }

    private fun armAttachTimerLocked(targetEpoch: Long) {
        attachTimerJob?.cancel()
        attachTimerJob = scope.launch {
            delay(MossLiveConfig.ATTACH_TIMEOUT_MS)
            synchronized(lock) {
                if (targetEpoch != epoch || !awaitingAttach) return@launch
                if (recoverRequested && !recoverTriedFresh) {
                    fallbackFreshLocked()
                } else {
                    failLocked("附着实时会话超时，请稍后重试")
                }
            }
        }
    }

    private fun armVoiceTimerLocked(targetEpoch: Long) {
        voiceTimerJob?.cancel()
        voiceTimerJob = scope.launch {
            delay(MossLiveConfig.CHANGE_VOICE_TIMEOUT_MS)
            synchronized(lock) {
                if (targetEpoch != epoch || !awaitingVoice) return@launch
                awaitingVoice = false
                updateUiLocked(statusMessage = "音色切换超时，已使用默认音色继续")
                sendConfigLocked(targetEpoch)
            }
        }
    }

    private fun sendConfigLocked(targetEpoch: Long) {
        if (targetEpoch != epoch || userStopping) return
        awaitingSessionUpdated = true
        awaitingMediaConfigured = true
        sendTextLocked(MossProtocol.buildMediaMode("tagged-v1"))
        sendTextLocked(MossProtocol.buildMediaConfigure(outputSampleRate = MossLiveConfig.OUTPUT_SAMPLE_RATE, playback = "client"))
        sendTextLocked(MossProtocol.buildSessionUpdate(config, toolExecutor.definitions))

        configTimerJob?.cancel()
        configTimerJob = scope.launch {
            delay(MossLiveConfig.CONFIG_TIMEOUT_MS)
            synchronized(lock) {
                if (targetEpoch != epoch || readyStarted) return@launch
                if (recoverRequested) {
                    scheduleReconnectLocked(recover = true, note = "会话配置超时，正在重连…")
                } else {
                    failLocked("会话配置超时，请检查网络后重试")
                }
            }
        }
    }

    private fun maybeFinishConfigLocked(targetEpoch: Long) {
        if (targetEpoch != epoch || userStopping || readyStarted) return
        if (awaitingSessionUpdated || awaitingMediaConfigured) return
        readyStarted = true
        configTimerJob?.cancel()
        configTimerJob = null

        sendTextLocked(MossProtocol.buildMediaOutputConfigure(config.speed, config.volumeDb))
        sendTextLocked(MossProtocol.buildClientContextUpdate(config.timeZone))

        beginAudioLocked(targetEpoch)

        val nextPhase = if (serverPaused) MossSessionPhase.PAUSED else MossSessionPhase.READY
        updateUiLocked(
            phase = nextPhase,
            sessionId = savedSessionId,
            actualModelId = actualModelId,
            isMicActive = micRunning && !muted && !suspendedByFocus,
            statusMessage = when {
                suspendedByFocus -> "音频焦点被占用，已暂停收音与播报"
                serverPaused -> "已进入待机，说话或输入即可唤醒"
                !micRunning -> "麦克风不可用（仍可使用文字对话）"
                else -> "正在聆听"
            },
            errorMessage = null,
        )
    }

    private fun beginAudioLocked(targetEpoch: Long) {
        if (!focusHeld) {
            focusHeld = focusController.acquire(
                config = config,
                onFocusLost = { onAudioFocusLost() },
                onFocusGained = { onAudioFocusGained() },
            )
        }
        val playerOk = runCatching { player.setup(config) }.getOrDefault(false)
        if (playerOk) {
            val base = runCatching { player.getPlayedFrames() }.getOrDefault(0L)
            val preroll = runCatching { player.feedPreroll() }.getOrDefault(0)
            ledger.resetFrameCursor(baselineFrames = base, prerollFrames = preroll.toLong())
        }

        micQueue.clear()
        val micOk = runCatching {
            capturer.start(
                config = config,
                onFrame = { frame -> onMicFrame(targetEpoch, frame) },
                onError = { msg -> onMicError(targetEpoch, msg) },
            )
        }.getOrDefault(false)
        micRunning = micOk
        sendTextLocked(MossProtocol.buildMicState(micOk && !muted && !suspendedByFocus))
        if (micOk) {
            startUploadPacerLocked(targetEpoch)
        }
    }

    // ---- Audio Upload Pacer (20ms) ----

    private fun onMicFrame(targetEpoch: Long, frame: ByteArray) {
        if (targetEpoch != epoch) return
        if (muted || suspendedByFocus || !micRunning) return
        if (micQueue.size < MAX_MIC_QUEUE_FRAMES) {
            micQueue.offer(frame)
        }
        val level = computePcm16Level(frame)
        val now = clockMs()
        if (now - lastLevelNotifyMs >= LEVEL_NOTIFY_INTERVAL_MS ||
            abs(level - _state.value.inputLevel) > LEVEL_NOTIFY_DELTA
        ) {
            lastLevelNotifyMs = now
            synchronized(lock) {
                if (targetEpoch == epoch && readyStarted && !muted && !suspendedByFocus) {
                    updateUiLocked(inputLevel = level)
                }
            }
        }
    }

    private fun onMicError(targetEpoch: Long, message: String) {
        synchronized(lock) {
            if (targetEpoch != epoch) return
            micRunning = false
            micQueue.clear()
            if (readyStarted) {
                sendTextLocked(MossProtocol.buildMicState(false))
            }
            updateUiLocked(
                isMicActive = false,
                inputLevel = 0f,
                statusMessage = message.ifBlank { "麦克风不可用" },
            )
        }
    }

    private fun startUploadPacerLocked(targetEpoch: Long) {
        uploadJob?.cancel()
        uploadJob = scope.launch {
            while (isActive) {
                delay(MossLiveConfig.INPUT_FRAME_MS)
                val shouldUpload = synchronized(lock) {
                    if (targetEpoch != epoch || !readyStarted) return@launch
                    val conn = connection
                    if (conn == null || !conn.isOpen) return@launch
                    if (!muted && !suspendedByFocus && micRunning) {
                        val frame = micQueue.poll() ?: silenceFrame
                        conn.sendBinary(MossProtocol.tagAudioFrame(frame, tagged = true))
                    }
                    true
                }
                if (!shouldUpload) break
            }
        }
    }

    // ---- Server Event Handling ----

    private fun handleServerTextLocked(raw: String, targetEpoch: Long) {
        val event = MossProtocol.parseServerEvent(raw) ?: return
        when (event) {
            is MossServerEvent.SessionAttached -> onSessionAttachedLocked(event, targetEpoch)
            is MossServerEvent.VoiceChanged -> onVoiceChangedLocked(event, targetEpoch)
            is MossServerEvent.SessionUpdated -> onSessionUpdatedLocked(event, targetEpoch)
            is MossServerEvent.MediaConfigured -> onMediaConfiguredLocked(event, targetEpoch)
            is MossServerEvent.MediaOutputConfigured -> onMediaOutputConfiguredLocked(event)
            is MossServerEvent.ClientContextUpdated -> {
                if (!event.accepted && !event.error.isNullOrBlank()) {
                    updateUiLocked(statusMessage = "时区设置未生效：${event.error}")
                }
            }

            is MossServerEvent.ConversationItemCreated -> onItemCreatedLocked(event, targetEpoch)
            is MossServerEvent.ResponseCreated -> onResponseCreatedLocked(event)
            is MossServerEvent.ResponseAudioStarted -> onAudioStartedLocked(event)
            is MossServerEvent.ResponseAudioContext -> onAudioContextLocked(event)
            is MossServerEvent.ResponseAudioDone -> onAudioDoneLocked(event)
            is MossServerEvent.ResponseAudioStop -> onAudioStopLocked(event)
            is MossServerEvent.OutputTranscriptUpdated -> onOutputTranscriptLocked(event.runId, event.turnId, event.text, done = false)
            is MossServerEvent.OutputTranscriptDone -> onOutputTranscriptLocked(event.runId, event.turnId, event.text, done = true)
            is MossServerEvent.InputTranscriptUpdated -> updateUiLocked(liveUserTranscript = event.text)
            is MossServerEvent.InputTranscriptDone -> onInputTranscriptDoneLocked(event)
            is MossServerEvent.InputTranscriptRevised -> onInputTranscriptRevisedLocked(event)
            MossServerEvent.InputSpeechStarted -> updateUiLocked(isUserSpeaking = true)
            MossServerEvent.InputSpeechStopped -> updateUiLocked(isUserSpeaking = false, inputLevel = 0f)
            is MossServerEvent.ResponseInterrupted -> onResponseInterruptedLocked(event)
            is MossServerEvent.ResponseEnded -> onResponseEndedLocked(event)
            is MossServerEvent.FunctionCallArgumentsDone -> onFunctionCallLocked(event, targetEpoch)
            is MossServerEvent.FunctionCallCancelRequested -> onFunctionCallCancelRequestedLocked(event)
            MossServerEvent.SessionPaused -> {
                serverPaused = true
                if (readyStarted) {
                    updateUiLocked(
                        phase = MossSessionPhase.PAUSED,
                        statusMessage = "已进入待机，说话或输入即可唤醒",
                    )
                }
            }

            is MossServerEvent.SessionResumed -> {
                serverPaused = false
                if (readyStarted) {
                    updateUiLocked(
                        phase = MossSessionPhase.READY,
                        statusMessage = if (suspendedByFocus) "音频焦点被占用，已暂停收音与播报" else "正在聆听",
                    )
                }
            }

            is MossServerEvent.SessionClosing -> {
                if (event.reconnect == false) {
                    noAutoReconnect = true
                }
            }

            is MossServerEvent.SessionClosed -> onSessionClosedLocked(event)
            is MossServerEvent.ServerError -> onServerErrorLocked(event, targetEpoch)
            is MossServerEvent.ResponseDone,
            MossServerEvent.ResponseCancelled,
            is MossServerEvent.ToolTaskUpdated,
            MossServerEvent.Pong,
            MossServerEvent.Heartbeat,
            is MossServerEvent.Unknown,
            -> Unit
        }
    }

    private fun onSessionAttachedLocked(event: MossServerEvent.SessionAttached, targetEpoch: Long) {
        attachTimerJob?.cancel()
        attachTimerJob = null
        awaitingAttach = false
        reconnectAttempts = 0
        if (event.sessionId.isBlank()) {
            failLocked("服务端未返回有效会话 ID")
            return
        }
        savedSessionId = event.sessionId
        actualModelId = event.actualModelId
        updateUiLocked(
            sessionId = savedSessionId,
            actualModelId = actualModelId,
            statusMessage = "正在配置会话…",
        )
        if (config.voiceId.isNotBlank()) {
            awaitingVoice = true
            sendTextLocked(MossProtocol.buildChangeVoice(config.voiceId))
            armVoiceTimerLocked(targetEpoch)
        } else {
            sendConfigLocked(targetEpoch)
        }
    }

    private fun onVoiceChangedLocked(event: MossServerEvent.VoiceChanged, targetEpoch: Long) {
        voiceTimerJob?.cancel()
        voiceTimerJob = null
        if (event.name.isNotBlank()) {
            val matchedName = kCuratedMossVoices.firstOrNull { it.id == event.name }?.name
            config = config.copy(
                voiceId = event.name,
                voiceName = matchedName ?: config.voiceName,
            )
        }
        if (awaitingVoice) {
            awaitingVoice = false
            sendConfigLocked(targetEpoch)
        }
    }

    private fun onSessionUpdatedLocked(event: MossServerEvent.SessionUpdated, targetEpoch: Long) {
        if (!awaitingSessionUpdated) {
            if (event.error.isNotEmpty()) {
                updateUiLocked(statusMessage = "会话更新未生效：${event.error}")
            }
            return
        }
        awaitingSessionUpdated = false
        if (event.error.isNotEmpty()) {
            configTimerJob?.cancel()
            configTimerJob = null
            failLocked("会话配置失败：${event.error}")
            return
        }
        maybeFinishConfigLocked(targetEpoch)
    }

    private fun onMediaConfiguredLocked(event: MossServerEvent.MediaConfigured, targetEpoch: Long) {
        if (readyStarted) return
        awaitingMediaConfigured = false
        if (event.error.isNotEmpty()) {
            configTimerJob?.cancel()
            configTimerJob = null
            failLocked("媒体配置失败：${event.error}")
            return
        }
        maybeFinishConfigLocked(targetEpoch)
    }

    private fun onMediaOutputConfiguredLocked(event: MossServerEvent.MediaOutputConfigured) {
        val speed = event.speed?.toFloat()
        val vol = event.volumeDb?.toFloat()
        if (speed != null || vol != null) {
            config = config.copy(
                speed = speed ?: config.speed,
                volumeDb = vol ?: config.volumeDb,
            )
        }
    }

    private fun onServerErrorLocked(event: MossServerEvent.ServerError, targetEpoch: Long) {
        if (awaitingAttach && recoverRequested && !recoverTriedFresh) {
            fallbackFreshLocked()
            return
        }
        if (awaitingVoice) {
            awaitingVoice = false
            voiceTimerJob?.cancel()
            voiceTimerJob = null
            updateUiLocked(statusMessage = "音色设置未生效，使用默认音色继续：${event.message}")
            sendConfigLocked(targetEpoch)
            return
        }
        val codeLower = event.code.orEmpty().lowercase()
        if (codeLower.contains("401") || codeLower.contains("403") || codeLower.contains("auth")) {
            failLocked("API Key 无效或无权限：${event.message}")
            return
        }
        updateUiLocked(statusMessage = "服务端提示：${event.message}")
    }

    // ---- Audio Playback & Barge-In ----

    private fun onAudioStartedLocked(event: MossServerEvent.ResponseAudioStarted) {
        if (event.runId.isBlank()) return
        ledger.onAudioStarted(event.runId, event.turnId)
        playingRuns.add(event.runId)
        updateUiLocked(isAssistantSpeaking = playingRuns.isNotEmpty())
    }

    private fun onAudioContextLocked(event: MossServerEvent.ResponseAudioContext) {
        if (event.runId.isBlank() || event.chunkId.isBlank()) return
        ledger.onContext(AudioContextRef(event.runId, event.turnId, event.chunkId))
    }

    private fun handleServerBinaryLocked(pcm: ByteArray, targetEpoch: Long) {
        val chunk = ledger.onAudioFrame(pcm) ?: return
        if (chunk.ref.runId in stoppingRuns) return
        if (suspendedByFocus) {
            val played = runCatching { player.getPlayedFrames() }.getOrDefault(0L)
            val outcome = ledger.onAudioStop(chunk.ref.runId, chunk.ref.turnId, played, reason = "focus_lost")
            outcome.receiptEvents.forEach(::sendTextLocked)
            return
        }
        if (chunk.pcm.isEmpty()) {
            val outcome = ledger.onChunkPlayed(chunk)
            outcome.receiptEvents.forEach(::sendTextLocked)
            playingRuns.removeAll(outcome.completedRunIds)
            updateUiLocked(isAssistantSpeaking = playingRuns.isNotEmpty())
            return
        }
        val fed = runCatching { player.feed(chunk.pcm) }.getOrDefault(false)
        if (!fed) {
            val played = runCatching { player.getPlayedFrames() }.getOrDefault(0L)
            val outcome = ledger.onAudioStop(chunk.ref.runId, chunk.ref.turnId, played, reason = "playback_error")
            outcome.receiptEvents.forEach(::sendTextLocked)
            playingRuns.remove(chunk.ref.runId)
            updateUiLocked(
                isAssistantSpeaking = playingRuns.isNotEmpty(),
                outputLevel = 0f,
                statusMessage = "音频播放失败",
            )
            return
        }
        playingRuns.add(chunk.ref.runId)
        updateUiLocked(
            isAssistantSpeaking = true,
            outputLevel = computePcm16Level(chunk.pcm),
        )
        ensurePlaybackPollerLocked(targetEpoch)
    }

    private fun ensurePlaybackPollerLocked(targetEpoch: Long) {
        if (playbackPollJob != null && playbackPollJob?.isActive == true) return
        playbackPollJob = scope.launch {
            while (isActive) {
                delay(MossLiveConfig.PLAYBACK_POLL_INTERVAL_MS)
                synchronized(lock) {
                    if (targetEpoch != epoch || !readyStarted) {
                        playbackPollJob = null
                        return@launch
                    }
                    if (!ledger.hasQueuedChunks) {
                        playbackPollJob = null
                        if (playingRuns.isEmpty()) {
                            updateUiLocked(isAssistantSpeaking = false, outputLevel = 0f)
                        }
                        return@launch
                    }
                    val played = runCatching { player.getPlayedFrames() }.getOrDefault(0L)
                    val outcome = ledger.pollPlayed(played)
                    outcome.receiptEvents.forEach(::sendTextLocked)
                    if (outcome.completedRunIds.isNotEmpty()) {
                        playingRuns.removeAll(outcome.completedRunIds)
                        updateUiLocked(
                            isAssistantSpeaking = playingRuns.isNotEmpty(),
                            outputLevel = if (playingRuns.isEmpty()) 0f else _state.value.outputLevel,
                        )
                    }
                    if (!ledger.hasQueuedChunks) {
                        playbackPollJob = null
                        return@launch
                    }
                }
            }
        }
    }

    private fun onAudioDoneLocked(event: MossServerEvent.ResponseAudioDone) {
        if (event.runId.isBlank()) return
        val outcome = ledger.onAudioDone(event.runId, event.turnId)
        outcome.receiptEvents.forEach(::sendTextLocked)
        if (outcome.completedRunIds.isNotEmpty()) {
            playingRuns.removeAll(outcome.completedRunIds)
            updateUiLocked(
                isAssistantSpeaking = playingRuns.isNotEmpty(),
                outputLevel = if (playingRuns.isEmpty()) 0f else _state.value.outputLevel,
            )
        }
    }

    private fun onAudioStopLocked(event: MossServerEvent.ResponseAudioStop) {
        val runId = event.runId
        if (runId.isBlank()) return
        if (runId in stoppingRuns || ledger.hasStopped(runId)) return
        stoppingRuns.add(runId)
        playingRuns.remove(runId)
        try {
            val playedAtStop = runCatching { player.flush() }.getOrDefault(0L)
            val outcome = ledger.onAudioStop(
                runId = runId,
                turnId = event.turnId,
                playedFramesAtStop = playedAtStop,
                reason = event.reason,
            )
            outcome.receiptEvents.forEach(::sendTextLocked)
            playingRuns.removeAll(outcome.completedRunIds)

            val newBaseline = runCatching { player.getPlayedFrames() }.getOrDefault(playedAtStop)
            val newPreroll = runCatching { player.feedPreroll() }.getOrDefault(0)
            val requeued = ledger.requeueOtherRunChunks(
                chunks = outcome.remainingOtherRunChunks,
                newBaselineFrames = newBaseline,
                newPrerollFrames = newPreroll.toLong(),
            )
            for (chunk in requeued) {
                runCatching { player.feed(chunk.pcm) }
            }
            if (!ledger.hasQueuedChunks) {
                playbackPollJob?.cancel()
                playbackPollJob = null
            }
        } finally {
            stoppingRuns.remove(runId)
        }
        updateUiLocked(
            isAssistantSpeaking = playingRuns.isNotEmpty(),
            outputLevel = if (playingRuns.isEmpty()) 0f else _state.value.outputLevel,
        )
    }

    // ---- Transcripts & Response Lifecycle ----

    private fun ensureAssistantTranscriptLocked(runId: String, turnId: String): Int {
        val existingId = runToTranscriptId[runId]
        if (existingId != null) {
            val idx = transcripts.indexOfFirst { it.id == existingId }
            if (idx >= 0) return idx
        }
        val item = MossTranscriptItem(
            id = "a_${++seqCounter}",
            role = MossTranscriptRole.ASSISTANT,
            text = "",
            isFinal = false,
            timestampMs = clockMs(),
            runId = runId,
            turnId = turnId.ifBlank { null },
        )
        transcripts += item
        runToTranscriptId[runId] = item.id
        return transcripts.lastIndex
    }

    private fun onResponseCreatedLocked(event: MossServerEvent.ResponseCreated) {
        if (event.runId.isBlank()) return
        activeRuns[event.runId] = event.turnId
        ensureAssistantTranscriptLocked(event.runId, event.turnId)
        updateUiLocked(transcripts = transcripts.toList())
    }

    private fun onOutputTranscriptLocked(runId: String, turnId: String, text: String, done: Boolean) {
        if (runId.isBlank()) return
        val idx = ensureAssistantTranscriptLocked(runId, turnId)
        val prev = transcripts[idx]
        transcripts[idx] = prev.copy(
            text = text,
            isFinal = done || prev.isFinal,
        )
        updateUiLocked(
            liveAssistantTranscript = if (done) "" else text,
            transcripts = transcripts.toList(),
        )
    }

    private fun onResponseInterruptedLocked(event: MossServerEvent.ResponseInterrupted) {
        val runId = event.runId
        if (!runId.isNullOrBlank()) {
            val idx = ensureAssistantTranscriptLocked(runId, event.turnId)
            val prev = transcripts[idx]
            transcripts[idx] = prev.copy(
                text = event.text ?: prev.text,
                isInterrupted = true,
                isFinal = true,
            )
            if (runId !in stoppingRuns && runId in playingRuns && !ledger.hasStopped(runId)) {
                val played = runCatching { player.flush() }.getOrDefault(0L)
                val outcome = ledger.onAudioStop(runId, event.turnId, played, reason = event.reason ?: "interrupted")
                // response.interrupted 兜底清空：补发已完成块回执，不再补发迟到的 playback.stopped
                outcome.receiptEvents
                    .filter { it.contains("\"playback.chunk.completed\"") || it.contains("\"playback.completed\"") }
                    .forEach(::sendTextLocked)
                val newBase = runCatching { player.getPlayedFrames() }.getOrDefault(played)
                val newPreroll = runCatching { player.feedPreroll() }.getOrDefault(0)
                ledger.resetFrameCursor(newBase, newPreroll.toLong())
            }
            playingRuns.remove(runId)
            activeRuns.remove(runId)
        } else {
            for (activeId in activeRuns.keys.toList()) {
                val idx = runToTranscriptId[activeId]?.let { tid -> transcripts.indexOfFirst { it.id == tid } } ?: -1
                if (idx >= 0) {
                    val prev = transcripts[idx]
                    transcripts[idx] = prev.copy(
                        text = event.text ?: prev.text,
                        isInterrupted = true,
                        isFinal = true,
                    )
                }
                playingRuns.remove(activeId)
            }
            activeRuns.clear()
        }
        updateUiLocked(
            liveAssistantTranscript = "",
            isAssistantSpeaking = playingRuns.isNotEmpty(),
            outputLevel = if (playingRuns.isEmpty()) 0f else _state.value.outputLevel,
            transcripts = transcripts.toList(),
        )
    }

    private fun onResponseEndedLocked(event: MossServerEvent.ResponseEnded) {
        if (event.runId.isBlank()) return
        val idx = ensureAssistantTranscriptLocked(event.runId, event.turnId)
        val prev = transcripts[idx]
        if (event.status == "completed") {
            transcripts[idx] = prev.copy(isFinal = true)
        } else if (prev.text.isBlank()) {
            transcripts.removeAt(idx)
            runToTranscriptId.remove(event.runId)
        } else {
            transcripts[idx] = prev.copy(isFinal = true, isInterrupted = true)
        }
        activeRuns.remove(event.runId)
        if (!ledger.hasOutstanding(event.runId)) {
            playingRuns.remove(event.runId)
        }
        updateUiLocked(
            liveAssistantTranscript = "",
            isAssistantSpeaking = playingRuns.isNotEmpty(),
            outputLevel = if (playingRuns.isEmpty()) 0f else _state.value.outputLevel,
            transcripts = transcripts.toList(),
        )
    }

    private fun upsertUserTranscriptLocked(turnId: String, text: String) {
        if (turnId.isNotBlank()) {
            val existingId = turnToUserTranscriptId[turnId]
            if (existingId != null) {
                val idx = transcripts.indexOfFirst { it.id == existingId }
                if (idx >= 0) {
                    transcripts[idx] = transcripts[idx].copy(text = text, isFinal = true)
                    return
                }
            }
        }
        val item = MossTranscriptItem(
            id = "u_${++seqCounter}",
            role = MossTranscriptRole.USER,
            text = text,
            isFinal = true,
            timestampMs = clockMs(),
            turnId = turnId.ifBlank { null },
        )
        transcripts += item
        if (turnId.isNotBlank()) {
            turnToUserTranscriptId[turnId] = item.id
        }
    }

    private fun onInputTranscriptDoneLocked(event: MossServerEvent.InputTranscriptDone) {
        val text = event.text.trim()
        if (text.isEmpty()) {
            updateUiLocked(liveUserTranscript = "")
            return
        }
        recentToolLoopKeys.clear()
        upsertUserTranscriptLocked(event.turnId, text)
        updateUiLocked(
            liveUserTranscript = "",
            transcripts = transcripts.toList(),
        )
    }

    private fun onInputTranscriptRevisedLocked(event: MossServerEvent.InputTranscriptRevised) {
        val text = event.text.trim()
        if (text.isEmpty()) return
        upsertUserTranscriptLocked(event.turnId, text)
        updateUiLocked(transcripts = transcripts.toList())
    }

    // ---- Conversation Items & Tool Dispatch ----

    private fun onItemCreatedLocked(event: MossServerEvent.ConversationItemCreated, targetEpoch: Long) {
        if (event.itemType == "function_call_output") {
            val callId = event.callId
            if (callId.isBlank() || !pendingToolOutputs.remove(callId)) return
            if (callId !in ackedToolCalls) ackedToolCalls += callId
            scheduleToolFlushLocked(targetEpoch)
            return
        }
        if (event.role == "user" && event.itemId.isNotBlank()) {
            val pending = pendingItemRequests.remove(event.itemId) ?: return
            sendTextLocked(
                MossProtocol.buildResponseCreateInstructions(
                    instructions = pending.instructions,
                    eventId = pending.eventId,
                    interrupt = pending.interrupt,
                ),
            )
        }
    }

    private fun scheduleToolFlushLocked(targetEpoch: Long) {
        toolFlushJob?.cancel()
        toolFlushJob = scope.launch {
            delay(MossLiveConfig.TOOL_BATCH_DELAY_MS)
            synchronized(lock) {
                if (targetEpoch != epoch || !readyStarted) return@launch
                if (pendingToolOutputs.isNotEmpty() || ackedToolCalls.isEmpty()) return@launch
                val batch = ackedToolCalls.toList()
                ackedToolCalls.clear()
                sendTextLocked(
                    MossProtocol.buildResponseCreateCallIds(
                        callIds = batch,
                        eventId = nextEventId(),
                    ),
                )
            }
        }
    }

    private fun onFunctionCallLocked(event: MossServerEvent.FunctionCallArgumentsDone, targetEpoch: Long) {
        val callId = event.callId
        val name = event.name
        if (callId.isBlank()) return

        val dedupKeys = buildList {
            add("call:$callId")
            if (event.revision != null) add("rev:$callId:${event.revision}")
        }
        if (dedupKeys.any { it in handledToolKeys }) return
        rememberToolKeysLocked(dedupKeys)

        if (callId in cancelledCallIds) return

        val args = MossProtocol.parseToolArguments(event.argumentsRaw)
        if (args == null) {
            finishToolCallLocked(
                callId = callId,
                output = buildErrorToolJson("invalid_arguments", name, "工具参数不是合法 JSON 对象"),
                targetEpoch = targetEpoch,
            )
            return
        }

        val definition = toolExecutor.definitions.firstOrNull { it.name == name }
        if (definition == null) {
            finishToolCallLocked(
                callId = callId,
                output = buildErrorToolJson("unsupported_tool", name, "未注册的工具：$name"),
                targetEpoch = targetEpoch,
            )
            return
        }

        val loopKey = "$name:${MossProtocol.canonicalJson(args)}"
        val repeatCount = recentToolLoopKeys.count { it == loopKey }
        if (repeatCount >= TOOL_LOOP_LIMIT - 1) {
            finishToolCallLocked(
                callId = callId,
                output = buildErrorToolJson(
                    errorCode = "tool_loop_detected",
                    toolName = name,
                    message = "检测到同参数重复调用 $name 已达 $TOOL_LOOP_LIMIT 次，已拒绝执行，请换做法或直接回复用户。",
                ),
                targetEpoch = targetEpoch,
            )
            return
        }
        recentToolLoopKeys.addLast(loopKey)
        while (recentToolLoopKeys.size > RECENT_TOOL_KEY_CAPACITY) {
            recentToolLoopKeys.removeFirst()
        }

        activeToolNames[callId] = name
        updateUiLocked(activeToolName = name)
        val isAsync = definition.executionMode.isAsync
        val job = scope.launch {
            val result = try {
                if (isAsync) {
                    withTimeoutOrNull(asyncToolHoldTimeoutMs) {
                        toolExecutor.execute(callId, name, args)
                    } ?: MossToolExecutionResult.Success(
                        buildJsonObject {
                            put("ok", true)
                            put("running", true)
                            put("message", "任务仍在后台执行，完成后会主动播报结果。")
                        },
                    )
                } else {
                    toolExecutor.execute(callId, name, args)
                }
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                MossToolExecutionResult.Failed(
                    errorCode = "tool_exception",
                    message = "工具执行异常：${error.javaClass.simpleName}",
                )
            }

            synchronized(lock) {
                activeToolJobs.remove(callId)
                activeToolNames.remove(callId)
                if (targetEpoch != epoch || callId in cancelledCallIds) {
                    refreshActiveToolNameLocked()
                    return@launch
                }
                val outputJson = when (result) {
                    is MossToolExecutionResult.Success -> result.output
                    is MossToolExecutionResult.Failed -> buildJsonObject {
                        put("ok", false)
                        put("error", result.errorCode)
                        put("tool", name)
                        put("message", result.message)
                        result.extra?.forEach { (k, v) -> put(k, v) }
                    }
                }
                finishToolCallLocked(callId, outputJson, targetEpoch)
                refreshActiveToolNameLocked()
            }
        }
        if (job.isActive) {
            activeToolJobs[callId] = job
        }
    }

    private fun onFunctionCallCancelRequestedLocked(event: MossServerEvent.FunctionCallCancelRequested) {
        val callId = event.callId
        if (callId.isBlank()) return
        markCallCancelledLocked(callId)
        activeToolJobs.remove(callId)?.cancel()
        activeToolNames.remove(callId)
        pendingToolOutputs.remove(callId)
        ackedToolCalls.remove(callId)
        toolExecutor.onCancelRequested(callId, event.taskId, event.reason)
        refreshActiveToolNameLocked()
    }

    private fun finishToolCallLocked(callId: String, output: JsonObject, targetEpoch: Long) {
        if (targetEpoch != epoch || callId in cancelledCallIds) return
        if (callId in pendingToolOutputs || callId in ackedToolCalls) return
        pendingToolOutputs.add(callId)
        sendTextLocked(MossProtocol.buildFunctionCallOutputItemCreate(callId, output.toString()))
    }

    private fun refreshActiveToolNameLocked() {
        updateUiLocked(activeToolName = activeToolNames.values.lastOrNull())
    }

    private fun rememberToolKeysLocked(keys: List<String>) {
        handledToolKeys.addAll(keys)
        while (handledToolKeys.size > MAX_HANDLED_TOOL_KEYS) {
            val first = handledToolKeys.first()
            handledToolKeys.remove(first)
        }
    }

    private fun markCallCancelledLocked(callId: String) {
        cancelledCallIds.add(callId)
        while (cancelledCallIds.size > MAX_CANCELLED_CALL_IDS) {
            val first = cancelledCallIds.first()
            cancelledCallIds.remove(first)
        }
    }

    // ---- Disconnect, Reconnect & Close ----

    private fun onSessionClosedLocked(event: MossServerEvent.SessionClosed) {
        updateUiLocked(usageAudioMs = event.audioDurationMs)
        closedSignal?.complete(Unit)
        if (userStopping) return
        // 服务端正常结束（例如 60 分钟上限）不自动静默重连，避免无感知消耗额度
        noAutoReconnect = true
        teardownAudioLocked(releaseFocus = true)
        cancelHandshakeTimersLocked()
        updateUiLocked(
            phase = MossSessionPhase.IDLE,
            isMicActive = false,
            isAssistantSpeaking = false,
            isUserSpeaking = false,
            inputLevel = 0f,
            outputLevel = 0f,
            statusMessage = "会话已结束，可重新开始对话",
        )
    }

    private fun onSocketFailureLocked(targetEpoch: Long, failure: MossSocketEvent.Failure) {
        if (targetEpoch != epoch) return
        if (failure.httpStatusCode == 401 || failure.httpStatusCode == 403) {
            failLocked("MOSS API Key 无效或无权限（HTTP ${failure.httpStatusCode}）")
            return
        }
        onSocketClosedLocked(
            targetEpoch = targetEpoch,
            code = if (failure.httpStatusCode == 429) 1013 else 1006,
            reason = failure.message,
        )
    }

    private fun onSocketClosedLocked(targetEpoch: Long, code: Int, reason: String) {
        if (targetEpoch != epoch) return
        connection = null
        eventJob = null
        pingJob?.cancel()
        pingJob = null
        teardownAudioLocked(releaseFocus = true)
        cancelHandshakeTimersLocked()

        if (userStopping) {
            closedSignal?.complete(Unit)
            return
        }
        if (fatalError != null) return

        finalizeStreamsOnDisconnectLocked()
        val wasAwaitingAttach = awaitingAttach
        val wasRecover = recoverRequested
        resetSessionTransientLocked()

        if (code == 1008) {
            if (wasAwaitingAttach && wasRecover && !recoverTriedFresh) {
                fallbackFreshLocked()
                return
            }
            failLocked("会话被服务端拒绝（1008）${if (reason.isNotBlank()) "：$reason" else ""}")
            return
        }
        if (noAutoReconnect) {
            updateUiLocked(
                phase = MossSessionPhase.IDLE,
                isMicActive = false,
                statusMessage = "服务端已结束本次会话",
            )
            return
        }
        val note = if (code == 1013) {
            "会话并发上限或服务维护中，正在重连…"
        } else {
            "连接已断开，正在重连…"
        }
        scheduleReconnectLocked(recover = !savedSessionId.isNullOrBlank(), note = note)
    }

    private fun fallbackFreshLocked() {
        recoverTriedFresh = true
        savedSessionId = null
        cancelAllJobsLocked()
        teardownAudioLocked(releaseFocus = true)
        val old = connection
        connection = null
        old?.close(1000, "fallback_fresh")
        resetSessionTransientLocked()
        val nextEpoch = ++epoch
        startConnectLocked(nextEpoch, recover = false)
    }

    private fun scheduleReconnectLocked(
        recover: Boolean,
        note: String,
        exhaustedMessage: String? = null,
    ) {
        if (userStopping || noAutoReconnect || fatalError != null) return
        if (reconnectJob != null && reconnectJob?.isActive == true) return
        if (reconnectAttempts >= MossLiveConfig.MAX_RECONNECT_ATTEMPTS) {
            failLocked(exhaustedMessage ?: "连接已断开，自动重连失败，请检查网络后重试")
            return
        }
        val delayMs = (1L shl reconnectAttempts) * 1_000L // 1s, 2s, 4s, 8s, 16s
        reconnectAttempts++
        cancelHandshakeTimersLocked()
        teardownAudioLocked(releaseFocus = true)
        val old = connection
        connection = null
        old?.close(1000, "reconnecting")
        resetSessionTransientLocked()
        epoch++

        updateUiLocked(
            phase = MossSessionPhase.RECONNECTING,
            isMicActive = false,
            isAssistantSpeaking = false,
            isUserSpeaking = false,
            inputLevel = 0f,
            outputLevel = 0f,
            statusMessage = note,
            errorMessage = null,
        )

        reconnectJob = scope.launch {
            delay(delayMs)
            synchronized(lock) {
                reconnectJob = null
                if (userStopping || noAutoReconnect || fatalError != null) return@launch
                if (!config.isConfigured) {
                    failLocked("请先在设置中填写 MOSS API Key")
                    return@launch
                }
                val nextEpoch = ++epoch
                startConnectLocked(nextEpoch, recover = recover && !savedSessionId.isNullOrBlank())
            }
        }
    }

    private fun failLocked(message: String) {
        fatalError = message
        cancelAllJobsLocked()
        teardownAudioLocked(releaseFocus = true)
        val conn = connection
        connection = null
        conn?.close(1000, "fatal_error")
        resetSessionTransientLocked()
        updateUiLocked(
            phase = MossSessionPhase.ERROR,
            isMicActive = false,
            isSuspendedByFocus = false,
            isUserSpeaking = false,
            isAssistantSpeaking = false,
            inputLevel = 0f,
            outputLevel = 0f,
            activeToolName = null,
            statusMessage = message,
            errorMessage = message,
        )
    }

    // ---- Internal Cleanup Helpers ----

    private fun teardownAudioLocked(releaseFocus: Boolean) {
        uploadJob?.cancel()
        uploadJob = null
        playbackPollJob?.cancel()
        playbackPollJob = null
        micRunning = false
        micQueue.clear()
        runCatching { capturer.stop() }
        runCatching { player.release() }
        if (releaseFocus && focusHeld) {
            focusHeld = false
            suspendedByFocus = false
            runCatching { focusController.release() }
        }
    }

    private fun cancelHandshakeTimersLocked() {
        attachTimerJob?.cancel()
        attachTimerJob = null
        voiceTimerJob?.cancel()
        voiceTimerJob = null
        configTimerJob?.cancel()
        configTimerJob = null
    }

    private fun cancelAllJobsLocked() {
        connectJob?.cancel()
        connectJob = null
        eventJob?.cancel()
        eventJob = null
        pingJob?.cancel()
        pingJob = null
        reconnectJob?.cancel()
        reconnectJob = null
        toolFlushJob?.cancel()
        toolFlushJob = null
        cancelHandshakeTimersLocked()
        activeToolJobs.values.forEach { it.cancel() }
        activeToolJobs.clear()
        activeToolNames.clear()
    }

    private fun resetSessionTransientLocked() {
        awaitingAttach = false
        awaitingVoice = false
        awaitingSessionUpdated = false
        awaitingMediaConfigured = false
        readyStarted = false
        serverPaused = false
        recoverRequested = false
        ledger.reset()
        activeRuns.clear()
        playingRuns.clear()
        stoppingRuns.clear()
        pendingItemRequests.clear()
        pendingToolOutputs.clear()
        ackedToolCalls.clear()
        activeToolJobs.values.forEach { it.cancel() }
        activeToolJobs.clear()
        activeToolNames.clear()
    }

    private fun finalizeStreamsOnDisconnectLocked() {
        var changed = false
        for (runId in activeRuns.keys) {
            val tid = runToTranscriptId[runId] ?: continue
            val idx = transcripts.indexOfFirst { it.id == tid }
            if (idx >= 0) {
                transcripts[idx] = transcripts[idx].copy(isFinal = true, isInterrupted = true)
                changed = true
            }
        }
        if (changed) {
            updateUiLocked(
                transcripts = transcripts.toList(),
                liveUserTranscript = "",
                liveAssistantTranscript = "",
            )
        }
    }

    private fun sendTextLocked(payload: String): Boolean {
        val conn = connection ?: return false
        if (!conn.isOpen) return false
        return runCatching { conn.sendText(payload) }.getOrDefault(false)
    }

    private fun nextEventId(): String = "evt_${++eventCounter}"

    private fun nextItemId(prefix: String): String = "${prefix}_${++seqCounter}_${clockMs()}"

    private fun buildErrorToolJson(errorCode: String, toolName: String, message: String): JsonObject =
        buildJsonObject {
            put("ok", false)
            put("error", errorCode)
            put("tool", toolName)
            put("message", message)
        }

    private fun updateUiLocked(
        phase: MossSessionPhase = _state.value.phase,
        sessionId: String? = _state.value.sessionId,
        actualModelId: String? = _state.value.actualModelId,
        isMicActive: Boolean = _state.value.isMicActive,
        isMuted: Boolean = _state.value.isMuted,
        isSuspendedByFocus: Boolean = _state.value.isSuspendedByFocus,
        isUserSpeaking: Boolean = _state.value.isUserSpeaking,
        isAssistantSpeaking: Boolean = _state.value.isAssistantSpeaking,
        inputLevel: Float = _state.value.inputLevel,
        outputLevel: Float = _state.value.outputLevel,
        liveUserTranscript: String = _state.value.liveUserTranscript,
        liveAssistantTranscript: String = _state.value.liveAssistantTranscript,
        transcripts: List<MossTranscriptItem> = _state.value.transcripts,
        activeToolName: String? = _state.value.activeToolName,
        statusMessage: String = _state.value.statusMessage,
        errorMessage: String? = _state.value.errorMessage,
        usageAudioMs: Long = _state.value.usageAudioMs,
    ) {
        _state.value = MossLiveUiState(
            phase = phase,
            sessionId = sessionId,
            actualModelId = actualModelId,
            isMicActive = isMicActive,
            isMuted = isMuted,
            isSuspendedByFocus = isSuspendedByFocus,
            isUserSpeaking = isUserSpeaking,
            isAssistantSpeaking = isAssistantSpeaking,
            inputLevel = inputLevel,
            outputLevel = outputLevel,
            liveUserTranscript = liveUserTranscript,
            liveAssistantTranscript = liveAssistantTranscript,
            transcripts = transcripts,
            activeToolName = activeToolName,
            statusMessage = statusMessage,
            errorMessage = errorMessage,
            usageAudioMs = usageAudioMs,
        )
    }

    companion object {
        private const val MAX_MIC_QUEUE_FRAMES = 30
        private const val LEVEL_NOTIFY_INTERVAL_MS = 70L
        private const val LEVEL_NOTIFY_DELTA = 0.12f
        private const val TOOL_LOOP_LIMIT = 3
        private const val RECENT_TOOL_KEY_CAPACITY = 30
        private const val MAX_HANDLED_TOOL_KEYS = 400
        private const val MAX_CANCELLED_CALL_IDS = 200

        private const val DEFAULT_TEXT_REPLY_INSTRUCTIONS =
            "直接回答用户刚刚发送的内容，保持简短、自然的口语。"
        private const val DEFAULT_IMAGE_REPLY_INSTRUCTIONS =
            "直接回应用户刚刚发来的图片内容，保持简短、自然的口语。"
        private const val DEFAULT_BG_MILESTONE_INSTRUCTIONS =
            "后台任务进展通知：请用一到两句简短自然的口语把上述进展或结果告诉驾驶员，不要提及任务编号、工具名或 JSON 字段。"
    }
}
