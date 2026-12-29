package com.example

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppDatabase
import com.example.data.FirebaseFirestoreManager
import com.example.data.InvestmentPlan
import com.example.data.InvestmentRepository
import com.example.data.InvestmentTransaction
import com.example.data.PortfolioHistory
import com.example.data.SupportMessage
import com.example.data.User
import com.example.data.UserBackup
import com.example.data.UserInvestment
import com.example.ui.face.FaceSignatureCodec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ScalabilityHardeningTest {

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
    fun faceLshBuckets_areDeterministic_boundedAndCollideForSameFace() {
        val baseVec = FloatArray(192) { idx -> if (idx % 3 == 0) 0.45f else -0.22f }
        val nearVec = FloatArray(192) { idx ->
            baseVec[idx] + if (idx % 7 == 0) 0.015f else -0.008f
        }
        val oppositeVec = FloatArray(192) { idx -> -baseVec[idx] }

        val sig1 = FaceSignatureCodec.encodeMobileFaceNet(baseVec)
        val sig2 = FaceSignatureCodec.encodeMobileFaceNet(nearVec)
        val sigOpposite = FaceSignatureCodec.encodeMobileFaceNet(oppositeVec)
        val sigLegacy = FaceSignatureCodec.encode(FloatArray(8) { idx -> baseVec[idx] })

        val buckets1 = FaceSignatureCodec.computeLshBuckets(sig1)
        val buckets1Repeat = FaceSignatureCodec.computeLshBuckets(sig1)
        val buckets2 = FaceSignatureCodec.computeLshBuckets(sig2)
        val bucketsOpposite = FaceSignatureCodec.computeLshBuckets(sigOpposite)
        val bucketsLegacy = FaceSignatureCodec.computeLshBuckets(sigLegacy)

        assertEquals(10, buckets1.size)
        assertTrue(buckets1.size <= 16)
        assertEquals(buckets1, buckets1Repeat)
        assertTrue(buckets1.all { it.startsWith("mfn_t") })
        assertTrue(bucketsLegacy.all { it.startsWith("v1_t") })

        val overlapNear = buckets1.intersect(buckets2.toSet()).size
        assertTrue("Similar faces must share LSH buckets (got $overlapNear)", overlapNear >= 5)

        val overlapOpposite = buckets1.intersect(bucketsOpposite.toSet()).size
        assertEquals(0, overlapOpposite)
    }

    @Test
    fun buildBoundedCloudBackup_capsLargeArraysBelowFirestoreLimit_keepingNewest() {
        val user = User(
            username = "heavyuser",
            passwordHash = "hash",
            fullName = "Heavy Investor",
            email = "heavy@example.com",
            referralCode = "HEAVY123"
        )
        val history = (1..250).map { i ->
            PortfolioHistory(id = i, username = "heavyuser", timestamp = i * 1000L, netWorth = 100.0 + i)
        }
        val messages = (1..180).map { i ->
            SupportMessage(
                id = i,
                username = "heavyuser",
                sender = "USER",
                senderDisplayName = "Heavy Investor",
                messageText = "Message $i",
                timestamp = i * 1000L
            )
        }
        val transactions = (1..450).map { i ->
            InvestmentTransaction(
                id = i,
                username = "heavyuser",
                type = "ROI_CLAIM",
                totalAmount = 5.0,
                timestamp = i * 1000L,
                referenceId = (10_000_000 + i).toString()
            )
        }
        val investments = listOf(
            UserInvestment(
                id = 1,
                username = "heavyuser",
                planId = "p1",
                planName = "Plan 1",
                amount = 50.0,
                dailyPercentage = 5.0,
                durationDays = 10
            )
        )

        val context = ApplicationProvider.getApplicationContext<Application>()
        val manager = FirebaseFirestoreManager(context)
        val bounded = manager.buildBoundedCloudBackup(
            UserBackup(
                user = user,
                investments = investments,
                transactions = transactions,
                portfolioHistory = history,
                supportMessages = messages
            )
        )

        assertEquals(1, bounded.investments.size)
        assertEquals(120, bounded.portfolioHistory.size)
        assertEquals(131_000L, bounded.portfolioHistory.first().timestamp)
        assertEquals(100, bounded.supportMessages?.size)
        assertEquals(81_000L, bounded.supportMessages?.first()?.timestamp)
        assertEquals(300, bounded.transactions.size)
        assertEquals(151_000L, bounded.transactions.first().timestamp)
    }

    @Test
    fun concurrentBuyPlan_preventsDoubleSpendAndGeneratesUniqueRefIds() = runBlocking {
        db.userDao().insertUser(
            User(
                username = "racer",
                passwordHash = "hash",
                fullName = "Racer Investor",
                email = "racer@example.com",
                cashBalance = 30.0,
                referralCode = "RACER111"
            )
        )
        db.investmentPlanDao().insertPlan(
            InvestmentPlan(
                id = "plan_10",
                name = "Starter $10",
                amount = 10.0,
                dailyPercentage = 5.0,
                durationDays = 10,
                description = "Test plan"
            )
        )

        val results = (1..12).map {
            async(Dispatchers.Default) {
                repository.buyPlan("racer", "plan_10")
            }
        }.awaitAll()

        val successes = results.count { it.isSuccess }
        assertEquals("Exactly 3 purchases of $10 must succeed from $30 balance", 3, successes)

        val updatedUser = repository.getUserOneShot("racer")!!
        assertEquals(0.0, updatedUser.cashBalance, 0.001)

        val holdings = db.userInvestmentDao().getInvestmentsForUserOneShot("racer")
        assertEquals(3, holdings.size)

        val txs = repository.getTransactionsForUserOneShot("racer")
        assertEquals(3, txs.size)
        assertEquals(3, txs.map { it.referenceId }.distinct().size)
        assertTrue(txs.all { it.referenceId.length == 8 && it.referenceId.all(Char::isDigit) })
    }

    @Test
    fun concurrentRoiDistribution_paysOncePerDayPerContract() = runBlocking {
        db.userDao().insertUser(
            User(
                username = "roiuser",
                passwordHash = "hash",
                fullName = "Roi Investor",
                email = "roi@example.com",
                cashBalance = 0.0,
                referralCode = "ROI11111"
            )
        )
        val twoDaysAgoMs = System.currentTimeMillis() - (2L * 86_400_000L)
        db.userInvestmentDao().insertInvestment(
            UserInvestment(
                username = "roiuser",
                planId = "plan_100",
                planName = "Apex 100",
                amount = 100.0,
                dailyPercentage = 10.0,
                durationDays = 10,
                purchaseTimestamp = twoDaysAgoMs,
                lastCollectedTimestamp = twoDaysAgoMs,
                daysElapsed = 0,
                totalClaimed = 0.0,
                lastDistributedDate = ""
            )
        )

        val results = (1..8).map {
            async(Dispatchers.Default) {
                repository.checkAndDistributeRoiForUser("roiuser", "00:00")
            }
        }.awaitAll()

        assertTrue(results.all { it.isSuccess })
        val payoutsAcrossThreads = results.sumOf { it.getOrThrow().first }
        assertEquals("Only 2 daily payouts (yesterday + today) must be distributed across all concurrent calls", 2, payoutsAcrossThreads)

        val updatedUser = repository.getUserOneShot("roiuser")!!
        assertEquals(20.0, updatedUser.cashBalance, 0.001)
    }

    @Test
    fun signUp_supportsVerifiedCloudCrossDeviceReferralCode_andRejectsUnknownWhenStrict() = runBlocking {
        val created = repository.signUp(
            username = "invited_user",
            passwordRaw = "StrongPass123",
            fullName = "Invited Investor",
            email = "invited@example.com",
            referralCodeUsed = "cloud999",
            ipAddress = "127.0.0.1",
            verifiedCloudReferralCode = "CLOUD999",
            allowUnverifiedCrossDeviceReferral = false
        )
        assertTrue(created)
        val stored = repository.getUserOneShot("invited_user")
        assertNotNull(stored)
        assertEquals("CLOUD999", stored?.referredBy)

        val strictReject = runCatching {
            repository.signUp(
                username = "bad_ref_user",
                passwordRaw = "StrongPass123",
                fullName = "Bad Ref Investor",
                email = "badref@example.com",
                referralCodeUsed = "BOGUS123",
                ipAddress = "127.0.0.1",
                verifiedCloudReferralCode = null,
                allowUnverifiedCrossDeviceReferral = false
            )
        }
        assertFalse(strictReject.isSuccess)
    }

    @Test
    fun restoreMultipleUsersFromBackup_handlesLargeChunkedBatchesAtomically() = runBlocking {
        val backups = (1..125).map { idx ->
            val uname = "scale_user_$idx"
            UserBackup(
                user = User(
                    username = uname,
                    passwordHash = "hash_$idx",
                    fullName = "Scale User $idx",
                    email = "$uname@example.com",
                    cashBalance = 10.0 + idx,
                    referralCode = "SCAL${idx.toString().padStart(4, '0')}"
                ),
                investments = listOf(
                    UserInvestment(
                        username = uname,
                        planId = "p1",
                        planName = "Starter",
                        amount = 5.0,
                        dailyPercentage = 2.0,
                        durationDays = 5
                    )
                ),
                transactions = listOf(
                    InvestmentTransaction(
                        username = uname,
                        type = "DEPOSIT",
                        totalAmount = 10.0,
                        referenceId = (20_000_000 + idx).toString()
                    )
                ),
                portfolioHistory = emptyList(),
                supportMessages = emptyList()
            )
        }

        repository.restoreMultipleUsersFromBackup(backups)

        val users = repository.getAllUsersOneShot()
        assertEquals(125, users.size)
        val sampleUser = repository.getUserOneShot("scale_user_125")
        assertEquals(135.0, sampleUser?.cashBalance ?: 0.0, 0.001)
        assertEquals(1, db.userInvestmentDao().getInvestmentsForUserOneShot("scale_user_125").size)
        assertEquals(1, repository.getTransactionsForUserOneShot("scale_user_125").size)
    }
}
