package com.vian.agent.core.backup

import com.vian.agent.core.moss.MossAudioRoutingMode
import com.vian.agent.core.moss.MossLiveConfig
import com.vian.agent.core.moss.MossScenarioPreset
import com.vian.agent.core.tools.mcp.McpServerConfig
import com.vian.agent.core.tools.mcp.McpServerConfigCodec
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/** LLM 当前生效配置快照；`toString()` 严格隐去密钥与请求头明文。 */
data class LlmConfigSnapshot(
    val baseUrl: String,
    val model: String,
    val apiKey: String = "",
    val extraHeaders: Map<String, String> = emptyMap(),
) {
    override fun toString(): String {
        val masked = if (apiKey.isBlank()) "empty" else "set(len=${apiKey.length})"
        return "LlmConfigSnapshot(baseUrl=$baseUrl, model=$model, apiKey=$masked, headers=${extraHeaders.size})"
    }
}

/** LLM 备选档案备份项；`toString()` 严格隐去密钥明文。 */
data class LlmProfileBackup(
    val name: String,
    val baseUrl: String,
    val model: String,
    val apiKey: String = "",
) {
    override fun toString(): String {
        val masked = if (apiKey.isBlank()) "empty" else "set(len=${apiKey.length})"
        return "LlmProfileBackup(name=$name, baseUrl=$baseUrl, model=$model, apiKey=$masked)"
    }
}

/** 浏览器偏好备份项（纯 Kotlin，不依赖 Android）。 */
data class BrowserPreferencesBackup(
    val searchEngineId: String,
    val desktopMode: Boolean = true,
    val zoomPercent: Int = 100,
    val darkWebPages: Boolean = false,
    val blockAppHijack: Boolean = true,
)

/** 浏览器书签备份项。 */
data class BrowserBookmarkBackup(
    val id: String,
    val title: String,
    val url: String,
    val createdAt: Long = 0L,
)

/** 浏览器起始页快捷方式备份项。 */
data class BrowserQuickLinkBackup(
    val id: String,
    val title: String,
    val url: String,
    val badge: String,
)

/** 浏览器非敏感配置备份（偏好、书签与快捷方式；不含 Cookie、历史或登录态）。 */
data class BrowserBackupSnapshot(
    val preferences: BrowserPreferencesBackup? = null,
    val bookmarks: List<BrowserBookmarkBackup> = emptyList(),
    val quickLinks: List<BrowserQuickLinkBackup> = emptyList(),
)

/**
 * 口令加密本地备份载荷（明文仅存于加密前的短暂内存中，绝不落地或打印日志）。
 */
data class VianBackupPayload(
    val schemaVersion: Int = ConfigBackupCodec.CURRENT_SCHEMA_VERSION,
    val exportedAtEpochMs: Long = System.currentTimeMillis(),
    val llmConfig: LlmConfigSnapshot? = null,
    val llmProfiles: List<LlmProfileBackup> = emptyList(),
    val activeProfileName: String? = null,
    val mossConfig: MossLiveConfig? = null,
    val mcpServers: List<McpServerConfig> = emptyList(),
    val carPlayPreferredPackage: String? = null,
    val carPlayCustomPackage: String? = null,
    val carPlayObserveDiPlay: Boolean? = null,
    val adbHost: String? = null,
    val adbPort: Int? = null,
    val darkTheme: Boolean? = null,
    val browserConfig: BrowserBackupSnapshot? = null,
) {
    override fun toString(): String =
        "VianBackupPayload(v=$schemaVersion, exportedAt=$exportedAtEpochMs, " +
            "llm=${llmConfig != null}, profiles=${llmProfiles.size}, moss=${mossConfig != null}, " +
            "mcp=${mcpServers.size}, carPlay=${carPlayPreferredPackage ?: carPlayCustomPackage ?: "-"}, " +
            "adb=${adbHost ?: "-"}:${adbPort ?: -1}, darkTheme=$darkTheme, " +
            "browserBookmarks=${browserConfig?.bookmarks?.size ?: 0})"
}

enum class BackupFailureReason {
    EMPTY_PASSPHRASE,
    WRONG_PASSPHRASE,
    CORRUPT_FILE,
    UNSUPPORTED_VERSION,
}

sealed interface BackupDecodeResult {
    data class Success(val payload: VianBackupPayload) : BackupDecodeResult
    data class Failure(
        val reason: BackupFailureReason,
        val detail: String = "",
    ) : BackupDecodeResult
}

/**
 * Vian 口令加密配置备份编解码器（纯 Kotlin + JDK 加密 API，无 Android 依赖，可 JVM 完整单测）。
 *
 * - 密钥派生：`PBKDF2WithHmacSHA256`（默认 120,000 次迭代，16 字节随机盐，256 位 AES 密钥）
 * - 对称加密：`AES/GCM/NoPadding`（12 字节随机 IV，128 位认证标签，AAD 绑定封包头防篡改）
 * - 封包格式：UTF-8 JSON `{"format":"vian-backup","v":1,"kdf":"pbkdf2-sha256","iter":120000,"salt":"...","iv":"...","ct":"..."}`
 * - 前向兼容：解析明文载荷时忽略未知字段，但拒绝高于当前支持的封包/载荷版本。
 */
object ConfigBackupCodec {

    const val FORMAT = "vian-backup"
    const val ENVELOPE_VERSION = 1
    const val CURRENT_SCHEMA_VERSION = 1
    const val KDF_NAME = "pbkdf2-sha256"
    const val DEFAULT_ITERATIONS = 120_000
    const val MIN_ITERATIONS = 10_000
    const val MAX_ITERATIONS = 1_000_000

    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val KEY_BITS = 256
    private const val GCM_TAG_BITS = 128
    private const val CIPHER_TRANSFORMATION = "AES/GCM/NoPadding"
    private const val PBKDF2_ALGORITHM = "PBKDF2WithHmacSHA256"

    private val secureRandom = SecureRandom()

    /**
     * 使用用户口令将配置载荷加密为 `.vianbackup` UTF-8 JSON 字节数组。
     *
     * @throws IllegalArgumentException 口令为空白或迭代次数不在安全区间时抛出。
     */
    fun encode(
        payload: VianBackupPayload,
        passphrase: String,
        iterations: Int = DEFAULT_ITERATIONS,
    ): ByteArray {
        require(passphrase.isNotBlank()) { "备份口令不能为空" }
        require(iterations in MIN_ITERATIONS..MAX_ITERATIONS) {
            "KDF 迭代次数超出允许范围 ($MIN_ITERATIONS..$MAX_ITERATIONS)"
        }
        val plaintext = encodePayloadJson(payload).toByteArray(Charsets.UTF_8)
        return encryptRawJson(plaintext, passphrase, iterations)
    }

    internal fun encryptRawJson(
        plaintextUtf8: ByteArray,
        passphrase: String,
        iterations: Int = DEFAULT_ITERATIONS,
    ): ByteArray {
        val salt = ByteArray(SALT_BYTES).also { secureRandom.nextBytes(it) }
        val iv = ByteArray(IV_BYTES).also { secureRandom.nextBytes(it) }
        val keyBytes = deriveKey(passphrase, salt, iterations)
        val ciphertext = try {
            val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
            cipher.init(
                Cipher.ENCRYPT_MODE,
                SecretKeySpec(keyBytes, "AES"),
                GCMParameterSpec(GCM_TAG_BITS, iv),
            )
            cipher.updateAAD(envelopeAad(ENVELOPE_VERSION, KDF_NAME, iterations))
            cipher.doFinal(plaintextUtf8)
        } finally {
            keyBytes.fill(0)
        }

        val b64 = Base64.getEncoder()
        val envelope = buildJsonObject {
            put("format", FORMAT)
            put("v", ENVELOPE_VERSION)
            put("kdf", KDF_NAME)
            put("iter", iterations)
            put("salt", b64.encodeToString(salt))
            put("iv", b64.encodeToString(iv))
            put("ct", b64.encodeToString(ciphertext))
        }
        return envelope.toString().toByteArray(Charsets.UTF_8)
    }

    /**
     * 校验并解密 `.vianbackup` 字节数组，绝不抛出未捕获异常。
     */
    fun decode(bytes: ByteArray, passphrase: String): BackupDecodeResult {
        if (passphrase.isBlank()) {
            return BackupDecodeResult.Failure(BackupFailureReason.EMPTY_PASSPHRASE, "口令不能为空")
        }
        if (bytes.isEmpty()) {
            return BackupDecodeResult.Failure(BackupFailureReason.CORRUPT_FILE, "备份文件为空")
        }

        val envelope = runCatching {
            Json.parseToJsonElement(bytes.toString(Charsets.UTF_8)) as? JsonObject
        }.getOrNull() ?: return BackupDecodeResult.Failure(
            BackupFailureReason.CORRUPT_FILE,
            "不是有效的 Vian 备份文件",
        )

        if (envelope.str("format") != FORMAT) {
            return BackupDecodeResult.Failure(BackupFailureReason.CORRUPT_FILE, "文件格式标识不匹配")
        }

        val version = envelope.int("v")
            ?: return BackupDecodeResult.Failure(BackupFailureReason.CORRUPT_FILE, "缺少封包版本号")
        if (version < 1 || version > ENVELOPE_VERSION) {
            return BackupDecodeResult.Failure(
                BackupFailureReason.UNSUPPORTED_VERSION,
                "不支持的备份封包版本：$version",
            )
        }

        val kdf = envelope.str("kdf")
        if (kdf != KDF_NAME) {
            return BackupDecodeResult.Failure(
                BackupFailureReason.UNSUPPORTED_VERSION,
                "不支持的密钥派生算法：${kdf ?: "-"}",
            )
        }

        val iterations = envelope.int("iter")
            ?: return BackupDecodeResult.Failure(BackupFailureReason.CORRUPT_FILE, "缺少 KDF 迭代次数")
        if (iterations !in MIN_ITERATIONS..MAX_ITERATIONS) {
            return BackupDecodeResult.Failure(BackupFailureReason.CORRUPT_FILE, "KDF 迭代次数非法")
        }

        val salt = decodeBase64(envelope.str("salt"))
        val iv = decodeBase64(envelope.str("iv"))
        val ct = decodeBase64(envelope.str("ct"))
        if (salt == null || salt.size != SALT_BYTES ||
            iv == null || iv.size != IV_BYTES ||
            ct == null || ct.size < GCM_TAG_BITS / 8
        ) {
            return BackupDecodeResult.Failure(BackupFailureReason.CORRUPT_FILE, "密文或加密参数损坏")
        }

        val keyBytes = deriveKey(passphrase, salt, iterations)
        val plainBytes = try {
            val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                SecretKeySpec(keyBytes, "AES"),
                GCMParameterSpec(GCM_TAG_BITS, iv),
            )
            cipher.updateAAD(envelopeAad(version, kdf, iterations))
            cipher.doFinal(ct)
        } catch (_: AEADBadTagException) {
            return BackupDecodeResult.Failure(
                BackupFailureReason.WRONG_PASSPHRASE,
                "口令错误或备份内容已被篡改",
            )
        } catch (error: Throwable) {
            return BackupDecodeResult.Failure(
                BackupFailureReason.CORRUPT_FILE,
                "解密失败：${error.javaClass.simpleName}",
            )
        } finally {
            keyBytes.fill(0)
        }

        return decodePayloadJson(plainBytes.toString(Charsets.UTF_8))
    }

    internal fun encodePayloadJson(payload: VianBackupPayload): String = buildJsonObject {
        put("schemaVersion", payload.schemaVersion)
        put("exportedAtEpochMs", payload.exportedAtEpochMs)
        payload.llmConfig?.let { llm ->
            put(
                "llmConfig",
                buildJsonObject {
                    put("baseUrl", llm.baseUrl)
                    put("model", llm.model)
                    put("apiKey", llm.apiKey)
                    if (llm.extraHeaders.isNotEmpty()) {
                        put(
                            "extraHeaders",
                            buildJsonObject {
                                llm.extraHeaders.forEach { (k, v) -> put(k, v) }
                            },
                        )
                    }
                },
            )
        }
        if (payload.llmProfiles.isNotEmpty()) {
            put(
                "llmProfiles",
                buildJsonArray {
                    payload.llmProfiles.forEach { p ->
                        add(
                            buildJsonObject {
                                put("name", p.name)
                                put("baseUrl", p.baseUrl)
                                put("model", p.model)
                                put("apiKey", p.apiKey)
                            },
                        )
                    }
                },
            )
        }
        payload.activeProfileName?.let { put("activeProfileName", it) }
        payload.mossConfig?.let { moss ->
            put("mossConfig", encodeMossConfig(moss))
        }
        if (payload.mcpServers.isNotEmpty()) {
            val encodedMcp = McpServerConfigCodec.encode(payload.mcpServers)
            put("mcpServers", Json.parseToJsonElement(encodedMcp))
        }
        payload.carPlayPreferredPackage?.let { put("carPlayPreferredPackage", it) }
        payload.carPlayCustomPackage?.let { put("carPlayCustomPackage", it) }
        payload.carPlayObserveDiPlay?.let { put("carPlayObserveDiPlay", it) }
        payload.adbHost?.let { put("adbHost", it) }
        payload.adbPort?.let { put("adbPort", it) }
        payload.darkTheme?.let { put("darkTheme", it) }
        payload.browserConfig?.let { browser ->
            put("browserConfig", encodeBrowserBackup(browser))
        }
    }.toString()

    internal fun decodePayloadJson(raw: String): BackupDecodeResult {
        val root = runCatching { Json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
            ?: return BackupDecodeResult.Failure(BackupFailureReason.CORRUPT_FILE, "明文配置 JSON 损坏")

        val schemaVersion = root.int("schemaVersion")
            ?: return BackupDecodeResult.Failure(BackupFailureReason.CORRUPT_FILE, "缺少配置版本号")
        if (schemaVersion < 1 || schemaVersion > CURRENT_SCHEMA_VERSION) {
            return BackupDecodeResult.Failure(
                BackupFailureReason.UNSUPPORTED_VERSION,
                "不支持的配置版本号：$schemaVersion",
            )
        }

        val exportedAt = root.long("exportedAtEpochMs") ?: 0L
        val llmConfig = (root["llmConfig"] as? JsonObject)?.let { obj ->
            val baseUrl = obj.str("baseUrl")
            val model = obj.str("model")
            if (baseUrl != null && model != null) {
                val headers = (obj["extraHeaders"] as? JsonObject)?.entries?.mapNotNull { (k, v) ->
                    (v as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull?.let { k to it }
                }?.toMap().orEmpty()
                LlmConfigSnapshot(
                    baseUrl = baseUrl,
                    model = model,
                    apiKey = obj.str("apiKey").orEmpty(),
                    extraHeaders = headers,
                )
            } else {
                null
            }
        }

        val llmProfiles = (root["llmProfiles"] as? JsonArray)?.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val name = obj.str("name")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            LlmProfileBackup(
                name = name,
                baseUrl = obj.str("baseUrl").orEmpty(),
                model = obj.str("model").orEmpty(),
                apiKey = obj.str("apiKey").orEmpty(),
            )
        }.orEmpty()

        val activeProfileName = root.str("activeProfileName")?.takeIf { it.isNotBlank() }
        val mossConfig = (root["mossConfig"] as? JsonObject)?.let(::decodeMossConfig)
        val mcpServers = (root["mcpServers"] as? JsonArray)?.let { arr ->
            McpServerConfigCodec.decode(arr.toString())
        }.orEmpty()

        val payload = VianBackupPayload(
            schemaVersion = schemaVersion,
            exportedAtEpochMs = exportedAt,
            llmConfig = llmConfig,
            llmProfiles = llmProfiles,
            activeProfileName = activeProfileName,
            mossConfig = mossConfig,
            mcpServers = mcpServers,
            carPlayPreferredPackage = root.str("carPlayPreferredPackage")?.takeIf { it.isNotBlank() },
            carPlayCustomPackage = root.str("carPlayCustomPackage"),
            carPlayObserveDiPlay = root.bool("carPlayObserveDiPlay"),
            adbHost = root.str("adbHost")?.takeIf { it.isNotBlank() },
            adbPort = root.int("adbPort")?.takeIf { it in 1..65535 },
            darkTheme = root.bool("darkTheme"),
            browserConfig = (root["browserConfig"] as? JsonObject)?.let(::decodeBrowserBackup),
        )
        return BackupDecodeResult.Success(payload)
    }

    private fun encodeBrowserBackup(snapshot: BrowserBackupSnapshot): JsonObject = buildJsonObject {
        snapshot.preferences?.let { prefs ->
            put(
                "preferences",
                buildJsonObject {
                    put("searchEngineId", prefs.searchEngineId)
                    put("desktopMode", prefs.desktopMode)
                    put("zoomPercent", prefs.zoomPercent)
                    put("darkWebPages", prefs.darkWebPages)
                    put("blockAppHijack", prefs.blockAppHijack)
                },
            )
        }
        put(
            "bookmarks",
            buildJsonArray {
                snapshot.bookmarks.forEach { b ->
                    add(
                        buildJsonObject {
                            put("id", b.id)
                            put("title", b.title)
                            put("url", b.url)
                            put("createdAt", b.createdAt)
                        },
                    )
                }
            },
        )
        put(
            "quickLinks",
            buildJsonArray {
                snapshot.quickLinks.forEach { q ->
                    add(
                        buildJsonObject {
                            put("id", q.id)
                            put("title", q.title)
                            put("url", q.url)
                            put("badge", q.badge)
                        },
                    )
                }
            },
        )
    }

    private fun decodeBrowserBackup(obj: JsonObject): BrowserBackupSnapshot {
        val prefs = (obj["preferences"] as? JsonObject)?.let { p ->
            val engine = p.str("searchEngineId") ?: return@let null
            BrowserPreferencesBackup(
                searchEngineId = engine,
                desktopMode = p.bool("desktopMode") ?: true,
                zoomPercent = (p.int("zoomPercent") ?: 100).coerceIn(50, 200),
                darkWebPages = p.bool("darkWebPages") ?: false,
                blockAppHijack = p.bool("blockAppHijack") ?: true,
            )
        }
        val bookmarks = (obj["bookmarks"] as? JsonArray)?.mapNotNull { elem ->
            val item = elem as? JsonObject ?: return@mapNotNull null
            val id = item.str("id") ?: return@mapNotNull null
            val url = item.str("url") ?: return@mapNotNull null
            BrowserBookmarkBackup(
                id = id,
                title = item.str("title") ?: url,
                url = url,
                createdAt = item.long("createdAt") ?: 0L,
            )
        }.orEmpty()
        val quickLinks = (obj["quickLinks"] as? JsonArray)?.mapNotNull { elem ->
            val item = elem as? JsonObject ?: return@mapNotNull null
            val id = item.str("id") ?: return@mapNotNull null
            val url = item.str("url") ?: return@mapNotNull null
            val title = item.str("title") ?: url
            BrowserQuickLinkBackup(
                id = id,
                title = title,
                url = url,
                badge = item.str("badge") ?: title.firstOrNull()?.toString() ?: "W",
            )
        }.orEmpty()
        return BrowserBackupSnapshot(
            preferences = prefs,
            bookmarks = bookmarks,
            quickLinks = quickLinks,
        )
    }

    private fun encodeMossConfig(config: MossLiveConfig): JsonObject = buildJsonObject {
        put("apiKey", config.apiKey)
        put("endpointUrl", config.endpointUrl)
        put("voicesUrl", config.voicesUrl)
        put("voiceId", config.voiceId)
        put("voiceName", config.voiceName)
        put("speed", config.speed.toDouble())
        put("volumeDb", config.volumeDb.toDouble())
        put("scenario", config.scenario.wireValue)
        put("idleTimeoutS", config.idleTimeoutS)
        put("replyLanguage", config.replyLanguage)
        put("aecEnabled", config.aecEnabled)
        put("nsEnabled", config.nsEnabled)
        put("agcEnabled", config.agcEnabled)
        put("audioRouting", config.audioRouting.name)
        put("forceCommunicationMode", config.forceCommunicationMode)
        put("captureVoiceRecognition", config.captureVoiceRecognition)
        put("personaName", config.personaName)
        put("personaPrompt", config.personaPrompt)
        put("instructions", config.instructions)
        put("timeZone", config.timeZone)
    }

    private fun decodeMossConfig(obj: JsonObject): MossLiveConfig {
        val routing = obj.str("audioRouting")
            ?.let { raw -> MossAudioRoutingMode.entries.firstOrNull { it.name == raw } }
            ?: MossAudioRoutingMode.CAR_ASSISTANT
        return MossLiveConfig(
            apiKey = obj.str("apiKey").orEmpty(),
            endpointUrl = obj.str("endpointUrl")?.takeIf { it.isNotBlank() }
                ?: MossLiveConfig.DEFAULT_ENDPOINT_URL,
            voicesUrl = obj.str("voicesUrl")?.takeIf { it.isNotBlank() }
                ?: MossLiveConfig.DEFAULT_VOICES_URL,
            voiceId = obj.str("voiceId").orEmpty(),
            voiceName = obj.str("voiceName").orEmpty(),
            speed = (obj.double("speed")?.toFloat() ?: 1.0f).coerceIn(0.5f, 1.5f),
            volumeDb = (obj.double("volumeDb")?.toFloat() ?: 0.0f).coerceIn(-20.0f, 16.0f),
            scenario = MossScenarioPreset.fromWire(obj.str("scenario")),
            idleTimeoutS = (obj.int("idleTimeoutS") ?: 0).let { if (it in 5..60) it else 0 },
            replyLanguage = obj.str("replyLanguage")?.takeIf { it.isNotBlank() } ?: "zh",
            aecEnabled = obj.bool("aecEnabled") ?: true,
            nsEnabled = obj.bool("nsEnabled") ?: true,
            agcEnabled = obj.bool("agcEnabled") ?: true,
            audioRouting = routing,
            forceCommunicationMode = obj.bool("forceCommunicationMode") ?: false,
            captureVoiceRecognition = obj.bool("captureVoiceRecognition") ?: false,
            personaName = obj.str("personaName")?.takeIf { it.isNotBlank() }
                ?: MossLiveConfig.DEFAULT_PERSONA_NAME,
            personaPrompt = obj.str("personaPrompt") ?: MossLiveConfig.DEFAULT_PERSONA_PROMPT,
            instructions = obj.str("instructions") ?: MossLiveConfig.DEFAULT_INSTRUCTIONS,
            timeZone = obj.str("timeZone")?.takeIf { it.isNotBlank() }
                ?: MossLiveConfig.DEFAULT_TIME_ZONE,
        )
    }

    private fun deriveKey(passphrase: String, salt: ByteArray, iterations: Int): ByteArray {
        val chars = passphrase.toCharArray()
        val spec = PBEKeySpec(chars, salt, iterations, KEY_BITS)
        return try {
            SecretKeyFactory.getInstance(PBKDF2_ALGORITHM).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
            chars.fill('\u0000')
        }
    }

    private fun envelopeAad(version: Int, kdf: String, iterations: Int): ByteArray =
        "$FORMAT:$version:$kdf:$iterations".toByteArray(Charsets.UTF_8)

    private fun decodeBase64(raw: String?): ByteArray? =
        raw?.let { runCatching { Base64.getDecoder().decode(it) }.getOrNull() }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull

    private fun JsonObject.bool(key: String): Boolean? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.booleanOrNull

    private fun JsonObject.int(key: String): Int? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.intOrNull

    private fun JsonObject.long(key: String): Long? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.longOrNull

    private fun JsonObject.double(key: String): Double? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.doubleOrNull
}
