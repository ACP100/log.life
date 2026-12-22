package com.example.loglife.ui.widgets

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.RemoteViews
import com.example.loglife.LogLifeApplication
import com.example.loglife.MainActivity
import com.example.loglife.R
import com.example.loglife.notifications.MoneyDirection
import com.example.loglife.ui.home.MonthMoneySummary
import com.example.loglife.ui.home.buildMonthMoneySummary
import com.example.loglife.ui.home.formatMoneyAmount
import com.example.loglife.ui.home.formatSignedMoney
import com.example.loglife.ui.widgets.WidgetStyle.setDayNight
import com.example.loglife.ui.widgets.WidgetStyle.text
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

/**
 * Spending home-screen widget: shows how much you have spent this month,
 * along with incoming / net summary and a quick "+" button to log Money Out.
 */
class SpendingWidgetProvider : AppWidgetProvider() {

    companion object {
        private const val TAG = "SpendingWidget"
        private const val REQ_OPEN = 50_000
        private const val REQ_ADD = 51_000
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        renderAll(context, appWidgetManager, appWidgetIds, goAsync())
        super.onUpdate(context, appWidgetManager, appWidgetIds)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        renderAll(context, appWidgetManager, intArrayOf(appWidgetId), goAsync())
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
    }

    private fun renderAll(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
        pending: PendingResult?,
    ) {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val summary = loadMonthMoney(context.applicationContext)
                appWidgetIds.forEach { appWidgetId ->
                    val views = try {
                        buildViews(context, appWidgetId, summary)
                    } catch (e: Exception) {
                        Log.w(TAG, "render failed", e)
                        RemoteViews(context.packageName, R.layout.spending_widget)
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

    private suspend fun loadMonthMoney(appContext: Context): MonthMoneySummary {
        val app = appContext as? LogLifeApplication ?: return MonthMoneySummary()
        return try {
            val today = LocalDate.now()
            val zone = ZoneId.systemDefault()
            val first = today.withDayOfMonth(1)
            val start = first.atStartOfDay(zone).toInstant().toEpochMilli()
            val end = first.plusMonths(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val rows = app.eventInstanceRepository.getEventInstancesWithTypeOverlappingSync(start, end)
            buildMonthMoneySummary(rows, emptyMap(), today)
        } catch (_: Exception) {
            MonthMoneySummary()
        }
    }

    private fun buildViews(context: Context, appWidgetId: Int, summary: MonthMoneySummary): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.spending_widget)
        val palette = WidgetStyle.palette(context)

        views.setDayNight(context, R.id.sp_bg, "setColorFilter", palette.card)
        views.setInt(R.id.sp_bg, "setImageAlpha", WidgetStyle.opacityAlpha(context))
        views.text(context, R.id.sp_header, palette.muted)
        views.text(context, R.id.sp_amount, palette.ink)
        views.text(context, R.id.sp_sub, palette.muted)
        views.setDayNight(context, R.id.sp_add, "setColorFilter", palette.ink)

        val month = summary.monthLabel.ifBlank {
            LocalDate.now().month.name.take(3)
        }.uppercase(Locale.getDefault())
        views.setTextViewText(R.id.sp_header, "$month SPENT")

        val primary = summary.primary
        if (primary == null) {
            views.setTextViewText(R.id.sp_amount, "NPR 0")
            views.setViewVisibility(R.id.sp_sub, View.VISIBLE)
            views.setTextViewText(R.id.sp_sub, "Tap + to log")
        } else {
            views.setTextViewText(R.id.sp_amount, formatMoneyAmount(primary.currency, primary.outgoing))
            views.setViewVisibility(R.id.sp_sub, View.VISIBLE)
            val subText = if (primary.incoming > 0.0) {
                "In +${formatMoneyAmount(primary.currency, primary.incoming)} · Net ${formatSignedMoney(primary.currency, primary.net)}"
            } else {
                "${summary.entries.size} ${if (summary.entries.size == 1) "entry" else "entries"} this month"
            }
            views.setTextViewText(R.id.sp_sub, subText)
        }

        val openApp = PendingIntent.getActivity(
            context,
            REQ_OPEN + appWidgetId,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        views.setOnClickPendingIntent(R.id.sp_root, openApp)

        val quickAdd = PendingIntent.getActivity(
            context,
            REQ_ADD + appWidgetId,
            QuickMoneyPromptActivity.intent(context, MoneyDirection.OUTGOING),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        views.setOnClickPendingIntent(R.id.sp_add, quickAdd)

        return views
    }
}
