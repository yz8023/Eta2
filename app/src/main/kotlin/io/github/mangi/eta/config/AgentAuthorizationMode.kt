package io.github.mangi.eta.config

/** Controls whether the Agent asks again before routine actions in interactive chat runs. */
internal enum class AgentAuthorizationMode(val wireValue: String) {
    AUTHORIZE_ALL("authorize_all"),
    ASK_EVERY_TIME("ask_every_time");

    companion object {
        fun fromWireValue(value: String?): AgentAuthorizationMode =
            entries.firstOrNull { it.wireValue == value } ?: AUTHORIZE_ALL
    }
}
