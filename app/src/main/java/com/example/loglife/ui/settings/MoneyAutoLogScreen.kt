package com.example.loglife.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.loglife.data.settings.MoneyAutoLogSettings
import com.example.loglife.notifications.MoneyDirection
import com.example.loglife.notifications.MoneyNotificationListenerService
import com.example.loglife.notifications.MoneyNotificationParser
import com.example.loglife.ui.components.CardDivider
import com.example.loglife.ui.components.CardRow
import com.example.loglife.ui.components.SectionLabel
import com.example.loglife.ui.components.SettingsCard
import com.example.loglife.ui.components.SettingsPage
import com.example.loglife.ui.components.TileButton
import com.example.loglife.ui.components.ToggleRow
import com.example.loglife.ui.theme.HomeAccent
import com.example.loglife.ui.theme.HomeInk
import com.example.loglife.ui.theme.HomeInkSecondary
import com.example.loglife.ui.theme.HomeSurface
import com.example.loglife.ui.theme.LoglifeTheme
import com.example.loglife.ui.theme.sheetMono
import com.example.loglife.ui.theme.sheetText

/**
 * Settings → Auto-log money: lets the user grant Notification Access and
 * automatically log incoming/outgoing transactions from banking apps,
 * digital wallets, and SMS/message notifications.
 */
@Composable
fun MoneyAutoLogScreen(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    var hasAccess by remember { mutableStateOf(MoneyNotificationListenerService.hasAccess(context)) }

    LifecycleResumeEffect(Unit) {
        hasAccess = MoneyNotificationListenerService.hasAccess(context)
        onPauseOrDispose { }
    }

    MoneyAutoLogContent(
        settings = settings.moneyAutoLog,
        hasAccess = hasAccess,
        onBack = onBack,
        onOpenAccessSettings = { MoneyNotificationListenerService.openAccessSettings(context) },
        onUpdate = { change -> viewModel.update { it.copy(moneyAutoLog = change(it.moneyAutoLog)) } },
    )
}

@Composable
fun MoneyAutoLogContent(
    settings: MoneyAutoLogSettings,
    hasAccess: Boolean,
    onBack: () -> Unit,
    onOpenAccessSettings: () -> Unit,
    onUpdate: ((MoneyAutoLogSettings) -> MoneyAutoLogSettings) -> Unit,
) {
    var sampleText by rememberSaveable { mutableStateOf("") }
    val sampleResult = remember(sampleText) {
        if (sampleText.isBlank()) null else MoneyNotificationParser.parse(null, null, sampleText)
    }

    SettingsPage(
        title = "Auto-log money",
        backLabel = "Settings",
        onBack = onBack,
        subtitle = "Automatically log incoming and outgoing money from banking apps, wallets, and SMS notifications.",
    ) {
        SectionLabel("Permission")
        SettingsCard {
            CardRow(
                title = "Notification access",
                subtitle = if (hasAccess) {
                    "log.life can read banking & SMS notifications locally"
                } else {
                    "Required so log.life can detect transaction alerts"
                },
            ) {
                Text(
                    if (hasAccess) "Granted" else "Not granted",
                    style = sheetMono(13.sp, color = if (hasAccess) HomeInk else HomeAccent),
                )
            }
            if (!hasAccess) {
                CardDivider()
                Column(Modifier.padding(16.dp)) {
                    TileButton(
                        label = "Open Notification Access",
                        onClick = onOpenAccessSettings,
                        modifier = Modifier.fillMaxWidth(),
                        icon = Icons.Outlined.NotificationsActive,
                    )
                }
            }
        }

        SectionLabel("Logging")
        SettingsCard {
            ToggleRow(
                title = "Auto-log from notifications",
                subtitle = if (hasAccess) {
                    "Watches bank apps, wallets & message alerts"
                } else {
                    "Grant Notification Access above to start logging"
                },
                checked = settings.enabled,
                onCheckedChange = { on ->
                    onUpdate { it.copy(enabled = on) }
                    if (on && !hasAccess) onOpenAccessSettings()
                },
            )
            CardDivider()
            ToggleRow(
                title = "Log incoming money",
                subtitle = "Logged as “${MoneyNotificationListenerService.EVENT_MONEY_IN}” under ${MoneyNotificationListenerService.CATEGORY_FINANCE}",
                checked = settings.logIncoming,
                onCheckedChange = { on -> onUpdate { it.copy(logIncoming = on) } },
            )
            CardDivider()
            ToggleRow(
                title = "Log outgoing money",
                subtitle = "Logged as “${MoneyNotificationListenerService.EVENT_MONEY_OUT}” under ${MoneyNotificationListenerService.CATEGORY_FINANCE}",
                checked = settings.logOutgoing,
                onCheckedChange = { on -> onUpdate { it.copy(logOutgoing = on) } },
            )
        }

        SectionLabel("Test a notification")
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
                            MoneyNotificationListenerService.EVENT_MONEY_IN
                        } else {
                            MoneyNotificationListenerService.EVENT_MONEY_OUT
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
                "Everything runs 100% locally on your phone. OTPs, promos, failed payments, and balance-only alerts are ignored, and duplicate bank + SMS alerts for the same transaction within 2 minutes are logged once.",
                style = sheetText(13.sp, color = HomeInkSecondary, lineHeight = 18.sp),
            )
        }
    }
}

@Preview(showBackground = true, widthDp = 360, heightDp = 900)
@Composable
private fun MoneyAutoLogPreview() {
    LoglifeTheme {
        MoneyAutoLogContent(
            settings = MoneyAutoLogSettings(enabled = true),
            hasAccess = false,
            onBack = {},
            onOpenAccessSettings = {},
            onUpdate = {},
        )
    }
}
