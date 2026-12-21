package com.example.loglife.notifications

import android.app.Notification
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import com.example.loglife.LogLifeApplication
import com.example.loglife.data.model.EventInstance
import com.example.loglife.data.model.EventMode
import com.example.loglife.data.model.EventType
import com.example.loglife.data.settings.AppSettingsRepository
import com.example.loglife.ui.widgets.WidgetSync
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Watches incoming banking, digital wallet, and SMS/message notifications on-device
 * and logs detected incoming/outgoing money transactions as instant events
 * ("Money In" / "Money Out" under category "Finance").
 */
class MoneyNotificationListenerService : NotificationListenerService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        if (sbn.packageName == packageName) return
        if (sbn.isOngoing) return

        val settings = AppSettingsRepository.get(this).current.moneyAutoLog
        if (!settings.enabled) return

        val extras = sbn.notification?.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        val body = bigText?.takeIf { it.isNotBlank() } ?: text
        if (title.isNullOrBlank() && body.isNullOrBlank()) return

        val appName = resolveAppName(sbn.packageName)
        val parsed = MoneyNotificationParser.parse(appName, title, body) ?: return

        val allowDirection = when (parsed.direction) {
            MoneyDirection.INCOMING -> settings.logIncoming
            MoneyDirection.OUTGOING -> settings.logOutgoing
        }
        if (!allowDirection) return

        val postedAt = sbn.postTime.takeIf { it > 0L } ?: System.currentTimeMillis()
        if (!deduplicator.shouldLog(parsed.direction, parsed.amountValue, postedAt)) return

        val app = applicationContext as? LogLifeApplication ?: return
        scope.launch {
            try {
                logTransaction(app, parsed, postedAt)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to auto-log money notification", e)
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun resolveAppName(pkg: String): String? = try {
        val pm = packageManager
        val info = pm.getApplicationInfo(pkg, 0)
        pm.getApplicationLabel(info).toString()
    } catch (_: Exception) {
        null
    }

    companion object {
        private const val TAG = "MoneyNotifListener"
        const val EVENT_MONEY_IN = "Money In"
        const val EVENT_MONEY_OUT = "Money Out"
        const val CATEGORY_FINANCE = "Finance"
        private const val COLOR_MONEY_IN = "#2E9E6B"
        private const val COLOR_MONEY_OUT = "#C25050"

        private val deduplicator = MoneyDeduplicator()

        fun hasAccess(context: Context): Boolean =
            NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

        fun openAccessSettings(context: Context) {
            context.startActivity(
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
        }

        internal suspend fun logTransaction(
            app: LogLifeApplication,
            tx: ParsedMoneyTransaction,
            timestamp: Long,
        ) {
            val typeId = ensureMoneyEventType(app, tx.direction)
            val logId = app.eventInstanceRepository.insertEventInstance(
                EventInstance(
                    eventTypeId = typeId,
                    startTime = timestamp,
                    endTime = null,
                    note = tx.summary,
                    createdAt = timestamp,
                    updatedAt = timestamp,
                )
            )
            app.eventInstanceRepository.addNote(logId, tx.details, timestamp)
            WidgetSync.refreshAll(app)
        }

        private suspend fun ensureMoneyEventType(app: LogLifeApplication, direction: MoneyDirection): Long {
            val name = if (direction == MoneyDirection.INCOMING) EVENT_MONEY_IN else EVENT_MONEY_OUT
            val existing = app.eventTypeRepository.getEventTypeByName(name)
            if (existing != null) {
                if (existing.archived) {
                    app.eventTypeRepository.updateEventType(
                        existing.copy(archived = false, updatedAt = System.currentTimeMillis())
                    )
                }
                return existing.id
            }
            return app.eventTypeRepository.insertEventType(
                EventType(
                    name = name,
                    icon = if (direction == MoneyDirection.INCOMING) "arrow_downward" else "arrow_upward",
                    eventMode = EventMode.INSTANT,
                    category = CATEGORY_FINANCE,
                    showInWidget = false,
                    color = if (direction == MoneyDirection.INCOMING) COLOR_MONEY_IN else COLOR_MONEY_OUT,
                )
            )
        }
    }
}
