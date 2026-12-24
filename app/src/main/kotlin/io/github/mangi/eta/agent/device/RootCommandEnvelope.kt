package io.github.mangi.eta.agent.device

import java.util.UUID

/**
 * 在固定命令执行前确认 Root，避免把命令自身的非零退出误判为授权撤销。
 *
 * 标记同时写入 stdout 与 stderr：部分 su 实现会把两个流合并，或只保留其中一个；
 * 两条路径都写入可以保证标记不会因为流处理差异而丢失。读取时会从实际出现的流中移除标记，
 * 不影响调用方解析命令输出。
 */
internal class RootCommandEnvelope(
    private val command: String,
    token: String = UUID.randomUUID().toString(),
) {
    private val marker = "ETA_ROOT_GRANTED_$token\n"
    val markerBytes: Int get() = marker.length
    private val verifiedRootPrefix = "[ \"\$(id -u)\" = 0 ] || exit 77; " +
        "printf '%s\\n' ${quote(marker.trimEnd())} >&2; " +
        "printf '%s\\n' ${quote(marker.trimEnd())}; "

    val script: String = verifiedRootPrefix + "exec /system/bin/sh -c ${quote(command)}"

    /** 先在应用命名空间确认 Root 并发出标记，再切换到全局挂载视图运行命令。 */
    fun scriptInInitMountNamespace(): String =
        verifiedRootPrefix + initMountNamespaceLauncher(command)

    fun inspect(stdout: String, stderr: String): Output {
        val stdoutIndex = stdout.indexOf(marker)
        val stderrIndex = stderr.indexOf(marker)
        return Output(
            granted = stdoutIndex >= 0 || stderrIndex >= 0,
            stdout = if (stdoutIndex >= 0) {
                stdout.removeRange(stdoutIndex, stdoutIndex + marker.length)
            } else {
                stdout
            },
            stderr = if (stderrIndex >= 0) {
                stderr.removeRange(stderrIndex, stderrIndex + marker.length)
            } else {
                stderr
            },
        )
    }

    data class Output(val granted: Boolean, val stdout: String, val stderr: String) {
        fun denied(completed: Boolean): Boolean = completed && !granted
    }

    private fun quote(value: String): String = "'" + value.replace("'", "'\\''") + "'"
}
