# 语音交互机制（MOSS-Live 1.1 全双工实时语音与行驶遮罩）

> 本项目已彻底移除旧版系统 Android `SpeechRecognizer` / `TextToSpeech`（Classic 模式）以及 Vosk 离线唤醒词（KWS）依赖与代码，**MOSS-Live 1.1 全双工实时语音**是当前唯一的语音交互引擎。

## 结论

应用通过进程级 `VianLiveHub` 托管 MOSS-Live 1.1 实时全双工语音会话：基于 WebSocket 协议收发 `16 kHz` PCM16 上行音频与 `48 kHz` PCM16 下行播报，支持随时插话打断（基于硬件已播帧账本 `PlaybackLedger` 回报精准 `played_audio_ms`）、工具调用（车控 Car Skydive / 界面指令 / 车况 / 联网检索）与后台前台服务保活；音频焦点由 `MossAudioCoordinator` 统一持有并在被导航/通话抢走时静默挂起等待自动恢复；行驶受限时非首页一律覆盖 `DriveVoiceMask` 全屏语音遮罩。

## 涉及对象

| 层 | 文件 | 角色 |
|---|---|---|
| Core | `core/moss/MossLiveConfig.kt` | MOSS-Live 配置模型（API Key 脱敏摘要、音色、语速/音量增益、场景节奏、语言、DSP/AAOS 路由、Persona 与指令） |
| Core | `core/moss/MossLiveState.kt` | `MossSessionPhase`、`MossTranscriptItem`、`MossLiveUiState`（UI 观察的不可变状态快照） |
| Core | `core/moss/MossProtocol.kt` | MOSS-Live 1.1 纯 Kotlin 协议编解码（平铺顶层 JSON、`tagged-v1` 音频帧 `0x00 + 640B`、语种归一化） |
| Core | `core/moss/MossLiveSession.kt` | 实时会话状态机（双门禁握手、20ms 推流节拍、断线重连/1008 降级、打断与工具批处理） |
| Core | `core/moss/MossAudioPorts.kt` | 纯 Kotlin 音频采集、播放、焦点端口接口与 RMS 音量计算 `computePcm16Level` |
| Core | `core/moss/MossTransport.kt` | WebSocket 传输端口抽象 |
| Core | `core/moss/PlaybackLedger.kt` | 下行 48kHz 音频块硬件消费帧账本，计算打断瞬间精准 `played_audio_ms` |
| System | `system/moss/OkHttpMossTransport.kt` | 基于 OkHttp 的 WebSocket 连接实现（`Authorization` 头携带 Key） |
| System | `system/moss/PcmAudioCapturer.kt` | `AudioRecord` 16kHz 单声道采集与严格 640B（20ms）重分帧，含硬件 AEC/NS/AGC 挂载 |
| System | `system/moss/PcmAudioPlayer.kt` | `AudioTrack` 48kHz 单声道流式播放、静音预填充、单调已播帧统计与原子 `flush()` |
| System | `system/moss/MossAudioCoordinator.kt` | 车机音频焦点协调器（单份可复用 `USAGE_ASSISTANT` + `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK`，按需切换/还原 `MODE_IN_COMMUNICATION`） |
| System | `system/moss/MossVoiceCatalogClient.kt` | 云端音色目录拉取客户端（`GET /v1/audio/voices`） |
| System | `system/CarUxRestrictionsReader.kt` | 驾驶限制三态只读（`UNKNOWN` / `UNRESTRICTED` / `RESTRICTED`） |
| Runtime | `runtime/live/VianLiveHub.kt` | 进程级单例枢纽：装配 `MossLiveSession`、`MossSettingsStore`、`VianMossToolBridge` 与 `SkydiveController`，跨 Activity/Service 保活 |
| Runtime | `runtime/moss/VianMossToolBridge.kt` | MOSS 工具执行桥接（车控 Skydive、界面指令 `go_home`/`open_settings`/`new_session`、车况、系统信息、联网搜索） |
| Service | `service/AgentForegroundService.kt` | 常驻前台服务：`ensureRunning()` 拉起；监听 MOSS-Live 活动态并在 Android 14+ 动态升降级 `microphone\|mediaPlayback` 前台类型与通知文案，同时驱动悬浮控车层 |
| Data | `data/store/MossSettingsStore.kt` | `moss_live_prefs` 私有 DataStore 持久化；反序列化自动忽略历史遗留键（如旧 `voice_engine_mode`）保证升级不崩 |
| UI | `ui/live/MossLivePanel.kt` | 共享 `MossAcousticOrb`、`MossLiveStatusStrip` 与 `SkydiveInAppBanner` |
| UI | `ui/voice/DriveVoiceMask.kt` | 行驶受限全屏语音遮罩：直连 `MossLiveUiState` / `mossConfigured` / `hasMicPermission`，吃掉全部底层手势 |
| UI | `ui/home/HomeScreen.kt` / `ui/chat/ChatScreen.kt` | 首页主舞台与对话页伴随声学核心/实时字幕同步（MOSS 最终转写自动折入对话流 `entries`） |
| UI | `ui/settings/MossLiveForm.kt` / `ui/settings/SettingsScreen.kt` | MOSS-Live 独立配置页（API Key、地址、音色目录、播报调优、AAOS 音频路由、角色与指令、在线测试） |
| UI | `ui/engineer/EngineerModeScreen.kt` | 只读诊断卡展示脱敏配置摘要（`maskedSummary()`）、音频路由与实时会话阶段 |
| 入口 | `MainActivity.kt` | 权限检查与申请、未配置跳转设置、`toggleMossVoice()` 调度、界面指令挂载、转写同步与行驶遮罩接线 |

## 运行链路

```
[触发入口] HomeScreen.onVoiceClick / ChatScreen.onVoiceToggle / DriveVoiceMask.onMicClick
   ├─ 未配置（!config.isConfigured）
   │    ├─ 驻车 → 跳设置页 MOSS-Live 分区
   │    └─ 行驶受限 → 按钮禁用或提示需驻车配置
   ├─ 缺 RECORD_AUDIO 权限
   │    ├─ 驻车 → ActivityResultLauncher 申请权限，通过后自动拉起会话
   │    └─ 行驶受限 → 禁止弹系统授权框，提示需麦克风权限
   ├─ 会话未启动 → AgentForegroundService.ensureRunning(ctx) → VianLiveHub.startMossLive()
   ├─ 助手正在播报 → VianLiveHub.cancelMossResponse()（发送 response.cancel 打断）
   └─ 会话已活跃 → VianLiveHub.stopMossLive()（优雅发送 session.close 挂断）

[会话握手与全双工流] MossLiveSession
   connect(config) → attach_session → (可选 change_voice，8s 超时软降级)
   → 并行发送 media.mode(tagged-v1) / media.configure(pcm16, 48k, playback="client") / session.update
   → 双门禁齐备（session.updated 且 media.configured 均无错误）
   → MossAudioCoordinator.acquire() + PcmAudioPlayer.setup() + PcmAudioCapturer.start() → READY
   → 20ms 节拍推送 0x00 + 640B PCM16（静音或焦点挂起时停推）
   → 下行音频按 response.audio.context 分块喂入播放器，轮询硬件帧回执 playback.chunk.completed / playback.completed
   → 打断（response.audio.stop）时原子 flush() 并上报精准 playback.stopped(played_audio_ms)

[焦点挂起与恢复] MossAudioCoordinator
   AUDIOFOCUS_LOSS* → onFocusLost() → 暂停麦流上传（isSuspendedByFocus=true），保持 WebSocket 不断且**不放弃焦点**
   AUDIOFOCUS_GAIN  → onFocusGained() → 自动恢复采集与上行
   会话结束/release → abandonAudioFocusRequest(同一 request 对象) + 还原 AudioManager.mode

[前台保活与悬浮控车] AgentForegroundService.watchLiveOverlayAndFgs()
   combine(skydiveController.hudState, mossSession.state)
   → 更新 SkydiveOverlayManager + 通知栏文案（运行中明确提示音频流发往已配置服务端）
   → Android 14+ 按 mossState.isSessionActive 动态升降级 FOREGROUND_SERVICE_TYPE_MICROPHONE|MEDIA_PLAYBACK

[行驶受限] CarUxRestrictionsReader.restriction / VehicleMotion.Moving
   driveRestricted && destination != Home → DriveVoiceMask 盖满全屏
   └─ 根节点 pointerInput 消费全部手势，底页保留组合但 hideFromAccessibility()
```

## 使用点

- `MainActivity.kt`：`VianAgentApp` 统一持有 `hasMicPermission`、`mossConfigured`、`mossState`，通过 `toggleMossVoice()` / `startMossLiveWithPermission()` 接入首页、对话页与 `DriveVoiceMask`。
- `ChatConsole`：挂载 `uiCommandHandler`（`go_home` / `open_settings` / `new_session`），并监听 `mossState.transcripts` 将最终转写同步进统一对话历史。
- `AgentForegroundService`：在 MOSS-Live 或 Car Skydive 活跃时提供跨应用保活、前台服务类型升降级与悬浮窗静音/挂断控制。
- `SettingsScreen` → `MossLiveForm`：管理全部 MOSS-Live 凭据、音色、播报参数、AAOS 音频路由与人设指令，提供在线联调测试入口。
- `EngineerModeScreen`：展示 MOSS-Live 脱敏配置摘要与实时会话状态。

## 修改点

| 要做什么 | 改哪里 | 怎么改 |
|---|---|---|
| 调整 MOSS 协议字段/事件 | `core/moss/MossProtocol.kt` + `MossProtocolTest.kt` | 保持平铺顶层 JSON，严禁在 `session.update` 发送 `wake_policy`，补齐单测 |
| 修改会话握手/重连/打断状态机 | `core/moss/MossLiveSession.kt` + `MossLiveSessionTest.kt` | 所有计时走注入协程 `scope` 与 `clockMs`，纯 Kotlin 单测虚拟时间验证 |
| 调整车机音频焦点/路由策略 | `system/moss/MossAudioCoordinator.kt` / `PcmAudioPlayer.kt` / `PcmAudioCapturer.kt` | 默认保持 `CAR_ASSISTANT`（`USAGE_ASSISTANT`）与 `forceCommunicationMode=false`，避免劫持蓝牙通话 |
| 新增 MOSS 语音工具 | `runtime/moss/VianMossToolBridge.kt` | 注册 `MossToolDefinition`（遵守 `executionMode` 与 `readOnly` 约束）并实现执行逻辑 |
| 修改 MOSS 配置项 | `core/moss/MossLiveConfig.kt` + `data/store/MossSettingsStore.kt` + `ui/settings/MossLiveForm.kt` | 同步 DataStore 键与脱敏 `toString()`/`maskedSummary()`，严禁打印明文 API Key |
| 调整行驶受限遮罩 | `ui/voice/DriveVoiceMask.kt` + `MainActivity.kt` | 保持直连 `MossLiveUiState`/`mossConfigured`/`hasMicPermission`，触控目标 `>= VianSizing.driveTarget` |

## 关键约束

1. **隐私边界显式披露**：MOSS-Live 仅在用户主动填写 API Key 并开启实时语音会话后才采集并流式上传 16kHz 麦克风 PCM 至用户配置的 MOSS 服务端；未开启会话时不录音不上传；设置页与前台服务通知栏必须明确告知；API Key 仅存于私有 DataStore 与请求头，严禁写入日志或摘要。
2. **协议硬不变量**：`session.update` 绝不发送 `wake_policy`；`reply_language` 必须经 `normalizeReplyLanguage()` 归一化（`zh-CN` 会被拒）；`response.create` 严格遵守 `call_ids` / `instructions` / `speech` 互斥；`attach_session` 不发 `delegation`。
3. **单一焦点、成对复用**：`MossAudioCoordinator` 持有唯一一份 `AudioFocusRequest`（`USAGE_ASSISTANT` + `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK`）；焦点丢失时仅挂起上行、不放弃焦点以等待 `AUDIOFOCUS_GAIN`；退出会话时必须用同一 request 放弃并还原 `AudioManager.mode`。
4. **敏感操作禁止语音放行**：任何涉及支付、发消息、拨号、删除数据或车辆关键设置的 Car Skydive 动作，必须等待驾驶员在屏幕上手动触控确认，绝不因口头说“好的”自动放行。
5. **行驶受限安全裁剪**：`driveRestricted` 为真时禁止弹出系统权限窗与键盘入口；非首页强制由 `DriveVoiceMask` 拦截全部手势并隐藏底层无障碍树，同时保留底层 Compose 状态不丢失。
6. **DataStore 向后兼容**：`MossSettingsStore` 反序列化时只读取有效键，自动忽略升级前残留的旧键（如 `voice_engine_mode`），确保老用户覆盖安装零崩溃。

## 维护方式

- **单测验证**：`./gradlew :app:testDebugUnitTest`（覆盖 `MossProtocolTest`、`MossLiveSessionTest`、`PlaybackLedgerTest`、`ServiceStartReasonTest` 等纯 Kotlin 测试）。
- **日志排查**：`adb logcat -s VianMossAudioCoord VianAgent.Service` 排查焦点、音频路由、前台服务升降级与会话状态；确认 `dumpsys notification` 中运行通知文案随会话状态切换。
- **行驶遮罩走查**：真车可用 `adb shell am start -n com.vian.agent/.MainActivity --ez com.vian.agent.extra.PREVIEW_DRIVE_RESTRICTED true` 验证遮罩与大触控目标；禁止使用模拟器。

> 更新时间：2026-12-30（彻底移除旧版系统 STT/TTS 与 Vosk 离线唤醒，收敛为 MOSS-Live 唯一语音机制）
