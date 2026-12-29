package com.vian.agent.core.control

/**
 * Pure-Kotlin safety classifier for Car Skydive & Local ADB infotainment control.
 *
 * Three-tier enforcement:
 * - [SafetyVerdict.Block]: Hard-blocked regardless of driving state or confirmation
 *   (destructive system commands, vehicle actuation / ADAS disabling, power-off/reboot, shell injection).
 * - [SafetyVerdict.RequireConfirm]: Requires explicit touch confirmation when parked;
 *   automatically escalates to [SafetyVerdict.Block] ("DriveRestricted") while driving.
 * - [SafetyVerdict.Allow]: Safe infotainment actions (navigation, media, weather, HVAC view, back/home).
 */
sealed interface SafetyVerdict {
    data object Allow : SafetyVerdict
    data class RequireConfirm(val reason: String) : SafetyVerdict
    data class Block(val reason: String) : SafetyVerdict
}

object ControlSafetyGuard {

    private val HARD_BLOCK_SHELL_PATTERNS = listOf(
        Regex("""\b(reboot|poweroff|halt|kexec|fastboot)\b""", RegexOption.IGNORE_CASE),
        Regex("""\b(su|sudo|doas|runuser)\b""", RegexOption.IGNORE_CASE),
        Regex("""\bdd\s+if=""", RegexOption.IGNORE_CASE),
        Regex("""\brm\s+-[a-zA-Z]*[rf][a-zA-Z]*\b""", RegexOption.IGNORE_CASE),
        Regex("""\b(mkfs|mknod|mount|umount|insmod|rmmod|modprobe|devmem|sendevent)\b""", RegexOption.IGNORE_CASE),
        Regex("""\bflash\b""", RegexOption.IGNORE_CASE),
        Regex("""\bpm\s+(uninstall|disable|disable-user|clear)\b""", RegexOption.IGNORE_CASE),
        Regex("""\bcmd\s+(car_service|vehicle|vhal)\b""", RegexOption.IGNORE_CASE),
        Regex("""\bservice\s+call\b""", RegexOption.IGNORE_CASE),
    )

    private val SHELL_METACHAR_REGEX = Regex("""[;&|`$]|\$\(|\r|\n""")

    private val HARD_BLOCK_NODE_KEYWORDS = listOf(
        "恢复出厂", "出厂设置", "格式化", "清除所有数据", "重启车机", "强制重启", "整车下电", "车辆断电", "熄火",
        "挂挡", "换挡", "电子手刹", "驻车制动", "紧急制动", "关闭esp", "关闭esc", "关闭aeb", "关闭abs",
        "卸载", "停用系统",
        "factory reset", "master clear", "wipe data", "reboot", "power off", "uninstall",
        "disable esp", "disable esc", "disable aeb", "disable abs", "epb",
    )

    private val SENSITIVE_CALL_KEYWORDS = listOf(
        "拨打", "呼叫", "打电话", "重拨", "拨号", "语音通话", "视频通话", "call", "dial",
    )

    private val SENSITIVE_MESSAGE_KEYWORDS = listOf(
        "发送", "发消息", "发微信", "群发", "确认发送", "send message", "send",
    )

    private val SENSITIVE_PAYMENT_KEYWORDS = listOf(
        "支付", "付款", "立即支付", "确认支付", "免密支付", "结算", "下单", "购买", "充值", "转账", "发红包",
        "pay now", "checkout", "confirm payment", "purchase", "transfer",
    )

    private val SENSITIVE_DELETE_KEYWORDS = listOf(
        "删除", "清空", "注销账号", "退出登录", "解除绑定", "清除记录",
        "delete", "remove all", "clear data", "erase", "sign out", "log out",
    )

    private val SENSITIVE_VEHICLE_SETTINGS_KEYWORDS = listOf(
        "车门锁", "解锁车门", "尾门", "后备箱", "车窗", "天窗", "大灯", "远光灯", "儿童锁",
        "驾驶模式", "能量回收", "辅助驾驶", "车道保持", "车道偏离", "碰撞预警", "主动刹车",
        "系统升级", "ota升级", "蓝牙开关", "车载热点", "重置网络",
        "child lock", "trunk", "sunroof", "headlight", "drive mode", "adas", "lane keep", "ota",
    )

    private val SENSITIVE_PASSWORD_KEYWORDS = listOf(
        "密码", "支付密码", "银行卡", "验证码", "password", "pin", "passcode", "cvv",
    )

    private val SETTINGS_PACKAGES = setOf(
        "com.sgmw.vehiclesettings",
        "com.sgmw.systemsettings",
        "com.android.settings",
    )

    private val MESSAGING_PACKAGES = setOf(
        "com.tencent.mm",
        "com.tencent.wecar",
        "com.sgmw.messagecenter",
        "com.sgmw.phone",
        "com.android.mms",
    )

    private val PHONE_PACKAGES = setOf(
        "com.sgmw.phone",
        "com.android.dialer",
        "com.android.car.dialer",
    )

    private val BLOCKED_KEY_EVENTS = setOf(
        "POWER", "KEYCODE_POWER", "26",
        "SLEEP", "KEYCODE_SLEEP", "223",
        "SOFT_SLEEP", "KEYCODE_SOFT_SLEEP", "276",
    )

    private val SENSITIVE_KEY_EVENTS = setOf(
        "CALL", "KEYCODE_CALL", "5",
    )

    /**
     * Validates a raw shell command string before execution. Always hard-blocks destructive
     * commands, privilege escalation, system package removal, or shell chaining injection.
     */
    fun evaluateRawShell(command: String): SafetyVerdict {
        val trimmed = command.trim()
        if (trimmed.isEmpty()) return SafetyVerdict.Block("Empty shell command")
        if (SHELL_METACHAR_REGEX.containsMatchIn(trimmed)) {
            return SafetyVerdict.Block("Shell metacharacters/injection blocked")
        }
        for (pattern in HARD_BLOCK_SHELL_PATTERNS) {
            val match = pattern.find(trimmed)
            if (match != null) {
                return SafetyVerdict.Block("Destructive or privileged command blocked: ${match.value}")
            }
        }
        return SafetyVerdict.Allow
    }

    fun evaluate(
        action: ControlAction,
        targetNode: UiTreeNode? = null,
        topPackage: String? = null,
        isDriveRestricted: Boolean = false,
    ): SafetyVerdict {
        val rawVerdict = when (action) {
            is ControlAction.Wait -> SafetyVerdict.Allow
            is ControlAction.MediaControl -> SafetyVerdict.Allow
            is ControlAction.Swipe -> SafetyVerdict.Allow
            is ControlAction.KeyEvent -> evaluateKeyEvent(action.keyNameOrCode)
            is ControlAction.LaunchApp -> evaluateLaunchApp(action)
            is ControlAction.OpenUri -> evaluateOpenUri(action)
            is ControlAction.InputText -> evaluateInputText(action, targetNode)
            is ControlAction.Tap -> evaluatePointer(action.label, targetNode, topPackage)
            is ControlAction.TapElement -> evaluatePointer(action.label, targetNode, topPackage)
            is ControlAction.LongPress -> evaluatePointer(action.label, targetNode, topPackage)
        }

        return if (rawVerdict is SafetyVerdict.RequireConfirm && isDriveRestricted) {
            SafetyVerdict.Block("DriveRestricted: ${rawVerdict.reason}")
        } else {
            rawVerdict
        }
    }

    private fun evaluateKeyEvent(keyNameOrCode: String): SafetyVerdict {
        val norm = keyNameOrCode.trim().uppercase()
        if (norm.isEmpty()) return SafetyVerdict.Block("Empty keyevent")
        if (SHELL_METACHAR_REGEX.containsMatchIn(norm)) {
            return SafetyVerdict.Block("Invalid keyevent characters")
        }
        if (norm in BLOCKED_KEY_EVENTS) {
            return SafetyVerdict.Block("Power/sleep keyevent blocked: $norm")
        }
        if (norm in SENSITIVE_KEY_EVENTS) {
            return SafetyVerdict.RequireConfirm("发起通话按键需要确认 ($norm)")
        }
        return SafetyVerdict.Allow
    }

    private fun evaluateLaunchApp(action: ControlAction.LaunchApp): SafetyVerdict {
        val combined = "${action.queryOrPackage} ${action.activity.orEmpty()}".trim()
        if (SHELL_METACHAR_REGEX.containsMatchIn(combined)) {
            return SafetyVerdict.Block("Invalid characters in app launch target")
        }
        val lower = combined.lowercase()
        if (lower.contains("uninstall") || lower.contains("factoryreset") || lower.contains("masterclear")) {
            return SafetyVerdict.Block("Destructive app action blocked")
        }
        val resolved = CarAppCatalog.resolve(action.queryOrPackage)
        val pkg = resolved?.packageName ?: action.queryOrPackage.substringBefore('/').trim()
        if (pkg in PHONE_PACKAGES) {
            return SafetyVerdict.RequireConfirm("打开电话应用涉及通话操作")
        }
        return SafetyVerdict.Allow
    }

    private fun evaluateOpenUri(action: ControlAction.OpenUri): SafetyVerdict {
        val uri = action.uri.trim()
        if (uri.isEmpty()) return SafetyVerdict.Block("Empty URI")
        if (SHELL_METACHAR_REGEX.containsMatchIn(uri)) {
            return SafetyVerdict.Block("Shell metacharacters in URI blocked")
        }
        val lower = uri.lowercase()
        if (lower.startsWith("file:///dev") || lower.startsWith("javascript:") || lower.startsWith("su:")) {
            return SafetyVerdict.Block("Unsafe URI scheme blocked")
        }
        if (lower.contains("uninstall") || lower.contains("master_clear") || lower.contains("factory_reset")) {
            return SafetyVerdict.Block("Destructive URI blocked")
        }
        if (lower.startsWith("tel:") || lower.startsWith("callto:")) {
            return SafetyVerdict.RequireConfirm("拨打电话需要确认")
        }
        if (lower.startsWith("sms:") || lower.startsWith("smsto:") || lower.startsWith("mailto:")) {
            return SafetyVerdict.RequireConfirm("发送短信或邮件需要确认")
        }
        if (lower.startsWith("alipays:") || lower.startsWith("weixin://wxpay")) {
            return SafetyVerdict.RequireConfirm("支付操作需要确认")
        }
        return SafetyVerdict.Allow
    }

    private fun evaluateInputText(action: ControlAction.InputText, targetNode: UiTreeNode?): SafetyVerdict {
        val nodeText = collectNodeCorpus(targetNode, "")
        if (SENSITIVE_PASSWORD_KEYWORDS.any { nodeText.contains(it) }) {
            return SafetyVerdict.RequireConfirm("向密码或敏感输入框填写内容需要确认")
        }
        return SafetyVerdict.Allow
    }

    private fun evaluatePointer(
        actionLabel: String,
        targetNode: UiTreeNode?,
        topPackage: String?,
    ): SafetyVerdict {
        val corpus = collectNodeCorpus(targetNode, actionLabel)
        if (corpus.isBlank()) return SafetyVerdict.Allow

        for (kw in HARD_BLOCK_NODE_KEYWORDS) {
            if (corpus.contains(kw)) {
                return SafetyVerdict.Block("禁止执行高危/破坏性车辆或系统操作: $kw")
            }
        }

        if (SENSITIVE_PAYMENT_KEYWORDS.any { corpus.contains(it) }) {
            return SafetyVerdict.RequireConfirm("支付或下单操作需要人工确认")
        }
        if (SENSITIVE_DELETE_KEYWORDS.any { corpus.contains(it) }) {
            return SafetyVerdict.RequireConfirm("删除数据或退出账号需要人工确认")
        }
        if (SENSITIVE_CALL_KEYWORDS.any { corpus.contains(it) }) {
            return SafetyVerdict.RequireConfirm("拨打电话操作需要人工确认")
        }

        val effectivePkg = targetNode?.packageName?.ifBlank { topPackage.orEmpty() } ?: topPackage.orEmpty()
        if (SENSITIVE_MESSAGE_KEYWORDS.any { corpus.contains(it) }) {
            // Avoid false-blocking generic search boxes; require confirm in messaging apps or explicit send text.
            if (effectivePkg in MESSAGING_PACKAGES || corpus.contains("发消息") || corpus.contains("发微信") || corpus.contains("发送")) {
                return SafetyVerdict.RequireConfirm("发送消息需要人工确认")
            }
        }

        if (effectivePkg in SETTINGS_PACKAGES || SENSITIVE_VEHICLE_SETTINGS_KEYWORDS.any { corpus.contains(it) }) {
            val hit = SENSITIVE_VEHICLE_SETTINGS_KEYWORDS.firstOrNull { corpus.contains(it) }
            if (hit != null) {
                return SafetyVerdict.RequireConfirm("修改关键车辆或系统设置需要人工确认 ($hit)")
            }
        }

        return SafetyVerdict.Allow
    }

    private fun collectNodeCorpus(node: UiTreeNode?, actionLabel: String): String = buildString {
        if (actionLabel.isNotBlank()) append(actionLabel).append(' ')
        if (node != null) {
            if (node.text.isNotBlank()) append(node.text).append(' ')
            if (node.contentDesc.isNotBlank()) append(node.contentDesc).append(' ')
            if (node.shortResourceId.isNotBlank()) append(node.shortResourceId).append(' ')
        }
    }.trim().lowercase()
}
