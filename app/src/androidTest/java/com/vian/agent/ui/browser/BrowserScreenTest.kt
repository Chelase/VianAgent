package com.vian.agent.ui.browser

import android.content.Intent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.vian.agent.MainActivity
import com.vian.agent.R
import com.vian.agent.core.web.BrowserSessionHolder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * 车机多标签浏览器页的行为契约：
 * 覆盖 Chrome/Edge 顶部导航工具栏与标签栏、单击内联编辑 Omnibox、
 * http/LAN 放行与云元数据拦截、跨导航栏切换保留标签与会话、以及页面加载替换起始页。
 */
class BrowserScreenTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()

    private fun launch(): ActivityScenario<MainActivity> {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        return ActivityScenario.launch(Intent(context, MainActivity::class.java))
    }

    @Test
    fun browserDestinationIsReachableFromRail() {
        launch().use {
            val context = instrumentation.targetContext
            compose.onAllNodesWithText(context.getString(R.string.nav_browser)).onFirst().performClick()
            compose.onNodeWithContentDescription(context.getString(R.string.browser_back))
                .assertIsDisplayed()
            compose.onNodeWithContentDescription(context.getString(R.string.browser_forward))
                .assertIsDisplayed()
            compose.onNodeWithContentDescription(context.getString(R.string.browser_reload))
                .assertIsDisplayed()
            compose.onNodeWithContentDescription(context.getString(R.string.browser_home))
                .assertIsDisplayed()
            compose.onNodeWithTag("browser_omnibox").assertIsDisplayed()
            compose.onNodeWithTag("browser_new_tab").assertIsDisplayed()
            compose.onNodeWithText(context.getString(R.string.browser_home_title)).assertIsDisplayed()
            capture("browser")
        }
    }

    @Test
    fun omniboxSingleTapEntersInlineEditAndKeepsDraft() {
        launch().use {
            val context = instrumentation.targetContext
            compose.onAllNodesWithText(context.getString(R.string.nav_browser)).onFirst().performClick()
            compose.onNodeWithTag("browser_omnibox").performClick()
            compose.onNodeWithTag("browser_omnibox_input").performTextInput("example.com")
            compose.onNodeWithText("example.com").assertExists()
        }
    }

    @Test
    fun cloudMetadataAddressIsRejectedWithReadableReason() {
        launch().use {
            val context = instrumentation.targetContext
            compose.onAllNodesWithText(context.getString(R.string.nav_browser)).onFirst().performClick()
            compose.onNodeWithTag("browser_omnibox").performClick()
            compose.onNodeWithTag("browser_omnibox_input").performTextInput("http://169.254.169.254/")
            compose.onNodeWithTag("browser_omnibox_go").performClick()
            compose.waitForIdle()
            compose.onAllNodesWithText("禁止访问云元数据地址：169.254.169.254")
                .onFirst()
                .assertExists()
        }
    }

    @Test
    fun httpAndLanAddressesAreAcceptedByGuard() {
        launch().use {
            val context = instrumentation.targetContext
            compose.onAllNodesWithText(context.getString(R.string.nav_browser)).onFirst().performClick()
            compose.onNodeWithTag("browser_omnibox").performClick()
            compose.onNodeWithTag("browser_omnibox_input").performTextInput("http://192.168.1.1/")
            compose.onNodeWithTag("browser_omnibox_go").performClick()
            compose.waitForIdle()
            // 局域网与 HTTP 放行，不应出现安全守卫拒绝提示
            assertTrue(
                compose.onAllNodesWithText("禁止访问云元数据地址", substring = true)
                    .fetchSemanticsNodes().isEmpty(),
            )
            assertTrue(
                compose.onAllNodesWithText("禁止直接使用 IP 地址", substring = true)
                    .fetchSemanticsNodes().isEmpty(),
            )
        }
    }

    @Test
    fun switchingRailPreservesTabsAndSession() {
        launch().use {
            val context = instrumentation.targetContext
            compose.onAllNodesWithText(context.getString(R.string.nav_browser)).onFirst().performClick()
            compose.waitForIdle()

            // 新建第二个标签页
            compose.onNodeWithTag("browser_new_tab").performClick()
            compose.waitForIdle()
            assertEquals(2, BrowserSessionHolder.current()?.listTabs()?.size)

            // 切回首页：会话与多标签应保持存活，不丢失页面状态
            compose.onAllNodesWithText(context.getString(R.string.nav_home)).onFirst().performClick()
            compose.onNodeWithTag("home_screen").assertIsDisplayed()
            compose.waitForIdle()
            assertNotNull("切离浏览器后会话应继续保活", BrowserSessionHolder.current())
            assertEquals(2, BrowserSessionHolder.current()?.listTabs()?.size)

            // 再回浏览器页应完整保留 2 个标签页与顶栏
            compose.onAllNodesWithText(context.getString(R.string.nav_browser)).onFirst().performClick()
            compose.onNodeWithTag("browser_omnibox").assertIsDisplayed()
            assertEquals(2, BrowserSessionHolder.current()?.listTabs()?.size)
        }
    }

    @Test
    fun backFromBrowserReturnsHome() {
        launch().use { scenario ->
            val context = instrumentation.targetContext
            compose.onAllNodesWithText(context.getString(R.string.nav_browser)).onFirst().performClick()
            compose.onNodeWithTag("browser_omnibox").assertIsDisplayed()
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            compose.onNodeWithTag("home_screen").assertIsDisplayed()
        }
    }

    @Test
    fun loadingAPageReplacesStartPageWithContent() {
        launch().use {
            val context = instrumentation.targetContext
            compose.onAllNodesWithText(context.getString(R.string.nav_browser)).onFirst().performClick()
            compose.onNodeWithText(context.getString(R.string.browser_home_title)).assertExists()

            compose.onNodeWithTag("browser_omnibox").performClick()
            compose.onNodeWithTag("browser_omnibox_input").performTextInput("https://example.com")
            compose.onNodeWithTag("browser_omnibox_go").performClick()

            compose.waitUntil(20_000) {
                compose.onAllNodesWithText(context.getString(R.string.browser_home_title))
                    .fetchSemanticsNodes().isEmpty()
            }
            capture("browser-loaded")
        }
    }

    private fun capture(name: String) {
        val tag = InstrumentationRegistry.getArguments().getString("reviewTag") ?: return
        compose.waitForIdle()
        instrumentation.waitForIdleSync()
        Thread.sleep(350)
        val image = instrumentation.uiAutomation.takeScreenshot() ?: return
        val directory = java.io.File(
            instrumentation.targetContext.filesDir,
            "browser-review/$tag",
        ).apply { mkdirs() }
        java.io.File(directory, "$name.png").outputStream().use {
            image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
        }
        image.recycle()
    }
}
