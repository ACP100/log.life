package com.example.loglife.notifications

import kotlin.math.abs
import kotlin.math.roundToLong

enum class MoneyDirection { INCOMING, OUTGOING }

/**
 * A financial transaction parsed from a banking/wallet app notification or SMS.
 */
data class ParsedMoneyTransaction(
    val direction: MoneyDirection,
    /** Normalized display amount, e.g. "NPR 2,500.00" or "$12.50". */
    val amountDisplay: String,
    /** Parsed numeric value (> 0). */
    val amountValue: Double,
    /** Normalized currency token, e.g. "NPR", "Rs.", "USD", "$". */
    val currency: String,
    /** Short one-line summary stored on EventInstance.note. */
    val summary: String,
    /** Full note text attached as a log Note for detail views and exports. */
    val details: String,
)

/**
 * Pure on-device parser that detects incoming/outgoing money transactions from
 * banking apps, digital wallets (eSewa, Khalti, Fonepay, ConnectIPS, etc.),
 * and SMS/messaging notifications, while filtering out OTPs, promos, failed
 * attempts, and balance-only alerts.
 */
object MoneyNotificationParser {

    // Prefix currency: NPR 1,250.00 | Rs. 500 | NRs 450 | रू 100 | ₹500 | $12.99 | €20 | £15
    private val PREFIX_AMOUNT = Regex(
        """(?i)(?<![A-Za-z])(NPR|NRs\.?|Rs\.?|INR|USD|US\$|EUR|GBP|AUD|CAD|JPY|रू|₹|\$|€|£|¥)\s*([0-9]{1,3}(?:,[0-9]{2,3})*(?:\.[0-9]{1,2})?|[0-9]+(?:\.[0-9]{1,2})?)(?![0-9])"""
    )

    // Suffix currency: 1,250.00 NPR | 500 Rs | 20 USD
    private val SUFFIX_AMOUNT = Regex(
        """(?i)(?<![0-9.])([0-9]{1,3}(?:,[0-9]{2,3})*(?:\.[0-9]{1,2})?|[0-9]+(?:\.[0-9]{1,2})?)\s*(NPR|NRs\.?|Rs\.?|INR|USD|EUR|GBP|AUD|CAD|JPY)(?![A-Za-z])"""
    )

    // Words immediately preceding a balance / limit amount (so we don't log the account balance).
    private val BALANCE_PREFIX = Regex(
        """(?i)(available\s+bal(?:ance)?|avail(?:able)?\s*bal\.?|avbl\.?\s*bal\.?|bal(?:ance)?|a/c\s*bal|closing\s*bal|current\s*bal|remaining\s*bal|min(?:imum)?\s*due|credit\s*limit|limit)\s*[:=\-is]*\s*$"""
    )

    // Strong non-transaction signals to ignore.
    private val IGNORE_PATTERNS = listOf(
        Regex("""(?i)\b(otp|one[\s-]?time\s+password|verification\s+code|security\s+code|login\s+code|auth(?:entication)?\s+code|do\s+not\s+share)\b"""),
        Regex("""(?i)\b(failed|declined|unsuccessful|rejected|insufficient\s+(?:funds|balance)|could\s+not\s+be\s+processed|transaction\s+cancelled)\b"""),
        Regex("""(?i)\b(payment\s+request|has\s+requested|requested\s+(?:you|money)|requesting\s+(?:NPR|Rs|NRs|\$|₹|INR|USD)|bill\s+is\s+due|payment\s+due|due\s+date|due\s+on)\b"""),
        Regex("""(?i)\b(win\s+up\s+to|get\s+up\s+to|cashback\s+offer|promo\s+code|pre[\s-]?approved|loan\s+offer|apply\s+now|flat\s+\d+%\s+off|discount\s+up\s+to)\b"""),
    )

    // Phrases that unambiguously indicate incoming money (checked before generic outgoing words like "payment" or "transfer").
    private val STRONG_INCOMING = Regex(
        """(?i)\b(credited|received|deposited|deposit\s+of|refunded|refund\s+of|cashback\s+(?:of|credited|received)|salary\s+credited|loaded\s+(?:into|to|with)|added\s+to\s+your|money\s+received|payment\s+received|transfer\s+received|fund\s+received|incoming\s+transfer|cr\.)\b"""
    )

    private val STRONG_OUTGOING = Regex(
        """(?i)\b(debited|spent|paid|payment\s+(?:of|to|for|at|successful|made|done)|sent\s+(?:to|NPR|Rs|NRs|INR|USD|EUR|GBP|\$|₹|€|£)|transferred|transfer\s+(?:of|to|successful)|withdrawn|withdrawal|purchased|purchase\s+(?:of|at)|deducted|charged|bill\s+payment|top[\s-]?up|qr\s+payment|pos\s+purchase|dr\.)\b"""
    )

    private val COUNTERPARTY = Regex(
        """(?i)\b(?:to|from|at|by)\s+([A-Za-z0-9][A-Za-z0-9 .&'_-]{1,36}?)(?=\s*(?:on\b|at\b|via\b|ref\b|txn\b|for\b|with\b|a/c\b|ac\b|avail|bal|your\b|[.,;!\n]|$))"""
    )

    private const val MAX_DETAIL_CHARS = 320

    fun parse(appName: String?, title: String?, body: String?): ParsedMoneyTransaction? {
        val cleanTitle = title?.trim().orEmpty()
        val cleanBody = body?.trim().orEmpty()
        val combined = listOf(cleanTitle, cleanBody).filter { it.isNotBlank() }.joinToString(" — ")
        if (combined.isBlank()) return null

        if (IGNORE_PATTERNS.any { it.containsMatchIn(combined) }) return null

        val inMatches = STRONG_INCOMING.findAll(combined).toList()
        val outMatches = STRONG_OUTGOING.findAll(combined).toList()
        if (inMatches.isEmpty() && outMatches.isEmpty()) return null

        val direction = resolveDirection(combined, inMatches, outMatches) ?: return null
        val anchorIndex = when (direction) {
            MoneyDirection.INCOMING -> inMatches.first().range.first
            MoneyDirection.OUTGOING -> outMatches.first().range.first
        }

        val amount = findBestAmount(combined, anchorIndex) ?: return null
        val sign = if (direction == MoneyDirection.INCOMING) "+" else "-"
        val source = pickSourceLabel(appName, cleanTitle)
        val counterparty = extractCounterparty(combined)

        val summaryParts = buildList {
            add("$sign${amount.display}")
            if (!counterparty.isNullOrBlank()) add(counterparty)
            if (!source.isNullOrBlank() && !source.equals(counterparty, ignoreCase = true)) add(source)
        }
        val summary = summaryParts.joinToString(" · ")

        val snippet = combined.replace(Regex("\\s+"), " ").take(MAX_DETAIL_CHARS)
        val details = buildString {
            append(summary)
            if (snippet.isNotBlank()) {
                append('\n')
                append(snippet)
            }
        }

        return ParsedMoneyTransaction(
            direction = direction,
            amountDisplay = amount.display,
            amountValue = amount.value,
            currency = amount.currency,
            summary = summary,
            details = details,
        )
    }

    private fun resolveDirection(
        text: String,
        inMatches: List<MatchResult>,
        outMatches: List<MatchResult>,
    ): MoneyDirection? {
        if (inMatches.isNotEmpty() && outMatches.isEmpty()) return MoneyDirection.INCOMING
        if (outMatches.isNotEmpty() && inMatches.isEmpty()) return MoneyDirection.OUTGOING

        // Both appeared (e.g. "Payment received from..." or "Fund transfer received").
        // Check explicit incoming compound phrases first.
        val lower = text.lowercase()
        if (
            "payment received" in lower ||
            "transfer received" in lower ||
            "fund received" in lower ||
            "money received" in lower ||
            "credited" in lower && "debited" !in lower
        ) {
            return MoneyDirection.INCOMING
        }
        if ("debited" in lower && "credited" !in lower) return MoneyDirection.OUTGOING

        // Otherwise pick whichever strong keyword appears first.
        return if (inMatches.first().range.first <= outMatches.first().range.first) {
            MoneyDirection.INCOMING
        } else {
            MoneyDirection.OUTGOING
        }
    }

    private data class AmountMatch(
        val currency: String,
        val display: String,
        val value: Double,
        val range: IntRange,
    )

    private fun findBestAmount(text: String, anchorIndex: Int): AmountMatch? {
        val candidates = mutableListOf<AmountMatch>()

        PREFIX_AMOUNT.findAll(text).forEach { m ->
            val rawCurrency = m.groupValues[1]
            val rawNumber = m.groupValues[2]
            val value = rawNumber.replace(",", "").toDoubleOrNull() ?: return@forEach
            if (value <= 0.0) return@forEach
            val currency = normalizeCurrency(rawCurrency)
            val display = formatAmount(currency, rawNumber)
            candidates += AmountMatch(currency, display, value, m.range)
        }

        SUFFIX_AMOUNT.findAll(text).forEach { m ->
            // Avoid double-counting an overlap with a prefix match.
            if (candidates.any { it.range.first <= m.range.last && m.range.first <= it.range.last }) return@forEach
            val rawNumber = m.groupValues[1]
            val rawCurrency = m.groupValues[2]
            val value = rawNumber.replace(",", "").toDoubleOrNull() ?: return@forEach
            if (value <= 0.0) return@forEach
            val currency = normalizeCurrency(rawCurrency)
            val display = formatAmount(currency, rawNumber)
            candidates += AmountMatch(currency, display, value, m.range)
        }

        if (candidates.isEmpty()) return null

        // Filter out amounts immediately preceded by balance/limit labels.
        val nonBalance = candidates.filterNot { cand ->
            val prefix = text.substring(0, cand.range.first)
            BALANCE_PREFIX.containsMatchIn(prefix)
        }
        val pool = nonBalance.ifEmpty { return null }

        // Prefer the amount closest to the transaction verb.
        return pool.minByOrNull { abs(it.range.first - anchorIndex) }
    }

    private fun normalizeCurrency(raw: String): String = when (raw.uppercase()) {
        "NPR" -> "NPR"
        "NRS", "NRS." -> "NRs."
        "RS", "RS." -> "Rs."
        "INR" -> "INR"
        "USD" -> "USD"
        "US$" -> "US$"
        "EUR" -> "EUR"
        "GBP" -> "GBP"
        "AUD" -> "AUD"
        "CAD" -> "CAD"
        "JPY" -> "JPY"
        else -> raw
    }

    private fun formatAmount(currency: String, rawNumber: String): String = when (currency) {
        "$", "US$", "€", "£", "¥", "₹" -> "$currency$rawNumber"
        else -> "$currency $rawNumber"
    }

    private fun pickSourceLabel(appName: String?, title: String): String? {
        val app = appName?.trim().orEmpty()
        // For SMS/messaging apps, the notification title is usually the bank sender ID (e.g. "NABIL_ALERT").
        val isMessagingApp = app.equals("Messages", ignoreCase = true) ||
            app.equals("Messaging", ignoreCase = true) ||
            app.equals("SMS", ignoreCase = true) ||
            app.equals("WhatsApp", ignoreCase = true) ||
            app.equals("Viber", ignoreCase = true)
        if (isMessagingApp && title.isNotBlank() && title.length <= 32) return title
        return app.ifBlank { title.takeIf { it.isNotBlank() && it.length <= 32 } }
    }

    private val CURRENCY_START = Regex("""(?i)^(NPR|NRs\.?|Rs\.?|INR|USD|US\$|EUR|GBP|AUD|CAD|JPY|रू|₹|\$|€|£|¥)\b""")

    private fun extractCounterparty(text: String): String? {
        for (m in COUNTERPARTY.findAll(text)) {
            val candidate = m.groupValues[1].trim().trimEnd('.', ',', ';', ':')
            val lower = candidate.lowercase()
            // Skip currency amounts and generic account phrases rather than real merchant/person names.
            if (
                candidate.length < 2 ||
                CURRENCY_START.containsMatchIn(candidate) ||
                lower.startsWith("your ") ||
                lower.startsWith("a/c") ||
                lower.startsWith("ac ") ||
                lower.startsWith("account") ||
                lower.startsWith("wallet") ||
                lower.startsWith("bank") ||
                lower.all { it.isDigit() || it == 'x' || it == '*' || it == '-' }
            ) {
                continue
            }
            return candidate
        }
        return null
    }
}

/**
 * Prevents duplicate logs when a bank app updates a notification or both a
 * banking app and an SMS alert report the same transaction within [windowMillis].
 */
class MoneyDeduplicator(private val windowMillis: Long = DEFAULT_WINDOW_MILLIS) {

    private data class Key(val direction: MoneyDirection, val amountCents: Long)

    private val recent = LinkedHashMap<Key, Long>()

    @Synchronized
    fun shouldLog(direction: MoneyDirection, amountValue: Double, nowMillis: Long): Boolean {
        val cutoff = nowMillis - windowMillis
        val iter = recent.entries.iterator()
        while (iter.hasNext()) {
            if (iter.next().value < cutoff) iter.remove()
        }
        val key = Key(direction, (amountValue * 100.0).roundToLong())
        val prev = recent[key]
        if (prev != null && nowMillis - prev <= windowMillis) return false
        recent[key] = nowMillis
        return true
    }

    companion object {
        const val DEFAULT_WINDOW_MILLIS = 120_000L
    }
}
