package com.example

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppDatabase
import com.example.data.InvestmentRepository
import com.example.data.MissionSubmissionStatus
import com.example.data.RewardMission
import com.example.data.RewardMissionCodec
import com.example.data.RewardSubmission
import com.example.data.User
import com.example.notifications.PersonalAlertDiffEngine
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
class RewardMissionsWorkflowTest {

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

    private suspend fun seedUser(username: String = "alice", cashBalance: Double = 100.0): User {
        val user = User(
            username = username,
            passwordHash = "pass123",
            fullName = "Alice Tester",
            email = "$username@zelox.test",
            cashBalance = cashBalance
        )
        db.userDao().insertUser(user)
        return user
    }

    private suspend fun seedMission(
        missionId: String = "MIS_1",
        screenshotsRequired: Boolean = true,
        rewardAmount: Double = 25.0
    ): RewardMission {
        val mission = RewardMission(
            missionId = missionId,
            title = "Join Official Zelox Channel",
            description = "Join Telegram and share your handle.",
            inputPrompt = "Enter your Telegram @handle",
            screenshotsRequired = screenshotsRequired,
            rewardAmount = rewardAmount,
            isActive = true,
            createdAt = 1000L,
            updatedAt = 1000L
        )
        repository.upsertMission(mission)
        return mission
    }

    @Test
    fun codec_clampsMaxTwoScreenshots_andRoundTripsMissions() {
        val encodedShots = RewardMissionCodec.encodeScreenshots(
            listOf("data:image/jpeg;base64,AAA", "data:image/jpeg;base64,BBB", "data:image/jpeg;base64,CCC")
        )
        val decodedShots = RewardMissionCodec.decodeScreenshots(encodedShots)
        assertEquals(2, decodedShots.size)
        assertEquals("data:image/jpeg;base64,AAA", decodedShots[0])
        assertEquals("data:image/jpeg;base64,BBB", decodedShots[1])

        val mission = RewardMission(
            missionId = "MIS_99",
            title = "Test Task",
            description = "Desc",
            inputPrompt = "Put link",
            screenshotsRequired = false,
            rewardAmount = 12.5
        )
        val json = RewardMissionCodec.encodeMissions(listOf(mission))
        val parsed = RewardMissionCodec.decodeMissions(json)
        assertEquals(1, parsed.size)
        assertEquals("MIS_99", parsed[0].missionId)
        assertEquals(12.5, parsed[0].rewardAmount, 0.001)
    }

    @Test
    fun workflow_submit_openSetsPending_leavePendingKeepsShots_approveCreditsMainBalanceAndDeletesShots() = runBlocking {
        seedUser("alice", cashBalance = 100.0)
        val mission = seedMission("MIS_APPROVE", screenshotsRequired = true, rewardAmount = 25.0)

        // Missing required screenshot fails
        val failedNoShot = repository.submitMissionProof(
            username = "alice",
            mission = mission,
            responseText = "@alice_tg",
            screenshotDataUrls = emptyList()
        )
        assertTrue(failedNoShot.isFailure)

        // Valid submit starts at SUBMITTED with 2 screenshots preserved
        val submitted = repository.submitMissionProof(
            username = "alice",
            mission = mission,
            responseText = "@alice_tg",
            screenshotDataUrls = listOf("data:image/jpeg;base64,SHOT1", "data:image/jpeg;base64,SHOT2")
        ).getOrThrow()
        assertEquals(MissionSubmissionStatus.SUBMITTED.code, submitted.status)
        assertEquals(2, RewardMissionCodec.decodeScreenshots(submitted.screenshotsJson).size)
        assertFalse(submitted.screenshotsCleared)

        // Opening submission by admin automatically flips SUBMITTED -> PENDING & alerts user
        val opened = repository.markMissionSubmissionPendingOnAdminOpen(submitted.submissionId).getOrThrow()
        assertNotNull(opened)
        assertEquals(MissionSubmissionStatus.PENDING.code, opened!!.status)
        val userAlertsAfterOpen = repository.getNotificationsForUserOneShot("alice")
        assertTrue(userAlertsAfterOpen.any { it.title.contains("Pending Review", ignoreCase = true) })

        // Leave on Pending preserves uploaded screenshots
        val leftPending = repository.leaveMissionSubmissionPending(
            submissionId = submitted.submissionId,
            adminNote = "Checking channel list"
        ).getOrThrow()
        assertEquals(MissionSubmissionStatus.PENDING.code, leftPending.status)
        assertFalse(leftPending.screenshotsCleared)
        assertEquals(2, RewardMissionCodec.decodeScreenshots(leftPending.screenshotsJson).size)

        // Approve credits Main Cash Balance, creates TASK_REWARD tx, and deletes uploaded screenshots
        val approved = repository.approveMissionSubmission(
            submissionId = submitted.submissionId,
            adminNote = "Verified!"
        ).getOrThrow()
        assertEquals(MissionSubmissionStatus.APPROVED.code, approved.status)
        assertTrue(approved.payoutCredited)
        assertTrue(approved.screenshotsCleared)
        assertEquals("[]", approved.screenshotsJson)
        assertTrue(RewardMissionCodec.decodeScreenshots(approved.screenshotsJson).isEmpty())

        val updatedUser = repository.getUserOneShot("alice")!!
        assertEquals(125.0, updatedUser.cashBalance, 0.001)

        val userTxs = repository.getTransactionsForUserOneShot("alice")
        assertTrue(userTxs.any { it.type == "TASK_REWARD" && it.planId == "MIS_APPROVE" && it.totalAmount == 25.0 })
    }

    @Test
    fun workflow_rejectClearsScreenshots_andRespectsResubmitRestrictionToggle() = runBlocking {
        seedUser("bob", cashBalance = 50.0)
        val missionOpenRetry = seedMission("MIS_RETRY", screenshotsRequired = false, rewardAmount = 10.0)
        val missionRestricted = seedMission("MIS_RESTRICT", screenshotsRequired = false, rewardAmount = 15.0)

        // Submit & reject WITHOUT restriction -> screenshots deleted, user CAN resubmit
        val sub1 = repository.submitMissionProof(
            username = "bob",
            mission = missionOpenRetry,
            responseText = "Wrong link",
            screenshotDataUrls = listOf("data:image/jpeg;base64,ONE")
        ).getOrThrow()

        val rejectedAllowRetry = repository.rejectMissionSubmission(
            submissionId = sub1.submissionId,
            adminNote = "Please share full URL",
            restrictResubmit = false
        ).getOrThrow()
        assertEquals(MissionSubmissionStatus.REJECTED.code, rejectedAllowRetry.status)
        assertFalse(rejectedAllowRetry.isResubmitRestricted)
        assertTrue(rejectedAllowRetry.screenshotsCleared)
        assertEquals("[]", rejectedAllowRetry.screenshotsJson)

        val retrySub = repository.submitMissionProof(
            username = "bob",
            mission = missionOpenRetry,
            responseText = "https://zelox.example/proof",
            screenshotDataUrls = emptyList()
        ).getOrThrow()
        assertEquals(2, retrySub.attemptCount)
        assertEquals(MissionSubmissionStatus.SUBMITTED.code, retrySub.status)

        // Submit & reject WITH restriction -> screenshots deleted, user BLOCKED from resubmitting
        val sub2 = repository.submitMissionProof(
            username = "bob",
            mission = missionRestricted,
            responseText = "Fake entry",
            screenshotDataUrls = listOf("data:image/jpeg;base64,TWO")
        ).getOrThrow()

        val rejectedRestricted = repository.rejectMissionSubmission(
            submissionId = sub2.submissionId,
            adminNote = "Abusive submission",
            restrictResubmit = true
        ).getOrThrow()
        assertEquals(MissionSubmissionStatus.REJECTED.code, rejectedRestricted.status)
        assertTrue(rejectedRestricted.isResubmitRestricted)
        assertTrue(rejectedRestricted.screenshotsCleared)
        assertEquals("[]", rejectedRestricted.screenshotsJson)

        val blockedRetry = repository.submitMissionProof(
            username = "bob",
            mission = missionRestricted,
            responseText = "Second try",
            screenshotDataUrls = emptyList()
        )
        assertTrue(blockedRetry.isFailure)
    }

    @Test
    fun alertDiffEngine_emitsAlertsForPendingApprovedAndRestrictedRejected() {
        val localSubmitted = RewardSubmission(
            submissionId = "MSUB_M1_alice",
            missionId = "M1",
            missionTitle = "Telegram Task",
            username = "alice",
            rewardAmount = 20.0,
            inputPromptSnapshot = "Handle",
            userResponseText = "@alice",
            status = MissionSubmissionStatus.SUBMITTED.code,
            updatedAt = 1000L
        )
        val remotePending = localSubmitted.copy(
            status = MissionSubmissionStatus.PENDING.code,
            updatedAt = 2000L
        )
        val pendingEvents = PersonalAlertDiffEngine.detectMissionSubmissionDiffEvents(
            localSubmissions = listOf(localSubmitted),
            remoteSubmissions = listOf(remotePending)
        )
        assertEquals(1, pendingEvents.size)
        assertTrue(pendingEvents.first().title.contains("Pending Review", ignoreCase = true))

        val remoteApproved = remotePending.copy(
            status = MissionSubmissionStatus.APPROVED.code,
            payoutCredited = true,
            screenshotsCleared = true,
            screenshotsJson = "[]",
            updatedAt = 3000L
        )
        val approvedEvents = PersonalAlertDiffEngine.detectMissionSubmissionDiffEvents(
            localSubmissions = listOf(remotePending),
            remoteSubmissions = listOf(remoteApproved)
        )
        assertEquals(1, approvedEvents.size)
        assertTrue(approvedEvents.first().description.contains("Main Cash Balance"))

        val remoteRestrictedReject = remotePending.copy(
            status = MissionSubmissionStatus.REJECTED.code,
            isResubmitRestricted = true,
            screenshotsCleared = true,
            screenshotsJson = "[]",
            adminNote = "Invalid proof",
            updatedAt = 3500L
        )
        val rejectEvents = PersonalAlertDiffEngine.detectMissionSubmissionDiffEvents(
            localSubmissions = listOf(remotePending),
            remoteSubmissions = listOf(remoteRestrictedReject)
        )
        assertEquals(1, rejectEvents.size)
        assertTrue(rejectEvents.first().description.contains("restricted", ignoreCase = true))
    }

    @Test
    fun filterAvailableUnattemptedMissions_removesAllAttemptedTasksIncludingRejectedAndApproved() {
        val missions = listOf(
            RewardMission("M_NEW", "Unattempted Active", "D", "P", false, 5.0, isActive = true),
            RewardMission("M_SUB", "Submitted Task", "D", "P", false, 5.0, isActive = true),
            RewardMission("M_PEN", "Pending Task", "D", "P", false, 5.0, isActive = true),
            RewardMission("M_APP", "Approved Task", "D", "P", false, 5.0, isActive = true),
            RewardMission("M_REJ_RETRY", "Rejected Retryable", "D", "P", false, 5.0, isActive = true),
            RewardMission("M_REJ_LOCK", "Rejected Restricted", "D", "P", false, 5.0, isActive = true),
            RewardMission("M_PAUSED", "Paused Active False", "D", "P", false, 5.0, isActive = false)
        )

        val submissions = listOf(
            RewardSubmission("S1", "M_SUB", "Submitted Task", "alice", 5.0, "P", "ok", status = MissionSubmissionStatus.SUBMITTED.code),
            RewardSubmission("S2", "M_PEN", "Pending Task", "alice", 5.0, "P", "ok", status = MissionSubmissionStatus.PENDING.code),
            RewardSubmission("S3", "M_APP", "Approved Task", "alice", 5.0, "P", "ok", status = MissionSubmissionStatus.APPROVED.code, payoutCredited = true),
            RewardSubmission("S4", "M_REJ_RETRY", "Rejected Retryable", "alice", 5.0, "P", "bad", status = MissionSubmissionStatus.REJECTED.code, isResubmitRestricted = false),
            RewardSubmission("S5", "M_REJ_LOCK", "Rejected Restricted", "alice", 5.0, "P", "bad", status = MissionSubmissionStatus.REJECTED.code, isResubmitRestricted = true)
        )

        val available = RewardMissionCodec.filterAvailableUnattemptedMissions(missions, submissions)
        assertEquals(1, available.size)
        assertEquals("M_NEW", available.first().missionId)
    }
}
