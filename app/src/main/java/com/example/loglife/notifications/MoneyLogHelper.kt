package com.example.loglife.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.loglife.LogLifeApplication
import com.example.loglife.data.model.EventInstance
import com.example.loglife.data.model.EventMode
import com.example.loglife.data.model.EventType
import com.example.loglife.ui.home.formatMoneyAmount
import com.example.loglife.ui.widgets.WidgetSync
import com.example.loglife.util.customEmojiOrNull
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Shared helper for logging "Money In" and "Money Out" entries under Finance.
 * Used by QuickMoneyPromptActivity (1×1 tiles, Quick Settings tile, Share SMS)
 * and MoneyIntentReceiver (optional MacroDroid / Tasker automation).
 */
object MoneyLogHelper {

    const val EVENT_MONEY_IN = "Money In"
    const val EVENT_MONEY_OUT = "Money Out"
    const val CATEGORY_FINANCE = "Finance"
    const val EMOJI_MONEY_IN = "📈"
    const val EMOJI_MONEY_OUT = "📉"
    private const val COLOR_MONEY_IN = "#2E9E6B"
    private const val COLOR_MONEY_OUT = "#C25050"

    const val ACTION_LOG_MONEY_TEXT = "com.example.loglife.action.LOG_MONEY_TEXT"
    const val EXTRA_TEXT = "text"
    const val EXTRA_TITLE = "title"
    const val EXTRA_APP = "app"

    private val deduplicator = MoneyDeduplicator()

    fun defaultEmojiFor(direction: MoneyDirection): String =
        if (direction == MoneyDirection.INCOMING) EMOJI_MONEY_IN else EMOJI_MONEY_OUT

    fun isMoneyEventName(name: String): Boolean =
        name.equals(EVENT_MONEY_IN, ignoreCase = true) ||
            name.equals(EVENT_MONEY_OUT, ignoreCase = true)

    fun directionForEventName(name: String): MoneyDirection? = when {
        name.equals(EVENT_MONEY_IN, ignoreCase = true) -> MoneyDirection.INCOMING
        name.equals(EVENT_MONEY_OUT, ignoreCase = true) -> MoneyDirection.OUTGOING
        else -> null
    }

    suspend fun ensureMoneyEventType(app: LogLifeApplication, direction: MoneyDirection): Long {
        val name = if (direction == MoneyDirection.INCOMING) EVENT_MONEY_IN else EVENT_MONEY_OUT
        val defaultEmoji = defaultEmojiFor(direction)
        val existing = app.eventTypeRepository.getEventTypeByName(name)
        if (existing != null) {
            val needsUnarchive = existing.archived
            val needsDefaultEmoji = existing.icon.customEmojiOrNull() == null
            if (needsUnarchive || needsDefaultEmoji) {
                app.eventTypeRepository.updateEventType(
                    existing.copy(
                        archived = false,
                        icon = if (needsDefaultEmoji) defaultEmoji else existing.icon,
                        updatedAt = System.currentTimeMillis(),
                    )
                )
            }
            return existing.id
        }
        return app.eventTypeRepository.insertEventType(
            EventType(
                name = name,
                icon = defaultEmoji,
                eventMode = EventMode.INSTANT,
                category = CATEGORY_FINANCE,
                showInWidget = false,
                color = if (direction == MoneyDirection.INCOMING) COLOR_MONEY_IN else COLOR_MONEY_OUT,
            )
        )
    }

    suspend fun logManual(
        app: LogLifeApplication,
        direction: MoneyDirection,
        amount: Double,
        currency: String,
        memo: String,
        timestamp: Long = System.currentTimeMillis(),
    ): Long {
        val typeId = ensureMoneyEventType(app, direction)
        val sign = if (direction == MoneyDirection.INCOMING) "+" else "-"
        val cleanMemo = memo.trim()
        val formatted = "$sign${formatMoneyAmount(currency, amount)}"
        val summary = if (cleanMemo.isNotEmpty()) "$formatted · $cleanMemo" else "$formatted · Cash"
        val logId = app.eventInstanceRepository.insertEventInstance(
            EventInstance(
                eventTypeId = typeId,
                startTime = timestamp,
                endTime = null,
                note = summary,
                createdAt = timestamp,
                updatedAt = timestamp,
            )
        )
        app.eventInstanceRepository.addNote(logId, summary, timestamp)
        WidgetSync.refreshAll(app)
        return logId
    }

    suspend fun logParsed(
        app: LogLifeApplication,
        tx: ParsedMoneyTransaction,
        timestamp: Long = System.currentTimeMillis(),
        deduplicate: Boolean = true,
    ): Boolean {
        if (deduplicate && !deduplicator.shouldLog(tx.direction, tx.amountValue, timestamp)) return false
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
        return true
    }
}

/**
 * Play-Protect-safe broadcast receiver for optional automation apps (MacroDroid,
 * Tasker, Automate). Send broadcast action [MoneyLogHelper.ACTION_LOG_MONEY_TEXT]
 * with string extra "text" (and optional "title" / "app").
 */
class MoneyIntentReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != MoneyLogHelper.ACTION_LOG_MONEY_TEXT) return
        val text = intent.getStringExtra(MoneyLogHelper.EXTRA_TEXT)
            ?: intent.getStringExtra(Intent.EXTRA_TEXT)
            ?: return
        val title = intent.getStringExtra(MoneyLogHelper.EXTRA_TITLE)
        val appName = intent.getStringExtra(MoneyLogHelper.EXTRA_APP)
        val parsed = MoneyNotificationParser.parse(appName, title, text) ?: return
        val app = context.applicationContext as? LogLifeApplication ?: return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                MoneyLogHelper.logParsed(app, parsed, System.currentTimeMillis(), deduplicate = true)
            } catch (e: Exception) {
                Log.w("MoneyIntentReceiver", "Failed to log money intent", e)
            } finally {
                pending.finish()
            }
        }
    }
}
