package com.vian.agent.core.moss

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/** 解析后的服务端事件密封层级，覆盖 MOSS-Live 1.1 实测事件全集。 */
sealed interface MossServerEvent {
    data class SessionAttached(
        val sessionId: String,
        val actualModelId: String?,
        val memoryScope: String?,
        val delegation: String?,
    ) : MossServerEvent

    data class VoiceChanged(val name: String) : MossServerEvent

    data class SessionUpdated(val error: String) : MossServerEvent

    data class MediaConfigured(
        val error: String,
        val playback: String?,
    ) : MossServerEvent

    data class MediaOutputConfigured(
        val speed: Double?,
        val volumeDb: Double?,
        val deliveryLeadMs: Int?,
    ) : MossServerEvent

    data class ClientContextUpdated(
        val accepted: Boolean,
        val error: String?,
    ) : MossServerEvent

    data class ConversationItemCreated(
        val itemId: String,
        val itemType: String,
        val role: String,
        val callId: String,
    ) : MossServerEvent

    data class ResponseCreated(
        val runId: String,
        val turnId: String,
        val kind: String?,
        val clientEventId: String?,
    ) : MossServerEvent

    data class ResponseAudioStarted(
        val runId: String,
        val turnId: String,
    ) : MossServerEvent

    data class ResponseAudioContext(
        val runId: String,
        val turnId: String,
        val chunkId: String,
    ) : MossServerEvent

    data class ResponseAudioDone(
        val runId: String,
        val turnId: String,
    ) : MossServerEvent

    data class ResponseAudioStop(
        val runId: String,
        val turnId: String,
        val reason: String,
    ) : MossServerEvent

    data class OutputTranscriptUpdated(
        val runId: String,
        val turnId: String,
        val text: String,
    ) : MossServerEvent

    data class OutputTranscriptDone(
        val runId: String,
        val turnId: String,
        val text: String,
    ) : MossServerEvent

    data class InputTranscriptUpdated(val text: String) : MossServerEvent

    data class InputTranscriptDone(
        val turnId: String,
        val text: String,
    ) : MossServerEvent

    data class InputTranscriptRevised(
        val turnId: String,
        val text: String,
    ) : MossServerEvent

    data object InputSpeechStarted : MossServerEvent

    data object InputSpeechStopped : MossServerEvent

    data class ResponseInterrupted(
        val runId: String?,
        val turnId: String,
        val text: String?,
        val reason: String?,
    ) : MossServerEvent

    data class ResponseEnded(
        val runId: String,
        val turnId: String,
        val status: String,
    ) : MossServerEvent

    data class ResponseDone(val responseId: String?) : MossServerEvent

    data object ResponseCancelled : MossServerEvent

    data class FunctionCallArgumentsDone(
        val callId: String,
        val name: String,
        val argumentsRaw: JsonElement?,
        val executionMode: String?,
        val taskId: String?,
        val revision: Int?,
        val responseId: String?,
        val itemId: String?,
    ) : MossServerEvent

    data class FunctionCallCancelRequested(
        val callId: String,
        val taskId: String?,
        val revision: Int?,
        val reason: String?,
    ) : MossServerEvent

    data class ToolTaskUpdated(
        val taskId: String?,
        val state: String?,
        val revision: Int?,
    ) : MossServerEvent

    data object SessionPaused : MossServerEvent

    data class SessionResumed(
        val reason: String?,
        val pausedMs: Long?,
    ) : MossServerEvent

    data class SessionClosing(
        val code: String?,
        val reason: String?,
        val reconnect: Boolean?,
    ) : MossServerEvent

    data class SessionClosed(
        val audioDurationMs: Long,
        val videoDurationMs: Long,
        val webSearchCount: Int,
    ) : MossServerEvent

    data class ServerError(
        val code: String?,
        val message: String,
    ) : MossServerEvent

    data object Pong : MossServerEvent

    data object Heartbeat : MossServerEvent

    data class Unknown(val action: String) : MossServerEvent
}

/**
 * MOSS-Live 1.1 纯 Kotlin 协议编解码器（手动 `kotlinx.serialization.json`，零 `@Serializable`，零 `android.*`）。
 *
 * 严格遵循实测约束：
 * - 客户端 JSON 为平铺顶层字段 `{"action": "...", ...}`（无 `data` 包裹）；
 * - `attach_session` 不发 `delegation`（默认 `none`）；
 * - `session.update` 绝不发送 `wake_policy`、`reply_language` 归一化到文档 14 语种或 `"auto"`（`zh-CN` 会被拒）；
 * - `response.create` 严格遵守 `call_ids` / `instructions` / `speech` 三选一互斥约束；
 * - 上行 `tagged-v1` 音频为 `0x00 + 640B PCM16` = 641 字节二进制帧。
 */
object MossProtocol {

    const val TAG_AUDIO: Byte = 0x00
    const val TAG_CAMERA_VIDEO: Byte = 0x05
    const val TAG_SCREEN_VIDEO: Byte = 0x06

    const val MAX_PERSONA_NAME_RUNES = 64
    const val MAX_PERSONA_PROMPT_RUNES = 8_000
    const val MAX_INSTRUCTIONS_RUNES = 16_000
    const val MAX_USER_TEXT_RUNES = 8_000
    const val MAX_RESPONSE_INSTRUCTIONS_RUNES = 4_000
    const val MAX_RESPONSE_SPEECH_RUNES = 2_000
    const val MAX_TOOLS = 128

    private val ITEM_ID_PATTERN = Regex("^[A-Za-z0-9_-]{1,64}$")

    val SUPPORTED_REPLY_LANGUAGES: Set<String> = setOf(
        "auto", "zh", "en", "ja", "ko", "de", "fr", "es", "ru", "it", "pt", "tr", "el", "id", "ms",
    )

    private val json = Json { ignoreUnknownKeys = true }

    // ---- Binary framing ----

    /** `tagged-v1` 音频打包：`0x00 + pcm`（640B -> 641B）。 */
    fun tagAudioFrame(pcm: ByteArray, tagged: Boolean = true): ByteArray {
        if (!tagged) return pcm
        val out = ByteArray(pcm.size + 1)
        out[0] = TAG_AUDIO
        pcm.copyInto(out, destinationOffset = 1)
        return out
    }

    /** 20ms 16kHz 单声道全零静音帧（640B）。 */
    fun silenceFrame640(): ByteArray = ByteArray(MossLiveConfig.INPUT_FRAME_BYTES)

    // ---- Field normalizers ----

    /** 将 `zh-CN` / `zh_Hans` / `en-US` 等归一化为 MOSS 文档支持的语种枚举，未知值回落 `"auto"`。 */
    fun normalizeReplyLanguage(raw: String?): String {
        val cleaned = raw?.trim()?.lowercase().orEmpty()
        if (cleaned.isEmpty()) return "auto"
        if (cleaned in SUPPORTED_REPLY_LANGUAGES) return cleaned
        val primary = cleaned.substringBefore('-').substringBefore('_')
        return when {
            primary == "cmn" || primary == "yue" -> "zh"
            primary in SUPPORTED_REPLY_LANGUAGES -> primary
            else -> "auto"
        }
    }

    /** 按 Unicode code point（与 Dart `runes` 等价）截断，不劈裂代理对或 emoji。 */
    fun limitCodePoints(text: String, maxCodePoints: Int): String {
        if (maxCodePoints <= 0) return ""
        var count = 0
        var idx = 0
        while (idx < text.length && count < maxCodePoints) {
            val cp = text.codePointAt(idx)
            idx += Character.charCount(cp)
            count++
        }
        return if (idx >= text.length) text else text.substring(0, idx)
    }

    fun normalizeIdleTimeout(seconds: Int): Int = if (seconds in 5..60) seconds else 0

    fun validateCustomItemId(itemId: String) {
        require(ITEM_ID_PATTERN.matches(itemId) && !itemId.startsWith("item_")) {
            "Invalid MOSS custom item id '$itemId': must be 1..64 [A-Za-z0-9_-] and not start with item_"
        }
    }

    // ---- Client -> Server JSON builders (flat top-level fields) ----

    fun buildPing(timestampMs: Long): String = buildJsonObject {
        put("action", "ping")
        put("timestamp", timestampMs)
    }.toString()

    /** `attach_session`：故意不发 `delegation`（默认 `none`）。 */
    fun buildAttachSession(sessionId: String?): String = buildJsonObject {
        put("action", "attach_session")
        if (sessionId.isNullOrBlank()) {
            put("session_id", JsonNull)
        } else {
            put("session_id", sessionId)
        }
    }.toString()

    fun buildChangeVoice(voiceName: String): String = buildJsonObject {
        put("action", "change_voice")
        put("voice_name", voiceName.trim())
    }.toString()

    fun buildMediaMode(binaryProtocol: String = "tagged-v1"): String = buildJsonObject {
        put("action", "media.mode")
        put("binary_protocol", binaryProtocol)
    }.toString()

    fun buildMediaConfigure(
        outputSampleRate: Int = MossLiveConfig.OUTPUT_SAMPLE_RATE,
        playback: String = "client",
    ): String = buildJsonObject {
        put("action", "media.configure")
        put("playback", playback)
        put(
            "input_audio",
            buildJsonObject {
                put("format", "pcm16")
            },
        )
        put(
            "output_audio",
            buildJsonObject {
                put("format", "pcm16")
                put("sample_rate", outputSampleRate)
            },
        )
    }.toString()

    /**
     * 构造 `session.update` 帧。
     *
     * 只输出 MOSS 文档确认的字段；**绝不输出 `wake_policy`**（新会话发送 `wake_policy: speech` 会立即待机）。
     */
    fun buildSessionUpdate(
        config: MossLiveConfig,
        tools: List<MossToolDefinition> = emptyList(),
    ): String {
        require(tools.size <= MAX_TOOLS) { "MOSS allows at most $MAX_TOOLS tools, got ${tools.size}" }
        val distinctNames = hashSetOf<String>()
        for (tool in tools) {
            require(distinctNames.add(tool.name)) { "Duplicate MOSS tool name '${tool.name}'" }
        }
        val personaName = config.personaName.trim().ifEmpty { MossLiveConfig.DEFAULT_PERSONA_NAME }
        return buildJsonObject {
            put("action", "session.update")
            put(
                "session",
                buildJsonObject {
                    put(
                        "persona",
                        buildJsonObject {
                            put("name", limitCodePoints(personaName, MAX_PERSONA_NAME_RUNES))
                            put("prompt", limitCodePoints(config.personaPrompt, MAX_PERSONA_PROMPT_RUNES))
                        },
                    )
                    put("instructions", limitCodePoints(config.instructions, MAX_INSTRUCTIONS_RUNES))
                    put(
                        "scenario",
                        buildJsonObject {
                            put("preset", config.scenario.wireValue)
                        },
                    )
                    put(
                        "tools",
                        buildJsonArray {
                            tools.forEach { tool ->
                                add(
                                    buildJsonObject {
                                        put("type", "function")
                                        put("name", tool.name)
                                        put("description", tool.description)
                                        put("parameters", tool.parameters)
                                        put("execution_mode", tool.executionMode.wireValue)
                                        put("read_only", tool.readOnly)
                                    },
                                )
                            }
                        },
                    )
                    put("reply_language", normalizeReplyLanguage(config.replyLanguage))
                    put("idle_timeout_s", normalizeIdleTimeout(config.idleTimeoutS))
                },
            )
        }.toString()
    }

    fun buildMediaOutputConfigure(speed: Float, volumeDb: Float): String = buildJsonObject {
        put("action", "media.output.configure")
        put("speed", speed.toDouble().coerceIn(0.5, 1.5))
        put("volume_db", volumeDb.toDouble().coerceIn(-20.0, 16.0))
    }.toString()

    fun buildClientContextUpdate(timeZone: String = MossLiveConfig.DEFAULT_TIME_ZONE): String {
        val zone = timeZone.trim().ifEmpty { MossLiveConfig.DEFAULT_TIME_ZONE }
        return buildJsonObject {
            put("action", "client_context.update")
            put(
                "context",
                buildJsonObject {
                    put("time_zone", zone)
                },
            )
        }.toString()
    }

    fun buildMicState(enabled: Boolean): String = buildJsonObject {
        put("action", "mic_state")
        put("enabled", enabled)
    }.toString()

    fun buildPlaybackChunkCompleted(runId: String, turnId: String, chunkId: String): String =
        buildJsonObject {
            put("action", "playback.chunk.completed")
            put("run_id", runId)
            put("turn_id", turnId)
            put("chunk_id", chunkId)
        }.toString()

    fun buildPlaybackCompleted(runId: String, turnId: String): String = buildJsonObject {
        put("action", "playback.completed")
        put("run_id", runId)
        put("turn_id", turnId)
    }.toString()

    fun buildPlaybackStopped(
        runId: String,
        turnId: String,
        playedAudioMs: Int,
        reason: String = "interrupted",
    ): String = buildJsonObject {
        put("action", "playback.stopped")
        put("run_id", runId)
        put("turn_id", turnId)
        put("played_audio_ms", playedAudioMs.coerceAtLeast(0))
        put("reason", reason.ifBlank { "interrupted" })
    }.toString()

    fun buildResponseCancel(runId: String? = null, eventId: String? = null): String {
        require(runId == null || eventId == null) {
            "response.cancel accepts at most one of run_id or event_id"
        }
        return buildJsonObject {
            put("action", "response.cancel")
            if (!runId.isNullOrBlank()) put("run_id", runId)
            if (!eventId.isNullOrBlank()) put("event_id", eventId)
        }.toString()
    }

    fun buildUserTextItemCreate(itemId: String, text: String): String {
        validateCustomItemId(itemId)
        val trimmed = text.trim()
        require(trimmed.isNotEmpty()) { "User text item must not be empty" }
        return buildJsonObject {
            put("action", "conversation.item.create")
            put(
                "item",
                buildJsonObject {
                    put("id", itemId)
                    put("type", "message")
                    put("role", "user")
                    put("content", limitCodePoints(trimmed, MAX_USER_TEXT_RUNES))
                },
            )
        }.toString()
    }

    fun buildUserImageItemCreate(
        itemId: String,
        jpegBase64: String,
        caption: String = "",
        mimeType: String = "image/jpeg",
    ): String {
        validateCustomItemId(itemId)
        val trimmed = jpegBase64.trim()
        require(trimmed.isNotEmpty()) { "Image base64 payload must not be empty" }
        val dataUrl = if (trimmed.startsWith("data:image/")) {
            trimmed
        } else {
            "data:$mimeType;base64,$trimmed"
        }
        val cleanCaption = caption.trim()
        return buildJsonObject {
            put("action", "conversation.item.create")
            put(
                "item",
                buildJsonObject {
                    put("id", itemId)
                    put("type", "message")
                    put("role", "user")
                    put(
                        "content",
                        buildJsonArray {
                            if (cleanCaption.isNotEmpty()) {
                                add(
                                    buildJsonObject {
                                        put("type", "input_text")
                                        put("text", limitCodePoints(cleanCaption, MAX_USER_TEXT_RUNES))
                                    },
                                )
                            }
                            add(
                                buildJsonObject {
                                    put("type", "input_image")
                                    put("image_url", dataUrl)
                                },
                            )
                        },
                    )
                },
            )
        }.toString()
    }

    fun buildFunctionCallOutputItemCreate(callId: String, outputJson: String): String {
        require(callId.isNotBlank()) { "call_id must not be blank" }
        return buildJsonObject {
            put("action", "conversation.item.create")
            put(
                "item",
                buildJsonObject {
                    put("type", "function_call_output")
                    put("call_id", callId)
                    put("output", outputJson)
                },
            )
        }.toString()
    }

    fun buildBackgroundMilestoneItemCreate(itemId: String, content: String): String {
        val safeId = if (itemId.startsWith("bg_")) itemId else "bg_$itemId"
        validateCustomItemId(safeId)
        val trimmed = content.trim()
        require(trimmed.isNotEmpty()) { "Background milestone content must not be empty" }
        return buildJsonObject {
            put("action", "conversation.item.create")
            put(
                "item",
                buildJsonObject {
                    put("id", safeId)
                    put("type", "message")
                    put("role", "user")
                    put("content", limitCodePoints(trimmed, MAX_USER_TEXT_RUNES))
                },
            )
        }.toString()
    }

    fun buildResponseCreateInstructions(
        instructions: String,
        eventId: String? = null,
        interrupt: Boolean = true,
    ): String = buildJsonObject {
        put("action", "response.create")
        if (!eventId.isNullOrBlank()) put("event_id", eventId)
        put(
            "response",
            buildJsonObject {
                put("instructions", limitCodePoints(instructions, MAX_RESPONSE_INSTRUCTIONS_RUNES))
                put("interrupt", interrupt)
            },
        )
    }.toString()

    fun buildResponseCreateSpeech(
        speech: String,
        eventId: String? = null,
        interrupt: Boolean = false,
    ): String = buildJsonObject {
        put("action", "response.create")
        if (!eventId.isNullOrBlank()) put("event_id", eventId)
        put(
            "response",
            buildJsonObject {
                put("speech", limitCodePoints(speech, MAX_RESPONSE_SPEECH_RUNES))
                put("interrupt", interrupt)
            },
        )
    }.toString()

    /**
     * 工具结果续答。严格遵守协议互斥规则：`call_ids` 不可与 `instructions` / `speech` / `interrupt` 同用。
     */
    fun buildResponseCreateCallIds(
        callIds: List<String>,
        eventId: String? = null,
    ): String {
        require(callIds.isNotEmpty()) { "call_ids must not be empty" }
        return buildJsonObject {
            put("action", "response.create")
            if (!eventId.isNullOrBlank()) put("event_id", eventId)
            put(
                "response",
                buildJsonObject {
                    put(
                        "call_ids",
                        buildJsonArray {
                            callIds.forEach { add(JsonPrimitive(it)) }
                        },
                    )
                },
            )
        }.toString()
    }

    fun buildToolTaskCancel(taskId: String, expectedRevision: Int): String = buildJsonObject {
        put("action", "session.tool_task.cancel")
        put("task_id", taskId)
        put("expected_revision", expectedRevision)
    }.toString()

    fun buildSessionClose(): String = buildJsonObject {
        put("action", "session.close")
    }.toString()

    // ---- Canonical JSON helper (for tool loop detection) ----

    fun parseToolArguments(raw: JsonElement?): JsonObject? {
        if (raw == null || raw is JsonNull) return JsonObject(emptyMap())
        if (raw is JsonObject) return raw
        if (raw is JsonPrimitive && raw.isString) {
            val text = raw.content.trim()
            if (text.isEmpty()) return JsonObject(emptyMap())
            return runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull()
        }
        return null
    }

    fun canonicalJson(element: JsonElement): String = normalizeJson(element).toString()

    private fun normalizeJson(element: JsonElement): JsonElement = when (element) {
        is JsonObject -> JsonObject(
            element.entries.sortedBy { it.key }.associate { (k, v) -> k to normalizeJson(v) },
        )

        is JsonArray -> JsonArray(element.map(::normalizeJson))
        else -> element
    }

    // ---- Server -> Client JSON parser ----

    fun parseServerEvent(raw: String): MossServerEvent? {
        val envelope = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return null
        val action = envelope.str("action") ?: return null
        val data = (envelope["data"] as? JsonObject) ?: JsonObject(emptyMap())

        return when (action) {
            "session_attached" -> MossServerEvent.SessionAttached(
                sessionId = data.str("session_id").orEmpty(),
                actualModelId = data.str("actual_model_id")
                    ?: data.str("model_id")
                    ?: data.str("model"),
                memoryScope = data.str("memory_scope"),
                delegation = data.str("delegation"),
            )

            "voice_changed" -> MossServerEvent.VoiceChanged(
                name = data.str("name").orEmpty(),
            )

            "session.updated" -> MossServerEvent.SessionUpdated(
                error = describeErrorElement(data["error"]).orEmpty(),
            )

            "media.configured" -> MossServerEvent.MediaConfigured(
                error = describeErrorElement(data["error"]).orEmpty(),
                playback = data.str("playback"),
            )

            "media.output.configured" -> MossServerEvent.MediaOutputConfigured(
                speed = data.dbl("speed"),
                volumeDb = data.dbl("volume_db"),
                deliveryLeadMs = data.int("delivery_lead_ms"),
            )

            "client_context.updated" -> MossServerEvent.ClientContextUpdated(
                accepted = data.bool("accepted") ?: true,
                error = describeErrorElement(data["error"]),
            )

            "conversation.item.created" -> {
                val item = data["item"] as? JsonObject ?: JsonObject(emptyMap())
                MossServerEvent.ConversationItemCreated(
                    itemId = item.str("id").orEmpty(),
                    itemType = item.str("type").orEmpty(),
                    role = item.str("role").orEmpty(),
                    callId = item.str("call_id").orEmpty(),
                )
            }

            "response.created" -> MossServerEvent.ResponseCreated(
                runId = data.str("run_id").orEmpty(),
                turnId = data.str("turn_id").orEmpty(),
                kind = data.str("kind"),
                clientEventId = data.str("client_event_id"),
            )

            "response.audio.started" -> MossServerEvent.ResponseAudioStarted(
                runId = data.str("run_id").orEmpty(),
                turnId = data.str("turn_id").orEmpty(),
            )

            "response.audio.context" -> MossServerEvent.ResponseAudioContext(
                runId = data.str("run_id").orEmpty(),
                turnId = data.str("turn_id").orEmpty(),
                chunkId = data.str("chunk_id").orEmpty(),
            )

            "response.audio.done" -> MossServerEvent.ResponseAudioDone(
                runId = data.str("run_id").orEmpty(),
                turnId = data.str("turn_id").orEmpty(),
            )

            "response.audio.stop" -> MossServerEvent.ResponseAudioStop(
                runId = data.str("run_id").orEmpty(),
                turnId = data.str("turn_id").orEmpty(),
                reason = data.str("reason").orEmpty().ifBlank { "interrupted" },
            )

            "output.transcript.updated" -> MossServerEvent.OutputTranscriptUpdated(
                runId = data.str("run_id").orEmpty(),
                turnId = data.str("turn_id").orEmpty(),
                text = data.str("text").orEmpty(),
            )

            "output.transcript.done" -> MossServerEvent.OutputTranscriptDone(
                runId = data.str("run_id").orEmpty(),
                turnId = data.str("turn_id").orEmpty(),
                text = data.str("text").orEmpty(),
            )

            "input.transcript.updated" -> MossServerEvent.InputTranscriptUpdated(
                text = data.str("text").orEmpty(),
            )

            "input.transcript.done" -> MossServerEvent.InputTranscriptDone(
                turnId = data.str("turn").orEmpty(),
                text = data.str("text").orEmpty(),
            )

            "input.transcript.revised" -> MossServerEvent.InputTranscriptRevised(
                turnId = data.str("turn").orEmpty(),
                text = data.str("text").orEmpty(),
            )

            "input.speech.started" -> MossServerEvent.InputSpeechStarted

            "input.speech.stopped" -> MossServerEvent.InputSpeechStopped

            "response.interrupted" -> MossServerEvent.ResponseInterrupted(
                runId = data.str("run_id")?.takeIf { it.isNotEmpty() },
                turnId = data.str("turn_id").orEmpty(),
                text = data.str("text"),
                reason = data.str("reason"),
            )

            "response.ended" -> MossServerEvent.ResponseEnded(
                runId = data.str("run_id").orEmpty(),
                turnId = data.str("turn_id").orEmpty(),
                status = data.str("status").orEmpty(),
            )

            "response.done" -> {
                val resp = data["response"] as? JsonObject
                MossServerEvent.ResponseDone(responseId = resp?.str("id"))
            }

            "response.cancelled" -> MossServerEvent.ResponseCancelled

            "response.function_call_arguments.done" -> MossServerEvent.FunctionCallArgumentsDone(
                callId = data.str("call_id").orEmpty(),
                name = data.str("name").orEmpty(),
                argumentsRaw = data["arguments"],
                executionMode = data.str("execution_mode"),
                taskId = data.str("task_id"),
                revision = data.int("revision"),
                responseId = data.str("response_id"),
                itemId = data.str("item_id"),
            )

            "response.function_call.cancel_requested" -> MossServerEvent.FunctionCallCancelRequested(
                callId = data.str("call_id").orEmpty(),
                taskId = data.str("task_id"),
                revision = data.int("revision"),
                reason = data.str("reason"),
            )

            "session.tool_task.updated" -> MossServerEvent.ToolTaskUpdated(
                taskId = data.str("task_id"),
                state = data.str("state"),
                revision = data.int("revision"),
            )

            "session.paused" -> MossServerEvent.SessionPaused

            "session.resumed" -> MossServerEvent.SessionResumed(
                reason = data.str("reason"),
                pausedMs = data.lng("paused_ms"),
            )

            "session.closing" -> MossServerEvent.SessionClosing(
                code = data.str("code"),
                reason = data.str("reason"),
                reconnect = data.bool("reconnect"),
            )

            "session.closed" -> {
                val usage = data["usage"] as? JsonObject
                MossServerEvent.SessionClosed(
                    audioDurationMs = usage?.lng("audio_duration_ms") ?: 0L,
                    videoDurationMs = usage?.lng("video_duration_ms") ?: 0L,
                    webSearchCount = usage?.int("web_search_count") ?: 0,
                )
            }

            "error" -> parseServerError(data, envelope)

            "pong" -> MossServerEvent.Pong

            "heartbeat" -> MossServerEvent.Heartbeat

            else -> MossServerEvent.Unknown(action)
        }
    }

    private fun parseServerError(data: JsonObject, envelope: JsonObject): MossServerEvent.ServerError {
        val topError = envelope["error"]
        var code: String? = null
        var message: String? = describeErrorElement(data["error"]) ?: data.str("message")
        when (topError) {
            is JsonObject -> {
                code = topError.str("code")
                message = topError.str("message") ?: message ?: code
            }

            is JsonPrimitive -> {
                if (message.isNullOrBlank()) message = topError.contentOrNull
            }

            else -> Unit
        }
        if (code == null && data["error"] is JsonObject) {
            code = (data["error"] as JsonObject).str("code")
        }
        return MossServerEvent.ServerError(
            code = code,
            message = message?.takeIf { it.isNotBlank() } ?: "请求未生效",
        )
    }

    private fun describeErrorElement(element: JsonElement?): String? = when (element) {
        null, JsonNull -> null
        is JsonPrimitive -> element.contentOrNull?.takeIf { it.isNotEmpty() }
        is JsonObject -> element.str("message") ?: element.str("code") ?: element.str("type")
        else -> element.toString()
    }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull

    private fun JsonObject.int(key: String): Int? =
        (this[key] as? JsonPrimitive)?.intOrNull

    private fun JsonObject.lng(key: String): Long? =
        (this[key] as? JsonPrimitive)?.longOrNull

    private fun JsonObject.dbl(key: String): Double? =
        (this[key] as? JsonPrimitive)?.doubleOrNull

    private fun JsonObject.bool(key: String): Boolean? =
        (this[key] as? JsonPrimitive)?.booleanOrNull
}
