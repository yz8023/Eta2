package io.github.mangi.eta.ui.model

import androidx.compose.runtime.Immutable
import java.util.Locale

@Immutable
internal enum class ConversationHistoryGroupKind {
    PROJECT,
    APPLICATION,
    CATEGORY,
    TOPIC,
}

@Immutable
internal data class ConversationHistoryGroup(
    val id: String,
    val kind: ConversationHistoryGroupKind,
    val label: String,
    val conversations: List<ConversationSummaryUi>,
) {
    val outline: List<String>
        get() = conversations.take(3).map { it.title.ifBlank { "未命名会话" } }
}

/**
 * Groups the history index using titles and project metadata only.
 * It deliberately never reads conversation bodies or invokes a model.
 */
internal object ConversationHistoryOrganizer {
    /** Persistent sidecar value for a processed conversation whose model returned no group. */
    const val ORGANIZED_ONLY_MARKER = "__eta_ai_organized__"

    private val continuationWrapped = Regex(
        """^\s*(?:续聊|续接|continue)\s*[:：]?\s*[（(](.*?)[）)]\s*(?:[/·-]\s*\d+|\d+)?\s*$""",
        RegexOption.IGNORE_CASE,
    )
    private val continuationPrefix = Regex(
        """^\s*(?:续聊|续接|continue)\s*[:：]\s*""",
        RegexOption.IGNORE_CASE,
    )
    private val importedSourceTitle = Regex(
        """^\s*(?:导入|imported)\s*·\s*([^·]+?)\s*·""",
        RegexOption.IGNORE_CASE,
    )

    private val applicationAliases = listOf(
        "哈啰" to listOf("哈啰", "哈罗", "hellobike", "hello bike"),
        "拼多多" to listOf("拼多多", "pinduoduo", "pdd"),
        "淘宝" to listOf("淘宝", "taobao"),
        "支付宝" to listOf("支付宝", "alipay"),
        "抖音" to listOf("抖音", "douyin", "tiktok"),
        "小红书" to listOf("小红书", "xiaohongshu", "rednote"),
        "京东" to listOf("京东", "jd.com", "jingdong"),
        "微信" to listOf("微信", "wechat", "weixin"),
        "Eta" to listOf("eta2", "eta 原版", "eta"),
        "Codex" to listOf("codex"),
        "OpenCode" to listOf("opencode", "open code"),
        "Claude" to listOf("claude"),
        "Cursor" to listOf("cursor"),
        "RikkaHub" to listOf("rikkahub", "rikka hub"),
        "AiCode" to listOf("aicode", "ai code"),
        "AiVerse" to listOf("aiverse", "ai verse"),
        "Melon Code" to listOf("melon code", "melon"),
        "DSH Go" to listOf("dsh-go", "dsh go", "dsh"),
    )

    fun group(
        conversations: List<ConversationSummaryUi>,
        sourceAppLabel: String? = null,
    ): List<ConversationHistoryGroup> =
        conversations
            .groupBy { conversation -> groupKey(conversation, sourceAppLabel) }
            .map { (key, items) ->
                val (kind, label) = key
                ConversationHistoryGroup(
                    id = "${kind.name.lowercase(Locale.ROOT)}:${normalize(label)}",
                    kind = kind,
                    label = label,
                    conversations = items.sortedByDescending { it.updatedAtMillis },
                )
            }
            .sortedByDescending { group -> group.conversations.maxOfOrNull { it.updatedAtMillis } ?: 0L }

    private fun groupKey(
        conversation: ConversationSummaryUi,
        sourceAppLabel: String?,
    ): Pair<ConversationHistoryGroupKind, String> {
        sourceAppLabel
            ?.trim()
            ?.takeIf(String::isNotBlank)
            ?.let { return ConversationHistoryGroupKind.APPLICATION to it }
        importedSourceTitle.find(conversation.title)
            ?.groupValues
            ?.getOrNull(1)
            ?.trim()
            ?.takeIf(String::isNotBlank)
            ?.let { return ConversationHistoryGroupKind.APPLICATION to it }
        conversation.projectName
            ?.trim()
            ?.takeIf(String::isNotBlank)
            ?.let { return ConversationHistoryGroupKind.PROJECT to it }

        val title = continuationRoot(conversation.title)
        applicationAliases.firstNotNullOfOrNull { (label, aliases) ->
            aliases.firstOrNull { alias -> title.containsAlias(alias) }?.let {
                ConversationHistoryGroupKind.APPLICATION to label
            }
        }?.let { return it }

        conversation.aiGroupLabel
            ?.trim()
            ?.takeIf {
                it.isNotBlank() &&
                    !it.equals("其他", ignoreCase = true) &&
                    !it.equals(ORGANIZED_ONLY_MARKER, ignoreCase = true)
            }
            ?.let { group ->
                applicationAliases.firstNotNullOfOrNull { (label, aliases) ->
                    aliases.firstOrNull { alias -> group.containsAlias(alias) }?.let { label }
                }?.let { return ConversationHistoryGroupKind.APPLICATION to it }
                return ConversationHistoryGroupKind.TOPIC to normalizeAiGroup(group)
            }

        categoryFor(title)?.let { return ConversationHistoryGroupKind.CATEGORY to it }
        return ConversationHistoryGroupKind.TOPIC to title.ifBlank { "未命名会话" }
    }

    private fun normalizeAiGroup(raw: String): String {
        applicationAliases.firstNotNullOfOrNull { (label, aliases) ->
            aliases.firstOrNull { alias -> raw.containsAlias(alias) }?.let { label }
        }?.let { return it }
        return when {
            listOf("绘画", "绘图", "图片", "图像", "插画").any(raw::contains) -> "绘图与图片"
            listOf("代码", "工程", "开发", "构建", "编译").any(raw::contains) -> "代码与构建"
            listOf("linux", "终端", "rootfs", "环境").any { raw.contains(it, ignoreCase = true) } ->
                "Linux 环境"
            listOf("模型", "接口", "服务商", "api").any { raw.contains(it, ignoreCase = true) } ->
                "模型与 API"
            else -> raw.take(24)
        }
    }

    private fun continuationRoot(rawTitle: String): String {
        var title = rawTitle.trim()
        repeat(6) {
            val wrapped = continuationWrapped.matchEntire(title)
            if (wrapped != null) {
                title = wrapped.groupValues[1].trim()
                return@repeat
            }
            val stripped = continuationPrefix.replaceFirst(title, "").trim()
            if (stripped == title) return@repeat
            title = stripped
        }
        return title.trim('：', ':', '-', '—', '·', ' ')
    }

    private fun categoryFor(title: String): String? {
        val normalized = title.lowercase(Locale.ROOT)
        return when {
            listOf(
                "绘图",
                "绘画",
                "画图",
                "图像生成",
                "生成图片",
                "图片生成",
                "插画",
                "海报",
                "壁纸",
                "头像",
                "logo",
                "image generation",
                "illustration",
                "poster",
                "wallpaper",
                "avatar",
                "drawing",
            )
                .any(normalized::contains) -> "images"
            listOf("linux", "终端", "rea 环境", "shell 环境", "rootfs")
                .any(normalized::contains) -> "linux"
            listOf("源码", "代码", "构建", "编译", "工程", "开发", "debug", "bug 修复")
                .any(normalized::contains) -> "engineering"
            listOf("模型", "api", "接口", "服务商", "provider", "token")
                .any(normalized::contains) -> "model_api"
            else -> null
        }
    }

    private fun String.containsAlias(alias: String): Boolean {
        val normalized = lowercase(Locale.ROOT)
        if (alias.any { it.code > 127 }) return normalized.contains(alias.lowercase(Locale.ROOT))
        val escaped = Regex.escape(alias.lowercase(Locale.ROOT))
        return Regex("""(^|[^a-z0-9])$escaped([^a-z0-9]|$)""").containsMatchIn(normalized)
    }

    private fun normalize(value: String): String =
        value.lowercase(Locale.ROOT)
            .replace(Regex("""[^\p{L}\p{N}]+"""), " ")
            .trim()
}
