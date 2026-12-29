package com.vian.agent.system.control

import android.content.Context
import android.media.AudioManager
import android.provider.Settings
import com.vian.agent.core.control.AdbProbeResult
import com.vian.agent.core.control.AdbShellResult
import com.vian.agent.core.control.BootstrapResult
import com.vian.agent.core.control.ControlActionResult
import com.vian.agent.core.control.ControlShellUtils
import com.vian.agent.core.control.LocalAdbClient
import com.vian.agent.core.control.MediaCommand
import com.vian.agent.core.control.UiTreeParser
import com.vian.agent.core.control.UiTreeSnapshot
import java.io.Closeable
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Android head-unit controller over loopback Self-ADB (`127.0.0.1:5555`).
 *
 * Uses `context.packageName` dynamically everywhere — never hardcodes a package ID.
 * Self-bootstrapping appends `VianAccessibilityService` to `enabled_accessibility_services`
 * without ever overwriting existing OEM accessibility services (e.g. `com.aispeech.lyra.daemon`).
 */
class LocalAdbBackend(
    context: Context,
    host: String = LocalAdbClient.DEFAULT_HOST,
    port: Int = LocalAdbClient.DEFAULT_PORT,
    val adbClient: LocalAdbClient = LocalAdbClient(
        host = host,
        port = port,
        crypto = AdbKeyManager(context),
    ),
) : Closeable {

    private val appContext: Context = context.applicationContext

    val host: String get() = adbClient.host
    val port: Int get() = adbClient.port
    val isConnected: Boolean get() = adbClient.isConnected

    suspend fun updateEndpoint(host: String, port: Int) {
        adbClient.updateEndpoint(host, port)
    }

    suspend fun probe(timeoutMs: Long = 4_000L): AdbProbeResult = adbClient.probe(timeoutMs)

    /**
     * Self-bootstraps Vian's overlay permission, AccessibilityService (appending safely to
     * preserve existing OEM services), and CJK helper IME (enabled without replacing default IME).
     */
    suspend fun bootstrap(): BootstrapResult {
        val messages = mutableListOf<String>()
        val probe = adbClient.probe(timeoutMs = 5_000L)
        if (!probe.connected) {
            messages.add("Local ADB unavailable at ${probe.host}:${probe.port}: ${probe.error ?: "offline"}")
            return BootstrapResult(
                adbConnected = false,
                overlayGranted = Settings.canDrawOverlays(appContext),
                accessibilityBootstrapped = false,
                accessibilityConnected = VianAccessibilityService.connected.value,
                imeEnabled = false,
                messages = messages,
            )
        }
        messages.add("Connected to Local ADB (${probe.host}:${probe.port}, uid=${probe.shellUid}, auth=${probe.authMode})")

        val pkg = appContext.packageName

        // 1. Grant SYSTEM_ALERT_WINDOW via appops so driver does not hunt hidden OEM menus.
        val overlayRes = adbClient.shell("cmd appops set $pkg SYSTEM_ALERT_WINDOW allow")
        val overlayGranted = Settings.canDrawOverlays(appContext) || run {
            val check = adbClient.shell("cmd appops get $pkg SYSTEM_ALERT_WINDOW")
            check.success && check.stdout.contains("allow", ignoreCase = true)
        }
        messages.add(
            if (overlayGranted) {
                "Overlay permission granted ($pkg)"
            } else {
                "Overlay appops result: ${overlayRes.error ?: overlayRes.stdout.trim()}"
            },
        )

        // 2. Append VianAccessibilityService WITHOUT overwriting existing OEM services.
        val a11yComponent = "$pkg/${VianAccessibilityService::class.java.name}"
        val existingA11y = adbClient.shell("settings get --user current secure enabled_accessibility_services")
        val mergedA11y = ControlShellUtils.mergeAccessibilityServices(existingA11y.stdout, a11yComponent)
        val a11yWrite = if (mergedA11y != existingA11y.stdout.trim()) {
            adbClient.shell(
                "settings put --user current secure enabled_accessibility_services ${ControlShellUtils.singleQuote(mergedA11y)}",
            )
        } else {
            AdbShellResult(success = true, stdout = "")
        }
        val a11yEnable = adbClient.shell("settings put --user current secure accessibility_enabled 1")
        val a11yBootstrapped = a11yWrite.success && a11yEnable.success
        messages.add(
            if (a11yBootstrapped) {
                "AccessibilityService merged & enabled ($a11yComponent)"
            } else {
                "AccessibilityService bootstrap failed: ${a11yWrite.error ?: a11yEnable.error}"
            },
        )

        // 3. Enable VianAdbIme WITHOUT changing default_input_method permanently.
        val imeId = "$pkg/${VianAdbIme::class.java.name}"
        val imeEnable = adbClient.shell("ime enable $imeId")
        val imeEnabled = imeEnable.success && !imeEnable.stdout.contains("Unknown", ignoreCase = true)
        messages.add(
            if (imeEnabled) {
                "VianAdbIme enabled (default IME preserved)"
            } else {
                "VianAdbIme enable response: ${imeEnable.stdout.trim().ifBlank { imeEnable.error.orEmpty() }}"
            },
        )

        // 4. Briefly await AccessibilityService bind callback.
        val a11yConnected = if (VianAccessibilityService.connected.value) {
            true
        } else {
            withTimeoutOrNull(800L) {
                VianAccessibilityService.connected.first { it }
            } ?: false
        }

        return BootstrapResult(
            adbConnected = true,
            overlayGranted = overlayGranted,
            accessibilityBootstrapped = a11yBootstrapped,
            accessibilityConnected = a11yConnected,
            imeEnabled = imeEnabled,
            messages = messages,
        )
    }

    /**
     * Captures raw PNG screenshot bytes via ADB `exec:screencap -p` (binary-clean, no PTY CRLF mangling).
     */
    suspend fun captureScreenPng(displayId: Int = 0, timeoutMs: Long = 8_000L): ByteArray? {
        val cmd = if (displayId == 0) "screencap -p" else "screencap -d $displayId -p"
        return runCatching {
            val bytes = adbClient.execRaw(cmd, timeoutMs)
            if (ControlShellUtils.isValidPng(bytes)) bytes else null
        }.getOrNull()
    }

    /**
     * Cold fallback UI hierarchy dump via `uiautomator dump --compressed` using a unique temp path
     * that is always deleted immediately after reading.
     */
    suspend fun dumpUiXml(
        excludePackage: String = appContext.packageName,
        displayWidth: Int = 1920,
        displayHeight: Int = 1080,
        timeoutMs: Long = 6_000L,
    ): UiTreeSnapshot? {
        val cmd = "uiautomator dump --compressed $TEMP_UI_XML >/dev/null 2>&1 && cat $TEMP_UI_XML; rm -f $TEMP_UI_XML"
        val res = adbClient.shell(cmd, timeoutMs)
        if (!res.success || res.stdout.isBlank()) return null
        val (topPkg, topAct) = queryForegroundWindow()
        return UiTreeParser.parseXml(
            xml = res.stdout,
            topPackage = topPkg,
            topActivity = topAct,
            displayWidth = displayWidth,
            displayHeight = displayHeight,
            excludePackage = excludePackage,
        )
    }

    suspend fun queryForegroundWindow(timeoutMs: Long = 3_000L): Pair<String, String> {
        val res = adbClient.shell("dumpsys window displays", timeoutMs)
        if (!res.success) return "" to ""
        return ControlShellUtils.parseForegroundWindow(res.stdout)
    }

    suspend fun tap(x: Int, y: Int, displayId: Int = 0): ControlActionResult {
        val cmd = if (displayId == 0) "input tap $x $y" else "input -d $displayId tap $x $y"
        val res = adbClient.shellWithExitCode(cmd, timeoutMs = 4_000L)
        return ControlActionResult(
            success = res.success,
            summary = if (res.success) "Tapped ($x, $y)" else "Tap ($x, $y) failed",
            via = "local_adb",
            error = res.error,
            executedX = x,
            executedY = y,
        )
    }

    suspend fun longPress(x: Int, y: Int, durationMs: Long = 700L, displayId: Int = 0): ControlActionResult {
        val ms = durationMs.coerceIn(300L, 3_000L)
        val cmd = if (displayId == 0) {
            "input swipe $x $y $x $y $ms"
        } else {
            "input -d $displayId swipe $x $y $x $y $ms"
        }
        val res = adbClient.shellWithExitCode(cmd, timeoutMs = ms + 4_000L)
        return ControlActionResult(
            success = res.success,
            summary = if (res.success) "Long-pressed ($x, $y) for ${ms}ms" else "Long-press failed",
            via = "local_adb",
            error = res.error,
            executedX = x,
            executedY = y,
        )
    }

    suspend fun swipe(
        x1: Int,
        y1: Int,
        x2: Int,
        y2: Int,
        durationMs: Long = 350L,
        displayId: Int = 0,
    ): ControlActionResult {
        val ms = durationMs.coerceIn(100L, 3_000L)
        val cmd = if (displayId == 0) {
            "input swipe $x1 $y1 $x2 $y2 $ms"
        } else {
            "input -d $displayId swipe $x1 $y1 $x2 $y2 $ms"
        }
        val res = adbClient.shellWithExitCode(cmd, timeoutMs = ms + 4_000L)
        return ControlActionResult(
            success = res.success,
            summary = if (res.success) "Swiped ($x1,$y1)->($x2,$y2) in ${ms}ms" else "Swipe failed",
            via = "local_adb",
            error = res.error,
            executedX = x2,
            executedY = y2,
        )
    }

    suspend fun keyEvent(keyNameOrCode: String): ControlActionResult {
        val token = ControlShellUtils.normalizeKeyEventToken(keyNameOrCode)
            ?: return ControlActionResult(
                success = false,
                summary = "Invalid keyevent: $keyNameOrCode",
                via = "local_adb",
                error = "Unsafe or empty keyevent token",
            )
        val res = adbClient.shellWithExitCode("input keyevent $token", timeoutMs = 4_000L)
        return ControlActionResult(
            success = res.success,
            summary = if (res.success) "Sent keyevent $token" else "Keyevent $token failed",
            via = "local_adb",
            error = res.error,
        )
    }

    suspend fun inputAsciiText(text: String, submit: Boolean = false): ControlActionResult {
        val escaped = ControlShellUtils.escapeForInputText(text)
        val res = adbClient.shellWithExitCode("input text $escaped", timeoutMs = 5_000L)
        if (res.success && submit) {
            adbClient.shell("input keyevent KEYCODE_ENTER", timeoutMs = 3_000L)
        }
        return ControlActionResult(
            success = res.success,
            summary = if (res.success) "Typed ASCII text (${text.length} chars)" else "ASCII input failed",
            via = "local_adb_input",
            error = res.error,
        )
    }

    /**
     * Tier-2 Unicode/CJK text injection: saves prior `default_input_method`, switches temporarily
     * to [VianAdbIme], commits text via in-process `InputConnection`, and ALWAYS restores the
     * user's prior IME inside `NonCancellable` `finally`.
     */
    suspend fun inputTextViaIme(
        text: String,
        clearExisting: Boolean = false,
        submit: Boolean = false,
    ): ControlActionResult {
        val pkg = appContext.packageName
        val imeId = "$pkg/${VianAdbIme::class.java.name}"
        val priorRes = adbClient.shell("settings get --user current secure default_input_method", timeoutMs = 3_000L)
        if (!priorRes.success) {
            return ControlActionResult(
                success = false,
                summary = "Unable to query prior IME over ADB",
                via = "local_adb_ime",
                error = priorRes.error,
            )
        }
        val priorIme = priorRes.stdout.trim()
        val shouldRestore = priorIme.isNotEmpty() && !priorIme.equals("null", ignoreCase = true) && priorIme != imeId

        return try {
            adbClient.shell("ime enable $imeId", timeoutMs = 3_000L)
            val setRes = adbClient.shell("ime set $imeId", timeoutMs = 3_000L)
            if (!setRes.success) {
                return ControlActionResult(
                    success = false,
                    summary = "Failed to switch to VianAdbIme",
                    via = "local_adb_ime",
                    error = setRes.error,
                )
            }
            val bound = VianAdbIme.waitUntilBound(1_500L)
            if (!bound) {
                return ControlActionResult(
                    success = false,
                    summary = "VianAdbIme did not bind to focused input field",
                    via = "local_adb_ime",
                    error = "IME bind timeout",
                )
            }
            delay(80L)
            val committed = VianAdbIme.commitText(text = text, clearExisting = clearExisting, submit = submit)
            ControlActionResult(
                success = committed,
                summary = if (committed) "Injected Unicode text (${text.length} chars) via VianAdbIme" else "VianAdbIme commitText returned false",
                via = "local_adb_ime",
                error = if (committed) null else "No active InputConnection",
            )
        } finally {
            if (shouldRestore) {
                withContext(NonCancellable) {
                    runCatching { adbClient.shell("ime set $priorIme", timeoutMs = 3_000L) }
                }
            }
        }
    }

    suspend fun launchApp(packageName: String, activity: String? = null): ControlActionResult {
        val pkg = packageName.trim()
        if (!ControlShellUtils.isSafePackageName(pkg)) {
            return ControlActionResult(
                success = false,
                summary = "Invalid package name: $packageName",
                via = "local_adb",
                error = "Unsafe package name",
            )
        }

        val resolvedComponent = when {
            !activity.isNullOrBlank() -> {
                val comp = if ('/' in activity) activity.trim() else "$pkg/${activity.trim()}"
                comp.takeIf { ControlShellUtils.isSafeComponent(it) }
            }

            else -> {
                val resolveRes = adbClient.shell("cmd package resolve-activity --brief $pkg", timeoutMs = 3_000L)
                resolveRes.stdout
                    .lineSequence()
                    .map { it.trim() }
                    .lastOrNull { '/' in it && ControlShellUtils.isSafeComponent(it) }
            }
        }

        val cmd = if (resolvedComponent != null) {
            "am start --user current -n $resolvedComponent"
        } else {
            "monkey -p $pkg -c android.intent.category.LAUNCHER 1"
        }
        val res = adbClient.shellWithExitCode(cmd, timeoutMs = 5_000L)
        val failedInOutput = res.stdout.contains("Error:", ignoreCase = true) ||
            res.stdout.contains("does not exist", ignoreCase = true)
        val ok = res.success && !failedInOutput
        return ControlActionResult(
            success = ok,
            summary = if (ok) "Launched ${resolvedComponent ?: pkg}" else "Failed to launch $pkg",
            via = "local_adb",
            error = if (ok) null else (res.error ?: res.stdout.trim().take(160)),
        )
    }

    suspend fun openUri(uri: String, packageName: String? = null): ControlActionResult {
        val pkgFlag = if (!packageName.isNullOrBlank() && ControlShellUtils.isSafePackageName(packageName)) {
            " -p ${packageName.trim()}"
        } else {
            ""
        }
        val cmd = "am start --user current -a android.intent.action.VIEW -d ${ControlShellUtils.singleQuote(uri)}$pkgFlag"
        val res = adbClient.shellWithExitCode(cmd, timeoutMs = 5_000L)
        val failedInOutput = res.stdout.contains("Error:", ignoreCase = true)
        val ok = res.success && !failedInOutput
        return ControlActionResult(
            success = ok,
            summary = if (ok) "Opened URI" else "Failed to open URI",
            via = "local_adb",
            error = if (ok) null else (res.error ?: res.stdout.trim().take(160)),
        )
    }

    suspend fun controlMedia(command: MediaCommand, volumeLevel: Int? = null): ControlActionResult {
        val maxVol = runCatching {
            val am = appContext.getSystemService(AudioManager::class.java)
            am?.getStreamMaxVolume(AudioManager.STREAM_MUSIC)?.coerceAtLeast(1) ?: 15
        }.getOrDefault(15)

        val shellCmd = when (command) {
            MediaCommand.PLAY_PAUSE -> "cmd media_session dispatch play-pause"
            MediaCommand.PLAY -> "cmd media_session dispatch play"
            MediaCommand.PAUSE -> "cmd media_session dispatch pause"
            MediaCommand.NEXT -> "cmd media_session dispatch next"
            MediaCommand.PREVIOUS -> "cmd media_session dispatch previous"
            MediaCommand.MUTE -> "cmd media_session dispatch mute"
            MediaCommand.VOLUME_UP -> "cmd media_session volume --show --stream 3 --adj raise"
            MediaCommand.VOLUME_DOWN -> "cmd media_session volume --show --stream 3 --adj lower"
            MediaCommand.VOLUME_SET -> {
                val target = (volumeLevel ?: (maxVol / 2)).coerceIn(0, maxVol)
                "cmd media_session volume --show --stream 3 --set $target"
            }
        }
        val res = adbClient.shellWithExitCode(shellCmd, timeoutMs = 4_000L)
        return ControlActionResult(
            success = res.success,
            summary = if (res.success) "Media command ${command.name} executed" else "Media command ${command.name} failed",
            via = "local_adb_media",
            error = res.error,
        )
    }

    override fun close() {
        adbClient.close()
    }

    companion object {
        private const val TEMP_UI_XML = "/data/local/tmp/vian_ui_dump.xml"
    }
}
