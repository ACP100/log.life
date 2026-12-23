package com.example.loglife.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.loglife.data.dao.EventInstanceWithType
import com.example.loglife.data.dao.PlanWithType
import com.example.loglife.data.model.EventInstance
import com.example.loglife.data.model.EventType
import com.example.loglife.data.model.EventMode
import com.example.loglife.data.model.Note
import com.example.loglife.data.repository.DeletedLog
import com.example.loglife.data.repository.EventInstanceRepository
import com.example.loglife.data.repository.EventTypeRepository
import com.example.loglife.data.repository.PlanRepository
import com.example.loglife.data.settings.AppSettings
import com.example.loglife.data.settings.AppSettingsRepository
import com.example.loglife.notifications.MoneyDirection
import com.example.loglife.notifications.MoneyLogHelper
import com.example.loglife.notifications.PlanReminders
import com.example.loglife.ui.home.LogContext
import com.example.loglife.ui.home.MonthMoneySummary
import com.example.loglife.ui.home.buildLogContext
import com.example.loglife.ui.home.buildMonthMoneySummary
import com.example.loglife.ui.home.formatMoneyAmount
import com.example.loglife.ui.widgets.WidgetSync
import com.example.loglife.util.DateTimeUtils
import com.example.loglife.util.customEmojiOrNull
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import javax.inject.Inject

/** A delete waiting for Undo. [id] changes on every delete so the snackbar restarts. */
data class UndoDelete(val id: Long, val deleted: DeletedLog, val eventName: String)

/**
 * ViewModel for the Today (home) screen: what's running, planned logs, today's
 * logs, notes, and edits made from the list.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class MainViewModel @Inject constructor(
    private val eventInstanceRepository: EventInstanceRepository,
    private val planRepository: PlanRepository,
    private val typeRepository: EventTypeRepository,
    private val settings: AppSettingsRepository
) : ViewModel() {

    private val _activeEvents = MutableStateFlow<List<EventInstanceWithType>>(emptyList())
    val activeEvents: StateFlow<List<EventInstanceWithType>> = _activeEvents.asStateFlow()

    private val currentDay = MutableStateFlow(LocalDate.now())
    private val reload = MutableStateFlow(0)

    private val _loadFailed = MutableStateFlow(false)
    /** True when today's logs could not be read; the screen says so instead of showing an empty day. */
    val loadFailed: StateFlow<Boolean> = _loadFailed.asStateFlow()

    /** Every log overlapping the device-local current day; null until the first read finishes. */
    val todayEvents: StateFlow<List<EventInstanceWithType>?> = combine(currentDay, reload) { day, _ -> day }
        .flatMapLatest { day ->
            val zone = ZoneId.systemDefault()
            eventInstanceRepository.getEventInstancesWithTypeOverlapping(
                day.atStartOfDay(zone).toInstant().toEpochMilli(),
                day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            )
                .map<List<EventInstanceWithType>, List<EventInstanceWithType>?> { _loadFailed.value = false; it }
                .catch { _loadFailed.value = true; emit(emptyList()) }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun retryLoad() { reload.value++ }

    /** Pending plans from today onward (earliest first, one next row per repeating series). */
    val plannedToday: StateFlow<List<PlanWithType>> = currentDay
        .flatMapLatest { planRepository.getUpcomingPendingFlow(it) }
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Notes of every log, for the pop-up. */
    val notesByLog: StateFlow<Map<Long, List<Note>>> = eventInstanceRepository.getAllNotesFlow()
        .map { notes -> notes.groupBy { it.logId } }
        .catch { emit(emptyMap()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /** Note count per log id; logs with no notes are absent. */
    val noteCounts: StateFlow<Map<Long, Int>> = notesByLog
        .map { byLog -> byLog.mapValues { it.value.size } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /** Events that can be planned or logged (archived ones are hidden). */
    val events: StateFlow<List<EventType>> = typeRepository.getAllEventTypesFlow()
        .map { types -> types.filter { !it.archived } }
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Incoming/outgoing money totals and entries for the current device-local month. */
    val monthMoneySummary: StateFlow<MonthMoneySummary> = combine(currentDay, reload) { day, _ -> day }
        .flatMapLatest { day ->
            val zone = ZoneId.systemDefault()
            val firstOfMonth = day.withDayOfMonth(1)
            val monthStart = firstOfMonth.atStartOfDay(zone).toInstant().toEpochMilli()
            val monthEnd = firstOfMonth.plusMonths(1).atStartOfDay(zone).toInstant().toEpochMilli()
            combine(
                eventInstanceRepository.getEventInstancesWithTypeOverlapping(monthStart, monthEnd),
                notesByLog,
            ) { rows, notes -> buildMonthMoneySummary(rows, notes, day) }
        }
        .catch { emit(MonthMoneySummary()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MonthMoneySummary())

    /** Show the home money strip when auto-log is enabled or this month already has money logs. */
    val showMoneyStrip: StateFlow<Boolean> = combine(
        settings.settings ?: MutableStateFlow(AppSettings()),
        monthMoneySummary,
    ) { appSettings, summary ->
        appSettings.moneyAutoLog.enabled || !summary.isEmpty
    }
        .catch { emit(false) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    private val _undo = MutableStateFlow<UndoDelete?>(null)
    val undo: StateFlow<UndoDelete?> = _undo.asStateFlow()

    private var undoCounter = 0L

    fun onDayChanged(day: LocalDate) {
        if (currentDay.value != day) {
            currentDay.value = day
            viewModelScope.launch(Dispatchers.IO) { planUpkeep() }
        }
    }

    init {
        // Widget -> app sync: collect the DB Flow so taps in the widget
        // (same Room database) appear in the app UI without manual refresh.
        viewModelScope.launch(Dispatchers.IO) {
            eventInstanceRepository.getActiveDurationEventsFlow()
                .catch { _: Throwable -> /* keep last value */ }
                .collect { rows -> _activeEvents.value = rows.runningOnly() }
        }
        viewModelScope.launch(Dispatchers.IO) { planUpkeep() }
    }

    private suspend fun planUpkeep() {
        planRepository.markOverduePlansMissed()
        planRepository.extendRepeatingPlans()
    }

    /** App -> widget sync: re-render placed widgets after our own writes. */
    private fun notifyWidgets() = WidgetSync.requestRefresh()

    /**
     * Stops an active duration event
     */
    fun stopDurationEvent(eventInstanceId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            val eventInstance = eventInstanceRepository.getEventInstanceById(eventInstanceId) ?: return@launch
            eventInstanceRepository.updateEventInstance(eventInstance.copy(endTime = DateTimeUtils.nowUtc()))
            notifyWidgets()
        }
    }

    /** Ends a running session at [endTime] (from "It ended earlier…"). */
    fun endSessionAt(eventInstanceId: Long, endTime: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            val instance = eventInstanceRepository.getEventInstanceById(eventInstanceId) ?: return@launch
            val end = endTime.coerceIn(instance.startTime, DateTimeUtils.nowUtc())
            eventInstanceRepository.updateEventInstance(instance.copy(endTime = end, updatedAt = DateTimeUtils.nowUtc()))
            notifyWidgets()
        }
    }

    /** Starts a planned log now, as a normal log linked to its plan. */
    fun startPlan(planId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            planRepository.startPlan(planId, settings.current.concurrent)
            notifyWidgets()
        }
    }

    fun skipPlan(planId: Long) {
        viewModelScope.launch(Dispatchers.IO) { planRepository.skipPlan(planId) }
    }

    fun stopRepeating(planId: Long) {
        viewModelScope.launch(Dispatchers.IO) { planRepository.stopRepeating(planId) }
    }

    /** Creates a plan (one per matching day when [repeatDays] is set). */
    fun createPlan(eventId: Long, plannedAt: Long, remindOffsetMin: Int?, repeatDays: List<Int>) {
        viewModelScope.launch(Dispatchers.IO) {
            planRepository.createPlan(eventId, plannedAt, remindOffsetMin, repeatDays)
        }
    }

    /** Adds a note to [logId] stamped with the current time. */
    fun addNote(logId: Long, text: String) {
        viewModelScope.launch(Dispatchers.IO) {
            eventInstanceRepository.addNote(logId, text)
        }
    }

    /** Deletes a log immediately and offers Undo for a few seconds. */
    fun deleteLog(instanceId: Long, eventName: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val deleted = eventInstanceRepository.deleteEventInstanceById(instanceId) ?: return@launch
            _undo.value = UndoDelete(++undoCounter, deleted, eventName)
            notifyWidgets()
        }
    }

    fun undoDelete() {
        val pending = _undo.value ?: return
        _undo.value = null
        viewModelScope.launch(Dispatchers.IO) {
            eventInstanceRepository.restoreLog(pending.deleted)
            notifyWidgets()
        }
    }

    fun dismissUndo(id: Long) {
        if (_undo.value?.id == id) _undo.value = null
    }

    /**
     * Saves new times for a log. Returns false (and saves nothing) when the end
     * is not after the start, or the start or end is in the future.
     */
    suspend fun saveTimes(instanceId: Long, start: Long, end: Long?): Boolean = withContext(Dispatchers.IO) {
        eventInstanceRepository.updateTimes(instanceId, start, end, DateTimeUtils.nowUtc())
            .also { if (it) notifyWidgets() }
    }

    /** Logs of the same event this week and over the last 30 days, for the pop-up's context line. */
    suspend fun contextFor(eventTypeId: Long, logStart: Long): LogContext = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val history: List<EventInstance> = eventInstanceRepository.getLogsForTypeBetween(
            eventTypeId,
            now - TimeUnit.DAYS.toMillis(30),
            Long.MAX_VALUE
        )
        buildLogContext(logStart, history, LocalDate.now())
    }

    /** Logs on [day] (for neighbours and the "fits between" line). */
    suspend fun logsOn(day: LocalDate): List<EventInstanceWithType> = withContext(Dispatchers.IO) {
        val zone = ZoneId.systemDefault()
        eventInstanceRepository.getEventInstancesWithTypeOverlappingSync(
            day.atStartOfDay(zone).toInstant().toEpochMilli(),
            day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        )
    }

    /** Looks up an event's name, for undo text and notification copy. */
    suspend fun eventName(eventTypeId: Long): String? = typeRepository.getEventTypeById(eventTypeId)?.name

    /**
     * Logs a new run of [eventTypeId] now: a moment is logged, a session is started.
     * Used by the pop-up's "Log … again".
     */
    fun logAgain(eventTypeId: Long, isSession: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            if (isSession) {
                eventInstanceRepository.startSession(eventTypeId, now, settings.current.concurrent)
            } else {
                eventInstanceRepository.insertEventInstance(EventInstance(eventTypeId = eventTypeId, startTime = now))
            }
            notifyWidgets()
        }
    }

    /** Logs a manual cash/money entry as "Money In" or "Money Out" under Finance. */
    fun logMoneyTransaction(direction: MoneyDirection, amount: Double, currency: String, memo: String) {
        if (amount <= 0.0) return
        viewModelScope.launch(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val name = if (direction == MoneyDirection.INCOMING) {
                MoneyLogHelper.EVENT_MONEY_IN
            } else {
                MoneyLogHelper.EVENT_MONEY_OUT
            }
            val existing = typeRepository.getEventTypeByName(name)
            val defaultEmoji = MoneyLogHelper.defaultEmojiFor(direction)
            val typeId = if (existing != null) {
                val needsEmoji = existing.icon.customEmojiOrNull() == null
                if (existing.archived || needsEmoji) {
                    typeRepository.updateEventType(
                        existing.copy(
                            archived = false,
                            icon = if (needsEmoji) defaultEmoji else existing.icon,
                            updatedAt = now,
                        )
                    )
                }
                existing.id
            } else {
                typeRepository.insertEventType(
                    EventType(
                        name = name,
                        icon = defaultEmoji,
                        eventMode = EventMode.INSTANT,
                        category = MoneyLogHelper.CATEGORY_FINANCE,
                        showInWidget = false,
                        color = if (direction == MoneyDirection.INCOMING) "#2E9E6B" else "#C25050",
                    )
                )
            }
            val sign = if (direction == MoneyDirection.INCOMING) "+" else "-"
            val cleanMemo = memo.trim()
            val formatted = "$sign${formatMoneyAmount(currency, amount)}"
            val summary = if (cleanMemo.isNotEmpty()) "$formatted · $cleanMemo" else "$formatted · Cash"
            val logId = eventInstanceRepository.insertEventInstance(
                EventInstance(
                    eventTypeId = typeId,
                    startTime = now,
                    endTime = null,
                    note = summary,
                    createdAt = now,
                    updatedAt = now,
                )
            )
            eventInstanceRepository.addNote(logId, summary, now)
            notifyWidgets()
        }
    }
}

/**
 * "Active" = running DURATION only. Instant events also store
 * endTime == null, so filter by mode.
 */
internal fun List<EventInstanceWithType>.runningOnly() = filter {
    it.eventType.eventMode == EventMode.DURATION && it.eventInstance.endTime == null
}
