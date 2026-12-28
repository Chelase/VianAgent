# VianAgent 官网

中文静态落地页，部署到 <https://chelase.github.io/VianAgent/>。源代码与 Android 工程隔离，无 npm 依赖、后端或在线 Agent。

## 本地开发

需要 Python 3.13+，在仓库根目录运行：

```bash
python -m unittest discover -s site/tests -v
python site/scripts/build.py
python site/scripts/check.py
python -m http.server 4173 --directory site/dist
```

打开 <http://localhost:4173/>。编辑 `index.html`、`styles/site.css` 或 `scripts/site.js` 后重新构建并刷新。`dist/` 不提交。构建通过相对资源路径兼容 Pages 项目子路径；`SITE_URL` 可覆盖 canonical、分享图片和 sitemap 的 HTTPS 地址。

## 版本与部署

- 本地和 PR 使用 `data/release.json` 中已验证的正式版本。
- v1.4.0 的附件沿用历史文件名，下载按钮会标明「下载旧版」。此后正式版需要匹配 `VianAgent-<版本>.apk`，校验通过后按钮自动切换为「下载 Vian」。页面展示的真车截图来自更名前的测试版本。
- main 部署时，工作流读取本仓库最新正式 Release，校验 tag、官方 APK 地址、大小和 SHA-256 后再构建；错误会停止部署。
- `.github/workflows/pages.yml` 处理网站 PR 检查、main 发布、手动部署，以及 `Release` 成功后的版本刷新。
- APK 保留在 GitHub Releases。网页不直接调用 GitHub API，不包含凭据、遥测或 API Key 输入。
- 仅 `dist/` 上传 Pages；设计稿、QA、测试及 Python 构建工具不进入部署产物。

## 设计与资源

[网站设计规范](design/DESIGN.md)记录当前 token 与组件，[验收记录](design-qa.md)保留本轮视觉与交互核对。

当前页面采用高端简洁的白底 + 墨蓝深色区，品牌蓝 `#0B57D0`、正文 `#191C22`、次要文字 `#626B7A`、浅底 `#F4F6FA`。首屏以真车首页为主视觉，叠放夜间主题小图；页面包含滚动显现、滚动进度、轻量视差与悬停微动效，并在 `prefers-reduced-motion: reduce` 下全部关闭。无 JavaScript 时所有内容保持可见。

| 资源 | 来源及许可 |
|---|---|
| `assets/brand.svg` | 已确认的项目图标，来自 `artwork/vian-icon.svg` |
| `screens/home.png` | 真实车机截图的 VianAgent 应用区域（裁去系统顶栏、左侧车控栏与底部媒体栏） |
| `screens/chat.png` | 同上，真实车机对话页 |
| `screens/browser.png` | 同上，真实车机浏览器页 |
| `screens/settings.png` | 同上，真实车机设置「通用」分区（不含模型地址或密钥） |
| `screens/dark.png` | 同上，真实车机夜间主题设置页（不含模型地址或密钥） |
| `screens/voice.png` | 同上，真实车机设置「语音」分区 |
| `screens/engineer.png` | 同上，真实车机工程师模式只读诊断页 |
| `assets/icons/` | Tabler Icons，MIT；保留 `assets/licenses/tabler-MIT.txt` |
| `assets/fonts/vian-sans-sc.woff2` | Noto Sans SC 可变字体的页面字符子集，OFL-1.1；保留 `assets/licenses/noto-sans-sc-OFL.txt` |

固定上游版本与来源记录在 `assets/sources.json`。所有截图均为真实车机 release 构建实拍，已裁切到应用内容区域并舍弃原始截图；不得把截图中的具体模型配置、网络或设备状态写成通用承诺。

字体仅在新增字符时重新生成。下载 `assets/sources.json` 固定版本的 `NotoSansSC[wght].ttf`，安装 `fonttools[woff]`，使用 fontTools subset，以 `index.html` 与 `scripts/site.js` 的全部 Unicode 字符加 ASCII U+0020–007E 为字符集，输出 WOFF2，保留可变字重和 OpenType 布局。新字符必须加入子集，避免字体回退。

原生 App 的视觉规范仍以项目 `.agent-rules/` 中现有文档为准，本目录仅维护网站。
