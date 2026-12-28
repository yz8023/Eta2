package io.github.mangi.eta.ui.state

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.mangi.eta.data.db.EtaDatabase
import io.github.mangi.eta.data.db.UsageSource
import io.github.mangi.eta.data.repository.StatsRepository
import io.github.mangi.eta.ui.model.AgentStatsUiState
import io.github.mangi.eta.ui.model.ModelUsageUi
import io.github.mangi.eta.ui.model.SourceUsageUi
import io.github.mangi.eta.ui.model.StatsOverviewUi
import io.github.mangi.eta.ui.model.StatsRange
import io.github.mangi.eta.ui.model.UsagePointUi
import io.github.mangi.eta.ui.model.UsageStatsUi
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 数据统计页状态：概览、热力图、用量趋势、模型与来源分布。 */
internal class AgentStatsStore(
    context: Context,
    private val scope: CoroutineScope,
) {
    private val appContext = context.applicationContext
    private var usageJob: Job? = null

    var state by mutableStateOf(AgentStatsUiState())
        private set

    fun refresh() {
        scope.launch(Dispatchers.IO) {
            val database = EtaDatabase.get(appContext)
            val conversationDao = database.conversationDao()
            val usageDao = database.usageRecordDao()
            val today = LocalDate.now()
            val heatStart = today
                .with(TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY))
                .minusWeeks(52)
            val heatSince = heatStart.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            val requestsPerDay = usageDao.getRequestCountPerDay(UsageSource.CHAT.name, heatSince)
                .mapNotNull { row ->
                    runCatching { LocalDate.parse(row.day) to row.count }.getOrNull()
                }
                .toMap()
            val overview = StatsOverviewUi(
                totalConversations = conversationDao.countAllConversations(),
                totalMessages = conversationDao.countAllMessages(),
                launchCount = StatsRepository.launchCount(appContext),
                requestsPerDay = requestsPerDay,
            )
            withContext(Dispatchers.Main) {
                state = state.copy(isLoading = false, overview = overview)
            }
            loadUsage(state.range)
        }
    }

    fun setRange(range: StatsRange) {
        if (range == state.range) return
        state = state.copy(range = range)
        loadUsage(range)
    }

    private fun loadUsage(range: StatsRange) {
        usageJob?.cancel()
        usageJob = scope.launch(Dispatchers.IO) {
            val database = EtaDatabase.get(appContext)
            val dao = database.usageRecordDao()
            val today = LocalDate.now()
            val zone = ZoneId.systemDefault()
            val startDate = range.days?.let { today.minusDays(it - 1L) }
            val since = startDate?.atStartOfDay(zone)?.toInstant()?.toEpochMilli() ?: 0L
            val totals = dao.getTotals(since)
            val byMonth = range.days == null
            val buckets = dao.getTotalsByBucket(if (byMonth) "%Y-%m" else "%Y-%m-%d", since)
            val points = if (byMonth) {
                monthlyPoints(buckets, today)
            } else {
                dailyPoints(buckets, checkNotNull(startDate), today)
            }
            val usage = UsageStatsUi(
                range = range,
                promptTokens = totals.promptTokens,
                completionTokens = totals.completionTokens,
                cachedTokens = totals.cachedTokens,
                points = points,
                byMonth = byMonth,
                models = dao.getTotalsByModel(since).map { row ->
                    ModelUsageUi(
                        name = row.modelName?.takeIf(String::isNotBlank)
                            ?: row.modelId?.takeIf(String::isNotBlank)
                            ?: "unknown",
                        totalTokens = row.promptTokens + row.completionTokens,
                    )
                },
                sources = dao.getTotalsBySource(since).map { row ->
                    SourceUsageUi(
                        source = row.source,
                        promptTokens = row.promptTokens,
                        completionTokens = row.completionTokens,
                        cachedTokens = row.cachedTokens,
                    )
                },
                requestCount = totals.requestCount,
            )
            withContext(Dispatchers.Main) {
                state = state.copy(usage = usage, range = range)
            }
        }
    }

    private fun dailyPoints(
        buckets: List<io.github.mangi.eta.data.db.UsageBucketRow>,
        start: LocalDate,
        today: LocalDate,
    ): List<UsagePointUi> {
        val byDate = buckets.associateBy { it.bucket }
        return generateSequence(start) { it.plusDays(1) }
            .takeWhile { !it.isAfter(today) }
            .map { date -> byDate[date.toString()].toPoint(date) }
            .toList()
    }

    private fun monthlyPoints(
        buckets: List<io.github.mangi.eta.data.db.UsageBucketRow>,
        today: LocalDate,
    ): List<UsagePointUi> {
        val byMonth = buckets.mapNotNull { bucket ->
            runCatching { YearMonth.parse(bucket.bucket) to bucket }.getOrNull()
        }.toMap()
        val first = byMonth.keys.minOrNull() ?: return emptyList()
        val current = YearMonth.from(today)
        return generateSequence(first) { it.plusMonths(1) }
            .takeWhile { !it.isAfter(current) }
            .map { month -> byMonth[month].toPoint(month.atDay(1)) }
            .toList()
    }

    private fun io.github.mangi.eta.data.db.UsageBucketRow?.toPoint(date: LocalDate) = UsagePointUi(
        date = date,
        promptTokens = this?.promptTokens ?: 0,
        completionTokens = this?.completionTokens ?: 0,
        cachedTokens = this?.cachedTokens ?: 0,
        requestCount = this?.requestCount ?: 0,
    )
}
