package com.example.loglife.ui.widgets

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import com.example.loglife.LogLifeApplication
import com.example.loglife.data.settings.AppSettingsRepository
import com.example.loglife.notifications.MoneyDirection
import com.example.loglife.notifications.MoneyLogHelper
import com.example.loglife.notifications.MoneyNotificationParser
import com.example.loglife.ui.home.canonicalCurrency
import com.example.loglife.ui.theme.HomeBackground
import com.example.loglife.ui.theme.HomeInk
import com.example.loglife.ui.theme.HomeInkSecondary
import com.example.loglife.ui.theme.LoglifeTheme
import com.example.loglife.ui.theme.SheetMuted
import com.example.loglife.ui.theme.sheetText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val PromptInColor = Color(0xFF2E9E6B)
private val PromptOutColor = Color(0xFFC25050)

/**
 * Lightweight floating overlay prompt for logging Money In / Money Out in ~2 seconds.
 * Opened by:
 *  - Tapping a 1×1 "Money In" or "Money Out" Quick button widget
 *  - Tapping the Android Quick Settings "Log Money" tile
 *  - Tapping "+" on the Spending home-screen widget
 *  - Sharing any bank SMS / payment receipt text to log.life (ACTION_SEND)
 */
class QuickMoneyPromptActivity : ComponentActivity() {

    companion object {
        private const val EXTRA_DIRECTION = "extra_money_direction"

        fun intent(context: Context, direction: MoneyDirection = MoneyDirection.OUTGOING): Intent =
            Intent(context, QuickMoneyPromptActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                putExtra(EXTRA_DIRECTION, direction.name)
            }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as LogLifeApplication
        val settings = AppSettingsRepository.get(app).current

        val sharedText = if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            intent.getStringExtra(Intent.EXTRA_TEXT)
        } else {
            null
        }
        val parsedShared = sharedText?.let { MoneyNotificationParser.parse(null, null, it) }

        val initialDirection = parsedShared?.direction
            ?: intent?.getStringExtra(EXTRA_DIRECTION)?.let {
                runCatching { MoneyDirection.valueOf(it) }.getOrNull()
            }
            ?: MoneyDirection.OUTGOING

        val initialAmount = parsedShared?.amountValue?.let { v ->
            if (v % 1.0 == 0.0) v.toLong().toString() else "%.2f".format(v)
        } ?: ""
        val initialCurrency = parsedShared?.currency?.let(::canonicalCurrency) ?: "NPR"
        val initialMemo = parsedShared?.summary?.substringAfter(" · ", "") ?: sharedText?.take(80).orEmpty()

        setContent {
            LoglifeTheme(themeMode = settings.theme) {
                QuickMoneyPromptCard(
                    initialDirection = initialDirection,
                    initialAmount = initialAmount,
                    initialCurrency = initialCurrency,
                    initialMemo = initialMemo,
                    onCancel = ::finish,
                    onConfirm = { direction, amount, currency, memo ->
                        lifecycleScope.launch {
                            try {
                                withContext(Dispatchers.IO) {
                                    MoneyLogHelper.logManual(app, direction, amount, currency, memo)
                                }
                            } finally {
                                finish()
                            }
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun QuickMoneyPromptCard(
    initialDirection: MoneyDirection,
    initialAmount: String,
    initialCurrency: String,
    initialMemo: String,
    onCancel: () -> Unit,
    onConfirm: (MoneyDirection, Double, String, String) -> Unit,
) {
    val context = LocalContext.current
    var direction by rememberSaveable { mutableStateOf(initialDirection) }
    var amountText by rememberSaveable { mutableStateOf(initialAmount) }
    var currency by rememberSaveable { mutableStateOf(initialCurrency) }
    var memo by rememberSaveable { mutableStateOf(initialMemo) }
    var busy by remember { mutableStateOf(false) }
    val amountFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        if (amountText.isEmpty()) amountFocus.requestFocus()
    }

    val parsedAmount = amountText.replace(",", "").trim().toDoubleOrNull()
    val valid = parsedAmount != null && parsedAmount > 0.0

    fun pasteAndParse() {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        val clip = cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim() ?: return
        if (clip.isEmpty()) return
        val parsed = MoneyNotificationParser.parse(null, null, clip)
        if (parsed != null) {
            direction = parsed.direction
            amountText = if (parsed.amountValue % 1.0 == 0.0) parsed.amountValue.toLong().toString() else "%.2f".format(parsed.amountValue)
            currency = canonicalCurrency(parsed.currency)
            memo = parsed.summary.substringAfter(" · ", "")
        } else {
            val bare = clip.replace(",", "").toDoubleOrNull()
            if (bare != null && bare > 0.0) amountText = clip else memo = clip.take(80)
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.28f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onCancel)
            .navigationBarsPadding()
            .imePadding()
            .padding(16.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .shadow(24.dp, RoundedCornerShape(26.dp))
                .clip(RoundedCornerShape(26.dp))
                .background(HomeBackground)
                .clickable(enabled = false) {}
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (direction == MoneyDirection.INCOMING) "${MoneyLogHelper.EMOJI_MONEY_IN} Money In"
                    else "${MoneyLogHelper.EMOJI_MONEY_OUT} Money Out",
                    style = sheetText(20.sp, FontWeight.Bold),
                    modifier = Modifier.weight(1f),
                )
                Row(
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(SheetMuted)
                        .clickable { pasteAndParse() }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Outlined.ContentPaste, contentDescription = null, tint = HomeInk, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Paste SMS", style = sheetText(12.sp, FontWeight.SemiBold, HomeInk))
                }
            }

            // Direction pills
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DirectionPill(
                    label = "${MoneyLogHelper.EMOJI_MONEY_OUT} Money Out",
                    color = PromptOutColor,
                    selected = direction == MoneyDirection.OUTGOING,
                    onClick = { direction = MoneyDirection.OUTGOING },
                    modifier = Modifier.weight(1f),
                )
                DirectionPill(
                    label = "${MoneyLogHelper.EMOJI_MONEY_IN} Money In",
                    color = PromptInColor,
                    selected = direction == MoneyDirection.INCOMING,
                    onClick = { direction = MoneyDirection.INCOMING },
                    modifier = Modifier.weight(1f),
                )
            }

            OutlinedTextField(
                value = amountText,
                onValueChange = { amountText = it },
                label = { Text("Price ($currency)") },
                placeholder = { Text("500") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(amountFocus),
            )

            OutlinedTextField(
                value = memo,
                onValueChange = { memo = it },
                label = { Text("Note (optional)") },
                placeholder = {
                    Text(if (direction == MoneyDirection.INCOMING) "e.g. Salary, Refund" else "e.g. Tea, QR, Groceries")
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(SheetMuted)
                        .clickable(onClick = onCancel),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("Cancel", style = sheetText(15.sp, FontWeight.SemiBold, HomeInk))
                }
                val accent = if (direction == MoneyDirection.INCOMING) PromptInColor else PromptOutColor
                Box(
                    Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (valid && !busy) accent else SheetMuted)
                        .clickable(enabled = valid && !busy) {
                            val v = parsedAmount ?: return@clickable
                            busy = true
                            onConfirm(direction, v, currency, memo)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        if (direction == MoneyDirection.INCOMING) "Log In" else "Log Out",
                        style = sheetText(15.sp, FontWeight.SemiBold, if (valid && !busy) Color.White else HomeInkSecondary),
                    )
                }
            }
        }
    }
}

@Composable
private fun DirectionPill(
    label: String,
    color: Color,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .height(42.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) color.copy(alpha = 0.16f) else SheetMuted)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(if (selected) color else HomeInkSecondary.copy(alpha = 0.4f)))
        Spacer(Modifier.width(7.dp))
        Text(
            label,
            style = sheetText(14.sp, if (selected) FontWeight.Bold else FontWeight.Medium, if (selected) color else HomeInkSecondary),
        )
    }
}
