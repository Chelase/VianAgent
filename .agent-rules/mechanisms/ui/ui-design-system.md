# UI 设计系统与多语言机制

## 结论

v11「窑瓷蓝白」原生 UI 以浏览器页的现代视觉为基准：共享 Compose 外壳、主题 token 与控件统一表达四个主导航目的地（首页、对话、浏览器、设置），工程师诊断与语言切换收拢在设置内；真实能力、语言和主题仍由现有业务机制决定。视觉真来源是代码：`ui/theme/` 的 `Color.kt`（色）、`Type.kt`（字）、`Dimens.kt`（尺寸）与共享组件，本文件记录其约束与链路；不再维护独立的视觉规范文档。旧 v2–v6 视觉与其计划已删除，仅存 git 历史，不得重启。

## 涉及对象

| 层 | 文件/表 | 角色 |
|---|---|---|
| Theme | `ui/theme/Color.kt`、`Theme.kt`、`Type.kt`、`Dimens.kt` | 双主题语义色、系统 CJK 字体、等宽数据和共享尺寸 |
| Components | `ui/components/VianAppShell.kt` | 四项目主导航轨、Back、标题和自适应双栏 |
| Components | `VianSurfaces.kt`、`VianControls.kt`、`VianLabels.kt`、`VianLogo.kt` | 平面卡片、指标、按钮、状态、双语映射和环形品牌标志 |
| 入口 | `MainActivity.kt` | 唯一装配点；页面保存状态、常驻 ChatConsole、设置草稿及遮罩 |
| 页面 | `ui/home/`、`chat/`、`browser/`、`settings/`、`engineer/` | 首页/对话/浏览器/设置为四个主导航目的地；工程页从设置进入 |
| 设置拆分 | `ui/settings/SettingsScreen.kt`、`ServiceForms.kt`、`VoicePreferences.kt` | 顶部四段标签（模型服务/MCP 工具来源/语音/通用），每段一张卡片承载表单 |
| 数据 | `ui/state/SystemSnapshot.kt`、`system/vehicle/VehicleStatus.kt` | 首页每 5 秒刷新系统信息。首页和工程页共用宿主提供的车辆读数，动力电池电量仅来自车辆信号 |
| 草稿 | `ui/settings/SettingsDraft.kt` | 当前 UI 会话内未保存的模型、MCP、名字与密钥输入 |
| 驾驶 | `ui/voice/DriveVoiceMask.kt`、`AskUserDialog.kt`、`ToolConfirmDialog.kt` | 行驶遮罩拦截触控并隐藏底页无障碍语义；对话确认弹窗 |
| 偏好 | `data/store/ThemeStore.kt`、`i18n/AppLocale.kt` | 手动主题 DataStore；框架 LocaleManager 单点语言状态 |
| 资源 | `res/values*/strings.xml`、`home.xml`、`vehicle.xml`、`chat.xml`、`settings.xml`、`res/xml/locales_config.xml` | 默认中文、英文成对；按页拆分资源文件；支持语言声明 |
| 图标 | `artwork/vian-icon.svg`、`res/drawable/ic_launcher*`、`ic_brand_mark`、`ic_nav_*`、`ic_capture` | 首版环形灯组的蓝白改色母版、自适应前景/背景和单色层；导航与截图图标同源线宽 |

## 运行链路

```text
[Application] ensureDefault → LocaleManager（空值设 zh-CN，否则保留）
[Activity] ThemeStore 读手动主题 → setTheme → VianAgentTheme
  └─ [VianAgentApp] SaveableStateHolder + remember SettingsDraft
      ├─ [VianAppShell] 四项目主导航轨 → 当前页面 → theme/components
      │   ├─ rail: 首页 / 对话 / 浏览器 / 设置；底栏截图键（浏览器页与驾驶受限时隐藏）
      │   ├─ ChatConsole 始终组合 → entries/request scope/voice callbacks
      │   │   └─ 仅 Chat 可见时渲染 ChatScreen（输入/滚动按目的地保存）
      │   ├─ Home → rememberSystemSnapshot 刷新网络状态，离页停止刷新
      │   │   └─ VehicleStatus → VianLabels.vehicleLabels → 状态胶囊
      │   ├─ Settings → 顶部标签（模型/MCP/语音/通用）
      │   │   └─ 通用页含主题、语言、版本更新与「工程师模式」入口
      │   └─ Engineer（由设置进入）→ 车辆信号/系统驾驶限制/唤醒调试/系统与设备，返回设置
      └─ 受限且非首页 → DriveVoiceMask 覆盖全壳 → 语音/返回首页
[偏好操作] 语言 → LocaleManager / 主题 → ThemeStore → Activity 重建
```

导航切换保留 ChatConsole 的会话、在途请求和语音回调；各目的地的可保存 UI 状态（含设置标签与滚动位置）由 `SaveableStateHolder` 保留。设置草稿只由根组合的 `remember` 持有，因此跨导航保留，未承诺跨 Activity 重建保留。API Key 不进 saved bundle、日志或另一份持久化存储。对话记录也未实现跨 Activity 重建持久化。

## 使用点

- 四个主导航目的地共用左侧导航轨；系统 Back 从非首页返回首页；浏览器 Back 返回 `browserReturn ?: Home`；工程页 Back 返回设置。设置内进入工程页时主导航仍高亮「设置」。
- 首页展示品牌问候、对话与麦克风入口、网络和车况。车况包括运动状态、动力电池电量、剩余油量、总里程、剩余续航和车速。设备电池广播不参与车况计算。运动状态区分已驻车、行驶中、静止但未确认驻车、未知，不能根据系统允许触屏推断已驻车。
- 车辆分别提供纯电续航和燃油续航时，两项均按公里独立显示。只有车机直接报告剩余总续航时才同时显示该项。界面不将两路续航相加或用燃油续航推算剩余升数。
- 宿主提供授权回调时，首页显示「授权读取车况」。驾驶受限时首页隐藏聊天与授权入口，状态区只保留运动状态、有效能源读数和网络。工程页的「车辆信号」和「系统驾驶限制」分开展示。
- 浏览器页以 Chrome/Edge 风格顶部双栏（标签栏 + 全能地址栏）为现代视觉基准；结果与起始页、右侧 380dp 抽屉及底部保留共享卡片圆角与发丝边框。
- 设置页顶部胶囊标签横向滚动，四个段各自一张 `VianCard` 并各自保留滚动位置；模型/MCP 表单在 `ServiceForms.kt`，语音偏好在 `VoicePreferences.kt`；通用页底部是「工程师模式」入口行（`testTag("settings_engineer")`）。
- 对话页包含消息列表、工具调用折叠轨迹、输入栏、新会话按钮（仅空闲且有消息时显示）与确认弹窗；行驶中只保留语音，由 `DriveVoiceMask` 覆盖。
- 共享卡片圆角 24dp、内边距 24dp、内嵌控件圆角 16dp；常规触控至少 72dp、驾驶返回至少 88dp；导航轨宽度 104dp、窄横屏 88dp，导航项高度 88dp，选中指示胶囊 72×44dp，图标 28dp。
- 语言入口在设置→通用，调用 `AppLocaleController`；通知和页面文案读取 Android 资源。平台不支持应用语言切换时保留当前语言并说明禁用原因。
- 品牌图形统一为蓝白环形标记，与 `artwork/vian-icon.svg` 同源；不再使用旧方形图标或旧导航/终端风格图标。

## 修改点

| 要做什么 | 改哪里 | 怎么改 |
|---|---|---|
| 调整视觉体系 | `ui/theme/Color.kt`、`Type.kt`、`Dimens.kt` | 直接改 token 并同步本文件的约束描述；不新建第二套规范文档 |
| 新增目的地或共用布局 | `VianAppShell.kt` → `MainActivity.kt` → 页面 | 由唯一装配点接线，复用导航、标题与承载面，不复制业务状态；不要恢复已删除的终端页 |
| 新增设置分组 | `SettingsScreen.kt` 的 `Section` + 表单文件 | 保持一张卡片承载一组表单；跨分组状态留在 `SettingsDraft` |
| 新增语义色/控件 | `Theme.kt` / `Color.kt`、`ui/components/` | 通过 MaterialTheme/VianTheme 下发；页面仅消费语义角色 |
| 调整草稿和会话保留 | `SettingsDraft.kt`、`MainActivity.kt` | 区分导航保留、重建保留和持久化；密钥保持当前内存边界 |
| 修改数据展示 | `SystemSnapshot.kt`、`VehicleStatus.kt`、`VianLabels.kt` | 复用车辆读数与缺失原因，页面不自行建立车辆连接。设备明细放工程页 |
| 新增文案/语言 | `values*/{strings,home,chat,settings}.xml`、`AppLanguage`、`locales_config.xml` | 中文英文成对；同名 key 不跨文件重复；多语言再同步枚举和轮转逻辑 |
| 调整图标或终端字体 | `artwork/README.md`、`ic_launcher*`、`ic_nav_*`、`VianDataText.terminal` | 图标保持环形几何同源；终端字号关联 PTY 行列，遵循终端机制 |

## 关键约束

1. **颜色与排版单点供给**：页面通过 MaterialTheme/VianTheme 取色，禁止直引 `*Light/*Dark`；尺寸/字号复用 theme token。卡片平面无阴影，状态用文字加语义色。
2. **手动双主题、日间默认**：ThemeStore 是唯一偏好真相；切换重建 Activity，创建内容前选择对应窗口主题。没有自动夜间策略，不能因示例原型引入系统夜间跟随。
3. **语言单点、默认中文**：可用时仅 LocaleManager 持久化；不可用时直接跟随系统、不建副本。默认中文在 `values/`，英文在 `values-en/`。
4. **状态边界显式**：导航保留不等于重建持久化；API Key 草稿只在内存。终端会话继续由 Activity 作用域 ViewModel 持有，布局和导航不得另建 PTY 生命周期。
5. **驾驶与能力如实表达**：触控至少取 72dp token；遮罩阻断整个外壳及底页无障碍访问。缺失能力禁用并说明原因，不能藏起或展示虚构数据；禁用原因用可读的次级文本色。驾驶时不可进入设置/浏览器/工程，首页隐藏键盘入口。
6. **终端渲染与键盘不变量**：字符用 Compose Text、光标用 Canvas，不用 nativeCanvas 的 Paint.drawText；窗口保持 `adjustPan`，避免软键盘压缩网格并错误调整 PTY，详见 `terminal-architecture.md`。

## 维护方式

- **新增**：先读本机制与 `ui/theme/` token；token → 共享组件 → 页面装配；文案补齐中英；侧边栏、工程页返回与系统 Back 一并走查。
- **排查**：语言先查 `adb shell cmd locale get-app-locales com.vian.agent` 和英文资源；主题查 ThemeStore 与窗口样式；跨导航状态查 ChatConsole 是否仍组合、草稿是否由根持有、设置标签是否由 `rememberSaveable` 持有；车况查车辆权限、VehicleStatus 与工程页对应字段的缺失原因。
- **验证**：运行 `:app:testDebugUnitTest`（`DesignTokensTest` 守护色值与尺寸）、`:app:assembleDebug` 和相关真机 `:app:connectedDebugAndroidTest`；在真车核对四目的地、设置四个标签、工程页从设置进入并返回设置、双主题、英文、字体 1.3、关闭动画、输入/滚动跨导航保留及真实禁用原因。没有真机环境时只写代码并跑 JVM 单测/编译，禁止启动模拟器替代；真车只安装签名 release，不安装 debug 包。

> 更新时间：2026-12-28
