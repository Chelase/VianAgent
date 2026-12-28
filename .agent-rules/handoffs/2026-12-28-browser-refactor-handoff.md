# 2026-12-28 浏览器重构（多标签人机协同）交接摘要

> 相关文档：机制 [`../mechanisms/network/web-access.md`](../mechanisms/network/web-access.md)（待真车验收后同步）、[`../mechanisms/ui/ui-design-system.md`](../mechanisms/ui/ui-design-system.md)。

## 这一轮做了什么

围绕车机真机（`<车机地址>:5555`）诊断出的“UI 占屏过大且导航键在底部、加载慢、百度/海外站打不开、切页丢状态”问题，按 **Chrome + Edge + Ego + agent-browser** 方向完成浏览器全量重构（Phase 1+2+3 代码已全部落地）。

### 车机真机诊断事实（重构前）
- **环境**：Android 13（API 33），`trinket for arm64`，`1920×1080 @ 160dpi`（可用区 `1832×912dp`），`MemTotal: 7807604 kB`，`com.android.webview 109.0.5414.123`。
- **网络（`usb0` 默认路由 `192.168.225.1`）**：
  - 超时（`HTTP 000`）：`duckduckgo.com`、`zh.wikipedia.org`、`developer.android.com`
  - 可达：`www.baidu.com`（0.62s）、`cn.bing.com`（0.72s，搜索 0.62s）、`www.bilibili.com`（0.47s）、`www.sogou.com`（0.45–0.48s）、`github.com`（0.67s）、`zhihu.com`（HTTP 405，0.38–0.44s）
- **旧版根因**：
  1. 默认搜索与起始页 3 个入口全指向不可达海外站。
  2. 默认移动 WebView UA 触发百度 `openBox.js` 强跳 `baiduboxapp://utils?...`，缺 `shouldOverrideUrlLoading` 导致 `net::ERR_UNKNOWN_URL_SCHEME`。
  3. 缺 `setSupportMultipleWindows`/`onCreateWindow`、第三方 Cookie、Mixed Content、自动播放、全屏视频、文件上传、下载与 JS 弹窗回调。
  4. 切左侧导航栏即调用 `releaseWebView()` 销毁实例，无保活、每次冷启动。
  5. 废弃 `onReceivedError` + `failingUrl != view.url` 吞主文档错误、`onPageFinished` 冲掉错误态、进度条卡在 10%。
  6. 顶部 `AOSPageHeader` + 独立“输入”按钮 + 底部悬浮文字三键 + 外边距 `24dp` 吃掉近 40% 高度，全局截图按钮遮挡网页右下角。

## 提交状态

- **已提交并推送**（`2026-12-27`）：`01e1ffd` — `feat(browser): 重构为多标签人机协同浏览器并支持必应中国与 HTTP/局域网访问`（`origin/main`，`1b39604..01e1ffd`）。
- **改动规模**：53 个文件（37 修改 + 16 新增），`+10523 / -1121`。
- **本次交接新增未提交文件**：本摘要及 `.agent-rules/handoffs/README.md` 索引更新（尚未提交）。

| 层 | 主要文件 |
|---|---|
| Core & Data | 新增 `core/web/SearchEngine.kt`、`core/web/BrowserNavigationPolicy.kt`、`data/store/BrowserDataStore.kt`；更新 `BrowserInput.kt`、`UrlGuard.kt`、`UrlExtractor.kt`、`SearchProvider.kt`、`BrowserSession.kt`、`BrowserSessionHolder.kt`、`BrowserNavigator.kt`、`BrowserController.kt`、`BrowserScripts.kt`、`res/xml/network_security_config.xml` |
| Agent Tools | 新增 `core/tools/BrowserSnapshotTool.kt`、`BrowserTabsTool.kt`、`BrowserHandoffTool.kt`；更新 `WebSearchTool.kt`、`BrowserOpenTool.kt`、`BrowserReadTool.kt`、`BrowserActTool.kt`、`core/engine/PromptSections.kt`、`runtime/AgentRuntime.kt` |
| UI & 资源 | 新增 `ui/browser/BrowserTabManager.kt`、`BrowserIcons.kt`、`BrowserTopChrome.kt`、`BrowserStartPage.kt`、`BrowserSidebar.kt`、`BrowserOverlays.kt`；重写 `BrowserViewModel.kt`、`BrowserScreen.kt`；更新 `BrowserNavigatorAdapter.kt`、`ui/components/AOSAppShell.kt`、`MainActivity.kt`、`res/values/strings.xml`、`res/values-en/strings.xml` |
| 测试 | 新增 `BingSearchProviderTest.kt`、`BrowserNavigationPolicyTest.kt`、`BrowserDataStoreTest.kt`、`BrowserCollabToolsTest.kt`；更新 `UrlGuardTest`、`UrlExtractorTest`、`BrowserInputTest`、`BrowserScriptsTest`、`BrowserOpenToolTest`、`BrowserToolTest`、`WebSearchToolTest`、`PromptSectionsWebTest`、`BrowserNavigatorAdapterTest`、`BrowserCoreTest`、`BrowserScreenTest`、`BrowserSessionShareTest`、`BrowserOpenTest`、`BrowserOpenAgentFlowTest` |

## 关键设计决策（用户已确认）

1. **默认搜索引擎**：必应中国（`cn.bing.com`），支持切换百度 / 搜狗 / Google / DuckDuckGo；`WebSearchTool` 默认使用必应中国优先、DuckDuckGo 回退的 `CompositeSearchProvider`。
2. **URL 策略（人类与 Agent 统一）**：放行 `http://` 与 `https://`、放行局域网 / 回环 / IP 字面量（`network_security_config.xml` 改为 `<base-config cleartextTrafficPermitted="true" />`，`MAX_URL_LENGTH = 4096`）；仍拒绝非 HTTP/HTTPS scheme、畸形/超长 URL 及云元数据地址（`169.254.169.254`、`169.254.170.2`、`metadata.google.internal`、`fd00:ec2::254` 及末尾点/IPv4 映射等绕过形式）。
3. **UI 与生命周期**：遵循 v11「Kiln Porcelain」双主题 token，取消多余 `AOSPageHeader` 与底部三键，改为 Chrome/Edge 顶部双栏（标签栏 + 统一全能地址栏）、Edge 起始页、右侧 380dp 滑出抽屉（书签/历史/下载/AI 伴读）；`AOSAppShell` 在浏览器页隐藏悬浮截图按钮（移入浏览器菜单）。`BrowserTabManager` 最多 10 个标签、LRU 活跃池最多 4 个 WebView（超出时 `saveState` 休眠），切左侧导航栏不再销毁当前页，`onTrimMemory` 释放后台实例，`onCleared` 全量销毁。
4. **防越界绘制不变量**：保留容器 `.clipToBounds()` 与每个 WebView 的 `setLayerType(View.LAYER_TYPE_HARDWARE, null)`（沿用 `c2a9325` 修复）。
5. **人机协同（Ego + agent-browser）**：
   - `BrowserScripts` 提供纯 ES5（兼容 Chromium 109）`@eN` 交互树快照与 ref 操作。
   - 区分 `USER` / `AGENT` 标签页，`browser_tabs` 默认保护用户标签页不被误关（返回 `status = "protected"`）。
   - `browser_act` 执行前检查 `USER_TAKEN_OVER` 状态；写操作（`click` / `fill` / `select` / `press`）保持 `Ask` 闸。
   - `browser_handoff` 支持登录/扫码/验证码时顶部横幅交棒人工，完成后复用登录态恢复。

## 验证状态

**已通过**
- [x] `core-web`：针对首轮失败修复 `UrlGuard.kt`（在 `URI()` 前提取显式 scheme 修复 `data:` 误判为 `MALFORMED`；`uri.host == null` 时检查 `rawAuthority` 拦截 `169.254.169.254.`）后，`:app:testDebugUnitTest --tests "com.aos.agent.core.web.*" --tests "com.aos.agent.data.store.BrowserDataStoreTest"` → `BUILD SUCCESSFUL`。
- [x] `BrowserScripts` 13 段 JS 块经 `node` 做 ES5 语法校验通过。
- [x] `agent-tools`：`:app:compileDebugKotlin` 及 5 个工具/提示词测试集 69/69 通过（`BrowserOpenToolTest` 17、`BrowserToolTest` 28、`BrowserCollabToolsTest` 8、`WebSearchToolTest` 7、`PromptSectionsWebTest` 9）。
- [x] `browser-ui`：`:app:compileDebugKotlin`、`:app:compileDebugUnitTestKotlin`、`:app:compileDebugAndroidTestKotlin`、`BrowserNavigatorAdapterTest`、`DesignTokensTest` 通过。
- [x] 首轮构建（`UrlGuard.kt` 修复前）：`:app:assembleDebug` 成功；`:app:testDebugUnitTest` 480/483 通过（仅既有 Windows `sh` 依赖的 `LlmStateMirrorTest` 失败 + 上述 2 个已修复的 `UrlGuardTest` 失败）。

**未完成（此前因网络 `EOF` 中断，按用户要求先直接提交推送）**
- [ ] 在 `UrlGuard.kt` 修复后复跑全量 `./gradlew :app:testDebugUnitTest :app:assembleDebug`。
- [ ] ADB 连接真机安装签名 release APK 并做真车端到端验收与截图（按现行规则只装 release，不装 debug）：
  - 起始页渲染（双主题、无底部条、WebView 无越界裁切）
  - 必应中国中文搜索速度与排版
  - `https://www.baidu.com` 无 `baiduboxapp://` `ERR_UNKNOWN_URL_SCHEME` 报错
  - `https://www.bilibili.com` 桌面排版加载
  - 多标签新建/切换、切首页/对话再返回保活
  - 右侧抽屉（书签/历史/下载/AI 伴读）与菜单（缩放/页内查找/搜索引擎切换）
  - `http://` 与局域网 IP 正常放行、`http://169.254.169.254/` 被守卫拦截
  - `logcat` 检查 `com.aos.agent` 无崩溃/ANR
  - 真车跑 `BrowserScreenTest`、`BrowserCoreTest`、`BrowserSessionShareTest`、`BrowserOpenTest`、`BrowserOpenAgentFlowTest`
- [ ] 验收通过后同步更新 `.agent-rules/mechanisms/network/web-access.md`（当前仍描述旧版 DuckDuckGo + 仅 HTTPS 公网机制）。

## 下一步接手要点

1. 按 `.agent-rules/rules/device-debugging.md`：有真机时把当前 release 构建装到真机并完成验收，无真机时只写代码并补 JVM 测试。
2. 真机验收需覆盖上方清单，重点核对 WebView 109 兼容性、多标签切换是否抛 `IllegalStateException`、内存与裁剪。
3. 将稳定机制与真车实测结果回写到 `.agent-rules/mechanisms/network/web-access.md`。
