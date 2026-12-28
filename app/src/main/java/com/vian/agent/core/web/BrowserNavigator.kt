package com.vian.agent.core.web

/**
 * 浏览器导航通道：工具层请求打开页面，界面层负责真正切页与加载。
 *
 * 保留单抽象方法 `open(url, foreground)` 让现有 SAM lambda、2 参假实现与覆写零破坏兼容；
 * 同时提供 3 参默认重载 `open(url, foreground, newTab)` 支持多标签页引擎在新标签打开。
 */
fun interface BrowserNavigator {

    /**
     * 请求打开一个 URL。
     *
     * @param url 已经过 [UrlGuard] 或搜索引擎解析的合法地址。
     * @param foreground true 表示切到浏览器页并加载（停车态）；false 表示排队等待停车（驾驶态）。
     */
    suspend fun open(url: String, foreground: Boolean): Boolean

    /**
     * 请求打开一个 URL，并可指定是否在新标签页打开。
     *
     * 未覆写该重载的实现默认委托给 2 参 [open]。
     */
    suspend fun open(url: String, foreground: Boolean, newTab: Boolean): Boolean =
        open(url, foreground)
}
