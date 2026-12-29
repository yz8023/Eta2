package io.github.mangi.eta.ui.model

import io.github.mangi.eta.agent.model.AgentFileReference
import io.github.mangi.eta.config.AgentAuthorizationMode
import io.github.mangi.eta.config.AgentCollaborationMode
import io.github.mangi.eta.data.model.ReasoningEffort

sealed interface AgentHomeAction {
    data object LoadEarlierMessages : AgentHomeAction
    data class HistoryViewportChanged(val atLatest: Boolean) : AgentHomeAction
    data object RetryConversationLoad : AgentHomeAction
    data object CompactContext : AgentHomeAction
    data class ReasoningEffortChanged(val effort: ReasoningEffort) : AgentHomeAction
    data class AuthorizationModeChanged(val mode: AgentAuthorizationMode) : AgentHomeAction
    data class CollaborationModeChanged(val mode: AgentCollaborationMode) : AgentHomeAction
    data class GoalEdited(val objective: String, val checkpoint: String) : AgentHomeAction
    data object GoalCompleted : AgentHomeAction
    data object OpenConversationKnowledgeGraph : AgentHomeAction
    data object ClearKnowledgeMemorySelection : AgentHomeAction
    data class ModelSelected(val modelId: String) : AgentHomeAction
    data class SubmitMessage(val text: String) : AgentHomeAction
    data class ApplySkillSelection(val skillIds: List<String>) : AgentHomeAction
    data class RemoveSelectedSkill(val skillId: String) : AgentHomeAction
    data object ClearSelectedSkills : AgentHomeAction
    data object ContinueLastTurn : AgentHomeAction
    data class InterruptAndSubmitMessage(val text: String) : AgentHomeAction
    data class SteerQueuedMessage(val id: String) : AgentHomeAction
    data class RecallQueuedMessage(val id: String, val currentDraftText: String) : AgentHomeAction
    data class RemoveQueuedMessage(val id: String) : AgentHomeAction
    data object StopRun : AgentHomeAction
    data class ImageAttached(val uri: String) : AgentHomeAction
    data class RemoveImage(val id: String) : AgentHomeAction
    data class FilesAttached(val uris: List<String>) : AgentHomeAction
    data class FolderAttached(val uri: String) : AgentHomeAction
    data class FilePathAttached(val path: String) : AgentHomeAction
    data class AppAttached(val reference: AgentFileReference) : AgentHomeAction
    data class RemoveFileReference(val id: String) : AgentHomeAction
    data class EditMessage(val id: String) : AgentHomeAction
    data object CancelMessageEdit : AgentHomeAction
    data class DeleteMessage(val id: String) : AgentHomeAction
    data class RegenerateMessage(val id: String) : AgentHomeAction
    data class BranchConversation(val conversationId: String, val messageId: String) : AgentHomeAction
    data class SelectReplyCandidate(val id: String, val index: Int) : AgentHomeAction
    data class AnswerUserQuestion(val runId: String, val questionId: String, val optionId: String) : AgentHomeAction
    data object OpenTools : AgentHomeAction
    data object OpenSkills : AgentHomeAction
    data object OpenPermissions : AgentHomeAction
    data object OpenSystemEnhance : AgentHomeAction
    data object OpenSettings : AgentHomeAction
    data object OpenBrowser : AgentHomeAction
    data object ExpandRunTrace : AgentHomeAction
}

sealed interface PermissionHealthAction {
    data class OpenItemAction(val itemId: String) : PermissionHealthAction
    data object NavigateBack : PermissionHealthAction
}

sealed interface AgentToolsAction {
    data object OpenXposedModuleBuilder : AgentToolsAction
    data object OpenEnhancements : AgentToolsAction
    data object OpenPermissions : AgentToolsAction
    data object NavigateBack : AgentToolsAction
    data object OpenBrowser : AgentToolsAction
    data object OpenWebToolsSettings : AgentToolsAction
    data object OpenImageGenSettings : AgentToolsAction
}

sealed interface AgentSkillsAction {
    data object NavigateBack : AgentSkillsAction
    data class ImportZip(val uri: String) : AgentSkillsAction
    data class ExportSkillZip(val skillId: String, val destinationUri: String) : AgentSkillsAction
    data class OpenEditor(val skillId: String) : AgentSkillsAction
    data class EditSkillDraft(val content: String) : AgentSkillsAction
    data object SaveSkillDraft : AgentSkillsAction
    data object CancelSkillEditor : AgentSkillsAction
    data object ConfirmZipReplacement : AgentSkillsAction
    data object CancelZipReplacement : AgentSkillsAction
    data object DismissNotice : AgentSkillsAction
    data class ToggleSkill(val skillId: String, val enabled: Boolean) : AgentSkillsAction
    data class DeleteSkill(val skillId: String) : AgentSkillsAction
    data class SetAllSkillsEnabled(val enabled: Boolean) : AgentSkillsAction
    data object DeleteAllUserSkills : AgentSkillsAction
    data class ReinstallBuiltin(val skillId: String) : AgentSkillsAction
    data object ReinstallAllBuiltins : AgentSkillsAction
    data object RequestRootAndScanExternalSkills : AgentSkillsAction
    data class ScanExternalSkills(val packageName: String?) : AgentSkillsAction
    data class ImportExternalSkills(val packageName: String) : AgentSkillsAction
}

sealed interface AgentSystemEnhanceAction {
    data object NavigateBack : AgentSystemEnhanceAction
    data object RequestRoot : AgentSystemEnhanceAction
    data object RefreshRoot : AgentSystemEnhanceAction
}

sealed interface AgentMemoryAction {
    data object NavigateBack : AgentMemoryAction
    data class ToggleEnabled(val enabled: Boolean) : AgentMemoryAction
    data object EnableReadWriteTools : AgentMemoryAction
    data class DraftChanged(val content: String) : AgentMemoryAction
    data object Save : AgentMemoryAction
    data object Clear : AgentMemoryAction
    data object DismissNotice : AgentMemoryAction
}
