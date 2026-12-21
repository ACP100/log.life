package com.example.loglife.notifications

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class MoneyNotificationParserTest {

    @Test
    fun `parses Nepali bank debit SMS and ignores available balance`() {
        val tx = MoneyNotificationParser.parse(
            appName = "Messages",
            title = "NABIL_ALERT",
            body = "Dear Customer, your A/C XXXX1234 has been debited by NPR 1,450.00 at Bhatbhateni on 21-Dec. Available Bal: NPR 52,300.00."
        )
        assertThat(tx).isNotNull()
        assertThat(tx!!.direction).isEqualTo(MoneyDirection.OUTGOING)
        assertThat(tx.amountDisplay).isEqualTo("NPR 1,450.00")
        assertThat(tx.amountValue).isWithin(0.001).of(1450.0)
        assertThat(tx.summary).contains("-NPR 1,450.00")
        assertThat(tx.summary).contains("Bhatbhateni")
        assertThat(tx.summary).contains("NABIL_ALERT")
    }

    @Test
    fun `parses wallet incoming transfer from eSewa`() {
        val tx = MoneyNotificationParser.parse(
            appName = "eSewa",
            title = "Payment received",
            body = "You have received Rs. 2,500 from Ram Sharma."
        )
        assertThat(tx).isNotNull()
        assertThat(tx!!.direction).isEqualTo(MoneyDirection.INCOMING)
        assertThat(tx.amountDisplay).isEqualTo("Rs. 2,500")
        assertThat(tx.summary).contains("+Rs. 2,500")
        assertThat(tx.summary).contains("Ram Sharma")
        assertThat(tx.summary).contains("eSewa")
    }

    @Test
    fun `parses Khalti QR payment as outgoing`() {
        val tx = MoneyNotificationParser.parse(
            appName = "Khalti",
            title = "QR Payment",
            body = "Paid NPR 320.50 to Himalayan Java Coffee."
        )
        assertThat(tx).isNotNull()
        assertThat(tx!!.direction).isEqualTo(MoneyDirection.OUTGOING)
        assertThat(tx.amountValue).isWithin(0.001).of(320.5)
        assertThat(tx.summary).contains("-NPR 320.50")
    }

    @Test
    fun `parses international currency symbols and suffix currencies`() {
        val usd = MoneyNotificationParser.parse("Chase", "Card charge", "You spent $14.99 at Spotify.")
        assertThat(usd).isNotNull()
        assertThat(usd!!.direction).isEqualTo(MoneyDirection.OUTGOING)
        assertThat(usd.amountDisplay).isEqualTo("$14.99")

        val suffix = MoneyNotificationParser.parse("NIC Asia", "Credit alert", "Your account was credited with 5000 NPR.")
        assertThat(suffix).isNotNull()
        assertThat(suffix!!.direction).isEqualTo(MoneyDirection.INCOMING)
        assertThat(suffix.amountDisplay).isEqualTo("NPR 5000")
    }

    @Test
    fun `ignores OTPs, failed payments, promos, and balance-only messages`() {
        assertThat(
            MoneyNotificationParser.parse("Messages", "NABIL", "Your OTP for NPR 5,000 payment is 482910. Do not share.")
        ).isNull()

        assertThat(
            MoneyNotificationParser.parse("eSewa", "Transaction failed", "Payment of Rs. 500 failed due to insufficient balance.")
        ).isNull()

        assertThat(
            MoneyNotificationParser.parse("Khalti", "Offer", "Win up to Rs. 10,000 cashback offer! Apply now.")
        ).isNull()

        assertThat(
            MoneyNotificationParser.parse("Messages", "BANK", "Your available balance is NPR 24,000.00.")
        ).isNull()

        assertThat(
            MoneyNotificationParser.parse("eSewa", "Payment request", "Sita has requested Rs. 1,000 from you.")
        ).isNull()
    }

    @Test
    fun `deduplicator suppresses duplicate bank and SMS alerts within window`() {
        val dedup = MoneyDeduplicator(windowMillis = 120_000L)
        assertThat(dedup.shouldLog(MoneyDirection.OUTGOING, 450.0, 1_000L)).isTrue()
        // Duplicate SMS alert 15 seconds later
        assertThat(dedup.shouldLog(MoneyDirection.OUTGOING, 450.0, 16_000L)).isFalse()
        // Different direction or different amount still logs
        assertThat(dedup.shouldLog(MoneyDirection.INCOMING, 450.0, 20_000L)).isTrue()
        assertThat(dedup.shouldLog(MoneyDirection.OUTGOING, 500.0, 20_000L)).isTrue()
        // Same transaction after window expires logs again
        assertThat(dedup.shouldLog(MoneyDirection.OUTGOING, 450.0, 130_000L)).isTrue()
    }
}
