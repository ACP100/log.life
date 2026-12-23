package com.example.loglife.notifications

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.loglife.LogLifeApplication
import com.example.loglife.MainActivity
import com.example.loglife.R
import com.example.loglife.data.model.Plan
import com.example.loglife.data.model.PlanStatus
import com.example.loglife.data.settings.AppSettingsRepository
import com.example.loglife.ui.widgets.WidgetData
import com.example.loglife.ui.widgets.WidgetSync
import com.example.loglife.util.formatClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/**
 * Plan reminder notifications: fires at planned time + offset using
 * [AlarmManager] (`setExactAndAllowWhileIdle` when permitted, else
 * `setAndAllowWhileIdle`) so alerts wake reliably even in Doze mode.
 */
object PlanReminders {

    private const val WORK = "plan_reminder_"
    internal const val EXTRA_PLAN_ID = "plan_id"
    internal const val ACTION_PLAN_DUE = "com.example.loglife.action.PLAN_DUE"
    internal const val TAG = "plan"
    private const val REQ_OPEN = 70_000
    private const val REQ_ALARM = 71_000
    private const val SNOOZE_MINUTES = 15L

    /** Schedules the reminder for [plan], or cancels it when [Plan.remindOffsetMin] is null. */
    fun schedule(context: Context, plan: Plan, now: Long = System.currentTimeMillis()) {
        val offset = plan.remindOffsetMin
        if (offset == null) {
            cancel(context, plan.id)
            return
        }
        val due = plan.plannedAt + TimeUnit.MINUTES.toMillis(offset.toLong())
        scheduleAlarmAt(context, plan.id, due, now)
    }

    /** "Snooze 15m": ask again a little later, as long as the plan is still pending. */
    fun snooze(context: Context, planId: Long, now: Long = System.currentTimeMillis()) {
        NotificationManagerCompat.from(context).cancel(TAG, planId.toInt())
        scheduleAlarmAt(context, planId, now + TimeUnit.MINUTES.toMillis(SNOOZE_MINUTES), now)
    }

    fun cancel(context: Context, planId: Long) {
        try {
            val am = context.getSystemService(AlarmManager::class.java)
            am?.cancel(alarmIntent(context, planId))
        } catch (_: Exception) {
        }
        // Also cancel any legacy WorkManager job from older builds.
        try {
            WorkManager.getInstance(context).cancelUniqueWork(WORK + planId)
        } catch (_: Exception) {
        }
        NotificationManagerCompat.from(context).cancel(TAG, planId.toInt())
    }

    /** Re-schedules alarms for all pending future plans (after reboot, update, or app start). */
    suspend fun rescheduleAllPending(app: LogLifeApplication, now: Long = System.currentTimeMillis()) {
        val pending = app.planRepository.getAllPendingPlans()
        pending.forEach { plan ->
            val offset = plan.remindOffsetMin ?: return@forEach
            val due = plan.plannedAt + TimeUnit.MINUTES.toMillis(offset.toLong())
            if (due > now) {
                scheduleAlarmAt(app, plan.id, due, now)
            }
        }
    }

    /** True when the OS allows exact Doze-proof alarms (always true below Android 12). */
    fun canScheduleExact(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val am = context.getSystemService(AlarmManager::class.java) ?: return false
        return am.canScheduleExactAlarms()
    }

    private fun scheduleAlarmAt(context: Context, planId: Long, dueMillis: Long, now: Long) {
        val triggerAt = dueMillis.coerceAtLeast(now + 1_000L)
        val pi = alarmIntent(context, planId)
        try {
            val am = context.getSystemService(AlarmManager::class.java) ?: return
            if (canScheduleExact(context)) {
                am.setAlarmClock(AlarmManager.AlarmClockInfo(triggerAt, openIntent(context, planId)), pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            }
        } catch (_: SecurityException) {
            try {
                context.getSystemService(AlarmManager::class.java)
                    ?.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            } catch (_: Exception) {
            }
        } catch (_: Exception) {
        }
    }

    private fun alarmIntent(context: Context, planId: Long): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            REQ_ALARM + planId.toInt(),
            Intent(context, PlanAlarmReceiver::class.java).apply {
                action = ACTION_PLAN_DUE
                putExtra(EXTRA_PLAN_ID, planId)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    /** Pure title/body formatter for plan reminder notifications (unit-tested). */
    internal fun copyFor(eventName: String, time: String, offsetMin: Int?): Pair<String, String> = when {
        offsetMin == null || offsetMin == 0 -> "Time for $eventName ($time)" to "Tap Start now to begin logging."
        offsetMin < 0 -> "$eventName in ${-offsetMin}m ($time)" to "Coming up soon."
        else -> "$eventName was planned for $time" to "Not started yet."
    }

    internal fun show(context: Context, plan: Plan, eventName: String, category: String?, color: Int) {
        SessionNotifications.createChannels(context)
        val time = formatClock(plan.plannedAt)
        val (title, body) = copyFor(eventName, time, plan.remindOffsetMin)
        val notification = NotificationCompat.Builder(context, SessionNotifications.CHANNEL_PLANS)
            .setSmallIcon(R.drawable.ic_stat_session)
            .setColor(color)
            .setContentTitle(title)
            .setContentText(body)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setAutoCancel(true)
            .setContentIntent(openIntent(context, plan.id))
            .addAction(0, "Start now", PlanActionReceiver.intent(context, PlanActionReceiver.ACTION_START, plan.id))
            .addAction(0, "Snooze 15m", PlanActionReceiver.intent(context, PlanActionReceiver.ACTION_SNOOZE, plan.id))
            .build()
        SessionNotifications.post(context, TAG, plan.id.toInt(), notification)
    }

    internal suspend fun fireIfPending(app: LogLifeApplication, planId: Long) {
        if (planId == -1L) return
        val plan = app.planRepository.getPlan(planId) ?: return
        if (plan.status != PlanStatus.PENDING || plan.startedLogId != null) return
        val type = app.eventTypeRepository.getEventTypeById(plan.eventId)?.takeIf { !it.archived } ?: return
        show(app, plan, type.name, type.category, WidgetData.colorOf(type))
    }

    private fun openIntent(context: Context, planId: Long): PendingIntent =
        PendingIntent.getActivity(
            context, REQ_OPEN + planId.toInt(),
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
}

/** Fires when a scheduled plan alarm goes off, or reschedules alarms after boot/update. */
class PlanAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? LogLifeApplication ?: return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                when (intent.action) {
                    PlanReminders.ACTION_PLAN_DUE -> {
                        val id = intent.getLongExtra(PlanReminders.EXTRA_PLAN_ID, -1L)
                        PlanReminders.fireIfPending(app, id)
                    }
                    Intent.ACTION_BOOT_COMPLETED,
                    Intent.ACTION_MY_PACKAGE_REPLACED,
                    AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED -> {
                        PlanReminders.rescheduleAllPending(app)
                    }
                }
            } catch (e: Exception) {
                Log.w("PlanAlarmReceiver", "plan alarm handling failed", e)
            } finally {
                pending.finish()
            }
        }
    }
}

/** Kept for any legacy WorkManager jobs queued before upgrading to AlarmManager. */
class PlanReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val id = inputData.getLong(PlanReminders.EXTRA_PLAN_ID, -1L)
        val app = applicationContext as? LogLifeApplication ?: return Result.success()
        PlanReminders.fireIfPending(app, id)
        return Result.success()
    }
}

/** Start now / Snooze 15m buttons on a plan reminder. */
class PlanActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra(PlanReminders.EXTRA_PLAN_ID, -1L)
        if (id == -1L) return
        val app = context.applicationContext as? LogLifeApplication ?: return
        when (intent.action) {
            ACTION_SNOOZE -> {
                PlanReminders.snooze(app, id)
            }
            ACTION_START -> {
                val pending = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        app.planRepository.startPlan(id, AppSettingsRepository.get(app).current.concurrent)
                        PlanReminders.cancel(app, id)
                    } catch (e: Exception) {
                        Log.w(TAG_LOG, "start plan failed", e)
                    } finally {
                        WidgetSync.refreshAll(app)
                        pending.finish()
                    }
                }
            }
        }
    }

    companion object {
        private const val TAG_LOG = "PlanAction"
        const val ACTION_START = "com.example.loglife.action.PLAN_START"
        const val ACTION_SNOOZE = "com.example.loglife.action.PLAN_SNOOZE"

        fun intent(context: Context, action: String, planId: Long): PendingIntent {
            val req = if (action == ACTION_START) 7400 else 7500
            return PendingIntent.getBroadcast(
                context, req + planId.toInt(),
                Intent(context, PlanActionReceiver::class.java).apply {
                    this.action = action
                    putExtra(PlanReminders.EXTRA_PLAN_ID, planId)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
    }
}
