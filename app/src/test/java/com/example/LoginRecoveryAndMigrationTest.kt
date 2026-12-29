package com.example

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.AdminAuthPolicy
import com.example.data.AppDatabase
import com.example.data.GatewayBackupReconciler
import com.example.data.InvestmentRepository
import com.example.data.PasswordHasher
import com.example.data.User
import com.example.data.UserBackup
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
class LoginRecoveryAndMigrationTest {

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
    fun verifyLogin_matchesMixedCaseLegacyEmailAndUsername_andMigratesToHashedPassword() = runBlocking {
        db.userDao().insertUser(
            User(
                username = "ChineduOk",
                passwordHash = "LegacySecret9",
                fullName = "Chinedu Okafor",
                email = "Chinedu.Ok@Gmail.com"
            )
        )

        val byMixedEmail = repository.verifyLogin("  chinedu.ok@gmail.com  ", "LegacySecret9")
        assertNotNull(byMixedEmail)
        assertTrue(PasswordHasher.isHashed(byMixedEmail!!.passwordHash))

        val storedAfterMigration = repository.getUserOneShot("ChineduOk")
        assertNotNull(storedAfterMigration)
        assertTrue(PasswordHasher.isHashed(storedAfterMigration!!.passwordHash))

        val byMixedUsername = repository.verifyLogin("@chineduok", "LegacySecret9")
        assertNotNull(byMixedUsername)

        val wrongPass = repository.verifyLogin("chineduok", "WrongPass9")
        assertNull(wrongPass)
    }

    @Test
    fun verifyLogin_rejectsUnconfiguredEmptyPasswordAccount() = runBlocking {
        db.userDao().insertUser(
            User(
                username = "admin",
                passwordHash = "",
                fullName = "Master Administrator",
                email = "victoralex09040@gmail.com"
            )
        )

        assertNull(repository.verifyLogin("admin", ""))
        assertNull(repository.verifyLogin("admin", "anything"))
    }

    @Test
    fun gatewayReconciler_neverDowngradesHashedPasswordToStalePlaintext() = runBlocking {
        val hashed = PasswordHasher.hashPasswordAsync("StrongPass99")
        val existingLocal = User(
            username = "alice",
            passwordHash = hashed,
            fullName = "Alice Doe",
            email = "alice@example.com"
        )
        val staleCloudBackup = UserBackup(
            user = existingLocal.copy(passwordHash = "OldPlain99"),
            investments = emptyList(),
            transactions = emptyList(),
            portfolioHistory = emptyList()
        )

        val reconciled = GatewayBackupReconciler.reconcile(
            targetUsername = "alice",
            backup = staleCloudBackup,
            existingUser = existingLocal,
            existingTxs = emptyList()
        )

        assertEquals(hashed, reconciled.userToSave.passwordHash)
        assertTrue(PasswordHasher.matches("StrongPass99", reconciled.userToSave.passwordHash))
        assertFalse(PasswordHasher.matches("OldPlain99", reconciled.userToSave.passwordHash))
    }

    @Test
    fun gatewayReconciler_acceptsNewerCloudHashedPasswordAndKeepsHashWhenCloudBlank() = runBlocking {
        val oldHash = PasswordHasher.hashPasswordAsync("OldStrong1")
        val newHash = PasswordHasher.hashPasswordAsync("NewStrong2")
        val existingLocal = User(
            username = "bob",
            passwordHash = oldHash,
            fullName = "Bob Ray",
            email = "bob@example.com"
        )

        val resetCloudBackup = UserBackup(
            user = existingLocal.copy(passwordHash = newHash),
            investments = emptyList(),
            transactions = emptyList(),
            portfolioHistory = emptyList()
        )
        val reconciledReset = GatewayBackupReconciler.reconcile(
            targetUsername = "bob",
            backup = resetCloudBackup,
            existingUser = existingLocal,
            existingTxs = emptyList()
        )
        assertEquals(newHash, reconciledReset.userToSave.passwordHash)
        assertTrue(PasswordHasher.matches("NewStrong2", reconciledReset.userToSave.passwordHash))

        val blankCloudBackup = UserBackup(
            user = existingLocal.copy(passwordHash = ""),
            investments = emptyList(),
            transactions = emptyList(),
            portfolioHistory = emptyList()
        )
        val reconciledBlank = GatewayBackupReconciler.reconcile(
            targetUsername = "bob",
            backup = blankCloudBackup,
            existingUser = existingLocal,
            existingTxs = emptyList()
        )
        assertEquals(oldHash, reconciledBlank.userToSave.passwordHash)
    }

    @Test
    fun seedAndEmailLookup_keepAdminSeparateFromPersonalAccount() = runBlocking {
        db.userDao().insertUser(
            User(
                username = "admin",
                passwordHash = "",
                fullName = "Master Administrator",
                email = AdminAuthPolicy.PRIMARY_ADMIN_EMAIL,
                cashBalance = 1_000_000.0
            )
        )
        db.userDao().insertUser(
            User(
                username = "vickzy",
                passwordHash = PasswordHasher.hashPasswordAsync("MyRealPass9"),
                fullName = "Victor Alex",
                email = AdminAuthPolicy.PRIMARY_ADMIN_EMAIL,
                cashBalance = 42.50
            )
        )

        repository.seedMockMarketPlansIfNeeded()
        val storedAdmin = repository.getUserOneShot("admin")
        assertNotNull(storedAdmin)
        assertEquals("admin@zelox.com", storedAdmin!!.email)
        assertEquals(1_000_000.0, storedAdmin.cashBalance, 0.001)

        val resolvedByEmail = repository.findUserByEmailOrUsernameNormalized(AdminAuthPolicy.PRIMARY_ADMIN_EMAIL)
        assertNotNull(resolvedByEmail)
        assertEquals("vickzy", resolvedByEmail!!.username)
        assertEquals(42.50, resolvedByEmail.cashBalance, 0.001)

        val resolvedAdminByUsername = repository.findUserByEmailOrUsernameNormalized("admin")
        assertNotNull(resolvedAdminByUsername)
        assertEquals("admin", resolvedAdminByUsername!!.username)
    }

    @Test
    fun gatewayReconciler_keepsAdminAndPersonalAccountEmailsSeparate() = runBlocking {
        val existingAdmin = User(
            username = "admin",
            passwordHash = "",
            fullName = "Master Administrator",
            email = "admin@zelox.com",
            cashBalance = 1_000_000.0
        )
        val adminBackup = UserBackup(
            user = existingAdmin,
            investments = emptyList(),
            transactions = emptyList(),
            portfolioHistory = emptyList()
        )
        val reconciledAdmin = GatewayBackupReconciler.reconcile(
            targetUsername = "admin",
            backup = adminBackup,
            existingUser = existingAdmin,
            existingTxs = emptyList()
        )
        assertEquals("admin@zelox.com", reconciledAdmin.userToSave.email)

        val personalUser = User(
            username = "vickzy",
            passwordHash = "",
            fullName = "Victor Alex",
            email = AdminAuthPolicy.PRIMARY_ADMIN_EMAIL,
            cashBalance = 42.50
        )
        val personalBackup = UserBackup(
            user = personalUser,
            investments = emptyList(),
            transactions = emptyList(),
            portfolioHistory = emptyList()
        )
        val reconciledPersonal = GatewayBackupReconciler.reconcile(
            targetUsername = "vickzy",
            backup = personalBackup,
            existingUser = personalUser,
            existingTxs = emptyList()
        )
        assertEquals(AdminAuthPolicy.PRIMARY_ADMIN_EMAIL, reconciledPersonal.userToSave.email)
        assertEquals(42.50, reconciledPersonal.userToSave.cashBalance, 0.001)
    }
}
