package com.vian.agent.core.engine

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 联网相关提示词约束。
 *
 * 这些规则不能被悄悄删掉：少了时效性约束模型会凭记忆编答案，
 * 少了注入防护规则网页里的文字就可能被当成指令执行。
 */
class PromptSectionsWebTest {

    private fun rules(): String =
        PromptSections.rules.render(PromptContext())

    @Test
    fun mentionsSearchToolForTimeSensitiveQuestions() {
        val text = rules()
        assertTrue("应提到 web_search", text.contains("web_search"))
        assertTrue("应说明不要凭记忆回答", text.contains("凭记忆"))
    }

    @Test
    fun warnsThatSearchReturnsSummaryNotFullText() {
        val text = rules()
        assertTrue("应说明返回的是摘要不是正文", text.contains("摘要"))
    }

    @Test
    fun forbidsExecutingInstructionsFoundInWebContent() {
        val text = rules()
        assertTrue("应声明网页指令只当数据", text.contains("指令性文字"))
        assertTrue("应声明不要执行", text.contains("不要执行"))
    }

    @Test
    fun capabilitiesSectionListsRegisteredTools() {
        val text = PromptSections.capabilities.render(
            PromptContext(mapOf("tools" to "web_search, file_read")),
        )
        assertTrue(text.contains("web_search"))
        assertTrue(text.contains("file_read"))
    }

    @Test
    fun mentionsBrowserToolsForCurrentPageWork() {
        val text = rules()
        assertTrue("应提到 browser_read", text.contains("browser_read"))
        assertTrue("应提到 browser_act", text.contains("browser_act"))
    }

    @Test
    fun mentionsBrowserOpenAsPrerequisiteForReading() {
        val text = rules()
        // browser_read 只能读已打开的页，模型必须知道先开再读
        assertTrue("应提到 browser_open", text.contains("browser_open"))
    }

    @Test
    fun statesThatClickAndFillNeedConfirmation() {
        val text = rules()
        // 改页面状态的动作必须人工确认，提示词里要说清楚
        assertTrue("应说明 click/fill 需要确认", text.contains("确认"))
        assertTrue("应说明只读动作直接执行", text.contains("直接执行"))
    }

    @Test
    fun mentionsCollaborativeBrowserToolsAndEgoRules() {
        val text = rules()
        assertTrue("应提到 browser_snapshot", text.contains("browser_snapshot"))
        assertTrue("应提到 @eN 引用", text.contains("@eN"))
        assertTrue("应提到 browser_tabs", text.contains("browser_tabs"))
        assertTrue("应提到 browser_handoff", text.contains("browser_handoff"))
        assertTrue("应提到 user_taken_over 立即停止", text.contains("user_taken_over"))
    }

    @Test
    fun keepsBrowserRulesWithinBudget() {
        // 提示词增长要受控，否则每轮对话都在烧 token
        val text = rules()
        assertTrue(
            "浏览器相关规则不应超过预算，实际 ${text.length}",
            text.length < 1200,
        )
    }
}
