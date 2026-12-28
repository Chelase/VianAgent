package com.vian.agent.ui.browser

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 导航通道的界面侧行为。
 *
 * 覆盖三条分支：停车当前页打开、停车新标签打开、驾驶后台排队。
 */
class BrowserNavigatorAdapterTest {

    @Test
    fun foregroundRequestShowsThePage() = runTest {
        val shown = mutableListOf<String>()
        val queued = mutableListOf<String>()
        val adapter = BrowserNavigatorAdapter(
            showForeground = { shown += it },
            enqueue = { queued += it },
            dispatcher = Dispatchers.Unconfined,
        )
        val ok = adapter.open("https://example.com", foreground = true)
        assertTrue(ok)
        assertEquals(listOf("https://example.com"), shown)
        assertTrue("前台请求不该进排队队列", queued.isEmpty())
    }

    @Test
    fun backgroundRequestIsQueuedInsteadOfShown() = runTest {
        val shown = mutableListOf<String>()
        val queued = mutableListOf<String>()
        val adapter = BrowserNavigatorAdapter(
            showForeground = { shown += it },
            enqueue = { queued += it },
            dispatcher = Dispatchers.Unconfined,
        )
        val ok = adapter.open("https://example.com", foreground = false)
        assertTrue(ok)
        assertEquals(listOf("https://example.com"), queued)
        assertTrue("后台请求不该切页", shown.isEmpty())
    }

    @Test
    fun foregroundNewTabRequestUsesNewTabCallback() = runTest {
        val shown = mutableListOf<String>()
        val shownNewTab = mutableListOf<String>()
        val queued = mutableListOf<String>()
        val adapter = BrowserNavigatorAdapter(
            showForeground = { shown += it },
            enqueue = { queued += it },
            showForegroundNewTab = { shownNewTab += it },
            dispatcher = Dispatchers.Unconfined,
        )
        val ok = adapter.open("https://example.com/agent", foreground = true, newTab = true)
        assertTrue(ok)
        assertEquals(listOf("https://example.com/agent"), shownNewTab)
        assertTrue("新标签请求不应覆盖当前页回调", shown.isEmpty())
        assertTrue(queued.isEmpty())
    }

    @Test
    fun foregroundNewTabFallsBackToShowForegroundWhenUnset() = runTest {
        val shown = mutableListOf<String>()
        val adapter = BrowserNavigatorAdapter(
            showForeground = { shown += it },
            enqueue = { },
            dispatcher = Dispatchers.Unconfined,
        )
        val ok = adapter.open("https://example.com/fallback", foreground = true, newTab = true)
        assertTrue(ok)
        assertEquals(listOf("https://example.com/fallback"), shown)
    }
}
