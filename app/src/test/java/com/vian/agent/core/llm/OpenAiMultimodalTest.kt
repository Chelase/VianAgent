package com.vian.agent.core.llm

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenAiMultimodalTest {

    private val provider = OpenAiCompatibleProvider(
        client = OkHttpClient(),
        config = LlmConfig(
            baseUrl = "https://example.com/v1",
            model = "gpt-4o",
            apiKey = "sk-test",
        ),
    )

    @Test
    fun textOnlyMessagesKeepStringContentFormat() {
        val request = LlmRequest(
            messages = listOf(
                LlmMessage(LlmRole.System, "你是车载助手"),
                LlmMessage(LlmRole.User, "今天天气怎么样"),
                LlmMessage(
                    role = LlmRole.Assistant,
                    content = "",
                    toolCalls = listOf(LlmToolCall("call_1", "weather", """{"city":"上海"}""")),
                ),
                LlmMessage(
                    role = LlmRole.Tool,
                    content = """{"temp":22}""",
                    toolCallId = "call_1",
                    toolName = "weather",
                ),
            ),
        )

        val root = Json.parseToJsonElement(provider.requestBody(request)).jsonObject
        assertEquals("gpt-4o", root["model"]?.jsonPrimitive?.content)
        val messages = root["messages"]!!.jsonArray
        assertEquals(4, messages.size)

        // 文本消息保持纯字符串 content，兼容所有不接受数组的老端点
        val userMsg = messages[1].jsonObject
        assertTrue(userMsg["content"] is JsonPrimitive)
        assertEquals("今天天气怎么样", userMsg["content"]?.jsonPrimitive?.content)

        val assistantMsg = messages[2].jsonObject
        assertEquals("call_1", assistantMsg["tool_calls"]!!.jsonArray[0].jsonObject["id"]?.jsonPrimitive?.content)

        val toolMsg = messages[3].jsonObject
        assertEquals("call_1", toolMsg["tool_call_id"]?.jsonPrimitive?.content)
        assertEquals("weather", toolMsg["name"]?.jsonPrimitive?.content)
        assertTrue(toolMsg["content"] is JsonPrimitive)
    }

    @Test
    fun messageWithImagesSerializesAsMultimodalContentArray() {
        val request = LlmRequest(
            messages = listOf(
                LlmMessage(LlmRole.System, "系统提示"),
                LlmMessage(
                    role = LlmRole.User,
                    content = "屏幕上这个图标是什么？",
                    images = listOf(
                        LlmImage(
                            mimeType = "image/jpeg",
                            base64Data = "AQIDBA==",
                            detail = "low",
                        ),
                    ),
                ),
            ),
            modelOverride = "gpt-4o-mini",
        )

        val root = Json.parseToJsonElement(provider.requestBody(request)).jsonObject
        assertEquals("gpt-4o-mini", root["model"]?.jsonPrimitive?.content)

        val messages = root["messages"]!!.jsonArray
        assertTrue(messages[0].jsonObject["content"] is JsonPrimitive)

        val userContent = messages[1].jsonObject["content"]
        assertTrue(userContent is JsonArray)
        val parts = userContent!!.jsonArray
        assertEquals(2, parts.size)

        val textPart = parts[0].jsonObject
        assertEquals("text", textPart["type"]?.jsonPrimitive?.content)
        assertEquals("屏幕上这个图标是什么？", textPart["text"]?.jsonPrimitive?.content)

        val imagePart = parts[1].jsonObject
        assertEquals("image_url", imagePart["type"]?.jsonPrimitive?.content)
        val imageUrl = imagePart["image_url"]!!.jsonObject
        assertEquals("data:image/jpeg;base64,AQIDBA==", imageUrl["url"]?.jsonPrimitive?.content)
        assertEquals("low", imageUrl["detail"]?.jsonPrimitive?.content)
    }

    @Test
    fun multipleImagesAndEmptyTextContentSerializeCleanly() {
        val request = LlmRequest(
            messages = listOf(
                LlmMessage(
                    role = LlmRole.User,
                    content = "",
                    images = listOf(
                        LlmImage(mimeType = "image/png", base64Data = "AAAA", detail = "high"),
                        LlmImage(base64Data = "BBBB"),
                    ),
                ),
            ),
        )

        val root = Json.parseToJsonElement(provider.requestBody(request)).jsonObject
        val parts = root["messages"]!!.jsonArray[0].jsonObject["content"]!!.jsonArray
        assertEquals(2, parts.size)

        val first: JsonObject = parts[0].jsonObject["image_url"]!!.jsonObject
        assertEquals("data:image/png;base64,AAAA", first["url"]?.jsonPrimitive?.content)
        assertEquals("high", first["detail"]?.jsonPrimitive?.content)

        val second: JsonObject = parts[1].jsonObject["image_url"]!!.jsonObject
        assertEquals("data:image/jpeg;base64,BBBB", second["url"]?.jsonPrimitive?.content)
        assertEquals("auto", second["detail"]?.jsonPrimitive?.content)
    }
}
