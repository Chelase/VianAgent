# Vian 的 CarPlay 手机互联计划（轻量版 · 参考 DiPlay）

> 2026-12-30 · **阶段 1 离线完成，待真车验证**（方案 A：外部接收端轻量接入）。对齐[统一生态愿景](../docs/unified-ecosystem-vision.md)原则五「轻内核，能力外挂」；属 [Batch 3 扩展能力](./roadmap.md)提前切入的最小闭环。
>
> 配套文档：[第三方应用管理](../mechanisms/platform/third-party-apps.md) · [语音交互（MOSS-Live）](../mechanisms/voice/voice-interaction.md) · [开机与前台服务](../mechanisms/platform/boot-and-foreground-service.md) · [真机调试规则](../rules/device-debugging.md)

## 定位与边界

采用**方案 A（外部接收端轻量接入）**：以开源车机接收端 **DiPlay**（`shihabal3amri/DiPlay`，调研基线 `v0.2.23`，正式包 `com.shihab.diplay`）为主参考接收端，兼容 `com.shihab.diplay.hudtest`（DiPlay 测试版 / `DiPlay-Phone`）、`cn.manstep.phonemirrorBox`（AutoKit / Carlinkit）及用户自定义包名。

Vian 仅负责车机侧编排与入口：硬件能力只读探测、接收端发现与偏好记忆、首页/设置一键拉起、MOSS-Live 语音切换与返回 Vian，并诚实区分「已打开接收端」与「可靠投屏态」。手机配对、投屏解码、触控回传、通话与 MFi 鉴权仍由独立接收端完成。

### 为何不内置 DiPlay 协议栈（硬约束）

1. **开源协议边界**：DiPlay 协议栈源自 `shilapi/xcertplay`（**GPL-3.0**），主页/设置 UI 源自 `DiAuto`（**AGPL-3.0-only**）；VianAgent 为 **Apache-2.0**，禁止拷贝或嵌入其源码。
2. **MFi 鉴权红线**：DiPlay 源码仓不含离线私钥（`assets/offline-mfi/{identity.pk8,certificate.p7b}`），其公开 Release APK 内置的是公开固件提取的实验性身份（非 Apple 签发，未来 iOS 可随时吊销）。VianAgent 仓库绝不内置提取私钥，也不分发、不静默安装第三方 APK、不刷写固件或修改原车授权。
3. **轻内核包体约束**：DiPlay 全量含 637 个源码文件（单 `CarPlayHostActivity.kt` 即 395 KB），附带大量 BYD/吉利仪表、HUD 箭头、氛围灯、自定义桌面、本地网络 ADB 提权与驻车视频等重包袱。Vian 侧轻量接入不引入 BouncyCastle / JmDNS / VPN 隧道，实测签名包增量仅 **+146.5 KiB**。

## 目标车机与待验证项

| 车辆 | 已知情况 | 真车验证重点 |
|---|---|---|
| 五菱 510C00 | 只读检查显示 AAOS 13、USB Host、蓝牙、5 GHz 热点与 H.264 硬解；有 HiCar/CarLink 配置，未发现原厂 CarPlay 接收端。 | 停车安装官方 `DiPlay` 并用真实 iPhone 实测有线与无线；核实蓝牙 RFCOMM 未被厂商 MCU 拦截、5 GHz 热点/USB Host 与音频焦点实际表现。若需外置盒，再测前排数据口与 USB 权限。 |
| 国产斯柯达（约 2015–2019） | 车型、主机型号及是否换装均待确认。 | 先核主机零件号、软硬件版本及 App Connect／SmartLink 提示；仅在主机可运行 Vian 时评估集成，封闭原厂主机只记兼容结论。 |

硬件能力探测与应用可安装性不等于 CarPlay 可用；完成真车 iPhone 实连前，不承诺特定接收端或硬件盒型号。

## 模块与改动范围（本期）

| 层 | 文件 | 职责 |
|---|---|---|
| Core | `app/src/main/java/com/vian/agent/core/carplay/CarPlayModels.kt` | 纯 Kotlin 能力/接收端/连接态模型与 `KnownCarPlayReceivers` 注册表（DiPlay / DiPlay Test / AutoKit） |
| Core | `app/src/main/java/com/vian/agent/core/carplay/CarPlaySelector.kt` | 接收端选择优先级（偏好 → DiPlay → DiPlay Test → AutoKit → 自定义）、去重与诚实状态推导 |
| Data | `app/src/main/java/com/vian/agent/data/store/CarPlaySettingsStore.kt` | DataStore 持久化偏好包名、自定义包名与 DiPlay 公开状态探测开关 |
| System | `app/src/main/java/com/vian/agent/system/carplay/CarPlayEnvironmentReader.kt` | 只读探测 USB Host / 蓝牙 / Wi-Fi / 5 GHz（受限返回 `UNKNOWN`）、接收端安装态与 `FLAG_ACTIVITY_NEW_TASK` 安全拉起 |
| System | `app/src/main/java/com/vian/agent/system/carplay/DiPlayEmbedMapClient.kt` | API 30+ 对 DiPlay 公开服务 `com.shihab.diplay.action.EMBED_MAP` 的只读存在性探测与最小 `ServiceConnection` 预留（不发猜测帧、不伪造投屏态） |
| Manifest | `app/src/main/AndroidManifest.xml` | `<queries>` 登记 `com.shihab.diplay`、`com.shihab.diplay.hudtest`、`cn.manstep.phonemirrorBox`，满足 Android 11+ 包可见性 |
| Control / Voice | `CarAppCatalog.kt`、`VianLiveHub.kt` | 登记 CarPlay / DiPlay / AutoKit 别名；对齐 **MOSS-Live** 语音指令（“打开 CarPlay / DiPlay”走 `car_launch_app`，“返回 Vian”走 `vian_ui_command(command="go_home")`；原旧版 `VoiceCommandParser` 已移除） |
| UI | 首页快捷入口（`HomeScreen` / `MainActivity`）与设置页 `CarPlay` 专页（`SettingsScreen` / `CarPlayForm`） | 展示硬件能力探测、已装/自定义接收端切换、不可用原因提示与一键打开 |
| Test | `CarPlaySelectorTest.kt`、`CarAppCatalogTest.kt` | 偏好回退、去重、未知能力、诚实状态区分与别名解析单测 |

## 阶段与验收清单

### 阶段 1：离线代码与单测（已完成）

- [x] 硬件能力只读探测覆盖 USB Host、蓝牙、Wi-Fi、5 GHz，接口受限时诚实显示「未知」。
- [x] 识别已知接收端（DiPlay / DiPlay Test / AutoKit）及自定义包名，记忆用户偏好；缺失、禁用或无启动入口时给出原因与可行操作。
- [x] 首页快捷入口与设置页 `CarPlay` 专页可一键拉起选定接收端，严格区分「已打开接收端（`APP_LAUNCHED`）」与「可靠投屏态（`STREAM_ACTIVE`）」，无可靠信号绝不伪造已连接。
- [x] MOSS-Live 语音指令通过 `CarAppCatalog` / `car_launch_app` 支持“打开 CarPlay / DiPlay”，通过 `vian_ui_command(command="go_home")` 支持“返回 Vian”。
- [x] `569/569` JVM 单测全绿（含 `CarPlaySelectorTest` 8/8、`CarAppCatalogTest` 4/4），`compileDebugAndroidTestKotlin`、`lintVitalRelease` 与签名 Release（`v1.8.2`）构建通过，包体增量 `+146.5 KiB`，0 GPL/AGPL 代码引用与 0 MFi 私钥文件。

### 阶段 2：真车实测（待下次上车验证）

- [ ] 按[真机调试规则](../rules/device-debugging.md)，在五菱 510C00 停车状态下用真实 iPhone 实测官方 `DiPlay` 有线与无线连接；分别记录已测结果、失败原因与未测项，证据脱敏。
- [ ] 实测画面、触控、导航播报、音乐、Siri、通话、方向盘按键、断开重连，以及 CarPlay 与 MOSS-Live 麦克风/音频焦点切换、从接收端返回 Vian 的完整闭环。
- [ ] 核对国产斯柯达主机型号与原厂支持情况；仅在主机可运行 Vian 时再定接入方案。

## 不在本期做的事

- **自研或移植 CarPlay 协议栈**（含 iAP2 / AirPlay / NCM-VPN / MFi 签名）。
- **分发或静默安装第三方 APK**、刷写固件、修改原车授权。
- **上车自动拉起 CarPlay**：须在阶段 2 真车冷启动、休眠唤醒与行驶限制验证稳定后再评估（开启后默认关闭、单次上车只触发一次、手动退出不再拉起）。
- **`EMBED_MAP` 实时地图画面内嵌**：本期仅预留公开服务存在性探测与连接生命周期钩子；待真车实测确认用户在 DiPlay 开启共享开关且确有小窗需求后再按需接入。

## 进度

- 2026-12-30：完成 DiPlay（`v0.2.23`）源码级调研与方案 A（轻量外部接收端接入）阶段 1 离线落地与验证（`569/569` 单测全绿、`compileDebugAndroidTestKotlin` + `lintVitalRelease` + 签名 `v1.8.2` 通过、包体增量 `+146.5 KiB`、0 GPL/MFi 引用）；阶段 2 待真车验证。
