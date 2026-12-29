package com.example

import com.example.data.InvestmentTransaction
import com.example.data.MaintenanceModeState
import com.example.data.Phase1LedgerRules
import com.example.data.TransactionStatusFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase1SafetyAndSyncronTest {

    private val baseTime = 1_700_000_000_000L
    private val oneSecond = 1_000L
    private val twentyFourHours = 24L * 60L * 60L * 1000L

    private fun sampleSyncronDeposit(
        status: String = Phase1LedgerRules.STATUS_PENDING,
        timestamp: Long = baseTime,
        ref: String = "SYN-REF-1001"
    ) = InvestmentTransaction(
        id = 1,
        username = "alice",
        planId = Phase1LedgerRules.SYNCRON_PENDING_PLAN_ID,
        planName = "Syncron Checkout Deposit • Ref: $ref",
        type = "DEPOSIT",
        totalAmount = 50.0,
        timestamp = timestamp,
        status = status,
        paymentTransactionId = ref,
        depositMethod = Phase1LedgerRules.SYNCRON_DEPOSIT_METHOD,
        referenceId = "12345678"
    )

    @Test
    fun syncronPendingDeposit_staysPendingBefore24Hours_expiresAt24Hours() {
        val pendingTx = sampleSyncronDeposit()

        assertFalse(
            Phase1LedgerRules.isSyncronPendingExpired(
                pendingTx,
                nowMs = baseTime + twentyFourHours - oneSecond
            )
        )
        assertTrue(
            Phase1LedgerRules.isSyncronPendingExpired(
                pendingTx,
                nowMs = baseTime + twentyFourHours
            )
        )
        assertTrue(
            Phase1LedgerRules.isSyncronPendingExpired(
                pendingTx,
                nowMs = baseTime + twentyFourHours + 60_000L
            )
        )
    }

    @Test
    fun syncronExpiryRule_ignoresNonSyncronAndTerminalStatuses() {
        val manualBankDeposit = sampleSyncronDeposit().copy(depositMethod = "BANK")
        val approvedSyncron = sampleSyncronDeposit(status = Phase1LedgerRules.STATUS_APPROVED)
        val cancelledSyncron = sampleSyncronDeposit(status = Phase1LedgerRules.STATUS_CANCELLED)
        val rejectedSyncron = sampleSyncronDeposit(status = Phase1LedgerRules.STATUS_REJECTED)
        val expiredSyncron = sampleSyncronDeposit(status = Phase1LedgerRules.STATUS_EXPIRED)

        val after25h = baseTime + twentyFourHours + 3_600_000L
        assertFalse(Phase1LedgerRules.isSyncronPendingExpired(manualBankDeposit, after25h))
        assertFalse(Phase1LedgerRules.isSyncronPendingExpired(approvedSyncron, after25h))
        assertFalse(Phase1LedgerRules.isSyncronPendingExpired(cancelledSyncron, after25h))
        assertFalse(Phase1LedgerRules.isSyncronPendingExpired(rejectedSyncron, after25h))
        assertFalse(Phase1LedgerRules.isSyncronPendingExpired(expiredSyncron, after25h))
    }

    @Test
    fun politeStatusLabels_neverUseAbandonedWord() {
        val expiredLabel = Phase1LedgerRules.formatTransactionStatusLabel(Phase1LedgerRules.STATUS_EXPIRED)
        val expiredBadge = Phase1LedgerRules.formatTransactionStatusBadge(Phase1LedgerRules.STATUS_EXPIRED)

        assertEquals("Expired — Not Completed", expiredLabel)
        assertEquals("EXPIRED • NOT COMPLETED", expiredBadge)
        assertFalse(expiredLabel.contains("abandon", ignoreCase = true))
        assertFalse(expiredBadge.contains("abandon", ignoreCase = true))
        assertEquals("Cancelled", Phase1LedgerRules.formatTransactionStatusLabel(Phase1LedgerRules.STATUS_CANCELLED))
        assertEquals("Pending", Phase1LedgerRules.formatTransactionStatusLabel(Phase1LedgerRules.STATUS_PENDING))
        assertEquals("Approved", Phase1LedgerRules.formatTransactionStatusLabel(Phase1LedgerRules.STATUS_APPROVED))
        assertEquals("Rejected", Phase1LedgerRules.formatTransactionStatusLabel(Phase1LedgerRules.STATUS_REJECTED))
    }

    @Test
    fun cancellationGuard_refundsOnlyOwnerPendingWithdrawals_andPreventsDoubleCancel() {
        val pendingWithdrawal = InvestmentTransaction(
            id = 10,
            username = "alice",
            planId = "",
            planName = "Bank Withdrawal",
            type = "WITHDRAWAL",
            totalAmount = 75.50,
            status = Phase1LedgerRules.STATUS_PENDING,
            depositMethod = "BANK",
            referenceId = "87654321"
        )
        val pendingDeposit = sampleSyncronDeposit()
        val processingWithdrawal = pendingWithdrawal.copy(planId = "GATEWAY_PROCESSING")
        val approvedWithdrawal = pendingWithdrawal.copy(status = Phase1LedgerRules.STATUS_APPROVED)
        val alreadyCancelled = pendingWithdrawal.copy(status = Phase1LedgerRules.STATUS_CANCELLED)

        val wthDecision = Phase1LedgerRules.evaluateCancellationDecision(pendingWithdrawal, "ALICE")
        assertTrue(wthDecision.isSuccess)
        assertEquals(75.50, wthDecision.getOrThrow(), 0.0001)

        val depDecision = Phase1LedgerRules.evaluateCancellationDecision(pendingDeposit, "alice")
        assertTrue(depDecision.isSuccess)
        assertEquals(0.0, depDecision.getOrThrow(), 0.0001)

        assertTrue(Phase1LedgerRules.evaluateCancellationDecision(pendingWithdrawal, "bob").isFailure)
        assertTrue(Phase1LedgerRules.evaluateCancellationDecision(processingWithdrawal, "alice").isFailure)
        assertTrue(Phase1LedgerRules.evaluateCancellationDecision(approvedWithdrawal, "alice").isFailure)
        assertTrue(Phase1LedgerRules.evaluateCancellationDecision(alreadyCancelled, "alice").isFailure)

        assertTrue(Phase1LedgerRules.canUserCancelPendingTransaction(pendingWithdrawal))
        assertTrue(Phase1LedgerRules.canUserCancelPendingTransaction(pendingDeposit))
        assertFalse(Phase1LedgerRules.canUserCancelPendingTransaction(processingWithdrawal))
        assertFalse(Phase1LedgerRules.canUserCancelPendingTransaction(alreadyCancelled))
    }

    @Test
    fun syncronLateCreditGuard_allowsPendingExpiredAndCancelled() {
        assertTrue(Phase1LedgerRules.canSyncronConfirmCreditFromStatus(Phase1LedgerRules.STATUS_PENDING))
        assertTrue(Phase1LedgerRules.canSyncronConfirmCreditFromStatus(Phase1LedgerRules.STATUS_EXPIRED))
        assertTrue(Phase1LedgerRules.canSyncronConfirmCreditFromStatus(Phase1LedgerRules.STATUS_CANCELLED))
        assertFalse(Phase1LedgerRules.canSyncronConfirmCreditFromStatus(Phase1LedgerRules.STATUS_APPROVED))
    }

    @Test
    fun historySearchAndStatusFilters_matchExpectedRows() {
        val txs = listOf(
            sampleSyncronDeposit(status = Phase1LedgerRules.STATUS_PENDING, ref = "SYN-111"),
            sampleSyncronDeposit(status = Phase1LedgerRules.STATUS_EXPIRED, ref = "SYN-222").copy(
                id = 2,
                referenceId = "22334455",
                totalAmount = 120.0
            ),
            InvestmentTransaction(
                id = 3,
                username = "alice",
                planName = "GTBank Payout",
                type = "WITHDRAWAL",
                totalAmount = 40.0,
                status = Phase1LedgerRules.STATUS_CANCELLED,
                senderBankName = "GTBank",
                referenceId = "33445566"
            ),
            InvestmentTransaction(
                id = 4,
                username = "alice",
                planName = "USDT Deposit",
                type = "DEPOSIT",
                totalAmount = 250.0,
                status = Phase1LedgerRules.STATUS_APPROVED,
                depositMethod = "CRYPTO",
                referenceId = "44556677"
            ),
            InvestmentTransaction(
                id = 5,
                username = "alice",
                planName = "Declined Transfer",
                type = "DEPOSIT",
                totalAmount = 15.0,
                status = Phase1LedgerRules.STATUS_REJECTED,
                referenceId = "55667788"
            )
        )

        assertEquals(5, Phase1LedgerRules.filterTransactionsBySearchAndStatus(txs, TransactionStatusFilter.ALL, "").size)
        assertEquals(1, Phase1LedgerRules.filterTransactionsBySearchAndStatus(txs, TransactionStatusFilter.PENDING, "").size)
        assertEquals(1, Phase1LedgerRules.filterTransactionsBySearchAndStatus(txs, TransactionStatusFilter.APPROVED, "").size)
        assertEquals(1, Phase1LedgerRules.filterTransactionsBySearchAndStatus(txs, TransactionStatusFilter.EXPIRED, "").size)
        assertEquals(1, Phase1LedgerRules.filterTransactionsBySearchAndStatus(txs, TransactionStatusFilter.CANCELLED, "").size)
        assertEquals(1, Phase1LedgerRules.filterTransactionsBySearchAndStatus(txs, TransactionStatusFilter.REJECTED, "").size)

        // Search by Syncron external ref, 8-digit ref, bank name, amount, and polite status label
        assertEquals(listOf(1), Phase1LedgerRules.filterTransactionsBySearchAndStatus(txs, TransactionStatusFilter.ALL, "SYN-111").map { it.id })
        assertEquals(listOf(2), Phase1LedgerRules.filterTransactionsBySearchAndStatus(txs, TransactionStatusFilter.ALL, "22334455").map { it.id })
        assertEquals(listOf(3), Phase1LedgerRules.filterTransactionsBySearchAndStatus(txs, TransactionStatusFilter.ALL, "gtbank").map { it.id })
        assertEquals(listOf(4), Phase1LedgerRules.filterTransactionsBySearchAndStatus(txs, TransactionStatusFilter.ALL, "250.00").map { it.id })
        assertEquals(listOf(2), Phase1LedgerRules.filterTransactionsBySearchAndStatus(txs, TransactionStatusFilter.ALL, "not completed").map { it.id })
    }

    @Test
    fun maintenanceModeState_normalizesBlankMessageAndEta() {
        val defaults = MaintenanceModeState(enabled = true, message = "   ", eta = "  4:30 PM WAT  ")
        assertEquals(Phase1LedgerRules.DEFAULT_MAINTENANCE_MESSAGE, defaults.normalizedMessage())
        assertEquals("4:30 PM WAT", defaults.normalizedEta())
    }
}
