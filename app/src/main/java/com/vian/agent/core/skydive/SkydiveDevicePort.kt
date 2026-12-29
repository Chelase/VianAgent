package com.vian.agent.core.skydive

/**
 * 车机屏幕元素矩形区域（物理像素坐标）。
 * 纯 Kotlin 值对象，不依赖 `android.graphics.Rect`。
 */
data class SkydiveBounds(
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
}

/** 剪枝后的语义界面节点，供 Skydive 推理与元素定位使用。 */
data class SkydiveNode(
    val id: Int,
    val className: String = "",
    val packageName: String = "",
    val text: String = "",
    val contentDesc: String = "",
    val resourceId: String = "",
    val bounds: SkydiveBounds,
    val clickable: Boolean = false,
    val editable: Boolean = false,
    val scrollable: Boolean = false,
    val checkable: Boolean = false,
    val checked: Boolean = false,
    val enabled: Boolean = true,
    val focused: Boolean = false,
) {
    val shortClassName: String
        get() = className.substringAfterLast('.').ifBlank { "View" }

    val shortResourceId: String
        get() = resourceId.substringAfterLast('/').substringAfterLast(':')

    val label: String
        get() = text.trim().ifBlank {
            contentDesc.trim().ifBlank {
                shortResourceId.ifBlank { shortClassName }
            }
        }

    val isInteractive: Boolean
        get() = clickable || editable || scrollable || checkable
}

/** 视觉兜底截图载荷（通常已缩放为 <=1024px 的 JPEG，可选叠加 SoM 编号框）。 */
data class SkydiveScreenshot(
    val jpegBase64: String,
    val width: Int,
    val height: Int,
    val mimeType: String = "image/jpeg",
    val isLikelyBlack: Boolean = false,
    val somAnnotated: Boolean = false,
) {
    val isUsable: Boolean get() = !isLikelyBlack && jpegBase64.isNotBlank()
}

/** 单次屏幕观测快照（Layer-1 语义树 + 可选 Layer-2 视觉截图）。 */
data class SkydiveScreenState(
    val topPackage: String,
    val topActivity: String = "",
    val displayWidth: Int = DEFAULT_DISPLAY_WIDTH,
    val displayHeight: Int = DEFAULT_DISPLAY_HEIGHT,
    val safeViewport: SkydiveBounds? = null,
    val nodes: List<SkydiveNode> = emptyList(),
    val source: String = "unknown",
    val timestampMs: Long = 0L,
    val signature: String = "",
    val screenshot: SkydiveScreenshot? = null,
) {
    fun findNode(id: Int): SkydiveNode? = nodes.firstOrNull { it.id == id }

    /** 可交互或带可见文案的有效节点数量，用于判定界面是否稀疏（触发视觉兜底）。 */
    fun meaningfulNodeCount(): Int = nodes.count { node ->
        !node.bounds.isEmpty && (node.isInteractive || node.text.isNotBlank() || node.contentDesc.isNotBlank())
    }

    /** 稳定的状态指纹，优先使用后端已算好的 [signature]，否则按节点内容计算 64-bit FNV-1a。 */
    fun effectiveSignature(): String {
        if (signature.isNotBlank()) return signature
        var hash = FNV_OFFSET_BASIS
        fun feed(value: String) {
            for (ch in value) {
                hash = hash xor ch.code.toLong()
                hash *= FNV_PRIME
            }
            hash = hash xor '|'.code.toLong()
            hash *= FNV_PRIME
        }
        feed(topPackage)
        feed(topActivity)
        nodes.forEach { n ->
            feed(n.shortClassName)
            feed(n.text)
            feed(n.contentDesc)
            feed(n.shortResourceId)
            feed("${n.bounds.left},${n.bounds.top},${n.bounds.right},${n.bounds.bottom}")
            feed("${n.clickable}:${n.editable}:${n.checked}:${n.focused}")
        }
        return hash.toULong().toString(16)
    }

    companion object {
        const val DEFAULT_DISPLAY_WIDTH = 1920
        const val DEFAULT_DISPLAY_HEIGHT = 1080
        private const val FNV_OFFSET_BASIS = -3750763034362895579L
        private const val FNV_PRIME = 1099511628211L
    }
}

enum class SkydiveMediaCommand(val wire: String) {
    PLAY_PAUSE("play_pause"),
    PLAY("play"),
    PAUSE("pause"),
    NEXT("next"),
    PREVIOUS("previous"),
    MUTE("mute"),
    VOLUME_UP("volume_up"),
    VOLUME_DOWN("volume_down"),
    VOLUME_SET("volume_set"),
    ;

    companion object {
        fun parse(raw: String): SkydiveMediaCommand? = when (raw.trim().lowercase()) {
            "play_pause", "playpause", "toggle" -> PLAY_PAUSE
            "play", "resume" -> PLAY
            "pause", "stop" -> PAUSE
            "next", "skip_next" -> NEXT
            "previous", "prev", "skip_previous" -> PREVIOUS
            "mute", "toggle_mute" -> MUTE
            "volume_up", "vol_up", "louder" -> VOLUME_UP
            "volume_down", "vol_down", "quieter" -> VOLUME_DOWN
            "volume_set", "set_volume" -> VOLUME_SET
            else -> null
        }
    }
}

/** 面向设备执行层的原子动作集合。 */
sealed interface SkydiveDeviceAction {
    data class TapElement(val elementId: Int, val labelHint: String? = null) : SkydiveDeviceAction
    data class Tap(val x: Int, val y: Int, val normalized: Boolean = false) : SkydiveDeviceAction
    data class LongPress(
        val x: Int,
        val y: Int,
        val durationMs: Long = 600L,
        val normalized: Boolean = false,
    ) : SkydiveDeviceAction

    data class Swipe(
        val x1: Int,
        val y1: Int,
        val x2: Int,
        val y2: Int,
        val durationMs: Long = 350L,
        val normalized: Boolean = false,
    ) : SkydiveDeviceAction

    data class InputText(
        val text: String,
        val elementId: Int? = null,
        val clearFirst: Boolean = false,
        val submit: Boolean = false,
    ) : SkydiveDeviceAction

    data class KeyEvent(val key: String) : SkydiveDeviceAction
    data class LaunchApp(val appQuery: String) : SkydiveDeviceAction
    data class OpenUri(val uri: String) : SkydiveDeviceAction
    data class MediaControl(val command: SkydiveMediaCommand, val volume: Int? = null) : SkydiveDeviceAction
    data class Wait(val durationMs: Long = 1_000L) : SkydiveDeviceAction
}

/** 动作执行前的安全裁决结果。 */
sealed interface SkydiveSafetyVerdict {
    data object Allow : SkydiveSafetyVerdict
    data class RequireConfirm(val reason: String, val actionSummary: String = "") : SkydiveSafetyVerdict
    data class Block(val reason: String) : SkydiveSafetyVerdict
}

data class SkydiveExecutionOutcome(
    val success: Boolean,
    val detail: String = "",
    val error: String? = null,
)

data class SkydiveBackendInfo(
    val available: Boolean,
    val modeLabel: String,
    val detail: String = "",
    val adbReady: Boolean = false,
    val accessibilityReady: Boolean = false,
    val overlayReady: Boolean = false,
)

/**
 * Skydive 核心引擎与底层车机控制实现之间的解耦端口。
 *
 * `core/skydive` 不直接依赖 `core/control` 或 `android.*`，由应用装配层把
 * `CarControlBackend` 适配到此端口，便于独立编译与纯 JVM 单测。
 */
interface SkydiveDevicePort {
    suspend fun backendInfo(): SkydiveBackendInfo

    suspend fun inspectScreen(
        includeScreenshot: Boolean = false,
        drawSom: Boolean = false,
    ): SkydiveScreenState

    suspend fun checkSafety(
        action: SkydiveDeviceAction,
        targetNode: SkydiveNode? = null,
        topPackage: String = "",
        isDriveRestricted: Boolean = false,
    ): SkydiveSafetyVerdict

    suspend fun execute(
        action: SkydiveDeviceAction,
        resolvedTarget: SkydiveNode? = null,
    ): SkydiveExecutionOutcome
}
