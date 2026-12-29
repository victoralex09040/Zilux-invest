package com.example

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppDatabase
import com.example.data.BankFraudClashRecord
import com.example.data.InvestmentRepository
import com.example.data.NigerianBankData
import com.example.data.User
import com.example.data.WithdrawalProfilePolicy
import com.example.ui.components.MandatoryPayoutSetupOverlay
import com.example.ui.theme.MyApplicationTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
class MandatoryPayoutSetupTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun withdrawalProfilePolicy_enforcesPinBankAndLegalAccountName() {
        val adminUser = User(
            username = "admin",
            passwordHash = "h",
            fullName = "Admin",
            withdrawalPin = "",
            boundBankName = null,
            boundBankAccount = null
        )
        assertFalse(WithdrawalProfilePolicy.requiresMandatoryPayoutSetup(adminUser))
        assertFalse(WithdrawalProfilePolicy.requiresMandatoryPayoutSetup(null))

        val missingBoth = User(
            username = "alice",
            passwordHash = "h",
            fullName = "Alice123",
            withdrawalPin = "",
            boundBankName = null,
            boundBankAccount = null
        )
        assertTrue(WithdrawalProfilePolicy.requiresMandatoryPayoutSetup(missingBoth))

        val missingBankOnly = missingBoth.copy(withdrawalPin = "1234")
        assertTrue(WithdrawalProfilePolicy.requiresMandatoryPayoutSetup(missingBankOnly))

        val missingPinOnly = missingBoth.copy(
            withdrawalPin = "",
            boundBankName = "OPay",
            boundBankAccount = "0123456789"
        )
        assertTrue(WithdrawalProfilePolicy.requiresMandatoryPayoutSetup(missingPinOnly))

        val completeUser = missingBoth.copy(
            fullName = "Alice Johnson",
            withdrawalPin = "1234",
            boundBankName = "OPay",
            boundBankAccount = "0123456789"
        )
        assertFalse(WithdrawalProfilePolicy.requiresMandatoryPayoutSetup(completeUser))

        assertFalse(WithdrawalProfilePolicy.hasValidAccountHolderName(""))
        assertFalse(WithdrawalProfilePolicy.hasValidAccountHolderName("Alice"))
        assertFalse(WithdrawalProfilePolicy.hasValidAccountHolderName("Alice 123"))
        assertTrue(WithdrawalProfilePolicy.hasValidAccountHolderName("Chinedu Okafor"))
        assertTrue(WithdrawalProfilePolicy.hasValidAccountHolderName("Mary-Jane O'Connor"))
    }

    @Test
    fun completeMandatoryPayoutProfile_savesAtomicallyAndBlocksDuplicateNuban() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()

        try {
            val repo = InvestmentRepository(db)
            val alice = User(
                username = "alice",
                passwordHash = "hash",
                fullName = "Alice123",
                withdrawalPin = "",
                boundBankName = null,
                boundBankAccount = null
            )
            val bob = User(
                username = "bob",
                passwordHash = "hash",
                fullName = "Bob Adeyemi",
                withdrawalPin = "9999",
                boundBankName = "OPay",
                boundBankAccount = "0123456789"
            )
            db.userDao().insertUser(alice)
            db.userDao().insertUser(bob)

            // Reject invalid name
            val badNameRes = repo.completeMandatoryPayoutProfile(
                username = "alice",
                fullName = "Alice",
                bankName = "Kuda Bank",
                accountNumber = "9876543210",
                withdrawalPin = "4321",
                confirmPin = "4321"
            )
            assertTrue(badNameRes.isFailure)

            // Reject mismatched PINs
            val badPinRes = repo.completeMandatoryPayoutProfile(
                username = "alice",
                fullName = "Alice Johnson",
                bankName = "Kuda Bank",
                accountNumber = "9876543210",
                withdrawalPin = "4321",
                confirmPin = "4322"
            )
            assertTrue(badPinRes.isFailure)

            // Reject duplicate NUBAN and emit clash record
            var recordedClash: BankFraudClashRecord? = null
            val clashRes = repo.completeMandatoryPayoutProfile(
                username = "alice",
                fullName = "Alice Johnson",
                bankName = "OPay",
                accountNumber = "0123456789",
                withdrawalPin = "4321",
                confirmPin = "4321",
                onClashDetected = { recordedClash = it }
            )
            assertTrue(clashRes.isFailure)
            assertNotNull(recordedClash)
            assertEquals("bob", recordedClash?.primaryUsername)
            assertEquals("alice", recordedClash?.attemptingUsername)

            // Valid setup atomically updates fullName, bank details, and withdrawalPin
            val successRes = repo.completeMandatoryPayoutProfile(
                username = "alice",
                fullName = "  Alice   Johnson ",
                bankName = "Kuda Bank",
                accountNumber = "9876543210",
                withdrawalPin = "4321",
                confirmPin = "4321"
            )
            assertTrue(successRes.isSuccess)

            val updatedAlice = db.userDao().getUserOneShot("alice")!!
            assertEquals("Alice Johnson", updatedAlice.fullName)
            assertEquals("Kuda Bank", updatedAlice.boundBankName)
            assertEquals("9876543210", updatedAlice.boundBankAccount)
            assertEquals("4321", updatedAlice.withdrawalPin)
            assertFalse(WithdrawalProfilePolicy.requiresMandatoryPayoutSetup(updatedAlice))

            // User with existing PIN but missing bank must enter existing PIN
            val charlie = User(
                username = "charlie",
                passwordHash = "hash",
                fullName = "Charlie",
                withdrawalPin = "5678",
                boundBankName = null,
                boundBankAccount = null
            )
            db.userDao().insertUser(charlie)

            val wrongExistingPin = repo.completeMandatoryPayoutProfile(
                username = "charlie",
                fullName = "Charlie Mensah",
                bankName = "GTBank",
                accountNumber = "1122334455",
                withdrawalPin = "0000",
                confirmPin = ""
            )
            assertTrue(wrongExistingPin.isFailure)

            val validExistingPin = repo.completeMandatoryPayoutProfile(
                username = "charlie",
                fullName = "Charlie Mensah",
                bankName = "GTBank",
                accountNumber = "1122334455",
                withdrawalPin = "5678",
                confirmPin = ""
            )
            assertTrue(validExistingPin.isSuccess)
            val updatedCharlie = db.userDao().getUserOneShot("charlie")!!
            assertEquals("Charlie Mensah", updatedCharlie.fullName)
            assertEquals("GTBank", updatedCharlie.boundBankName)
            assertEquals("1122334455", updatedCharlie.boundBankAccount)
            assertFalse(WithdrawalProfilePolicy.requiresMandatoryPayoutSetup(updatedCharlie))
        } finally {
            db.close()
        }
    }

    @Test
    fun mandatoryPayoutSetupOverlay_requiresNameConfirmationBankAndPinBeforeSubmit() {
        val sampleBank = NigerianBankData.banks.first().name
        var submittedName = ""
        var submittedBank = ""
        var submittedAccount = ""
        var submittedPin = ""
        var submittedConfirmPin = ""
        var signOutCount = 0

        val incompleteUser = User(
            username = "newuser",
            passwordHash = "hash",
            fullName = "User123",
            withdrawalPin = "",
            boundBankName = null,
            boundBankAccount = null
        )

        composeTestRule.setContent {
            MyApplicationTheme {
                MandatoryPayoutSetupOverlay(
                    user = incompleteUser,
                    isSubmitting = false,
                    errorMessage = null,
                    onClearError = {},
                    onSignOut = { signOutCount += 1 },
                    onSubmit = { fullName, bankName, accountNumber, withdrawalPin, confirmPin ->
                        submittedName = fullName
                        submittedBank = bankName
                        submittedAccount = accountNumber
                        submittedPin = withdrawalPin
                        submittedConfirmPin = confirmPin
                    }
                )
            }
        }

        composeTestRule.onNodeWithTag("mandatory_payout_setup_overlay").assertIsDisplayed()
        composeTestRule.onNodeWithText("Skip", substring = true, ignoreCase = true).assertDoesNotExist()

        composeTestRule.onNodeWithTag("forced_setup_submit_btn")
            .performScrollTo()
            .assertIsNotEnabled()

        // 1. Update account name & confirm bank match
        composeTestRule.onNodeWithTag("forced_setup_fullname_input")
            .performScrollTo()
            .performTextClearance()
        composeTestRule.onNodeWithTag("forced_setup_fullname_input")
            .performTextInput("Chinedu Okafor")
        composeTestRule.onNodeWithTag("forced_setup_name_confirm_checkbox")
            .performScrollTo()
            .performClick()

        // 2. Select bank and 10-digit NUBAN
        composeTestRule.onNodeWithTag("forced_setup_bank_picker_btn")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(sampleBank).performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("forced_setup_account_num_input")
            .performScrollTo()
            .performTextInput("0123456789")

        // 3. Create matching PINs
        composeTestRule.onNodeWithTag("forced_setup_pin_input")
            .performScrollTo()
            .performTextInput("2468")
        composeTestRule.onNodeWithTag("forced_setup_confirm_pin_input")
            .performScrollTo()
            .performTextInput("2468")

        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("forced_setup_submit_btn")
            .performScrollTo()
            .assertIsEnabled()
            .performClick()

        assertEquals("Chinedu Okafor", submittedName)
        assertEquals(sampleBank, submittedBank)
        assertEquals("0123456789", submittedAccount)
        assertEquals("2468", submittedPin)
        assertEquals("2468", submittedConfirmPin)

        composeTestRule.onNodeWithTag("forced_setup_logout_btn")
            .performScrollTo()
            .performClick()
        assertEquals(1, signOutCount)
    }
}
