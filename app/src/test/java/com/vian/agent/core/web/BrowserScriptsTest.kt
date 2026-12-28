package com.vian.agent.core.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 浏览器脚本构造与结果解析测试（覆盖 readPage、snapshot @eN、ref 交互与转义安全）。
 */
class BrowserScriptsTest {

    // ------------------------------------------------------------- 字符串转义

    @Test
    fun escapesQuotesSoSelectorCannotEscapeTheStringLiteral() {
        val escaped = BrowserScripts.jsString("\"; alert(1); //")
        assertEquals("\"\\\"; alert(1); //\"", escaped)
    }

    @Test
    fun escapesBackslashSoItCannotEscapeTheClosingQuote() {
        val escaped = BrowserScripts.jsString("\\")
        assertEquals("\"\\\\\"", escaped)
    }

    @Test
    fun escapesNewlinesAndTabs() {
        assertEquals("\"a\\nb\"", BrowserScripts.jsString("a\nb"))
        assertEquals("\"a\\tb\"", BrowserScripts.jsString("a\tb"))
    }

    @Test
    fun escapesLineAndParagraphSeparators() {
        assertEquals("\"a\\u2028b\"", BrowserScripts.jsString("a\u2028b"))
        assertEquals("\"a\\u2029b\"", BrowserScripts.jsString("a\u2029b"))
    }

    @Test
    fun escapesControlCharacters() {
        assertEquals("\"a\\u0000b\"", BrowserScripts.jsString("a\u0000b"))
    }

    @Test
    fun keepsOrdinaryTextIntact() {
        assertEquals("\"button.submit\"", BrowserScripts.jsString("button.submit"))
        assertEquals("\"登录\"", BrowserScripts.jsString("登录"))
    }

    // ------------------------------------------------------------- 脚本构造

    @Test
    fun clickScriptEmbedsSelectorAsStringLiteral() {
        val script = BrowserScripts.click("button.submit", null)
        assertTrue(script.contains("\"button.submit\""))
    }

    @Test
    fun clickScriptEmbedsTextAsStringLiteral() {
        val script = BrowserScripts.click(null, "登录")
        assertTrue(script.contains("\"登录\""))
    }

    @Test
    fun clickScriptDoesNotEmbedRawSelectorWhenAbsent() {
        val script = BrowserScripts.click(null, "登录")
        assertTrue(script.contains("var sel = null"))
    }

    @Test
    fun fillScriptUsesNativeSetterSoFrameworksSeeTheChange() {
        val script = BrowserScripts.fill("#q", "hello", null)
        assertTrue(script.contains("getOwnPropertyDescriptor"))
        assertTrue(script.contains("dispatchEvent"))
        assertTrue(script.contains("'input'"))
        assertTrue(script.contains("'change'"))
    }

    @Test
    fun fillScriptEmbedsValueSafely() {
        val script = BrowserScripts.fill("#q", "\"x\"", null)
        assertTrue(script.contains("\\\"x\\\""))
    }

    @Test
    fun scrollScriptSupportsBothSelectorAndPosition() {
        assertTrue(BrowserScripts.scroll("#footer", null).contains("scrollIntoView"))
        assertTrue(BrowserScripts.scroll(null, 500).contains("scrollTo"))
    }

    @Test
    fun waitScriptOnlyProbesWithoutBlocking() {
        val script = BrowserScripts.waitFor("#result")
        assertTrue(script.contains("querySelector"))
        assertFalse(script.contains("await"))
    }

    @Test
    fun readScriptPrefersArticleThenMainThenBodyAndStripsNoise() {
        val script = BrowserScripts.readPage()
        assertTrue(script.contains("querySelector('article')"))
        assertTrue(script.contains("querySelector('main')"))
        assertTrue(script.contains("document.body"))
        assertTrue(script.contains("script,style"))
        assertTrue(script.contains("nav,footer,aside"))
        assertTrue(script.contains("chrome-error://"))
    }

    @Test
    fun snapshotScriptAssignsDataVianRefAndRejectsChromeError() {
        val script = BrowserScripts.snapshot(
            interactiveOnly = true,
            viewportOnly = true,
            includeUrls = true,
            rootSelector = "#main",
            maxNodes = 80,
        )
        assertTrue(script.contains("data-vian-ref"))
        assertTrue(script.contains("chrome-error://"))
        assertTrue(script.contains("\"#main\""))
        assertTrue(script.contains("var maxNodes = 80;"))
        assertFalse("不得返回 JSON.stringify", script.contains("JSON.stringify"))
        assertFalse("需保持 ES5 兼容，不使用箭头函数", script.contains("=>"))
    }

    @Test
    fun refActionScriptsStripAtSignAndEscapeArgs() {
        val click = BrowserScripts.clickRef("@e3", null, null)
        assertTrue(click.contains("var refId = \"e3\""))
        assertTrue(click.contains("data-vian-ref"))

        val fill = BrowserScripts.fillRef("e5", null, "hello \"world\"", null)
        assertTrue(fill.contains("var refId = \"e5\""))
        assertTrue(fill.contains("hello \\\"world\\\""))
        assertTrue(fill.contains("getOwnPropertyDescriptor"))

        val select = BrowserScripts.selectOption("@e7", null, "北京")
        assertTrue(select.contains("var refId = \"e7\""))
        assertTrue(select.contains("\"北京\""))

        val press = BrowserScripts.pressKey("Enter", "@e1", null)
        assertTrue(press.contains("var keyName = \"Enter\""))
        assertTrue(press.contains("var refId = \"e1\""))
        assertTrue(press.contains("requestSubmit"))

        val dir = BrowserScripts.scrollDirection("DOWN", 450)
        assertTrue(dir.contains("var dir = \"down\""))
        assertTrue(dir.contains("var amt = 450"))

        val waitText = BrowserScripts.waitForText("登录成功")
        assertTrue(waitText.contains("\"登录成功\""))
        assertFalse(waitText.contains("await"))

        val waitUrl = BrowserScripts.waitForUrlContains("/dashboard")
        assertTrue(waitUrl.contains("\"/dashboard\""))
        assertFalse(waitUrl.contains("await"))
    }

    // ------------------------------------------------------------- 结果解析

    @Test
    fun parsesReadResultAndHonorsCustomMaxChars() {
        val raw = """{"status":"ok","url":"https://a.com/x","title":"标题","content":"0123456789"}"""
        val full = BrowserScripts.parseRead(raw) as BrowserScripts.ReadResult.Ok
        assertEquals("https://a.com/x", full.url)
        assertEquals("标题", full.title)
        assertEquals("0123456789", full.content)
        assertFalse(full.truncated)

        val clipped = BrowserScripts.parseRead(raw, maxChars = 4) as BrowserScripts.ReadResult.Ok
        assertEquals("0123", clipped.content)
        assertTrue(clipped.truncated)
    }

    @Test
    fun truncatesOversizedContent() {
        val big = "x".repeat(BrowserScripts.MAX_CONTENT_CHARS + 500)
        val raw = """{"status":"ok","url":"https://a.com","title":"t","content":"$big"}"""
        val result = BrowserScripts.parseRead(raw) as BrowserScripts.ReadResult.Ok
        assertTrue(result.truncated)
        assertEquals(BrowserScripts.MAX_CONTENT_CHARS, result.content.length)
    }

    @Test
    fun reportsReadFailureAndLoadingCorrectly() {
        val failed = BrowserScripts.parseRead("""{"status":"error","detail":"页面异常"}""")
        assertTrue(failed is BrowserScripts.ReadResult.Failed)
        assertEquals("页面异常", (failed as BrowserScripts.ReadResult.Failed).reason)

        assertTrue(BrowserScripts.parseRead("null") is BrowserScripts.ReadResult.Loading)
        assertTrue(BrowserScripts.parseRead("not json at all") is BrowserScripts.ReadResult.Failed)
    }

    @Test
    fun parsesSnapshotResult() {
        val raw = """{"status":"ok","url":"https://cn.bing.com","title":"必应","tree":"@e1 [input type=\"text\"] placeholder=\"搜索\"\n@e2 [button] \"搜索\"","nodeCount":2,"truncated":false}"""
        val ok = BrowserScripts.parseSnapshot(raw) as BrowserScripts.SnapshotResult.Ok
        assertEquals("https://cn.bing.com", ok.url)
        assertEquals("必应", ok.title)
        assertEquals(2, ok.nodeCount)
        assertFalse(ok.truncated)
        assertTrue(ok.tree.contains("@e1"))

        assertTrue(BrowserScripts.parseSnapshot("null") is BrowserScripts.SnapshotResult.Loading)
        assertTrue(
            BrowserScripts.parseSnapshot("""{"status":"loading","detail":"渲染中"}""")
                is BrowserScripts.SnapshotResult.Loading,
        )
        val err = BrowserScripts.parseSnapshot("""{"status":"error","detail":"错误页"}""")
        assertTrue(err is BrowserScripts.SnapshotResult.Failed)
        assertEquals("错误页", (err as BrowserScripts.SnapshotResult.Failed).reason)
    }

    @Test
    fun parsesActOkAndNotFoundAndError() {
        val ok = BrowserScripts.parseAct("""{"status":"ok","tag":"BUTTON","label":"登录"}""")
        assertTrue(ok is BrowserScripts.ActResult.Ok)
        ok as BrowserScripts.ActResult.Ok
        assertEquals("BUTTON", ok.tag)
        assertEquals("登录", ok.label)

        val notFound = BrowserScripts.parseAct("""{"status":"not_found"}""")
        assertTrue(notFound is BrowserScripts.ActResult.NotFound)

        val failed = BrowserScripts.parseAct("""{"status":"error","detail":"boom"}""")
        assertTrue(failed is BrowserScripts.ActResult.Failed)
        assertEquals("boom", (failed as BrowserScripts.ActResult.Failed).reason)
    }

    @Test
    fun parseWaitReportsHitAndMiss() {
        assertTrue(BrowserScripts.parseWait("""{"status":"ok","found":true}"""))
        assertFalse(BrowserScripts.parseWait("""{"status":"not_found","found":false}"""))
    }
}
