package io.github.mangi.eta.ui.screens.stats

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.R
import io.github.mangi.eta.data.db.UsageSource
import io.github.mangi.eta.ui.components.ChoiceChip
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.model.ActivityHeatmapGridBuilder
import io.github.mangi.eta.ui.model.AgentStatsUiState
import io.github.mangi.eta.ui.model.StatsOverviewUi
import io.github.mangi.eta.ui.model.StatsRange
import io.github.mangi.eta.ui.model.UsagePointUi
import io.github.mangi.eta.ui.model.UsageStatsUi
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.min
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

private const val RANKING_LIMIT = 8

@Composable
internal fun StatsScreen(
    state: AgentStatsUiState,
    onBack: () -> Unit,
    onRangeChange: (StatsRange) -> Unit,
) {
    ScaffoldPage(
        title = stringResource(R.string.stats_page_title),
        onBack = onBack,
    ) {
        if (state.isLoading) {
            item(key = "stats-loading") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 64.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(size = 28.dp)
                }
            }
            return@ScaffoldPage
        }
        state.overview?.let { overview ->
            item(key = "stats-heatmap") {
                HeatmapCard(
                    requestsPerDay = overview.requestsPerDay,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
            item(key = "stats-overview") {
                StatsGrid(
                    stats = overview,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
        item(key = "stats-usage-header") {
            UsageHeader(
                range = state.range,
                onRangeChange = onRangeChange,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            )
        }
        val usage = state.usage
        if (
            usage == null ||
            (usage.promptTokens + usage.completionTokens == 0L && usage.requestCount == 0L)
        ) {
            item(key = "stats-usage-empty") {
                EmptyUsageCard(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
            }
        } else {
            item(key = "stats-usage-totals") {
                UsageTotalsGrid(
                    usage = usage,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
            item(key = "stats-usage-trend") {
                UsageTrendCard(
                    usage = usage,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
            item(key = "stats-usage-models") {
                RankingCard(
                    title = stringResource(R.string.stats_by_model),
                    items = usage.models.map { it.name to it.totalTokens },
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
            item(key = "stats-usage-sources") {
                RankingCard(
                    title = stringResource(R.string.stats_by_source),
                    items = usage.sources.map { sourceLabel(it.source) to it.totalTokens },
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun HeatmapCard(requestsPerDay: Map<LocalDate, Int>, modifier: Modifier = Modifier) {
    val colors = MiuixTheme.colorScheme
    Card(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.stats_heatmap_title),
                style = MiuixTheme.textStyles.title3,
            )
            ChatHeatmap(requestsPerDay = requestsPerDay)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.stats_heatmap_less),
                    style = MiuixTheme.textStyles.footnote2,
                    color = colors.onSurfaceVariantSummary,
                )
                Spacer(Modifier.width(2.dp))
                listOf(0f, 0.25f, 0.5f, 0.75f, 1f).forEach { alpha ->
                    HeatmapCell(alpha = alpha, sizeDp = 10)
                }
                Spacer(Modifier.width(2.dp))
                Text(
                    text = stringResource(R.string.stats_heatmap_more),
                    style = MiuixTheme.textStyles.footnote2,
                    color = colors.onSurfaceVariantSummary,
                )
            }
        }
    }
}

@Composable
private fun ChatHeatmap(requestsPerDay: Map<LocalDate, Int>) {
    val today = LocalDate.now()
    val grid = remember(requestsPerDay, today) {
        ActivityHeatmapGridBuilder.build(requestsPerDay, today)
    }
    var selectedEpochDay by rememberSaveable { mutableStateOf<Long?>(null) }
    val selectedDay = selectedEpochDay?.let { grid.dayFor(LocalDate.ofEpochDay(it)) }
    val locale = LocalLocale.current.platformLocale
    val dateFormatter = remember(locale) {
        DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
    }
    val daySummary = if (selectedDay != null) {
        stringResource(
            R.string.stats_heatmap_day_detail,
            selectedDay.date.format(dateFormatter),
            selectedDay.requestCount,
        )
    } else {
        stringResource(R.string.stats_heatmap_tap_hint)
    }
    val colors = MiuixTheme.colorScheme
    val labelStyle = TextStyle(fontSize = 8.sp, color = colors.onSurfaceVariantSummary)
    val textMeasurer = rememberTextMeasurer()
    val monthLabels = remember(grid.startSunday, grid.weeks, locale, labelStyle, textMeasurer) {
        (0 until grid.weeks).mapNotNull { weekIndex ->
            val weekStart = grid.startSunday.plusDays((weekIndex * 7).toLong())
            val firstOfMonth = (0..6)
                .asSequence()
                .map { weekStart.plusDays(it.toLong()) }
                .firstOrNull { it.dayOfMonth == 1 }
                ?: return@mapNotNull null
            val label = if (firstOfMonth.monthValue == 1) {
                firstOfMonth.year.toString()
            } else {
                firstOfMonth.month.getDisplayName(
                    java.time.format.TextStyle.SHORT,
                    locale,
                )
            }
            weekIndex to textMeasurer.measure(label, labelStyle)
        }
    }
    val cellSize = 11.dp
    val cellSpacing = 2.dp
    val monthLabelHeight = 14.dp
    val monthLabelGap = 2.dp
    val gridWidth = cellSize * grid.weeks + cellSpacing * (grid.weeks - 1)
    val gridHeight = monthLabelHeight + monthLabelGap + cellSize * 7 + cellSpacing * 6
    val dowLabels = listOf(
        "",
        stringResource(R.string.stats_dow_mon),
        "",
        stringResource(R.string.stats_dow_wed),
        "",
        stringResource(R.string.stats_dow_fri),
        "",
    )
    val scrollState = rememberScrollState(initial = Int.MAX_VALUE)

    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Column(
            modifier = Modifier.width(12.dp),
            verticalArrangement = Arrangement.spacedBy(cellSpacing),
        ) {
            Spacer(Modifier.height(monthLabelHeight))
            dowLabels.forEach { label ->
                Box(
                    modifier = Modifier.size(cellSize),
                    contentAlignment = Alignment.Center,
                ) {
                    if (label.isNotEmpty()) {
                        Text(
                            text = label,
                            style = MiuixTheme.textStyles.footnote2.copy(fontSize = 8.sp),
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }
            }
        }
        Column(
            modifier = Modifier.horizontalScroll(scrollState),
        ) {
            Canvas(
                modifier = Modifier
                    .width(gridWidth)
                    .height(gridHeight)
                    .semantics { contentDescription = daySummary }
                    .pointerInput(grid, today) {
                        detectTapGestures { offset ->
                            val cellPx = cellSize.toPx()
                            val spacingPx = cellSpacing.toPx()
                            val monthHeightPx = monthLabelHeight.toPx()
                            val monthGapPx = monthLabelGap.toPx()
                            val stride = cellPx + spacingPx
                            val rowY = offset.y - monthHeightPx - monthGapPx
                            if (rowY < 0f) return@detectTapGestures
                            val weekIndex = (offset.x / stride).toInt()
                            val dayIndex = (rowY / stride).toInt()
                            if (weekIndex !in 0 until grid.weeks || dayIndex !in 0..6) {
                                return@detectTapGestures
                            }
                            val withinCellX = offset.x - weekIndex * stride
                            val withinCellY = rowY - dayIndex * stride
                            if (withinCellX > cellPx || withinCellY > cellPx) {
                                return@detectTapGestures
                            }
                            grid.dayAt(weekIndex, dayIndex)
                                ?.takeUnless { it.isFuture }
                                ?.let { selectedEpochDay = it.date.toEpochDay() }
                        }
                    }
            ) {
                val cellPx = cellSize.toPx()
                val spacingPx = cellSpacing.toPx()
                val stride = cellPx + spacingPx
                val monthHeightPx = monthLabelHeight.toPx()
                val monthGapPx = monthLabelGap.toPx()
                val gridTop = monthHeightPx + monthGapPx
                val cornerRadius = CornerRadius(2.dp.toPx())
                val borderWidth = 1.25.dp.toPx()
                val intensityAlpha = listOf(0f, 0.25f, 0.5f, 0.75f, 1f)

                monthLabels.forEach { (weekIndex, label) ->
                    val y = (monthHeightPx - label.size.height) / 2f
                    drawText(
                        label,
                        topLeft = Offset(weekIndex * stride, y),
                    )
                }
                grid.days.forEachIndexed { index, day ->
                    val weekIndex = index / 7
                    val dayOfWeekIndex = index % 7
                    val left = weekIndex * stride
                    val top = gridTop + dayOfWeekIndex * stride
                    val color = when {
                        day.isFuture -> colors.surfaceVariant.copy(alpha = 0.3f)
                        day.intensity == 0 -> colors.surfaceVariant
                        else -> colors.primary.copy(alpha = intensityAlpha[day.intensity])
                    }
                    val cellTopLeft = Offset(left, top)
                    val cellSizePx = Size(cellPx, cellPx)
                    drawRoundRect(
                        color = color,
                        topLeft = cellTopLeft,
                        size = cellSizePx,
                        cornerRadius = cornerRadius,
                    )
                    if (selectedEpochDay == day.date.toEpochDay()) {
                        drawRoundRect(
                            color = colors.onSurface,
                            topLeft = cellTopLeft,
                            size = cellSizePx,
                            cornerRadius = cornerRadius,
                            style = Stroke(width = borderWidth),
                        )
                    }
                }
            }
        }
    }
    Text(
        text = daySummary,
        style = MiuixTheme.textStyles.footnote2,
        color = colors.onSurfaceVariantSummary,
    )
}

@Composable
private fun HeatmapCell(alpha: Float, sizeDp: Int) {
    val colors = MiuixTheme.colorScheme
    val color = when {
        alpha < 0f -> colors.surfaceVariant.copy(alpha = 0.3f)
        alpha == 0f -> colors.surfaceVariant
        else -> colors.primary.copy(alpha = alpha)
    }
    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(color),
    )
}

@Composable
private fun StatsGrid(stats: StatsOverviewUi, modifier: Modifier = Modifier) {
    val chatRequests = stats.requestsPerDay.values.sumOf { it.toLong() }
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            StatCard(
                modifier = Modifier.weight(1f),
                label = stringResource(R.string.stats_total_conversations),
                value = formatCount(stats.totalConversations.toLong()),
            )
            StatCard(
                modifier = Modifier.weight(1f),
                label = stringResource(R.string.stats_overview_requests),
                value = formatCount(chatRequests),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            StatCard(
                modifier = Modifier.weight(1f),
                label = stringResource(R.string.stats_total_messages),
                value = formatCount(stats.totalMessages.toLong()),
            )
            StatCard(
                modifier = Modifier.weight(1f),
                label = stringResource(R.string.stats_launch_count),
                value = formatCount(stats.launchCount.toLong()),
            )
        }
    }
}

@Composable
private fun UsageHeader(
    range: StatsRange,
    onRangeChange: (StatsRange) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = stringResource(R.string.stats_usage_title),
            style = MiuixTheme.textStyles.title3,
        )
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            StatsRange.entries.forEach { option ->
                ChoiceChip(
                    text = stringResource(rangeLabel(option)),
                    selected = option == range,
                    onClick = { onRangeChange(option) },
                )
            }
        }
    }
}

private fun rangeLabel(range: StatsRange): Int = when (range) {
    StatsRange.WEEK -> R.string.stats_range_7d
    StatsRange.MONTH -> R.string.stats_range_30d
    StatsRange.QUARTER -> R.string.stats_range_90d
    StatsRange.ALL -> R.string.stats_range_all
}

@Composable
private fun EmptyUsageCard(modifier: Modifier = Modifier) {
    Card(modifier = modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.stats_no_usage),
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.padding(24.dp),
        )
    }
}

@Composable
private fun UsageTotalsGrid(usage: UsageStatsUi, modifier: Modifier = Modifier) {
    val averagePerRequest = if (usage.requestCount > 0L) {
        (usage.promptTokens + usage.completionTokens) / usage.requestCount
    } else {
        null
    }
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            StatCard(
                modifier = Modifier.weight(1f),
                label = stringResource(R.string.stats_input_tokens),
                value = formatTokens(usage.promptTokens),
            )
            StatCard(
                modifier = Modifier.weight(1f),
                label = stringResource(R.string.stats_output_tokens),
                value = formatTokens(usage.completionTokens),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            StatCard(
                modifier = Modifier.weight(1f),
                label = stringResource(R.string.stats_api_requests),
                value = formatCount(usage.requestCount),
            )
            StatCard(
                modifier = Modifier.weight(1f),
                label = stringResource(R.string.stats_avg_tokens_per_request),
                value = averagePerRequest?.let(::formatTokens) ?: "—",
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            StatCard(
                modifier = Modifier.weight(1f),
                label = stringResource(R.string.stats_cached_tokens),
                value = formatTokens(usage.cachedTokens),
            )
            StatCard(
                modifier = Modifier.weight(1f),
                label = stringResource(R.string.stats_cache_hit_rate),
                value = if (usage.promptTokens > 0) {
                    "%.1f%%".format(usage.cachedTokens * 100.0 / usage.promptTokens)
                } else {
                    "-"
                },
            )
        }
    }
}

@Composable
private fun UsageTrendCard(usage: UsageStatsUi, modifier: Modifier = Modifier) {
    var selectedIndex by rememberSaveable(usage.range) { mutableStateOf<Int?>(null) }
    val selected = selectedIndex?.let { usage.points.getOrNull(it) }
    val dateFormatter = remember(usage.byMonth) {
        if (usage.byMonth) {
            DateTimeFormatter.ofPattern("yyyy-MM")
        } else {
            DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
        }
    }
    Card(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(
                    if (usage.byMonth) R.string.stats_usage_monthly else R.string.stats_usage_daily,
                ),
                style = MiuixTheme.textStyles.title3,
            )
            UsageReadout(
                label = selected?.date?.format(dateFormatter)
                    ?: stringResource(R.string.stats_usage_period_total),
                requestCount = selected?.requestCount ?: usage.requestCount,
                promptTokens = selected?.promptTokens ?: usage.promptTokens,
                cachedTokens = selected?.cachedTokens ?: usage.cachedTokens,
                completionTokens = selected?.completionTokens ?: usage.completionTokens,
            )
            UsageChartLegend()
            UsageColumnChart(
                points = usage.points,
                byMonth = usage.byMonth,
                selectedIndex = selectedIndex,
                onSelect = { index -> selectedIndex = index.takeIf { it != selectedIndex } },
            )
        }
    }
}

@Composable
private fun UsageReadout(
    label: String,
    requestCount: Long,
    promptTokens: Long,
    cachedTokens: Long,
    completionTokens: Long,
) {
    val colors = MiuixTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = label,
                    style = MiuixTheme.textStyles.footnote1,
                    color = colors.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = formatTokens(promptTokens + completionTokens),
                    style = MiuixTheme.textStyles.title1,
                    color = colors.onSurface,
                )
            }
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = stringResource(R.string.stats_readout_requests),
                    style = MiuixTheme.textStyles.footnote2,
                    color = colors.onSurfaceVariantSummary,
                )
                Text(
                    text = formatCount(requestCount),
                    style = MiuixTheme.textStyles.body1,
                    color = colors.onSurface,
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(
                R.string.stats_readout_input to promptTokens,
                R.string.stats_readout_cached to cachedTokens,
                R.string.stats_readout_output to completionTokens,
            ).forEach { (labelRes, tokens) ->
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = stringResource(labelRes),
                        style = MiuixTheme.textStyles.footnote2,
                        color = colors.onSurfaceVariantSummary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = formatTokens(tokens),
                        style = MiuixTheme.textStyles.footnote1,
                        color = colors.onSurface,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun UsageChartLegend() {
    val colors = MiuixTheme.colorScheme
    Row(
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LegendItem(
            color = colors.primary,
            label = stringResource(R.string.stats_readout_input),
        )
        LegendItem(
            color = colors.onSurfaceVariantActions,
            label = stringResource(R.string.stats_readout_output),
        )
    }
}

@Composable
private fun LegendItem(color: androidx.compose.ui.graphics.Color, label: String) {
    val colors = MiuixTheme.colorScheme
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(color),
        )
        Text(
            text = label,
            style = MiuixTheme.textStyles.footnote2,
            color = colors.onSurfaceVariantSummary,
        )
    }
}

@Composable
private fun UsageColumnChart(
    points: List<UsagePointUi>,
    byMonth: Boolean,
    selectedIndex: Int?,
    onSelect: (Int) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val labelStyle = TextStyle(fontSize = 10.sp, color = colors.onSurfaceVariantSummary)
    val textMeasurer = rememberTextMeasurer()
    val axisMax = remember(points) { niceCeil(points.maxOfOrNull { it.totalTokens } ?: 0L) }
    val yLabels = remember(axisMax, labelStyle) {
        listOf(axisMax, axisMax / 2, 0L).map { textMeasurer.measure(formatAxis(it), labelStyle) }
    }
    val xFormatter = remember(byMonth) {
        DateTimeFormatter.ofPattern(if (byMonth) "yyyy-MM" else "M/d")
    }
    val xLabels = remember(points, labelStyle) {
        val indexes = if (points.size >= 3) {
            listOf(0, points.lastIndex / 2, points.lastIndex)
        } else {
            points.indices.toList()
        }
        indexes.map { it to textMeasurer.measure(points[it].date.format(xFormatter), labelStyle) }
    }
    val axisWidth = (yLabels.maxOfOrNull { it.size.width } ?: 0).toFloat()

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(180.dp)
            .pointerInput(points.size, axisWidth) {
                detectTapGestures { offset ->
                    val plotLeft = axisWidth + 8.dp.toPx()
                    if (points.isEmpty() || offset.x < plotLeft) return@detectTapGestures
                    val slot = (size.width - plotLeft) / points.size
                    onSelect(((offset.x - plotLeft) / slot).toInt().coerceIn(points.indices))
                }
            },
    ) {
        val plotLeft = axisWidth + 8.dp.toPx()
        val xLabelHeight = (xLabels.maxOfOrNull { it.second.size.height } ?: 0) + 6.dp.toPx()
        val plotTop = yLabels.first().size.height / 2f
        val plotBottom = size.height - xLabelHeight
        val plotHeight = plotBottom - plotTop
        val plotWidth = size.width - plotLeft

        yLabels.forEachIndexed { index, label ->
            val y = plotTop + plotHeight * index / 2f
            drawLine(
                color = colors.dividerLine,
                start = Offset(plotLeft, y),
                end = Offset(size.width, y),
                strokeWidth = 1f,
            )
            drawText(label, topLeft = Offset(axisWidth - label.size.width, y - label.size.height / 2f))
        }
        if (points.isEmpty() || axisMax <= 0) return@Canvas
        val slot = plotWidth / points.size
        val gap = min(2.dp.toPx(), slot * 0.3f)
        val barWidth = min(24.dp.toPx(), slot - gap).coerceAtLeast(1f)
        points.forEachIndexed { index, point ->
            if (point.totalTokens <= 0) return@forEachIndexed
            val inputHeight = point.promptTokens.toFloat() / axisMax * plotHeight
            val outputHeight = point.completionTokens.toFloat() / axisMax * plotHeight
            val left = plotLeft + slot * index + (slot - barWidth) / 2
            val alpha = if (selectedIndex == null || selectedIndex == index) 1f else 0.32f
            drawRect(
                color = colors.primary.copy(alpha = alpha),
                topLeft = Offset(left, plotBottom - inputHeight),
                size = Size(barWidth, inputHeight),
            )
            drawRect(
                color = colors.onSurfaceVariantActions.copy(alpha = alpha),
                topLeft = Offset(left, plotBottom - inputHeight - outputHeight),
                size = Size(barWidth, outputHeight),
            )
        }
        xLabels.forEach { (index, label) ->
            val center = plotLeft + slot * (index + 0.5f)
            val x = (center - label.size.width / 2f).coerceIn(plotLeft, size.width - label.size.width)
            drawText(label, topLeft = Offset(x, size.height - label.size.height))
        }
    }
}

@Composable
private fun RankingCard(
    title: String,
    items: List<Pair<String, Long>>,
    modifier: Modifier = Modifier,
) {
    val otherLabel = stringResource(R.string.stats_other)
    val rows = remember(items, otherLabel) {
        val sorted = items.filter { it.second > 0 }.sortedByDescending { it.second }
        if (sorted.size <= RANKING_LIMIT) {
            sorted
        } else {
            sorted.take(RANKING_LIMIT - 1) + (otherLabel to sorted.drop(RANKING_LIMIT - 1).sumOf { it.second })
        }
    }
    if (rows.isEmpty()) return
    val total = rows.sumOf { it.second }
    val max = rows.maxOf { it.second }

    Card(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(text = title, style = MiuixTheme.textStyles.title3)
            rows.forEach { (label, tokens) ->
                RankingRow(
                    label = label,
                    tokens = tokens,
                    fraction = tokens.toFloat() / max,
                    share = tokens.toFloat() / total,
                )
            }
        }
    }
}

@Composable
private fun RankingRow(label: String, tokens: Long, fraction: Float, share: Float) {
    val colors = MiuixTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = label,
                style = MiuixTheme.textStyles.body2,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "${formatTokens(tokens)} · ${"%.0f".format(share * 100)}%",
                style = MiuixTheme.textStyles.footnote1,
                color = colors.onSurfaceVariantSummary,
            )
        }
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp),
        ) {
            val width = (size.width * fraction).coerceAtLeast(size.height)
            val radius = CornerRadius(min(4.dp.toPx(), size.height / 2))
            val path = Path().apply {
                addRoundRect(
                    RoundRect(
                        left = 0f,
                        top = 0f,
                        right = width,
                        bottom = size.height,
                        topLeftCornerRadius = CornerRadius.Zero,
                        bottomLeftCornerRadius = CornerRadius.Zero,
                        topRightCornerRadius = radius,
                        bottomRightCornerRadius = radius,
                    ),
                )
            }
            drawPath(path, colors.primary)
        }
    }
}

@Composable
private fun sourceLabel(source: String): String {
    val usageSource = runCatching { UsageSource.valueOf(source) }.getOrNull()
        ?: return source
    return stringResource(
        when (usageSource) {
            UsageSource.CHAT -> R.string.stats_source_chat
            UsageSource.COMPRESSION -> R.string.stats_source_compression
            UsageSource.TITLE -> R.string.stats_source_title
            UsageSource.SUGGESTION -> R.string.stats_source_suggestion
            UsageSource.TRANSLATION -> R.string.stats_source_translation
            UsageSource.MEMORY -> R.string.stats_source_memory
            UsageSource.OCR -> R.string.stats_source_ocr
        },
    )
}

@Composable
private fun StatCard(
    modifier: Modifier = Modifier,
    label: String,
    value: String,
) {
    val colors = MiuixTheme.colorScheme
    Card(modifier = modifier) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = value,
                style = MiuixTheme.textStyles.title2,
                color = colors.onSurface,
            )
            Text(
                text = label,
                style = MiuixTheme.textStyles.footnote1,
                color = colors.onSurfaceVariantSummary,
            )
        }
    }
}

private fun niceCeil(value: Long): Long {
    if (value <= 0) return 0
    var magnitude = 1L
    while (magnitude * 10 <= value) magnitude *= 10
    return listOf(10L, 15L, 20L, 25L, 30L, 40L, 50L, 60L, 80L, 100L)
        .map { it * magnitude / 10 }
        .first { it >= value }
}

private fun formatAxis(count: Long): String {
    val (value, unit) = when {
        count >= 1_000_000_000 -> count / 1_000_000_000.0 to "B"
        count >= 1_000_000 -> count / 1_000_000.0 to "M"
        count >= 1_000 -> count / 1_000.0 to "K"
        else -> count.toDouble() to ""
    }
    return BigDecimal(value).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() + unit
}

private fun formatCount(count: Long): String = when {
    count >= 1_000_000 -> "%.1fM".format(count / 1_000_000.0)
    count >= 1_000 -> "%.1fK".format(count / 1_000.0)
    else -> count.toString()
}

private fun formatTokens(count: Long): String = when {
    count >= 1_000_000_000 -> "%.2fB".format(count / 1_000_000_000.0)
    count >= 1_000_000 -> "%.2fM".format(count / 1_000_000.0)
    count >= 1_000 -> "%.1fK".format(count / 1_000.0)
    else -> count.toString()
}
