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
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppDatabase
import com.example.data.ForgotPasswordHelper
import com.example.data.InvestmentRepository
import com.example.data.User
import com.example.ui.ForgotPasswordStep
import com.example.ui.ForgotPasswordUiState
import com.example.ui.screens.ForgotPasswordDialog
import com.example.ui.screens.PasswordProtectionRulesCard
import com.example.ui.theme.MyApplicationTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp")
class ForgotPasswordWorkflowTest {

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
    fun maskEmailFirstTwoAndLast_masksMiddleWithAsterisksSafely() {
        assertEquals("vi***r@gmail.com", ForgotPasswordHelper.maskEmailFirstTwoAndLast("victor@gmail.com"))
        assertEquals("jo****e@gmail.com", ForgotPasswordHelper.maskEmailFirstTwoAndLast("johndoe@gmail.com"))
        assertEquals("al***e@yahoo.com", ForgotPasswordHelper.maskEmailFirstTwoAndLast("  alice@yahoo.com "))
        assertEquals("s***m@gmail.com", ForgotPasswordHelper.maskEmailFirstTwoAndLast("sam@gmail.com"))
        assertEquals("a***@gmail.com", ForgotPasswordHelper.maskEmailFirstTwoAndLast("ab@gmail.com"))
        assertEquals("***@gmail.com", ForgotPasswordHelper.maskEmailFirstTwoAndLast("a@gmail.com"))
        assertEquals("***", ForgotPasswordHelper.maskEmailFirstTwoAndLast("not-an-email"))
    }

    @Test
    fun matchesFullIdentificationName_handlesSpacingAndCase() {
        assertTrue(ForgotPasswordHelper.matchesFullIdentificationName("Victor  Chukwuma", "  victor chukwuma "))
        assertFalse(ForgotPasswordHelper.matchesFullIdentificationName("Victor Chukwuma", "Victor Ade"))
        assertFalse(ForgotPasswordHelper.matchesFullIdentificationName("Victor Chukwuma", "   "))
        assertFalse(ForgotPasswordHelper.matchesFullIdentificationName("", "Victor Chukwuma"))
    }

    @Test
    fun validateStrongPassword_enforcesEightCharsMixedCaseDigit_andAllowsSymbols() {
        assertNotNull(ForgotPasswordHelper.validateStrongPassword("Short1A"))
        assertNotNull(ForgotPasswordHelper.validateStrongPassword("lowercase123"))
        assertNotNull(ForgotPasswordHelper.validateStrongPassword("UPPERCASE123"))
        assertNotNull(ForgotPasswordHelper.validateStrongPassword("NoDigitsHere"))
        assertNotNull(ForgotPasswordHelper.validateStrongPassword(" ValidPass1"))

        assertNull(ForgotPasswordHelper.validateStrongPassword("ZeloxPass9"))
        assertNull(ForgotPasswordHelper.validateStrongPassword("ZeloxPass9!@#"))

        val withSymbol = ForgotPasswordHelper.evaluatePasswordStrength("ZeloxPass9!")
        assertTrue(withSymbol.isValid)
        assertTrue(withSymbol.hasSpecialChar)

        val withoutSymbol = ForgotPasswordHelper.evaluatePasswordStrength("ZeloxPass9")
        assertTrue(withoutSymbol.isValid)
        assertFalse(withoutSymbol.hasSpecialChar)
    }

    @Test
    fun repository_resetPasswordVerified_updatesCredentialsAndRejectsOldPassword() = runBlocking {
        db.userDao().insertUser(
            User(
                username = "victor99",
                passwordHash = "OldPass123",
                fullName = "Victor Okonkwo",
                email = "victor@gmail.com"
            )
        )
        db.userDao().insertUser(
            User(
                username = "lockeduser",
                passwordHash = "OldPass123",
                fullName = "Locked Person",
                email = "locked@gmail.com",
                isDeactivated = true
            )
        )

        val found = repository.findUserByUsernameNormalized("  @Victor99 ")
        assertNotNull(found)
        assertEquals("victor99", found?.username)

        val weakRes = repository.resetPasswordVerified("victor99", "weak")
        assertTrue(weakRes.isFailure)

        val deactivatedRes = repository.resetPasswordVerified("lockeduser", "StrongPass9")
        assertTrue(deactivatedRes.isFailure)

        val unknownRes = repository.resetPasswordVerified("missinguser", "StrongPass9")
        assertTrue(unknownRes.isFailure)

        val resetRes = repository.resetPasswordVerified("@Victor99", "ZeloxNew9!")
        assertTrue(resetRes.isSuccess)
        assertNull(repository.verifyLogin("victor99", "OldPass123"))
        assertNotNull(repository.verifyLogin("victor99", "ZeloxNew9!"))
    }

    @Test
    fun dialog_step3_displaysMaskedEmailAndValidatesOtpLength() {
        var verifiedOtp = ""

        composeTestRule.setContent {
            MyApplicationTheme {
                ForgotPasswordDialog(
                    state = ForgotPasswordUiState(
                        isOpen = true,
                        step = ForgotPasswordStep.VERIFY_OTP,
                        username = "victor99",
                        maskedEmail = "vi***r@gmail.com",
                        infoMessage = "Check the email connected to this account (vi***r@gmail.com). A 6-digit OTP has been sent to it."
                    ),
                    onLookupUsername = {},
                    onVerifyFullName = {},
                    onVerifyOtp = { verifiedOtp = it },
                    onResendOtp = {},
                    onSubmitNewPassword = { _, _ -> },
                    onBackStep = {},
                    onDismiss = {}
                )
            }
        }

        composeTestRule.onNodeWithTag("forgot_masked_email_text").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("vi***r@gmail.com").assertIsDisplayed()
        composeTestRule.onNodeWithTag("forgot_otp_verify_btn").performScrollTo().assertIsNotEnabled()
        composeTestRule.onNodeWithTag("forgot_otp_input").performScrollTo().performTextInput("482910")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("forgot_otp_verify_btn").performScrollTo().assertIsEnabled()
        composeTestRule.onNodeWithTag("forgot_otp_verify_btn").performClick()
        composeTestRule.waitForIdle()
        assertEquals("482910", verifiedOtp)
    }

    @Test
    fun dialog_step4_enforcesStrongPasswordRulesBeforeEnablingSubmit() {
        var submittedPass = ""
        var submittedConfirm = ""

        composeTestRule.setContent {
            MyApplicationTheme {
                ForgotPasswordDialog(
                    state = ForgotPasswordUiState(
                        isOpen = true,
                        step = ForgotPasswordStep.SET_NEW_PASSWORD,
                        username = "victor99",
                        isOtpVerified = true
                    ),
                    onLookupUsername = {},
                    onVerifyFullName = {},
                    onVerifyOtp = {},
                    onResendOtp = {},
                    onSubmitNewPassword = { p, c ->
                        submittedPass = p
                        submittedConfirm = c
                    },
                    onBackStep = {},
                    onDismiss = {}
                )
            }
        }

        composeTestRule.onNodeWithTag("forgot_password_rules_box").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("forgot_save_password_btn").performScrollTo().assertIsNotEnabled()

        // Weak password keeps save disabled
        composeTestRule.onNodeWithTag("forgot_new_password_input").performScrollTo().performTextInput("short1A")
        composeTestRule.onNodeWithTag("forgot_confirm_password_input").performScrollTo().performTextInput("short1A")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("forgot_save_password_btn").performScrollTo().assertIsNotEnabled()

        // Replace with strong password + matching confirmation
        composeTestRule.onNodeWithTag("forgot_new_password_input").performScrollTo().performTextInput("_Zelox99")
        composeTestRule.onNodeWithTag("forgot_confirm_password_input").performScrollTo().performTextInput("_Zelox99")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("forgot_save_password_btn").performScrollTo().assertIsEnabled()
        composeTestRule.onNodeWithTag("forgot_save_password_btn").performClick()
        composeTestRule.waitForIdle()

        assertEquals("short1A_Zelox99", submittedPass)
        assertEquals("short1A_Zelox99", submittedConfirm)
    }

    @Test
    fun repository_signUp_enforcesStrongPasswordRules() = runBlocking {
        var threwForWeak = false
        try {
            repository.signUp(
                username = "newbie1",
                passwordRaw = "weak12",
                fullName = "Newbie Trader",
                email = "newbie1@gmail.com",
                referralCodeUsed = null
            )
        } catch (e: Exception) {
            threwForWeak = true
            assertTrue(e.message.orEmpty().contains("at least 8 characters"))
        }
        assertTrue(threwForWeak)
        assertNull(repository.getUserOneShot("newbie1"))

        val created = repository.signUp(
            username = "newbie1",
            passwordRaw = "ZeloxNew9!",
            fullName = "Newbie Trader",
            email = "newbie1@gmail.com",
            referralCodeUsed = null
        )
        assertTrue(created)
        assertNotNull(repository.verifyLogin("newbie1", "ZeloxNew9!"))
    }

    @Test
    fun signupRulesCard_displaysPasswordProtectionChecklist() {
        composeTestRule.setContent {
            MyApplicationTheme {
                PasswordProtectionRulesCard(
                    password = "ZeloxUser9",
                    confirmPassword = "ZeloxUser9",
                    testTag = "signup_password_rules_box"
                )
            }
        }

        composeTestRule.onNodeWithTag("signup_password_rules_box").assertIsDisplayed()
        composeTestRule.onNodeWithText("PASSWORD PROTECTION RULES").assertIsDisplayed()
        composeTestRule.onNodeWithText("At least 8 characters").assertIsDisplayed()
        composeTestRule.onNodeWithText("At least one uppercase letter (A-Z)").assertIsDisplayed()
        composeTestRule.onNodeWithText("At least one lowercase letter (a-z)").assertIsDisplayed()
        composeTestRule.onNodeWithText("At least one number (0-9)").assertIsDisplayed()
        composeTestRule.onNodeWithText("Special character (e.g. !@#$, optional)").assertIsDisplayed()
        composeTestRule.onNodeWithText("Passwords match").assertIsDisplayed()
    }
}
