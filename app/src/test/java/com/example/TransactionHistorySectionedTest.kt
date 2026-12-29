package com.example

import com.example.data.InvestmentTransaction
import com.example.ui.screens.TransactionHistorySection
import com.example.ui.screens.computeSectionCounts
import com.example.ui.screens.computeSectionSummaryStats
import com.example.ui.screens.filterTransactionsBySection
import com.example.ui.screens.formatTransactionTypeLabel
import com.example.ui.screens.isInvestmentReturnTransactionType
import com.example.ui.screens.isPositiveTransactionType
import com.example.ui.screens.isRewardTransactionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TransactionHistorySectionedTest {

    private fun tx(
        type: String,
        status: String = "APPROVED",
        amount: Double = 10.0,
        planName: String = type
    ) = InvestmentTransaction(
        username = "alice",
        planName = planName,
        type = type,
        totalAmount = amount,
        timestamp = 1_700_000_000_000L,
        status = status
    )

    @Test
    fun sectionOrder_placesInvestmentReturnsSeparateAndRewardsLast() {
        val entries = TransactionHistorySection.entries
        assertEquals(
            listOf(
                TransactionHistorySection.ALL,
                TransactionHistorySection.DEPOSIT,
                TransactionHistorySection.WITHDRAWAL,
                TransactionHistorySection.INVESTMENT_RETURNS,
                TransactionHistorySection.REWARDS
            ),
            entries
        )
        assertEquals(TransactionHistorySection.REWARDS, entries.last())
    }

    @Test
    fun filterTransactionsBySection_partitionsAllDepositWithdrawalInvestmentReturnsAndRewards() {
        val allTxs = listOf(
            tx("DEPOSIT", "APPROVED", 100.0),
            tx("DEPOSIT", "PENDING", 50.0),
            tx("WITHDRAWAL", "APPROVED", 40.0),
            tx("ROI_CLAIM", "APPROVED", 9.0),
            tx("DAILY_ROI", "APPROVED", 6.0),
            tx("GIFT_CODE_REDEEM", "APPROVED", 15.0),
            tx("REFERRAL_BONUS", "APPROVED", 12.0),
            tx("TASK_REWARD", "APPROVED", 5.0),
            tx("SPIN_WIN", "APPROVED", 8.0),
            tx("REGISTRATION_BONUS", "APPROVED", 20.0),
            tx("BUY", "APPROVED", 80.0),
            tx("BUY_TICKET", "APPROVED", 2.0)
        )

        assertEquals(12, filterTransactionsBySection(allTxs, TransactionHistorySection.ALL).size)
        assertEquals(2, filterTransactionsBySection(allTxs, TransactionHistorySection.DEPOSIT).size)
        assertEquals(1, filterTransactionsBySection(allTxs, TransactionHistorySection.WITHDRAWAL).size)

        val returns = filterTransactionsBySection(allTxs, TransactionHistorySection.INVESTMENT_RETURNS)
        assertEquals(2, returns.size)
        assertTrue(returns.all { it.type in setOf("ROI_CLAIM", "DAILY_ROI") })

        val rewards = filterTransactionsBySection(allTxs, TransactionHistorySection.REWARDS)
        assertEquals(5, rewards.size)
        assertTrue(rewards.any { it.type == "GIFT_CODE_REDEEM" })
        assertTrue(rewards.any { it.type == "REFERRAL_BONUS" })
        assertTrue(rewards.any { it.type == "TASK_REWARD" })
        assertTrue(rewards.any { it.type == "SPIN_WIN" })
        assertTrue(rewards.any { it.type == "REGISTRATION_BONUS" })
        assertFalse(rewards.any { it.type == "ROI_CLAIM" })
    }

    @Test
    fun rewardAndInvestmentReturnClassification_areMutuallyExclusiveAndPositive() {
        assertTrue(isInvestmentReturnTransactionType("ROI_CLAIM"))
        assertTrue(isInvestmentReturnTransactionType("DAILY_ROI"))
        assertTrue(isInvestmentReturnTransactionType("ROI"))
        assertFalse(isRewardTransactionType("ROI_CLAIM"))
        assertFalse(isRewardTransactionType("DAILY_ROI"))

        assertTrue(isRewardTransactionType("GIFT_CODE_REDEEM"))
        assertTrue(isRewardTransactionType("REFERRAL_BONUS"))
        assertTrue(isRewardTransactionType("REFERRAL_REWARD"))
        assertTrue(isRewardTransactionType("COMMISSION"))
        assertTrue(isRewardTransactionType("TASK_REWARD"))
        assertTrue(isRewardTransactionType("SPIN_WIN"))
        assertTrue(isRewardTransactionType("REGISTRATION_BONUS"))
        assertFalse(isInvestmentReturnTransactionType("GIFT_CODE_REDEEM"))

        assertFalse(isRewardTransactionType("DEPOSIT"))
        assertFalse(isRewardTransactionType("WITHDRAWAL"))
        assertFalse(isRewardTransactionType("BUY"))
        assertFalse(isRewardTransactionType("BUY_TICKET"))

        assertTrue(isPositiveTransactionType("DEPOSIT"))
        assertTrue(isPositiveTransactionType("ROI_CLAIM"))
        assertTrue(isPositiveTransactionType("GIFT_CODE_REDEEM"))
        assertTrue(isPositiveTransactionType("REGISTRATION_BONUS"))
        assertFalse(isPositiveTransactionType("WITHDRAWAL"))
        assertFalse(isPositiveTransactionType("BUY"))
    }

    @Test
    fun computeSectionCountsAndSummaryStats_computesApprovedTotalsAndPendingCounts() {
        val txs = listOf(
            tx("DEPOSIT", "APPROVED", 200.0),
            tx("DEPOSIT", "PENDING", 75.0),
            tx("DEPOSIT", "REJECTED", 50.0),
            tx("WITHDRAWAL", "APPROVED", 60.0),
            tx("WITHDRAWAL", "PENDING", 30.0),
            tx("ROI_CLAIM", "APPROVED", 18.5),
            tx("GIFT_CODE_REDEEM", "APPROVED", 25.0),
            tx("REFERRAL_BONUS", "APPROVED", 10.0)
        )

        val counts = computeSectionCounts(txs)
        assertEquals(8, counts[TransactionHistorySection.ALL])
        assertEquals(3, counts[TransactionHistorySection.DEPOSIT])
        assertEquals(2, counts[TransactionHistorySection.WITHDRAWAL])
        assertEquals(1, counts[TransactionHistorySection.INVESTMENT_RETURNS])
        assertEquals(2, counts[TransactionHistorySection.REWARDS])

        val depositStats = computeSectionSummaryStats(txs, TransactionHistorySection.DEPOSIT)
        assertEquals(3, depositStats.totalCount)
        assertEquals(200.0, depositStats.approvedAmount, 0.001)
        assertEquals(1, depositStats.pendingCount)

        val returnStats = computeSectionSummaryStats(txs, TransactionHistorySection.INVESTMENT_RETURNS)
        assertEquals(1, returnStats.totalCount)
        assertEquals(18.5, returnStats.approvedAmount, 0.001)
        assertEquals(0, returnStats.pendingCount)

        val rewardStats = computeSectionSummaryStats(txs, TransactionHistorySection.REWARDS)
        assertEquals(2, rewardStats.totalCount)
        assertEquals(35.0, rewardStats.approvedAmount, 0.001)
        assertEquals(0, rewardStats.pendingCount)
    }

    @Test
    fun formatTransactionTypeLabel_returnsReadableLabels() {
        assertEquals("Investment Return", formatTransactionTypeLabel("ROI_CLAIM"))
        assertEquals("Gift Code Reward", formatTransactionTypeLabel("GIFT_CODE_REDEEM"))
        assertEquals("Referral Reward", formatTransactionTypeLabel("REFERRAL_BONUS"))
        assertEquals("Deposit", formatTransactionTypeLabel("DEPOSIT"))
        assertEquals("Withdrawal", formatTransactionTypeLabel("WITHDRAWAL"))
    }
}
