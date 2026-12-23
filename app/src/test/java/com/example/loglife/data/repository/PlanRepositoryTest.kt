package com.example.loglife.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import com.example.loglife.data.LogLifeDatabase
import com.example.loglife.data.model.EventMode
import com.example.loglife.data.model.EventType
import com.example.loglife.data.model.PlanStatus
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PlanRepositoryTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val zone = ZoneId.systemDefault()
    private lateinit var db: LogLifeDatabase
    private lateinit var repo: PlanRepository
    private var typeId = 0L

    // A Monday at 08:00, so "every Monday at 09:00" starts the same day.
    private val monday = LocalDate.of(2026, 12, 14)
    private fun at(day: LocalDate, hour: Int) = LocalDateTime.of(day, java.time.LocalTime.of(hour, 0)).atZone(zone).toInstant().toEpochMilli()

    @Before
    fun setUp() = runBlocking {
        runCatching { WorkManager.initialize(context, Configuration.Builder().build()) }
        db = Room.inMemoryDatabaseBuilder(context, LogLifeDatabase::class.java).allowMainThreadQueries().build()
        val instances = EventInstanceRepository(context, db, db.eventInstanceDao(), db.planDao(), db.noteDao())
        repo = PlanRepository(context, db, db.planDao(), db.eventTypeDao(), instances)
        typeId = db.eventTypeDao().insert(EventType(name = "Gym", icon = "", eventMode = EventMode.DURATION))
    }

    @After
    fun tearDown() = db.close()

    private suspend fun pendingDays() = db.planDao().getAll()
        .filter { it.status == PlanStatus.PENDING }
        .map { java.time.Instant.ofEpochMilli(it.plannedAt).atZone(zone).toLocalDate() }

    @Test
    fun `repeating plans are topped up as days pass`() = runBlocking {
        repo.createPlan(typeId, at(monday, 9), 10, listOf(DayOfWeek.MONDAY.value), now = at(monday, 8))
        assertThat(pendingDays()).containsExactly(monday, monday.plusWeeks(1))

        // Three weeks later the original window has run out.
        val later = monday.plusWeeks(3)
        repo.markOverduePlansMissed(now = at(later, 8))
        repo.extendRepeatingPlans(now = at(later, 8))
        assertThat(pendingDays()).containsExactly(later, later.plusWeeks(1))

        // Running it again adds nothing.
        repo.extendRepeatingPlans(now = at(later, 8))
        assertThat(pendingDays()).hasSize(2)
    }

    @Test
    fun `stop repeating removes upcoming rows and is not topped up again`() = runBlocking {
        val ids = repo.createPlan(typeId, at(monday, 9), 10, listOf(DayOfWeek.MONDAY.value), now = at(monday, 8))
        repo.stopRepeating(ids.first())
        repo.extendRepeatingPlans(now = at(monday.plusWeeks(3), 8))
        assertThat(pendingDays()).isEmpty()
    }

    @Test
    fun `skipped and archived plans leave the planned list`() = runBlocking {
        val (first) = repo.createPlan(typeId, at(monday, 9), 10, emptyList(), now = at(monday, 8))
        repo.createPlan(typeId, at(monday, 11), 10, emptyList(), now = at(monday, 8))
        repo.skipPlan(first)
        assertThat(repo.getPendingForDayFlow(monday).first()).hasSize(1)

        val type = db.eventTypeDao().getEventTypeById(typeId)!!
        db.eventTypeDao().update(type.copy(archived = true))
        assertThat(repo.getPendingForDayFlow(monday).first()).isEmpty()
    }

    @Test
    fun `upcoming plans include tomorrow and deduplicate repeating series`() = runBlocking {
        // One-off plan for tomorrow
        val tomorrow = monday.plusDays(1)
        repo.createPlan(typeId, at(tomorrow, 20), 0, emptyList(), now = at(monday, 8))
        // Repeating plan every Monday (creates 2 rows in the 14-day window)
        repo.createPlan(typeId, at(monday, 9), 0, listOf(DayOfWeek.MONDAY.value), now = at(monday, 8))

        val upcoming = repo.getUpcomingPendingFlow(monday).first()
        // Should show Monday 09:00 (first repeating occurrence) + Tuesday 20:00 (one-off), NOT next Monday
        assertThat(upcoming.map { it.plan.plannedAt }).containsExactly(at(monday, 9), at(tomorrow, 20)).inOrder()
    }
}
