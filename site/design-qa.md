# 官网设计验收

final result: passed

## 本轮范围（2026-12-28）

- 使用真实车机签名 release 1.5.0 截图，裁切至应用内容区域 `(88,80)–(1920,992)`（1832×912），去除系统顶栏、左侧车控栏、底部媒体栏与原始截图；设置区只保留不含模型地址/密钥的通用、语音分区截图。
- 页面重构为白底 + 墨蓝深色区 + 品牌蓝 `#0B57D0`，新增首屏叠图、四项场景切换、深色细节卡、能力列表、三步安装、开发者面板、FAQ 与下载面板。
- 增加滚动进度条、吸顶页头状态、IntersectionObserver 显现、轻量视差与指针倾斜；无 JS 时全部内容可见；`prefers-reduced-motion: reduce` 下关闭全部动画、过渡、视差与平滑滚动。

## 工程与交互检查

- `python -m unittest discover -s site/tests -v`：7 项通过。
- `python site/scripts/build.py`：成功（当前正式版本 `v1.2.0`）。
- `python site/scripts/check.py`：通过，本地引用、资源清单与部署产物边界断言通过。
- `node --check site/scripts/site.js`：语法通过。
- Chrome headless（Playwright）1440×900 与 390×844：
  - 页面 `scrollWidth == clientWidth`，无横向溢出；控制台 error / warning 为 0。
  - 首屏主图、夜间叠图、场景切换（含方向键与 `aria-selected`）、图片 `<dialog>` 打开/Escape 关闭/焦点归还、手机菜单开合均正常。
  - 滚动后 28/28 个 `[data-reveal]` 元素进入可见态；滚动进度与 `[data-parallax]` 变换随滚动更新；页头在滚动后出现投影。
  - `reduced_motion=reduce` 模拟：全部 `[data-reveal]` 直接可见、`animation-name: none`、`scroll-behavior: auto`、视差无内联变换。
  - JavaScript 禁用：`html` 无 `js` 类，28 个 `[data-reveal]` 均无隐藏（opacity 1）。
- 字体子集由 `index.html` 与 `scripts/site.js` 全部 Unicode 字符加 ASCII U+0020–007E 重新生成（WOFF2，保留可变字重）。
- 已删除旧 `terminal.png` / `panel.png` 与旧版模拟器截图引用；`site/dist` 仅包含部署所需静态文件，不含设计稿、测试、构建脚本、APK 或原始截图。
