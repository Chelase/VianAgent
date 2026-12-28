package com.vian.agent.ui.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.vian.agent.core.tools.mcp.McpServerConfig
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/**
 * 设置页的界面契约：保存按钮在必填项为空或未变化时禁用，点击后回传输入框里的值；
 * MCP 来源需要先选中才允许删除，并在删除前二次确认。
 */
class SettingsScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun saveModelButtonIsDisabledUntilUrlAndModelAreFilled() {
        var saved: Triple<String, String, String>? = null
        var current by mutableStateOf<Triple<String, String, String>?>(null)
        composeRule.setContent {
            SettingsScreen(
                currentLlm = current,
                mcpServers = emptyList(),
                onSaveModel = { url, model, key ->
                    saved = Triple(url, model, key)
                    current = Triple(url, model, key)
                },
                onSaveMcp = { _, _ -> },
                onDeleteMcp = {},
            )
        }

        composeRule.onNodeWithText("保存模型配置").performScrollTo().assertIsNotEnabled()

        composeRule.onNodeWithText("Base URL").performScrollTo().performTextInput("https://relay.example/v1")
        composeRule.onNodeWithText("保存模型配置").assertIsNotEnabled()

        composeRule.onNodeWithText("模型名").performScrollTo().performTextInput("gpt-ish")
        composeRule.onNodeWithText("保存模型配置").performScrollTo().assertIsEnabled().performClick()

        assertEquals(Triple("https://relay.example/v1", "gpt-ish", ""), saved)
        composeRule.onNodeWithText("已保存").assertExists()
    }

    @Test
    fun existingSourcesAreListedAndDeletableOnlyAfterSelectionAndConfirm() {
        val servers = listOf(McpServerConfig(id = "fixture", url = "http://localhost:9101/mcp"))
        var deleted: String? = null
        composeRule.setContent {
            SettingsScreen(
                currentLlm = Triple("https://a/v1", "m", "k"),
                mcpServers = servers,
                onSaveModel = { _, _, _ -> },
                onSaveMcp = { _, _ -> },
                onDeleteMcp = { deleted = it },
            )
        }

        composeRule.onNodeWithText("http://localhost:9101/mcp").performScrollTo().assertExists()
        composeRule.onNodeWithText("ask").assertExists()
        // 未选中来源时删除入口不出现
        composeRule.onNodeWithText("删除来源").assertDoesNotExist()

        composeRule.onNodeWithTag("settings_mcp_source_fixture").performScrollTo().performClick()
        composeRule.onNodeWithText("删除来源").performScrollTo().assertIsEnabled().performClick()
        composeRule.onNodeWithTag("settings_mcp_confirm").assertIsDisplayed().performClick()
        assertEquals("fixture", deleted)
    }

    @Test
    fun noSourcesShowsEmptyStateAndDeleteIsBlocked() {
        composeRule.setContent {
            SettingsScreen(
                currentLlm = null,
                mcpServers = emptyList(),
                onSaveModel = { _, _, _ -> },
                onSaveMcp = { _, _ -> },
                onDeleteMcp = {},
            )
        }

        composeRule.onNodeWithText("尚未添加任何 MCP 来源").performScrollTo().assertExists()
        composeRule.onNodeWithText("删除来源").assertDoesNotExist()
    }
}
