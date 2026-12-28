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
data class ExternalConversationMessageUi(
    val id: String,
    val role: String,
    val content: String,
    val toolName: String? = null,
    val authorName: String? = null,
)
