package com.example.data

import android.content.Context
import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow
import com.squareup.moshi.JsonClass

// ==========================================
// 1. Entities
// ==========================================

@JsonClass(generateAdapter = true)
@Entity(tableName = "users")
data class User(
    @PrimaryKey val username: String,
    val passwordHash: String,
    val fullName: String,
    val email: String = "",
    val cashBalance: Double = 500.00, // Starts with a realistic $500 balance for investment games
    val boundBankName: String? = null,
    val boundBankAccount: String? = null,
    val boundCryptoAddress: String? = null,
    val referralCode: String = "",
    val referredBy: String? = null,
    val referredCount: Int = 0,
    val lastSpinTime: Long = 0L,
    val age: Int = 0,
    val lastArrivalClaimTime: Long = 0L,
    val arrivalStreak: Int = 0,
    val isWithdrawalLocked: Boolean = false,
    val withdrawalLockReason: String = "",
    val isAutoWithdrawalActive: Boolean = false,
    val autoWithdrawalTime: String = "",
    val autoWithdrawalAmount: Double = 0.0,
    val autoWithdrawalType: String = "BANK",
    val lastAutoWithdrawalDate: String = "",
    val chronoTickets: Int = 0,
    val isWithdrawalActivated: Boolean = false,
    val boundTelegramId: String = "",
    val ipAddress: String = "",
    val lastLoginTime: Long = 0L,
    val isDeactivated: Boolean = false,
    val deactivationReason: String = "",
    val withdrawalPin: String = "",
    val referralBalance: Double = 0.0,
    val referralRewardStatus: String = "UNVERIFIED",
    val bankBoundAt: Long = 0L,
    val faceSignature: String = "",
    val faceEnrolledAt: Long = 0L
)

@JsonClass(generateAdapter = true)
@Entity(tableName = "investment_plans")
data class InvestmentPlan(
    @PrimaryKey val id: String,
    val name: String,
    val amount: Double,         // Cost of the plan
    val dailyPercentage: Double, // ROI percentage per day
    val durationDays: Int,       // Duration of the plan
    val description: String,
    val isAdminCreated: Boolean = true
)

@JsonClass(generateAdapter = true)
@Entity(tableName = "user_investments")
data class UserInvestment(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val username: String,
    val planId: String,
    val planName: String,
    val amount: Double,
    val dailyPercentage: Double,
    val durationDays: Int,
    val purchaseTimestamp: Long = System.currentTimeMillis(),
    val lastCollectedTimestamp: Long = System.currentTimeMillis(),
    val daysElapsed: Int = 0,
    val totalClaimed: Double = 0.0,
    val lastDistributedDate: String = ""
)

@JsonClass(generateAdapter = true)
@Entity(tableName = "portfolio_history")
data class PortfolioHistory(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val username: String,
    val timestamp: Long,
    val netWorth: Double // cash + current assets valuation
)

@JsonClass(generateAdapter = true)
@Entity(tableName = "investment_transactions")
data class InvestmentTransaction(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val username: String,
    val planId: String = "",
    val planName: String = "",
    val type: String, // "BUY", "DEPOSIT", "WITHDRAWAL", "TASK_REWARD", "SPIN_WIN", "REFERRAL_BONUS", "ROI_CLAIM"
    val shares: Double = 1.0,
    val pricePerShare: Double = 0.0,
    val totalAmount: Double,
    val timestamp: Long = System.currentTimeMillis(),
    val status: String = "APPROVED", // "PENDING", "APPROVED", "REJECTED"
    val senderName: String? = null,
    val senderAccountNumber: String? = null,
    val senderBankName: String? = null,
    val paymentTransactionId: String? = null,
    val conversionRate: Double? = null,
    val localCurrencyAmount: Double? = null,
    val depositMethod: String? = null, // "BANK" or "CRYPTO"
    val adminAccountNumber: String? = null,
    val isAuto: Boolean = false,
    val referenceId: String = ""
)

@JsonClass(generateAdapter = true)
@Entity(tableName = "transaction_reports")
data class TransactionReport(
    @PrimaryKey val reportId: String,
    val referenceId: String,
    val transactionId: Int = 0,
    val username: String,
    val transactionType: String,
    val planName: String = "",
    val totalAmount: Double,
    val localCurrencyAmount: Double? = null,
    val conversionRate: Double? = null,
    val depositMethod: String? = null,
    val transactionStatus: String = "APPROVED",
    val transactionTimestamp: Long = System.currentTimeMillis(),
    val reason: String,
    val disputeStatus: String = "LOGGED", // "LOGGED", "UNDER_REVIEW", "PROCESSED", "DISPUTE_COMPLETED"
    val adminNote: String = "",
    val reportedAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@JsonClass(generateAdapter = true)
@Entity(tableName = "notifications")
data class Notification(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val username: String, // username or "global"
    val title: String,
    val description: String,
    val link: String = "",
    val timestamp: Long = System.currentTimeMillis(),
    val isRead: Boolean = false,
    val category: String = "INFO" // "DEPOSIT", "WITHDRAWAL", "SUPPORT", "SYSTEM"
)

@JsonClass(generateAdapter = true)
@Entity(tableName = "support_messages")
data class SupportMessage(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val username: String,             // User folder username
    val sender: String,               // "USER" or "ADMIN" or "SYSTEM"
    val senderDisplayName: String,    // e.g., user full name or "Customer Support"
    val messageText: String,
    val mediaUrl: String? = null,     // Base64, local drawable name, or external web link (PNG, JPG, GIF)
    val timestamp: Long = System.currentTimeMillis(),
    val isReadByAdmin: Boolean = false,
    val isReadByUser: Boolean = false
)

@JsonClass(generateAdapter = true)
data class DeletedAccountArchive(
    val username: String,
    val email: String = "",
    val fullName: String = "",
    val deletionTimestamp: Long = System.currentTimeMillis(),
    val deletionReason: String = "User requested decommission via verified withdrawal PIN",
    val backupJson: String = "",
    val cashBalance: Double = 0.0,
    val referralBalance: Double = 0.0,
    val chronoTickets: Int = 0,
    val boundBankName: String? = null,
    val boundBankAccount: String? = null,
    val boundCryptoAddress: String? = null,
    val investmentsCount: Int = 0,
    val transactionsCount: Int = 0,
    val ipAddress: String = ""
)

@JsonClass(generateAdapter = true)
@Entity(tableName = "reward_missions")
data class RewardMission(
    @PrimaryKey val missionId: String,
    val title: String,
    val description: String,
    val inputPrompt: String,
    val screenshotsRequired: Boolean = false,
    val rewardAmount: Double,
    val isActive: Boolean = true,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@JsonClass(generateAdapter = true)
@Entity(tableName = "reward_submissions")
data class RewardSubmission(
    @PrimaryKey val submissionId: String,
    val missionId: String,
    val missionTitle: String,
    val username: String,
    val rewardAmount: Double,
    val inputPromptSnapshot: String,
    val userResponseText: String,
    val screenshotsJson: String = "[]",
    val screenshotsCountAtSubmit: Int = 0,
    val screenshotsCleared: Boolean = false,
    val status: String = "SUBMITTED", // "SUBMITTED", "PENDING", "APPROVED", "REJECTED"
    val adminNote: String = "",
    val isResubmitRestricted: Boolean = false,
    val payoutCredited: Boolean = false,
    val attemptCount: Int = 1,
    val submittedAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

// ==========================================
// 2. DAOs
// ==========================================

@Dao
interface UserDao {
    @Query("SELECT * FROM users WHERE username = :username LIMIT 1")
    fun getUser(username: String): Flow<User?>

    @Query("SELECT * FROM users WHERE username = :username LIMIT 1")
    suspend fun getUserOneShot(username: String): User?

    @Query("SELECT * FROM users WHERE email = :email LIMIT 1")
    suspend fun getUserByEmailOneShot(email: String): User?

    @Query("SELECT * FROM users WHERE referralCode = :referralCode LIMIT 1")
    suspend fun getUserByReferralCode(referralCode: String): User?

    @Query("SELECT * FROM users")
    fun getAllUsers(): Flow<List<User>>

    @Query("SELECT * FROM users")
    suspend fun getAllUsersOneShot(): List<User>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertUser(user: User)

    @Update
    suspend fun updateUser(user: User)

    @Delete
    suspend fun deleteUser(user: User)

    @Query("SELECT * FROM users WHERE ipAddress = :ipAddress")
    suspend fun getUsersByIp(ipAddress: String): List<User>

    @Query("UPDATE users SET isDeactivated = :isDeactivated, deactivationReason = :reason WHERE username = :username")
    suspend fun setUserDeactivated(username: String, isDeactivated: Boolean, reason: String)

    @Query("UPDATE users SET ipAddress = :ipAddress, lastLoginTime = :loginTime WHERE username = :username")
    suspend fun updateUserIpAndLogin(username: String, ipAddress: String, loginTime: Long)

    @Query("UPDATE users SET passwordHash = :newPasswordHash WHERE username = :username")
    suspend fun updateUserPassword(username: String, newPasswordHash: String)

    @Query("UPDATE users SET withdrawalPin = :withdrawalPin WHERE username = :username")
    suspend fun updateUserWithdrawalPin(username: String, withdrawalPin: String)

    @Query("UPDATE users SET faceSignature = :faceSignature, faceEnrolledAt = :faceEnrolledAt WHERE username = :username")
    suspend fun updateUserFaceProfile(username: String, faceSignature: String, faceEnrolledAt: Long)
}

@Dao
interface InvestmentPlanDao {
    @Query("SELECT * FROM investment_plans")
    fun getAllPlans(): Flow<List<InvestmentPlan>>

    @Query("SELECT * FROM investment_plans")
    suspend fun getAllPlansOneShot(): List<InvestmentPlan>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlan(plan: InvestmentPlan)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlans(plans: List<InvestmentPlan>)

    @Delete
    suspend fun deletePlan(plan: InvestmentPlan)

    @Update
    suspend fun updatePlan(plan: InvestmentPlan)
}

@Dao
interface UserInvestmentDao {
    @Query("SELECT * FROM user_investments WHERE username = :username")
    fun getInvestmentsForUser(username: String): Flow<List<UserInvestment>>

    @Query("SELECT * FROM user_investments WHERE username = :username")
    suspend fun getInvestmentsForUserOneShot(username: String): List<UserInvestment>

    @Query("SELECT * FROM user_investments")
    fun observeAllHoldings(): Flow<List<UserInvestment>>

    @Query("SELECT * FROM user_investments")
    suspend fun getAllHoldingsOneShot(): List<UserInvestment>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertInvestment(investment: UserInvestment)

    @Update
    suspend fun updateInvestment(investment: UserInvestment)

    @Delete
    suspend fun deleteInvestment(investment: UserInvestment)

    @Query("DELETE FROM user_investments WHERE username = :username")
    suspend fun clearInvestmentsForUser(username: String)
}

@Dao
interface PortfolioHistoryDao {
    @Query("SELECT * FROM portfolio_history WHERE username = :username ORDER BY timestamp ASC")
    fun getHistoryForUser(username: String): Flow<List<PortfolioHistory>>

    @Query("SELECT * FROM portfolio_history WHERE username = :username ORDER BY timestamp ASC")
    suspend fun getHistoryForUserOneShot(username: String): List<PortfolioHistory>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertHistory(history: PortfolioHistory)

    @Query("DELETE FROM portfolio_history WHERE username = :username")
    suspend fun clearHistoryForUser(username: String)
}

@Dao
interface TransactionDao {
    @Query("SELECT * FROM investment_transactions WHERE username = :username ORDER BY timestamp DESC")
    fun getTransactionsForUser(username: String): Flow<List<InvestmentTransaction>>

    @Query("SELECT * FROM investment_transactions WHERE username = :username ORDER BY timestamp DESC")
    suspend fun getTransactionsForUserOneShot(username: String): List<InvestmentTransaction>

    @Query("SELECT * FROM investment_transactions ORDER BY timestamp DESC")
    fun getAllTransactions(): Flow<List<InvestmentTransaction>>

    @Query("SELECT * FROM investment_transactions ORDER BY timestamp DESC")
    suspend fun getAllTransactionsOneShot(): List<InvestmentTransaction>

    @Query("SELECT * FROM investment_transactions WHERE referenceId = :referenceId LIMIT 1")
    suspend fun getTransactionByReferenceId(referenceId: String): InvestmentTransaction?

    @Query("SELECT * FROM investment_transactions WHERE referenceId = '' OR LENGTH(referenceId) != 8")
    suspend fun getTransactionsNeedingReferenceBackfill(): List<InvestmentTransaction>

    @Query("SELECT * FROM investment_transactions WHERE status = 'PENDING' ORDER BY timestamp DESC")
    fun getAllPendingTransactions(): Flow<List<InvestmentTransaction>>

    @Query("SELECT * FROM investment_transactions WHERE id = :id LIMIT 1")
    suspend fun getTransactionById(id: Int): InvestmentTransaction?

    @Update
    suspend fun updateTransaction(transaction: InvestmentTransaction)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTransaction(transaction: InvestmentTransaction)

    @Query("DELETE FROM investment_transactions WHERE username = :username")
    suspend fun clearTransactionsForUser(username: String)
}

@Dao
interface TransactionReportDao {
    @Query("SELECT * FROM transaction_reports WHERE username = :username ORDER BY updatedAt DESC")
    fun observeReportsForUser(username: String): Flow<List<TransactionReport>>

    @Query("SELECT * FROM transaction_reports WHERE username = :username ORDER BY updatedAt DESC")
    suspend fun getReportsForUserOneShot(username: String): List<TransactionReport>

    @Query("SELECT * FROM transaction_reports ORDER BY updatedAt DESC")
    fun observeAllReports(): Flow<List<TransactionReport>>

    @Query("SELECT * FROM transaction_reports ORDER BY updatedAt DESC")
    suspend fun getAllReportsOneShot(): List<TransactionReport>

    @Query("SELECT * FROM transaction_reports WHERE referenceId = :referenceId LIMIT 1")
    suspend fun getReportByReferenceId(referenceId: String): TransactionReport?

    @Query("SELECT * FROM transaction_reports WHERE reportId = :reportId LIMIT 1")
    suspend fun getReportById(reportId: String): TransactionReport?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertReport(report: TransactionReport)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertReports(reports: List<TransactionReport>)
}

@Dao
interface NotificationDao {
    @Query("SELECT * FROM notifications WHERE username = :username OR username = 'global' ORDER BY timestamp DESC")
    fun getNotificationsForUser(username: String): Flow<List<Notification>>

    @Query("SELECT * FROM notifications WHERE username = :username OR username = 'global' ORDER BY timestamp DESC")
    suspend fun getNotificationsForUserOneShot(username: String): List<Notification>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertNotification(notification: Notification)

    @Query("UPDATE notifications SET isRead = 1 WHERE id = :id")
    suspend fun markAsRead(id: Int)

    @Query("UPDATE notifications SET isRead = 1 WHERE username = :username OR username = 'global'")
    suspend fun markAllAsRead(username: String)

    @Query("DELETE FROM notifications WHERE id = :id")
    suspend fun deleteNotification(id: Int)

    @Query("DELETE FROM notifications WHERE username = :username")
    suspend fun clearNotificationsForUser(username: String)
}

@Dao
interface SupportMessageDao {
    @Query("SELECT * FROM support_messages ORDER BY timestamp ASC")
    fun observeAllMessages(): Flow<List<SupportMessage>>

    @Query("SELECT * FROM support_messages WHERE username = :username ORDER BY timestamp ASC")
    fun observeMessagesForUser(username: String): Flow<List<SupportMessage>>

    @Query("SELECT * FROM support_messages ORDER BY timestamp ASC")
    suspend fun getAllMessagesOneShot(): List<SupportMessage>

    @Query("SELECT * FROM support_messages WHERE username = :username ORDER BY timestamp ASC")
    suspend fun getMessagesForUserOneShot(username: String): List<SupportMessage>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessage(message: SupportMessage)

    @Query("UPDATE support_messages SET isReadByAdmin = 1 WHERE username = :username")
    suspend fun markAsReadByAdmin(username: String)

    @Query("UPDATE support_messages SET isReadByUser = 1 WHERE username = :username")
    suspend fun markAsReadByUser(username: String)

    @Query("DELETE FROM support_messages WHERE id = :id")
    suspend fun deleteMessage(id: Int)

    @Query("SELECT * FROM support_messages WHERE id = :id LIMIT 1")
    suspend fun getMessageById(id: Int): SupportMessage?

    @Query("DELETE FROM support_messages WHERE username = :username")
    suspend fun clearMessagesForUser(username: String)
}

@Dao
interface RewardMissionDao {
    @Query("SELECT * FROM reward_missions ORDER BY createdAt DESC")
    fun observeAllMissions(): Flow<List<RewardMission>>

    @Query("SELECT * FROM reward_missions ORDER BY createdAt DESC")
    suspend fun getAllMissionsOneShot(): List<RewardMission>

    @Query("SELECT * FROM reward_missions WHERE missionId = :missionId LIMIT 1")
    suspend fun getMissionById(missionId: String): RewardMission?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMission(mission: RewardMission)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMissions(missions: List<RewardMission>)

    @Query("DELETE FROM reward_missions WHERE missionId = :missionId")
    suspend fun deleteMissionById(missionId: String)

    @Query("DELETE FROM reward_missions")
    suspend fun clearAllMissions()
}

@Dao
interface RewardSubmissionDao {
    @Query("SELECT * FROM reward_submissions WHERE username = :username ORDER BY updatedAt DESC")
    fun observeSubmissionsForUser(username: String): Flow<List<RewardSubmission>>

    @Query("SELECT * FROM reward_submissions WHERE username = :username ORDER BY updatedAt DESC")
    suspend fun getSubmissionsForUserOneShot(username: String): List<RewardSubmission>

    @Query("SELECT * FROM reward_submissions ORDER BY updatedAt DESC")
    fun observeAllSubmissions(): Flow<List<RewardSubmission>>

    @Query("SELECT * FROM reward_submissions ORDER BY updatedAt DESC")
    suspend fun getAllSubmissionsOneShot(): List<RewardSubmission>

    @Query("SELECT * FROM reward_submissions WHERE submissionId = :submissionId LIMIT 1")
    suspend fun getSubmissionById(submissionId: String): RewardSubmission?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSubmission(submission: RewardSubmission)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSubmissions(submissions: List<RewardSubmission>)
}

// ==========================================
// 3. Database Singleton
// ==========================================

@Database(
    entities = [
        User::class,
        InvestmentPlan::class,
        UserInvestment::class,
        PortfolioHistory::class,
        InvestmentTransaction::class,
        Notification::class,
        SupportMessage::class,
        TransactionReport::class,
        RewardMission::class,
        RewardSubmission::class
    ],
    version = 23, // Upgraded to 23 for on-device facial verification signature & enrollment timestamp
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun userDao(): UserDao
    abstract fun investmentPlanDao(): InvestmentPlanDao
    abstract fun userInvestmentDao(): UserInvestmentDao
    abstract fun portfolioHistoryDao(): PortfolioHistoryDao
    abstract fun transactionDao(): TransactionDao
    abstract fun notificationDao(): NotificationDao
    abstract fun supportMessageDao(): SupportMessageDao
    abstract fun transactionReportDao(): TransactionReportDao
    abstract fun rewardMissionDao(): RewardMissionDao
    abstract fun rewardSubmissionDao(): RewardSubmissionDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        val MIGRATION_18_19 = object : Migration(18, 19) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE investment_transactions ADD COLUMN referenceId TEXT NOT NULL DEFAULT ''")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `transaction_reports` (
                        `reportId` TEXT NOT NULL,
                        `referenceId` TEXT NOT NULL,
                        `transactionId` INTEGER NOT NULL,
                        `username` TEXT NOT NULL,
                        `transactionType` TEXT NOT NULL,
                        `planName` TEXT NOT NULL,
                        `totalAmount` REAL NOT NULL,
                        `localCurrencyAmount` REAL,
                        `conversionRate` REAL,
                        `depositMethod` TEXT,
                        `transactionStatus` TEXT NOT NULL,
                        `transactionTimestamp` INTEGER NOT NULL,
                        `reason` TEXT NOT NULL,
                        `disputeStatus` TEXT NOT NULL,
                        `adminNote` TEXT NOT NULL,
                        `reportedAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`reportId`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_19_20 = object : Migration(19, 20) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE users ADD COLUMN boundTelegramId TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATION_20_21 = object : Migration(20, 21) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `reward_missions` (
                        `missionId` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `description` TEXT NOT NULL,
                        `inputPrompt` TEXT NOT NULL,
                        `screenshotsRequired` INTEGER NOT NULL,
                        `rewardAmount` REAL NOT NULL,
                        `isActive` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`missionId`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `reward_submissions` (
                        `submissionId` TEXT NOT NULL,
                        `missionId` TEXT NOT NULL,
                        `missionTitle` TEXT NOT NULL,
                        `username` TEXT NOT NULL,
                        `rewardAmount` REAL NOT NULL,
                        `inputPromptSnapshot` TEXT NOT NULL,
                        `userResponseText` TEXT NOT NULL,
                        `screenshotsJson` TEXT NOT NULL,
                        `screenshotsCountAtSubmit` INTEGER NOT NULL,
                        `screenshotsCleared` INTEGER NOT NULL,
                        `status` TEXT NOT NULL,
                        `adminNote` TEXT NOT NULL,
                        `isResubmitRestricted` INTEGER NOT NULL,
                        `payoutCredited` INTEGER NOT NULL,
                        `attemptCount` INTEGER NOT NULL,
                        `submittedAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`submissionId`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_21_22 = object : Migration(21, 22) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE users ADD COLUMN bankBoundAt INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_22_23 = object : Migration(22, 23) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE users ADD COLUMN faceSignature TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE users ADD COLUMN faceEnrolledAt INTEGER NOT NULL DEFAULT 0")
            }
        }

        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "zelox_exclusive_db"
                )
                .addMigrations(MIGRATION_18_19, MIGRATION_19_20, MIGRATION_20_21, MIGRATION_21_22, MIGRATION_22_23)
                .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
