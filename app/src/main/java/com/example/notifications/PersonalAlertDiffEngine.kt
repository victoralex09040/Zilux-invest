package com.example.notifications

import com.example.data.DisputeStatus
import com.example.data.InvestmentTransaction
import com.example.data.MissionSubmissionStatus
import com.example.data.RewardSubmission
import com.example.data.SupportMessage
import com.example.data.TransactionReport
import com.example.data.User
import com.example.data.UserBackup
import java.util.Locale

data class PersonalAlertEvent(
    val eventKey: String,
    val title: String,
    val description: String,
    val category: String,
    val timestamp: Long = System.currentTimeMillis()
)

/**
 * Pure Kotlin diff engine comparing a user's local Room snapshot against the latest
 * remote cloud snapshot (deposits, withdrawals, disputes, support replies, activation, rewards).
 */
object PersonalAlertDiffEngine {

    private val CREDIT_REWARD_TYPES = setOf(
        "ROI_CLAIM",
        "REFERRAL_BONUS",
        "TASK_REWARD",
        "SPIN_WIN",
        "GIFT_CODE_REDEEM"
    )

    private fun fmtMoney(amount: Double): String {
        return String.format(Locale.US, "%,.2f", amount)
    }

    fun transactionIdentityKey(tx: InvestmentTransaction): String {
        val extId = tx.paymentTransactionId?.trim()?.takeIf { it.isNotBlank() }
        if (extId != null) {
            return "EXT:${tx.type}:$extId"
        }
        val refId = tx.referenceId.trim().takeIf { it.isNotBlank() }
        if (refId != null) {
            return "REF:$refId"
        }
        return "SIG:${tx.type}:${tx.timestamp}:${fmtMoney(tx.totalAmount)}"
    }

    private fun findMatchingLocalTransaction(
        remoteTx: InvestmentTransaction,
        localTransactions: List<InvestmentTransaction>,
        localByIdentity: Map<String, InvestmentTransaction>
    ): InvestmentTransaction? {
        val idKey = transactionIdentityKey(remoteTx)
        localByIdentity[idKey]?.let { return it }

        val remoteRef = remoteTx.referenceId.trim().takeIf { it.isNotBlank() }
        if (remoteRef != null) {
            localTransactions.firstOrNull { it.referenceId.trim() == remoteRef }?.let { return it }
        }
        val remoteExt = remoteTx.paymentTransactionId?.trim()?.takeIf { it.isNotBlank() }
        if (remoteExt != null) {
            localTransactions.firstOrNull {
                it.type == remoteTx.type && it.paymentTransactionId?.trim() == remoteExt
            }?.let { return it }
        }
        return localTransactions.firstOrNull {
            it.type == remoteTx.type &&
                it.timestamp == remoteTx.timestamp &&
                kotlin.math.abs(it.totalAmount - remoteTx.totalAmount) < 0.01
        }
    }

    fun detectBackupDiffEvents(
        localUser: User?,
        localTransactions: List<InvestmentTransaction>,
        localSupportMessages: List<SupportMessage>,
        remoteBackup: UserBackup?
    ): List<PersonalAlertEvent> {
        if (localUser == null || remoteBackup == null) {
            // Skip diff on initial device login when there is no prior local baseline
            return emptyList()
        }

        val events = mutableListOf<PersonalAlertEvent>()
        val localByIdentity = localTransactions.associateBy { transactionIdentityKey(it) }

        for (remoteTx in remoteBackup.transactions) {
            val localMatch = findMatchingLocalTransaction(remoteTx, localTransactions, localByIdentity)
            val idKey = transactionIdentityKey(remoteTx)
            val amountStr = fmtMoney(remoteTx.totalAmount)
            val txTime = remoteTx.timestamp.takeIf { it > 0L } ?: System.currentTimeMillis()

            when (remoteTx.type.uppercase(Locale.US)) {
                "DEPOSIT" -> {
                    when (remoteTx.status.uppercase(Locale.US)) {
                        "APPROVED" -> {
                            if (localMatch == null || localMatch.status.equals("PENDING", ignoreCase = true)) {
                                events += PersonalAlertEvent(
                                    eventKey = "tx_deposit_approved_$idKey",
                                    title = "Deposit Approved & Credited",
                                    description = "Your deposit of $$amountStr has been confirmed and credited to your Zelox balance.",
                                    category = "DEPOSIT",
                                    timestamp = txTime
                                )
                            }
                        }
                        "REJECTED" -> {
                            if (localMatch == null || localMatch.status.equals("PENDING", ignoreCase = true)) {
                                events += PersonalAlertEvent(
                                    eventKey = "tx_deposit_rejected_$idKey",
                                    title = "Deposit Rejected",
                                    description = "Your deposit of $$amountStr could not be verified and was marked rejected.",
                                    category = "DEPOSIT",
                                    timestamp = txTime
                                )
                            }
                        }
                        "PENDING" -> {
                            if (localMatch == null) {
                                events += PersonalAlertEvent(
                                    eventKey = "tx_deposit_pending_$idKey",
                                    title = "Deposit Pending Review",
                                    description = "Your deposit of $$amountStr is logged and awaiting verification.",
                                    category = "DEPOSIT",
                                    timestamp = txTime
                                )
                            }
                        }
                    }
                }

                "WITHDRAWAL" -> {
                    when (remoteTx.status.uppercase(Locale.US)) {
                        "PENDING" -> {
                            if (localMatch == null) {
                                val isProcessing = remoteTx.planId == "GATEWAY_PROCESSING"
                                events += PersonalAlertEvent(
                                    eventKey = if (isProcessing) {
                                        "tx_withdraw_processing_$idKey"
                                    } else {
                                        "tx_withdraw_pending_$idKey"
                                    },
                                    title = if (isProcessing) "Withdrawal Processing" else "Withdrawal Pending Review",
                                    description = if (isProcessing) {
                                        "Your withdrawal of $$amountStr is currently being processed for payout."
                                    } else {
                                        "Your withdrawal request of $$amountStr is logged and awaiting review."
                                    },
                                    category = "WITHDRAW",
                                    timestamp = txTime
                                )
                            } else if (
                                localMatch.status.equals("PENDING", ignoreCase = true) &&
                                localMatch.planId != "GATEWAY_PROCESSING" &&
                                remoteTx.planId == "GATEWAY_PROCESSING"
                            ) {
                                events += PersonalAlertEvent(
                                    eventKey = "tx_withdraw_processing_$idKey",
                                    title = "Withdrawal Processing",
                                    description = "Your withdrawal of $$amountStr is currently being processed for payout.",
                                    category = "WITHDRAW",
                                    timestamp = txTime
                                )
                            }
                        }
                        "APPROVED" -> {
                            if (localMatch == null || localMatch.status.equals("PENDING", ignoreCase = true)) {
                                events += PersonalAlertEvent(
                                    eventKey = "tx_withdraw_approved_$idKey",
                                    title = "Withdrawal Approved",
                                    description = "Your withdrawal of $$amountStr has been approved and disbursed.",
                                    category = "WITHDRAW",
                                    timestamp = txTime
                                )
                            }
                        }
                        "REJECTED" -> {
                            if (localMatch == null || localMatch.status.equals("PENDING", ignoreCase = true)) {
                                events += PersonalAlertEvent(
                                    eventKey = "tx_withdraw_rejected_$idKey",
                                    title = "Withdrawal Rejected & Refunded",
                                    description = "Your withdrawal of $$amountStr was rejected and $$amountStr has been refunded to your wallet.",
                                    category = "WITHDRAW",
                                    timestamp = txTime
                                )
                            }
                        }
                    }
                }

                in CREDIT_REWARD_TYPES -> {
                    if (localMatch == null && remoteTx.status.equals("APPROVED", ignoreCase = true)) {
                        val (title, desc) = when (remoteTx.type.uppercase(Locale.US)) {
                            "ROI_CLAIM" -> "Daily ROI Credited" to "You received $$amountStr in portfolio yield returns."
                            "REFERRAL_BONUS" -> "Referral Commission Credited" to "You earned a $$amountStr affiliate commission bonus."
                            "TASK_REWARD" -> "Mission Reward Credited" to "You claimed a $$amountStr platform reward."
                            "SPIN_WIN" -> "Chrono Wheel Win" to "Your Chrono Fortune Wheel reward of $$amountStr has been credited."
                            else -> "Gift Code Redeemed" to "Your redemption added $$amountStr to your balance."
                        }
                        events += PersonalAlertEvent(
                            eventKey = "tx_credit_${remoteTx.type}_$idKey",
                            title = title,
                            description = desc,
                            category = if (remoteTx.type == "ROI_CLAIM") "ROI" else "SYSTEM",
                            timestamp = txTime
                        )
                    }
                }
            }
        }

        // User status changes (withdrawal activation / lock / unlock)
        val remoteUser = remoteBackup.user
        if (!localUser.isWithdrawalActivated && remoteUser.isWithdrawalActivated) {
            events += PersonalAlertEvent(
                eventKey = "user_withdrawal_activated",
                title = "Withdrawals Activated",
                description = "Your account withdrawal channel is now verified and ready for payouts.",
                category = "WITHDRAW"
            )
        }
        if (!localUser.isWithdrawalLocked && remoteUser.isWithdrawalLocked) {
            val reasonText = remoteUser.withdrawalLockReason.trim()
            events += PersonalAlertEvent(
                eventKey = "user_withdrawal_locked_${reasonText.hashCode()}",
                title = "Withdrawal Access Restricted",
                description = if (reasonText.isNotBlank()) {
                    "Your withdrawals have been restricted: $reasonText"
                } else {
                    "Your account withdrawal access has been temporarily restricted. Please contact support."
                },
                category = "WITHDRAW"
            )
        } else if (localUser.isWithdrawalLocked && !remoteUser.isWithdrawalLocked) {
            events += PersonalAlertEvent(
                eventKey = "user_withdrawal_unlocked_${System.currentTimeMillis() / 60_000L}",
                title = "Withdrawal Access Restored",
                description = "Your account withdrawal restriction has been lifted.",
                category = "WITHDRAW"
            )
        }

        // Support chat replies from Admin / System
        val localMsgSignatures = localSupportMessages.map {
            "${it.sender.uppercase(Locale.US)}:${it.timestamp}:${it.messageText.trim()}"
        }.toSet()
        val remoteMessages = remoteBackup.supportMessages ?: emptyList()
        for (msg in remoteMessages) {
            if (msg.sender.equals("USER", ignoreCase = true) || msg.isReadByUser) continue
            val cleanText = msg.messageText.trim()
            if (cleanText.isBlank()) continue
            val sig = "${msg.sender.uppercase(Locale.US)}:${msg.timestamp}:$cleanText"
            if (sig !in localMsgSignatures) {
                val senderLabel = msg.senderDisplayName.trim().ifBlank { "Zelox Support" }
                events += PersonalAlertEvent(
                    eventKey = "support_msg_${msg.timestamp}_${cleanText.hashCode()}",
                    title = "Support Reply • $senderLabel",
                    description = cleanText.take(180),
                    category = "SUPPORT",
                    timestamp = msg.timestamp.takeIf { it > 0L } ?: System.currentTimeMillis()
                )
            }
        }

        return events
    }

    fun detectReportDiffEvents(
        localReports: List<TransactionReport>,
        remoteReports: List<TransactionReport>
    ): List<PersonalAlertEvent> {
        if (remoteReports.isEmpty()) return emptyList()
        val events = mutableListOf<PersonalAlertEvent>()

        for (remote in remoteReports) {
            val local = localReports.firstOrNull {
                it.reportId == remote.reportId || it.referenceId == remote.referenceId
            }
            val remoteStatus = DisputeStatus.fromCode(remote.disputeStatus)
            val cleanNote = remote.adminNote.trim()

            if (local == null) {
                if (remoteStatus != DisputeStatus.LOGGED || cleanNote.isNotBlank()) {
                    events += buildDisputeEvent(remote, remoteStatus, cleanNote)
                }
            } else {
                val localStatus = DisputeStatus.fromCode(local.disputeStatus)
                val statusAdvanced = remoteStatus != localStatus &&
                    (remoteStatus.stepIndex > localStatus.stepIndex || remote.updatedAt > local.updatedAt)
                val noteAddedOrChanged = cleanNote.isNotBlank() &&
                    cleanNote != local.adminNote.trim() &&
                    remote.updatedAt >= local.updatedAt
                if (statusAdvanced || noteAddedOrChanged) {
                    events += buildDisputeEvent(remote, remoteStatus, cleanNote)
                }
            }
        }

        return events
    }

    private fun buildDisputeEvent(
        report: TransactionReport,
        status: DisputeStatus,
        cleanNote: String
    ): PersonalAlertEvent {
        val (title, body) = when (status) {
            DisputeStatus.LOGGED -> "Dispute Update • Ref #${report.referenceId}" to
                buildString {
                    append("Your dispute ticket for Ref #${report.referenceId} has an update.")
                    if (cleanNote.isNotBlank()) append(" Admin note: $cleanNote")
                }
            DisputeStatus.UNDER_REVIEW -> "Dispute Under Review • Ref #${report.referenceId}" to
                buildString {
                    append("An administrator is currently reviewing your reported transaction (Ref #${report.referenceId}).")
                    if (cleanNote.isNotBlank()) append(" Note: $cleanNote")
                }
            DisputeStatus.PROCESSED -> "Dispute Processed • Ref #${report.referenceId}" to
                buildString {
                    append("Your dispute for Ref #${report.referenceId} has been processed.")
                    if (cleanNote.isNotBlank()) append(" Admin note: $cleanNote")
                }
            DisputeStatus.DISPUTE_COMPLETED -> "Dispute Completed • Ref #${report.referenceId}" to
                buildString {
                    append("Your dispute for Ref #${report.referenceId} is now completed.")
                    if (cleanNote.isNotBlank()) append(" Resolution: $cleanNote")
                }
        }
        return PersonalAlertEvent(
            eventKey = "report_${report.reportId}_${status.code}_${cleanNote.hashCode()}",
            title = title,
            description = body,
            category = "SUPPORT",
            timestamp = report.updatedAt.takeIf { it > 0L } ?: System.currentTimeMillis()
        )
    }

    fun detectMissionSubmissionDiffEvents(
        localSubmissions: List<RewardSubmission>,
        remoteSubmissions: List<RewardSubmission>
    ): List<PersonalAlertEvent> {
        if (remoteSubmissions.isEmpty()) return emptyList()
        val events = mutableListOf<PersonalAlertEvent>()

        for (remote in remoteSubmissions) {
            val local = localSubmissions.firstOrNull {
                it.submissionId == remote.submissionId ||
                    (it.missionId == remote.missionId && it.username.equals(remote.username, ignoreCase = true))
            }
            val remoteStatus = MissionSubmissionStatus.fromCode(remote.status)
            val cleanNote = remote.adminNote.trim()

            if (local == null) {
                if (remoteStatus != MissionSubmissionStatus.SUBMITTED) {
                    events += buildMissionEvent(remote, remoteStatus, cleanNote)
                }
            } else {
                val localStatus = MissionSubmissionStatus.fromCode(local.status)
                val statusChanged = remoteStatus != localStatus &&
                    remote.updatedAt >= local.updatedAt &&
                    remoteStatus != MissionSubmissionStatus.SUBMITTED
                val noteChanged = cleanNote.isNotBlank() &&
                    cleanNote != local.adminNote.trim() &&
                    remote.updatedAt >= local.updatedAt
                if (statusChanged || noteChanged) {
                    events += buildMissionEvent(remote, remoteStatus, cleanNote)
                }
            }
        }
        return events
    }

    private fun buildMissionEvent(
        submission: RewardSubmission,
        status: MissionSubmissionStatus,
        cleanNote: String
    ): PersonalAlertEvent {
        val rewardStr = fmtMoney(submission.rewardAmount)
        val (title, body) = when (status) {
            MissionSubmissionStatus.SUBMITTED -> "Mission Submitted • ${submission.missionTitle}" to
                "Your submission for \"${submission.missionTitle}\" has been received."
            MissionSubmissionStatus.PENDING -> "Mission Pending Review • ${submission.missionTitle}" to
                buildString {
                    append("An administrator opened your submission for \"${submission.missionTitle}\" and it is now pending review.")
                    if (cleanNote.isNotBlank()) append(" Note: $cleanNote")
                }
            MissionSubmissionStatus.APPROVED -> "Mission Approved & Credited • ${submission.missionTitle}" to
                buildString {
                    append("Your submission for \"${submission.missionTitle}\" was approved and $$rewardStr has been credited to your Main Cash Balance.")
                    if (cleanNote.isNotBlank()) append(" Note: $cleanNote")
                }
            MissionSubmissionStatus.REJECTED -> "Mission Submission Rejected • ${submission.missionTitle}" to
                buildString {
                    append("Your submission for \"${submission.missionTitle}\" was rejected.")
                    if (cleanNote.isNotBlank()) append(" Reason: $cleanNote.")
                    if (submission.isResubmitRestricted) {
                        append(" Resubmission for this task has been restricted by the administrator.")
                    } else {
                        append(" You can update your proof and resubmit in Rewards Mission.")
                    }
                }
        }
        return PersonalAlertEvent(
            eventKey = "mission_${submission.submissionId}_a${submission.attemptCount}_${status.code}_${cleanNote.hashCode()}",
            title = title,
            description = body,
            category = "SYSTEM",
            timestamp = submission.updatedAt.takeIf { it > 0L } ?: System.currentTimeMillis()
        )
    }
}
