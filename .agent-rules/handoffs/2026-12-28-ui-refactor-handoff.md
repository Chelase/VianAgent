# 2026-12-28 全域 UI 现代化重构交接摘要

> 相关文档：[`../mechanisms/ui/ui-design-system.md`](../mechanisms/ui/ui-design-system.md)（已同步更新）。

## 这一轮做了什么

以浏览器页的现代视觉为基准，重构首页、对话、浏览器、设置与工程页，统一设计系统并清理冗余入口。

- **设计 token**：卡片圆角 24dp、控件圆角 16dp、卡片内边距 24dp、导航轨宽 104dp（窄横屏 88dp）、导航项高 88dp、选中胶囊 72×44dp、图标 28dp。
- **导航**：主导航收敛为 4 项（首页 / 对话 / 浏览器 / 设置），工程师诊断与语言切换移入设置；工程页返回设置，浏览器 Back 返回 `browserReturn ?: Home`；截图键在浏览器页和驾驶受限时隐藏。
- **首页**：居中品牌问候 +「打开对话」+ 麦克风 + 驾驶/网络/电量胶囊；设备明细移至工程页。
- **设置**：顶部胶囊标签 4 个分组（模型服务 / MCP 工具来源 / 语音 / 通用），每段单卡片并保留各自滚动；新增 `ServiceForms.kt`、`VoicePreferences.kt`。
- **对话/语音**：重写 `ChatScreen`、`AskUserDialog`、`ToolConfirmDialog`、`DriveVoiceMask`、`VoiceControls`；重写 `SettingsDraft` 状态边界。
- **品牌与图标**：`ic_brand_mark`、`ic_launcher_foreground`、`ic_launcher_monochrome` 改为与 `artwork/aos-agent-icon.svg` 一致的蓝白环形标记；新增 `ic_capture`，重写导航图标；删除旧 `ic_nav_panel`/`ic_nav_terminal`。
- **资源**：新增 `values/{home,chat,settings}.xml` 与 `values-en/{home,chat,settings}.xml`，中英成对；更新 `strings.xml`。
- **测试**：更新 `DesignTokensTest`、新增 `HomeScreenTest`，重写 `SettingsScreenTest`、`MainActivityTest`、`V6NavigationTest`、`BrowserStartPageTest` 等。

## 构建与真车验证

- **Release**：`.\gradlew.bat :app:assembleRelease "-PVERSION_CODE=10500" "-PVERSION_NAME=1.5.0"` 成功；APK `44,101,516` 字节，签名证书 SHA-256 `7e0038eac70c41dcc316380bc0e0233c17e3493a42742103b22fe721191bc9e8`（与既有 release 一致）。
- **真车安装（`<车机地址>:5555`）**：`adb install` 流式安装超时，改用 `push` + `pm install -r` 成功；数据保留。车机仅剩 `com.aos.agent`，`versionCode=10500 / versionName=1.5.0`，无 debug 包。
- **真车走查（截图在本地临时目录的验证文件夹）**：
  - 首页、对话、浏览器、设置四目的地正常；保留原模型配置（地址与模型名不写入仓库）。
  - 设置四分段正常：模型服务 / MCP 工具来源（空态）/ 语音 / 通用（日间/夜间、中文/English、版本 1.5.0 (10500)、工程师模式入口）。
  - 工程师模式从设置进入，双栏诊断/系统信息正常，「返回」回到设置的「通用」标签，主导航仍高亮设置。
  - 夜间主题切换正常并已还原日间主题。
  - 英文切换成功（导航/设置标签/工程入口均为英文）。
  - 无 `FATAL EXCEPTION` 崩溃日志。
- **遗留副作用**：切换英文验证后准备切回中文时车机已离线（`device offline`），**车机应用当前停留在英文界面**；下次连接车机后在 Settings → General → 点第二段「中文」即可恢复。临时文件 `/data/local/tmp/aos-agent-release.apk` 也因离线未删除。

## 测试状态

- `:app:compileDebugKotlin`、`:app:compileDebugUnitTestKotlin`、`:app:compileDebugAndroidTestKotlin` 通过。
- `:app:testDebugUnitTest`：483 例中 482 通过；唯一失败 `LlmStateMirrorTest.valuesWithSingleQuotesStayShellSafe` 为既有 Windows 无 `sh` 环境问题。
- 仪器测试（`connectedDebugAndroidTest`）未运行：真车已离线；按“只用真机调试”规则不再使用模拟器替代。

## 下一步

1. （可选）下次连车：设置→通用→切回「中文」；删除 `/data/local/tmp/aos-agent-release.apk`。
2. 在可用真机补跑 `connectedDebugAndroidTest`（重点 `MainActivityTest`、`V6NavigationTest`、`SettingsScreenTest`、`HomeScreenTest`、`BrowserScreenTest`）。
3. 本轮改动已按用户要求整理提交；后续继续遵守 `.agent-rules/rules/device-debugging.md`。
