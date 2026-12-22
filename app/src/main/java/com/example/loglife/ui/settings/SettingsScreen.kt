package com.example.loglife.ui.settings

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.loglife.data.backup.BackupRepository
import com.example.loglife.data.settings.AppSettings
import com.example.loglife.data.settings.ConcurrentPolicy
import com.example.loglife.data.settings.ThemeMode
import com.example.loglife.data.settings.WeekStart
import com.example.loglife.data.update.AppUpdater
import com.example.loglife.data.update.ReleaseUpdate
import com.example.loglife.data.update.UpdateCheckResult
import kotlinx.coroutines.launch
import java.io.File
import com.example.loglife.ui.components.CardDivider
import com.example.loglife.ui.components.CardRow
import com.example.loglife.ui.components.IconTile
import com.example.loglife.ui.components.NavRow
import com.example.loglife.ui.components.SectionLabel
import com.example.loglife.ui.components.Segmented
import com.example.loglife.ui.components.SegmentedBlock
import com.example.loglife.ui.components.SettingsCard
import com.example.loglife.ui.components.SettingsPage
import com.example.loglife.ui.components.Stepper
import com.example.loglife.ui.components.TileButton
import com.example.loglife.ui.components.ToggleRow
import com.example.loglife.ui.home.HomeSnackbar
import com.example.loglife.ui.theme.HomeAccent
import com.example.loglife.ui.theme.HomeDestructive
import com.example.loglife.ui.theme.HomeInk
import com.example.loglife.ui.theme.HomeInkMuted
import com.example.loglife.ui.theme.HomeInkSecondary
import com.example.loglife.ui.theme.LoglifeTheme
import com.example.loglife.ui.theme.SheetDivider
import com.example.loglife.ui.theme.SheetMuted
import com.example.loglife.ui.theme.sheetMono
import com.example.loglife.ui.theme.sheetText
import com.example.loglife.ui.widgets.WidgetPlacement
import com.example.loglife.util.formatClock
import java.text.NumberFormat

@Composable
fun SettingsScreen(
    onOpenEvents: () -> Unit,
    onOpenWidgets: () -> Unit,
    onOpenMoneyAutoLog: () -> Unit,
    onOpenDeleteData: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val counts by viewModel.counts.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val pendingRestore by viewModel.pendingRestore.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    // Widgets can be added or removed on the home screen while we're away.
    var placedWidgets by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        placedWidgets = WidgetPlacement.placedCount(context)
        onPauseOrDispose { }
    }

    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            viewModel.messageShown()
        }
    }

    val exportCsv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(BackupRepository.Format.CSV.mimeType)) { uri ->
        uri?.let { viewModel.export(it, BackupRepository.Format.CSV) }
    }
    val exportJson = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(BackupRepository.Format.JSON.mimeType)) { uri ->
        uri?.let { viewModel.export(it, BackupRepository.Format.JSON) }
    }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { viewModel.pickRestore(it, displayName(context, it)) }
    }

    // Turning on a notification setting asks for the permission first (Android 13+).
    var pendingNotificationChange by remember { mutableStateOf<((AppSettings) -> AppSettings)?>(null) }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val change = pendingNotificationChange
        pendingNotificationChange = null
        if (granted && change != null) viewModel.update(change)
    }
    fun enableNotifications(change: (AppSettings) -> AppSettings) {
        val needsPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (needsPermission) {
            pendingNotificationChange = change
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            viewModel.update(change)
        }
    }

    var showLicences by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val installedVersion = remember { versionName(context) }
    var checkingUpdate by remember { mutableStateOf(false) }
    var availableUpdate by remember { mutableStateOf<ReleaseUpdate?>(null) }
    var downloadingUpdate by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableFloatStateOf(0f) }
    var downloadedApk by remember { mutableStateOf<File?>(null) }

    fun checkForUpdates() {
        if (checkingUpdate) return
        checkingUpdate = true
        scope.launch {
            val result = AppUpdater.checkForUpdate(installedVersion)
            checkingUpdate = false
            when (result) {
                is UpdateCheckResult.UpdateAvailable -> {
                    downloadedApk = null
                    downloadProgress = 0f
                    availableUpdate = result.release
                }
                is UpdateCheckResult.UpToDate -> {
                    snackbar.showSnackbar("You’re on the latest version (v$installedVersion)")
                }
                is UpdateCheckResult.Error -> {
                    snackbar.showSnackbar("Update check failed: ${result.message}")
                }
            }
        }
    }

    Box {
        SettingsContent(
            settings = settings,
            counts = counts,
            placedWidgets = placedWidgets,
            versionName = installedVersion,
            checkingUpdate = checkingUpdate,
            onUpdate = viewModel::update,
            onEnableNotifications = ::enableNotifications,
            onOpenEvents = onOpenEvents,
            onOpenWidgets = onOpenWidgets,
            onOpenMoneyAutoLog = onOpenMoneyAutoLog,
            onCheckForUpdates = ::checkForUpdates,
            onExportCsv = { exportCsv.launch(viewModel.suggestedFileName(BackupRepository.Format.CSV)) },
            onExportJson = { exportJson.launch(viewModel.suggestedFileName(BackupRepository.Format.JSON)) },
            onRestore = { restore.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) },
            onDeleteAll = onOpenDeleteData,
            onLicences = { showLicences = true },
        )
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(16.dp)) { data ->
            HomeSnackbar(message = data.visuals.message, actionLabel = null, onAction = {})
        }
    }

    availableUpdate?.let { release ->
        AlertDialog(
            onDismissRequest = { if (!downloadingUpdate) availableUpdate = null },
            title = { Text("Update available · ${release.tagName}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (release.releaseNotes.isNotBlank()) {
                        Text(
                            release.releaseNotes,
                            style = sheetText(13.sp, color = HomeInkSecondary, lineHeight = 18.sp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState()),
                        )
                    } else {
                        Text(
                            "A newer build (${release.tagName}) is ready on GitHub Releases.",
                            style = sheetText(14.sp, color = HomeInkSecondary),
                        )
                    }
                    if (downloadingUpdate) {
                        LinearProgressIndicator(
                            progress = { downloadProgress },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            "Downloading… ${(downloadProgress * 100).toInt()}%",
                            style = sheetMono(12.sp, color = HomeInkSecondary),
                        )
                    } else if (downloadedApk != null) {
                        Text(
                            "Downloaded! Tap Install to update.",
                            style = sheetText(13.sp, FontWeight.SemiBold, HomeInk),
                        )
                    }
                }
            },
            confirmButton = {
                val apk = downloadedApk
                TextButton(
                    enabled = !downloadingUpdate,
                    onClick = {
                        if (apk != null && apk.exists()) {
                            AppUpdater.installApk(context, apk)
                        } else {
                            downloadingUpdate = true
                            downloadProgress = 0f
                            scope.launch {
                                val file = AppUpdater.downloadApk(context, release) { p ->
                                    downloadProgress = p
                                }
                                downloadingUpdate = false
                                if (file != null) {
                                    downloadedApk = file
                                    AppUpdater.installApk(context, file)
                                } else {
                                    availableUpdate = null
                                    snackbar.showSnackbar("Download failed. Try again.")
                                }
                            }
                        }
                    },
                ) {
                    Text(
                        when {
                            downloadingUpdate -> "Downloading…"
                            apk != null -> "Install"
                            else -> "Download & install"
                        },
                        color = HomeAccent,
                    )
                }
            },
            dismissButton = {
                TextButton(enabled = !downloadingUpdate, onClick = { availableUpdate = null }) {
                    Text("Later")
                }
            },
        )
    }

    pendingRestore?.let { pending ->
        AlertDialog(
            onDismissRequest = viewModel::cancelRestore,
            title = { Text("Restore this backup?") },
            text = {
                Text(
                    "${pending.fileLabel} has ${pending.data.logs.size} logs and ${pending.data.eventTypes.size} events. " +
                        "Restoring replaces everything on this phone (${counts.logs} logs, ${counts.events} events)."
                )
            },
            confirmButton = { TextButton(onClick = viewModel::confirmRestore) { Text("Replace", color = HomeAccent) } },
            dismissButton = { TextButton(onClick = viewModel::cancelRestore) { Text("Cancel") } }
        )
    }

    if (showLicences) LicencesDialog(onDismiss = { showLicences = false })
}

/** ViewModel-free so it renders in Preview. */
@Composable
fun SettingsContent(
    settings: AppSettings,
    counts: DataCounts,
    placedWidgets: Int,
    versionName: String,
    checkingUpdate: Boolean = false,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    onEnableNotifications: ((AppSettings) -> AppSettings) -> Unit,
    onOpenEvents: () -> Unit,
    onOpenWidgets: () -> Unit,
    onOpenMoneyAutoLog: () -> Unit,
    onCheckForUpdates: () -> Unit = {},
    onExportCsv: () -> Unit,
    onExportJson: () -> Unit,
    onRestore: () -> Unit,
    onDeleteAll: () -> Unit,
    onLicences: () -> Unit,
) {
    val number = remember { NumberFormat.getIntegerInstance() }
    val eventsTint = Color(0xFF4C6FE0)
    val widgetsTint = Color(0xFFC98A1E)
    val moneyTint = Color(0xFF2E9E6B)

    SettingsPage(title = "Settings") {
        // Quiet at-a-glance stats bar
        SettingsStatsBar(
            logs = number.format(counts.logs),
            events = number.format(counts.events),
            categories = number.format(counts.categories),
        )

        // Core feature hub right at the top
        SectionLabel("Manage")
        SettingsCard {
            NavRow(
                title = "Events & categories",
                subtitle = "Rename, recolour, emoji, archive",
                value = "${counts.events} · ${counts.categories}",
                icon = Icons.Outlined.Category,
                iconTint = eventsTint,
                onClick = onOpenEvents,
            )
            CardDivider()
            NavRow(
                title = "Widgets",
                subtitle = "1×1 tiles, spending, deck & look",
                value = "$placedWidgets placed",
                icon = Icons.Outlined.Widgets,
                iconTint = widgetsTint,
                onClick = onOpenWidgets,
            )
            CardDivider()
            NavRow(
                title = "Money logging",
                subtitle = "Tiles, Quick Settings, Share SMS",
                icon = Icons.Outlined.AccountBalanceWallet,
                iconTint = moneyTint,
                badge = {
                    val (label, dotColor) = if (settings.moneyAutoLog.enabled) {
                        "Home strip" to moneyTint
                    } else {
                        "Ready" to null
                    }
                    StatusPill(label = label, dotColor = dotColor)
                },
                onClick = onOpenMoneyAutoLog,
            )
        }

        SectionLabel("Sessions & notifications")
        SettingsCard {
            SegmentedBlock(
                title = "When another session runs",
                subtitle = settings.concurrent.subtitle,
                content = {
                    Segmented(
                        options = ConcurrentPolicy.entries,
                        selected = settings.concurrent,
                        label = { it.shortLabel },
                        onSelect = { policy -> onUpdate { it.copy(concurrent = policy) } },
                        description = "When another session runs",
                    )
                },
            )
            CardDivider()
            ToggleRow(
                title = "Ongoing notification",
                subtitle = "Live timer and Stop button while running",
                checked = settings.ongoingNotification,
                onCheckedChange = { on ->
                    if (on) onEnableNotifications { it.copy(ongoingNotification = true) }
                    else onUpdate { it.copy(ongoingNotification = false) }
                },
            )
            CardDivider()
            ToggleRow(
                title = "Long-running reminder",
                subtitle = "Nudge me if I forgot to stop a session",
                checked = settings.reminderEnabled,
                onCheckedChange = { on ->
                    if (on) onEnableNotifications { it.copy(reminderEnabled = true) }
                    else onUpdate { it.copy(reminderEnabled = false) }
                },
            )
            AnimatedVisibility(
                visible = settings.reminderEnabled,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                Column {
                    CardDivider()
                    CardRow(title = "After running for", titleColor = HomeInkSecondary) {
                        Stepper(
                            value = settings.reminderHours,
                            range = AppSettings.REMINDER_HOURS,
                            onChange = { h -> onUpdate { it.copy(reminderHours = h) } },
                            label = "Reminder after",
                            format = { "$it h" },
                        )
                    }
                }
            }
        }

        SectionLabel("Appearance & time")
        SettingsCard {
            SegmentedBlock("Theme", content = {
                Segmented(
                    options = ThemeMode.entries,
                    selected = settings.theme,
                    label = { it.label },
                    onSelect = { mode -> onUpdate { it.copy(theme = mode) } },
                    description = "Theme",
                )
            })
            CardDivider()
            SegmentedBlock("Clock", value = formatClock(System.currentTimeMillis()), content = {
                Segmented(
                    options = listOf(true, false),
                    selected = settings.clock24h,
                    label = { if (it) "24-hour" else "12-hour" },
                    onSelect = { is24 -> onUpdate { it.copy(clock24h = is24) } },
                    description = "Clock",
                )
            })
            CardDivider()
            SegmentedBlock("Week starts on", subtitle = "Used by History and week totals", content = {
                Segmented(
                    options = WeekStart.entries,
                    selected = settings.weekStart,
                    label = { it.label },
                    onSelect = { day -> onUpdate { it.copy(weekStart = day) } },
                    description = "Week starts on",
                )
            })
        }

        SectionLabel("Data & backup")
        SettingsCard {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Export logs", style = sheetText(16.sp, FontWeight.SemiBold), modifier = Modifier.weight(1f))
                    Text("${number.format(counts.logs)} logs", style = sheetMono(13.sp, color = HomeInkSecondary))
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TileButton("CSV", onExportCsv, Modifier.weight(1f), icon = Icons.Filled.Download)
                    TileButton("JSON", onExportJson, Modifier.weight(1f), icon = Icons.Filled.Download)
                }
            }
            CardDivider()
            NavRow(
                title = "Restore from backup",
                subtitle = "Replaces everything on this phone",
                icon = Icons.Outlined.Restore,
                onClick = onRestore,
            )
            CardDivider()
            NavRow(
                title = "Check for updates",
                subtitle = "Download latest build from GitHub",
                value = if (checkingUpdate) "Checking…" else "v$versionName",
                icon = Icons.Outlined.SystemUpdate,
                onClick = onCheckForUpdates,
            )
        }

        Spacer(Modifier.height(14.dp))
        SettingsCard {
            CardRow(
                title = "Delete all data…",
                subtitle = "Permanently clears all logs and events",
                titleColor = HomeDestructive,
                leading = { IconTile(Icons.Outlined.DeleteOutline, tint = HomeDestructive) },
                onClick = onDeleteAll,
            )
        }

        // Clean editorial footer
        Spacer(Modifier.height(24.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "log.life v$versionName",
                style = sheetMono(12.sp, color = HomeInkMuted),
            )
            Text(
                "  ·  ",
                style = sheetMono(12.sp, color = HomeInkMuted),
            )
            Text(
                "Open-source licences",
                style = sheetText(12.sp, FontWeight.Medium, HomeInkSecondary),
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(onClick = onLicences)
                    .padding(horizontal = 4.dp, vertical = 2.dp),
            )
        }
    }
}

@Composable
private fun SettingsStatsBar(logs: String, events: String, categories: String) {
    SettingsCard {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StatCell(value = logs, label = "LOGS", modifier = Modifier.weight(1f))
            Box(Modifier.width(1.dp).height(26.dp).background(SheetDivider))
            StatCell(value = events, label = "EVENTS", modifier = Modifier.weight(1f))
            Box(Modifier.width(1.dp).height(26.dp).background(SheetDivider))
            StatCell(value = categories, label = "CATEGORIES", modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun StatCell(value: String, label: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = sheetMono(18.sp, FontWeight.SemiBold, HomeInk))
        Spacer(Modifier.height(2.dp))
        Text(label, style = sheetText(10.sp, FontWeight.SemiBold, HomeInkMuted, letterSpacing = 1.sp))
    }
}

@Composable
private fun StatusPill(label: String, dotColor: Color?) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(dotColor?.copy(alpha = 0.14f) ?: SheetMuted)
            .padding(horizontal = 9.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (dotColor != null) {
            Box(Modifier.size(6.dp).clip(CircleShape).background(dotColor))
            Spacer(Modifier.width(5.dp))
        }
        Text(
            label,
            style = sheetMono(12.sp, FontWeight.Medium, dotColor ?: HomeInkSecondary),
        )
    }
}

private val ThemeMode.label: String
    get() = when (this) {
        ThemeMode.SYSTEM -> "System"
        ThemeMode.LIGHT -> "Light"
        ThemeMode.DARK -> "Dark"
    }

private val WeekStart.label: String
    get() = when (this) {
        WeekStart.PHONE -> "Phone"
        WeekStart.MONDAY -> "Mon"
        WeekStart.SATURDAY -> "Sat"
        WeekStart.SUNDAY -> "Sun"
    }

private val ConcurrentPolicy.shortLabel: String
    get() = when (this) {
        ConcurrentPolicy.ASK -> "Ask"
        ConcurrentPolicy.KEEP_BOTH -> "Keep both"
        ConcurrentPolicy.STOP_OTHER -> "Stop other"
    }

private val ConcurrentPolicy.subtitle: String
    get() = when (this) {
        ConcurrentPolicy.ASK -> "Ask whether to keep both or stop the other"
        ConcurrentPolicy.KEEP_BOTH -> "Sessions can overlap freely"
        ConcurrentPolicy.STOP_OTHER -> "Automatically stop the previous session"
    }

private fun versionName(context: Context): String = try {
    context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "–"
} catch (_: Exception) {
    "–"
}

private fun displayName(context: Context, uri: Uri): String = try {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    } ?: "This file"
} catch (_: Exception) {
    "This file"
}

private val licences = listOf(
    "AndroidX (Compose, Room, Lifecycle, WorkManager, Navigation)" to "Apache License 2.0",
    "Dagger & Hilt" to "Apache License 2.0",
    "Kotlin & kotlinx.coroutines" to "Apache License 2.0",
    "Material Components for Android" to "Apache License 2.0",
    "Material Symbols & Icons" to "Apache License 2.0",
    "Figtree typeface" to "SIL Open Font License 1.1",
    "JetBrains Mono typeface" to "SIL Open Font License 1.1",
)

@Composable
private fun LicencesDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Open-source licences") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                licences.forEach { (name, licence) ->
                    Column {
                        Text(name, style = sheetText(15.sp, FontWeight.SemiBold))
                        Text(licence, style = sheetText(13.sp, color = HomeInkSecondary))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } }
    )
}

@Preview(showBackground = true, widthDp = 360, heightDp = 1500)
@Composable
private fun SettingsContentPreview() {
    LoglifeTheme {
        SettingsContent(
            settings = AppSettings(reminderEnabled = true),
            counts = DataCounts(logs = 1842, events = 24, archived = 3, categories = 6, running = 2),
            placedWidgets = 4,
            versionName = "1.0",
            onUpdate = {}, onEnableNotifications = {}, onOpenEvents = {}, onOpenWidgets = {}, onOpenMoneyAutoLog = {},
            onExportCsv = {}, onExportJson = {}, onRestore = {}, onDeleteAll = {}, onLicences = {},
        )
    }
}
