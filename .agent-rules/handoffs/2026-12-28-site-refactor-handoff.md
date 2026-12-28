# 2026-12-28 官网真车截图重构交接

## 本轮完成

- 官网从旧版模拟器截图/固定白底页面重构为高端简洁样式：白底 + 墨蓝深色区 + 品牌蓝 `#0B57D0`。
- 素材全部替换为真实车机签名 release 1.5.0 的应用区域裁切图（原始 1920×1080 裁为 `(88,80)–(1920,992)`，1832×912）：
  - 首页、对话、浏览器、设置通用、夜间主题、语音设置、工程师模式。
  - 设置区仅保留不含模型地址/密钥的通用与语音分区；原图与未脱敏截图不入库。
  - 删除旧 `terminal.png`、`panel.png` 及所有旧模拟器截图引用。
- `site/index.html`、`site/styles/site.css`、`site/scripts/site.js` 重写：吸顶导航、首屏叠图、四场景切换、深色细节卡、能力列表、三步安装、开发者面板、FAQ、下载面板与图片 dialog。
- 动效：滚动进度条、`[data-reveal]` 滚动显现、`[data-parallax]` 轻量视差、首屏指针倾斜与悬浮动效；无 JS 内容可见，`prefers-reduced-motion` 全部关闭。
- 字体子集按 `index.html` + `scripts/site.js` 重新生成；`site/README.md`、`site/design/DESIGN.md`、`site/design-qa.md`、`site/assets/sources.json` 同步更新；根 `README.md` 界面预览与构建/测试说明对齐真机规则；`CHANGELOG.md` 补记 UI 重构、真机规则与官网重构。
- 任务 1 与任务 2 已分别提交并推送：`66fb79a feat(ui): 重构全域界面为现代四导航设计`、`8e69b00 docs(rules): 禁止模拟器调试并统一只用真机验证`；官网重构为本轮第三个提交。

## 验证结果

- `python -m unittest discover -s site/tests -v`：7 项通过。
- `python site/scripts/build.py`：成功（当前正式版本仍为 `data/release.json` 的 v1.2.0，本轮不发布新 Release）。
- `python site/scripts/check.py`：PASS 51 处本地引用；临时移走 `home.png` 时检查失败，恢复后再次 PASS。
- `node --check site/scripts/site.js`：通过。
- Chrome headless（1440×900、390×844）：
  - 横向溢出为 0，控制台 error / warning 为 0。
  - 28/28 个 `[data-reveal]` 滚动后可见；场景标签、键盘方向键、图片 dialog 打开/Escape/焦点归还、移动端菜单开合均通过。
  - `reduced_motion=reduce`：内容直接可见、动画为 none、平滑滚动关闭、无视差内联变换。
  - 禁用 JavaScript：`html` 无 `js` 类，28 个元素隐藏数为 0，390px 无横向溢出。
- 字体子集 547 字符、923 字形、167 KB（WOFF2），所有字符均在 cmap 中。
- 模拟器临时目录 `aos-20261228-ui-32600` 已删除（释放约 2,694 MB），根目录 `.emulator*.log`/`emu-out.log`/`http-server.log` 已清理，无 emulator/qemu 进程。

## 遗留

- 真车仍处于离线状态：下次连接车机后需在 Settings → General → 点第二段「中文」恢复中文界面，并删除 `/data/local/tmp/aos-agent-release.apk`。
- 仪器测试 `connectedDebugAndroidTest` 仍待有可用真实测试设备时补跑；按 `device-debugging.md` 不再用模拟器补跑。
- 正式版仍为 v1.2.0；1.5.0 尚未打 tag/发布 Release。
