package com.vian.agent.ui.chat

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.vian.agent.R
import com.vian.agent.runtime.RuntimeStatus
import com.vian.agent.ui.components.VianAppShell
import com.vian.agent.ui.components.VianDestination
import com.vian.agent.ui.theme.VianAgentTheme
import com.vian.agent.ui.voice.VoiceUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

/**
 * 助手回答里的链接可点，并交给宿主去打开内置浏览器。
 */
class ChatLinkTest {

    @get:Rule
    val compose = createComposeRule()

    private fun render(entries: List<ChatEntry>, onOpenLink: (String) -> Unit) {
        compose.setContent {
            VianAgentTheme(darkTheme = true) {
                VianAppShell(VianDestination.Chat, false, {}) {
                    ChatScreen(
                        entries = entries,
                        status = RuntimeStatus.EMPTY.copy(llmConfigured = true, llmDescribe = "fixture"),
                        busy = false,
                        voiceState = VoiceUiState(blockedReasonRes = R.string.voice_err_no_service),
                        onOpenSettings = {},
                        onSend = {},
                        onVoiceToggle = {},
                        onOpenLink = onOpenLink,
                    )
                }
            }
        }
    }

    @Test
    fun clickingLinkInAssistantReplyReportsTheUrl() {
        var opened: String? = null
        render(
            listOf(
                ChatEntry.Assistant("参考资料：https://example.com/docs 谢谢"),
            ),
        ) { opened = it }

        // 链接在语义树里是独立节点，用 substring 匹配
        compose.onNodeWithText("https://example.com/docs", substring = true).assertExists()
        compose.onAllNodesWithText("https://example.com/docs", substring = true).onFirst().performClick()
        assertEquals("https://example.com/docs", opened)
    }

    @Test
    fun assistantLanAndHttpLinksUseEmbeddedBrowser() {
        var opened: String? = null
        val url = "http://192.168.0.1/"
        render(listOf(ChatEntry.Assistant(url))) { opened = it }
        compose.onNodeWithText(url).performClick()
        assertEquals(url, opened)
    }

    @Test
    fun metadataAddressCannotBeOpened() {
        var opened: String? = null
        val url = "http://169.254.169.254/"
        render(
            listOf(
                ChatEntry.Assistant(url),
            ),
        ) { opened = it }

        compose.onNodeWithText(url).assertIsDisplayed().performClick()
        assertNull(opened)
    }

    @Test
    fun userInputIsKeptAsPlainText() {
        var opened: String? = null
        val url = "https://example.com"
        render(listOf(ChatEntry.User(url))) { opened = it }
        compose.onNodeWithText(url).assertIsDisplayed().performClick()
        assertNull(opened)
    }
}
