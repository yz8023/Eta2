# Eta2 更新说明

## v4.1.9-eta2（2026-12-24）

- 修复跨应用历史读取把已识别来源错误地按 Eta 数据库读取的问题；来源类型会从扫描阶段一直保留到会话列表、消息读取和导入。
- 历史来源扫描不再因先找到 Eta 数据库而跳过其他应用；增加对 AiCode、AiVerse、Rikkahub、Melon Code、DSH Go JSONL/Zstandard 会话及 DSH Tavern SQLite 会话的独立读取。
- 改善自定义数据库名和 SQLite WAL/SHM 快照读取，并覆盖 DSH Go 的正式、调试、测试和预览包名。

## v4.1.8-eta2（2026-12-24）

- 工具执行遇到明确可重试的瞬时/运行时错误时，Agent 会在本次运行内最多尝试两轮恢复；权限、参数、用户选择超时等终态不会触发额外模型请求，恢复失败时明确报告未完成。终端工具也会在执行前校验命令，拒绝空命令。
- Skills、Linux 环境和跨应用历史读取增加从 Android init 挂载视图访问应用数据的路径，改善 Root 下因挂载命名空间隔离而扫描不到数据的问题。
- 外部对话历史新增 Melon Code（`com.acaicode.app`）只读读取与导入，可将历史作为 Eta2 新会话内容继续使用。
- 聊天输入栏的 Token、上下文与会话统计数值支持点击切换精确数值和 K/M 简写。
- GitHub Actions 的版本标签构建在检查与签名 APK/ZIP 构建成功后直接发布正式 Release，应用内更新可读取该版本。

## v4.1.7-eta2（2026-12-23）

- SSE 返回 `upstream_http2_stream_error` 时按瞬时上游断流进入自动重试；重试期间清除未完成的半截正文，避免同一回复被重复显示。
- 对话续读 `@对话ID` 时在本次运行内沿分页游标读取到最近检查点；明确授权只作用于紧邻列出的操作，授权后不再重复询问。
- 新增结构化 `ask_user` 选择卡：允许、拒绝、修改范围等选项可直接点选，答案回到当前运行继续；超时按未授权处理。
- 用户选择卡显示前先登记等待状态；同一批次中的其它工具调用会暂停到模型读取选择并重新判断后，避免拒绝后仍执行操作。
- 失败或中断后长按继续会利用已保存的工具结果从中断处接续；完整结束后仍可重开上一条用户消息。
- Android Root 终端新增单次命令的 `mount_namespace="init"`，可访问 Eta App 挂载视图中不可见的系统应用路径；默认仍使用 App 命名空间。
- 扩大聊天输入栏的触控区域，点击文字留白也能聚焦并调起键盘。
- 同步 Eta 上游至 `2a410ccd`：加入 Android AppFunctions 应用能力，修复 Responses 流式槽位定稿与空思考块处理，并更新 Gemini Helium、Nano Banana 3/8K、豆包语音 3.0 及消息长按菜单。

## 上游基线

- 当前基于 Eta `4.0.2`，上游提交 `2a410ccd84ba7f8acacd4cc1186c17ef2302d9c1`。
- 同步上游后，`UPSTREAM_BASE` 会自动更新为最新的上游提交；其他用户可以从该版本开始合并。
- 运行 `./scripts/sync-upstream.sh` 时会先列出上游新增提交，再执行合并。
- 同步前建议先提交或暂存本地改动，合并后运行一次 Release 构建确认无冲突。

## v4.1.6-eta2（2026-12-18）

- 同步 Eta 上游至 `4.0.2` 后 4 个提交，共合并 32 项上游提交；上游基线记录在 `UPSTREAM_BASE`，其他分支可从该提交继续同步。
- 上下文压缩改进摘要准确性、复用缓存，并在失败时给出明确状态；临时网络/服务错误识别更完整，区分上下文超限与限流、过载等错误。
- Runtime 调用方离开界面时后台会话继续运行，并明确区分「离开页面」与「停止任务」。
- MCP 新增 OAuth 2.1 授权码与 PKCE；超过 64 个已启用工具时自动切换目录搜索，完整工具集仍可检索和调用。
- 浏览器能力升级：引入实时浏览轨迹、平板停靠分栏与并排浏览器面板，并修复网页视口、截图和点击交互。
- 新增模型最大输出长度覆写；完善自定义请求体编辑、Linux 启动诊断、GitHub Skills 请求配额处理等上游修复。
- HTTP 400 不再只显示泛化错误：OpenAI Responses / Chat Completions、Anthropic Messages 和 Gemini 请求会显示安全筛选后的参数字段及服务端错误码；不回显可能包含输入内容的完整错误正文。
- 客户端身份列表不再折叠；选中身份会自动设置对应协议、客户端标识与会话头。下方改称「额外请求头（可选）」，默认留空，只在服务商另有要求时填写；若单个模型覆盖了接口类型，则以模型设置优先。
- 数据库升级到版本 38，合并两条分支各自的 36→37 变更；旧数据库会同时保留 Token 统计表和模型最大输出长度覆写字段。

## v4.1.5-eta2（2026-12-16）

- 修复模型提供商配置页「该服务商自动压缩轮数」输入框过宽、与其它字段不对齐的问题：改为「标题 + 说明 + 紧凑数字输入框」的设置行，宽度与页面其它字段保持一致。
- Codex 客户端身份基线同步到当前最新 `0.178.0`，后台仍会继续向 npm registry 协商更新，避免 Keyruo 等严格中转站因版本过旧返回 `client_not_allowed`。

## v4.1.4-eta2（2026-12-15）

- 修复 Keyruo 等严格中转站一直连接失败：站点从 2026-12-14 起只放行「最新官方 Codex 客户端」，旧版 `codex_cli_rs/0.150.x` 会返回 `403 client_not_allowed`。Codex 身份现已升级到 0.177.4，并会在后台向 npm registry 协商最新版本，避免版本过期后再次被拒。
- Codex 身份改用官方的 `session_id`（下划线）请求头，保持会话缓存亲和；「旧版单请求头」身份在保存时仍只保留 `originator`，请求时自动补齐最新版 User-Agent。
- 新增明确的错误提示：`chat_completions_disabled` 会提示切换到 Responses API，`client_not_allowed` 会提示切换到「Codex CLI」身份；不再只显示笼统的 HTTP 400/403。
- 恢复 DSH / ZCode 的 `originator` 与 `X-Client-Type` 标识，兼容按旧标识放行的中转站。

## v4.1.3-eta2（2026-12-15）

- 修复部分中转站模型列表读取失败：Base URL 只填域名时，若根路径 `/models` 返回 404，会自动改用 `/v1/models` 重试，不再直接报「模型目录读取失败」。
- 模型请求重试提示现在显示真实原因：除了「暂时中断」，还会带上 HTTP 状态与服务商返回的 `code` / `type`（例如 `gateway_concurrency_limit`、`rate_limit_error`），方便判断是限流、并发限制还是上游故障。
- 中转站常见的 `gateway_concurrency_limit` 并发限制现在按可重试错误处理，流式响应中途收到该错误也会自动重试。
- 精简「客户端身份」配置：默认只显示「通用（推荐）」「Codex CLI 兼容（旧版单请求头）」「Codex CLI」「OpenCode」，其余身份可点「显示全部客户端身份」展开；普通中转站保持「通用（推荐）」即可。
- 「自定义请求头」不再重复显示由「客户端身份」管理的 `User-Agent`、`originator` 等请求头，避免两处配置互相覆盖；身份请求头仍会在请求中正常发送。
- 跨应用历史记录改为按 SQLite 表结构识别来源：即使目标应用自定义了数据库名，只要包含 `chat_sessions`/`agent_messages`、`ConversationEntity`/`message_node` 或 `conversations`/`messages` 表，就能识别并读取。
- Skills 与 Linux 环境扫描扩展到共享存储的 `Android/data/<包名>/files`，并补充 Claude Code、OpenCode、Cursor、Kilo、Roo、Codex、ZCode、Trae 等常见 Skills 目录。
- Skills 扫描未发现结果时，提示中会显示 Root 状态、su 路径、退出码与输出行数，便于判断是权限、路径还是应用未安装。

## v4.1.2-eta2（2026-12-15）

- 修复 REA 报错「Node.js 不满足 REA 6.10.1 的要求」：此前只有 Debian 会自动安装 Node，Alpine 直接报错；现在 Debian 与 Alpine 都会自动安装固定的 Node 24.22.1（Alpine 使用 musl 构建），并在启动 REA 时优先使用 Eta2 安装的 Node，避免系统自带旧版 Node 抢占 PATH。
- Alpine 的 Node 工具 profile 改为安装 musl 版 Node 24.22.1，不再依赖 `nodejs-current` 的版本。
- Node 版本检查改为「建议范围」：自动安装失败但系统已有 Node 时继续启动 REA，由 REA 输出真实错误，不再在启动前直接阻断。
- 内置 REA 设置页的 Node 状态现在会识别 Eta2 自己安装的 Node。

## v4.1.1-eta2（2026-12-15）

- 修复 Root/chroot 环境下 REA 环境准备失败「无法创建 /opt/eta-rea」：这类 rootfs 由 root 解压，App 进程无权直接写入。现在 PRoot 保持直接解压；Root/chroot 先在 App 缓存中解压，再通过 su 复制到 `/opt/eta-rea`，并写入版本标记与许可证。
- JADX 同步修复：Root/chroot 下改为通过 su 复制到 `/opt/eta-rea/providers`，不再因权限问题下载成功却安装失败。
- REA 运行时已安装时不再每次工具调用重复解压；设置页「安装/更新」仍会强制重装。
- Node 版本检查结果缓存 10 分钟，避免每次调用都启动一次探测进程。

## v4.1.0-eta2（2026-12-15）

- MCP 工具新增「工具暴露方式」：直接暴露 / 仅搜索 / 自动（默认，超过 16 个工具自动切换）。搜索模式只向模型暴露 `mcp_search_tools` 与 `mcp_call_tool`，先检索准确名称再调用，避免大型 MCP 目录占满上下文或被 64 个上限截断。
- 内置 REA 6.10.1（逆向一切）运行时：通过手机 Linux 环境的 stdio MCP 启动 `node /opt/eta-rea/runtime/scripts/rea.mjs mcp`，向模型提供 `rea_search_tools` / `rea_call_tool`，覆盖 APK、DEX、二进制、JavaScript 与 Web 分析。
- REA 运行时随 APK 内置（约 20 MB，MIT 许可），首次使用自动解压到 `/opt/eta-rea/runtime`；Android 分析工具按需下载并校验 JADX 0.7.1，自动检测 JDK 并设置 `JAVA_HOME`。
- Node 固定版本升级到 `24.22.1`，满足 REA 6.10.1 的 `^22.23.4 || ^24.22.1 || >=26.12.1` 要求；缺少 Node 时会尝试自动安装（Debian），否则给出明确提示。
- REA 进程异常退出时自动重启一次，并把 stderr 尾部带入错误信息，便于定位启动失败原因；启动前会校验 Linux 环境中的 Node 版本，不满足 REA engines 时给出明确提示。
- MCP 设置页新增「内置 REA」卡片：显示 Linux 环境、运行时与 Node 状态，支持一键安装/更新；REA 进程空闲 10 分钟自动回收。

## v4.0.12-eta2（2026-12-15）

- 修复普通历史列表（非置顶、非项目分组）长按「新建续聊」完全无反应：该列表的行没有接入续聊回调，菜单虽然显示，但点击执行的是空实现。现在普通列表、置顶列表、项目分组列表都会创建新对话并自动发送续聊请求。
- 将 `ConversationHistoryRow` 的续聊回调改为必填参数，后续新增列表时编译器会强制接入，避免再次出现“菜单能点但没反应”。

## v4.0.11-eta2（2026-12-14）

- 修复「新建续聊」仍不创建对话：现在会立即创建一条真实的新对话（标题「续聊：原对话」）并自动发送续聊请求，不再只是把 `@对话ID` 预填到输入框等待手动发送。
- 续聊请求会引用旧对话并要求模型先读取旧会话，再继续上次的任务；新对话会立即出现在历史列表中。

## v4.0.10-eta2（2026-12-14）

- 修复历史对话长按「新建续聊」无效：此前入口没有关闭侧栏、也没有回到首页，新对话被侧栏挡住；同时输入框同步版本可能与新对话重置后的版本号相同，导致预填的 `@对话ID` 没有写入。现在会关闭侧栏并回到首页，且用递增版本号保证预填内容一定同步到输入框。
- 模型请求失败时补充结构化错误原因：非 400 的 HTTP 错误会附带服务商返回的 `code` / `type` / `status`（例如 `code=USER_INACTIVE`），不再只显示「HTTP 429/401」；账号未激活、额度用尽等常见情况会给出明确说明。
- 错误提示仍不回显响应正文，避免把请求内容泄露到界面上。

## v4.0.9-eta2（2026-12-14）

- 恢复旧版「单请求头」兼容预设：新增「Codex CLI 兼容（旧版单请求头）」，只添加 `originator: codex_cli_rs`，保留 Eta 默认 User-Agent，不附带 `OpenAI-Beta` 与 `session-id`；该组合与 v4.0.2 的兼容模式一致（用户实测可用）。
- 修正 Codex 系列身份：Codex TUI/VSCode/CLI 的 User-Agent 改为真实桌面系统格式（Windows + WindowsTerminal），移除官方 CLI 并不发送的 `OpenAI-Beta` 请求头，避免被中转站判定为伪造客户端。
- 按真实客户端修正其余身份：DeepSeek Harness 使用 `deepseek-harness/<版本>` 归属 UA；ZCode 补齐 `X-ZCode-App-Version`、`X-ZCode-Agent`、`HTTP-Referer`、`X-Title`；Grok CLI 改为 `grok-shell` 标识并补齐 `x-grok-client-identifier`；OpenCode 补齐 `x-opencode-project`。
- 旧版 v4.0.8 保存的 Codex CLI 配置会自动识别并迁移，切换预设时清理残留的 `User-Agent` 与 `OpenAI-Beta`。
- 修复部分 Root 方案（su 合并 stdout/stderr）下已授权命令被误判为「未授权」：Root 确认标记现在同时写入两个流，并从实际出现的流中移除，修复其他应用 Skills、对话记录、Linux 环境全部读取失败的问题。
- 外部数据扫描扩展到 `/data/user/<id>/<pkg>` 与 `/data/user_de/<id>/<pkg>`，覆盖多用户、分身和二改系统的数据目录。
- 历史记录来源为空时显示「未发现其他应用」及 Root 诊断信息；Skills 读取失败时显示具体 Root 状态与 su 路径；Linux 导入为空时显示 Root 诊断信息。

## v4.0.8-eta2（2026-12-14）

- 服务商设置新增「客户端身份」预设：完整覆盖 Codex Desktop/TUI/VSCode/CLI、OpenCode、DeepSeek Harness、ZCode、pi、omp、Cursor、Cline、Roo Code、Kilo Code、Trae、GitHub Copilot、Grok CLI，自动配置 User-Agent、身份请求头与线协议，并生成会话级请求头。
- 输入框「+」菜单新增「应用」：可搜索选择本机已安装应用，后台分批加载名称、按需加载图标，选中后作为应用引用附加到对话（应用名、包名、APK 路径）。
- 修复首次进入对话时 Skills 选择器不显示：应用启动即预加载技能列表，不再依赖进入 Skills 页面。
- Linux 环境导入支持 `rootfs_*` 命名的目录，不再只识别以 `rootfs` 结尾的路径。

> **升级提示（重要）**：v4.0.8 起更换了发布签名证书（新证书 SHA-256：`70:E6:49:E1:CC:17:20:46:82:2E:5F:03:17:56:2C:C0:58:BB:E7:8E:F4:2A:60:D5:9E:86:36:C8:BE:3F:50:94`）。从 v4.0.7 及更早版本升级时，Android 会因签名不一致拒绝覆盖安装。请先在「数据备份」中导出需要保留的数据，卸载旧版后再安装 v4.0.8；全新安装不受影响。

## v4.0.7-eta2（2026-12-14）

- 修复 Skills、Linux 环境、跨应用历史读取误报失败：扫描命令在最后一个候选路径不存在时返回 `exit=1`，现统一以「有输出即成功」判定并修正退出码。
- 扩展 Skills 扫描路径：补充 AiCode/AiVerse 项目级 `.aicode/.aiverse/skills`、DSH Go `workspace/*/.dsh/skills` 与 rootfs 内的 AiVerse 目录。
- 跨应用历史新增 Milk Code (`milkcode.db`) 识别，与 Eta 系共用同一读取器。
- 历史记录来源改为可展开的大卡片：标题行显示当前来源，点击展开应用列表，行内显示图标、包名与选中高亮，配色与侧栏主题一致。
- Skills 导入列表显示每个应用可导入的 Skill 数量。
- Skills 页面新增「恢复默认」：一键重新安装并启用全部内置 Skills。
- 对话内 Skills 选择器顶部改为搜索框，支持按名称或 ID 过滤；多选标记行为不变。
- 后台保活增强：执行服务改为有任务时 `START_STICKY`、移除任务时不再随界面销毁（`stopWithTask=false`），设置页新增「允许后台运行」电池优化白名单入口。

## v4.0.6-eta2（2026-12-14）

- 新增数据统计页：对话/消息/启动次数、52 周活跃热力图、7/30/90 天与全部范围 Token 用量、趋势图、按模型与来源分布。
- 新增用量流水表 `usage_record`，按模型请求记录 token 用量；删除会话不影响统计。
- Skill 注入改为多选标记：点击不关闭弹层、选中高亮，确认后仅显示标记，不写入输入框文本，发送时通过系统指令调用。
- 修复 Skills、Linux 环境、跨应用历史读取失败：统一 su 路径解析，Root 请求等待授权完成后扫描，已知目录为空时自动兜底扫描。
- 历史记录来源按钮改用与页面主题一致的选中/未选中配色。
- 设置页与侧栏快捷入口新增「数据统计」。

## v4.0.5-eta2（2026-12-14）

- 修复其他 AI 应用的 Skills、Linux 环境、历史对话读取失败：扩大扫描目录，支持 AiCode、AiVerse、Rikkahub、dsh-Go 等常见存储结构。
- 历史对话来源新增应用图标，并与当前主题样式保持一致。
- 内置 48 个 Skills，补充中文说明与 Eta2 适配提示；跳过含越狱式提示词的「参考」。
- 对话输入框新增「Skills」按钮，可在对话中途选择并注入 Skill 指令。
- Skills 页面新增全部开启、全部关闭、移除全部用户 Skills，内置 Skill 支持单独移除与恢复。
- 自定义压缩轮数直接显示具体数值，不再显示「自定义…」。
- Skills 页面与 Linux 导入卡片新增「请求 Root」入口。

## v4.0.4-eta2（2026-12-14）

- 新增「新建续聊」：历史对话长按即可在同一项目创建新对话，并自动带上原对话 ID 继续会话。
- 新增「熄屏保活」：对话运行期间持有部分唤醒锁，默认开启，可在设置中关闭。
- 新增「从其他 AI 应用导入 Skills」：自动扫描、显示应用图标、支持输入包名扫描导入（需 Root）。
- 新增上游同步脚本与说明：`scripts/sync-upstream.sh`、`UPSTREAM_BASE`，并记录当前同步到的上游版本。

## Eta2 累计新增与优化

- 中转站 Codex 兼容模式：自动添加 `originator: codex_cli_rs` 并切换 Responses API。
- 剪贴板导入/导出服务商配置（`ETA2CFG1.` 格式）。
- Root 同步原版 Eta 的服务商、模型与对话数据；无 Root 时使用自己的配置。
- 按对话轮数自动压缩，支持全局和每个服务商单独设置。
- 对话 ID 续聊：复制 ID、`@对话ID` 引用、历史对话长按「新建续聊」。
- 长按发送键继续新一轮对话。
- 熄屏保活：对话运行期间持有部分唤醒锁，降低熄屏后中断概率。
- 从其他 AI 应用导入 Skills：自动扫描、显示应用图标、支持输入包名扫描导入。
