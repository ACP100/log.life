package com.example.loglife.ui.widgets

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import com.example.loglife.LogLifeApplication
import com.example.loglife.data.model.EventMode
import com.example.loglife.util.customEmojiOrNull
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * How a multi-event selection in [QuickButtonsConfigureActivity] turns into
 * home-screen widgets:
 *  - [hostPicked]: events saved to the widget currently being configured (null
 *    when batch-pinning from inside the app with no host widget).
 *  - [toPin]: remaining events to pin as separate 1×1 tile widgets via
 *    [AppWidgetManager.requestPinAppWidget].
 */
internal data class TileCreationPlan(
    val hostPicked: List<Long>?,
    val toPin: List<Long>,
)

internal fun planTileCreation(
    picked: List<Long>,
    hasHostWidget: Boolean,
    separateTiles: Boolean,
    maxButtonsPerWidget: Int = QuickButtonsWidgetProvider.MAX_BUTTONS,
): TileCreationPlan {
    val unique = picked.distinct()
    if (unique.isEmpty()) return TileCreationPlan(hostPicked = null, toPin = emptyList())
    return when {
        !hasHostWidget -> TileCreationPlan(hostPicked = null, toPin = unique)
        separateTiles -> TileCreationPlan(hostPicked = listOf(unique.first()), toPin = unique.drop(1))
        else -> TileCreationPlan(hostPicked = unique.take(maxButtonsPerWidget), toPin = emptyList())
    }
}

/**
 * Pins a queue of events as individual 1×1 Quick buttons widgets, one after
 * another. Each launcher pin confirmation fires [QuickButtonsPinReceiver] with
 * the newly allocated [AppWidgetManager.EXTRA_APPWIDGET_ID], which binds that
 * widget to its event and requests the next tile in the queue.
 */
object QuickButtonsPinner {

    private const val TAG = "QuickButtonsPinner"
    private const val REQ_PIN_BASE = 40_000

    const val ACTION_TILE_PINNED = "com.example.loglife.action.QUICK_BUTTON_TILE_PINNED"
    const val EXTRA_EVENT_TYPE_ID = "extra_pin_event_type_id"
    const val EXTRA_REMAINING_IDS = "extra_pin_remaining_ids"

    /**
     * Requests the launcher to pin a 1×1 widget for the first id in [eventTypeIds],
     * carrying the rest in the success callback so they chain automatically.
     */
    fun pinNext(context: Context, eventTypeIds: List<Long>, preview: Bundle? = null): Boolean {
        val ids = eventTypeIds.distinct()
        if (ids.isEmpty()) return false
        val appContext = context.applicationContext
        val manager = appContext.getSystemService(AppWidgetManager::class.java) ?: return false
        if (!manager.isRequestPinAppWidgetSupported) return false

        val currentId = ids.first()
        val remaining = ids.drop(1).toLongArray()
        val callbackIntent = Intent(appContext, QuickButtonsPinReceiver::class.java).apply {
            action = ACTION_TILE_PINNED
            putExtra(EXTRA_EVENT_TYPE_ID, currentId)
            putExtra(EXTRA_REMAINING_IDS, remaining)
        }
        // FLAG_MUTABLE is required so the launcher can populate EXTRA_APPWIDGET_ID.
        val callback = PendingIntent.getBroadcast(
            appContext,
            REQ_PIN_BASE + (currentId.toInt() and 0x7FFF),
            callbackIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        )
        return try {
            manager.requestPinAppWidget(
                ComponentName(appContext, QuickButtonsWidgetProvider::class.java),
                preview,
                callback,
            )
        } catch (e: Exception) {
            Log.w(TAG, "requestPinAppWidget failed for eventTypeId=$currentId", e)
            false
        }
    }

    /** Loads the preview RemoteViews for the first id on IO, then requests the pin. */
    fun pinNextWithPreview(context: Context, eventTypeIds: List<Long>, onDispatched: (() -> Unit)? = null) {
        val ids = eventTypeIds.distinct()
        if (ids.isEmpty()) {
            onDispatched?.invoke()
            return
        }
        val appContext = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            val preview = buildPreviewBundle(appContext, ids.first())
            pinNext(appContext, ids, preview)
            onDispatched?.invoke()
        }
    }

    internal suspend fun buildPreviewBundle(context: Context, eventTypeId: Long): Bundle? {
        val app = context.applicationContext as? LogLifeApplication ?: return null
        return try {
            val type = app.eventTypeRepository.getAllEventTypes().firstOrNull { it.id == eventTypeId }
                ?: return null
            val preview = QuickButtonsWidgetProvider.buildSingleTilePreview(
                context = context,
                name = type.name,
                color = WidgetData.colorOf(type),
                isSession = type.eventMode == EventMode.DURATION,
                emoji = type.icon.customEmojiOrNull(),
            )
            Bundle().apply { putParcelable(AppWidgetManager.EXTRA_APPWIDGET_PREVIEW, preview) }
        } catch (_: Exception) {
            null
        }
    }
}

/**
 * Receives the launcher's callback once a pinned 1×1 Quick button tile is
 * placed on the home screen, binds it to its chosen event, and prompts for the
 * next selected event (if any).
 */
class QuickButtonsPinReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != QuickButtonsPinner.ACTION_TILE_PINNED) return
        val appWidgetId = intent.getIntExtra(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID,
        )
        val eventTypeId = intent.getLongExtra(QuickButtonsPinner.EXTRA_EVENT_TYPE_ID, -1L)
        val remaining = intent.getLongArrayExtra(QuickButtonsPinner.EXTRA_REMAINING_IDS)?.toList().orEmpty()

        if (appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID && eventTypeId != -1L) {
            QuickButtonsStore.set(context, appWidgetId, listOf(eventTypeId))
            WidgetSync.refreshAll(context)
        }

        if (remaining.isNotEmpty()) {
            val pending = goAsync()
            QuickButtonsPinner.pinNextWithPreview(context, remaining) {
                pending.finish()
            }
        }
    }
}
