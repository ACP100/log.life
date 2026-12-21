package com.example.loglife.ui.home

import com.example.loglife.data.dao.EventInstanceWithType
import com.example.loglife.data.model.EventInstance
import com.example.loglife.data.model.EventMode
import com.example.loglife.data.model.EventType
import com.example.loglife.data.model.Note
import com.example.loglife.notifications.MoneyDirection
import com.example.loglife.notifications.MoneyNotificationListenerService
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.LocalDate

class MonthMoneySummaryTest {

    private val moneyIn = EventType(
        id = 1,
        name = MoneyNotificationListenerService.EVENT_MONEY_IN,
        icon = "arrow_downward",
        eventMode = EventMode.INSTANT,
        category = MoneyNotificationListenerService.CATEGORY_FINANCE,
    )
    private val moneyOut = EventType(
        id = 2,
        name = MoneyNotificationListenerService.EVENT_MONEY_OUT,
        icon = "arrow_upward",
        eventMode = EventMode.INSTANT,
        category = MoneyNotificationListenerService.CATEGORY_FINANCE,
    )
    private val coffee = EventType(
        id = 3,
        name = "Coffee",
        icon = "coffee",
        eventMode = EventMode.INSTANT,
        category = "Food",
    )

    private fun log(id: Long, type: EventType, time: Long, note: String? = null) =
        EventInstanceWithType(
            eventInstance = EventInstance(id = id, eventTypeId = type.id, startTime = time, note = note),
            eventType = type,
        )

    @Test
    fun `combines NPR, Rs, and bare manual cash amounts into one NPR total and computes net`() {
        val rows = listOf(
            log(1, moneyIn, 1000L, "+Rs. 2,500 · Ram Sharma · eSewa"),
            log(2, moneyOut, 2000L, "-NPR 1,450.50 · Bhatbhateni · NABIL_ALERT"),
            log(3, moneyOut, 3000L, "200 tea"),
            log(4, coffee, 4000L, "NPR 300"), // non-money event must be ignored
        )

        val summary = buildMonthMoneySummary(rows, emptyMap(), LocalDate.of(2026, 12, 21))

        assertThat(summary.monthLabel).isEqualTo("Dec")
        assertThat(summary.totals).hasSize(1)
        val primary = summary.primary!!
        assertThat(primary.currency).isEqualTo("NPR")
        assertThat(primary.incoming).isWithin(0.001).of(2500.0)
        assertThat(primary.outgoing).isWithin(0.001).of(1650.50)
        assertThat(primary.net).isWithin(0.001).of(849.50)
        assertThat(summary.entries).hasSize(3)
        assertThat(summary.entries.first().direction).isEqualTo(MoneyDirection.OUTGOING)
        assertThat(summary.entries.last().label).isEqualTo("Ram Sharma · eSewa")
    }

    @Test
    fun `keeps different currencies separate and sorts primary by volume`() {
        val rows = listOf(
            log(1, moneyOut, 1000L, "-$14.99 · Spotify"),
            log(2, moneyIn, 2000L, "+NPR 5,000 · Salary"),
        )
        val summary = buildMonthMoneySummary(rows, emptyMap(), LocalDate.of(2026, 12, 21))

        assertThat(summary.totals.map { it.currency }).containsExactly("NPR", "USD").inOrder()
        assertThat(summary.totals[1].outgoing).isWithin(0.001).of(14.99)
    }

    @Test
    fun `falls back to attached Note when EventInstance note is null`() {
        val rows = listOf(log(10, moneyIn, 1000L, note = null))
        val notes = mapOf(10L to listOf(Note(id = 1, logId = 10L, createdAt = 1000L, text = "+NPR 750 · Refund")))

        val summary = buildMonthMoneySummary(rows, notes, LocalDate.of(2026, 12, 21))

        assertThat(summary.primary?.incoming).isWithin(0.001).of(750.0)
        assertThat(summary.entries.single().label).isEqualTo("Refund")
    }

    @Test
    fun `formats amounts cleanly with grouping and optional decimals`() {
        assertThat(formatMoneyAmount("NPR", 42500.0)).isEqualTo("NPR 42,500")
        assertThat(formatMoneyAmount("NPR", 1450.5)).isEqualTo("NPR 1,450.50")
        assertThat(formatMoneyAmount("USD", 14.99)).isEqualTo("$14.99")
        assertThat(formatSignedMoney("NPR", -320.0)).isEqualTo("-NPR 320")
        assertThat(formatSignedMoney("NPR", 850.0)).isEqualTo("+NPR 850")
    }
}
