package io.github.mangi.eta.ui.model

import androidx.compose.runtime.Immutable
import io.github.mangi.eta.data.repository.ExternalHistoryKind

@Immutable
data class ExternalHistorySourceUi(
    val id: String,
    val label: String,
    val packageName: String,
    val databasePath: String,
    val kind: ExternalHistoryKind = ExternalHistoryKind.ETA,
)

@Immutable
data class ExternalConversationViewerState(
    val source: ExternalHistorySourceUi,
    val conversationId: String,
    val title: String,
    val loading: Boolean = true,
    val messages: List<ExternalConversationMessageUi> = emptyList(),
)

@Immutable
data class ExternalConversationMessageUi(
    val id: String,
    val role: String,
    val content: String,
    val toolName: String? = null,
)
