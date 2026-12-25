package io.github.mangi.eta.ui.model

import androidx.compose.runtime.Immutable
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

@Immutable
internal data class ActivityHeatmapDay(
    val date: LocalDate,
    val requestCount: Int,
    val intensity: Int,
    val isFuture: Boolean,
)

@Immutable
internal data class ActivityHeatmapGrid(
    val startSunday: LocalDate,
    val weeks: Int,
    val days: List<ActivityHeatmapDay>,
) {
    fun dayAt(weekIndex: Int, dayOfWeekIndex: Int): ActivityHeatmapDay? {
        if (weekIndex !in 0 until weeks || dayOfWeekIndex !in 0..6) return null
        return days.getOrNull(weekIndex * 7 + dayOfWeekIndex)
    }

    fun dayFor(date: LocalDate): ActivityHeatmapDay? {
        val index = ChronoUnit.DAYS.between(startSunday, date).toInt()
        return days.getOrNull(index)?.takeIf { it.date == date }
    }
}

internal object ActivityHeatmapGridBuilder {
    const val DEFAULT_WEEKS = 53

    fun build(
        requestsPerDay: Map<LocalDate, Int>,
        today: LocalDate,
        weeks: Int = DEFAULT_WEEKS,
    ): ActivityHeatmapGrid {
        require(weeks > 0) { "weeks must be positive" }
        val startSunday = today
            .with(TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY))
            .minusWeeks((weeks - 1L))
        val activeCounts = requestsPerDay
            .asSequence()
            .filter { (date, count) -> !date.isBefore(startSunday) && !date.isAfter(today) && count > 0 }
            .map { it.value }
            .sorted()
            .toList()
        val q1 = activeCounts.getOrNull((activeCounts.size * 0.25).toInt()) ?: 0
        val q2 = activeCounts.getOrNull((activeCounts.size * 0.50).toInt()) ?: 0
        val q3 = activeCounts.getOrNull((activeCounts.size * 0.75).toInt()) ?: 0
        val days = List(weeks * 7) { index ->
            val date = startSunday.plusDays(index.toLong())
            val isFuture = date.isAfter(today)
            val count = if (isFuture) 0 else requestsPerDay[date]?.coerceAtLeast(0) ?: 0
            val intensity = when {
                isFuture || count == 0 -> 0
                activeCounts.size == 1 -> 4
                count <= q1 -> 1
                count <= q2 -> 2
                count <= q3 -> 3
                else -> 4
            }
            ActivityHeatmapDay(
                date = date,
                requestCount = count,
                intensity = intensity,
                isFuture = isFuture,
            )
        }
        return ActivityHeatmapGrid(startSunday, weeks, days)
    }
}
