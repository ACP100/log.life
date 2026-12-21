package com.example.loglife.ui.home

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.loglife.notifications.MoneyDirection
import com.example.loglife.ui.theme.FigtreeFamily
import com.example.loglife.ui.theme.HomeBackground
import com.example.loglife.ui.theme.HomeInk
import com.example.loglife.ui.theme.HomeInkMuted
import com.example.loglife.ui.theme.HomeInkSecondary
import com.example.loglife.ui.theme.HomeSurface
import com.example.loglife.ui.theme.JetBrainsMonoFamily
import com.example.loglife.ui.theme.SheetDivider
import com.example.loglife.util.formatClock
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val MoneyInColor = Color(0xFF2E9E6B)
private val MoneyOutColor = Color(0xFFC25050)
private const val MASKED_AMOUNT = "••••"
private const val MAX_RECENT_ENTRIES = 5

private val EntryDateFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())

/**
 * Ultra-compact monthly money ticker strip on the Home screen.
 *
 * Collapsed: single slim row showing Month · +In · -Out, plus a privacy eye
 * toggle and expand chevron.
 * Expanded: Net total, secondary currencies (if any), quick "+ Money In" /
 * "+ Money Out" cash buttons, and this month's recent transactions.
 */
@Composable
internal fun MonthMoneyStrip(
    summary: MonthMoneySummary,
    onQuickLog: (MoneyDirection) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var masked by rememberSaveable { mutableStateOf(false) }
    val primary = summary.primary

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(HomeSurface)
    ) {
        // Slim ticker header row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 44.dp)
                .clickable(role = Role.Button) { expanded = !expanded }
                .padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = summary.monthLabel.uppercase(Locale.getDefault()),
                style = TextStyle(
                    fontFamily = JetBrainsMonoFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 11.sp,
                    letterSpacing = 0.8.sp,
                    color = HomeInkSecondary,
                ),
            )
            Spacer(Modifier.width(10.dp))

            if (primary == null) {
                Text(
                    text = "No money logged yet",
                    style = TextStyle(
                        fontFamily = FigtreeFamily,
                        fontSize = 13.sp,
                        color = HomeInkSecondary,
                    ),
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            } else {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    TickerAmount(
                        dotColor = MoneyInColor,
                        text = if (masked) MASKED_AMOUNT else "+${formatMoneyAmount(primary.currency, primary.incoming)}",
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    TickerAmount(
                        dotColor = MoneyOutColor,
                        text = if (masked) MASKED_AMOUNT else "-${formatMoneyAmount(primary.currency, primary.outgoing)}",
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
            }

            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button) { masked = !masked }
                    .semantics {
                        contentDescription = if (masked) "Show amounts" else "Hide amounts"
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (masked) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                    contentDescription = null,
                    tint = HomeInkSecondary,
                    modifier = Modifier.size(16.dp),
                )
            }
            Icon(
                imageVector = if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                contentDescription = if (expanded) "Collapse money summary" else "Expand money summary",
                tint = HomeInkSecondary,
                modifier = Modifier.size(18.dp),
            )
        }

        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            Column(Modifier.fillMaxWidth()) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(SheetDivider)
                )

                // Net row + secondary currencies
                if (primary != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Net (${summary.monthLabel})",
                            style = TextStyle(
                                fontFamily = FigtreeFamily,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = HomeInkSecondary,
                            ),
                            modifier = Modifier.weight(1f),
                        )
                        val netColor = when {
                            masked -> HomeInkSecondary
                            primary.net >= 0.0 -> MoneyInColor
                            else -> MoneyOutColor
                        }
                        Text(
                            text = if (masked) MASKED_AMOUNT else formatSignedMoney(primary.currency, primary.net),
                            style = TextStyle(
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = netColor,
                            ),
                        )
                    }

                    summary.totals.drop(1).forEach { extra ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 14.dp, end = 14.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = extra.currency,
                                style = TextStyle(
                                    fontFamily = JetBrainsMonoFamily,
                                    fontSize = 11.sp,
                                    color = HomeInkMuted,
                                ),
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = if (masked) {
                                    "$MASKED_AMOUNT · $MASKED_AMOUNT"
                                } else {
                                    "+${formatMoneyAmount(extra.currency, extra.incoming)} · -${formatMoneyAmount(extra.currency, extra.outgoing)}"
                                },
                                style = TextStyle(
                                    fontFamily = JetBrainsMonoFamily,
                                    fontSize = 11.sp,
                                    color = HomeInkSecondary,
                                ),
                            )
                        }
                    }
                }

                // Quick manual cash buttons
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, top = if (primary == null) 10.dp else 2.dp, bottom = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    QuickCashPill(
                        label = "Money In",
                        dotColor = MoneyInColor,
                        onClick = { onQuickLog(MoneyDirection.INCOMING) },
                        modifier = Modifier.weight(1f),
                    )
                    QuickCashPill(
                        label = "Money Out",
                        dotColor = MoneyOutColor,
                        onClick = { onQuickLog(MoneyDirection.OUTGOING) },
                        modifier = Modifier.weight(1f),
                    )
                }

                // Recent transactions this month
                if (summary.entries.isNotEmpty()) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(SheetDivider)
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val shown = summary.entries.take(MAX_RECENT_ENTRIES)
                        shown.forEach { entry ->
                            MoneyEntryRow(entry = entry, masked = masked)
                        }
                        if (summary.entries.size > MAX_RECENT_ENTRIES) {
                            Text(
                                text = "Showing $MAX_RECENT_ENTRIES of ${summary.entries.size} this month",
                                style = TextStyle(
                                    fontFamily = FigtreeFamily,
                                    fontSize = 11.sp,
                                    color = HomeInkMuted,
                                ),
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TickerAmount(dotColor: Color, text: String, modifier: Modifier = Modifier) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(dotColor)
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = text,
            style = TextStyle(
                fontFamily = JetBrainsMonoFamily,
                fontWeight = FontWeight.Medium,
                fontSize = 12.sp,
                color = HomeInk,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun QuickCashPill(
    label: String,
    dotColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .heightIn(min = 36.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(HomeBackground)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = Icons.Filled.Add,
            contentDescription = null,
            tint = dotColor,
            modifier = Modifier.size(14.dp),
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text = label,
            style = TextStyle(
                fontFamily = FigtreeFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 12.sp,
                color = HomeInk,
            ),
            maxLines = 1,
        )
    }
}

@Composable
private fun MoneyEntryRow(entry: MoneyEntry, masked: Boolean) {
    val isIn = entry.direction == MoneyDirection.INCOMING
    val dotColor = if (isIn) MoneyInColor else MoneyOutColor
    val zone = ZoneId.systemDefault()
    val localDate = Instant.ofEpochMilli(entry.timestamp).atZone(zone).toLocalDate()
    val whenText = "${localDate.format(EntryDateFormatter)} · ${formatClock(entry.timestamp)}"

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(dotColor)
        )
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = entry.label,
                style = TextStyle(
                    fontFamily = FigtreeFamily,
                    fontWeight = FontWeight.Medium,
                    fontSize = 13.sp,
                    color = HomeInk,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = whenText,
                style = TextStyle(
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 11.sp,
                    color = HomeInkMuted,
                ),
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(
            text = if (masked) MASKED_AMOUNT else "${if (isIn) "+" else "-"}${entry.amountDisplay}",
            style = TextStyle(
                fontFamily = JetBrainsMonoFamily,
                fontWeight = FontWeight.Medium,
                fontSize = 12.sp,
                color = if (masked) HomeInkSecondary else dotColor,
            ),
        )
    }
}

/** Lightweight dialog for quick manual cash / money logging from the Home strip. */
@Composable
internal fun QuickMoneyDialog(
    direction: MoneyDirection,
    defaultCurrency: String = "NPR",
    onDismiss: () -> Unit,
    onSave: (amount: Double, currency: String, memo: String) -> Unit,
) {
    var amountInput by rememberSaveable { mutableStateOf("") }
    var memo by rememberSaveable { mutableStateOf("") }
    val parsedAmount = amountInput.replace(",", "").trim().toDoubleOrNull()
    val valid = parsedAmount != null && parsedAmount > 0.0

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(if (direction == MoneyDirection.INCOMING) "Log Money In" else "Log Money Out")
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = amountInput,
                    onValueChange = { amountInput = it },
                    label = { Text("Amount ($defaultCurrency)") },
                    placeholder = { Text("500") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = memo,
                    onValueChange = { memo = it },
                    label = { Text("Note (optional)") },
                    placeholder = {
                        Text(if (direction == MoneyDirection.INCOMING) "e.g. Cash, Refund" else "e.g. Tea, Groceries")
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = {
                    val v = parsedAmount ?: return@TextButton
                    onSave(v, defaultCurrency, memo)
                },
            ) {
                Text("Log")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
