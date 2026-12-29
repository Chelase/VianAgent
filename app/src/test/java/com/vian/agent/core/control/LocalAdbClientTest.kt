package com.vian.agent.core.control

import java.io.Closeable
import java.io.EOFException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalAdbClientTest {

    @Test
    fun zeroAuthHandshakeProbeAndShellWork() = runBlocking {
        MockAdbServer(
            requireAuth = false,
            skipReplyChecksum = true, // Matches Android 13 adbd behavior
            streamHandler = { destination ->
                when (destination) {
                    "shell:id" -> "uid=0(root) gid=0(root) context=u:r:su:s0\r\n".toByteArray()
                    "shell:echo hello" -> "hello\r\n".toByteArray()
                    else -> "unknown:$destination\r\n".toByteArray()
                }
            },
        ).use { server ->
            val client = LocalAdbClient(
                host = "127.0.0.1",
                port = server.port,
                ioDispatcher = Dispatchers.IO,
            )
            client.use {
                val probe = it.probe(timeoutMs = 3_000L)
                assertTrue("probe should connect: $probe", probe.connected)
                assertTrue(probe.reachable)
                assertEquals(AdbAuthMode.NO_AUTH, probe.authMode)
                assertEquals(0, probe.shellUid)
                assertTrue(probe.banner.contains("trinket"))

                val shellRes = it.shell("echo hello", timeoutMs = 3_000L)
                assertTrue(shellRes.success)
                assertEquals("hello\n", shellRes.stdout)
            }
        }
    }

    @Test
    fun execRawPreservesBinaryPngNewlinesWithoutCrlfCorruption() = runBlocking {
        // Simulated PNG containing 0x0A bytes (both in header and payload) that PTY would corrupt.
        val fakePng = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0x00, 0x01, 0x0A, 0x02, 0x0A, 0x0A, 0xFF.toByte(), 0x00,
        )
        MockAdbServer(
            requireAuth = false,
            streamHandler = { destination ->
                assertEquals("exec:screencap -p", destination)
                fakePng
            },
        ).use { server ->
            LocalAdbClient(host = "127.0.0.1", port = server.port).use { client ->
                val actual = client.execRaw("screencap -p", timeoutMs = 3_000L)
                assertArrayEquals(fakePng, actual)
                assertTrue(ControlShellUtils.isValidPng(actual))
            }
        }
    }

    @Test
    fun rsaAuthChallengeAndPublicKeyFallbackWork() = runBlocking {
        val crypto = AdbRsaCrypto.generate(label = "vian@test")
        // Verify ADB public key binary struct length (524 bytes before Base64).
        val pubPayload = crypto.publicKeyPayload()
        assertEquals(0.toByte(), pubPayload.last())
        val pubText = String(pubPayload, 0, pubPayload.size - 1, Charsets.UTF_8)
        assertTrue(pubText.endsWith(" vian@test"))
        val rawStruct = Base64.getDecoder().decode(pubText.substringBefore(' '))
        assertEquals(524, rawStruct.size)
        val keyWords = ByteBuffer.wrap(rawStruct).order(ByteOrder.LITTLE_ENDIAN).int
        assertEquals(64, keyWords)

        // 1. Pre-authorized signature path (single AUTH_TOKEN -> AUTH_SIGNATURE -> CNXN).
        MockAdbServer(
            requireAuth = true,
            acceptSignature = true,
            streamHandler = { "uid=2000(shell)\r\n".toByteArray() },
        ).use { server ->
            LocalAdbClient(host = "127.0.0.1", port = server.port, crypto = crypto).use { client ->
                val probe = client.probe(timeoutMs = 3_000L)
                assertTrue("RSA signed probe should succeed: $probe", probe.connected)
                assertEquals(AdbAuthMode.RSA_SIGNED, probe.authMode)
                assertEquals(2000, probe.shellUid)
            }
        }

        // 2. Unrecognized signature -> sends AUTH_RSAPUBLICKEY -> accepted.
        MockAdbServer(
            requireAuth = true,
            acceptSignature = false,
            streamHandler = { "uid=2000(shell)\r\n".toByteArray() },
        ).use { server ->
            LocalAdbClient(host = "127.0.0.1", port = server.port, crypto = crypto).use { client ->
                val probe = client.probe(timeoutMs = 3_000L)
                assertTrue("RSA pubkey fallback should succeed: $probe", probe.connected)
                assertEquals(AdbAuthMode.RSA_PUBLIC_KEY_SENT, probe.authMode)
            }
        }

        // 3. No crypto configured -> UNAUTHORIZED without crashing.
        MockAdbServer(
            requireAuth = true,
            acceptSignature = true,
            streamHandler = { ByteArray(0) },
        ).use { server ->
            LocalAdbClient(host = "127.0.0.1", port = server.port, crypto = null).use { client ->
                val probe = client.probe(timeoutMs = 3_000L)
                assertTrue(probe.reachable)
                assertFalse(probe.connected)
                assertEquals(AdbAuthMode.UNAUTHORIZED, probe.authMode)
            }
        }
    }

    @Test
    fun autoReconnectsWhenTransportDropsBetweenCommands() = runBlocking {
        val connectionsAccepted = AtomicInteger(0)
        MockAdbServer(
            requireAuth = false,
            dropAfterFirstStream = true,
            onAccept = { connectionsAccepted.incrementAndGet() },
            streamHandler = { dest -> "ok:$dest\r\n".toByteArray() },
        ).use { server ->
            LocalAdbClient(host = "127.0.0.1", port = server.port).use { client ->
                val first = client.shell("first", timeoutMs = 3_000L)
                assertTrue(first.success)
                assertEquals("ok:shell:first\n", first.stdout)

                // Wait briefly for mock server to close first socket, then verify transparent reconnect.
                Thread.sleep(60L)
                val second = client.shell("second", timeoutMs = 3_000L)
                assertTrue("second command should reconnect transparently: $second", second.success)
                assertEquals("ok:shell:second\n", second.stdout)
                assertTrue("expected >= 2 TCP connections", connectionsAccepted.get() >= 2)
            }
        }
    }

    @Test
    fun enforcesReadTimeoutWhenServerStalls() = runBlocking {
        MockAdbServer(
            requireAuth = false,
            stallOnStream = true,
            streamHandler = { ByteArray(0) },
        ).use { server ->
            LocalAdbClient(host = "127.0.0.1", port = server.port).use { client ->
                val result = client.shell("hang", timeoutMs = 350L)
                assertFalse("stalled command must fail on timeout", result.success)
                assertNotNull(result.error)
            }
        }
    }

    @Test
    fun shellWithExitCodeParsesNumericReturnCode() = runBlocking {
        MockAdbServer(
            requireAuth = false,
            streamHandler = { dest ->
                assertTrue(dest.startsWith("shell:test_cmd; printf "))
                "line1\r\n__VIAN_RC__=0".toByteArray()
            },
        ).use { server ->
            LocalAdbClient(host = "127.0.0.1", port = server.port).use { client ->
                val res = client.shellWithExitCode("test_cmd", timeoutMs = 3_000L)
                assertTrue(res.success)
                assertEquals(0, res.exitCode)
                assertEquals("line1", res.stdout)
            }
        }
    }

    /**
     * Minimal loopback ADB daemon supporting CNXN, AUTH, OPEN/OKAY/WRTE/CLSE for JVM tests.
     */
    private class MockAdbServer(
        private val requireAuth: Boolean,
        private val acceptSignature: Boolean = true,
        private val skipReplyChecksum: Boolean = false,
        private val dropAfterFirstStream: Boolean = false,
        private val stallOnStream: Boolean = false,
        private val onAccept: () -> Unit = {},
        private val streamHandler: (String) -> ByteArray,
    ) : Closeable {
        private val serverSocket = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        private val running = AtomicBoolean(true)
        private val started = CountDownLatch(1)
        private val activeClients = mutableListOf<Socket>()

        val port: Int get() = serverSocket.localPort

        private val acceptThread = Thread {
            started.countDown()
            while (running.get()) {
                val sock = try {
                    serverSocket.accept()
                } catch (_: Exception) {
                    break
                }
                synchronized(activeClients) { activeClients.add(sock) }
                onAccept()
                Thread { handleClient(sock) }.apply {
                    isDaemon = true
                    start()
                }
            }
        }.apply {
            isDaemon = true
            start()
        }

        init {
            started.await(2, TimeUnit.SECONDS)
        }

        private fun handleClient(socket: Socket) {
            socket.use { s ->
                s.soTimeout = 3_000
                val input = s.getInputStream()
                val output = s.getOutputStream()
                try {
                    val cnxn = AdbProtocol.readMessage(input)
                    if (cnxn.command != AdbProtocol.A_CNXN) return

                    if (requireAuth) {
                        val token = ByteArray(20) { (it + 1).toByte() }
                        writeServerMessage(output, AdbMessage(AdbProtocol.A_AUTH, AdbProtocol.AUTH_TOKEN, 0, token))
                        val authReply = AdbProtocol.readMessage(input)
                        if (authReply.command != AdbProtocol.A_AUTH || authReply.arg0 != AdbProtocol.AUTH_SIGNATURE) {
                            return
                        }
                        if (!acceptSignature) {
                            writeServerMessage(output, AdbMessage(AdbProtocol.A_AUTH, AdbProtocol.AUTH_TOKEN, 0, token))
                            val pubReply = AdbProtocol.readMessage(input)
                            if (pubReply.command != AdbProtocol.A_AUTH || pubReply.arg0 != AdbProtocol.AUTH_RSAPUBLICKEY) {
                                return
                            }
                        }
                    }

                    val banner = AdbProtocol.nullTerminatedUtf8(
                        "device::ro.product.name=trinket;ro.product.model=trinket for arm64;features=shell_v2,cmd",
                    )
                    writeServerMessage(
                        output,
                        AdbMessage(AdbProtocol.A_CNXN, AdbProtocol.VERSION, AdbProtocol.DEFAULT_MAX_PAYLOAD, banner),
                    )

                    var streamCount = 0
                    while (running.get()) {
                        val msg = try {
                            AdbProtocol.readMessage(input)
                        } catch (_: SocketTimeoutException) {
                            continue
                        } catch (_: EOFException) {
                            break
                        }

                        if (msg.command == AdbProtocol.A_OPEN) {
                            val localId = msg.arg0
                            val remoteId = 100 + streamCount
                            val dest = msg.payloadAsUtf8()
                            writeServerMessage(output, AdbProtocol.okayMessage(remoteId, localId))
                            if (stallOnStream) {
                                Thread.sleep(2_000L)
                                return
                            }
                            val data = streamHandler(dest)
                            if (data.isNotEmpty()) {
                                writeServerMessage(output, AdbProtocol.wrteMessage(remoteId, localId, data))
                                // Read client OKAY ack
                                val ack = AdbProtocol.readMessage(input)
                                if (ack.command != AdbProtocol.A_OKAY) return
                            }
                            writeServerMessage(output, AdbProtocol.clseMessage(remoteId, localId))
                            // Read client CLSE ack if sent before closing
                            runCatching { AdbProtocol.readMessage(input) }
                            streamCount++
                            if (dropAfterFirstStream && streamCount >= 1) {
                                return
                            }
                        }
                    }
                } catch (_: Exception) {
                    // Normal test teardown / socket close
                }
            }
        }

        private fun writeServerMessage(output: java.io.OutputStream, msg: AdbMessage) {
            val raw = msg.toBytes()
            if (skipReplyChecksum) {
                // Zero out data_check (bytes 16..19) like Android 13 adbd v0x01000001
                raw[16] = 0
                raw[17] = 0
                raw[18] = 0
                raw[19] = 0
            }
            output.write(raw)
            output.flush()
        }

        override fun close() {
            running.set(false)
            runCatching { serverSocket.close() }
            synchronized(activeClients) {
                activeClients.forEach { runCatching { it.close() } }
                activeClients.clear()
            }
            acceptThread.join(1_000L)
        }
    }
}
