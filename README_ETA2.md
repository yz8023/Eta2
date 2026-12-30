# Eta2

Eta2 是 [Mangi-11/Eta](https://github.com/Mangi-11/Eta) 的增强分支，包名为 `io.github.mangi.eta2`，可与原版 Eta 同时安装。

当前发布版本：[`v4.1.33-eta2`](https://github.com/yz8023/Eta2/releases/tag/v4.1.33-eta2)

## 主要改动

- **“授权全部”真正控制任务决策**：任务范围内的常规读取、修改、构建、安装/替换、调试和设备操作直接执行；常规技术路线由 Agent 自行选择。只在系统底层文件/分区/引导/固件变更及整机电源、重置、清除数据等保护动作前停下确认。
- **后台应用操作保护前台**：应用、URI 和时钟 Intent 使用后台虚拟屏与独立任务；虚拟屏或 Root/LSPosed 后端不可用时明确失败，不偷偷切到主屏。
- **历史记录按 Eta 原生方式续聊**：扫描仍仅读取索引；点击外部记录后才读取正文，去重导入并进入 Eta 聊天页。侧栏可在平铺与整理视图间切换，按标题、项目和来源元数据折叠分组。
- **会话工作区文件**：Workspace 可切换到当前对话、项目、Root/CHROOT、公用工作区，以及来源应用记录的外部会话目录。外部文件留在原位置；Root 浏览使用系统挂载命名空间，权限缺失会显示原因而非空目录。
- **Linux 环境可切换**：导入前显示来源 rootfs 大小，保留 Eta 当前环境，可在 Eta 环境和导入环境之间切换。
- **修复聊天常用控制**：Token 统计整行可点切换精确值/K/M；聊天中的 Skills 多选状态完整传到输入栏，只标记本轮调用、不改草稿，空列表时仍可跳转 Skills 管理。
- **输入栏操作布局**：主行保留加号、执行模式、统计、麦克风和发送；授权、云图、Skills 与推理强度从加号菜单的“对话选项”进入。按钮触控区统一至少 44dp，授权状态使用中性灰和低饱和绿色区分。
- **MCP 工具暴露方式**：MCP 设置页新增「直接暴露 / 仅搜索 / 自动（默认）」三种模式。自动模式下工具不超过 16 个时直接暴露，超过后只向模型暴露 `mcp_search_tools` 与 `mcp_call_tool`，先检索准确名称与 Schema 再调用，避免大型 MCP 目录被 64 个工具上限截断。
- **REA 逆向分析（独立运行时包）**：REA 6.10.1（MIT，压缩约 20 MB）不再放进 Eta2 APK；在 MCP 设置的「REA 运行时」卡片点「安装 / 更新」后，Eta2 从自己的 GitHub Release 拉取、校验 SHA-256 并安装到当前 Linux 环境的 `/opt/eta-rea`。只有首次安装或运行时有更新时下载，不会随每个 APK 重复消耗流量。REA 通过 stdio MCP 提供 `rea_search_tools` / `rea_call_tool`，覆盖 APK、DEX、ELF、JavaScript 与 Web 静态分析；Android 分析工具按需下载 JADX 0.7.1 并自动配置 `JAVA_HOME`。REA 只做静态分析，不会运行目标应用。
- **ARTEX 本机平台（独立运行时包）**：ARTEX 0.3.15 Linux ARM64 服务端与嵌入式 Web UI 从 Eta2 GitHub Release 单独下载，MCP 设置页可安装、更新、启动、停止和打开面板。首次准备会在 Debian 或 Alpine Linux 环境安装 PostgreSQL 和基础安全工具；ARTEX 数据库与配置保存在 Linux 环境内，更新运行包不会清除数据。面板和流量代理只监听 `127.0.0.1`；在 ARTEX 页面自行配置 LLM 和授权测试范围。ARTEX 是独立 Web 平台，不会伪装成聊天 MCP 工具；对应 AGPL-3.0 源码随运行时 Release 发布。
- **Root/chroot 兼容**：Root 环境的 rootfs 由 root 解压，App 无权直接写入；REA 与 JADX 会先在 App 缓存中解压，再通过 su 复制到 `/opt/eta-rea`，PRoot 环境仍直接写入。
- **Node 版本升级**：REA 6.10.1 要求 Node `^22.23.4 || ^24.22.1 || >=26.12.1`；Eta2 当前管理版本为 24.22.1，Debian 与 Alpine 都会自动安装并检查兼容性（Alpine 使用 musl 构建），REA 启动时优先使用该版本。
- **中转站客户端身份**：服务商设置中新增「客户端身份」预设，覆盖 Codex Desktop/TUI/VSCode/CLI、OpenCode、DeepSeek Harness、ZCode、pi、omp、Cursor、Cline、Roo Code、Kilo Code、Trae、GitHub Copilot、Grok CLI。选择后自动配置对应的 User-Agent、身份请求头与线协议（Responses / Chat Completions），并按会话生成 `session_id`、`x-opencode-session` 等动态请求头；适用于只允许特定编程客户端的中转站（例如 `api.keyruo.com`）。
- **客户端身份与额外请求头**：身份选项一次性显示，不再折叠。选择身份会自动设置协议、User-Agent、身份请求头与会话头；「额外请求头」通常留空，只填服务商明确要求的其它字段。身份管理的请求头不会在编辑器中重复出现；若单个模型覆盖接口类型，则以模型设置优先。
- **Keyruo 等严格中转站**：Keyruo 从 2026-12-14 起只放行「最新官方 Codex 客户端」，`codex_cli_rs/0.150.x` 会返回 `403 client_not_allowed`。Eta2 的 Codex 身份使用 `0.178.0` 基线，并在后台向 npm registry 协商最新版本；「Codex CLI 兼容（旧版单请求头）」保存时仍只保留 `originator: codex_cli_rs`，请求时自动补齐最新版 User-Agent 与 `session_id`。
- **剪贴板配置导入/导出**：数据备份页新增「复制服务商配置」和「粘贴导入服务商配置」，配置以 `ETA2CFG1.` 开头的字符串传输，包含服务商、模型与 API Key。
- **原版 Eta 数据同步（Root）**：首次启动检测到 Root 时自动读取原版 Eta 的数据库并导入服务商/模型；没有 Root 时直接使用 Eta2 自己的配置。也可以在数据备份页手动触发「从原版 Eta 同步（Root）」。
- **按对话轮数自动压缩**：全局可配置任意轮数（默认 100，0 表示关闭），也可以在服务商设置中单独配置（优先于全局）；按 token 使用量压缩仍然保留，两者取先触发者。
- **原版 Eta 对话同步**：有 Root 时可从原版 Eta 导入对话列表、消息和上下文快照，同步后自动刷新界面。
- **跨应用历史与 Linux 环境导入**：历史记录来源支持 AiCode、AiVerse、Rikkahub 的数据库；Linux 环境导入支持 `files/rootfs`、`files/rootfs_*`、`files/runtime/rootfs` 等常见 rootfs 位置，并自动识别 Alpine/Debian。
- **对话 ID 续聊**：历史对话长按菜单可「复制对话 ID」；在任意对话输入 `@<对话ID>` 可直接打开该对话，`@<对话ID> 你的消息` 会留在当前对话，由 `conversation_history` 工具按分页读取被引用对话，避免整段历史占用上下文。
- **新建续聊**：历史对话长按「新建续聊」，会立即创建一条新对话（标题为「续聊：原对话」）并自动发送「@对话ID 请读取该对话并继续上次的任务」，由 `conversation_history` 读取旧会话后继续执行，省去复制 ID、新建对话、粘贴 ID、手动发送的全部步骤。
- **续聊中断恢复**：引用对话时会在本轮自动跟完必要历史分页；长按继续遇到失败或中断会利用已保存的工具结果从断点继续，完整结束的轮次仍重新发送上一条用户消息。
- **协作方式可切换**：除执行、只读计划和持续目标外，新增“多 Agent / 任务板”两种方式。多 Agent 复用 Subagent 处理独立步骤；任务板由单 Agent 在当前对话更新短清单，不额外启用审查/返工链路。模式按会话保存，与操作授权分开。
- **知识星图**：本对话云图采用分类星点布局，重点节点标签随缩放出现；节点位置避碰，未聚焦关系有数量上限，仍显示真实证据与关系来源。
- **记忆读写自动联动**：记忆开关负责开放 `memory_get` / `memory_write`，旧版本残留的关闭状态会自动修复。模型可按要求读取相关偏好，并在用户明确要求或稳定偏好反复出现时写入；不存凭据或一次性请求。
- **Skill 导出和编辑**：Skills 三点菜单可导出完整 Skill ZIP，或查看/编辑 `SKILL.md`。保存会校验稳定 ID 和 frontmatter；编辑内置 Skill 后会保留本地覆盖版本。
- **历史 AI 整理**：长按历史“整理”切换项，可让当前模型批量重命名并分组本机对话。只发有界的首轮/近期样本；续聊会带入本机原对话主题；结果逐批保存，可取消。
- **Claude / ARTEX 错误说明**：Claude 的 `client_not_allowed` 若明确要求官方 Claude Code，会显示这是服务商客户端白名单；不会假冒官方身份。ARTEX 检查版本在 GitHub API 403/限流时改用公开 Releases Atom 源，并继续校验版本清单与下载摘要。
- **内置 Skills 资料更新**：增至 54 个，加入 MT 管理器/Smali 授权分析与自有 Demo 截图/屏幕翻译测试；只采纳用户上传教程中的安全、可复用知识，并将旧 API 示例迁移为 Eta2 API 102 + DexKit 2.3.1 规范。
- **会话批量导出**：历史多选后可将所选对话分别导出成 Markdown，并打成 ZIP 保存到用户选择的位置。
- **本地知识云图**：记忆页按 MEMORY.md 标题显示节点和层级关系，使用 `[[主题]]` 表示明确引用并保留来源行号。聊天中可选多条云图记忆，仅供下一次发送参考；图谱构建和浏览不发模型请求，也不扫描会话正文。
- **Skills 自动与手动调用**：启用 Skill 的描述会随请求作为轻量索引提供给模型；系统提示模型在匹配时调用 `skills_read` 读取最相关的 1–2 项。聊天栏手动多选会写入本轮系统指令，要求读取所有标记项，不写进草稿。正文和 references 按需加载；自动匹配由模型决定，工具轨迹能确认是否真的读取。新增现代 Web 与 Android Rust/JNI/UniFFI Skills。
- **结构化用户选择**：需要批准或补充关键范围时，Eta 显示允许、拒绝、修改范围等可点选选项，选择后回到当前运行继续；超时按未授权处理。
- **上游断流恢复**：HTTP/2 SSE 上游流错误进入有限次数自动重试，失败尝试的半截回复会丢弃，避免重试时重复显示。
- **Android Root 挂载命名空间**：`terminal` 单次执行可选择 `mount_namespace="init"` 访问 PID 1 全局挂载视图，适用于 Eta App 的 Root 命名空间看不到的系统应用路径。
- **熄屏保活**：设置中新增「熄屏保活」开关（默认开启）。对话运行期间持有部分唤醒锁，降低熄屏后任务被系统中断的概率；任务结束或服务销毁时自动释放。
- **从其他 AI 应用导入 Skills**：Skills 页面会自动扫描已安装应用中的 `SKILL.md`（需 Root 读取 `/data/data/*/files`），支持 AiCode、AiVerse、Rikkahub、dsh-Go 等常见目录结构，按应用分组并显示应用图标和技能数量；也可以输入包名手动扫描。导入后的 Skills 可直接使用，无需重新配置。
- **内置 Skills 包**：内置 54 个 Skills，覆盖 Android 开发、授权样本分析、Frida、IDA、Flutter、Unity、MT 管理器、Rust 和自有应用截图兼容测试；提供中文预览名和按需 references。外部教程只挑选可复用且安全的内容改写，未整包引入第三方破解/反检测帖子。
- **对话中注入 Skill**：输入框新增「Skills」按钮，启动时预加载技能列表；可在对话中途多选已启用 Skill，确认后以标记形式显示，不写入输入文本，发送时作为系统指令要求模型先读取对应 SKILL.md。
- **Skills 批量管理**：Skills 页面支持全部开启、全部关闭、移除全部用户 Skills；内置 Skill 也可以单独移除，之后可在「已移除」列表恢复。
- **自定义压缩轮数显示**：自定义轮数时直接显示具体数值，不再显示「自定义…」。
- **选择本机应用**：输入框「+」菜单新增「应用」，可搜索并选择本机已安装应用（支持 2000+ 应用，后台分批加载名称、按需加载图标），选中后以应用引用附加到对话，包含应用名、包名与 APK 路径。
- **数据统计**：新增「数据统计」页，包含对话/消息/启动次数、52 周活跃热力图、按 7/30/90 天与全部范围的 Token 用量、趋势图、按模型与来源分布；用量按每次模型请求记录，删除会话不影响历史统计。
- **Skill 多选标记**：输入框 Skills 按钮支持多选，点击只切换高亮；确认后以标记形式显示在输入框上方，不写入输入文本，发送时作为系统指令要求模型先读取对应 SKILL.md。
- **跨应用读取修复**：统一 su 路径解析（兼容 Magisk/KernelSU/APatch），Root 请求会等待授权完成再扫描；Skills、Linux rootfs、历史数据库在已知目录为空时自动做有深度限制的兜底扫描。
- **上游 Eta 同步**：在 Eta 4.0.2 基线上同步至 `2a410ccd`，加入 Android AppFunctions 应用能力，修复 Responses 流式槽位定稿与空思考块处理，并更新 Gemini Helium、Nano Banana 3/8K、豆包语音 3.0 及长按消息菜单。
- **运行失败诊断**：OpenAI、Anthropic 与 Gemini 返回 HTTP 400 时显示筛选后的错误码和参数字段，帮助判断是模型、协议还是请求参数不兼容；不把可能回显用户输入的完整错误正文放到界面。

## 构建

本地构建需要 JDK 25，并将 `JAVA_HOME` 指向该 JDK；GitHub Actions 会自动安装 JDK 25。

调试包：

```bash
./gradlew :app:assembleDebug
```

Release 包（需要配置签名环境变量）：

```bash
./gradlew :app:assembleRelease
```

输出：`app/build/outputs/apk/release/Eta2-v<version>.apk`

## 同步上游更新

当前基线：Eta `4.0.2`，上游提交 `2a410ccd84ba7f8acacd4cc1186c17ef2302d9c1`（见 `UPSTREAM_BASE`）。

```bash
./scripts/sync-upstream.sh
```

脚本会拉取 `Mangi-11/Eta` 的 `main`，先列出上游新增提交，再合并到当前分支。合并成功后会自动更新 `UPSTREAM_BASE`，记录本次同步到的上游版本。

- Eta2 自己新增和修改的内容位于独立提交中，合并后会保留。
- 不要使用 `git reset --hard upstream/main` 覆盖当前分支，否则 Eta2 的改动会丢失；请始终使用脚本中的 `git merge`，冲突时保留双方需要的内容。
- 只有上游改到同一处代码时才会冲突；解决冲突后执行 `git add -A && git commit` 即可。
- 已启用 `rerere`，重复出现的同类冲突会复用之前的解决方案。
- 给其他用户说明时，让对方先看 `UPSTREAM_BASE` 确认当前基线，再从该版本开始同步；`CHANGELOG_ETA2.md` 记录了 Eta2 的全部新增功能，方便判断更新内容。
- 同步前建议先提交或暂存本地改动；同步后运行一次 Release 构建，确认没有编译或资源冲突。

## 说明

- Plan/Goal 控制协作方式，授权开关控制可执行的副作用范围；计划模式工具白名单由 Runtime 强制执行。
- 参考项目的审阅范围与可迁移设计见 `docs/REFERENCE_PROJECTS_REVIEW.md`；仓库维护和行为不变量见 `AGENTS.md` 与 `docs/ETA2_REGRESSION_LEDGER.md`。
- Codex 兼容模式属于客户端标识兼容处理，请遵守中转站的服务条款，存在被封禁的风险。
- Root 同步只读取原版 Eta 的 `databases/eta.db`，不会修改原版数据。
- 从其他 AI 应用导入 Skills 需要 Root；没有 Root 时只能使用 Eta2 自带的 Skills。
- 熄屏保活只能降低被系统杀死的概率，部分厂商的激进省电策略仍可能中断任务，可将 Eta2 加入电池优化白名单。
- **v4.0.8 起更换发布签名证书**：从 v4.0.7 及更早版本升级时无法直接覆盖安装，请先在「数据备份」导出数据、卸载旧版后再安装；全新安装不受影响。新证书 SHA-256：`70:E6:49:E1:CC:17:20:46:82:2E:5F:03:17:56:2C:C0:58:BB:E7:8E:F4:2A:60:D5:9E:86:36:C8:BE:3F:50:94`。
