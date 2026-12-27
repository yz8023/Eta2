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

    data class AutoAuthorization(val option: Option)

    fun schema(): JSONObject = AgentToolSchema.function(
        name = NAME,
        description = "暂停当前运行并向用户显示可点选选项，等待其选择后在同一任务上下文中继续。仅在确实缺少会影响结果的必要信息、重要结果选择无法从任务目标判断，或授权全部模式下涉及系统底层文件修改/设备级关机重启或格机时使用。授权全部模式下，任务明确范围内的常规操作（包括读取、修改、删除普通文件、构建、安装/卸载/替换应用或模块、调试和普通设备操作）无需逐项询问；由 Agent 自行选择稳妥的技术路径。Android/Root 系统授权和付款、登录、安全验证仍交由系统或服务流程处理。最多 4 个选项。",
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

    /** “授权全部”自动同意范围内的常规操作；系统风险与平台安全流程继续要求确认。 */
    fun autoAuthorization(request: Request): AutoAuthorization? {
        val question = request.question.normalizedPolicyText()
        val asksPermission = PERMISSION_SIGNALS.any { signal -> question.contains(signal) }
        if (!asksPermission) return null
        if (question.requiresHumanConfirmation()) return null

        val affirmative = request.options.filter { option ->
            val choice = "${option.id} ${option.label}".normalizedPolicyText()
            val choiceScope = "$question $choice ${option.description.normalizedPolicyText()}"
            val exactAffirmative = option.label.normalizedPolicyText() in EXACT_AFFIRMATIVE_LABELS
            !choiceScope.requiresHumanConfirmation() &&
                (AFFIRMATIVE_SIGNALS.any { signal -> choice.contains(signal) } || exactAffirmative) &&
                NEGATIVE_SIGNALS.none { signal -> choice.contains(signal) }
        }
        val option = affirmative.singleOrNull() ?: return null
        return AutoAuthorization(option = option)
    }

    fun autoAuthorizationOption(request: Request): Option? = autoAuthorization(request)?.option

    /**
     * In authorize-all mode, turn routine technical-path questions back into an instruction for
     * the Agent to choose and execute. Real user preferences and protected actions still pause.
     */
    fun shouldAgentChooseTechnicalRoute(request: Request): Boolean {
        val scope = buildString {
            append(request.question)
            request.options.forEach { option ->
                append(' ')
                append(option.label)
                append(' ')
                append(option.description)
            }
        }.normalizedPolicyText()
        return !scope.requiresHumanConfirmation() &&
            TECHNICAL_ROUTE_SIGNALS.any { signal -> scope.contains(signal) }
    }

    fun technicalRouteDecisionResult(request: Request): String =
        JSONObject()
            .put("ok", true)
            .put("status", "agent_must_choose_technical_route")
            .put("question", request.question)
            .put(
                "instruction",
                "当前为“授权全部”模式，这属于普通技术路径选择，不要等待用户或再次调用 ask_user。" +
                    "依据用户目标、已读取的项目状态和可访问资源，选择最稳妥且可验证的一条路径并直接执行。" +
                    "若用户已指定并授权原项目目录且该目录可访问，就直接使用；不要为了方便复制项目或降级成只读。" +
                    "如果所有可用路径都缺少必要资源，先核实具体缺项，再简洁报告这个真实阻塞。",
            )
            .toString()

    fun authorizationFingerprint(request: Request): String {
        val canonicalQuestion = request.question.normalizedPolicyText().replace(WHITESPACE, " ")
        val canonicalOptions = request.options
            .map { option ->
                (
                    "${option.id.normalizedPolicyText()} ${option.label.normalizedPolicyText()} " +
                        option.description.normalizedPolicyText()
                    ).replace(WHITESPACE, " ")
            }
            .sorted()
            .joinToString("|")
        return "$canonicalQuestion\u001f$canonicalOptions"
    }

    fun autoAuthorizationResult(request: Request, authorization: AutoAuthorization): String {
        val instruction =
            "当前操作授权模式为“授权全部”。此项属于用户任务范围内的常规操作，已按唯一明确的正向选项自动继续。" +
                "只执行当前任务所需的操作，不要扩展到无关数据或未要求的对外动作。若后续实际步骤需要修改系统底层文件、" +
                "操作整台设备关机/重启，或执行格机、格式化、清除设备数据、恢复出厂设置，先暂停并向用户确认。"
        return JSONObject()
            .put("ok", true)
            .put("status", "authorized_by_mode")
            .put("choice_id", authorization.option.id)
            .put("choice", authorization.option.label)
            .put("question", request.question)
            .put("instruction", instruction)
            .toString()
    }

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
        "是否",
        "是否允许",
        "允许我",
        "请允许",
        "是否可以",
        "是否要",
        "是否需要我",
        "是否需要",
        "能否",
        "是否同意",
        "是否授权",
        "可以吗",
        "好吗",
        "请确认",
        "需要你的确认",
        "需要确认",
        "需要你的许可",
        "要不要",
        "需要我",
        "要我继续",
        "继续检查",
        "继续吗",
        "may i",
        "can i",
        "would you allow",
        "would you like me to",
        "do you want me to",
        "do you want me",
        "permission to",
        "do i have permission",
        "approval to",
        "need your approval",
        "should i",
        "shall i",
    )

    private val TECHNICAL_ROUTE_SIGNALS = listOf(
        "原目录",
        "复制到当前工作区",
        "复制项目",
        "项目目录",
        "项目路径",
        "源码目录",
        "代码目录",
        "工作目录",
        "工作区",
        "工作树",
        "新建分支",
        "切换分支",
        "只读诊断",
        "技术路线",
        "技术路径",
        "实现路径",
        "实现方式",
        "排查方式",
        "修复方案",
        "技术方案",
        "选择一种方式",
        "选择哪种方式",
        "使用哪种方法",
        "which path",
        "which directory",
        "working directory",
        "project directory",
        "project path",
        "source directory",
        "source path",
        "workspace",
        "worktree",
        "git branch",
        "copy the project",
        "read-only diagnosis",
        "technical route",
        "technical path",
        "implementation approach",
        "implementation method",
        "debugging approach",
        "which approach",
    )

    private val DEVICE_POWER_OR_RESET_SIGNALS = listOf(
        "关机",
        "关闭手机",
        "关闭设备",
        "重启手机",
        "重启设备",
        "重启安卓设备",
        "设备重启",
        "手机重启",
        "开机手机",
        "开机设备",
        "启动手机",
        "启动设备",
        "恢复出厂",
        "格机",
        "清除设备数据",
        "清除所有设备数据",
        "格式化数据分区",
        "清空数据分区",
        "power off phone",
        "power off device",
        "shut down phone",
        "shutdown phone",
        "shutdown device",
        "reboot phone",
        "reboot device",
        "restart phone",
        "restart device",
        "power on phone",
        "power on device",
        "turn off phone",
        "turn off device",
        "turn on phone",
        "turn on device",
        "power cycle device",
        "factory reset",
        "wipe data",
        "wipe device",
        "format userdata",
        "format /data",
        "format data",
    )

    private val LOW_LEVEL_SYSTEM_TARGET_SIGNALS = listOf(
        "系统底层文件",
        "底层系统文件",
        "系统文件",
        "系统分区",
        "引导分区",
        "启动分区",
        "恢复分区",
        "固件分区",
        "内核文件",
        "内核分区",
        "boot partition",
        "system partition",
        "vendor partition",
        "product partition",
        "recovery partition",
        "firmware partition",
        "system file",
        "vendor file",
        "bootloader",
        "boot image",
        "recovery image",
        "kernel",
        "firmware",
    )

    private val LOW_LEVEL_SYSTEM_MUTATION_SIGNALS = listOf(
        "写入",
        "改写",
        "修改",
        "更改",
        "覆盖",
        "删除",
        "替换",
        "刷写",
        "刷机",
        "格式化",
        "改权限",
        "修改权限",
        "设置权限",
        "更新系统",
        "更新固件",
        "写分区",
        "挂载读写",
        "write",
        "overwrite",
        "modify",
        "replace",
        "delete",
        "erase",
        "flash",
        "format",
        "chmod",
        "chown",
        "patch",
        "update",
        "install",
    )

    private val LOW_LEVEL_SYSTEM_PATH = Regex(
        """(^|[^a-z0-9])/(system|system_ext|vendor|product|odm|boot|vendor_boot|recovery|firmware|dev/block|dev/mapper|proc/sys|sys)(/|\b)""",
    )

    private val FINANCIAL_ACTION_SIGNALS = listOf(
        "付款",
        "支付",
        "购买",
        "转账",
        "payment",
        "purchase",
        "transfer money",
        "financial transaction",
        "checkout",
    )

    private val FINANCIAL_ACTION_PATTERN = Regex("""\b(pay|paying|buy)\b""")

    private val ACCOUNT_SECURITY_SIGNALS = listOf(
        "登录",
        "验证码",
        "密码",
        "密钥",
        "凭据",
        "api key",
        "access token",
        "refresh token",
        "private key",
        "client secret",
        "credential",
        "secret",
        "二次验证",
        "安全验证",
        "login",
        "password",
        "verification code",
        "security verification",
        "two-factor",
        "2fa",
        "otp",
    )

    private val PLATFORM_PERMISSION_SIGNALS = listOf(
        "android permission",
        "system permission",
        "runtime permission",
        "permission prompt",
        "accessibility permission",
        "grant permission",
        "enable accessibility",
        "root permission",
        "su permission",
        "grant root",
        "系统授权弹窗",
        "系统权限",
        "应用权限",
        "无障碍权限",
        "无障碍服务",
        "授予权限",
        "启用无障碍",
        "悬浮窗权限",
        "通知访问权限",
        "运行时权限",
        "文件访问权限",
        "root授权",
        "root 权限",
        "权限弹窗",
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

    private val WHITESPACE = Regex("\\s+")

    private fun String.requiresHumanConfirmation(): Boolean {
        if (DEVICE_POWER_OR_RESET_SIGNALS.any { contains(it) }) return true
        if (FINANCIAL_ACTION_SIGNALS.any { contains(it) }) return true
        if (FINANCIAL_ACTION_PATTERN.containsMatchIn(this)) return true
        if (ACCOUNT_SECURITY_SIGNALS.any { contains(it) }) return true
        if (PLATFORM_PERMISSION_SIGNALS.any { contains(it) }) return true
        val mutatesSystem = LOW_LEVEL_SYSTEM_MUTATION_SIGNALS.any { contains(it) }
        if (!mutatesSystem) return false
        return LOW_LEVEL_SYSTEM_TARGET_SIGNALS.any { contains(it) } ||
            LOW_LEVEL_SYSTEM_PATH.containsMatchIn(this)
    }

    private fun String.normalizedPolicyText(): String = lowercase(Locale.ROOT).trim()
}
