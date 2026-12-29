package com.example

import com.example.data.*
import org.junit.Assert.*
import org.junit.Test

/**
 * Unit tests proving that Local Deposits 2 balance credits cannot be reverted or lost
 * when cloud backup polling or Transaction History refresh runs concurrently with gateway approval.
 */
class GatewayBalanceReconciliationTest {

    private fun sampleUser(cashBalance: Double) = User(
        username = "alice",
        passwordHash = "secret_hash",
        fullName = "Alice Trader",
        email = "alice@example.com",
        cashBalance = cashBalance
    )

    private fun gatewayTx(
        paymentId: String,
        amount: Double,
        status: String,
        planId: String = "",
        timestamp: Long = 1_700_000_000_000L
    ) = InvestmentTransaction(
        id = 7,
        username = "alice",
        planId = planId,
        planName = "Local Deposits 2 (Gateway ZLX-9911)",
        type = "DEPOSIT",
        totalAmount = amount,
        timestamp = timestamp,
        status = status,
        paymentTransactionId = paymentId,
        depositMethod = "LOCAL_DEPOSIT_2"
    )

    @Test
    fun staleCloudBackupWithPendingTxDoesNotRevertCreditedBalance() {
        val localCreditedUser = sampleUser(cashBalance = 515.0)
        val localCreditedTx = gatewayTx(
            paymentId = "PAY_101",
            amount = 15.0,
            status = "APPROVED",
            planId = InvestmentRepository.GATEWAY_CREDITED_MARKER
        )

        // Cloud poll downloaded stale snapshot before saveUserBackup completed
        val staleBackup = UserBackup(
            user = sampleUser(cashBalance = 500.0),
            investments = emptyList(),
            transactions = listOf(gatewayTx(paymentId = "PAY_101", amount = 15.0, status = "PENDING")),
            portfolioHistory = emptyList()
        )

        val result = GatewayBackupReconciler.reconcile(
            targetUsername = "alice",
            backup = staleBackup,
            existingUser = localCreditedUser,
            existingTxs = listOf(localCreditedTx)
        )

        assertEquals(515.0, result.userToSave.cashBalance, 0.001)
        val reconciledTx = result.mergedTransactions.single()
        assertEquals("APPROVED", reconciledTx.status)
        assertEquals(InvestmentRepository.GATEWAY_CREDITED_MARKER, reconciledTx.planId)
        assertTrue(result.newlyCreditedFromCloudAmounts.isEmpty())
    }

    @Test
    fun staleCloudBackupWithEmptyTransactionsDoesNotDropCreditedBalance() {
        val localCreditedUser = sampleUser(cashBalance = 525.0)
        val localCreditedTx = gatewayTx(
            paymentId = "PAY_102",
            amount = 25.0,
            status = "APPROVED",
            planId = InvestmentRepository.GATEWAY_CREDITED_MARKER
        )

        val staleEmptyBackup = UserBackup(
            user = sampleUser(cashBalance = 500.0),
            investments = emptyList(),
            transactions = emptyList(),
            portfolioHistory = emptyList()
        )

        val result = GatewayBackupReconciler.reconcile(
            targetUsername = "alice",
            backup = staleEmptyBackup,
            existingUser = localCreditedUser,
            existingTxs = listOf(localCreditedTx)
        )

        assertEquals(525.0, result.userToSave.cashBalance, 0.001)
        assertEquals(1, result.mergedTransactions.size)
        assertEquals("APPROVED", result.mergedTransactions.single().status)
        assertEquals(InvestmentRepository.GATEWAY_CREDITED_MARKER, result.mergedTransactions.single().planId)
    }

    @Test
    fun upToDateCloudBackupAlreadyMarkedCreditedDoesNotDoubleCredit() {
        val localCreditedUser = sampleUser(cashBalance = 515.0)
        val localCreditedTx = gatewayTx(
            paymentId = "PAY_103",
            amount = 15.0,
            status = "APPROVED",
            planId = InvestmentRepository.GATEWAY_CREDITED_MARKER
        )

        val currentCloudBackup = UserBackup(
            user = sampleUser(cashBalance = 515.0),
            investments = emptyList(),
            transactions = listOf(localCreditedTx),
            portfolioHistory = emptyList()
        )

        val result = GatewayBackupReconciler.reconcile(
            targetUsername = "alice",
            backup = currentCloudBackup,
            existingUser = localCreditedUser,
            existingTxs = listOf(localCreditedTx)
        )

        assertEquals(515.0, result.userToSave.cashBalance, 0.001)
        assertTrue(result.newlyCreditedFromCloudAmounts.isEmpty())
    }

    @Test
    fun cloudMergedApprovedTxOverUncreditedBackupStillCreditsBalanceOnce() {
        val localPendingUser = sampleUser(cashBalance = 500.0)
        val localPendingTx = gatewayTx(
            paymentId = "PAY_104",
            amount = 20.0,
            status = "PENDING",
            planId = ""
        )

        // Simulates Firestore /transactions having APPROVED while users doc backupJson still had 500.0
        val cloudBackupWithUnmarkedApproved = UserBackup(
            user = sampleUser(cashBalance = 500.0),
            investments = emptyList(),
            transactions = listOf(gatewayTx(paymentId = "PAY_104", amount = 20.0, status = "APPROVED", planId = "")),
            portfolioHistory = emptyList()
        )

        val result = GatewayBackupReconciler.reconcile(
            targetUsername = "alice",
            backup = cloudBackupWithUnmarkedApproved,
            existingUser = localPendingUser,
            existingTxs = listOf(localPendingTx)
        )

        assertEquals(520.0, result.userToSave.cashBalance, 0.001)
        assertEquals(listOf(20.0), result.newlyCreditedFromCloudAmounts)
        assertEquals(InvestmentRepository.GATEWAY_CREDITED_MARKER, result.mergedTransactions.single().planId)
    }

    @Test
    fun unSyncedLocalPendingGatewayTxIsPreservedAcrossCloudPolls() {
        val localUser = sampleUser(cashBalance = 500.0)
        val localPendingTx = gatewayTx(
            paymentId = "PAY_105",
            amount = 10.0,
            status = "PENDING"
        )
        val olderExistingTx = InvestmentTransaction(
            id = 1,
            username = "alice",
            type = "REGISTRATION_BONUS",
            totalAmount = 1.0,
            planName = "Registration Bonus",
            status = "APPROVED",
            timestamp = 1_699_000_000_000L
        )

        val staleCloudBackup = UserBackup(
            user = sampleUser(cashBalance = 500.0),
            investments = emptyList(),
            transactions = listOf(olderExistingTx),
            portfolioHistory = emptyList()
        )

        val result = GatewayBackupReconciler.reconcile(
            targetUsername = "alice",
            backup = staleCloudBackup,
            existingUser = localUser,
            existingTxs = listOf(olderExistingTx, localPendingTx)
        )

        assertEquals(500.0, result.userToSave.cashBalance, 0.001)
        assertTrue(result.mergedTransactions.any { it.paymentTransactionId == "PAY_105" && it.status == "PENDING" })
    }

    @Test
    fun senderBankDetailsArePreservedWhenReconcilingPendingGatewayDeposits() {
        val localUser = sampleUser(cashBalance = 500.0)
        val localWithProof = gatewayTx(
            paymentId = "PAY_106",
            amount = 30.0,
            status = "PENDING"
        ).copy(
            senderName = "Alice Trader",
            senderAccountNumber = "0123456789",
            senderBankName = "Moniepoint",
            adminAccountNumber = "Kuda Bank • 2087371381",
            planName = "Local Deposits 2 (Gateway ZLX-9911 • Proof: NIP-445)"
        )
        val cloudMissingProof = gatewayTx(
            paymentId = "PAY_106",
            amount = 30.0,
            status = "PENDING"
        ).copy(
            senderBankName = "OPay (Profile)"
        )

        val backup = UserBackup(
            user = localUser,
            investments = emptyList(),
            transactions = listOf(cloudMissingProof),
            portfolioHistory = emptyList()
        )

        val result = GatewayBackupReconciler.reconcile(
            targetUsername = "alice",
            backup = backup,
            existingUser = localUser,
            existingTxs = listOf(localWithProof)
        )

        val merged = result.mergedTransactions.single()
        assertEquals("Alice Trader", merged.senderName)
        assertEquals("0123456789", merged.senderAccountNumber)
        assertEquals("Moniepoint", merged.senderBankName)
        assertEquals("Kuda Bank • 2087371381", merged.adminAccountNumber)
        assertTrue(merged.planName.contains("Proof: NIP-445"))
    }
}
