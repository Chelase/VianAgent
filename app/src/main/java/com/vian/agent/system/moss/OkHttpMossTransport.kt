package com.vian.agent.system.moss

import com.vian.agent.core.moss.MossConnectException
import com.vian.agent.core.moss.MossSocketEvent
import com.vian.agent.core.moss.MossWebSocketConnection
import com.vian.agent.core.moss.MossWebSocketTransport
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString

/**
 * 基于项目既有 OkHttp 4.12.0 的 MOSS-Live WebSocket 传输实现。
 *
 * 安全约束：`Authorization: Bearer <API Key>` **只**放入 HTTP 请求头，绝不拼进 URL，也不打印日志。
 */
class OkHttpMossTransport(
    private val baseClient: OkHttpClient = OkHttpClient(),
) : MossWebSocketTransport {

    override suspend fun connect(
        url: String,
        apiKey: String,
        connectTimeoutMs: Long,
    ): MossWebSocketConnection {
        val cleanKey = apiKey.trim()
        val client = baseClient.newBuilder()
            .connectTimeout(connectTimeoutMs, TimeUnit.MILLISECONDS)
            .readTimeout(0L, TimeUnit.MILLISECONDS)
            .writeTimeout(15L, TimeUnit.SECONDS)
            .build()

        val request = Request.Builder()
            .url(url.trim())
            .header("Authorization", "Bearer $cleanKey")
            .build()

        val opened = CompletableDeferred<MossWebSocketConnection>()
        val eventChannel = Channel<MossSocketEvent>(Channel.UNLIMITED)
        val openFlag = AtomicBoolean(false)

        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                openFlag.set(true)
                val conn = OkHttpMossConnection(webSocket, eventChannel, openFlag)
                if (!opened.complete(conn)) {
                    webSocket.close(1000, "cancelled_before_open")
                }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                eventChannel.trySend(MossSocketEvent.TextMessage(text))
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                eventChannel.trySend(MossSocketEvent.BinaryMessage(bytes.toByteArray()))
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                openFlag.set(false)
                webSocket.close(code, reason)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                openFlag.set(false)
                eventChannel.trySend(MossSocketEvent.Closed(code, reason))
                eventChannel.close()
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                openFlag.set(false)
                val httpStatus = response?.code
                val msg = response?.message?.takeIf { it.isNotBlank() }
                    ?: t.message?.takeIf { it.isNotBlank() }
                    ?: t.javaClass.simpleName
                if (!opened.isCompleted) {
                    opened.completeExceptionally(
                        MossConnectException(
                            message = if (httpStatus != null) "HTTP $httpStatus: $msg" else msg,
                            httpStatusCode = httpStatus,
                            cause = t,
                        ),
                    )
                } else {
                    eventChannel.trySend(
                        MossSocketEvent.Failure(
                            message = msg,
                            httpStatusCode = httpStatus,
                            cause = t,
                        ),
                    )
                }
                eventChannel.close()
            }
        }

        val socket = client.newWebSocket(request, listener)
        opened.invokeOnCompletion { cause ->
            if (cause != null) {
                socket.cancel()
                eventChannel.close()
            }
        }
        return opened.await()
    }

    private class OkHttpMossConnection(
        private val webSocket: WebSocket,
        private val channel: Channel<MossSocketEvent>,
        private val openFlag: AtomicBoolean,
    ) : MossWebSocketConnection {
        override val events: Flow<MossSocketEvent> = channel.receiveAsFlow()
        override val isOpen: Boolean get() = openFlag.get()

        override fun sendText(text: String): Boolean {
            if (!openFlag.get()) return false
            return webSocket.send(text)
        }

        override fun sendBinary(bytes: ByteArray): Boolean {
            if (!openFlag.get()) return false
            return webSocket.send(bytes.toByteString())
        }

        override fun close(code: Int, reason: String) {
            openFlag.set(false)
            runCatching { webSocket.close(code, reason) }
        }
    }
}
