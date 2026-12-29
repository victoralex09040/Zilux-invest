package com.example

import com.example.data.BridgeDepositRecord
import com.example.data.BridgeDepositStatus
import com.example.data.SyncronBridgeRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncronBridgeValidationTest {

    @Test
    fun validateNgnAmount_acceptsValidAmountsWithinBounds() {
        val (minVal, minErr) = SyncronBridgeRules.validateNgnAmount("100")
        assertEquals(100.0, minVal!!, 0.0001)
        assertNull(minErr)

        val (commaVal, commaErr) = SyncronBridgeRules.validateNgnAmount("25,000.50")
        assertEquals(25000.50, commaVal!!, 0.0001)
        assertNull(commaErr)

        val (maxVal, maxErr) = SyncronBridgeRules.validateNgnAmount("1000000")
        assertEquals(1_000_000.0, maxVal!!, 0.0001)
        assertNull(maxErr)
    }

    @Test
    fun validateNgnAmount_rejectsOutOfBoundsAndTooManyDecimals() {
        assertNotNull(SyncronBridgeRules.validateNgnAmount("99.99").second)
        assertNotNull(SyncronBridgeRules.validateNgnAmount("1000000.01").second)
        assertNotNull(SyncronBridgeRules.validateNgnAmount("1500.123").second)
        assertNotNull(SyncronBridgeRules.validateNgnAmount("abc").second)
        assertNull(SyncronBridgeRules.validateNgnAmount("   ").first)
        assertNull(SyncronBridgeRules.validateNgnAmount("   ").second)
    }

    @Test
    fun previewUsdAmount_usesFallbackRateWhenNonPositive() {
        assertEquals(10.0, SyncronBridgeRules.previewUsdAmount(16000.0, 1600.0), 0.0001)
        assertEquals(10.0, SyncronBridgeRules.previewUsdAmount(14469.80, 0.0), 0.0001)
        assertEquals(10.0, SyncronBridgeRules.previewUsdAmount(14469.80, -500.0), 0.0001)
    }

    @Test
    fun isRecentActiveDeposit_respectsStatusAndThirtyMinuteWindow() {
        val now = 1_700_000_000_000L
        val pendingRecent = BridgeDepositRecord(
            reference = "ref-1",
            status = BridgeDepositStatus.PENDING,
            createdAtMs = now - (10L * 60L * 1000L)
        )
        val paidRecent = pendingRecent.copy(status = BridgeDepositStatus.PAID)
        val pendingOld = pendingRecent.copy(createdAtMs = now - (31L * 60L * 1000L))
        val creditedRecent = pendingRecent.copy(status = BridgeDepositStatus.CREDITED)
        val failedRecent = pendingRecent.copy(status = BridgeDepositStatus.FAILED)

        assertTrue(SyncronBridgeRules.isRecentActiveDeposit(pendingRecent, now))
        assertTrue(SyncronBridgeRules.isRecentActiveDeposit(paidRecent, now))
        assertFalse(SyncronBridgeRules.isRecentActiveDeposit(pendingOld, now))
        assertFalse(SyncronBridgeRules.isRecentActiveDeposit(creditedRecent, now))
        assertFalse(SyncronBridgeRules.isRecentActiveDeposit(failedRecent, now))
    }

    @Test
    fun statusDisplayCopy_neverShowsFailedForPendingOrPaid() {
        val pendingCopy = SyncronBridgeRules.statusDisplayCopy(
            BridgeDepositRecord(reference = "ref-p", status = BridgeDepositStatus.PENDING)
        )
        assertFalse(pendingCopy.isTerminal)
        assertFalse(pendingCopy.title.contains("fail", ignoreCase = true))
        assertFalse(pendingCopy.subtitle.contains("fail", ignoreCase = true))

        val paidCopy = SyncronBridgeRules.statusDisplayCopy(
            BridgeDepositRecord(reference = "ref-paid", status = BridgeDepositStatus.PAID)
        )
        assertFalse(paidCopy.isTerminal)
        assertFalse(paidCopy.title.contains("fail", ignoreCase = true))
        assertFalse(paidCopy.subtitle.contains("fail", ignoreCase = true))

        val creditedCopy = SyncronBridgeRules.statusDisplayCopy(
            BridgeDepositRecord(reference = "ref-c", status = BridgeDepositStatus.CREDITED)
        )
        assertTrue(creditedCopy.isTerminal)

        val failedCopy = SyncronBridgeRules.statusDisplayCopy(
            BridgeDepositRecord(reference = "ref-f", status = BridgeDepositStatus.FAILED)
        )
        assertTrue(failedCopy.isTerminal)
        assertTrue(failedCopy.subtitle.contains("ref-f"))

        val paidWithMsg = SyncronBridgeRules.statusDisplayCopy(
            BridgeDepositRecord(
                reference = "SYN_1798140731129_67e8e83d",
                status = BridgeDepositStatus.PAID,
                message = "Credit pending manual verification"
            )
        )
        assertFalse(paidWithMsg.isTerminal)
        assertTrue(paidWithMsg.subtitle.contains("Credit pending manual verification"))
        assertTrue(paidWithMsg.subtitle.contains("SYN_1798140731129_67e8e83d"))
        assertTrue(paidWithMsg.subtitle.contains("support", ignoreCase = true))
    }

    @Test
    fun urlBuildersAndErrorMapping_matchSyncronContract() {
        assertEquals(2_500L, SyncronBridgeRules.POLL_INTERVAL_MS)
        assertEquals(1446.98, SyncronBridgeRules.DEFAULT_PREVIEW_NGN_PER_USD, 0.0001)
        assertEquals(
            "https://v0-syncron-checkout.vercel.app/api/v1/deposits/create",
            SyncronBridgeRules.createDepositUrl()
        )
        assertEquals(
            "https://v0-syncron-checkout.vercel.app/api/v1/deposits/status/SYN%20123",
            SyncronBridgeRules.depositStatusUrl("SYN 123")
        )
        assertTrue(SyncronBridgeRules.mapApiError(403, "EMAIL_NOT_VERIFIED", null).contains("verify your email", ignoreCase = true))
        assertTrue(SyncronBridgeRules.mapApiError(429, "RATE_LIMITED", null).contains("wait", ignoreCase = true))
        assertTrue(SyncronBridgeRules.mapApiError(503, null, null).contains("retry", ignoreCase = true))
        assertEquals(
            "Custom server message",
            SyncronBridgeRules.mapApiError(422, "AMOUNT_TOO_SMALL", "Custom server message")
        )
    }

    @Test
    fun minimumNgnAmount_respectsAppMinDepositUsd() {
        assertEquals(4341.0, SyncronBridgeRules.minimumNgnAmount(3.0, 1446.98), 0.0001)
        assertEquals(100.0, SyncronBridgeRules.minimumNgnAmount(0.0, 1446.98), 0.0001)
        val (lowVal, lowErr) = SyncronBridgeRules.validateNgnAmount("100", minNgn = 4341.0, minUsdLabel = 3.0)
        assertNull(lowVal)
        assertNotNull(lowErr)
        assertTrue(lowErr!!.contains("4,341"))
        assertTrue(lowErr.contains("$3.00"))
        val (okVal, okErr) = SyncronBridgeRules.validateNgnAmount("4341", minNgn = 4341.0, minUsdLabel = 3.0)
        assertEquals(4341.0, okVal!!, 0.0001)
        assertNull(okErr)
    }

    @Test
    fun paystackFeeAndBreakdown_followNigerianFeeRules() {
        // Under ₦2,500: 1.5% only (₦100 waived)
        assertEquals(30.0, SyncronBridgeRules.calculatePaystackFeeNgn(2000.0), 0.0001)
        // At/above ₦2,500: 1.5% + ₦100
        assertEquals(340.0, SyncronBridgeRules.calculatePaystackFeeNgn(16000.0), 0.0001)
        // Cap at ₦2,000
        assertEquals(2000.0, SyncronBridgeRules.calculatePaystackFeeNgn(500000.0), 0.0001)

        val b = SyncronBridgeRules.calculateSyncronBreakdown(usdAmount = 10.0, ngnPerUsd = 1600.0)
        assertEquals(10.0, b.usdAmount, 0.0001)
        assertEquals(16000.0, b.baseNgn, 0.0001)
        assertEquals(340.0, b.paystackFeeNgn, 0.0001)
        assertEquals(16340.0, b.totalNgnWithFee, 0.0001)
    }
}
