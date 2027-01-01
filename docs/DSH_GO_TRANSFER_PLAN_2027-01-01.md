# DSH Go 功能差异与 Eta2 移植计划（2027-01-01）

## 核对范围

核对 DSH Go 当前主分支 README、架构图和中文使用指南；指南标记版本为 2.3.3。这里按 Eta2 现有 Android Kotlin 实现评估可复用的产品思路，不把 DSH Go 的 Flutter、Node、DSH 服务端、远程中继或云端 Worker 当成可直接复制的库。

DSH Go 的核心定位是“一个宿主管理本机 DSH 引擎与多个远程 Agent 主机”；Eta2 的核心定位是“Android 上的原生 Agent、工具、Linux 环境与系统控制”。两者有相邻能力，但运行时和数据归属不同。

## 功能差异

| 能力 | DSH Go 当前实现 | Eta2 当前状态 | 适配度 | 建议与计划 |
| --- | --- | --- | ---: | --- |
| 本机 Linux 与 DSH 引擎 | Android 内置 Ubuntu、Node 和 DSH，提供启动、恢复、日志、索引救援；引擎随 App 版本更新 | 有 Debian/Alpine Linux、终端、Root/PRoot/chroot 和多套工具安装器；没有把 DSH 引擎作为 Agent 后端运行 | 7/10 | 保留 Eta2 自有 Runtime。先让 Linux 环境切换和 Workspace 对话记录更清楚；将 DSH 引擎视为独立后端项目，不把它塞进现有 Runtime。 |
| 远程主机 | SSH、DSHarness Remote 和已配对设备；对话、工作区和插件归各自主机 | Linux 工具可安装 OpenSSH client/server，但目前没有完整的远程 Agent Host、会话归属与主机切换层 | 8/10 | 中期增加 `本机 / SSH 主机` 后端接口、主机列表、凭据安全存储和连接健康状态。先只支持远程终端/文件，再评估远程 Agent 会话；禁止把本地路径误当远程路径。 |
| 多种 Coding Agent | DSH、Claude Code、Codex、Gemini CLI、OpenCode、Qwen Code、Goose、Pi、自定义 ACP Agent | Eta2 有多服务商模型、自己的 Agent Loop、Subagent 和 MCP，没有通用 ACP Host 层 | 8/10 | 作为独立适配层逐个接入 ACP；首期选一个可在现有 Linux 环境稳定运行的 CLI 做验证。保留 Eta2 原生 Agent 作为默认，不为列表数量增加空壳入口。 |
| Workspace 管理 | 多主机、多目录；搜索、置顶、分组、项目树、未分组对话、添加/移除工作区和 DeepSeek 导入 | 有项目/会话工作目录、会话文件区、导入来源文件区和 Workspace 页面；目录选择与展示偏“当前会话”，缺少持久的多根目录收藏、分组/置顶和统一切换器 | 9/10 | P1：统一 Workspace 目录登记表，加入显示名、环境/主机、置顶、分组与最近访问；只展示已登记路径，不全盘扫描。保留每个对话自己的文件区。 |
| Workspace 文件查看 | 文本、代码、Markdown、表格、图片、HTML/SVG、音频、视频与 ZIP；无法内置预览时可外部打开 | 有文本预览、导出、FileProvider 外部打开；没有统一的图片/媒体/压缩包内置查看器 | 9/10 | P1：先做图片与 PDF/Markdown，再做音视频和 ZIP 浏览。大型文件按需读取、显示体积与进度、可随时交给其他应用；当前任务先降低文件读取和外部打开耗时。 |
| 运行中插话与排队 | 支持 steering、消息队列和执行时间线 | 已支持当前轮安全边界插话、后续排队、停止/暂停分离和运行时间线 | 9/10 | 视为已覆盖。继续保留 Eta2 的单写会话与安全边界，不另造一套消息队列。 |
| 多 Agent 协作 | Agent Hive 可跨设备组队；分工任务板、独立思考、成员权限和统一待审批队列 | 有 Execute / Multi-Agent / Plan / Goal 模式，Subagent 复用主 Runtime；没有跨设备 Agent Hive | 6/10 | 目前维持两种协作方式：单 Agent 顺序执行与按需 Subagent。任务板是可选后续扩展；跨设备 Hive 需要远程 Host 和任务协议先稳定，不先复制 UI。 |
| MCP、插件和连接器 | 插件市场、原生插件面板、连接器和 MCP；可导入 Codex/Claude 配置 | 有 MCP 管理、Skills、REA/ARTEX 独立运行时与工具卡片；没有通用代码插件市场 | 8/10 | P2：先统一可审阅的插件清单、权限声明、版本与回滚，再考虑市场。MCP 连接器比任意插件脚本更适合先移植。 |
| 对话分享与回放 | 分享卡片、加密 Web 回放、从回放续聊；可分享链接、图片、文件或文本 | 有 Markdown/记录导出与分支会话；没有端到端加密的在线回放链接 | 6/10 | P3：先补本地导出与导入的一致性；只有有稳定托管和密钥生命周期设计后再做分享链接。 |
| 手机控制与后台 | Android Accessibility、Shizuku/ADB、悬浮条和安全动作限制 | 有 Accessibility、Root、虚拟显示、悬浮窗、后台保活和敏感动作授权 | 8/10 | 不迁移替代实现。Eta2 的后台虚拟显示优先规则与现有用户设置保持一致；参考 DSH Go 的可见状态和逐步恢复体验。 |
| 语音和交互卡片 | 语音听写/通话、插件交互卡片与 HTML mini-app | 有语音识别/合成、工具卡片、浏览器和生成媒体 | 7/10 | 保持按需集成。HTML mini-app 只能作为隔离、限权限的插件能力评估，不直接开放任意页面脚本。 |

## 实施顺序

| 阶段 | 工作 | 完成条件 |
| --- | --- | --- |
| 已进行 | 工作区首屏先列出普通目录，Root 重试放到后台；文件本地可读时绕过 Root shell；大块读取、预览/目录缓存；修复自动压缩触发与轮数重置；星图保留可追溯的原始记录来源并标出明确更正 | 不增加模型请求；未知模型窗口也会按保守估算触发；会话文件原有 Root 回退继续可用。 |
| P1 | Workspace 目录登记与切换器；每个对话仍保留独立文件区；工作区列表和预览采用有界缓存；补图片/PDF 等常用预览 | 切换项目不复制文件；路径和文件大小可见；缓存可失效；外部打开继续支持。 |
| P2 | 远程 Host 抽象，先 SSH 文件与终端，再决定是否托管远程 Agent；逐个试接 ACP Agent | 主机/会话/文件路径带明确来源；凭据不进入提示词或日志；失败时不回退到错误主机。 |
| P2 | MCP/插件清单与权限页 | 安装前显示来源、权限、版本和大小；升级失败可回滚；关闭后停止调用。 |
| P3 | 加密分享回放、跨设备 Agent Hive | 先完成密钥传递、到期/撤销、任务归属、审批队列和 Token 成本预算；不默认增加云端同步。 |

## 不移植的设计

- 不把 DSH Go 的整套 DSH/Node/Ubuntu 运行时打包进 Eta2 APK。Eta2 已把 REA、ARTEX 放在 GitHub 独立拉取，运行时仍按需安装。
- 不为了“功能齐全”预装所有开发依赖；Python、Node、SSH、APK 分析继续作为独立工具档案。
- 不照搬宠物、Tavern、Live2D、鲸屿等与 Eta2 Agent 主线无关的模块。
- 不默认启用远程记忆同步、在线嵌入或后台 Agent 调度；新增能力必须明确展示网络、Token、存储和电量开销。

## 来源

- [DSH Go 主仓库与版本说明](https://github.com/ccch1mneyyy/dsh-Go)
- [DSH Go 架构与代码地图](https://github.com/ccch1mneyyy/dsh-Go/blob/main/docs/architecture.md)
- [DSH Go 本机引擎与远程主机指南](https://github.com/ccch1mneyyy/dsh-Go/blob/main/docs/guide/zh/03-engine-hosts.md)
- [DSH Go Workspace 与文件预览指南](https://github.com/ccch1mneyyy/dsh-Go/blob/main/docs/guide/zh/17-workspaces.md)
- [DSH Go Agent 团队、插件和终端指南索引](https://github.com/ccch1mneyyy/dsh-Go/blob/main/docs/guide/README.md)
