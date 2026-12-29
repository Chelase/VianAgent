package com.vian.agent.core.moss

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MossProtocolTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `client envelopes are flat top-level json without data wrapper`() {
        val ping = json.parseToJsonElement(MossProtocol.buildPing(123456L)).jsonObject
        assertEquals("ping", ping["action"]?.jsonPrimitive?.content)
        assertEquals(123456L, ping["timestamp"]?.jsonPrimitive?.long)
        assertNull(ping["data"])

        val attachNew = json.parseToJsonElement(MossProtocol.buildAttachSession(null)).jsonObject
        assertEquals("attach_session", attachNew["action"]?.jsonPrimitive?.content)
        assertEquals(JsonNull, attachNew["session_id"])
        assertNull(attachNew["delegation"])

        val attachResume = json.parseToJsonElement(MossProtocol.buildAttachSession("sess_abc")).jsonObject
        assertEquals("sess_abc", attachResume["session_id"]?.jsonPrimitive?.content)
        assertNull(attachResume["delegation"])
    }

    @Test
    fun `media mode and media configure match tagged-v1 pcm16 16k in and 48k out`() {
        val mode = json.parseToJsonElement(MossProtocol.buildMediaMode()).jsonObject
        assertEquals("media.mode", mode["action"]?.jsonPrimitive?.content)
        assertEquals("tagged-v1", mode["binary_protocol"]?.jsonPrimitive?.content)

        val cfg = json.parseToJsonElement(MossProtocol.buildMediaConfigure()).jsonObject
        assertEquals("media.configure", cfg["action"]?.jsonPrimitive?.content)
        assertEquals("client", cfg["playback"]?.jsonPrimitive?.content)
        assertEquals("pcm16", cfg["input_audio"]?.jsonObject?.get("format")?.jsonPrimitive?.content)
        assertEquals("pcm16", cfg["output_audio"]?.jsonObject?.get("format")?.jsonPrimitive?.content)
        assertEquals(48_000, cfg["output_audio"]?.jsonObject?.get("sample_rate")?.jsonPrimitive?.int)
    }

    @Test
    fun `tagged-v1 audio frame prefixes 0x00 to 640 byte pcm`() {
        val pcm = ByteArray(MossLiveConfig.INPUT_FRAME_BYTES) { idx -> (idx and 0x7F).toByte() }
        val tagged = MossProtocol.tagAudioFrame(pcm, tagged = true)
        assertEquals(641, tagged.size)
        assertEquals(0x00.toByte(), tagged[0])
        assertEquals(pcm[0], tagged[1])
        assertEquals(pcm[639], tagged[640])

        val untagged = MossProtocol.tagAudioFrame(pcm, tagged = false)
        assertEquals(640, untagged.size)
    }

    @Test
    fun `session update omits wake_policy normalizes zh-CN enforces limits and validates tools`() {
        val tools = listOf(
            MossToolDefinition(
                name = "get_local_time",
                description = "获取本地时间",
                parameters = buildJsonObject {
                    put("type", "object")
                    put("properties", buildJsonObject {})
                },
                executionMode = MossToolExecutionMode.SYNC,
                readOnly = true,
            ),
            MossToolDefinition(
                name = "car_skydive_do",
                description = "控制车机应用执行任务",
                parameters = buildJsonObject {
                    put("type", "object")
                    put("properties", buildJsonObject {})
                },
                executionMode = MossToolExecutionMode.ASYNC_EFFECT,
                readOnly = false,
            ),
        )
        val config = MossLiveConfig(
            personaName = "维".repeat(100),
            personaPrompt = "P".repeat(9_000),
            instructions = "I".repeat(17_000),
            replyLanguage = "zh-CN",
            scenario = MossScenarioPreset.CAUTIOUS,
            idleTimeoutS = 3, // out of 5..60 -> normalized to 0
        )

        val payload = json.parseToJsonElement(MossProtocol.buildSessionUpdate(config, tools)).jsonObject
        assertEquals("session.update", payload["action"]?.jsonPrimitive?.content)
        val session = payload["session"]!!.jsonObject

        // CRITICAL: wake_policy must NEVER be emitted in session.update
        assertFalse(session.containsKey("wake_policy"))

        assertEquals("zh", session["reply_language"]?.jsonPrimitive?.content)
        assertEquals(0, session["idle_timeout_s"]?.jsonPrimitive?.int)
        assertEquals("cautious", session["scenario"]?.jsonObject?.get("preset")?.jsonPrimitive?.content)

        val persona = session["persona"]!!.jsonObject
        assertEquals(64, persona["name"]!!.jsonPrimitive.content.length)
        assertEquals(8_000, persona["prompt"]!!.jsonPrimitive.content.length)
        assertEquals(16_000, session["instructions"]!!.jsonPrimitive.content.length)

        val wireTools = session["tools"]!!.jsonArray
        assertEquals(2, wireTools.size)
        val t0 = wireTools[0].jsonObject
        assertEquals("function", t0["type"]?.jsonPrimitive?.content)
        assertEquals("get_local_time", t0["name"]?.jsonPrimitive?.content)
        assertEquals("sync", t0["execution_mode"]?.jsonPrimitive?.content)
        assertTrue(t0["read_only"]!!.jsonPrimitive.boolean)

        val t1 = wireTools[1].jsonObject
        assertEquals("async_effect", t1["execution_mode"]?.jsonPrimitive?.content)
        assertFalse(t1["read_only"]!!.jsonPrimitive.boolean)
    }

    @Test
    fun `reply language normalizer maps variants and falls back to auto`() {
        assertEquals("zh", MossProtocol.normalizeReplyLanguage("zh-CN"))
        assertEquals("zh", MossProtocol.normalizeReplyLanguage("zh_Hans"))
        assertEquals("en", MossProtocol.normalizeReplyLanguage("en-US"))
        assertEquals("ja", MossProtocol.normalizeReplyLanguage("ja"))
        assertEquals("auto", MossProtocol.normalizeReplyLanguage(""))
        assertEquals("auto", MossProtocol.normalizeReplyLanguage("tlh"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `async_query tool rejects readOnly false`() {
        MossToolDefinition(
            name = "bad_query",
            description = "invalid",
            parameters = JsonObject(emptyMap()),
            executionMode = MossToolExecutionMode.ASYNC_QUERY,
            readOnly = false,
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun `async_effect tool rejects readOnly true`() {
        MossToolDefinition(
            name = "bad_effect",
            description = "invalid",
            parameters = JsonObject(emptyMap()),
            executionMode = MossToolExecutionMode.ASYNC_EFFECT,
            readOnly = true,
        )
    }

    @Test
    fun `response create call_ids excludes instructions speech and interrupt`() {
        val raw = MossProtocol.buildResponseCreateCallIds(
            callIds = listOf("call_1", "call_2"),
            eventId = "evt_9",
        )
        val obj = json.parseToJsonElement(raw).jsonObject
        assertEquals("response.create", obj["action"]?.jsonPrimitive?.content)
        assertEquals("evt_9", obj["event_id"]?.jsonPrimitive?.content)
        val resp = obj["response"]!!.jsonObject
        assertEquals(listOf("call_1", "call_2"), resp["call_ids"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertFalse(resp.containsKey("instructions"))
        assertFalse(resp.containsKey("speech"))
        assertFalse(resp.containsKey("interrupt"))
    }

    @Test
    fun `conversation item create builds text image function_output and bg milestone`() {
        val textItem = json.parseToJsonElement(MossProtocol.buildUserTextItemCreate("u_1", "你好")).jsonObject
        assertEquals("conversation.item.create", textItem["action"]?.jsonPrimitive?.content)
        assertEquals("u_1", textItem["item"]?.jsonObject?.get("id")?.jsonPrimitive?.content)
        assertEquals("你好", textItem["item"]?.jsonObject?.get("content")?.jsonPrimitive?.content)

        val imgItem = json.parseToJsonElement(
            MossProtocol.buildUserImageItemCreate("img_1", "AAAA", caption = "看这张图"),
        ).jsonObject
        val content = imgItem["item"]!!.jsonObject["content"] as JsonArray
        assertEquals(2, content.size)
        assertEquals("input_text", content[0].jsonObject["type"]?.jsonPrimitive?.content)
        assertEquals("input_image", content[1].jsonObject["type"]?.jsonPrimitive?.content)
        assertEquals("data:image/jpeg;base64,AAAA", content[1].jsonObject["image_url"]?.jsonPrimitive?.content)

        val fnOut = json.parseToJsonElement(
            MossProtocol.buildFunctionCallOutputItemCreate("call_7", """{"ok":true}"""),
        ).jsonObject
        val fnItem = fnOut["item"]!!.jsonObject
        assertEquals("function_call_output", fnItem["type"]?.jsonPrimitive?.content)
        assertEquals("call_7", fnItem["call_id"]?.jsonPrimitive?.content)
        assertEquals("""{"ok":true}""", fnItem["output"]?.jsonPrimitive?.content)

        val bg = json.parseToJsonElement(
            MossProtocol.buildBackgroundMilestoneItemCreate("task1", "导航已打开"),
        ).jsonObject
        assertEquals("bg_task1", bg["item"]?.jsonObject?.get("id")?.jsonPrimitive?.content)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `custom item id rejects item_ prefix`() {
        MossProtocol.buildUserTextItemCreate("item_123", "hi")
    }

    @Test
    fun `server event parser decodes key MOSS-Live events and top-level error`() {
        val attached = MossProtocol.parseServerEvent(
            """{"action":"session_attached","data":{"session_id":"s1","actual_model_id":"moss-live-1.1-2026-12-03","delegation":"none"}}""",
        ) as MossServerEvent.SessionAttached
        assertEquals("s1", attached.sessionId)
        assertEquals("moss-live-1.1-2026-12-03", attached.actualModelId)

        val err = MossProtocol.parseServerEvent(
            """{"action":"error","data":{},"error":{"code":"invalid_public_request","message":"speed out of range"}}""",
        ) as MossServerEvent.ServerError
        assertEquals("invalid_public_request", err.code)
        assertEquals("speed out of range", err.message)

        val fn = MossProtocol.parseServerEvent(
            """{"action":"response.function_call_arguments.done","data":{"call_id":"c1","name":"web_search","arguments":"{\"q\":\"天气\"}","execution_mode":"async_query","task_id":"t1","revision":2}}""",
        ) as MossServerEvent.FunctionCallArgumentsDone
        assertEquals("c1", fn.callId)
        assertEquals("web_search", fn.name)
        assertEquals(2, fn.revision)
        val parsedArgs = MossProtocol.parseToolArguments(fn.argumentsRaw)
        assertNotNull(parsedArgs)
        assertEquals("天气", parsedArgs!!["q"]?.jsonPrimitive?.content)

        val closed = MossProtocol.parseServerEvent(
            """{"action":"session.closed","data":{"usage":{"audio_duration_ms":42000,"video_duration_ms":0,"web_search_count":1}}}""",
        ) as MossServerEvent.SessionClosed
        assertEquals(42_000L, closed.audioDurationMs)
        assertEquals(1, closed.webSearchCount)

        val outCfg = MossProtocol.parseServerEvent(
            """{"action":"media.output.configured","data":{"speed":1.2,"volume_db":-3.0,"delivery_lead_ms":2000}}""",
        ) as MossServerEvent.MediaOutputConfigured
        assertEquals(1.2, outCfg.speed!!, 0.001)
        assertEquals(-3.0, outCfg.volumeDb!!, 0.001)

        val config = MossLiveConfig(apiKey = "sk-secret-key-987654")
        assertFalse(config.toString().contains("sk-secret-key-987654"))
        assertFalse(config.maskedSummary().contains("sk-secret-key-987654"))
        assertTrue(config.maskedSummary().contains("7654"))
    }
}
