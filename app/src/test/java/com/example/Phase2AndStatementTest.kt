package com.example

import com.example.data.InvestmentTransaction
import com.example.data.Phase1LedgerRules
import com.example.data.StatementFormat
import com.example.data.StatementPeriod
import com.example.data.StatementRules
import com.example.data.SyncronEmailRules
import com.example.data.User
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class Phase2AndStatementTest {

    private val utc = TimeZone.getTimeZone("UTC")
    private val nowMs = 1_760_000_000_000L // Fixed deterministic timestamp
    private val dayMs = 24L * 60L * 60L * 1000L

    private fun sampleUser(faceSignature: String = "mfn_sig_present") = User(
        username = "ada_obi",
        passwordHash = "hash",
        fullName = "Ada & Obi <Holdings>",
        email = "ada@example.com",
        cashBalance = 245.50,
        faceSignature = faceSignature
    )

    private fun sampleTransactions(): List<InvestmentTransaction> = listOf(
        InvestmentTransaction(
            id = 101,
            username = "ada_obi",
            type = "DEPOSIT",
            totalAmount = 100.0,
            timestamp = nowMs - 2 * dayMs,
            status = Phase1LedgerRules.STATUS_APPROVED,
            depositMethod = Phase1LedgerRules.SYNCRON_DEPOSIT_METHOD,
            referenceId = "00000101"
        ),
        InvestmentTransaction(
            id = 102,
            username = "ada_obi",
            type = "WITHDRAWAL",
            totalAmount = 30.0,
            timestamp = nowMs - 5 * dayMs,
            status = Phase1LedgerRules.STATUS_APPROVED,
            planName = "Bank Transfer",
            referenceId = "00000102"
        ),
        InvestmentTransaction(
            id = 103,
            username = "ada_obi",
            type = "ROI_CLAIM",
            totalAmount = 18.75,
            timestamp = nowMs - 15 * dayMs,
            status = Phase1LedgerRules.STATUS_APPROVED,
            planName = "Emerald Yield",
            referenceId = "00000103"
        ),
        InvestmentTransaction(
            id = 104,
            username = "ada_obi",
            type = "REFERRAL_BONUS",
            totalAmount = 0.60,
            timestamp = nowMs - 40 * dayMs,
            status = Phase1LedgerRules.STATUS_APPROVED,
            planName = "Friend Invite",
            referenceId = "00000104"
        ),
        InvestmentTransaction(
            id = 105,
            username = "ada_obi",
            type = "DEPOSIT",
            totalAmount = 50.0,
            timestamp = nowMs - 120 * dayMs,
            status = Phase1LedgerRules.STATUS_EXPIRED,
            depositMethod = Phase1LedgerRules.SYNCRON_DEPOSIT_METHOD,
            referenceId = "00000105"
        ),
        InvestmentTransaction(
            id = 106,
            username = "ada_obi",
            type = "WITHDRAWAL",
            totalAmount = 25.0,
            timestamp = nowMs - 1 * dayMs,
            status = Phase1LedgerRules.STATUS_PENDING,
            planName = "Pending Bank Payout",
            referenceId = "00000106"
        )
    )

    @Test
    fun periodFiltering_respects7d_30d_90d_andAllTime() {
        val user = sampleUser()
        val txs = sampleTransactions()

        val last7 = StatementRules.buildAccountStatementData(user, txs, StatementPeriod.LAST_7_DAYS, nowMs, utc)
        assertEquals(3, last7.rows.size) // id 106, 101, 102

        val last30 = StatementRules.buildAccountStatementData(user, txs, StatementPeriod.LAST_30_DAYS, nowMs, utc)
        assertEquals(4, last30.rows.size) // id 106, 101, 102, 103

        val last90 = StatementRules.buildAccountStatementData(user, txs, StatementPeriod.LAST_90_DAYS, nowMs, utc)
        assertEquals(5, last90.rows.size) // id 106, 101, 102, 103, 104

        val all = StatementRules.buildAccountStatementData(user, txs, StatementPeriod.ALL_TIME, nowMs, utc)
        assertEquals(6, all.rows.size)
    }

    @Test
    fun summaryTotals_includeOnlyApprovedEntries_andUsePoliteStatuses() {
        val data = StatementRules.buildAccountStatementData(
            user = sampleUser(),
            allTransactions = sampleTransactions(),
            period = StatementPeriod.ALL_TIME,
            nowMs = nowMs,
            timeZone = utc
        )

        assertEquals(100.0, data.totalDepositsUsd, 0.001)
        assertEquals(30.0, data.totalWithdrawalsUsd, 0.001)
        assertEquals(18.75, data.totalReturnsUsd, 0.001)
        assertEquals(0.60, data.totalRewardsUsd, 0.001)
        assertEquals(245.50, data.currentBalanceUsd, 0.001)
        assertEquals("Verified Member", data.accountStatus)

        val expiredRow = data.rows.first { it.referenceId == "00000105" }
        assertEquals("Expired — Not Completed", expiredRow.politeStatus)
        assertFalse(data.rows.any { it.politeStatus.contains("Abandoned", ignoreCase = true) })
    }

    @Test
    fun spreadsheetXml_escapesSpecialChars_andContainsOfficialStampFields() {
        val data = StatementRules.buildAccountStatementData(
            user = sampleUser(),
            allTransactions = sampleTransactions(),
            period = StatementPeriod.ALL_TIME,
            nowMs = nowMs,
            timeZone = utc
        )
        val xml = StatementRules.buildStatementSpreadsheetXml(data)

        assertTrue(xml.startsWith("""<?xml version="1.0" encoding="UTF-8"?>"""))
        assertTrue(xml.contains("""Ada &amp; Obi &lt;Holdings&gt;"""))
        assertFalse(xml.contains("Ada & Obi <Holdings>"))
        assertTrue(xml.contains(StatementRules.OFFICIAL_STAMP_TITLE))
        assertTrue(xml.contains(StatementRules.OFFICIAL_SIGNER_NAME))
        assertTrue(xml.contains(data.stampCode))
        assertTrue(xml.contains(data.stampDate))
        assertTrue(xml.contains(data.stampTime))
        assertTrue(xml.contains("00000101"))
        assertTrue(xml.contains("Expired — Not Completed"))
        assertFalse(xml.contains("Abandoned", ignoreCase = true))
    }

    @Test
    fun fileNameAndStampCode_areDeterministicAndSanitized() {
        val filePdf = StatementRules.buildStatementFileName(
            username = "Ada Obi / #1!",
            period = StatementPeriod.LAST_30_DAYS,
            format = StatementFormat.PDF,
            generatedAtMs = nowMs,
            timeZone = utc
        )
        val fileXls = StatementRules.buildStatementFileName(
            username = "Ada Obi / #1!",
            period = StatementPeriod.ALL_TIME,
            format = StatementFormat.XLS,
            generatedAtMs = nowMs,
            timeZone = utc
        )
        assertTrue(filePdf.startsWith("zelox_statement_ada_obi_1_30d_"))
        assertTrue(filePdf.endsWith(".pdf"))
        assertTrue(fileXls.startsWith("zelox_statement_ada_obi_1_all_"))
        assertTrue(fileXls.endsWith(".xls"))

        val code1 = StatementRules.buildStampCode("ada_obi", nowMs, 6)
        val code2 = StatementRules.buildStampCode("ADA_OBI", nowMs, 6)
        assertEquals(code1, code2)
        assertTrue(code1.startsWith("ZLX-STM-"))
        assertEquals(16, code1.length)
    }

    @Test
    fun syncronEmailRules_statementUrl_isWellFormed() {
        assertEquals(
            "https://v0-syncron-checkout.vercel.app/api/v1/emails/statement",
            SyncronEmailRules.statementEmailUrl("https://v0-syncron-checkout.vercel.app/")
        )
    }
}
