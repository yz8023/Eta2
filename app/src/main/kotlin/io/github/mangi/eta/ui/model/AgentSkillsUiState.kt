package io.github.mangi.eta.ui.model

import androidx.compose.runtime.Immutable

@Immutable
data class AgentSkillsUiState(
    val skills: List<SkillItemUi> = emptyList(),
    val isLoading: Boolean = false,
    val isImporting: Boolean = false,
    val busySkillId: String? = null,
    val replacement: SkillReplacementUi? = null,
    val notice: SkillNoticeUi? = null,
    val externalApps: List<ExternalSkillAppUi> = emptyList(),
    val isScanningExternal: Boolean = false,
    val isRequestingRoot: Boolean = false,
    val externalRootRequired: Boolean = false,
    val editor: SkillEditorUiState? = null,
)

@Immutable
data class SkillEditorUiState(
    val id: String,
    val displayTitle: String,
    val source: String,
    val content: String = "",
    val savedContent: String = "",
    val isLoading: Boolean = true,
    val isSaving: Boolean = false,
    val notice: String? = null,
) {
    val hasUnsavedChanges: Boolean get() = content != savedContent
}

@Immutable
data class ExternalSkillAppUi(
    val packageName: String,
    val appLabel: String,
    val skillCount: Int,
    val skillNames: List<String>,
)

@Immutable
data class SkillReplacementUi(
    val id: String,
    val name: String,
)

@Immutable
data class SkillNoticeUi(
    val id: Long,
    val title: String,
    val message: String,
    val isError: Boolean,
)

@Immutable
data class SkillItemUi(
    val id: String,
    val name: String,
    val description: String,
    val source: String,
    val enabled: Boolean,
    val installed: Boolean,
    val capabilities: List<String>,
    val readable: Boolean = true,
    val displayName: String? = null,
)

val SkillItemUi.displayTitle: String
    get() = displayName?.trim()?.takeIf(String::isNotEmpty) ?: name

internal val SkillItemUi.canDeleteUserSkill: Boolean
    get() = installed && source == "user"
