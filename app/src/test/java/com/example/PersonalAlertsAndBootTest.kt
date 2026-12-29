package com.example

import android.content.Intent
import com.example.data.DisputeStatus
import com.example.data.InvestmentTransaction
import com.example.data.SupportMessage
import com.example.data.TransactionReport
import com.example.data.User
import com.example.data.UserBackup
import com.example.notifications.AlertPayloadHelper
import com.example.notifications.PersonalAlertDiffEngine
import com.example.notifications.ZeloxBootReceiver
import com.example.notifications.ZeloxNotificationHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonalAlertsAndBootTest {

    private fun baseUser(
        username: String = "alice",
        isWithdrawalActivated: Boolean = false,
        isWithdrawalLocked: Boolean = false
    ) = User(
        username = username,
        passwordHash = "pass123",
        fullName = "Alice Tester",
        email = "alice@zelox.test",
        cashBalance = 250.0,
        isWithdrawalActivated = isWithdrawalActivated,
        isWithdrawalLocked = isWithdrawalLocked
    )

    @Test
    fun detectBackupDiffEvents_skipsBaselineWhenLocalUserNull() {
        val remote = UserBackup(
            user = baseUser(),
            investments = emptyList(),
            transactions = listOf(
                InvestmentTransaction(
                    id = 1,
                    username = "alice",
                    type = "DEPOSIT",
                    totalAmount = 100.0,
                    status = "APPROVED",
                    referenceId = "12345678"
                )
            ),
            portfolioHistory = emptyList()
        )
        val events = PersonalAlertDiffEngine.detectBackupDiffEvents(
            localUser = null,
            localTransactions = emptyList(),
            localSupportMessages = emptyList(),
            remoteBackup = remote
        )
        assertTrue(events.isEmpty())
    }

    @Test
    fun detectBackupDiffEvents_detectsDepositApprovalAndRejection() {
        val localUser = baseUser()
        val localTxs = listOf(
            InvestmentTransaction(
                id = 10,
                username = "alice",
                type = "DEPOSIT",
                totalAmount = 150.0,
                status = "PENDING",
                referenceId = "10000001",
                timestamp = 1000L
            ),
            InvestmentTransaction(
                id = 11,
                username = "alice",
                type = "DEPOSIT",
                totalAmount = 80.0,
                status = "PENDING",
                referenceId = "10000002",
                timestamp = 2000L
            )
        )
        val remoteTxs = listOf(
            localTxs[0].copy(status = "APPROVED"),
            localTxs[1].copy(status = "REJECTED")
        )
        val events = PersonalAlertDiffEngine.detectBackupDiffEvents(
            localUser = localUser,
            localTransactions = localTxs,
            localSupportMessages = emptyList(),
            remoteBackup = UserBackup(localUser, emptyList(), remoteTxs, emptyList())
        )

        assertEquals(2, events.size)
        assertTrue(events.any { it.category == "DEPOSIT" && it.title.contains("Approved", ignoreCase = true) && it.description.contains("150.00") })
        assertTrue(events.any { it.category == "DEPOSIT" && it.title.contains("Rejected", ignoreCase = true) && it.description.contains("80.00") })
    }

    @Test
    fun detectBackupDiffEvents_detectsAllWithdrawalTransitions() {
        val localUser = baseUser()
        val localTxs = listOf(
            InvestmentTransaction(
                id = 20,
                username = "alice",
                type = "WITHDRAWAL",
                planId = "GATEWAY_PENDING_REVIEW",
                totalAmount = 120.0,
                status = "PENDING",
                paymentTransactionId = "gw_w_1",
                referenceId = "20000001"
            ),
            InvestmentTransaction(
                id = 21,
                username = "alice",
                type = "WITHDRAWAL",
                totalAmount = 90.0,
                status = "PENDING",
                referenceId = "20000002"
            ),
            InvestmentTransaction(
                id = 22,
                username = "alice",
                type = "WITHDRAWAL",
                totalAmount = 45.0,
                status = "PENDING",
                referenceId = "20000003"
            )
        )
        val remoteTxs = listOf(
            localTxs[0].copy(planId = "GATEWAY_PROCESSING"),
            localTxs[1].copy(status = "APPROVED"),
            localTxs[2].copy(status = "REJECTED"),
            InvestmentTransaction(
                id = 23,
                username = "alice",
                type = "WITHDRAWAL",
                totalAmount = 60.0,
                status = "PENDING",
                referenceId = "20000004"
            )
        )

        val events = PersonalAlertDiffEngine.detectBackupDiffEvents(
            localUser = localUser,
            localTransactions = localTxs,
            localSupportMessages = emptyList(),
            remoteBackup = UserBackup(localUser, emptyList(), remoteTxs, emptyList())
        )

        assertEquals(4, events.size)
        assertTrue(events.any { it.title == "Withdrawal Processing" && it.description.contains("120.00") })
        assertTrue(events.any { it.title.contains("Withdrawal Approved", ignoreCase = true) && it.description.contains("90.00") })
        assertTrue(events.any { it.title.contains("Withdrawal Rejected", ignoreCase = true) && it.description.contains("45.00") })
        assertTrue(events.any { it.title == "Withdrawal Pending Review" && it.description.contains("60.00") })
    }

    @Test
    fun detectBackupDiffEvents_detectsActivationLockSupportRepliesAndRewards() {
        val localUser = baseUser(isWithdrawalActivated = false, isWithdrawalLocked = false)
        val remoteUser = localUser.copy(
            isWithdrawalActivated = true,
            isWithdrawalLocked = true,
            withdrawalLockReason = "Audit check"
        )
        val remoteMsgs = listOf(
            SupportMessage(
                id = 1,
                username = "alice",
                sender = "USER",
                senderDisplayName = "Alice",
                messageText = "Hello support",
                timestamp = 1000L,
                isReadByUser = true
            ),
            SupportMessage(
                id = 2,
                username = "alice",
                sender = "ADMIN",
                senderDisplayName = "Zelox Support Desk",
                messageText = "Your deposit verification is complete.",
                timestamp = 2000L,
                isReadByUser = false
            )
        )
        val remoteTxs = listOf(
            InvestmentTransaction(
                id = 30,
                username = "alice",
                type = "REFERRAL_BONUS",
                totalAmount = 25.0,
                status = "APPROVED",
                referenceId = "30000001"
            )
        )

        val events = PersonalAlertDiffEngine.detectBackupDiffEvents(
            localUser = localUser,
            localTransactions = emptyList(),
            localSupportMessages = emptyList(),
            remoteBackup = UserBackup(remoteUser, emptyList(), remoteTxs, emptyList(), remoteMsgs)
        )

        assertTrue(events.any { it.eventKey == "user_withdrawal_activated" })
        assertTrue(events.any { it.title == "Withdrawal Access Restricted" && it.description.contains("Audit check") })
        assertTrue(events.any { it.category == "SUPPORT" && it.title.contains("Zelox Support Desk") })
        assertTrue(events.any { it.title.contains("Referral Commission") && it.description.contains("25.00") })
    }

    @Test
    fun detectReportDiffEvents_detectsDisputeProgressionAndAdminNotes() {
        val baseReport = TransactionReport(
            reportId = "RPT_12345678",
            referenceId = "12345678",
            transactionId = 1,
            username = "alice",
            transactionType = "DEPOSIT",
            totalAmount = 200.0,
            reason = "Delayed credit",
            disputeStatus = DisputeStatus.LOGGED.code,
            adminNote = "",
            reportedAt = 1000L,
            updatedAt = 1000L
        )

        val noChangeEvents = PersonalAlertDiffEngine.detectReportDiffEvents(
            localReports = listOf(baseReport),
            remoteReports = listOf(baseReport)
        )
        assertTrue(noChangeEvents.isEmpty())

        val underReviewReport = baseReport.copy(
            disputeStatus = DisputeStatus.UNDER_REVIEW.code,
            updatedAt = 2000L
        )
        val reviewEvents = PersonalAlertDiffEngine.detectReportDiffEvents(
            localReports = listOf(baseReport),
            remoteReports = listOf(underReviewReport)
        )
        assertEquals(1, reviewEvents.size)
        assertTrue(reviewEvents[0].title.contains("Dispute Under Review"))
        assertTrue(reviewEvents[0].title.contains("12345678"))

        val completedReport = underReviewReport.copy(
            disputeStatus = DisputeStatus.DISPUTE_COMPLETED.code,
            adminNote = "Credited manually after bank confirmation",
            updatedAt = 3000L
        )
        val completedEvents = PersonalAlertDiffEngine.detectReportDiffEvents(
            localReports = listOf(underReviewReport),
            remoteReports = listOf(completedReport)
        )
        assertEquals(1, completedEvents.size)
        assertTrue(completedEvents[0].title.contains("Dispute Completed"))
        assertTrue(completedEvents[0].description.contains("Credited manually"))
    }

    @Test
    fun bootReceiver_validatesSupportedBootAndPackageReplacedActions() {
        assertTrue(ZeloxBootReceiver.isSupportedBootAction(Intent.ACTION_BOOT_COMPLETED))
        assertTrue(ZeloxBootReceiver.isSupportedBootAction(Intent.ACTION_MY_PACKAGE_REPLACED))
        assertTrue(ZeloxBootReceiver.isSupportedBootAction("android.intent.action.QUICKBOOT_POWERON"))
        assertTrue(ZeloxBootReceiver.isSupportedBootAction("com.htc.intent.action.QUICKBOOT_POWERON"))
        assertFalse(ZeloxBootReceiver.isSupportedBootAction(null))
        assertFalse(ZeloxBootReceiver.isSupportedBootAction(Intent.ACTION_AIRPLANE_MODE_CHANGED))
    }

    @Test
    fun targetedFcmAndChannelRouting_matchExpectedPolicies() {
        assertEquals(null, AlertPayloadHelper.resolveTargetUserForFcmData(mapOf("title" to "Global")))
        assertEquals("alice", AlertPayloadHelper.resolveTargetUserForFcmData(mapOf("targetUser" to " Alice ")))
        assertTrue(AlertPayloadHelper.shouldDeliverFcmToActiveUser(null, null))
        assertTrue(AlertPayloadHelper.shouldDeliverFcmToActiveUser("alice", "ALICE"))
        assertFalse(AlertPayloadHelper.shouldDeliverFcmToActiveUser("alice", "bob"))
        assertFalse(AlertPayloadHelper.shouldDeliverFcmToActiveUser("alice", null))

        assertEquals(ZeloxNotificationHelper.CHANNEL_BROADCAST_ALERTS, ZeloxNotificationHelper.channelForCategory("GLOBAL"))
        assertEquals(ZeloxNotificationHelper.CHANNEL_ROI_UPDATES, ZeloxNotificationHelper.channelForCategory("ROI"))
        assertEquals(ZeloxNotificationHelper.CHANNEL_ACCOUNT_ALERTS, ZeloxNotificationHelper.channelForCategory("DEPOSIT"))
        assertEquals(ZeloxNotificationHelper.CHANNEL_ACCOUNT_ALERTS, ZeloxNotificationHelper.channelForCategory("WITHDRAW"))
        assertEquals(ZeloxNotificationHelper.CHANNEL_ACCOUNT_ALERTS, ZeloxNotificationHelper.channelForCategory("SUPPORT"))
    }

    @Test
    fun backgroundRunStatus_resolvesAlreadyActivatedOptimizedAndRestricted() {
        assertEquals(
            com.example.notifications.BackgroundRunStatus.ALREADY_ACTIVATED,
            com.example.notifications.BackgroundOptimizationHelper.resolveBackgroundRunStatus(
                ignoringBatteryOptimizations = true,
                backgroundRestricted = false
            )
        )
        assertEquals(
            com.example.notifications.BackgroundRunStatus.BATTERY_OPTIMIZED,
            com.example.notifications.BackgroundOptimizationHelper.resolveBackgroundRunStatus(
                ignoringBatteryOptimizations = false,
                backgroundRestricted = false
            )
        )
        assertEquals(
            com.example.notifications.BackgroundRunStatus.BACKGROUND_RESTRICTED,
            com.example.notifications.BackgroundOptimizationHelper.resolveBackgroundRunStatus(
                ignoringBatteryOptimizations = true,
                backgroundRestricted = true
            )
        )
    }

    @Test
    fun backgroundRunPopupEligibility_showsOnlyOnceOnInstallAfterSplashAndCookies() {
        // Blocked on splash or before cookie acceptance
        assertFalse(
            com.example.notifications.BackgroundOptimizationHelper.shouldShowBackgroundRunPopup(
                currentRoute = "splash",
                cookiesAccepted = true,
                status = com.example.notifications.BackgroundRunStatus.BATTERY_OPTIMIZED,
                isModalLockedForConfirmation = false,
                alreadyShownOnInstall = false,
                hasBlockingOverlay = false
            )
        )
        assertFalse(
            com.example.notifications.BackgroundOptimizationHelper.shouldShowBackgroundRunPopup(
                currentRoute = "login",
                cookiesAccepted = false,
                status = com.example.notifications.BackgroundRunStatus.BATTERY_OPTIMIZED,
                isModalLockedForConfirmation = false,
                alreadyShownOnInstall = false,
                hasBlockingOverlay = false
            )
        )

        // Shows once after installation when logged out ("login") or logged in ("dashboard") if battery optimization is ON
        assertTrue(
            com.example.notifications.BackgroundOptimizationHelper.shouldShowBackgroundRunPopup(
                currentRoute = "login",
                cookiesAccepted = true,
                status = com.example.notifications.BackgroundRunStatus.BATTERY_OPTIMIZED,
                isModalLockedForConfirmation = false,
                alreadyShownOnInstall = false,
                hasBlockingOverlay = false
            )
        )
        assertTrue(
            com.example.notifications.BackgroundOptimizationHelper.shouldShowBackgroundRunPopup(
                currentRoute = "dashboard",
                cookiesAccepted = true,
                status = com.example.notifications.BackgroundRunStatus.BACKGROUND_RESTRICTED,
                isModalLockedForConfirmation = false,
                alreadyShownOnInstall = false,
                hasBlockingOverlay = false
            )
        )

        // Hidden automatically when Already Activated on launch, unless showing live confirmation after returning from Settings
        assertFalse(
            com.example.notifications.BackgroundOptimizationHelper.shouldShowBackgroundRunPopup(
                currentRoute = "dashboard",
                cookiesAccepted = true,
                status = com.example.notifications.BackgroundRunStatus.ALREADY_ACTIVATED,
                isModalLockedForConfirmation = false,
                alreadyShownOnInstall = false,
                hasBlockingOverlay = false
            )
        )
        assertTrue(
            com.example.notifications.BackgroundOptimizationHelper.shouldShowBackgroundRunPopup(
                currentRoute = "dashboard",
                cookiesAccepted = true,
                status = com.example.notifications.BackgroundRunStatus.ALREADY_ACTIVATED,
                isModalLockedForConfirmation = true,
                alreadyShownOnInstall = false,
                hasBlockingOverlay = false
            )
        )

        // Suppressed permanently on subsequent launches once already shown on install, and respects blocking overlays
        assertFalse(
            com.example.notifications.BackgroundOptimizationHelper.shouldShowBackgroundRunPopup(
                currentRoute = "login",
                cookiesAccepted = true,
                status = com.example.notifications.BackgroundRunStatus.BATTERY_OPTIMIZED,
                isModalLockedForConfirmation = false,
                alreadyShownOnInstall = true,
                hasBlockingOverlay = false
            )
        )
        assertFalse(
            com.example.notifications.BackgroundOptimizationHelper.shouldShowBackgroundRunPopup(
                currentRoute = "dashboard",
                cookiesAccepted = true,
                status = com.example.notifications.BackgroundRunStatus.BATTERY_OPTIMIZED,
                isModalLockedForConfirmation = false,
                alreadyShownOnInstall = false,
                hasBlockingOverlay = true
            )
        )
    }

    @Test
    fun zeloxNotificationFormatter_cleansEmojisCapitalizesAndAssignsSemanticBranding() {
        val depositApproved = com.example.notifications.ZeloxNotificationFormatter.format(
            rawTitle = "Deposit Approved & Credited! 🎉",
            rawMessage = "your deposit of $250.00 has been confirmed.",
            channelId = ZeloxNotificationHelper.CHANNEL_ACCOUNT_ALERTS,
            rawCategory = "DEPOSIT"
        )
        assertEquals("Deposit Approved & Credited!", depositApproved.title)
        assertEquals("Your deposit of $250.00 has been confirmed.", depositApproved.message)
        assertEquals("Wallet Credit", depositApproved.subText)
        assertEquals("Zelox • Wallet Credit", depositApproved.summaryText)
        assertEquals("View Alerts", depositApproved.actionLabel)
        assertEquals(com.example.notifications.ZeloxNotificationFormatter.COLOR_EMERALD, depositApproved.accentColorArgb)

        val broadcast = com.example.notifications.ZeloxNotificationFormatter.format(
            rawTitle = "📢 Scheduled Maintenance",
            rawMessage = "Platform upgrade tonight at 02:00 UTC.",
            channelId = ZeloxNotificationHelper.CHANNEL_BROADCAST_ALERTS,
            rawCategory = "GLOBAL"
        )
        assertEquals("Scheduled Maintenance", broadcast.title)
        assertEquals("Official Announcement", broadcast.subText)
        assertEquals("Read Notice", broadcast.actionLabel)
        assertEquals(com.example.notifications.ZeloxNotificationFormatter.COLOR_GOLD, broadcast.accentColorArgb)

        val dispute = com.example.notifications.ZeloxNotificationFormatter.format(
            rawTitle = "Dispute Under Review • Ref #12345678",
            rawMessage = "An administrator is reviewing your reported transaction.",
            channelId = ZeloxNotificationHelper.CHANNEL_ACCOUNT_ALERTS,
            rawCategory = "SUPPORT"
        )
        assertEquals("Dispute Desk", dispute.subText)
        assertEquals("View Details", dispute.actionLabel)
        assertEquals(com.example.notifications.ZeloxNotificationFormatter.COLOR_BLUE, dispute.accentColorArgb)

        val withdrawalRejected = com.example.notifications.ZeloxNotificationFormatter.format(
            rawTitle = "Withdrawal Rejected & Refunded",
            rawMessage = "Your withdrawal was declined and refunded.",
            channelId = ZeloxNotificationHelper.CHANNEL_ACCOUNT_ALERTS,
            rawCategory = "WITHDRAW"
        )
        assertEquals("Payout Notice", withdrawalRejected.subText)
        assertEquals(com.example.notifications.ZeloxNotificationFormatter.COLOR_CRIMSON, withdrawalRejected.accentColorArgb)

        val roi = com.example.notifications.ZeloxNotificationFormatter.format(
            rawTitle = "Daily Dividends Distributed",
            rawMessage = "Processed 2 daily payouts.",
            channelId = ZeloxNotificationHelper.CHANNEL_ROI_UPDATES,
            rawCategory = "ROI"
        )
        assertEquals("Portfolio Yield", roi.subText)
        assertEquals(com.example.notifications.ZeloxNotificationFormatter.COLOR_EMERALD, roi.accentColorArgb)
    }

    @Test
    fun firebaseFirestoreManager_detectsOfflineExceptionsGracefully() {
        val offlineMessageEx = RuntimeException("Failed to get document because the client is offline.")
        assertTrue(com.example.data.FirebaseFirestoreManager.isOfflineException(offlineMessageEx))
        assertTrue(
            com.example.data.FirebaseFirestoreManager.isOfflineException(
                java.net.UnknownHostException("firestore.googleapis.com")
            )
        )
        assertTrue(
            com.example.data.FirebaseFirestoreManager.isOfflineException(
                java.net.SocketTimeoutException("timeout")
            )
        )
        assertTrue(
            com.example.data.FirebaseFirestoreManager.isOfflineException(
                RuntimeException("wrapped", offlineMessageEx)
            )
        )

        assertFalse(
            com.example.data.FirebaseFirestoreManager.isOfflineException(
                RuntimeException("Missing or insufficient permissions.")
            )
        )
        assertFalse(
            com.example.data.FirebaseFirestoreManager.isOfflineException(
                IllegalStateException("Malformed JSON")
            )
        )
    }
}
