package io.github.mangi.eta.agent.device

/**
 * 解析其他应用私有目录路径中的包名。
 *
 * Android 的 `/data/data/<pkg>` 只是 `/data/user/0/<pkg>` 的符号链接；多用户、分身、
 * 二改系统还可能把数据放在 `/data/user/<id>/<pkg>` 或 `/data/user_de/<id>/<pkg>`。
 * 只扫描 `/data/data` 会漏掉这些路径。
 */
internal object ExternalDataPaths {
    private val dataPrefix = "/data/data/"
    private val userPrefix = "/data/user/"
    private val userDePrefix = "/data/user_de/"
    private val androidDataPrefixes = listOf(
        "/storage/emulated/0/Android/data/",
        "/sdcard/Android/data/",
        "/data/media/0/Android/data/",
    )

    fun packageName(path: String): String? {
        val normalized = path.trim()
        return when {
            normalized.startsWith(dataPrefix) ->
                normalized.removePrefix(dataPrefix).substringBefore('/').takeIf(String::isNotBlank)
            normalized.startsWith(userPrefix) || normalized.startsWith(userDePrefix) -> {
                val withoutPrefix = normalized.removePrefix(userPrefix).removePrefix(userDePrefix)
                val afterUser = withoutPrefix.substringAfter('/', "")
                afterUser.substringBefore('/').takeIf(String::isNotBlank)
            }
            androidDataPrefixes.any { normalized.startsWith(it) } -> {
                val prefix = androidDataPrefixes.first { normalized.startsWith(it) }
                normalized.removePrefix(prefix).substringBefore('/').takeIf(String::isNotBlank)
            }
            else -> null
        }
    }

    fun isExternalDataPath(path: String): Boolean = packageName(path) != null

    /** 把包名展开成常见数据根路径，供 find/glob 命令使用。 */
    fun rootsFor(packageName: String?): List<String> {
        val packageSegment = packageName?.trim()?.takeIf(String::isNotBlank) ?: "*"
        return listOf(
            "/data/data/$packageSegment",
            "/data/user/*/$packageSegment",
            "/data/user_de/*/$packageSegment",
            "/storage/emulated/0/Android/data/$packageSegment",
            "/sdcard/Android/data/$packageSegment",
            "/data/media/0/Android/data/$packageSegment",
        )
    }
}
