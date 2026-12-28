# RikkaHub-DC 与原版 RikkaHub 对照

审阅日期：2026-12-28

## 对照版本与范围

- 原版基线：RikkaHub `3.4.1`，发布于 2026-12-21，tag commit `52656fa1`。
- 二改版本：RikkaHub-DC `DCv3.5.0-beta--3.4.1`，发布于 2026-12-28，tag commit `59b5d011`。
- GitHub compare 显示二改相对原版基线 ahead 21、behind 0。21 个提交里包含原作者在 3.4.1 之后的 18 个上游提交、2 个工作流删除提交，以及作者自己的群聊/界面整合提交。因此“二改独有”和“上游后来新增”分开列。

参考：

- [原版 3.4.1 发布说明](https://github.com/rikkahub/rikkahub/releases/tag/3.4.1)
- [RikkaHub-DC 发布说明](https://github.com/director4168/Rikkahub-DC/releases/tag/DCv3.5.0-beta--3.4.1)
- [两个 tag 的代码比较](https://github.com/rikkahub/rikkahub/compare/3.4.1...director4168:DCv3.5.0-beta--3.4.1)

## 原版已有的基础能力

RikkaHub 3.4.1 已经是多服务商 Android LLM 客户端：支持兼容 API、助手定制、Proot Workspace、Phone Use、图片/视频生成、MCP/Skills、Web 使用、搜索、文件记忆、AI 翻译、Markdown/LaTeX/Mermaid、二维码服务商配置导入导出和 SillyTavern 卡片导入。3.4.1 还补了网络兼容模式、自定义 S3 路径、Workspace 文件夹/批量导入、网页端置顶、数据库损坏保护、Android 10 悬浮窗修复及 Claude Code/Git Workspace 修复。

## 功能差异

| 范围 | 原版 RikkaHub 3.4.1 | RikkaHub-DC 新增或调整 | 对 Eta2 的意义 |
| --- | --- | --- | --- |
| 多 Agent 群聊 | 没有这套显式群聊编排 | 主 Agent、可选审查 Agent、多个子 Agent；主 Agent 先规划，审查 Agent 可审查计划，用户可确认/调整后并行派发；主 Agent 汇总并可要求返工 | 这是二改最大的新增。Eta2 已有并行子 Agent 执行引擎，但没有对应的“群聊配置＋任务计划＋任务板”产品流程 |
| 群聊任务板 | 无 | 任务可编辑、排序、跳过、追加、分配模型、启动；失败任务可重试，Agent 可暂停/恢复 | Eta2 有 Goal 检查点和 Subagent 续接，但没有显式任务列表与阶段状态管理 |
| 成员和提示词 | 助手/Agent 可定制 | 群成员可选助手或模型；主、子、审查角色有 8 组可编辑提示词，支持成员变量；群聊模板可保存和复用 | Eta2 的 Subagent 目前用一个全局子 Agent 模型/推理设置，缺少按组、按角色的模型和提示词配置 |
| 执行可见性 | 普通工具活动 | 子 Agent 活动卡片可折叠，显示阶段、状态、耗时、用量；群聊历史/搜索标出发言成员 | Eta2 已有 Subagent 时间线和检查面板，能看步骤、状态、工具调用和 Token；群成员身份、任务板和群聊历史标记仍可补 |
| 快捷控制 | 普通对话控制 | 增加 `/plan`、`/tasks`、`/retry`、`/pause`、`/resume` 等群聊命令 | Eta2 的普通聊天指令与 subagent `resume` 已有，但没有群聊任务上下文的命令集 |
| Workspace 文件补全 | Workspace 文件能力 | `@` 文件补全建立全局索引缓存，并在文件变化后失效 | Eta2 有 Workspace 浏览、导入、预览、导出、外部打开和文件/应用附件；输入栏目前没有 Workspace 文件的 `@` 自动补全 |
| 其它界面 | 原版关于页与反馈 | 二改调整关于/赞助页，增加作者联系和崩溃反馈；长标题可滚动 | 视觉和作者页价值低于群聊、任务管理、文件补全 |

已对照群聊数据模型、工具、提示词、任务管理页与历史整理实现：[GroupChat.kt](https://github.com/director4168/Rikkahub-DC/blob/DCv3.5.0-beta--3.4.1/app/src/main/java/com/re/rikkahub/DCarter/data/model/GroupChat.kt)、[GroupTools.kt](https://github.com/director4168/Rikkahub-DC/blob/DCv3.5.0-beta--3.4.1/app/src/main/java/com/re/rikkahub/DCarter/data/ai/tools/GroupTools.kt)、[GroupPrompts.kt](https://github.com/director4168/Rikkahub-DC/blob/DCv3.5.0-beta--3.4.1/app/src/main/java/com/re/rikkahub/DCarter/data/model/GroupPrompts.kt)、[GroupTasksPicker.kt](https://github.com/director4168/Rikkahub-DC/blob/DCv3.5.0-beta--3.4.1/app/src/main/java/com/re/rikkahub/DCarter/ui/components/ai/GroupTasksPicker.kt)、[GroupHistory.kt](https://github.com/director4168/Rikkahub-DC/blob/DCv3.5.0-beta--3.4.1/app/src/main/java/com/re/rikkahub/DCarter/data/ai/GroupHistory.kt)。

### 二改继承的上游更新

二改 tag 同时带入了原版 3.4.1 后的上游改进，不应全部算作二改独有：

- OpenRouter 对特定 admission-control `429` 按 `Retry-After` 做有限重试。
- Diff 超长行只截断显示，避免测量超出 Compose 限制。
- 增加 AnySearch；调整 DeepSeek 搜索默认项。
- MCP 显示服务器信息、OAuth 状态和工具分组；支持 MCP 服务端提供的 Skills。
- ChatGPT 登录和会话头处理调整。
- 增加记忆导入/导出。

Eta2 已有通用传输重试、MCP OAuth、Skills 和本地 MEMORY.md 图谱；适配这些更新前要核对当前代码的错误分类、协议和安全边界。特别是 429 只应按明确的上游 admission-control 信号重试，不能把所有限流都盲目重试。Eta2 的 MEMORY.md 有编辑、预览和图谱浏览，但没有单独的记忆导入/导出入口；可考虑通过 SAF 为 MEMORY.md 增加显式导入/导出。

## Eta2 已有的 Subagent 基础

Eta2 不是从零开始做多 Agent。当前代码已提供：

- `subagent` 工具允许主 Agent 将互不依赖的子任务并行派发；全局公平队列默认并发 4、上限 8，达到上限会排队。
- 每个子 Agent 有独立会话，可用 `resume` 接续；`fork` 可继承前文，`readonly` 有执行器级工具护栏。
- 可设置一个全局子 Agent 模型、推理强度和最大步数；每次运行会单独统计 Token、步骤、状态和耗时，并可在聊天时间线打开检查面板或停止单个子 Agent。
- Subagent Session 写入 Room，工具层限制嵌套派发，并将敏感全局工具保留给主 Agent。

相关代码：[AgentSubagentToolCatalog.kt](../app/src/main/kotlin/io/github/mangi/eta/agent/subagent/AgentSubagentToolCatalog.kt)、[SubagentExecutor.kt](../app/src/main/kotlin/io/github/mangi/eta/agent/subagent/SubagentExecutor.kt)、[SubagentSettings.kt](../app/src/main/kotlin/io/github/mangi/eta/data/model/SubagentSettings.kt)、[SubagentActivitySheet.kt](../app/src/main/kotlin/io/github/mangi/eta/ui/components/chat/SubagentActivitySheet.kt)。

所以 DC 的主要价值是把这个执行原语包装成可配置、可审阅的团队工作流：成员角色、计划、待办队列、用户可见状态和返工。Eta2 当前的 Plan 模式是只读研究，Goal 模式是会话目标持久化；它们都不等同于这个团队任务编排。

## RikkaHub-DC 历史导入

RikkaHub-DC 将应用包名改为 `com.re.rikkahub.DCarter`，并使用独立签名；它是单独安装的二改应用，不能原位覆盖官方 RikkaHub。它仍使用数据库名 `rikka_hub`，与 Eta2 当前的 RikkaHub 数据库识别名一致。Eta2 的扫描也会对数据库表结构做识别，因此标准数据库名的 DC 安装有机会直接被识别。

Eta2 当前 `readRikkahubMessages()` 只把 UIMessage 的 `role` 和文本 parts 读入会话；DC 群聊另存 `Conversation.group`，消息含 `agentId`/`agentName`。这些群成员元数据当前没有进入 Eta2 的历史记录视图，群聊转入后可能只看到普通 assistant 消息。建议先给来源标签和消息作者补充只读字段映射，再做一次有 Root 的真实数据库导入验证；历史工具调用继续作为惰性文本，不能重放。

## 建议优先级

1. **先把 Eta2 现有 Subagent 做成可选的群聊工作流。** 复用现有执行、Room 持久化、并发限制、只读护栏和时间线；新增可保存的成员配置、短角色提示词、任务计划/状态板、失败重试和结果审阅。群聊创建时可以选每名成员使用的助手或模型。
2. **尊重 Eta2 的授权契约。** 审查 Agent 可以评估计划和结果，不能替用户批准系统操作。`authorize_all` 下，任务范围明确的普通工作可以在计划形成后自动分派；保留用户可见的暂停/修改入口，系统底层操作继续由现有保护层拦截。
3. **为并行写入加文件隔离。** 独立调研可直接并行；多个 Agent 改同一 Workspace 时使用分支/独立工作区或由主 Agent 串行合并，避免覆盖彼此结果。默认并行度建议先设 2，用户可在设置中提高；显示每个 Agent 和整轮的 Token 费用。
4. **补 Workspace `@` 文件补全。** 复用 WorkspaceFileStore 的受限根目录和 revision；按当前会话/项目索引文件名，采用缓存和变化失效，不在每次按键时扫描，也不把文件正文预先注入模型。
5. **改善 DC 群聊历史导入。** 保留 `agentName`/角色标签，继续走 Eta 原生聊天和续聊流程；只导入文本和来源元数据，不恢复为可执行工具调用。
6. **再审上游单点稳定性修复。** 优先评估特定 429 识别、Diff 超长行、记忆 SAF 导入/导出和 AnySearch。MCP OAuth 已在 Eta2 实现；MCP 服务信息/服务器 Skills 需按现有模型核对后再判断缺口。

## 风险与采用边界

- 群聊会增加模型请求和上下文成本：计划、审查、N 个子任务、返工和总结都可能各自调用模型。适合任务可拆解且可并行时启用，简单问答仍走普通 Agent。
- DC 的提示词允许审查 Agent 审批子 Agent 的工具调用。Eta2 应把审查 Agent 用作计划/结果审查者，继续由 Eta2 Runtime 统一执行授权规则。
- DC 的崩溃反馈把完整日志和设备信息发邮件。若 Eta2 增加反馈入口，应采用用户主动触发、可预览/脱敏后分享，不自动发送。
- RikkaHub 与 RikkaHub-DC 都是 AGPL-3.0。这里只借鉴功能和流程；若未来移植源码，需保留版权/许可证并单独审查依赖与 Android 包名/签名兼容。
