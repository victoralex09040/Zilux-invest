package com.example

import com.example.data.GatewayBackupReconciler
import com.example.data.InvestmentTransaction
import com.example.data.SyncronEmailRules
import com.example.data.User
import com.example.data.UserBackup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncronEmailRulesTest {

    @Test
    fun urls_pointToSyncronBase() {
        assertEquals(
            "https://v0-syncron-checkout.vercel.app/api/v1/emails/deposit-receipt",
            SyncronEmailRules.depositReceiptUrl()
        )
        assertEquals(
            "https://v0-syncron-checkout.vercel.app/api/v1/emails/withdrawal-receipt",
            SyncronEmailRules.withdrawalReceiptUrl()
        )
        assertEquals(
            "https://v0-syncron-checkout.vercel.app/api/v1/emails/broadcast",
            SyncronEmailRules.promoBroadcastUrl()
        )
        assertEquals(
            "https://v0-syncron-checkout.vercel.app/api/v1/emails/test",
            SyncronEmailRules.testEmailUrl()
        )
    }

    @Test
    fun resolveDepositMethodLabel_mapsAllThreeMethods() {
        assertEquals("Syncron Checkout", SyncronEmailRules.resolveDepositMethodLabel("SYNCRON"))
        assertEquals("Local Deposits 2 (Automated Gateway)", SyncronEmailRules.resolveDepositMethodLabel("LOCAL_DEPOSIT_2"))
        assertEquals("Local Bank Transfer (Manual Review)", SyncronEmailRules.resolveDepositMethodLabel("BANK"))
        assertEquals("Crypto Deposit (USDT)", SyncronEmailRules.resolveDepositMethodLabel("CRYPTO"))
    }

    @Test
    fun isValidEmail_checksBasicStructure() {
        assertTrue(SyncronEmailRules.isValidEmail("user@example.com"))
        assertFalse(SyncronEmailRules.isValidEmail(""))
        assertFalse(SyncronEmailRules.isValidEmail("bad-email"))
        assertFalse(SyncronEmailRules.isValidEmail("user @example.com"))
        assertFalse(SyncronEmailRules.isValidEmail("user@localhost"))
    }

    @Test
    fun validatePromoInput_acceptsNoCtaAndValidCta() {
        assertNull(SyncronEmailRules.validatePromoInput("Big Update", "Check out the app.", "", ""))
        assertNull(
            SyncronEmailRules.validatePromoInput(
                "Big Update",
                "Check out the app.",
                "Open Zelox",
                "https://v0-syncron-checkout.vercel.app"
            )
        )
    }

    @Test
    fun validatePromoInput_rejectsInvalidFields() {
        assertNotNull(SyncronEmailRules.validatePromoInput("", "Hello", "", ""))
        assertNotNull(SyncronEmailRules.validatePromoInput("Hi", "", "", ""))
        assertNotNull(SyncronEmailRules.validatePromoInput("Hi", "Body", "Open", ""))
        assertNotNull(SyncronEmailRules.validatePromoInput("Hi", "Body", "", "https://zelox.app"))
        assertNotNull(SyncronEmailRules.validatePromoInput("Hi", "Body", "Open", "ftp://zelox.app"))
    }

    @Test
    fun formatWithdrawalDestination_masksBankAndCrypto() {
        assertEquals(
            "GTBank (••••7890)",
            SyncronEmailRules.formatWithdrawalDestination("GTBank", "0123457890", null, "BANK")
        )
        assertEquals(
            "USDT (0x1234...cdef)",
            SyncronEmailRules.formatWithdrawalDestination(null, null, "0x1234567890abcdef", "CRYPTO")
        )
    }

    @Test
    fun mapEmailApiError_handlesCommonCodes() {
        assertTrue(SyncronEmailRules.mapEmailApiError(401, "UNAUTHORIZED", null).contains("expired", ignoreCase = true))
        assertTrue(SyncronEmailRules.mapEmailApiError(403, "FORBIDDEN", null).contains("admin", ignoreCase = true))
        assertTrue(SyncronEmailRules.mapEmailApiError(500, "SMTP_NOT_CONFIGURED", null).contains("GMAIL_USER"))
        assertTrue(
            SyncronEmailRules.mapEmailApiError(400, "INVALID_REQUEST", "to be a valid email address")
                .contains("Please enter a valid recipient email address")
        )
    }

    @Test
    fun reconciler_preservesNewerLocalDailyArrivalBonus() {
        val oldTime = 1_700_000_000_000L
        val claimTime = oldTime + 100_000L
        val localUser = User(
            username = "tester",
            passwordHash = "hash",
            fullName = "Tester",
            cashBalance = 10.02,
            lastArrivalClaimTime = claimTime,
            arrivalStreak = 2
        )
        val cloudUser = User(
            username = "tester",
            passwordHash = "hash",
            fullName = "Tester",
            cashBalance = 10.00,
            lastArrivalClaimTime = oldTime,
            arrivalStreak = 1
        )
        val localClaimTx = InvestmentTransaction(
            id = 9,
            username = "tester",
            planId = "ARRIVAL_DAY_2",
            planName = "Daily Arrival Claim Day 2",
            type = "TASK_REWARD",
            totalAmount = 0.02,
            status = "APPROVED",
            timestamp = claimTime
        )
        val reconciled = GatewayBackupReconciler.reconcile(
            targetUsername = "tester",
            backup = UserBackup(cloudUser, emptyList(), emptyList(), emptyList()),
            existingUser = localUser,
            existingTxs = listOf(localClaimTx)
        )
        assertEquals(claimTime, reconciled.userToSave.lastArrivalClaimTime)
        assertEquals(2, reconciled.userToSave.arrivalStreak)
        assertEquals(10.02, reconciled.userToSave.cashBalance, 0.0001)
        assertTrue(reconciled.mergedTransactions.any { it.planId == "ARRIVAL_DAY_2" })
    }
}
