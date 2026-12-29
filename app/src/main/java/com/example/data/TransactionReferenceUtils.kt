package com.example.data

import java.security.MessageDigest
import java.util.Locale
import kotlin.random.Random

/**
 * 4-stage lifecycle for user-reported transaction disputes.
 */
enum class DisputeStatus(
    val code: String,
    val displayLabel: String,
    val stepIndex: Int
) {
    LOGGED("LOGGED", "Logged", 0),
    UNDER_REVIEW("UNDER_REVIEW", "Under Review", 1),
    PROCESSED("PROCESSED", "Processed", 2),
    DISPUTE_COMPLETED("DISPUTE_COMPLETED", "Dispute Completed", 3);

    companion object {
        fun fromCode(raw: String?): DisputeStatus {
            return when (raw?.trim()?.uppercase(Locale.US)) {
                "UNDER_REVIEW", "IN_REVIEW", "REVIEWING" -> UNDER_REVIEW
                "PROCESSED", "RESOLVED" -> PROCESSED
                "DISPUTE_COMPLETED", "COMPLETED", "CLOSED" -> DISPUTE_COMPLETED
                else -> LOGGED
            }
        }
    }
}

object TransactionReferenceUtils {
    private val EIGHT_DIGIT_REGEX = Regex("^\\d{8}$")
    private const val MIN_8_DIGIT = 10_000_000L
    private const val SPAN_8_DIGIT = 90_000_000L // 10,000,000 .. 99,999,999

    fun isValidEightDigitReferenceId(value: String?): Boolean {
        return value != null && EIGHT_DIGIT_REGEX.matches(value.trim())
    }

    /**
     * Generates a fresh 8-digit numeric Reference ID ("10000000" .. "99999999"),
     * checking against [existingIds] to avoid collisions.
     */
    fun generateEightDigitReferenceId(
        existingIds: Set<String> = emptySet(),
        random: Random = Random.Default
    ): String {
        repeat(128) {
            val num = MIN_8_DIGIT + random.nextLong(SPAN_8_DIGIT)
            val candidate = num.toString()
            if (candidate !in existingIds) {
                return candidate
            }
        }
        // Fallback linear probe if random space is unusually crowded
        var probe = MIN_8_DIGIT + random.nextLong(SPAN_8_DIGIT)
        repeat(1000) {
            val candidate = probe.toString()
            if (candidate !in existingIds) return candidate
            probe = if (probe >= 99_999_999L) MIN_8_DIGIT else probe + 1
        }
        return (MIN_8_DIGIT + (System.currentTimeMillis() % SPAN_8_DIGIT)).toString()
    }

    /**
     * Deterministically derives an 8-digit numeric Reference ID from a transaction's immutable
     * ledger fields when a legacy record has an empty [InvestmentTransaction.referenceId].
     */
    fun deterministicEightDigitReferenceId(tx: InvestmentTransaction): String {
        if (isValidEightDigitReferenceId(tx.referenceId)) {
            return tx.referenceId.trim()
        }
        val seed = listOf(
            tx.username.trim().lowercase(Locale.US),
            tx.type.trim().uppercase(Locale.US),
            tx.timestamp.toString(),
            String.format(Locale.US, "%.4f", tx.totalAmount),
            tx.planId.trim(),
            tx.paymentTransactionId?.trim().orEmpty(),
            tx.id.toString()
        ).joinToString("|")

        val digest = MessageDigest.getInstance("SHA-256").digest(seed.toByteArray(Charsets.UTF_8))
        var acc = 0L
        for (i in 0 until 8) {
            acc = (acc shl 8) or (digest[i].toLong() and 0xFFL)
        }
        val positive = acc and Long.MAX_VALUE
        val eightDigit = MIN_8_DIGIT + (positive % SPAN_8_DIGIT)
        return eightDigit.toString()
    }

    /**
     * Filters transactions by an admin query matching the 8-digit Reference ID,
     * username, or payment transaction ID.
     */
    fun filterTransactionsForAdminLookup(
        transactions: List<InvestmentTransaction>,
        referenceQuery: String,
        accountOrTypeQuery: String = "",
        selectedTypeFilter: String = "ALL"
    ): List<InvestmentTransaction> {
        val cleanRef = referenceQuery.trim()
        val cleanAccount = accountOrTypeQuery.trim().lowercase(Locale.US)
        val cleanType = selectedTypeFilter.trim().uppercase(Locale.US)

        return transactions.filter { tx ->
            val resolvedRef = deterministicEightDigitReferenceId(tx)
            val matchesRef = if (cleanRef.isEmpty()) {
                true
            } else {
                resolvedRef.contains(cleanRef, ignoreCase = true) ||
                    (tx.paymentTransactionId?.contains(cleanRef, ignoreCase = true) == true)
            }

            val matchesAccount = if (cleanAccount.isEmpty()) {
                true
            } else {
                tx.username.lowercase(Locale.US).contains(cleanAccount) ||
                    tx.planName.lowercase(Locale.US).contains(cleanAccount) ||
                    tx.type.lowercase(Locale.US).contains(cleanAccount) ||
                    (tx.senderName?.lowercase(Locale.US)?.contains(cleanAccount) == true)
            }

            val matchesType = when (cleanType) {
                "", "ALL" -> true
                "DEPOSIT" -> tx.type.equals("DEPOSIT", ignoreCase = true)
                "WITHDRAWAL" -> tx.type.equals("WITHDRAWAL", ignoreCase = true)
                "RETURNS" -> {
                    val t = tx.type.trim().uppercase(Locale.US)
                    t == "ROI_CLAIM" || t == "DAILY_ROI" || t == "ROI" || t == "INVESTMENT_RETURN" || t == "YIELD_PAYOUT" || t.contains("ROI") || t.contains("YIELD")
                }
                "REWARDS" -> {
                    val t = tx.type.trim().uppercase(Locale.US)
                    t.contains("REWARD") || t.contains("BONUS") || t.contains("GIFT") || t.contains("SPIN") || t.contains("REFERRAL") || t == "COMMISSION"
                }
                else -> tx.type.equals(cleanType, ignoreCase = true)
            }

            matchesRef && matchesAccount && matchesType
        }
    }
}

fun InvestmentTransaction.resolvedReferenceId(): String =
    TransactionReferenceUtils.deterministicEightDigitReferenceId(this)
