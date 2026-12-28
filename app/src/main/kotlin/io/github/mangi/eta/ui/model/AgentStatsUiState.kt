package io.github.mangi.eta.ui.model

import androidx.compose.runtime.Immutable
import java.time.LocalDate

internal enum class StatsRange(val days: Int?) {
    WEEK(7),
    MONTH(30),
    QUARTER(90),
    ALL(null),
}

@Immutable
internal data class StatsOverviewUi(
    val totalConversations: Int = 0,
    val totalMessages: Int = 0,
    val launchCount: Int = 0,
    val requestsPerDay: Map<LocalDate, Int> = emptyMap(),
)

@Immutable
internal data class UsagePointUi(
    val date: LocalDate,
    val promptTokens: Long,
    val completionTokens: Long,
    val cachedTokens: Long,
    val requestCount: Long = 0,
) {
    val totalTokens: Long get() = promptTokens + completionTokens
}

@Immutable
internal data class ModelUsageUi(
    val name: String,
    val totalTokens: Long,
)

@Immutable
internal data class SourceUsageUi(
    val source: String,
    val promptTokens: Long,
    val completionTokens: Long,
    val cachedTokens: Long,
) {
    val totalTokens: Long get() = promptTokens + completionTokens
}

@Immutable
internal data class UsageStatsUi(
    val range: StatsRange,
    val promptTokens: Long,
    val completionTokens: Long,
    val cachedTokens: Long,
    val points: List<UsagePointUi>,
    val byMonth: Boolean,
    val models: List<ModelUsageUi>,
    val sources: List<SourceUsageUi>,
    val requestCount: Long = 0,
)

@Immutable
internal data class AgentStatsUiState(
    val isLoading: Boolean = true,
    val overview: StatsOverviewUi? = null,
    val range: StatsRange = StatsRange.MONTH,
    val usage: UsageStatsUi? = null,
)
