package io.github.mangi.eta.config

/**
 * Controls routine task execution in interactive chat runs.
 * AUTHORIZE_ALL auto-continues in-scope operations except protected system-level actions.
 */
enum class AgentAuthorizationMode(val wireValue: String) {
    AUTHORIZE_ALL("authorize_all"),
    ASK_EVERY_TIME("ask_every_time");

    companion object {
        fun fromWireValue(value: String?): AgentAuthorizationMode =
            entries.firstOrNull { it.wireValue == value } ?: AUTHORIZE_ALL
    }
}
