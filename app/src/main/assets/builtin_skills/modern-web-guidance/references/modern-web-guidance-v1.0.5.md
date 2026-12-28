# Modern Web Guidance v1.0.5 审阅笔记

来源：GoogleChrome/modern-web-guidance，v1.0.5（Apache-2.0）。此处是 Eta2 的中文摘要与工作流改写，不复制完整指南目录。仓库提供 284 个现代 Web 特性用例，并通过 search → retrieve 按任务加载内容。

## v1.0.5 的重点

- 新增 `rating`：语义化评分表单、键盘操作和视觉评分快照。
- 新增 `element-shape`：用 CSS clip/mask/圆角等构造形状，避免为纯视觉增加多余 DOM。
- 更新流式 HTML 安全消毒、第三方 iframe 创建、拖拽尺寸、隐藏内容搜索顺序和异步 WebMCP 工具等待。
- 更新客户端加密、数字签名、Passkey 与 TLS 的后量子迁移建议。此类内容必须核对具体浏览器/后端库支持，不因为“更新”而盲目替换稳定协议。

## CLI 精确检索

上游 CLI 需要 Node.js 22+。v1.0.5 Skill 用 `--skill-version 2026_12_03-43a3eefc` 固定指南快照。以下命令同时固定 npm 包版本，避免 `latest` 静默漂移。只有当前 Web 任务确实需要版本敏感的 API 时才运行；先查已有命令和缓存，避免每轮都重复下载：

```sh
modern-web-guidance search "keyboard accessible rating"
modern-web-guidance retrieve "<search-result-id>"
```

如果 CLI 未安装但任务需要它，可在 Node.js 22+ 且网络可用时运行固定版本命令：

```sh
npx -y modern-web-guidance@1.0.5 search "keyboard accessible rating" --skill-version 2026_12_03-43a3eefc
npx -y modern-web-guidance@1.0.5 retrieve "<search-result-id>"
```

查询只描述一个用户可见模式，使用具体 HTML/CSS/UI 名词。结果命中后直接 retrieve；空结果时只改写一次查询，再决定是否放弃。不要先 list 全库，也不要把项目代码、私有路径或用户数据放进检索词。

## 使用边界

- 上游 `legacy-scan` 适合用户要求的宽泛旧式 Web API 盘点；不是单个 UI 修复的前置步骤。它只覆盖有静态规则的部分指南。
- 浏览器基线不是所有国产 WebView/嵌入式容器的支持保证。要根据目标浏览器、Android System WebView 版本和项目兼容目标核实，并保留必要回退。
- 在 DOM 注入 HTML 时优先用安全 DOM API；选 Sanitizer API 或 DOMPurify 时须核实运行环境支持和 Trusted Types 策略。
- Modern Web Guidance 提供决策参考，不替代现有框架约定、设计系统、测试或产品要求。

## 参考

- Release v1.0.5: https://github.com/GoogleChrome/modern-web-guidance/releases/tag/v1.0.5
- Skill source: https://github.com/GoogleChrome/modern-web-guidance/blob/v1.0.5/skills/modern-web-guidance/SKILL.md
