package com.example.loglife

import android.app.Application
import com.example.loglife.data.repository.EventInstanceRepository
import com.example.loglife.data.repository.PlanRepository
import com.example.loglife.data.repository.EventTypeRepository
import com.example.loglife.data.settings.AppSettingsRepository
import com.example.loglife.notifications.SessionNotifications
import com.example.loglife.ui.widgets.WidgetSync
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class LogLifeApplication : Application() {

    // Exposed for the app widget provider, which runs outside Hilt's
    // activity/fragment injection and reads repositories via the Application.
    @Inject
    lateinit var eventTypeRepository: EventTypeRepository

    @Inject
    lateinit var eventInstanceRepository: EventInstanceRepository

    @Inject
    lateinit var planRepository: PlanRepository

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        // Sync persisted settings (such as ClockFormat.is24Hour) on cold-start background paths.
        AppSettingsRepository.get(this)
        SessionNotifications.createChannels(this)
        // Upgrade legacy ASCII icon names on existing events to default emojis,
        // and ensure all pending plan alarms are scheduled.
        appScope.launch {
            try {
                if (com.example.loglife.util.DefaultEventTypes.backfillMissingEmojis(eventTypeRepository)) {
                    WidgetSync.refreshAll(this@LogLifeApplication)
                }
            } catch (_: Exception) {
            }
            try {
                com.example.loglife.notifications.PlanReminders.rescheduleAllPending(this@LogLifeApplication)
            } catch (_: Exception) {
            }
        }
        // App -> widget sync: ViewModels emit on WidgetSync.requestRefresh()
        // after every insert/update; re-render all placed widgets here where
        // a Context is available.
        appScope.launch {
            WidgetSync.refreshRequests.collectLatest {
                try {
                    WidgetSync.refreshAll(this@LogLifeApplication)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }
        }
    }
}
