package com.vian.agent.runtime.moss

import com.vian.agent.core.llm.LlmProvider
import com.vian.agent.core.llm.LlmRequest
import com.vian.agent.core.llm.LlmStreamChunk
import com.vian.agent.core.moss.MossToolExecutionMode
import com.vian.agent.core.moss.MossToolExecutionResult
import com.vian.agent.core.skydive.SkydiveBackendInfo
import com.vian.agent.core.skydive.SkydiveBounds
import com.vian.agent.core.skydive.SkydiveConfig
import com.vian.agent.core.skydive.SkydiveController
import com.vian.agent.core.skydive.SkydiveDeviceAction
import com.vian.agent.core.skydive.SkydiveDevicePort
import com.vian.agent.core.skydive.SkydiveExecutionOutcome
import com.vian.agent.core.skydive.SkydiveMediaCommand
import com.vian.agent.core.skydive.SkydiveNode
import com.vian.agent.core.skydive.SkydivePhase
import com.vian.agent.core.skydive.SkydiveSafetyVerdict
import com.vian.agent.core.skydive.SkydiveScreenState
import com.vian.agent.core.skydive.SkydiveScreenshot
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VianMossToolBridgeTest {

    private class FakePort(
        var safety: (SkydiveDeviceAction, Boolean) -> SkydiveSafetyVerdict = { _, _ -> SkydiveSafetyVerdict.Allow },
        var onInspect: suspend (Boolean, Boolean) -> SkydiveScreenState = { includeShot, _ ->
            SkydiveScreenState(
                topPackage = "com.sgmw.navi",
                nodes = listOf(
                    SkydiveNode(1, "android.widget.Button", text = "搜索", bounds = SkydiveBounds(100, 100, 300, 180), clickable = true),
                    SkydiveNode(2, "android.widget.Button", text = "回家", bounds = SkydiveBounds(320, 100, 520, 180), clickable = true),
                    SkydiveNode(3, "android.widget.Button", text = "去公司", bounds = SkydiveBounds(540, 100, 740, 180), clickable = true),
                    SkydiveNode(4, "android.widget.Button", text = "路线", bounds = SkydiveBounds(760, 100, 960, 180), clickable = true),
                ),
                signature = "navi-home",
                screenshot = if (includeShot) {
                    SkydiveScreenshot(jpegBase64 = "U0NSRUVO", width = 1024, height = 576, isLikelyBlack = false)
                } else {
                    null
                },
            )
        },
        var onExecute: suspend (SkydiveDeviceAction) -> SkydiveExecutionOutcome = {
            SkydiveExecutionOutcome(success = true, detail = "done")
        },
    ) : SkydiveDevicePort {
        val executed = mutableListOf<SkydiveDeviceAction>()

        override suspend fun backendInfo(): SkydiveBackendInfo = SkydiveBackendInfo(
            available = true,
            modeLabel = "Local ADB + Accessibility",
            adbReady = true,
            accessibilityReady = true,
        )

        override suspend fun inspectScreen(includeScreenshot: Boolean, drawSom: Boolean): SkydiveScreenState =
            onInspect(includeScreenshot, drawSom)

        override suspend fun checkSafety(
            action: SkydiveDeviceAction,
            targetNode: SkydiveNode?,
            topPackage: String,
            isDriveRestricted: Boolean,
        ): SkydiveSafetyVerdict = safety(action, isDriveRestricted)

        override suspend fun execute(
            action: SkydiveDeviceAction,
            resolvedTarget: SkydiveNode?,
        ): SkydiveExecutionOutcome {
            executed += action
            return onExecute(action)
        }
    }

    private class FakeLlm(
        private val replies: List<String>,
        private val onCall: (suspend (Int, LlmRequest) -> Unit)? = null,
    ) : LlmProvider {
        override val id = "fake"
        val requests = mutableListOf<LlmRequest>()
        private var idx = 0

        override fun stream(request: LlmRequest): Flow<LlmStreamChunk> = flow {
            val call = idx++
            requests += request
            onCall?.invoke(call, request)
            emit(LlmStreamChunk.Text(replies.getOrElse(call) { replies.last() }))
            emit(LlmStreamChunk.Done)
        }
    }

    @Test
    fun definitionsRespectAllMossProtocolInvariantsAndExcludeVoiceConfirm() {
        val port = FakePort()
        val controller = SkydiveController(
            llmProvider = FakeLlm(listOf("""{"action":"finish","params":{"summary":"ok"}}""")),
            devicePort = port,
            config = SkydiveConfig(settleDelayMs = 0L),
            delayFn = {},
        )
        val bridge = VianMossToolBridge(skydiveController = controller, devicePort = port)

        assertEquals(13, bridge.toolDefinitions.size)
        assertEquals(bridge.toolDefinitions, bridge.definitions)

        // 绝不能暴露语音确认放行工具
        assertTrue(bridge.toolDefinitions.none { it.name.contains("confirm") || it.name.contains("approve") })

        val byName = bridge.toolDefinitions.associateBy { it.name }
        assertEquals(MossToolExecutionMode.SYNC, byName["get_local_time"]!!.executionMode)
        assertTrue(byName["get_local_time"]!!.readOnly)
        assertEquals(MossToolExecutionMode.SYNC, byName["car_skydive_stop"]!!.executionMode)
        assertFalse(byName["car_skydive_stop"]!!.readOnly)
        assertEquals(MossToolExecutionMode.ASYNC_QUERY, byName["web_search"]!!.executionMode)
        assertTrue(byName["web_search"]!!.readOnly)
        assertEquals(MossToolExecutionMode.ASYNC_QUERY, byName["car_skydive_inspect"]!!.executionMode)
        assertTrue(byName["car_skydive_inspect"]!!.readOnly)
        assertEquals(MossToolExecutionMode.ASYNC_EFFECT, byName["car_skydive_do"]!!.executionMode)
        assertFalse(byName["car_skydive_do"]!!.readOnly)
        assertEquals(MossToolExecutionMode.ASYNC_EFFECT, byName["car_skydive_steer"]!!.executionMode)
        assertFalse(byName["car_skydive_steer"]!!.readOnly)
        assertEquals(MossToolExecutionMode.ASYNC_EFFECT, byName["run_vian_agent"]!!.executionMode)
        assertFalse(byName["run_vian_agent"]!!.readOnly)
    }

    @Test
    fun syncFastToolsAndAsyncQueriesDispatchCleanly() = runTest {
        val port = FakePort()
        val controller = SkydiveController(
            llmProvider = FakeLlm(listOf("""{"action":"finish","params":{"summary":"ok"}}""")),
            devicePort = port,
            config = SkydiveConfig(settleDelayMs = 0L),
            scope = backgroundScope,
            delayFn = {},
        )
        val sentImages = mutableListOf<Pair<String, String>>()
        val uiCommands = mutableListOf<String>()
        val bridge = VianMossToolBridge(
            skydiveController = controller,
            devicePort = port,
            vehicleStatusProvider = { "电量 78%，驻车" },
            systemInfoProvider = { "Android 13, RAM 7.45GB" },
            webSearchProvider = { q -> "搜索结果：$q" },
            agentRunner = { t -> "主引擎完成：$t" },
            uiCommandHandler = { cmd ->
                uiCommands += cmd
                "已执行 $cmd"
            },
            onSendScreenImage = { caption, b64 -> sentImages += (caption to b64) },
            nowProvider = { ZonedDateTime.of(2026, 12, 29, 14, 30, 0, 0, ZoneId.of("Asia/Shanghai")) },
        )

        val timeRes = bridge.execute("c1", "get_local_time", buildJsonObject {}) as MossToolExecutionResult.Success
        assertEquals("2026-12-29", timeRes.output["date"]?.jsonPrimitive?.content)
        assertEquals("星期二", timeRes.output["weekday"]?.jsonPrimitive?.content)

        val vehRes = bridge.execute("c2", "get_vehicle_status", buildJsonObject {}) as MossToolExecutionResult.Success
        assertEquals("电量 78%，驻车", vehRes.output["vehicle_status"]?.jsonPrimitive?.content)

        val mediaRes = bridge.execute(
            "c3",
            "car_media_control",
            buildJsonObject { put("command", "next") },
        ) as MossToolExecutionResult.Success
        assertEquals("next", mediaRes.output["command"]?.jsonPrimitive?.content)
        assertEquals(SkydiveDeviceAction.MediaControl(SkydiveMediaCommand.NEXT), port.executed[0])

        val launchRes = bridge.execute(
            "c4",
            "car_launch_app",
            buildJsonObject { put("app", "高德导航") },
        ) as MossToolExecutionResult.Success
        assertEquals("高德导航", launchRes.output["app"]?.jsonPrimitive?.content)

        val uiRes = bridge.execute(
            "c5",
            "vian_ui_command",
            buildJsonObject { put("command", "go_home") },
        ) as MossToolExecutionResult.Success
        assertEquals(listOf("go_home"), uiCommands)
        assertEquals("go_home", uiRes.output["command"]?.jsonPrimitive?.content)

        val searchRes = bridge.execute(
            "c6",
            "web_search",
            buildJsonObject { put("query", "上海天气") },
        ) as MossToolExecutionResult.Success
        assertEquals("搜索结果：上海天气", searchRes.output["result"]?.jsonPrimitive?.content)

        val inspectRes = bridge.execute(
            "c7",
            "car_skydive_inspect",
            buildJsonObject {
                put("attach_screenshot", true)
                put("question", "屏幕上有什么图标？")
            },
        ) as MossToolExecutionResult.Success
        assertEquals("true", inspectRes.output["screenshot_attached"]?.jsonPrimitive?.content)
        assertEquals(1, sentImages.size)
        assertEquals("屏幕上有什么图标？", sentImages[0].first)
        assertEquals("U0NSRUVO", sentImages[0].second)

        val agentRes = bridge.execute(
            "c8",
            "run_vian_agent",
            buildJsonObject { put("task", "帮我整理行程") },
        ) as MossToolExecutionResult.Success
        assertEquals("主引擎完成：帮我整理行程", agentRes.output["answer"]?.jsonPrimitive?.content)
    }

    @Test
    fun drivingRestrictionBlocksSensitiveAppLaunch() = runTest {
        val port = FakePort(
            safety = { _, driving ->
                if (driving) {
                    SkydiveSafetyVerdict.Block("DriveRestricted: 拨打电话需停车")
                } else {
                    SkydiveSafetyVerdict.RequireConfirm("打开电话需屏幕确认")
                }
            },
        )
        val controller = SkydiveController(
            llmProvider = FakeLlm(listOf("""{"action":"finish","params":{"summary":"ok"}}""")),
            devicePort = port,
            scope = backgroundScope,
            delayFn = {},
        )
        var driving = true
        val bridge = VianMossToolBridge(
            skydiveController = controller,
            devicePort = port,
            isDriveRestricted = { driving },
        )

        val driveBlocked = bridge.execute(
            "c1",
            "car_launch_app",
            buildJsonObject { put("app", "蓝牙电话") },
        ) as MossToolExecutionResult.Failed
        assertEquals("drive_restricted", driveBlocked.errorCode)
        assertTrue(port.executed.isEmpty())

        driving = false
        val parkedConfirm = bridge.execute(
            "c2",
            "car_launch_app",
            buildJsonObject { put("app", "蓝牙电话") },
        ) as MossToolExecutionResult.Failed
        assertEquals("touch_confirmation_required", parkedConfirm.errorCode)
        assertTrue(port.executed.isEmpty())
    }

    @Test
    fun skydiveDoSupportsMidFlightSteeringAndInstantKillSwitch() = runTest {
        val step1Done = CompletableDeferred<Unit>()
        val allowStep2 = CompletableDeferred<Unit>()
        var screenStage = 0

        val port = FakePort(
            onInspect = { _, _ ->
                SkydiveScreenState(
                    topPackage = "com.sgmw.navi",
                    nodes = listOf(
                        SkydiveNode(1, "Button", text = "搜索", bounds = SkydiveBounds(10, 10, 100, 100), clickable = true),
                        SkydiveNode(2, "Button", text = "路线", bounds = SkydiveBounds(110, 10, 200, 100), clickable = true),
                        SkydiveNode(3, "Button", text = "开始", bounds = SkydiveBounds(210, 10, 300, 100), clickable = true),
                        SkydiveNode(4, "Button", text = "取消", bounds = SkydiveBounds(310, 10, 400, 100), clickable = true),
                    ),
                    signature = "stage-$screenStage",
                )
            },
            onExecute = {
                screenStage++
                if (screenStage == 1) {
                    step1Done.complete(Unit)
                    allowStep2.await()
                }
                SkydiveExecutionOutcome(success = true)
            },
        )
        val llm = FakeLlm(
            listOf(
                """{"action":"launch_app","params":{"app":"高德导航"}}""",
                """{"action":"finish","params":{"summary":"已切高速优先"}}""",
            ),
        )
        val controller = SkydiveController(
            llmProvider = llm,
            devicePort = port,
            config = SkydiveConfig(settleDelayMs = 0L),
            scope = backgroundScope,
            delayFn = {},
        )
        val bridge = VianMossToolBridge(skydiveController = controller, devicePort = port)

        // 1. 测试运行中查状态 + 中途语音 steer
        val doTask = async {
            bridge.execute("call-do-1", "car_skydive_do", buildJsonObject { put("goal", "去虹桥机场") })
        }
        step1Done.await()

        val status = bridge.execute("call-st", "car_skydive_status", buildJsonObject {}) as MossToolExecutionResult.Success
        assertEquals("true", status.output["is_running"]?.jsonPrimitive?.content)

        val steerRes = bridge.execute(
            "call-steer",
            "car_skydive_steer",
            buildJsonObject { put("instruction", "走高速优先") },
        ) as MossToolExecutionResult.Success
        assertEquals("steered", steerRes.output["status"]?.jsonPrimitive?.content)

        allowStep2.complete(Unit)
        val doRes = doTask.await() as MossToolExecutionResult.Success
        assertEquals("completed", doRes.output["status"]?.jsonPrimitive?.content)
        assertTrue(llm.requests[1].messages.last().content.contains("走高速优先"))

        // 2. 测试零确认紧急喊停（car_skydive_stop）
        val enteredLlm = CompletableDeferred<Unit>()
        val blockLlm = CompletableDeferred<Unit>()
        val blockingController = SkydiveController(
            llmProvider = FakeLlm(
                listOf("""{"action":"finish","params":{"summary":"never"}}"""),
                onCall = { _, _ ->
                    enteredLlm.complete(Unit)
                    blockLlm.await()
                },
            ),
            devicePort = port,
            config = SkydiveConfig(settleDelayMs = 0L),
            scope = backgroundScope,
            delayFn = {},
        )
        val stopBridge = VianMossToolBridge(skydiveController = blockingController, devicePort = port)
        val runningDo = async {
            stopBridge.execute("call-do-2", "car_skydive_do", buildJsonObject { put("goal", "打开音乐") })
        }
        enteredLlm.await()

        val stopRes = stopBridge.execute(
            "call-stop",
            "car_skydive_stop",
            buildJsonObject { put("reason", "算了不开了") },
        ) as MossToolExecutionResult.Success
        assertEquals("stopped", stopRes.output["status"]?.jsonPrimitive?.content)

        val stoppedOutcome = runningDo.await() as MossToolExecutionResult.Success
        assertEquals("stopped", stoppedOutcome.output["status"]?.jsonPrimitive?.content)
        assertEquals(SkydivePhase.STOPPED, blockingController.hudState.value.phase)
    }
}
