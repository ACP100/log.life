package com.example.loglife.ui.share

import android.net.Uri
import com.example.loglife.data.dao.EventInstanceWithType
import com.example.loglife.data.model.EventInstance
import com.example.loglife.data.model.EventMode
import com.example.loglife.data.model.EventType
import com.example.loglife.notifications.MoneyLogHelper
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DayStoryModelTest {

    private val coffee = EventType(id = 1, name = "Coffee", icon = "☕", eventMode = EventMode.INSTANT, category = "Food")
    private val coding = EventType(id = 2, name = "Coding", icon = "💻", eventMode = EventMode.DURATION, category = "Work")
    private val gym = EventType(id = 3, name = "Gym", icon = "work", eventMode = EventMode.DURATION, category = "Health")
    private val moneyOut = EventType(id = 4, name = MoneyLogHelper.EVENT_MONEY_OUT, icon = "arrow_upward", eventMode = EventMode.INSTANT, category = MoneyLogHelper.CATEGORY_FINANCE)

    private fun log(id: Long, type: EventType, start: Long, end: Long? = null) =
        EventInstanceWithType(
            eventInstance = EventInstance(id = id, eventTypeId = type.id, startTime = start, endTime = end),
            eventType = type,
        )

    @Test
    fun `sorts chronologically, hides money by default, sums durations, and attaches photos`() {
        val rows = listOf(
            log(2, coding, start = 20_000L, end = 20_000L + 3_600_000L),
            log(1, coffee, start = 10_000L),
            log(4, moneyOut, start = 15_000L),
            log(3, gym, start = 30_000L, end = 30_000L + 1_800_000L),
        )
        val photoUri = Uri.parse("content://example/photo1")

        val model = buildDayStoryModel(
            date = LocalDate.of(2026, 12, 21),
            logs = rows,
            photosByLogId = mapOf(1L to photoUri),
            hideMoney = true,
            theme = StoryTheme.DARK,
        )

        assertThat(model.entries.map { it.name }).containsExactly("Coffee", "Coding", "Gym").inOrder()
        assertThat(model.totalTrackedMillis).isEqualTo(5_400_000L)
        assertThat(model.entries[0].emoji).isEqualTo("☕")
        assertThat(model.entries[2].emoji).isNull()
        assertThat(model.photoEntries).hasSize(1)
        assertThat(model.photoEntries.single().instanceId).isEqualTo(1L)
    }

    @Test
    fun `includes money logs when hideMoney is false`() {
        val rows = listOf(
            log(1, coffee, start = 10_000L),
            log(4, moneyOut, start = 15_000L),
        )
        val model = buildDayStoryModel(
            date = LocalDate.of(2026, 12, 21),
            logs = rows,
            photosByLogId = emptyMap(),
            hideMoney = false,
        )
        assertThat(model.entries.map { it.name }).containsExactly("Coffee", MoneyLogHelper.EVENT_MONEY_OUT).inOrder()
    }
}
