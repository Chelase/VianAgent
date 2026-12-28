package com.vian.agent

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Rule
import org.junit.Test

class MainActivityTest {
    @get:Rule val composeRule = createAndroidComposeRule<MainActivity>()

    @Test fun homeScreen_displaysBrandAndNavigation() {
        composeRule.onNodeWithText("首页").assertIsDisplayed()
        composeRule.onNodeWithText("对话").assertIsDisplayed()
        composeRule.onNodeWithText("浏览器").assertIsDisplayed()
        composeRule.onNodeWithText("设置").assertIsDisplayed()
        // 工程师诊断已收拢到设置内，不再占用主导航。
        composeRule.onNodeWithText("工程").assertDoesNotExist()
    }

    @Test fun homeScreen_defaultsToChineseAndShowsRealDevice() {
        composeRule.onNodeWithText("你好，我是", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("网络").assertExists()
    }

    @Test fun generalSettings_exposesLanguageSwitch() {
        composeRule.onNodeWithText("设置").performClick()
        composeRule.onNodeWithText("通用").performClick()
        composeRule.onNodeWithTag("settings_language").performScrollTo().assertIsDisplayed()
    }

    @Test fun engineerMode_canOpenFromSettingsAndReturn() {
        composeRule.onNodeWithText("设置").performClick()
        composeRule.onNodeWithText("通用").performClick()
        composeRule.onNodeWithTag("settings_engineer").performScrollTo().performClick()
        composeRule.onNodeWithText("工程师模式").assertIsDisplayed()
        composeRule.onNodeWithText("只读诊断").assertIsDisplayed()
        composeRule.onNodeWithText("返回").performClick()
        composeRule.onNodeWithText("通用").assertIsDisplayed()
        composeRule.onNodeWithText("首页").performClick()
        composeRule.onNodeWithText("你好，我是", substring = true).assertIsDisplayed()
    }
}
