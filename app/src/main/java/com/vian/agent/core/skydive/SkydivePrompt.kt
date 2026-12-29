package com.vian.agent.core.skydive

import com.vian.agent.core.tools.ToolJsonRepair
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** 模型单步决策结果。 */
sealed interface SkydiveDecision {
    val thought: String

    data class Perform(
        val action: SkydiveDeviceAction,
        override val thought: String = "",
        val narration: String = "",
    ) : SkydiveDecision

    data class Finish(
        val summary: String,
        override val thought: String = "",
    ) : SkydiveDecision

    data class AskUser(
        val prompt: String,
        override val thought: String = "",
    ) : SkydiveDecision

    data class RequestVision(
        val reason: String = "",
        override val thought: String = "",
    ) : SkydiveDecision
}

/** 构造单步观测提示词所需的上下文快照。 */
data class SkydiveObservationContext(
    val goal: String,
    val appHint: String? = null,
    val step: Int,
    val maxSteps: Int,
    val screen: SkydiveScreenState,
    val history: List<SkydiveStepRecord> = emptyList(),
    val steeringInstruction: String? = null,
    val reflectionHint: String? = null,
    val isDriveRestricted: Boolean = false,
    val hasScreenshot: Boolean = false,
    val blackScreenDetected: Boolean = false,
    val maxNodesInPrompt: Int = 60,
)

/**
 * Car Skydive 提示词组装与响应 JSON 解析器。
 *
 * 遵循三项车机原则：
 * 1. Shortcut-First：能用 `launch_app` / `media_control` / `open_uri` 一步直达，绝不绕多步点击；
 * 2. Semantic-First：优先按语义树 `[id]` 用 `tap_element` / `input_text`；
 * 3. Vision/SoM Fallback：树稀疏或卡滞时结合截图坐标（支持 0..1000 归一化或物理像素）定位。
 */
object SkydivePrompt {

    fun systemPrompt(): String = """
你是 Vian Car Skydive，运行在车载 Android 车机上的实时屏幕操控智能体。
每一步你会收到当前车机前台应用、界面语义元素列表（有时附带屏幕截图或编号框）以及历史操作记录，你需要决定下一步唯一动作。

### 核心策略（必须遵守）
1. **快捷直达优先（Shortcut-First）**：
   - 打开应用优先用 `launch_app`（直接填中文名或包名，如“高德导航”“QQ音乐”“空调”“天气”“车辆设置”“系统设置”“蓝牙电话”“桌面”“浏览器”），不要在桌面一页页翻找图标。
   - 媒体播放控制优先用 `media_control`（play_pause/play/pause/next/previous/mute/volume_up/volume_down/volume_set）。
   - 有明确深链时优先用 `open_uri`。
2. **语义元素优先（Semantic-First）**：
   - 点击按钮/列表项优先用 `tap_element` 并传入元素列表里的整数 `element_id`。
   - 输入中文或英文优先用 `input_text`（支持直接输入中文，可带 `element_id`、`clear_first`、`submit`）。
3. **视觉与坐标兜底（Vision / SoM）**：
   - 仅在元素列表缺失（如地图画布、WebView、自定义控件）或已附带截图时，使用 `tap` / `long_press` / `swipe`。
   - 坐标默认使用屏幕物理像素；也可设 `"normalized": true` 传入 `0..1000` 归一化坐标。
   - 若当前未附带截图且元素信息不足以定位，可返回 `request_vision` 请求看一眼屏幕截图。
4. **安全与驾驶约束**：
   - 严禁执行破坏性操作（重启、卸载、清空数据、修改挡位/刹车/ADAS等车辆底盘安全项）。
   - 遇到付款、发消息、拨号、多条路线/联系人不明确等情况，驾驶中不可强行继续，应使用 `ask_user` 或等待车主决定。
5. **验证完成后立即结束**：
   - 一旦当前界面已经确认达成用户目标，立刻返回 `finish`，不要多余操作。

### 输出格式（严格只输出单个 JSON 对象，不要包含额外解释）
```json
{"thought":"简短推理","narration":"给车主看的简短中文播报（不超过18字）","action":"动作名","params":{...}}
```

### 支持的 action 与 params
- `tap_element`: `{"element_id": 12}`
- `tap`: `{"x": 960, "y": 540, "normalized": false}`
- `long_press`: `{"x": 960, "y": 540, "duration_ms": 600, "normalized": false}`
- `swipe`: `{"x1": 960, "y1": 800, "x2": 960, "y2": 260, "duration_ms": 350, "normalized": false}`
- `input_text`: `{"text": "虹桥火车站", "element_id": 5, "clear_first": false, "submit": true}`
- `keyevent`: `{"key": "BACK|HOME|RECENTS|ENTER|MEDIA_PLAY_PAUSE|MEDIA_NEXT|MEDIA_PREVIOUS|VOLUME_UP|VOLUME_DOWN|MUTE"}`
- `launch_app`: `{"app": "高德导航"}`
- `open_uri`: `{"uri": "androidauto://..."}`
- `media_control`: `{"command": "play_pause|play|pause|next|previous|mute|volume_up|volume_down|volume_set", "volume": 8}`
- `wait`: `{"duration_ms": 1000}`
- `request_vision`: `{"reason": "需要查看屏幕内容"}`
- `ask_user`: `{"prompt": "要问车主的简短问题"}`
- `finish`: `{"summary": "已完成结果的简短中文总结"}`
    """.trimIndent()

    fun formatObservation(ctx: SkydiveObservationContext): String = buildString {
        appendLine("任务目标：${ctx.goal}")
        ctx.appHint?.takeIf { it.isNotBlank() }?.let { appendLine("目标应用提示：$it") }
        appendLine("当前进度：第 ${ctx.step}/${ctx.maxSteps} 步")
        appendLine("车辆状态：${if (ctx.isDriveRestricted) "行驶受限（需确认的敏感操作将被拦截）" else "驻车（允许必要的触屏确认）"}")
        appendLine()

        val s = ctx.screen
        appendLine("## 当前屏幕")
        appendLine("- 前台应用：${s.topPackage.ifBlank { "unknown" }}${if (s.topActivity.isNotBlank()) " / ${s.topActivity}" else ""}")
        append("- 分辨率：${s.displayWidth}x${s.displayHeight}")
        s.safeViewport?.takeIf { !it.isEmpty }?.let { vp ->
            append(" | 应用安全视口：[${vp.left},${vp.top},${vp.right},${vp.bottom}]")
        }
        appendLine(" | 来源：${s.source}")
        when {
            ctx.hasScreenshot -> {
                val somNote = if (s.screenshot?.somAnnotated == true) "（含元素编号框）" else ""
                appendLine("- 视觉截图：已附带本帧截图$somNote，可结合画面与坐标定位。")
            }

            ctx.blackScreenDetected -> {
                appendLine("- 视觉截图：当前画面受安全保护呈黑屏，已省略截图，请依赖语义元素或快捷指令。")
            }

            else -> {
                appendLine("- 视觉截图：未附带（如需查看画面，可输出 request_vision）。")
            }
        }
        appendLine()

        appendLine("## 语义元素列表（共 ${s.nodes.size} 项）")
        if (s.nodes.isEmpty()) {
            appendLine("（当前未提取到可用界面元素）")
        } else {
            val displayed = s.nodes.take(ctx.maxNodesInPrompt)
            displayed.forEach { node ->
                appendLine(formatNodeLine(node))
            }
            if (s.nodes.size > displayed.size) {
                appendLine("... 其余 ${s.nodes.size - displayed.size} 项已折叠")
            }
        }

        if (ctx.history.isNotEmpty()) {
            appendLine()
            appendLine("## 近期操作历史")
            ctx.history.forEach { rec ->
                appendLine("- 第${rec.step}步 [${rec.topPackage.ifBlank { "?" }}] ${rec.actionSummary} -> ${rec.outcome}")
            }
        }

        ctx.steeringInstruction?.takeIf { it.isNotBlank() }?.let { steer ->
            appendLine()
            appendLine("## 车主中途最新指令（最高优先级，请立即按此调整）")
            appendLine(steer)
        }

        ctx.reflectionHint?.takeIf { it.isNotBlank() }?.let { hint ->
            appendLine()
            appendLine("## 卡滞/纠错反思提示")
            appendLine(hint)
        }

        appendLine()
        append("请输出下一步决策 JSON：")
    }

    fun formatNodeLine(node: SkydiveNode): String = buildString {
        append("[")
        append(node.id)
        append("] ")
        append(node.shortClassName)
        if (node.text.isNotBlank()) {
            append(" \"")
            append(sanitizeInline(node.text, 48))
            append("\"")
        }
        if (node.contentDesc.isNotBlank() && node.contentDesc != node.text) {
            append(" desc=\"")
            append(sanitizeInline(node.contentDesc, 40))
            append("\"")
        }
        if (node.shortResourceId.isNotBlank()) {
            append(" id=")
            append(node.shortResourceId)
        }
        val b = node.bounds
        append(" (")
        append(b.left)
        append(',')
        append(b.top)
        append(',')
        append(b.right)
        append(',')
        append(b.bottom)
        append(')')

        val flags = buildList {
            if (node.clickable) add("click")
            if (node.editable) add("edit")
            if (node.scrollable) add("scroll")
            if (node.checkable) add(if (node.checked) "checked" else "unchecked")
            if (node.focused) add("focused")
            if (!node.enabled) add("disabled")
        }
        if (flags.isNotEmpty()) {
            append(" [")
            append(flags.joinToString(","))
            append(']')
        }
    }

    /**
     * 容错解析模型输出的 JSON 决策。
     * 支持 markdown 代码围栏、前后夹带中文说明、尾逗号、缺尾括号，以及扁平/嵌套 `params`。
     */
    fun parseDecision(raw: String, screen: SkydiveScreenState? = null): SkydiveDecision? {
        val root = extractJsonObject(raw) ?: return null
        val actionName = root.str("action", "type", "tool")?.trim()?.lowercase() ?: return null
        val params = (root["params"] as? JsonObject) ?: (root["arguments"] as? JsonObject) ?: root
        val thought = root.str("thought", "reasoning").orEmpty().trim()
        val narration = root.str("narration", "status", "status_text").orEmpty().trim()

        fun mergedStr(vararg keys: String): String? = params.str(*keys) ?: root.str(*keys)
        fun mergedInt(vararg keys: String): Int? = params.intVal(*keys) ?: root.intVal(*keys)
        fun mergedLong(vararg keys: String): Long? = params.longVal(*keys) ?: root.longVal(*keys)
        fun mergedBool(vararg keys: String): Boolean? = params.boolVal(*keys) ?: root.boolVal(*keys)

        return when (actionName) {
            "tap_element", "click_element" -> {
                val id = mergedInt("element_id", "id", "node_id") ?: return null
                if (id <= 0) return null
                val labelHint = mergedStr("label", "text") ?: screen?.findNode(id)?.label
                SkydiveDecision.Perform(
                    action = SkydiveDeviceAction.TapElement(elementId = id, labelHint = labelHint),
                    thought = thought,
                    narration = narration,
                )
            }

            "tap", "click" -> {
                val x = mergedInt("x") ?: return null
                val y = mergedInt("y") ?: return null
                if (x < 0 || y < 0) return null
                val normalized = mergedBool("normalized") ?: false
                SkydiveDecision.Perform(
                    action = SkydiveDeviceAction.Tap(x = x, y = y, normalized = normalized),
                    thought = thought,
                    narration = narration,
                )
            }

            "long_press", "longpress" -> {
                val x = mergedInt("x") ?: return null
                val y = mergedInt("y") ?: return null
                if (x < 0 || y < 0) return null
                val duration = (mergedLong("duration_ms", "duration") ?: 600L).coerceIn(300L, 3_000L)
                val normalized = mergedBool("normalized") ?: false
                SkydiveDecision.Perform(
                    action = SkydiveDeviceAction.LongPress(
                        x = x,
                        y = y,
                        durationMs = duration,
                        normalized = normalized,
                    ),
                    thought = thought,
                    narration = narration,
                )
            }

            "swipe", "scroll" -> {
                val x1 = mergedInt("x1", "start_x") ?: return null
                val y1 = mergedInt("y1", "start_y") ?: return null
                val x2 = mergedInt("x2", "end_x") ?: return null
                val y2 = mergedInt("y2", "end_y") ?: return null
                if (x1 < 0 || y1 < 0 || x2 < 0 || y2 < 0) return null
                val duration = (mergedLong("duration_ms", "duration") ?: 350L).coerceIn(100L, 2_000L)
                val normalized = mergedBool("normalized") ?: false
                SkydiveDecision.Perform(
                    action = SkydiveDeviceAction.Swipe(
                        x1 = x1,
                        y1 = y1,
                        x2 = x2,
                        y2 = y2,
                        durationMs = duration,
                        normalized = normalized,
                    ),
                    thought = thought,
                    narration = narration,
                )
            }

            "input_text", "type", "set_text" -> {
                val text = mergedStr("text", "value", "content")?.takeIf { it.isNotEmpty() } ?: return null
                val elementId = mergedInt("element_id", "id")?.takeIf { it > 0 }
                val clearFirst = mergedBool("clear_first", "clear") ?: false
                val submit = mergedBool("submit", "enter") ?: false
                SkydiveDecision.Perform(
                    action = SkydiveDeviceAction.InputText(
                        text = text,
                        elementId = elementId,
                        clearFirst = clearFirst,
                        submit = submit,
                    ),
                    thought = thought,
                    narration = narration,
                )
            }

            "keyevent", "key_event", "press_key", "key" -> {
                val key = mergedStr("key", "keycode", "name")?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
                    ?: return null
                SkydiveDecision.Perform(
                    action = SkydiveDeviceAction.KeyEvent(key = key),
                    thought = thought,
                    narration = narration,
                )
            }

            "launch_app", "open_app" -> {
                val app = mergedStr("app", "package", "package_name", "name")?.trim()?.takeIf { it.isNotEmpty() }
                    ?: return null
                SkydiveDecision.Perform(
                    action = SkydiveDeviceAction.LaunchApp(appQuery = app),
                    thought = thought,
                    narration = narration,
                )
            }

            "open_uri", "open_url", "deep_link" -> {
                val uri = mergedStr("uri", "url")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
                SkydiveDecision.Perform(
                    action = SkydiveDeviceAction.OpenUri(uri = uri),
                    thought = thought,
                    narration = narration,
                )
            }

            "media_control", "media" -> {
                val cmdRaw = mergedStr("command", "cmd", "media_action") ?: return null
                val command = SkydiveMediaCommand.parse(cmdRaw) ?: return null
                val volume = mergedInt("volume", "level")
                if (command == SkydiveMediaCommand.VOLUME_SET && volume == null) return null
                SkydiveDecision.Perform(
                    action = SkydiveDeviceAction.MediaControl(command = command, volume = volume),
                    thought = thought,
                    narration = narration,
                )
            }

            "wait", "sleep" -> {
                val duration = (mergedLong("duration_ms", "ms", "duration") ?: 1_000L).coerceIn(200L, 5_000L)
                SkydiveDecision.Perform(
                    action = SkydiveDeviceAction.Wait(durationMs = duration),
                    thought = thought,
                    narration = narration,
                )
            }

            "request_vision", "need_screenshot", "screenshot" -> {
                val reason = mergedStr("reason", "message").orEmpty().ifBlank { "请求截图确认画面" }
                SkydiveDecision.RequestVision(reason = reason, thought = thought)
            }

            "ask_user", "ask", "handoff" -> {
                val prompt = mergedStr("prompt", "question", "message")?.trim()?.takeIf { it.isNotEmpty() }
                    ?: return null
                SkydiveDecision.AskUser(prompt = prompt, thought = thought)
            }

            "finish", "done", "complete" -> {
                val summary = mergedStr("summary", "message", "result")?.trim()?.takeIf { it.isNotEmpty() }
                    ?: narration.ifBlank { "操作已完成" }
                SkydiveDecision.Finish(summary = summary, thought = thought)
            }

            else -> null
        }
    }

    /** 把归一化坐标（0..1000）或物理坐标转换为合法的屏幕像素点。 */
    fun resolvePoint(
        x: Int,
        y: Int,
        normalized: Boolean,
        displayWidth: Int,
        displayHeight: Int,
    ): Pair<Int, Int> {
        val safeW = displayWidth.coerceAtLeast(1)
        val safeH = displayHeight.coerceAtLeast(1)
        return if (normalized) {
            val px = ((x.coerceIn(0, 1000).toLong() * safeW) / 1000L).toInt().coerceIn(0, safeW - 1)
            val py = ((y.coerceIn(0, 1000).toLong() * safeH) / 1000L).toInt().coerceIn(0, safeH - 1)
            px to py
        } else {
            x.coerceIn(0, safeW - 1) to y.coerceIn(0, safeH - 1)
        }
    }

    private fun extractJsonObject(raw: String): JsonObject? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        ToolJsonRepair.parseArguments(trimmed)?.let { return it }
        val firstBrace = trimmed.indexOf('{')
        if (firstBrace < 0) return null
        val lastBrace = trimmed.lastIndexOf('}')
        if (lastBrace > firstBrace) {
            ToolJsonRepair.parseArguments(trimmed.substring(firstBrace, lastBrace + 1))?.let { return it }
        }
        return ToolJsonRepair.parseArguments(trimmed.substring(firstBrace))
    }

    private fun sanitizeInline(value: String, maxLen: Int): String =
        value.replace('\n', ' ').replace('\r', ' ').replace(Regex("\\s+"), " ").trim().take(maxLen)

    private fun JsonObject.str(vararg keys: String): String? {
        for (key in keys) {
            val primitive = this[key] as? JsonPrimitive ?: continue
            if (primitive is JsonNull) continue
            val value = primitive.contentOrNull
            if (value != null) return value
        }
        return null
    }

    private fun JsonObject.intVal(vararg keys: String): Int? {
        for (key in keys) {
            val primitive = this[key] as? JsonPrimitive ?: continue
            if (primitive is JsonNull) continue
            val content = primitive.contentOrNull ?: continue
            val parsed = content.toIntOrNull() ?: content.toDoubleOrNull()?.toInt()
            if (parsed != null) return parsed
        }
        return null
    }

    private fun JsonObject.longVal(vararg keys: String): Long? {
        for (key in keys) {
            val primitive = this[key] as? JsonPrimitive ?: continue
            if (primitive is JsonNull) continue
            val content = primitive.contentOrNull ?: continue
            val parsed = content.toLongOrNull() ?: content.toDoubleOrNull()?.toLong()
            if (parsed != null) return parsed
        }
        return null
    }

    private fun JsonObject.boolVal(vararg keys: String): Boolean? {
        for (key in keys) {
            val primitive = this[key] as? JsonPrimitive ?: continue
            if (primitive is JsonNull) continue
            when (primitive.contentOrNull?.trim()?.lowercase()) {
                "true", "1", "yes" -> return true
                "false", "0", "no" -> return false
            }
        }
        return null
    }
}
