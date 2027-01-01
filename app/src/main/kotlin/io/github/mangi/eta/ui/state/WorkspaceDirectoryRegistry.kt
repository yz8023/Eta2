package io.github.mangi.eta.ui.state

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

internal data class WorkspaceSavedDirectory(
    val id: String,
    val name: String,
    val path: String,
    val group: String = "",
    val pinned: Boolean = true,
    val lastAccessedAt: Long = 0L,
)

/** Small local index of user-selected roots; it never scans a directory to register it. */
internal object WorkspaceDirectoryRegistry {
    private const val PREFS = "eta_workspace_registry"
    private const val KEY_DIRECTORIES = "directories_v1"

    fun list(context: Context): List<WorkspaceSavedDirectory> =
        decode(context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_DIRECTORIES, null))
            .sortedWith(
                compareByDescending<WorkspaceSavedDirectory> { it.pinned }
                    .thenByDescending { it.lastAccessedAt }
                    .thenBy { it.name.lowercase() },
            )

    fun add(
        context: Context,
        name: String,
        path: String,
        group: String = "",
    ): WorkspaceSavedDirectory {
        val cleanName = name.trim().take(MAX_NAME_CHARS)
        val cleanPath = File(path.trim()).canonicalPath
        require(cleanName.isNotBlank()) { "WORKSPACE_LOCATION_NAME_REQUIRED" }
        require(File(cleanPath).isAbsolute && cleanPath != File.separator) {
            "WORKSPACE_LOCATION_PATH_INVALID"
        }
        val cleanGroup = group.trim().take(MAX_GROUP_CHARS)
        val entries = list(context).toMutableList()
        val existing = entries.firstOrNull { it.path == cleanPath }
        require(existing != null || entries.size < MAX_LOCATIONS) { "WORKSPACE_LOCATION_LIMIT_REACHED" }
        val result = WorkspaceSavedDirectory(
            id = existing?.id ?: UUID.randomUUID().toString(),
            name = cleanName,
            path = cleanPath,
            group = cleanGroup,
            pinned = existing?.pinned ?: true,
            lastAccessedAt = existing?.lastAccessedAt ?: 0L,
        )
        entries.removeAll { it.path == cleanPath }
        entries += result
        write(context, entries)
        return result
    }

    fun remove(context: Context, id: String): Boolean {
        val entries = list(context)
        val filtered = entries.filterNot { it.id == id }
        if (filtered.size == entries.size) return false
        write(context, filtered)
        return true
    }

    fun markOpened(context: Context, id: String, now: Long = System.currentTimeMillis()) {
        val entries = list(context)
        val updated = entries.map { if (it.id == id) it.copy(lastAccessedAt = now) else it }
        write(context, updated)
    }

    private fun write(context: Context, entries: List<WorkspaceSavedDirectory>) {
        val array = JSONArray()
        entries.forEach { entry ->
            array.put(
                JSONObject()
                    .put("id", entry.id)
                    .put("name", entry.name)
                    .put("path", entry.path)
                    .put("group", entry.group)
                    .put("pinned", entry.pinned)
                    .put("lastAccessedAt", entry.lastAccessedAt),
            )
        }
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_DIRECTORIES, array.toString())
            .apply()
    }

    private fun decode(raw: String?): List<WorkspaceSavedDirectory> = runCatching {
        val array = JSONArray(raw.orEmpty())
        buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val id = item.optString("id").takeIf(String::isNotBlank) ?: continue
                val name = item.optString("name").takeIf(String::isNotBlank) ?: continue
                val path = item.optString("path").takeIf(String::isNotBlank) ?: continue
                add(
                    WorkspaceSavedDirectory(
                        id = id,
                        name = name,
                        path = path,
                        group = item.optString("group"),
                        pinned = item.optBoolean("pinned", true),
                        lastAccessedAt = item.optLong("lastAccessedAt"),
                    ),
                )
            }
        }
    }.getOrDefault(emptyList())

    private const val MAX_NAME_CHARS = 80
    private const val MAX_GROUP_CHARS = 40
    private const val MAX_LOCATIONS = 64
}
