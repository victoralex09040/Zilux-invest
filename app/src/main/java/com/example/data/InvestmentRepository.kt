package com.example.data

import android.content.Context
import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.random.Random
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.Calendar

class InvestmentRepository(private val db: AppDatabase) {
    companion object {
        const val GATEWAY_CREDITED_MARKER = "GATEWAY_CREDITED"
        private const val REFERRAL_LETTERS = "ABCDEFGHJKLMNPQRSTUVWXYZ"
        private const val REFERRAL_DIGITS = "23456789"
        private const val REFERRAL_ALPHANUM = REFERRAL_LETTERS + REFERRAL_DIGITS

        /**
         * Generates an 8-character uppercase alphanumeric referral code (no hyphens/symbols)
         * guaranteed to contain both letters and digits, avoiding collisions with existing codes.
         */
        fun generateAlphanumericReferralCode(
            existingCodes: Set<String> = emptySet(),
            random: Random = Random.Default
        ): String {
            repeat(64) {
                val chars = CharArray(8) { idx ->
                    when (idx) {
                        0 -> REFERRAL_LETTERS[random.nextInt(REFERRAL_LETTERS.length)]
                        1 -> REFERRAL_DIGITS[random.nextInt(REFERRAL_DIGITS.length)]
                        else -> REFERRAL_ALPHANUM[random.nextInt(REFERRAL_ALPHANUM.length)]
                    }
                }
                // Shuffle positions so letters and digits are distributed naturally
                for (i in chars.lastIndex downTo 1) {
                    val j = random.nextInt(i + 1)
                    val tmp = chars[i]
                    chars[i] = chars[j]
                    chars[j] = tmp
                }
                val candidate = String(chars)
                if (existingCodes.none { it.equals(candidate, ignoreCase = true) }) {
                    return candidate
                }
            }
            return buildString {
                append(REFERRAL_LETTERS[random.nextInt(REFERRAL_LETTERS.length)])
                append(REFERRAL_DIGITS[random.nextInt(REFERRAL_DIGITS.length)])
                repeat(6) { append(REFERRAL_ALPHANUM[random.nextInt(REFERRAL_ALPHANUM.length)]) }
            }
        }
    }

    private val userDao = db.userDao()
    private val planDao = db.investmentPlanDao()
    private val investmentDao = db.userInvestmentDao()
    private val historyDao = db.portfolioHistoryDao()
    private val transactionDao = db.transactionDao()
    private val notificationDao = db.notificationDao()
    private val reportDao = db.transactionReportDao()
    private val rewardMissionDao = db.rewardMissionDao()
    private val rewardSubmissionDao = db.rewardSubmissionDao()
    private val ledgerMutex = Mutex()

    private suspend fun nextUniqueReferenceId(): String {
        repeat(12) {
            val candidate = TransactionReferenceUtils.generateEightDigitReferenceId(emptySet())
            if (transactionDao.getTransactionByReferenceId(candidate) == null) {
                return candidate
            }
        }
        return TransactionReferenceUtils.generateEightDigitReferenceId(emptySet())
    }

    private suspend fun insertTransactionWithRef(tx: InvestmentTransaction): InvestmentTransaction {
        val ensured = if (TransactionReferenceUtils.isValidEightDigitReferenceId(tx.referenceId)) {
            tx.copy(referenceId = tx.referenceId.trim())
        } else {
            tx.copy(referenceId = nextUniqueReferenceId())
        }
        transactionDao.insertTransaction(ensured)
        return ensured
    }

    suspend fun backfillMissingTransactionReferenceIds() = ledgerMutex.withLock {
        val needingBackfill = transactionDao.getTransactionsNeedingReferenceBackfill()
        for (tx in needingBackfill) {
            if (!TransactionReferenceUtils.isValidEightDigitReferenceId(tx.referenceId)) {
                transactionDao.updateTransaction(tx.copy(referenceId = tx.resolvedReferenceId()))
            }
        }
    }

    private suspend fun findUserNormalized(username: String): User? {
        val trimmed = username.trim()
        if (trimmed.isBlank()) return null
        return userDao.getUserOneShot(trimmed)
            ?: userDao.getUserOneShot(trimmed.lowercase())
            ?: userDao.getAllUsersOneShot().firstOrNull { it.username.equals(trimmed, ignoreCase = true) }
    }

    suspend fun getTransactionById(id: Int): InvestmentTransaction? = transactionDao.getTransactionById(id)

    suspend fun getUserByUsernameNormalized(username: String): User? = findUserNormalized(username)

    // Seeds default admin account separately from personal user accounts (e.g. @vickzy)
    suspend fun seedMockMarketPlansIfNeeded() {
        val existingAdmin = userDao.getUserOneShot("admin")
        if (existingAdmin == null) {
            userDao.insertUser(
                User(
                    username = "admin",
                    passwordHash = "", // Unclaimed until configured
                    fullName = "Master Administrator",
                    email = "admin@zelox.com",
                    cashBalance = 1000000.00,
                    referralCode = "ZELOXADM"
                )
            )
        } else if (existingAdmin.email.equals(AdminAuthPolicy.PRIMARY_ADMIN_EMAIL, ignoreCase = true)) {
            // Unlink personal admin email so it always stays bound to the user's real account (@vickzy)
            userDao.updateUser(existingAdmin.copy(email = "admin@zelox.com"))
        }
    }

    // --- Authentication, Sessions, and Credentials ---
    fun observeUser(username: String): Flow<User?> = userDao.getUser(username)

    suspend fun getUserOneShot(username: String): User? = userDao.getUserOneShot(username)

    suspend fun getUserByEmailOneShot(email: String): User? =
        userDao.getUserByEmailOneShot(email.trim().lowercase())

    suspend fun isReferralCodeValid(referralCodeUsed: String?): Boolean {
        val cleanRefCode = referralCodeUsed?.trim()
        if (cleanRefCode.isNullOrBlank()) return true
        if (userDao.getUserByReferralCode(cleanRefCode) != null) return true
        return userDao.getAllUsersOneShot().any {
            it.referralCode.equals(cleanRefCode, ignoreCase = true)
        }
    }

    suspend fun signUp(
        username: String,
        passwordRaw: String,
        fullName: String,
        email: String,
        referralCodeUsed: String?,
        ipAddress: String = "",
        verifiedCloudReferralCode: String? = null,
        allowUnverifiedCrossDeviceReferral: Boolean = false
    ): Boolean = ledgerMutex.withLock {
        db.withTransaction {
            val cleanUsername = ReservedUsernamePolicy.normalize(username)
            val normalizedFullName = WithdrawalProfilePolicy.normalizeAccountHolderName(fullName)
            if (cleanUsername.isBlank() || normalizedFullName.isBlank()) return@withTransaction false
            ReservedUsernamePolicy.validateNewUsername(cleanUsername)?.let { throw Exception(it) }
            if (!WithdrawalProfilePolicy.hasValidAccountHolderName(normalizedFullName)) {
                throw Exception(WithdrawalProfilePolicy.REAL_NAME_VALIDATION_ERROR)
            }
            ForgotPasswordHelper.validateStrongPassword(passwordRaw)?.let { throw Exception(it) }
            val existing = userDao.getUserOneShot(cleanUsername)
            if (existing != null) return@withTransaction false

            val allUsers = userDao.getAllUsersOneShot()
            val existingCodes = allUsers.map { it.referralCode }.toSet()

            // Generate an 8-character uppercase alphanumeric referral code (e.g. K7M9P2X4)
            val personalRefCode = generateAlphanumericReferralCode(existingCodes)

            // Validate matching referral code used (local Room OR cloud /referral_codes lookup)
            var referrerUser: User? = null
            var resolvedReferredBy: String? = null
            val cleanRefCode = referralCodeUsed?.trim()
            if (!cleanRefCode.isNullOrBlank()) {
                referrerUser = userDao.getUserByReferralCode(cleanRefCode)
                    ?: allUsers.find { it.referralCode.equals(cleanRefCode, ignoreCase = true) }
                resolvedReferredBy = when {
                    referrerUser != null -> referrerUser.referralCode
                    !verifiedCloudReferralCode.isNullOrBlank() -> verifiedCloudReferralCode.trim().uppercase()
                    allowUnverifiedCrossDeviceReferral &&
                        cleanRefCode.matches(Regex("^[A-Za-z0-9]{4,24}$")) -> cleanRefCode.uppercase()
                    else -> throw Exception("The entered referral invite code is invalid.")
                }
            }

            val startingBalance = 1.00 // Fixed $1 signup bonus

            val hashedPassword = PasswordHasher.hashPasswordAsync(passwordRaw)
            val newUser = User(
                username = cleanUsername,
                passwordHash = hashedPassword,
                fullName = normalizedFullName,
                email = email.trim().lowercase(),
                cashBalance = startingBalance,
                referralCode = personalRefCode,
                referredBy = resolvedReferredBy, // Save canonical referral code
                ipAddress = ipAddress.trim(),
                lastLoginTime = System.currentTimeMillis()
            )
            userDao.insertUser(newUser)
            android.util.Log.d("ZeloxSync", "User registered locally: $cleanUsername with IP: $ipAddress")

            // Increment local referrer count when referrer exists in this DB
            if (referrerUser != null) {
                val updatedReferrer = referrerUser.copy(
                    referredCount = referrerUser.referredCount + 1
                )
                userDao.updateUser(updatedReferrer)
            }

            // Generate register transaction for the new user
            insertTransactionWithRef(
                InvestmentTransaction(
                    username = cleanUsername,
                    type = "REGISTRATION_BONUS",
                    totalAmount = startingBalance,
                    planName = "Registration Bonus"
                )
            )

            historyDao.insertHistory(
                PortfolioHistory(
                    username = cleanUsername,
                    timestamp = System.currentTimeMillis() - 86400000,
                    netWorth = startingBalance
                )
            )

            true
        }
    }

    suspend fun findUserByEmailOrUsernameNormalized(emailOrUsername: String): User? {
        val trimmed = emailOrUsername.trim()
        if (trimmed.isBlank()) return null
        val lowered = trimmed.lowercase()
        val withoutAt = trimmed.removePrefix("@")
        val loweredWithoutAt = withoutAt.lowercase()
        val isEmailQuery = trimmed.contains("@") && !trimmed.startsWith("@")

        if (isEmailQuery) {
            val allUsers = userDao.getAllUsersOneShot()
            val nonAdminMatch = allUsers.firstOrNull {
                !it.username.equals("admin", ignoreCase = true) &&
                    it.email.equals(trimmed, ignoreCase = true)
            }
            if (nonAdminMatch != null) return nonAdminMatch
            return null
        }

        return userDao.getUserOneShot(trimmed)
            ?: userDao.getUserOneShot(lowered)
            ?: (if (withoutAt != trimmed) userDao.getUserOneShot(withoutAt) else null)
            ?: (if (loweredWithoutAt != lowered) userDao.getUserOneShot(loweredWithoutAt) else null)
            ?: userDao.getAllUsersOneShot().firstOrNull {
                it.username.equals(trimmed, ignoreCase = true) ||
                    it.username.equals(withoutAt, ignoreCase = true) ||
                    (!it.username.equals("admin", ignoreCase = true) &&
                        it.email.equals(trimmed, ignoreCase = true))
            }
    }

    suspend fun verifyLogin(emailOrUsername: String, passwordRaw: String): User? {
        val user = findUserByEmailOrUsernameNormalized(emailOrUsername)
        if (user == null || user.passwordHash.isEmpty()) return null
        val check = PasswordHasher.verifyAndMigrateAsync(passwordRaw, user.passwordHash)
        if (!check.verified) return null
        return if (check.needsMigration && check.upgradedHash != null) {
            val upgradedUser = user.copy(passwordHash = check.upgradedHash)
            userDao.updateUser(upgradedUser)
            upgradedUser
        } else {
            user
        }
    }

    suspend fun updateUser(user: User) {
        userDao.updateUser(user)
    }

    suspend fun updateUserIpAndLogin(username: String, ipAddress: String) {
        val cleanUsername = username.trim().lowercase()
        val user = userDao.getUserOneShot(cleanUsername)
        if (user != null) {
            val updated = user.copy(
                ipAddress = ipAddress.trim(),
                lastLoginTime = System.currentTimeMillis()
            )
            userDao.updateUser(updated)
        }
    }

    suspend fun setUserDeactivated(username: String, isDeactivated: Boolean, reason: String = ""): Result<Unit> {
        val cleanUsername = username.trim().lowercase()
        val user = userDao.getUserOneShot(cleanUsername) ?: return Result.failure(Exception("User @$cleanUsername not found."))
        val updated = user.copy(
            isDeactivated = isDeactivated,
            deactivationReason = if (isDeactivated) {
                reason.ifBlank { "Account deactivated due to multiple accounts detected on same IP." }
            } else ""
        )
        userDao.updateUser(updated)
        return Result.success(Unit)
    }

    suspend fun syncPlansFromCloudList(plansList: List<InvestmentPlan>) {
        val localPlans = planDao.getAllPlansOneShot()
        for (local in localPlans) {
            if (plansList.none { it.id == local.id }) {
                planDao.deletePlan(local)
            }
        }
        for (cloud in plansList) {
            planDao.insertPlan(cloud)
        }
    }

    // --- Admin Operations ---
    suspend fun createPlanByAdmin(
        name: String,
        amount: Double,
        dailyPercentage: Double,
        durationDays: Int,
        description: String
    ): Result<Unit> {
        if (name.isBlank() || amount <= 0.0 || dailyPercentage <= 0.0 || durationDays <= 0 || description.isBlank()) {
            return Result.failure(Exception("All fields must be valid and filled."))
        }
        val planId = "PLAN_" + name.trim().replace("\\s+".toRegex(), "_").uppercase() + "_" + Random.nextInt(100, 999)
        val newPlan = InvestmentPlan(
            id = planId,
            name = name.trim(),
            amount = amount,
            dailyPercentage = dailyPercentage,
            durationDays = durationDays,
            description = description.trim(),
            isAdminCreated = true
        )
        planDao.insertPlan(newPlan)
        return Result.success(Unit)
    }

    suspend fun deletePlanByAdmin(planId: String): Result<Unit> {
        val plans = planDao.getAllPlansOneShot()
        val plan = plans.find { it.id == planId } ?: return Result.failure(Exception("Plan not found."))
        planDao.deletePlan(plan)
        return Result.success(Unit)
    }

    suspend fun updatePlanByAdmin(
        planId: String,
        name: String,
        amount: Double,
        dailyPercentage: Double,
        durationDays: Int,
        description: String
    ): Result<Unit> {
        val plans = planDao.getAllPlansOneShot()
        val plan = plans.find { it.id == planId } ?: return Result.failure(Exception("Plan not found."))
        if (name.isBlank() || amount <= 0.0 || dailyPercentage <= 0.0 || durationDays <= 0 || description.isBlank()) {
            return Result.failure(Exception("All fields must be valid and filled."))
        }
        val updatedPlan = plan.copy(
            name = name.trim(),
            amount = amount,
            dailyPercentage = dailyPercentage,
            durationDays = durationDays,
            description = description.trim()
        )
        planDao.updatePlan(updatedPlan)
        return Result.success(Unit)
    }

    // --- Investment Portfolio & Live Claims ---
    fun observeAllPlans(): Flow<List<InvestmentPlan>> = planDao.getAllPlans()
    suspend fun getAllPlansOneShot(): List<InvestmentPlan> = planDao.getAllPlansOneShot()

    fun observeUserHoldings(username: String): Flow<List<UserInvestment>> =
        investmentDao.getInvestmentsForUser(username)

    fun observeTransactions(username: String): Flow<List<InvestmentTransaction>> =
        transactionDao.getTransactionsForUser(username)

    fun observeHistory(username: String): Flow<List<PortfolioHistory>> =
        historyDao.getHistoryForUser(username)

    // Purchase an investment plan
    suspend fun buyPlan(username: String, planId: String, unusedAmountParam: Double = 0.0): Result<Unit> =
        ledgerMutex.withLock {
            db.withTransaction {
                val user = findUserNormalized(username) ?: return@withTransaction Result.failure(Exception("User not found."))
                val canonicalUsername = user.username
                val plans = planDao.getAllPlansOneShot()
                val plan = plans.find { it.id == planId } ?: return@withTransaction Result.failure(Exception("Plan not found."))

                if (user.cashBalance < plan.amount) {
                    return@withTransaction Result.failure(Exception("Insufficient balance. Buying this plan requires $${String.format("%.2f", plan.amount)}."))
                }

                // Deduct Cash and Save Holding
                val newBalance = user.cashBalance - plan.amount
                userDao.updateUser(user.copy(cashBalance = newBalance))

                investmentDao.insertInvestment(
                    UserInvestment(
                        username = canonicalUsername,
                        planId = plan.id,
                        planName = plan.name,
                        amount = plan.amount,
                        dailyPercentage = plan.dailyPercentage,
                        durationDays = plan.durationDays,
                        purchaseTimestamp = System.currentTimeMillis(),
                        lastCollectedTimestamp = System.currentTimeMillis(),
                        daysElapsed = 0,
                        totalClaimed = 0.0
                    )
                )

                // Log transaction
                insertTransactionWithRef(
                    InvestmentTransaction(
                        username = canonicalUsername,
                        planId = plan.id,
                        planName = plan.name,
                        type = "BUY",
                        shares = 1.0,
                        pricePerShare = plan.amount,
                        totalAmount = plan.amount
                    )
                )

                logCurrentPortfolioHistory(canonicalUsername, newBalance)
                Result.success(Unit)
            }
        }

    // Sell / Terminate Plan manually (optional backup)
    suspend fun sellPlan(username: String, planId: String, unusedSharesParam: Double = 0.0): Result<Unit> =
        ledgerMutex.withLock {
            db.withTransaction {
                val user = findUserNormalized(username) ?: return@withTransaction Result.failure(Exception("User not found."))
                val canonicalUsername = user.username
                val holdings = investmentDao.getInvestmentsForUserOneShot(canonicalUsername)
                val holding = holdings.find { it.planId == planId } ?: return@withTransaction Result.failure(Exception("You do not active investments for this plan."))

                // Refunding 75% of cost if exited early, or direct removal
                val refund = holding.amount * 0.75
                val newBalance = user.cashBalance + refund
                userDao.updateUser(user.copy(cashBalance = newBalance))

                investmentDao.deleteInvestment(holding)

                insertTransactionWithRef(
                    InvestmentTransaction(
                        username = canonicalUsername,
                        planId = planId,
                        planName = holding.planName,
                        type = "SELL",
                        shares = 1.0,
                        pricePerShare = refund,
                        totalAmount = refund
                    )
                )

                logCurrentPortfolioHistory(canonicalUsername, newBalance)
                Result.success(Unit)
            }
        }

    // Collect ROI payout manually
    suspend fun collectPlanRoi(username: String, holdingId: Int): Result<Unit> =
        ledgerMutex.withLock {
            db.withTransaction {
                val user = findUserNormalized(username) ?: return@withTransaction Result.failure(Exception("User not found."))
                val canonicalUsername = user.username
                val holdings = investmentDao.getInvestmentsForUserOneShot(canonicalUsername)
                val holding = holdings.find { it.id == holdingId } ?: return@withTransaction Result.failure(Exception("Active plan investment does not exist."))

                val dailyPayout = holding.amount * (holding.dailyPercentage / 100.0)

                if (holding.daysElapsed >= holding.durationDays) {
                    // Already matured, auto delete or complete
                    investmentDao.deleteInvestment(holding)
                    val newBalance = user.cashBalance + holding.amount
                    userDao.updateUser(user.copy(cashBalance = newBalance))
                    insertTransactionWithRef(
                        InvestmentTransaction(
                            username = canonicalUsername,
                            planId = holding.planId,
                            planName = "${holding.planName} Matured Principal Return",
                            type = "ROI_CLAIM",
                            totalAmount = holding.amount
                        )
                    )
                    logCurrentPortfolioHistory(canonicalUsername, newBalance)
                    return@withTransaction Result.success(Unit)
                }

                val updatedHolding = holding.copy(
                    daysElapsed = holding.daysElapsed + 1,
                    totalClaimed = holding.totalClaimed + dailyPayout,
                    lastCollectedTimestamp = System.currentTimeMillis()
                )
                investmentDao.updateInvestment(updatedHolding)

                val newBalance = user.cashBalance + dailyPayout
                userDao.updateUser(user.copy(cashBalance = newBalance))

                insertTransactionWithRef(
                    InvestmentTransaction(
                        username = canonicalUsername,
                        planId = holding.planId,
                        planName = "${holding.planName} ROI Payout",
                        type = "ROI_CLAIM",
                        totalAmount = dailyPayout
                    )
                )

                logCurrentPortfolioHistory(canonicalUsername, newBalance)
                Result.success(Unit)
            }
        }

    suspend fun updateFullName(username: String, newName: String): Result<Unit> {
        val user = findUserNormalized(username) ?: return Result.failure(Exception("User not found."))
        val normalized = WithdrawalProfilePolicy.normalizeAccountHolderName(newName)
        if (normalized.isBlank()) return Result.failure(Exception("Full name cannot be blank."))
        if (!WithdrawalProfilePolicy.hasValidAccountHolderName(normalized)) {
            return Result.failure(Exception(WithdrawalProfilePolicy.REAL_NAME_VALIDATION_ERROR))
        }
        val userTxs = transactionDao.getTransactionsForUserOneShot(user.username)
        val currentNormalized = WithdrawalProfilePolicy.normalizeAccountHolderName(user.fullName)
        if (WithdrawalProfilePolicy.isFullNameLockedByWithdrawal(user, userTxs) &&
            !normalized.equals(currentNormalized, ignoreCase = false)
        ) {
            return Result.failure(Exception(WithdrawalProfilePolicy.NAME_LOCKED_ERROR))
        }
        val updated = user.copy(fullName = normalized)
        userDao.updateUser(updated)
        return Result.success(Unit)
    }

    suspend fun adminUpdateUserFullName(username: String, newName: String): Result<User> {
        val user = findUserNormalized(username) ?: return Result.failure(Exception("User not found."))
        val normalized = WithdrawalProfilePolicy.normalizeAccountHolderName(newName)
        if (!WithdrawalProfilePolicy.hasValidAccountHolderName(normalized)) {
            return Result.failure(Exception(WithdrawalProfilePolicy.REAL_NAME_VALIDATION_ERROR))
        }
        val updated = user.copy(fullName = normalized)
        userDao.updateUser(updated)
        runCatching {
            addNotification(
                username = user.username,
                title = "Account Name Updated",
                description = "Customer support updated your account name to \"$normalized\".",
                category = "SECURITY"
            )
        }
        return Result.success(updated)
    }

    suspend fun updateAge(username: String, age: Int): Result<Unit> {
        val user = userDao.getUserOneShot(username) ?: return Result.failure(Exception("User not found."))
        if (age < 0) return Result.failure(Exception("Age cannot be a negative value."))
        val updated = user.copy(age = age)
        userDao.updateUser(updated)
        return Result.success(Unit)
    }

    private fun isTimeReachedOrPassed(current: String, scheduled: String): Boolean {
        try {
            val curParts = current.split(":")
            val schedParts = scheduled.split(":")
            if (curParts.size != 2 || schedParts.size != 2) return false
            val curMin = curParts[0].toInt() * 60 + curParts[1].toInt()
            val schedMin = schedParts[0].toInt() * 60 + schedParts[1].toInt()
            return curMin >= schedMin
        } catch (e: Exception) {
            return false
        }
    }

    suspend fun checkAndDistributeRoiForUser(username: String, schedTime: String): Result<Pair<Int, Double>> = ledgerMutex.withLock {
        db.withTransaction {
            val user = findUserNormalized(username) ?: return@withTransaction Result.failure(Exception("User not found."))
            val canonicalUsername = user.username
            val holdings = investmentDao.getInvestmentsForUserOneShot(canonicalUsername)
            if (holdings.isEmpty()) {
                return@withTransaction Result.success(Pair(0, 0.0))
            }

            val todayDateStr = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
            val currentTimeStr = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
            val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())

            var totalDistributedCount = 0
            var totalAmountPaid = 0.0
            var updatedBalance = user.cashBalance

            for (holding in holdings) {
                if (holding.daysElapsed >= holding.durationDays) {
                    continue
                }

                // Calculate start date of checking (from day after lastDistributedDate or purchaseTimestamp)
                val startCal = Calendar.getInstance()
                if (holding.lastDistributedDate.isNotBlank()) {
                    val lastDate = sdf.parse(holding.lastDistributedDate)
                    if (lastDate != null) {
                        startCal.time = lastDate
                        startCal.add(Calendar.DAY_OF_YEAR, 1)
                    } else {
                        startCal.timeInMillis = holding.purchaseTimestamp
                        startCal.add(Calendar.DAY_OF_YEAR, 1)
                    }
                } else {
                    startCal.timeInMillis = holding.purchaseTimestamp
                    startCal.add(Calendar.DAY_OF_YEAR, 1)
                }

                val startCompare = Calendar.getInstance().apply {
                    time = startCal.time
                    set(Calendar.HOUR_OF_DAY, 0)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }

                val todayCompare = Calendar.getInstance().apply {
                    set(Calendar.HOUR_OF_DAY, 0)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }

                val datesToEvaluate = mutableListOf<String>()
                while (!startCompare.after(todayCompare)) {
                    datesToEvaluate.add(sdf.format(startCompare.time))
                    startCompare.add(Calendar.DAY_OF_YEAR, 1)
                }

                var newPayouts = 0
                var payoutAmountForHolding = 0.0
                var finalLastDistributedDate = holding.lastDistributedDate

                for (date in datesToEvaluate) {
                    if (holding.daysElapsed + newPayouts >= holding.durationDays) {
                        break
                    }

                    val isEligible = if (date == todayDateStr) {
                        isTimeReachedOrPassed(currentTimeStr, schedTime)
                    } else {
                        true
                    }

                    if (isEligible) {
                        newPayouts++
                        val dailyPayout = holding.amount * (holding.dailyPercentage / 100.0)
                        payoutAmountForHolding += dailyPayout
                        finalLastDistributedDate = date

                        // Log separate daily transaction in history
                        insertTransactionWithRef(
                            InvestmentTransaction(
                                username = canonicalUsername,
                                planId = holding.planId,
                                planName = "Daily ROI - ${holding.planName} (${date})",
                                type = "ROI_CLAIM",
                                totalAmount = dailyPayout,
                                status = "APPROVED",
                                timestamp = System.currentTimeMillis()
                            )
                        )
                    }
                }

                if (newPayouts > 0) {
                    val updatedHolding = holding.copy(
                        daysElapsed = holding.daysElapsed + newPayouts,
                        totalClaimed = holding.totalClaimed + payoutAmountForHolding,
                        lastCollectedTimestamp = System.currentTimeMillis(),
                        lastDistributedDate = finalLastDistributedDate
                    )
                    investmentDao.updateInvestment(updatedHolding)

                    totalDistributedCount += newPayouts
                    totalAmountPaid += payoutAmountForHolding
                    updatedBalance += payoutAmountForHolding
                }
            }

            if (totalDistributedCount > 0) {
                userDao.updateUser(user.copy(cashBalance = updatedBalance))
                logCurrentPortfolioHistory(canonicalUsername, updatedBalance)
            }

            Result.success(Pair(totalDistributedCount, totalAmountPaid))
        }
    }

    suspend fun distributeRoiToAllActivePlans(isAuto: Boolean, schedTime: String = "12:00"): Result<Pair<String, List<String>>> {
        val allUsers = userDao.getAllUsersOneShot()
        if (allUsers.isEmpty()) {
            return Result.failure(Exception("No users found in database."))
        }

        val todayDate = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
        var totalCount = 0
        var totalAmount = 0.0
        val affectedUsers = mutableSetOf<String>()

        for (user in allUsers) {
            val res = checkAndDistributeRoiForUser(user.username, schedTime)
            if (res.isSuccess) {
                val pair = res.getOrThrow()
                if (pair.first > 0) {
                    totalCount += pair.first
                    totalAmount += pair.second
                    affectedUsers.add(user.username)
                }
            }
        }

        if (totalCount == 0) {
            return Result.success(Pair("All active plans are already up to date. No new ROI distributions were needed for today ($todayDate).", emptyList()))
        }

        val typeLabel = if (isAuto) "AUTOMATIC" else "MANUAL"
        val message = "Executed $typeLabel ROI payout: $totalCount daily payouts processed across ${affectedUsers.size} active user(s). Paid $${String.format("%.2f", totalAmount)} total."
        
        return Result.success(Pair(message, affectedUsers.toList()))
    }

    // --- Deposit & Withdrawal Real Logic ---
    suspend fun depositCash(
        username: String,
        amount: Double,
        senderName: String? = null,
        senderAccountNumber: String? = null,
        senderBankName: String? = null,
        paymentTransactionId: String? = null,
        conversionRate: Double? = null,
        localCurrencyAmount: Double? = null,
        depositMethod: String? = "BANK",
        adminAccountNumber: String? = null
    ): Result<Unit> = ledgerMutex.withLock {
        if (amount <= 0.0) return@withLock Result.failure(Exception("Amount must be greater than zero."))
        db.withTransaction {
            val user = findUserNormalized(username) ?: return@withTransaction Result.failure(Exception("User not found."))
            val canonicalUsername = user.username

            insertTransactionWithRef(
                InvestmentTransaction(
                    username = canonicalUsername,
                    type = "DEPOSIT",
                    totalAmount = amount,
                    planName = if (depositMethod == "BANK") "Local Bank Transfer Deposit" else "Cryptocurrency Deposit",
                    status = "PENDING",
                    senderName = senderName,
                    senderAccountNumber = senderAccountNumber,
                    senderBankName = senderBankName,
                    paymentTransactionId = paymentTransactionId,
                    conversionRate = conversionRate,
                    localCurrencyAmount = localCurrencyAmount,
                    depositMethod = depositMethod,
                    adminAccountNumber = adminAccountNumber
                )
            )

            // Notification: your deposit has been made and will be approved shortly
            val methodLabel = if (depositMethod == "BANK") "local bank transfer" else "cryptocurrency transfer"
            addNotification(
                username = canonicalUsername,
                title = "Deposit Pending Audit",
                description = "Your deposit of $${String.format("%,.2f", amount)} via $methodLabel has been received and is awaiting verification.",
                category = "DEPOSIT"
            )

            // If user was referred by someone and is currently unverified, move referral reward status to PENDING
            if (!user.referredBy.isNullOrBlank() && user.referralRewardStatus == "UNVERIFIED") {
                userDao.updateUser(user.copy(referralRewardStatus = "PENDING"))
            }

            Result.success(Unit)
        }
    }

    suspend fun validateWithdrawalPrerequisites(
        username: String,
        amount: Double,
        isCrypto: Boolean = false,
        maxWithdrawalsPerDay: Int = 1,
        globalWithdrawalLocked: Boolean = false,
        minWithdrawal: Double = 0.0
    ): Result<User> {
        if (amount <= 0.0) return Result.failure(Exception("Amount must be greater than zero."))
        if (amount < minWithdrawal) {
            return Result.failure(Exception("Withdrawal failed! Amount is lower than the minimum withdrawal limit of $${String.format("%.2f", minWithdrawal)}."))
        }
        val user = findUserNormalized(username) ?: return Result.failure(Exception("User not found."))
        val canonicalUsername = user.username

        if (globalWithdrawalLocked) {
            return Result.failure(Exception("Withdrawal failed! Withdrawals are currently locked globally by the system administrator."))
        }

        if (user.isWithdrawalLocked) {
            val errMsg = if (!user.withdrawalLockReason.isNullOrBlank()) {
                "Withdrawals locked by administrator: ${user.withdrawalLockReason}"
            } else {
                "Withdrawals locked: Your account has been restricted from performing withdrawals. Please contact support."
            }
            return Result.failure(Exception(errMsg))
        }

        val userTransactions = transactionDao.getTransactionsForUserOneShot(canonicalUsername)
        val hasConfirmedDeposit = userTransactions.any { it.type == "DEPOSIT" && it.status == "APPROVED" }
        if (!hasConfirmedDeposit) {
            return Result.failure(Exception("Withdrawal restricted! You must have at least one successful deposit approved by the administrator before you can withdraw."))
        }

        val activePlans = investmentDao.getInvestmentsForUserOneShot(canonicalUsername)
        if (activePlans.isEmpty()) {
            return Result.failure(Exception("Withdrawal restricted! You must have an active investment plan in your portfolio before you can withdraw."))
        }

        val oneDayAgo = System.currentTimeMillis() - (24 * 60 * 60 * 1000L)
        val recentWithdrawalsCount = userTransactions.count {
            it.type == "WITHDRAWAL" && it.status != "REJECTED" && it.timestamp >= oneDayAgo
        }
        if (recentWithdrawalsCount >= maxWithdrawalsPerDay) {
            addNotification(
                username = canonicalUsername,
                title = "Withdrawal Limit Exhausted",
                description = "Your withdrawal limit for the day has already been exhausted.",
                category = "WITHDRAW"
            )
            return Result.failure(Exception("Withdrawal limit reached: You can only perform at most $maxWithdrawalsPerDay withdrawal transactions per 24 hours."))
        }

        if (user.cashBalance < amount) {
            return Result.failure(Exception("Insufficient funds. You have $${String.format("%.2f", user.cashBalance)} available."))
        }

        if (user.withdrawalPin.isBlank()) {
            return Result.failure(Exception("Withdrawal restricted! You must set your Withdrawal Security PIN first."))
        }
        val bankBound = !user.boundBankName.isNullOrBlank() && !user.boundBankAccount.isNullOrBlank()
        val cryptoBound = !user.boundCryptoAddress.isNullOrBlank()
        if (isCrypto && !cryptoBound) {
            return Result.failure(Exception("Withdrawal failed! You must bind your Crypto Address in the Settings tab first."))
        }
        if (!isCrypto && !bankBound) {
            return Result.failure(Exception("Withdrawal failed! You must bind your Bank Account in the Settings tab first."))
        }
        if (!isCrypto && !WithdrawalProfilePolicy.hasValidAccountHolderName(user.fullName)) {
            return Result.failure(Exception("Withdrawal restricted! Update your Account Full Name in Settings so it matches your bank account name."))
        }

        return Result.success(user)
    }

    suspend fun withdrawCash(
        username: String,
        amount: Double,
        isCrypto: Boolean = false,
        maxWithdrawalsPerDay: Int = 1,
        globalWithdrawalLocked: Boolean = false,
        taxPercentage: Double = 0.0,
        conversionRate: Double = 1.0,
        convertToNaira: Boolean = true,
        isAuto: Boolean = false,
        minWithdrawal: Double = 0.0,
        externalWithdrawalId: String? = null
    ): Result<Unit> = ledgerMutex.withLock {
        db.withTransaction {
            val cleanExtId = externalWithdrawalId?.trim()?.takeIf { it.isNotBlank() }
            if (cleanExtId != null) {
                val canonical = findUserNormalized(username)?.username ?: username
                val existingTxs = transactionDao.getTransactionsForUserOneShot(canonical)
                if (existingTxs.any { it.type == "WITHDRAWAL" && it.paymentTransactionId == cleanExtId }) {
                    // Idempotent guard: already recorded this gateway withdrawal locally
                    return@withTransaction Result.success(Unit)
                }
            }

            val prereq = validateWithdrawalPrerequisites(
                username = username,
                amount = amount,
                isCrypto = isCrypto,
                maxWithdrawalsPerDay = maxWithdrawalsPerDay,
                globalWithdrawalLocked = globalWithdrawalLocked,
                minWithdrawal = minWithdrawal
            )
            if (prereq.isFailure) {
                return@withTransaction Result.failure(prereq.exceptionOrNull() ?: Exception("Withdrawal validation failed."))
            }
            val user = prereq.getOrThrow()
            val canonicalUsername = user.username

            val newBalance = user.cashBalance - amount
            userDao.updateUser(user.copy(cashBalance = newBalance))

            val taxAmount = amount * (taxPercentage / 100.0)
            val netAmount = amount - taxAmount
            val finalNairaEquivalent = netAmount * conversionRate

            val withdrawChannel = if (isCrypto) {
                "USDT TRC20 (${user.boundCryptoAddress})"
            } else {
                "${user.boundBankName ?: "Local Bank"} (${user.boundBankAccount ?: ""})"
            }
            val explanation = (if (isAuto) "[AUTO] " else "") +
                "Withdrawn to $withdrawChannel (Gross: $${String.format("%.2f", amount)}, Tax: ${String.format("%.2f", taxPercentage)}%, Net: $${String.format("%.2f", netAmount)})" +
                (if (cleanExtId != null) " [GW:$cleanExtId]" else "")

            insertTransactionWithRef(
                InvestmentTransaction(
                    username = canonicalUsername,
                    planId = if (cleanExtId != null) "GATEWAY_PENDING_REVIEW" else "",
                    type = "WITHDRAWAL",
                    totalAmount = amount,
                    planName = explanation,
                    status = "PENDING",
                    paymentTransactionId = cleanExtId,
                    conversionRate = conversionRate,
                    localCurrencyAmount = if (convertToNaira) finalNairaEquivalent else netAmount,
                    depositMethod = if (isCrypto) "CRYPTO" else "BANK",
                    isAuto = isAuto
                )
            )

            logCurrentPortfolioHistory(canonicalUsername, newBalance)

            addNotification(
                username = canonicalUsername,
                title = if (isAuto) "Auto-Withdrawal Submitted" else "Withdrawal Submitted",
                description = if (isAuto) {
                    "Your automatic withdrawal of $${String.format("%,.2f", amount)} has been submitted and is pending review."
                } else {
                    "Your withdrawal of $${String.format("%,.2f", amount)} has been submitted and is pending review."
                },
                category = "WITHDRAW"
            )

            Result.success(Unit)
        }
    }

    /**
     * Reconciles a gateway-tracked WITHDRAWAL transaction with live status from GET /api/v1/withdrawals/status/{withdrawal_id}.
     * Idempotently handles PENDING_REVIEW, PROCESSING, APPROVED, REJECTED, and FAILED (refunding balance once on REJECTED/FAILED).
     */
    suspend fun reconcileExternalGatewayWithdrawal(
        username: String,
        withdrawalId: String,
        status: ExternalWithdrawalStatus,
        payoutReference: String? = null,
        rejectionReason: String? = null
    ): Result<Boolean> = ledgerMutex.withLock {
        db.withTransaction {
            val user = findUserNormalized(username)
                ?: return@withTransaction Result.failure(Exception("User account not found."))
            val canonicalUsername = user.username
            val existingTxs = transactionDao.getTransactionsForUserOneShot(canonicalUsername)
            val tx = existingTxs.firstOrNull {
                it.type == "WITHDRAWAL" && it.paymentTransactionId == withdrawalId
            } ?: return@withTransaction Result.success(false)

            when (status) {
                ExternalWithdrawalStatus.PENDING_REVIEW -> {
                    if (tx.status == "PENDING" && tx.planId != "GATEWAY_PENDING_REVIEW") {
                        transactionDao.updateTransaction(tx.copy(planId = "GATEWAY_PENDING_REVIEW"))
                        return@withTransaction Result.success(true)
                    }
                    Result.success(false)
                }
                ExternalWithdrawalStatus.PROCESSING -> {
                    if (tx.status == "PENDING" && tx.planId != "GATEWAY_PROCESSING") {
                        transactionDao.updateTransaction(tx.copy(planId = "GATEWAY_PROCESSING"))
                        addNotification(
                            username = canonicalUsername,
                            title = "Withdrawal Processing",
                            description = "Your withdrawal of $${String.format("%,.2f", tx.totalAmount)} is now being processed.",
                            category = "WITHDRAW"
                        )
                        return@withTransaction Result.success(true)
                    }
                    Result.success(false)
                }
                ExternalWithdrawalStatus.APPROVED -> {
                    if (tx.status != "PENDING") {
                        return@withTransaction Result.success(false)
                    }
                    val cleanPayoutRef = payoutReference?.trim()?.takeIf { it.isNotBlank() }
                    val updatedNote = if (cleanPayoutRef != null && !tx.planName.contains(cleanPayoutRef)) {
                        "${tx.planName} • Payout Ref: $cleanPayoutRef"
                    } else {
                        tx.planName
                    }
                    val updatedTx = tx.copy(
                        status = "APPROVED",
                        planId = "GATEWAY_APPROVED",
                        planName = updatedNote,
                        adminAccountNumber = cleanPayoutRef ?: tx.adminAccountNumber
                    )
                    transactionDao.updateTransaction(updatedTx)
                    autoAdvanceOpenReportForTransaction(updatedTx, newTxStatus = "APPROVED")
                    addNotification(
                        username = canonicalUsername,
                        title = "Withdrawal Approved",
                        description = buildString {
                            append("Your withdrawal of $${String.format("%,.2f", tx.totalAmount)} has been approved and disbursed.")
                            if (cleanPayoutRef != null) append(" Payout Ref: $cleanPayoutRef")
                        },
                        category = "WITHDRAW"
                    )
                    Result.success(true)
                }
                ExternalWithdrawalStatus.REJECTED,
                ExternalWithdrawalStatus.FAILED -> {
                    if (tx.status != "PENDING") {
                        return@withTransaction Result.success(false)
                    }
                    val refundedBalance = user.cashBalance + tx.totalAmount
                    userDao.updateUser(user.copy(cashBalance = refundedBalance))
                    val cleanReason = rejectionReason?.trim()?.takeIf { it.isNotBlank() }
                    val updatedNote = if (cleanReason != null && !tx.planName.contains(cleanReason)) {
                        "${tx.planName} • ${status.displayLabel}: $cleanReason"
                    } else {
                        tx.planName
                    }
                    val updatedTx = tx.copy(
                        status = "REJECTED",
                        planId = "GATEWAY_${status.name}",
                        planName = updatedNote,
                        adminAccountNumber = cleanReason ?: tx.adminAccountNumber
                    )
                    transactionDao.updateTransaction(updatedTx)
                    logCurrentPortfolioHistory(canonicalUsername, refundedBalance)
                    autoAdvanceOpenReportForTransaction(updatedTx, newTxStatus = "REJECTED")
                    addNotification(
                        username = canonicalUsername,
                        title = "Withdrawal ${status.displayLabel} & Refunded",
                        description = buildString {
                            append("Your withdrawal of $${String.format("%,.2f", tx.totalAmount)} was ${status.displayLabel.lowercase()} and refunded to your wallet.")
                            if (cleanReason != null) append(" Reason: $cleanReason")
                        },
                        category = "WITHDRAW"
                    )
                    Result.success(true)
                }
            }
        }
    }

    // --- Admin Platform Queries and Processing Commands ---
    fun observeAllUsers(): Flow<List<User>> = userDao.getAllUsers()

    fun observeAllHoldings(): Flow<List<UserInvestment>> = investmentDao.observeAllHoldings()

    fun observeAllTransactions(): Flow<List<InvestmentTransaction>> = transactionDao.getAllTransactions()

    suspend fun getAllTransactionsOneShot(): List<InvestmentTransaction> = transactionDao.getAllTransactionsOneShot()

    fun observePendingTransactions(): Flow<List<InvestmentTransaction>> = transactionDao.getAllPendingTransactions()

    suspend fun approveTransaction(id: Int, level1Pct: Double = 0.0, level2Pct: Double = 0.0): Result<String> = ledgerMutex.withLock {
        db.withTransaction {
            val tx = transactionDao.getTransactionById(id) ?: return@withTransaction Result.failure(Exception("Transaction not found."))
            if (tx.status != "PENDING") {
                return@withTransaction Result.failure(Exception("Transaction is already processed ($${tx.status})."))
            }

            val user = findUserNormalized(tx.username) ?: return@withTransaction Result.failure(Exception("User associated with transaction not found."))

            if (tx.type == "DEPOSIT") {
                val newBalance = user.cashBalance + tx.totalAmount
                val updatedUser = if (!user.referredBy.isNullOrBlank() && user.referralRewardStatus == "UNVERIFIED") {
                    user.copy(cashBalance = newBalance, referralRewardStatus = "PENDING")
                } else {
                    user.copy(cashBalance = newBalance)
                }
                userDao.updateUser(updatedUser)
                transactionDao.updateTransaction(
                    tx.copy(
                        status = "APPROVED",
                        planId = if (tx.depositMethod == "LOCAL_DEPOSIT_2") GATEWAY_CREDITED_MARKER else tx.planId
                    )
                )
                logCurrentPortfolioHistory(user.username, newBalance)
                addNotification(
                    username = user.username,
                    title = "Deposit Approved & Credited",
                    description = "Your deposit of $${String.format("%,.2f", tx.totalAmount)} has been verified and credited to your wallet. Updated balance: $${String.format("%,.2f", newBalance)}.",
                    category = "DEPOSIT"
                )
            } else if (tx.type == "WITHDRAWAL") {
                // Balance was already deducted when withdrawal was requested to lock funds, so we just approve transaction status!
                transactionDao.updateTransaction(tx.copy(status = "APPROVED"))
                addNotification(
                    username = user.username,
                    title = "Withdrawal Approved",
                    description = "Your withdrawal of $${String.format("%,.2f", tx.totalAmount)} has been approved and processed.",
                    category = "WITHDRAW"
                )
            } else {
                transactionDao.updateTransaction(tx.copy(status = "APPROVED"))
            }

            autoAdvanceOpenReportForTransaction(tx, newTxStatus = "APPROVED")
            Result.success(user.username)
        }
    }

    /**
     * Idempotently credits the user's Zelox cashBalance when the external payment gateway
     * backend returns status=APPROVED and credited_to_balance=true.
     * Returns Result.success(true) if newly credited, Result.success(false) if already credited.
     */
    suspend fun creditExternalGatewayDeposit(
        username: String,
        paymentId: String,
        uniqueCode: String,
        dollarAmount: Double,
        nairaAmount: Double,
        exchangeRate: Double,
        adminAccountNumber: String? = null,
        senderName: String? = null,
        senderAccountNumber: String? = null,
        senderBankName: String? = null,
        assignedBankName: String? = null
    ): Result<Boolean> = ledgerMutex.withLock {
        if (dollarAmount <= 0.0) {
            return@withLock Result.failure(Exception("Invalid deposit amount."))
        }
        db.withTransaction {
            val user = findUserNormalized(username)
                ?: return@withTransaction Result.failure(Exception("User account not found."))
            val canonicalUsername = user.username

            val cleanSenderName = senderName?.trim()?.takeIf { it.isNotBlank() }
            val cleanSenderAccount = senderAccountNumber?.trim()?.takeIf { it.isNotBlank() }
            val cleanSenderBank = senderBankName?.trim()?.takeIf { it.isNotBlank() }
            val formattedAdminAcct = formatGatewayAssignedAccount(assignedBankName, adminAccountNumber)

            val existingTxs = transactionDao.getTransactionsForUserOneShot(canonicalUsername)
            val matchingTxs = existingTxs.filter {
                it.type == "DEPOSIT" && (
                    (!it.paymentTransactionId.isNullOrBlank() &&
                        (it.paymentTransactionId == paymentId || (uniqueCode.isNotBlank() && it.paymentTransactionId == uniqueCode))) ||
                        (uniqueCode.isNotBlank() && it.depositMethod == "LOCAL_DEPOSIT_2" && it.planName.contains(uniqueCode))
                    )
            }

            if (matchingTxs.any { it.status == "APPROVED" && it.planId == GATEWAY_CREDITED_MARKER }) {
                return@withTransaction Result.success(false)
            }

            val approvedUnmarked = matchingTxs.firstOrNull { it.status == "APPROVED" }
            if (approvedUnmarked != null) {
                val existingNotifs = notificationDao.getNotificationsForUserOneShot(canonicalUsername)
                val alreadyNotifiedCredit = existingNotifs.any { n ->
                    n.category == "DEPOSIT" &&
                        n.title.contains("Gateway Deposit Approved", ignoreCase = true) &&
                        ((uniqueCode.isNotBlank() && n.description.contains(uniqueCode)) ||
                            (paymentId.isNotBlank() && n.description.contains(paymentId)))
                }
                if (alreadyNotifiedCredit) {
                    // Already credited in an earlier build; stamp marker so future restores preserve it
                    transactionDao.updateTransaction(approvedUnmarked.copy(planId = GATEWAY_CREDITED_MARKER))
                    return@withTransaction Result.success(false)
                }

                // Transaction was marked APPROVED (e.g. via merged cloud/tx sync) without crediting cashBalance
                val newBalance = user.cashBalance + dollarAmount
                val updatedUser = if (!user.referredBy.isNullOrBlank() && user.referralRewardStatus == "UNVERIFIED") {
                    user.copy(cashBalance = newBalance, referralRewardStatus = "PENDING")
                } else {
                    user.copy(cashBalance = newBalance)
                }
                userDao.updateUser(updatedUser)
                transactionDao.updateTransaction(
                    approvedUnmarked.copy(
                        planId = GATEWAY_CREDITED_MARKER,
                        paymentTransactionId = paymentId.ifBlank { approvedUnmarked.paymentTransactionId },
                        conversionRate = if (exchangeRate > 0.0) exchangeRate else approvedUnmarked.conversionRate,
                        localCurrencyAmount = if (nairaAmount > 0.0) nairaAmount else approvedUnmarked.localCurrencyAmount,
                        depositMethod = "LOCAL_DEPOSIT_2",
                        adminAccountNumber = formattedAdminAcct ?: approvedUnmarked.adminAccountNumber,
                        senderName = cleanSenderName ?: approvedUnmarked.senderName ?: user.fullName.trim().takeIf { it.isNotBlank() },
                        senderAccountNumber = cleanSenderAccount ?: approvedUnmarked.senderAccountNumber ?: user.boundBankAccount?.trim()?.takeIf { it.isNotBlank() },
                        senderBankName = cleanSenderBank ?: approvedUnmarked.senderBankName ?: user.boundBankName?.trim()?.takeIf { it.isNotBlank() }?.let { "$it (Profile)" }
                    )
                )
                logCurrentPortfolioHistory(canonicalUsername, newBalance)
                addNotification(
                    username = canonicalUsername,
                    title = "Gateway Deposit Approved",
                    description = "Your gateway deposit of $${String.format("%,.2f", dollarAmount)} (₦${String.format("%,.2f", nairaAmount)}, Ref: $uniqueCode) has been verified and credited. Updated balance: $${String.format("%,.2f", newBalance)}.",
                    category = "DEPOSIT"
                )
                return@withTransaction Result.success(true)
            }

            val pendingMatch = matchingTxs.firstOrNull { it.status == "PENDING" }

            val newBalance = user.cashBalance + dollarAmount
            val updatedUser = if (!user.referredBy.isNullOrBlank() && user.referralRewardStatus == "UNVERIFIED") {
                user.copy(cashBalance = newBalance, referralRewardStatus = "PENDING")
            } else {
                user.copy(cashBalance = newBalance)
            }
            userDao.updateUser(updatedUser)

            val resolvedSenderName = cleanSenderName
                ?: pendingMatch?.senderName?.takeIf { it.isNotBlank() }
                ?: user.fullName.trim().takeIf { it.isNotBlank() }
            val resolvedSenderAcct = cleanSenderAccount
                ?: pendingMatch?.senderAccountNumber?.takeIf { it.isNotBlank() }
                ?: user.boundBankAccount?.trim()?.takeIf { it.isNotBlank() }
            val resolvedSenderBank = cleanSenderBank
                ?: pendingMatch?.senderBankName?.takeIf { it.isNotBlank() }
                ?: user.boundBankName?.trim()?.takeIf { it.isNotBlank() }?.let { "$it (Profile)" }

            if (pendingMatch != null) {
                transactionDao.updateTransaction(
                    pendingMatch.copy(
                        planId = GATEWAY_CREDITED_MARKER,
                        status = "APPROVED",
                        paymentTransactionId = paymentId,
                        conversionRate = if (exchangeRate > 0.0) exchangeRate else pendingMatch.conversionRate,
                        localCurrencyAmount = if (nairaAmount > 0.0) nairaAmount else pendingMatch.localCurrencyAmount,
                        depositMethod = "LOCAL_DEPOSIT_2",
                        adminAccountNumber = formattedAdminAcct ?: pendingMatch.adminAccountNumber,
                        senderName = resolvedSenderName,
                        senderAccountNumber = resolvedSenderAcct,
                        senderBankName = resolvedSenderBank
                    )
                )
            } else {
                insertTransactionWithRef(
                    InvestmentTransaction(
                        username = canonicalUsername,
                        planId = GATEWAY_CREDITED_MARKER,
                        type = "DEPOSIT",
                        totalAmount = dollarAmount,
                        planName = "Local Deposits 2 (Gateway $uniqueCode)",
                        status = "APPROVED",
                        paymentTransactionId = paymentId,
                        conversionRate = exchangeRate,
                        localCurrencyAmount = nairaAmount,
                        depositMethod = "LOCAL_DEPOSIT_2",
                        adminAccountNumber = formattedAdminAcct,
                        senderName = resolvedSenderName,
                        senderAccountNumber = resolvedSenderAcct,
                        senderBankName = resolvedSenderBank
                    )
                )
            }

            logCurrentPortfolioHistory(canonicalUsername, newBalance)
            addNotification(
                username = canonicalUsername,
                title = "Gateway Deposit Approved",
                description = "Your gateway deposit of $${String.format("%,.2f", dollarAmount)} (₦${String.format("%,.2f", nairaAmount)}, Ref: $uniqueCode) has been verified and credited. Updated balance: $${String.format("%,.2f", newBalance)}.",
                category = "DEPOSIT"
            )
            Result.success(true)
        }
    }

    suspend fun hasApprovedGatewayDeposit(username: String, paymentId: String, uniqueCode: String): Boolean {
        val user = findUserNormalized(username) ?: return false
        val existingTxs = transactionDao.getTransactionsForUserOneShot(user.username)
        return existingTxs.any {
            it.type == "DEPOSIT" &&
                it.status == "APPROVED" &&
                (it.paymentTransactionId == paymentId || (uniqueCode.isNotBlank() && it.paymentTransactionId == uniqueCode))
        }
    }

    /**
     * Idempotently records a Local Deposits 2 transfer as PENDING in Transaction History
     * while awaiting admin/gateway approval. Returns true if newly inserted.
     * Also enriches an existing PENDING record when sender bank details / proof reference arrive later.
     */
    suspend fun recordPendingExternalGatewayDeposit(
        username: String,
        paymentId: String,
        uniqueCode: String,
        dollarAmount: Double,
        nairaAmount: Double,
        exchangeRate: Double,
        adminAccountNumber: String? = null,
        senderName: String? = null,
        senderAccountNumber: String? = null,
        senderBankName: String? = null,
        assignedBankName: String? = null,
        proofReference: String? = null
    ): Result<Boolean> = ledgerMutex.withLock {
        if (dollarAmount <= 0.0) return@withLock Result.failure(Exception("Invalid deposit amount."))
        db.withTransaction {
            val user = findUserNormalized(username)
                ?: return@withTransaction Result.failure(Exception("User account not found."))
            val canonicalUsername = user.username

            val explicitSenderName = senderName?.trim()?.takeIf { it.isNotBlank() }
            val explicitSenderAcct = senderAccountNumber?.trim()?.takeIf { it.isNotBlank() }
            val explicitSenderBank = senderBankName?.trim()?.takeIf { it.isNotBlank() }
            val cleanProofRef = proofReference?.trim()?.takeIf { it.isNotBlank() }
            val formattedAdminAcct = formatGatewayAssignedAccount(assignedBankName, adminAccountNumber)

            val resolvedSenderName = explicitSenderName
                ?: user.fullName.trim().takeIf { it.isNotBlank() }
            val resolvedSenderAcct = explicitSenderAcct
                ?: user.boundBankAccount?.trim()?.takeIf { it.isNotBlank() }
            val resolvedSenderBank = explicitSenderBank
                ?: user.boundBankName?.trim()?.takeIf { it.isNotBlank() }?.let { "$it (Profile)" }

            val memoText = if (cleanProofRef != null && !cleanProofRef.equals(uniqueCode, ignoreCase = true)) {
                "Local Deposits 2 (Gateway $uniqueCode • Proof: $cleanProofRef)"
            } else {
                "Local Deposits 2 (Gateway $uniqueCode)"
            }

            val existingTxs = transactionDao.getTransactionsForUserOneShot(canonicalUsername)
            val existingMatch = existingTxs.firstOrNull {
                it.type == "DEPOSIT" &&
                    (it.status == "PENDING" || it.status == "APPROVED") &&
                    (it.paymentTransactionId == paymentId || (uniqueCode.isNotBlank() && it.paymentTransactionId == uniqueCode))
            }
            if (existingMatch != null) {
                val updatedTx = existingMatch.copy(
                    senderName = explicitSenderName ?: existingMatch.senderName ?: resolvedSenderName,
                    senderAccountNumber = explicitSenderAcct ?: existingMatch.senderAccountNumber ?: resolvedSenderAcct,
                    senderBankName = explicitSenderBank ?: existingMatch.senderBankName ?: resolvedSenderBank,
                    adminAccountNumber = formattedAdminAcct ?: existingMatch.adminAccountNumber,
                    planName = if (cleanProofRef != null && !existingMatch.planName.contains("Proof:")) memoText else existingMatch.planName
                )
                if (updatedTx != existingMatch) {
                    transactionDao.updateTransaction(updatedTx)
                }
                return@withTransaction Result.success(false)
            }

            insertTransactionWithRef(
                InvestmentTransaction(
                    username = canonicalUsername,
                    type = "DEPOSIT",
                    totalAmount = dollarAmount,
                    planName = memoText,
                    status = "PENDING",
                    paymentTransactionId = paymentId,
                    conversionRate = exchangeRate,
                    localCurrencyAmount = nairaAmount,
                    depositMethod = "LOCAL_DEPOSIT_2",
                    adminAccountNumber = formattedAdminAcct,
                    senderName = resolvedSenderName,
                    senderAccountNumber = resolvedSenderAcct,
                    senderBankName = resolvedSenderBank
                )
            )
            addNotification(
                username = canonicalUsername,
                title = "Gateway Deposit Pending Review",
                description = "Your transfer of $${String.format("%,.2f", dollarAmount)} (₦${String.format("%,.2f", nairaAmount)}, Ref: $uniqueCode) is logged as pending while awaiting gateway admin approval.",
                category = "DEPOSIT"
            )
            if (!user.referredBy.isNullOrBlank() && user.referralRewardStatus == "UNVERIFIED") {
                userDao.updateUser(user.copy(referralRewardStatus = "PENDING"))
            }
            Result.success(true)
        }
    }

    private fun formatGatewayAssignedAccount(assignedBankName: String?, adminAccountNumber: String?): String? {
        val acct = adminAccountNumber?.trim()?.takeIf { it.isNotBlank() }
        val bank = assignedBankName?.trim()?.takeIf { it.isNotBlank() }
        return when {
            bank != null && acct != null && !acct.contains(bank, ignoreCase = true) -> "$bank • $acct"
            acct != null -> acct
            bank != null -> bank
            else -> null
        }
    }

    /**
     * Updates any matching PENDING Local Deposits 2 transaction to REJECTED when the gateway
     * marks it INVALID or EXPIRED.
     */
    suspend fun markExternalGatewayDepositRejected(
        username: String,
        paymentId: String,
        uniqueCode: String
    ): Result<Boolean> = ledgerMutex.withLock {
        db.withTransaction {
            val user = findUserNormalized(username) ?: return@withTransaction Result.success(false)
            val existingTxs = transactionDao.getTransactionsForUserOneShot(user.username)
            val pendingMatch = existingTxs.firstOrNull {
                it.type == "DEPOSIT" &&
                    it.status == "PENDING" &&
                    (it.paymentTransactionId == paymentId || (uniqueCode.isNotBlank() && it.paymentTransactionId == uniqueCode))
            } ?: return@withTransaction Result.success(false)

            transactionDao.updateTransaction(pendingMatch.copy(status = "REJECTED"))
            addNotification(
                username = user.username,
                title = "Gateway Deposit Rejected",
                description = "Your gateway deposit of $${String.format("%,.2f", pendingMatch.totalAmount)} could not be verified or expired.",
                category = "DEPOSIT"
            )
            Result.success(true)
        }
    }

    suspend fun getTransactionsForUserOneShot(username: String): List<InvestmentTransaction> {
        val canonicalUsername = findUserNormalized(username)?.username ?: username
        return transactionDao.getTransactionsForUserOneShot(canonicalUsername)
    }

    /**
     * Records an idempotent PENDING deposit row immediately when Syncron Checkout returns a reference,
     * so users can track status or file a dispute even if they close Chrome Custom Tabs early.
     * Never modifies cashBalance.
     */
    suspend fun recordPendingSyncronDeposit(
        username: String,
        reference: String,
        usdAmount: Double,
        ngnAmount: Double,
        exchangeRate: Double,
        createdAtMs: Long = System.currentTimeMillis()
    ): Result<Boolean> = ledgerMutex.withLock {
        val cleanRef = reference.trim()
        if (cleanRef.isBlank() || usdAmount <= 0.0) {
            return@withLock Result.failure(Exception("Invalid Syncron checkout reference or amount."))
        }
        db.withTransaction {
            val user = findUserNormalized(username)
                ?: return@withTransaction Result.failure(Exception("User account not found."))
            val canonicalUsername = user.username
            val existingTxs = transactionDao.getTransactionsForUserOneShot(canonicalUsername)
            val alreadyExists = existingTxs.any {
                it.type.equals("DEPOSIT", ignoreCase = true) && (
                    it.paymentTransactionId?.equals(cleanRef, ignoreCase = true) == true ||
                        (it.depositMethod.equals(Phase1LedgerRules.SYNCRON_DEPOSIT_METHOD, ignoreCase = true) &&
                            it.planName.contains(cleanRef, ignoreCase = true))
                    )
            }
            if (alreadyExists) {
                return@withTransaction Result.success(false)
            }
            val refId = nextUniqueReferenceId()
            val ts = createdAtMs.takeIf { it > 0L } ?: System.currentTimeMillis()
            transactionDao.insertTransaction(
                InvestmentTransaction(
                    username = canonicalUsername,
                    planId = Phase1LedgerRules.SYNCRON_PENDING_PLAN_ID,
                    planName = "Syncron Checkout Deposit • Ref: $cleanRef",
                    type = "DEPOSIT",
                    shares = 1.0,
                    pricePerShare = usdAmount,
                    totalAmount = usdAmount,
                    timestamp = ts,
                    status = Phase1LedgerRules.STATUS_PENDING,
                    senderName = user.fullName.trim().takeIf { it.isNotBlank() },
                    paymentTransactionId = cleanRef,
                    conversionRate = exchangeRate.takeIf { it > 0.0 },
                    localCurrencyAmount = ngnAmount.takeIf { it > 0.0 },
                    depositMethod = Phase1LedgerRules.SYNCRON_DEPOSIT_METHOD,
                    referenceId = refId
                )
            )
            Result.success(true)
        }
    }

    /**
     * Upgrades an existing Syncron deposit row (PENDING, EXPIRED, or CANCELLED) to APPROVED once the
     * server confirms CREDITED. Never modifies cashBalance locally (cloud backup is authoritative for
     * Syncron credits, preventing double-crediting).
     */
    suspend fun markSyncronDepositCredited(
        username: String,
        reference: String,
        usdAmount: Double,
        ngnAmount: Double,
        exchangeRate: Double,
        createdAtMs: Long = System.currentTimeMillis()
    ): Result<Boolean> = ledgerMutex.withLock {
        val cleanRef = reference.trim()
        if (cleanRef.isBlank()) return@withLock Result.success(false)
        db.withTransaction {
            val user = findUserNormalized(username)
                ?: return@withTransaction Result.failure(Exception("User account not found."))
            val canonicalUsername = user.username
            val existingTxs = transactionDao.getTransactionsForUserOneShot(canonicalUsername)
            val matching = existingTxs.firstOrNull {
                it.type.equals("DEPOSIT", ignoreCase = true) && (
                    it.paymentTransactionId?.equals(cleanRef, ignoreCase = true) == true ||
                        (it.depositMethod.equals(Phase1LedgerRules.SYNCRON_DEPOSIT_METHOD, ignoreCase = true) &&
                            it.planName.contains(cleanRef, ignoreCase = true))
                    )
            }
            if (matching != null) {
                if (matching.status.equals(Phase1LedgerRules.STATUS_APPROVED, ignoreCase = true)) {
                    return@withTransaction Result.success(false)
                }
                val cleanedNote = matching.planName
                    .replace(" • Expired — Not Completed", "")
                    .replace(" • Cancelled by user", "")
                    .ifBlank { "Syncron Checkout Deposit • Ref: $cleanRef" }
                val updatedTx = matching.copy(
                    status = Phase1LedgerRules.STATUS_APPROVED,
                    planId = Phase1LedgerRules.SYNCRON_CREDITED_PLAN_ID,
                    planName = cleanedNote,
                    totalAmount = if (usdAmount > 0.0) usdAmount else matching.totalAmount,
                    pricePerShare = if (usdAmount > 0.0) usdAmount else matching.pricePerShare,
                    conversionRate = exchangeRate.takeIf { it > 0.0 } ?: matching.conversionRate,
                    localCurrencyAmount = ngnAmount.takeIf { it > 0.0 } ?: matching.localCurrencyAmount,
                    paymentTransactionId = cleanRef,
                    depositMethod = Phase1LedgerRules.SYNCRON_DEPOSIT_METHOD
                )
                transactionDao.updateTransaction(updatedTx)
                autoAdvanceOpenReportForTransaction(updatedTx, newTxStatus = Phase1LedgerRules.STATUS_APPROVED)
                return@withTransaction Result.success(true)
            }
            val safeUsd = usdAmount.takeIf { it > 0.0 } ?: return@withTransaction Result.success(false)
            val refId = nextUniqueReferenceId()
            val ts = createdAtMs.takeIf { it > 0L } ?: System.currentTimeMillis()
            transactionDao.insertTransaction(
                InvestmentTransaction(
                    username = canonicalUsername,
                    planId = Phase1LedgerRules.SYNCRON_CREDITED_PLAN_ID,
                    planName = "Syncron Checkout Deposit • Ref: $cleanRef",
                    type = "DEPOSIT",
                    shares = 1.0,
                    pricePerShare = safeUsd,
                    totalAmount = safeUsd,
                    timestamp = ts,
                    status = Phase1LedgerRules.STATUS_APPROVED,
                    senderName = user.fullName.trim().takeIf { it.isNotBlank() },
                    paymentTransactionId = cleanRef,
                    conversionRate = exchangeRate.takeIf { it > 0.0 },
                    localCurrencyAmount = ngnAmount.takeIf { it > 0.0 },
                    depositMethod = Phase1LedgerRules.SYNCRON_DEPOSIT_METHOD,
                    referenceId = refId
                )
            )
            Result.success(true)
        }
    }

    /**
     * Sweeps PENDING Syncron deposit rows older than 24 hours to EXPIRED ("Expired — Not Completed").
     * Never deletes rows so users can still inspect or dispute them with Admin.
     */
    suspend fun expireStaleSyncronPendingDeposits(
        username: String? = null,
        nowMs: Long = System.currentTimeMillis()
    ): Int = ledgerMutex.withLock {
        db.withTransaction {
            val targetTxs = if (!username.isNullOrBlank()) {
                val canonical = findUserNormalized(username)?.username ?: username
                transactionDao.getTransactionsForUserOneShot(canonical)
            } else {
                transactionDao.getAllTransactionsOneShot()
            }
            var expiredCount = 0
            for (tx in targetTxs) {
                if (Phase1LedgerRules.isSyncronPendingExpired(tx, nowMs)) {
                    val updatedNote = if (tx.planName.contains("Expired — Not Completed", ignoreCase = true)) {
                        tx.planName
                    } else {
                        "${tx.planName} • Expired — Not Completed"
                    }
                    transactionDao.updateTransaction(
                        tx.copy(
                            status = Phase1LedgerRules.STATUS_EXPIRED,
                            planId = Phase1LedgerRules.SYNCRON_EXPIRED_PLAN_ID,
                            planName = updatedNote
                        )
                    )
                    expiredCount++
                }
            }
            expiredCount
        }
    }

    /**
     * Atomically cancels a user's own PENDING deposit or withdrawal request.
     * Re-checks ownership and PENDING status inside ledgerMutex + DB transaction to prevent
     * double refunds or racing with admin approval. Never deletes the row.
     */
    suspend fun cancelPendingTransaction(
        transactionId: Int,
        requestingUsername: String
    ): Result<String> = ledgerMutex.withLock {
        db.withTransaction {
            val tx = transactionDao.getTransactionById(transactionId)
                ?: return@withTransaction Result.failure(Exception("Transaction not found."))
            val decision = Phase1LedgerRules.evaluateCancellationDecision(tx, requestingUsername)
            if (decision.isFailure) {
                return@withTransaction Result.failure(
                    decision.exceptionOrNull() ?: Exception("Unable to cancel this transaction.")
                )
            }
            val refundUsd = decision.getOrDefault(0.0)
            val user = findUserNormalized(tx.username)
                ?: return@withTransaction Result.failure(Exception("User account not found."))

            val updatedNote = if (tx.planName.contains("Cancelled by user", ignoreCase = true)) {
                tx.planName
            } else if (tx.planName.isBlank()) {
                "Cancelled by user"
            } else {
                "${tx.planName} • Cancelled by user"
            }

            if (refundUsd > 0.0) {
                val refundedBalance = user.cashBalance + refundUsd
                userDao.updateUser(user.copy(cashBalance = refundedBalance))
                logCurrentPortfolioHistory(user.username, refundedBalance)
                addNotification(
                    username = user.username,
                    title = "Withdrawal Request Cancelled",
                    description = "Your pending withdrawal of $${String.format("%,.2f", refundUsd)} (Ref #${tx.resolvedReferenceId()}) was cancelled and returned to your wallet balance.",
                    category = "WITHDRAW"
                )
            } else {
                addNotification(
                    username = user.username,
                    title = "Deposit Request Cancelled",
                    description = "Your pending deposit request of $${String.format("%,.2f", tx.totalAmount)} (Ref #${tx.resolvedReferenceId()}) has been cancelled.",
                    category = "DEPOSIT"
                )
            }

            transactionDao.updateTransaction(
                tx.copy(
                    status = Phase1LedgerRules.STATUS_CANCELLED,
                    planName = updatedNote
                )
            )
            Result.success(user.username)
        }
    }

    suspend fun rejectTransaction(id: Int): Result<String> = ledgerMutex.withLock {
        db.withTransaction {
            val tx = transactionDao.getTransactionById(id) ?: return@withTransaction Result.failure(Exception("Transaction not found."))
            if (tx.status != "PENDING") {
                return@withTransaction Result.failure(Exception("Transaction is already processed ($${tx.status})."))
            }

            val user = findUserNormalized(tx.username) ?: return@withTransaction Result.failure(Exception("User associated with transaction not found."))

            if (tx.type == "DEPOSIT") {
                // Just update transaction status to rejected; no balance was added/deducted
                transactionDao.updateTransaction(tx.copy(status = "REJECTED"))
                addNotification(
                    username = user.username,
                    title = "Deposit Rejected",
                    description = "Your deposit of $${String.format("%,.2f", tx.totalAmount)} could not be verified and was rejected.",
                    category = "DEPOSIT"
                )
            } else if (tx.type == "WITHDRAWAL") {
                // Refund the previously deducted balance to current user wallet list
                val refundedBalance = user.cashBalance + tx.totalAmount
                userDao.updateUser(user.copy(cashBalance = refundedBalance))
                transactionDao.updateTransaction(tx.copy(status = "REJECTED"))
                logCurrentPortfolioHistory(user.username, refundedBalance)
                addNotification(
                    username = user.username,
                    title = "Withdrawal Rejected & Refunded",
                    description = "Your withdrawal of $${String.format("%,.2f", tx.totalAmount)} was rejected and refunded to your wallet.",
                    category = "WITHDRAW"
                )
            } else {
                transactionDao.updateTransaction(tx.copy(status = "REJECTED"))
            }

            autoAdvanceOpenReportForTransaction(tx, newTxStatus = "REJECTED")
            Result.success(user.username)
        }
    }

    // --- Save Security Configurations ---
    suspend fun bindBankAccount(
        username: String, 
        bankName: String, 
        accountNumber: String,
        pin: String,
        onClashDetected: ((BankFraudClashRecord) -> Unit)? = null
    ): Result<Unit> {
        val cleanAccount = accountNumber.filter { it.isDigit() }.trim()
        val cleanBank = bankName.trim()
        val cleanPin = pin.trim()
        if (cleanBank.isBlank() || cleanAccount.isBlank()) {
            return Result.failure(Exception("Bank Name and Account Number cannot be empty."))
        }
        if (cleanAccount.length != 10) {
            return Result.failure(Exception("Nigerian bank account numbers must be exactly 10 digits (NUBAN format)."))
        }
        val user = userDao.getUserOneShot(username) ?: return Result.failure(Exception("User not found."))

        // Withdrawal PIN verification: User MUST have a withdrawal PIN configured, and entered PIN must match
        if (user.withdrawalPin.isBlank()) {
            return Result.failure(Exception("SECURITY ALERT: You must establish your Withdrawal Security PIN under Security before binding or altering settlement bank details."))
        }
        if (user.withdrawalPin != cleanPin) {
            return Result.failure(Exception("SECURITY ERROR: Invalid Withdrawal PIN. Authorization to bind or modify bank details was denied."))
        }

        // Security Check: Disallow multiple users from sharing or binding the same bank account details
        val allUsers = userDao.getAllUsersOneShot()
        val conflictingUser = allUsers.firstOrNull { 
            it.username.lowercase() != username.lowercase() && 
            !it.boundBankAccount.isNullOrBlank() && 
            it.boundBankAccount.filter { c -> c.isDigit() }.trim() == cleanAccount
        }

        if (conflictingUser != null) {
            val clash = BankFraudClashRecord(
                bankName = cleanBank,
                accountNumber = cleanAccount,
                primaryUsername = conflictingUser.username,
                attemptingUsername = username,
                timestamp = System.currentTimeMillis(),
                notes = "Duplicate bank account registration attempt on $cleanBank ($cleanAccount)"
            )
            onClashDetected?.invoke(clash)

            // Strictly protect privacy: Do NOT disclose conflicting username
            return Result.failure(Exception("SECURITY ALERT: This account has been suspected of fraud and it was noticed. The account details cannot be bound and have been submitted for administrative security review."))
        }

        userDao.updateUser(user.copy(
            boundBankName = cleanBank,
            boundBankAccount = cleanAccount,
            bankBoundAt = if (user.bankBoundAt > 0L) user.bankBoundAt else System.currentTimeMillis()
        ))
        return Result.success(Unit)
    }

    suspend fun completeMandatoryPayoutProfile(
        username: String,
        fullName: String,
        bankName: String,
        accountNumber: String,
        withdrawalPin: String,
        confirmPin: String,
        onClashDetected: ((BankFraudClashRecord) -> Unit)? = null
    ): Result<Unit> {
        val normalizedName = WithdrawalProfilePolicy.normalizeAccountHolderName(fullName)
        if (!WithdrawalProfilePolicy.hasValidAccountHolderName(normalizedName)) {
            return Result.failure(
                Exception(WithdrawalProfilePolicy.REAL_NAME_VALIDATION_ERROR)
            )
        }

        val cleanBank = bankName.trim()
        if (cleanBank.isBlank()) {
            return Result.failure(Exception("Please select your bank or fintech provider."))
        }

        val cleanAccount = accountNumber.filter { it.isDigit() }
        if (!WithdrawalProfilePolicy.isValidNubanAccount(cleanAccount)) {
            return Result.failure(Exception("Bank account number must be exactly 10 digits (NUBAN)."))
        }

        val cleanPin = withdrawalPin.trim()
        if (!WithdrawalProfilePolicy.isValidWithdrawalPin(cleanPin)) {
            return Result.failure(Exception("Withdrawal PIN must be 4 to 6 numeric digits."))
        }

        val user = findUserNormalized(username) ?: return Result.failure(Exception("User not found."))
        val hasExistingPin = WithdrawalProfilePolicy.isValidWithdrawalPin(user.withdrawalPin)
        if (hasExistingPin) {
            if (user.withdrawalPin.trim() != cleanPin) {
                return Result.failure(Exception("Incorrect Withdrawal PIN. Enter your current PIN to save your bank details."))
            }
        } else if (cleanPin != confirmPin.trim()) {
            return Result.failure(Exception("Withdrawal PIN and confirmation PIN do not match."))
        }

        val allUsers = userDao.getAllUsersOneShot()
        val conflictingUser = allUsers.firstOrNull {
            it.username.lowercase() != user.username.lowercase() &&
                !it.boundBankAccount.isNullOrBlank() &&
                it.boundBankAccount.filter { c -> c.isDigit() } == cleanAccount
        }

        if (conflictingUser != null) {
            val clash = BankFraudClashRecord(
                bankName = cleanBank,
                accountNumber = cleanAccount,
                primaryUsername = conflictingUser.username,
                attemptingUsername = user.username,
                timestamp = System.currentTimeMillis(),
                notes = "Duplicate bank account registration attempt during mandatory setup on $cleanBank ($cleanAccount)"
            )
            onClashDetected?.invoke(clash)
            return Result.failure(
                Exception("SECURITY ALERT: This account has been suspected of fraud and it was noticed. The account details cannot be bound and have been submitted for administrative security review.")
            )
        }

        val existingUserTxs = transactionDao.getTransactionsForUserOneShot(user.username)
        val storedNormalizedName = WithdrawalProfilePolicy.normalizeAccountHolderName(user.fullName)
        val isNameLocked = WithdrawalProfilePolicy.isFullNameLockedByWithdrawal(user, existingUserTxs)
        if (isNameLocked && normalizedName != storedNormalizedName) {
            return Result.failure(Exception(WithdrawalProfilePolicy.NAME_LOCKED_ERROR))
        }

        db.withTransaction {
            val freshUser = userDao.getUserOneShot(user.username) ?: user
            userDao.updateUser(
                freshUser.copy(
                    fullName = if (isNameLocked) freshUser.fullName else normalizedName,
                    withdrawalPin = cleanPin,
                    boundBankName = cleanBank,
                    boundBankAccount = cleanAccount,
                    bankBoundAt = if (freshUser.bankBoundAt > 0L) freshUser.bankBoundAt else System.currentTimeMillis()
                )
            )
        }
        return Result.success(Unit)
    }

    suspend fun bindCryptoAddress(username: String, address: String, pin: String): Result<Unit> {
        val cleanAddress = address.trim()
        val cleanPin = pin.trim()
        if (cleanAddress.isBlank()) {
            return Result.failure(Exception("Crypto wallet address cannot be empty."))
        }
        val user = userDao.getUserOneShot(username) ?: return Result.failure(Exception("User not found."))

        // Withdrawal PIN verification: User MUST have a withdrawal PIN configured, and entered PIN must match
        if (user.withdrawalPin.isBlank()) {
            return Result.failure(Exception("SECURITY ALERT: You must establish your Withdrawal Security PIN under Security before binding or altering cryptocurrency withdrawal address."))
        }
        if (user.withdrawalPin != cleanPin) {
            return Result.failure(Exception("SECURITY ERROR: Invalid Withdrawal PIN. Authorization to bind or modify crypto address was denied."))
        }

        userDao.updateUser(user.copy(
            boundCryptoAddress = cleanAddress
        ))
        return Result.success(Unit)
    }

    suspend fun updatePassword(username: String, oldPass: String, newPass: String): Result<Unit> {
        if (oldPass.isBlank() || newPass.isBlank()) {
            return Result.failure(Exception("Passwords cannot be blank."))
        }
        val user = userDao.getUserOneShot(username) ?: return Result.failure(Exception("User not found."))
        if (!PasswordHasher.matches(oldPass, user.passwordHash)) {
            return Result.failure(Exception("Incorrect password verification."))
        }
        ForgotPasswordHelper.validateStrongPassword(newPass)?.let {
            return Result.failure(Exception(it))
        }
        val upgradedHash = PasswordHasher.hashPasswordAsync(newPass)
        userDao.updateUser(user.copy(passwordHash = upgradedHash))
        return Result.success(Unit)
    }

    suspend fun adminUpdateUserPassword(username: String, newPass: String): Result<Unit> {
        val cleanUsername = username.trim().lowercase()
        val trimmedPass = newPass.trim()
        if (trimmedPass.isBlank()) {
            return Result.failure(Exception("New password cannot be blank."))
        }
        ForgotPasswordHelper.validateStrongPassword(trimmedPass)?.let {
            return Result.failure(Exception(it))
        }
        val user = userDao.getUserOneShot(cleanUsername) ?: return Result.failure(Exception("User @$cleanUsername not found."))
        val hashed = PasswordHasher.hashPasswordAsync(trimmedPass)
        userDao.updateUserPassword(cleanUsername, hashed)
        return Result.success(Unit)
    }

    suspend fun findUserByUsernameNormalized(rawUsername: String): User? {
        val cleanUsername = ForgotPasswordHelper.normalizeUsername(rawUsername)
        if (cleanUsername.isBlank()) return null
        return findUserNormalized(cleanUsername)
    }

    suspend fun resetPasswordVerified(username: String, newPasswordRaw: String): Result<User> {
        val cleanUsername = ForgotPasswordHelper.normalizeUsername(username)
        if (cleanUsername.isBlank()) {
            return Result.failure(IllegalArgumentException("Account username is missing."))
        }
        val validationError = ForgotPasswordHelper.validateStrongPassword(newPasswordRaw)
        if (validationError != null) {
            return Result.failure(IllegalArgumentException(validationError))
        }
        val user = findUserNormalized(cleanUsername)
            ?: return Result.failure(Exception("Account @$cleanUsername was not found."))
        if (user.isDeactivated) {
            return Result.failure(Exception("This account is deactivated. Please contact customer support."))
        }
        val hashed = PasswordHasher.hashPasswordAsync(newPasswordRaw)
        val updatedUser = user.copy(passwordHash = hashed)
        userDao.updateUser(updatedUser)
        addNotification(
            username = user.username,
            title = "Password Updated",
            description = "Your account password was successfully reset using identity and email OTP verification.",
            category = "SYSTEM"
        )
        return Result.success(updatedUser)
    }

    suspend fun updateUserWithdrawalPin(username: String, pin: String): Result<Unit> {
        val cleanUsername = username.trim().lowercase()
        val cleanPin = pin.trim()
        if (cleanPin.isNotEmpty() && (cleanPin.length !in 4..6 || !cleanPin.all { it.isDigit() })) {
            return Result.failure(Exception("Withdrawal PIN must be 4 to 6 numeric digits."))
        }
        val user = userDao.getUserOneShot(cleanUsername) ?: return Result.failure(Exception("User @$cleanUsername not found."))
        userDao.updateUserWithdrawalPin(cleanUsername, cleanPin)
        return Result.success(Unit)
    }

    suspend fun updateUserFaceProfile(username: String, faceSignature: String, faceEnrolledAt: Long): Result<Unit> {
        val cleanUsername = username.trim().lowercase()
        val user = userDao.getUserOneShot(cleanUsername) ?: return Result.failure(Exception("User @$cleanUsername not found."))
        userDao.updateUserFaceProfile(user.username, faceSignature.trim(), if (faceSignature.isBlank()) 0L else faceEnrolledAt)
        return Result.success(Unit)
    }

    suspend fun changeUserWithdrawalPin(username: String, currentPinOrPass: String, newPin: String): Result<Unit> {
        val cleanUsername = username.trim().lowercase()
        val cleanPin = newPin.trim()
        if (cleanPin.length !in 4..6 || !cleanPin.all { it.isDigit() }) {
            return Result.failure(Exception("New withdrawal PIN must be 4 to 6 numeric digits."))
        }
        val user = userDao.getUserOneShot(cleanUsername) ?: return Result.failure(Exception("User @$cleanUsername not found."))
        // Accept either current withdrawal PIN or current account password as identity verification
        val candidate = currentPinOrPass.trim()
        val isVerified = if (user.withdrawalPin.isNotBlank()) {
            user.withdrawalPin == candidate || PasswordHasher.matches(candidate, user.passwordHash)
        } else {
            PasswordHasher.matches(candidate, user.passwordHash)
        }
        if (!isVerified) {
            return Result.failure(Exception("Current PIN or account password verification failed."))
        }
        userDao.updateUserWithdrawalPin(cleanUsername, cleanPin)
        return Result.success(Unit)
    }

    // --- Direct Referral Reward & Balance Migration ---
    suspend fun adminApproveReferralReward(downlineUsername: String): Result<Unit> = ledgerMutex.withLock {
        db.withTransaction {
            val cleanDownline = downlineUsername.trim().lowercase()
            val downline = userDao.getUserOneShot(cleanDownline)
                ?: return@withTransaction Result.failure(Exception("Downline user @$cleanDownline not found."))
            if (downline.referralRewardStatus == "APPROVED") {
                return@withTransaction Result.failure(Exception("Referral reward for @$cleanDownline has already been approved."))
            }
            if (downline.referredBy.isNullOrBlank()) {
                return@withTransaction Result.failure(Exception("User @$cleanDownline was not invited by any referral code."))
            }
            val referrer = userDao.getUserByReferralCode(downline.referredBy)
                ?: return@withTransaction Result.failure(Exception("Referrer with invite code ${downline.referredBy} not found."))

            val bonusAmount = 0.60
            val newReferralBalance = referrer.referralBalance + bonusAmount
            userDao.updateUser(referrer.copy(referralBalance = newReferralBalance))
            userDao.updateUser(downline.copy(referralRewardStatus = "APPROVED"))

            insertTransactionWithRef(
                InvestmentTransaction(
                    username = referrer.username,
                    type = "REFERRAL_BONUS",
                    totalAmount = bonusAmount,
                    planName = "Direct Referral Bonus: Verified @${downline.username}",
                    status = "APPROVED"
                )
            )
            addNotification(
                username = referrer.username,
                title = "Referral Bonus Approved",
                description = "Your $0.60 direct referral bonus for inviting @${downline.username} has been verified and credited to your Referral Balance.",
                category = "SYSTEM"
            )
            Result.success(Unit)
        }
    }

    suspend fun adminRejectReferralReward(downlineUsername: String, reason: String = ""): Result<Unit> = ledgerMutex.withLock {
        db.withTransaction {
            val cleanDownline = downlineUsername.trim().lowercase()
            val downline = userDao.getUserOneShot(cleanDownline)
                ?: return@withTransaction Result.failure(Exception("Downline user @$cleanDownline not found."))
            userDao.updateUser(downline.copy(referralRewardStatus = "REJECTED"))
            if (!downline.referredBy.isNullOrBlank()) {
                val referrer = userDao.getUserByReferralCode(downline.referredBy)
                if (referrer != null) {
                    addNotification(
                        username = referrer.username,
                        title = "Referral Verification Rejected",
                        description = "Referral verification for @${downline.username} was rejected: ${reason.ifBlank { "Support verification or Telegram group attendance not verified." }}",
                        category = "SYSTEM"
                    )
                }
            }
            Result.success(Unit)
        }
    }

    suspend fun getUserByReferralCode(code: String): User? = userDao.getUserByReferralCode(code)

    suspend fun migrateReferralBalanceToCash(username: String): Result<Double> = ledgerMutex.withLock {
        db.withTransaction {
            val cleanUsername = username.trim().lowercase()
            val user = userDao.getUserOneShot(cleanUsername) ?: return@withTransaction Result.failure(Exception("User not found."))
            val refBal = user.referralBalance
            if (refBal <= 0.0) {
                return@withTransaction Result.failure(Exception("No referral balance available to migrate."))
            }
            val newCashBalance = user.cashBalance + refBal
            val updatedUser = user.copy(
                cashBalance = newCashBalance,
                referralBalance = 0.0
            )
            userDao.updateUser(updatedUser)
            insertTransactionWithRef(
                InvestmentTransaction(
                    username = cleanUsername,
                    type = "TASK_REWARD",
                    totalAmount = refBal,
                    planName = "Referral Balance Migration to Main Cash",
                    status = "APPROVED"
                )
            )
            logCurrentPortfolioHistory(cleanUsername, newCashBalance)
            addNotification(
                username = cleanUsername,
                title = "Referral Bonus Migrated",
                description = "Successfully transferred $$refBal from your referral balance to your main cash balance. It is now eligible for withdrawal.",
                category = "SYSTEM"
            )
            Result.success(refBal)
        }
    }

    // --- Lucky Spin Wheel Stuff ---
    suspend fun executeLuckySpin(username: String, wonSlice: com.example.data.ChronoSlice): Result<Unit> = ledgerMutex.withLock {
        db.withTransaction {
            val user = findUserNormalized(username) ?: return@withTransaction Result.failure(Exception("User not found."))
            val canonicalUsername = user.username
            if (user.chronoTickets < 1) {
                return@withTransaction Result.failure(Exception("You have no Chrono Tickets left! Please purchase tickets first."))
            }

            val nextTickets = user.chronoTickets - 1
            var finalTickets = nextTickets
            var prizeCash = 0.0

            when (wonSlice.rewardType) {
                "CASH" -> {
                    prizeCash = wonSlice.rewardValue
                }
                "TICKET" -> {
                    finalTickets += 1
                }
            }

            val newBalance = user.cashBalance + prizeCash
            userDao.updateUser(user.copy(
                cashBalance = newBalance,
                chronoTickets = finalTickets,
                lastSpinTime = System.currentTimeMillis()
            ))

            val planName = when (wonSlice.rewardType) {
                "CASH" -> "Chrono Spin: Won ${wonSlice.label} (+$${String.format("%.2f", prizeCash)})"
                "TICKET" -> "Chrono Spin: ${wonSlice.label} (1 Ticket Refunded)"
                "NONE" -> "Chrono Spin: Try Again"
                else -> "Chrono Spin: ${wonSlice.label}"
            }

            insertTransactionWithRef(
                com.example.data.InvestmentTransaction(
                    username = canonicalUsername,
                    type = "SPIN_WIN",
                    totalAmount = prizeCash, // Net reward
                    planName = planName
                )
            )

            logCurrentPortfolioHistory(canonicalUsername, newBalance)
            Result.success(Unit)
        }
    }

    suspend fun buyChronoTickets(username: String, quantity: Int, ticketPrice: Double): Result<Unit> = ledgerMutex.withLock {
        if (quantity <= 0) return@withLock Result.failure(Exception("Quantity must be greater than zero."))
        db.withTransaction {
            val user = findUserNormalized(username) ?: return@withTransaction Result.failure(Exception("User not found."))
            val canonicalUsername = user.username
            val totalCost = quantity * ticketPrice
            if (user.cashBalance < totalCost) {
                return@withTransaction Result.failure(Exception("Insufficient balance to buy $quantity Chrono Tickets. Needs $${String.format("%.2f", totalCost)}."))
            }

            val newBalance = user.cashBalance - totalCost
            val newTickets = user.chronoTickets + quantity

            userDao.updateUser(user.copy(
                cashBalance = newBalance,
                chronoTickets = newTickets
            ))

            insertTransactionWithRef(
                com.example.data.InvestmentTransaction(
                    username = canonicalUsername,
                    type = "BUY_TICKET",
                    totalAmount = -totalCost,
                    planName = "Purchased $quantity Chrono Spin Tickets (-$${String.format("%.2f", totalCost)})"
                )
            )

            logCurrentPortfolioHistory(canonicalUsername, newBalance)
            Result.success(Unit)
        }
    }

    suspend fun playLuckySpin(username: String, cost: Double): Result<Double> = ledgerMutex.withLock {
        db.withTransaction {
            val user = findUserNormalized(username) ?: return@withTransaction Result.failure(Exception("User not found."))
            val canonicalUsername = user.username
            if (user.cashBalance < cost) {
                return@withTransaction Result.failure(Exception("Insufficient balance. Spinning the wheel costs $${String.format("%.2f", cost)}."))
            }

            // Weighted lucky prize pools
            val rand = Random.nextDouble()
            val prize = when {
                rand < 0.02 -> 150.00  // 2% mega jackpot
                rand < 0.08 -> 50.00   // 6% high payout
                rand < 0.25 -> 30.00   // 17% decent return
                rand < 0.60 -> 15.00   // 35% tier
                else -> 5.00          // 40% consolation
            }

            val newBalance = user.cashBalance - cost + prize
            userDao.updateUser(user.copy(
                cashBalance = newBalance,
                lastSpinTime = System.currentTimeMillis()
            ))

            insertTransactionWithRef(
                InvestmentTransaction(
                    username = canonicalUsername,
                    type = "SPIN_WIN",
                    totalAmount = prize - cost, // Net reward
                    planName = "Lucky Spin Reward (Won $$prize)"
                )
            )

            logCurrentPortfolioHistory(canonicalUsername, newBalance)
            Result.success(prize)
        }
    }

    // --- Task Rewards Completion ---
    suspend fun completePlatformTask(username: String, taskId: String, title: String, rewardAmount: Double): Result<Unit> = ledgerMutex.withLock {
        db.withTransaction {
            val user = findUserNormalized(username) ?: return@withTransaction Result.failure(Exception("User not found."))
            val canonicalUsername = user.username

            // Ensure user hasn't successfully completed this task already
            val txs = transactionDao.getTransactionsForUserOneShot(canonicalUsername)
            val alreadyDone = txs.any { it.type == "TASK_REWARD" && it.planId == taskId }
            if (alreadyDone) {
                return@withTransaction Result.failure(Exception("Task has already been completed."))
            }

            val newBalance = user.cashBalance + rewardAmount
            userDao.updateUser(user.copy(cashBalance = newBalance))

            insertTransactionWithRef(
                InvestmentTransaction(
                    username = canonicalUsername,
                    planId = taskId,
                    planName = title,
                    type = "TASK_REWARD",
                    totalAmount = rewardAmount
                )
            )

            logCurrentPortfolioHistory(canonicalUsername, newBalance)
            Result.success(Unit)
        }
    }

    // Aggregate portfolio net worth recording helper
    suspend fun logCurrentPortfolioHistory(username: String, currentCash: Double) {
        val holdings = investmentDao.getInvestmentsForUserOneShot(username)
        val activeValue = holdings.sumOf { it.amount }
        val netWorth = currentCash + activeValue

        historyDao.insertHistory(
            PortfolioHistory(
                username = username,
                timestamp = System.currentTimeMillis(),
                netWorth = netWorth
            )
        )
    }

    // Live dummy price fluctuations
    suspend fun fluctuateMarketPrices() {
        // Disabled at user request to avoid active ROI percentage fluctuation.
    }

    suspend fun resetUserAccount(username: String) {
        val u = userDao.getUserOneShot(username) ?: return
        userDao.updateUser(u.copy(
            cashBalance = 500.00,
            boundBankName = null,
            boundBankAccount = null,
            boundCryptoAddress = null,
            referredCount = 0
        ))
        investmentDao.clearInvestmentsForUser(username)
        transactionDao.clearTransactionsForUser(username)
        historyDao.clearHistoryForUser(username)

        historyDao.insertHistory(
            PortfolioHistory(
                username = username,
                timestamp = System.currentTimeMillis() - 86400000,
                netWorth = 500.00
            )
        )
        historyDao.insertHistory(
            PortfolioHistory(
                username = username,
                timestamp = System.currentTimeMillis(),
                netWorth = 500.00
            )
        )
    }

    suspend fun getUserBackupData(username: String): UserBackup? = ledgerMutex.withLock {
        db.withTransaction {
            val user = findUserNormalized(username) ?: return@withTransaction null
            val canonicalUsername = user.username
            val holdings = investmentDao.getInvestmentsForUserOneShot(canonicalUsername)
            val transactions = transactionDao.getTransactionsForUserOneShot(canonicalUsername)
            val history = historyDao.getHistoryForUserOneShot(canonicalUsername)
            val messages = supportMsgDao.getMessagesForUserOneShot(canonicalUsername)
            UserBackup(
                user = user,
                investments = holdings,
                transactions = transactions,
                portfolioHistory = history,
                supportMessages = messages
            )
        }
    }

    private suspend fun restoreUserFromBackupLocked(backup: UserBackup) {
        val existingUser = findUserNormalized(backup.user.username)
        val targetUsername = existingUser?.username ?: backup.user.username.trim().lowercase()
        val existingTxs = transactionDao.getTransactionsForUserOneShot(targetUsername)

        val reconciled = GatewayBackupReconciler.reconcile(
            targetUsername = targetUsername,
            backup = backup,
            existingUser = existingUser,
            existingTxs = existingTxs
        )

        userDao.insertUser(reconciled.userToSave)

        for (creditedAmount in reconciled.newlyCreditedFromCloudAmounts) {
            addNotification(
                username = targetUsername,
                title = "Gateway Deposit Approved",
                description = "Your gateway deposit of $${String.format("%,.2f", creditedAmount)} has been verified and credited to your Zelox balance.",
                category = "DEPOSIT"
            )
        }

        // Restore active holdings
        if (backup.investments.isNotEmpty()) {
            investmentDao.clearInvestmentsForUser(targetUsername)
            for (inv in backup.investments) {
                investmentDao.insertInvestment(inv.copy(username = targetUsername))
            }
        }

        val mergedTransactions = reconciled.mergedTransactions

        // Restore transactions (preserving un-synced local Local Deposits 2 records & ensuring 8-digit ref IDs)
        if (mergedTransactions.isNotEmpty()) {
            transactionDao.clearTransactionsForUser(targetUsername)
            for (tx in mergedTransactions) {
                val txWithRef = if (TransactionReferenceUtils.isValidEightDigitReferenceId(tx.referenceId)) {
                    tx
                } else {
                    tx.copy(referenceId = tx.resolvedReferenceId())
                }
                transactionDao.insertTransaction(txWithRef)
            }
        }

        // Restore history
        if (backup.portfolioHistory.isNotEmpty()) {
            historyDao.clearHistoryForUser(targetUsername)
            for (h in backup.portfolioHistory) {
                historyDao.insertHistory(h.copy(username = targetUsername))
            }
        }

        // Restore support messages
        backup.supportMessages?.let { msgs ->
            if (msgs.isNotEmpty()) {
                supportMsgDao.clearMessagesForUser(targetUsername)
                for (msg in msgs) {
                    supportMsgDao.insertMessage(msg.copy(username = targetUsername))
                }
            }
        }
    }

    suspend fun restoreUserFromBackup(backup: UserBackup) = ledgerMutex.withLock {
        db.withTransaction {
            restoreUserFromBackupLocked(backup)
        }
    }

    suspend fun restoreMultipleUsersFromBackup(backups: List<UserBackup>) {
        android.util.Log.d("ZeloxSync", "Restoring ${backups.size} users from cloud in chunked DB transactions.")
        val uniqueBackups = backups.groupBy { it.user.username.trim().lowercase() }
            .map { (_, userBackups) ->
                userBackups.maxByOrNull { backup ->
                    backup.user.cashBalance + (backup.transactions.size * 100.0)
                } ?: userBackups.first()
            }
        for (chunk in uniqueBackups.chunked(50)) {
            ledgerMutex.withLock {
                db.withTransaction {
                    for (backup in chunk) {
                        restoreUserFromBackupLocked(backup)
                    }
                }
            }
        }
        android.util.Log.d("ZeloxSync", "Restoration complete. Restored ${uniqueBackups.size} unique users.")
    }

    suspend fun claimArrivalBonus(username: String, bonusAmounts: List<Double>): Result<Pair<Double, Int>> = ledgerMutex.withLock {
        db.withTransaction {
            val user = findUserNormalized(username) ?: return@withTransaction Result.failure(Exception("User not found."))
            val canonicalUsername = user.username

            val currentTime = System.currentTimeMillis()
            val lastClaim = user.lastArrivalClaimTime

            var nextStreak = 1
            var canClaim = false

            if (lastClaim == 0L) {
                nextStreak = 1
                canClaim = true
            } else {
                val msDiff = currentTime - lastClaim
                val hoursDiff = msDiff / (1000.0 * 3600.0)

                if (hoursDiff < 24.0) {
                    return@withTransaction Result.failure(Exception("Already claimed today. Please try again after 24 hours."))
                } else if (hoursDiff >= 24.0 && hoursDiff < 48.0) {
                    nextStreak = (user.arrivalStreak % 7) + 1
                    canClaim = true
                } else {
                    nextStreak = 1
                    canClaim = true
                }
            }

            if (!canClaim) {
                return@withTransaction Result.failure(Exception("Cannot claim daily arrival bonus at this time."))
            }

            val awardAmount = when (nextStreak) {
                in 1..7 -> bonusAmounts[nextStreak - 1]
                else -> bonusAmounts[0]
            }

            val updatedUser = user.copy(
                cashBalance = user.cashBalance + awardAmount,
                lastArrivalClaimTime = currentTime,
                arrivalStreak = nextStreak
            )

            userDao.updateUser(updatedUser)

            insertTransactionWithRef(
                InvestmentTransaction(
                    username = canonicalUsername,
                    planId = "ARRIVAL_DAY_$nextStreak",
                    planName = "Daily Arrival Claim Day $nextStreak",
                    type = "TASK_REWARD",
                    totalAmount = awardAmount,
                    status = "APPROVED",
                    timestamp = currentTime
                )
            )

            logCurrentPortfolioHistory(canonicalUsername, updatedUser.cashBalance)

            Result.success(Pair(awardAmount, nextStreak))
        }
    }

    suspend fun redeemGiftCode(username: String, code: String, rewardAmount: Double): Result<Unit> {
        val user = userDao.getUserOneShot(username) ?: return Result.failure(Exception("User not found."))
        val newBalance = user.cashBalance + rewardAmount
        userDao.updateUser(user.copy(cashBalance = newBalance))

        insertTransactionWithRef(
            InvestmentTransaction(
                username = username,
                planId = code,
                planName = "Redeemed: $code",
                type = "GIFT_CODE_REDEEM",
                totalAmount = rewardAmount,
                status = "APPROVED"
            )
        )

        logCurrentPortfolioHistory(username, newBalance)
        return Result.success(Unit)
    }

    suspend fun adminDeleteUser(usernameToDelete: String): Result<String> {
        val user = userDao.getUserOneShot(usernameToDelete) ?: return Result.failure(Exception("User not found."))
        if (usernameToDelete.lowercase() == "admin") {
            return Result.failure(Exception("Cannot delete the system administrator account."))
        }
        
        val email = user.email
        investmentDao.clearInvestmentsForUser(usernameToDelete)
        transactionDao.clearTransactionsForUser(usernameToDelete)
        historyDao.clearHistoryForUser(usernameToDelete)
        userDao.deleteUser(user)
        
        return Result.success(email)
    }

    suspend fun getFullUserBackup(username: String): UserBackup? {
        val user = userDao.getUserOneShot(username) ?: return null
        val investments = investmentDao.getInvestmentsForUserOneShot(username)
        val transactions = transactionDao.getTransactionsForUserOneShot(username)
        val history = historyDao.getHistoryForUserOneShot(username)
        val supportMessages = supportMsgDao.getMessagesForUserOneShot(username)
        return UserBackup(
            user = user,
            investments = investments,
            transactions = transactions,
            portfolioHistory = history,
            supportMessages = supportMessages
        )
    }

    suspend fun deleteUserCompletely(username: String) {
        val user = userDao.getUserOneShot(username) ?: return
        investmentDao.clearInvestmentsForUser(username)
        transactionDao.clearTransactionsForUser(username)
        historyDao.clearHistoryForUser(username)
        supportMsgDao.clearMessagesForUser(username)
        notificationDao.clearNotificationsForUser(username)
        userDao.deleteUser(user)
    }

    suspend fun adminSetUserWithdrawalLock(targetUsername: String, isLocked: Boolean, reason: String): Result<Unit> {
        val user = userDao.getUserOneShot(targetUsername) ?: return Result.failure(Exception("User not found."))
        if (targetUsername.lowercase() == "admin") {
            return Result.failure(Exception("Cannot lock the system administrator account."))
        }
        val updatedUser = user.copy(
            isWithdrawalLocked = isLocked,
            withdrawalLockReason = reason
        )
        userDao.updateUser(updatedUser)
        return Result.success(Unit)
    }

    fun observeNotificationsForUser(username: String): Flow<List<Notification>> {
        return notificationDao.getNotificationsForUser(username)
    }

    suspend fun getNotificationsForUserOneShot(username: String): List<Notification> {
        return notificationDao.getNotificationsForUserOneShot(username)
    }

    suspend fun addNotification(username: String, title: String, description: String, category: String = "INFO", link: String = "") {
        val notif = Notification(
            username = username,
            title = title,
            description = description,
            category = category,
            link = link,
            isRead = false,
            timestamp = System.currentTimeMillis()
        )
        notificationDao.insertNotification(notif)
    }

    suspend fun addGlobalNotification(title: String, description: String, link: String = "") {
        val allUsers = userDao.getAllUsersOneShot()
        allUsers.forEach { user ->
            addNotification(
                username = user.username,
                title = title,
                description = description,
                category = "GLOBAL",
                link = link
            )
        }
    }

    suspend fun markNotificationAsRead(id: Int) {
        notificationDao.markAsRead(id)
    }

    suspend fun markAllNotificationsAsRead(username: String) {
        notificationDao.markAllAsRead(username)
    }

    suspend fun deleteNotification(id: Int) {
        notificationDao.deleteNotification(id)
    }

    suspend fun clearNotifications(username: String) {
        notificationDao.clearNotificationsForUser(username)
    }

    // --- Support Messages Subsystem ---
    private val supportMsgDao = db.supportMessageDao()

    fun observeAllSupportMessages(): Flow<List<SupportMessage>> {
        return supportMsgDao.observeAllMessages()
    }

    fun observeSupportMessagesForUser(username: String): Flow<List<SupportMessage>> {
        return supportMsgDao.observeMessagesForUser(username)
    }

    suspend fun getAllSupportMessagesOneShot(): List<SupportMessage> {
        return supportMsgDao.getAllMessagesOneShot()
    }

    suspend fun getSupportMessagesForUserOneShot(username: String): List<SupportMessage> {
        return supportMsgDao.getMessagesForUserOneShot(username)
    }

    suspend fun addSupportMessage(username: String, sender: String, senderDisplayName: String, messageText: String, mediaUrl: String? = null) {
        val msg = SupportMessage(
            username = username,
            sender = sender,
            senderDisplayName = senderDisplayName,
            messageText = messageText,
            mediaUrl = mediaUrl,
            timestamp = System.currentTimeMillis(),
            isReadByAdmin = (sender == "ADMIN" || sender == "SYSTEM"),
            isReadByUser = (sender == "USER" || sender == "SYSTEM")
        )
        supportMsgDao.insertMessage(msg)
    }

    suspend fun markSupportMessagesAsReadByAdmin(username: String) {
        supportMsgDao.markAsReadByAdmin(username)
    }

    suspend fun markSupportMessagesAsReadByUser(username: String) {
        supportMsgDao.markAsReadByUser(username)
    }

    suspend fun getSupportMessageById(id: Int): SupportMessage? {
        return supportMsgDao.getMessageById(id)
    }

    suspend fun deleteSupportMessage(id: Int) {
        supportMsgDao.deleteMessage(id)
    }

    suspend fun clearSupportMessagesForUser(username: String) {
        supportMsgDao.clearMessagesForUser(username)
    }

    suspend fun getAllUsersOneShot(): List<User> = userDao.getAllUsersOneShot()

    suspend fun updateUserAutoWithdrawalDate(username: String, date: String) {
        val user = userDao.getUserOneShot(username) ?: return
        userDao.updateUser(user.copy(lastAutoWithdrawalDate = date))
    }

    // --- Automatic Withdrawal Subsystem ---
    suspend fun activateAutoWithdrawal(username: String, time: String, amount: Double, fee: Double, type: String): Result<Unit> {
        val user = userDao.getUserOneShot(username) ?: return Result.failure(Exception("User not found."))
        if (user.cashBalance < fee) {
            return Result.failure(Exception("Insufficient balance to activate automatic withdrawals. One-time fee is $${String.format("%.2f", fee)}."))
        }
        val newBalance = user.cashBalance - fee
        val updatedUser = user.copy(
            cashBalance = newBalance,
            isAutoWithdrawalActive = true,
            autoWithdrawalTime = time,
            autoWithdrawalAmount = amount,
            autoWithdrawalType = type
        )
        userDao.updateUser(updatedUser)

        // Insert Transaction record
        insertTransactionWithRef(
            InvestmentTransaction(
                username = username,
                type = "OTHER",
                totalAmount = fee,
                status = "APPROVED",
                planName = "Auto-Withdrawal Activation Fee",
                senderName = "SYSTEM",
                paymentTransactionId = "AUTO-SETUP-" + System.currentTimeMillis()
            )
        )

        // Add Notification
        notificationDao.insertNotification(
            Notification(
                username = username,
                title = "Auto-Withdrawal Activated",
                description = "You paid $${String.format("%.2f", fee)} to activate automatic daily withdrawals of $${String.format("%.2f", amount)} at $time.",
                category = "WITHDRAW"
            )
        )

        return Result.success(Unit)
    }

    suspend fun cancelAutoWithdrawal(username: String): Result<Unit> {
        val user = userDao.getUserOneShot(username) ?: return Result.failure(Exception("User not found."))
        val updatedUser = user.copy(
            isAutoWithdrawalActive = false
        )
        userDao.updateUser(updatedUser)

        // Add Notification
        notificationDao.insertNotification(
            Notification(
                username = username,
                title = "Auto-Withdrawal Cancelled",
                description = "Your automatic withdrawal schedule has been cancelled successfully. To reactivate, you will need to repay the activation fee.",
                category = "WITHDRAW"
            )
        )

        return Result.success(Unit)
    }

    suspend fun updateUserBalance(username: String, newBalance: Double) {
        val user = userDao.getUserOneShot(username) ?: return
        userDao.updateUser(user.copy(cashBalance = newBalance))
    }

    suspend fun insertTransaction(tx: InvestmentTransaction) {
        insertTransactionWithRef(tx)
    }

    fun observeReportsForUser(username: String): Flow<List<TransactionReport>> =
        reportDao.observeReportsForUser(username)

    fun observeAllReports(): Flow<List<TransactionReport>> =
        reportDao.observeAllReports()

    suspend fun getAllReportsOneShot(): List<TransactionReport> =
        reportDao.getAllReportsOneShot()

    suspend fun getReportsForUserOneShot(username: String): List<TransactionReport> {
        val canonicalUsername = findUserNormalized(username)?.username ?: username.trim().lowercase()
        return reportDao.getReportsForUserOneShot(canonicalUsername)
    }

    suspend fun submitTransactionReport(
        tx: InvestmentTransaction,
        reason: String
    ): Result<TransactionReport> = ledgerMutex.withLock {
        val cleanReason = reason.trim()
        if (cleanReason.isBlank()) {
            return@withLock Result.failure(Exception("Please provide a reason for reporting this transaction."))
        }
        val canonicalUsername = findUserNormalized(tx.username)?.username ?: tx.username.trim().lowercase()
        val refId = tx.resolvedReferenceId()

        val existingReport = reportDao.getReportByReferenceId(refId)
        if (existingReport != null) {
            return@withLock Result.failure(
                Exception("This transaction (Ref #$refId) is already logged under Reports (${DisputeStatus.fromCode(existingReport.disputeStatus).displayLabel}).")
            )
        }

        if (!TransactionReferenceUtils.isValidEightDigitReferenceId(tx.referenceId) && tx.id > 0) {
            transactionDao.updateTransaction(tx.copy(referenceId = refId))
        }

        val now = System.currentTimeMillis()
        val report = TransactionReport(
            reportId = "RPT_$refId",
            referenceId = refId,
            transactionId = tx.id,
            username = canonicalUsername,
            transactionType = tx.type,
            planName = tx.planName,
            totalAmount = tx.totalAmount,
            localCurrencyAmount = tx.localCurrencyAmount,
            conversionRate = tx.conversionRate,
            depositMethod = tx.depositMethod,
            transactionStatus = tx.status,
            transactionTimestamp = tx.timestamp,
            reason = cleanReason,
            disputeStatus = DisputeStatus.LOGGED.code,
            adminNote = "",
            reportedAt = now,
            updatedAt = now
        )
        reportDao.insertReport(report)
        addNotification(
            username = canonicalUsername,
            title = "Transaction Report Logged • Ref #$refId",
            description = "Your dispute for Ref #$refId has been logged and sent to the administrative team for review.",
            category = "SUPPORT"
        )
        Result.success(report)
    }

    suspend fun updateTransactionReportStatus(
        reportId: String,
        newStatus: DisputeStatus,
        adminNote: String? = null,
        notifyUser: Boolean = true
    ): Result<TransactionReport> = ledgerMutex.withLock {
        val existing = reportDao.getReportById(reportId)
            ?: return@withLock Result.failure(Exception("Transaction report not found."))
        val cleanNote = adminNote?.trim() ?: existing.adminNote
        val statusChanged = existing.disputeStatus != newStatus.code
        val noteChanged = cleanNote != existing.adminNote
        if (!statusChanged && !noteChanged) {
            return@withLock Result.success(existing)
        }

        val updated = existing.copy(
            disputeStatus = newStatus.code,
            adminNote = cleanNote,
            updatedAt = System.currentTimeMillis()
        )
        reportDao.insertReport(updated)

        if (notifyUser && statusChanged) {
            val (title, body) = when (newStatus) {
                DisputeStatus.LOGGED -> "Dispute Logged • Ref #${existing.referenceId}" to
                    "Your report for Ref #${existing.referenceId} is logged and awaiting review."
                DisputeStatus.UNDER_REVIEW -> "Dispute Under Review • Ref #${existing.referenceId}" to
                    "An administrator is currently reviewing your reported transaction (Ref #${existing.referenceId})."
                DisputeStatus.PROCESSED -> "Dispute Processed • Ref #${existing.referenceId}" to
                    buildString {
                        append("Your dispute for Ref #${existing.referenceId} has been processed.")
                        if (cleanNote.isNotBlank()) append(" Admin note: $cleanNote")
                    }
                DisputeStatus.DISPUTE_COMPLETED -> "Dispute Completed • Ref #${existing.referenceId}" to
                    buildString {
                        append("Your dispute for Ref #${existing.referenceId} is now completed.")
                        if (cleanNote.isNotBlank()) append(" Resolution: $cleanNote")
                    }
            }
            addNotification(
                username = existing.username,
                title = title,
                description = body,
                category = "SUPPORT"
            )
        }
        Result.success(updated)
    }

    suspend fun mergeRemoteReports(remoteReports: List<TransactionReport>) = ledgerMutex.withLock {
        if (remoteReports.isEmpty()) return@withLock
        for (remote in remoteReports) {
            val local = reportDao.getReportById(remote.reportId)
            if (local == null) {
                reportDao.insertReport(remote)
            } else {
                val remoteStep = DisputeStatus.fromCode(remote.disputeStatus).stepIndex
                val localStep = DisputeStatus.fromCode(local.disputeStatus).stepIndex
                if (remote.updatedAt > local.updatedAt || remoteStep > localStep) {
                    reportDao.insertReport(remote)
                }
            }
        }
    }

    private suspend fun autoAdvanceOpenReportForTransaction(
        tx: InvestmentTransaction,
        newTxStatus: String
    ) {
        val refId = tx.resolvedReferenceId()
        val openReport = reportDao.getReportByReferenceId(refId) ?: return
        val currentDispute = DisputeStatus.fromCode(openReport.disputeStatus)
        if (currentDispute == DisputeStatus.LOGGED || currentDispute == DisputeStatus.UNDER_REVIEW) {
            val autoNote = openReport.adminNote.ifBlank {
                "Underlying ${tx.type.lowercase()} transaction was ${newTxStatus.lowercase()} by administrator."
            }
            val updated = openReport.copy(
                transactionStatus = newTxStatus,
                disputeStatus = DisputeStatus.PROCESSED.code,
                adminNote = autoNote,
                updatedAt = System.currentTimeMillis()
            )
            reportDao.insertReport(updated)
            addNotification(
                username = openReport.username,
                title = "Dispute Processed • Ref #$refId",
                description = "Your reported transaction (Ref #$refId) was ${newTxStatus.lowercase()} by administrator.",
                category = "SUPPORT"
            )
        }
    }

    // ==========================================
    // Admin-Created Reward Missions & Submissions
    // ==========================================

    fun observeAllMissions(): Flow<List<RewardMission>> =
        rewardMissionDao.observeAllMissions()

    suspend fun getAllMissionsOneShot(): List<RewardMission> =
        rewardMissionDao.getAllMissionsOneShot()

    fun observeRewardSubmissionsForUser(username: String): Flow<List<RewardSubmission>> =
        rewardSubmissionDao.observeSubmissionsForUser(username.trim().lowercase(Locale.US))

    suspend fun getRewardSubmissionsForUserOneShot(username: String): List<RewardSubmission> {
        val canonicalUsername = findUserNormalized(username)?.username ?: username.trim().lowercase(Locale.US)
        return rewardSubmissionDao.getSubmissionsForUserOneShot(canonicalUsername)
    }

    fun observeAllRewardSubmissions(): Flow<List<RewardSubmission>> =
        rewardSubmissionDao.observeAllSubmissions()

    suspend fun getAllRewardSubmissionsOneShot(): List<RewardSubmission> =
        rewardSubmissionDao.getAllSubmissionsOneShot()

    suspend fun upsertMission(mission: RewardMission) = ledgerMutex.withLock {
        rewardMissionDao.insertMission(mission)
    }

    suspend fun deleteMission(missionId: String) = ledgerMutex.withLock {
        rewardMissionDao.deleteMissionById(missionId)
    }

    suspend fun replaceAllMissionsFromCloud(missions: List<RewardMission>) = ledgerMutex.withLock {
        db.withTransaction {
            rewardMissionDao.clearAllMissions()
            if (missions.isNotEmpty()) {
                rewardMissionDao.insertMissions(missions)
            }
        }
    }

    suspend fun mergeRemoteRewardSubmissions(remoteSubmissions: List<RewardSubmission>) = ledgerMutex.withLock {
        if (remoteSubmissions.isEmpty()) return@withLock
        for (remoteRaw in remoteSubmissions) {
            val remote = if (remoteRaw.screenshotsCleared) {
                remoteRaw.copy(screenshotsJson = "[]")
            } else {
                remoteRaw
            }
            val local = rewardSubmissionDao.getSubmissionById(remote.submissionId)
            if (local == null) {
                rewardSubmissionDao.insertSubmission(remote)
            } else if (remote.updatedAt > local.updatedAt ||
                (remote.attemptCount > local.attemptCount) ||
                (remote.screenshotsCleared && !local.screenshotsCleared) ||
                (remote.payoutCredited && !local.payoutCredited)
            ) {
                rewardSubmissionDao.insertSubmission(remote)
            }
        }
    }

    suspend fun submitMissionProof(
        username: String,
        mission: RewardMission,
        responseText: String,
        screenshotDataUrls: List<String>
    ): Result<RewardSubmission> = ledgerMutex.withLock {
        if (!mission.isActive) {
            return@withLock Result.failure(Exception("This mission is currently paused by the administrator."))
        }
        val cleanResponse = responseText.trim()
        if (cleanResponse.isBlank()) {
            return@withLock Result.failure(Exception("Please fill in the required field before submitting."))
        }
        val cleanedScreenshots = screenshotDataUrls
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .take(RewardMissionCodec.MAX_SCREENSHOTS)
        if (mission.screenshotsRequired && cleanedScreenshots.isEmpty()) {
            return@withLock Result.failure(Exception("Please upload at least 1 screenshot (max 2) for this mission."))
        }
        if (screenshotDataUrls.size > RewardMissionCodec.MAX_SCREENSHOTS) {
            return@withLock Result.failure(Exception("You can attach at most ${RewardMissionCodec.MAX_SCREENSHOTS} screenshots per task."))
        }

        val user = findUserNormalized(username)
            ?: return@withLock Result.failure(Exception("User account not found."))
        val canonicalUsername = user.username
        val submissionId = RewardMissionCodec.deterministicSubmissionId(mission.missionId, canonicalUsername)
        val existing = rewardSubmissionDao.getSubmissionById(submissionId)

        if (existing != null) {
            val existingStatus = MissionSubmissionStatus.fromCode(existing.status)
            if (existingStatus == MissionSubmissionStatus.APPROVED || existing.payoutCredited) {
                return@withLock Result.failure(Exception("You have already completed and been credited for this mission."))
            }
            if (existingStatus == MissionSubmissionStatus.SUBMITTED || existingStatus == MissionSubmissionStatus.PENDING) {
                return@withLock Result.failure(Exception("Your submission for this mission is already ${existingStatus.displayLabel.lowercase(Locale.US)}."))
            }
            if (existingStatus == MissionSubmissionStatus.REJECTED && existing.isResubmitRestricted) {
                return@withLock Result.failure(Exception("Resubmission for this mission has been restricted by the administrator."))
            }
        }

        val now = System.currentTimeMillis()
        val submission = RewardSubmission(
            submissionId = submissionId,
            missionId = mission.missionId,
            missionTitle = mission.title,
            username = canonicalUsername,
            rewardAmount = mission.rewardAmount,
            inputPromptSnapshot = mission.inputPrompt,
            userResponseText = cleanResponse,
            screenshotsJson = RewardMissionCodec.encodeScreenshots(cleanedScreenshots),
            screenshotsCountAtSubmit = cleanedScreenshots.size,
            screenshotsCleared = false,
            status = MissionSubmissionStatus.SUBMITTED.code,
            adminNote = "",
            isResubmitRestricted = false,
            payoutCredited = false,
            attemptCount = (existing?.attemptCount ?: 0) + 1,
            submittedAt = now,
            updatedAt = now
        )

        rewardSubmissionDao.insertSubmission(submission)
        addNotification(
            username = canonicalUsername,
            title = "Mission Submitted • ${mission.title}",
            description = "Your submission for \"${mission.title}\" was received and is awaiting admin review.",
            category = "SYSTEM"
        )
        Result.success(submission)
    }

    suspend fun markMissionSubmissionPendingOnAdminOpen(
        submissionId: String
    ): Result<RewardSubmission?> = ledgerMutex.withLock {
        db.withTransaction {
            val existing = rewardSubmissionDao.getSubmissionById(submissionId)
                ?: return@withTransaction Result.success(null)
            if (MissionSubmissionStatus.fromCode(existing.status) != MissionSubmissionStatus.SUBMITTED) {
                return@withTransaction Result.success(null)
            }
            val updated = existing.copy(
                status = MissionSubmissionStatus.PENDING.code,
                updatedAt = System.currentTimeMillis()
            )
            rewardSubmissionDao.insertSubmission(updated)
            addNotification(
                username = existing.username,
                title = "Mission Pending Review • ${existing.missionTitle}",
                description = "An administrator opened your submission for \"${existing.missionTitle}\" and placed it on pending review.",
                category = "SYSTEM"
            )
            Result.success(updated)
        }
    }

    suspend fun leaveMissionSubmissionPending(
        submissionId: String,
        adminNote: String = ""
    ): Result<RewardSubmission> = ledgerMutex.withLock {
        db.withTransaction {
            val existing = rewardSubmissionDao.getSubmissionById(submissionId)
                ?: return@withTransaction Result.failure(Exception("Mission submission not found."))
            if (MissionSubmissionStatus.fromCode(existing.status) == MissionSubmissionStatus.APPROVED || existing.payoutCredited) {
                return@withTransaction Result.failure(Exception("This submission has already been approved and credited."))
            }
            val cleanNote = adminNote.trim()
            val updated = existing.copy(
                status = MissionSubmissionStatus.PENDING.code,
                adminNote = cleanNote,
                updatedAt = System.currentTimeMillis()
            )
            rewardSubmissionDao.insertSubmission(updated)
            if (MissionSubmissionStatus.fromCode(existing.status) != MissionSubmissionStatus.PENDING ||
                cleanNote != existing.adminNote.trim()
            ) {
                addNotification(
                    username = existing.username,
                    title = "Mission Pending Review • ${existing.missionTitle}",
                    description = buildString {
                        append("Your submission for \"${existing.missionTitle}\" is currently on pending review.")
                        if (cleanNote.isNotBlank()) append(" Note: $cleanNote")
                    },
                    category = "SYSTEM"
                )
            }
            Result.success(updated)
        }
    }

    suspend fun approveMissionSubmission(
        submissionId: String,
        adminNote: String = ""
    ): Result<RewardSubmission> = ledgerMutex.withLock {
        db.withTransaction {
            val existing = rewardSubmissionDao.getSubmissionById(submissionId)
                ?: return@withTransaction Result.failure(Exception("Mission submission not found."))
            if (MissionSubmissionStatus.fromCode(existing.status) == MissionSubmissionStatus.APPROVED || existing.payoutCredited) {
                return@withTransaction Result.failure(Exception("This submission has already been approved and credited."))
            }
            val user = findUserNormalized(existing.username)
                ?: return@withTransaction Result.failure(Exception("User @${existing.username} not found."))
            val reward = existing.rewardAmount.coerceAtLeast(0.0)
            val newBalance = user.cashBalance + reward
            val cleanNote = adminNote.trim()

            userDao.updateUser(user.copy(cashBalance = newBalance))
            insertTransactionWithRef(
                InvestmentTransaction(
                    username = user.username,
                    planId = existing.missionId,
                    planName = "Mission Reward: ${existing.missionTitle}",
                    type = "TASK_REWARD",
                    totalAmount = reward,
                    status = "APPROVED"
                )
            )
            logCurrentPortfolioHistory(user.username, newBalance)

            val updated = existing.copy(
                status = MissionSubmissionStatus.APPROVED.code,
                adminNote = cleanNote,
                payoutCredited = true,
                isResubmitRestricted = false,
                screenshotsJson = "[]",
                screenshotsCleared = true,
                updatedAt = System.currentTimeMillis()
            )
            rewardSubmissionDao.insertSubmission(updated)

            val amtStr = String.format(Locale.US, "%,.2f", reward)
            addNotification(
                username = user.username,
                title = "Mission Approved & Credited • ${existing.missionTitle}",
                description = buildString {
                    append("Your submission for \"${existing.missionTitle}\" was approved and $$amtStr has been credited to your Main Cash Balance.")
                    if (cleanNote.isNotBlank()) append(" Note: $cleanNote")
                },
                category = "SYSTEM"
            )
            Result.success(updated)
        }
    }

    suspend fun rejectMissionSubmission(
        submissionId: String,
        adminNote: String = "",
        restrictResubmit: Boolean = false
    ): Result<RewardSubmission> = ledgerMutex.withLock {
        db.withTransaction {
            val existing = rewardSubmissionDao.getSubmissionById(submissionId)
                ?: return@withTransaction Result.failure(Exception("Mission submission not found."))
            if (MissionSubmissionStatus.fromCode(existing.status) == MissionSubmissionStatus.APPROVED || existing.payoutCredited) {
                return@withTransaction Result.failure(Exception("Approved submissions cannot be rejected after payout credit."))
            }
            val cleanNote = adminNote.trim()
            val updated = existing.copy(
                status = MissionSubmissionStatus.REJECTED.code,
                adminNote = cleanNote,
                isResubmitRestricted = restrictResubmit,
                screenshotsJson = "[]",
                screenshotsCleared = true,
                updatedAt = System.currentTimeMillis()
            )
            rewardSubmissionDao.insertSubmission(updated)

            addNotification(
                username = existing.username,
                title = "Mission Submission Rejected • ${existing.missionTitle}",
                description = buildString {
                    append("Your submission for \"${existing.missionTitle}\" was rejected.")
                    if (cleanNote.isNotBlank()) append(" Reason: $cleanNote.")
                    if (restrictResubmit) {
                        append(" Resubmission for this task has been restricted by the administrator.")
                    } else {
                        append(" You can update your proof and resubmit in Rewards Mission.")
                    }
                },
                category = "SYSTEM"
            )
            Result.success(updated)
        }
    }
}

internal data class ReconciledGatewayBackup(
    val userToSave: User,
    val mergedTransactions: List<InvestmentTransaction>,
    val newlyCreditedFromCloudAmounts: List<Double>
)

internal object GatewayBackupReconciler {
    private fun txMatches(a: InvestmentTransaction, b: InvestmentTransaction): Boolean {
        val aId = a.paymentTransactionId?.takeIf { it.isNotBlank() }
        val bId = b.paymentTransactionId?.takeIf { it.isNotBlank() }
        if (aId != null && bId != null && aId == bId) return true
        return a.type == b.type && a.timestamp == b.timestamp && a.totalAmount == b.totalAmount
    }

    private fun mergeGatewayMetadata(
        primary: InvestmentTransaction,
        secondary: InvestmentTransaction
    ): InvestmentTransaction {
        val explicitBank = primary.senderBankName?.takeIf { it.isNotBlank() && !it.endsWith("(Profile)") }
            ?: secondary.senderBankName?.takeIf { it.isNotBlank() && !it.endsWith("(Profile)") }
            ?: primary.senderBankName?.takeIf { it.isNotBlank() }
            ?: secondary.senderBankName?.takeIf { it.isNotBlank() }
        val resolvedPlanName = when {
            primary.planName.contains("Proof:") -> primary.planName
            secondary.planName.contains("Proof:") -> secondary.planName
            else -> primary.planName
        }
        return primary.copy(
            senderName = primary.senderName?.takeIf { it.isNotBlank() } ?: secondary.senderName?.takeIf { it.isNotBlank() },
            senderAccountNumber = primary.senderAccountNumber?.takeIf { it.isNotBlank() } ?: secondary.senderAccountNumber?.takeIf { it.isNotBlank() },
            senderBankName = explicitBank,
            adminAccountNumber = primary.adminAccountNumber?.takeIf { it.isNotBlank() } ?: secondary.adminAccountNumber?.takeIf { it.isNotBlank() },
            planName = resolvedPlanName
        )
    }

    fun reconcile(
        targetUsername: String,
        backup: UserBackup,
        existingUser: User?,
        existingTxs: List<InvestmentTransaction>
    ): ReconciledGatewayBackup {
        var balanceAdjustment = 0.0
        val newlyCreditedFromCloud = mutableListOf<Double>()
        val mergedTransactions = backup.transactions.map { tx ->
            tx.copy(username = targetUsername)
        }.toMutableList()

        for (localTx in existingTxs) {
            if (localTx.type == "WITHDRAWAL") {
                val backupIndex = mergedTransactions.indexOfFirst { txMatches(it, localTx) }
                if (localTx.status == Phase1LedgerRules.STATUS_CANCELLED) {
                    if (backupIndex < 0) {
                        mergedTransactions.add(localTx.copy(username = targetUsername))
                    } else if (mergedTransactions[backupIndex].status == Phase1LedgerRules.STATUS_PENDING) {
                        mergedTransactions[backupIndex] = localTx.copy(username = targetUsername)
                        balanceAdjustment += kotlin.math.abs(localTx.totalAmount)
                    }
                    continue
                }
                if (!localTx.paymentTransactionId.isNullOrBlank()) {
                    if (backupIndex < 0) {
                        mergedTransactions.add(localTx.copy(username = targetUsername))
                    } else {
                        val backupTx = mergedTransactions[backupIndex]
                        if (localTx.status != "PENDING" && backupTx.status == "PENDING") {
                            mergedTransactions[backupIndex] = localTx.copy(username = targetUsername)
                        } else if (localTx.planId == "GATEWAY_PROCESSING" && backupTx.planId == "GATEWAY_PENDING_REVIEW") {
                            mergedTransactions[backupIndex] = backupTx.copy(planId = "GATEWAY_PROCESSING")
                        }
                    }
                }
                continue
            }
            if (localTx.type == "DEPOSIT" && localTx.depositMethod.equals(Phase1LedgerRules.SYNCRON_DEPOSIT_METHOD, ignoreCase = true)) {
                val backupIndex = mergedTransactions.indexOfFirst { txMatches(it, localTx) }
                if (backupIndex < 0) {
                    mergedTransactions.add(localTx.copy(username = targetUsername))
                } else {
                    val backupTx = mergedTransactions[backupIndex]
                    when {
                        backupTx.status == Phase1LedgerRules.STATUS_APPROVED -> {
                            mergedTransactions[backupIndex] = mergeGatewayMetadata(backupTx, localTx)
                        }
                        localTx.status == Phase1LedgerRules.STATUS_APPROVED -> {
                            mergedTransactions[backupIndex] = mergeGatewayMetadata(localTx.copy(username = targetUsername), backupTx)
                        }
                        (localTx.status == Phase1LedgerRules.STATUS_EXPIRED || localTx.status == Phase1LedgerRules.STATUS_CANCELLED) &&
                            backupTx.status == Phase1LedgerRules.STATUS_PENDING -> {
                            mergedTransactions[backupIndex] = localTx.copy(username = targetUsername)
                        }
                        else -> {
                            mergedTransactions[backupIndex] = mergeGatewayMetadata(backupTx, localTx)
                        }
                    }
                }
                continue
            }
            if (localTx.type == "DEPOSIT" && localTx.status == Phase1LedgerRules.STATUS_CANCELLED) {
                val backupIndex = mergedTransactions.indexOfFirst { txMatches(it, localTx) }
                if (backupIndex < 0) {
                    mergedTransactions.add(localTx.copy(username = targetUsername))
                } else if (mergedTransactions[backupIndex].status == Phase1LedgerRules.STATUS_PENDING) {
                    mergedTransactions[backupIndex] = localTx.copy(username = targetUsername)
                }
                continue
            }
            if (localTx.type != "DEPOSIT" || localTx.depositMethod != "LOCAL_DEPOSIT_2") continue
            val backupIndex = mergedTransactions.indexOfFirst { txMatches(it, localTx) }

            if (localTx.status == "APPROVED" && localTx.planId == InvestmentRepository.GATEWAY_CREDITED_MARKER) {
                val backupTx = if (backupIndex >= 0) mergedTransactions[backupIndex] else null
                val backupAlreadyCredited = backupTx != null &&
                    backupTx.status == "APPROVED" &&
                    backupTx.planId == InvestmentRepository.GATEWAY_CREDITED_MARKER
                if (!backupAlreadyCredited) {
                    balanceAdjustment += localTx.totalAmount
                    if (backupIndex >= 0 && backupTx != null) {
                        mergedTransactions[backupIndex] = mergeGatewayMetadata(localTx.copy(username = targetUsername), backupTx)
                    } else {
                        mergedTransactions.add(localTx.copy(username = targetUsername))
                    }
                } else {
                    mergedTransactions[backupIndex] = mergeGatewayMetadata(backupTx, localTx)
                }
            } else if (localTx.status == "PENDING") {
                if (backupIndex < 0) {
                    mergedTransactions.add(localTx.copy(username = targetUsername))
                } else {
                    val backupTx = mergedTransactions[backupIndex]
                    if (backupTx.status == "APPROVED" && backupTx.planId != InvestmentRepository.GATEWAY_CREDITED_MARKER) {
                        balanceAdjustment += backupTx.totalAmount
                        mergedTransactions[backupIndex] = mergeGatewayMetadata(
                            backupTx.copy(planId = InvestmentRepository.GATEWAY_CREDITED_MARKER),
                            localTx
                        )
                        newlyCreditedFromCloud.add(backupTx.totalAmount)
                    } else {
                        mergedTransactions[backupIndex] = mergeGatewayMetadata(backupTx, localTx)
                    }
                }
            } else if (localTx.status == "REJECTED") {
                if (backupIndex < 0) {
                    mergedTransactions.add(localTx.copy(username = targetUsername))
                } else {
                    mergedTransactions[backupIndex] = mergeGatewayMetadata(mergedTransactions[backupIndex], localTx)
                }
            }
        }

        var userToSave = if (existingUser != null && existingUser.passwordHash.isNotBlank() && (
                backup.user.passwordHash.isBlank() ||
                    (PasswordHasher.isHashed(existingUser.passwordHash) && !PasswordHasher.isHashed(backup.user.passwordHash))
                )
        ) {
            backup.user.copy(username = targetUsername, passwordHash = existingUser.passwordHash)
        } else {
            backup.user.copy(username = targetUsername)
        }
        // Preserve local Daily Arrival Bonus claims that have not yet propagated to the downloaded cloud backup
        val cloudLastArrival = userToSave.lastArrivalClaimTime
        for (localTx in existingTxs) {
            if (localTx.type == "TASK_REWARD" && localTx.planId.startsWith("ARRIVAL_DAY_")) {
                val backupHasClaim = mergedTransactions.any {
                    it.type == "TASK_REWARD" &&
                        it.planId.startsWith("ARRIVAL_DAY_") &&
                        kotlin.math.abs(it.timestamp - localTx.timestamp) < 60_000L
                }
                if (!backupHasClaim) {
                    mergedTransactions.add(localTx.copy(username = targetUsername))
                    if (localTx.timestamp > cloudLastArrival) {
                        balanceAdjustment += localTx.totalAmount
                    }
                }
            }
        }

        if (balanceAdjustment != 0.0) {
            userToSave = userToSave.copy(cashBalance = userToSave.cashBalance + balanceAdjustment)
        }
        if (existingUser != null && existingUser.lastArrivalClaimTime > userToSave.lastArrivalClaimTime) {
            userToSave = userToSave.copy(
                lastArrivalClaimTime = existingUser.lastArrivalClaimTime,
                arrivalStreak = maxOf(existingUser.arrivalStreak, userToSave.arrivalStreak)
            )
        }
        val resolvedBankBoundAt = when {
            existingUser != null && existingUser.bankBoundAt > 0L && userToSave.bankBoundAt > 0L ->
                minOf(existingUser.bankBoundAt, userToSave.bankBoundAt)
            existingUser != null && existingUser.bankBoundAt > 0L -> existingUser.bankBoundAt
            else -> userToSave.bankBoundAt
        }
        if (resolvedBankBoundAt != userToSave.bankBoundAt) {
            userToSave = userToSave.copy(bankBoundAt = resolvedBankBoundAt)
        }

        return ReconciledGatewayBackup(
            userToSave = userToSave,
            mergedTransactions = mergedTransactions,
            newlyCreditedFromCloudAmounts = newlyCreditedFromCloud
        )
    }
}
