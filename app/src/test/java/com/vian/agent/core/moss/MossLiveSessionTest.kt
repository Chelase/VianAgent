package com.vian.agent.core.moss

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MossLiveSessionTest {

    private val json = Json { ignoreUnknownKeys = true }

    private class FakeConnection : MossWebSocketConnection {
        private val channel = Channel<MossSocketEvent>(Channel.UNLIMITED)
        override val events: Flow<MossSocketEvent> = channel.receiveAsFlow()
        override var isOpen: Boolean = true
        val sentTexts = mutableListOf<String>()
        val sentBinaries = mutableListOf<ByteArray>()
        var closedByClient = false

        override fun sendText(text: String): Boolean {
            if (!isOpen) return false
            sentTexts += text
            return true
        }

        override fun sendBinary(bytes: ByteArray): Boolean {
            if (!isOpen) return false
            sentBinaries += bytes
            return true
        }

        override fun close(code: Int, reason: String) {
            closedByClient = true
            isOpen = false
            channel.close()
        }

        fun emitText(text: String) {
            channel.trySend(MossSocketEvent.TextMessage(text))
        }

        fun emitBinary(bytes: ByteArray) {
            channel.trySend(MossSocketEvent.BinaryMessage(bytes))
        }

        fun emitClosed(code: Int, reason: String = "") {
            isOpen = false
            channel.trySend(MossSocketEvent.Closed(code, reason))
            channel.close()
        }

        fun emitFailure(message: String, httpStatusCode: Int? = null) {
            isOpen = false
            channel.trySend(MossSocketEvent.Failure(message, httpStatusCode))
            channel.close()
        }
    }

    private class FakeTransport : MossWebSocketTransport {
        val connections = mutableListOf<FakeConnection>()
        val connectAttempts = mutableListOf<Pair<String, String>>()
        var nextConnectError: Throwable? = null
        var onConnect: ((FakeConnection) -> Unit)? = null

        override suspend fun connect(
            url: String,
            apiKey: String,
            connectTimeoutMs: Long,
        ): MossWebSocketConnection {
            connectAttempts += url to apiKey
            nextConnectError?.let {
                nextConnectError = null
                throw it
            }
            val conn = FakeConnection()
            connections += conn
            onConnect?.invoke(conn)
            return conn
        }
    }

    private class FakeCapturer : MossPcmCapturer {
        override var isRunning: Boolean = false
        var startCount = 0
        var stopCount = 0
        var onFrameCallback: ((ByteArray) -> Unit)? = null

        override fun start(
            config: MossLiveConfig,
            onFrame: (ByteArray) -> Unit,
            onError: (String) -> Unit,
        ): Boolean {
            startCount++
            isRunning = true
            onFrameCallback = onFrame
            return true
        }

        override fun stop() {
            stopCount++
            isRunning = false
            onFrameCallback = null
        }

        override fun release() = stop()

        fun pushFrame(frame: ByteArray) {
            onFrameCallback?.invoke(frame)
        }
    }

    private class FakePlayer(private val preroll: Int = 0) : MossPcmPlayer {
        var setupCount = 0
        var flushCount = 0
        var releaseCount = 0
        var currentPlayedFrames: Long = 0L
        val fedChunks = mutableListOf<ByteArray>()

        override fun setup(config: MossLiveConfig): Boolean {
            setupCount++
            currentPlayedFrames = 0L
            return true
        }

        override fun feedPreroll(): Int = preroll

        override fun feed(pcm48kMono: ByteArray): Boolean {
            fedChunks += pcm48kMono
            return true
        }

        override fun getPlayedFrames(): Long = currentPlayedFrames

        override fun flush(): Long {
            flushCount++
            return currentPlayedFrames
        }

        override fun release() {
            releaseCount++
        }
    }

    private class FakeFocus : MossFocusController {
        var acquireCount = 0
        var releaseCount = 0
        var onLost: (() -> Unit)? = null
        var onGained: (() -> Unit)? = null

        override fun acquire(
            config: MossLiveConfig,
            onFocusLost: () -> Unit,
            onFocusGained: () -> Unit,
        ): Boolean {
            acquireCount++
            onLost = onFocusLost
            onGained = onFocusGained
            return true
        }

        override fun release() {
            releaseCount++
        }
    }

    private fun actionsOf(conn: FakeConnection): List<String> =
        conn.sentTexts.map { json.parseToJsonElement(it).jsonObject["action"]!!.jsonPrimitive.content }

    private fun defaultConfig(voiceId: String = ""): MossLiveConfig = MossLiveConfig(
        apiKey = "test-api-key",
        voiceId = voiceId,
        replyLanguage = "zh-CN",
    )

    private fun TestScope.completeHandshake(
        conn: FakeConnection,
        sessionId: String = "sess_1",
        withVoice: Boolean = false,
    ) {
        conn.emitText("""{"action":"session_attached","data":{"session_id":"$sessionId","actual_model_id":"moss-live-1.1"}}""")
        runCurrent()
        if (withVoice) {
            conn.emitText("""{"action":"voice_changed","data":{"name":"v_1"}}""")
            runCurrent()
        }
        conn.emitText("""{"action":"session.updated","data":{"error":""}}""")
        runCurrent()
        conn.emitText("""{"action":"media.configured","data":{"error":"","playback":"client"}}""")
        runCurrent()
    }

    @Test
    fun `handshake dual gate waits for BOTH session_updated and media_configured before opening audio`() = runTest {
        val transport = FakeTransport()
        val capturer = FakeCapturer()
        val player = FakePlayer()
        val focus = FakeFocus()
        val session = MossLiveSession(
            scope = backgroundScope,
            transport = transport,
            capturer = capturer,
            player = player,
            focusController = focus,
            clockMs = { testScheduler.currentTime },
        )

        session.connect(defaultConfig())
        runCurrent()

        val conn = transport.connections.single()
        assertEquals(listOf("attach_session"), actionsOf(conn))
        assertEquals(MossSessionPhase.CONNECTING, session.state.value.phase)

        conn.emitText("""{"action":"session_attached","data":{"session_id":"sess_1","actual_model_id":"moss-live-1.1"}}""")
        runCurrent()
        assertTrue(actionsOf(conn).containsAll(listOf("media.mode", "media.configure", "session.update")))

        // Only session.updated arrives -> audio MUST NOT open yet
        conn.emitText("""{"action":"session.updated","data":{"error":""}}""")
        runCurrent()
        assertEquals(0, capturer.startCount)
        assertEquals(0, player.setupCount)
        assertEquals(MossSessionPhase.CONNECTING, session.state.value.phase)

        // Second gate arrives -> audio opens and READY
        conn.emitText("""{"action":"media.configured","data":{"error":"","playback":"client"}}""")
        runCurrent()
        assertEquals(MossSessionPhase.READY, session.state.value.phase)
        assertEquals(1, focus.acquireCount)
        assertEquals(1, player.setupCount)
        assertEquals(1, capturer.startCount)
        assertTrue(session.state.value.isMicActive)
        assertTrue(actionsOf(conn).containsAll(listOf("media.output.configure", "client_context.update", "mic_state")))

        // 20ms upload pacer sends 0x00 + 640B silence when mic queue empty
        advanceTimeBy(20L)
        runCurrent()
        assertEquals(1, conn.sentBinaries.size)
        assertEquals(641, conn.sentBinaries[0].size)
        assertEquals(0x00.toByte(), conn.sentBinaries[0][0])

        // Queued mic frame is sent next tick
        val micFrame = ByteArray(640) { 0x11 }
        capturer.pushFrame(micFrame)
        advanceTimeBy(20L)
        runCurrent()
        assertEquals(2, conn.sentBinaries.size)
        assertEquals(0x11.toByte(), conn.sentBinaries[1][1])

        // Muting skips upload; session.paused keeps uploading when unmuted
        session.setMuted(true)
        advanceTimeBy(40L)
        runCurrent()
        assertEquals(2, conn.sentBinaries.size)

        session.setMuted(false)
        conn.emitText("""{"action":"session.paused","data":{}}""")
        runCurrent()
        assertEquals(MossSessionPhase.PAUSED, session.state.value.phase)
        advanceTimeBy(20L)
        runCurrent()
        assertEquals(3, conn.sentBinaries.size)

        session.release()
    }

    @Test
    fun `change_voice timeout softly falls back and continues handshake`() = runTest {
        val transport = FakeTransport()
        val capturer = FakeCapturer()
        val player = FakePlayer()
        val session = MossLiveSession(
            scope = backgroundScope,
            transport = transport,
            capturer = capturer,
            player = player,
            clockMs = { testScheduler.currentTime },
        )

        session.connect(defaultConfig(voiceId = "voice_slow"))
        runCurrent()
        val conn = transport.connections.single()

        conn.emitText("""{"action":"session_attached","data":{"session_id":"s_voice"}}""")
        runCurrent()
        assertTrue("change_voice" in actionsOf(conn))
        assertFalse("session.update" in actionsOf(conn))

        // Advance past 8s timeout -> soft fallback proceeds to config
        advanceTimeBy(MossLiveConfig.CHANGE_VOICE_TIMEOUT_MS)
        runCurrent()
        assertTrue("session.update" in actionsOf(conn))
        assertTrue("media.configure" in actionsOf(conn))

        conn.emitText("""{"action":"session.updated","data":{"error":""}}""")
        conn.emitText("""{"action":"media.configured","data":{"error":""}}""")
        runCurrent()
        assertEquals(MossSessionPhase.READY, session.state.value.phase)
        session.release()
    }

    @Test
    fun `barge-in flushes player reports exact partialMs and overwrites transcript on response_interrupted`() = runTest {
        val transport = FakeTransport()
        val capturer = FakeCapturer()
        val player = FakePlayer(preroll = 0)
        val session = MossLiveSession(
            scope = backgroundScope,
            transport = transport,
            capturer = capturer,
            player = player,
            clockMs = { testScheduler.currentTime },
        )

        session.connect(defaultConfig())
        runCurrent()
        val conn = transport.connections.single()
        completeHandshake(conn)

        conn.emitText("""{"action":"response.created","data":{"run_id":"run_1","turn_id":"turn_1"}}""")
        conn.emitText("""{"action":"output.transcript.updated","data":{"run_id":"run_1","turn_id":"turn_1","text":"这是一段很长的播报内容"}}""")
        conn.emitText("""{"action":"response.audio.started","data":{"run_id":"run_1","turn_id":"turn_1"}}""")
        conn.emitText("""{"action":"response.audio.context","data":{"run_id":"run_1","turn_id":"turn_1","chunk_id":"c1"}}""")
        conn.emitBinary(ByteArray(48_000)) // 24_000 frames = 500ms
        conn.emitText("""{"action":"response.audio.context","data":{"run_id":"run_1","turn_id":"turn_1","chunk_id":"c2"}}""")
        conn.emitBinary(ByteArray(48_000)) // 24_000 frames = 500ms
        runCurrent()
        assertTrue(session.state.value.isAssistantSpeaking)

        // Manual cancel sends response.cancel
        session.cancelResponse()
        assertTrue("response.cancel" in actionsOf(conn))

        // Hardware played c1 (24000) + 150ms of c2 (7200) = 31200 frames
        player.currentPlayedFrames = 31_200L
        conn.emitText("""{"action":"response.audio.stop","data":{"run_id":"run_1","turn_id":"turn_1","reason":"interrupted"}}""")
        runCurrent()

        assertEquals(1, player.flushCount)
        assertFalse(session.state.value.isAssistantSpeaking)
        val stoppedMsg = conn.sentTexts.last { it.contains("\"playback.stopped\"") }
        val stoppedObj = json.parseToJsonElement(stoppedMsg).jsonObject
        assertEquals(150, stoppedObj["played_audio_ms"]?.jsonPrimitive?.int)

        // Server delivers heard text -> transcript overwritten and marked interrupted
        conn.emitText("""{"action":"response.interrupted","data":{"run_id":"run_1","turn_id":"turn_1","text":"这是一段","reason":"barge_in"}}""")
        runCurrent()
        val assistantMsg = session.state.value.transcripts.single { it.runId == "run_1" }
        assertEquals("这是一段", assistantMsg.text)
        assertTrue(assistantMsg.isInterrupted)
        assertTrue(assistantMsg.isFinal)
        session.release()
    }

    @Test
    fun `tool dispatch supports sync async dedup loop guard 40ms batching and cancel_requested`() = runTest {
        val transport = FakeTransport()
        val capturer = FakeCapturer()
        val player = FakePlayer()
        val asyncGate = CompletableDeferred<Unit>()
        var syncExecutions = 0
        var cancelledIds = mutableListOf<String>()

        val executor = object : MossToolExecutor {
            override val definitions = listOf(
                MossToolDefinition(
                    name = "get_local_time",
                    description = "时间",
                    parameters = JsonObject(emptyMap()),
                    executionMode = MossToolExecutionMode.SYNC,
                    readOnly = true,
                ),
                MossToolDefinition(
                    name = "car_skydive_do",
                    description = "执行车机任务",
                    parameters = JsonObject(emptyMap()),
                    executionMode = MossToolExecutionMode.ASYNC_EFFECT,
                    readOnly = false,
                ),
            )

            override suspend fun execute(
                callId: String,
                name: String,
                arguments: JsonObject,
            ): MossToolExecutionResult {
                return if (name == "get_local_time") {
                    syncExecutions++
                    MossToolExecutionResult.Success(buildJsonObject { put("time", "12:00") })
                } else {
                    asyncGate.await()
                    MossToolExecutionResult.Success(buildJsonObject { put("ok", true) })
                }
            }

            override fun onCancelRequested(callId: String, taskId: String?, reason: String?) {
                cancelledIds += callId
            }
        }

        val session = MossLiveSession(
            scope = backgroundScope,
            transport = transport,
            capturer = capturer,
            player = player,
            toolExecutor = executor,
            clockMs = { testScheduler.currentTime },
        )

        session.connect(defaultConfig())
        runCurrent()
        val conn = transport.connections.single()
        completeHandshake(conn)

        // 1) Sync call + duplicate (same call_id, revision) -> executed once
        val call1 = """{"action":"response.function_call_arguments.done","data":{"call_id":"c1","name":"get_local_time","arguments":"{}","revision":1}}"""
        conn.emitText(call1)
        conn.emitText(call1)
        runCurrent()
        assertEquals(1, syncExecutions)

        // Acknowledge item creation -> 40ms batch emits response.create with call_ids
        conn.emitText("""{"action":"conversation.item.created","data":{"item":{"id":"fn1","type":"function_call_output","call_id":"c1"}}}""")
        runCurrent()
        advanceTimeBy(MossLiveConfig.TOOL_BATCH_DELAY_MS)
        runCurrent()
        val respCreate = conn.sentTexts.last { it.contains("\"response.create\"") }
        val callIds = json.parseToJsonElement(respCreate).jsonObject["response"]!!.jsonObject["call_ids"]!!.jsonArray
        assertEquals(listOf("c1"), callIds.map { it.jsonPrimitive.content })

        // 2) Loop guard: 2nd identical call executes, 3rd identical call in same turn is rejected with tool_loop_detected
        conn.emitText("""{"action":"response.function_call_arguments.done","data":{"call_id":"c2","name":"get_local_time","arguments":"{}"}}""")
        runCurrent()
        assertEquals(2, syncExecutions)

        conn.emitText("""{"action":"response.function_call_arguments.done","data":{"call_id":"c3","name":"get_local_time","arguments":"{}"}}""")
        runCurrent()
        assertEquals(2, syncExecutions) // NOT executed a 3rd time!
        val loopOutput = conn.sentTexts.last { it.contains("\"c3\"") }
        assertTrue(loopOutput.contains("tool_loop_detected"))

        // 3) Async tool cancelled via cancel_requested -> drops late result & never sends function_call_output
        conn.emitText("""{"action":"response.function_call_arguments.done","data":{"call_id":"c_async","name":"car_skydive_do","arguments":"{\"goal\":\"导航\"}","task_id":"tk1","revision":1}}""")
        runCurrent()
        conn.emitText("""{"action":"response.function_call.cancel_requested","data":{"call_id":"c_async","task_id":"tk1","revision":1,"reason":"user_spoke"}}""")
        runCurrent()
        assertEquals(listOf("c_async"), cancelledIds)

        asyncGate.complete(Unit)
        runCurrent()
        assertFalse(conn.sentTexts.any { it.contains("\"c_async\"") })
        session.release()
    }

    @Test
    fun `background milestone text image and focus suspend resume work cleanly`() = runTest {
        val transport = FakeTransport()
        val capturer = FakeCapturer()
        val player = FakePlayer()
        val focus = FakeFocus()
        val session = MossLiveSession(
            scope = backgroundScope,
            transport = transport,
            capturer = capturer,
            player = player,
            focusController = focus,
            clockMs = { testScheduler.currentTime },
        )

        session.connect(defaultConfig())
        runCurrent()
        val conn = transport.connections.single()
        completeHandshake(conn)

        // Background milestone
        assertTrue(session.injectBackgroundMilestone("sky1", "已打开高德地图"))
        val bgSent = conn.sentTexts.last()
        val bgId = json.parseToJsonElement(bgSent).jsonObject["item"]!!.jsonObject["id"]!!.jsonPrimitive.content
        assertTrue(bgId.startsWith("bg_"))
        conn.emitText("""{"action":"conversation.item.created","data":{"item":{"id":"$bgId","type":"message","role":"user"}}}""")
        runCurrent()
        val bgResp = json.parseToJsonElement(conn.sentTexts.last()).jsonObject
        assertEquals("response.create", bgResp["action"]?.jsonPrimitive?.content)
        assertEquals("false", bgResp["response"]!!.jsonObject["interrupt"]!!.jsonPrimitive.content)

        // Text and image messages
        assertTrue(session.sendTextMessage("今天天气怎么样"))
        assertTrue(session.sendImageMessage("这是什么图标", "AQID"))

        // Focus lost mutes mic and keeps WS alive (does NOT release focus!)
        val binariesBefore = conn.sentBinaries.size
        focus.onLost!!.invoke()
        assertTrue(session.state.value.isSuspendedByFocus)
        assertFalse(session.state.value.isMicActive)
        assertEquals(0, focus.releaseCount)
        advanceTimeBy(60L)
        runCurrent()
        assertEquals(binariesBefore, conn.sentBinaries.size)

        // Focus gained restores mic upload
        focus.onGained!!.invoke()
        assertFalse(session.state.value.isSuspendedByFocus)
        assertTrue(session.state.value.isMicActive)
        advanceTimeBy(20L)
        runCurrent()
        assertEquals(binariesBefore + 1, conn.sentBinaries.size)

        session.release()
    }

    @Test
    fun `handles 401 fatal 1008 fresh fallback reconnect backoff no-reconnect closing and graceful disconnect`() = runTest {
        // Case A: 401 is fatal without reconnect
        val t401 = FakeTransport()
        t401.nextConnectError = MossConnectException("Unauthorized", httpStatusCode = 401)
        val s401 = MossLiveSession(backgroundScope, t401, FakeCapturer(), FakePlayer(), clockMs = { testScheduler.currentTime })
        s401.connect(defaultConfig())
        runCurrent()
        assertEquals(MossSessionPhase.ERROR, s401.state.value.phase)
        advanceTimeBy(5_000L)
        runCurrent()
        assertEquals(1, t401.connectAttempts.size)

        // Case B: Unexpected drop -> 1s backoff recover -> 1008 during attach -> single fresh fallback
        val tRec = FakeTransport()
        val sRec = MossLiveSession(backgroundScope, tRec, FakeCapturer(), FakePlayer(), clockMs = { testScheduler.currentTime })
        sRec.connect(defaultConfig())
        runCurrent()
        completeHandshake(tRec.connections[0], sessionId = "sess_old")
        tRec.connections[0].emitClosed(1006, "network_drop")
        runCurrent()
        assertEquals(MossSessionPhase.RECONNECTING, sRec.state.value.phase)

        advanceTimeBy(1_000L)
        runCurrent()
        assertEquals(2, tRec.connections.size)
        val recAttach = json.parseToJsonElement(tRec.connections[1].sentTexts.first()).jsonObject
        assertEquals("sess_old", recAttach["session_id"]?.jsonPrimitive?.content)

        // Server rejects recovery with 1008 -> immediate fresh session fallback with session_id=null
        tRec.connections[1].emitClosed(1008, "session_expired")
        runCurrent()
        assertEquals(3, tRec.connections.size)
        val freshAttach = json.parseToJsonElement(tRec.connections[2].sentTexts.first()).jsonObject
        assertEquals("null", freshAttach["session_id"].toString())
        completeHandshake(tRec.connections[2], sessionId = "sess_new")
        assertEquals(MossSessionPhase.READY, sRec.state.value.phase)

        // Graceful disconnect sends session.close and captures usage from session.closed
        val disconnectJob = launch { sRec.disconnect() }
        runCurrent()
        assertTrue("session.close" in actionsOf(tRec.connections[2]))
        tRec.connections[2].emitText("""{"action":"session.closed","data":{"usage":{"audio_duration_ms":9500}}}""")
        runCurrent()
        disconnectJob.join()
        assertEquals(MossSessionPhase.IDLE, sRec.state.value.phase)
        assertEquals(9_500L, sRec.state.value.usageAudioMs)

        // Case C: session.closing(reconnect=false) prevents auto-reconnect
        val tNoRec = FakeTransport()
        val sNoRec = MossLiveSession(backgroundScope, tNoRec, FakeCapturer(), FakePlayer(), clockMs = { testScheduler.currentTime })
        sNoRec.connect(defaultConfig())
        runCurrent()
        completeHandshake(tNoRec.connections[0], sessionId = "sess_fin")
        tNoRec.connections[0].emitText("""{"action":"session.closing","data":{"code":"limit","reconnect":false}}""")
        tNoRec.connections[0].emitClosed(1000, "done")
        runCurrent()
        assertEquals(MossSessionPhase.IDLE, sNoRec.state.value.phase)
        advanceTimeBy(5_000L)
        runCurrent()
        assertEquals(1, tNoRec.connections.size)
    }
}
