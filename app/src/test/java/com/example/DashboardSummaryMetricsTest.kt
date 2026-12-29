package com.example

import com.example.data.InvestmentTransaction
import com.example.data.User
import com.example.data.UserInvestment
import com.example.ui.screens.buildDashboardGreeting
import com.example.ui.screens.computeDashboardSummaryMetrics
import com.example.ui.screens.extractUserFirstName
import org.junit.Assert.assertEquals
import org.junit.Test

class DashboardSummaryMetricsTest {

    private fun testUser(fullName: String = "", username: String = "trader1") = User(
        username = username,
        passwordHash = "hash",
        fullName = fullName,
        email = "user@example.com",
        cashBalance = 1250.0
    )

    private fun tx(
        type: String,
        status: String,
        amount: Double
    ) = InvestmentTransaction(
        username = "trader1",
        planId = "",
        planName = "Test",
        type = type,
        totalAmount = amount,
        timestamp = 1_700_000_000_000L,
        status = status
    )

    private fun holding(totalClaimed: Double) = UserInvestment(
        username = "trader1",
        planId = "plan_1",
        planName = "Gold",
        amount = 500.0,
        dailyPercentage = 2.0,
        durationDays = 30,
        purchaseTimestamp = 1_700_000_000_000L,
        lastCollectedTimestamp = 1_700_000_000_000L,
        totalClaimed = totalClaimed
    )

    @Test
    fun extractUserFirstName_handlesFullNameUsernameAndBlankFallback() {
        assertEquals("Chidi", extractUserFirstName(testUser(fullName = "  chidi   okonkwo ")))
        assertEquals("Alice", extractUserFirstName(testUser(fullName = "", username = "alice")))
        assertEquals("Trader", extractUserFirstName(testUser(fullName = "   ", username = "")))
        assertEquals("Trader", extractUserFirstName(null))
    }

    @Test
    fun buildDashboardGreeting_formatsTimeOfDayAndStarEmoji() {
        val user = testUser(fullName = "Amara Okafor")
        assertEquals("Good morning, Amara 🌟", buildDashboardGreeting(user, hourOfDay = 8))
        assertEquals("Good afternoon, Amara 🌟", buildDashboardGreeting(user, hourOfDay = 14))
        assertEquals("Good evening, Amara 🌟", buildDashboardGreeting(user, hourOfDay = 20))
        assertEquals("Good evening, Amara 🌟", buildDashboardGreeting(user, hourOfDay = 2))
    }

    @Test
    fun computeDashboardSummaryMetrics_onlyCountsApprovedDepositsAndWithdrawals() {
        val transactions = listOf(
            tx(type = "DEPOSIT", status = "APPROVED", amount = 500.0),
            tx(type = "DEPOSIT", status = "APPROVED", amount = 250.0),
            tx(type = "DEPOSIT", status = "PENDING", amount = 1000.0),
            tx(type = "DEPOSIT", status = "REJECTED", amount = 400.0),
            tx(type = "WITHDRAWAL", status = "APPROVED", amount = 120.0),
            tx(type = "WITHDRAWAL", status = "PENDING", amount = 300.0)
        )

        val metrics = computeDashboardSummaryMetrics(transactions, emptyList())

        assertEquals(750.0, metrics.totalDeposited, 0.001)
        assertEquals(120.0, metrics.totalWithdrawn, 0.001)
        assertEquals(0.0, metrics.totalInvestmentEarnings, 0.001)
    }

    @Test
    fun computeDashboardSummaryMetrics_avoidsDoubleCountingInvestmentEarnings() {
        val transactions = listOf(
            tx(type = "ROI_CLAIM", status = "APPROVED", amount = 45.0),
            tx(type = "DAILY_ROI", status = "APPROVED", amount = 15.0),
            tx(type = "ROI", status = "PENDING", amount = 999.0)
        )
        val holdings = listOf(
            holding(totalClaimed = 45.0),
            holding(totalClaimed = 30.0)
        )

        val metrics = computeDashboardSummaryMetrics(transactions, holdings)

        // maxOf(60.0 from transactions, 75.0 from holdings) = 75.0
        assertEquals(75.0, metrics.totalInvestmentEarnings, 0.001)
    }
}
