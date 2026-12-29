package com.example

import com.example.data.DisputeStatus
import com.example.data.InvestmentTransaction
import com.example.data.TransactionReferenceUtils
import com.example.data.resolvedReferenceId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class TransactionReferenceAndReportsTest {

    @Test
    fun generateEightDigitReferenceId_producesUniqueEightDigitNumericIds() {
        val existing = mutableSetOf<String>()
        val rng = Random(2026)
        repeat(100) {
            val id = TransactionReferenceUtils.generateEightDigitReferenceId(existing, rng)
            assertTrue("Expected 8-digit ID, got: $id", TransactionReferenceUtils.isValidEightDigitReferenceId(id))
            assertFalse("Generated duplicate reference ID: $id", id in existing)
            existing.add(id)
        }
    }

    @Test
    fun resolvedReferenceId_preservesValidExplicitIdAndDeterministicallyHashesLegacyBlankId() {
        val explicit = InvestmentTransaction(
            id = 5,
            username = "alice",
            type = "DEPOSIT",
            totalAmount = 150.0,
            timestamp = 1_700_000_000_000L,
            referenceId = "48291035"
        )
        assertEquals("48291035", explicit.resolvedReferenceId())

        val legacy = explicit.copy(referenceId = "")
        val derivedA = legacy.resolvedReferenceId()
        val derivedB = legacy.copy().resolvedReferenceId()
        assertTrue(TransactionReferenceUtils.isValidEightDigitReferenceId(derivedA))
        assertEquals(derivedA, derivedB)
    }

    @Test
    fun filterTransactionsForAdminLookup_findsTransactionByEightDigitReferenceIdAndAccount() {
        val tx1 = InvestmentTransaction(
            id = 1,
            username = "alice",
            planName = "Gold Plan Deposit",
            type = "DEPOSIT",
            totalAmount = 250.0,
            timestamp = 1_700_000_001_000L,
            referenceId = "12345678"
        )
        val tx2 = InvestmentTransaction(
            id = 2,
            username = "bob",
            planName = "Bank Withdrawal",
            type = "WITHDRAWAL",
            totalAmount = 90.0,
            timestamp = 1_700_000_002_000L,
            referenceId = "87654321"
        )
        val txs = listOf(tx1, tx2)

        val byRef = TransactionReferenceUtils.filterTransactionsForAdminLookup(txs, referenceQuery = "87654321")
        assertEquals(1, byRef.size)
        assertEquals("bob", byRef.first().username)
        assertEquals("WITHDRAWAL", byRef.first().type)

        val byAccount = TransactionReferenceUtils.filterTransactionsForAdminLookup(txs, referenceQuery = "", accountOrTypeQuery = "alice")
        assertEquals(1, byAccount.size)
        assertEquals("12345678", byAccount.first().referenceId)
    }

    @Test
    fun disputeStatus_tracksAllFourStagesInOrder() {
        assertEquals(
            listOf(
                DisputeStatus.LOGGED,
                DisputeStatus.UNDER_REVIEW,
                DisputeStatus.PROCESSED,
                DisputeStatus.DISPUTE_COMPLETED
            ),
            DisputeStatus.entries
        )
        assertEquals(DisputeStatus.UNDER_REVIEW, DisputeStatus.fromCode("under_review"))
        assertEquals(DisputeStatus.PROCESSED, DisputeStatus.fromCode("PROCESSED"))
        assertEquals(DisputeStatus.DISPUTE_COMPLETED, DisputeStatus.fromCode("DISPUTE_COMPLETED"))
        assertEquals(DisputeStatus.LOGGED, DisputeStatus.fromCode("UNKNOWN"))
    }
}
