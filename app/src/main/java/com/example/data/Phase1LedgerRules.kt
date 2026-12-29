package com.example.data

import java.util.Locale
import kotlin.math.abs

/**
 * Pure Kotlin domain rules for Phase 1:
 * - Syncron Checkout pending deposit tracking & 24-hour auto-expiry
 * - Polite transaction status labels (never using "Abandoned")
 * - Atomic self-cancel validation & refund calculation
 * - Transaction History search + status filtering
 * - Cloud-synced Maintenance Mode state & preference keys
 */
object Phase1LedgerRules {
    const val SYNCRON_DEPOSIT_METHOD = "SYNCRON"
    const val SYNCRON_PENDING_EXPIRY_MS = 24L * 60L * 60L * 1000L // 24 hours

    const val STATUS_PENDING = "PENDING"
    const val STATUS_APPROVED = "APPROVED"
    const val STATUS_REJECTED = "REJECTED"
    const val STATUS_EXPIRED = "EXPIRED"
    const val STATUS_CANCELLED = "CANCELLED"

    const val SYNCRON_PENDING_PLAN_ID = "SYNCRON_PENDING"
    const val SYNCRON_EXPIRED_PLAN_ID = "SYNCRON_EXPIRED"
    const val SYNCRON_CREDITED_PLAN_ID = "SYNCRON_CREDITED"

    const val PREF_MAINTENANCE_ENABLED = "maintenance_mode_enabled"
    const val PREF_MAINTENANCE_MESSAGE = "maintenance_mode_message"
    const val PREF_MAINTENANCE_ETA = "maintenance_mode_eta"

    const val DEFAULT_MAINTENANCE_MESSAGE =
        "Zelox is currently undergoing scheduled system maintenance to improve speed and security. Your funds and active plans remain completely safe. Please check back shortly."

    /**
     * Returns true when a Syncron deposit row has remained PENDING for at least 24 hours.
     * Exact boundary (nowMs - tx.timestamp >= 24h) transitions to EXPIRED.
     */
    fun isSyncronPendingExpired(
        tx: InvestmentTransaction,
        nowMs: Long
    ): Boolean {
        val isSyncronDeposit = tx.type.trim().equals("DEPOSIT", ignoreCase = true) &&
            tx.depositMethod.equals(SYNCRON_DEPOSIT_METHOD, ignoreCase = true)
        if (!isSyncronDeposit) return false
        if (!tx.status.trim().equals(STATUS_PENDING, ignoreCase = true)) return false
        if (tx.timestamp <= 0L) return false
        return (nowMs - tx.timestamp) >= SYNCRON_PENDING_EXPIRY_MS
    }

    /**
     * Human-friendly polite status wording used across History, Receipts, and Admin.
     * Never displays "Abandoned".
     */
    fun formatTransactionStatusLabel(status: String): String {
        return when (status.trim().uppercase(Locale.US)) {
            STATUS_PENDING -> "Pending"
            STATUS_APPROVED -> "Approved"
            STATUS_REJECTED -> "Rejected"
            STATUS_EXPIRED -> "Expired — Not Completed"
            STATUS_CANCELLED -> "Cancelled"
            else -> "Completed"
        }
    }

    /**
     * Compact uppercase badge wording for transaction ledger cards.
     */
    fun formatTransactionStatusBadge(status: String): String {
        return when (status.trim().uppercase(Locale.US)) {
            STATUS_PENDING -> "PENDING"
            STATUS_APPROVED -> "COMPLETED"
            STATUS_REJECTED -> "REJECTED"
            STATUS_EXPIRED -> "EXPIRED • NOT COMPLETED"
            STATUS_CANCELLED -> "CANCELLED"
            else -> "COMPLETED"
        }
    }

    /**
     * Determines whether a user may self-cancel a transaction request.
     * Blocks cancellation of payouts already dispatched to the gateway ("GATEWAY_PROCESSING")
     * or any non-PENDING row to prevent double refunds and race conditions.
     */
    fun canUserCancelPendingTransaction(tx: InvestmentTransaction): Boolean {
        if (!tx.status.trim().equals(STATUS_PENDING, ignoreCase = true)) return false
        val type = tx.type.trim().uppercase(Locale.US)
        if (type != "DEPOSIT" && type != "WITHDRAWAL") return false
        if (type == "WITHDRAWAL" && tx.planId.trim().equals("GATEWAY_PROCESSING", ignoreCase = true)) {
            return false
        }
        return true
    }

    /**
     * Pure race-condition guard for self-cancellation.
     * Returns Result.success(refundAmountUsd) or Result.failure with an actionable message.
     */
    fun evaluateCancellationDecision(
        tx: InvestmentTransaction,
        requestingUsername: String
    ): Result<Double> {
        val cleanOwner = tx.username.trim().lowercase(Locale.US)
        val cleanRequester = requestingUsername.trim().lowercase(Locale.US)
        if (cleanRequester.isBlank() || cleanOwner != cleanRequester) {
            return Result.failure(Exception("You can only cancel your own transactions."))
        }
        val normalizedStatus = tx.status.trim().uppercase(Locale.US)
        if (normalizedStatus != STATUS_PENDING) {
            return Result.failure(
                Exception("Cannot cancel — transaction is already ${formatTransactionStatusLabel(normalizedStatus)}.")
            )
        }
        val type = tx.type.trim().uppercase(Locale.US)
        if (type != "DEPOSIT" && type != "WITHDRAWAL") {
            return Result.failure(Exception("Only pending deposits and withdrawals can be cancelled."))
        }
        if (type == "WITHDRAWAL" && tx.planId.trim().equals("GATEWAY_PROCESSING", ignoreCase = true)) {
            return Result.failure(
                Exception("This withdrawal is already being processed by the payment gateway and cannot be cancelled.")
            )
        }
        val refundUsd = if (type == "WITHDRAWAL") abs(tx.totalAmount) else 0.0
        return Result.success(refundUsd)
    }

    /**
     * Returns true when a Syncron checkout deposit can transition from its current status
     * into APPROVED upon server confirmation (supports late completion of EXPIRED rows too).
     */
    fun canSyncronConfirmCreditFromStatus(status: String): Boolean {
        val normalized = status.trim().uppercase(Locale.US)
        return normalized == STATUS_PENDING ||
            normalized == STATUS_EXPIRED ||
            normalized == STATUS_CANCELLED
    }

    /**
     * Filters transactions by status chip and case-insensitive search query.
     * Matches reference ID, external payment ID, type, plan name/note, method, bank, and amount.
     */
    fun filterTransactionsBySearchAndStatus(
        transactions: List<InvestmentTransaction>,
        statusFilter: TransactionStatusFilter,
        query: String
    ): List<InvestmentTransaction> {
        val trimmedQuery = query.trim().lowercase(Locale.US)
        return transactions.filter { tx ->
            val matchesStatus = when (statusFilter) {
                TransactionStatusFilter.ALL -> true
                TransactionStatusFilter.PENDING ->
                    tx.status.trim().equals(STATUS_PENDING, ignoreCase = true)
                TransactionStatusFilter.APPROVED ->
                    tx.status.trim().equals(STATUS_APPROVED, ignoreCase = true)
                TransactionStatusFilter.EXPIRED ->
                    tx.status.trim().equals(STATUS_EXPIRED, ignoreCase = true)
                TransactionStatusFilter.CANCELLED ->
                    tx.status.trim().equals(STATUS_CANCELLED, ignoreCase = true)
                TransactionStatusFilter.REJECTED ->
                    tx.status.trim().equals(STATUS_REJECTED, ignoreCase = true)
            }
            if (!matchesStatus) return@filter false
            if (trimmedQuery.isBlank()) return@filter true

            val resolvedRef = tx.resolvedReferenceId().lowercase(Locale.US)
            val amountPlain = String.format(Locale.US, "%.2f", abs(tx.totalAmount))
            val amountComma = String.format(Locale.US, "%,.2f", abs(tx.totalAmount))
            val statusLabel = formatTransactionStatusLabel(tx.status).lowercase(Locale.US)
            val searchable = buildString {
                append(resolvedRef).append(' ')
                append(tx.referenceId.lowercase(Locale.US)).append(' ')
                append(tx.paymentTransactionId?.lowercase(Locale.US).orEmpty()).append(' ')
                append(tx.type.lowercase(Locale.US)).append(' ')
                append(tx.planName.lowercase(Locale.US)).append(' ')
                append(tx.depositMethod?.lowercase(Locale.US).orEmpty()).append(' ')
                append(tx.senderBankName?.lowercase(Locale.US).orEmpty()).append(' ')
                append(tx.adminAccountNumber?.lowercase(Locale.US).orEmpty()).append(' ')
                append(tx.status.lowercase(Locale.US)).append(' ')
                append(statusLabel).append(' ')
                append(amountPlain).append(' ')
                append(amountComma)
            }
            searchable.contains(trimmedQuery)
        }
    }
}

enum class TransactionStatusFilter(
    val label: String,
    val testTag: String
) {
    ALL("All", "tx_status_chip_all"),
    PENDING("Pending", "tx_status_chip_pending"),
    APPROVED("Approved", "tx_status_chip_approved"),
    EXPIRED("Expired", "tx_status_chip_expired"),
    CANCELLED("Cancelled", "tx_status_chip_cancelled"),
    REJECTED("Rejected", "tx_status_chip_rejected")
}

data class MaintenanceModeState(
    val enabled: Boolean = false,
    val message: String = Phase1LedgerRules.DEFAULT_MAINTENANCE_MESSAGE,
    val eta: String = ""
) {
    fun normalizedMessage(): String =
        message.trim().ifBlank { Phase1LedgerRules.DEFAULT_MAINTENANCE_MESSAGE }

    fun normalizedEta(): String = eta.trim()
}
