package com.vian.agent.ui.chat

import android.graphics.Bitmap
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.vian.agent.R
import com.vian.agent.runtime.RuntimeStatus
import com.vian.agent.ui.components.VianAppShell
import com.vian.agent.ui.components.VianDestination
import com.vian.agent.ui.theme.VianAgentTheme
import com.vian.agent.ui.voice.VoicePhase
import com.vian.agent.ui.voice.VoiceUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.io.File

class ChatScreenTest {
    @get:Rule val compose = createComposeRule()

    @Test fun conversationRendersToolTrailAndSendsOnlyNonBlankInput() {
        var sent: String? = null
        val entries = listOf(
            ChatEntry.User("查看车辆状态"),
            ChatEntry.ToolCalled("vehicle_status", "{}"),
            ChatEntry.ToolFinished("vehicle_status", "ok", "test fixture: battery=78%"),
            ChatEntry.Assistant("测试数据：动力电池 78%。此消息仅用于界面测试。" + "较长回复应在气泡的最大宽度内自然换行，仍与左侧边缘对齐。".repeat(4)),
        )
        compose.setContent {
            VianAgentTheme(darkTheme = true) {
                VianAppShell(VianDestination.Chat, false, {}) {
                    ChatScreen(entries, RuntimeStatus.EMPTY.copy(llmConfigured = true, llmDescribe = "UI test fixture"),
                        false, VoiceUiState(blockedReasonRes = R.string.voice_err_no_service), {}, { sent = it }, {})
                }
            }
        }
        compose.onNodeWithText("test fixture: battery=78%").assertDoesNotExist()
        compose.onNodeWithText("vehicle_status").performClick()
        compose.onNodeWithText("{}").assertExists()
        compose.onNodeWithText("test fixture: battery=78%").assertExists()
        compose.onNodeWithText("vehicle_status").performClick()
        compose.onNodeWithText("test fixture: battery=78%").assertDoesNotExist()
        val send = InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.chat_send)
        compose.onNodeWithText(send).assertIsNotEnabled()
        captureFixture()
        compose.onNode(hasSetTextAction()).performTextInput("  hello  ")
        compose.onNodeWithText(send).assertIsEnabled()
        // 长回复场景使用键盘发送动作，避免测试宿主的 IME resize 与触控坐标竞争。
        // MainActivity 的真实发送按钮另由本地 HTTP + rail 切页用例覆盖。
        compose.onNode(hasSetTextAction()).performImeAction()
        assertEquals("hello", sent)
        compose.onNodeWithText(send).assertIsNotEnabled()
    }

    @Test fun microphoneWithOnlyPermissionMissingCanRequestPermission() {
        var requests = 0
        compose.setContent {
            VianAgentTheme {
                ChatScreen(emptyList(), RuntimeStatus.EMPTY, false,
                    VoiceUiState(needsPermission = true, blockedReasonRes = R.string.voice_err_permission),
                    {}, {}, { requests++ })
            }
        }
        val label = InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.voice_action_listen)
        compose.onNodeWithContentDescription(label).assertIsEnabled().performClick()
        assertEquals(1, requests)
    }

    @Test fun unconfiguredModelOffersSettingsBeforeSending() {
        var opened = false
        compose.setContent {
            VianAgentTheme {
                ChatScreen(emptyList(), RuntimeStatus.EMPTY, false, VoiceUiState(),
                    { opened = true }, { error("No model configured") }, {})
            }
        }
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        compose.onNodeWithText(context.getString(R.string.chat_set_up_model)).performClick()
        assertEquals(true, opened)
        compose.onNode(hasSetTextAction()).performTextInput("draft")
        compose.onNodeWithText(context.getString(R.string.chat_send)).assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).performImeAction()
        compose.onNodeWithText("draft").assertExists()
    }

    @Test fun partialSpeechKeepsKeyboardDraftAndCannotBeSubmittedTwice() {
        var sent: String? = null
        val voice = mutableStateOf(VoiceUiState(usable = true))
        compose.setContent {
            VianAgentTheme {
                ChatScreen(emptyList(), RuntimeStatus.EMPTY.copy(llmConfigured = true),
                    false, voice.value, {}, { sent = it }, {})
            }
        }
        compose.onNode(hasSetTextAction()).performTextInput("draft")
        compose.runOnIdle { voice.value = voice.value.copy(phase = VoicePhase.LISTENING, partial = "spoken") }
        compose.onAllNodesWithText("spoken").assertCountEquals(1)
        compose.onNodeWithText("draft").assertExists()
        compose.onNode(hasSetTextAction()).performImeAction()
        assertEquals(null, sent)
        compose.runOnIdle { voice.value = VoiceUiState(usable = true) }
        compose.onNodeWithText("spoken").assertDoesNotExist()
        compose.onNode(hasSetTextAction()).performImeAction()
        assertEquals("draft", sent)
    }

    @Test fun newSessionButtonAppearsOnlyWhenIdleWithEntriesAndInvokesClear() {
        var cleared = 0
        val entries = mutableStateOf<List<ChatEntry>>(emptyList())
        val busy = mutableStateOf(false)
        compose.setContent {
            VianAgentTheme {
                ChatScreen(
                    entries = entries.value,
                    status = RuntimeStatus.EMPTY.copy(llmConfigured = true),
                    busy = busy.value,
                    voiceState = VoiceUiState(),
                    onOpenSettings = {},
                    onSend = {},
                    onVoiceToggle = {},
                    onClearSession = { cleared++ },
                )
            }
        }
        compose.onNodeWithTag("chat_new_session").assertDoesNotExist()
        compose.runOnIdle { entries.value = listOf(ChatEntry.User("你好")) }
        compose.onNodeWithTag("chat_new_session").assertIsDisplayed().performClick()
        assertEquals(1, cleared)
        compose.runOnIdle { busy.value = true }
        compose.onNodeWithTag("chat_new_session").assertDoesNotExist()
    }

    private fun captureFixture() {
        val args = InstrumentationRegistry.getArguments()
        val tag = args.getString("reviewTag") ?: return
        compose.waitForIdle()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val image = instrumentation.uiAutomation.takeScreenshot() ?: error("原生截图失败")
        val directory = File(instrumentation.targetContext.filesDir, "v6-review/$tag").apply { mkdirs() }
        File(directory, "chat-fixture.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        image.recycle()
    }
}
