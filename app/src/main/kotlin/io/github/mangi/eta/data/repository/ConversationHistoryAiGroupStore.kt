package io.github.mangi.eta.data.repository

import android.content.Context
import org.json.JSONObject

/** Small per-conversation AI group labels; transcript data and prompt samples are never persisted here. */
internal object ConversationHistoryAiGroupStore {
    private const val PREFERENCES_NAME = "conversation_history_ai_groups"
    private const val GROUPS_KEY = "groups_json"
    private const val MAX_GROUPS = 2_000
    private const val MAX_ID_CHARS = 256
    private const val MAX_LABEL_CHARS = 40

    fun read(context: Context): Map<String, String> {
        val raw = context.applicationContext
            .getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
            .getString(GROUPS_KEY, null)
            ?: return emptyMap()
        val json = runCatching { JSONObject(raw) }.getOrNull() ?: return emptyMap()
        return buildMap {
            val keys = json.keys()
            while (keys.hasNext() && size < MAX_GROUPS) {
                val id = keys.next().trim()
                val label = json.optString(id).trim().take(MAX_LABEL_CHARS)
                if (id.isNotBlank() && id.length <= MAX_ID_CHARS && label.isNotBlank()) {
                    put(id, label)
                }
            }
        }
    }

    fun write(context: Context, groups: Map<String, String>) {
        val json = JSONObject()
        groups.entries
            .filter { (id, label) -> id.isNotBlank() && id.length <= MAX_ID_CHARS && label.isNotBlank() }
            .takeLast(MAX_GROUPS)
            .forEach { (id, label) -> json.put(id, label.trim().take(MAX_LABEL_CHARS)) }
        context.applicationContext
            .getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(GROUPS_KEY, json.toString())
            .apply()
    }
}
