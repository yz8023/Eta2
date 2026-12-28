package io.github.mangi.eta.agent.terminal

import io.github.mangi.eta.agent.terminal.TerminalRuntime
import java.io.File

/**
 * 单个对话/任务的专属工作目录。没有项目归属时，所有生成文件都必须落在这里，
 * 避免把缓存、安装包反编译产物等散落到其他目录。
 */
internal data class ConversationWorkspace(
    val androidCwd: String?,
    val linuxCwd: String,
    val hostPath: String,
) {
    companion object {
        private val SAFE_ID = Regex("[^A-Za-z0-9._-]")

        fun pathFor(
            base: TerminalExecutionContext,
            conversationId: String,
        ): String? {
            val safeId = conversationId.replace(SAFE_ID, "_").take(96).ifBlank { return null }
            return File(base.linuxHostWorkspacePath, "conversations/$safeId").absolutePath
        }

        fun resolve(
            base: TerminalExecutionContext,
            conversationId: String,
        ): ConversationWorkspace? {
            val safeId = conversationId.replace(SAFE_ID, "_").take(96).ifBlank { return null }
            val hostDir = File(pathFor(base, conversationId) ?: return null)
            val created = hostDir.isDirectory || hostDir.mkdirs() || hostDir.isDirectory
            // chroot 的宿主目录由后续 Root 命令自动创建；App 进程无权写入 /data/local/tmp/eta。
            if (!created && base.linuxBackend != LinuxExecutionBackend.CHROOT) return null
            val linuxCwd = "${TerminalRuntime.LINUX_WORKSPACE_PATH}/conversations/$safeId"
            val androidCwd = hostDir.absolutePath.takeIf {
                base.linuxBackend == LinuxExecutionBackend.PROOT && created
            }
            return ConversationWorkspace(
                androidCwd = androidCwd,
                linuxCwd = linuxCwd,
                hostPath = hostDir.absolutePath,
            )
        }
    }
}
