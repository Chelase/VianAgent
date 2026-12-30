# UI 设计系统与多语言机制

## 结论

**Vian Mira Azure-White（蓝白原生工作台）** 是面向 1920×1080@160dpi 车机宽屏（可用内容区约 1736×912dp）的原生座舱工作台 HMI 体系，采用全幅双区/主从分栏架构与层次分明的蓝白质感：

- **默认主视觉：Mira Azure-White（蓝白日间，`ThemeStore.DEFAULT_DARK = false`）** — 冰雾蓝白画布 `#EDF3FC`、纯净瓷白浮起面板 `#FFFFFF`、冷雾浅蓝下沉槽 `#E7F0FD`、磨砂冰蓝左侧导航轨 `#E3EDFC`、皇室蔚蓝 `#2563EB` + 天空青 `#0EA5E9` 双色蓝强调 + 柔和钴蓝容器 `#DBEAFE` + 冰蓝细线 `#D3E2F7`。琥珀 `#D97706` 仅用于真正警告、驾驶受限与敏感确认。
- **手动暗色模式：Mira Midnight Sapphire（深蓝夜航）** — 午夜蓝黑画布 `#080D18`、深蓝宝石面板 `#0F172A`、抬升模块 `#16223C`、深海蓝槽 `#0B1222`、晴空亮蓝 `#60A5FA` + 电光天青 `#38BDF8`、深钴蓝容器 `#172B4D`。
- **唯一语音交互引擎：MOSS-Live 全双工实时语音**（原 Android STT/TTS 与 Vosk 离线唤醒已彻底移除）。
- 视觉真来源是代码：`ui/theme/`（`Color.kt`、`Theme.kt`、`Type.kt`、`Dimens.kt`）、`ui/components/` 与 `ui/live/MossLivePanel.kt`。

## 涉及对象

| 层 | 文件/表 | 角色 |
|---|---|---|
| Theme | `ui/theme/Color.kt`、`Theme.kt`、`Type.kt`、`Dimens.kt` | Mira 蓝白/深蓝双主题语义色板、`VianTheme` 扩展材质 token、车机等宽数字遥测排版与 8pt/车规触控尺寸 |
| Chrome | `ui/components/VianAppShell.kt` | 左侧 96dp 磨砂冰蓝/深蓝工作台 Dock（双色蓝渐变品牌徽标 + 4 项主导航 + 底部低调截图键）、子页顶栏与 Back 路由 |
| Primitives | `ui/components/VianSurfaces.kt`、`VianControls.kt`、`VianLogo.kt` | `CockpitPanel`、`CockpitWell`、`CockpitMetricCard`、`CockpitActionButton`、`CockpitSegmentedSelector`、升级版 `VianCard`/`VianStatusBadge`/`VianBrandBadge` |
| Live HMI | `ui/live/MossLivePanel.kt` | `MossAcousticOrb` 蓝白光学声学核心光球、`MossLiveStatusStrip` 实时语音状态条、`SkydiveInAppBanner` 控车进度与敏感操作触控确认卡 |
| 入口与页面 | `MainActivity.kt`、`ui/home/`、`chat/`、`browser/`、`settings/`、`engineer/` | 首页/对话/浏览器/设置四主导航目的地；工程页从设置进入；全宽座舱双区与主从分栏布局 |
| 驾驶遮罩 | `ui/voice/DriveVoiceMask.kt`、`ui/chat/AskUserDialog.kt`、`ToolConfirmDialog.kt` | 行驶受限全壳安全遮罩（直连 `MossLiveUiState`）与触控确认弹窗 |
| 偏好与资源 | `data/store/ThemeStore.kt`、`i18n/AppLocale.kt`、`res/values/colors.xml`、`themes.xml`、`values*/{strings,home,chat,settings,vehicle}.xml` | 主题默认蓝白日间（`ThemeStore.DEFAULT_DARK = false`）；框架 `LocaleManager` 单点语言状态；中英双语资源成对维护 |

## 核心 Token 与座舱原语

- **扩展色（`VianTheme`）**：保留既有语义状态/文本/终端字段，包含 `panelBackground`、`panelElevated`、`wellBackground`、`specularBorder`、`accentGlow`、`amberAccent`、`amberSurface`、`railActiveBg`、`railIndicator`。
- **遥测排版（`VianDataText`）**：`heroMetric`（52sp Bold `tnum`）、`metric`（40sp Bold `tnum`）、`metricCompact`（28sp SemiBold `tnum`）、`instrumentLabel`（13sp SemiBold 1.2sp 字距，适配车机 `fontScale=0.9`）、`unit`（15sp Medium）、`standard` / `large` / `terminal`（22sp 等宽，参与 PTY 尺寸计算）。正文 `bodyMedium` 19sp、`bodySmall` 15sp。
- **车规尺寸（`VianSizing`）**：常规触控 `touchTarget = 72.dp`、驾驶态 `driveTarget = 88.dp`、容器圆角 `cardCorner = 20.dp` / `panelCorner = 22.dp`、控件圆角 `controlCorner = 14.dp` / `wellCorner = 14.dp`、徽章倒角 `badgeCorner = 10.dp`、Dock 宽度 `cockpitRailWidth = 96.dp`（窄横屏 `84.dp`）、设置主栏 `masterPaneWidth = 340.dp`、对话伴随舱 `chatCompanionWidth = 380.dp`。
- **工作台原语**：
  - `CockpitPanel`（`PANEL`/`ELEVATED`/`ACCENT` 蔚蓝微晕/`AMBER`/`WELL` 五层精工面与微光边框）
  - `CockpitWell`（冷雾浅蓝 `#E7F0FD` / 深海蓝 `#0B1222` 下沉槽：输入舱、转写字幕舱、续航槽、分段轨道）
  - `CockpitMetricCard`（蓝青渐变刻度 + 遥测大数字 + 双色蓝青刻线进度条）
  - `CockpitActionButton`（`PRIMARY` 蔚蓝渐变实色 / `SECONDARY` 雾钴蓝描边 / `SUBTLE` / `AMBER` / `DANGER`）
  - `CockpitSegmentedSelector`（冷雾蓝轨道 + 皇室蔚蓝实色高亮滑块）
  - `MossAcousticOrb`（纯 Compose Canvas 皇室蓝→天空青瓷白镜面光学核心，支持 `64dp`~`240dp`，自动响应 `MossSessionPhase` / 电平 / 静音 / 工具调用并遵守系统关闭动画设置）

## 关键约束

1. **颜色与材质单点供给**：页面与组件必须经 `MaterialTheme.colorScheme` / `VianTheme` 消费语义色，禁止直引 `Color.kt` 中的 `*Light`/`*Dark` 常量。
2. **手动双主题、蓝白日间默认**：`ThemeStore` 是唯一偏好真相（`DEFAULT_DARK = false`）；切换由设置页触发并重建 Activity，`MainActivity.onCreate` 在 `setContent` 前按偏好选择 `Theme.VianAgent` 或 `Theme.VianAgent.Dark`，同时 `VianAgentTheme` 同步设置 `isAppearanceLightStatusBars/NavigationBars = !darkTheme`。
3. **语言单点、默认中文**：可用时由 `LocaleManager` 持久化，不可用时跟随系统。默认中文在 `values/`，英文在 `values-en/`，key 成对维护。
4. **车规驾驶安全底线**：常规可点击控件 `>= 72dp`，驾驶主操作与 Dock 项 `>= 88dp`；行驶受限时 `DriveVoiceMask` 阻断底层触控与无障碍语义，首页隐藏键盘入口，禁止进入设置/浏览器/工程页；敏感控车操作仅支持手动触屏确认。
5. **终端与键盘不变量**：`VianDataText.terminal` 保持 22sp/32sp 关联 PTY 网格计算；窗口保持 `adjustPan`。

## 维护与验证

- **单测守护**：`./gradlew :app:testDebugUnitTest`（`DesignTokensTest` 守护默认蓝白日间、Mira 蓝白/深蓝双色板、WCAG 对比度、车规触控尺寸与遥测字号）。
- **真车验收**：严格禁止启动模拟器；真车只安装签名 release APK（`:app:assembleRelease`），核对默认蓝白日间与深蓝夜航双主题、磨砂蓝 Dock 导航、首页/对话/设置三页 1920×1080 满屏比例、英文切换与关闭动画表现。

> 更新时间：2026-12-30
