package com.example

import com.example.data.InvestmentPlan
import com.example.ui.screens.computePlanDetailMetrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlanDetailMetricsTest {

    private fun samplePlan(
        id: String = "plan_1",
        name: String = "Core Node",
        amount: Double = 20.0,
        dailyPercentage: Double = 10.0,
        durationDays: Int = 20
    ) = InvestmentPlan(
        id = id,
        name = name,
        amount = amount,
        dailyPercentage = dailyPercentage,
        durationDays = durationDays,
        description = "Steady daily settlement"
    )

    @Test
    fun `standard plan computes exact usd ngn conversions pure profit and break even`() {
        val plan = samplePlan(amount = 20.0, dailyPercentage = 10.0, durationDays = 20)
        val metrics = computePlanDetailMetrics(
            plan = plan,
            depositRate = 1500.0,
            walletBalanceUsd = 50.0,
            minDepositUsd = 3.0
        )

        assertEquals(20.0, metrics.costUsd, 0.001)
        assertEquals(30_000.0, metrics.costNgn, 0.01)
        assertEquals(2.0, metrics.dailyPayoutUsd, 0.001)
        assertEquals(3_000.0, metrics.dailyPayoutNgn, 0.01)
        assertEquals(40.0, metrics.totalPayoutUsd, 0.001)
        assertEquals(60_000.0, metrics.totalPayoutNgn, 0.01)
        assertEquals(200.0, metrics.totalPayoutPercent, 0.001)

        assertTrue(metrics.hasPureProfitAboveCost)
        assertEquals(20.0, metrics.pureProfitUsd, 0.001)
        assertEquals(30_000.0, metrics.pureProfitNgn, 0.01)
        assertEquals(100.0, metrics.pureProfitPercent, 0.001)

        assertEquals(10, metrics.daysToCollectPrincipal)
        assertTrue(metrics.recoversPrincipalWithinTerm)
        assertEquals(10, metrics.pureProfitDaysRemaining)
        assertEquals(20.0, metrics.principalCollectedAtBreakEvenUsd, 0.001)
        assertEquals(30_000.0, metrics.principalCollectedAtBreakEvenNgn, 0.01)

        assertTrue(metrics.canAfford)
        assertEquals(0.0, metrics.shortfallUsd, 0.001)
        assertEquals(0.0, metrics.suggestedDepositUsd, 0.001)
        assertEquals(30.0, metrics.remainingAfterPurchaseUsd, 0.001)
    }

    @Test
    fun `fractional daily percentage rounds principal collection day up`() {
        val plan = samplePlan(amount = 100.0, dailyPercentage = 12.0, durationDays = 15)
        val metrics = computePlanDetailMetrics(
            plan = plan,
            depositRate = 1600.0,
            walletBalanceUsd = 100.0,
            minDepositUsd = 3.0
        )

        // 100 / 12 = 8.333... -> Day 9 collects $108.00 (₦172,800)
        assertEquals(9, metrics.daysToCollectPrincipal)
        assertTrue(metrics.recoversPrincipalWithinTerm)
        assertEquals(6, metrics.pureProfitDaysRemaining)
        assertEquals(108.0, metrics.principalCollectedAtBreakEvenUsd, 0.001)
        assertEquals(172_800.0, metrics.principalCollectedAtBreakEvenNgn, 0.01)
    }

    @Test
    fun `short cycle plan below 100 percent reports no pure profit and exceeds term`() {
        val plan = samplePlan(amount = 50.0, dailyPercentage = 4.0, durationDays = 10)
        val metrics = computePlanDetailMetrics(
            plan = plan,
            depositRate = 1500.0,
            walletBalanceUsd = 100.0
        )

        assertFalse(metrics.hasPureProfitAboveCost)
        assertEquals(0.0, metrics.pureProfitUsd, 0.001)
        assertEquals(0.0, metrics.pureProfitNgn, 0.01)
        assertEquals(20.0, metrics.totalPayoutUsd, 0.001)
        assertEquals(25, metrics.daysToCollectPrincipal)
        assertFalse(metrics.recoversPrincipalWithinTerm)
        assertEquals(0, metrics.pureProfitDaysRemaining)
    }

    @Test
    fun `wallet shortfall calculates exact gap and respects minimum deposit`() {
        val plan = samplePlan(amount = 20.0, dailyPercentage = 10.0, durationDays = 20)

        // Shortfall ($1.50) below minDepositUsd ($3.00) -> suggestedDepositUsd = 3.0
        val smallGap = computePlanDetailMetrics(
            plan = plan,
            depositRate = 1500.0,
            walletBalanceUsd = 18.5,
            minDepositUsd = 3.0
        )
        assertFalse(smallGap.canAfford)
        assertEquals(1.5, smallGap.shortfallUsd, 0.001)
        assertEquals(2_250.0, smallGap.shortfallNgn, 0.01)
        assertEquals(3.0, smallGap.suggestedDepositUsd, 0.001)

        // Shortfall ($15.00) above minDepositUsd ($3.00) -> suggestedDepositUsd = 15.0
        val largeGap = computePlanDetailMetrics(
            plan = plan,
            depositRate = 1500.0,
            walletBalanceUsd = 5.0,
            minDepositUsd = 3.0
        )
        assertFalse(largeGap.canAfford)
        assertEquals(15.0, largeGap.shortfallUsd, 0.001)
        assertEquals(22_500.0, largeGap.shortfallNgn, 0.01)
        assertEquals(15.0, largeGap.suggestedDepositUsd, 0.001)
    }
}
