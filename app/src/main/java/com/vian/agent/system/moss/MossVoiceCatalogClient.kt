package com.vian.agent.system.moss

import com.vian.agent.core.moss.MossLiveConfig
import com.vian.agent.core.moss.MossVoiceItem
import com.vian.agent.core.moss.kCuratedMossVoices
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/** `GET /v1/audio/voices` 分页查询结果。 */
sealed interface MossVoiceCatalogResult {
    data class Success(
        val voices: List<MossVoiceItem>,
        val hasMore: Boolean,
        val nextCursor: String?,
    ) : MossVoiceCatalogResult

    data class Failure(
        val message: String,
        val httpCode: Int? = null,
    ) : MossVoiceCatalogResult
}

/**
 * MOSS 音色目录客户端（`GET /v1/audio/voices?limit=150[&after=<cursor>]`）。
 *
 * 鉴权仅通过 `Authorization: Bearer` 头传递，绝不写入 URL 或日志。
 */
class MossVoiceCatalogClient(
    baseClient: OkHttpClient = OkHttpClient(),
) {
    private val httpClient: OkHttpClient = baseClient.newBuilder()
        .connectTimeout(15L, TimeUnit.SECONDS)
        .readTimeout(20L, TimeUnit.SECONDS)
        .build()

    private val json = Json { ignoreUnknownKeys = true }

    suspend fun fetchPage(
        apiKey: String,
        voicesUrl: String = MossLiveConfig.DEFAULT_VOICES_URL,
        limit: Int = DEFAULT_PAGE_SIZE,
        afterCursor: String? = null,
    ): MossVoiceCatalogResult = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            return@withContext MossVoiceCatalogResult.Failure("请先填写 MOSS API Key")
        }
        val parsed = voicesUrl.trim().toHttpUrlOrNull()
            ?: return@withContext MossVoiceCatalogResult.Failure("音色服务地址格式无效")

        val url = parsed.newBuilder()
            .addQueryParameter("limit", limit.coerceIn(1, 200).toString())
            .apply {
                if (!afterCursor.isNullOrBlank()) {
                    addQueryParameter("after", afterCursor.trim())
                }
            }
            .build()

        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $cleanKey")
            .header("Accept", "application/json")
            .get()
            .build()

        runCatching {
            httpClient.newCall(request).execute().use { response ->
                val bodyText = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return@use MossVoiceCatalogResult.Failure(
                        message = describeHttpError(response.code, bodyText),
                        httpCode = response.code,
                    )
                }
                parseSuccessBody(bodyText)
            }
        }.getOrElse {
            MossVoiceCatalogResult.Failure("无法获取音色列表，请检查网络或 API Key")
        }
    }

    /** 将内置精选音色置于最前（去重）并按关键词过滤。 */
    fun mergeWithCurated(
        remoteVoices: List<MossVoiceItem>,
        query: String = "",
    ): List<MossVoiceItem> {
        val q = query.trim().lowercase()
        val seen = hashSetOf<String>()
        val result = mutableListOf<MossVoiceItem>()
        fun append(item: MossVoiceItem) {
            if (item.id.isBlank() || !seen.add(item.id)) return
            if (q.isEmpty() ||
                item.name.lowercase().contains(q) ||
                item.id.lowercase().contains(q) ||
                item.description.lowercase().contains(q)
            ) {
                result += item
            }
        }
        kCuratedMossVoices.forEach(::append)
        remoteVoices.forEach(::append)
        return result
    }

    private fun parseSuccessBody(bodyText: String): MossVoiceCatalogResult {
        val root = runCatching { json.parseToJsonElement(bodyText).jsonObject }.getOrNull()
            ?: return MossVoiceCatalogResult.Failure("音色列表返回格式异常")
        val data = root["data"] as? JsonArray ?: JsonArray(emptyList())
        val items = mutableListOf<MossVoiceItem>()
        val seen = hashSetOf<String>()
        for (element in data) {
            val obj = element as? JsonObject ?: continue
            val id = obj.str("id").orEmpty().trim()
            if (id.isEmpty() || !seen.add(id)) continue
            val name = obj.str("name").orEmpty().trim().ifEmpty { "未命名音色" }
            val description = obj.str("description").orEmpty().trim()
            val previewUrl = obj.str("preview_url").orEmpty().trim()
            items += MossVoiceItem(
                id = id,
                name = name,
                description = description,
                previewUrl = previewUrl,
            )
        }
        val hasMore = (root["has_more"] as? JsonPrimitive)?.booleanOrNull == true
        val nextCursor = root.str("next_cursor")?.takeIf { it.isNotBlank() }
        return MossVoiceCatalogResult.Success(
            voices = items,
            hasMore = hasMore && nextCursor != null,
            nextCursor = nextCursor,
        )
    }

    private fun describeHttpError(code: Int, body: String): String {
        if (code == 401 || code == 403) return "API Key 无效或没有权限（HTTP $code）"
        if (code == 429) return "请求过于频繁，请稍后再试"
        val errMsg = runCatching {
            val root = json.parseToJsonElement(body).jsonObject
            val err = root["error"] as? JsonObject
            err?.str("message") ?: err?.str("code")
        }.getOrNull()
        return errMsg?.takeIf { it.isNotBlank() } ?: "获取音色失败（HTTP $code）"
    }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull

    companion object {
        const val DEFAULT_PAGE_SIZE = 150
    }
}
