package com.vian.agent.core.control

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Pure-Kotlin domain models for Vian Car Control & Skydive Perception/Execution.
 */
data class UiBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    val width: Int get() = (right - left).coerceAtLeast(0)
    val height: Int get() = (bottom - top).coerceAtLeast(0)
    val centerX: Int get() = left + width / 2
    val centerY: Int get() = top + height / 2
    val isEmpty: Boolean get() = width <= 0 || height <= 0
    val area: Long get() = width.toLong() * height.toLong()

    fun contains(other: UiBounds): Boolean =
        !isEmpty && !other.isEmpty &&
            other.left >= left &&
            other.top >= top &&
            other.right <= right &&
            other.bottom <= bottom

    fun toJson(): JsonObject = buildJsonObject {
        put("left", left)
        put("top", top)
        put("right", right)
        put("bottom", bottom)
        put("cx", centerX)
        put("cy", centerY)
    }

    override fun toString(): String = "[$left,$top][$right,$bottom]"
}

data class UiTreeNode(
    val id: Int,
    val className: String,
    val packageName: String,
    val text: String,
    val contentDesc: String,
    val resourceId: String,
    val bounds: UiBounds,
    val clickable: Boolean,
    val editable: Boolean,
    val scrollable: Boolean,
    val checkable: Boolean,
    val checked: Boolean,
    val enabled: Boolean,
    val focused: Boolean,
) {
    val shortClassName: String
        get() = className.substringAfterLast('.').ifBlank { "View" }

    val shortResourceId: String
        get() = resourceId.substringAfterLast('/').ifBlank { resourceId }

    val displayLabel: String
        get() = when {
            text.isNotBlank() -> text
            contentDesc.isNotBlank() -> contentDesc
            else -> shortResourceId
        }

    val isInteractive: Boolean
        get() = clickable || editable || scrollable || checkable

    fun toJson(): JsonObject = buildJsonObject {
        put("id", id)
        put("cls", shortClassName)
        if (packageName.isNotBlank()) put("pkg", packageName)
        if (text.isNotBlank()) put("text", text)
        if (contentDesc.isNotBlank()) put("desc", contentDesc)
        if (shortResourceId.isNotBlank()) put("resId", shortResourceId)
        put("bounds", bounds.toJson())
        if (clickable) put("click", true)
        if (editable) put("edit", true)
        if (scrollable) put("scroll", true)
        if (checkable) put("check", true)
        if (checked) put("checked", true)
        if (!enabled) put("enabled", false)
        if (focused) put("focus", true)
    }
}

enum class UiTreeSource {
    ACCESSIBILITY,
    UIAUTOMATOR_ADB,
    NONE,
}

data class UiTreeSnapshot(
    val topPackage: String,
    val topActivity: String,
    val displayWidth: Int,
    val displayHeight: Int,
    val nodes: List<UiTreeNode>,
    val source: UiTreeSource,
    val timestampMs: Long,
    val signature: String,
) {
    fun findNode(id: Int): UiTreeNode? = nodes.firstOrNull { it.id == id }

    fun toCompactLlmText(maxNodes: Int = 80): String =
        UiTreeParser.formatForLlm(this, maxNodes)

    fun toJson(maxNodes: Int = 80): JsonObject = buildJsonObject {
        put("topPackage", topPackage)
        if (topActivity.isNotBlank()) put("topActivity", topActivity)
        put("displayWidth", displayWidth)
        put("displayHeight", displayHeight)
        put("source", source.name)
        put("timestampMs", timestampMs)
        put("signature", signature)
        put("nodeCount", nodes.size)
        val arr: JsonArray = buildJsonArray {
            nodes.take(maxNodes).forEach { add(it.toJson()) }
        }
        put("nodes", arr)
    }
}

enum class MediaCommand {
    PLAY_PAUSE,
    PLAY,
    PAUSE,
    NEXT,
    PREVIOUS,
    MUTE,
    VOLUME_UP,
    VOLUME_DOWN,
    VOLUME_SET,
}

sealed interface ControlAction {
    data class Tap(
        val x: Int,
        val y: Int,
        val label: String = "",
    ) : ControlAction

    data class TapElement(
        val elementId: Int,
        val label: String = "",
    ) : ControlAction

    data class LongPress(
        val x: Int,
        val y: Int,
        val durationMs: Long = 700L,
        val label: String = "",
    ) : ControlAction

    data class Swipe(
        val x1: Int,
        val y1: Int,
        val x2: Int,
        val y2: Int,
        val durationMs: Long = 350L,
        val label: String = "",
    ) : ControlAction

    data class InputText(
        val text: String,
        val elementId: Int? = null,
        val clearExisting: Boolean = false,
        val submit: Boolean = false,
    ) : ControlAction

    data class KeyEvent(
        val keyNameOrCode: String,
    ) : ControlAction

    data class LaunchApp(
        val queryOrPackage: String,
        val activity: String? = null,
    ) : ControlAction

    data class OpenUri(
        val uri: String,
        val packageName: String? = null,
    ) : ControlAction

    data class MediaControl(
        val command: MediaCommand,
        val volumeLevel: Int? = null,
    ) : ControlAction

    data class Wait(
        val durationMs: Long = 600L,
    ) : ControlAction
}

data class ControlActionResult(
    val success: Boolean,
    val summary: String,
    val via: String = "",
    val error: String? = null,
    val executedX: Int? = null,
    val executedY: Int? = null,
)

enum class ControlBackendMode {
    ADB_AND_ACCESSIBILITY,
    ADB_ONLY,
    ACCESSIBILITY_ONLY,
    UNAVAILABLE,
}

data class ControlBackendStatus(
    val mode: ControlBackendMode,
    val adbConnected: Boolean,
    val adbHost: String = LocalAdbClient.DEFAULT_HOST,
    val adbPort: Int = LocalAdbClient.DEFAULT_PORT,
    val adbAuthMode: AdbAuthMode = AdbAuthMode.NO_AUTH,
    val adbShellUid: Int? = null,
    val adbBanner: String = "",
    val accessibilityConnected: Boolean = false,
    val imeEnabled: Boolean = false,
    val overlayGranted: Boolean = false,
    val displayWidth: Int = 1920,
    val displayHeight: Int = 1080,
    val detail: String = "",
) {
    val isAvailable: Boolean
        get() = mode != ControlBackendMode.UNAVAILABLE

    val label: String
        get() = when (mode) {
            ControlBackendMode.ADB_AND_ACCESSIBILITY -> "Local ADB + Accessibility"
            ControlBackendMode.ADB_ONLY -> "Local ADB"
            ControlBackendMode.ACCESSIBILITY_ONLY -> "Accessibility"
            ControlBackendMode.UNAVAILABLE -> "Unavailable"
        }
}

data class CapturedScreen(
    val jpegBytes: ByteArray,
    val width: Int,
    val height: Int,
    val isLikelyBlack: Boolean,
    val somAnnotated: Boolean,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CapturedScreen) return false
        return jpegBytes.contentEquals(other.jpegBytes) &&
            width == other.width &&
            height == other.height &&
            isLikelyBlack == other.isLikelyBlack &&
            somAnnotated == other.somAnnotated
    }

    override fun hashCode(): Int {
        var result = jpegBytes.contentHashCode()
        result = 31 * result + width
        result = 31 * result + height
        result = 31 * result + isLikelyBlack.hashCode()
        result = 31 * result + somAnnotated.hashCode()
        return result
    }
}

data class ScreenInspection(
    val snapshot: UiTreeSnapshot,
    val screenshot: CapturedScreen? = null,
    val backendMode: ControlBackendMode = ControlBackendMode.UNAVAILABLE,
)

data class BootstrapResult(
    val adbConnected: Boolean,
    val overlayGranted: Boolean,
    val accessibilityBootstrapped: Boolean,
    val accessibilityConnected: Boolean,
    val imeEnabled: Boolean,
    val messages: List<String> = emptyList(),
)

data class InstalledAppInfo(
    val packageName: String,
    val label: String,
    val launchActivity: String? = null,
)
