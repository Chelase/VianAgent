<img src="artwork/vian-icon.svg" width="88" height="88" alt="VianAgent 图标">

# VianAgent

**Vian** 是运行在 Android Automotive OS 车机上的原生智能副驾，提供 AI 对话、真实终端、车辆与设备状态、语音交互和工程师诊断。开源项目名为 **VianAgent**。

[![CI](https://github.com/Chelase/VianAgent/actions/workflows/ci.yml/badge.svg)](https://github.com/Chelase/VianAgent/actions/workflows/ci.yml)
[![Release](https://img.shields.io/github/v/release/Chelase/VianAgent)](https://github.com/Chelase/VianAgent/releases/latest)
[![License: Apache-2.0](https://img.shields.io/badge/License-Apache--2.0-blue.svg)](LICENSE)

[项目官网](https://chelase.github.io/VianAgent/) · [下载安装](https://github.com/Chelase/VianAgent/releases/latest) · [更新日志](CHANGELOG.md) · [反馈问题](https://github.com/Chelase/VianAgent/issues)

面向原生 AAOS 车机，不是手机端 Android Auto 投屏应用。当前处于开发与车型适配阶段：停车时使用完整触控界面，检测到驾驶受限状态时使用语音遮罩；设备缺少能力时显示具体原因。

## 界面预览

![首页真车界面](site/assets/screens/home.png)

截图来自更名前的真车测试版本，保留了当时设置的助手名称，已裁去系统顶栏、左侧车控栏与底部媒体栏。支持日间、夜间主题和中英文，具体设备与网络状态以实际环境为准。

## 已有功能

| 功能 | 当前实现 |
|---|---|
| AI 对话 | 接入 OpenAI 兼容的 Chat Completions 服务，支持流式回答与工具调用；模型服务由使用者配置 |
| 工具与 Skill | 内置系统诊断、车辆状态和车辆适配 Skill，支持远端 MCP 工具来源。按工具权限和当前 Skill 限定调用范围 |
| 浏览器 | 管理标签页、书签与历史，Agent 可通过共享会话打开、读取和操作网页 |
| 真实终端 | 基于 Termux 终端仿真代码和 JNI PTY，供 Agent 在应用权限内运行 Android 系统 shell |
| 车辆与系统面板 | 读取电量、油量、里程、续航和行驶状态，按车型和权限显示可用字段。五菱星光已适配厂商只读信号，燃油续航与实际油量分开显示 |
| 语音交互 | 统一使用 **MOSS-Live** 实时语音控制（支持音色选择、实时打断与语音调用工具）；已移除旧系统 STT/TTS 与本地 Vosk 唤醒 |
| 车机应用操作 | Car Skydive 可按授权启动应用、控制媒体和操作页面。确认敏感操作时需能验证已驻车。截图辅助默认关闭，开启后可能向所配模型服务发送屏幕内容 |
| CarPlay 轻量互联 | 外部接收端轻量接入（参考 DiPlay，兼顾 AutoKit 与自定义包名）：只读探测硬件与已装接收端，支持一键与 MOSS-Live 语音拉起，不内置协议栈或第三方 APK |
| 快速配置 CLI | 内置 `vian-llm` 可保存和切换模型服务档案，车机界面可直接在设置中配置模型 |
| 工程师模式 | 查看设备能力、车辆属性、MOSS-Live 诊断和驾驶态诊断，辅助车型适配排查 |
| 开机与后台服务 | 已实现开机广播与前台服务链路，实际自启和保活效果受 OEM 系统策略影响 |
| 应用内更新 | 自动或手动检查 GitHub Release 清单。驻车后可选择下载，校验 SHA-256 通过后交由系统安装器确认 |

导航切换会保留当前对话、进行中的请求、未发送输入和未保存的设置草稿；不承诺这些状态在进程被系统回收后恢复。已保存的设置由 DataStore 持久化。

## 适配当前车辆

进入前台并授予车辆读取权限后，Vian 自动发现车机向应用开放的属性，轮流比对可识别的厂商字段。向 Vian 说「帮我适配这辆车」或「油量不对」，可查看候选来源与核验进度。模型服务可能收到查询涉及的车况样本。

在「设置 → 工程师模式 → 车辆适配」查看结果。确认驻车后，选择候选，输入当时的原车仪表读数。若已授权无障碍服务且原车面板同屏可见，可以点「读取同屏仪表」在本机尝试填入建议值。请核对后再提交。等读数自然变化后，在另一次驻车时重复核对，通过后手动启用。可按字段回退。无需为采样专门驾车。

可适配的展示字段包括电量、油量、总里程及续航。车机仅公开编号、缺少权限、单位或有效位含义不明时，可能没有候选。无法确认驻车时仅可查看。新映射无法改变车速、挡位或驾驶限制。详见[车辆只读状态与适配](.agent-rules/mechanisms/platform/vehicle-status.md)。

## 安装与首次使用

### 运行条件

- 从 v1.8.0 起，最低系统要求为 Android 9（API 28）。同一个正式包包含 `arm64-v8a` 和 `x86_64` 两种架构。
- 车机需要允许安装第三方 APK。车辆数据、语音、内置浏览器和后台运行能力取决于厂商提供的系统服务及授权。
- Android 9 和 10 不提供无障碍截图。没有可用的截图通道时，已授权的无障碍服务仍可读取系统提供的界面节点。
- 缺少车载接口时，相关读数会显示不可用。无法确认驻车时，应用内安装流程保持关闭。旧版车机仍需按车型实测。

### 安装

从 [Releases](https://github.com/Chelase/VianAgent/releases/latest) 下载 `VianAgent-<版本>.apk`，通过车机允许的安装方式安装。Vian 的首个正式版本为 v1.5.0，v1.4.0 及更早的发布包属于更名前的项目。

**旧版用户请注意**，Vian 的包名为 `com.vian.agent`，可以与旧版 `com.aos.agent` 共存。安装 Vian 后请重新配置模型、MCP 和权限，旧版私有数据不会自动迁移。建议确认新应用可用后再决定是否卸载旧版。

开发设备也可使用 ADB：

```bash
adb devices
adb -s <设备序列号> install -r VianAgent-<版本>.apk
adb -s <设备序列号> shell am start -n com.vian.agent/.MainActivity
```

多用户车机请按实际前台用户选择 `--user`。真车安装和升级均使用同一签名的正式发布包。

### 检查更新

已安装 v1.7.0 或更早版本的用户，需要先手动升级到 v1.7.1 或更新的正式版，再打开一次 Vian。可从「设置 → 通用」检查更新，或从 [Releases](https://github.com/Chelase/VianAgent/releases/latest) 获取安装包。

正式版默认开启「自动检查更新」。联网时系统约每 6 小时安排一次后台检查，回到应用时也会按需补查。实际时间受车机休眠、网络和后台策略影响。每次只查询最新正式版，发现新版后会在驻车时给设置入口加上提示圆点。

可在「设置 → 通用」关闭自动检查，仍可手动检查。Vian 不会自动下载或安装 APK。应用内安装需要能确认驻车、没有驾驶限制且应用处于前台。

### 配置模型服务

打开「设置 → 模型服务」，填写并保存：

- **Base URL**：提供方的 OpenAI 兼容接口，例如 `https://your-provider.example/v1`。
- **Model**：提供方支持的模型标识。
- **API Key**：按提供方要求填写；不需要认证的自建服务可留空。

Base URL 可以填写到 `/v1`，也可以填写完整的 `/chat/completions` 地址。配置完成后到「对话」发送消息。Agent 工具调用还要求所选模型支持相应接口。

访问宿主机上的开发服务时，Android 模拟器可使用 `10.0.2.2`；车机上的 `localhost` 指向车机自身。公网服务应使用 HTTPS，当前明文 HTTP 例外仅面向回环地址与模拟器宿主地址。

### MCP、语音与 CarPlay

- **MCP**：在「设置 → MCP 工具来源」添加服务名称和 Streamable HTTP 地址。工具是否可执行还受权限策略约束；来源不可用时界面会显示状态。
- **MOSS-Live 实时语音**：Vian 仅保留 MOSS-Live 实时语音控制（已移除旧系统 STT/TTS 与 Vosk 本地唤醒）。在「设置 → MOSS 实时语音」配置服务地址、API Key 与音色并授予麦克风权限后，即可在首页、对话页及驾驶遮罩中一键开启语音对话与控车。
- **CarPlay 轻量互联**：在「设置 → CarPlay 互联」可查看车机 USB Host / 蓝牙 / 5 GHz Wi-Fi 只读能力与已安装的外部接收端（优先识别 DiPlay `com.shihab.diplay` 与 AutoKit，支持自定义包名）。Vian 不内置 CarPlay 协议栈或 MFi 密钥，车机自行安装接收端后即可在首页一键或通过 MOSS-Live 语音「打开 CarPlay」启动。

模型请求会发送到你配置的服务端，MCP 工具调用会发送到对应服务。API Key 和 MCP Token 保存在应用私有 DataStore 中；不要将真实凭据、用户对话或车辆敏感信息贴到公开 Issue。

## 车型适配与已知限制

- **读取车辆信息不代表拥有车辆控制权限**：当前内置车辆工具以只读查询为主，普通第三方应用能读到哪些属性取决于厂商实现与授权。
- **终端运行在应用权限内**：不自带 root，也不是预装完整 Linux 发行版；系统命令与可访问路径由设备决定。
- **驾驶态可能未知**：以 `CarUxRestrictions` 等系统能力实际探测结果为准，失败信息可在工程师页面查看。
- **语音服务需配置 MOSS-Live**：自 v1.9.0 起已移除系统语音识别/TTS 与 Vosk 离线唤醒，开启实时语音需要配置 MOSS-Live 服务并授予麦克风权限。
- **实车更新联网问题仍待复测**：模拟器已验证更新链路，但部分实车曾无法连接发布站点；需要在车上分别确认外网、DNS 和 GitHub 发布地址可达性。
- **安装受系统策略限制**：下载并校验完成后仍需系统安装器与用户确认，当前不提供静默更新。

模拟器验证不能替代实车适配。提交车型问题时，请附上设备型号、Android 版本、App 版本、复现步骤和脱敏后的诊断信息。

## 本地开发

### 工具链

| 工具 | 项目配置 |
|---|---|
| JDK | 17 |
| Android SDK | `platforms;android-36.1`，编译 API 36.1；目标 API 36 |
| Android Gradle Plugin | 9.2.1 |
| Kotlin | 2.3.21 |
| Gradle | 使用仓库 Wrapper，9.4.1 |
| NDK | 27.2.12479018 |
| CMake | 3.22.1 |

建议使用支持当前 AGP 的 Android Studio，并通过 SDK Manager 安装所需 SDK、NDK 和 CMake。设置 `JAVA_HOME` 为 JDK 根目录，SDK 路径通过 Android Studio、环境变量或本机 `local.properties` 配置。

### 构建与测试

```bash
git clone https://github.com/Chelase/VianAgent.git
cd VianAgent

# macOS / Linux
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
```

Windows PowerShell 使用 `./gradlew.bat` 执行相同任务。

界面与设备验证只在真实车机或真实 Android 测试设备上进行，真车只安装签名 release，不安装 debug 包；没有真机环境时只写代码并跑 JVM 单测与编译，禁止启动模拟器替代（见 [`.agent-rules/rules/device-debugging.md`](.agent-rules/rules/device-debugging.md)）。当前验证包含 JVM 单元测试、真车签名 release 走查与静态检查；仪器测试待有可用测试设备时补跑。

### 正式发布

正式版本由 `vX.Y.Z` 标签触发 [Release 工作流](.github/workflows/release.yml)：构建签名 APK、验证签名、生成 `vian-update.json` 并上传 GitHub Release。

版本名来自标签，版本代码使用 `major × 10000 + minor × 100 + patch`。本地构建未传版本参数时使用开发默认值 `1.0` / `1`。

发布流程未强制规定功能大小与版本位的对应关系。次版本和补丁号各预留两位，建议各在 0–99 范围内取值，避免版本代码重叠。例如 `v1.7.0`、`v1.7.1` 和 `v1.8.0` 分别对应 `10700`、`10701` 和 `10800`。客户端仅提示版本代码更高的更新。

本地构建正式包需提供签名配置，缺失时构建会直接失败：

```bash
./gradlew :app:assembleRelease -PVERSION_NAME=1.7.0 -PVERSION_CODE=10700
```

签名材料通过本机 `keystore.properties` 或 `VIAN_SIGNING_*` 环境变量配置，字段见 [构建脚本](app/build.gradle.kts)。私钥、口令、本机 SDK 路径和调试日志不应提交到仓库。

## 代码与文档

```text
app/src/main/
├── java/com/vian/agent/
│   ├── ui/          # 页面、主题和共享控件
│   ├── runtime/     # Agent、工具、Skill 与配置的装配
│   ├── core/        # 推理、模型接口、工具、MCP、Skill 和更新逻辑
│   ├── terminal/    # 终端仿真、会话和 JNI 接口
│   ├── system/      # 系统、车辆、语音与安装器适配
│   ├── data/        # DataStore 配置
│   ├── receiver/    # 开机广播
│   └── service/     # 前台服务
├── cpp/             # PTY 原生桥接
└── assets/          # 内置 Skill 与车辆属性白名单
```

- [UI 机制](.agent-rules/mechanisms/ui/ui-design-system.md)：页面装配、状态、主题和语言。
- [终端机制](.agent-rules/mechanisms/ui/terminal-architecture.md)：终端会话与 PTY。
- [语音交互](.agent-rules/mechanisms/voice/voice-interaction.md)（MOSS-Live 实时语音与音频焦点）。
- [发布与更新](.agent-rules/mechanisms/release/release-and-update.md)：签名、更新清单与安装门控。
- [图标母版与来源](artwork/README.md)。
- [官网开发与部署](site/README.md)：独立静态页面、资源来源和 Pages 工作流。
- [Agent 协作入口](AGENTS.md)：参与代码修改前读取项目规则。

欢迎通过 Issue 提交问题和改进建议，通过 Pull Request 参与开发。请先区分真实设备能力缺失、网络配置问题与应用缺陷，并提供可复现的信息。

## 许可证与第三方组件

Copyright 2026 Chelase.

本项目中有权授权的原创代码与文档采用 [Apache License 2.0](LICENSE)。该协议允许商业使用、修改和闭源集成，不要求衍生项目公开源码；再分发时需遵守保留许可证、相关声明和标明修改等条件。专利授权与商标使用边界以许可证正文为准。

第三方代码、依赖、模型和参考资料保留各自的版权及许可证，不因本项目采用 Apache-2.0 而被统一重新授权。来源与声明见 [NOTICE](NOTICE) 和 [第三方许可说明](licenses/README.md)。
