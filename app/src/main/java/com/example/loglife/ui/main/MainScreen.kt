package com.example.loglife.ui.main

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import com.example.loglife.ui.components.PinchZoomBox
import com.example.loglife.ui.components.ZoomStop
import com.example.loglife.ui.components.zoomStep
import com.example.loglife.ui.components.zoomTransition
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import com.example.loglife.ui.theme.HomeBackground
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.loglife.data.dao.EventInstanceWithType
import com.example.loglife.data.model.EventInstance
import com.example.loglife.data.model.EventMode
import com.example.loglife.data.model.EventType
import com.example.loglife.navigation.ButtonsWidgetDestination
import com.example.loglife.navigation.DeckWidgetDestination
import com.example.loglife.navigation.DeleteDataDestination
import com.example.loglife.navigation.Destination
import com.example.loglife.navigation.EventsDestination
import com.example.loglife.navigation.EventDetailDestination
import com.example.loglife.navigation.HistoryDestination
import com.example.loglife.navigation.HomeDestination
import com.example.loglife.navigation.MoneyAutoLogDestination
import com.example.loglife.navigation.NavigationViewModel
import com.example.loglife.navigation.SettingsDestination
import com.example.loglife.navigation.SpendingWidgetDestination
import com.example.loglife.navigation.TodayWidgetDestination
import com.example.loglife.navigation.WidgetFavouritesDestination
import com.example.loglife.navigation.WidgetManagerDestination
import com.example.loglife.ui.history.EventDetailScreen
import com.example.loglife.ui.history.HistoryPeriod
import com.example.loglife.ui.history.HistoryScreen
import com.example.loglife.ui.history.HistoryViewModel
import com.example.loglife.ui.home.HomeScreen
import com.example.loglife.ui.home.HomeScreenContent
import com.example.loglife.ui.home.buildHomeUiState
import com.example.loglife.ui.settings.DeleteDataScreen
import com.example.loglife.ui.settings.EventsScreen
import com.example.loglife.ui.settings.MoneyAutoLogScreen
import com.example.loglife.ui.settings.SettingsScreen
import com.example.loglife.ui.theme.LoglifeTheme
import com.example.loglife.ui.widgetmanager.WidgetDetailScreen
import com.example.loglife.ui.widgetmanager.WidgetFavouritesScreen
import com.example.loglife.ui.widgetmanager.WidgetManagerScreen
import com.example.loglife.ui.widgets.WidgetKind
import com.example.loglife.util.DateTimeUtils
import java.time.LocalDate

/**
 * Main screen of the application that hosts the content and the smart sidebar.
 */
@Composable
fun MainScreen(
    navViewModel: NavigationViewModel = viewModel()
) {
    // Collect the current destination from the ViewModel
    val currentDestination by navViewModel.currentDestination.collectAsState()
    val backStack by navViewModel.backStack.collectAsState()
    val logSheetRequested by navViewModel.logSheetRequested.collectAsState()
    val fixEndRequest by navViewModel.fixEndRequest.collectAsState()

    // System back pops the nav stack; at the root (Home) it falls through
    // and the system handles it (exits the app).
    BackHandler(enabled = backStack.size > 1) {
        navViewModel.navigateBack()
    }

    val historyViewModel: HistoryViewModel = hiltViewModel()


    MainScreenShell(
        currentDestination = currentDestination,
        onZoom = { out ->
            val today = LocalDate.now()
            val onToday = currentDestination == HomeDestination
            val selection = historyViewModel.selection.value
            when (val stop = zoomStep(if (onToday) null else selection.period, if (onToday) today else selection.anchor, today, out)) {
                null -> false
                ZoomStop.Today -> {
                    navViewModel.selectTab(HomeDestination)
                    true
                }
                is ZoomStop.Period -> {
                    historyViewModel.show(stop.period, stop.anchor)
                    if (onToday) navViewModel.selectTab(HistoryDestination)
                    true
                }
            }
        },
        content = { destination ->
            when (destination) {
                is HomeDestination -> HomeScreen(
                    onOpenEventStats = { navViewModel.navigateTo(EventDetailDestination(it)) },
                    onSeeYesterday = {
                        historyViewModel.show(HistoryPeriod.DAY, LocalDate.now().minusDays(1))
                        navViewModel.navigateTo(HistoryDestination)
                    },
                    logSheetRequested = logSheetRequested,
                    onLogSheetRequestHandled = navViewModel::onLogSheetRequestHandled,
                    fixEndInstanceId = fixEndRequest,
                    onFixEndHandled = navViewModel::onFixEndHandled,
                    onOpenSettings = { navViewModel.selectTab(SettingsDestination) },
                    onOpenPeriod = { period ->
                        historyViewModel.show(period, LocalDate.now())
                        navViewModel.selectTab(HistoryDestination)
                    }
                )
                is HistoryDestination -> HistoryScreen(
                    onOpenEvent = { navViewModel.navigateTo(EventDetailDestination(it)) },
                    viewModel = historyViewModel
                )
                is EventDetailDestination -> EventDetailScreen(
                    eventTypeId = destination.eventTypeId,
                    backLabel = if (backStack.getOrNull(backStack.lastIndex - 1) == HomeDestination) "Today" else "History",
                    onBack = { navViewModel.navigateBack() },
                    onOpenDay = { date ->
                        historyViewModel.show(HistoryPeriod.DAY, date)
                        navViewModel.selectTab(HistoryDestination)
                    }
                )
                is SettingsDestination -> SettingsScreen(
                    onOpenEvents = { navViewModel.navigateTo(EventsDestination) },
                    onOpenWidgets = { navViewModel.navigateTo(WidgetManagerDestination) },
                    onOpenMoneyAutoLog = { navViewModel.navigateTo(MoneyAutoLogDestination) },
                    onOpenDeleteData = { navViewModel.navigateTo(DeleteDataDestination) }
                )
                is EventsDestination -> EventsScreen(onBack = { navViewModel.navigateBack() })
                is MoneyAutoLogDestination -> MoneyAutoLogScreen(onBack = { navViewModel.navigateBack() })
                is DeleteDataDestination -> DeleteDataScreen(
                    onBack = { navViewModel.navigateBack() },
                    onDeleted = { navViewModel.navigateTo(HomeDestination) }
                )
                is WidgetManagerDestination -> WidgetManagerScreen(
                    onBack = { navViewModel.navigateBack() },
                    onOpenWidget = { kind ->
                        navViewModel.navigateTo(
                            when (kind) {
                                WidgetKind.DECK -> DeckWidgetDestination
                                WidgetKind.BUTTONS -> ButtonsWidgetDestination
                                WidgetKind.TODAY -> TodayWidgetDestination
                                WidgetKind.SPENDING -> SpendingWidgetDestination
                            }
                        )
                    }
                )
                is DeckWidgetDestination, is ButtonsWidgetDestination, is TodayWidgetDestination, is SpendingWidgetDestination -> WidgetDetailScreen(
                    kind = when (destination) {
                        is DeckWidgetDestination -> WidgetKind.DECK
                        is ButtonsWidgetDestination -> WidgetKind.BUTTONS
                        is SpendingWidgetDestination -> WidgetKind.SPENDING
                        else -> WidgetKind.TODAY
                    },
                    onBack = { navViewModel.navigateBack() },
                    onOpenFavourites = { navViewModel.navigateTo(WidgetFavouritesDestination) }
                )
                is WidgetFavouritesDestination -> WidgetFavouritesScreen(onBack = { navViewModel.navigateBack() })
            }
        }
    )
}

/**
 * ViewModel-free shell: pinch to zoom through time (Today → Week → Month → Year) over the content.
 * Previews use this directly with static content so no ViewModel
 * (Hilt or otherwise) is ever created inside a preview composition.
 */
@Composable
fun MainScreenShell(
    currentDestination: Destination,
    onZoom: (out: Boolean) -> Boolean = { false },
    content: @Composable (Destination) -> Unit
) {
    Scaffold(containerColor = HomeBackground) { padding ->
        PinchZoomBox(
            enabled = currentDestination == HomeDestination || currentDestination == HistoryDestination,
            onZoom = onZoom,
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
        ) {
            AnimatedContent(
                targetState = currentDestination,
                transitionSpec = { zoomTransition(screenDepth(initialState), screenDepth(targetState)) },
                label = "screen"
            ) { destination ->
                content(destination)
            }
        }
    }
}

/** Today sits below History on the zoom scale; other screens just fade. */
private fun screenDepth(destination: Destination): Int? = when (destination) {
    HomeDestination -> 0
    HistoryDestination -> 1
    else -> null
}

@Preview(showBackground = true, widthDp = 360, heightDp = 640)
@Composable
fun MainScreenPreview() {
    // Plain ViewModel with no dependencies: safe to construct directly in preview.
    // We deliberately do NOT call MainScreen() here: it composes HomeScreen(),
    // which resolves MainViewModel via hiltViewModel() and crashes the preview
    // (surfacing as a CompositionDataTree NPE in the tooling).
    val now = DateTimeUtils.nowUtc()
    val sampleActive = listOf(
        EventInstanceWithType(
            eventInstance = EventInstance(id = 1, eventTypeId = 1, startTime = now - 45 * 60 * 1000),
            eventType = EventType(id = 1, name = "Work", icon = "work", eventMode = EventMode.DURATION, category = "Work")
        )
    )
    LoglifeTheme {
        MainScreenShell(
            currentDestination = HomeDestination,
            content = {
                HomeScreenContent(
                    state = buildHomeUiState(today = sampleActive, active = sampleActive),
                    date = LocalDate.now(),
                    now = now,
                    onStop = {},
                    onLogSomething = {},
                    onSeeYesterday = {}
                )
            }
        )
    }
}
