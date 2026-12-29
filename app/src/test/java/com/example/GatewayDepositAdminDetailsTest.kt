package com.example

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppDatabase
import com.example.data.InvestmentRepository
import com.example.data.User
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GatewayDepositAdminDetailsTest {

    @Test
    fun pendingGatewayDepositRecordsProfileFallbackThenUpdatesWithExplicitSenderProof() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()

        try {
            val repo = InvestmentRepository(db)
            db.userDao().insertUser(
                User(
                    username = "alice",
                    passwordHash = "hash",
                    fullName = "Alice Johnson",
                    cashBalance = 100.0,
                    boundBankName = "OPay",
                    boundBankAccount = "0123456789"
                )
            )

            // Step 1: Checkout initiated -> logged as PENDING before user submits proof fields
            val firstInsert = repo.recordPendingExternalGatewayDeposit(
                username = "alice",
                paymentId = "PAY_GW_001",
                uniqueCode = "ZLX-5501",
                dollarAmount = 20.0,
                nairaAmount = 33000.0,
                exchangeRate = 1650.0,
                adminAccountNumber = "2087371381",
                assignedBankName = "Kuda Bank"
            )
            assertTrue(firstInsert.getOrThrow())

            val initialTxs = repo.getTransactionsForUserOneShot("alice")
            assertEquals(1, initialTxs.size)
            val initialTx = initialTxs.single()
            assertEquals("PENDING", initialTx.status)
            assertEquals("LOCAL_DEPOSIT_2", initialTx.depositMethod)
            assertEquals("Alice Johnson", initialTx.senderName)
            assertEquals("0123456789", initialTx.senderAccountNumber)
            assertEquals("OPay (Profile)", initialTx.senderBankName)
            assertEquals("Kuda Bank • 2087371381", initialTx.adminAccountNumber)

            // Step 2: User submits explicit transfer proof -> updates SAME record in place
            val secondCall = repo.recordPendingExternalGatewayDeposit(
                username = "alice",
                paymentId = "PAY_GW_001",
                uniqueCode = "ZLX-5501",
                dollarAmount = 20.0,
                nairaAmount = 33000.0,
                exchangeRate = 1650.0,
                adminAccountNumber = "2087371381",
                senderName = "Alice O. Johnson",
                senderAccountNumber = "8123456789",
                senderBankName = "Moniepoint",
                assignedBankName = "Kuda Bank",
                proofReference = "NIP-998877"
            )
            assertFalse(secondCall.getOrThrow())

            val updatedTxs = repo.getTransactionsForUserOneShot("alice")
            assertEquals(1, updatedTxs.size)
            val updatedTx = updatedTxs.single()
            assertEquals("Alice O. Johnson", updatedTx.senderName)
            assertEquals("8123456789", updatedTx.senderAccountNumber)
            assertEquals("Moniepoint", updatedTx.senderBankName)
            assertTrue(updatedTx.planName.contains("Proof: NIP-998877"))

            // Step 3: Admin approves directly from Admin Deposits tab -> credited once and marked
            val approveRes = repo.approveTransaction(updatedTx.id)
            assertTrue(approveRes.isSuccess)
            val afterApproveUser = repo.getUserOneShot("alice")!!
            assertEquals(120.0, afterApproveUser.cashBalance, 0.001)

            // Step 4: Gateway background poll sees APPROVED -> must not double-credit
            val pollRes = repo.creditExternalGatewayDeposit(
                username = "alice",
                paymentId = "PAY_GW_001",
                uniqueCode = "ZLX-5501",
                dollarAmount = 20.0,
                nairaAmount = 33000.0,
                exchangeRate = 1650.0,
                adminAccountNumber = "2087371381",
                senderName = "Alice O. Johnson",
                senderAccountNumber = "8123456789",
                senderBankName = "Moniepoint",
                assignedBankName = "Kuda Bank"
            )
            assertFalse(pollRes.getOrThrow())
            assertEquals(120.0, repo.getUserOneShot("alice")!!.cashBalance, 0.001)
        } finally {
            db.close()
        }
    }
}
