package io.github.mangi.eta.agent.device

/** 供界面展示的 Root 诊断信息，不包含任何密码或敏感内容。 */
internal object RootDiagnostics {
    fun describe(): String =
        "status=${RootAccess.state.value.status}, su=${RootShell.suPath() ?: "none"}"
}
