package com.example.loglife.ui.widgets

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import com.example.loglife.LogLifeApplication
import com.example.loglife.data.model.EventMode
import com.example.loglife.data.model.EventType
import com.example.loglife.data.settings.AppSettingsRepository
import com.example.loglife.ui.components.CardDivider
import com.example.loglife.ui.components.EventMarker
import com.example.loglife.ui.components.RadioRow
import com.example.loglife.ui.components.SectionLabel
import com.example.loglife.ui.components.SettingsCard
import com.example.loglife.ui.components.SettingsPage
import com.example.loglife.ui.components.TileButton
import com.example.loglife.ui.theme.HomeBackground
import com.example.loglife.ui.theme.HomeInk
import com.example.loglife.ui.theme.HomeInkSecondary
import com.example.loglife.ui.theme.HomeSurface
import com.example.loglife.ui.theme.LoglifeTheme
import com.example.loglife.ui.theme.eventColor
import com.example.loglife.ui.theme.sheetMono
import com.example.loglife.ui.theme.sheetText
import com.example.loglife.util.customEmojiOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Chooses what Quick buttons widgets show: pick one or more events (each
 * becomes its own 1×1 tile on the home screen), or follow the shared
 * favourites.
 *
 * Runs when a widget is placed (android:configure), on long-press →
 * reconfigure (Android 12+), from the widget's "Pick events" state, and in
 * batch-pin mode from Settings → Widgets → Quick buttons.
 */
class QuickButtonsConfigureActivity : ComponentActivity() {

    companion object {
        private const val EXTRA_BATCH_PIN = "extra_batch_pin"
        private const val PIN_AFTER_CONFIGURE_DELAY_MS = 350L

        fun intent(context: Context, appWidgetId: Int): Intent =
            Intent(context, QuickButtonsConfigureActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
            }

        /** Opens the picker from inside the app to pin one or more 1×1 tiles. */
        fun batchPinIntent(context: Context): Intent =
            Intent(context, QuickButtonsConfigureActivity::class.java).apply {
                putExtra(EXTRA_BATCH_PIN, true)
            }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setResult(RESULT_CANCELED)
        val batchPin = intent?.getBooleanExtra(EXTRA_BATCH_PIN, false) == true
        val appWidgetId = intent?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        val hasHostWidget = !batchPin && appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID
        if (!batchPin && !hasHostWidget) {
            finish()
            return
        }
        val app = application as LogLifeApplication
        val isReconfigure = hasHostWidget && QuickButtonsStore.isConfigured(this, appWidgetId)
        val initial = if (hasHostWidget) QuickButtonsStore.get(this, appWidgetId) else null
        val canPin = WidgetPlacement.canPin(this)
        val isSingleCell = if (!isReconfigure) {
            true
        } else {
            val opts = AppWidgetManager.getInstance(this).getAppWidgetOptions(appWidgetId)
            val width = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)
            WidgetPlacement.cells(width, default = 1) <= 1
        }
        val separateTiles = (!hasHostWidget || isSingleCell) && canPin
        val defaultCustom = !isReconfigure || initial != null

        var types by mutableStateOf<List<EventType>?>(null)
        lifecycleScope.launch {
            types = withContext(Dispatchers.IO) {
                com.example.loglife.util.DefaultEventTypes.backfillMissingEmojis(app.eventTypeRepository)
                com.example.loglife.notifications.MoneyLogHelper.ensureMoneyEventType(app, com.example.loglife.notifications.MoneyDirection.OUTGOING)
                com.example.loglife.notifications.MoneyLogHelper.ensureMoneyEventType(app, com.example.loglife.notifications.MoneyDirection.INCOMING)
                pickable(app.eventTypeRepository.getAllEventTypes())
            }
        }

        setContent {
            LoglifeTheme(themeMode = AppSettingsRepository.get(app).current.theme) {
                Box(Modifier.background(HomeBackground).safeDrawingPadding()) {
                    QuickButtonsPicker(
                        types = types,
                        initialPicked = initial,
                        defaultCustom = defaultCustom,
                        separateTiles = separateTiles,
                        hasHostWidget = hasHostWidget,
                        isReconfigure = isReconfigure,
                        onCancel = ::finish,
                        onDone = { picked ->
                            if (picked == null) {
                                if (hasHostWidget) {
                                    QuickButtonsStore.set(app, appWidgetId, null)
                                    WidgetSync.refreshAll(app)
                                    setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId))
                                } else {
                                    WidgetPlacement.requestPin(app, WidgetKind.BUTTONS)
                                }
                                finish()
                                return@QuickButtonsPicker
                            }
                            val plan = planTileCreation(
                                picked = picked,
                                hasHostWidget = hasHostWidget,
                                separateTiles = separateTiles,
                            )
                            if (hasHostWidget) {
                                QuickButtonsStore.set(app, appWidgetId, plan.hostPicked)
                                WidgetSync.refreshAll(app)
                                setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId))
                                finish()
                                if (plan.toPin.isNotEmpty()) {
                                    // Let the launcher finish placing the first widget before showing the next pin dialog.
                                    Handler(Looper.getMainLooper()).postDelayed(
                                        { QuickButtonsPinner.pinNextWithPreview(app, plan.toPin) },
                                        PIN_AFTER_CONFIGURE_DELAY_MS,
                                    )
                                }
                            } else {
                                QuickButtonsPinner.pinNextWithPreview(app, plan.toPin)
                                finish()
                            }
                        }
                    )
                }
            }
        }
    }
}

/** Every non-archived event: favourites first (in their order), then the rest by name. */
internal fun pickable(all: List<EventType>): List<EventType> {
    val visible = all.filterNot { it.archived }
    return visible.filter { it.showInWidget }.sortedWith(compareBy({ it.widgetOrder }, { it.name })) +
        visible.filterNot { it.showInWidget }.sortedBy { it.name.lowercase() }
}

/** Tapping an event adds it at the end; tapping a picked one removes it. */
internal fun togglePick(picked: List<Long>, id: Long, max: Int): List<Long> = when {
    id in picked -> picked - id
    picked.size >= max -> picked
    else -> picked + id
}

/**
 * [onDone] gets the picked ids in order, or null to follow favourites.
 * [initialPicked] null = currently following favourites (or not yet configured).
 */
@Composable
fun QuickButtonsPicker(
    types: List<EventType>?,
    initialPicked: List<Long>?,
    defaultCustom: Boolean = initialPicked != null,
    separateTiles: Boolean = true,
    hasHostWidget: Boolean = true,
    isReconfigure: Boolean = false,
    onCancel: () -> Unit,
    onDone: (List<Long>?) -> Unit,
) {
    var custom by rememberSaveable { mutableStateOf(defaultCustom) }
    var picked by rememberSaveable(stateSaver = listSaver(save = { it }, restore = { it })) {
        mutableStateOf(
            initialPicked.orEmpty().let { ids ->
                if (types == null) ids else ids.filter { id -> types.any { it.id == id } }
            }
        )
    }
    LaunchedEffect(types) {
        val valid = types?.mapTo(HashSet()) { it.id } ?: return@LaunchedEffect
        val pruned = picked.filter { it in valid }
        if (pruned.size != picked.size) picked = pruned
    }
    val max = if (separateTiles) Int.MAX_VALUE else QuickButtonsWidgetProvider.MAX_BUTTONS

    SettingsPage(
        title = "Quick buttons",
        backLabel = "Cancel",
        onBack = onCancel,
        subtitle = if (separateTiles) {
            "Pick one or more events. Each becomes its own 1×1 tile on your home screen."
        } else {
            "Choose what this widget shows. Resize to 1×1 for a single button."
        }
    ) {
        SettingsCard {
            RadioRow(
                title = "Pick events",
                subtitle = if (separateTiles) {
                    "Each selected event becomes a 1×1 tile"
                } else {
                    "Just for this widget, in the order you tap them"
                },
                selected = custom,
                onClick = { custom = true }
            )
            CardDivider()
            RadioRow(
                title = "Your favourites",
                subtitle = "Same order as the deck; changes everywhere",
                selected = !custom,
                onClick = { custom = false }
            )
        }

        if (custom) {
            SectionLabel(
                if (separateTiles) "Tiles" else "Buttons",
                trailing = if (separateTiles) {
                    if (picked.isEmpty()) "1×1 each" else "${picked.size} selected"
                } else {
                    "${picked.size} / $max"
                }
            )
            when {
                types == null -> Unit
                types.isEmpty() -> Text(
                    "No events yet. Add one in the app first.",
                    style = sheetText(15.sp, color = HomeInkSecondary),
                    modifier = Modifier.padding(4.dp)
                )
                else -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val columns = 4
                    types.chunked(columns).forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            rowItems.forEach { type ->
                                val position = picked.indexOf(type.id)
                                PickTile(
                                    type = type,
                                    position = position.takeIf { it >= 0 }?.plus(1),
                                    enabled = position >= 0 || picked.size < max,
                                    onClick = { picked = togglePick(picked, type.id, max) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            repeat(columns - rowItems.size) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        TileButton(
            label = when {
                !custom -> if (hasHostWidget) "Use favourites" else "Add favourites tile"
                picked.isEmpty() -> "Pick at least one event"
                separateTiles && picked.size == 1 -> if (isReconfigure) "Use 1 tile" else "Add 1 tile"
                separateTiles -> if (isReconfigure) "Update tile + add ${picked.size - 1} more" else "Add ${picked.size} tiles"
                picked.size == 1 -> "Use 1 button"
                else -> "Use ${picked.size} buttons"
            },
            onClick = { onDone(if (custom) picked else null) },
            enabled = !custom || picked.isNotEmpty(),
            background = HomeSurface,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun PickTile(
    type: EventType,
    position: Int?,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isSession = type.eventMode == EventMode.DURATION
    val isPicked = position != null
    val emoji = type.icon.customEmojiOrNull()

    Box(
        modifier = modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(18.dp))
            .background(HomeSurface)
            .then(
                if (isPicked) Modifier.border(2.dp, HomeInk, RoundedCornerShape(18.dp))
                else Modifier
            )
            .alpha(if (enabled) 1f else 0.45f)
            .semantics { selected = isPicked }
            .clickable(enabled = enabled, role = Role.Checkbox, onClick = onClick)
            .padding(6.dp),
    ) {
        if (position != null) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .size(20.dp)
                    .background(HomeInk, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(position.toString(), style = sheetMono(11.sp, color = HomeBackground))
            }
        }

        Column(
            modifier = Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            if (emoji != null) {
                Text(emoji, fontSize = 24.sp)
            } else {
                EventMarker(eventColor(type.color, type.category), isSession, 14.dp)
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = type.name,
                style = sheetText(11.sp, FontWeight.SemiBold, color = if (enabled) HomeInk else HomeInkSecondary),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Preview(showBackground = true, widthDp = 360, heightDp = 760)
@Composable
private fun QuickButtonsPickerPreview() {
    LoglifeTheme {
        QuickButtonsPicker(
            types = listOf(
                EventType(id = 1, name = "Coffee", icon = "", eventMode = EventMode.INSTANT, category = "Food"),
                EventType(id = 2, name = "Gym", icon = "", eventMode = EventMode.DURATION, category = "Health"),
                EventType(id = 3, name = "Meds", icon = "", eventMode = EventMode.INSTANT, category = "Health"),
            ),
            initialPicked = listOf(2),
            onCancel = {},
            onDone = {},
        )
    }
}
