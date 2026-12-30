package com.vian.agent.core.carplay

/**
 * Pure selection, candidate list deduplication, and honest state derivation logic
 * for external CarPlay receivers (zero Android dependencies, JVM-testable).
 */
object CarPlaySelector {

    private val PRIORITY_PACKAGES: List<String> = listOf(
        KnownCarPlayReceivers.DIPLAY.packageName,
        KnownCarPlayReceivers.DIPLAY_TEST.packageName,
        KnownCarPlayReceivers.AUTOKIT.packageName,
    )

    /**
     * Resolves the active receiver given [receivers] and optional user [preferredPackage].
     *
     * - If [preferredPackage] (trimmed, non-blank) matches an entry in [receivers], returns that entry
     *   (even when unavailable, so UI can explain why the chosen receiver cannot be launched).
     * - Otherwise auto-picks the first [CarPlayReceiverInfo.isReady] receiver in priority order:
     *   DiPlay -> DiPlay (Test / Phone) -> AutoKit / Carlinkit -> Custom.
     * - Returns null if no receiver is ready.
     */
    fun resolveActiveReceiver(
        receivers: List<CarPlayReceiverInfo>,
        preferredPackage: String?,
    ): CarPlayReceiverInfo? {
        val preferred = preferredPackage?.trim()?.takeIf { it.isNotEmpty() }
        if (preferred != null) {
            receivers.firstOrNull { it.spec.packageName == preferred }?.let { return it }
        }

        val readyReceivers = receivers.filter { it.isReady }
        if (readyReceivers.isEmpty()) return null

        for (pkg in PRIORITY_PACKAGES) {
            readyReceivers.firstOrNull { it.spec.packageName == pkg }?.let { return it }
        }
        return readyReceivers.first()
    }

    /**
     * Derives the honest connection state.
     *
     * Never returns [CarPlayConnectionState.STREAM_ACTIVE] unless [streamActiveObserved] is true
     * and [activeReceiver] is ready. Distinguishes [CarPlayConnectionState.APP_LAUNCHED] from
     * [CarPlayConnectionState.READY] and [CarPlayConnectionState.NO_RECEIVER].
     */
    fun deriveConnectionState(
        activeReceiver: CarPlayReceiverInfo?,
        lastLaunchedPackage: String?,
        streamActiveObserved: Boolean,
    ): CarPlayConnectionState {
        if (activeReceiver == null || !activeReceiver.isReady) {
            return CarPlayConnectionState.NO_RECEIVER
        }
        if (streamActiveObserved) {
            return CarPlayConnectionState.STREAM_ACTIVE
        }
        val launched = lastLaunchedPackage?.trim()?.takeIf { it.isNotEmpty() }
        if (launched != null && launched == activeReceiver.spec.packageName) {
            return CarPlayConnectionState.APP_LAUNCHED
        }
        return CarPlayConnectionState.READY
    }

    /**
     * Combines probed known receivers with an optional custom package, trimming whitespace and
     * deduplicating if the custom package is already present in [knownStatuses].
     */
    fun buildCandidateList(
        knownStatuses: List<CarPlayReceiverInfo>,
        customPackage: String,
        customStatus: ReceiverInstallState?,
        customDisplayName: String? = null,
    ): List<CarPlayReceiverInfo> {
        val seen = LinkedHashSet<String>()
        val result = ArrayList<CarPlayReceiverInfo>(knownStatuses.size + 1)

        for (entry in knownStatuses) {
            val pkg = entry.spec.packageName.trim()
            if (pkg.isEmpty() || !seen.add(pkg)) continue
            result.add(
                if (pkg == entry.spec.packageName) {
                    entry
                } else {
                    entry.copy(spec = entry.spec.copy(packageName = pkg))
                },
            )
        }

        val trimmedCustom = customPackage.trim()
        if (trimmedCustom.isEmpty() || trimmedCustom in seen) {
            return result
        }

        val state = customStatus ?: ReceiverInstallState.NOT_INSTALLED
        val label = customDisplayName?.trim()?.takeIf { it.isNotEmpty() } ?: trimmedCustom
        result.add(
            CarPlayReceiverInfo(
                spec = CarPlayReceiverSpec(
                    packageName = trimmedCustom,
                    displayName = label,
                    supportsEmbedMap = false,
                ),
                state = state,
            ),
        )
        return result
    }
}
