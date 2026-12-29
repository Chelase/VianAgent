package com.vian.agent.runtime.moss

import com.vian.agent.core.moss.MossToolDefinition
import com.vian.agent.core.moss.MossToolExecutionMode
import com.vian.agent.core.moss.MossToolExecutionResult
import com.vian.agent.core.moss.MossToolExecutor
import com.vian.agent.core.skydive.SkydiveController
import com.vian.agent.core.skydive.SkydiveDeviceAction
import com.vian.agent.core.skydive.SkydiveDevicePort
import com.vian.agent.core.skydive.SkydiveMediaCommand
import com.vian.agent.core.skydive.SkydiveSafetyVerdict
import java.time.DayOfWeek
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * MOSS-Live 1.1 工具执行桥接层（纯 Kotlin，零 `android.*` 依赖）。
 *
 * 将稳定的静态工具集暴露给 MOSS `session.update.tools`，并在本地执行：
 * - Sync 只读：`get_local_time`, `get_vehicle_status`, `get_system_info`, `car_skydive_status`
 * - Sync 副作用：`car_skydive_stop`（零确认紧急喊停）, `car_media_control`, `car_launch_app`, `vian_ui_command`
 * - Async 查询：`web_search`, `car_skydive_inspect`（支持按需附带截图送入 MOSS 视觉上下文）
 * - Async 副作用：`car_skydive_do`, `car_skydive_steer`, `run_vian_agent`
 *
 * 安全不变式：绝不暴露任何“语音确认放行”参数或工具；敏感操作必须通过车机屏幕触屏确认，驾驶中 fail-closed。
 */
class VianMossToolBridge(
    private val skydiveController: SkydiveController,
    private val devicePort: SkydiveDevicePort,
    private val isDriveRestricted: () -> Boolean = { false },
    private val vehicleStatusProvider: suspend () -> String = { "当前未接入车辆状态读取器" },
    private val systemInfoProvider: suspend () -> String = { "当前未接入系统信息读取器" },
    private val webSearchProvider: suspend (String) -> String = { "当前未配置联网搜索服务" },
    private val agentRunner: suspend (String) -> String = { "当前未接入 Vian 综合引擎" },
    private val uiCommandHandler: suspend (String) -> String = { cmd -> "当前界面未挂载控制回调($cmd)" },
    private val onSendScreenImage: suspend (caption: String, jpegBase64: String) -> Unit = { _, _ -> },
    private val nowProvider: () -> ZonedDateTime = { ZonedDateTime.now(ZoneId.of("Asia/Shanghai")) },
) : MossToolExecutor {

    @Volatile
    private var activeSkydiveCallId: String? = null

    /** 静态、确定顺序的 MOSS 工具定义清单，严格满足名称正则与 execution_mode/read_only 协议约束。 */
    val toolDefinitions: List<MossToolDefinition> = listOf(
        MossToolDefinition(
            name = TOOL_GET_LOCAL_TIME,
            description = "获取车机当前本地日期、星期、时间与时区。",
            parameters = emptyObjectSchema(),
            executionMode = MossToolExecutionMode.SYNC,
            readOnly = true,
        ),
        MossToolDefinition(
            name = TOOL_GET_VEHICLE_STATUS,
            description = "读取当前车辆实时车况（电量、油量、续航、车速、挡位/驻车状态等只读信息）。",
            parameters = emptyObjectSchema(),
            executionMode = MossToolExecutionMode.SYNC,
            readOnly = true,
        ),
        MossToolDefinition(
            name = TOOL_GET_SYSTEM_INFO,
            description = "读取车机系统与运行环境信息（Android 版本、存储、内存、网络状态等）。",
            parameters = emptyObjectSchema(),
            executionMode = MossToolExecutionMode.SYNC,
            readOnly = true,
        ),
        MossToolDefinition(
            name = TOOL_CAR_SKYDIVE_STATUS,
            description = "查询当前 Car Skydive 屏幕操控任务的运行阶段、步数、状态文案和是否在等待触屏确认。",
            parameters = emptyObjectSchema(),
            executionMode = MossToolExecutionMode.SYNC,
            readOnly = true,
        ),
        MossToolDefinition(
            name = TOOL_CAR_SKYDIVE_STOP,
            description = "紧急立即停止当前正在运行的 Car Skydive 屏幕操控任务（零确认、毫秒级中止）。车主说“停”“算了”“别点了”时立刻调用。",
            parameters = buildJsonObject {
                put("type", "object")
                put(
                    "properties",
                    buildJsonObject {
                        put(
                            "reason",
                            buildJsonObject {
                                put("type", "string")
                                put("description", "可选的停止原因，例如：车主语音喊停")
                            },
                        )
                    },
                )
            },
            executionMode = MossToolExecutionMode.SYNC,
            readOnly = false,
        ),
        MossToolDefinition(
            name = TOOL_CAR_MEDIA_CONTROL,
            description = "快速控制车机媒体播放与多媒体音量（Layer-0 直达）。command 可选：play_pause、play、pause、next、previous、mute、volume_up、volume_down、volume_set；volume_set 时需提供 0..15 的整数 volume。",
            parameters = buildJsonObject {
                put("type", "object")
                put(
                    "properties",
                    buildJsonObject {
                        put(
                            "command",
                            buildJsonObject {
                                put("type", "string")
                                put(
                                    "description",
                                    "play_pause | play | pause | next | previous | mute | volume_up | volume_down | volume_set",
                                )
                            },
                        )
                        put(
                            "volume",
                            buildJsonObject {
                                put("type", "integer")
                                put("description", "仅当 command=volume_set 时使用，范围 0..15")
                            },
                        )
                    },
                )
                putJsonArray("required") { add("command") }
            },
            executionMode = MossToolExecutionMode.SYNC,
            readOnly = false,
        ),
        MossToolDefinition(
            name = TOOL_CAR_LAUNCH_APP,
            description = "快速打开车机应用或深链 URI（Layer-0 直达），支持中文应用名或包名（如 高德导航、QQ音乐、空调、天气、车辆设置、系统设置、桌面、浏览器、B站、爱奇艺）。敏感应用在驾驶中会被拦截。",
            parameters = buildJsonObject {
                put("type", "object")
                put(
                    "properties",
                    buildJsonObject {
                        put(
                            "app",
                            buildJsonObject {
                                put("type", "string")
                                put("description", "应用中文名、简称或完整包名，例如：高德导航、QQ音乐")
                            },
                        )
                        put(
                            "uri",
                            buildJsonObject {
                                put("type", "string")
                                put("description", "可选深链 URI（与 app 二选一，优先于 app）")
                            },
                        )
                    },
                )
            },
            executionMode = MossToolExecutionMode.SYNC,
            readOnly = false,
        ),
        MossToolDefinition(
            name = TOOL_VIAN_UI_COMMAND,
            description = "控制维安应用自身界面导航，支持 command：go_home（回到首页）、open_settings（打开设置）、new_session（新建对话）。",
            parameters = buildJsonObject {
                put("type", "object")
                put(
                    "properties",
                    buildJsonObject {
                        put(
                            "command",
                            buildJsonObject {
                                put("type", "string")
                                put("description", "go_home | open_settings | new_session")
                            },
                        )
                    },
                )
                putJsonArray("required") { add("command") }
            },
            executionMode = MossToolExecutionMode.SYNC,
            readOnly = false,
        ),
        MossToolDefinition(
            name = TOOL_WEB_SEARCH,
            description = "联网检索实时新闻、天气、百科、路线周边或通用问答信息。",
            parameters = buildJsonObject {
                put("type", "object")
                put(
                    "properties",
                    buildJsonObject {
                        put(
                            "query",
                            buildJsonObject {
                                put("type", "string")
                                put("description", "要检索的关键词或问题")
                            },
                        )
                    },
                )
                putJsonArray("required") { add("query") }
            },
            executionMode = MossToolExecutionMode.ASYNC_QUERY,
            readOnly = true,
        ),
        MossToolDefinition(
            name = TOOL_CAR_SKYDIVE_INSPECT,
            description = "只读查看车机当前前台应用与界面元素。当车主问“屏幕上这是什么”“帮我看下当前页面”时，可传 attach_screenshot=true 将当前屏幕画面送入视觉上下文。",
            parameters = buildJsonObject {
                put("type", "object")
                put(
                    "properties",
                    buildJsonObject {
                        put(
                            "attach_screenshot",
                            buildJsonObject {
                                put("type", "boolean")
                                put("description", "可选，true 时同时抓取当前屏幕画面用于视觉解读，默认 false")
                            },
                        )
                        put(
                            "question",
                            buildJsonObject {
                                put("type", "string")
                                put("description", "可选，附带截图时的视觉问题说明")
                            },
                        )
                        put(
                            "max_elements",
                            buildJsonObject {
                                put("type", "integer")
                                put("description", "可选，返回界面元素上限，默认 30，范围 1..80")
                            },
                        )
                    },
                )
            },
            executionMode = MossToolExecutionMode.ASYNC_QUERY,
            readOnly = true,
        ),
        MossToolDefinition(
            name = TOOL_CAR_SKYDIVE_DO,
            description = "启动 Car Skydive 闭环自动操控车机屏幕完成多步任务（如打开高德搜索目的地并开始导航、在音乐里搜索播放歌曲）。若中途遇到敏感操作，必须在车机屏幕触屏确认，不能通过语音口头确认。",
            parameters = buildJsonObject {
                put("type", "object")
                put(
                    "properties",
                    buildJsonObject {
                        put(
                            "goal",
                            buildJsonObject {
                                put("type", "string")
                                put("description", "明确的多步操控目标")
                            },
                        )
                        put(
                            "app_hint",
                            buildJsonObject {
                                put("type", "string")
                                put("description", "可选目标应用名或包名提示")
                            },
                        )
                    },
                )
                putJsonArray("required") { add("goal") }
            },
            executionMode = MossToolExecutionMode.ASYNC_EFFECT,
            readOnly = false,
        ),
        MossToolDefinition(
            name = TOOL_CAR_SKYDIVE_STEER,
            description = "向正在运行中的 Car Skydive 任务发送中途纠偏指令（例如“别选第一个，走高速优先”“换下一首”），无需先停止重来。",
            parameters = buildJsonObject {
                put("type", "object")
                put(
                    "properties",
                    buildJsonObject {
                        put(
                            "instruction",
                            buildJsonObject {
                                put("type", "string")
                                put("description", "车主最新的中途调整要求")
                            },
                        )
                    },
                )
                putJsonArray("required") { add("instruction") }
            },
            executionMode = MossToolExecutionMode.ASYNC_EFFECT,
            readOnly = false,
        ),
        MossToolDefinition(
            name = TOOL_RUN_VIAN_AGENT,
            description = "委派复杂多步推理、浏览器网页操作、MCP 扩展或综合诊断任务给 Vian 主智能体引擎执行。",
            parameters = buildJsonObject {
                put("type", "object")
                put(
                    "properties",
                    buildJsonObject {
                        put(
                            "task",
                            buildJsonObject {
                                put("type", "string")
                                put("description", "完整任务描述")
                            },
                        )
                    },
                )
                putJsonArray("required") { add("task") }
            },
            executionMode = MossToolExecutionMode.ASYNC_EFFECT,
            readOnly = false,
        ),
    )

    override val definitions: List<MossToolDefinition>
        get() = toolDefinitions

    override suspend fun execute(
        callId: String,
        name: String,
        arguments: JsonObject,
    ): MossToolExecutionResult = try {
        when (name) {
            TOOL_GET_LOCAL_TIME -> handleLocalTime()
            TOOL_GET_VEHICLE_STATUS -> handleSimpleTextQuery("vehicle_status", vehicleStatusProvider)
            TOOL_GET_SYSTEM_INFO -> handleSimpleTextQuery("system_info", systemInfoProvider)
            TOOL_CAR_SKYDIVE_STATUS -> handleSkydiveStatus()
            TOOL_CAR_SKYDIVE_STOP -> handleSkydiveStop(arguments)
            TOOL_CAR_MEDIA_CONTROL -> handleMediaControl(arguments)
            TOOL_CAR_LAUNCH_APP -> handleLaunchApp(arguments)
            TOOL_VIAN_UI_COMMAND -> handleUiCommand(arguments)
            TOOL_WEB_SEARCH -> handleWebSearch(arguments)
            TOOL_CAR_SKYDIVE_INSPECT -> handleInspect(arguments)
            TOOL_CAR_SKYDIVE_DO -> handleSkydiveDo(callId, arguments)
            TOOL_CAR_SKYDIVE_STEER -> handleSkydiveSteer(arguments)
            TOOL_RUN_VIAN_AGENT -> handleRunVianAgent(arguments)
            else -> MossToolExecutionResult.Failed(
                errorCode = "unknown_tool",
                message = "未注册的工具：$name",
            )
        }
    } catch (c: CancellationException) {
        throw c
    } catch (t: Throwable) {
        MossToolExecutionResult.Failed(
            errorCode = "tool_exception",
            message = "工具 $name 执行失败（${t.javaClass.simpleName}）",
        )
    }

    override fun onCancelRequested(callId: String, taskId: String?, reason: String?) {
        if (activeSkydiveCallId == callId) {
            activeSkydiveCallId = null
            skydiveController.stop(reason?.takeIf { it.isNotBlank() } ?: "语音会话已取消屏幕操控任务")
        }
    }

    private fun handleLocalTime(): MossToolExecutionResult {
        val now = nowProvider()
        val weekday = when (now.dayOfWeek) {
            DayOfWeek.MONDAY -> "星期一"
            DayOfWeek.TUESDAY -> "星期二"
            DayOfWeek.WEDNESDAY -> "星期三"
            DayOfWeek.THURSDAY -> "星期四"
            DayOfWeek.FRIDAY -> "星期五"
            DayOfWeek.SATURDAY -> "星期六"
            DayOfWeek.SUNDAY -> "星期日"
        }
        return MossToolExecutionResult.Success(
            buildJsonObject {
                put("status", "ok")
                put("date", now.format(DATE_FORMATTER))
                put("time", now.format(TIME_FORMATTER))
                put("weekday", weekday)
                put("timezone", now.zone.id)
                put("iso", now.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME))
            },
        )
    }

    private suspend fun handleSimpleTextQuery(
        key: String,
        provider: suspend () -> String,
    ): MossToolExecutionResult {
        val detail = provider().trim()
        return MossToolExecutionResult.Success(
            buildJsonObject {
                put("status", "ok")
                put(key, detail)
            },
        )
    }

    private fun handleSkydiveStatus(): MossToolExecutionResult {
        val hud = skydiveController.currentStatus()
        return MossToolExecutionResult.Success(
            buildJsonObject {
                put("status", "ok")
                put("phase", hud.phase.name.lowercase())
                put("is_running", hud.phase.isActive)
                if (hud.taskId.isNotBlank()) put("task_id", hud.taskId)
                if (hud.goal.isNotBlank()) put("goal", hud.goal)
                put("current_step", hud.currentStep)
                put("max_steps", hud.maxSteps)
                if (hud.statusText.isNotBlank()) put("status_text", hud.statusText)
                put("waiting_confirmation", hud.pendingConfirm != null)
                hud.pendingConfirm?.let { confirm ->
                    put("pending_confirm_summary", confirm.actionSummary)
                    put("pending_confirm_reason", confirm.reason)
                    put("confirmation_policy", "touch_only_on_screen")
                }
                if (hud.backendLabel.isNotBlank()) put("backend", hud.backendLabel)
            },
        )
    }

    private fun handleSkydiveStop(args: JsonObject): MossToolExecutionResult {
        val reason = args.str("reason")?.trim()?.takeIf { it.isNotEmpty() } ?: "车主语音喊停"
        val stopped = skydiveController.stop(reason)
        return MossToolExecutionResult.Success(
            buildJsonObject {
                put("status", if (stopped) "stopped" else "idle")
                put("stopped", stopped)
                put("reason", reason)
            },
        )
    }

    private suspend fun handleMediaControl(args: JsonObject): MossToolExecutionResult {
        val rawCommand = args.str("command").orEmpty()
        val command = SkydiveMediaCommand.parse(rawCommand)
            ?: return MossToolExecutionResult.Failed(
                errorCode = "invalid_arguments",
                message = "不支持的媒体指令：$rawCommand",
            )
        val volume = args.intVal("volume")
        if (command == SkydiveMediaCommand.VOLUME_SET && (volume == null || volume !in 0..15)) {
            return MossToolExecutionResult.Failed(
                errorCode = "invalid_arguments",
                message = "volume_set 需要 0..15 之间的整数 volume 参数",
            )
        }

        val backend = devicePort.backendInfo()
        if (!backend.available) {
            return MossToolExecutionResult.Failed(
                errorCode = "backend_unavailable",
                message = backend.detail.ifBlank { "车机控制后端不可用" },
            )
        }

        val action = SkydiveDeviceAction.MediaControl(command = command, volume = volume)
        val driving = isDriveRestricted()
        when (val verdict = devicePort.checkSafety(action = action, isDriveRestricted = driving)) {
            SkydiveSafetyVerdict.Allow -> Unit
            is SkydiveSafetyVerdict.Block -> return MossToolExecutionResult.Failed(
                errorCode = "safety_blocked",
                message = verdict.reason,
            )

            is SkydiveSafetyVerdict.RequireConfirm -> return MossToolExecutionResult.Failed(
                errorCode = if (driving) "drive_restricted" else "touch_confirmation_required",
                message = if (driving) {
                    "驾驶中不允许执行该操作，请停车后操作：${verdict.reason}"
                } else {
                    "该操作需要在车机屏幕手动点击确认：${verdict.reason}"
                },
            )
        }

        val outcome = devicePort.execute(action)
        return if (outcome.success) {
            MossToolExecutionResult.Success(
                buildJsonObject {
                    put("status", "ok")
                    put("command", command.wire)
                    volume?.let { put("volume", it) }
                    if (outcome.detail.isNotBlank()) put("detail", outcome.detail)
                },
            )
        } else {
            MossToolExecutionResult.Failed(
                errorCode = "execution_failed",
                message = outcome.error ?: outcome.detail.ifBlank { "媒体控制失败" },
            )
        }
    }

    private suspend fun handleLaunchApp(args: JsonObject): MossToolExecutionResult {
        val uri = args.str("uri")?.trim()?.takeIf { it.isNotEmpty() }
        val app = args.str("app")?.trim()?.takeIf { it.isNotEmpty() }
        if (uri == null && app == null) {
            return MossToolExecutionResult.Failed(
                errorCode = "invalid_arguments",
                message = "car_launch_app 需要提供 app 或 uri 至少一个参数",
            )
        }

        val backend = devicePort.backendInfo()
        if (!backend.available) {
            return MossToolExecutionResult.Failed(
                errorCode = "backend_unavailable",
                message = backend.detail.ifBlank { "车机控制后端不可用" },
            )
        }

        val action: SkydiveDeviceAction = if (uri != null) {
            SkydiveDeviceAction.OpenUri(uri)
        } else {
            SkydiveDeviceAction.LaunchApp(app!!)
        }
        val driving = isDriveRestricted()
        when (val verdict = devicePort.checkSafety(action = action, isDriveRestricted = driving)) {
            SkydiveSafetyVerdict.Allow -> Unit
            is SkydiveSafetyVerdict.Block -> return MossToolExecutionResult.Failed(
                errorCode = if (driving && verdict.reason.contains("DriveRestricted", ignoreCase = true)) {
                    "drive_restricted"
                } else {
                    "safety_blocked"
                },
                message = verdict.reason,
            )

            is SkydiveSafetyVerdict.RequireConfirm -> return MossToolExecutionResult.Failed(
                errorCode = if (driving) "drive_restricted" else "touch_confirmation_required",
                message = if (driving) {
                    "驾驶中不允许打开敏感应用/链接，请停车后操作：${verdict.reason}"
                } else {
                    "打开该应用或链接需要屏幕手动确认，请改用 car_skydive_do 并在屏幕点击确认：${verdict.reason}"
                },
            )
        }

        val outcome = devicePort.execute(action)
        return if (outcome.success) {
            MossToolExecutionResult.Success(
                buildJsonObject {
                    put("status", "ok")
                    if (uri != null) put("uri", uri) else put("app", app!!)
                    if (outcome.detail.isNotBlank()) put("detail", outcome.detail)
                },
            )
        } else {
            MossToolExecutionResult.Failed(
                errorCode = "execution_failed",
                message = outcome.error ?: outcome.detail.ifBlank { "应用启动失败" },
            )
        }
    }

    private suspend fun handleUiCommand(args: JsonObject): MossToolExecutionResult {
        val command = args.str("command")?.trim()?.lowercase().orEmpty()
        if (command !in SUPPORTED_UI_COMMANDS) {
            return MossToolExecutionResult.Failed(
                errorCode = "invalid_arguments",
                message = "不支持的界面指令：$command（支持：go_home、open_settings、new_session）",
            )
        }
        val detail = uiCommandHandler(command)
        return MossToolExecutionResult.Success(
            buildJsonObject {
                put("status", "ok")
                put("command", command)
                put("detail", detail)
            },
        )
    }

    private suspend fun handleWebSearch(args: JsonObject): MossToolExecutionResult {
        val query = args.str("query")?.trim().orEmpty()
        if (query.isEmpty()) {
            return MossToolExecutionResult.Failed(
                errorCode = "invalid_arguments",
                message = "web_search 缺少 query 参数",
            )
        }
        val result = webSearchProvider(query)
        return MossToolExecutionResult.Success(
            buildJsonObject {
                put("status", "ok")
                put("query", query)
                put("result", result)
            },
        )
    }

    private suspend fun handleInspect(args: JsonObject): MossToolExecutionResult {
        val attachScreenshot = args.boolVal("attach_screenshot") ?: false
        val question = args.str("question")?.trim().orEmpty()
        val maxElements = (args.intVal("max_elements") ?: DEFAULT_INSPECT_ELEMENTS).coerceIn(1, 80)

        val backend = devicePort.backendInfo()
        if (!backend.available) {
            return MossToolExecutionResult.Failed(
                errorCode = "backend_unavailable",
                message = backend.detail.ifBlank { "车机控制后端不可用" },
            )
        }

        val screen = devicePort.inspectScreen(includeScreenshot = attachScreenshot, drawSom = false)
        var screenshotAttached = false
        var screenshotBlackProtected = false
        if (attachScreenshot) {
            val shot = screen.screenshot
            when {
                shot == null -> Unit
                shot.isLikelyBlack -> screenshotBlackProtected = true
                shot.isUsable -> {
                    val caption = question.ifBlank {
                        "当前车机屏幕截图（前台应用：${screen.topPackage.ifBlank { "unknown" }}）"
                    }
                    onSendScreenImage(caption, shot.jpegBase64)
                    screenshotAttached = true
                }
            }
        }

        val elements = screen.nodes.take(maxElements)
        return MossToolExecutionResult.Success(
            buildJsonObject {
                put("status", "ok")
                put("backend", backend.modeLabel)
                put("top_package", screen.topPackage)
                if (screen.topActivity.isNotBlank()) put("top_activity", screen.topActivity)
                put("display_width", screen.displayWidth)
                put("display_height", screen.displayHeight)
                put("total_elements", screen.nodes.size)
                put("screenshot_attached", screenshotAttached)
                if (screenshotBlackProtected) put("screenshot_black_protected", true)
                putJsonArray("elements") {
                    elements.forEach { node ->
                        add(
                            buildJsonObject {
                                put("id", node.id)
                                put("role", node.shortClassName)
                                put("label", node.label)
                                if (node.clickable) put("clickable", true)
                                if (node.editable) put("editable", true)
                            },
                        )
                    }
                }
            },
        )
    }

    private suspend fun handleSkydiveDo(callId: String, args: JsonObject): MossToolExecutionResult {
        val goal = args.str("goal")?.trim().orEmpty()
        if (goal.isEmpty()) {
            return MossToolExecutionResult.Failed(
                errorCode = "invalid_arguments",
                message = "car_skydive_do 缺少有效的 goal 参数",
            )
        }
        val appHint = args.str("app_hint")?.trim()?.takeIf { it.isNotEmpty() }

        activeSkydiveCallId = callId
        val result = try {
            skydiveController.runTask(
                goal = goal,
                appHint = appHint,
                isDriveRestricted = isDriveRestricted(),
            )
        } finally {
            if (activeSkydiveCallId == callId) {
                activeSkydiveCallId = null
            }
        }

        return if (result.success || result.stoppedByUser || result.needsUserInput) {
            MossToolExecutionResult.Success(
                buildJsonObject {
                    put(
                        "status",
                        when {
                            result.success -> "completed"
                            result.stoppedByUser -> "stopped"
                            else -> "needs_user_input"
                        },
                    )
                    put("success", result.success)
                    put("stopped_by_user", result.stoppedByUser)
                    put("needs_user_input", result.needsUserInput)
                    put("summary", result.summary)
                    put("steps_taken", result.stepsTaken)
                    if (result.lastApp.isNotBlank()) put("last_app", result.lastApp)
                    result.error?.takeIf { it.isNotBlank() }?.let { put("error", it) }
                },
            )
        } else {
            MossToolExecutionResult.Failed(
                errorCode = result.error ?: "skydive_failed",
                message = result.summary,
                extra = buildJsonObject {
                    put("steps_taken", result.stepsTaken)
                    if (result.lastApp.isNotBlank()) put("last_app", result.lastApp)
                },
            )
        }
    }

    private fun handleSkydiveSteer(args: JsonObject): MossToolExecutionResult {
        val instruction = args.str("instruction")?.trim().orEmpty()
        if (instruction.isEmpty()) {
            return MossToolExecutionResult.Failed(
                errorCode = "invalid_arguments",
                message = "car_skydive_steer 缺少 instruction 参数",
            )
        }
        val accepted = skydiveController.steer(instruction)
        return MossToolExecutionResult.Success(
            buildJsonObject {
                put("status", if (accepted) "steered" else "not_running")
                put("accepted", accepted)
                put("instruction", instruction)
            },
        )
    }

    private suspend fun handleRunVianAgent(args: JsonObject): MossToolExecutionResult {
        val task = args.str("task")?.trim().orEmpty()
        if (task.isEmpty()) {
            return MossToolExecutionResult.Failed(
                errorCode = "invalid_arguments",
                message = "run_vian_agent 缺少 task 参数",
            )
        }
        val answer = agentRunner(task)
        return MossToolExecutionResult.Success(
            buildJsonObject {
                put("status", "ok")
                put("answer", answer)
            },
        )
    }

    private fun emptyObjectSchema(): JsonObject = buildJsonObject {
        put("type", "object")
        put("properties", buildJsonObject { })
    }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull

    private fun JsonObject.intVal(key: String): Int? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull?.toIntOrNull()

    private fun JsonObject.boolVal(key: String): Boolean? =
        when ((this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull?.trim()?.lowercase()) {
            "true", "1", "yes" -> true
            "false", "0", "no" -> false
            else -> null
        }

    companion object {
        const val TOOL_GET_LOCAL_TIME = "get_local_time"
        const val TOOL_GET_VEHICLE_STATUS = "get_vehicle_status"
        const val TOOL_GET_SYSTEM_INFO = "get_system_info"
        const val TOOL_CAR_SKYDIVE_STATUS = "car_skydive_status"
        const val TOOL_CAR_SKYDIVE_STOP = "car_skydive_stop"
        const val TOOL_CAR_MEDIA_CONTROL = "car_media_control"
        const val TOOL_CAR_LAUNCH_APP = "car_launch_app"
        const val TOOL_VIAN_UI_COMMAND = "vian_ui_command"
        const val TOOL_WEB_SEARCH = "web_search"
        const val TOOL_CAR_SKYDIVE_INSPECT = "car_skydive_inspect"
        const val TOOL_CAR_SKYDIVE_DO = "car_skydive_do"
        const val TOOL_CAR_SKYDIVE_STEER = "car_skydive_steer"
        const val TOOL_RUN_VIAN_AGENT = "run_vian_agent"

        private const val DEFAULT_INSPECT_ELEMENTS = 30
        private val SUPPORTED_UI_COMMANDS = setOf("go_home", "open_settings", "new_session")
        private val DATE_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")
        private val TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")
    }
}
