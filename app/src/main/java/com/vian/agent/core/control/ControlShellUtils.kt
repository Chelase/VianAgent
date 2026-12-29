package com.vian.agent.core.control

/**
 * Pure-Kotlin helpers for safe ADB shell command formatting, non-destructive AccessibilityService
 * list merging, PNG validation, and `dumpsys window displays` foreground parsing.
 */
object ControlShellUtils {

    private val FOCUS_REGEX = Regex("""mCurrentFocus=Window\{[^\s]+\s+u\d+\s+([^\s}/]+)/([^\s}]+)\}""")
    private val FOCUSED_APP_REGEX = Regex("""mFocusedApp=ActivityRecord\{[^\s]+\s+u\d+\s+([^\s}/]+)/([^\s}]+)""")
    private val KEY_TOKEN_REGEX = Regex("""^[A-Za-z0-9_]+$""")
    private val COMPONENT_REGEX = Regex("""^[A-Za-z0-9_.$]+/[A-Za-z0-9_.$]+$""")
    private val PACKAGE_REGEX = Regex("""^[A-Za-z0-9_.]+$""")

    private val PNG_MAGIC = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47,
        0x0D, 0x0A, 0x1A, 0x0A,
    )

    /**
     * Merges [serviceComponent] into Android's colon-separated `enabled_accessibility_services`
     * setting WITHOUT overwriting existing services (such as OEM voice assistants like
     * `com.aispeech.lyra.daemon/...`).
     */
    fun mergeAccessibilityServices(existing: String?, serviceComponent: String): String {
        val target = serviceComponent.trim()
        require(target.isNotEmpty()) { "serviceComponent must not be blank" }

        val cleaned = existing?.trim().orEmpty()
        if (cleaned.isEmpty() || cleaned.equals("null", ignoreCase = true)) {
            return target
        }

        val items = cleaned.split(':')
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }

        val targetPkg = target.substringBefore('/')
        val targetShort = if (target.contains("/$targetPkg.")) {
            "$targetPkg/.${target.substringAfter("/$targetPkg.")}"
        } else {
            target
        }

        val alreadyPresent = items.any { it == target || it == targetShort }
        return if (alreadyPresent) {
            items.joinToString(":")
        } else {
            (items + target).joinToString(":")
        }
    }

    /**
     * Parses `topPackage` and `topActivity` from `dumpsys window displays` output.
     */
    fun parseForegroundWindow(dumpsysOutput: String): Pair<String, String> {
        val focusMatch = FOCUS_REGEX.find(dumpsysOutput)
        if (focusMatch != null) {
            val pkg = focusMatch.groupValues[1]
            val act = focusMatch.groupValues[2]
            if (pkg != "StatusBar" && pkg != "NavigationBar" && pkg != "DockBar") {
                return pkg to act
            }
        }
        val appMatch = FOCUSED_APP_REGEX.find(dumpsysOutput)
        if (appMatch != null) {
            return appMatch.groupValues[1] to appMatch.groupValues[2]
        }
        return "" to ""
    }

    fun isValidPng(bytes: ByteArray): Boolean {
        if (bytes.size < PNG_MAGIC.size) return false
        for (i in PNG_MAGIC.indices) {
            if (bytes[i] != PNG_MAGIC[i]) return false
        }
        return true
    }

    fun isPureAsciiPrintable(text: String): Boolean =
        text.all { ch -> ch.code in 0x20..0x7E }

    /**
     * Escapes printable ASCII text for `adb shell input text <escaped>`.
     */
    fun escapeForInputText(text: String): String {
        val sb = StringBuilder(text.length * 2)
        for (ch in text) {
            when (ch) {
                ' ' -> sb.append("%s")
                '\\', '"', '\'', '&', '|', ';', '<', '>', '(', ')', '$', '`', '*', '?', '#', '~', '!' -> {
                    sb.append('\\').append(ch)
                }

                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    /** POSIX single-quote escaping safe for `/system/bin/sh`. */
    fun singleQuote(value: String): String = "'${value.replace("'", "'\"'\"'")}'"

    fun isSafeKeyToken(token: String): Boolean = KEY_TOKEN_REGEX.matches(token.trim())

    fun isSafeComponent(component: String): Boolean = COMPONENT_REGEX.matches(component.trim())

    fun isSafePackageName(pkg: String): Boolean = PACKAGE_REGEX.matches(pkg.trim())

    /** Normalizes common key names to Android `input keyevent` token names or numeric codes. */
    fun normalizeKeyEventToken(keyNameOrCode: String): String? {
        val raw = keyNameOrCode.trim().uppercase()
        if (!isSafeKeyToken(raw)) return null
        if (raw.all { it.isDigit() }) return raw
        if (raw.startsWith("KEYCODE_")) return raw
        return when (raw) {
            "HOME", "BACK", "ENTER", "DEL", "TAB", "SPACE", "ESCAPE", "SEARCH",
            "RECENTS", "APP_SWITCH", "MENU", "PASTE",
            "DPAD_UP", "DPAD_DOWN", "DPAD_LEFT", "DPAD_RIGHT", "DPAD_CENTER",
            "MEDIA_PLAY_PAUSE", "MEDIA_PLAY", "MEDIA_PAUSE", "MEDIA_STOP",
            "MEDIA_NEXT", "MEDIA_PREVIOUS", "VOLUME_UP", "VOLUME_DOWN", "VOLUME_MUTE",
            "MUTE", "CALL", "ENDCALL",
            -> {
                val mapped = when (raw) {
                    "RECENTS" -> "APP_SWITCH"
                    "MUTE" -> "VOLUME_MUTE"
                    else -> raw
                }
                "KEYCODE_$mapped"
            }

            else -> "KEYCODE_$raw"
        }
    }
}
