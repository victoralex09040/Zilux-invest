package com.example.notifications

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.data.AppDatabase
import com.example.data.ExternalPaymentGatewayClient
import com.example.data.ExternalPaymentStatus
import com.example.data.FirebaseFirestoreManager
import com.example.data.InvestmentRepository
import com.example.data.Notification
import com.example.data.SupabaseClient
import com.example.ui.SessionGuard
import java.util.concurrent.TimeUnit

class AlertSyncWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        return try {
            ZeloxFirebaseInitializer.ensureFirebaseInitialized(applicationContext)
            val prefs = applicationContext.getSharedPreferences(AlertPayloadHelper.PREFS_NAME, Context.MODE_PRIVATE)
            val db = AppDatabase.getDatabase(applicationContext)
            val firestoreManager = FirebaseFirestoreManager(applicationContext)
            val supabaseClient = SupabaseClient()

            // 1. Sync widespread global platform announcements
            syncGlobalBroadcastAlert(prefs, db, firestoreManager, supabaseClient)

            // 2. Sync personal deposits, withdrawals, dispute tickets, support replies, activation & rewards
            val cookiesAccepted = prefs.getBoolean("cookies_accepted", false)
            val activeUser = SessionGuard.normalizeSessionUsername(
                prefs.getString(SessionGuard.PREF_ACTIVE_SESSION_USERNAME, null)
            )
            if (cookiesAccepted && !activeUser.isNullOrBlank() && activeUser != "admin") {
                syncPersonalAccountAlerts(prefs, db, firestoreManager, supabaseClient, activeUser)
            }

            Result.success()
        } catch (t: Throwable) {
            Log.w(TAG, "Background alert sync retryable failure: ${t.message}")
            Result.retry()
        }
    }

    private suspend fun syncGlobalBroadcastAlert(
        prefs: SharedPreferences,
        db: AppDatabase,
        firestoreManager: FirebaseFirestoreManager,
        supabaseClient: SupabaseClient
    ) {
        var alertJson = firestoreManager.downloadAdminSetting("global_broadcast_alert").getOrNull()
        if (alertJson.isNullOrBlank()) {
            val supabaseUrl = prefs.getString("supabase_url", "")?.trim().orEmpty()
            val supabaseKey = prefs.getString("supabase_key", "")?.trim().orEmpty()
            if (supabaseUrl.isNotBlank() && supabaseKey.isNotBlank()) {
                alertJson = supabaseClient.downloadSharedString(supabaseUrl, supabaseKey, "global_broadcast_alert").getOrNull()
            }
        }

        val cloudAlert = AlertPayloadHelper.parseCloudBroadcastAlert(alertJson)
        if (cloudAlert != null && cloudAlert.message.isNotBlank()) {
            if (AlertPayloadHelper.shouldSyncGlobalRoomRowAndRecord(prefs, cloudAlert.id, cloudAlert.title, cloudAlert.message)) {
                val beforeMaxId = db.notificationDao().getNotificationsForUserOneShot("global")
                    .maxOfOrNull { it.id } ?: 0
                db.notificationDao().insertNotification(
                    Notification(
                        username = "global",
                        title = cloudAlert.title,
                        description = cloudAlert.message,
                        link = cloudAlert.ctaUrl,
                        category = "GLOBAL",
                        isRead = false,
                        timestamp = cloudAlert.timestamp.takeIf { it > 0L } ?: System.currentTimeMillis()
                    )
                )
                val insertedIds = db.notificationDao().getNotificationsForUserOneShot("global")
                    .filter { it.id > beforeMaxId }
                    .map { it.id }
                AlertPayloadHelper.recordTrayNotifiedRoomIds(prefs, insertedIds)
            }

            ZeloxNotificationHelper.showAlertNotification(
                context = applicationContext,
                title = cloudAlert.title,
                message = cloudAlert.message,
                alertId = cloudAlert.id,
                ctaUrl = cloudAlert.ctaUrl,
                channelId = ZeloxNotificationHelper.CHANNEL_BROADCAST_ALERTS,
                category = "GLOBAL",
                deduplicate = true
            )
        }
    }

    private suspend fun syncPersonalAccountAlerts(
        prefs: SharedPreferences,
        db: AppDatabase,
        firestoreManager: FirebaseFirestoreManager,
        supabaseClient: SupabaseClient,
        activeUser: String
    ) {
        val repository = InvestmentRepository(db)
        val gatewayClient = ExternalPaymentGatewayClient {
            AlertPayloadHelper.resolveGatewayBaseUrl(prefs)
        }

        val initialMaxNotifId = repository.getNotificationsForUserOneShot(activeUser)
            .maxOfOrNull { it.id } ?: 0

        // 2a. Reconcile any pending gateway (ZLX Pay) deposits & withdrawals directly against gateway API
        var gatewayUpdated = false
        val pendingTxs = repository.getTransactionsForUserOneShot(activeUser).filter { it.status == "PENDING" }

        for (tx in pendingTxs.filter { it.type == "DEPOSIT" && it.depositMethod == "LOCAL_DEPOSIT_2" && !it.paymentTransactionId.isNullOrBlank() }) {
            val paymentId = tx.paymentTransactionId ?: continue
            val statusObj = gatewayClient.checkStatus(paymentId).getOrNull() ?: continue
            when (statusObj.status) {
                ExternalPaymentStatus.APPROVED -> {
                    val creditAmount = if (statusObj.dollarAmount > 0.0) statusObj.dollarAmount else tx.totalAmount
                    val nairaAmount = if (statusObj.nairaAmount > 0.0) statusObj.nairaAmount else (tx.localCurrencyAmount ?: 0.0)
                    val credited = repository.creditExternalGatewayDeposit(
                        username = activeUser,
                        paymentId = statusObj.paymentId.ifBlank { paymentId },
                        uniqueCode = statusObj.uniqueCode,
                        dollarAmount = creditAmount,
                        nairaAmount = nairaAmount,
                        exchangeRate = tx.conversionRate ?: 0.0,
                        adminAccountNumber = statusObj.assignedAccountNumber ?: tx.adminAccountNumber,
                        senderName = statusObj.resolvedSenderName,
                        senderAccountNumber = statusObj.senderAccountNumber,
                        senderBankName = statusObj.senderBankName,
                        assignedBankName = statusObj.assignedBankName
                    ).getOrNull() == true
                    if (credited) {
                        gatewayUpdated = true
                        val idKey = PersonalAlertDiffEngine.transactionIdentityKey(tx)
                        AlertPayloadHelper.markPersonalEventsSeen(prefs, activeUser, listOf("tx_deposit_approved_$idKey"))
                    }
                }
                ExternalPaymentStatus.INVALID,
                ExternalPaymentStatus.EXPIRED -> {
                    val rejected = repository.markExternalGatewayDepositRejected(
                        username = activeUser,
                        paymentId = statusObj.paymentId.ifBlank { paymentId },
                        uniqueCode = statusObj.uniqueCode
                    ).getOrNull() == true
                    if (rejected) {
                        gatewayUpdated = true
                        val idKey = PersonalAlertDiffEngine.transactionIdentityKey(tx)
                        AlertPayloadHelper.markPersonalEventsSeen(prefs, activeUser, listOf("tx_deposit_rejected_$idKey"))
                    }
                }
                else -> Unit
            }
        }

        for (tx in pendingTxs.filter { it.type == "WITHDRAWAL" && !it.paymentTransactionId.isNullOrBlank() }) {
            val withdrawalId = tx.paymentTransactionId ?: continue
            val statusObj = gatewayClient.checkWithdrawalStatus(withdrawalId).getOrNull() ?: continue
            val reconciled = repository.reconcileExternalGatewayWithdrawal(
                username = activeUser,
                withdrawalId = statusObj.withdrawalId.ifBlank { withdrawalId },
                status = statusObj.status,
                payoutReference = statusObj.payoutReference,
                rejectionReason = statusObj.rejectionReason
            ).getOrNull() == true
            if (reconciled) {
                gatewayUpdated = true
                val idKey = PersonalAlertDiffEngine.transactionIdentityKey(tx)
                AlertPayloadHelper.markPersonalEventsSeen(
                    prefs,
                    activeUser,
                    listOf(
                        "tx_withdraw_processing_$idKey",
                        "tx_withdraw_approved_$idKey",
                        "tx_withdraw_rejected_$idKey"
                    )
                )
            }
        }

        val supabaseUrl = resolveSupabaseUrl(prefs)
        val supabaseKey = if (supabaseUrl.isNotBlank()) prefs.getString("supabase_key", "")?.trim().orEmpty() else ""

        if (gatewayUpdated) {
            repository.getUserBackupData(activeUser)?.let { updatedBackup ->
                firestoreManager.saveUserBackup(updatedBackup.user.username, updatedBackup)
                if (supabaseUrl.isNotBlank() && supabaseKey.isNotBlank()) {
                    supabaseClient.saveBackup(supabaseUrl, supabaseKey, updatedBackup.user.username, updatedBackup)
                }
            }
        }

        // Notify system tray for any Room notifications added during gateway reconciliation
        val gatewayCreatedNotifs = repository.getNotificationsForUserOneShot(activeUser)
            .filter { it.id > initialMaxNotifId && !it.isRead }
            .sortedBy { it.id }
        for (notif in gatewayCreatedNotifs) {
            if (!AlertPayloadHelper.hasRoomNotifBeenShown(prefs, notif.id)) {
                ZeloxNotificationHelper.showAlertNotification(
                    context = applicationContext,
                    title = notif.title,
                    message = notif.description,
                    alertId = "room_${notif.id}",
                    ctaUrl = notif.link,
                    channelId = ZeloxNotificationHelper.channelForCategory(notif.category),
                    category = notif.category,
                    deduplicate = false
                )
                AlertPayloadHelper.recordTrayNotifiedRoomIds(prefs, listOf(notif.id))
            }
        }

        // 2b. Snapshot local baseline BEFORE downloading & applying cloud updates
        val localUser = repository.getUserOneShot(activeUser)
        val localTransactions = repository.getTransactionsForUserOneShot(activeUser)
        val localSupportMessages = repository.getSupportMessagesForUserOneShot(activeUser)
        val localReports = repository.getReportsForUserOneShot(activeUser)
        val localMissionSubmissions = repository.getRewardSubmissionsForUserOneShot(activeUser)

        // Download latest remote user backup (Firestore -> Supabase fallback)
        var remoteBackup = firestoreManager.downloadUserBackup(activeUser).getOrNull()
        if (remoteBackup == null && supabaseUrl.isNotBlank() && supabaseKey.isNotBlank()) {
            remoteBackup = supabaseClient.downloadBackup(supabaseUrl, supabaseKey, activeUser).getOrNull()
        }
        val remoteReports = firestoreManager.downloadTransactionReportsForUser(activeUser).getOrNull().orEmpty()
        val remoteMissionSubmissions = firestoreManager.downloadRewardSubmissionsForUser(activeUser).getOrNull().orEmpty()

        if (remoteBackup?.user?.isDeactivated == true) {
            repository.restoreUserFromBackup(remoteBackup)
            prefs.edit().remove(SessionGuard.PREF_ACTIVE_SESSION_USERNAME).apply()
            return
        }

        val detectedEvents = buildList {
            addAll(
                PersonalAlertDiffEngine.detectBackupDiffEvents(
                    localUser = localUser,
                    localTransactions = localTransactions,
                    localSupportMessages = localSupportMessages,
                    remoteBackup = remoteBackup
                )
            )
            addAll(
                PersonalAlertDiffEngine.detectReportDiffEvents(
                    localReports = localReports,
                    remoteReports = remoteReports
                )
            )
            addAll(
                PersonalAlertDiffEngine.detectMissionSubmissionDiffEvents(
                    localSubmissions = localMissionSubmissions,
                    remoteSubmissions = remoteMissionSubmissions
                )
            )
        }

        if (remoteBackup != null) {
            repository.restoreUserFromBackup(remoteBackup)
        }
        if (remoteReports.isNotEmpty()) {
            repository.mergeRemoteReports(remoteReports)
        }
        if (remoteMissionSubmissions.isNotEmpty()) {
            repository.mergeRemoteRewardSubmissions(remoteMissionSubmissions)
        }

        if (detectedEvents.isNotEmpty()) {
            for (event in detectedEvents) {
                if (AlertPayloadHelper.shouldEmitPersonalEventAndRecord(prefs, activeUser, event.eventKey)) {
                    val beforeInsertMaxId = repository.getNotificationsForUserOneShot(activeUser)
                        .maxOfOrNull { it.id } ?: 0
                    repository.addNotification(
                        username = activeUser,
                        title = event.title,
                        description = event.description,
                        category = event.category
                    )
                    val insertedIds = repository.getNotificationsForUserOneShot(activeUser)
                        .filter { it.id > beforeInsertMaxId }
                        .map { it.id }
                    AlertPayloadHelper.recordTrayNotifiedRoomIds(prefs, insertedIds)

                    ZeloxNotificationHelper.showAlertNotification(
                        context = applicationContext,
                        title = event.title,
                        message = event.description,
                        alertId = "${activeUser}:${event.eventKey}",
                        ctaUrl = null,
                        channelId = ZeloxNotificationHelper.channelForCategory(event.category),
                        category = event.category,
                        deduplicate = false
                    )
                }
            }
        }
    }

    private fun resolveSupabaseUrl(prefs: SharedPreferences): String {
        if (prefs.getBoolean("supabase_disconnected", false)) return ""
        val url = prefs.getString("supabase_url", "")?.trim().orEmpty()
        if (url.contains("dqfrvfinbdevkegrylpi") || url.isBlank()) return ""
        return url
    }

    companion object {
        private const val TAG = "AlertSyncWorker"
        const val UNIQUE_PERIODIC_WORK = "zelox_periodic_alert_sync"
        const val UNIQUE_IMMEDIATE_WORK = "zelox_immediate_alert_sync"

        fun schedulePeriodic(context: Context) {
            try {
                val constraints = Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
                // 5-minute flex interval distributes 1,000+ device background polls across the window
                val request = PeriodicWorkRequestBuilder<AlertSyncWorker>(
                    15, TimeUnit.MINUTES,
                    5, TimeUnit.MINUTES
                )
                    .setConstraints(constraints)
                    .setBackoffCriteria(androidx.work.BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                    .build()
                WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                    UNIQUE_PERIODIC_WORK,
                    ExistingPeriodicWorkPolicy.UPDATE,
                    request
                )
            } catch (t: Throwable) {
                Log.w(TAG, "Failed scheduling periodic alert sync: ${t.message}")
            }
        }

        fun enqueueImmediateSync(context: Context) {
            try {
                val constraints = Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
                val request = OneTimeWorkRequestBuilder<AlertSyncWorker>()
                    .setConstraints(constraints)
                    .setBackoffCriteria(androidx.work.BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                    .build()
                WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                    UNIQUE_IMMEDIATE_WORK,
                    ExistingWorkPolicy.REPLACE,
                    request
                )
            } catch (t: Throwable) {
                Log.w(TAG, "Failed enqueueing immediate alert sync: ${t.message}")
            }
        }
    }
}
