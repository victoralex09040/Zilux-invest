package com.example

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppDatabase
import com.example.data.InvestmentRepository
import com.example.data.InvestmentTransaction
import com.example.data.NetworkTimeoutConfig
import com.example.data.User
import com.example.data.WithdrawalProfilePolicy
import com.example.ui.screens.RealNameConfirmationDialog
import com.example.ui.theme.MyApplicationTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp")
class RealNameLockAndTimeoutTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var db: AppDatabase
    private lateinit var repository: InvestmentRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = InvestmentRepository(db)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun hasValidAccountHolderName_acceptsRealNamesAndRejectsAliases() {
        assertTrue(WithdrawalProfilePolicy.hasValidAccountHolderName("Chinedu Okafor"))
        assertTrue(WithdrawalProfilePolicy.hasValidAccountHolderName("Mary-Jane O'Connor"))
        assertTrue(WithdrawalProfilePolicy.hasValidAccountHolderName("Ada Lovelace Byron"))
        assertTrue(WithdrawalProfilePolicy.hasValidAccountHolderName("A. J. Bello"))

        assertFalse(WithdrawalProfilePolicy.hasValidAccountHolderName(""))
        assertFalse(WithdrawalProfilePolicy.hasValidAccountHolderName("   "))
        assertFalse(WithdrawalProfilePolicy.hasValidAccountHolderName("Chinedu"))
        assertFalse(WithdrawalProfilePolicy.hasValidAccountHolderName("King_123"))
        assertFalse(WithdrawalProfilePolicy.hasValidAccountHolderName("Big@Boss"))
        assertFalse(WithdrawalProfilePolicy.hasValidAccountHolderName("Ada #1"))
        assertFalse(WithdrawalProfilePolicy.hasValidAccountHolderName("John99 Doe"))
        assertFalse(WithdrawalProfilePolicy.hasValidAccountHolderName("A B"))
    }

    @Test
    fun isFullNameLockedByWithdrawal_checksBankBindTimingAndStatus() {
        val bindTime = 1_700_000_000_000L
        val unboundUser = User(
            username = "chinedu",
            passwordHash = "hash",
            fullName = "Chinedu Okafor",
            boundBankName = null,
            boundBankAccount = null,
            bankBoundAt = 0L
        )
        val boundUser = unboundUser.copy(
            boundBankName = "GTBank",
            boundBankAccount = "0123456789",
            bankBoundAt = bindTime
        )
        val legacyBoundUser = boundUser.copy(bankBoundAt = 0L)
        val adminUser = boundUser.copy(username = "admin")

        fun withdrawal(
            username: String = "chinedu",
            status: String = "APPROVED",
            timestamp: Long = bindTime + 1_000L
        ) = InvestmentTransaction(
            username = username,
            type = "WITHDRAWAL",
            totalAmount = 50.0,
            status = status,
            timestamp = timestamp
        )

        // Unlocked without bound bank
        assertFalse(WithdrawalProfilePolicy.isFullNameLockedByWithdrawal(unboundUser, listOf(withdrawal())))
        // Unlocked after bank bind with no withdrawal
        assertFalse(WithdrawalProfilePolicy.isFullNameLockedByWithdrawal(boundUser, emptyList()))
        // Unlocked when withdrawal happened before bankBoundAt
        assertFalse(
            WithdrawalProfilePolicy.isFullNameLockedByWithdrawal(
                boundUser,
                listOf(withdrawal(timestamp = bindTime - 1_000L))
            )
        )
        // Locked on post-bind PENDING and APPROVED withdrawals
        assertTrue(
            WithdrawalProfilePolicy.isFullNameLockedByWithdrawal(
                boundUser,
                listOf(withdrawal(status = "PENDING", timestamp = bindTime))
            )
        )
        assertTrue(
            WithdrawalProfilePolicy.isFullNameLockedByWithdrawal(
                boundUser,
                listOf(withdrawal(status = "APPROVED", timestamp = bindTime + 5_000L))
            )
        )
        // Unlocked on REJECTED, FAILED, DECLINED
        assertFalse(
            WithdrawalProfilePolicy.isFullNameLockedByWithdrawal(
                boundUser,
                listOf(
                    withdrawal(status = "REJECTED"),
                    withdrawal(status = "FAILED"),
                    withdrawal(status = "DECLINED")
                )
            )
        )
        // Legacy bankBoundAt == 0L user locks if bank details are set and qualifying withdrawal exists
        assertTrue(
            WithdrawalProfilePolicy.isFullNameLockedByWithdrawal(
                legacyBoundUser,
                listOf(withdrawal(status = "APPROVED", timestamp = 1_600_000_000_000L))
            )
        )
        // Ignores admin account and other users' withdrawals
        assertFalse(
            WithdrawalProfilePolicy.isFullNameLockedByWithdrawal(
                adminUser,
                listOf(withdrawal(username = "admin"))
            )
        )
        assertFalse(
            WithdrawalProfilePolicy.isFullNameLockedByWithdrawal(
                boundUser,
                listOf(withdrawal(username = "otheruser"))
            )
        )
    }

    @Test
    fun repository_enforcesRealNameOnSignUpAndLocksAfterWithdrawal() = runBlocking {
        try {
            repository.signUp(
                username = "aliasuser",
                passwordRaw = "StrongPass1",
                fullName = "Ghost",
                email = "ghost@example.com",
                referralCodeUsed = null
            )
            fail("Expected signUp to reject single-word alias name")
        } catch (e: Exception) {
            assertEquals(WithdrawalProfilePolicy.REAL_NAME_VALIDATION_ERROR, e.message)
        }

        val created = repository.signUp(
            username = "adaeze",
            passwordRaw = "StrongPass1",
            fullName = "  Adaeze   Nwosu ",
            email = "adaeze@example.com",
            referralCodeUsed = null
        )
        assertTrue(created)
        assertEquals("Adaeze Nwosu", db.userDao().getUserOneShot("adaeze")?.fullName)

        // Rejects invalid name update
        val invalidUpdate = repository.updateFullName("adaeze", "King_99")
        assertTrue(invalidUpdate.isFailure)
        assertEquals(WithdrawalProfilePolicy.REAL_NAME_VALIDATION_ERROR, invalidUpdate.exceptionOrNull()?.message)

        // Allows update before lock
        val allowedUpdate = repository.updateFullName("adaeze", "Adaeze Okafor")
        assertTrue(allowedUpdate.isSuccess)
        assertEquals("Adaeze Okafor", db.userDao().getUserOneShot("adaeze")?.fullName)

        // Bind bank account and record post-bind APPROVED withdrawal
        val bindTime = 1_750_000_000_000L
        val current = db.userDao().getUserOneShot("adaeze")!!
        db.userDao().updateUser(
            current.copy(
                boundBankName = "Access Bank",
                boundBankAccount = "0123456789",
                withdrawalPin = "1234",
                bankBoundAt = bindTime
            )
        )
        db.transactionDao().insertTransaction(
            InvestmentTransaction(
                username = "adaeze",
                type = "WITHDRAWAL",
                totalAmount = 100.0,
                status = "APPROVED",
                timestamp = bindTime + 60_000L
            )
        )

        // Blocks self-service name change after lock
        val blockedUpdate = repository.updateFullName("adaeze", "Different Name")
        assertTrue(blockedUpdate.isFailure)
        assertEquals(WithdrawalProfilePolicy.NAME_LOCKED_ERROR, blockedUpdate.exceptionOrNull()?.message)

        // Blocks changing locked name via mandatory payout profile, allows keeping same name
        val blockedPayout = repository.completeMandatoryPayoutProfile(
            username = "adaeze",
            fullName = "Different Name",
            bankName = "Access Bank",
            accountNumber = "0123456789",
            withdrawalPin = "1234",
            confirmPin = "1234"
        )
        assertTrue(blockedPayout.isFailure)
        assertEquals(WithdrawalProfilePolicy.NAME_LOCKED_ERROR, blockedPayout.exceptionOrNull()?.message)

        val sameNamePayout = repository.completeMandatoryPayoutProfile(
            username = "adaeze",
            fullName = "Adaeze Okafor",
            bankName = "Access Bank",
            accountNumber = "0123456789",
            withdrawalPin = "1234",
            confirmPin = "1234"
        )
        assertTrue(sameNamePayout.isSuccess)

        // Admin can update locked user's name and triggers notification
        val adminResult = repository.adminUpdateUserFullName("adaeze", "Adaeze  Chukwu")
        assertTrue(adminResult.isSuccess)
        assertEquals("Adaeze Chukwu", db.userDao().getUserOneShot("adaeze")?.fullName)

        val notifications = db.notificationDao().getNotificationsForUserOneShot("adaeze")
        assertTrue(notifications.any { it.title == "Account Name Updated" && it.description.contains("Adaeze Chukwu") })
    }

    @Test
    fun realNameConfirmationDialog_disablesConfirmForFiveSecondsThenEnables() {
        var confirmed = false
        composeTestRule.mainClock.autoAdvance = false

        composeTestRule.setContent {
            MyApplicationTheme {
                RealNameConfirmationDialog(
                    isOpen = true,
                    typedFullName = "  Chinedu   Okafor ",
                    countdownSeconds = 5,
                    onChangeName = {},
                    onConfirm = { confirmed = true }
                )
            }
        }

        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.onNodeWithTag("real_name_confirm_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("real_name_confirm_preview").assertTextContains("Chinedu Okafor")
        composeTestRule.onNodeWithTag("real_name_confirm_btn")
            .assertIsNotEnabled()
            .assertTextContains("Confirm (5s)")

        repeat(5) {
            composeTestRule.mainClock.advanceTimeBy(1_050L)
            composeTestRule.mainClock.advanceTimeByFrame()
        }

        composeTestRule.mainClock.autoAdvance = true
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("real_name_confirm_btn")
            .assertIsEnabled()
            .assertTextContains("Confirm & Continue")
            .performClick()
        composeTestRule.waitForIdle()

        assertTrue(confirmed)
    }

    @Test
    fun realNameConfirmationDialog_changeNameIsEnabledImmediately() {
        var changeClicked = false
        composeTestRule.mainClock.autoAdvance = false

        composeTestRule.setContent {
            MyApplicationTheme {
                RealNameConfirmationDialog(
                    isOpen = true,
                    typedFullName = "Chinedu Okafor",
                    countdownSeconds = 5,
                    onChangeName = { changeClicked = true },
                    onConfirm = {}
                )
            }
        }

        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.onNodeWithTag("real_name_change_btn")
            .assertIsEnabled()
            .performClick()
        composeTestRule.mainClock.advanceTimeByFrame()

        assertTrue(changeClicked)
    }

    @Test
    fun withNetworkTimeout_succeedsWithinDeadlineAndFailsOnTimeout() = runBlocking {
        val fastResult = NetworkTimeoutConfig.withNetworkTimeout(timeoutMs = 500L) {
            "ok"
        }
        assertTrue(fastResult.isSuccess)
        assertEquals("ok", fastResult.getOrNull())

        val slowResult = NetworkTimeoutConfig.withNetworkTimeout(timeoutMs = 50L) {
            delay(500L)
            "late"
        }
        assertTrue(slowResult.isFailure)
        assertEquals(NetworkTimeoutConfig.TIMEOUT_MESSAGE, slowResult.exceptionOrNull()?.message)
    }
}
