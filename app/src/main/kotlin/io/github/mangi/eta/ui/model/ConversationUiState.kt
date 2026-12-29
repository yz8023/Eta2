package io.github.mangi.eta.ui.model

import androidx.compose.runtime.Immutable

@Immutable
data class ConversationPaneUiState(
    val conversations: List<ConversationSummaryUi>,
    val selectedConversationId: String?,
    val searchQuery: String,
    val projects: List<ProjectSummaryUi> = emptyList(),
    val activeProjectId: String? = null,
    val historyAiOrganization: ConversationHistoryAiOrganizationUiState = ConversationHistoryAiOrganizationUiState(),
)

@Immutable
data class ConversationHistoryAiOrganizationUiState(
    val isRunning: Boolean = false,
    val completed: Int = 0,
    val total: Int = 0,
    val failed: Int = 0,
    val notice: String? = null,
)

@Immutable
data class ProjectSummaryUi(
    val id: String,
    val name: String,
    val workingDirLabel: String? = null,
    val hasInstructions: Boolean = false,
    val conversationCount: Int = 0,
)

@Immutable
data class ConversationSummaryUi(
    val id: String,
    val title: String,
    val preview: String,
    val timeLabel: String,
    val updatedAtMillis: Long = 0L,
    val mode: ConversationModeUi,
    val isPinned: Boolean = false,
    val isActiveRun: Boolean = false,
    val runStatus: String? = null,
    val characterName: String? = null,
    val characterAvatarPath: String? = null,
    val projectId: String? = null,
    val projectName: String? = null,
    val aiGroupLabel: String? = null,
)

@Immutable
enum class ConversationModeUi {
    Chat,
    PhoneAgent,
    Terminal,
    Automation,
}
