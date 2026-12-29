package io.github.mangi.eta.config

import org.junit.Assert.assertEquals
import org.junit.Test

class AgentCollaborationModeTransitionTest {
    @Test
    fun leavingPlanPausesAnActiveGoal() {
        assertEquals(
            AgentGoalStatus.PAUSED,
            AgentCollaborationModeTransition.goalStatus(
                currentMode = AgentCollaborationMode.PLAN,
                nextMode = AgentCollaborationMode.DEFAULT,
                currentStatus = AgentGoalStatus.ACTIVE,
                hasObjective = true,
            ),
        )
    }

    @Test
    fun selectingGoalResumesPausedGoalAndOtherTransitionsKeepStatus() {
        assertEquals(
            AgentGoalStatus.ACTIVE,
            AgentCollaborationModeTransition.goalStatus(
                AgentCollaborationMode.DEFAULT,
                AgentCollaborationMode.GOAL,
                AgentGoalStatus.PAUSED,
                hasObjective = true,
            ),
        )
        assertEquals(
            AgentGoalStatus.ACTIVE,
            AgentCollaborationModeTransition.goalStatus(
                AgentCollaborationMode.GOAL,
                AgentCollaborationMode.PLAN,
                AgentGoalStatus.ACTIVE,
                hasObjective = true,
            ),
        )
        assertEquals(
            AgentGoalStatus.COMPLETED,
            AgentCollaborationModeTransition.goalStatus(
                AgentCollaborationMode.GOAL,
                AgentCollaborationMode.DEFAULT,
                AgentGoalStatus.COMPLETED,
                hasObjective = true,
            ),
        )
    }

    @Test
    fun switchingBetweenTeamAndTaskBoardDoesNotChangeAuthorizationOrGoalState() {
        assertEquals(
            AgentGoalStatus.ACTIVE,
            AgentCollaborationModeTransition.goalStatus(
                currentMode = AgentCollaborationMode.TEAM,
                nextMode = AgentCollaborationMode.TASK_BOARD,
                currentStatus = AgentGoalStatus.ACTIVE,
                hasObjective = true,
            ),
        )
        assertEquals(
            AgentGoalStatus.PAUSED,
            AgentCollaborationModeTransition.goalStatus(
                currentMode = AgentCollaborationMode.GOAL,
                nextMode = AgentCollaborationMode.TASK_BOARD,
                currentStatus = AgentGoalStatus.ACTIVE,
                hasObjective = true,
            ),
        )
    }
}
