# 真机调试规则

## 用途

约束车机应用的开发、安装、走查与取证方式：只以真实车机或真实 Android 设备为准，避免用模拟器结果代替真实验证，也避免把调试包、敏感配置或车机系统界面带进公开仓库。

## 硬规则

1. **只用真机调试**：运行、界面走查、安装升级、联网验证、Voice/WebView/车辆信号等需要设备的验证，只能在真实车机或真实 Android 设备上做。
2. **没有真机环境就只写代码**：只做源码修改、JVM 单测、编译、静态检查与文档更新；**禁止**创建、启动或连接 AVD/模拟器，禁止用模拟器结果冒充真机验收。需要设备验证的事项如实写进交接或 `BLOCKED.md`。
3. **真车只装签名 release**：车机目标包固定为签名后的 `com.vian.agent` release；禁止往真车安装 `com.vian.agent.debug` 或其它 debug 包，禁止用 debug 包覆盖/并行安装；不要求通过 `run-as`、调试桥或降低签名校验来绕过正式包边界。
4. **离线设备不反复重试**：设备 offline/未连接时记录现状并停止依赖设备的步骤，不在后台挂无限重连或轮询；待设备恢复后再补做真机验证。
5. **截图与日志先脱敏再入库**：进入仓库或官网的界面截图必须裁掉系统顶栏、底部车控栏、左侧系统栏及通知/媒体信息；不得包含真实 Base URL、模型名、API Key、账号、头像、手机号、内网 IP、个人姓名或本机用户目录。原始截图与本机日志只留本地临时目录。
6. **清理模拟器产物**：若历史遗留模拟器目录、AVD 或日志，确认无模拟器进程后清理；不要清理 ADB/platform-tools 等真机工具，也不要删除非本任务创建的无关 AVD。

## 执行顺序

```text
需要设备验证？
├─ 否 → 写代码 + JVM 单测/编译/静态检查
└─ 是 → 真机 online？
   ├─ 是 → 构建签名 release → 安装/升级 → 真机走查与脱敏取证
   └─ 否 → 只写代码并记录待真机验证项；禁止启动模拟器
```

## 共用配套

- 发布构建、签名与升级约束见 [`../mechanisms/release/release-and-update.md`](../mechanisms/release/release-and-update.md)。
- 界面验证清单见 [`../mechanisms/ui/ui-design-system.md`](../mechanisms/ui/ui-design-system.md)。
- 官网素材来源与说明见 [`../mechanisms/release/website-and-pages.md`](../mechanisms/release/website-and-pages.md) 与 `site/README.md`。
- 本规则优先于任何历史文档中“在模拟器验证/安装 debug 包”的描述；历史实测记录保留，但不再作为当前执行步骤。

> 更新时间：2026-12-28
