package io.github.mangi.eta.config

/** User-facing conversation mode; deliberately separate from operation authorization. */
enum class AgentCollaborationMode(val wireValue: String) {
    DEFAULT("default"),
    TEAM("team"),
    TASK_BOARD("task_board"),
    PLAN("plan"),
    GOAL("goal"),
    OPTIMIZE("optimize");

    companion object {
        fun fromWireValue(value: String?): AgentCollaborationMode =
            entries.firstOrNull { it.wireValue == value } ?: DEFAULT
    }
}

enum class AgentGoalStatus(val wireValue: String) {
    INACTIVE("inactive"),
    ACTIVE("active"),
    PAUSED("paused"),
    COMPLETED("completed");

    companion object {
        fun fromWireValue(value: String?): AgentGoalStatus =
            entries.firstOrNull { it.wireValue == value } ?: INACTIVE
    }
}

internal object AgentCollaborationModeTransition {
    fun goalStatus(
        currentMode: AgentCollaborationMode,
        nextMode: AgentCollaborationMode,
        currentStatus: AgentGoalStatus,
        hasObjective: Boolean,
    ): AgentGoalStatus = when {
        nextMode == AgentCollaborationMode.GOAL && currentStatus == AgentGoalStatus.PAUSED ->
            AgentGoalStatus.ACTIVE
        nextMode == AgentCollaborationMode.DEFAULT &&
            currentMode != AgentCollaborationMode.DEFAULT &&
            currentStatus == AgentGoalStatus.ACTIVE &&
            hasObjective -> AgentGoalStatus.PAUSED
        else -> currentStatus
    }
}
