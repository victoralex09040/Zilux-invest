package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.data.HistoricalWithdrawalEntry
import com.example.data.InvestmentTransaction
import com.example.data.WithdrawalAlertCodec
import com.example.data.WithdrawalAlertRecord
import com.example.data.WithdrawalAlertSource
import com.example.ui.screens.WithdrawalAlertTicker
import com.example.ui.theme.MyApplicationTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WithdrawalAlertFeedTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun maskUsername_hidesSensitiveCharactersWithAsterisks() {
        assertEquals("@us***", WithdrawalAlertCodec.maskUsername("user"))
        assertEquals("@al***e", WithdrawalAlertCodec.maskUsername("@alice"))
        assertEquals("@vi***9", WithdrawalAlertCodec.maskUsername("victor09"))
        assertEquals("@jo***", WithdrawalAlertCodec.maskUsername("jo"))
        assertEquals("@a***", WithdrawalAlertCodec.maskUsername("a"))
        assertEquals("@us***", WithdrawalAlertCodec.maskUsername("   "))
    }

    @Test
    fun mergeAdminFeed_combinesLiveApprovedAndCurrentHistorical_andDropsRemovedHistorical() {
        val transactions = listOf(
            InvestmentTransaction(
                id = 1,
                username = "alex99",
                type = "WITHDRAWAL",
                totalAmount = 18.50,
                timestamp = 5000L,
                status = "APPROVED"
            ),
            InvestmentTransaction(
                id = 2,
                username = "pending_user",
                type = "WITHDRAWAL",
                totalAmount = 99.00,
                timestamp = 6000L,
                status = "PENDING"
            ),
            InvestmentTransaction(
                id = 3,
                username = "depositor",
                type = "DEPOSIT",
                totalAmount = 250.00,
                timestamp = 7000L,
                status = "APPROVED"
            )
        )

        val oldRemovedHistorical = WithdrawalAlertRecord(
            id = "HIST_OLD_REMOVED",
            maskedUsername = "@ol***",
            amount = 50.0,
            source = WithdrawalAlertSource.HISTORICAL.code,
            timestamp = 2000L
        )
        val remoteLiveFromAnotherDevice = WithdrawalAlertRecord(
            id = "LIVE_remote_4000_12.00",
            maskedUsername = "@re***e",
            amount = 12.00,
            source = WithdrawalAlertSource.LIVE.code,
            timestamp = 4000L
        )

        val currentHistorical = listOf(
            HistoricalWithdrawalEntry(
                id = "HIST_1",
                username = "victor09",
                maskedUsername = WithdrawalAlertCodec.maskUsername("victor09"),
                amount = 7.42,
                createdAt = 3000L
            )
        )

        val merged = WithdrawalAlertCodec.mergeAdminFeed(
            existingRemoteFeed = listOf(oldRemovedHistorical, remoteLiveFromAnotherDevice),
            liveApprovedFromDb = transactions,
            historicalEntries = currentHistorical
        )

        assertEquals(3, merged.size)
        assertTrue(merged.any { it.maskedUsername == "@al***9" && it.amount == 18.50 })
        assertTrue(merged.any { it.maskedUsername == "@re***e" && it.amount == 12.00 })
        assertTrue(merged.any { it.maskedUsername == "@vi***9" && it.amount == 7.42 })
        assertFalse(merged.any { it.id == "HIST_OLD_REMOVED" })
        assertFalse(merged.any { it.amount == 99.00 })
        assertFalse(merged.any { it.amount == 250.00 })
    }

    @Test
    fun parseBulkLines_andCodecRoundTrip_workAcrossDelimiters() {
        val parsed = WithdrawalAlertCodec.parseBulkLines(
            """
            @alex99, 7.42
            mary_k; $15.00
            john_doe | 22.5
            sam_u 10
            invalid_line_without_amount
            zero_user, 0
            """.trimIndent()
        )
        assertEquals(4, parsed.size)
        assertEquals("alex99" to 7.42, parsed[0])
        assertEquals("mary_k" to 15.0, parsed[1])
        assertEquals("john_doe" to 22.5, parsed[2])
        assertEquals("sam_u" to 10.0, parsed[3])

        val historical = parsed.mapIndexed { i, (u, amt) ->
            HistoricalWithdrawalEntry(
                id = "H_$i",
                username = u,
                maskedUsername = WithdrawalAlertCodec.maskUsername(u),
                amount = amt,
                createdAt = 1000L + i
            )
        }
        val json = WithdrawalAlertCodec.encodeHistoricalEntries(historical)
        val decoded = WithdrawalAlertCodec.decodeHistoricalEntries(json)
        assertEquals(historical, decoded)

        val alerts = historical.map { WithdrawalAlertCodec.buildHistoricalAlert(it) }
        val feedJson = WithdrawalAlertCodec.encodeFeed(alerts)
        val decodedFeed = WithdrawalAlertCodec.decodeFeed(feedJson)
        assertEquals(alerts, decodedFeed)
    }

    @Test
    fun dashboardTicker_hidesWhenEmpty_rendersMaskedRecordsAndOpensDialog() {
        composeTestRule.mainClock.autoAdvance = false

        val sampleAlerts = listOf(
            WithdrawalAlertRecord(
                id = "HIST_A",
                maskedUsername = "@vi***9",
                amount = 7.42,
                source = WithdrawalAlertSource.HISTORICAL.code,
                timestamp = 2000L
            ),
            WithdrawalAlertRecord(
                id = "LIVE_B",
                maskedUsername = "@al***9",
                amount = 24.50,
                source = WithdrawalAlertSource.LIVE.code,
                timestamp = 3000L
            )
        )

        composeTestRule.setContent {
            MyApplicationTheme {
                WithdrawalAlertTicker(alerts = sampleAlerts)
            }
        }
        composeTestRule.mainClock.advanceTimeBy(120L)

        composeTestRule.onNodeWithTag("dashboard_withdrawal_alert_ticker").assertIsDisplayed()
        composeTestRule.onNodeWithText("ALERT").assertIsDisplayed()
        assertTrue(composeTestRule.onAllNodesWithText("@vi***9").fetchSemanticsNodes().isNotEmpty())
        assertTrue(composeTestRule.onAllNodesWithText("$7.42").fetchSemanticsNodes().isNotEmpty())

        composeTestRule.onNodeWithTag("dashboard_withdrawal_alert_ticker").performClick()
        composeTestRule.mainClock.advanceTimeBy(120L)

        composeTestRule.onNodeWithText("PAYOUT ALERT FEED").assertIsDisplayed()
        composeTestRule.onNodeWithTag("close_withdrawal_feed_dialog_btn").performClick()
        composeTestRule.mainClock.advanceTimeBy(120L)

        assertTrue(composeTestRule.onAllNodesWithText("PAYOUT ALERT FEED").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun dashboardTicker_emptyList_rendersNothing() {
        composeTestRule.setContent {
            MyApplicationTheme {
                WithdrawalAlertTicker(alerts = emptyList())
            }
        }
        composeTestRule.waitForIdle()
        assertTrue(composeTestRule.onAllNodesWithTag("dashboard_withdrawal_alert_ticker").fetchSemanticsNodes().isEmpty())
    }
}
