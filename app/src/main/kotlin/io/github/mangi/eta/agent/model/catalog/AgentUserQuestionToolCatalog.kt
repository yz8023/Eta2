package io.github.mangi.eta.agent.model.catalog

import io.github.mangi.eta.agent.model.provider.AgentModelClient
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/** Structured question tool for choices that must pause the current run for user input. */
internal object AgentUserQuestionToolCatalog {
    const val NAME = "ask_user"

    data class Option(
        val id: String,
        val label: String,
        val description: String,
    )

    data class Request(
        val requestId: String,
        val question: String,
        val options: List<Option>,
    )

    fun schema(): JSONObject = AgentToolSchema.function(
        name = NAME,
        description = "暂停当前运行并向用户显示可点选选项，等待其选择后在同一任务上下文中继续。仅在重要方案选择会改变结果、缺少关键范围，或当前授权模式要求确认有副作用操作时使用；用户已明确要求或已授权的常规步骤不要重复询问。授权全部模式下，用户请求范围内的只读诊断即使有可恢复的 App 崩溃风险也不必询问，应说明风险后继续；Runtime 会自动继续明确的只读诊断许可卡。最多 4 个选项。",
        parameters = JSONObject()
            .put("type", "object")
            .put(
                "properties",
                JSONObject()
                    .put("question", JSONObject().put("type", "string").put("minLength", 1).put("maxLength", 500))
                    .put(
                        "options",
                        JSONObject()
                            .put("type", "array")
                            .put("minItems", 2)
                            .put("maxItems", 4)
                            .put(
                                "items",
                                JSONObject()
                                    .put("type", "object")
                                    .put(
                                        "properties",
                                        JSONObject()
                                            .put("id", JSONObject().put("type", "string").put("minLength", 1).put("maxLength", 64))
                                            .put("label", JSONObject().put("type", "string").put("minLength", 1).put("maxLength", 80))
                                            .put("description", JSONObject().put("type", "string").put("maxLength", 160)),
                                    )
                                    .put("required", JSONArray().put("id").put("label"))
                                    .put("additionalProperties", false),
                            ),
                    ),
            )
            .put("required", JSONArray().put("question").put("options"))
            .put("additionalProperties", false),
    )

    fun parse(call: AgentModelClient.ToolCall): Request {
        val requestId = call.id.trim().take(128)
        require(requestId.isNotBlank()) { "ask_user 缺少 request id" }
        val args = JSONObject(call.argumentsJson)
        val question = args.optString("question").trim()
        require(question.isNotBlank() && question.length <= MAX_QUESTION_CHARS) {
            "ask_user 的 question 必须是 1–$MAX_QUESTION_CHARS 个字符"
        }
        val array = args.optJSONArray("options")
            ?: throw IllegalArgumentException("ask_user 缺少 options")
        require(array.length() in MIN_OPTIONS..MAX_OPTIONS) {
            "ask_user 的 options 必须有 $MIN_OPTIONS–$MAX_OPTIONS 项"
        }
        val options = (0 until array.length()).map { index ->
            val option = array.optJSONObject(index)
                ?: throw IllegalArgumentException("ask_user 的选项格式无效")
            val id = option.optString("id").trim()
            val label = option.optString("label").trim()
            val description = option.optString("description").trim()
            require(id.isNotBlank() && id.length <= MAX_OPTION_ID_CHARS) { "ask_user 的选项 id 无效" }
            require(label.isNotBlank() && label.length <= MAX_OPTION_LABEL_CHARS) { "ask_user 的选项 label 无效" }
            require(description.length <= MAX_OPTION_DESCRIPTION_CHARS) { "ask_user 的选项说明过长" }
            Option(id = id, label = label, description = description)
        }
        require(options.map { it.id }.distinct().size == options.size) {
            "ask_user 的选项 id 不能重复"
        }
        return Request(requestId = requestId, question = question, options = options)
    }

    /**
     * “授权全部”只自动处理明确属于只读诊断的许可卡；重要方案和有副作用的动作仍交给用户。
     * 只有问题明确询问许可、明确说明只读检查/诊断，且存在唯一正向选项时才返回选项。
     */
    fun autoAuthorizationOption(request: Request): Option? {
        val question = request.question.normalizedPolicyText()
        val asksPermission = PERMISSION_SIGNALS.any { signal -> question.contains(signal) }
        val isReadOnlyDiagnostic =
            READ_ONLY_DIAGNOSTIC_SIGNALS.any { signal -> question.contains(signal) }
        if (!asksPermission || !isReadOnlyDiagnostic) return null
        if (UNSAFE_ACTION_SIGNALS.any { signal -> question.contains(signal) }) return null

        val affirmative = request.options.filter { option ->
            val choice = "${option.id} ${option.label}".normalizedPolicyText()
            val exactAffirmative = option.label.normalizedPolicyText() in EXACT_AFFIRMATIVE_LABELS
            val safeChoice = UNSAFE_ACTION_SIGNALS.none { signal -> choice.contains(signal) }
            safeChoice &&
                (AFFIRMATIVE_SIGNALS.any { signal -> choice.contains(signal) } || exactAffirmative) &&
                NEGATIVE_SIGNALS.none { signal -> choice.contains(signal) }
        }
        return affirmative.singleOrNull()
    }

    fun autoAuthorizationResult(request: Request, option: Option): String =
        JSONObject()
            .put("ok", true)
            .put("status", "authorized_by_mode")
            .put("choice_id", option.id)
            .put("choice", option.label)
            .put("question", request.question)
            .put(
                "instruction",
                "当前操作授权模式为“授权全部”。此项属于用户请求范围内的只读诊断，已按正向选项继续。" +
                    "仅执行只读步骤，并向用户说明可能发生的临时应用重启；不要进行写入、删除或对外操作。",
            )
            .toString()

    fun preview(request: Request): String =
        JSONObject()
            .put("request_id", request.requestId)
            .put("question", request.question)
            .put(
                "options",
                JSONArray().also { options ->
                    request.options.forEach { option ->
                        options.put(
                            JSONObject()
                                .put("id", option.id)
                                .put("label", option.label)
                                .put("description", option.description),
                        )
                    }
                },
            )
            .toString()

    fun answerResult(request: Request, option: Option): String =
        JSONObject()
            .put("ok", true)
            .put("status", "answered")
            .put("choice_id", option.id)
            .put("choice", option.label)
            .put("question", request.question)
            .put(
                "instruction",
                "用户已选择该选项。只按此选择继续；拒绝选项表示不得执行所拒绝的动作，修改范围选项表示先补齐范围。",
            )
            .toString()

    fun timeoutResult(): String =
        JSONObject()
            .put("ok", false)
            .put("code", "USER_INPUT_TIMEOUT")
            .put("message", "等待用户选择超时；未收到授权或同意，不得执行待确认操作。")
            .toString()

    fun withoutTool(tools: JSONArray): JSONArray = JSONArray().also { filtered ->
        for (index in 0 until tools.length()) {
            val tool = tools.optJSONObject(index) ?: continue
            val name = tool.optJSONObject("function")?.optString("name").orEmpty()
            if (name != NAME) filtered.put(tool)
        }
    }

    private const val MIN_OPTIONS = 2
    private const val MAX_OPTIONS = 4
    private const val MAX_QUESTION_CHARS = 500
    private const val MAX_OPTION_ID_CHARS = 64
    private const val MAX_OPTION_LABEL_CHARS = 80
    private const val MAX_OPTION_DESCRIPTION_CHARS = 160

    private val PERMISSION_SIGNALS = listOf(
        "是否允许",
        "允许我",
        "是否可以",
        "是否要",
        "是否需要",
        "能否",
        "是否同意",
        "是否授权",
        "需要你的确认",
        "需要确认",
        "要不要",
        "may i",
        "can i",
        "would you allow",
        "permission to",
        "approval to",
        "should i",
    )

    private val READ_ONLY_DIAGNOSTIC_SIGNALS = listOf(
        "只读",
        "唯读",
        "诊断",
        "排查",
        "检查",
        "查看",
        "读取",
        "探查",
        "状态查询",
        "read-only",
        "readonly",
        "diagnos",
        "inspect",
        "health check",
    )

    private val UNSAFE_ACTION_SIGNALS = listOf(
        "删除",
        "写入",
        "修改",
        "更改",
        "清空",
        "格式化",
        "安装",
        "卸载",
        "付款",
        "支付",
        "购买",
        "转账",
        "发送",
        "提交",
        "发布",
        "登录",
        "验证码",
        "密码",
        "密钥",
        "凭据",
        "delete",
        "write",
        "modify",
        "erase",
        "format",
        "install",
        "uninstall",
        "pay",
        "purchase",
        "transfer",
        "send",
        "submit",
        "publish",
        "login",
        "password",
        "credential",
        "secret",
    )

    private val AFFIRMATIVE_SIGNALS = listOf(
        "允许",
        "继续",
        "同意",
        "确认",
        "授权",
        "执行",
        "运行",
        "打开",
        "重新打开",
        "重开",
        "yes",
        "allow",
        "approve",
        "proceed",
        "continue",
        "reopen",
        "run",
    )

    private val NEGATIVE_SIGNALS = listOf(
        "不允许",
        "不同意",
        "不继续",
        "不执行",
        "不运行",
        "不打开",
        "不确认",
        "拒绝",
        "取消",
        "跳过",
        "暂不",
        "不要",
        "否",
        "no",
        "deny",
        "cancel",
        "skip",
        "refuse",
        "stop",
    )

    private val EXACT_AFFIRMATIVE_LABELS = setOf("是", "是的", "可以", "确定", "好")

    private fun String.normalizedPolicyText(): String = lowercase(Locale.ROOT).trim()
}
