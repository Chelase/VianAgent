package com.vian.agent.core.control

import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Pure-Kotlin implementation of the ADB transport wire protocol (CNXN / AUTH / OPEN / OKAY / WRTE / CLSE).
 *
 * Frame layout (24-byte little-endian header followed by [payload]):
 * - command:     4 bytes
 * - arg0:        4 bytes
 * - arg1:        4 bytes
 * - data_length: 4 bytes
 * - data_check:  4 bytes (unsigned byte sum of payload; Android 11+ v0x01000001 may emit 0)
 * - magic:       4 bytes (`command xor 0xFFFFFFFF`)
 */
object AdbProtocol {
    const val A_SYNC = 0x434e5953
    const val A_CNXN = 0x4e584e43
    const val A_AUTH = 0x48545541
    const val A_OPEN = 0x4e45504f
    const val A_OKAY = 0x59414b4f
    const val A_CLSE = 0x45534c43
    const val A_WRTE = 0x45545257
    const val A_STLS = 0x534c5453

    const val VERSION = 0x01000001
    const val DEFAULT_MAX_PAYLOAD = 1024 * 1024
    const val HEADER_LENGTH = 24

    const val AUTH_TOKEN = 1
    const val AUTH_SIGNATURE = 2
    const val AUTH_RSAPUBLICKEY = 3

    fun checksum(payload: ByteArray): Int {
        var sum = 0
        for (b in payload) {
            sum += b.toInt() and 0xFF
        }
        return sum
    }

    fun commandName(command: Int): String = when (command) {
        A_SYNC -> "SYNC"
        A_CNXN -> "CNXN"
        A_AUTH -> "AUTH"
        A_OPEN -> "OPEN"
        A_OKAY -> "OKAY"
        A_CLSE -> "CLSE"
        A_WRTE -> "WRTE"
        A_STLS -> "STLS"
        else -> "0x${command.toUInt().toString(16)}"
    }

    fun cnxnMessage(
        identity: String = "host::",
        maxPayload: Int = DEFAULT_MAX_PAYLOAD,
    ): AdbMessage = AdbMessage(
        command = A_CNXN,
        arg0 = VERSION,
        arg1 = maxPayload,
        payload = nullTerminatedUtf8(identity),
    )

    fun authSignatureMessage(signature: ByteArray): AdbMessage = AdbMessage(
        command = A_AUTH,
        arg0 = AUTH_SIGNATURE,
        arg1 = 0,
        payload = signature,
    )

    fun authPublicKeyMessage(publicKeyPayload: ByteArray): AdbMessage = AdbMessage(
        command = A_AUTH,
        arg0 = AUTH_RSAPUBLICKEY,
        arg1 = 0,
        payload = publicKeyPayload,
    )

    fun openMessage(localId: Int, destination: String): AdbMessage = AdbMessage(
        command = A_OPEN,
        arg0 = localId,
        arg1 = 0,
        payload = nullTerminatedUtf8(destination),
    )

    fun okayMessage(localId: Int, remoteId: Int): AdbMessage = AdbMessage(
        command = A_OKAY,
        arg0 = localId,
        arg1 = remoteId,
        payload = ByteArray(0),
    )

    fun wrteMessage(localId: Int, remoteId: Int, data: ByteArray): AdbMessage = AdbMessage(
        command = A_WRTE,
        arg0 = localId,
        arg1 = remoteId,
        payload = data,
    )

    fun clseMessage(localId: Int, remoteId: Int): AdbMessage = AdbMessage(
        command = A_CLSE,
        arg0 = localId,
        arg1 = remoteId,
        payload = ByteArray(0),
    )

    fun writeMessage(output: OutputStream, message: AdbMessage) {
        val bytes = message.toBytes()
        output.write(bytes)
        output.flush()
    }

    fun readMessage(
        input: InputStream,
        maxPayloadBytes: Int = 4 * 1024 * 1024,
    ): AdbMessage {
        val headerBytes = readFully(input, HEADER_LENGTH)
        val header = ByteBuffer.wrap(headerBytes).order(ByteOrder.LITTLE_ENDIAN)
        val command = header.int
        val arg0 = header.int
        val arg1 = header.int
        val dataLength = header.int
        val dataCheck = header.int
        val magic = header.int

        if (magic != (command xor -1)) {
            throw IOException(
                "Invalid ADB packet magic: cmd=${commandName(command)}, magic=0x${magic.toUInt().toString(16)}",
            )
        }
        if (dataLength < 0 || dataLength > maxPayloadBytes) {
            throw IOException("Invalid ADB payload length: $dataLength (max=$maxPayloadBytes)")
        }

        val payload = if (dataLength > 0) readFully(input, dataLength) else ByteArray(0)
        // Protocol v0x01000001 (Android 11+ adbd) skips checksum and sends 0.
        if (dataLength > 0 && dataCheck != 0) {
            val expected = checksum(payload)
            if (expected != dataCheck) {
                throw IOException(
                    "ADB checksum mismatch for ${commandName(command)}: header=$dataCheck computed=$expected",
                )
            }
        }
        return AdbMessage(
            command = command,
            arg0 = arg0,
            arg1 = arg1,
            payload = payload,
        )
    }

    fun nullTerminatedUtf8(text: String): ByteArray {
        val raw = text.toByteArray(Charsets.UTF_8)
        if (raw.isNotEmpty() && raw.last() == 0.toByte()) return raw
        return raw + 0.toByte()
    }

    private fun readFully(input: InputStream, count: Int): ByteArray {
        val buffer = ByteArray(count)
        var offset = 0
        while (offset < count) {
            val n = input.read(buffer, offset, count - offset)
            if (n < 0) {
                throw EOFException("Unexpected EOF reading ADB stream (read $offset of $count bytes)")
            }
            offset += n
        }
        return buffer
    }
}

data class AdbMessage(
    val command: Int,
    val arg0: Int,
    val arg1: Int,
    val payload: ByteArray = ByteArray(0),
) {
    fun toBytes(): ByteArray {
        val out = ByteArray(AdbProtocol.HEADER_LENGTH + payload.size)
        val buf = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(command)
        buf.putInt(arg0)
        buf.putInt(arg1)
        buf.putInt(payload.size)
        buf.putInt(AdbProtocol.checksum(payload))
        buf.putInt(command xor -1)
        if (payload.isNotEmpty()) {
            System.arraycopy(payload, 0, out, AdbProtocol.HEADER_LENGTH, payload.size)
        }
        return out
    }

    fun payloadAsUtf8(): String = String(payload, Charsets.UTF_8).trimEnd('\u0000')

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is AdbMessage) return false
        return command == other.command &&
            arg0 == other.arg0 &&
            arg1 == other.arg1 &&
            payload.contentEquals(other.payload)
    }

    override fun hashCode(): Int {
        var result = command
        result = 31 * result + arg0
        result = 31 * result + arg1
        result = 31 * result + payload.contentHashCode()
        return result
    }
}

/**
 * Cryptographic hook for `ro.adb.secure=1` head units requiring ADB RSA authentication.
 * On `ro.adb.secure=0` devices, `adbd` replies directly with `CNXN` and this interface is unused.
 */
interface AdbCrypto {
    fun signToken(token: ByteArray): ByteArray
    fun publicKeyPayload(): ByteArray
}

enum class AdbAuthMode {
    NO_AUTH,
    RSA_SIGNED,
    RSA_PUBLIC_KEY_SENT,
    UNAUTHORIZED,
}

data class AdbProbeResult(
    val reachable: Boolean,
    val connected: Boolean,
    val host: String,
    val port: Int,
    val banner: String = "",
    val authMode: AdbAuthMode = AdbAuthMode.NO_AUTH,
    val shellUid: Int? = null,
    val shellIdentity: String = "",
    val latencyMs: Long = 0L,
    val error: String? = null,
)

data class AdbShellResult(
    val success: Boolean,
    val stdout: String,
    val exitCode: Int? = null,
    val durationMs: Long = 0L,
    val error: String? = null,
)
