package com.vian.agent.core.skydive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SkydivePromptTest {

    private val sampleScreen = SkydiveScreenState(
        topPackage = "com.sgmw.navi",
        topActivity = ".activity.MainActivity",
        displayWidth = 1920,
        displayHeight = 1080,
        safeViewport = SkydiveBounds(88, 80, 1920, 992),
        nodes = listOf(
            SkydiveNode(
                id = 1,
                className = "android.widget.EditText",
                text = "去哪儿",
                resourceId = "com.sgmw.navi:id/search_input",
                bounds = SkydiveBounds(140, 120, 720, 190),
                clickable = true,
                editable = true,
            ),
            SkydiveNode(
                id = 2,
                className = "android.widget.Button",
                text = "开始导航",
                bounds = SkydiveBounds(1500, 860, 1840, 940),
                clickable = true,
            ),
        ),
        source = "accessibility",
    )

    @Test
    fun parsesFencedJsonWithProseAndTrailingComma() {
        val raw = """
            好的，我先点击搜索框：
            ```json
            {
              "thought": "先点击搜索框准备输入目的地",
              "narration": "点击导航搜索框",
              "action": "tap_element",
              "params": {
                "element_id": 1,
              },
            }
            ```
            接下来输入地址。
        """.trimIndent()

        val decision = SkydivePrompt.parseDecision(raw, sampleScreen)
        assertTrue(decision is SkydiveDecision.Perform)
        val perform = decision as SkydiveDecision.Perform
        assertEquals("点击导航搜索框", perform.narration)
        val action = perform.action as SkydiveDeviceAction.TapElement
        assertEquals(1, action.elementId)
        assertEquals("去哪儿", action.labelHint)
    }

    @Test
    fun parsesFlatParamsAndAllSupportedActions() {
        val inputDecision = SkydivePrompt.parseDecision(
            """{"action":"input_text","text":"虹桥火车站","element_id":1,"clear_first":true,"submit":true}""",
        ) as SkydiveDecision.Perform
        val input = inputDecision.action as SkydiveDeviceAction.InputText
        assertEquals("虹桥火车站", input.text)
        assertEquals(1, input.elementId)
        assertTrue(input.clearFirst)
        assertTrue(input.submit)

        val tapDecision = SkydivePrompt.parseDecision(
            """{"action":"tap","params":{"x":500,"y":500,"normalized":true}}""",
        ) as SkydiveDecision.Perform
        assertEquals(SkydiveDeviceAction.Tap(500, 500, normalized = true), tapDecision.action)

        val longPress = (SkydivePrompt.parseDecision(
            """{"action":"long_press","params":{"x":300,"y":400,"duration_ms":900}}""",
        ) as SkydiveDecision.Perform).action as SkydiveDeviceAction.LongPress
        assertEquals(900L, longPress.durationMs)

        val swipe = (SkydivePrompt.parseDecision(
            """{"action":"swipe","params":{"x1":960,"y1":800,"x2":960,"y2":200,"duration_ms":400}}""",
        ) as SkydiveDecision.Perform).action as SkydiveDeviceAction.Swipe
        assertEquals(200, swipe.y2)

        val key = (SkydivePrompt.parseDecision(
            """{"action":"keyevent","params":{"key":"back"}}""",
        ) as SkydiveDecision.Perform).action as SkydiveDeviceAction.KeyEvent
        assertEquals("BACK", key.key)

        val launch = (SkydivePrompt.parseDecision(
            """{"action":"launch_app","params":{"app":"QQ音乐"}}""",
        ) as SkydiveDecision.Perform).action as SkydiveDeviceAction.LaunchApp
        assertEquals("QQ音乐", launch.appQuery)

        val uri = (SkydivePrompt.parseDecision(
            """{"action":"open_uri","params":{"uri":"androidauto://navi"}}""",
        ) as SkydiveDecision.Perform).action as SkydiveDeviceAction.OpenUri
        assertEquals("androidauto://navi", uri.uri)

        val media = (SkydivePrompt.parseDecision(
            """{"action":"media_control","params":{"command":"volume_set","volume":9}}""",
        ) as SkydiveDecision.Perform).action as SkydiveDeviceAction.MediaControl
        assertEquals(SkydiveMediaCommand.VOLUME_SET, media.command)
        assertEquals(9, media.volume)

        val wait = (SkydivePrompt.parseDecision(
            """{"action":"wait","params":{"duration_ms":1200}}""",
        ) as SkydiveDecision.Perform).action as SkydiveDeviceAction.Wait
        assertEquals(1200L, wait.durationMs)

        assertTrue(SkydivePrompt.parseDecision("""{"action":"request_vision","params":{"reason":"地图无节点"}}""") is SkydiveDecision.RequestVision)
        assertTrue(SkydivePrompt.parseDecision("""{"action":"ask_user","params":{"prompt":"选哪条路线？"}}""") is SkydiveDecision.AskUser)
        val finish = SkydivePrompt.parseDecision("""{"action":"finish","params":{"summary":"已开始导航"}}""")
        assertEquals(SkydiveDecision.Finish("已开始导航"), finish)
    }

    @Test
    fun rejectsMalformedOrIncompleteDecisions() {
        assertNull(SkydivePrompt.parseDecision("not json at all"))
        assertNull(SkydivePrompt.parseDecision("""{"action":"tap_element","params":{}}"""))
        assertNull(SkydivePrompt.parseDecision("""{"action":"tap","params":{"x":100}}"""))
        assertNull(SkydivePrompt.parseDecision("""{"action":"input_text","params":{"text":""}}"""))
        assertNull(SkydivePrompt.parseDecision("""{"action":"media_control","params":{"command":"volume_set"}}"""))
        assertNull(SkydivePrompt.parseDecision("""{"action":"unknown_op","params":{}}"""))
    }

    @Test
    fun resolvesNormalizedAndPixelCoordinates() {
        assertEquals(960 to 540, SkydivePrompt.resolvePoint(500, 500, true, 1920, 1080))
        assertEquals(1919 to 1079, SkydivePrompt.resolvePoint(1000, 1000, true, 1920, 1080))
        assertEquals(0 to 0, SkydivePrompt.resolvePoint(-10, -20, false, 1920, 1080))
        assertEquals(123 to 456, SkydivePrompt.resolvePoint(123, 456, false, 1920, 1080))
    }

    @Test
    fun formatsObservationWithSteeringAndReflectionHints() {
        val text = SkydivePrompt.formatObservation(
            SkydiveObservationContext(
                goal = "去虹桥火车站",
                appHint = "高德导航",
                step = 2,
                maxSteps = 12,
                screen = sampleScreen,
                history = listOf(SkydiveStepRecord(1, "打开 高德导航", "成功", "com.sgmw.launcher")),
                steeringInstruction = "别走高速，走地面道路",
                reflectionHint = "上一步点击无响应",
                isDriveRestricted = true,
                hasScreenshot = true,
            ),
        )

        assertNotNull(SkydivePrompt.systemPrompt())
        assertTrue(text.contains("去虹桥火车站"))
        assertTrue(text.contains("com.sgmw.navi"))
        assertTrue(text.contains("[1] EditText \"去哪儿\""))
        assertTrue(text.contains("别走高速，走地面道路"))
        assertTrue(text.contains("上一步点击无响应"))
        assertTrue(text.contains("行驶受限"))
        assertTrue(text.contains("已附带本帧截图"))
    }
}
