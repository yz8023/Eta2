package io.github.mangi.eta.ui.model

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ActivityHeatmapGridBuilderTest {
    private val today = LocalDate.of(2026, 12, 25)

    @Test
    fun createsFiftyThreeSundayAlignedWeeksAndMapsDates() {
        val grid = ActivityHeatmapGridBuilder.build(emptyMap(), today)

        assertEquals(53, grid.weeks)
        assertEquals(53 * 7, grid.days.size)
        assertEquals(LocalDate.of(2025, 12, 21), grid.startSunday)
        assertEquals(grid.startSunday, grid.dayAt(0, 0)?.date)
        assertEquals(today, grid.dayAt(52, 5)?.date)
        assertEquals(today.plusDays(1), grid.dayAt(52, 6)?.date)
        assertNull(grid.dayAt(-1, 0))
        assertNull(grid.dayAt(0, 7))
    }

    @Test
    fun countsOnlyVisiblePastAndCurrentDaysAndHighlightsSingleActiveDay() {
        val grid = ActivityHeatmapGridBuilder.build(
            requestsPerDay = mapOf(today to 3, today.plusDays(1) to 50),
            today = today,
        )

        val activeDay = grid.dayFor(today)
        val futureDay = grid.dayFor(today.plusDays(1))
        assertEquals(3, activeDay?.requestCount)
        assertEquals(4, activeDay?.intensity)
        assertFalse(activeDay?.isFuture ?: true)
        assertEquals(0, futureDay?.requestCount)
        assertEquals(0, futureDay?.intensity)
        assertTrue(futureDay?.isFuture ?: false)
    }
}
