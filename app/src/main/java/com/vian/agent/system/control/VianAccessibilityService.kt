package com.vian.agent.system.control

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.view.Display
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.annotation.RequiresApi
import com.vian.agent.core.control.UiBounds
import com.vian.agent.core.control.UiTreeParser
import com.vian.agent.core.control.UiTreeSnapshot
import com.vian.agent.core.control.UiTreeSource
import com.vian.agent.system.displaySizePx
import kotlin.coroutines.resume
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/**
 * In-process AccessibilityService for Vian Car Skydive:
 * - ~10ms multi-window UI tree capture excluding Vian's own package dynamically (`packageName`).
 * - Fallback gesture injection (`performTap`, `performLongPress`, `performSwipe`) and global actions.
 * - Tier-1 Unicode/CJK text injection via `ACTION_SET_TEXT`.
 * - API 30+ `takeScreenshot` fallback when Local ADB is unavailable.
 */
class VianAccessibilityService : AccessibilityService() {

    @Volatile
    private var lastObservedPackage: String = ""

    @Volatile
    private var lastObservedActivity: String = ""

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        _connected.value = true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val pkg = event.packageName?.toString().orEmpty()
            if (pkg.isNotBlank() && pkg != packageName && pkg != "com.android.systemui") {
                lastObservedPackage = pkg
                val cls = event.className?.toString().orEmpty()
                if (cls.isNotBlank() && !cls.startsWith("android.widget.") && !cls.startsWith("android.view.")) {
                    lastObservedActivity = cls
                }
            }
        }
    }

    override fun onInterrupt() {
        // No-op: service stays attached across transient interruptions.
    }

    override fun onUnbind(intent: Intent?): Boolean {
        if (instance === this) {
            instance = null
        }
        _connected.value = false
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (instance === this) {
            instance = null
        }
        _connected.value = false
        super.onDestroy()
    }

    fun captureUiTree(excludePackage: String = packageName): UiTreeSnapshot {
        val (displayW, displayH) = readDisplaySize()
        val rawNodes = mutableListOf<UiTreeParser.RawUiNode>()
        val roots = collectWindowRoots()
        val visitedCount = IntArray(1)

        for (root in roots) {
            traverseNode(
                node = root,
                excludePackage = excludePackage,
                out = rawNodes,
                visitedCount = visitedCount,
                depth = 0,
            )
        }

        val activeRootPkg = rootInActiveWindow?.packageName?.toString().orEmpty()
        val topPkg = when {
            activeRootPkg.isNotBlank() && activeRootPkg != excludePackage -> activeRootPkg
            lastObservedPackage.isNotBlank() -> lastObservedPackage
            else -> ""
        }
        val topAct = if (topPkg == lastObservedPackage) lastObservedActivity else ""

        return UiTreeParser.buildSnapshot(
            rawNodes = rawNodes,
            topPackage = topPkg,
            topActivity = topAct,
            displayWidth = displayW,
            displayHeight = displayH,
            source = UiTreeSource.ACCESSIBILITY,
            excludePackage = excludePackage,
        )
    }

    suspend fun performTap(x: Int, y: Int): Boolean {
        val path = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
        return dispatchSingleStroke(path, durationMs = 60L)
    }

    suspend fun performLongPress(x: Int, y: Int, durationMs: Long = 700L): Boolean {
        val clamped = durationMs.coerceIn(300L, 3_000L)
        val path = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
        return dispatchSingleStroke(path, durationMs = clamped)
    }

    suspend fun performSwipe(
        x1: Int,
        y1: Int,
        x2: Int,
        y2: Int,
        durationMs: Long = 350L,
    ): Boolean {
        val clamped = durationMs.coerceIn(100L, 3_000L)
        val path = Path().apply {
            moveTo(x1.toFloat(), y1.toFloat())
            lineTo(x2.toFloat(), y2.toFloat())
        }
        return dispatchSingleStroke(path, durationMs = clamped)
    }

    fun performSystemKey(keyNameOrCode: String): Boolean {
        val key = keyNameOrCode.trim().uppercase().removePrefix("KEYCODE_")
        val globalAction = when (key) {
            "BACK", "4" -> GLOBAL_ACTION_BACK
            "HOME", "3" -> GLOBAL_ACTION_HOME
            "RECENTS", "APP_SWITCH", "187" -> GLOBAL_ACTION_RECENTS
            "NOTIFICATIONS" -> GLOBAL_ACTION_NOTIFICATIONS
            "QUICK_SETTINGS" -> GLOBAL_ACTION_QUICK_SETTINGS
            else -> return false
        }
        return performGlobalAction(globalAction)
    }

    /**
     * Tier-1 Unicode/CJK text injection directly into an editable node via `ACTION_SET_TEXT`.
     */
    fun setTextOnNode(
        text: String,
        targetBounds: UiBounds? = null,
        resourceId: String? = null,
        clearExisting: Boolean = false,
        excludePackage: String = packageName,
    ): Boolean {
        val target = findEditableNode(targetBounds, resourceId, excludePackage) ?: return false
        target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)

        val finalText = if (clearExisting) {
            text
        } else {
            val existing = if (target.isShowingHintText) "" else target.text?.toString().orEmpty()
            if (existing.isEmpty()) text else existing + text
        }

        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, finalText)
        }
        return target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    /**
     * API 30+ `AccessibilityService.takeScreenshot` fallback when Local ADB `screencap` is offline.
     */
    suspend fun captureScreenshotBitmap(timeoutMs: Long = 4_000L): Bitmap? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return captureScreenshotApi30(timeoutMs)
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private suspend fun captureScreenshotApi30(timeoutMs: Long): Bitmap? {
        return withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine { cont ->
                runCatching {
                    takeScreenshot(
                        Display.DEFAULT_DISPLAY,
                        mainExecutor,
                        object : TakeScreenshotCallback {
                            override fun onSuccess(screenshot: ScreenshotResult) {
                                val bitmap = runCatching {
                                    val buffer = screenshot.hardwareBuffer
                                    try {
                                        val wrapped = Bitmap.wrapHardwareBuffer(buffer, screenshot.colorSpace)
                                        try {
                                            wrapped?.copy(Bitmap.Config.ARGB_8888, false)
                                        } finally {
                                            wrapped?.recycle()
                                        }
                                    } finally {
                                        buffer.close()
                                    }
                                }.getOrNull()
                                if (cont.isActive) cont.resume(bitmap)
                            }

                            override fun onFailure(errorCode: Int) {
                                if (cont.isActive) cont.resume(null)
                            }
                        },
                    )
                }.onFailure {
                    if (cont.isActive) cont.resume(null)
                }
            }
        }
    }

    private suspend fun dispatchSingleStroke(path: Path, durationMs: Long): Boolean {
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return withTimeoutOrNull(durationMs + 2_000L) {
            suspendCancellableCoroutine { cont ->
                val accepted = dispatchGesture(
                    gesture,
                    object : GestureResultCallback() {
                        override fun onCompleted(gestureDescription: GestureDescription?) {
                            if (cont.isActive) cont.resume(true)
                        }

                        override fun onCancelled(gestureDescription: GestureDescription?) {
                            if (cont.isActive) cont.resume(false)
                        }
                    },
                    null,
                )
                if (!accepted && cont.isActive) {
                    cont.resume(false)
                }
            }
        } ?: false
    }

    private fun collectWindowRoots(): List<AccessibilityNodeInfo> {
        val roots = mutableListOf<AccessibilityNodeInfo>()
        runCatching {
            val winList = windows
            if (!winList.isNullOrEmpty()) {
                for (w in winList) {
                    val r = w.root ?: continue
                    if (r.packageName?.toString() != packageName) {
                        roots.add(r)
                    }
                }
            }
        }
        if (roots.isEmpty()) {
            rootInActiveWindow?.let { r ->
                if (r.packageName?.toString() != packageName) {
                    roots.add(r)
                }
            }
        }
        return roots
    }

    private fun traverseNode(
        node: AccessibilityNodeInfo,
        excludePackage: String,
        out: MutableList<UiTreeParser.RawUiNode>,
        visitedCount: IntArray,
        depth: Int,
    ) {
        if (depth > MAX_TREE_DEPTH || visitedCount[0] >= MAX_TRAVERSED_NODES) return
        visitedCount[0]++

        val pkg = node.packageName?.toString().orEmpty()
        if (pkg == excludePackage) return

        val rect = Rect()
        node.getBoundsInScreen(rect)
        val bounds = UiBounds(rect.left, rect.top, rect.right, rect.bottom)
        val className = node.className?.toString().orEmpty()
        val editable = node.isEditable || className.contains("EditText", ignoreCase = true)

        out.add(
            UiTreeParser.RawUiNode(
                className = className,
                packageName = pkg,
                text = node.text?.toString().orEmpty().trim(),
                contentDesc = node.contentDescription?.toString().orEmpty().trim(),
                resourceId = node.viewIdResourceName.orEmpty().trim(),
                bounds = bounds,
                clickable = node.isClickable,
                editable = editable,
                scrollable = node.isScrollable,
                checkable = node.isCheckable,
                checked = isNodeChecked(node),
                enabled = node.isEnabled,
                focused = node.isFocused,
                visibleToUser = node.isVisibleToUser,
            ),
        )

        val count = node.childCount
        for (i in 0 until count) {
            val child = node.getChild(i) ?: continue
            traverseNode(child, excludePackage, out, visitedCount, depth + 1)
        }
    }

    private fun findEditableNode(
        targetBounds: UiBounds?,
        resourceId: String?,
        excludePackage: String,
    ): AccessibilityNodeInfo? {
        val roots = collectWindowRoots()

        // 1. Exact bounds / resourceId match if specified.
        if (targetBounds != null || !resourceId.isNullOrBlank()) {
            for (root in roots) {
                val matched = searchNode(root, excludePackage) { n ->
                    if (!n.isVisibleToUser) return@searchNode false
                    val isEditable = n.isEditable || n.className?.toString()?.contains("EditText", true) == true
                    if (!isEditable) return@searchNode false
                    val resMatches = !resourceId.isNullOrBlank() && n.viewIdResourceName == resourceId
                    val boundsMatches = targetBounds != null && run {
                        val r = Rect()
                        n.getBoundsInScreen(r)
                        kotlin.math.abs(r.left - targetBounds.left) <= 12 &&
                            kotlin.math.abs(r.top - targetBounds.top) <= 12 &&
                            kotlin.math.abs(r.right - targetBounds.right) <= 12 &&
                            kotlin.math.abs(r.bottom - targetBounds.bottom) <= 12
                    }
                    resMatches || boundsMatches
                }
                if (matched != null) return matched
            }
        }

        // 2. Currently input-focused editable node.
        rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.let { focused ->
            if (focused.packageName?.toString() != excludePackage &&
                (focused.isEditable || focused.className?.toString()?.contains("EditText", true) == true)
            ) {
                return focused
            }
        }

        // 3. First visible editable node in active window.
        for (root in roots) {
            val anyEditable = searchNode(root, excludePackage) { n ->
                n.isVisibleToUser && (n.isEditable || n.className?.toString()?.contains("EditText", true) == true)
            }
            if (anyEditable != null) return anyEditable
        }
        return null
    }

    private fun searchNode(
        node: AccessibilityNodeInfo,
        excludePackage: String,
        depth: Int = 0,
        predicate: (AccessibilityNodeInfo) -> Boolean,
    ): AccessibilityNodeInfo? {
        if (depth > MAX_TREE_DEPTH) return null
        if (node.packageName?.toString() == excludePackage) return null
        if (predicate(node)) return node
        val count = node.childCount
        for (i in 0 until count) {
            val child = node.getChild(i) ?: continue
            val hit = searchNode(child, excludePackage, depth + 1, predicate)
            if (hit != null) return hit
        }
        return null
    }

    @Suppress("DEPRECATION")
    private fun isNodeChecked(node: AccessibilityNodeInfo): Boolean = node.isChecked

    private fun readDisplaySize(): Pair<Int, Int> {
        return runCatching {
            val wm = getSystemService(WindowManager::class.java) ?: return 1920 to 1080
            wm.displaySizePx()
        }.getOrDefault(1920 to 1080)
    }

    companion object {
        private const val MAX_TREE_DEPTH = 40
        private const val MAX_TRAVERSED_NODES = 1200

        private val _connected = MutableStateFlow(false)
        val connected: StateFlow<Boolean> = _connected.asStateFlow()

        @Volatile
        private var instance: VianAccessibilityService? = null

        fun current(): VianAccessibilityService? = instance
    }
}
