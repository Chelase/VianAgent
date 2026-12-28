package com.vian.agent.ui.browser

import com.vian.agent.core.web.BrowserNavigator
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 浏览器导航通道的界面侧实现。
 *
 * 三个动作都由界面层决定：
 * - [showForeground]：停车态在当前页打开（切到浏览器页并加载）；
 * - [showForegroundNewTab]：停车态在新标签页打开（不覆盖用户当前阅读页）；未提供时回退到 [showForeground]；
 * - [enqueue]：驾驶态不能切页，记下来停车后再打开。
 *
 * **切主线程**：通道在 runtime 的协程里被调用，而切页/新建标签都要改 Compose 与 WebView 状态，
 * 从后台线程改会崩。
 */
class BrowserNavigatorAdapter(
    private val showForeground: (String) -> Unit,
    private val enqueue: (String) -> Unit,
    private val showForegroundNewTab: ((String) -> Unit)? = null,
    /** 切页要改 Compose 状态，必须在主线程。单测里换成别的调度器。 */
    private val dispatcher: CoroutineDispatcher = Dispatchers.Main,
) : BrowserNavigator {

    override suspend fun open(url: String, foreground: Boolean): Boolean =
        open(url, foreground, newTab = false)

    override suspend fun open(url: String, foreground: Boolean, newTab: Boolean): Boolean =
        withContext(dispatcher) {
            if (foreground) {
                if (newTab && showForegroundNewTab != null) {
                    showForegroundNewTab.invoke(url)
                } else {
                    showForeground(url)
                }
            } else {
                enqueue(url)
            }
            true
        }
}
