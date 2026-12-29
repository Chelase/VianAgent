# MOSS-Live 全双工语音与车机 Skydive 实施计划

> 配套机制与规则文档：
> - 架构总览：[../mechanisms/core/architecture-overview.md](../mechanisms/core/architecture-overview.md)
> - Agent 能力与安全边界：[../mechanisms/core/agent-capabilities.md](../mechanisms/core/agent-capabilities.md)
> - 语音交互机制：[../mechanisms/voice/voice-interaction.md](../mechanisms/voice/voice-interaction.md)
> - 离线唤醒词：[../mechanisms/voice/wake-word-kws.md](../mechanisms/voice/wake-word-kws.md)
> - 界面设计系统：[../mechanisms/ui/ui-design-system.md](../mechanisms/ui/ui-design-system.md)
> - 发布与签名机制：[../mechanisms/release/release-and-update.md](../mechanisms/release/release-and-update.md)
> - 真机调试硬规则：[../rules/device-debugging.md](../rules/device-debugging.md)

## 1. 方向对齐

本计划对齐 [../docs/unified-ecosystem-vision.md](../docs/unified-ecosystem-vision.md) 核心原则：

- **原则三（节点独立可运行）**：在无 GMS、无系统 ASR/TTS 的量产车机上补齐真正可用的实时语音交互与车机跨应用操作闭环，不依赖中心节点也能独立完成导航、音乐、系统应用操控。
- **原则五（能力外挂，内核不动）**：不修改 `AgentEvent` 既有语义、不放宽 `VehicleHardware.kt` 硬禁令、不破坏既有 `VoiceController` Classic 路径；通过独立模块（`core/control`、`core/moss`、`core/skydive`）与可替换接口外挂集成。
- **隐私边界显式演进**：既有 `voice-interaction.md` 规定 Classic 系统语音路径音频不出车机。本期新增的 **MOSS-Live 实时语音模式** 需将 16kHz PCM 音频流送至用户配置的实时语音服务端，属于显式 Opt-in 能力：默认保持 `CLASSIC` 模式，仅在用户主动填写 API Key 并切换至 `MOSS_LIVE` 时启用，设置页与通知栏须明确披露；离线唤醒词（Vosk KWS）继续保持 100% 本地离线。

---

## 2. 真车实测结论（架构前置事实）

基于量产 AAOS 13 车机（Android 13 / API 33，`arm64-v8a`，`1920×1080 @ 160dpi`，单用户 `user 0`）的只读实测与协议摸底，确定以下设计基线：

| 实测维度 | 结论 | 架构决策 |
|---|---|---|
| **本机回环 ADB (`127.0.0.1:5555`)** | **可行**：普通应用 UID 可直连 `127.0.0.1:5555`，发送 `CNXN` 立即返回设备 Banner（`ro.adb.secure=0`，免 RSA 弹窗，root 权限），且与无线调试会话共存不掉线；`/system/xbin/su` 因目录权限受限对应用 UID 不可达 | 采用**纯 Kotlin 本机 TCP ADB 客户端**（同时保留可选 RSA-2048 鉴权以兼容 `ro.adb.secure=1` 车型）作为主执行通道 |
| **冷启持久性** | `service.adb.tcp.port=5555` 在 STR 休眠间保持存活，但 `persist.adb.tcp.port` 为空，整车断电冷启后 5555 端口可能关闭 | 采用**自举双引擎（Self-Bootstrapping Dual Engine）**：Local ADB 连通时自动自举无障碍服务与悬浮窗权限；ADB 离线时平滑降级到 `VianAccessibilityService` |
| **系统语音栈** | **无 GMS、无 `RecognitionService`、无 `TTS_SERVICE`**，但具备真实麦克风与 `CarAudioService` HAL 闪避（`CALL > MUSIC > ANNOUNCEMENT > VOICE_COMMAND > FM`） | 接入 **MOSS-Live 1.1 全双工实时语音**（`AudioRecord` 16kHz + `AudioTrack` 48kHz + OkHttp WebSocket），直接打通量产车机语音闭环；音频路由默认 `USAGE_ASSISTANT` + `CONTENT_TYPE_SPEECH`，不强切 `MODE_IN_COMMUNICATION` |
| **屏幕感知与截图** | `uiautomator dump` 耗时 ~2.5s（偏慢）；`exec:screencap -p` 可用且耗时 ~620–700ms（原始帧 ~350ms）；显示带 `FLAG_SECURE` 标记 | **Layer-0 快捷指令优先**（Intent / `am start` / `cmd media_session`）→ **Layer-1 `VianAccessibilityService` 语义树优先**（~10ms，低延迟且不触发空闲超时）→ **Layer-2 按需视觉兜底**（`exec:screencap -p` 防 PTY CRLF 破坏 + 黑屏帧检测 + 可选 Set-of-Mark 编号框） |
| **中文输入 (CJK)** | `input text` 仅支持 ASCII；`cmd clipboard` 未实现 | **内置三阶零外挂方案**：① 无障碍 `ACTION_SET_TEXT` → ② 内置零界面 `VianAdbIme`（切入→`commitText`→`finally` 立刻恢复原输入法）→ ③ ASCII 兜底 |
| **屏幕安全视区** | 物理 `1920×1080`（`1dp = 1px`），常驻系统栏：顶栏 `[0,0]-[1920,80]`、底栏 `[0,992]-[1920,1080]`、左导航栏 `[0,0]-[88,1080]`，应用可用视区 `[88,80]-[1920,992]`（`1832×912`） | Skydive 坐标提示、玻璃悬浮层状态胶囊与操作标注严格避开 OEM 常驻栏 |
| **自举与包名兼容** | 真车上历史包名与当前 `com.vian.agent` 可能并存；`enabled_accessibility_services` 中已有厂商语音无障碍服务 | 自举命令与自身界面过滤**必须动态使用 `context.packageName`**；写入 `enabled_accessibility_services` 时**只追加不覆盖** |
| **CarService 权限** | `cmd car_service` 在 `user` 构建下被拒（`requires non-user build`），`android.car` Java API 正常可用 | 车辆只读遥测继续走 `android.car` API（`VehicleBasicTool`），媒体控制走 `cmd media_session` |

---

## 3. 总体架构与四模块并行拆分

采用 **3 波次（Wave 1 并行核心 → Wave 2 界面与接线 → Wave 3 编译单测与真车签名验收）** 推进，严格隔离文件所有权以避免并发冲突：

```text
[用户语音 / 触控]
    ├─ Classic 语音 (VoiceController) ────────────────────────┐
    └─ MOSS-Live 全双工 (core/moss + system/moss, 驻留 FGS) ──┼─► 快慢双脑路由
           │ 实时音频 (16kHz in / 48kHz out + 打断回执)        │    ├─ 快工具 (sync): 车况/系统/时间/停机/UI指令
           │ 工具桥接 & 后台里程碑播报 (bg_...)                │    ├─ 异步查询: 联网搜索 / 屏幕语义感知
           ▼                                                  ▼    └─ 委托执行: Skydive 任务 / AgentEngine 推理
    [Skydive 闭环引擎 (core/skydive)] ◄───────────────────────┘
           │ Plan → Observe → Act → Verify + 视觉兜底 + 驾驶/触控安全闸 + 中途语音纠偏
           │ 驱动悬浮玻璃层标注与一键急停 (ui/live)
           ▼
    [双引擎车机控制后端 (core/control + system/control)]
           ├─ Primary: 纯 Kotlin Local ADB (127.0.0.1:5555) + 自举权限/无障碍/IME
           └─ Fallback: VianAccessibilityService (~10ms 语义树 / 手势 / ACTION_SET_TEXT / takeScreenshot)
```

### 3.1 改动范围与文件所有权矩阵

| 波次 / 负责角色 | 独占路径（仅可改写这些文件） | 核心职责 | 严禁触碰 |
|---|---|---|---|
| **Wave-1A `control-impl`** | `core/control/`、`system/control/`、`res/xml/vian_accessibility_config.xml`、`res/xml/vian_adb_ime_method.xml`、`test/.../core/control/` | 纯 Kotlin ADB 协议/客户端（`exec:`/`shell:`/可选 RSA）、UI 树剪枝解析、车机应用别名目录、安全分类器 `ControlSafetyGuard`、`VianAccessibilityService`、`VianAdbIme`、`LocalAdbBackend` 自举、`ScreenAnnotator`（黑屏检测 + SoM）、`CompositeCarControlBackend` | `VehicleHardware.kt`、`ShellTool.kt`、`AndroidManifest.xml`、`AgentRuntime.kt`、`MainActivity.kt`、`ui/`、`core/moss/`、`core/skydive/`、`gradle/` |
| **Wave-1B `skydive-impl`** | `core/llm/LlmContract.kt`（增量）、`core/llm/OpenAiCompatibleProvider.kt`（增量）、`core/tools/Tool.kt` & `ToolSystem.kt`（增量 `timeoutMillis`）、`core/skydive/`、`core/tools/skydive/`、`test/.../core/skydive/`、`test/.../core/llm/OpenAiMultimodalTest.kt` | 向后兼容的多模态图像消息（`LlmImage`，不落盘 `SessionLog`）、工具级超时覆写、解耦端口 `SkydiveDevicePort`、闭环引擎 `SkydiveEngine`、卡死/震荡检测 `SkydiveStuckDetector`、单任务编排 `SkydiveController`、4 个 Agent 工具（`car_skydive_do`/`car_skydive_inspect`/`car_launch_app`/`car_media_control`） | `VehicleHardware.kt`、`ShellTool.kt`、`AgentEngine.kt`、`AgentEvent.kt`、`SessionLog.kt`、`ContextDegradation.kt`、`AgentRuntime.kt`、`MainActivity.kt`、`ui/`、`core/control/`、`core/moss/` |
| **Wave-1C `moss-impl`** | `core/moss/`、`system/moss/`、`data/store/MossSettingsStore.kt`、`test/.../core/moss/` | MOSS-Live 1.1 协议编解码（`tagged-v1`、`PlaybackLedger`、握手双闸、20ms 静音补齐上行、50ms 硬件播放回执、瞬间打断与 `partialMs`、`response.interrupted` 覆写、同步/异步工具防环与取消、后台里程碑播报、重连退避）、OkHttp WS 与音色目录客户端、`PcmAudioCapturer`（16kHz + AEC/NS/AGC）、`PcmAudioPlayer`（48kHz + `playedBase`/`clearGeneration`）、`MossAudioCoordinator`、`MossSettingsStore` | `VoiceController.kt`、`VoiceSettingsStore.kt`、`AndroidManifest.xml`、`AgentRuntime.kt`、`AgentForegroundService.kt`、`MainActivity.kt`、`ui/`、`core/control/`、`core/skydive/`、`gradle/` |
| **Wave-2 `ui-wire-impl`** | `ui/live/`、`ui/settings/`、`ui/home/HomeScreen.kt`、`ui/chat/ChatScreen.kt`、`ui/engineer/EngineerModeScreen.kt`、以及**独占共享接线文件**：`AndroidManifest.xml`、`runtime/AgentRuntime.kt`、`service/AgentForegroundService.kt`、`MainActivity.kt`、`core/engine/PromptSections.kt`、`res/values/strings.xml`、`res/values-en/strings.xml` | 实时语音动效球、Skydive 玻璃悬浮层（标注画布 `FLAG_NOT_TOUCHABLE \| FLAG_NOT_FOCUSABLE` + 可触控急停/确认胶囊 + 无悬浮窗权限时应用内降级）、MOSS-Live 与车机控制设置表单、工程师页 ADB/无障碍/MOSS/音频路由诊断卡、适配 `CompositeCarControlBackend -> SkydiveDevicePort`、将 `MossLiveSession` 与 `SkydiveController` 托管至 `AgentForegroundService`、统一 `WakeWordGate.paused` 互斥与 `DriveVoiceMask` 投影、中英双语资源同步 | `ui/theme/` 既有 token 值（受 `DesignTokensTest` 严格锁定）、Wave-1 三模块内部实现 |
| **Wave-3 `build-verifier` + 真车 QA** | 只读编译验证 + 真车实测取证 | 统一执行 `:app:testDebugUnitTest`、签名 `:app:assembleRelease`、`apksigner verify`、体积检查、真车签名安装与端到端走查 | 禁止在真车安装 `.debug` 包，禁止启动模拟器/AVD |

---

## 4. 关键安全、隐私与工程不变量

1. **绝不放宽 `VehicleHardware.kt`**：`ShellTool` 中的 `input`/`sendevent`/`sh`/`su`/`reboot`/`cmd <车辆服务> <写动作>` 硬禁令及 `VehicleHardwareTest` 保持原样。Car Skydive 独立走 `CarControlBackend` + `ControlSafetyGuard`，仅操作座舱信息娱乐应用界面，同样硬禁 `reboot`/`su`/`dd`/卸载系统包/ADAS 与行车安全写操作。
2. **确认闸仅允许触控，且行驶中默认拒执（Fail-Closed）**：
   - 拨号、发消息、支付确认、删除数据、关键系统/车辆设置写入归为敏感动作。
   - 停车态弹出触控确认卡片（应用内或悬浮胶囊），**绝不允许纯语音“好的”直接放行敏感动作**。
   - 行驶受限态（`CarUxRestrictions == RESTRICTED`）直接拒绝（`DriveRestricted`）并由语音口头提示停车后重试。
3. **“驾驶员优先（Driver Wins）”一键急停**：Skydive 玻璃层常驻大触控目标（≥72dp）急停按钮，同时 MOSS-Live 注册零确认同步急停工具 `car_skydive_stop`（说“停/算了” `<300ms` 终止），引擎在每个阶段入口均检查取消标志。
4. **绝不覆盖 OEM 系统配置**：
   - 自举无障碍服务时先读取 `enabled_accessibility_services`，仅在未包含自身组件时以 `:` 追加，绝不覆盖厂商原有语音无障碍服务。
   - `VianAdbIme` 仅在注入中文时临时切换，且必须在 `finally` 块无条件恢复原 `default_input_method`。
   - 所有组件名与过滤规则动态使用 `context.packageName`。
5. **麦克风与音频焦点互斥**：
   - `WakeWordGate.paused.value = (classicVoice.phase != VoicePhase.IDLE) || mossState.isSessionActive`，确保 Vosk `AudioRecord` 在 MOSS-Live 开麦前释放麦克风。
   - 复用单份会话级 `AndroidVoiceFocus`（`USAGE_ASSISTANT` + `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK`）；焦点丢失（来电/导航播报）时静音上行并清空播放缓冲但保持 WS 存活与焦点监听，焦点回归自动恢复。
6. **MOSS-Live 协议硬约束**：
   - 鉴权仅走 HTTP Header `Authorization: Bearer <key>`，不放 URL 参数、不写死进 APK、不打进日志。
   - `session.update` 绝不发送 `wake_policy`；`reply_language` 必须归一化为 14 个 ISO-2 码或 `auto`（禁止 `zh-CN`）；必须等待 `session.updated` 与 `media.configured` 双闸均无错后再开麦；`response.create` 中 `call_ids` 与 `instructions`/`speech`/`interrupt` 互斥。
7. **零新增重依赖与工程兼容**：
   - 不新增 Gradle 依赖（复用 `OkHttp 4.12.0` 原生 WebSocket/HTTP、`kotlinx-coroutines`、`datastore-preferences`、`kotlinx-serialization-json`）。
   - **禁止使用 `@Serializable` 注解**（项目未引入 serialization 编译插件，全部手写 `buildJsonObject` / `Json.parseToJsonElement`）。
   - 多模态 `LlmImage` 不进入 `SessionLog.jsonl`，避免膨胀磁盘与破坏历史恢复。
   - 保持 release 整包体积在基线（≤20.8MB）可控区间，不改 `ui/theme/` 既有 token，文案中英成对落入 `res/values/strings.xml` 与 `res/values-en/strings.xml`。
8. **真车发版与脱敏纪律**：
   - 严格遵守 [../rules/device-debugging.md](../rules/device-debugging.md)：无真机不启模拟器；真车只装签名 release（`com.vian.agent`）；所有截图与日志进入仓库前必须脱敏（裁掉系统栏、抹除内网 IP/密钥/账号/个人路径）。

---

## 5. 分步实施路径

| 步骤 | 目标 | 关键交付与验证方式 |
|---|---|---|
| **Step 1（Wave-1A）** | 本机自举双引擎控制后端 | 完成 `core/control` + `system/control` + XML 配置 + JVM 单测（mock socket 验 `exec:` 原始二进制零损坏、`UiTreeParser`、`ControlSafetyGuard`、`CarAppCatalog`） |
| **Step 2（Wave-1B）** | 多模态 LLM + Skydive 闭环引擎与工具 | 完成 `LlmImage` 增量扩展、`Tool.timeoutMillis`、`core/skydive` + `core/tools/skydive` + JVM 单测（多模态序列化、快捷优先、视觉兜底、卡死检测、语音纠偏、急停取消、驾驶拒执） |
| **Step 3（Wave-1C）** | MOSS-Live 1.1 实时语音引擎 | 完成 `core/moss` + `system/moss` + `MossSettingsStore` + JVM 单测（协议帧、`PlaybackLedger`、`partialMs` 打断、握手双闸、20ms Pacer、工具防环/取消、焦点挂起恢复、重连策略） |
| **Step 4（Wave-2）** | 玻璃悬浮层、设置/诊断 UI 与全局接线 | 完成 `ui/live/`、设置表单、工程师诊断卡、`AndroidManifest.xml`、`AgentRuntime`、`AgentForegroundService` 后台托管、`MainActivity` 统一语音与字幕同步、中英双语资源 |
| **Step 5（Wave-3A）** | 统一编译与 JVM 回归验证 | 一次运行 `./gradlew :app:testDebugUnitTest`（全部原有 50 组 + 新增单测全绿）与签名 `./gradlew :app:assembleRelease` + `apksigner verify` |
| **Step 6（Wave-3B）** | 真车签名包实机验收与机制回写 | 真车安装签名 release 包跑通端到端清单；稳定事实回写至 `mechanisms/` 并更新进度 |

---

## 6. 验收清单

### 6.1 编译与 JVM 单测门禁（2026-12-29 全部通过）
- [x] `./gradlew :app:testDebugUnitTest` 全部通过：**573 / 573 PASS**（70 组测试套件，0 失败 / 0 跳过；含既有 `VehicleHardwareTest`、`DesignTokensTest`、`VoiceControllerTest`、`ToolSystemTest` 零回归）
- [x] 新增 13 组 JVM 单测 **69 / 69 PASS**：`LocalAdbClientTest`（6）、`UiTreeParserTest`（6）、`ControlSafetyGuardTest`（4）、`CarAppCatalogTest`（3）、`OpenAiMultimodalTest`（3）、`SkydiveStuckDetectorTest`（4）、`SkydivePromptTest`（5）、`SkydiveEngineTest`（9）、`MossProtocolTest`（11）、`PlaybackLedgerTest`（4）、`MossLiveSessionTest`（6）、`CarControlSkydiveAdapterTest`（4）、`VianMossToolBridgeTest`（4）
- [x] 静态不变量审计全通过：纯 Kotlin 核心包零 `android.*`/`androidx.*` 依赖；零 `@Serializable`、零 `material-icons-extended`；`VehicleHardware.kt` / `ShellTool.kt` / `ui/theme/` 零改动；`values/strings.xml` 与 `values-en/strings.xml` 1:1 对齐；`AndroidManifest.xml` 权限/服务/queries 校验通过；零硬编码密钥、内网 IP 或个人路径
- [x] `./gradlew :app:assembleRelease -PVERSION_CODE=10600 -PVERSION_NAME=1.6.0` 与 `lintVitalRelease` 构建通过，产出 `app/build/outputs/apk/release/app-release.apk`（`43.25 MB`，双 ABI 未开启 R8、本期零新增第三方依赖），`apksigner verify --verbose --print-certs`（APK Signature Scheme v2）校验通过

### 6.2 真车实机端到端验收（⏸️ 待车机唤醒后执行 — 仅使用签名 `com.vian.agent` release）

> **当前阻塞说明（2026-12-29 13:30）**：遵守 [../rules/device-debugging.md](../rules/device-debugging.md) §2 与 §4，单次连接车机无线 ADB 超时不可达（推测车机已进入休眠/STR 或热点断开）；已立即停止且**未做重试循环、未启动任何模拟器/AVD**。
> 待车机唤醒/重新联网后，直接执行以下 5 步真车验收（注：当前产物 `com.vian.agent` v1.6.0 / `10600` 与历史 `com.aos.agent` 包名独立，可直接 `adb install -r` 安装且无签名冲突）：

1. [ ] **安装签名正式包**：`adb install -r app/build/outputs/apk/release/app-release.apk`，确认安装为 `com.vian.agent`（`1.6.0` / `10600`）
2. [ ] **无崩溃冷启与前台服务检查**：启动 `com.vian.agent/.MainActivity`，确认 `AgentForegroundService` 正常运行且无 FGS `SecurityException`
3. [ ] **本机回环 ADB（`127.0.0.1:5555`）自举实测**：
   - `cmd appops get com.vian.agent SYSTEM_ALERT_WINDOW` == `allow`
   - `enabled_accessibility_services` 已追加 `VianAccessibilityService` **且完整保留** OEM `com.aispeech.lyra.daemon/...AccessibilityActionService`
   - `dumpsys accessibility` 显示 `VianAccessibilityService` 已绑定运行
   - `VianAdbIme` 已启用，同时 `default_input_method` 仍保持系统原输入法未被永久篡改
4. [ ] **真车 UI 与功能冒烟**：验证设置页「车机控制」（四项能力矩阵、自引导、屏幕元素探测、快速启动天气与玻璃悬浮层不遮挡 OEM 常驻栏）、设置页「MOSS 实时语音」（模式切换、隐私提示、音色列表、DSP/路由开关；填入自有 Key 后测全双工收音播报、实时打断、唤醒互斥与音频焦点挂起恢复）、工程师页联合诊断卡、驾驶受限预览（`PREVIEW_DRIVE_RESTRICTED`）及中英切换
5. [ ] **Logcat 与脱敏审计**：过滤 `AndroidRuntime` / `FATAL` / `ANR` / `com.vian.agent` 确认零崩溃与零致命异常；留存证据前完成系统栏裁切与敏感信息脱敏

---

## 7. 不在本期做的事

- **实时 H.264 摄像头/屏幕连续视频推流**（`0x05`/`0x06` 视频帧编码与推流）：本期视觉感知采用按需单帧 JPEG（`input_image` / 多模态消息），连续视频推流留待后续版本。
- **Android 11+ 无线调试 TLS 1.3 SPAKE2 配对（Conscrypt）**：引入原生 `.so` 会显著增大 APK 体积；当前目标车机与多数 AAOS 车型支持静态 TCP 5555 或无障碍降级，后续按车型需求评估。
- **车辆底层硬件写入与 VHAL 控车**：继续严格遵守只读车辆遥测边界，不引入任何方向盘/刹车/挡位/门窗/空调底层总线写入。
- **AOC 跨设备远程接力与本地端侧大模型**：保持按原路线图独立推进。

---

## 8. 进度

- [x] **前期调研与真车摸底**：架构测绘、Skydive 与开源方案调研、真车回环 ADB 实测、MOSS-Live 协议与音频链路分析（2026-12-29）
- [x] **Wave-1（核心三模块并行开发）**：`control-impl`、`skydive-impl`、`moss-impl` 全部交付并通过 Wave-1 单测与不变量审计（2026-12-29）
- [x] **Wave-2a（桥接枢纽与独立界面/悬浮层）**：`VianLiveHub`、`CarControlSkydiveAdapter`、`VianMossToolBridge`、`SkydiveOverlayManager`、`MossLivePanel`、`MossLiveForm`、`CarControlForm` 交付（2026-12-29）
- [x] **Wave-2b（全局接线与双语适配）**：完成 `AndroidManifest.xml`、`AgentForegroundService`、`AgentRuntime`、`PromptSections`、`MainActivity`、设置/对话/首页/工程师页与中英双语资源接线，且完整保留了工作区外部并发的车辆状态（vehicle-status）改动（2026-12-29）
- [x] **Wave-3A（统一编译、JVM 单测与签名出包）**：`573/573` JVM 单测通过、`lintVitalRelease` 通过、签名 `app-release.apk`（`v1.6.0` / `10600`）经 `apksigner verify` 验签通过（2026-12-29）
- [ ] **Wave-3B（真车签名包端到端验收与提交收尾）**：⏸️ **PENDING / BLOCKED**（车机于 13:30 休眠不可达，遵守 `device-debugging.md` §2/§4 暂停等待车机唤醒）；工作区因含外部并发 vehicle-status 改动，当前有意保持未提交状态，待人工复核并拆分为清晰提交。
