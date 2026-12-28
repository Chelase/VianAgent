---
name: "VianAgent Website"
description: "白底与墨蓝深色交叠的开源车机 Agent 官网，以真车 release 截图展示四导航工作台。"
colors:
  blue: "#0b57d0"
  blue-hover: "#0847ad"
  blue-soft: "#edf4ff"
  ink: "#191c22"
  muted: "#626b7a"
  line: "#dde3ed"
  pale: "#f4f6fa"
  white: "#fff"
  night: "#0a1328"
  night-line: "rgba(255,255,255,.12)"
  night-muted: "#a9b6cd"
typography:
  display:
    fontFamily: '"Vian Sans", "Noto Sans SC", sans-serif'
    fontSize: "clamp(48px, 5.6vw, 84px)"
    fontWeight: 800
    lineHeight: 1.08
    letterSpacing: "-.045em"
  headline:
    fontFamily: '"Vian Sans", "Noto Sans SC", sans-serif'
    fontSize: "clamp(32px, 4.2vw, 56px)"
    fontWeight: 800
    lineHeight: 1.18
    letterSpacing: "-.04em"
  body:
    fontFamily: '"Vian Sans", "Noto Sans SC", sans-serif'
    fontSize: "16px"
    fontWeight: 400
    lineHeight: 1.75
spacing:
  container: "min(1280px, calc(100% - 128px))"
  section: "112px"
  card: "32px"
rounded:
  screenshot: "18px"
  card: "20px"
  panel: "32px"
  control: "999px"
  chip: "999px"
motion:
  ease: "cubic-bezier(.22,1,.36,1)"
  reveal: "opacity + translateY(26px), 0.8s"
  stagger: "90ms"
  parallax: "±220px max, scroll-linked"
  reduced-motion: "all animations/transitions/parallax disabled"
components:
  button-primary: "blue fill, white text, 999px radius, 54px min height"
  button-ghost: "white translucent fill, 1px line, 999px radius"
  header: "sticky, translucent white with backdrop blur, hairline on scroll"
  screen-frame: "white surface, 34px chrome bar, 18px radius, soft large shadow"
---

# VianAgent 网站设计规范

## 方向

面向车机用户的开发者产品落地页。白底保持高端与克制，深色墨蓝区段承载夜间主题与开源信息，品牌蓝只用于标题强调、链接、图标和主按钮。用真实车机 release 截图说话，不用 CSS 重画面板，不编造车辆数据、用户评价或下载量。

## 色彩与层次

- 日间区段：`#FFFFFF` 基底、`#F4F6FA` 浅底区、`#EDF4FF` 图标底，正文 `#191C22`，次要文字 `#626B7A`，细线 `#DDE3ED`。
- 深色区段：`#0A1328` 墨蓝底叠加低饱和蓝色径向光晕，文字 `#FFFFFF`，次要文字 `#A9B6CD`，分隔线 `rgba(255,255,255,.12)`。
- 层次来自留白、字号对比、细线、柔和投影与明暗区段交替，不叠加多余装饰。截图外层保留轻量窗口 chrome，与 App 界面本身的卡片区分开。

## 版式与网格

- 内容容器最大 1280px，桌面两侧留白 64px，平板与手机逐级收窄到 24px / 18px。
- 首屏左右双栏：左侧标题、说明、双 CTA 与兼容信息；右侧主截图 + 夜间主题叠图 + 两枚浮动标签。
- 体验区采用粘性左栏场景选择 + 右侧大图；细节区为深色大卡 + 两张并排小卡；能力区为六行开放列表；安装区为说明 + 三步卡片；开发者与下载为整块深色 / 品牌蓝面板。
- 所有区块保持单一左对齐基线；H1 每页仅一个，标题层级 H1 → H2 → H3。

## 组件

- **按钮**：Primary 品牌蓝底白字，Ghost 白底细线，Light 白底墨字（用于深色区）；圆角 999px，悬停轻微上浮并加深颜色。
- **页头**：粘吸顶、半透明白底 + 模糊；滚动后出现细边线与投影。960px 以下折叠为菜单按钮与下拉面板，Escape / 点击链接关闭。
- **场景标签**：四项（首页 / 对话 / 浏览器 / 设置），左侧序号 + 名称 + 说明；选中项白底卡片并右移 4px，方向键循环、Home/End 跳转、roving tabindex。
- **截图按钮**：图片原比例显示，悬停或键盘聚焦显示“查看大图”；点击打开原生 `<dialog>`，支持关闭按钮、Escape、点击遮罩关闭并归还焦点。
- **FAQ**：原生 `details/summary`，展开时箭头旋转。
- **能力列表 / 安装步骤**：开放网格 + 细分隔线，不使用千篇一律的卡片墙。

## 动效与无障碍

- 首屏文案与主视觉在 `prefers-reduced-motion: no-preference` 下淡入上移。
- 下方 `[data-reveal]` 元素由 IntersectionObserver 在进入视口时显现，`--i` 控制 90ms 递进；无 JS 或减少动态效果时全部直接可见。
- 顶部 2px 滚动进度条；`[data-parallax]` 在滚动时做轻量位移（最大 ±220px）；首屏主图在精细指针设备上随指针轻微倾斜（±4°）。
- `prefers-reduced-motion: reduce` 时禁用平滑滚动、所有动画 / 过渡 / 视差，并强制显示所有内容。
- 焦点轮廓使用品牌蓝 3px、偏移 4px；所有外链新窗口带 `rel="noopener"`；图片含准确 alt 与 1832×912 尺寸。

## 素材真实性

- 全部截图来自真实车机、签名 release 1.5.0，裁切至应用内容区域 `(88,80)–(1920,992)`，去掉系统顶栏、左侧车控栏、底部媒体栏与原始文件。
- 设置区只使用「通用」「语音」分区截图，不包含真实 Base URL、模型名或 API Key。
- 图标来自 Tabler Icons（MIT），字体为 Noto Sans SC 子集（OFL-1.1）。版本与 APK 地址由构建从 `data/release.json` 注入；不添加在线 API Key 输入。
- 主路径为 **官网 → 官方 GitHub Release APK → 设备允许的安装方式**。

## Do / Don't

- **Do** 保持白底 + 墨蓝深色交替、真实截图与充足留白；新增文案同步重做字体子集。
- **Do** 在 390×844 与 1440×900 下核对无横向溢出、无控制台错误、滚动显现与 reduced-motion 生效。
- **Don't** 把真实模型配置、密钥、内网 IP、本机路径或系统栏信息带进截图与仓库。
- **Don't** 压扁 16:9 截图，或用虚构数据、车型兼容承诺填充页面。
