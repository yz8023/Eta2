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
        displayName = "Eta（默认）",
        protocol = ApiProtocol.OPENAI_CHAT_COMPLETIONS,
        userAgent = "Eta",
        headers = emptyList(),
    ),
    CODEX_DESKTOP(
        id = "codex_desktop",
        displayName = "Codex Desktop",
        protocol = ApiProtocol.OPENAI_RESPONSES,
        userAgent = "codex_app/1.2026.0628 (Windows NT 10.0; Win64; x64)",
        headers = listOf(CustomHeader("Originator", "codex_app")),
    ),
    CODEX_TUI(
        id = "codex_tui",
        displayName = "Codex TUI",
        protocol = ApiProtocol.OPENAI_RESPONSES,
        userAgent = "codex-tui/0.150.0 (Android 16; arm64-v8a) xterm-256color",
        headers = listOf(CustomHeader("Originator", "codex-tui")),
    ),
    CODEX_VSCODE(
        id = "codex_vscode",
        displayName = "Codex VSCode",
        protocol = ApiProtocol.OPENAI_RESPONSES,
        userAgent = "codex_vscode/0.150.0 (Android 16; arm64-v8a) vscode",
        headers = listOf(CustomHeader("Originator", "codex_vscode")),
    ),
    CODEX_CLI(
        id = "codex_cli",
        displayName = "Codex CLI",
        protocol = ApiProtocol.OPENAI_RESPONSES,
        userAgent = "codex_cli_rs/0.150.0 (Android 16; arm64-v8a) xterm-256color",
        headers = listOf(
            CustomHeader("Originator", "codex_cli_rs"),
            CustomHeader("OpenAI-Beta", "responses=experimental"),
        ),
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
        userAgent = "dsh/1.0.0",
        headers = listOf(
            CustomHeader("Originator", "dsh"),
            CustomHeader("X-Client-Type", "deepseek-harness"),
        ),
    ),
    ZCODE(
        id = "zcode",
        displayName = "ZCode",
        protocol = ApiProtocol.OPENAI_CHAT_COMPLETIONS,
        userAgent = "zcode/4.0.0",
        headers = listOf(
            CustomHeader("Originator", "zcode"),
            CustomHeader("X-Client-Type", "zcode"),
        ),
    ),
    PI(
        id = "pi",
        displayName = "pi",
        protocol = ApiProtocol.OPENAI_CHAT_COMPLETIONS,
        userAgent = "pi-coding-agent/1.0",
        headers = listOf(CustomHeader("Originator", "pi")),
    ),
    OMP(
        id = "omp",
        displayName = "omp",
        protocol = ApiProtocol.OPENAI_CHAT_COMPLETIONS,
        userAgent = "omp/1.0.0",
        headers = listOf(CustomHeader("Originator", "omp")),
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
        userAgent = "grok-cli/1.0.0",
        headers = listOf(
            CustomHeader("X-XAI-Token-Auth", "xai-grok-cli"),
            CustomHeader("x-grok-client-version", "1.0.77"),
        ),
    );

    companion object {
        /** 由预设接管的请求头名称，切换预设时整体替换。 */
        val managedHeaderNames: Set<String> =
            entries.flatMap { preset -> preset.headers.map { it.name.trim().lowercase() } }
                .toSet() + "user-agent"

        fun fromId(value: String?): ProviderClientPreset =
            entries.firstOrNull { it.id == value?.trim() } ?: ETA

        fun fromHeaders(headers: List<CustomHeader>): ProviderClientPreset {
            val userAgent = headers.firstOrNull {
                it.name.trim().equals("User-Agent", ignoreCase = true)
            }?.value?.trim()
            if (userAgent.isNullOrEmpty()) return ETA
            return entries.firstOrNull { it != ETA && it.userAgent == userAgent } ?: ETA
        }

        /** 用指定预设替换旧预设管理的请求头，保留用户手工添加的其它请求头。 */
        fun replaceHeaders(
            headers: List<CustomHeader>,
            preset: ProviderClientPreset,
        ): List<CustomHeader> {
            val retained = headers.filterNot { it.name.trim().lowercase() in managedHeaderNames }
            if (preset == ETA) return retained
            return retained + preset.headers + CustomHeader("User-Agent", preset.userAgent)
        }

        /** 切换到非 OpenAI 协议时移除客户端身份，避免把 Codex/Cursor 标识发给其它协议。 */
        fun stripHeaders(headers: List<CustomHeader>): List<CustomHeader> =
            headers.filterNot { it.name.trim().lowercase() in managedHeaderNames }
    }
}
