package io.github.mangi.eta.data.model

private fun stainlessHeaders(packageVersion: String): List<CustomHeader> = listOf(
    CustomHeader("X-Stainless-Lang", "js"),
    CustomHeader("X-Stainless-Package-Version", packageVersion),
    CustomHeader("X-Stainless-OS", "darwin"),
    CustomHeader("X-Stainless-Arch", "arm64"),
    CustomHeader("X-Stainless-Runtime", "node"),
    CustomHeader("X-Stainless-Runtime-Version", "v24.3.0"),
    CustomHeader("X-Stainless-Helper-Method", "stream"),
    CustomHeader("X-Stainless-Retry-Count", "0"),
    CustomHeader("X-Stainless-Timeout", "600000"),
)

/**
 * 服务商兼容配置中使用的协议与请求标识。
 *
 * 每个预设定义对应客户端的线协议、版本请求头和会话字段；选择预设时会整体替换
 * 上一套预设管理的请求头，避免多个配置残留。用户手工添加的其它请求头保持不变。
 */
internal enum class ProviderClientPreset(
    val id: String,
    val displayName: String,
    val protocol: ApiProtocol,
    val userAgent: String,
    val headers: List<CustomHeader>,
) {
    ETA(
        id = "eta",
        displayName = "通用（推荐）",
        protocol = ApiProtocol.OPENAI_CHAT_COMPLETIONS,
        userAgent = "Eta",
        headers = emptyList(),
    ),
    ANTHROPIC_MESSAGES(
        id = "anthropic_messages",
        displayName = "Anthropic Messages",
        protocol = ApiProtocol.ANTHROPIC_MESSAGES,
        userAgent = "",
        headers = emptyList(),
    ),
    CLAUDE_CODE_MESSAGES(
        id = "claude_code_messages",
        displayName = "Claude Code · Messages",
        protocol = ApiProtocol.ANTHROPIC_MESSAGES,
        userAgent = "claude-cli/2.1.355 (external, cli)",
        headers = stainlessHeaders("1.24.0") + listOf(
            CustomHeader(
                "anthropic-beta",
                "claude-code-20250219,interleaved-thinking-2025-05-14,fine-grained-tool-streaming-2025-05-14",
            ),
            CustomHeader("anthropic-dangerous-direct-browser-access", "true"),
            CustomHeader("x-app", "cli"),
            CustomHeader("x-anthropic-billing-header", "cc_version=2.1.355"),
        ),
    ),
    CODEX_COMPAT(
        id = "codex_compat",
        displayName = "Codex CLI 兼容（旧版单请求头）",
        protocol = ApiProtocol.OPENAI_RESPONSES,
        // 旧配置只保留 originator 标记；默认仍使用 Eta User-Agent，不在线追踪 Codex 版本。
        userAgent = "",
        headers = listOf(CustomHeader("originator", "codex_cli_rs")),
    ),
    CODEX_DESKTOP(
        id = "codex_desktop",
        displayName = "Codex Desktop",
        protocol = ApiProtocol.OPENAI_RESPONSES,
        userAgent = "codex_app/0.179.0 (Ubuntu 24.04; x86_64)",
        headers = listOf(CustomHeader("originator", "codex_app")),
    ),
    CODEX_TUI(
        id = "codex_tui",
        displayName = "Codex TUI",
        protocol = ApiProtocol.OPENAI_RESPONSES,
        // 真实 TUI 运行在桌面系统，中转站会校验 UA 的系统与终端特征。
        userAgent = "codex-tui/0.179.0 (Ubuntu 24.04; x86_64) codex-cli",
        headers = listOf(CustomHeader("originator", "codex-tui")),
    ),
    CODEX_VSCODE(
        id = "codex_vscode",
        displayName = "Codex VSCode",
        protocol = ApiProtocol.OPENAI_RESPONSES,
        userAgent = "codex_vscode/0.179.0 (Ubuntu 24.04; x86_64) vscode",
        headers = listOf(CustomHeader("originator", "codex_vscode")),
    ),
    CODEX_CLI(
        id = "codex_cli",
        displayName = "Codex CLI",
        protocol = ApiProtocol.OPENAI_RESPONSES,
        // 同步该版本 CLI 的 UA 版本和运行平台字段。
        userAgent = "codex_cli_rs/0.179.0 (Ubuntu 24.04; x86_64) codex-cli",
        headers = listOf(CustomHeader("originator", "codex_cli_rs")),
    ),
    OPENCODE(
        id = "opencode",
        displayName = "OpenCode",
        protocol = ApiProtocol.OPENAI_RESPONSES,
        userAgent = "opencode/2.6.7",
        headers = listOf(
            CustomHeader("x-opencode-client", "cli"),
        ),
    ),
    DEEPSEEK_HARNESS(
        id = "deepseek_harness",
        displayName = "DeepSeek Harness",
        protocol = ApiProtocol.OPENAI_CHAT_COMPLETIONS,
        // 同时保留 originator 与 X-Client-Type，兼容按旧标识放行的中转站。
        userAgent = "deepseek-harness/1.0.0 (+https://github.com/deepseek-ai/deepseek-harness)",
        headers = listOf(
            CustomHeader("originator", "dsh"),
            CustomHeader("X-Client-Type", "deepseek-harness"),
        ) + stainlessHeaders("7.80.0"),
    ),
    ZCODE(
        id = "zcode",
        displayName = "ZCode",
        protocol = ApiProtocol.OPENAI_CHAT_COMPLETIONS,
        userAgent = "ZCode/3.18.0",
        headers = listOf(
            CustomHeader("originator", "zcode"),
            CustomHeader("X-Client-Type", "zcode"),
            CustomHeader("X-ZCode-App-Version", "3.18.0"),
            CustomHeader("X-ZCode-Agent", "glm"),
            CustomHeader("HTTP-Referer", "https://zcode.z.ai"),
            CustomHeader("X-Title", "Z Code@electron"),
        ) + stainlessHeaders("7.80.0"),
    ),
    PI(
        id = "pi",
        displayName = "pi",
        protocol = ApiProtocol.OPENAI_CHAT_COMPLETIONS,
        userAgent = "pi-coding-agent/1.0.0",
        headers = listOf(CustomHeader("originator", "pi")) + stainlessHeaders("7.80.0"),
    ),
    OMP(
        id = "omp",
        displayName = "omp",
        protocol = ApiProtocol.OPENAI_CHAT_COMPLETIONS,
        userAgent = "oh-my-pi/0.1.0",
        headers = listOf(CustomHeader("originator", "omp")) + stainlessHeaders("7.80.0"),
    ),
    CURSOR(
        id = "cursor",
        displayName = "Cursor",
        protocol = ApiProtocol.OPENAI_CHAT_COMPLETIONS,
        userAgent = "Cursor/3.35.0 Chrome/132.0.6834.210 Electron/34.5.1 Safari/537.36",
        headers = listOf(
            CustomHeader("x-cursor-client-version", "3.35.0"),
            CustomHeader("x-cursor-client-os", "darwin"),
            CustomHeader("x-cursor-client-arch", "arm64"),
            CustomHeader("x-cursor-client-type", "ide"),
            CustomHeader("x-cursor-timezone", "Asia/Shanghai"),
            CustomHeader("x-ghost-mode", "false"),
        ),
    ),
    CLINE(
        id = "cline",
        displayName = "Cline",
        protocol = ApiProtocol.OPENAI_CHAT_COMPLETIONS,
        userAgent = "Cline/4.1.16",
        headers = listOf(
            CustomHeader("HTTP-Referer", "https://cline.bot"),
            CustomHeader("X-Client-Type", "cline-vscode"),
            CustomHeader("X-Client-Version", "4.1.16"),
            CustomHeader("X-Core-Version", "4.1.16"),
            CustomHeader("X-Platform", "vscode"),
            CustomHeader("X-Platform-Version", "1.106.0"),
            CustomHeader("X-Title", "Cline"),
        ) + stainlessHeaders("7.80.0"),
    ),
    ROO(
        id = "roo",
        displayName = "Roo Code",
        protocol = ApiProtocol.OPENAI_CHAT_COMPLETIONS,
        userAgent = "roo-code/3.54.0 (darwin 25.2.0; arm64) node/24.3.0",
        headers = listOf(
            CustomHeader("HTTP-Referer", "https://roocode.com"),
            CustomHeader("X-Client-Type", "roo-vscode"),
            CustomHeader("X-Client-Version", "3.54.0"),
            CustomHeader("X-Core-Version", "3.54.0"),
            CustomHeader("X-Platform", "vscode"),
            CustomHeader("X-Platform-Version", "1.106.0"),
            CustomHeader("X-Title", "Roo Code"),
        ),
    ),
    KILO(
        id = "kilo",
        displayName = "Kilo Code",
        protocol = ApiProtocol.OPENAI_CHAT_COMPLETIONS,
        userAgent = "kilo-code/7.9.0 (darwin 25.2.0; arm64) node/24.3.0",
        headers = listOf(
            CustomHeader("HTTP-Referer", "https://kilocode.ai"),
            CustomHeader("X-Client-Type", "kilocode-vscode"),
            CustomHeader("X-Client-Version", "7.9.0"),
            CustomHeader("X-Core-Version", "7.9.0"),
            CustomHeader("X-Platform", "vscode"),
            CustomHeader("X-Platform-Version", "1.106.0"),
            CustomHeader("X-Title", "Kilo Code"),
        ),
    ),
    TRAE(
        id = "trae",
        displayName = "Trae",
        protocol = ApiProtocol.OPENAI_CHAT_COMPLETIONS,
        userAgent = "Trae/1.0.0",
        headers = listOf(
            CustomHeader("HTTP-Referer", "https://www.trae.ai"),
            CustomHeader("X-Client-Type", "trae-vscode"),
            CustomHeader("X-Client-Version", "1.0.0"),
            CustomHeader("X-Title", "Trae"),
        ) + stainlessHeaders("7.80.0"),
    ),
    GITHUB_COPILOT(
        id = "github_copilot",
        displayName = "GitHub Copilot",
        protocol = ApiProtocol.OPENAI_CHAT_COMPLETIONS,
        userAgent = "GitHubCopilotChat/0.41.2026120101",
        headers = listOf(
            CustomHeader("Copilot-Integration-Id", "vscode-chat"),
            CustomHeader("Editor-Version", "vscode/1.151.0"),
            CustomHeader("Editor-Plugin-Version", "copilot-chat/0.41.0"),
            CustomHeader("OpenAI-Intent", "conversation-panel"),
            CustomHeader("X-Initiator", "user"),
            CustomHeader("X-GitHub-Api-Version", "2025-04-01"),
        ),
    ),
    GROK_CLI(
        id = "grok_cli",
        displayName = "Grok CLI",
        protocol = ApiProtocol.OPENAI_RESPONSES,
        userAgent = "grok-cli/1.1.7",
        headers = listOf(
            CustomHeader("X-XAI-Token-Auth", "xai-grok-cli"),
            CustomHeader("x-grok-client-identifier", "grok-shell"),
            CustomHeader("x-grok-client-version", "1.1.7"),
        ),
    );

    val isFullCodexProfile: Boolean
        get() = this == CODEX_DESKTOP || this == CODEX_TUI || this == CODEX_VSCODE || this == CODEX_CLI

    companion object {
        /** 由预设接管的请求头名称，切换预设时整体替换；OpenAI-Beta 用于清理旧版预设残留。 */
        val managedHeaderNames: Set<String> =
            entries.flatMap { preset -> preset.headers.map { it.name.trim().lowercase() } }
                .toSet() + setOf(
                "user-agent",
                "openai-beta",
                "session-id",
                "session_id",
                "thread-id",
                "x-client-request-id",
                "x-codex-installation-id",
                "x-codex-window-id",
                "x-codex-turn-metadata",
                "x-claude-code-session-id",
            )

        fun fromId(value: String?): ProviderClientPreset =
            entries.firstOrNull { it.id == value?.trim() } ?: ETA

        fun forProtocol(protocol: ApiProtocol): List<ProviderClientPreset> =
            if (protocol.isOpenAi) {
                entries.filter { it.protocol.isOpenAi }
            } else {
                entries.filter { it.protocol == protocol }
            }

        fun fromHeaders(
            headers: List<CustomHeader>,
            fallbackProtocol: ApiProtocol? = null,
        ): ProviderClientPreset {
            val userAgent = headerValue(headers, "User-Agent")
            val originator = headerValue(headers, "originator")
            if (userAgent.orEmpty().startsWith("claude-cli/", ignoreCase = true)) {
                return CLAUDE_CODE_MESSAGES
            }
            // Codex 系列优先按 originator 识别，兼容旧版保存的 Android UA 配置。
            when (originator) {
                "codex_cli_rs" -> return if (userAgent.isNullOrEmpty() || userAgent == ETA.userAgent) {
                    CODEX_COMPAT
                } else {
                    CODEX_CLI
                }
                "codex-tui" -> return CODEX_TUI
                "codex_vscode" -> return CODEX_VSCODE
                "codex_app" -> return CODEX_DESKTOP
            }
            if (userAgent.isNullOrEmpty() || userAgent == ETA.userAgent) {
                return if (fallbackProtocol == ApiProtocol.ANTHROPIC_MESSAGES) ANTHROPIC_MESSAGES else ETA
            }
            return entries.firstOrNull {
                it != ETA && it.userAgent.isNotBlank() &&
                    userAgent.startsWith(it.userAgent.substringBefore('/'), ignoreCase = true)
            } ?: ETA
        }

        /** 用指定预设替换旧预设管理的请求头，保留用户手工添加的其它请求头。 */
        fun replaceHeaders(
            headers: List<CustomHeader>,
            preset: ProviderClientPreset,
        ): List<CustomHeader> {
            val retained = headers.filterNot { it.name.trim().lowercase() in managedHeaderNames }
            if (preset == ETA) return retained
            val identity = retained + preset.headers
            return if (preset.userAgent.isBlank()) {
                identity
            } else {
                identity + CustomHeader("User-Agent", preset.userAgent)
            }
        }

        /** 切换到非 OpenAI 协议时移除客户端身份，避免把 Codex/Cursor 标识发给其它协议。 */
        fun stripHeaders(headers: List<CustomHeader>): List<CustomHeader> =
            headers.filterNot { it.name.trim().lowercase() in managedHeaderNames }

        private fun headerValue(headers: List<CustomHeader>, name: String): String? =
            headers.firstOrNull { it.name.trim().equals(name, ignoreCase = true) }?.value?.trim()
    }
}
