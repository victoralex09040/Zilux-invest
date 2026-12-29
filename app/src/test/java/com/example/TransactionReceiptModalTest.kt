package com.example

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertContentDescriptionContains
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.data.ExternalPaymentStatus
import com.example.data.ExternalWithdrawalStatus
import com.example.data.InvestmentTransaction
import com.example.data.PaymentResponse
import com.example.data.PaymentStatusResponse
import com.example.data.ReceiptCategory
import com.example.data.ReceiptCustomStampDrawable
import com.example.data.ReceiptStampStatus
import com.example.data.TransactionReceiptMapper
import com.example.data.User
import com.example.data.WithdrawalResponse
import com.example.data.WithdrawalStatusResponse
import com.example.ui.components.ReceiptExporter
import com.example.ui.components.TransactionReceiptCard
import com.example.ui.theme.MyApplicationTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class TransactionReceiptModalTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val sampleUser = User(
        username = "alice",
        passwordHash = "hash",
        fullName = "Alice Johnson",
        boundBankName = "Zenith Bank PLC",
        boundBankAccount = "1029384756"
    )

    @Test
    fun mapper_assignsApprovedForDepositAndSuccessfulForWithdrawalAndSixCustomStamps() {
        val approvedDepositTx = InvestmentTransaction(
            id = 1,
            username = "alice",
            type = "DEPOSIT",
            totalAmount = 150.0,
            status = "APPROVED",
            conversionRate = 1600.0,
            localCurrencyAmount = 240000.0,
            depositMethod = "BANK",
            referenceId = "12345678"
        )
        val depositReceipt = TransactionReceiptMapper.fromInvestmentTransaction(approvedDepositTx, sampleUser)
        assertEquals(ReceiptCategory.DEPOSIT, depositReceipt.category)
        assertEquals(ReceiptStampStatus.APPROVED, depositReceipt.stampStatus)
        assertEquals(ReceiptCustomStampDrawable.DEPOSIT_CREDITED, depositReceipt.resolveCustomStamp())
        assertEquals("+$150.00", depositReceipt.formattedUsdAmount())

        val pendingDepositReceipt = TransactionReceiptMapper.fromInvestmentTransaction(
            approvedDepositTx.copy(status = "PENDING"),
            sampleUser
        )
        assertEquals(ReceiptCustomStampDrawable.DEPOSIT_PENDING, pendingDepositReceipt.resolveCustomStamp())

        val declinedDepositReceipt = TransactionReceiptMapper.fromInvestmentTransaction(
            approvedDepositTx.copy(status = "REJECTED"),
            sampleUser
        )
        assertEquals(ReceiptStampStatus.REJECTED, declinedDepositReceipt.stampStatus)
        assertEquals(ReceiptCustomStampDrawable.DEPOSIT_DECLINED, declinedDepositReceipt.resolveCustomStamp())

        val approvedWithdrawalTx = InvestmentTransaction(
            id = 2,
            username = "alice",
            planId = "GATEWAY_APPROVED",
            planName = "Withdrawn to Zenith Bank PLC (Gross: $100.00, Tax: 5.00%, Net: $95.00)",
            type = "WITHDRAWAL",
            totalAmount = 100.0,
            status = "APPROVED",
            conversionRate = 1600.0,
            localCurrencyAmount = 152000.0,
            depositMethod = "BANK",
            paymentTransactionId = "WTH_8812",
            referenceId = "87654321"
        )
        val withdrawalReceipt = TransactionReceiptMapper.fromInvestmentTransaction(approvedWithdrawalTx, sampleUser)
        assertEquals(ReceiptCategory.WITHDRAWAL, withdrawalReceipt.category)
        assertEquals(ReceiptStampStatus.SUCCESSFUL, withdrawalReceipt.stampStatus)
        assertEquals(ReceiptCustomStampDrawable.WITHDRAWAL_SUCCESSFUL, withdrawalReceipt.resolveCustomStamp())
        assertEquals("-$100.00", withdrawalReceipt.formattedUsdAmount())
        assertEquals(5.0, withdrawalReceipt.taxPercentage ?: 0.0, 0.001)
        assertEquals(95.0, withdrawalReceipt.netUsdAmount ?: 0.0, 0.001)
        assertEquals("Alice Johnson", withdrawalReceipt.partyLabel)
        assertEquals("1029384756", withdrawalReceipt.partyAccount)

        val pendingWithdrawalReceipt = TransactionReceiptMapper.fromInvestmentTransaction(
            approvedWithdrawalTx.copy(planId = "GATEWAY_PENDING_REVIEW", status = "PENDING"),
            sampleUser
        )
        assertEquals(ReceiptStampStatus.PENDING, pendingWithdrawalReceipt.stampStatus)
        assertEquals(ReceiptCustomStampDrawable.WITHDRAWAL_PENDING, pendingWithdrawalReceipt.resolveCustomStamp())

        val declinedWithdrawalReceipt = TransactionReceiptMapper.fromInvestmentTransaction(
            approvedWithdrawalTx.copy(planId = "GATEWAY_FAILED", status = "REJECTED"),
            sampleUser
        )
        assertEquals(ReceiptCustomStampDrawable.WITHDRAWAL_DECLINED, declinedWithdrawalReceipt.resolveCustomStamp())

        // Positive ROI credit maps to Credited stamp; non-credit BUY uses text badge fallback
        val roiClaimReceipt = TransactionReceiptMapper.fromInvestmentTransaction(
            InvestmentTransaction(
                id = 3,
                username = "alice",
                type = "ROI_CLAIM",
                totalAmount = 12.5,
                status = "APPROVED",
                referenceId = "22334455"
            ),
            sampleUser
        )
        assertEquals(ReceiptCategory.GENERAL, roiClaimReceipt.category)
        assertTrue(roiClaimReceipt.isPositiveCredit)
        assertEquals(ReceiptCustomStampDrawable.DEPOSIT_CREDITED, roiClaimReceipt.resolveCustomStamp())

        val planBuyReceipt = TransactionReceiptMapper.fromInvestmentTransaction(
            InvestmentTransaction(
                id = 4,
                username = "alice",
                type = "BUY",
                planName = "Quantum Core Plan",
                totalAmount = 50.0,
                status = "APPROVED",
                referenceId = "66778899"
            ),
            sampleUser
        )
        assertEquals(ReceiptCategory.GENERAL, planBuyReceipt.category)
        assertNull(planBuyReceipt.resolveCustomStamp())
    }

    @Test
    fun gatewayMappers_produceExpectedDepositAndWithdrawalReceipts() {
        val payment = PaymentResponse(
            paymentId = "PAY_9001",
            uniqueCode = "ZLX-445511",
            username = "alice",
            dollarAmount = 50.0,
            exchangeRate = 1650.0,
            nairaAmount = 82500.0,
            assignedBankName = "GTBank",
            assignedAccountNumber = "0123456789",
            assignedAccountName = "ZELOX SETTLEMENT",
            expiresAtTimestamp = 1790000000000L,
            status = ExternalPaymentStatus.APPROVED
        )
        val status = PaymentStatusResponse(
            paymentId = "PAY_9001",
            uniqueCode = "ZLX-445511",
            status = ExternalPaymentStatus.APPROVED,
            dollarAmount = 50.0,
            nairaAmount = 82500.0,
            creditedToBalance = true
        )
        val gwDeposit = TransactionReceiptMapper.fromGatewayDeposit(payment, status, "alice", "55667788")
        assertEquals(ReceiptStampStatus.APPROVED, gwDeposit.stampStatus)
        assertEquals(ReceiptCustomStampDrawable.DEPOSIT_CREDITED, gwDeposit.resolveCustomStamp())
        assertEquals("55667788", gwDeposit.referenceId)

        val wRes = WithdrawalResponse(
            withdrawalId = "WTH_5501",
            status = ExternalWithdrawalStatus.PENDING_REVIEW,
            channel = "BANK",
            grossDollarAmount = 40.0,
            taxPercentage = 5.0,
            netDollarAmount = 38.0,
            exchangeRate = 1600.0,
            localCurrencyAmount = 60800.0,
            localCurrencyCode = "NGN"
        )
        val wStatus = WithdrawalStatusResponse(
            withdrawalId = "WTH_5501",
            status = ExternalWithdrawalStatus.APPROVED,
            payoutReference = "NIP_REF_9911"
        )
        val gwWithdrawal = TransactionReceiptMapper.fromGatewayWithdrawal(wRes, wStatus, "alice", sampleUser, "99887766")
        assertEquals(ReceiptStampStatus.SUCCESSFUL, gwWithdrawal.stampStatus)
        assertEquals(ReceiptCustomStampDrawable.WITHDRAWAL_SUCCESSFUL, gwWithdrawal.resolveCustomStamp())
        assertEquals("NIP_REF_9911", gwWithdrawal.destinationSummary)
    }

    @Test
    fun receiptModal_switchesDynamicallyBetweenCustomStampsAndFallbackTextStamp() {
        val depositModel = TransactionReceiptMapper.fromInvestmentTransaction(
            tx = InvestmentTransaction(
                id = 10,
                username = "alice",
                type = "DEPOSIT",
                totalAmount = 25.0,
                status = "APPROVED",
                depositMethod = "BANK",
                conversionRate = 1600.0,
                localCurrencyAmount = 40000.0,
                referenceId = "11223344"
            ),
            user = sampleUser
        )
        val withdrawalModel = TransactionReceiptMapper.fromInvestmentTransaction(
            tx = InvestmentTransaction(
                id = 11,
                username = "alice",
                planId = "GATEWAY_APPROVED",
                planName = "Withdrawn to Zenith Bank PLC (Gross: $80.00, Tax: 5.00%, Net: $76.00)",
                type = "WITHDRAWAL",
                totalAmount = 80.0,
                status = "APPROVED",
                depositMethod = "BANK",
                conversionRate = 1600.0,
                localCurrencyAmount = 121600.0,
                referenceId = "44332211"
            ),
            user = sampleUser
        )
        val buyPlanModel = TransactionReceiptMapper.fromInvestmentTransaction(
            tx = InvestmentTransaction(
                id = 12,
                username = "alice",
                type = "BUY",
                planName = "Quantum Core Plan",
                totalAmount = 50.0,
                status = "APPROVED",
                referenceId = "99001122"
            ),
            user = sampleUser
        )

        var activeModel by mutableStateOf(depositModel)

        composeTestRule.setContent {
            MyApplicationTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    TransactionReceiptCard(
                        receipt = activeModel,
                        onDismiss = {}
                    )
                }
            }
        }

        // Advance past entrance & spring stamp impact animation
        composeTestRule.mainClock.advanceTimeBy(1000)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("receipt_category_header").assertTextContains("DEPOSIT RECEIPT", substring = true)
        composeTestRule.onNodeWithTag("receipt_amount_text").assertTextContains("+$25.00")
        composeTestRule.onNodeWithTag("receipt_stamp_badge").assertContentDescriptionContains("APPROVED", substring = true)
        composeTestRule.onNodeWithTag("receipt_custom_stamp_image").assertIsDisplayed()
        composeTestRule.onNodeWithTag("tx_detail_ref_id").assertTextContains("11223344")

        // Dynamically switch state from Deposit -> Withdrawal
        composeTestRule.runOnUiThread {
            activeModel = withdrawalModel
        }
        composeTestRule.mainClock.advanceTimeBy(1000)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("receipt_category_header").assertTextContains("WITHDRAWAL RECEIPT", substring = true)
        composeTestRule.onNodeWithTag("receipt_amount_text").assertTextContains("-$80.00")
        composeTestRule.onNodeWithTag("receipt_stamp_badge").assertContentDescriptionContains("SUCCESSFUL", substring = true)
        composeTestRule.onNodeWithTag("receipt_custom_stamp_image").assertIsDisplayed()
        composeTestRule.onNodeWithTag("tx_detail_ref_id").assertTextContains("44332211")
        composeTestRule.onNodeWithText("Zenith Bank PLC").performScrollTo().assertIsDisplayed()

        composeTestRule.onNodeWithTag("receipt_action_copy_btn").assertIsDisplayed()
        composeTestRule.onNodeWithTag("receipt_action_share_btn").assertIsDisplayed()
        composeTestRule.onNodeWithTag("receipt_action_save_btn").assertIsDisplayed()
        composeTestRule.onNodeWithTag("receipt_action_print_btn").assertIsDisplayed()

        // Dynamically switch to non-credit BUY plan -> renders fallback text stamp badge
        composeTestRule.runOnUiThread {
            activeModel = buyPlanModel
        }
        composeTestRule.mainClock.advanceTimeBy(1000)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("receipt_category_header").performScrollTo().assertTextContains("TRANSACTION RECEIPT", substring = true)
        composeTestRule.onNodeWithTag("receipt_stamp_text").performScrollTo().assertTextContains("APPROVED")
    }

    @Test
    fun pendingDeposit_showsPendingStampAndCloseButtonDismisses() {
        val pendingDepositModel = TransactionReceiptMapper.fromInvestmentTransaction(
            tx = InvestmentTransaction(
                id = 15,
                username = "alice",
                type = "DEPOSIT",
                totalAmount = 75.0,
                status = "PENDING",
                depositMethod = "BANK",
                conversionRate = 1600.0,
                localCurrencyAmount = 120000.0,
                referenceId = "77889900"
            ),
            user = sampleUser
        )
        var dismissed = false

        composeTestRule.setContent {
            MyApplicationTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    TransactionReceiptCard(
                        receipt = pendingDepositModel,
                        onDismiss = { dismissed = true }
                    )
                }
            }
        }

        // Advance past card entrance + roll-over + punch impact + elastic settle (~760ms)
        composeTestRule.mainClock.advanceTimeBy(1100)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("receipt_category_header").assertTextContains("DEPOSIT RECEIPT", substring = true)
        composeTestRule.onNodeWithTag("receipt_amount_text").assertTextContains("+$75.00")
        composeTestRule.onNodeWithTag("receipt_stamp_badge").assertContentDescriptionContains("PENDING", substring = true)
        composeTestRule.onNodeWithTag("receipt_custom_stamp_image").assertIsDisplayed()
        composeTestRule.onNodeWithTag("receipt_close_btn").assertIsDisplayed().performClick()
        assertTrue(dismissed)
    }

    @Test
    fun receiptExporter_rendersIvoryBitmapWithCustomStampsAndFallback() {
        val context: Context = ApplicationProvider.getApplicationContext()

        val depositReceipt = TransactionReceiptMapper.fromInvestmentTransaction(
            tx = InvestmentTransaction(
                username = "alice",
                type = "DEPOSIT",
                totalAmount = 100.0,
                status = "APPROVED",
                conversionRate = 1600.0,
                localCurrencyAmount = 160000.0,
                depositMethod = "BANK",
                referenceId = "10203040"
            ),
            user = sampleUser
        )
        val withdrawalReceipt = TransactionReceiptMapper.fromInvestmentTransaction(
            tx = InvestmentTransaction(
                username = "alice",
                planId = "GATEWAY_APPROVED",
                planName = "Withdrawn to Zenith Bank PLC (Gross: $100.00, Tax: 5.00%, Net: $95.00)",
                type = "WITHDRAWAL",
                totalAmount = 100.0,
                status = "APPROVED",
                conversionRate = 1600.0,
                localCurrencyAmount = 152000.0,
                depositMethod = "BANK",
                referenceId = "40302010"
            ),
            user = sampleUser
        )
        val buyReceipt = TransactionReceiptMapper.fromInvestmentTransaction(
            tx = InvestmentTransaction(
                username = "alice",
                type = "BUY",
                planName = "Starter Plan",
                totalAmount = 25.0,
                status = "APPROVED",
                referenceId = "55443322"
            ),
            user = sampleUser
        )

        for (receipt in listOf(depositReceipt, withdrawalReceipt, buyReceipt)) {
            val bmp = ReceiptExporter.renderReceiptBitmap(context, receipt)
            try {
                assertEquals(1080, bmp.width)
                assertTrue(bmp.height >= 1400)
            } finally {
                bmp.recycle()
            }
        }
    }
}
