package com.vian.agent.core.control

import java.io.Closeable

/**
 * Pure-Kotlin facade for controlling the car head unit via dual-engine execution
 * (Local Self-ADB `127.0.0.1:5555` + in-process `VianAccessibilityService` + `VianAdbIme`).
 */
interface CarControlBackend : Closeable {
    suspend fun status(): ControlBackendStatus

    suspend fun bootstrap(): BootstrapResult

    suspend fun inspectScreen(
        includeScreenshot: Boolean = false,
        drawSom: Boolean = false,
    ): ScreenInspection

    suspend fun execute(action: ControlAction): ControlActionResult

    suspend fun captureScreenshot(
        drawSom: Boolean = false,
        nodes: List<UiTreeNode> = emptyList(),
    ): CapturedScreen?

    suspend fun listInstalledApps(): List<InstalledAppInfo>

    suspend fun controlMedia(
        command: MediaCommand,
        volumeLevel: Int? = null,
    ): ControlActionResult

    fun checkSafety(
        action: ControlAction,
        targetNode: UiTreeNode? = null,
        topPackage: String? = null,
        isDriveRestricted: Boolean = false,
    ): SafetyVerdict = ControlSafetyGuard.evaluate(
        action = action,
        targetNode = targetNode,
        topPackage = topPackage,
        isDriveRestricted = isDriveRestricted,
    )

    override fun close()
}
