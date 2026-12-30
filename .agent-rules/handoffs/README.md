# 会话交接摘要目录

本目录存放跨会话接力用的短交接摘要，记录"当前做到哪里、未提交什么、下一步怎么接"。

使用规则：

- 新会话如果是继续上一轮开发、修复、提交或评审，建议先读取本目录最新的交接摘要。
- 交接摘要只写当前接力需要的信息，不复制 `rules/`、`mechanisms/`、`dev-plans/` 中已有的完整内容。
- 文件命名建议：`YYYY-MM-DD-主题-handoff.md`；多 Agent 协作时追加 Agent 后缀，例如 `YYYY-MM-DD-主题-handoff-claude.md`。
- 交接摘要不是长期机制文档；当内容变成稳定机制，应迁移或沉淀到 `mechanisms/`。
- 当内容变成必须长期遵守的规则，应迁移或沉淀到 `rules/`。

## 当前在册

- [2026-12-30-android9-handoff-codex.md](./2026-12-30-android9-handoff-codex.md) — v1.8.0 已支持 Android 9 安装，签名与更新清单已核对，实车待验

- [2026-12-29-auto-update-handoff-codex.md](./2026-12-29-auto-update-handoff-codex.md) — v1.7.1 自动检查更新已发布，已核验签名和公开清单，待实车复验

- [2026-12-29-vehicle-adaptation-handoff-codex.md](./2026-12-29-vehicle-adaptation-handoff-codex.md) — v1.7.0 车辆适配已发布，离车验证完成，待复核真车读取及配置启用

- [2026-12-29-vehicle-status-handoff-codex.md](./2026-12-29-vehicle-status-handoff-codex.md) — 五菱星光车况读取与 v1.6.0 集成，已核对驻车读数，待验证动态状态、实际油量和跨应用确认

- [2026-11-14-browser-open-handoff.md](./2026-11-14-browser-open-handoff.md) — `browser_open` 落地（Phase 4）：Agent 可自己开新页，模拟器端到端已实测，缺真机复测
- [2026-12-19-车机走查问题记录.md](./2026-12-19-车机走查问题记录.md) — 真机 debug 版走查的 5 个问题：浏览器页异常、终端页移除、面板首页合并、图标 logo、截图保存位置
- [2026-12-28-browser-refactor-handoff.md](./2026-12-28-browser-refactor-handoff.md) — 浏览器全量重构（`01e1ffd`，已推送 `origin/main`）：多标签人机协同、必应中国默认、放行 HTTP/局域网，待复跑全量构建、真车验收与机制文档同步
- [2026-12-28-ui-refactor-handoff.md](./2026-12-28-ui-refactor-handoff.md) — 全域 UI 现代化重构 + release 1.5.0 (10500) 真车覆盖安装与走查；单测 482/483、仪器测试待补跑；本轮改动已整理提交
- [2026-12-28-site-refactor-handoff.md](./2026-12-28-site-refactor-handoff.md) — 官网以真车 release 截图重构，新增滚动显现/视差/reduced-motion/无 JS 保障；7 项站点单测与 Chrome 390/1440 验收通过
