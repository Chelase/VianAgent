package com.vian.agent.system.control

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.view.KeyEvent
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import com.vian.agent.core.control.BootstrapResult
import com.vian.agent.core.control.CarAppCatalog
import com.vian.agent.core.control.CarControlBackend
import com.vian.agent.core.control.CapturedScreen
import com.vian.agent.core.control.ControlAction
import com.vian.agent.core.control.ControlActionResult
import com.vian.agent.core.control.ControlBackendMode
import com.vian.agent.core.control.ControlBackendStatus
import com.vian.agent.core.control.ControlSafetyGuard
import com.vian.agent.core.control.ControlShellUtils
import com.vian.agent.core.control.InstalledAppInfo
import com.vian.agent.core.control.MediaCommand
import com.vian.agent.core.control.SafetyVerdict
import com.vian.agent.core.control.ScreenInspection
import com.vian.agent.core.control.UiTreeNode
import com.vian.agent.core.control.UiTreeParser
import com.vian.agent.core.control.UiTreeSnapshot
import com.vian.agent.core.control.UiTreeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Dual-engine [CarControlBackend] unifying:
 * 1. [LocalAdbBackend] (`127.0.0.1:5555` loopback ADB — fast `screencap -p`, `input`, `am start`,
 *    `cmd media_session`, self-bootstrap, and `VianAdbIme` CJK fallback).
 * 2. [VianAccessibilityService] (~10ms multi-window UI tree, Tier-1 `ACTION_SET_TEXT` CJK input,
 *    and full gesture + API 30+ `takeScreenshot` fallback when ADB is unavailable).
 */
class CompositeCarControlBackend(
    context: Context,
    val adbBackend: LocalAdbBackend = LocalAdbBackend(context),
    private val screenAnnotator: ScreenAnnotator = ScreenAnnotator(),
) : CarControlBackend {

    private val appContext: Context = context.applicationContext

    @Volatile
    private var lastSnapshot: UiTreeSnapshot? = null

    @Volatile
    private var cachedApps: List<InstalledAppInfo> = emptyList()

    @Volatile
    private var cachedAppsAtMs: Long = 0L

    override suspend fun status(): ControlBackendStatus {
        val probe = adbBackend.probe(timeoutMs = 3_000L)
        val a11yConnected = VianAccessibilityService.connected.value && VianAccessibilityService.current() != null
        val overlayGranted = runCatching { Settings.canDrawOverlays(appContext) }.getOrDefault(false)
        val imeEnabled = isVianImeEnabled()
        val (displayW, displayH) = readDisplaySize()

        val mode = when {
            probe.connected && a11yConnected -> ControlBackendMode.ADB_AND_ACCESSIBILITY
            probe.connected -> ControlBackendMode.ADB_ONLY
            a11yConnected -> ControlBackendMode.ACCESSIBILITY_ONLY
            else -> ControlBackendMode.UNAVAILABLE
        }

        val detail = buildString {
            append(
                if (probe.connected) {
                    "ADB OK (${probe.host}:${probe.port}, uid=${probe.shellUid ?: "?"})"
                } else {
                    "ADB offline (${probe.error ?: "unreachable"})"
                },
            )
            append(" | A11y=")
            append(if (a11yConnected) "connected" else "off")
            append(" | Overlay=")
            append(if (overlayGranted) "granted" else "denied")
        }

        return ControlBackendStatus(
            mode = mode,
            adbConnected = probe.connected,
            adbHost = probe.host,
            adbPort = probe.port,
            adbAuthMode = probe.authMode,
            adbShellUid = probe.shellUid,
            adbBanner = probe.banner,
            accessibilityConnected = a11yConnected,
            imeEnabled = imeEnabled,
            overlayGranted = overlayGranted,
            displayWidth = displayW,
            displayHeight = displayH,
            detail = detail,
        )
    }

    override suspend fun bootstrap(): BootstrapResult = adbBackend.bootstrap()

    override suspend fun inspectScreen(
        includeScreenshot: Boolean,
        drawSom: Boolean,
    ): ScreenInspection {
        val (displayW, displayH) = readDisplaySize()
        val a11y = VianAccessibilityService.current()
        val excludePkg = appContext.packageName

        var snapshot: UiTreeSnapshot? = a11y?.let { svc ->
            runCatching { svc.captureUiTree(excludePackage = excludePkg) }.getOrNull()
        }

        // Cold fallback to ADB uiautomator dump if Accessibility is offline or returned empty tree.
        if (snapshot == null || snapshot.nodes.isEmpty()) {
            val adbSnapshot = adbBackend.dumpUiXml(
                excludePackage = excludePkg,
                displayWidth = displayW,
                displayHeight = displayH,
            )
            if (adbSnapshot != null && (snapshot == null || adbSnapshot.nodes.size > snapshot.nodes.size)) {
                snapshot = adbSnapshot
            }
        }

        var resolvedSnapshot = snapshot ?: UiTreeParser.emptySnapshot(
            displayWidth = displayW,
            displayHeight = displayH,
            source = UiTreeSource.NONE,
        )

        // Enrich foreground package/activity via ADB window dump when missing.
        if (resolvedSnapshot.topPackage.isBlank() || resolvedSnapshot.topActivity.isBlank()) {
            val (pkg, act) = adbBackend.queryForegroundWindow()
            if (pkg.isNotBlank() && pkg != excludePkg) {
                resolvedSnapshot = resolvedSnapshot.copy(
                    topPackage = resolvedSnapshot.topPackage.ifBlank { pkg },
                    topActivity = resolvedSnapshot.topActivity.ifBlank { act },
                )
            }
        }

        lastSnapshot = resolvedSnapshot

        val screenshot = if (includeScreenshot) {
            captureScreenshot(drawSom = drawSom, nodes = resolvedSnapshot.nodes)
        } else {
            null
        }

        val mode = currentModeFast()
        return ScreenInspection(
            snapshot = resolvedSnapshot,
            screenshot = screenshot,
            backendMode = mode,
        )
    }

    override suspend fun captureScreenshot(
        drawSom: Boolean,
        nodes: List<UiTreeNode>,
    ): CapturedScreen? = withContext(Dispatchers.IO) {
        val activeNodes = nodes.ifEmpty { lastSnapshot?.nodes.orEmpty() }

        // Primary: fast binary-clean `exec:screencap -p` over Local ADB (~630ms).
        val pngBytes = adbBackend.captureScreenPng()
        if (pngBytes != null) {
            val screen = screenAnnotator.decodeAndAnnotate(
                pngBytes = pngBytes,
                nodes = activeNodes,
                drawSom = drawSom,
            )
            if (screen != null) return@withContext screen
        }

        // Fallback: API 30+ AccessibilityService.takeScreenshot.
        val a11yBitmap = VianAccessibilityService.current()?.captureScreenshotBitmap()
            ?: return@withContext null
        try {
            screenAnnotator.processBitmap(
                source = a11yBitmap,
                nodes = activeNodes,
                drawSom = drawSom,
            )
        } finally {
            a11yBitmap.recycle()
        }
    }

    override suspend fun execute(action: ControlAction): ControlActionResult {
        // Defense-in-depth hard block check (confirmed RequireConfirm actions proceed here).
        val targetNode = when (action) {
            is ControlAction.TapElement -> lastSnapshot?.findNode(action.elementId)
            is ControlAction.InputText -> action.elementId?.let { lastSnapshot?.findNode(it) }
            else -> null
        }
        val verdict = ControlSafetyGuard.evaluate(
            action = action,
            targetNode = targetNode,
            topPackage = lastSnapshot?.topPackage,
            isDriveRestricted = false,
        )
        if (verdict is SafetyVerdict.Block) {
            return ControlActionResult(
                success = false,
                summary = "Action blocked by safety guard",
                via = "safety_guard",
                error = verdict.reason,
            )
        }

        return when (action) {
            is ControlAction.Wait -> {
                val ms = action.durationMs.coerceIn(50L, 10_000L)
                delay(ms)
                ControlActionResult(success = true, summary = "Waited ${ms}ms", via = "local")
            }

            is ControlAction.Tap -> executeTap(action.x, action.y)

            is ControlAction.TapElement -> executeTapElement(action.elementId)

            is ControlAction.LongPress -> executeLongPress(action.x, action.y, action.durationMs)

            is ControlAction.Swipe -> executeSwipe(action.x1, action.y1, action.x2, action.y2, action.durationMs)

            is ControlAction.InputText -> executeInputText(action)

            is ControlAction.KeyEvent -> executeKeyEvent(action.keyNameOrCode)

            is ControlAction.LaunchApp -> executeLaunchApp(action)

            is ControlAction.OpenUri -> executeOpenUri(action)

            is ControlAction.MediaControl -> controlMedia(action.command, action.volumeLevel)
        }
    }

    override suspend fun listInstalledApps(): List<InstalledAppInfo> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (cachedApps.isNotEmpty() && (now - cachedAppsAtMs) < APP_CACHE_TTL_MS) {
            return@withContext cachedApps
        }

        val pm = appContext.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(intent, 0)
            }
        }.getOrDefault(emptyList())

        val byPackage = LinkedHashMap<String, InstalledAppInfo>()
        for (info in resolved) {
            val actInfo = info.activityInfo ?: continue
            val pkg = actInfo.packageName ?: continue
            if (pkg == appContext.packageName) continue
            val label = runCatching { info.loadLabel(pm).toString().trim() }.getOrDefault("")
            val component = "$pkg/${actInfo.name}"
            byPackage.putIfAbsent(
                pkg,
                InstalledAppInfo(
                    packageName = pkg,
                    label = label.ifBlank { pkg },
                    launchActivity = component,
                ),
            )
        }

        // Supplement with ADB `pm list packages` if PackageManager visibility is restricted.
        if (byPackage.size < 5) {
            val pmRes = adbBackend.adbClient.shell("pm list packages", timeoutMs = 4_000L)
            if (pmRes.success) {
                pmRes.stdout.lineSequence()
                    .map { it.trim() }
                    .filter { it.startsWith("package:") }
                    .map { it.removePrefix("package:").trim() }
                    .filter { it.isNotEmpty() && it != appContext.packageName }
                    .forEach { pkg ->
                        val catalogEntry = CarAppCatalog.defaultEntries.firstOrNull { it.packageName == pkg }
                        byPackage.putIfAbsent(
                            pkg,
                            InstalledAppInfo(
                                packageName = pkg,
                                label = catalogEntry?.displayName ?: pkg,
                                launchActivity = catalogEntry?.launchActivity,
                            ),
                        )
                    }
            }
        }

        val list = byPackage.values.toList()
        cachedApps = list
        cachedAppsAtMs = now
        list
    }

    override suspend fun controlMedia(
        command: MediaCommand,
        volumeLevel: Int?,
    ): ControlActionResult {
        val adbResult = adbBackend.controlMedia(command, volumeLevel)
        if (adbResult.success) return adbResult

        // Fallback via Android AudioManager when Local ADB is unavailable.
        val audioManager = appContext.getSystemService(AudioManager::class.java)
            ?: return adbResult

        return runCatching {
            when (command) {
                MediaCommand.PLAY_PAUSE -> dispatchMediaKey(audioManager, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
                MediaCommand.PLAY -> dispatchMediaKey(audioManager, KeyEvent.KEYCODE_MEDIA_PLAY)
                MediaCommand.PAUSE -> dispatchMediaKey(audioManager, KeyEvent.KEYCODE_MEDIA_PAUSE)
                MediaCommand.NEXT -> dispatchMediaKey(audioManager, KeyEvent.KEYCODE_MEDIA_NEXT)
                MediaCommand.PREVIOUS -> dispatchMediaKey(audioManager, KeyEvent.KEYCODE_MEDIA_PREVIOUS)
                MediaCommand.MUTE -> audioManager.adjustStreamVolume(
                    AudioManager.STREAM_MUSIC,
                    AudioManager.ADJUST_TOGGLE_MUTE,
                    AudioManager.FLAG_SHOW_UI,
                )

                MediaCommand.VOLUME_UP -> audioManager.adjustStreamVolume(
                    AudioManager.STREAM_MUSIC,
                    AudioManager.ADJUST_RAISE,
                    AudioManager.FLAG_SHOW_UI,
                )

                MediaCommand.VOLUME_DOWN -> audioManager.adjustStreamVolume(
                    AudioManager.STREAM_MUSIC,
                    AudioManager.ADJUST_LOWER,
                    AudioManager.FLAG_SHOW_UI,
                )

                MediaCommand.VOLUME_SET -> {
                    val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                    val target = (volumeLevel ?: (maxVol / 2)).coerceIn(0, maxVol)
                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, target, AudioManager.FLAG_SHOW_UI)
                }
            }
            ControlActionResult(
                success = true,
                summary = "Media command ${command.name} executed",
                via = "audio_manager",
            )
        }.getOrElse { e ->
            ControlActionResult(
                success = false,
                summary = "Media command ${command.name} failed",
                via = "audio_manager",
                error = e.message ?: adbResult.error,
            )
        }
    }

    override fun close() {
        adbBackend.close()
    }

    private suspend fun executeTap(x: Int, y: Int): ControlActionResult {
        val adbRes = adbBackend.tap(x, y)
        if (adbRes.success) return adbRes

        val a11y = VianAccessibilityService.current()
        if (a11y != null) {
            val ok = a11y.performTap(x, y)
            return ControlActionResult(
                success = ok,
                summary = if (ok) "Tapped ($x, $y)" else "Accessibility tap ($x, $y) failed",
                via = "accessibility",
                error = if (ok) null else (adbRes.error ?: "Gesture cancelled"),
                executedX = x,
                executedY = y,
            )
        }
        return adbRes
    }

    private suspend fun executeTapElement(elementId: Int): ControlActionResult {
        var node = lastSnapshot?.findNode(elementId)
        if (node == null) {
            val refreshed = inspectScreen(includeScreenshot = false, drawSom = false)
            node = refreshed.snapshot.findNode(elementId)
        }
        if (node == null) {
            return ControlActionResult(
                success = false,
                summary = "Element #$elementId not found in current UI tree",
                via = "composite",
                error = "Unknown elementId=$elementId",
            )
        }
        return executeTap(node.bounds.centerX, node.bounds.centerY)
    }

    private suspend fun executeLongPress(x: Int, y: Int, durationMs: Long): ControlActionResult {
        val adbRes = adbBackend.longPress(x, y, durationMs)
        if (adbRes.success) return adbRes

        val a11y = VianAccessibilityService.current()
        if (a11y != null) {
            val ok = a11y.performLongPress(x, y, durationMs)
            return ControlActionResult(
                success = ok,
                summary = if (ok) "Long-pressed ($x, $y)" else "Accessibility long-press failed",
                via = "accessibility",
                error = if (ok) null else (adbRes.error ?: "Gesture cancelled"),
                executedX = x,
                executedY = y,
            )
        }
        return adbRes
    }

    private suspend fun executeSwipe(
        x1: Int,
        y1: Int,
        x2: Int,
        y2: Int,
        durationMs: Long,
    ): ControlActionResult {
        val adbRes = adbBackend.swipe(x1, y1, x2, y2, durationMs)
        if (adbRes.success) return adbRes

        val a11y = VianAccessibilityService.current()
        if (a11y != null) {
            val ok = a11y.performSwipe(x1, y1, x2, y2, durationMs)
            return ControlActionResult(
                success = ok,
                summary = if (ok) "Swiped ($x1,$y1)->($x2,$y2)" else "Accessibility swipe failed",
                via = "accessibility",
                error = if (ok) null else (adbRes.error ?: "Gesture cancelled"),
                executedX = x2,
                executedY = y2,
            )
        }
        return adbRes
    }

    private suspend fun executeInputText(action: ControlAction.InputText): ControlActionResult {
        val targetNode = action.elementId?.let { lastSnapshot?.findNode(it) }
        if (targetNode != null) {
            executeTap(targetNode.bounds.centerX, targetNode.bounds.centerY)
            delay(180L)
        }

        // Tier 1: AccessibilityService ACTION_SET_TEXT (instant, full Unicode/CJK, zero IME flicker).
        val a11y = VianAccessibilityService.current()
        if (a11y != null) {
            val setOk = a11y.setTextOnNode(
                text = action.text,
                targetBounds = targetNode?.bounds,
                resourceId = targetNode?.resourceId?.takeIf { it.isNotBlank() },
                clearExisting = action.clearExisting,
                excludePackage = appContext.packageName,
            )
            if (setOk) {
                if (action.submit) {
                    adbBackend.keyEvent("ENTER")
                }
                return ControlActionResult(
                    success = true,
                    summary = "Entered text (${action.text.length} chars) via Accessibility",
                    via = "accessibility_set_text",
                    executedX = targetNode?.bounds?.centerX,
                    executedY = targetNode?.bounds?.centerY,
                )
            }
        }

        // Tier 2: Built-in zero-UI VianAdbIme via Local ADB (handles CJK in WebView/Map/Canvas).
        val imeRes = adbBackend.inputTextViaIme(
            text = action.text,
            clearExisting = action.clearExisting,
            submit = action.submit,
        )
        if (imeRes.success) return imeRes

        // Tier 3: Pure ASCII fallback over `adb shell input text`.
        if (ControlShellUtils.isPureAsciiPrintable(action.text)) {
            return adbBackend.inputAsciiText(action.text, submit = action.submit)
        }

        return ControlActionResult(
            success = false,
            summary = "Failed to inject Unicode/CJK text",
            via = "composite",
            error = imeRes.error ?: "Neither Accessibility ACTION_SET_TEXT nor VianAdbIme succeeded",
        )
    }

    private suspend fun executeKeyEvent(keyNameOrCode: String): ControlActionResult {
        val adbRes = adbBackend.keyEvent(keyNameOrCode)
        if (adbRes.success) return adbRes

        val a11y = VianAccessibilityService.current()
        if (a11y != null && a11y.performSystemKey(keyNameOrCode)) {
            return ControlActionResult(
                success = true,
                summary = "Executed system key $keyNameOrCode",
                via = "accessibility",
            )
        }
        return adbRes
    }

    private suspend fun executeLaunchApp(action: ControlAction.LaunchApp): ControlActionResult {
        val installed = listInstalledApps()
        val resolved = CarAppCatalog.resolve(action.queryOrPackage, installed)
        val pkg = resolved?.packageName ?: action.queryOrPackage.substringBefore('/').trim()
        val act = action.activity ?: resolved?.launchActivity

        val adbRes = adbBackend.launchApp(pkg, act)
        if (adbRes.success) {
            return adbRes.copy(summary = "Launched ${resolved?.displayName ?: pkg}")
        }

        // Fallback via Android PackageManager launch intent.
        val pmIntent = appContext.packageManager.getLaunchIntentForPackage(pkg)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (pmIntent != null) {
            return runCatching {
                appContext.startActivity(pmIntent)
                ControlActionResult(
                    success = true,
                    summary = "Launched ${resolved?.displayName ?: pkg}",
                    via = "android_intent",
                )
            }.getOrElse { e ->
                ControlActionResult(
                    success = false,
                    summary = "Failed to launch $pkg",
                    via = "android_intent",
                    error = e.message ?: adbRes.error,
                )
            }
        }
        return adbRes
    }

    private suspend fun executeOpenUri(action: ControlAction.OpenUri): ControlActionResult {
        val adbRes = adbBackend.openUri(action.uri, action.packageName)
        if (adbRes.success) return adbRes

        return runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(action.uri)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (!action.packageName.isNullOrBlank()) {
                    setPackage(action.packageName)
                }
            }
            appContext.startActivity(intent)
            ControlActionResult(success = true, summary = "Opened URI", via = "android_intent")
        }.getOrElse { e ->
            ControlActionResult(
                success = false,
                summary = "Failed to open URI",
                via = "android_intent",
                error = e.message ?: adbRes.error,
            )
        }
    }

    private fun dispatchMediaKey(audioManager: AudioManager, keyCode: Int) {
        val now = SystemClock.uptimeMillis()
        audioManager.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0))
        audioManager.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0))
    }

    private fun isVianImeEnabled(): Boolean {
        return runCatching {
            val imm = appContext.getSystemService(InputMethodManager::class.java) ?: return false
            val targetCls = VianAdbIme::class.java.name
            imm.enabledInputMethodList.any { info ->
                info.packageName == appContext.packageName && info.serviceName == targetCls
            }
        }.getOrDefault(false)
    }

    private fun readDisplaySize(): Pair<Int, Int> {
        return runCatching {
            val wm = appContext.getSystemService(WindowManager::class.java) ?: return 1920 to 1080
            val bounds = wm.currentWindowMetrics.bounds
            bounds.width().coerceAtLeast(1) to bounds.height().coerceAtLeast(1)
        }.getOrDefault(1920 to 1080)
    }

    private fun currentModeFast(): ControlBackendMode {
        val adb = adbBackend.isConnected
        val a11y = VianAccessibilityService.connected.value && VianAccessibilityService.current() != null
        return when {
            adb && a11y -> ControlBackendMode.ADB_AND_ACCESSIBILITY
            adb -> ControlBackendMode.ADB_ONLY
            a11y -> ControlBackendMode.ACCESSIBILITY_ONLY
            else -> ControlBackendMode.UNAVAILABLE
        }
    }

    companion object {
        private const val APP_CACHE_TTL_MS = 30_000L
    }
}
