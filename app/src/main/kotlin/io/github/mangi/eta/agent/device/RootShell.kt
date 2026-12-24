package io.github.mangi.eta.agent.device

import java.io.File

/**
 * 统一解析 su 可执行文件。
 *
 * 不同 Root 方案把 su 放在不同位置：Magisk 常见 /system/bin/su 或 /debug_ramdisk/su，
 * KernelSU/APatch 可能只通过 PATH 或 /data/adb 下的路径提供。只查 PATH 会让部分设备
 * 误判为「没有 Root」，因此这里同时检查 PATH 与常见绝对路径。
 */
internal object RootShell {
    private val knownSuPaths = listOf(
        "/system/bin/su",
        "/system/xbin/su",
        "/sbin/su",
        "/su/bin/su",
        "/debug_ramdisk/su",
        "/data/adb/ksu/bin/su",
        "/data/adb/ap/bin/su",
        "/data/adb/magisk/su",
    )

    @Volatile
    private var cachedSuPath: String? = null

    @Volatile
    private var cachedAtMillis: Long = 0L

    fun suPath(): String? {
        val now = System.currentTimeMillis()
        cachedSuPath?.let { cached ->
            if (now - cachedAtMillis < 30_000L) return cached
        }
        val fromPath = System.getenv("PATH").orEmpty()
            .split(File.pathSeparatorChar)
            .filter(String::isNotBlank)
            .firstNotNullOfOrNull { directory ->
                File(directory, "su")
                    .takeIf { it.isFile && it.canExecute() }
                    ?.absolutePath
            }
        val resolved = fromPath ?: knownSuPaths.firstOrNull { path ->
            File(path).let { it.isFile && it.canExecute() }
        }
        cachedSuPath = resolved
        cachedAtMillis = now
        return resolved
    }

    fun hasSu(): Boolean = suPath() != null

    /** 启动 su -c；找不到 su 时返回 null，由调用方按 ROOT_UNAVAILABLE 处理。 */
    fun start(
        command: String,
        redirectErrorStream: Boolean = false,
    ): Process? {
        val su = suPath() ?: return null
        return runCatching {
            ProcessBuilder(su, "-c", command)
                .redirectErrorStream(redirectErrorStream)
                .start()
        }.getOrNull()
    }
}

/**
 * 在 PID 1 的挂载命名空间执行一条固定的 Root 命令。
 *
 * 系统应用私有目录可能不在 Eta 进程的 app mount namespace 中可见；优先使用 Magisk
 * `su --mount-master`，不可用时退回 `nsenter`，两者都不可用则明确失败。
 */
internal fun initMountNamespaceLauncher(command: String): String {
    val quoted = "'" + command.replace("'", "'\\''") + "'"
    return "if su --mount-master -c 'exit 0' >/dev/null 2>&1; then " +
        "exec su --mount-master -c $quoted; " +
        "elif command -v nsenter >/dev/null 2>&1; then " +
        "exec nsenter -t 1 -m -- /system/bin/sh -c $quoted; " +
        "elif /system/bin/toybox nsenter --help >/dev/null 2>&1; then " +
        "exec /system/bin/toybox nsenter -t 1 -m -- /system/bin/sh -c $quoted; " +
        "else echo ETA_INIT_MOUNT_NAMESPACE_UNAVAILABLE >&2; exit 126; fi"
}
