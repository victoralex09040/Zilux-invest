package com.example.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.WriteBatch
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap

data class CloudReferralCodeRecord(
    val code: String,
    val username: String
)

class FirebaseFirestoreManager(private val context: Context) {
    private val tag = "FirebaseSync"
    private val syncedInvestmentHashes = ConcurrentHashMap<String, Int>()
    private val syncedTransactionHashes = ConcurrentHashMap<String, Int>()
    private val publishedReferralCodes = ConcurrentHashMap<String, String>()

    companion object {
        fun isOfflineException(throwable: Throwable?): Boolean {
            var current: Throwable? = throwable
            var depth = 0
            while (current != null && depth < 8) {
                if (current is FirebaseFirestoreException &&
                    current.code == FirebaseFirestoreException.Code.UNAVAILABLE
                ) {
                    return true
                }
                if (current is UnknownHostException || current is SocketTimeoutException) {
                    return true
                }
                val msg = current.message?.lowercase().orEmpty()
                if (msg.contains("client is offline") ||
                    msg.contains("failed to get document because the client is offline") ||
                    msg.contains("unavailable") ||
                    msg.contains("unable to resolve host") ||
                    msg.contains("network is unreachable")
                ) {
                    return true
                }
                current = current.cause
                depth++
            }
            return false
        }

        fun isPermissionDeniedException(throwable: Throwable?): Boolean {
            var current: Throwable? = throwable
            var depth = 0
            while (current != null && depth < 8) {
                if (current is FirebaseFirestoreException &&
                    current.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
                ) {
                    return true
                }
                val msg = current.message?.lowercase().orEmpty()
                if (msg.contains("permission_denied") ||
                    msg.contains("missing or insufficient permissions")
                ) {
                    return true
                }
                current = current.cause
                depth++
            }
            return false
        }
    }

    fun isNetworkConnected(): Boolean {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return true
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (_: Throwable) {
            true
        }
    }

    suspend fun ensureNetworkEnabled() {
        try {
            getFirestore().enableNetwork().await()
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            // Best-effort network re-enable when connectivity resumes
        }
    }

    private suspend fun getDocumentWithCacheFallback(
        docRef: DocumentReference,
        label: String
    ): DocumentSnapshot? {
        if (!isNetworkConnected()) {
            Log.d(tag, "Client offline while reading '$label'; checking local Firestore cache.")
            return try {
                docRef.get(Source.CACHE).await()
            } catch (_: Exception) {
                null
            }
        }
        return try {
            docRef.get().await()
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            if (isOfflineException(e)) {
                Log.w(tag, "Firestore unavailable for '$label' (${e.message}); falling back to cache.")
                try {
                    docRef.get(Source.CACHE).await()
                } catch (_: Exception) {
                    null
                }
            } else {
                throw e
            }
        }
    }

    private val moshi = try {
        Moshi.Builder().add(KotlinJsonAdapterFactory()).build()
    } catch (e: Throwable) {
        Moshi.Builder().build()
    }
    private val backupAdapter = moshi.adapter(UserBackup::class.java)

    val databaseId: String by lazy {
        try {
            context.getString(R.string.firestore_database_id)
        } catch (e: Exception) {
            "ai-studio-android-zenithpo-3728fc48-400e-451b-8b32-f47923fde8bc"
        }
    }

    private fun getFirestore(): FirebaseFirestore {
        com.example.notifications.ZeloxFirebaseInitializer.ensureFirebaseInitialized(context)

        return try {
            val app = FirebaseApp.getInstance()
            FirebaseFirestore.getInstance(app, databaseId)
        } catch (e: Exception) {
            Log.w(tag, "Fallback to default getInstance with dbId: ${e.message}")
            FirebaseFirestore.getInstance(databaseId)
        }
    }

    private fun currentOwnerUid(): String? = runCatching {
        Firebase.auth.currentUser?.uid?.takeIf { it.isNotBlank() }
    }.getOrNull()

    fun isFirebaseSignedIn(): Boolean = currentOwnerUid() != null

    fun isVerifiedFirebaseAdmin(): Boolean = runCatching {
        val user = Firebase.auth.currentUser ?: return@runCatching false
        AdminAuthPolicy.isVerifiedAdminEmail(user.email, user.isEmailVerified)
    }.getOrDefault(false)

    suspend fun testConnection(): Result<String> = withContext(Dispatchers.IO) {
        if (!isVerifiedFirebaseAdmin()) {
            Log.d(tag, "Skipping Firestore testConnection: verified admin Google Sign-In required.")
            return@withContext Result.failure(
                SecurityException("Sign in with the verified admin Google account to test cloud admin sync.")
            )
        }
        try {
            val db = getFirestore()
            val pingDoc = db.collection("admin_settings").document("ping_test")
            val payload = mapOf(
                "key" to "ping_test",
                "value" to "connected_${System.currentTimeMillis()}"
            )
            pingDoc.set(payload, SetOptions.merge()).await()
            val snap = pingDoc.get().await()
            if (snap.exists()) {
                Result.success("Connected to Firebase Firestore (${db.firestoreSettings.host}) successfully!")
            } else {
                Result.failure(Exception("Failed to verify Firestore write."))
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            if (isOfflineException(e)) {
                Log.w(tag, "Firestore testConnection skipped while offline: ${e.message}")
            } else if (isPermissionDeniedException(e)) {
                Log.w(tag, "Firestore testConnection denied: ${e.message}")
            } else {
                Log.e(tag, "Firestore testConnection error: ${e.message}", e)
            }
            Result.failure(e)
        }
    }

    private fun extractTelegramIdField(snap: DocumentSnapshot): String {
        val raw = snap.get("boundTelegramId") ?: return ""
        return when (raw) {
            is String -> raw.trim()
            is Number -> raw.toLong().toString()
            else -> ""
        }
    }

    internal fun buildBoundedCloudBackup(backup: UserBackup): UserBackup {
        val boundedHistory = if (backup.portfolioHistory.size > 120) {
            backup.portfolioHistory.sortedBy { it.timestamp }.takeLast(120)
        } else {
            backup.portfolioHistory
        }
        val boundedMessages = backup.supportMessages?.let { msgs ->
            if (msgs.size > 100) msgs.sortedBy { it.timestamp }.takeLast(100) else msgs
        }
        val boundedTransactions = if (backup.transactions.size > 300) {
            backup.transactions.sortedBy { it.timestamp }.takeLast(300)
        } else {
            backup.transactions
        }
        return backup.copy(
            transactions = boundedTransactions,
            portfolioHistory = boundedHistory,
            supportMessages = boundedMessages
        )
    }

    private suspend fun commitBatchOperations(
        db: FirebaseFirestore,
        ops: List<(WriteBatch) -> Unit>
    ) {
        if (ops.isEmpty()) return
        for (chunk in ops.chunked(400)) {
            val batch = db.batch()
            for (op in chunk) {
                op(batch)
            }
            batch.commit().await()
        }
    }

    suspend fun saveUserBackup(
        username: String,
        backup: UserBackup,
        forceSyncActivationFlag: Boolean = false,
        forceFullSubcollectionSync: Boolean = false
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val cleanUsername = username.trim().lowercase()
            if (cleanUsername.isBlank()) return@withContext Result.failure(Exception("Empty username"))
            if (!isFirebaseSignedIn()) {
                Log.d(tag, "Skipping cloud backup for @$cleanUsername: awaiting Google Sign-In.")
                return@withContext Result.failure(
                    IllegalStateException("Connect your Google account on Sign In to enable cloud backup.")
                )
            }
            val db = getFirestore()
            val boundedBackup = buildBoundedCloudBackup(backup)
            val jsonPayload = backupAdapter.toJson(boundedBackup)
            val ownerUid = currentOwnerUid()

            val docData = mutableMapOf<String, Any>(
                "username" to backup.user.username,
                "passwordHash" to backup.user.passwordHash,
                "fullName" to backup.user.fullName,
                "email" to backup.user.email.trim().lowercase(),
                "cashBalance" to backup.user.cashBalance,
                "referralBalance" to backup.user.referralBalance,
                "referralCode" to backup.user.referralCode,
                "withdrawalPin" to backup.user.withdrawalPin,
                "referralRewardStatus" to backup.user.referralRewardStatus,
                "referredCount" to backup.user.referredCount,
                "isWithdrawalLocked" to backup.user.isWithdrawalLocked,
                "withdrawalLockReason" to backup.user.withdrawalLockReason,
                "isAutoWithdrawalActive" to backup.user.isAutoWithdrawalActive,
                "autoWithdrawalTime" to backup.user.autoWithdrawalTime,
                "autoWithdrawalAmount" to backup.user.autoWithdrawalAmount,
                "autoWithdrawalType" to backup.user.autoWithdrawalType,
                "lastAutoWithdrawalDate" to backup.user.lastAutoWithdrawalDate,
                "isDeactivated" to backup.user.isDeactivated,
                "deactivationReason" to backup.user.deactivationReason,
                "chronoTickets" to backup.user.chronoTickets,
                "arrivalStreak" to backup.user.arrivalStreak,
                "lastArrivalClaimTime" to backup.user.lastArrivalClaimTime,
                "lastSpinTime" to backup.user.lastSpinTime,
                "bankBoundAt" to backup.user.bankBoundAt,
                "faceSignature" to backup.user.faceSignature,
                "faceEnrolledAt" to backup.user.faceEnrolledAt,
                "backupJson" to jsonPayload,
                "updatedAt" to System.currentTimeMillis()
            )
            // Only overwrite top-level activation flag when activated or explicitly instructed by Admin/unlink flow,
            // preventing a stale client backup from revoking an activation just written by the Telegram bot.
            if (backup.user.isWithdrawalActivated || forceSyncActivationFlag) {
                docData["isWithdrawalActivated"] = backup.user.isWithdrawalActivated
            }
            if (backup.user.boundTelegramId.isNotBlank()) {
                docData["boundTelegramId"] = backup.user.boundTelegramId.trim()
            }
            backup.user.referredBy?.let { docData["referredBy"] = it }
            backup.user.boundBankName?.let { docData["boundBankName"] = it }
            backup.user.boundBankAccount?.let { docData["boundBankAccount"] = it }
            backup.user.boundCryptoAddress?.let { docData["boundCryptoAddress"] = it }
            ownerUid?.let { docData["ownerUid"] = it }

            db.collection("users").document(cleanUsername)
                .set(docData, SetOptions.merge())
                .await()

            // Publish referral code index if present and not yet published in this session
            val cleanRefCode = backup.user.referralCode.trim().uppercase()
            if (cleanRefCode.length >= 4 && publishedReferralCodes[cleanRefCode] != cleanUsername) {
                publishReferralCode(cleanRefCode, cleanUsername)
            }

            // Batch-sync only dirty/unsynced investment contracts & transactions in chunks of 400
            val pendingBatchOps = ArrayList<(WriteBatch) -> Unit>()
            val newInvHashes = ArrayList<Pair<String, Int>>()
            val newTxHashes = ArrayList<Pair<String, Int>>()

            for (inv in backup.investments) {
                val invKey = "${cleanUsername}_${inv.id}_${inv.planId}"
                val hash = inv.hashCode()
                if (!forceFullSubcollectionSync && syncedInvestmentHashes[invKey] == hash) continue
                val invData = mutableMapOf<String, Any>(
                    "id" to inv.id,
                    "username" to inv.username,
                    "planId" to inv.planId,
                    "planName" to inv.planName,
                    "amount" to inv.amount,
                    "dailyPercentage" to inv.dailyPercentage,
                    "durationDays" to inv.durationDays,
                    "purchaseTimestamp" to inv.purchaseTimestamp,
                    "lastCollectedTimestamp" to inv.lastCollectedTimestamp,
                    "daysElapsed" to inv.daysElapsed,
                    "totalClaimed" to inv.totalClaimed,
                    "lastDistributedDate" to inv.lastDistributedDate
                )
                ownerUid?.let { invData["ownerUid"] = it }
                val ref = db.collection("investments").document(invKey)
                pendingBatchOps.add { batch -> batch.set(ref, invData, SetOptions.merge()) }
                newInvHashes.add(invKey to hash)
            }

            for (tx in backup.transactions) {
                val txKey = "${cleanUsername}_${tx.id}_${tx.timestamp}"
                val resolvedRef = tx.resolvedReferenceId()
                val hash = tx.copy(referenceId = resolvedRef).hashCode()
                if (!forceFullSubcollectionSync && syncedTransactionHashes[txKey] == hash) continue
                val txData = mutableMapOf<String, Any>(
                    "id" to tx.id,
                    "username" to tx.username,
                    "type" to tx.type,
                    "totalAmount" to tx.totalAmount,
                    "planName" to tx.planName,
                    "status" to tx.status,
                    "timestamp" to tx.timestamp,
                    "planId" to tx.planId,
                    "referenceId" to resolvedRef
                )
                tx.senderName?.let { txData["senderName"] = it }
                tx.senderAccountNumber?.let { txData["senderAccountNumber"] = it }
                tx.senderBankName?.let { txData["senderBankName"] = it }
                tx.depositMethod?.let { txData["depositMethod"] = it }
                tx.adminAccountNumber?.let { txData["adminAccountNumber"] = it }
                tx.paymentTransactionId?.let { txData["paymentTransactionId"] = it }
                tx.conversionRate?.let { txData["conversionRate"] = it }
                tx.localCurrencyAmount?.let { txData["localCurrencyAmount"] = it }
                ownerUid?.let { txData["ownerUid"] = it }

                val ref = db.collection("transactions").document(txKey)
                pendingBatchOps.add { batch -> batch.set(ref, txData, SetOptions.merge()) }
                newTxHashes.add(txKey to hash)
            }

            try {
                if (pendingBatchOps.isNotEmpty()) {
                    commitBatchOperations(db, pendingBatchOps)
                    for ((k, h) in newInvHashes) syncedInvestmentHashes[k] = h
                    for ((k, h) in newTxHashes) syncedTransactionHashes[k] = h
                }
            } catch (e: Exception) {
                Log.w(tag, "Notice batch-syncing subcollections for @$cleanUsername: ${e.message}")
            }

            Log.d(
                tag,
                "Saved user @$cleanUsername (balance=\$${backup.user.cashBalance}, batchedOps=${pendingBatchOps.size}/${backup.investments.size + backup.transactions.size})."
            )
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            if (isOfflineException(e)) {
                Log.w(tag, "Deferred user @$username backup while offline: ${e.message}")
            } else if (isPermissionDeniedException(e)) {
                Log.w(tag, "Cloud backup for @$username paused until authorized Google account is signed in.")
            } else {
                Log.e(tag, "Failed to save user @$username to Firestore: ${e.message}", e)
            }
            Result.failure(e)
        }
    }

    suspend fun downloadUserBackup(usernameOrEmail: String): Result<UserBackup?> = withContext(Dispatchers.IO) {
        try {
            val clean = usernameOrEmail.trim().removePrefix("@").lowercase()
            if (clean.isBlank()) return@withContext Result.success(null)
            if (!isFirebaseSignedIn()) {
                Log.d(tag, "Skipping remote user lookup for @$clean: awaiting Google Sign-In.")
                return@withContext Result.failure(
                    SecurityException("Google Sign-In required to load your cloud account.")
                )
            }
            val db = getFirestore()

            if (!isNetworkConnected()) {
                Log.d(tag, "Skipping remote user lookup for @$clean while device is offline.")
                return@withContext Result.success(null)
            }
            val isEmailQuery = clean.contains("@")
            val ownerUid = currentOwnerUid()
            val isFirebaseAdmin = isVerifiedFirebaseAdmin()

            var snap: DocumentSnapshot? = if (!isEmailQuery) {
                try {
                    getDocumentWithCacheFallback(
                        db.collection("users").document(clean),
                        "users/$clean"
                    )
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    if (isPermissionDeniedException(e)) {
                        Log.d(tag, "Direct doc read users/$clean denied; falling back to scoped ownerUid query.")
                    }
                    null
                }
            } else {
                // User documents are keyed by username, never email. Reading users/{email}
                // fails with PERMISSION_DENIED on non-existent docs for non-admin accounts.
                null
            }

            // Primary cross-device/work-profile lookup: query strictly by ownerUid (matches isDocOwner() rule).
            if ((snap == null || !snap.exists()) && !ownerUid.isNullOrBlank()) {
                try {
                    val queryByOwner = db.collection("users")
                        .whereEqualTo("ownerUid", ownerUid)
                        .limit(5)
                        .get()
                        .await()
                    if (!queryByOwner.isEmpty) {
                        snap = if (isEmailQuery) {
                            queryByOwner.documents.firstOrNull { doc ->
                                val docUsername = doc.getString("username").orEmpty()
                                val docEmail = doc.getString("email").orEmpty().trim().lowercase()
                                !doc.id.equals("admin", ignoreCase = true) &&
                                    !docUsername.equals("admin", ignoreCase = true) &&
                                    docEmail == clean
                            }
                        } else {
                            queryByOwner.documents.firstOrNull { doc ->
                                val docUsername = doc.getString("username").orEmpty().trim().lowercase()
                                doc.id.equals(clean, ignoreCase = true) || docUsername == clean
                            }
                        }
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    Log.w(tag, "Owner UID lookup skipped for $clean: ${e.message}")
                }
            }

            // Fallback email query for verified admin or legacy unclaimed documents (ownerUid == "").
            if (snap == null || !snap.exists()) {
                if (isEmailQuery) {
                    try {
                        val queryByEmail = if (isFirebaseAdmin) {
                            db.collection("users")
                                .whereEqualTo("email", clean)
                                .limit(5)
                                .get()
                                .await()
                        } else {
                            val tokenEmail = Firebase.auth.currentUser?.email?.trim().orEmpty()
                            if (tokenEmail.equals(clean, ignoreCase = true)) {
                                db.collection("users")
                                    .whereEqualTo("email", tokenEmail)
                                    .whereEqualTo("ownerUid", "")
                                    .limit(5)
                                    .get()
                                    .await()
                            } else {
                                null
                            }
                        }
                        if (queryByEmail != null && !queryByEmail.isEmpty) {
                            snap = queryByEmail.documents.firstOrNull { doc ->
                                val docUsername = doc.getString("username").orEmpty()
                                !doc.id.equals("admin", ignoreCase = true) &&
                                    !docUsername.equals("admin", ignoreCase = true)
                            }
                        }
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (e: Exception) {
                        Log.w(tag, "Email fallback query skipped for $clean: ${e.message}")
                    }
                }
            }

            // Admin-only fallback lookup by username field
            if ((snap == null || !snap.exists()) && !isEmailQuery && isFirebaseAdmin) {
                try {
                    val queryByUsername = db.collection("users").whereEqualTo("username", clean).limit(1).get().await()
                    if (!queryByUsername.isEmpty) {
                        snap = queryByUsername.documents[0]
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    Log.w(tag, "Username fallback query skipped for $clean: ${e.message}")
                }
            }

            if (snap == null || !snap.exists()) return@withContext Result.success(null)

            val backupJson = snap.getString("backupJson")
            var backup: UserBackup? = null
            if (!backupJson.isNullOrBlank()) {
                try {
                    backup = backupAdapter.fromJson(backupJson)
                } catch (e: Exception) {
                    Log.w(tag, "Failed parsing backupJson for $clean: ${e.message}")
                }
            }

            // Fallback: If backupJson was null or corrupted, reconstruct UserBackup directly from Firestore document fields!
            if (backup == null) {
                val reconstructedUser = User(
                    username = snap.getString("username") ?: clean,
                    passwordHash = snap.getString("passwordHash") ?: "",
                    fullName = snap.getString("fullName") ?: "",
                    email = snap.getString("email") ?: "",
                    cashBalance = snap.getDouble("cashBalance") ?: 500.0,
                    referralBalance = snap.getDouble("referralBalance") ?: 0.0,
                    referralCode = snap.getString("referralCode") ?: "",
                    referredBy = snap.getString("referredBy"),
                    referredCount = snap.getLong("referredCount")?.toInt() ?: 0,
                    referralRewardStatus = snap.getString("referralRewardStatus") ?: "UNVERIFIED",
                    withdrawalPin = snap.getString("withdrawalPin") ?: "",
                    boundBankName = snap.getString("boundBankName"),
                    boundBankAccount = snap.getString("boundBankAccount"),
                    boundCryptoAddress = snap.getString("boundCryptoAddress"),
                    isWithdrawalLocked = snap.getBoolean("isWithdrawalLocked") ?: false,
                    withdrawalLockReason = snap.getString("withdrawalLockReason") ?: "",
                    isWithdrawalActivated = snap.getBoolean("isWithdrawalActivated") ?: false,
                    boundTelegramId = extractTelegramIdField(snap),
                    isAutoWithdrawalActive = snap.getBoolean("isAutoWithdrawalActive") ?: false,
                    autoWithdrawalTime = snap.getString("autoWithdrawalTime") ?: "",
                    autoWithdrawalAmount = snap.getDouble("autoWithdrawalAmount") ?: 0.0,
                    autoWithdrawalType = snap.getString("autoWithdrawalType") ?: "BANK",
                    lastAutoWithdrawalDate = snap.getString("lastAutoWithdrawalDate") ?: "",
                    isDeactivated = snap.getBoolean("isDeactivated") ?: false,
                    deactivationReason = snap.getString("deactivationReason") ?: "",
                    chronoTickets = snap.getLong("chronoTickets")?.toInt() ?: 0,
                    arrivalStreak = snap.getLong("arrivalStreak")?.toInt() ?: 0,
                    lastArrivalClaimTime = snap.getLong("lastArrivalClaimTime") ?: 0L,
                    lastSpinTime = snap.getLong("lastSpinTime") ?: 0L,
                    bankBoundAt = snap.getLong("bankBoundAt") ?: 0L,
                    faceSignature = snap.getString("faceSignature") ?: "",
                    faceEnrolledAt = snap.getLong("faceEnrolledAt") ?: 0L
                )
                backup = UserBackup(
                    user = reconstructedUser,
                    investments = emptyList(),
                    transactions = emptyList(),
                    portfolioHistory = emptyList(),
                    supportMessages = emptyList()
                )
            } else {
                // If backupJson was decoded, also ensure newest document-level status overrides are honored
                val docWithdrawalActive = snap.getBoolean("isWithdrawalActivated")
                if (docWithdrawalActive != null && docWithdrawalActive != backup.user.isWithdrawalActivated) {
                    backup = backup.copy(user = backup.user.copy(isWithdrawalActivated = docWithdrawalActive))
                }
                val docTelegramId = extractTelegramIdField(snap)
                if (docTelegramId.isNotBlank() && docTelegramId != backup.user.boundTelegramId) {
                    backup = backup.copy(user = backup.user.copy(boundTelegramId = docTelegramId))
                }
                val docAutoActive = snap.getBoolean("isAutoWithdrawalActive")
                if (docAutoActive != null) {
                    backup = backup.copy(user = backup.user.copy(isAutoWithdrawalActive = docAutoActive))
                }
                val docAutoTime = snap.getString("autoWithdrawalTime")
                if (docAutoTime != null) {
                    backup = backup.copy(user = backup.user.copy(autoWithdrawalTime = docAutoTime))
                }
                val docFullName = snap.getString("fullName")?.takeIf { it.isNotBlank() }
                if (docFullName != null && docFullName != backup.user.fullName) {
                    backup = backup.copy(user = backup.user.copy(fullName = docFullName))
                }
                val docPasswordHash = snap.getString("passwordHash")?.takeIf { it.isNotBlank() }
                if (docPasswordHash != null && docPasswordHash != backup.user.passwordHash) {
                    val backupIsHashed = PasswordHasher.isHashed(backup.user.passwordHash)
                    val docIsHashed = PasswordHasher.isHashed(docPasswordHash)
                    if (docIsHashed || !backupIsHashed) {
                        backup = backup.copy(user = backup.user.copy(passwordHash = docPasswordHash))
                    }
                }
                val docBankBoundAt = snap.getLong("bankBoundAt") ?: 0L
                val existingBankBoundAt = backup.user.bankBoundAt
                val mergedBankBoundAt = when {
                    docBankBoundAt > 0L && existingBankBoundAt > 0L -> minOf(docBankBoundAt, existingBankBoundAt)
                    docBankBoundAt > 0L -> docBankBoundAt
                    else -> existingBankBoundAt
                }
                if (mergedBankBoundAt != existingBankBoundAt) {
                    backup = backup.copy(user = backup.user.copy(bankBoundAt = mergedBankBoundAt))
                }
                if (snap.contains("faceSignature")) {
                    val docFaceSig = snap.getString("faceSignature") ?: ""
                    val docFaceEnrolledAt = snap.getLong("faceEnrolledAt") ?: 0L
                    if (docFaceSig != backup.user.faceSignature || docFaceEnrolledAt != backup.user.faceEnrolledAt) {
                        backup = backup.copy(
                            user = backup.user.copy(
                                faceSignature = docFaceSig,
                                faceEnrolledAt = docFaceEnrolledAt
                            )
                        )
                    }
                }
                val docLastArrival = snap.getLong("lastArrivalClaimTime") ?: 0L
                val docStreak = snap.getLong("arrivalStreak")?.toInt() ?: 0
                if (docLastArrival > backup.user.lastArrivalClaimTime) {
                    backup = backup.copy(
                        user = backup.user.copy(
                            lastArrivalClaimTime = docLastArrival,
                            arrivalStreak = maxOf(docStreak, backup.user.arrivalStreak)
                        )
                    )
                }
            }

            // Retrieve active investments from Firestore /investments collection
            try {
                val targetUser = backup.user.username
                val invQuery = if (!isFirebaseAdmin && !ownerUid.isNullOrBlank()) {
                    db.collection("investments")
                        .whereEqualTo("ownerUid", ownerUid)
                        .whereEqualTo("username", targetUser)
                } else {
                    db.collection("investments").whereEqualTo("username", targetUser)
                }
                val invDocs = invQuery.get().await()
                if (!invDocs.isEmpty) {
                    val remoteInvList = invDocs.documents.mapNotNull { d ->
                        try {
                            UserInvestment(
                                id = d.getLong("id")?.toInt() ?: 0,
                                username = d.getString("username") ?: targetUser,
                                planId = d.getString("planId") ?: "",
                                planName = d.getString("planName") ?: "",
                                amount = d.getDouble("amount") ?: 0.0,
                                dailyPercentage = d.getDouble("dailyPercentage") ?: 0.0,
                                durationDays = d.getLong("durationDays")?.toInt() ?: 0,
                                purchaseTimestamp = d.getLong("purchaseTimestamp") ?: System.currentTimeMillis(),
                                lastCollectedTimestamp = d.getLong("lastCollectedTimestamp") ?: System.currentTimeMillis(),
                                daysElapsed = d.getLong("daysElapsed")?.toInt() ?: 0,
                                totalClaimed = d.getDouble("totalClaimed") ?: 0.0,
                                lastDistributedDate = d.getString("lastDistributedDate") ?: ""
                            )
                        } catch (e: Exception) {
                            null
                        }
                    }
                    if (remoteInvList.isNotEmpty()) {
                        val merged = (backup.investments + remoteInvList)
                            .distinctBy { "${it.planId}_${it.purchaseTimestamp}" }
                        backup = backup.copy(investments = merged)
                    }
                }
            } catch (e: Exception) {
                Log.w(tag, "Notice loading investments from collection: ${e.message}")
            }

            // Retrieve transaction records from Firestore /transactions collection
            try {
                val targetUser = backup.user.username
                val txQuery = if (!isFirebaseAdmin && !ownerUid.isNullOrBlank()) {
                    db.collection("transactions")
                        .whereEqualTo("ownerUid", ownerUid)
                        .whereEqualTo("username", targetUser)
                } else {
                    db.collection("transactions").whereEqualTo("username", targetUser)
                }
                val txDocs = txQuery.get().await()
                if (!txDocs.isEmpty) {
                    val remoteTxList = txDocs.documents.mapNotNull { d ->
                        try {
                            InvestmentTransaction(
                                id = d.getLong("id")?.toInt() ?: 0,
                                username = d.getString("username") ?: targetUser,
                                planId = d.getString("planId") ?: "",
                                planName = d.getString("planName") ?: "",
                                type = d.getString("type") ?: "DEPOSIT",
                                totalAmount = d.getDouble("totalAmount") ?: 0.0,
                                timestamp = d.getLong("timestamp") ?: System.currentTimeMillis(),
                                status = d.getString("status") ?: "APPROVED",
                                senderName = d.getString("senderName"),
                                senderAccountNumber = d.getString("senderAccountNumber"),
                                senderBankName = d.getString("senderBankName"),
                                depositMethod = d.getString("depositMethod"),
                                adminAccountNumber = d.getString("adminAccountNumber"),
                                paymentTransactionId = d.getString("paymentTransactionId"),
                                conversionRate = d.getDouble("conversionRate"),
                                localCurrencyAmount = d.getDouble("localCurrencyAmount"),
                                referenceId = d.getString("referenceId").orEmpty()
                            )
                        } catch (e: Exception) {
                            null
                        }
                    }

                    if (remoteTxList.isNotEmpty()) {
                        fun txIdentityKey(tx: InvestmentTransaction): String {
                            return if (tx.depositMethod == "LOCAL_DEPOSIT_2" && !tx.paymentTransactionId.isNullOrBlank()) {
                                "GW_${tx.paymentTransactionId}"
                            } else {
                                "${tx.type}_${tx.totalAmount}_${tx.timestamp}"
                            }
                        }
                        fun txPriority(tx: InvestmentTransaction): Int {
                            val statusScore = when (tx.status) {
                                "APPROVED" -> 3
                                "REJECTED" -> 2
                                else -> 1
                            }
                            val markerBonus = if (tx.planId == InvestmentRepository.GATEWAY_CREDITED_MARKER) 10 else 0
                            return markerBonus + statusScore
                        }
                        val merged = (backup.transactions + remoteTxList)
                            .groupBy { txIdentityKey(it) }
                            .values
                            .map { group -> group.maxByOrNull { txPriority(it) } ?: group.first() }
                        backup = backup.copy(transactions = merged)
                    }
                }
            } catch (e: Exception) {
                Log.w(tag, "Notice loading transactions from collection: ${e.message}")
            }

            Result.success(backup)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            if (isOfflineException(e)) {
                Log.w(tag, "User @$usernameOrEmail sync deferred while offline: ${e.message}")
                Result.success(null)
            } else if (isPermissionDeniedException(e)) {
                Log.w(tag, "Remote backup for @$usernameOrEmail denied by Firestore rules.")
                Result.failure(
                    SecurityException("Cloud access denied for this account. Connect the matching Google account email and try again.")
                )
            } else {
                Log.e(tag, "Failed to download user @$usernameOrEmail from Firestore: ${e.message}", e)
                Result.failure(e)
            }
        }
    }

    suspend fun publishReferralCode(code: String, username: String): Result<Unit> = withContext(Dispatchers.IO) {
        if (!isFirebaseSignedIn()) {
            return@withContext Result.failure(IllegalStateException("Google Sign-In required."))
        }
        val cleanCode = code.trim().uppercase()
        val cleanUsername = username.trim().removePrefix("@").lowercase()
        if (cleanCode.length !in 4..24 || cleanUsername.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Invalid referral code or username."))
        }
        try {
            val data = mutableMapOf<String, Any>(
                "code" to cleanCode,
                "username" to cleanUsername,
                "createdAt" to System.currentTimeMillis()
            )
            currentOwnerUid()?.let { data["ownerUid"] = it }
            getFirestore().collection("referral_codes").document(cleanCode)
                .set(data, SetOptions.merge())
                .await()
            publishedReferralCodes[cleanCode] = cleanUsername
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.w(tag, "Notice publishing referral code $cleanCode: ${e.message}")
            Result.failure(e)
        }
    }

    suspend fun lookupReferralCode(code: String): Result<CloudReferralCodeRecord?> = withContext(Dispatchers.IO) {
        val cleanCode = code.trim().uppercase()
        if (cleanCode.length !in 4..24) {
            return@withContext Result.success(null)
        }
        if (!isFirebaseSignedIn()) {
            return@withContext Result.failure(IllegalStateException("Google Sign-In required to resolve referral code."))
        }
        if (!isNetworkConnected()) {
            return@withContext Result.failure(IllegalStateException("No internet connection."))
        }
        try {
            val snap = getFirestore().collection("referral_codes").document(cleanCode).get().await()
            if (!snap.exists()) {
                return@withContext Result.success(null)
            }
            val resolvedCode = snap.getString("code")?.trim()?.uppercase()?.ifBlank { cleanCode } ?: cleanCode
            val resolvedUser = snap.getString("username")?.trim()?.lowercase().orEmpty()
            if (resolvedUser.isBlank()) {
                Result.success(null)
            } else {
                Result.success(CloudReferralCodeRecord(code = resolvedCode, username = resolvedUser))
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.w(tag, "Referral code lookup failed for $cleanCode: ${e.message}")
            Result.failure(e)
        }
    }

    suspend fun downloadAllUsers(txSinceTimestampMs: Long = 0L): Result<List<UserBackup>> = withContext(Dispatchers.IO) {
        if (!isVerifiedFirebaseAdmin()) {
            Log.d(tag, "Skipping downloadAllUsers: verified admin Google Sign-In required.")
            return@withContext Result.success(emptyList())
        }
        try {
            val db = getFirestore()
            val list = mutableListOf<UserBackup>()
            val userPageSize = 200L
            var lastUserDoc: DocumentSnapshot? = null
            while (true) {
                var userQuery: Query = db.collection("users")
                    .orderBy(FieldPath.documentId())
                    .limit(userPageSize)
                if (lastUserDoc != null) {
                    userQuery = userQuery.startAfter(lastUserDoc)
                }
                val userSnap = userQuery.get().await()
                if (userSnap.isEmpty) break

                for (doc in userSnap.documents) {
                    var backup: UserBackup? = null
                    val json = doc.getString("backupJson")
                    if (!json.isNullOrBlank()) {
                        try {
                            backup = backupAdapter.fromJson(json)
                        } catch (e: Exception) {
                            Log.w(tag, "Error parsing backup for ${doc.id}: ${e.message}")
                        }
                    }
                    if (backup == null) {
                        val user = User(
                            username = doc.getString("username") ?: doc.id,
                            passwordHash = doc.getString("passwordHash") ?: "",
                            fullName = doc.getString("fullName") ?: "",
                            email = doc.getString("email") ?: "",
                            cashBalance = doc.getDouble("cashBalance") ?: 500.0,
                            referralBalance = doc.getDouble("referralBalance") ?: 0.0,
                            referralCode = doc.getString("referralCode") ?: "",
                            referredBy = doc.getString("referredBy"),
                            referredCount = doc.getLong("referredCount")?.toInt() ?: 0,
                            referralRewardStatus = doc.getString("referralRewardStatus") ?: "UNVERIFIED",
                            withdrawalPin = doc.getString("withdrawalPin") ?: "",
                            boundBankName = doc.getString("boundBankName"),
                            boundBankAccount = doc.getString("boundBankAccount"),
                            boundCryptoAddress = doc.getString("boundCryptoAddress"),
                            isWithdrawalLocked = doc.getBoolean("isWithdrawalLocked") ?: false,
                            withdrawalLockReason = doc.getString("withdrawalLockReason") ?: "",
                            isWithdrawalActivated = doc.getBoolean("isWithdrawalActivated") ?: false,
                            boundTelegramId = extractTelegramIdField(doc),
                            isAutoWithdrawalActive = doc.getBoolean("isAutoWithdrawalActive") ?: false,
                            autoWithdrawalTime = doc.getString("autoWithdrawalTime") ?: "",
                            autoWithdrawalAmount = doc.getDouble("autoWithdrawalAmount") ?: 0.0,
                            autoWithdrawalType = doc.getString("autoWithdrawalType") ?: "BANK",
                            lastAutoWithdrawalDate = doc.getString("lastAutoWithdrawalDate") ?: "",
                            isDeactivated = doc.getBoolean("isDeactivated") ?: false,
                            deactivationReason = doc.getString("deactivationReason") ?: "",
                            bankBoundAt = doc.getLong("bankBoundAt") ?: 0L,
                            faceSignature = doc.getString("faceSignature") ?: "",
                            faceEnrolledAt = doc.getLong("faceEnrolledAt") ?: 0L
                        )
                        backup = UserBackup(
                            user = user,
                            investments = emptyList(),
                            transactions = emptyList(),
                            portfolioHistory = emptyList()
                        )
                    } else {
                        val docWithdrawalActive = doc.getBoolean("isWithdrawalActivated")
                        if (docWithdrawalActive != null && docWithdrawalActive != backup.user.isWithdrawalActivated) {
                            backup = backup.copy(user = backup.user.copy(isWithdrawalActivated = docWithdrawalActive))
                        }
                        val docTelegramId = extractTelegramIdField(doc)
                        if (docTelegramId.isNotBlank() && docTelegramId != backup.user.boundTelegramId) {
                            backup = backup.copy(user = backup.user.copy(boundTelegramId = docTelegramId))
                        }
                        val docAutoActive = doc.getBoolean("isAutoWithdrawalActive")
                        if (docAutoActive != null) {
                            backup = backup.copy(user = backup.user.copy(isAutoWithdrawalActive = docAutoActive))
                        }
                        val docBankName = doc.getString("boundBankName")?.takeIf { it.isNotBlank() }
                        val docBankAccount = doc.getString("boundBankAccount")?.takeIf { it.isNotBlank() }
                        if (docBankName != null && backup.user.boundBankName.isNullOrBlank()) {
                            backup = backup.copy(user = backup.user.copy(boundBankName = docBankName))
                        }
                        if (docBankAccount != null && backup.user.boundBankAccount.isNullOrBlank()) {
                            backup = backup.copy(user = backup.user.copy(boundBankAccount = docBankAccount))
                        }
                        val docFullName = doc.getString("fullName")?.takeIf { it.isNotBlank() }
                        if (docFullName != null && docFullName != backup.user.fullName) {
                            backup = backup.copy(user = backup.user.copy(fullName = docFullName))
                        }
                        val docBankBoundAt = doc.getLong("bankBoundAt") ?: 0L
                        val existingBankBoundAt = backup.user.bankBoundAt
                        val mergedBankBoundAt = when {
                            docBankBoundAt > 0L && existingBankBoundAt > 0L -> minOf(docBankBoundAt, existingBankBoundAt)
                            docBankBoundAt > 0L -> docBankBoundAt
                            else -> existingBankBoundAt
                        }
                        if (mergedBankBoundAt != existingBankBoundAt) {
                            backup = backup.copy(user = backup.user.copy(bankBoundAt = mergedBankBoundAt))
                        }
                        if (doc.contains("faceSignature")) {
                            val docFaceSig = doc.getString("faceSignature") ?: ""
                            val docFaceEnrolledAt = doc.getLong("faceEnrolledAt") ?: 0L
                            if (docFaceSig != backup.user.faceSignature || docFaceEnrolledAt != backup.user.faceEnrolledAt) {
                                backup = backup.copy(
                                    user = backup.user.copy(
                                        faceSignature = docFaceSig,
                                        faceEnrolledAt = docFaceEnrolledAt
                                    )
                                )
                            }
                        }
                    }
                    list.add(backup)
                }

                if (userSnap.size() < userPageSize) break
                lastUserDoc = userSnap.documents.lastOrNull() ?: break
            }

            // Paginated fetch of /transactions (incremental when txSinceTimestampMs > 0)
            try {
                val txDocs = ArrayList<DocumentSnapshot>()
                val txPageSize = 400L
                var lastTxDoc: DocumentSnapshot? = null
                while (true) {
                    var txQuery: Query = if (txSinceTimestampMs > 0L) {
                        db.collection("transactions")
                            .whereGreaterThanOrEqualTo("timestamp", txSinceTimestampMs)
                            .orderBy("timestamp", Query.Direction.ASCENDING)
                            .limit(txPageSize)
                    } else {
                        db.collection("transactions")
                            .orderBy(FieldPath.documentId())
                            .limit(txPageSize)
                    }
                    if (lastTxDoc != null) {
                        txQuery = txQuery.startAfter(lastTxDoc)
                    }
                    val txSnap = txQuery.get().await()
                    if (txSnap.isEmpty) break
                    txDocs.addAll(txSnap.documents)
                    if (txSnap.size() < txPageSize) break
                    lastTxDoc = txSnap.documents.lastOrNull() ?: break
                }

                if (txDocs.isNotEmpty()) {
                    val remoteTxByUser = txDocs.mapNotNull { d ->
                        try {
                            val u = d.getString("username")?.trim()?.lowercase().orEmpty()
                            if (u.isBlank()) return@mapNotNull null
                            InvestmentTransaction(
                                id = d.getLong("id")?.toInt() ?: 0,
                                username = u,
                                planId = d.getString("planId") ?: "",
                                planName = d.getString("planName") ?: "",
                                type = d.getString("type") ?: "DEPOSIT",
                                totalAmount = d.getDouble("totalAmount") ?: 0.0,
                                timestamp = d.getLong("timestamp") ?: System.currentTimeMillis(),
                                status = d.getString("status") ?: "APPROVED",
                                senderName = d.getString("senderName"),
                                senderAccountNumber = d.getString("senderAccountNumber"),
                                senderBankName = d.getString("senderBankName"),
                                depositMethod = d.getString("depositMethod"),
                                adminAccountNumber = d.getString("adminAccountNumber"),
                                paymentTransactionId = d.getString("paymentTransactionId"),
                                conversionRate = d.getDouble("conversionRate"),
                                localCurrencyAmount = d.getDouble("localCurrencyAmount"),
                                referenceId = d.getString("referenceId").orEmpty()
                            )
                        } catch (_: Exception) {
                            null
                        }
                    }.groupBy { it.username.trim().lowercase() }

                    fun txIdentityKey(tx: InvestmentTransaction): String {
                        return if (tx.depositMethod == "LOCAL_DEPOSIT_2" && !tx.paymentTransactionId.isNullOrBlank()) {
                            "GW_${tx.paymentTransactionId}"
                        } else {
                            "${tx.type}_${tx.totalAmount}_${tx.timestamp}"
                        }
                    }
                    fun txPriority(tx: InvestmentTransaction): Int {
                        val statusScore = when (tx.status) {
                            "APPROVED" -> 30
                            "REJECTED" -> 20
                            else -> 10
                        }
                        val markerBonus = if (tx.planId == InvestmentRepository.GATEWAY_CREDITED_MARKER) 100 else 0
                        val senderScore = listOfNotNull(
                            tx.senderName?.takeIf { it.isNotBlank() },
                            tx.senderAccountNumber?.takeIf { it.isNotBlank() },
                            tx.senderBankName?.takeIf { it.isNotBlank() && !it.endsWith("(Profile)") }
                        ).size
                        return markerBonus + statusScore + senderScore
                    }

                    for (i in list.indices) {
                        val backup = list[i]
                        val key = backup.user.username.trim().lowercase()
                        val remoteForUser = remoteTxByUser[key].orEmpty()
                        if (remoteForUser.isNotEmpty()) {
                            val merged = (backup.transactions + remoteForUser)
                                .groupBy { txIdentityKey(it) }
                                .values
                                .map { group ->
                                    val winner = group.maxByOrNull { txPriority(it) } ?: group.first()
                                    val richestSenderName = group.firstNotNullOfOrNull { it.senderName?.takeIf { s -> s.isNotBlank() } }
                                    val richestSenderAcct = group.firstNotNullOfOrNull { it.senderAccountNumber?.takeIf { s -> s.isNotBlank() } }
                                    val explicitBank = group.firstNotNullOfOrNull {
                                        it.senderBankName?.takeIf { s -> s.isNotBlank() && !s.endsWith("(Profile)") }
                                    } ?: group.firstNotNullOfOrNull { it.senderBankName?.takeIf { s -> s.isNotBlank() } }
                                    val richestAdminAcct = group.firstNotNullOfOrNull { it.adminAccountNumber?.takeIf { s -> s.isNotBlank() } }
                                    val richestPlanName = group.firstOrNull { it.planName.contains("Proof:") }?.planName ?: winner.planName
                                    winner.copy(
                                        senderName = winner.senderName?.takeIf { it.isNotBlank() } ?: richestSenderName,
                                        senderAccountNumber = winner.senderAccountNumber?.takeIf { it.isNotBlank() } ?: richestSenderAcct,
                                        senderBankName = explicitBank ?: winner.senderBankName,
                                        adminAccountNumber = winner.adminAccountNumber?.takeIf { it.isNotBlank() } ?: richestAdminAcct,
                                        planName = richestPlanName
                                    )
                                }
                            list[i] = backup.copy(transactions = merged)
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w(tag, "Notice merging /transactions in downloadAllUsers: ${e.message}")
            }
            Result.success(list)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            if (isOfflineException(e)) {
                Log.w(tag, "Skipped downloading all users while offline: ${e.message}")
            } else if (isPermissionDeniedException(e)) {
                Log.d(tag, "downloadAllUsers skipped: admin Google Sign-In required.")
            } else {
                Log.e(tag, "Failed to download all users from Firestore: ${e.message}", e)
            }
            Result.failure(e)
        }
    }

    suspend fun saveAdminSetting(key: String, value: String): Result<Unit> = withContext(Dispatchers.IO) {
        if (!isVerifiedFirebaseAdmin()) {
            Log.d(tag, "Skipping cloud save for admin setting '$key': verified admin Google Sign-In required.")
            return@withContext Result.failure(
                SecurityException("Sign in with the verified admin Google account to save cloud settings.")
            )
        }
        try {
            val db = getFirestore()
            val docData = mapOf(
                "key" to key,
                "value" to value,
                "updatedAt" to System.currentTimeMillis()
            )
            db.collection("admin_settings").document(key)
                .set(docData, SetOptions.merge())
                .await()
            Log.d(tag, "Saved admin setting '$key' to Firestore.")
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            if (isOfflineException(e)) {
                Log.w(tag, "Deferred saving admin setting '$key' while offline: ${e.message}")
            } else if (isPermissionDeniedException(e)) {
                Log.d(tag, "Skipped saving admin setting '$key': insufficient permissions.")
            } else {
                Log.e(tag, "Failed to save admin setting '$key': ${e.message}", e)
            }
            Result.failure(e)
        }
    }

    suspend fun downloadAdminSetting(key: String): Result<String?> = withContext(Dispatchers.IO) {
        if (!isFirebaseSignedIn()) {
            Log.d(tag, "Skipping cloud fetch for admin setting '$key': awaiting Google Sign-In.")
            return@withContext Result.success(null)
        }
        try {
            val db = getFirestore()
            val snap = getDocumentWithCacheFallback(
                db.collection("admin_settings").document(key),
                "admin_settings/$key"
            )
            if (snap == null || !snap.exists()) return@withContext Result.success(null)
            val v = snap.getString("value")
            Result.success(v)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            if (isOfflineException(e)) {
                Log.w(tag, "Admin setting '$key' unavailable while offline: ${e.message}")
                Result.success(null)
            } else if (isPermissionDeniedException(e)) {
                Log.d(tag, "Skipped admin setting '$key' due to permissions.")
                Result.success(null)
            } else {
                Log.e(tag, "Failed to download admin setting '$key': ${e.message}", e)
                Result.failure(e)
            }
        }
    }

    suspend fun archiveDeletedAccount(username: String, archive: DeletedAccountArchive): Result<Unit> = withContext(Dispatchers.IO) {
        if (!isVerifiedFirebaseAdmin()) {
            Log.d(tag, "Skipping archiveDeletedAccount for @$username: verified admin Google Sign-In required.")
            return@withContext Result.failure(SecurityException("Verified admin Google Sign-In required."))
        }
        try {
            val cleanUsername = username.trim().lowercase()
            if (cleanUsername.isBlank()) return@withContext Result.failure(Exception("Empty username"))
            val db = getFirestore()
            val docData = mutableMapOf<String, Any>(
                "username" to cleanUsername,
                "email" to archive.email.trim().lowercase(),
                "fullName" to archive.fullName,
                "deletionTimestamp" to archive.deletionTimestamp,
                "deletionReason" to archive.deletionReason,
                "cashBalance" to archive.cashBalance,
                "referralBalance" to archive.referralBalance,
                "chronoTickets" to archive.chronoTickets,
                "investmentsCount" to archive.investmentsCount,
                "transactionsCount" to archive.transactionsCount,
                "backupJson" to archive.backupJson,
                "ipAddress" to archive.ipAddress
            )
            archive.boundBankName?.let { docData["boundBankName"] = it }
            archive.boundBankAccount?.let { docData["boundBankAccount"] = it }
            archive.boundCryptoAddress?.let { docData["boundCryptoAddress"] = it }

            // 1. Write archive to /deleted_accounts
            db.collection("deleted_accounts").document(cleanUsername)
                .set(docData, SetOptions.merge())
                .await()

            // 2. Blacklist username
            val userRestriction = mapOf(
                "credential" to cleanUsername,
                "type" to "USERNAME",
                "associatedUser" to cleanUsername,
                "timestamp" to archive.deletionTimestamp
            )
            db.collection("restricted_credentials").document(cleanUsername)
                .set(userRestriction, SetOptions.merge())
                .await()

            // 3. Blacklist email if present
            if (archive.email.isNotBlank()) {
                val cleanEmail = archive.email.trim().lowercase()
                val emailRestriction = mapOf(
                    "credential" to cleanEmail,
                    "type" to "EMAIL",
                    "associatedUser" to cleanUsername,
                    "timestamp" to archive.deletionTimestamp
                )
                db.collection("restricted_credentials").document(cleanEmail)
                    .set(emailRestriction, SetOptions.merge())
                    .await()
            }

            Log.d(tag, "Successfully archived decommissioned account @$cleanUsername to Firestore.")
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            if (isOfflineException(e)) {
                Log.w(tag, "Deferred archiving account @$username while offline: ${e.message}")
            } else {
                Log.e(tag, "Failed archiving decommissioned account @$username: ${e.message}", e)
            }
            Result.failure(e)
        }
    }

    suspend fun deleteActiveUser(username: String): Result<Unit> = withContext(Dispatchers.IO) {
        if (!isFirebaseSignedIn()) {
            Log.d(tag, "Skipping deleteActiveUser for @$username: awaiting Google Sign-In.")
            return@withContext Result.failure(IllegalStateException("Google Sign-In required."))
        }
        try {
            val cleanUsername = username.trim().lowercase()
            if (cleanUsername.isBlank()) return@withContext Result.failure(Exception("Empty username"))
            val db = getFirestore()
            db.collection("users").document(cleanUsername).delete().await()
            Log.d(tag, "Deleted active user @$cleanUsername from Firestore.")
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            if (isOfflineException(e)) {
                Log.w(tag, "Deferred deleting active user @$username while offline: ${e.message}")
            } else if (isPermissionDeniedException(e)) {
                Log.d(tag, "Skipped deleting active user @$username: insufficient permissions.")
            } else {
                Log.e(tag, "Failed deleting active user @$username: ${e.message}", e)
            }
            Result.failure(e)
        }
    }

    suspend fun downloadAllDeletedAccounts(): Result<List<DeletedAccountArchive>> = withContext(Dispatchers.IO) {
        if (!isVerifiedFirebaseAdmin()) {
            Log.d(tag, "Skipping downloadAllDeletedAccounts: verified admin Google Sign-In required.")
            return@withContext Result.success(emptyList())
        }
        try {
            val db = getFirestore()
            val snap = db.collection("deleted_accounts").get().await()
            val list = mutableListOf<DeletedAccountArchive>()
            for (doc in snap.documents) {
                val item = DeletedAccountArchive(
                    username = doc.getString("username") ?: doc.id,
                    email = doc.getString("email") ?: "",
                    fullName = doc.getString("fullName") ?: "",
                    deletionTimestamp = doc.getLong("deletionTimestamp") ?: System.currentTimeMillis(),
                    deletionReason = doc.getString("deletionReason") ?: "User requested decommission via verified withdrawal PIN",
                    backupJson = doc.getString("backupJson") ?: "",
                    cashBalance = doc.getDouble("cashBalance") ?: 0.0,
                    referralBalance = doc.getDouble("referralBalance") ?: 0.0,
                    chronoTickets = doc.getLong("chronoTickets")?.toInt() ?: 0,
                    boundBankName = doc.getString("boundBankName"),
                    boundBankAccount = doc.getString("boundBankAccount"),
                    boundCryptoAddress = doc.getString("boundCryptoAddress"),
                    investmentsCount = doc.getLong("investmentsCount")?.toInt() ?: 0,
                    transactionsCount = doc.getLong("transactionsCount")?.toInt() ?: 0,
                    ipAddress = doc.getString("ipAddress") ?: ""
                )
                list.add(item)
            }
            list.sortByDescending { it.deletionTimestamp }
            Result.success(list)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            if (isOfflineException(e)) {
                Log.w(tag, "Skipped downloading deleted accounts while offline: ${e.message}")
            } else {
                Log.e(tag, "Failed downloading deleted accounts: ${e.message}", e)
            }
            Result.failure(e)
        }
    }

    suspend fun checkIsCredentialRestricted(username: String, email: String): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        if (!isFirebaseSignedIn()) {
            return@withContext Pair(false, "")
        }
        try {
            val cleanUsername = username.trim().lowercase()
            val cleanEmail = email.trim().lowercase()
            val db = getFirestore()

            // Check username in deleted_accounts
            val uSnap = db.collection("deleted_accounts").document(cleanUsername).get().await()
            if (uSnap.exists()) {
                return@withContext Pair(true, "This username is invalid, please change it.")
            }

            // Check username in restricted_credentials
            val rSnap = db.collection("restricted_credentials").document(cleanUsername).get().await()
            if (rSnap.exists()) {
                return@withContext Pair(true, "This username is invalid, please change it.")
            }

            // Check email in restricted_credentials
            if (cleanEmail.isNotBlank()) {
                val eSnap = db.collection("restricted_credentials").document(cleanEmail).get().await()
                if (eSnap.exists()) {
                    val reason = eSnap.getString("reason").orEmpty()
                    return@withContext if (reason == "DUPLICATE_FACE_FRAUD") {
                        Pair(true, "This email has already been banned from Zelox due to a duplicate account / fraud violation.")
                    } else {
                        Pair(true, "This email is associated with a decommissioned account. Please use another email.")
                    }
                }
            }

            Pair(false, "")
        } catch (e: Exception) {
            Log.w(tag, "Notice checking restricted credentials: ${e.message}")
            Pair(false, "")
        }
    }

    suspend fun uploadFaceRegistryEntry(
        username: String,
        signature: String,
        enrolledAt: Long
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (!isFirebaseSignedIn()) {
            return@withContext Result.failure(IllegalStateException("Google Sign-In required."))
        }
        val cleanUsername = username.trim().removePrefix("@").lowercase()
        val cleanSig = signature.trim()
        if (cleanUsername.isBlank() || cleanSig.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Invalid face registry entry."))
        }
        try {
            val buckets = com.example.ui.face.FaceSignatureCodec.computeLshBuckets(cleanSig)
            val doc = mutableMapOf<String, Any>(
                "username" to cleanUsername,
                "signature" to cleanSig,
                "enrolledAt" to enrolledAt
            )
            if (buckets.isNotEmpty()) {
                doc["buckets"] = buckets
            }
            currentOwnerUid()?.let { doc["ownerUid"] = it }
            getFirestore().collection("face_registry").document(cleanUsername)
                .set(doc, SetOptions.merge())
                .await()
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.w(tag, "Notice uploading face registry entry for @$cleanUsername: ${e.message}")
            Result.failure(e)
        }
    }

    suspend fun deleteFaceRegistryEntry(username: String): Result<Unit> = withContext(Dispatchers.IO) {
        if (!isFirebaseSignedIn()) {
            return@withContext Result.failure(IllegalStateException("Google Sign-In required."))
        }
        val cleanUsername = username.trim().removePrefix("@").lowercase()
        if (cleanUsername.isBlank()) return@withContext Result.success(Unit)
        try {
            getFirestore().collection("face_registry").document(cleanUsername).delete().await()
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.w(tag, "Notice deleting face registry entry for @$cleanUsername: ${e.message}")
            Result.failure(e)
        }
    }

    /**
     * Scalable LSH-bucketed duplicate lookup: reads up to [limitCount] candidate face_registry docs
     * matching the candidate's LSH buckets (plus a bounded fallback of recent legacy docs if needed),
     * avoiding O(N) full-collection scans on every user's phone at 1,000+ users.
     */
    suspend fun downloadCandidateFaceRegistryEntriesStrict(
        candidateSignature: String,
        limitCount: Long = 100L
    ): Result<List<com.example.ui.face.FaceRegistryRecord>> = withContext(Dispatchers.IO) {
        if (!isNetworkConnected()) {
            return@withContext Result.failure(IllegalStateException("Internet connection is required for Face KYC verification."))
        }
        if (!isFirebaseSignedIn()) {
            return@withContext Result.failure(IllegalStateException("Please sign in with Google before completing Face KYC."))
        }
        val buckets = com.example.ui.face.FaceSignatureCodec.computeLshBuckets(candidateSignature)
        if (buckets.isEmpty()) {
            return@withContext downloadAllFaceRegistryEntriesStrict()
        }
        try {
            val db = getFirestore()
            val bucketSnap = db.collection("face_registry")
                .whereArrayContainsAny("buckets", buckets.take(10))
                .limit(limitCount)
                .get()
                .await()

            val byUser = LinkedHashMap<String, com.example.ui.face.FaceRegistryRecord>()
            fun collectDocs(docs: List<DocumentSnapshot>) {
                for (doc in docs) {
                    val user = doc.getString("username")?.trim()?.lowercase().orEmpty().ifBlank { doc.id.lowercase() }
                    val sig = doc.getString("signature")?.trim().orEmpty()
                    val enrolledAt = doc.getLong("enrolledAt") ?: 0L
                    if (user.isNotBlank() && sig.isNotBlank()) {
                        byUser[user] = com.example.ui.face.FaceRegistryRecord(
                            username = user,
                            signature = sig,
                            enrolledAt = enrolledAt
                        )
                    }
                }
            }
            collectDocs(bucketSnap.documents)

            // Bounded recent fallback so pre-migration legacy entries without `buckets` are still covered
            if (byUser.size < 40) {
                val recentSnap = db.collection("face_registry")
                    .orderBy("enrolledAt", Query.Direction.DESCENDING)
                    .limit(limitCount)
                    .get()
                    .await()
                collectDocs(recentSnap.documents)
            }
            Result.success(byUser.values.toList())
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.w(tag, "Bucketed face registry lookup failed: ${e.message}")
            Result.failure(e)
        }
    }

    suspend fun downloadAllFaceRegistryEntries(): List<com.example.ui.face.FaceRegistryRecord> =
        downloadAllFaceRegistryEntriesStrict().getOrDefault(emptyList())

    suspend fun downloadAllFaceRegistryEntriesStrict(): Result<List<com.example.ui.face.FaceRegistryRecord>> = withContext(Dispatchers.IO) {
        if (!isNetworkConnected()) {
            return@withContext Result.failure(IllegalStateException("Internet connection is required for Face KYC verification."))
        }
        if (!isFirebaseSignedIn()) {
            return@withContext Result.failure(IllegalStateException("Please sign in with Google before completing Face KYC."))
        }
        try {
            val snap = getFirestore().collection("face_registry").limit(500L).get().await()
            val list = snap.documents.mapNotNull { doc ->
                val user = doc.getString("username")?.trim()?.lowercase().orEmpty().ifBlank { doc.id.lowercase() }
                val sig = doc.getString("signature")?.trim().orEmpty()
                val enrolledAt = doc.getLong("enrolledAt") ?: 0L
                if (user.isBlank() || sig.isBlank()) null
                else com.example.ui.face.FaceRegistryRecord(username = user, signature = sig, enrolledAt = enrolledAt)
            }
            Result.success(list)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.w(tag, "Strict download of face registry failed: ${e.message}")
            Result.failure(e)
        }
    }

    suspend fun banEmailForDuplicateFaceFraud(
        email: String,
        associatedUsername: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (!isFirebaseSignedIn()) {
            return@withContext Result.failure(IllegalStateException("Google Sign-In required."))
        }
        val cleanEmail = email.trim().lowercase()
        val cleanUser = associatedUsername.trim().removePrefix("@").lowercase()
        if (cleanEmail.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Blank email."))
        }
        try {
            val doc = mutableMapOf<String, Any>(
                "credential" to cleanEmail,
                "type" to "EMAIL",
                "associatedUser" to cleanUser,
                "reason" to "DUPLICATE_FACE_FRAUD",
                "timestamp" to System.currentTimeMillis()
            )
            currentOwnerUid()?.let { doc["ownerUid"] = it }
            getFirestore().collection("restricted_credentials").document(cleanEmail)
                .set(doc, SetOptions.merge())
                .await()
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.w(tag, "Notice banning fraud email $cleanEmail: ${e.message}")
            Result.failure(e)
        }
    }

    suspend fun unbanFraudEmail(email: String): Result<Unit> = withContext(Dispatchers.IO) {
        if (!isVerifiedFirebaseAdmin()) {
            return@withContext Result.failure(SecurityException("Verified admin required to unban email."))
        }
        val cleanEmail = email.trim().lowercase()
        if (cleanEmail.isBlank()) return@withContext Result.success(Unit)
        try {
            getFirestore().collection("restricted_credentials").document(cleanEmail).delete().await()
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.w(tag, "Notice unbanning email $cleanEmail: ${e.message}")
            Result.failure(e)
        }
    }

    suspend fun saveTransactionReport(report: TransactionReport): Result<Unit> = withContext(Dispatchers.IO) {
        if (!isFirebaseSignedIn()) {
            Log.d(tag, "Skipping saveTransactionReport ${report.reportId}: awaiting Google Sign-In.")
            return@withContext Result.failure(IllegalStateException("Google Sign-In required."))
        }
        try {
            val db = getFirestore()
            val data = mutableMapOf<String, Any>(
                "reportId" to report.reportId,
                "referenceId" to report.referenceId,
                "transactionId" to report.transactionId,
                "username" to report.username,
                "transactionType" to report.transactionType,
                "planName" to report.planName,
                "totalAmount" to report.totalAmount,
                "transactionStatus" to report.transactionStatus,
                "transactionTimestamp" to report.transactionTimestamp,
                "reason" to report.reason,
                "disputeStatus" to report.disputeStatus,
                "adminNote" to report.adminNote,
                "reportedAt" to report.reportedAt,
                "updatedAt" to report.updatedAt
            )
            report.localCurrencyAmount?.let { data["localCurrencyAmount"] = it }
            report.conversionRate?.let { data["conversionRate"] = it }
            report.depositMethod?.let { data["depositMethod"] = it }
            currentOwnerUid()?.let { data["ownerUid"] = it }

            db.collection("transaction_reports").document(report.reportId)
                .set(data, SetOptions.merge())
                .await()
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            if (isOfflineException(e)) {
                Log.w(tag, "Deferred saving transaction report ${report.reportId} while offline: ${e.message}")
            } else {
                Log.e(tag, "Failed to save transaction report ${report.reportId}: ${e.message}", e)
            }
            Result.failure(e)
        }
    }

    suspend fun downloadTransactionReportsForUser(username: String): Result<List<TransactionReport>> = withContext(Dispatchers.IO) {
        if (!isFirebaseSignedIn()) {
            return@withContext Result.success(emptyList())
        }
        try {
            val db = getFirestore()
            val snap = db.collection("transaction_reports")
                .whereEqualTo("username", username.trim().lowercase())
                .get()
                .await()
            val list = snap.documents.mapNotNull { parseTransactionReportDoc(it) }
            Result.success(list)
        } catch (e: Exception) {
            Log.w(tag, "Failed downloading reports for @$username: ${e.message}")
            Result.failure(e)
        }
    }

    suspend fun downloadAllTransactionReports(): Result<List<TransactionReport>> = withContext(Dispatchers.IO) {
        if (!isVerifiedFirebaseAdmin()) {
            return@withContext Result.success(emptyList())
        }
        try {
            val db = getFirestore()
            val snap = db.collection("transaction_reports").get().await()
            val list = snap.documents.mapNotNull { parseTransactionReportDoc(it) }
            Result.success(list)
        } catch (e: Exception) {
            Log.w(tag, "Failed downloading all transaction reports: ${e.message}")
            Result.failure(e)
        }
    }

    private fun parseTransactionReportDoc(doc: com.google.firebase.firestore.DocumentSnapshot): TransactionReport? {
        return try {
            val reportId = doc.getString("reportId") ?: doc.id
            val referenceId = doc.getString("referenceId").orEmpty()
            val username = doc.getString("username").orEmpty()
            if (reportId.isBlank() || referenceId.isBlank() || username.isBlank()) return null
            TransactionReport(
                reportId = reportId,
                referenceId = referenceId,
                transactionId = doc.getLong("transactionId")?.toInt() ?: 0,
                username = username,
                transactionType = doc.getString("transactionType") ?: "DEPOSIT",
                planName = doc.getString("planName").orEmpty(),
                totalAmount = doc.getDouble("totalAmount") ?: 0.0,
                localCurrencyAmount = doc.getDouble("localCurrencyAmount"),
                conversionRate = doc.getDouble("conversionRate"),
                depositMethod = doc.getString("depositMethod"),
                transactionStatus = doc.getString("transactionStatus") ?: "APPROVED",
                transactionTimestamp = doc.getLong("transactionTimestamp") ?: System.currentTimeMillis(),
                reason = doc.getString("reason").orEmpty(),
                disputeStatus = doc.getString("disputeStatus") ?: DisputeStatus.LOGGED.code,
                adminNote = doc.getString("adminNote").orEmpty(),
                reportedAt = doc.getLong("reportedAt") ?: System.currentTimeMillis(),
                updatedAt = doc.getLong("updatedAt") ?: System.currentTimeMillis()
            )
        } catch (_: Exception) {
            null
        }
    }

    suspend fun unlinkUserTelegramLock(
        username: String,
        telegramId: String,
        revokeWithdrawalActivation: Boolean = true
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (!isVerifiedFirebaseAdmin()) {
            return@withContext Result.failure(SecurityException("Verified admin Google Sign-In required."))
        }
        try {
            val cleanUsername = username.trim().lowercase()
            if (cleanUsername.isBlank()) return@withContext Result.failure(Exception("Empty username"))
            val db = getFirestore()

            val cleanTgId = telegramId.trim()
            if (cleanTgId.isNotBlank()) {
                db.collection("telegram_locks").document(cleanTgId).delete().await()
            }

            val updates = mutableMapOf<String, Any>(
                "boundTelegramId" to FieldValue.delete(),
                "withdrawalActivatedAt" to FieldValue.delete(),
                "updatedAt" to System.currentTimeMillis()
            )
            if (revokeWithdrawalActivation) {
                updates["isWithdrawalActivated"] = false
            }
            db.collection("users").document(cleanUsername)
                .set(updates, SetOptions.merge())
                .await()

            Log.d(tag, "Unlinked Telegram lock '$cleanTgId' for @$cleanUsername (revoke=$revokeWithdrawalActivation)")
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            if (isOfflineException(e)) {
                Log.w(tag, "Deferred unlinking Telegram lock for @$username while offline: ${e.message}")
            } else if (isPermissionDeniedException(e)) {
                Log.d(tag, "Skipped unlinking Telegram lock for @$username: insufficient permissions.")
            } else {
                Log.e(tag, "Failed to unlink Telegram lock for @$username: ${e.message}", e)
            }
            Result.failure(e)
        }
    }

    suspend fun downloadTelegramFraudLogs(): Result<List<TelegramFraudLog>> = withContext(Dispatchers.IO) {
        if (!isVerifiedFirebaseAdmin()) {
            return@withContext Result.success(emptyList())
        }
        try {
            val db = getFirestore()
            val snap = db.collection("telegram_fraud_logs")
                .orderBy("timestamp", Query.Direction.DESCENDING)
                .limit(100)
                .get()
                .await()
            val logs = snap.documents.mapNotNull { doc ->
                try {
                    val tgRaw = doc.get("telegramId")
                    val tgId = when (tgRaw) {
                        is String -> tgRaw.trim()
                        is Number -> tgRaw.toLong().toString()
                        else -> ""
                    }
                    val existingRaw = doc.get("existingBoundTelegramId")
                    val existingTg = when (existingRaw) {
                        is String -> existingRaw.trim()
                        is Number -> existingRaw.toLong().toString()
                        else -> ""
                    }
                    TelegramFraudLog(
                        id = doc.id,
                        type = doc.getString("type") ?: "DOUBLE_ACTIVATION_ATTEMPT",
                        telegramId = tgId,
                        telegramUsername = doc.getString("telegramUsername").orEmpty(),
                        boundUsername = doc.getString("boundUsername").orEmpty(),
                        attemptedUsername = doc.getString("attemptedUsername").orEmpty(),
                        existingBoundTelegramId = existingTg,
                        timestamp = doc.getLong("timestamp") ?: 0L
                    )
                } catch (_: Exception) {
                    null
                }
            }
            Result.success(logs)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            if (isOfflineException(e)) {
                Log.w(tag, "Skipped downloading telegram_fraud_logs while offline: ${e.message}")
            } else {
                Log.w(tag, "Failed downloading telegram_fraud_logs: ${e.message}")
            }
            Result.failure(e)
        }
    }

    suspend fun saveRewardSubmission(submission: RewardSubmission): Result<Unit> = withContext(Dispatchers.IO) {
        if (!isFirebaseSignedIn()) {
            Log.d(tag, "Skipping saveRewardSubmission ${submission.submissionId}: awaiting Google Sign-In.")
            return@withContext Result.failure(IllegalStateException("Google Sign-In required."))
        }
        try {
            val db = getFirestore()
            val cleanScreenshotsJson = if (submission.screenshotsCleared) "[]" else submission.screenshotsJson
            val data = mutableMapOf<String, Any>(
                "submissionId" to submission.submissionId,
                "missionId" to submission.missionId,
                "missionTitle" to submission.missionTitle,
                "username" to submission.username.trim().lowercase(),
                "rewardAmount" to submission.rewardAmount,
                "inputPromptSnapshot" to submission.inputPromptSnapshot,
                "userResponseText" to submission.userResponseText,
                "screenshotsJson" to cleanScreenshotsJson,
                "screenshotsCountAtSubmit" to submission.screenshotsCountAtSubmit,
                "screenshotsCleared" to submission.screenshotsCleared,
                "status" to submission.status,
                "adminNote" to submission.adminNote,
                "isResubmitRestricted" to submission.isResubmitRestricted,
                "payoutCredited" to submission.payoutCredited,
                "attemptCount" to submission.attemptCount,
                "submittedAt" to submission.submittedAt,
                "updatedAt" to submission.updatedAt
            )
            currentOwnerUid()?.let { data["ownerUid"] = it }
            db.collection("reward_submissions").document(submission.submissionId)
                .set(data, SetOptions.merge())
                .await()
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            if (isOfflineException(e)) {
                Log.w(tag, "Deferred saving reward submission ${submission.submissionId} while offline: ${e.message}")
            } else {
                Log.e(tag, "Failed saving reward submission ${submission.submissionId}: ${e.message}", e)
            }
            Result.failure(e)
        }
    }

    suspend fun downloadRewardSubmissionsForUser(username: String): Result<List<RewardSubmission>> = withContext(Dispatchers.IO) {
        if (!isFirebaseSignedIn()) {
            return@withContext Result.success(emptyList())
        }
        try {
            val clean = username.trim().lowercase()
            if (clean.isBlank()) return@withContext Result.success(emptyList())
            if (!isNetworkConnected()) {
                return@withContext Result.success(emptyList())
            }
            val db = getFirestore()
            val snap = db.collection("reward_submissions")
                .whereEqualTo("username", clean)
                .get()
                .await()
            val list = snap.documents.mapNotNull { parseRewardSubmissionDoc(it) }
            Result.success(list)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            if (isOfflineException(e)) {
                Log.w(tag, "Skipped downloading reward submissions for @$username while offline: ${e.message}")
                Result.success(emptyList())
            } else if (isPermissionDeniedException(e)) {
                Log.d(tag, "Skipped downloading reward submissions for @$username: insufficient permissions.")
                Result.success(emptyList())
            } else {
                Log.w(tag, "Failed downloading reward submissions for @$username: ${e.message}")
                Result.failure(e)
            }
        }
    }

    suspend fun downloadAllRewardSubmissions(): Result<List<RewardSubmission>> = withContext(Dispatchers.IO) {
        if (!isVerifiedFirebaseAdmin()) {
            return@withContext Result.success(emptyList())
        }
        try {
            if (!isNetworkConnected()) {
                return@withContext Result.success(emptyList())
            }
            val db = getFirestore()
            val snap = db.collection("reward_submissions").get().await()
            val list = snap.documents.mapNotNull { parseRewardSubmissionDoc(it) }
            Result.success(list)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            if (isOfflineException(e)) {
                Log.w(tag, "Skipped downloading all reward submissions while offline: ${e.message}")
                Result.success(emptyList())
            } else {
                Log.w(tag, "Failed downloading all reward submissions: ${e.message}")
                Result.failure(e)
            }
        }
    }

    private fun parseRewardSubmissionDoc(doc: DocumentSnapshot): RewardSubmission? {
        return try {
            val submissionId = doc.getString("submissionId")?.takeIf { it.isNotBlank() } ?: doc.id
            val missionId = doc.getString("missionId").orEmpty()
            val username = doc.getString("username").orEmpty().trim().lowercase()
            if (submissionId.isBlank() || missionId.isBlank() || username.isBlank()) return null
            val cleared = doc.getBoolean("screenshotsCleared") ?: false
            val rawScreenshots = if (cleared) "[]" else (doc.getString("screenshotsJson") ?: "[]")
            RewardSubmission(
                submissionId = submissionId,
                missionId = missionId,
                missionTitle = doc.getString("missionTitle").orEmpty(),
                username = username,
                rewardAmount = doc.getDouble("rewardAmount") ?: 0.0,
                inputPromptSnapshot = doc.getString("inputPromptSnapshot").orEmpty(),
                userResponseText = doc.getString("userResponseText").orEmpty(),
                screenshotsJson = rawScreenshots,
                screenshotsCountAtSubmit = doc.getLong("screenshotsCountAtSubmit")?.toInt() ?: 0,
                screenshotsCleared = cleared,
                status = doc.getString("status") ?: MissionSubmissionStatus.SUBMITTED.code,
                adminNote = doc.getString("adminNote").orEmpty(),
                isResubmitRestricted = doc.getBoolean("isResubmitRestricted") ?: false,
                payoutCredited = doc.getBoolean("payoutCredited") ?: false,
                attemptCount = doc.getLong("attemptCount")?.toInt() ?: 1,
                submittedAt = doc.getLong("submittedAt") ?: System.currentTimeMillis(),
                updatedAt = doc.getLong("updatedAt") ?: System.currentTimeMillis()
            )
        } catch (_: Exception) {
            null
        }
    }

    suspend fun saveAppErrorLog(logEntry: com.example.diagnostics.AppErrorLog): Result<Unit> = withContext(Dispatchers.IO) {
        if (!isFirebaseSignedIn()) {
            return@withContext Result.failure(IllegalStateException("Awaiting Google Sign-In"))
        }
        try {
            if (!isNetworkConnected()) {
                return@withContext Result.failure(IllegalStateException("Client offline"))
            }
            val db = getFirestore()
            val data = mutableMapOf<String, Any>(
                "errorId" to logEntry.errorId,
                "category" to logEntry.category,
                "screenOrSource" to logEntry.screenOrSource,
                "username" to logEntry.username.trim().lowercase(),
                "userFriendlyMessage" to logEntry.userFriendlyMessage,
                "technicalTitle" to logEntry.technicalTitle,
                "rawMessage" to logEntry.rawMessage,
                "stackTrace" to logEntry.stackTrace.take(6000),
                "appVersion" to logEntry.appVersion,
                "androidVersion" to logEntry.androidVersion,
                "deviceModel" to logEntry.deviceModel,
                "isFatal" to logEntry.isFatal,
                "isResolved" to logEntry.isResolved,
                "timestamp" to logEntry.timestamp
            )
            currentOwnerUid()?.let { data["ownerUid"] = it }
            db.collection("app_error_logs").document(logEntry.errorId)
                .set(data, SetOptions.merge())
                .await()
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun downloadAppErrorLogs(limitCount: Long = 100L): Result<List<com.example.diagnostics.AppErrorLog>> = withContext(Dispatchers.IO) {
        if (!isVerifiedFirebaseAdmin()) {
            return@withContext Result.success(emptyList())
        }
        try {
            if (!isNetworkConnected()) {
                return@withContext Result.success(emptyList())
            }
            val db = getFirestore()
            val snap = db.collection("app_error_logs")
                .orderBy("timestamp", Query.Direction.DESCENDING)
                .limit(limitCount)
                .get()
                .await()
            val list = snap.documents.mapNotNull { doc ->
                try {
                    val errorId = doc.getString("errorId")?.takeIf { it.isNotBlank() } ?: doc.id
                    com.example.diagnostics.AppErrorLog(
                        errorId = errorId,
                        category = doc.getString("category").orEmpty().ifBlank { "UI_ACTION" },
                        screenOrSource = doc.getString("screenOrSource").orEmpty().ifBlank { "App" },
                        username = doc.getString("username").orEmpty().ifBlank { "guest" },
                        userFriendlyMessage = doc.getString("userFriendlyMessage").orEmpty(),
                        technicalTitle = doc.getString("technicalTitle").orEmpty(),
                        rawMessage = doc.getString("rawMessage").orEmpty(),
                        stackTrace = doc.getString("stackTrace").orEmpty(),
                        appVersion = doc.getString("appVersion").orEmpty(),
                        androidVersion = doc.getString("androidVersion").orEmpty(),
                        deviceModel = doc.getString("deviceModel").orEmpty(),
                        isFatal = doc.getBoolean("isFatal") ?: false,
                        isResolved = doc.getBoolean("isResolved") ?: false,
                        syncedToCloud = true,
                        timestamp = doc.getLong("timestamp") ?: System.currentTimeMillis()
                    )
                } catch (_: Exception) {
                    null
                }
            }
            Result.success(list)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            if (isOfflineException(e)) {
                Result.success(emptyList())
            } else {
                Result.failure(e)
            }
        }
    }

    suspend fun deleteAppErrorLog(errorId: String): Result<Unit> = withContext(Dispatchers.IO) {
        if (!isVerifiedFirebaseAdmin()) {
            return@withContext Result.failure(SecurityException("Verified admin Google Sign-In required."))
        }
        try {
            if (!isNetworkConnected()) return@withContext Result.success(Unit)
            getFirestore().collection("app_error_logs").document(errorId).delete().await()
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun saveAdminAuditLog(entry: AdminAuditEntry): Result<Unit> = withContext(Dispatchers.IO) {
        if (!isVerifiedFirebaseAdmin()) {
            Log.d(tag, "Skipping saveAdminAuditLog: verified admin Google Sign-In required.")
            return@withContext Result.failure(SecurityException("Verified admin Google Sign-In required."))
        }
        try {
            if (!isNetworkConnected()) {
                return@withContext Result.failure(IllegalStateException("Client offline"))
            }
            val db = getFirestore()
            val data = mapOf<String, Any>(
                "id" to entry.id,
                "actor" to entry.actor,
                "target" to entry.target,
                "action" to entry.action.code,
                "details" to AdminAuditCodec.sanitizeDetails(entry.details),
                "timestampMs" to entry.timestampMs
            )
            db.collection("admin_audit_logs").document(entry.id)
                .set(data)
                .await()
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            if (isOfflineException(e) || isPermissionDeniedException(e)) {
                Log.d(tag, "Deferred saveAdminAuditLog ${entry.id}: ${e.message}")
            } else {
                Log.w(tag, "Failed saveAdminAuditLog ${entry.id}: ${e.message}")
            }
            Result.failure(e)
        }
    }

    suspend fun downloadAdminAuditLogs(limitCount: Long = 100L): Result<List<AdminAuditEntry>> = withContext(Dispatchers.IO) {
        if (!isVerifiedFirebaseAdmin()) {
            return@withContext Result.success(emptyList())
        }
        try {
            if (!isNetworkConnected()) {
                return@withContext Result.success(emptyList())
            }
            val db = getFirestore()
            val snap = db.collection("admin_audit_logs")
                .orderBy("timestampMs", Query.Direction.DESCENDING)
                .limit(limitCount)
                .get()
                .await()
            val list = snap.documents.mapNotNull { doc ->
                try {
                    val id = doc.getString("id")?.takeIf { it.isNotBlank() } ?: doc.id
                    AdminAuditEntry(
                        id = id,
                        actor = doc.getString("actor").orEmpty().ifBlank { "admin" },
                        target = doc.getString("target").orEmpty().ifBlank { "system" },
                        action = AdminAuditAction.fromCode(doc.getString("action").orEmpty()),
                        details = AdminAuditCodec.sanitizeDetails(doc.getString("details").orEmpty()),
                        timestampMs = doc.getLong("timestampMs") ?: 0L
                    )
                } catch (_: Exception) {
                    null
                }
            }
            Result.success(list)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            if (isOfflineException(e) || isPermissionDeniedException(e)) {
                Result.success(emptyList())
            } else {
                Result.failure(e)
            }
        }
    }

    suspend fun getEmailMarketingOptOut(username: String): Result<Boolean> = withContext(Dispatchers.IO) {
        try {
            val cleanUsername = username.trim().lowercase()
            if (cleanUsername.isBlank() || !isFirebaseSignedIn()) {
                return@withContext Result.success(false)
            }
            val snap = getFirestore().collection("users").document(cleanUsername).get().await()
            val optedOut = snap.getBoolean("emailMarketingOptOut") ?: false
            Result.success(optedOut)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun setEmailMarketingOptOut(username: String, optOut: Boolean): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val cleanUsername = username.trim().lowercase()
            if (cleanUsername.isBlank()) {
                return@withContext Result.failure(IllegalArgumentException("Username is empty."))
            }
            if (!isFirebaseSignedIn()) {
                return@withContext Result.failure(IllegalStateException("Sign in with Google to save email preferences."))
            }
            val updates = mapOf<String, Any>(
                "emailMarketingOptOut" to optOut,
                "updatedAt" to System.currentTimeMillis()
            )
            getFirestore().collection("users").document(cleanUsername)
                .update(updates)
                .await()
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}

data class TelegramFraudLog(
    val id: String,
    val type: String,
    val telegramId: String,
    val telegramUsername: String = "",
    val boundUsername: String = "",
    val attemptedUsername: String = "",
    val existingBoundTelegramId: String = "",
    val timestamp: Long = 0L
)
