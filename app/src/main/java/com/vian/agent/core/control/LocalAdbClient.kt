package com.vian.agent.core.control

import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.job
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Injectable socket port so [LocalAdbClient] stays pure Kotlin and easily JVM-testable.
 */
interface AdbSocket : Closeable {
    val inputStream: InputStream
    val outputStream: OutputStream
    fun setSoTimeout(timeoutMs: Int)
    val isClosed: Boolean
}

fun interface AdbSocketConnector {
    fun connect(host: String, port: Int, connectTimeoutMs: Int): AdbSocket
}

class TcpAdbSocketConnector : AdbSocketConnector {
    override fun connect(host: String, port: Int, connectTimeoutMs: Int): AdbSocket {
        val socket = Socket()
        socket.tcpNoDelay = true
        socket.connect(InetSocketAddress(host, port), connectTimeoutMs)
        return object : AdbSocket {
            override val inputStream: InputStream get() = socket.getInputStream()
            override val outputStream: OutputStream get() = socket.getOutputStream()
            override fun setSoTimeout(timeoutMs: Int) {
                socket.soTimeout = timeoutMs
            }

            override val isClosed: Boolean get() = socket.isClosed || !socket.isConnected
            override fun close() = socket.close()
        }
    }
}

class AdbAuthRequiredException(message: String) : IOException(message)

/**
 * Thread-safe coroutine ADB loopback client connecting directly to local `adbd` (`127.0.0.1:5555`).
 *
 * - Supports zero-auth `CNXN` (`ro.adb.secure=0`) and RSA `AUTH` (`ro.adb.secure=1`).
 * - Supports both `shell:` text commands and `exec:` raw binary commands (required for
 *   `exec:screencap -p` so PTY does not corrupt PNG `0x0A` bytes into `0x0D 0x0A`).
 * - Auto-reconnects on broken pipe / stale transport.
 */
class LocalAdbClient(
    host: String = DEFAULT_HOST,
    port: Int = DEFAULT_PORT,
    private val crypto: AdbCrypto? = null,
    private val connector: AdbSocketConnector = TcpAdbSocketConnector(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val connectTimeoutMs: Int = DEFAULT_CONNECT_TIMEOUT_MS,
) : Closeable {

    private val mutex = Mutex()
    private val nextLocalId = AtomicInteger(1)

    @Volatile
    var host: String = host
        private set

    @Volatile
    var port: Int = port
        private set

    @Volatile
    private var activeSocket: AdbSocket? = null

    @Volatile
    private var connected: Boolean = false

    @Volatile
    private var banner: String = ""

    @Volatile
    private var lastAuthMode: AdbAuthMode = AdbAuthMode.NO_AUTH

    @Volatile
    private var negotiatedMaxPayload: Int = AdbProtocol.DEFAULT_MAX_PAYLOAD

    val isConnected: Boolean
        get() = connected && activeSocket?.isClosed == false

    suspend fun updateEndpoint(newHost: String, newPort: Int) {
        val trimmedHost = newHost.trim().ifEmpty { DEFAULT_HOST }
        val validPort = newPort.coerceIn(1, 65535)
        mutex.withLock {
            if (host != trimmedHost || port != validPort) {
                host = trimmedHost
                port = validPort
                disconnectLocked()
            }
        }
    }

    suspend fun probe(timeoutMs: Long = 5_000L): AdbProbeResult {
        val startNs = System.nanoTime()
        return mutex.withLock {
            try {
                withContext(ioDispatcher) {
                    val cancelHandle = coroutineContext.job.invokeOnCompletion { cause ->
                        if (cause != null) closeActiveSocketQuietly()
                    }
                    try {
                        ensureConnectedLocked(timeoutMs)
                        val idBytes = runStreamWithRetryLocked("shell:id", timeoutMs)
                        val idLine = normalizeShellText(idBytes).lineSequence().firstOrNull().orEmpty().trim()
                        val uid = UID_REGEX.find(idLine)?.groupValues?.getOrNull(1)?.toIntOrNull()
                        AdbProbeResult(
                            reachable = true,
                            connected = true,
                            host = host,
                            port = port,
                            banner = banner,
                            authMode = lastAuthMode,
                            shellUid = uid,
                            shellIdentity = idLine,
                            latencyMs = elapsedMs(startNs),
                        )
                    } finally {
                        cancelHandle.dispose()
                    }
                }
            } catch (e: CancellationException) {
                disconnectLocked()
                throw e
            } catch (e: AdbAuthRequiredException) {
                disconnectLocked()
                AdbProbeResult(
                    reachable = true,
                    connected = false,
                    host = host,
                    port = port,
                    authMode = AdbAuthMode.UNAUTHORIZED,
                    latencyMs = elapsedMs(startNs),
                    error = e.message ?: "ADB RSA authorization required",
                )
            } catch (e: Exception) {
                disconnectLocked()
                AdbProbeResult(
                    reachable = false,
                    connected = false,
                    host = host,
                    port = port,
                    authMode = lastAuthMode,
                    latencyMs = elapsedMs(startNs),
                    error = e.message ?: e::class.java.simpleName,
                )
            }
        }
    }

    /**
     * Executes a text command over ADB `shell:` stream, normalizing PTY CRLF line endings.
     */
    suspend fun shell(command: String, timeoutMs: Long = DEFAULT_READ_TIMEOUT_MS): AdbShellResult {
        val startNs = System.nanoTime()
        return mutex.withLock {
            try {
                val raw = withContext(ioDispatcher) {
                    val cancelHandle = coroutineContext.job.invokeOnCompletion { cause ->
                        if (cause != null) closeActiveSocketQuietly()
                    }
                    try {
                        runStreamWithRetryLocked("shell:$command", timeoutMs)
                    } finally {
                        cancelHandle.dispose()
                    }
                }
                AdbShellResult(
                    success = true,
                    stdout = normalizeShellText(raw),
                    exitCode = null,
                    durationMs = elapsedMs(startNs),
                )
            } catch (e: CancellationException) {
                disconnectLocked()
                throw e
            } catch (e: Exception) {
                disconnectLocked()
                AdbShellResult(
                    success = false,
                    stdout = "",
                    exitCode = null,
                    durationMs = elapsedMs(startNs),
                    error = e.message ?: e::class.java.simpleName,
                )
            }
        }
    }

    /**
     * Executes a shell command and captures its exit code via a unique marker suffix.
     */
    suspend fun shellWithExitCode(
        command: String,
        timeoutMs: Long = DEFAULT_READ_TIMEOUT_MS,
    ): AdbShellResult {
        val wrapped = "$command; printf '\\n${EXIT_MARKER}%d' \$?"
        val raw = shell(wrapped, timeoutMs)
        if (!raw.success) return raw

        val markerIdx = raw.stdout.lastIndexOf(EXIT_MARKER)
        if (markerIdx < 0) return raw

        val rcText = raw.stdout.substring(markerIdx + EXIT_MARKER.length).trim()
        val rc = rcText.takeWhile { it.isDigit() || it == '-' }.toIntOrNull()
        val cleanStdout = raw.stdout.substring(0, markerIdx).trimEnd('\n')
        return raw.copy(
            success = rc == null || rc == 0,
            stdout = cleanStdout,
            exitCode = rc,
            error = if (rc != null && rc != 0) "Exit code $rc" else null,
        )
    }

    /**
     * Executes a command over ADB `exec:` raw binary stream (no PTY, preserves `0x0A` bytes intact).
     * Essential for `execRaw("screencap -p")`.
     */
    suspend fun execRaw(command: String, timeoutMs: Long = DEFAULT_READ_TIMEOUT_MS): ByteArray {
        return mutex.withLock {
            try {
                withContext(ioDispatcher) {
                    val cancelHandle = coroutineContext.job.invokeOnCompletion { cause ->
                        if (cause != null) closeActiveSocketQuietly()
                    }
                    try {
                        runStreamWithRetryLocked("exec:$command", timeoutMs)
                    } finally {
                        cancelHandle.dispose()
                    }
                }
            } catch (e: CancellationException) {
                disconnectLocked()
                throw e
            } catch (e: Exception) {
                disconnectLocked()
                throw e
            }
        }
    }

    override fun close() {
        closeActiveSocketQuietly()
        connected = false
    }

    private fun runStreamWithRetryLocked(destination: String, timeoutMs: Long): ByteArray {
        val wasConnected = isConnected
        return try {
            ensureConnectedLocked(timeoutMs)
            openAndReadStreamLocked(destination, timeoutMs)
        } catch (firstError: IOException) {
            if (!wasConnected || firstError is AdbAuthRequiredException) {
                disconnectLocked()
                throw firstError
            }
            // Stale persistent transport: reconnect once transparently.
            disconnectLocked()
            ensureConnectedLocked(timeoutMs)
            openAndReadStreamLocked(destination, timeoutMs)
        }
    }

    private fun ensureConnectedLocked(timeoutMs: Long) {
        val existing = activeSocket
        if (connected && existing != null && !existing.isClosed) {
            return
        }
        disconnectLocked()

        val effectiveConnectMs = minOf(connectTimeoutMs.toLong(), timeoutMs.coerceAtLeast(500L)).toInt()
        val socket = connector.connect(host, port, effectiveConnectMs)
        activeSocket = socket
        try {
            val deadlineNs = System.nanoTime() + timeoutMs * 1_000_000L
            socket.setSoTimeout(remainingTimeoutMs(deadlineNs))
            AdbProtocol.writeMessage(socket.outputStream, AdbProtocol.cnxnMessage())

            var sentSignature = false
            var sentPublicKey = false
            var authMode = AdbAuthMode.NO_AUTH

            while (true) {
                socket.setSoTimeout(remainingTimeoutMs(deadlineNs))
                val msg = AdbProtocol.readMessage(socket.inputStream)
                when (msg.command) {
                    AdbProtocol.A_CNXN -> {
                        banner = msg.payloadAsUtf8()
                        negotiatedMaxPayload = minOf(
                            AdbProtocol.DEFAULT_MAX_PAYLOAD,
                            msg.arg1.coerceAtLeast(4096),
                        )
                        lastAuthMode = authMode
                        connected = true
                        return
                    }

                    AdbProtocol.A_AUTH -> {
                        if (msg.arg0 != AdbProtocol.AUTH_TOKEN) {
                            throw IOException("Unexpected ADB AUTH subtype: ${msg.arg0}")
                        }
                        val keyProvider = crypto ?: throw AdbAuthRequiredException(
                            "ADB requires RSA authentication on $host:$port (ro.adb.secure=1)",
                        )
                        when {
                            !sentSignature -> {
                                sentSignature = true
                                authMode = AdbAuthMode.RSA_SIGNED
                                val sig = keyProvider.signToken(msg.payload)
                                AdbProtocol.writeMessage(
                                    socket.outputStream,
                                    AdbProtocol.authSignatureMessage(sig),
                                )
                            }

                            !sentPublicKey -> {
                                sentPublicKey = true
                                authMode = AdbAuthMode.RSA_PUBLIC_KEY_SENT
                                AdbProtocol.writeMessage(
                                    socket.outputStream,
                                    AdbProtocol.authPublicKeyMessage(keyProvider.publicKeyPayload()),
                                )
                            }

                            else -> {
                                lastAuthMode = AdbAuthMode.UNAUTHORIZED
                                throw AdbAuthRequiredException("ADB RSA authorization rejected by $host:$port")
                            }
                        }
                    }

                    else -> {
                        // Ignore unexpected non-fatal packets during handshake until timeout.
                    }
                }
            }
        } catch (e: Exception) {
            disconnectLocked()
            throw e
        }
    }

    private fun openAndReadStreamLocked(destination: String, timeoutMs: Long): ByteArray {
        val socket = activeSocket ?: throw IOException("ADB socket not connected")
        val deadlineNs = System.nanoTime() + timeoutMs * 1_000_000L
        val localId = nextLocalId.getAndUpdate { cur -> if (cur >= Int.MAX_VALUE - 1) 1 else cur + 1 }

        socket.setSoTimeout(remainingTimeoutMs(deadlineNs))
        AdbProtocol.writeMessage(socket.outputStream, AdbProtocol.openMessage(localId, destination))

        var remoteId = 0
        while (remoteId == 0) {
            socket.setSoTimeout(remainingTimeoutMs(deadlineNs))
            val msg = AdbProtocol.readMessage(socket.inputStream)
            when {
                msg.command == AdbProtocol.A_OKAY && msg.arg1 == localId -> {
                    remoteId = msg.arg0
                }

                msg.command == AdbProtocol.A_CLSE && msg.arg1 == localId -> {
                    throw IOException("ADB rejected stream '$destination'")
                }

                msg.command == AdbProtocol.A_WRTE && msg.arg1 != localId -> {
                    // Drain stale stream gracefully.
                    AdbProtocol.writeMessage(socket.outputStream, AdbProtocol.clseMessage(msg.arg1, msg.arg0))
                }
            }
        }

        val buffer = ByteArrayOutputStream()
        while (true) {
            socket.setSoTimeout(remainingTimeoutMs(deadlineNs))
            val msg = AdbProtocol.readMessage(socket.inputStream)
            if (msg.arg1 != localId) {
                if (msg.command == AdbProtocol.A_WRTE) {
                    AdbProtocol.writeMessage(socket.outputStream, AdbProtocol.clseMessage(msg.arg1, msg.arg0))
                }
                continue
            }
            when (msg.command) {
                AdbProtocol.A_WRTE -> {
                    if (msg.payload.isNotEmpty()) {
                        buffer.write(msg.payload)
                    }
                    AdbProtocol.writeMessage(socket.outputStream, AdbProtocol.okayMessage(localId, remoteId))
                }

                AdbProtocol.A_CLSE -> {
                    runCatching {
                        AdbProtocol.writeMessage(socket.outputStream, AdbProtocol.clseMessage(localId, remoteId))
                    }
                    return buffer.toByteArray()
                }

                AdbProtocol.A_OKAY -> {
                    // Flow-control ack; continue reading.
                }
            }
        }
    }

    private fun remainingTimeoutMs(deadlineNs: Long): Int {
        val remainingMs = (deadlineNs - System.nanoTime()) / 1_000_000L
        if (remainingMs <= 0L) {
            throw SocketTimeoutException("ADB command timed out")
        }
        return remainingMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }

    private fun disconnectLocked() {
        closeActiveSocketQuietly()
        connected = false
    }

    private fun closeActiveSocketQuietly() {
        val socket = activeSocket
        activeSocket = null
        if (socket != null) {
            runCatching { socket.close() }
        }
    }

    private fun normalizeShellText(bytes: ByteArray): String =
        String(bytes, Charsets.UTF_8).replace("\r\n", "\n")

    private fun elapsedMs(startNs: Long): Long =
        ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L)

    companion object {
        const val DEFAULT_HOST = "127.0.0.1"
        const val DEFAULT_PORT = 5555
        const val DEFAULT_CONNECT_TIMEOUT_MS = 3_000
        const val DEFAULT_READ_TIMEOUT_MS = 10_000L
        private const val EXIT_MARKER = "__VIAN_RC__="
        private val UID_REGEX = Regex("""uid=(\d+)""")
    }
}
