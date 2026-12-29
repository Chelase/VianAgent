package com.vian.agent.system.vehicle

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.DataInputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.KeyStore
import java.util.Base64
import java.util.zip.CRC32
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

internal enum class ProfileSave { Complete, MappingsOnly, Failed }

/** 车型元数据不含真实读数。核验点仅以密文形式写入，附加认证数据绑定车型和映射。 */
internal class VehicleProfilesStore(private val file: File, private val keyProvider: () -> SecretKey?) {
    fun write(state: VehicleProfileState): ProfileSave = try {
        val header = buildJsonObject {
            put("version", VERSION)
            put("fingerprint", state.fingerprint)
            put("active", JsonArray(state.active.values.map { it.toJson() }))
            put("previous", JsonArray(state.previous.values.map { it.toJson() }))
        }
        val sealed = try {
            keyProvider()?.let { key ->
                val cipher = Cipher.getInstance(CIPHER)
                cipher.init(Cipher.ENCRYPT_MODE, key)
                require(cipher.iv.size == IV_BYTES)
                cipher.updateAAD(header.toString().toByteArray())
                val progress = buildJsonArray {
                    state.progress.forEach { (candidate, points) ->
                        add(buildJsonObject {
                            put("candidate", candidate.toJson())
                            put("points", JsonArray(points.map { point ->
                                buildJsonObject {
                                    put("sample", point.sample)
                                    put("reference", point.reference)
                                }
                            }))
                        })
                    }
                }
                Base64.getEncoder().encodeToString(cipher.iv + cipher.doFinal(progress.toString().toByteArray()))
            }
        } catch (_: Exception) {
            null
        }
        val bytes = buildJsonObject {
            put("profile", header)
            if (sealed != null) {
                put("evidence", sealed)
            } else {
                // 仅无密钥模式使用。校验文件意外损坏，也防止密文缺失时直接采用剩余的映射。
                put("metadataChecksum", checksum(header))
            }
        }.toString().toByteArray()
        require(bytes.size <= MAX_BYTES)
        val dir = requireNotNull(file.absoluteFile.parentFile)
        dir.mkdirs()
        val tmp = File.createTempFile("vehicle-", ".tmp", dir)
        try {
            tmp.outputStream().use {
                it.write(bytes)
                it.fd.sync()
            }
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } finally {
            tmp.delete()
        }
        if (sealed == null) ProfileSave.MappingsOnly else ProfileSave.Complete
    } catch (_: Exception) {
        ProfileSave.Failed
    }

    fun read(): VehicleProfileState? = try {
        val size = file.length()
        require(size in 1L..MAX_BYTES.toLong() && file.isFile)
        val data = ByteArray(size.toInt())
        DataInputStream(file.inputStream()).use {
            it.readFully(data)
            require(it.read() == -1)
        }
        val root = Json.parseToJsonElement(data.decodeToString()).jsonObject
        val header = root.getValue("profile").jsonObject
        require(header.getValue("version").jsonPrimitive.int == VERSION)
        val fingerprint = header.getValue("fingerprint").jsonPrimitive.content
        require(fingerprint.isNotBlank() && fingerprint.length <= 128)
        val active = header.mappings("active")
        val previous = header.mappings("previous")
        val progress = mutableMapOf<VehicleCandidate, List<VehicleProfilePoint>>()
        val encrypted = root["evidence"]
        if (encrypted == null) {
            require(root.getValue("metadataChecksum").jsonPrimitive.content == checksum(header))
        } else {
            require("metadataChecksum" !in root)
            val evidence = Base64.getDecoder().decode(encrypted.jsonPrimitive.content)
            val cipher = Cipher.getInstance(CIPHER)
            cipher.init(Cipher.DECRYPT_MODE, requireNotNull(keyProvider()), GCMParameterSpec(128, evidence, 0, IV_BYTES))
            cipher.updateAAD(header.toString().toByteArray())
            val plain = cipher.doFinal(evidence, IV_BYTES, evidence.size - IV_BYTES)
            val pending = Json.parseToJsonElement(plain.decodeToString()).jsonArray
            require(pending.size <= VehicleProfiles.MAX_PROGRESS)
            pending.forEach { entry ->
                val candidate = entry.jsonObject.getValue("candidate").candidate()
                val points = entry.jsonObject.getValue("points").jsonArray.map { point ->
                    VehicleProfilePoint(
                        point.jsonObject.getValue("sample").jsonPrimitive.double,
                        point.jsonObject.getValue("reference").jsonPrimitive.double,
                    )
                }
                require(VehicleProfiles.validPoints(candidate, points))
                require(progress.put(candidate, points) == null)
            }
        }
        VehicleProfileState(fingerprint, active, previous, progress)
    } catch (_: Exception) {
        // 文件损坏、Keystore 不可用或版本未知时，不使用任何未通过校验的映射。
        null
    }

    private fun JsonObject.mappings(name: String): Map<String, VehicleCandidate> {
        val list = getValue(name).jsonArray.map { it.candidate() }
        return list.associateBy { it.field }.also { require(it.size == list.size) }
    }

    private fun checksum(header: JsonObject): String = CRC32().run {
        update(header.toString().toByteArray())
        value.toString(16)
    }

    private fun VehicleCandidate.toJson() = buildJsonObject {
        put("id", id)
        put("name", name)
        put("field", field)
        put("scale", scale)
    }

    private fun JsonElement.candidate() = VehicleCandidate(
        id = jsonObject.getValue("id").jsonPrimitive.int,
        name = jsonObject.getValue("name").jsonPrimitive.content,
        field = jsonObject.getValue("field").jsonPrimitive.content,
        scale = jsonObject.getValue("scale").jsonPrimitive.double,
    ).also { require(VehicleProfiles.validCandidate(it)) }

    companion object {
        private const val VERSION = 1
        private const val MAX_BYTES = 32 * 1024
        private const val IV_BYTES = 12
        private const val CIPHER = "AES/GCM/NoPadding"
        private const val ALIAS = "vian.vehicle.profiles.v1"

        @Synchronized
        fun androidKey(): SecretKey {
            val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            val purposes = KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            generator.init(
                KeyGenParameterSpec.Builder(ALIAS, purposes)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
            return generator.generateKey()
        }
    }
}
