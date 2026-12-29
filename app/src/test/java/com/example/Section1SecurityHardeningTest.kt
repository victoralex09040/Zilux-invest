package com.example

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.AdminAuthPolicy
import com.example.data.AppDatabase
import com.example.data.AuthRateLimiter
import com.example.data.InvestmentRepository
import com.example.data.PasswordHasher
import com.example.data.ReservedUsernamePolicy
import com.example.data.User
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Section1SecurityHardeningTest {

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
    fun passwordHasher_usesRandomSalt_verifiesMatch_rejectsWrongAndMalformed() = runBlocking {
        val h1 = PasswordHasher.hashPasswordAsync("StrongPass123!")
        val h2 = PasswordHasher.hashPasswordAsync("StrongPass123!")

        assertTrue(PasswordHasher.isHashed(h1))
        assertTrue(PasswordHasher.isHashed(h2))
        assertNotEquals("Salted hashes must differ per call", h1, h2)
        assertNotEquals("StrongPass123!", h1)

        assertTrue(PasswordHasher.matches("StrongPass123!", h1))
        assertTrue(PasswordHasher.matches("StrongPass123!", h2))
        assertFalse(PasswordHasher.matches("WrongPass123!", h1))
        assertFalse(PasswordHasher.matches("StrongPass123!", "pbkdf2_sha256\$bad\$format"))
        assertFalse(PasswordHasher.matches("StrongPass123!", ""))

        val legacyResult = PasswordHasher.verifyAndMigrateAsync("LegacyPass9", "LegacyPass9")
        assertTrue(legacyResult.verified)
        assertTrue(legacyResult.needsMigration)
        assertNotNull(legacyResult.upgradedHash)
        assertTrue(PasswordHasher.isHashed(legacyResult.upgradedHash))
        assertTrue(PasswordHasher.matches("LegacyPass9", legacyResult.upgradedHash.orEmpty()))
    }

    @Test
    fun reservedUsernamePolicy_validatesFormatAndBlocksReservedNames() {
        assertNull(ReservedUsernamePolicy.validateNewUsername("chinedu_01"))
        assertNull(ReservedUsernamePolicy.validateNewUsername("ada.ok"))
        assertNull(ReservedUsernamePolicy.validateNewUsername("investor99"))

        assertNotNull(ReservedUsernamePolicy.validateNewUsername("ab"))
        assertNotNull(ReservedUsernamePolicy.validateNewUsername("1user"))
        assertNotNull(ReservedUsernamePolicy.validateNewUsername("user..name"))
        assertNotNull(ReservedUsernamePolicy.validateNewUsername("user__name"))
        assertNotNull(ReservedUsernamePolicy.validateNewUsername("admin"))
        assertNotNull(ReservedUsernamePolicy.validateNewUsername("johnadmin"))
        assertNotNull(ReservedUsernamePolicy.validateNewUsername("my_admin_2"))
        assertNotNull(ReservedUsernamePolicy.validateNewUsername("zelox_support"))
        assertNotNull(ReservedUsernamePolicy.validateNewUsername("official"))
    }

    @Test
    fun adminAuthPolicy_blocksSubstringEscalation_requiresExactOrVerifiedEmail() {
        assertFalse(AdminAuthPolicy.isUserAdminAuthorized("johnadmin", emptyList()))
        assertFalse(AdminAuthPolicy.isUserAdminAuthorized("admin2", emptyList()))
        assertFalse(AdminAuthPolicy.isUserAdminAuthorized("super_admin", emptyList()))
        assertFalse(AdminAuthPolicy.isUserAdminAuthorized("", emptyList()))
        assertFalse(AdminAuthPolicy.isUserAdminAuthorized(null, emptyList()))

        assertTrue(AdminAuthPolicy.isUserAdminAuthorized("admin", emptyList()))
        assertTrue(AdminAuthPolicy.isUserAdminAuthorized("ops_lead", listOf("ops_lead")))
        assertTrue(
            AdminAuthPolicy.isUserAdminAuthorized(
                username = "regularuser",
                explicitAuthorizedUsernames = emptyList(),
                firebaseAuthEmail = "victoralex09040@gmail.com",
                isFirebaseEmailVerified = true
            )
        )
        assertFalse(
            AdminAuthPolicy.isUserAdminAuthorized(
                username = "regularuser",
                explicitAuthorizedUsernames = emptyList(),
                firebaseAuthEmail = "victoralex09040@gmail.com",
                isFirebaseEmailVerified = false
            )
        )
    }

    @Test
    fun adminAuthPolicy_loginOtpExemption_allowsOnlyMainAndAppointedAdmins() {
        val appointedAdmins = listOf("@ops_lead")
        assertTrue(AdminAuthPolicy.isAdminAccountUsername("admin", appointedAdmins))
        assertTrue(AdminAuthPolicy.isAdminAccountUsername("ADMIN", appointedAdmins))
        assertTrue(AdminAuthPolicy.isAdminAccountUsername("ops_lead", appointedAdmins))
        assertTrue(AdminAuthPolicy.isAdminAccountUsername("@Ops_Lead", appointedAdmins))

        assertFalse(AdminAuthPolicy.isAdminAccountUsername("alice", appointedAdmins))
        assertFalse(AdminAuthPolicy.isAdminAccountUsername("johnadmin", appointedAdmins))
        assertFalse(AdminAuthPolicy.isAdminAccountUsername("admin2", appointedAdmins))
        assertFalse(AdminAuthPolicy.isAdminAccountUsername("", appointedAdmins))
        assertFalse(AdminAuthPolicy.isAdminAccountUsername(null, appointedAdmins))
    }

    @Test
    fun authRateLimiter_locksAfterFiveFailures_escalates_throttles_andResetsOnSuccess() {
        var now = 1_000_000L
        val store = mutableMapOf<String, String>()
        val limiter = AuthRateLimiter(
            readString = { store[it] },
            writeString = { k, v -> if (v == null) store.remove(k) else store[k] = v },
            nowMs = { now }
        )

        // First 4 failures warn with remaining tries
        repeat(4) { idx ->
            val gate = limiter.checkAllowed(AuthRateLimiter.Scope.LOGIN, "alice")
            assertTrue(gate.allowed)
            limiter.recordAttemptStarted(AuthRateLimiter.Scope.LOGIN, "alice")

            // Immediate retry inside 1.5s throttle window is blocked
            now += 500L
            assertFalse(limiter.checkAllowed(AuthRateLimiter.Scope.LOGIN, "alice").allowed)

            val fail = limiter.recordFailure(AuthRateLimiter.Scope.LOGIN, "alice", "password")
            assertFalse(fail.lockedOut)
            assertEquals(4 - idx, fail.remainingAttempts)
            now += 2_000L
        }

        // 5th failure triggers 5-minute lockout
        val fifth = limiter.recordFailure(AuthRateLimiter.Scope.LOGIN, "alice", "password")
        assertTrue(fifth.lockedOut)
        assertEquals(300L, fifth.remainingLockSeconds)
        assertTrue(fifth.message.contains("05:00"))
        assertFalse(limiter.checkAllowed(AuthRateLimiter.Scope.LOGIN, "alice").allowed)

        // Advance past 5-minute lockout; next failure locks for 15 minutes
        now += 301_000L
        assertTrue(limiter.checkAllowed(AuthRateLimiter.Scope.LOGIN, "alice").allowed)
        repeat(4) {
            limiter.recordFailure(AuthRateLimiter.Scope.LOGIN, "alice", "password")
            now += 2_000L
        }
        val escalated = limiter.recordFailure(AuthRateLimiter.Scope.LOGIN, "alice", "password")
        assertTrue(escalated.lockedOut)
        assertEquals(900L, escalated.remainingLockSeconds)
        assertTrue(escalated.message.contains("15:00"))

        // Success resets counter and tier
        limiter.recordSuccess(AuthRateLimiter.Scope.LOGIN, "alice")
        assertEquals(0L, limiter.getRemainingLockSeconds(AuthRateLimiter.Scope.LOGIN, "alice"))
        assertTrue(limiter.checkAllowed(AuthRateLimiter.Scope.LOGIN, "alice").allowed)
    }

    @Test
    fun repository_signUpBlocksReservedName_hashesPassword_andMigratesLegacyUser() = runBlocking {
        val blocked = runCatching {
            repository.signUp(
                username = "johnadmin",
                passwordRaw = "StrongPass123",
                fullName = "John Doe",
                email = "john@example.com",
                referralCodeUsed = null
            )
        }
        assertTrue(blocked.isFailure)
        assertTrue(blocked.exceptionOrNull()?.message?.contains("reserved", ignoreCase = true) == true)

        val created = repository.signUp(
            username = "chinedu_01",
            passwordRaw = "StrongPass123",
            fullName = "Chinedu Okafor",
            email = "chinedu@example.com",
            referralCodeUsed = null
        )
        assertTrue(created)
        val stored = repository.getUserOneShot("chinedu_01")
        assertNotNull(stored)
        assertTrue(PasswordHasher.isHashed(stored!!.passwordHash))
        assertNotEquals("StrongPass123", stored.passwordHash)

        // Seed legacy plaintext user and confirm migration on valid login
        db.userDao().insertUser(
            User(
                username = "legacy_user",
                passwordHash = "OldPlain9",
                fullName = "Legacy User",
                email = "legacy@example.com"
            )
        )
        val loginOk = repository.verifyLogin("legacy_user", "OldPlain9")
        assertNotNull(loginOk)
        val migrated = repository.getUserOneShot("legacy_user")
        assertNotNull(migrated)
        assertTrue(PasswordHasher.isHashed(migrated!!.passwordHash))
        assertTrue(PasswordHasher.matches("OldPlain9", migrated.passwordHash))

        // Admin password reset hashes and rejects weak password
        val weakReset = repository.adminUpdateUserPassword("legacy_user", "weak")
        assertTrue(weakReset.isFailure)
        val strongReset = repository.adminUpdateUserPassword("legacy_user", "NewStrong8")
        assertTrue(strongReset.isSuccess)
        val updated = repository.getUserOneShot("legacy_user")
        assertTrue(PasswordHasher.isHashed(updated!!.passwordHash))
        assertTrue(PasswordHasher.matches("NewStrong8", updated.passwordHash))
    }
}
