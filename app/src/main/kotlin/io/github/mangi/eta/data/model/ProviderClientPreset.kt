package io.github.mangi.eta.data.model

/**
 * 中转站按客户端身份放行 OpenAI 模型时使用的请求标识。
 *
 * 每个预设同时定义 User-Agent、身份请求头以及该客户端实际使用的线协议；选择预设时会整体替换
 * 上一套预设管理的请求头，避免不同客户端的标识互相污染。用户手工添加的其它请求头保持不变。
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
    CODEX_COMPAT(
        id = "codex_compat",
        displayName = "Codex CLI 兼容（旧版单请求头）",
        protocol = ApiProtocol.OPENAI_RESPONSES,
        // 保存时只保留最小身份头，请求时由运行时补齐最新版 Codex User-Agent；
        // Keyruo 等站点会校验版本，旧版 0.150.x 已返回 403 client_not_allowed。
        userAgent = "",
        headers = listOf(CustomHeader("originator", "codex_cli_rs")),
    ),
    CODEX_DESKTOP(
        id = "codex_desktop",
        displayName = "Codex Desktop",
        protocol = ApiProtocol.OPENAI_RESPONSES,
        userAgent = "codex_app/1.2026.0628 (Windows NT 10.0; Win64; x64)",
        headers = listOf(CustomHeader("originator", "codex_app")),
    ),
    CODEX_TUI(
        id = "codex_tui",
        displayName = "Codex TUI",
        protocol = ApiProtocol.OPENAI_RESPONSES,
        // 真实 TUI 运行在桌面系统，中转站会校验 UA 的系统与终端特征。
        userAgent = "codex-tui/0.177.4 (Windows 11; x86_64) codex-cli",
        headers = listOf(CustomHeader("originator", "codex-tui")),
    ),
    CODEX_VSCODE(
        id = "codex_vscode",
        displayName = "Codex VSCode",
        protocol = ApiProtocol.OPENAI_RESPONSES,
        userAgent = "codex_vscode/0.177.4 (Windows 11; x86_64) vscode",
        headers = listOf(CustomHeader("originator", "codex_vscode")),
    ),
    CODEX_CLI(
        id = "codex_cli",
        displayName = "Codex CLI",
        protocol = ApiProtocol.OPENAI_RESPONSES,
        // 与官方 CLI 的 UA 形状保持一致，避免被中转站判定为伪造客户端。
        userAgent = "codex_cli_rs/0.177.4 (Windows 11; x86_64) codex-cli",
        headers = listOf(CustomHeader("originator", "codex_cli_rs")),
    ),
    OPENCODE(
        id = "opencode",
        displayName = "OpenCode",
        protocol = ApiProtocol.OPENAI_RESPONSES,
        userAgent = "opencode/2.4.0",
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
        ),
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
        ),
    ),
    PI(
        id = "pi",
        displayName = "pi",
        protocol = ApiProtocol.OPENAI_CHAT_COMPLETIONS,
        userAgent = "pi-coding-agent/1.0",
        headers = listOf(CustomHeader("originator", "pi")),
    ),
    OMP(
        id = "omp",
        displayName = "omp",
        protocol = ApiProtocol.OPENAI_CHAT_COMPLETIONS,
        userAgent = "omp/1.0.0",
        headers = listOf(CustomHeader("originator", "omp")),
    ),
    CURSOR(
        id = "cursor",
        displayName = "Cursor",
        protocol = ApiProtocol.OPENAI_CHAT_COMPLETIONS,
        userAgent = "Cursor/1.2.2 Chrome/132.0.6834.210 Electron/34.5.1 Safari/537.36",
        headers = listOf(
            CustomHeader("x-cursor-client-version", "1.2.2"),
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
        ),
    ),
    ROO(
        id = "roo",
        displayName = "Roo Code",
        protocol = ApiProtocol.OPENAI_CHAT_COMPLETIONS,
        userAgent = "RooCode/3.54.0",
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
        userAgent = "KiloCode/7.0.0",
        headers = listOf(
            CustomHeader("HTTP-Referer", "https://kilocode.ai"),
            CustomHeader("X-Client-Type", "kilocode-vscode"),
            CustomHeader("X-Client-Version", "7.0.0"),
            CustomHeader("X-Core-Version", "7.0.0"),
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
            CustomHeader("X-Client-Type", "trae-vscode"),
            CustomHeader("X-Client-Version", "1.0.0"),
            CustomHeader("X-Title", "Trae"),
        ),
    ),
    GITHUB_COPILOT(
        id = "github_copilot",
        displayName = "GitHub Copilot",
        protocol = ApiProtocol.OPENAI_CHAT_COMPLETIONS,
        userAgent = "GitHubCopilotChat/0.26.7",
        headers = listOf(
            CustomHeader("Copilot-Integration-Id", "vscode-chat"),
            CustomHeader("Editor-Version", "vscode/1.95.0"),
            CustomHeader("Editor-Plugin-Version", "copilot-chat/0.26.7"),
            CustomHeader("OpenAI-Intent", "conversation-panel"),
            CustomHeader("X-GitHub-Api-Version", "2025-04-01"),
        ),
    ),
    GROK_CLI(
        id = "grok_cli",
        displayName = "Grok CLI",
        protocol = ApiProtocol.OPENAI_RESPONSES,
        userAgent = "grok-shell/1.0.77 (macos; aarch64)",
        headers = listOf(
            CustomHeader("X-XAI-Token-Auth", "xai-grok-cli"),
            CustomHeader("x-grok-client-identifier", "grok-shell"),
            CustomHeader("x-grok-client-version", "1.0.77"),
        ),
    );

    companion object {
        /** 由预设接管的请求头名称，切换预设时整体替换；OpenAI-Beta 用于清理旧版预设残留。 */
        val managedHeaderNames: Set<String> =
            entries.flatMap { preset -> preset.headers.map { it.name.trim().lowercase() } }
                .toSet() + setOf("user-agent", "openai-beta")

        fun fromId(value: String?): ProviderClientPreset =
            entries.firstOrNull { it.id == value?.trim() } ?: ETA

        fun fromHeaders(headers: List<CustomHeader>): ProviderClientPreset {
            val userAgent = headerValue(headers, "User-Agent")
            val originator = headerValue(headers, "originator")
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
            if (userAgent.isNullOrEmpty()) return ETA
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
