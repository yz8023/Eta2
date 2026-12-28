# Eta2 REA MCP 与工具调用优化计划

## 运行时分发变更（2026-12-28）

从 Eta2 `v4.1.26` 起，REA 运行时压缩包不再放进 APK。MCP 设置页的「安装 / 更新」按钮查询 `yz8023/Eta2` 的 `rea-v*` GitHub Releases，读取小型版本清单，校验版本、文件大小与 SHA-256 后才解压到当前 Linux rootfs 的 `/opt/eta-rea`。已安装且未点击更新时，日常调用不查询 GitHub；新安装/升级只下载运行时归档，Eta2 APK 与 ZIP 不重复携带这 20 MB 资产。

发布运行时独立标签（例如 `rea-v6.10.1`）会触发 `.github/workflows/rea-runtime-release.yml`，附上归档、manifest、校验清单和 MIT 许可。更新工作流时仍需确认 REA 包内 `package.json` 的 Node engines 与 `ReaNodeRequirement`、当前 Debian/Alpine Node 安装方案兼容；仅改变标签而未验证 ARM64 Android rootfs 不代表运行成功。

下文记录的是 2026-12-15 初次接入决策；其中“APK 内打包运行时”已被上面的独立分发方案替代。

> 参考项目：Melon Code 1.0.9（包名 `com.acaicode.app`）
> 分析方式：APK 静态分析（未运行第三方代码）
> 日期：2026-12-15

## 0. 结论（TL;DR）

Melon Code 的「数据与功能调用更完整」，核心不是它内置了更多工具，而是三层设计：

1. **stdio MCP 桥**：它在手机 Linux 环境里直接启动 `node /opt/melon-rea/runtime/scripts/rea.mjs mcp`，用标准输入/输出跑 JSON-RPC 2.0，因此能接入 REA 这种只提供 stdio 传输的 MCP 服务器。
2. **搜索 + 调用元工具**：REA 有约 207 个工具，它没有把 207 个 Schema 全塞给模型，而是只暴露两个工具：`rea_search_tools`（按关键词检索工具目录）和 `rea_call_tool`（按准确名称调用）。通用 MCP 也有 `mcp_search_tools` / `mcp_call_tool`。模型先检索、再调用，按需取 Schema。
3. **运行时自动准备**：内置 REA 6.10.1 运行时（20 MB）、Node 24.22.1、JADX/JDK 检测与自动补齐。用户只需要打开开关，不需要自己配环境变量。

Eta2 当前的差距正好对应这三层：

- 只支持 **HTTP MCP**，不支持 stdio，所以 REA 完全接不上。
- MCP 工具是 **直接暴露** 的，且单次运行最多 64 个；REA 的 207 个工具会被截断，模型根本看不到大部分工具。
- 没有 REA 运行时、没有 JADX/JDK 自动准备；Node 版本 26.8.1 也不满足 REA 6.10.1 的要求（`^22.23.4 || ^24.22.1 || >=26.12.1`）。

建议分四期落地：

| 阶段 | 内容 | 预估 | 价值 |
| --- | --- | --- | --- |
| Phase 1 | MCP 搜索 + 调用元工具 | 1–2 天 | 立刻解决大型 MCP 目录截断、上下文膨胀 |
| Phase 2 | REA 6.10.1 stdio 接入 + 自动环境准备 | 3–5 天 | 补齐参考项目最核心的能力 |
| Phase 3 | 通用 stdio MCP、OAuth、导入、resources/prompts | 2–3 天 | 可选，完善通用 MCP 体验 |
| Phase 4 | APK/DEX 数据工具链与逆向 Skills | 3–5 天 | 可选，补齐「数据读取」能力 |

---

## 1. 参考项目 Melon Code 1.0.9 实测

### 1.1 基本信息

| 项目 | 实测值 |
| --- | --- |
| 包名 | `com.acaicode.app` |
| 版本 | `1.0.9`（versionCode 10） |
| minSdk / targetSdk | 26 / 37 |
| APK 大小 | 59.8 MB |
| 应用架构 | Kotlin + Compose，含大量原生 `.so` 与内置运行时 |

### 1.2 内置 REA 运行时

APK 内直接打包了 REA 6.10.1：

- 文件：`assets/rea/rea-runtime-6.10.1.tar.xz`
- 大小：20 MB（解压后约 60 MB）
- SHA-256：`b8f9e923d82fe7e2aeb4160eb3d63ddf28474db5b02da84e2143976a02d6cbc1`
- 许可证：MIT（`assets/rea/LICENSE`）
- 依赖 Node：`^22.23.4 || ^24.22.1 || >=26.12.1`
- 实际内置 Node：`24.22.1`

它没有走 `npx -y rea-agents@latest mcp`，而是把运行时解压到 Linux 环境的固定目录，再直接启动：

```sh
set -e
umask 077
mkdir -p /opt/melon-rea/tmp
export TMPDIR=/opt/melon-rea/tmp
export REA_JADX_MCP_JAR='/opt/melon-rea/providers/jadx-headless-mcp-0.7.1-all.jar'
if [ -x /usr/bin/javac ]; then
    rea_java_binary="$(readlink -f /usr/bin/javac)"
    export JAVA_HOME="${rea_java_binary%/bin/javac}"
fi
cd /workspace
exec node /opt/melon-rea/runtime/scripts/rea.mjs mcp
```

### 1.3 stdio MCP 客户端

Melon Code 在 Kotlin 层实现了一个很轻的 stdio MCP 客户端（反编译类名 `r83`）：

- 包装 `Process`，stdin 用 `BufferedOutputStream`，stdout/stderr 各一个读取线程。
- 协议：JSON-RPC 2.0，**换行分隔**（`json + "\n"`），UTF-8。
- 请求带 `_meta`：
  - `io.modelcontextprotocol/protocolVersion` = `2026-07-28`
  - `io.modelcontextprotocol/clientInfo` = `{ name: "Melon Code", version: "1.0.0" }`
  - `io.modelcontextprotocol/clientCapabilities` = `{}`
- 用 `ConcurrentHashMap<Long, CompletableFuture<JSONObject>>` 按请求 id 匹配响应。
- 单次请求超时 **180 秒**；超时后会关闭进程并提示「REA 分析超时，请缩小目标或分步分析」。
- 进程退出、连接关闭、请求取消都有明确错误文案。

### 1.4 模型可见工具：搜索 + 调用

REA 工具目录很大，Melon Code 只暴露两个工具：

```json
{
  "name": "rea_search_tools",
  "description": "检索 REA（逆向一切）的真实工具目录，返回名称、说明及完整 inputSchema。用于二进制、APK、JavaScript、Web 和协议分析。先检索目标所需工具，再通过 rea_call_tool 按返回的参数调用。query 可用英文关键词或准确工具名，空字符串按目录分页。工具运行在手机 Linux 环境，工作目录 /workspace。",
  "inputSchema": {
    "type": "object",
    "properties": {
      "query": { "type": "string" },
      "offset": { "type": "integer", "minimum": 0 },
      "limit": { "type": "integer", "minimum": 1, "maximum": 10 }
    },
    "additionalProperties": false
  }
}
```

```json
{
  "name": "rea_call_tool",
  "description": "调用 rea_search_tools 返回的准确 REA 工具名称，arguments 必须匹配其 inputSchema。可在普通聊天中执行分析，保留返回的 Evidence、limitations 与 unknowns。Android 分析在已安装的 Linux 环境中准备并校验 JADX MCP/JDK，组件缺失时自动补齐。使用 REA 自身选定的 Linux 环境，无需手动写环境变量。Android 文件路径可用本机路径、file URI 或 /workspace 路径；其他外部引擎按实际就绪状态报告。仅分析用户指定的目标；不得把静态分析描述成实际运行。",
  "inputSchema": {
    "type": "object",
    "properties": {
      "name": { "type": "string", "minLength": 1 },
      "arguments": { "type": "object" }
    },
    "required": ["name", "arguments"],
    "additionalProperties": false
  }
}
```

通用 MCP 也有同样的一对工具，只是 `limit` 上限为 5：

- `mcp_search_tools`：`{ query, offset, limit(1..5) }`
- `mcp_call_tool`：`{ name, arguments }`

`mcp_call_tool` 会按名称反查真实工具，并检查该工具是否已启用；关闭的工具不能被调用。

### 1.5 Android 分析的自动准备

`rea_call_tool` 对以下 Android 工具做了特殊处理：

- `inspect_android_package`
- `search_android_classes`
- `inspect_android_class`
- `inspect_android_method`
- `trace_android_references`
- `inspect_android_jni_bindings`
- `project_android_application_graph`

调用前会：

1. 检查 Linux 环境是否就绪（`.eta-environment-ready` 标记）。
2. 检查 `node`、`tar`、`xz` 是否存在。
3. 准备 `/opt/melon-rea/providers/jadx-headless-mcp-0.7.1-all.jar`。
4. 检测 `/usr/bin/javac`，自动推导 `JAVA_HOME`。
5. 缺失时给出明确错误：
   - `LINUX_TOOLS_NOT_INSTALLED`：请安装基础工具和 Node.js。
   - `LINUX_ENVIRONMENT_NOT_INSTALLED`：请先安装 Linux 环境。

### 1.6 数据工具链

Melon Code 还内置了：

- `assets/android_apk_tools/`（12 MB）：apktool 3.0.3、aapt2、apksigner、smali/baksmali 等。
- `assets/android_file_editors/`（4.2 MB）：ARSCLib、APKEditor、capstone、jelf 等。
- `assets/builtin_skill_packages/`（1.7 MB）：60+ 个逆向/渗透 Skills。
- 原生库：`libmelon_apktools.so`、`libmelon_disasm.so`、`libmelon_rootlayout.so`。

这些能力让它在「读取 APK/DEX/资源」时比 Eta2 的通用文件工具更完整。

---

## 2. 为什么它的调用更完整：根因分析

### 2.1 上下文经济性：207 个工具不能直接塞给模型

REA 6.10.1 约 207 个工具。假设每个工具的 Schema 平均 1–2 KB：

- 直接暴露：207 × 1.5 KB ≈ 310 KB ≈ 8 万 token，仅工具目录就可能超过很多中转站的上下文预算。
- Eta2 当前还有 `MAX_RUN_TOOLS = 64` 的硬上限，207 个工具只会保留前 64 个，剩下的 143 个模型永远看不到。
- 搜索 + 调用：模型常驻只见 2 个工具（约 1 KB）；每次检索最多返回 10 个工具的 Schema（约 15 KB），按需占用上下文。

这就是「工具更多，但调用反而更完整」的关键：**把工具目录从 prompt 常驻改成按需检索**。

### 2.2 传输层：REA 是 stdio-only

REA 官方启动方式是：

```sh
npx -y rea-agents@latest mcp
```

它是 **stdio MCP**，不是 HTTP/SSE。Eta2 的 `McpHttpClient` 只支持 HTTP：

- 没有 `command` / `args` / `env` / `cwd` 配置。
- 没有 `Process` 生命周期管理。
- 没有 stdin/stdout JSON-RPC 分帧。

所以即使把 REA 的工具列表手动导入 Eta2，也无法真正调用。

### 2.3 运行时准备：参考项目把环境打包好了

Melon Code 把 REA 运行时、Node、JADX 桥接都作为应用的一部分：

- 首次启用时解压并校验 SHA-256。
- 自动创建 `/opt/melon-rea/tmp`、`providers`。
- 自动检测 `javac` 并设置 `JAVA_HOME`。
- 用户不需要知道 `REA_JADX_MCP_JAR`、`TMPDIR`、`JAVA_HOME`。

Eta2 已有 Linux 环境安装器和 Node 安装器，但：

- 没有内置 REA 运行时。
- 没有 JADX MCP JAR 的下载/校验。
- Node 版本 26.8.1 不满足 REA 6.10.1 的 `>=26.12.1` 要求。

### 2.4 数据工具：通用文件工具 ≠ APK/DEX 工具

Eta2 的文件工具可以读写任意文件，但：

- 不能解析 `AndroidManifest.xml`（二进制 XML）。
- 不能反编译 DEX/Smali。
- 不能解码 `resources.arsc`。
- 不能做 APK 签名校验、重打包、对齐。

Melon Code 直接把 apktool/aapt2/apksigner/smali/ARSCLib/APKEditor 打包进来，所以「读取本机应用数据」这一步更完整。

### 2.5 错误与证据：参考项目保留了 REA 的 Evidence

REA 的返回值包含 `Evidence`、`limitations`、`unknowns`。Melon Code 的工具描述明确要求保留这些字段，并在结果中回传。

Eta2 的 `McpToolExecutor` 目前会把结果压缩成 `{ ok, server, tool, content, structured_content }`，超过 64 KB 截断，错误统一为 `MCP_CALL_FAILED`，丢失了：

- 具体是哪个工具、哪个参数失败。
- REA 的 Evidence ID 与限制说明。
- 服务端结构化错误码。

---

## 3. Eta2 现状审计

| 能力 | Eta2 现状 | 位置 | 差距 |
| --- | --- | --- | --- |
| MCP 传输 | 仅 HTTP（Streamable HTTP + 旧版 HTTP） | `agent/mcp/McpHttpClient.kt` | 不支持 stdio |
| MCP 认证 | 仅 Bearer Token | `data/model/McpServer.kt` | 不支持 OAuth |
| MCP 工具暴露 | 直接把所有启用工具加入模型目录 | `agent/mcp/McpRunContext.kt` | 64 个上限，无搜索 |
| 单次运行工具上限 | 64 | `McpRunContext.kt` `MAX_RUN_TOOLS` | 大目录被截断 |
| MCP 响应上限 | 1 MB | `McpHttpClient.kt` `MAX_RESPONSE_BYTES` | 大结果被拒 |
| 单条工具文本上限 | 64 KB | `McpRunContext.kt` `MAX_TEXT_BYTES` | REA 结果可能被截断 |
| MCP resources/prompts | 不支持 | — | REA 的 6 个 prompts 用不上 |
| MCP 导入 | 不支持 | — | 不能从 Codex/Claude 导入 |
| Linux 环境 | 支持 Alpine/Debian、proot/chroot | `agent/terminal/linux/` | 已具备 |
| Node 安装 | 支持，固定 26.8.1 | `PinnedLinuxToolInstaller.kt` | 版本不满足 REA 6.10.1 |
| REA 运行时 | 无 | — | 需要新增 |
| JADX/JDK | 无自动准备 | — | 需要新增 |
| APK/DEX 工具 | 无 | — | 需要新增或依赖 REA |

### 3.1 关键代码位置

- `app/src/main/kotlin/io/github/mangi/eta/agent/mcp/McpRunContext.kt`
  - `McpRunSnapshot.load()`：加载所有启用服务器的工具。
  - `McpRunSnapshot.appendModelTools()`：直接把每个工具写入模型工具目录。
  - `McpToolExecutor.execute()`：按模型工具名路由。
  - `RoutingToolExecutor`：本地工具与 MCP 工具的二分路由。
- `app/src/main/kotlin/io/github/mangi/eta/agent/mcp/McpHttpClient.kt`
  - HTTP JSON-RPC、SSE、分页、大小限制。
- `app/src/main/kotlin/io/github/mangi/eta/data/model/McpServer.kt`
  - `McpServerSetting` 只有 `url`、`protocolMode`、`authorizationType`。
- `app/src/main/kotlin/io/github/mangi/eta/ui/screens/mcp/McpServersScreen.kt`
  - 添加服务器只填名称、URL、Bearer Token。
- `app/src/main/kotlin/io/github/mangi/eta/agent/runtime/AgentRuntimeRunExecutor.kt`
  - `buildRunTools()`：把 MCP 工具与本地工具合并。
- `app/src/main/kotlin/io/github/mangi/eta/agent/terminal/linux/PinnedLinuxToolInstaller.kt`
  - `NODE_VERSION = "26.8.1"`。
- `app/src/main/kotlin/io/github/mangi/eta/agent/terminal/ShellProcessSupervisor.kt`
  - 现有 shell 启动器会追加 `eta_status`/`wait`，不能直接用于 stdio MCP。

---

## 4. 目标架构

```text
                         ┌─────────────────────────────┐
                         │           Model              │
                         └──────────────┬──────────────┘
                                        │ tool calls
              ┌─────────────────────────┼─────────────────────────┐
              │                         │                         │
     mcp_search_tools          mcp_call_tool             rea_search_tools / rea_call_tool
              │                         │                         │
              └─────────────┬───────────┘                         │
                            │                                     │
                    ┌───────▼────────┐                   ┌────────▼─────────┐
                    │ McpToolRouter  │                   │ ReaRuntimeManager│
                    │  (Eta2 新增)   │                   │  (Eta2 新增)     │
                    └───────┬────────┘                   └────────┬─────────┘
                            │                                     │
              ┌─────────────┴─────────────┐               ┌────────▼─────────┐
              │                           │               │ McpStdioClient   │
      ┌───────▼────────┐        ┌─────────▼───────┐       │ (Eta2 新增)      │
      │ McpRunSnapshot │        │ McpHttpClient   │       └────────┬─────────┘
      │ (HTTP MCP 工具)│        │ (HTTP MCP 调用) │                │
      └────────────────┘        └─────────────────┘       ┌────────▼─────────┐
                                                          │ node rea.mjs mcp │
                                                          │ (Linux 环境)     │
                                                          └──────────────────┘
```

### 4.1 工具暴露模式

新增全局设置 `MCP 工具暴露方式`：

| 模式 | 行为 | 适用场景 |
| --- | --- | --- |
| `direct` | 保持现状，所有启用工具直接进入模型目录 | 工具很少（≤ 12） |
| `search` | 只暴露 `mcp_search_tools` + `mcp_call_tool` | 大型 MCP 目录 |
| `auto`（默认） | 工具总数 ≤ 16 直接暴露；> 16 自动切换搜索模式 | 兼顾兼容性与上下文 |

REA 工具始终走搜索模式，因为 207 个工具不可能直接暴露。

### 4.2 搜索结果格式

`mcp_search_tools` 返回：

```json
{
  "totalTools": 207,
  "matches": 3,
  "offset": 0,
  "nextOffset": null,
  "tools": [
    {
      "name": "inspect_android_package",
      "title": "Inspect Android package",
      "description": "...",
      "inputSchema": { "...": "..." }
    }
  ]
}
```

`mcp_call_tool` 按 `name` 精确匹配，不允许模糊调用；参数必须符合 `inputSchema`。

---

## 5. 分阶段计划

### Phase 0：准备（0.5 天）

- [x] 确认 REA 6.10.1 的 MIT 许可证与 NOTICE 可以随 Eta2 分发。
- [x] 确认 Node 24.22.1 的架构包（arm64-v8a / x86_64）与校验值。
- [ ] 准备测试样本：一个普通 APK、一个加固 APK、一个 ELF、一个 JS 项目。
- [ ] 在 `eta2` 分支上建立 `feature/rea-mcp` 本地分支（不推送）。

### Phase 1：MCP 搜索 + 调用元工具（1–2 天）

目标：不改变现有 HTTP MCP 行为的前提下，让大型工具目录可被完整调用。

- [x] 在 `McpRunSnapshot` 中新增 `search(query, offset, limit)`：
  - [x] 按 `name`、`title`、`description` 做大小写不敏感匹配。
  - [x] 支持空 `query` 分页。
  - [x] 返回 `totalTools`、`matches`、`offset`、`nextOffset`、`tools[]`。
- [x] 在 `McpToolExecutor` 中新增 `searchTools()` 与 `callByName()`：
  - [x] `callByName()` 按 `McpRunTool.modelName` 或原始 `definition.name` 精确解析。
  - [x] 检查 `enabledToolNames`，关闭的工具返回 `TOOL_DISABLED`。
  - [x] 复用现有 `callTool()` 与结果适配。
- [x] 在 `RoutingToolExecutor` 中路由 `mcp_search_tools` / `mcp_call_tool`。
- [x] 在 `buildRunTools()` 中按暴露模式追加两个 Schema。
- [x] 在 `Prefs` 中新增 `mcpToolExposureMode`（`direct` / `search` / `auto`）。
- [x] 在 MCP 设置页新增「工具暴露方式」选择器，并说明三种模式的区别。
- [x] 单元测试：
  - [x] 搜索匹配、分页、空查询。
  - [x] 名称解析与禁用工具拒绝。
  - [x] `direct` 模式回归：小目录仍直接暴露。
- [x] 回归测试：现有 HTTP MCP 服务器（含旧版协议）仍可调用。

### Phase 2：REA 6.10.1 stdio 接入（3–5 天）

目标：在 Eta2 内置 REA，并让模型通过两个元工具完整调用。

#### 2.1 运行时打包与安装

- [x] 将 `rea-runtime-6.10.1.tar.xz`（20 MB）放入 `app/src/main/assets/rea/`，附 `LICENSE`。
- [x] 新增 `ReaRuntimeInstaller`：
  - [x] 从 assets 复制到 `filesDir/rea/runtime-6.10.1.tar.xz`。
  - [x] 校验 SHA-256 `b8f9e923...`。
  - [x] 解压到 `filesDir/rea/runtime/`。
  - [x] 安装到 Linux 环境 `/opt/eta-rea/runtime/`：PRoot 直接解压；Root/chroot 的 rootfs 归 root 所有，先解压到 App 缓存再通过 su 复制（v4.1.1 修复）。
  - [x] 写入版本标记，支持升级时替换。
- [x] 新增 `ReaRuntimeManager`：
  - [x] 状态：以 `Status(linuxReady, runtimeVersion, nodeReady, running)` 表示（未安装 / 缺 Node / 就绪 / 运行中）。
  - [x] 首次调用时懒启动，避免每次对话都启动 Node。
  - [x] 单例 + 互斥锁，防止重复进程。
  - [x] 空闲 10 分钟自动停止；应用进入后台时按需停止。
  - [x] 进程崩溃自动重启一次，保留 stderr 尾部。
- [x] 新增 `McpStdioClient`（通用，可复用）：
  - [x] `Process` 包装、stdin 写入、stdout/stderr 读取线程。
  - [x] JSON-RPC 2.0 换行分帧。
  - [x] 请求 id → `CompletableFuture` 映射。
  - [x] `initialize` / `tools/list` / `tools/call`。
  - [x] 180 秒超时、取消、关闭时清理。
  - [x] 协议版本 `2026-07-28`，clientInfo `Eta2`。

#### 2.2 环境准备

- [x] 将 `PinnedLinuxToolInstaller.NODE_VERSION` 从 `26.8.1` 升级到 `24.22.1`（REA 支持，且 Melon Code 实测使用）。
- [x] 保留 `26.12.1+` 作为可选分支；安装前检查 `node --version` 是否满足 REA 的 engines。
- [x] Alpine 补充 musl 版 Node 24.22.1；REA 启动时优先使用 `/opt/eta/node/*/bin`，避免系统旧版 Node 抢占 PATH。
- [x] 新增 `ReaJadxProvider`：
  - [x] 下载 `jadx-headless-mcp-0.7.1-all.jar` 到 `/opt/eta-rea/providers/`。
  - [x] 校验 SHA-256（参考 REA 官方文档固定值）。
  - [x] 检测 `/usr/bin/javac`，推导 `JAVA_HOME`。
  - [x] 缺失时返回明确错误码，不静默失败。
- [x] 启动脚本参考 Melon Code：

```sh
set -e
umask 077
mkdir -p /opt/eta-rea/tmp
export TMPDIR=/opt/eta-rea/tmp
export REA_JADX_MCP_JAR='/opt/eta-rea/providers/jadx-headless-mcp-0.7.1-all.jar'
if [ -x /usr/bin/javac ]; then
    rea_java_binary="$(readlink -f /usr/bin/javac)"
    export JAVA_HOME="${rea_java_binary%/bin/javac}"
fi
cd /workspace
exec node /opt/eta-rea/runtime/scripts/rea.mjs mcp
```

#### 2.3 模型工具

- [x] 新增 `rea_search_tools`：
  - [x] 参数：`query`、`offset`、`limit`（1–10）。
  - [x] 首次调用时 `tools/list` 并缓存；缓存失效后重新拉取。
  - [x] 返回 `name`、`title`、`description`、`inputSchema`。
  - [x] 支持 `totalTools`、`matches`、`nextOffset`。
- [x] 新增 `rea_call_tool`：
  - [x] 参数：`name`、`arguments`。
  - [x] 精确匹配工具名。
  - [x] 调用前检查 Linux 环境、Node、JADX/JDK。
  - [x] 保留 `content`、`structuredContent`、`isError`、`Evidence`、`limitations`、`unknowns`。
  - [x] 结果超过 64 KB 时分页或摘要，不静默丢弃 Evidence。
- [x] 在 `buildRunTools()` 中按 REA 开关追加两个 Schema。
- [x] 在设置页新增「内置 REA」卡片：
  - [x] 版本、状态、安装/更新按钮。
  - [x] 依赖检查结果（Linux 环境、Node、JDK、JADX）。
  - [x] 一键安装缺失组件。
  - [x] 明确提示：REA 只做静态分析，不运行目标 APK。

#### 2.4 测试

- [x] `McpStdioClientTest`：用本地假进程模拟 initialize/tools/list/tools/call、超时、关闭。
- [x] `ReaRuntimeInstallerTest`：版本标记与入口脚本校验（SHA-256 与解压由真实 20 MB 资产在真机安装时覆盖）。
- [x] `ReaToolCatalogTest`：搜索排序、分页、多关键词匹配。
- [x] `ReaNodeRequirementTest`：REA engines 版本范围判定。
- [ ] 真机测试：Alpine + Debian、arm64、Root/proot 两种后端。
- [ ] 回归：现有 HTTP MCP、本地工具、Skills、压缩、续聊。

### Phase 3：通用 MCP 增强（可选，2–3 天）

- [ ] MCP 服务器支持 stdio 配置：`command`、`args`、`env`、`cwd`。
- [ ] OAuth 2.1 授权流程（参考 dsh-Go 的 MCP 管理器）。
- [ ] 从 Codex / Claude Code 配置导入 MCP 服务器。
- [ ] 支持 MCP `resources/list`、`resources/read`、`prompts/list`、`prompts/get`。
- [ ] 每个服务器独立超时、重连、工具开关。
- [ ] MCP 调用追踪与统计（调用次数、耗时、错误率）。

### Phase 4：APK/DEX 数据工具链（可选，3–5 天）

- [ ] 评估并打包 `apktool`、`aapt2`、`apksigner`、`smali/baksmali`（参考 Melon Code 的 `android_apk_tools`）。
- [ ] 新增本地工具：
  - [ ] `inspect_apk`：包名、版本、权限、组件、签名、DEX 列表。
  - [ ] `decode_android_resources`：解码 `AndroidManifest.xml`、`resources.arsc`。
  - [ ] `disassemble_dex`：DEX → Smali。
  - [ ] `rebuild_apk`：重打包、对齐、签名。
- [ ] 内置逆向 Skills（可选，先做 10–20 个高价值技能，附中文说明）。
- [ ] 与 REA 的 Android 工具去重：REA 负责深度分析，本地工具负责快速查看。

### Phase 5：编排与上下文优化（可选）

- [ ] 只读工具并行调用（例如同时读多个文件/多个 MCP 搜索）。
- [ ] 工具结果缓存（同一 run 内相同参数复用）。
- [ ] 工具结果摘要与分页，避免 64 KB 截断。
- [ ] 按工具风险分级：只读自动放行，写入/破坏性操作确认。
- [ ] 调用链追踪 UI：展示本次对话用了哪些工具、耗时、错误。

---

## 6. 验收标准

### Phase 1

- [ ] 一个 207 工具的 MCP 服务器，模型只看到 2 个元工具（搜索模式）。
- [ ] `mcp_search_tools` 能在 2 轮内找到 `inspect_android_package` 并返回完整 Schema。
- [ ] `mcp_call_tool` 能按名称调用，禁用工具返回 `TOOL_DISABLED`。
- [ ] `direct` 模式下，≤ 16 个工具的服务器行为与当前版本一致。
- [ ] 现有 HTTP MCP 单测全部通过。

### Phase 2

- [ ] 首次启用 REA 后，应用能自动解压、校验、启动 `node rea.mjs mcp`。
- [ ] `rea_search_tools` 返回 REA 真实工具目录（≥ 200 个）。
- [ ] `rea_call_tool` 能调用 `inspect_android_package` 分析一个 APK。
- [ ] 缺少 Node/JDK/JADX 时，错误信息明确指出缺什么、怎么装。
- [ ] REA 进程在空闲 10 分钟后自动退出，不残留 Node 进程。
- [ ] 现有 HTTP MCP、本地工具、Skills、压缩、续聊全部回归通过。

### Phase 3/4

- [ ] stdio MCP 服务器可通过设置页添加、测试、启停。
- [ ] OAuth 服务器完成一次授权并成功调用工具。
- [ ] APK 工具能解析 manifest、DEX、资源并重建签名 APK。

---

## 7. 风险与兼容性

| 风险 | 影响 | 缓解措施 |
| --- | --- | --- |
| APK 体积增加 20 MB（REA）+ 16 MB（可选 APK 工具） | 下载/安装变大 | REA 可改为首次启用时下载；APK 工具放在可选包 |
| Node 版本不匹配 | REA 启动失败 | 固定 24.22.1；启动前检查 `node --version`；保留 26.12.1+ 分支 |
| REA 分析耗时 | 单次调用可能 1–3 分钟 | 180 秒超时；支持取消；提示用户缩小目标 |
| proot 性能 | 大型 APK 分析慢 | 优先 root/chroot；proot 下限制并发；显示进度 |
| 内存占用 | 低端手机 OOM | 限制 REA 进程内存；空闲自动停止；失败时降级为错误提示 |
| 安全 | REA 可分析任意文件 | 仅用户主动触发；不自动分析未选择文件；明确静态分析边界 |
| 许可证 | 分发合规 | REA MIT、JADX Apache-2.0、apktool Apache-2.0 等，统一写入 `THIRD_PARTY_NOTICES.md` |
| 上游同步冲突 | 合并 Eta 上游时冲突 | 新增文件优先；对现有文件只做最小插入点；用独立提交 |

---

## 8. 立即可执行的 Quick Win

如果只想先做一件事，建议先做 **Phase 1（MCP 搜索 + 调用）**：

- 不需要下载 REA，不增加 APK 体积。
- 不改变现有小工具目录的行为（`auto` 模式）。
- 直接解决「大型 MCP 目录被 64 个上限截断」的问题。
- 为 Phase 2 的 REA 接入铺好路由与 Schema 基础设施。

预计 1–2 天可完成并随 v4.1.0-eta2 发布。

---

## 9. 版本建议

| 版本 | 内容 |
| --- | --- |
| `v4.1.0-eta2` | Phase 1 + Phase 2（REA 搜索/调用 + 自动环境准备） |
| `v4.2.0-eta2` | Phase 3（通用 stdio MCP、OAuth、导入） |
| `v4.3.0-eta2` | Phase 4（APK/DEX 数据工具链、逆向 Skills） |
| `v4.4.0-eta2` | Phase 5（并行、缓存、调用追踪） |

---

## 10. 参考项目关键证据

- `assets/rea/rea-runtime-6.10.1.tar.xz`，20 MB，SHA-256 `b8f9e923...`。
- `assets/rea/LICENSE`：MIT，Copyright (c) 2026 morluto。
- Node `24.22.1`：APK 内 `node-v24.22.1-linux-` 下载地址。
- REA 启动命令：`node /opt/melon-rea/runtime/scripts/rea.mjs mcp`。
- stdio 客户端：`r83`，JSON-RPC 2.0，换行分帧，180 秒超时。
- 工具 Schema：`rea_search_tools`（limit ≤ 10）、`rea_call_tool`（name + arguments）。
- 通用 MCP：`mcp_search_tools`（limit ≤ 5）、`mcp_call_tool`。
- Android 工具自动准备：JADX MCP JAR + `javac` → `JAVA_HOME`。
