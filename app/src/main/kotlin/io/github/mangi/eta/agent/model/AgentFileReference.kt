package io.github.mangi.eta.agent.model

enum class AgentFileReferenceKind {
    File,
    Directory,
    App,
}

data class AgentFileReference(
    val displayName: String,
    val absolutePath: String,
    val kind: AgentFileReferenceKind,
    val packageName: String? = null,
)

internal data class AgentFileReferencePrompt(
    val request: String,
    val references: List<AgentFileReference>,
)

internal object AgentFileReferencePolicy {
    fun canSend(
        references: List<AgentFileReference>,
        terminalToolsEnabled: Boolean,
    ): Boolean = references.all { it.kind == AgentFileReferenceKind.App } || terminalToolsEnabled

    fun titleSource(
        request: String,
        references: List<AgentFileReference>,
    ): String = request.ifBlank { references.firstOrNull()?.displayName.orEmpty() }
}

/** 生成并解析 Eta 自己写入用户消息的本地路径上下文。 */
internal object AgentFileReferencePromptCodec {
    private const val FILES_HEADER = "# Files mentioned by the user:"
    private const val REQUEST_HEADER = "## My request:"
    private const val ENTRY_PREFIX = "## "
    private const val APP_PREFIX = "[App] "

    fun format(
        request: String,
        references: List<AgentFileReference>,
    ): String {
        val uniqueReferences = references.distinctBy { it.absolutePath }
        if (uniqueReferences.isEmpty()) return request

        return buildString {
            appendLine(FILES_HEADER)
            appendLine()
            uniqueReferences.forEachIndexed { index, reference ->
                if (index > 0) appendLine()
                append(ENTRY_PREFIX)
                append(reference.displayLabel)
                append(": ")
                appendLine(reference.absolutePath)
            }
            appendLine()
            append(REQUEST_HEADER)
            if (request.isNotEmpty()) {
                appendLine()
                append(request)
            }
        }
    }

    fun parse(content: String): AgentFileReferencePrompt {
        val prefix = "$FILES_HEADER\n\n"
        if (!content.startsWith(prefix)) {
            return AgentFileReferencePrompt(request = content, references = emptyList())
        }
        val requestDelimiter = "\n\n$REQUEST_HEADER"
        val requestHeaderIndex = content.indexOf(requestDelimiter, startIndex = prefix.length)
        if (requestHeaderIndex < 0) {
            return AgentFileReferencePrompt(request = content, references = emptyList())
        }

        val entriesText = content.substring(prefix.length, requestHeaderIndex)
        val references = entriesText
            .split("\n\n")
            .mapNotNull(::parseReference)
        if (references.isEmpty() || references.size != entriesText.split("\n\n").size) {
            return AgentFileReferencePrompt(request = content, references = emptyList())
        }

        val requestStart = requestHeaderIndex + requestDelimiter.length
        val request = when {
            requestStart == content.length -> ""
            content.getOrNull(requestStart) == '\n' -> content.substring(requestStart + 1)
            else -> return AgentFileReferencePrompt(request = content, references = emptyList())
        }
        return AgentFileReferencePrompt(
            request = request,
            references = references.distinctBy { it.absolutePath },
        )
    }

    private fun parseReference(line: String): AgentFileReference? {
        if (!line.startsWith(ENTRY_PREFIX) || line.contains('\n')) return null
        val body = line.removePrefix(ENTRY_PREFIX)
        val isApp = body.startsWith(APP_PREFIX)
        val content = if (isApp) body.removePrefix(APP_PREFIX) else body
        val delimiterIndex = content.lastIndexOf(": /")
        if (delimiterIndex <= 0) return null
        val rawLabel = content.substring(0, delimiterIndex)
        val absolutePath = content.substring(delimiterIndex + 2)
        val isDirectory = rawLabel.endsWith('/')
        var displayName = rawLabel.removeSuffix("/")
        var packageName: String? = null
        if (isApp) {
            val packageOpen = displayName.lastIndexOf(" (")
            val packageClose = displayName.lastIndexOf(')')
            if (packageOpen > 0 && packageClose == displayName.length - 1) {
                packageName = displayName.substring(packageOpen + 2, packageClose)
                displayName = displayName.substring(0, packageOpen)
            }
        }
        if (
            displayName.isBlank() ||
            displayName.hasUnsupportedControlCharacter() ||
            !absolutePath.startsWith('/') ||
            absolutePath.hasUnsupportedControlCharacter() ||
            packageName?.hasUnsupportedControlCharacter() == true
        ) {
            return null
        }
        return AgentFileReference(
            displayName = displayName,
            absolutePath = absolutePath,
            kind = when {
                isApp -> AgentFileReferenceKind.App
                isDirectory -> AgentFileReferenceKind.Directory
                else -> AgentFileReferenceKind.File
            },
            packageName = packageName,
        )
    }

    private val AgentFileReference.displayLabel: String
        get() = when (kind) {
            AgentFileReferenceKind.Directory -> "$displayName/"
            AgentFileReferenceKind.App -> buildString {
                append(APP_PREFIX)
                append(displayName)
                packageName?.let { append(" (").append(it).append(')') }
            }
            AgentFileReferenceKind.File -> displayName
        }
}

internal fun String.hasUnsupportedControlCharacter(): Boolean =
    any { it == '\u0000' || it == '\r' || it == '\n' || it.isISOControl() }
