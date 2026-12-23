package com.example.loglife.data.repository

import android.content.Context
import androidx.room.withTransaction
import com.example.loglife.data.LogLifeDatabase
import com.example.loglife.data.dao.EventTypeDao
import com.example.loglife.data.dao.PlanDao
import com.example.loglife.data.dao.PlanWithType
import com.example.loglife.data.model.EventInstance
import com.example.loglife.data.model.EventMode
import com.example.loglife.data.model.Plan
import com.example.loglife.data.model.PlanStatus
import com.example.loglife.data.settings.ConcurrentPolicy
import com.example.loglife.notifications.PlanReminders
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/** Planned logs: creation, the day's pending list, starting, and missed-plan bookkeeping. */
@Singleton
class PlanRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: LogLifeDatabase,
    private val planDao: PlanDao,
    private val eventTypeDao: EventTypeDao,
    private val instanceRepository: EventInstanceRepository
) {
    private val zone: ZoneId get() = ZoneId.systemDefault()

    fun getPendingForDayFlow(day: LocalDate): Flow<List<PlanWithType>> =
        planDao.getPendingBetweenFlow(dayStart(day), dayStart(day.plusDays(1)))

    /**
     * All pending plans from [fromDay] onward: includes every one-off plan and
     * the earliest upcoming occurrence of each repeating series so future plans
     * remain visible right after saving without spamming 14 repeating rows.
     */
    fun getUpcomingPendingFlow(fromDay: LocalDate): Flow<List<PlanWithType>> =
        planDao.getPendingFromFlow(dayStart(fromDay)).map { items ->
            val seenSeries = HashSet<Triple<Long, Long, List<Int>>>()
            items.filter { item ->
                val p = item.plan
                if (p.repeatDays.isEmpty()) true
                else seenSeries.add(Triple(p.eventId, p.createdAt, p.repeatDays))
            }
        }

    /**
     * Creates the plan. A repeating plan creates one row per matching day in
     * the next [REPEAT_WINDOW_DAYS] days, starting today. Returns the new ids.
     */
    suspend fun createPlan(
        eventId: Long,
        plannedAt: Long,
        remindOffsetMin: Int?,
        repeatDays: List<Int>,
        now: Long = System.currentTimeMillis()
    ): List<Long> {
        val times = if (repeatDays.isEmpty()) {
            listOf(plannedAt)
        } else {
            val time = Instant.ofEpochMilli(plannedAt).atZone(zone).toLocalTime()
            repeatTimes(repeatDays, time, Instant.ofEpochMilli(now).atZone(zone).toLocalDate(), now)
        }
        val created = database.withTransaction {
            times.map { at ->
                val plan = Plan(
                    eventId = eventId,
                    plannedAt = at,
                    remindOffsetMin = remindOffsetMin,
                    repeatDays = repeatDays,
                    createdAt = now
                )
                plan.copy(id = planDao.insert(plan))
            }
        }
        created.forEach { PlanReminders.schedule(context, it, now) }
        return created.map { it.id }
    }

    /** Starts the plan now as a normal log, linked to it. Null when the type is already running. */
    suspend fun startPlan(planId: Long, policy: ConcurrentPolicy, now: Long = System.currentTimeMillis()): SessionStart? {
        val plan = planDao.getById(planId) ?: return null
        if (plan.status != PlanStatus.PENDING) return null
        val type = eventTypeDao.getEventTypeById(plan.eventId)
        if (type?.eventMode == EventMode.INSTANT) {
            val id = instanceRepository.insertEventInstance(
                EventInstance(eventTypeId = plan.eventId, startTime = now, planId = plan.id)
            )
            return SessionStart(id, null)
        }
        return instanceRepository.startSession(plan.eventId, now, policy, planId = plan.id)
    }

    /** Marks plans from before today that never started as missed. Kept for history. */
    suspend fun markOverduePlansMissed(now: Long = System.currentTimeMillis()) {
        val todayStart = dayStart(Instant.ofEpochMilli(now).atZone(zone).toLocalDate())
        planDao.getPendingBefore(todayStart).forEach { plan ->
            planDao.update(plan.copy(status = PlanStatus.MISSED))
            PlanReminders.cancel(context, plan.id)
        }
    }

    suspend fun getPlan(planId: Long): Plan? = planDao.getById(planId)

    suspend fun getAllPendingPlans(): List<Plan> =
        planDao.getAll().filter { it.status == PlanStatus.PENDING && it.startedLogId == null }

    /** Removes a plan and its reminder. */
    suspend fun deletePlan(planId: Long) {
        PlanReminders.cancel(context, planId)
        planDao.deleteById(planId)
    }

    /**
     * Keeps every repeating plan filled [REPEAT_WINDOW_DAYS] days ahead, so a
     * weekly plan doesn't stop two weeks after it was made. Rows of one series
     * share eventId, createdAt and repeatDays.
     */
    suspend fun extendRepeatingPlans(now: Long = System.currentTimeMillis()) {
        val created = database.withTransaction {
            planDao.getAll().filter { it.repeatDays.isNotEmpty() }
                .groupBy { Triple(it.eventId, it.createdAt, it.repeatDays) }
                .values.flatMap { series ->
                    val last = series.maxBy { it.plannedAt }
                    val lastAt = Instant.ofEpochMilli(last.plannedAt).atZone(zone)
                    repeatTimes(last.repeatDays, lastAt.toLocalTime(), lastAt.toLocalDate().plusDays(1), now).map { at ->
                        val plan = last.copy(id = 0, plannedAt = at, status = PlanStatus.PENDING, startedLogId = null)
                        plan.copy(id = planDao.insert(plan))
                    }
                }
        }
        created.forEach { PlanReminders.schedule(context, it, now) }
    }

    /** Skips one planned log: it leaves the Planned list and won't remind. */
    suspend fun skipPlan(planId: Long) {
        val plan = planDao.getById(planId) ?: return
        if (plan.status == PlanStatus.PENDING) planDao.update(plan.copy(status = PlanStatus.MISSED))
        PlanReminders.cancel(context, planId)
    }

    /** Ends the series [planId] belongs to: upcoming rows go, past rows stop counting as repeating. */
    suspend fun stopRepeating(planId: Long) {
        val plan = planDao.getById(planId) ?: return
        val series = database.withTransaction {
            planDao.getAll()
                .filter { it.eventId == plan.eventId && it.createdAt == plan.createdAt && it.repeatDays == plan.repeatDays }
                .onEach {
                    if (it.status == PlanStatus.PENDING) planDao.deleteById(it.id)
                    else planDao.update(it.copy(repeatDays = emptyList()))
                }
        }
        series.forEach { PlanReminders.cancel(context, it.id) }
    }

    /** Times on [repeatDays] at [time], from [from] up to the end of the window, not before [now]. */
    private fun repeatTimes(repeatDays: List<Int>, time: LocalTime, from: LocalDate, now: Long): List<Long> {
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val end = today.plusDays(REPEAT_WINDOW_DAYS)
        return generateSequence(maxOf(from, today)) { it.plusDays(1) }
            .takeWhile { it < end }
            .filter { repeatDays.contains(it.dayOfWeek.value) }
            .map { LocalDateTime.of(it, time).atZone(zone).toInstant().toEpochMilli() }
            .filter { it >= now }
            .toList()
    }

    private fun dayStart(day: LocalDate): Long = day.atStartOfDay(zone).toInstant().toEpochMilli()

    companion object {
        const val REPEAT_WINDOW_DAYS = 14L
    }
}

/** ISO weekday numbers (1 = Mon … 7 = Sun) for the chip row in the plan sheet. */
val Plan.repeatDayNames: String
    get() = repeatDays.filter { it in 1..7 }.distinct().sorted().joinToString(", ") {
        DayOfWeek.of(it).name.lowercase().replaceFirstChar { c -> c.uppercase() }.take(3)
    }
