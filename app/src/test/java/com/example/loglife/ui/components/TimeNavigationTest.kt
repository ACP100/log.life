package com.example.loglife.ui.components

import com.example.loglife.ui.history.HistoryPeriod
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.LocalDate

class TimeNavigationTest {

    private val today = LocalDate.of(2026, 12, 10)
    private val lastWeek = today.minusDays(8)

    @Test
    fun `zooming out walks Today, Week, Month, Year and stops`() {
        assertThat(zoomStep(null, today, today, out = true)).isEqualTo(ZoomStop.Period(HistoryPeriod.WEEK, today))
        assertThat(zoomStep(HistoryPeriod.WEEK, today, today, out = true)).isEqualTo(ZoomStop.Period(HistoryPeriod.MONTH, today))
        assertThat(zoomStep(HistoryPeriod.MONTH, today, today, out = true)).isEqualTo(ZoomStop.Period(HistoryPeriod.YEAR, today))
        assertThat(zoomStep(HistoryPeriod.YEAR, today, today, out = true)).isNull()
        assertThat(zoomStep(HistoryPeriod.DAY, lastWeek, today, out = true)).isEqualTo(ZoomStop.Period(HistoryPeriod.WEEK, lastWeek))
    }

    @Test
    fun `zooming in lands on Today for the current day and stops at a day`() {
        assertThat(zoomStep(HistoryPeriod.WEEK, today, today, out = false)).isEqualTo(ZoomStop.Today)
        assertThat(zoomStep(HistoryPeriod.WEEK, lastWeek, today, out = false)).isEqualTo(ZoomStop.Period(HistoryPeriod.DAY, lastWeek))
        assertThat(zoomStep(HistoryPeriod.YEAR, lastWeek, today, out = false)).isEqualTo(ZoomStop.Period(HistoryPeriod.MONTH, lastWeek))
        assertThat(zoomStep(HistoryPeriod.DAY, lastWeek, today, out = false)).isNull()
        assertThat(zoomStep(null, today, today, out = false)).isNull()
    }
}
