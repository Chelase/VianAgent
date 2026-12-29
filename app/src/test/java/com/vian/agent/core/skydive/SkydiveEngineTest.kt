package com.vian.agent.core.skydive

import com.vian.agent.core.llm.LlmProvider
import com.vian.agent.core.llm.LlmRequest
import com.vian.agent.core.llm.LlmStreamChunk
import com.vian.agent.core.tools.RejectionReason
import com.vian.agent.core.tools.Tool
import com.vian.agent.core.tools.ToolPermission
import com.vian.agent.core.tools.ToolResult
import com.vian.agent.core.tools.ToolSystem
import com.vian.agent.core.tools.skydive.CarAppLaunchTool
import com.vian.agent.core.tools.skydive.CarMediaControlTool
import com.vian.agent.core.tools.skydive.CarSkydiveDoTool
import com.vian.agent.core.tools.skydive.CarSkydiveInspectTool
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SkydiveEngineTest {

    private class ScriptedLlmProvider(
        private val responses: List<String>,
        private val onRequest: (suspend (Int, LlmRequest) -> Unit)? = null,
    ) : LlmProvider {
        override val id: String = "scripted-test"
        val recordedRequests = mutableListOf<LlmRequest>()
        private var index = 0

        override fun stream(request: LlmRequest): Flow<LlmStreamChunk> = flow {
            val callIndex = index++
            recordedRequests += request
            onRequest?.invoke(callIndex, request)
            val reply = responses.getOrElse(callIndex) { responses.last() }
            emit(LlmStreamChunk.Text(reply))
            emit(LlmStreamChunk.Done)
        }
    }

    private class FakeDevicePort(
        var backend: SkydiveBackendInfo = SkydiveBackendInfo(
            available = true,
            modeLabel = "ADB+Accessibility",
            adbReady = true,
            accessibilityReady = true,
        ),
        private val onInspect: suspend (Boolean, Boolean) -> SkydiveScreenState,
        private val onSafety: suspend (SkydiveDeviceAction, SkydiveNode?, String, Boolean) -> SkydiveSafetyVerdict =
            { _, _, _, _ -> SkydiveSafetyVerdict.Allow },
        private val onExecute: suspend (SkydiveDeviceAction, SkydiveNode?) -> SkydiveExecutionOutcome =
            { _, _ -> SkydiveExecutionOutcome(success = true, detail = "ok") },
    ) : SkydiveDevicePort {
        val inspectCalls = mutableListOf<Pair<Boolean, Boolean>>()
        val executedActions = mutableListOf<SkydiveDeviceAction>()

        override suspend fun backendInfo(): SkydiveBackendInfo = backend

        override suspend fun inspectScreen(includeScreenshot: Boolean, drawSom: Boolean): SkydiveScreenState {
            inspectCalls += (includeScreenshot to drawSom)
            return onInspect(includeScreenshot, drawSom)
        }

        override suspend fun checkSafety(
            action: SkydiveDeviceAction,
            targetNode: SkydiveNode?,
            topPackage: String,
            isDriveRestricted: Boolean,
        ): SkydiveSafetyVerdict = onSafety(action, targetNode, topPackage, isDriveRestricted)

        override suspend fun execute(
            action: SkydiveDeviceAction,
            resolvedTarget: SkydiveNode?,
        ): SkydiveExecutionOutcome {
            executedActions += action
            return onExecute(action, resolvedTarget)
        }
    }

    private fun richNodes(): List<SkydiveNode> = listOf(
        SkydiveNode(1, "android.widget.Button", text = "高德导航", bounds = SkydiveBounds(100, 100, 300, 200), clickable = true),
        SkydiveNode(2, "android.widget.Button", text = "QQ音乐", bounds = SkydiveBounds(320, 100, 520, 200), clickable = true),
        SkydiveNode(3, "android.widget.EditText", text = "搜索", bounds = SkydiveBounds(540, 100, 900, 200), clickable = true, editable = true),
        SkydiveNode(4, "android.widget.Button", text = "开始导航", bounds = SkydiveBounds(1500, 860, 1820, 940), clickable = true),
        SkydiveNode(5, "android.widget.Button", text = "空调", bounds = SkydiveBounds(100, 260, 300, 360), clickable = true),
    )

    @Test
    fun shortcutFirstLaunchThenSemanticTapCompletesWithHudAnnotations() = runTest {
        var stage = 0
        val port = FakeDevicePort(
            onInspect = { _, _ ->
                if (stage == 0) {
                    SkydiveScreenState(
                        topPackage = "com.sgmw.launcher",
                        nodes = richNodes(),
                        signature = "launcher-home",
                    )
                } else if (stage == 1) {
                    SkydiveScreenState(
                        topPackage = "com.sgmw.navi",
                        nodes = richNodes(),
                        signature = "navi-ready",
                    )
                } else {
                    SkydiveScreenState(
                        topPackage = "com.sgmw.navi",
                        nodes = richNodes(),
                        signature = "navi-started",
                    )
                }
            },
            onExecute = { _, _ ->
                stage++
                SkydiveExecutionOutcome(success = true, detail = "执行完成")
            },
        )
        val llm = ScriptedLlmProvider(
            responses = listOf(
                """{"thought":"快捷打开导航","narration":"正在打开高德导航","action":"launch_app","params":{"app":"高德导航"}}""",
                """{"thought":"点击开始导航","narration":"点击开始导航","action":"tap_element","params":{"element_id":4}}""",
                """{"thought":"已进入导航","action":"finish","params":{"summary":"已打开高德并开始导航"}}""",
            ),
        )
        val hudHistory = mutableListOf<SkydiveHudState>()
        val milestones = mutableListOf<SkydiveMilestone>()
        val engine = SkydiveEngine(
            llmProvider = llm,
            devicePort = port,
            config = SkydiveConfig(settleDelayMs = 0L),
            onHudUpdate = { hudHistory += it },
            onMilestone = { milestones += it },
            delayFn = {},
        )

        val result = engine.run("task-1", "打开高德开始导航")

        assertTrue(result.success)
        assertEquals(3, result.stepsTaken)
        assertEquals("com.sgmw.navi", result.lastApp)
        assertEquals(2, port.executedActions.size)
        assertTrue(port.executedActions[0] is SkydiveDeviceAction.LaunchApp)
        assertTrue(port.executedActions[1] is SkydiveDeviceAction.TapElement)

        // 语义树充足时不应触发视觉截图
        assertTrue(port.inspectCalls.all { (shot, _) -> !shot })
        // 验证 tap_element 发出了 HighlightBox 视觉标注
        val tapHud = hudHistory.firstOrNull { it.annotation is SkydiveAnnotation.HighlightBox }
        assertNotNull(tapHud)
        assertEquals(SkydiveBounds(1500, 860, 1820, 940), (tapHud!!.annotation as SkydiveAnnotation.HighlightBox).bounds)
        assertEquals(SkydivePhase.COMPLETED, hudHistory.last().phase)
        assertTrue(milestones.any { it.type == SkydiveMilestoneType.STARTED })
        assertTrue(milestones.any { it.type == SkydiveMilestoneType.COMPLETED })
    }

    @Test
    fun sparseUiTriggersVisionSomFallbackAndSkipsBlackScreenFrames() = runTest {
        var call = 0
        val port = FakeDevicePort(
            onInspect = { includeShot, drawSom ->
                call++
                if (call <= 2) {
                    // 第一步：节点稀疏 -> 触发视觉兜底并带有效 SoM 截图
                    SkydiveScreenState(
                        topPackage = "com.sgmw.navi",
                        nodes = emptyList(),
                        signature = "map-canvas-1",
                        screenshot = if (includeShot) {
                            SkydiveScreenshot(
                                jpegBase64 = "VkFMSUQ=",
                                width = 1024,
                                height = 576,
                                isLikelyBlack = false,
                                somAnnotated = drawSom,
                            )
                        } else {
                            null
                        },
                    )
                } else {
                    // 第二步：截图为 FLAG_SECURE 黑屏 -> 引擎必须跳过不发给模型
                    SkydiveScreenState(
                        topPackage = "com.secure.app",
                        nodes = emptyList(),
                        signature = "secure-canvas-2",
                        screenshot = if (includeShot) {
                            SkydiveScreenshot(
                                jpegBase64 = "QkxBQ0s=",
                                width = 1024,
                                height = 576,
                                isLikelyBlack = true,
                                somAnnotated = drawSom,
                            )
                        } else {
                            null
                        },
                    )
                }
            },
        )
        val llm = ScriptedLlmProvider(
            responses = listOf(
                """{"narration":"点击地图中心","action":"tap","params":{"x":500,"y":500,"normalized":true}}""",
                """{"action":"finish","params":{"summary":"已处理完成"}}""",
            ),
        )
        val engine = SkydiveEngine(
            llmProvider = llm,
            devicePort = port,
            config = SkydiveConfig(settleDelayMs = 0L, sparseNodeThreshold = 4),
            delayFn = {},
        )

        val result = engine.run("task-vision", "点击地图并完成")

        assertTrue(result.success)
        // 第一步携带了有效截图，且归一化坐标 (500,500) 已映射为 (960,540)
        assertEquals(1, llm.recordedRequests[0].messages.last().images.size)
        assertEquals("VkFMSUQ=", llm.recordedRequests[0].messages.last().images[0].base64Data)
        assertEquals(SkydiveDeviceAction.Tap(960, 540, normalized = false), port.executedActions.single())

        // 第二步遇到黑屏帧，images 必须为空且提示词告知黑屏保护
        assertTrue(llm.recordedRequests[1].messages.last().images.isEmpty())
        assertTrue(llm.recordedRequests[1].messages.last().content.contains("黑屏"))
    }

    @Test
    fun stuckUnchangedScreenInjectsReflectionThenAborts() = runTest {
        val port = FakeDevicePort(
            onInspect = { includeShot, _ ->
                SkydiveScreenState(
                    topPackage = "com.sgmw.local.media",
                    nodes = richNodes(),
                    signature = "frozen-screen",
                    screenshot = if (includeShot) {
                        SkydiveScreenshot(jpegBase64 = "U0hPVA==", width = 1024, height = 576, somAnnotated = true)
                    } else {
                        null
                    },
                )
            },
        )
        val llm = ScriptedLlmProvider(
            responses = listOf(
                """{"action":"tap_element","params":{"element_id":2}}""",
                """{"action":"tap_element","params":{"element_id":2}}""",
                """{"action":"tap_element","params":{"element_id":2}}""",
            ),
        )
        val engine = SkydiveEngine(
            llmProvider = llm,
            devicePort = port,
            config = SkydiveConfig(maxSteps = 10, maxConsecutiveStalls = 2, settleDelayMs = 0L),
            delayFn = {},
        )

        val result = engine.run("task-stuck", "点开音乐")

        assertFalse(result.success)
        assertEquals("stuck_abort", result.error)
        // 第 2 步检测到停滞：注入反思提示并强制附带截图
        assertEquals(2, llm.recordedRequests.size)
        assertTrue(llm.recordedRequests[1].messages.last().content.contains("未发生变化"))
        assertEquals(1, llm.recordedRequests[1].messages.last().images.size)
    }

    @Test
    fun midFlightVoiceSteeringInjectsInstructionIntoNextStep() = runTest {
        val step1Executed = CompletableDeferred<Unit>()
        val allowStep2 = CompletableDeferred<Unit>()
        var screenVersion = 0

        val port = FakeDevicePort(
            onInspect = { _, _ ->
                SkydiveScreenState(
                    topPackage = "com.sgmw.navi",
                    nodes = richNodes(),
                    signature = "navi-$screenVersion",
                )
            },
            onExecute = { _, _ ->
                screenVersion++
                if (screenVersion == 1) {
                    step1Executed.complete(Unit)
                    allowStep2.await()
                }
                SkydiveExecutionOutcome(success = true)
            },
        )
        val llm = ScriptedLlmProvider(
            responses = listOf(
                """{"narration":"打开导航","action":"launch_app","params":{"app":"高德导航"}}""",
                """{"action":"finish","params":{"summary":"已按纠偏切换为高速优先"}}""",
            ),
        )
        val controller = SkydiveController(
            llmProvider = llm,
            devicePort = port,
            config = SkydiveConfig(settleDelayMs = 0L),
            scope = backgroundScope,
            delayFn = {},
        )
        val milestones = mutableListOf<SkydiveMilestone>()
        val steeredSeen = CompletableDeferred<Unit>()
        val collectJob = launch {
            controller.milestones.collect { milestone ->
                milestones += milestone
                if (milestone.type == SkydiveMilestoneType.STEERED) {
                    steeredSeen.complete(Unit)
                }
            }
        }

        val taskDeferred = async { controller.runTask("导航去杭州") }
        step1Executed.await()

        assertTrue(controller.steer("别选第一个，走高速优先"))
        allowStep2.complete(Unit)

        val result = taskDeferred.await()
        steeredSeen.await()
        collectJob.cancel()

        assertTrue(result.success)
        assertTrue(llm.recordedRequests[1].messages.last().content.contains("别选第一个，走高速优先"))
        assertTrue(milestones.any { it.type == SkydiveMilestoneType.STEERED })
    }

    @Test
    fun killSwitchStopImmediatelyCancelsActiveTask() = runTest {
        val llmEntered = CompletableDeferred<Unit>()
        val neverFinishes = CompletableDeferred<Unit>()
        val port = FakeDevicePort(
            onInspect = { _, _ ->
                SkydiveScreenState(topPackage = "com.sgmw.navi", nodes = richNodes(), signature = "s-stop")
            },
        )
        val llm = ScriptedLlmProvider(
            responses = listOf("""{"action":"finish","params":{"summary":"never"}}"""),
            onRequest = { _, _ ->
                llmEntered.complete(Unit)
                neverFinishes.await()
            },
        )
        val controller = SkydiveController(
            llmProvider = llm,
            devicePort = port,
            config = SkydiveConfig(settleDelayMs = 0L),
            scope = backgroundScope,
            delayFn = {},
        )

        val taskDeferred = async { controller.runTask("去机场") }
        llmEntered.await()

        assertTrue(controller.stop("车主语音喊停"))
        val result = taskDeferred.await()

        assertFalse(result.success)
        assertTrue(result.stoppedByUser)
        assertEquals("stopped_by_user", result.error)
        assertEquals(SkydivePhase.STOPPED, controller.hudState.value.phase)
        assertNull(controller.hudState.value.annotation)
        assertNull(controller.hudState.value.pendingConfirm)
    }

    @Test
    fun drivingModeFailClosesRequireConfirmActions() = runTest {
        val port = FakeDevicePort(
            onInspect = { _, _ ->
                SkydiveScreenState(topPackage = "com.sgmw.phone", nodes = richNodes(), signature = "phone-1")
            },
            onSafety = { _, _, _, _ ->
                SkydiveSafetyVerdict.RequireConfirm(reason = "拨打电话需要人工确认", actionSummary = "拨打陌生号码")
            },
        )
        val llm = ScriptedLlmProvider(
            responses = listOf("""{"action":"tap_element","params":{"element_id":1}}"""),
        )
        var confirmCalled = false
        val engine = SkydiveEngine(
            llmProvider = llm,
            devicePort = port,
            config = SkydiveConfig(settleDelayMs = 0L),
            requestConfirmation = {
                confirmCalled = true
                true
            },
            delayFn = {},
        )

        val result = engine.run("task-drive", "拨打电话", isDriveRestricted = true)

        assertFalse(result.success)
        assertEquals("drive_restricted", result.error)
        assertFalse(confirmCalled)
        assertTrue(port.executedActions.isEmpty())
    }

    @Test
    fun leavingParkWhileWaitingForTouchCancelsSensitiveAction() = runTest {
        var restricted = false
        val port = FakeDevicePort(
            onInspect = { _, _ ->
                SkydiveScreenState(topPackage = "com.sgmw.phone", nodes = richNodes(), signature = "phone-1")
            },
            onSafety = { _, _, _, _ -> SkydiveSafetyVerdict.RequireConfirm("外呼", "确认外呼") },
        )
        val engine = SkydiveEngine(
            llmProvider = ScriptedLlmProvider(
                responses = listOf("""{"action":"tap_element","params":{"element_id":1}}"""),
            ),
            devicePort = port,
            restrictedNow = { restricted },
            requestConfirmation = {
                restricted = true
                true
            },
            delayFn = {},
        )
        val result = engine.run("depart", "拨打电话")
        assertTrue(restricted)
        assertEquals("drive_restricted", result.error)
        assertTrue(port.executedActions.isEmpty())
    }

    @Test
    fun touchOnlyConfirmationAllowsWhenApprovedAndBlocksWhenDeniedOrTimedOut() = runTest {
        var stepCount = 0
        val port = FakeDevicePort(
            onInspect = { _, _ ->
                SkydiveScreenState(
                    topPackage = "com.sgmw.phone",
                    nodes = richNodes(),
                    signature = "phone-$stepCount",
                )
            },
            onSafety = { _, _, _, _ ->
                SkydiveSafetyVerdict.RequireConfirm(reason = "敏感外呼操作", actionSummary = "确认外呼")
            },
            onExecute = { _, _ ->
                stepCount++
                SkydiveExecutionOutcome(success = true)
            },
        )
        val llm = ScriptedLlmProvider(
            responses = listOf(
                """{"action":"tap_element","params":{"element_id":1}}""",
                """{"action":"finish","params":{"summary":"已确认并执行"}}""",
            ),
        )
        val controller = SkydiveController(
            llmProvider = llm,
            devicePort = port,
            config = SkydiveConfig(settleDelayMs = 0L, confirmationTimeoutMs = 5_000L),
            scope = backgroundScope,
            delayFn = {},
        )
        val confirmPromptReady = CompletableDeferred<SkydiveConfirmRequest>()
        val hudJob = launch {
            controller.hudState.collect { hud ->
                if (hud.phase == SkydivePhase.WAITING_CONFIRMATION && hud.pendingConfirm != null) {
                    confirmPromptReady.complete(hud.pendingConfirm)
                }
            }
        }

        val approvedDeferred = async { controller.runTask("外呼联系人", isDriveRestricted = false) }
        val req = confirmPromptReady.await()
        assertEquals("确认外呼", req.actionSummary)
        assertTrue(controller.resolveConfirmation(req.id, approved = true))

        val approvedResult = approvedDeferred.await()
        hudJob.cancel()
        assertTrue(approvedResult.success)
        assertEquals(1, port.executedActions.size)

        // 测试无人触屏确认时超时默认拒绝（fail-closed）
        port.executedActions.clear()
        val timeoutController = SkydiveController(
            llmProvider = ScriptedLlmProvider(listOf("""{"action":"tap_element","params":{"element_id":1}}""")),
            devicePort = port,
            config = SkydiveConfig(settleDelayMs = 0L, confirmationTimeoutMs = 100L),
            scope = backgroundScope,
            delayFn = {},
        )
        val timeoutResult = timeoutController.runTask("再次外呼", isDriveRestricted = false)
        assertFalse(timeoutResult.success)
        assertTrue(timeoutResult.stoppedByUser)
        assertEquals("confirmation_denied", timeoutResult.error)
        assertTrue(port.executedActions.isEmpty())
    }

    @Test
    fun safetyBlockHaltsImmediatelyWithoutExecuting() = runTest {
        val port = FakeDevicePort(
            onInspect = { _, _ ->
                SkydiveScreenState(topPackage = "com.sgmw.vehiclesettings", nodes = richNodes(), signature = "vs-1")
            },
            onSafety = { _, _, _, _ -> SkydiveSafetyVerdict.Block("禁止修改车辆底盘与 ADAS 安全设置") },
        )
        val llm = ScriptedLlmProvider(listOf("""{"action":"tap_element","params":{"element_id":1}}"""))
        val engine = SkydiveEngine(llmProvider = llm, devicePort = port, config = SkydiveConfig(settleDelayMs = 0L), delayFn = {})

        val result = engine.run("task-block", "关闭 ESP")

        assertFalse(result.success)
        assertEquals("safety_blocked", result.error)
        assertTrue(port.executedActions.isEmpty())
    }

    @Test
    fun toolSystemHonorsPerToolTimeoutMillisAndSkydiveToolsWork() = runTest {
        val slowToolWithCustomTimeout = object : Tool {
            override val name = "long_running"
            override val version = 1
            override val category = "test"
            override val description = "长耗时工具"
            override val permission = ToolPermission.Auto
            override val timeoutMillis: Long = 500L
            override val inputSchema = buildJsonObject { put("type", "object") }

            override suspend fun execute(args: JsonObject): ToolResult {
                delay(200L)
                return ToolResult.Ok(buildJsonObject { put("done", true) })
            }
        }
        val toolExceedingCustomTimeout = object : Tool {
            override val name = "too_slow"
            override val version = 1
            override val category = "test"
            override val description = "超过自身超时"
            override val permission = ToolPermission.Auto
            override val timeoutMillis: Long = 80L
            override val inputSchema = buildJsonObject { put("type", "object") }

            override suspend fun execute(args: JsonObject): ToolResult {
                delay(300L)
                return ToolResult.Ok(buildJsonObject { put("done", true) })
            }
        }

        val toolSystem = ToolSystem(timeoutMillis = 50L)
        toolSystem.register(slowToolWithCustomTimeout)
        toolSystem.register(toolExceedingCustomTimeout)

        // 默认超时仅 50ms，但 long_running 覆盖了 500ms -> 应顺利完成
        assertTrue(toolSystem.execute("long_running", buildJsonObject {}) is ToolResult.Ok)
        // too_slow 覆盖 80ms 且耗时 300ms -> 应按 80ms 报超时
        val timedOut = toolSystem.execute("too_slow", buildJsonObject {}) as ToolResult.TimedOut
        assertEquals(80L, timedOut.timeoutMillis)

        // 验证 4 个 Car Skydive 工具的注册、超时配置与基础执行
        val port = FakeDevicePort(
            onInspect = { _, _ ->
                SkydiveScreenState(
                    topPackage = "com.sgmw.navi",
                    nodes = richNodes(),
                    source = "accessibility",
                    signature = "s-tool",
                )
            },
        )
        val controller = SkydiveController(
            llmProvider = ScriptedLlmProvider(listOf("""{"action":"finish","params":{"summary":"完成"}}""")),
            devicePort = port,
            config = SkydiveConfig(settleDelayMs = 0L),
            scope = backgroundScope,
            delayFn = {},
        )
        val doTool = CarSkydiveDoTool(controller)
        assertEquals(120_000L, doTool.timeoutMillis)
        toolSystem.register(doTool)
        toolSystem.register(CarSkydiveInspectTool(port))
        toolSystem.register(CarAppLaunchTool(port))
        toolSystem.register(CarMediaControlTool(port))

        val doResult = toolSystem.execute("car_skydive_do", buildJsonObject { put("goal", "打开导航") }) as ToolResult.Ok
        assertEquals("completed", doResult.fields["status"]?.jsonPrimitive?.content)

        val inspectResult = toolSystem.execute("car_skydive_inspect", buildJsonObject { put("max_elements", 2) }) as ToolResult.Ok
        assertEquals("com.sgmw.navi", inspectResult.fields["top_package"]?.jsonPrimitive?.content)
        assertEquals(2, inspectResult.fields["elements"]!!.jsonArray.size)

        val launchResult = toolSystem.execute("car_launch_app", buildJsonObject { put("app", "高德导航") }) as ToolResult.Ok
        assertEquals("ok", launchResult.fields["status"]?.jsonPrimitive?.content)

        val mediaResult = toolSystem.execute(
            "car_media_control",
            buildJsonObject {
                put("command", "volume_set")
                put("volume", 8)
            },
        ) as ToolResult.Ok
        assertEquals("volume_set", mediaResult.fields["command"]?.jsonPrimitive?.content)

        val badMedia = toolSystem.execute(
            "car_media_control",
            buildJsonObject { put("command", "volume_set"); put("volume", 99) },
        ) as ToolResult.Rejected
        assertEquals(RejectionReason.InvalidInput, badMedia.reason)
    }
}
