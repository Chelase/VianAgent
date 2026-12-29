package com.vian.agent.core.moss

import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.JsonObject

/**
 * MOSS-Live `session.update.tools[].execution_mode`。
 *
 * 协议约束：`async_query` 必须 `read_only = true`，`async_effect` 必须 `read_only = false`。
 */
enum class MossToolExecutionMode(val wireValue: String) {
    SYNC("sync"),
    ASYNC_QUERY("async_query"),
    ASYNC_EFFECT("async_effect"),
    ;

    val isAsync: Boolean get() = this != SYNC

    companion object {
        fun fromWire(value: String?): MossToolExecutionMode? =
            entries.firstOrNull { it.wireValue == value?.trim() }
    }
}

/** 注册到 MOSS-Live `session.update.tools` 的工具定义（静态顺序与描述，不含动态时间/状态）。 */
data class MossToolDefinition(
    val name: String,
    val description: String,
    val parameters: JsonObject,
    val executionMode: MossToolExecutionMode = MossToolExecutionMode.SYNC,
    val readOnly: Boolean = true,
) {
    init {
        require(TOOL_NAME_PATTERN.matches(name)) {
            "Invalid MOSS tool name '$name': must match ^[A-Za-z_][A-Za-z0-9_]{0,63}$"
        }
        require(description.isNotBlank()) { "MOSS tool '$name' description must not be blank" }
        when (executionMode) {
            MossToolExecutionMode.ASYNC_QUERY ->
                require(readOnly) { "MOSS tool '$name' with async_query must have readOnly=true" }

            MossToolExecutionMode.ASYNC_EFFECT ->
                require(!readOnly) { "MOSS tool '$name' with async_effect must have readOnly=false" }

            MossToolExecutionMode.SYNC -> Unit
        }
    }

    companion object {
        private val TOOL_NAME_PATTERN = Regex("^[A-Za-z_][A-Za-z0-9_]{0,63}$")
    }
}

/** 本地工具执行结果，交由 [MossLiveSession] 回传 `function_call_output`。 */
sealed interface MossToolExecutionResult {
    data class Success(val output: JsonObject) : MossToolExecutionResult

    data class Failed(
        val errorCode: String,
        val message: String,
        val extra: JsonObject? = null,
    ) : MossToolExecutionResult
}

/** MOSS-Live 工具执行桥接端口：纯 Kotlin 接口，供 Wave-2 接入 Vian `ToolSystem` / `SkydiveController`。 */
interface MossToolExecutor {
    val definitions: List<MossToolDefinition>

    suspend fun execute(
        callId: String,
        name: String,
        arguments: JsonObject,
    ): MossToolExecutionResult

    /** 收到服务端 `response.function_call.cancel_requested` 时回调，用于中止在跑本地任务。 */
    fun onCancelRequested(callId: String, taskId: String?, reason: String?) = Unit

    object Empty : MossToolExecutor {
        override val definitions: List<MossToolDefinition> = emptyList()

        override suspend fun execute(
            callId: String,
            name: String,
            arguments: JsonObject,
        ): MossToolExecutionResult = MossToolExecutionResult.Failed(
            errorCode = "unsupported_tool",
            message = "No tool executor registered for '$name'",
        )
    }
}

/** 抽象 WebSocket 事件流，隔离 OkHttp 与单测假传输。 */
sealed interface MossSocketEvent {
    data class TextMessage(val text: String) : MossSocketEvent

    data class BinaryMessage(val bytes: ByteArray) : MossSocketEvent {
        override fun equals(other: Any?): Boolean =
            this === other || (other is BinaryMessage && bytes.contentEquals(other.bytes))

        override fun hashCode(): Int = bytes.contentHashCode()
    }

    data class Closed(val code: Int, val reason: String) : MossSocketEvent

    data class Failure(
        val message: String,
        val httpStatusCode: Int? = null,
        val cause: Throwable? = null,
    ) : MossSocketEvent
}

/** 单条已建立的 MOSS WebSocket 连接。 */
interface MossWebSocketConnection {
    val events: Flow<MossSocketEvent>
    val isOpen: Boolean

    fun sendText(text: String): Boolean
    fun sendBinary(bytes: ByteArray): Boolean
    fun close(code: Int = 1000, reason: String = "")
}

/** 建立 WebSocket 连接时保留 HTTP 状态码（如 401/403/429），供重连策略区分致命错误与限流重试。 */
class MossConnectException(
    message: String,
    val httpStatusCode: Int? = null,
    cause: Throwable? = null,
) : Exception(message, cause)

/** WebSocket 传输工厂接口；Android 实现见 `system/moss/OkHttpMossTransport.kt`。 */
interface MossWebSocketTransport {
    /**
     * 连接到 [url]，[apiKey] 必须只通过 `Authorization: Bearer <apiKey>` 请求头发送，禁止拼入 URL 查询参数。
     */
    suspend fun connect(
        url: String,
        apiKey: String,
        connectTimeoutMs: Long = MossLiveConfig.CONNECT_TIMEOUT_MS,
    ): MossWebSocketConnection
}
