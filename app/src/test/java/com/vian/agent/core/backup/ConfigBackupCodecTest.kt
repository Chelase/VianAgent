package com.vian.agent.core.backup

import com.vian.agent.core.moss.MossAudioRoutingMode
import com.vian.agent.core.moss.MossLiveConfig
import com.vian.agent.core.moss.MossScenarioPreset
import com.vian.agent.core.tools.ToolPermission
import com.vian.agent.core.tools.mcp.McpServerConfig
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfigBackupCodecTest {

    private fun samplePayload(): VianBackupPayload = VianBackupPayload(
        schemaVersion = ConfigBackupCodec.CURRENT_SCHEMA_VERSION,
        exportedAtEpochMs = 1_767_327_600_000L,
        llmConfig = LlmConfigSnapshot(
            baseUrl = "https://api.example.com/v1",
            model = "gpt-4.1-mini",
            apiKey = "sk-test-llm-secret-123456",
            extraHeaders = mapOf("X-Tenant" to "car-01", "X-Custom" to "vian"),
        ),
        llmProfiles = listOf(
            LlmProfileBackup(
                name = "work",
                baseUrl = "https://work.example.com/v1",
                model = "claude-sonnet",
                apiKey = "sk-work-profile-98765",
            ),
            LlmProfileBackup(
                name = "local",
                baseUrl = "http://192.168.1.50:11434/v1",
                model = "qwen3:8b",
                apiKey = "",
            ),
        ),
        activeProfileName = "work",
        mossConfig = MossLiveConfig(
            apiKey = "moss-secret-key-abcdef",
            endpointUrl = "wss://moss.example.com/v1/realtime",
            voicesUrl = "https://moss.example.com/v1/audio/voices",
            voiceId = "voice-001",
            voiceName = "暖暖",
            speed = 1.2f,
            volumeDb = 4.0f,
            scenario = MossScenarioPreset.EAGER,
            idleTimeoutS = 30,
            replyLanguage = "auto",
            aecEnabled = true,
            nsEnabled = false,
            agcEnabled = true,
            audioRouting = MossAudioRoutingMode.VOICE_COMMUNICATION,
            forceCommunicationMode = true,
            captureVoiceRecognition = true,
            personaName = "维安副驾",
            personaPrompt = "自定义车机副驾人设",
            instructions = "简短口语化回复",
            timeZone = "Asia/Shanghai",
        ),
        mcpServers = listOf(
            McpServerConfig(
                id = "home-assistant",
                url = "http://192.168.1.10:8123/mcp",
                token = "mcp-bearer-token-xyz",
                permission = ToolPermission.Auto,
            ),
            McpServerConfig(
                id = "calendar",
                url = "https://mcp.example.com/cal",
                token = null,
                permission = ToolPermission.Ask,
            ),
        ),
        carPlayPreferredPackage = "com.shihab.diplay",
        carPlayCustomPackage = "com.oem.carplay.box",
        carPlayObserveDiPlay = false,
        adbHost = "192.168.208.65",
        adbPort = 5556,
        darkTheme = true,
        browserConfig = BrowserBackupSnapshot(
            preferences = BrowserPreferencesBackup(
                searchEngineId = "baidu",
                desktopMode = true,
                zoomPercent = 115,
                darkWebPages = true,
                blockAppHijack = true,
            ),
            bookmarks = listOf(
                BrowserBookmarkBackup(
                    id = "bm-1",
                    title = "Bilibili",
                    url = "https://www.bilibili.com",
                    createdAt = 1_767_000_000_000L,
                ),
            ),
            quickLinks = listOf(
                BrowserQuickLinkBackup(
                    id = "ql-1",
                    title = "必应",
                    url = "https://cn.bing.com",
                    badge = "必",
                ),
            ),
        ),
    )

    @Test
    fun fullRoundTripPreservesAllConfigsAndSecrets() {
        val original = samplePayload()
        val encoded = ConfigBackupCodec.encode(original, "car-pass-2027", iterations = 10_000)

        // 密文中绝不出现明文密钥或 URL
        val rawText = encoded.toString(Charsets.UTF_8)
        assertFalse(rawText.contains("sk-test-llm-secret-123456"))
        assertFalse(rawText.contains("moss-secret-key-abcdef"))
        assertFalse(rawText.contains("mcp-bearer-token-xyz"))
        assertFalse(rawText.contains("api.example.com"))

        // 同样输入两次加密盐/IV 随机，产出不同密文
        val encodedAgain = ConfigBackupCodec.encode(original, "car-pass-2027", iterations = 10_000)
        assertNotEquals(rawText, encodedAgain.toString(Charsets.UTF_8))

        val decoded = ConfigBackupCodec.decode(encoded, "car-pass-2027")
        assertTrue(decoded is BackupDecodeResult.Success)
        assertEquals(original, (decoded as BackupDecodeResult.Success).payload)
    }

    @Test
    fun wrongPassphraseFailsWithWrongPassphrase() {
        val encoded = ConfigBackupCodec.encode(samplePayload(), "correct-secret", iterations = 10_000)
        val decoded = ConfigBackupCodec.decode(encoded, "wrong-secret")
        assertTrue(decoded is BackupDecodeResult.Failure)
        assertEquals(BackupFailureReason.WRONG_PASSPHRASE, (decoded as BackupDecodeResult.Failure).reason)
    }

    @Test
    fun emptyOrBlankPassphraseRejectedOnEncodeAndDecode() {
        val encoded = ConfigBackupCodec.encode(samplePayload(), "valid-pass", iterations = 10_000)

        val emptyRes = ConfigBackupCodec.decode(encoded, "")
        assertEquals(BackupFailureReason.EMPTY_PASSPHRASE, (emptyRes as BackupDecodeResult.Failure).reason)

        val blankRes = ConfigBackupCodec.decode(encoded, "   ")
        assertEquals(BackupFailureReason.EMPTY_PASSPHRASE, (blankRes as BackupDecodeResult.Failure).reason)

        var threw = false
        try {
            ConfigBackupCodec.encode(samplePayload(), "   ", iterations = 10_000)
        } catch (_: IllegalArgumentException) {
            threw = true
        }
        assertTrue(threw)
    }

    @Test
    fun tamperedCiphertextAndEnvelopeMetadataFailAuthentication() {
        val encoded = ConfigBackupCodec.encode(samplePayload(), "pass1234", iterations = 10_000)
        val root = Json.parseToJsonElement(encoded.toString(Charsets.UTF_8)).jsonObject

        // 1. 篡改 ct 中的某个字符
        val origCt = root.getValue("ct").toString().trim('"')
        val flippedChar = if (origCt[4] == 'A') 'B' else 'A'
        val badCt = origCt.substring(0, 4) + flippedChar + origCt.substring(5)
        val tamperedCtEnvelope = buildJsonObject {
            root.forEach { (k, v) -> if (k == "ct") put(k, badCt) else put(k, v) }
        }.toString().toByteArray(Charsets.UTF_8)

        val ctResult = ConfigBackupCodec.decode(tamperedCtEnvelope, "pass1234")
        assertTrue(ctResult is BackupDecodeResult.Failure)
        assertEquals(BackupFailureReason.WRONG_PASSPHRASE, (ctResult as BackupDecodeResult.Failure).reason)

        // 2. 篡改 iter（AAD 保护）
        val tamperedIterEnvelope = buildJsonObject {
            root.forEach { (k, v) -> if (k == "iter") put(k, 10_001) else put(k, v) }
        }.toString().toByteArray(Charsets.UTF_8)

        val iterResult = ConfigBackupCodec.decode(tamperedIterEnvelope, "pass1234")
        assertTrue(iterResult is BackupDecodeResult.Failure)
        assertEquals(BackupFailureReason.WRONG_PASSPHRASE, (iterResult as BackupDecodeResult.Failure).reason)
    }

    @Test
    fun corruptFilesAndUnsupportedVersionsReturnSpecificFailures() {
        val garbage = ConfigBackupCodec.decode("not json at all".toByteArray(), "pass")
        assertEquals(BackupFailureReason.CORRUPT_FILE, (garbage as BackupDecodeResult.Failure).reason)

        val wrongFormat = """{"format":"other","v":1}""".toByteArray()
        val fmtRes = ConfigBackupCodec.decode(wrongFormat, "pass")
        assertEquals(BackupFailureReason.CORRUPT_FILE, (fmtRes as BackupDecodeResult.Failure).reason)

        val futureEnvelope = """{"format":"vian-backup","v":99,"kdf":"pbkdf2-sha256","iter":10000,"salt":"AA==","iv":"AA==","ct":"AA=="}"""
            .toByteArray()
        val verRes = ConfigBackupCodec.decode(futureEnvelope, "pass")
        assertEquals(BackupFailureReason.UNSUPPORTED_VERSION, (verRes as BackupDecodeResult.Failure).reason)
    }

    @Test
    fun unknownFieldsInPayloadAreIgnoredForwardCompatibly() {
        val baseJson = Json.parseToJsonElement(ConfigBackupCodec.encodePayloadJson(samplePayload())).jsonObject
        val extendedJson = buildJsonObject {
            baseJson.forEach { (k, v) -> put(k, v) }
            put("futureFeatureFlag", true)
            put("futureNested", JsonObject(emptyMap()))
        }.toString()

        val encrypted = ConfigBackupCodec.encryptRawJson(
            extendedJson.toByteArray(Charsets.UTF_8),
            passphrase = "forward-compat-pass",
            iterations = 10_000,
        )
        val decoded = ConfigBackupCodec.decode(encrypted, "forward-compat-pass")
        assertTrue(decoded is BackupDecodeResult.Success)
        assertEquals(samplePayload(), (decoded as BackupDecodeResult.Success).payload)
    }

    @Test
    fun payloadToStringNeverLeaksSecrets() {
        val payload = samplePayload()
        val text = payload.toString() + payload.llmConfig.toString() + payload.llmProfiles.toString()
        assertFalse(text.contains("sk-test-llm-secret-123456"))
        assertFalse(text.contains("sk-work-profile-98765"))
        assertFalse(text.contains("moss-secret-key-abcdef"))
        assertFalse(text.contains("mcp-bearer-token-xyz"))
    }
}
