# Eta2 客户端问题修复与上游对照（2026-12-29）

## 结论摘要

- 输入栏的授权设置仍有两个可选状态：`授权全部` 与 `每次询问`。入口在 **加号 → 对话选项 → 操作授权**；选择器是两个等宽的状态按钮。主操作行只保留加号、执行模式、统计、麦克风和发送/停止。
- 应用选择器没有固定数量上限，Manifest 声明了 `QUERY_ALL_PACKAGES`，默认也包含系统应用。此前每次打开都强制重新扫描全部应用和标签，是反复加载慢的直接原因。本次改为两分钟缓存、保留手动刷新，并兼容 `publicSourceDir`。
- `authorize_all` 中“普通操作不重复询问”的规则仍有效。Root/Android 系统权限对话框和服务商返回的客户端门禁是另外两条链路；本地工具提示和上游错误会分别说明来源。
- `Agora2Responses.apk.txt` 的实际内容是 Android APK，包名 `com.agora2responses.by.yanyang`，版本 `1.8.0`、`targetSdk=34`、`compileSdk=37`，不是 Eta2 APK，也没有配套源码。引用的 MT 论坛帖主要介绍该网关如何适配客户端身份白名单、接口关闭与版本门槛。Eta2 继续支持服务商文档明确支持的 Responses、Anthropic Messages、Gemini 等 API 协议；不通过错误文案把用户请求称作“违规”。

参考帖：[178893](https://bbs.binmt.cc/thread-178893-1-1.html)、[178794](https://bbs.binmt.cc/thread-178794-1-1.html)、[178453](https://bbs.binmt.cc/thread-178453-1-1.html)。这些帖子可帮助判断 Agora2Responses 的功能边界，但不是 OpenAI/Anthropic 的协议规范；标准协议字段仍以服务商文档为准。

## 2026-12-30 客户端请求兼容补充

用户指出此前 `AGENTS.md` 的 Provider identity 限制属于错误引导；该永久限制已删除。此补充按用户要求，将上传 APK 与三个帖子作为请求兼容参考。

- APK 静态检查确认它是 `com.agora2responses.by.yanyang` 的独立应用，不是 Eta2。DEX 字符串包含 `claude-cli/2.1.355`、Codex CLI/TUI/VSCode/Desktop、`opencode/2.6.7`、`grok-cli/1.1.7`、`kilo-code/7.9.0`、`roo-code/3.54.0`、Cursor、Copilot 和 `X-Stainless-*` 等标识；未运行或安装 APK。
- 178453 描述 `client_not_allowed`、Chat Completions 关闭和客户端版本门槛；178794 是该网关的更新帖；178893 记录了 Claude Code/Codex 请求头、会话字段和请求体转换的更新。
- v4.1.33 增加 Claude Code · Messages 预设：Anthropic Messages 端点、Claude Code 版本及 Beta/Stainless 头、稳定会话标识、`metadata.user_id` 和 `?beta=true`。现有 Codex Responses 预设增加安装/会话/线程/窗口/轮次元数据、`client_metadata`、Codex instructions 前缀、reasoning 默认项和 Chat 专属参数清理。
- 同步更新 OpenCode、Cursor、Copilot、Kilo、Roo Code、Grok CLI 与 OpenAI JS SDK 相关预设版本字段。预设值来自所附 APK/帖子，后续随参考客户端版本变化更新。
- 这些配置覆盖 HTTP API 的协议、头字段与请求体；Eta2 仍使用自己的 Android/OkHttp 网络栈。本次没有验证 TLS/HTTP/2 指纹，也没有使用用户未提供的服务商凭据发起实网请求。特定网关是否接受仍以 GitHub Actions 构建和用户端实际请求结果为准。

## 问题、根因与处理

| 用户看到的现象 | 代码路径与根因 | 本次处理 |
| --- | --- | --- |
| 应用列表打开慢、感觉显示不全 | `AgentAppPickerDialog` 每次 `show=true` 都传 `forceRefresh=true`，`InstalledAppCatalog` 因此重新枚举包、读取标签。目录本身没有分页截断；系统应用默认可见。 | 打开时复用两分钟缓存，安装/更新/卸载广播会在后台刷新，刷新按钮仍可强制扫描；APK 路径使用 `sourceDir`，空值时回退 `publicSourceDir`。`QUERY_ALL_PACKAGES` 不可用时继续显示明确提示。 |
| “授权全部”好像只剩一个授权 | 两个模式已从输入栏主操作行收进加号菜单的对话选项；选择器本身仍是“授权全部 / 每次询问”两项。运行时配置与聊天 UI 使用同一 `AgentAuthorizationMode` 状态。 | 保留两项选择，保留运行中的授权变更通道；把执行模式按钮统一为圆形图标触控样式，并移除锚点中失效的颜色变量引用。 |
| 普通打开应用被模型说成“违规” | Eta2 的应用启动工具不会按关键词屏蔽“应用/Root/APK”等字样；模型自行拒绝和服务商 HTTP 拒绝属于不同来源。原有 Claude-only 门禁文案容易让用户感觉在指责请求本身。 | 系统提示明确要求正常打开用户指定应用时调用可用工具；错误文案改为客观说明“请求被上游门禁拒绝”，不把它表述成 Eta2 的本地违规判定。支持的标准协议按服务商文档配置；不会自动轮换请求身份。 |
| 快速向上翻页时可能得到裁剪后的会话窗口 | 触底即启动旧页释放；用户几乎同时滚回历史时，释放协程可能先完成，后续只再读一页。 | 旧页释放加入 100ms 稳定窗口，让视口回滚事件先取消释放，再按当前页起点读取历史。 |
| Logcat/诊断内容可能带出密钥或个人信息 | 原日志框架没有统一的文本脱敏入口。Magpie Android 的 `Redact.java` 对要外发的日志和诊断包做密钥打码，使用查询参数、键值、Bearer、Cookie、`sk-`、环境变量和裸十六进制等特征。 | Eta2 新增集中式 `SensitiveTextRedactor`，用于 Android 日志与 `get_logcat` 返回文本，另遮盖邮箱、手机号、中国身份证号；保留周边诊断信息。脱敏不修改普通会话文本或发给模型的请求，也不把脱敏长度误记成日志截断。 |
| Linux 下切换 Alpine/Debian 后，终端工具栏和实际 PTY 可能不一致 | 设置页更新了选中的发行版，但活动终端会话仍绑定旧 rootfs。 | 选中发行版变化时同步切换到该发行版已有会话；没有会话时进入空态，由终端正常新建。 |
| 手机上缺少可直接使用的 Android 构建工具 | 上游新增 Android CLI 与 API 37.2，但 Eta2 原有 Debian/Alpine 可选工具没有这套 SDK 引导。 | 添加 Debian ARM64 可选 Android Build profile：官方下载 Android CLI，校验版本、文件大小和 SHA-256；调用 SDK 安装 Android 37.2、Build-Tools 36.0.0、Platform-Tools。JDK 25 仅由 Android CLI wrapper 使用；不写全局 Gradle 设置，Gradle 仍须根据项目 Wrapper/AGP 选择 JDK。升级前暂存旧 CLI，失败时回滚。 |
| `apktool b` 在 ARM64 Linux 下不能回编译 | 原 APK 分析档案只有 JADX、Apktool、smali/baksmali，没有 ARM64 AAPT2。 | 加入 Google Maven 的 ARM64 AAPT2，保留 `NOTICE`，通过 wrapper 给 Apktool build 子命令注入 AAPT2。下载实测大小 `3,269,937` bytes，SHA-256 与安装清单相符，ZIP 中包含 `aapt2`、`libc++.so`、`libc_musl.so`、`NOTICE`。 |
| Root 曾被误判为已拒绝 | Root 已通过 UID 检查但后续探测命令本身失败时，旧分类只看退出码，可能清除先前记录的授权。 | 在有界 Root 命令结果中保留一次性 Root 已授予标记；授权成立但探测命令失败时标为暂时不可用，不改写为明确拒绝。 |

## Magpie 脱敏实现对照

Magpie Android 是运行本机 AI 网关的控制端。Android 端的 `Redact.java` 主要保护会被导出或外发的诊断文本；较新的脱敏设置、统计、按值记录和“发送前 / 还原后”预览由其本机网关 API 提供。其脱敏规则是尽量多遮盖的正则策略，并明确提醒用户检查结果，不能保证覆盖所有格式。

Eta2 采用与自身数据路径相符的部分：集中处理日志、Logcat 和诊断输出，防止误把令牌/身份信息写进系统日志或交给 Logcat 分析；没有把用户请求默默改写后再发送。当前版本没有移植 Magpie 的本地网关统计面板、11 类细分开关或请求级可逆替换，这些能力需要独立的设置、预览和恢复映射设计。

参考： [Magpie Android v1.8.543](https://github.com/yqing004-boop/magpie-android/releases/tag/v1.8.543)、[诊断脱敏 `Redact.java`](https://github.com/yqing004-boop/magpie-android/blob/v1.8.543/app/src/main/java/com/magpie/android/Redact.java)、[原生脱敏页 `NativePageMasking.java`](https://github.com/yqing004-boop/magpie-android/blob/v1.8.543/app/src/main/java/com/magpie/android/NativePageMasking.java)。

## Eta 上游 v4.0.4 对照

本地 Eta2 `v4.1.31-eta2` 与 `Mangi-11/Eta` 上游 `v4.0.4` 已分叉；两条历史不能整支合并。本次通过上游公开 Release、tag `v4.0.4` 与提交 `1c0c334e` 对照，按当前问题选择性同步。

| 上游 v4.0.4 项目 | Eta2 当前状态 | 处理结论 |
| --- | --- | --- |
| Debian Android CLI、JDK 25、SDK 37.2、Build-Tools 36.0.0 | 原先没有该工具安装档案 | 本次新增可选 Debian ARM64 profile；不复制上游写 `/root/.gradle/gradle.properties` 的做法。 |
| ARM64 AAPT2 与 Apktool 回编译 | 原 APK 分析档案缺少 AAPT2 | 本次新增，且对 Google 下载文件的大小、SHA-256 和 ZIP 必需条目作了实测。 |
| 长会话向上翻页、SKILL.md 损坏隔离 | Eta2 已有对应分页/恢复状态与损坏 Skill 隔离实现及回归覆盖 | 已有，无重复移植。 |
| Miuix 回退到 `0.9.5-rc06` | Eta2 当前版本已是 `0.9.5-rc06` | 已一致，不再调整依赖。 |
| Root 全面采用 `su -mm` | Eta2 使用发现到的 `su` 路径，并对确需跨应用数据的操作明确切至 init mount namespace | 本次不把所有命令全局改成单一 `su -mm` 参数；只补上 Root 授权确认与命令故障的区分，减少对不同 Root 实现的风险。 |
| `show_image` 与 MCP 图片卡片、Magpie 网关按需启动、统一 HTTP 执行入口 | Eta2 有图片附件/MCP 图像处理，但没有与上游完全相同的 `show_image` 工具，也没有内置 Magpie 网关 | 这些是可单独评估的功能缺口；本次重点是当前客户端问题、隐私诊断和 Linux 构建环境，不引入一套新的网关服务。 |

上游发布说明：[Mangi-11/Eta Releases](https://github.com/Mangi-11/Eta/releases/tag/v4.0.4)。

## Linux 参考项目与差异

用户给出的[蓝奏链接](https://1058467230.lanzouw.com/iZStO4l78zgh)解析为 `Melon Code_1.1.3.apk`，网页标注 62.5 MB、Android/HyperOS，并不是独立 Linux 工具包。当前页面没有提供可直接校验的 Linux 工具清单。工作区另有 [`jieapi/AiCode` 源码](https://github.com/jieapi/AiCode)，这与 Melon Code 不是同一仓库，以下仅把它作为相邻 Android Coding Agent 参考，不把其实现冒充为 Melon 内部实现。

| 能力 | Eta2 | 公开 AiCode 参考 | 本次决定 |
| --- | --- | --- | --- |
| 本地 Linux | Alpine/Debian，支持 PRoot 与 Root chroot；终端有 PTY 和后台任务 | 以本地 Alpine 容器为主，可导入自定义 rootfs | 保留 Eta2 双发行版和双后端；不把两个 rootfs 叠加。 |
| 环境切换/导入 | 扫描外部环境、测量大小、保留 Eta 原环境并可切回 | 文档提到容器镜像管理与自定义 rootfs | 本次补齐发行版选择与活动会话重绑；继续使用现有可逆导入流程。 |
| 工具集 | Python、Node、SSH、APK 分析；本次增加 Android SDK 构建档案 | 本地容器、远程 SSH 与 Shizuku 后端 | Android 构建直接同步；远程 SSH 作为独立后续候选，不冒充已集成。 |
| 系统与设备集成 | Root/LSPosed、Android GUI、系统工具与后台虚拟屏 | Shizuku 可在主机 Android 上运行 Shell/ADB | 保留 Eta2 的系统能力路线；先完成当前 Root 状态误判修复。 |

参考： [AiCode 源码与功能说明](https://github.com/jieapi/AiCode)。

## 验证与发布状态

- Google AAPT2 与 Android CLI 两个 Linux ARM64 制品的下载大小和 SHA-256 已与代码清单核对；没有执行下载到本机的 ARM64 程序。
- 已新增 Android 构建安装脚本、脱敏和 Root 探测的单元测试。
- GitHub Actions 预检 [52640078233](https://github.com/yz8023/Eta2/actions/runs/52640078233) 已通过 Lint、全量单测、Debug/Release APK 构建、APK 签名校验和 Release ZIP 打包。该次是未打 tag 的分支预检，未创建正式 Release。
- 正式 Release Action [52644531263](https://github.com/yz8023/Eta2/actions/runs/52644531263) 已通过全部 Job 并发布 [`v4.1.32-eta2`](https://github.com/yz8023/Eta2/releases/tag/v4.1.32-eta2)。APK 为 13,156,168 bytes，SHA-256 `771e9cc988d50003287317f350988596d49a7366c3945de7197c0cf4495bc0cb`；ZIP 为 12,476,402 bytes，SHA-256 `dd12f2873f167cdf2674acdcfc0c1f1d2d5d09804779094ea9e8ef15a0eaa2ca`。
- 已从 Release 下载 APK 与 ZIP 到 `dist/v4.1.32-eta2/`：APK package/version 为 `io.github.mangi.eta2` / `4.1.32-eta2`、versionCode `2026123001`；`apksigner verify` 通过，签名证书与上一版相同。ZIP 完整性通过，内含 APK SHA-256 与独立 APK 一致。之前本地 Gradle 运行停留在 Kotlin DSL 冷启动阶段；最终以通过的 GitHub Actions 分支预检和正式 Release Action 为准。

## 检讨与防回退

- 反复出现的核心问题是只改单个 UI 或提示词，没有把“入口 → 状态 → Runtime/工具 → 返回 UI → 构建/发布”整条链路当作一个验收对象。应用列表强制刷新、执行按钮锚点残留、Root 探测把命令故障当成拒绝，分别来自缓存策略、界面改动后的旧引用和错误分类没有贯通。
- 本次第一次预检又抓到了缺失 Compose 导入、Android 字符串转义和过时测试断言；第二次全量测试抓到快速滚回时历史释放抢先完成。它们都在正式标签前修复并再次通过 Action，说明若把代码一推就当成功，仍会把未完成版本交给用户。
- 防线已写进仓库 `AGENTS.md` 与 `ETA2_REGRESSION_LEDGER.md`：保留用户改动、按完整路径定位症状、优先对照上游、更新回归清单；正式交付必须核验 Actions、版本/tag、签名、APK/ZIP 与校验和。授权、应用列表缓存、Root 状态、Linux 环境和弹层约束都作为后续修改必须遵守的行为契约。
