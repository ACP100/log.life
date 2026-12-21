package com.example.loglife.ui.home

import com.example.loglife.data.dao.EventInstanceWithType
import com.example.loglife.data.model.Note
import com.example.loglife.notifications.MoneyDirection
import com.example.loglife.notifications.MoneyNotificationListenerService
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

data class CurrencyTotal(
    val currency: String,
    val incoming: Double,
    val outgoing: Double,
) {
    val net: Double get() = incoming - outgoing
}

data class MoneyEntry(
    val instanceId: Long,
    val eventTypeId: Long,
    val direction: MoneyDirection,
    val amountDisplay: String,
    val amountValue: Double,
    val currency: String,
    val label: String,
    val timestamp: Long,
)

data class MonthMoneySummary(
    val monthLabel: String = "",
    val totals: List<CurrencyTotal> = emptyList(),
    val entries: List<MoneyEntry> = emptyList(),
) {
    val isEmpty: Boolean get() = entries.isEmpty()
    val primary: CurrencyTotal? get() = totals.firstOrNull()
}

private val SIGNED_PREFIX_AMOUNT = Regex(
    """(?i)(?<![A-Za-z])[+-]?\s*(NPR|NRs\.?|Rs\.?|INR|USD|US\$|EUR|GBP|AUD|CAD|JPY|रू|₹|\$|€|£|¥)\s*([0-9]{1,3}(?:,[0-9]{2,3})*(?:\.[0-9]{1,2})?|[0-9]+(?:\.[0-9]{1,2})?)(?![0-9])"""
)

private val SUFFIX_CURRENCY_AMOUNT = Regex(
    """(?i)(?<![0-9.])[+-]?\s*([0-9]{1,3}(?:,[0-9]{2,3})*(?:\.[0-9]{1,2})?|[0-9]+(?:\.[0-9]{1,2})?)\s*(NPR|NRs\.?|Rs\.?|INR|USD|EUR|GBP|AUD|CAD|JPY)(?![A-Za-z])"""
)

private val BARE_AMOUNT = Regex(
    """(?<![0-9.])[+-]?\s*([0-9]{1,3}(?:,[0-9]{2,3})*(?:\.[0-9]{1,2})?|[0-9]+(?:\.[0-9]{1,2})?)(?![0-9.])"""
)

/** Groups equivalent currency aliases (NPR / Rs. / NRs / रू -> NPR, $ / US$ -> USD, etc.). */
internal fun canonicalCurrency(raw: String): String = when (raw.trim().uppercase(Locale.US)) {
    "NPR", "NRS", "NRS.", "RS", "RS.", "रू" -> "NPR"
    "USD", "US$", "$" -> "USD"
    "INR", "₹" -> "INR"
    "EUR", "€" -> "EUR"
    "GBP", "£" -> "GBP"
    "JPY", "¥" -> "JPY"
    "AUD" -> "AUD"
    "CAD" -> "CAD"
    else -> raw.trim().uppercase(Locale.US)
}

/** Formats a numeric amount with grouping commas and optional decimals (e.g. "NPR 42,500", "$14.99"). */
fun formatMoneyAmount(currency: String, amount: Double): String {
    val value = abs(amount)
    val isWhole = abs(value - value.toLong()) < 0.005
    val pattern = if (isWhole) "#,##0" else "#,##0.00"
    val formatted = DecimalFormat(pattern, DecimalFormatSymbols(Locale.US)).format(value)
    return when (canonicalCurrency(currency)) {
        "USD" -> "$$formatted"
        "EUR" -> "€$formatted"
        "GBP" -> "£$formatted"
        "INR" -> "₹$formatted"
        "JPY" -> "¥$formatted"
        else -> "${canonicalCurrency(currency)} $formatted"
    }
}

fun formatSignedMoney(currency: String, amount: Double, forceSign: Boolean = true): String {
    val body = formatMoneyAmount(currency, amount)
    return when {
        amount > 0.004 -> if (forceSign) "+$body" else body
        amount < -0.004 -> "-$body"
        else -> body
    }
}

private data class ParsedLoggedAmount(val currency: String, val value: Double)

private fun parseAmountFromNote(text: String?, defaultCurrency: String = "NPR"): ParsedLoggedAmount? {
    if (text.isNullOrBlank()) return null
    SIGNED_PREFIX_AMOUNT.find(text)?.let { m ->
        val value = m.groupValues[2].replace(",", "").toDoubleOrNull()
        if (value != null && value > 0.0) {
            return ParsedLoggedAmount(canonicalCurrency(m.groupValues[1]), value)
        }
    }
    SUFFIX_CURRENCY_AMOUNT.find(text)?.let { m ->
        val value = m.groupValues[1].replace(",", "").toDoubleOrNull()
        if (value != null && value > 0.0) {
            return ParsedLoggedAmount(canonicalCurrency(m.groupValues[2]), value)
        }
    }
    BARE_AMOUNT.find(text)?.let { m ->
        val value = m.groupValues[1].replace(",", "").toDoubleOrNull()
        if (value != null && value > 0.0) {
            return ParsedLoggedAmount(defaultCurrency, value)
        }
    }
    return null
}

private fun extractEntryLabel(summaryNote: String?, fallbackName: String): String {
    if (summaryNote.isNullOrBlank()) return fallbackName
    // Auto-logged summaries look like "+NPR 2,500 · Ram Sharma · eSewa".
    // Drop the leading amount segment if present to keep the row concise.
    val parts = summaryNote.split(" · ").map { it.trim() }.filter { it.isNotBlank() }
    if (parts.size >= 2) return parts.drop(1).joinToString(" · ")
    val stripped = summaryNote
        .replace(SIGNED_PREFIX_AMOUNT, "")
        .replace(SUFFIX_CURRENCY_AMOUNT, "")
        .trim(' ', '·', '-', '—', ':', ',')
    return stripped.ifBlank { fallbackName }
}

/**
 * Aggregates this month's "Money In" and "Money Out" logs (both auto-logged
 * from notifications and manually logged with an amount in the note).
 */
fun buildMonthMoneySummary(
    monthLogs: List<EventInstanceWithType>,
    notesByLog: Map<Long, List<Note>>,
    date: LocalDate,
): MonthMoneySummary {
    val monthLabel = date.format(DateTimeFormatter.ofPattern("MMM", Locale.getDefault()))
    val entries = mutableListOf<MoneyEntry>()
    val incomingByCurrency = LinkedHashMap<String, Double>()
    val outgoingByCurrency = LinkedHashMap<String, Double>()

    monthLogs
        .sortedByDescending { it.eventInstance.startTime }
        .forEach { row ->
            val direction = when {
                row.eventType.name.equals(MoneyNotificationListenerService.EVENT_MONEY_IN, ignoreCase = true) ->
                    MoneyDirection.INCOMING
                row.eventType.name.equals(MoneyNotificationListenerService.EVENT_MONEY_OUT, ignoreCase = true) ->
                    MoneyDirection.OUTGOING
                else -> return@forEach
            }
            val firstNote = notesByLog[row.eventInstance.id]?.firstOrNull()?.text
            val sourceText = row.eventInstance.note?.takeIf { it.isNotBlank() } ?: firstNote
            val parsed = parseAmountFromNote(sourceText) ?: parseAmountFromNote(firstNote) ?: return@forEach

            when (direction) {
                MoneyDirection.INCOMING -> {
                    incomingByCurrency[parsed.currency] = (incomingByCurrency[parsed.currency] ?: 0.0) + parsed.value
                }
                MoneyDirection.OUTGOING -> {
                    outgoingByCurrency[parsed.currency] = (outgoingByCurrency[parsed.currency] ?: 0.0) + parsed.value
                }
            }

            entries += MoneyEntry(
                instanceId = row.eventInstance.id,
                eventTypeId = row.eventInstance.eventTypeId,
                direction = direction,
                amountDisplay = formatMoneyAmount(parsed.currency, parsed.value),
                amountValue = parsed.value,
                currency = parsed.currency,
                label = extractEntryLabel(row.eventInstance.note ?: firstNote?.lineSequence()?.firstOrNull(), row.eventType.name),
                timestamp = row.eventInstance.startTime,
            )
        }

    val allCurrencies = (incomingByCurrency.keys + outgoingByCurrency.keys).distinct()
    val totals = allCurrencies
        .map { currency ->
            CurrencyTotal(
                currency = currency,
                incoming = incomingByCurrency[currency] ?: 0.0,
                outgoing = outgoingByCurrency[currency] ?: 0.0,
            )
        }
        .sortedByDescending { it.incoming + it.outgoing }

    return MonthMoneySummary(
        monthLabel = monthLabel,
        totals = totals,
        entries = entries,
    )
}
