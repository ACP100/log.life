package com.example.loglife.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.loglife.LogLifeApplication
import com.example.loglife.data.settings.MoneyAutoLogSettings
import com.example.loglife.notifications.MoneyDirection
import com.example.loglife.notifications.MoneyLogHelper
import com.example.loglife.notifications.MoneyNotificationParser
import com.example.loglife.ui.components.CardDivider
import com.example.loglife.ui.components.CardRow
import com.example.loglife.ui.components.SectionLabel
import com.example.loglife.ui.components.SettingsCard
import com.example.loglife.ui.components.SettingsPage
import com.example.loglife.ui.components.TileButton
import com.example.loglife.ui.components.ToggleRow
import com.example.loglife.ui.theme.HomeInk
import com.example.loglife.ui.theme.HomeInkSecondary
import com.example.loglife.ui.theme.HomeSurface
import com.example.loglife.ui.theme.LoglifeTheme
import com.example.loglife.ui.theme.sheetMono
import com.example.loglife.ui.theme.sheetText
import com.example.loglife.ui.widgets.QuickButtonsPinner
import com.example.loglife.ui.widgets.QuickMoneyPromptActivity
import com.example.loglife.ui.widgets.WidgetPlacement
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Settings → Money logging: Play-Protect-safe ways to log Money In / Money Out
 * (Home strip, 1×1 Money tiles, Quick Settings tile, Share SMS, and optional
 * MacroDroid / Tasker broadcast intent).
 */
@Composable
fun MoneyAutoLogScreen(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val canPin = remember { WidgetPlacement.canPin(context) }

    MoneyAutoLogContent(
        settings = settings.moneyAutoLog,
        canPin = canPin,
        onBack = onBack,
        onQuickLog = { dir -> context.startActivity(QuickMoneyPromptActivity.intent(context, dir)) },
        onPinMoneyTiles = {
            val app = context.applicationContext as? LogLifeApplication ?: return@MoneyAutoLogContent
            scope.launch(Dispatchers.IO) {
                val outId = MoneyLogHelper.ensureMoneyEventType(app, MoneyDirection.OUTGOING)
                val inId = MoneyLogHelper.ensureMoneyEventType(app, MoneyDirection.INCOMING)
                QuickButtonsPinner.pinNextWithPreview(app, listOf(outId, inId))
            }
        },
        onCopyIntentAction = {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cm?.setPrimaryClip(ClipData.newPlainText("log.life money intent", MoneyLogHelper.ACTION_LOG_MONEY_TEXT))
            Toast.makeText(context, "Intent action copied", Toast.LENGTH_SHORT).show()
        },
        onUpdate = { change -> viewModel.update { it.copy(moneyAutoLog = change(it.moneyAutoLog)) } },
    )
}

@Composable
fun MoneyAutoLogContent(
    settings: MoneyAutoLogSettings,
    canPin: Boolean,
    onBack: () -> Unit,
    onQuickLog: (MoneyDirection) -> Unit,
    onPinMoneyTiles: () -> Unit,
    onCopyIntentAction: () -> Unit,
    onUpdate: ((MoneyAutoLogSettings) -> MoneyAutoLogSettings) -> Unit,
) {
    var sampleText by rememberSaveable { mutableStateOf("") }
    val sampleResult = remember(sampleText) {
        if (sampleText.isBlank()) null else MoneyNotificationParser.parse(null, null, sampleText)
    }

    SettingsPage(
        title = "Money logging",
        backLabel = "Settings",
        onBack = onBack,
        subtitle = "Track Money In and Money Out using the Home strip, 1×1 tiles, Quick Settings, or Share SMS.",
    ) {
        SectionLabel("Home & quick log")
        SettingsCard {
            ToggleRow(
                title = "Always show monthly strip on Home",
                subtitle = "Shows this month’s Money In, Out, and Net even before the first log",
                checked = settings.enabled,
                onCheckedChange = { on -> onUpdate { it.copy(enabled = on) } },
            )
            CardDivider()
            Column(Modifier.padding(16.dp)) {
                Text("Log a transaction now", style = sheetText(15.sp, FontWeight.SemiBold))
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TileButton(
                        label = "Money In",
                        onClick = { onQuickLog(MoneyDirection.INCOMING) },
                        modifier = Modifier.weight(1f),
                        icon = Icons.Filled.Add,
                    )
                    TileButton(
                        label = "Money Out",
                        onClick = { onQuickLog(MoneyDirection.OUTGOING) },
                        modifier = Modifier.weight(1f),
                        icon = Icons.Filled.Add,
                    )
                }
                if (canPin) {
                    Spacer(Modifier.height(8.dp))
                    TileButton(
                        label = "Pin Money In & Out 1×1 tiles",
                        onClick = onPinMoneyTiles,
                        modifier = Modifier.fillMaxWidth(),
                        icon = Icons.Outlined.Widgets,
                    )
                }
            }
        }

        SectionLabel("Fast ways to log")
        SettingsCard {
            CardRow(
                title = "1×1 Money In / Money Out tiles",
                subtitle = "Add them as 1×1 Quick buttons — tapping opens a tiny floating amount prompt",
            )
            CardDivider()
            CardRow(
                title = "Quick Settings tile (“Log Money”)",
                subtitle = "Add to your pull-down shade to log right after paying via QR",
            )
            CardDivider()
            CardRow(
                title = "Share bank SMS or receipt",
                subtitle = "Long-press any bank SMS → Share → log.life to auto-fill amount & merchant",
            )
            CardDivider()
            Column(Modifier.padding(16.dp)) {
                Text("MacroDroid / Tasker automation (optional)", style = sheetText(15.sp, FontWeight.SemiBold))
                Spacer(Modifier.height(4.dp))
                Text(
                    "Send broadcast action with string extra “text” to auto-log bank/wallet notifications without special permissions:",
                    style = sheetText(13.sp, color = HomeInkSecondary, lineHeight = 18.sp),
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    MoneyLogHelper.ACTION_LOG_MONEY_TEXT,
                    style = sheetMono(12.sp, color = HomeInk),
                )
                Spacer(Modifier.height(10.dp))
                TileButton(
                    label = "Copy intent action",
                    onClick = onCopyIntentAction,
                    modifier = Modifier.fillMaxWidth(),
                    icon = Icons.Outlined.ContentCopy,
                )
            }
        }

        SectionLabel("Test SMS parser")
        SettingsCard {
            Column(Modifier.padding(16.dp)) {
                OutlinedTextField(
                    value = sampleText,
                    onValueChange = { sampleText = it },
                    placeholder = {
                        Text(
                            "Paste a bank SMS or wallet alert, e.g. “Your A/C is debited by NPR 450.00 at Bhatbhateni”",
                            style = sheetText(13.sp, color = HomeInkSecondary),
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                    maxLines = 4,
                )
                if (sampleText.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    if (sampleResult != null) {
                        val eventName = if (sampleResult.direction == MoneyDirection.INCOMING) {
                            MoneyLogHelper.EVENT_MONEY_IN
                        } else {
                            MoneyLogHelper.EVENT_MONEY_OUT
                        }
                        Text(
                            "Matches $eventName · ${sampleResult.summary}",
                            style = sheetText(14.sp, FontWeight.SemiBold, color = HomeInk),
                        )
                    } else {
                        Text(
                            "Ignored (not a completed incoming/outgoing transaction, or looks like an OTP / promo / failed alert).",
                            style = sheetText(13.sp, color = HomeInkSecondary),
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(HomeSurface)
                .padding(16.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(Icons.Outlined.Info, contentDescription = null, tint = HomeInkSecondary, modifier = Modifier.size(20.dp))
            Spacer(Modifier.size(12.dp))
            Text(
                "Everything runs 100% locally on your phone with no sensitive SMS or notification permissions.",
                style = sheetText(13.sp, color = HomeInkSecondary, lineHeight = 18.sp),
            )
        }
    }
}

@Preview(showBackground = true, widthDp = 360, heightDp = 1000)
@Composable
private fun MoneyAutoLogPreview() {
    LoglifeTheme {
        MoneyAutoLogContent(
            settings = MoneyAutoLogSettings(enabled = true),
            canPin = true,
            onBack = {},
            onQuickLog = {},
            onPinMoneyTiles = {},
            onCopyIntentAction = {},
            onUpdate = {},
        )
    }
}
