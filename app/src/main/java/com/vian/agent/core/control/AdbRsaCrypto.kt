package com.vian.agent.core.control

import java.io.File
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/**
 * Pure-JDK RSA-2048 implementation of [AdbCrypto] matching AOSP `adbd` RSA key & signature format.
 *
 * - Public key struct (524 bytes, little-endian): `len(64) || n0inv || n[64] || rr[64] || exponent`,
 *   Base64-encoded and terminated with `" <label>\u0000"`.
 * - Auth token signing: `adbd` calls `RSA_verify(NID_sha1, token, 20, ...)`, expecting PKCS#1 v1.5
 *   signature over `SHA1_DIGEST_INFO_PREFIX || token` without re-hashing the token.
 */
class AdbRsaCrypto(
    private val keyPair: KeyPair,
    private val label: String = "vian@car",
) : AdbCrypto {

    private val cachedPublicPayload: ByteArray by lazy {
        val rsaPub = keyPair.public as RSAPublicKey
        encodeAdbPublicKey(rsaPub, label)
    }

    override fun signToken(token: ByteArray): ByteArray {
        val signature = Signature.getInstance("NONEwithRSA")
        signature.initSign(keyPair.private)
        signature.update(SHA1_DIGEST_INFO_PREFIX)
        signature.update(token)
        return signature.sign()
    }

    override fun publicKeyPayload(): ByteArray = cachedPublicPayload.copyOf()

    companion object {
        private const val KEY_BITS = 2048
        private const val KEY_WORDS = KEY_BITS / 32 // 64 uint32 words
        private const val STRUCT_BYTES = (2 + KEY_WORDS * 2 + 1) * 4 // 524 bytes

        /** ASN.1 DER DigestInfo header for a 20-byte SHA-1 digest. */
        internal val SHA1_DIGEST_INFO_PREFIX = byteArrayOf(
            0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e,
            0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14,
        )

        fun generate(label: String = "vian@car"): AdbRsaCrypto {
            val generator = KeyPairGenerator.getInstance("RSA")
            generator.initialize(KEY_BITS)
            return AdbRsaCrypto(generator.generateKeyPair(), label)
        }

        fun loadOrCreate(directory: File, label: String = "vian@car"): AdbRsaCrypto {
            val privateFile = File(directory, "adbkey.pkcs8")
            val publicFile = File(directory, "adbkey.x509")
            val existing = runCatching {
                if (privateFile.isFile && publicFile.isFile) {
                    val factory = KeyFactory.getInstance("RSA")
                    val priv = factory.generatePrivate(PKCS8EncodedKeySpec(privateFile.readBytes()))
                    val pub = factory.generatePublic(X509EncodedKeySpec(publicFile.readBytes()))
                    KeyPair(pub, priv)
                } else {
                    null
                }
            }.getOrNull()

            if (existing != null) {
                return AdbRsaCrypto(existing, label)
            }

            val created = generate(label)
            runCatching {
                directory.mkdirs()
                privateFile.writeBytes(created.keyPair.private.encoded)
                publicFile.writeBytes(created.keyPair.public.encoded)
            }
            return created
        }

        internal fun encodeAdbPublicKey(publicKey: RSAPublicKey, label: String): ByteArray {
            val n = publicKey.modulus
            val r32 = BigInteger.ONE.shiftLeft(32)
            val n0inv = r32.subtract(n.modInverse(r32)).toInt()
            val rr = BigInteger.ONE.shiftLeft(KEY_BITS * 2).mod(n)

            val buf = ByteBuffer.allocate(STRUCT_BYTES).order(ByteOrder.LITTLE_ENDIAN)
            buf.putInt(KEY_WORDS)
            buf.putInt(n0inv)
            putWordsLittleEndian(buf, n)
            putWordsLittleEndian(buf, rr)
            buf.putInt(publicKey.publicExponent.toInt())

            val b64 = Base64.getEncoder().encodeToString(buf.array())
            return "$b64 $label\u0000".toByteArray(Charsets.UTF_8)
        }

        private fun putWordsLittleEndian(buf: ByteBuffer, value: BigInteger) {
            var current = value
            val mask = BigInteger.ONE.shiftLeft(32).subtract(BigInteger.ONE)
            repeat(KEY_WORDS) {
                buf.putInt(current.and(mask).toInt())
                current = current.shiftRight(32)
            }
        }
    }
}
