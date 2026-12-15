package io.github.mangi.eta.agent.mcp.rea

/** REA 6.10.1 要求的 Node 版本范围：^22.23.4 || ^24.22.1 || >=26.12.1。 */
internal object ReaNodeRequirement {
    private data class Version(val major: Int, val minor: Int, val patch: Int)

    fun supports(rawVersion: String): Boolean {
        val version = parse(rawVersion) ?: return false
        return when {
            version.major == 22 -> version.minor > 23 || (version.minor == 23 && version.patch >= 4)
            version.major == 24 -> version.minor > 22 || (version.minor == 22 && version.patch >= 1)
            version.major > 26 -> true
            version.major == 26 -> version.minor > 12 || (version.minor == 12 && version.patch >= 1)
            else -> false
        }
    }

    private fun parse(rawVersion: String): Version? {
        val match = Regex("""^v?(\d+)\.(\d+)\.(\d+)""").find(rawVersion.trim()) ?: return null
        val (major, minor, patch) = match.destructured
        return Version(major.toInt(), minor.toInt(), patch.toInt())
    }
}
