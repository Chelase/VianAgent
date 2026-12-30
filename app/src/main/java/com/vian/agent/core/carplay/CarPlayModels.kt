package com.vian.agent.core.carplay

/** Read-only hardware or platform capability probe result. */
enum class CapabilitySupport {
    SUPPORTED,
    UNSUPPORTED,
    UNKNOWN,
}

/** Hardware and Android platform capabilities relevant to external CarPlay receivers. */
data class CarPlayCapabilities(
    val usbHost: CapabilitySupport = CapabilitySupport.UNKNOWN,
    val bluetooth: CapabilitySupport = CapabilitySupport.UNKNOWN,
    val wifi: CapabilitySupport = CapabilitySupport.UNKNOWN,
    val wifi5Ghz: CapabilitySupport = CapabilitySupport.UNKNOWN,
    val embedMapSupported: Boolean = false,
)

/** Specification of a known or user-configured external CarPlay receiver app. */
data class CarPlayReceiverSpec(
    val packageName: String,
    val displayName: String,
    val supportsEmbedMap: Boolean = false,
    val knownAliases: List<String> = emptyList(),
)

/** Read-only installation and launchability status of an external receiver app. */
enum class ReceiverInstallState {
    READY,
    DISABLED,
    NOT_INSTALLED,
    LAUNCH_UNAVAILABLE,
}

/** Combined specification and probed runtime status for a CarPlay receiver. */
data class CarPlayReceiverInfo(
    val spec: CarPlayReceiverSpec,
    val state: ReceiverInstallState,
) {
    val isReady: Boolean
        get() = state == ReceiverInstallState.READY

    val isInstalled: Boolean
        get() = state != ReceiverInstallState.NOT_INSTALLED
}

/**
 * Honest connection/session state shown to the user.
 *
 * Strictly distinguishes [APP_LAUNCHED] (Vian launched the external receiver app) from
 * [STREAM_ACTIVE] (a verified active CarPlay stream signal was observed).
 */
enum class CarPlayConnectionState {
    NO_RECEIVER,
    READY,
    APP_LAUNCHED,
    STREAM_ACTIVE,
}

/** Structured outcome of attempting to launch an external CarPlay receiver app. */
sealed interface CarPlayLaunchOutcome {
    data class Launched(
        val packageName: String,
        val displayName: String,
    ) : CarPlayLaunchOutcome

    data class Failed(
        val reason: CarPlayLaunchFailure,
        val detail: String = "",
    ) : CarPlayLaunchOutcome
}

enum class CarPlayLaunchFailure {
    NO_RECEIVER_SELECTED,
    NOT_INSTALLED,
    DISABLED,
    NO_LAUNCH_INTENT,
    DRIVE_RESTRICTED,
    SYSTEM_ERROR,
}

/** Immutable UI-ready CarPlay status snapshot published by `VianLiveHub`. */
data class CarPlayUiSnapshot(
    val capabilities: CarPlayCapabilities = CarPlayCapabilities(),
    val receivers: List<CarPlayReceiverInfo> = emptyList(),
    val preferredPackage: String? = null,
    val activeReceiver: CarPlayReceiverInfo? = null,
    val connectionState: CarPlayConnectionState = CarPlayConnectionState.NO_RECEIVER,
    val streamActiveObserved: Boolean = false,
    val customPackage: String = "",
    val observeDiPlayStatus: Boolean = true,
    val embedMapServiceAvailable: Boolean = false,
)

/** Registry of verified external CarPlay receivers supported by Vian's lightweight integration. */
object KnownCarPlayReceivers {
    const val DIPLAY_EMBED_MAP_ACTION = "com.shihab.diplay.action.EMBED_MAP"

    val DIPLAY = CarPlayReceiverSpec(
        packageName = "com.shihab.diplay",
        displayName = "DiPlay",
        supportsEmbedMap = true,
        knownAliases = listOf("carplay", "car play", "diplay", "苹果互联", "苹果carplay"),
    )

    val DIPLAY_TEST = CarPlayReceiverSpec(
        packageName = "com.shihab.diplay.hudtest",
        displayName = "DiPlay (Test / Phone)",
        supportsEmbedMap = true,
        knownAliases = listOf("diplay test", "diplay phone", "diplay hudtest"),
    )

    val AUTOKIT = CarPlayReceiverSpec(
        packageName = "cn.manstep.phonemirrorBox",
        displayName = "AutoKit / Carlinkit",
        supportsEmbedMap = false,
        knownAliases = listOf("autokit", "carlinkit", "车连易"),
    )

    val ALL: List<CarPlayReceiverSpec> = listOf(DIPLAY, DIPLAY_TEST, AUTOKIT)

    fun findByPackage(packageName: String): CarPlayReceiverSpec? {
        val trimmed = packageName.trim()
        if (trimmed.isEmpty()) return null
        return ALL.firstOrNull { it.packageName == trimmed }
    }
}
