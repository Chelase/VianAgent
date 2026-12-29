package com.vian.agent.system.control

import android.content.Context
import com.vian.agent.core.control.AdbCrypto
import com.vian.agent.core.control.AdbRsaCrypto
import java.io.File

/**
 * Android-backed ADB RSA-2048 key manager storing key material strictly inside
 * app-private `context.filesDir/adb_keys/`.
 */
class AdbKeyManager(
    context: Context,
    private val label: String = "vian@car",
) : AdbCrypto {

    private val keyDir: File = File(context.applicationContext.filesDir, "adb_keys")

    private val delegate: AdbRsaCrypto by lazy {
        AdbRsaCrypto.loadOrCreate(keyDir, label)
    }

    override fun signToken(token: ByteArray): ByteArray = delegate.signToken(token)

    override fun publicKeyPayload(): ByteArray = delegate.publicKeyPayload()
}
