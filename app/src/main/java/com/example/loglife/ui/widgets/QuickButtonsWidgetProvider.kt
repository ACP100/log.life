package com.example.loglife.ui.widgets

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.widget.RemoteViews
import com.example.loglife.LogLifeApplication
import com.example.loglife.R
import com.example.loglife.data.settings.AppSettingsRepository
import com.example.loglife.ui.widgets.WidgetStyle.setDayNight
import com.example.loglife.ui.widgets.WidgetStyle.text
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Quick buttons: one-tap circles (1×1 tile by default, resizable wider for
 * multiple buttons). Same tap rules as the deck ([WidgetActions]); a running
 * session's circle turns ink with a live timer.
 *
 * Each placed widget either follows the shared favourites or shows events
 * picked for it alone ([QuickButtonsStore], set in
 * [QuickButtonsConfigureActivity] when placed or reconfigured).
 */
class QuickButtonsWidgetProvider : AppWidgetProvider() {

    companion object {
        private const val REQ_TAP = 3000
        private const val REQ_EMPTY = 30_000
        private const val REQ_PICK = 35_000

        /** Width one button needs (dp). */
        private const val SLOT_DP = 72
        const val MAX_BUTTONS = 6
        const val DEFAULT_BUTTONS = 1

        /** Below this height (dp) buttons use the smaller slot (1x1 / short rows). */
        private const val COMPACT_MAX_HEIGHT_DP = 96

        private const val TAG = "QuickButtonsWidget"

        /**
         * Builds a 1×1 preview [RemoteViews] for a single event type, used in
         * [AppWidgetManager.EXTRA_APPWIDGET_PREVIEW] when pinning multiple 1×1
         * tiles so the launcher's confirmation dialog shows which tile is next.
         */
        fun buildSingleTilePreview(
            context: Context,
            name: String,
            color: Int,
            isSession: Boolean,
            emoji: String? = null,
        ): RemoteViews {
            val palette = WidgetStyle.palette(context)
            val views = RemoteViews(context.packageName, R.layout.quick_buttons_widget)
            views.removeAllViews(R.id.qb_root)
            val slot = RemoteViews(context.packageName, R.layout.quick_button_slot_compact)
            slot.setTextViewText(R.id.qb_label, name)
            slot.setDayNight(context, R.id.qb_circle, "setColorFilter", palette.card)
            slot.setInt(R.id.qb_circle, "setImageAlpha", WidgetStyle.opacityAlpha(context))
            if (emoji != null) {
                slot.setViewVisibility(R.id.qb_dot, View.GONE)
                slot.setViewVisibility(R.id.qb_emoji, View.VISIBLE)
                slot.setTextViewText(R.id.qb_emoji, emoji)
            } else {
                slot.setViewVisibility(R.id.qb_emoji, View.GONE)
                slot.setViewVisibility(R.id.qb_dot, View.VISIBLE)
                slot.setImageViewResource(R.id.qb_dot, WidgetStyle.dotRes(isSession, big = true))
                slot.setInt(R.id.qb_dot, "setColorFilter", color)
            }
            views.addView(R.id.qb_root, slot)
            return views
        }
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        renderAll(context, appWidgetManager, appWidgetIds, goAsync())
        super.onUpdate(context, appWidgetManager, appWidgetIds)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        renderAll(context, appWidgetManager, intArrayOf(appWidgetId), goAsync())
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        appWidgetIds.forEach { QuickButtonsStore.remove(context, it) }
        super.onDeleted(context, appWidgetIds)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            WidgetSync.ACTION_ITEM_CLICK -> WidgetActions.handleTap(context, intent, goAsync())
            WidgetActions.ACTION_UNDO -> WidgetActions.handleUndo(context, goAsync())
        }
    }

    private fun renderAll(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
        pending: PendingResult?
    ) {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                appWidgetIds.forEach { appWidgetId ->
                    val views = try {
                        buildViews(context, appWidgetManager, appWidgetId)
                    } catch (e: Exception) {
                        Log.w(TAG, "render failed", e)
                        RemoteViews(context.packageName, R.layout.quick_buttons_widget)
                    }
                    try {
                        appWidgetManager.updateAppWidget(appWidgetId, views)
                    } catch (e: Exception) {
                        Log.w(TAG, "update failed", e)
                    }
                }
            } finally {
                pending?.finish()
            }
        }
    }

    private suspend fun buildViews(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int
    ): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.quick_buttons_widget)
        val settings = AppSettingsRepository.get(context).current.widget
        val palette = WidgetStyle.palette(context)
        val picked = QuickButtonsStore.get(context, appWidgetId)
        val tiles = loadButtons(
            context.applicationContext,
            picked = picked,
            // Picked events: exactly those. Favourites: the Settings count, or as many as fit.
            count = when {
                picked != null -> MAX_BUTTONS
                settings.buttonCount > 0 -> settings.buttonCount.coerceAtMost(MAX_BUTTONS)
                else -> buttonCount(appWidgetManager, appWidgetId)
            },
            runningFirst = picked == null && settings.buttonsRunningFirst
        )
        val undo = PendingUndo.current(context)
        if (tiles.isEmpty()) {
            views.text(context, R.id.qb_empty, palette.ink)
            views.setViewVisibility(R.id.qb_empty, View.VISIBLE)
            // Picked events all gone: pick again. No favourites: open favourites.
            views.setTextViewText(R.id.qb_empty, if (picked != null) "Pick events" else "Pick favourites")
            views.setOnClickPendingIntent(
                R.id.qb_empty,
                if (picked != null) {
                    PendingIntent.getActivity(
                        context, REQ_PICK + appWidgetId,
                        QuickButtonsConfigureActivity.intent(context, appWidgetId),
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                } else {
                    WidgetActions.openWidgetSettings(context, REQ_EMPTY + appWidgetId)
                }
            )
            return views
        }
        views.removeAllViews(R.id.qb_root)
        val slotLayout = if (isCompact(appWidgetManager, appWidgetId)) R.layout.quick_button_slot_compact else R.layout.quick_button_slot

        tiles.forEachIndexed { i, tile ->
            val slot = RemoteViews(context.packageName, slotLayout)
            val running = tile.isRunning
            val undoing = undo != null && undo.eventTypeId == tile.eventTypeId
            slot.setTextViewText(R.id.qb_label, tile.name)
            slot.setDayNight(context, R.id.qb_circle, "setColorFilter",
                if (running) palette.ink else palette.card)
            if (!running) slot.setInt(R.id.qb_circle, "setImageAlpha", WidgetStyle.opacityAlpha(context))
            if (tile.emoji != null && !undoing) {
                slot.setViewVisibility(R.id.qb_dot, View.GONE)
                slot.setViewVisibility(R.id.qb_emoji, View.VISIBLE)
                slot.setTextViewText(R.id.qb_emoji, tile.emoji)
            } else {
                slot.setViewVisibility(R.id.qb_emoji, View.GONE)
                slot.setViewVisibility(R.id.qb_dot, View.VISIBLE)
                slot.setImageViewResource(R.id.qb_dot, WidgetStyle.dotRes(tile.isSession, big = true))
                slot.setInt(R.id.qb_dot, "setColorFilter", tile.color)
            }
            slot.setDayNight(context, R.id.qb_timer, "setTextColor", palette.onInk)
            if (undoing) {
                // Undo window: the button turns the event colour with a countdown.
                val white = 0xFFFFFFFF.toInt()
                slot.setInt(R.id.qb_circle, "setColorFilter", tile.color)
                slot.setInt(R.id.qb_circle, "setImageAlpha", 255)
                slot.setImageViewResource(R.id.qb_dot, R.drawable.ic_undo)
                slot.setInt(R.id.qb_dot, "setColorFilter", white)
                slot.setChronometer(R.id.qb_timer, SystemClock.elapsedRealtime() + undo!!.remainingMillis, null, true)
                slot.setChronometerCountDown(R.id.qb_timer, true)
                slot.setTextColor(R.id.qb_timer, white)
                slot.setViewVisibility(R.id.qb_timer, View.VISIBLE)
                slot.setTextViewText(R.id.qb_label, "Undo")
            } else if (running) {
                val elapsed = System.currentTimeMillis() - tile.runningSince!!
                slot.setChronometer(R.id.qb_timer, SystemClock.elapsedRealtime() - elapsed, null, true)
                slot.setViewVisibility(R.id.qb_timer, View.VISIBLE)
                // Smaller dot so dot + timer fit in the disc (when using dot rather than emoji).
                if (tile.emoji == null) {
                    slot.setImageViewResource(R.id.qb_dot, R.drawable.wl_dot_filled)
                }
            }
            val verb = when {
                undoing -> "Undo"
                running -> "Stop"
                tile.isSession -> "Start"
                else -> "Log"
            }
            slot.setContentDescription(R.id.qb_slot, "$verb ${tile.name}")
            slot.setOnClickPendingIntent(
                R.id.qb_slot,
                WidgetActions.tapIntent(context, QuickButtonsWidgetProvider::class.java, REQ_TAP + appWidgetId * MAX_BUTTONS + i, tile)
            )
            views.addView(R.id.qb_root, slot)
        }
        return views
    }

    private suspend fun loadButtons(
        appContext: Context,
        picked: List<Long>?,
        count: Int,
        runningFirst: Boolean
    ): List<WidgetData.Tile> {
        val app = appContext as? LogLifeApplication ?: return emptyList()
        return try {
            WidgetData.buildButtons(
                active = app.eventInstanceRepository.getActiveDurationEvents(),
                favourites = if (picked != null) {
                    WidgetData.pickedTypes(app.eventTypeRepository.getAllEventTypes(), picked)
                } else {
                    app.eventTypeRepository.getWidgetEventTypes()
                },
                count = count,
                runningFirst = runningFirst,
            )
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** Short widget (a 1x1, or a squat row): smaller disc so the label still fits. */
    private fun isCompact(appWidgetManager: AppWidgetManager, appWidgetId: Int): Boolean = try {
        val opts = appWidgetManager.getAppWidgetOptions(appWidgetId)
        val height = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0)
            .takeIf { it > 0 } ?: opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
        height <= 0 || height < COMPACT_MAX_HEIGHT_DP
    } catch (_: Exception) {
        true
    }

    private fun buttonCount(appWidgetManager: AppWidgetManager, appWidgetId: Int): Int = try {
        val width = appWidgetManager.getAppWidgetOptions(appWidgetId)
            .getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)
        if (width <= 0) DEFAULT_BUTTONS else (width / SLOT_DP).coerceIn(1, MAX_BUTTONS)
    } catch (_: Exception) {
        DEFAULT_BUTTONS
    }
}
