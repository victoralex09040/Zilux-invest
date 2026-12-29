package com.example.ui

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.*
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.Calendar
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.app.NotificationCompat

class InvestmentViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = InvestmentRepository(AppDatabase.getDatabase(application))
    private val securityRepository = SecurityRepository(application)
    private val supabaseClient = SupabaseClient()
    val firebaseManager = com.example.data.FirebaseFirestoreManager(application)
    private val sharedPrefs = application.getSharedPreferences("zelox_prefs", android.content.Context.MODE_PRIVATE)
    private val auditLogStore = AdminAuditLogStore(
        readJson = { sharedPrefs.getString(AdminAuditLogStore.PREF_KEY, null) },
        writeJson = { json -> sharedPrefs.edit().putString(AdminAuditLogStore.PREF_KEY, json).apply() }
    )
    private val _adminAuditLogs = MutableStateFlow(auditLogStore.getAll())
    val adminAuditLogs: StateFlow<List<AdminAuditEntry>> = _adminAuditLogs.asStateFlow()

    private val _isReceiptStampSoundEnabled = MutableStateFlow(
        com.example.ui.components.ReceiptStampSoundPlayer.isSoundEnabled(application)
    )
    val isReceiptStampSoundEnabled: StateFlow<Boolean> = _isReceiptStampSoundEnabled.asStateFlow()

    fun setReceiptStampSoundEnabled(enabled: Boolean) {
        com.example.ui.components.ReceiptStampSoundPlayer.setSoundEnabled(getApplication(), enabled)
        _isReceiptStampSoundEnabled.value = enabled
    }

    // --- Syncron Gmail SMTP Email Preferences & Actions ---
    private val syncronEmailClient = com.example.data.SyncronEmailClient()

    private val _promotionalEmailsEnabled = MutableStateFlow(true)
    val promotionalEmailsEnabled: StateFlow<Boolean> = _promotionalEmailsEnabled.asStateFlow()

    private val _isSavingEmailPref = MutableStateFlow(false)
    val isSavingEmailPref: StateFlow<Boolean> = _isSavingEmailPref.asStateFlow()

    fun refreshEmailMarketingPreference(username: String? = currentUsername.value) {
        val cleanUser = username?.trim()?.lowercase().orEmpty()
        if (cleanUser.isBlank()) return
        val cachedOptOut = sharedPrefs.getBoolean("email_marketing_opt_out_$cleanUser", false)
        _promotionalEmailsEnabled.value = !cachedOptOut
        viewModelScope.launch(Dispatchers.IO) {
            firebaseManager.getEmailMarketingOptOut(cleanUser).onSuccess { optOut ->
                sharedPrefs.edit().putBoolean("email_marketing_opt_out_$cleanUser", optOut).apply()
                _promotionalEmailsEnabled.value = !optOut
            }
        }
    }

    fun setPromotionalEmailsEnabled(enabled: Boolean) {
        val cleanUser = currentUsername.value?.trim()?.lowercase().orEmpty()
        if (cleanUser.isBlank()) return
        val optOut = !enabled
        _isSavingEmailPref.value = true
        val previous = _promotionalEmailsEnabled.value
        _promotionalEmailsEnabled.value = enabled
        sharedPrefs.edit().putBoolean("email_marketing_opt_out_$cleanUser", optOut).apply()
        viewModelScope.launch(Dispatchers.IO) {
            val result = firebaseManager.setEmailMarketingOptOut(cleanUser, optOut)
            _isSavingEmailPref.value = false
            if (result.isFailure) {
                // Keep local cache if offline, only notify user on explicit error
                _promotionalEmailsEnabled.value = previous
                sharedPrefs.edit().putBoolean("email_marketing_opt_out_$cleanUser", !previous).apply()
                _actionResult.emit(Result.failure(result.exceptionOrNull() ?: Exception("Could not save email preference. Check your connection.")))
            } else {
                _actionResult.emit(
                    Result.success(
                        if (enabled) "Subscribed to Zelox promotional emails."
                        else "Unsubscribed from promotional emails. Receipts will still be sent."
                    )
                )
            }
        }
    }

    fun sendSyncronTestEmail(
        toEmail: String,
        template: String,
        onComplete: (Result<com.example.data.EmailActionResult>) -> Unit
    ) {
        viewModelScope.launch {
            val res = syncronEmailClient.sendTestEmail(toEmail, template)
            onComplete(res)
        }
    }

    fun sendSyncronPromoBroadcast(
        headline: String,
        message: String,
        ctaLabel: String,
        ctaUrl: String,
        onComplete: (Result<com.example.data.PromoBroadcastResult>) -> Unit
    ) {
        viewModelScope.launch {
            val res = syncronEmailClient.sendPromoBroadcast(headline, message, ctaLabel, ctaUrl)
            if (res.isSuccess) {
                val stats = res.getOrNull()
                recordAdminAudit(
                    target = "all_subscribed_users",
                    action = AdminAuditAction.EMAIL_BROADCAST_SENT,
                    details = "Sent promo email '${headline.trim().take(40)}' (sent=${stats?.sent ?: 0}, skipped=${stats?.skipped ?: 0})"
                )
            }
            onComplete(res)
        }
    }

    // --- Festive Seasonal Themes State ---
    private val _dismissedFestiveBannerSeason = MutableStateFlow<com.example.ui.festive.FestiveSeason?>(null)
    val dismissedFestiveBannerSeason: StateFlow<com.example.ui.festive.FestiveSeason?> = _dismissedFestiveBannerSeason.asStateFlow()

    private val _festiveThemeState = MutableStateFlow(buildCurrentFestiveThemeState())
    val festiveThemeState: StateFlow<com.example.ui.festive.FestiveThemeState> = _festiveThemeState.asStateFlow()

    private fun buildCurrentFestiveThemeState(previewNonce: Long = 0L): com.example.ui.festive.FestiveThemeState {
        val enabled = sharedPrefs.getBoolean(com.example.ui.festive.FestiveThemeResolver.PREF_KEY_USER_ENABLED, true)
        val rawOverride = sharedPrefs.getString(
            com.example.ui.festive.FestiveThemeResolver.PREF_KEY_ADMIN_OVERRIDE,
            com.example.ui.festive.FestiveThemeResolver.OVERRIDE_AUTO
        )
        val overrideKey = com.example.ui.festive.FestiveThemeResolver.normalizeOverride(rawOverride)
        val resolved = com.example.ui.festive.FestiveThemeResolver.resolve(
            userEnabled = enabled,
            adminOverride = overrideKey,
            today = com.example.ui.festive.FestiveCalendar.today()
        )
        return com.example.ui.festive.FestiveThemeState(
            season = resolved,
            effectsEnabled = enabled,
            adminOverride = overrideKey,
            previewFlybyNonce = previewNonce
        )
    }

    fun refreshFestiveThemeState(triggerFlybyPreview: Boolean = false) {
        val nextNonce = if (triggerFlybyPreview) {
            _festiveThemeState.value.previewFlybyNonce + 1L
        } else {
            _festiveThemeState.value.previewFlybyNonce
        }
        _festiveThemeState.value = buildCurrentFestiveThemeState(previewNonce = nextNonce)
    }

    fun setFestiveEffectsEnabled(enabled: Boolean) {
        sharedPrefs.edit()
            .putBoolean(com.example.ui.festive.FestiveThemeResolver.PREF_KEY_USER_ENABLED, enabled)
            .apply()
        refreshFestiveThemeState(triggerFlybyPreview = false)
    }

    fun setAdminFestiveThemeOverride(overrideKey: String) {
        val normalized = com.example.ui.festive.FestiveThemeResolver.normalizeOverride(overrideKey)
        sharedPrefs.edit()
            .putString(com.example.ui.festive.FestiveThemeResolver.PREF_KEY_ADMIN_OVERRIDE, normalized)
            .apply()
        _dismissedFestiveBannerSeason.value = null
        refreshFestiveThemeState(triggerFlybyPreview = normalized != com.example.ui.festive.FestiveThemeResolver.OVERRIDE_NONE)
        syncGlobalSettingsToCloud()
    }

    fun triggerFestiveFlybyPreview() {
        refreshFestiveThemeState(triggerFlybyPreview = true)
    }

    fun dismissFestiveBanner(season: com.example.ui.festive.FestiveSeason) {
        _dismissedFestiveBannerSeason.value = season
    }

    private fun recordAdminAudit(
        target: String,
        action: AdminAuditAction,
        details: String
    ) {
        val actor = _currentUsername.value?.trim()?.takeIf { it.isNotBlank() } ?: "admin"
        val entry = auditLogStore.record(actor = actor, target = target, action = action, details = details)
        _adminAuditLogs.value = auditLogStore.getAll()
        viewModelScope.launch(Dispatchers.IO) {
            firebaseManager.saveAdminAuditLog(entry)
        }
    }

    fun refreshAdminAuditLogs() {
        val actor = _currentUsername.value
        if (actor.isNullOrBlank() || !isUserAdminAuthorized(actor)) return
        _adminAuditLogs.value = auditLogStore.getAll()
        viewModelScope.launch(Dispatchers.IO) {
            val remote = firebaseManager.downloadAdminAuditLogs().getOrNull().orEmpty()
            if (remote.isNotEmpty()) {
                val merged = auditLogStore.mergeRemote(remote)
                _adminAuditLogs.value = merged
            }
        }
    }

    private val cloudSyncMutex = Mutex()
    @Volatile
    private var lastLocalLedgerMutationMs: Long = 0L

    private val _securityMethod = MutableStateFlow(securityRepository.getCachedSecurityMethodFast() ?: "none")
    val securityMethod: StateFlow<String> = _securityMethod.asStateFlow()

    fun setSecurityMethod(method: String) {
        _securityMethod.value = method
        viewModelScope.launch(Dispatchers.IO) {
            securityRepository.setSecurityMethod(method)
        }
    }

    private val _distributionHistory = MutableStateFlow<List<String>>(emptyList())
    val distributionHistory: StateFlow<List<String>> = _distributionHistory.asStateFlow()

    private val _actionResult = MutableSharedFlow<Result<String>>()
    val actionResult = _actionResult.asSharedFlow()

    private val _currentUsername = MutableStateFlow(
        if (sharedPrefs.getBoolean("cookies_accepted", false)) {
            SessionGuard.normalizeSessionUsername(
                sharedPrefs.getString(SessionGuard.PREF_ACTIVE_SESSION_USERNAME, null)
            )
        } else {
            null
        }
    )
    val currentUsername: StateFlow<String?> = _currentUsername.asStateFlow()

    private fun persistActiveSession(username: String) {
        val clean = SessionGuard.normalizeSessionUsername(username) ?: return
        sharedPrefs.edit()
            .putString(SessionGuard.PREF_ACTIVE_SESSION_USERNAME, clean)
            .apply()
        _currentUsername.value = clean
    }

    private fun clearActiveSession() {
        sharedPrefs.edit()
            .remove(SessionGuard.PREF_ACTIVE_SESSION_USERNAME)
            .apply()
        _currentUsername.value = null
    }

    private val _activeTutorialStepIndex = MutableStateFlow<Int?>(null)
    val activeTutorialStepIndex: StateFlow<Int?> = _activeTutorialStepIndex.asStateFlow()

    private val _isDashboardTutorialObstructed = MutableStateFlow(false)
    val isDashboardTutorialObstructed: StateFlow<Boolean> = _isDashboardTutorialObstructed.asStateFlow()

    fun setDashboardTutorialObstructed(obstructed: Boolean) {
        if (_isDashboardTutorialObstructed.value != obstructed) {
            _isDashboardTutorialObstructed.value = obstructed
        }
        if (!obstructed) {
            maybeStartNewAccountDashboardTutorial()
        }
    }

    fun maybeStartNewAccountDashboardTutorial() {
        val activeUser = _currentUsername.value
            ?.trim()
            ?.removePrefix("@")
            ?.lowercase(java.util.Locale.US)
            ?: return
        if (_isDashboardTutorialObstructed.value) return
        if (_activeTutorialStepIndex.value != null) return

        val pendingUser = securityRepository.getPendingNewAccountTutorialUsername()
        if (pendingUser == activeUser && !securityRepository.hasCompletedDashboardTutorial(activeUser)) {
            _activeTutorialStepIndex.value = 0
        }
    }

    fun activateDashboardTutorialFromFaq() {
        val activeUser = _currentUsername.value
            ?.trim()
            ?.removePrefix("@")
            ?.lowercase(java.util.Locale.US)
        if (activeUser.isNullOrBlank()) return
        _activeTutorialStepIndex.value = 0
    }

    fun advanceDashboardTutorial(totalSteps: Int) {
        val current = _activeTutorialStepIndex.value ?: return
        if (current + 1 < totalSteps) {
            _activeTutorialStepIndex.value = current + 1
        } else {
            completeDashboardTutorial()
        }
    }

    fun completeDashboardTutorial() {
        val activeUser = _currentUsername.value
            ?.trim()
            ?.removePrefix("@")
            ?.lowercase(java.util.Locale.US)
        if (!activeUser.isNullOrBlank()) {
            securityRepository.markDashboardTutorialCompleted(activeUser)
        } else {
            securityRepository.clearPendingNewAccountTutorial()
        }
        _activeTutorialStepIndex.value = null
    }

    private val _settingsUpdateTick = MutableStateFlow(0L)
    val settingsUpdateTick: StateFlow<Long> = _settingsUpdateTick.asStateFlow()

    private val _isCheckingActivationStatus = MutableStateFlow(false)
    val isCheckingActivationStatus: StateFlow<Boolean> = _isCheckingActivationStatus.asStateFlow()

    private val _telegramFraudLogs = MutableStateFlow<List<TelegramFraudLog>>(emptyList())
    val telegramFraudLogs: StateFlow<List<TelegramFraudLog>> = _telegramFraudLogs.asStateFlow()

    private val _isLoadingTelegramFraudLogs = MutableStateFlow(false)
    val isLoadingTelegramFraudLogs: StateFlow<Boolean> = _isLoadingTelegramFraudLogs.asStateFlow()

    private val _planOrderIds = MutableStateFlow(
        PlanOrderHelper.decodePlanOrder(
            sharedPrefs.getString(PlanOrderHelper.PREF_KEY_PLAN_DISPLAY_ORDER, "")
        )
    )

    fun triggerSettingsUpdate() {
        _settingsUpdateTick.value = System.currentTimeMillis()
    }

    private val _giftCodes = MutableStateFlow<List<GiftCode>>(emptyList())
    val giftCodes: StateFlow<List<GiftCode>> = _giftCodes.asStateFlow()

    private val _supportAgents = MutableStateFlow<List<com.example.data.SupportAgent>>(emptyList())
    val supportAgents: StateFlow<List<com.example.data.SupportAgent>> = _supportAgents.asStateFlow()

    private val _systemFaqs = MutableStateFlow<List<com.example.data.SystemFaq>>(emptyList())
    val systemFaqs: StateFlow<List<com.example.data.SystemFaq>> = _systemFaqs.asStateFlow()

    private val _adminBankAccounts = MutableStateFlow<List<com.example.data.AdminPrefBankAccount>>(emptyList())
    val adminBankAccounts: StateFlow<List<com.example.data.AdminPrefBankAccount>> = _adminBankAccounts.asStateFlow()

    data class PopupNotice(
        val title: String,
        val message: String,
        val telegramLink: String,
        val whatsappLink: String,
        val activationTelegramLink: String = "https://t.me/zeloxcorp",
        val timestamp: Long = System.currentTimeMillis()
    )

    private val _activePopupNotice = MutableStateFlow<PopupNotice?>(
        PopupNotice(
            title = "ZELOX CORP QUANTUM NODE ANNOUNCEMENT",
            message = "➡️Launched on the 9th of November\n" +
                "➡️Signups bonus of $1\n" +
                "➡️Withdrawal takes place by 10am to 5pm\n" +
                "➡️Daily return of investment (ROI) drops from 5am to 8am daily\n" +
                "➡️Coupon codes drops daily by 4/5pm \n" +
                "➡️Join our telegram group to keep yourself updated and access our agent through the support page if you have any problems\n\n" +
                "➡️ Activate your withdrawal by joining both the main telegram group and the withdrawal activation group, once you have joined successfully, drop your account username so the admin will activate it for you\n\n" +
                "➡️There will be special giveaways on Sundays so please do well to join our WhatsApp group to be able to grab up to 10$\n\n" +
                "➡️ Please abstain from creating multiple accounts to avoid your account been flagged for suspicion of fraudulent activities, if you are being caught you might lose your account.\n\n" +
                "➡️If you have any issues with depositing or withdrawal process, please go to the \"SUPPORT STREAM TAB\" on the app and chat directly with your account manager for clarification and if you still feel confused, go to the telegram group and watch the video on how to withdraw , deposit, buy contracts/plans and claim gift codes\n\n" +
                "Telegram link: https://t.me/+en0anWpy0-s2ZmQ0\n\n" +
                "WhatsApp link: https://chat.whatsapp.com/CU7zO6mFjp681k8uquxul2?s=cl&p=a&mlu=4&ilr=4&iam=2\n\n" +
                "Withdrawal Activation telegram group: https://t.me/zeloxcorp",
            telegramLink = "https://t.me/+en0anWpy0-s2ZmQ0",
            whatsappLink = "https://chat.whatsapp.com/CU7zO6mFjp681k8uquxul2?s=cl&p=a&mlu=4&ilr=4&iam=2",
            activationTelegramLink = "https://t.me/zeloxcorp"
        )
    )
    val activePopupNotice: StateFlow<PopupNotice?> = _activePopupNotice.asStateFlow()

    fun dismissPopupNotice() {
        _activePopupNotice.value = null
    }

    fun triggerPopupNoticeRefresh() {
        val msg = getAdminPopupMessage()
        _activePopupNotice.value = PopupNotice(
            title = getAdminPopupTitle(),
            message = msg,
            telegramLink = getAdminTelegramLink(),
            whatsappLink = getAdminWhatsappLink(),
            activationTelegramLink = getAdminActivationTelegramLink()
        )
    }

    private val _connectionStatus = MutableStateFlow<ConnectionStatus>(ConnectionStatus.DISCONNECTED)
    val connectionStatus: StateFlow<ConnectionStatus> = _connectionStatus.asStateFlow()

    private val _globalSettingsTrigger = MutableStateFlow(0)
    val globalSettingsTrigger: StateFlow<Int> = _globalSettingsTrigger.asStateFlow()

    private val _deletedAccounts = MutableStateFlow<List<DeletedAccountArchive>>(emptyList())
    val deletedAccounts: StateFlow<List<DeletedAccountArchive>> = _deletedAccounts.asStateFlow()

    fun fetchDeletedAccounts() {
        viewModelScope.launch {
            val res = firebaseManager.downloadAllDeletedAccounts()
            if (res.isSuccess) {
                _deletedAccounts.value = res.getOrDefault(emptyList())
                android.util.Log.d("FirebaseSync", "Loaded ${_deletedAccounts.value.size} archived deleted accounts.")
            }
        }
    }

    private val moshi by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        try {
            com.squareup.moshi.Moshi.Builder()
                .add(com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory())
                .build()
        } catch (e: Throwable) {
            com.squareup.moshi.Moshi.Builder().build()
        }
    }

    private val plansListAdapter by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        moshi.adapter<List<InvestmentPlan>>(
            com.squareup.moshi.Types.newParameterizedType(List::class.java, InvestmentPlan::class.java)
        )
    }
    private val settingsMapAdapter by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        moshi.adapter<Map<String, String>>(
            com.squareup.moshi.Types.newParameterizedType(Map::class.java, String::class.java, String::class.java)
        )
    }
    private val giftCodeListAdapter by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        moshi.adapter<List<GiftCode>>(
            com.squareup.moshi.Types.newParameterizedType(List::class.java, GiftCode::class.java)
        )
    }
    private val agentListAdapter by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        moshi.adapter<List<com.example.data.SupportAgent>>(
            com.squareup.moshi.Types.newParameterizedType(List::class.java, com.example.data.SupportAgent::class.java)
        )
    }
    private val faqListAdapter by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        moshi.adapter<List<com.example.data.SystemFaq>>(
            com.squareup.moshi.Types.newParameterizedType(List::class.java, com.example.data.SystemFaq::class.java)
        )
    }
    private val adminBankAccountsAdapter by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        moshi.adapter<List<com.example.data.AdminPrefBankAccount>>(
            com.squareup.moshi.Types.newParameterizedType(List::class.java, com.example.data.AdminPrefBankAccount::class.java)
        )
    }
    private val chronoSliceListAdapter by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        moshi.adapter<List<com.example.data.ChronoSlice>>(
            com.squareup.moshi.Types.newParameterizedType(List::class.java, com.example.data.ChronoSlice::class.java)
        )
    }

    private val badgeListAdapter by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        moshi.adapter<List<com.example.data.Badge>>(
            com.squareup.moshi.Types.newParameterizedType(List::class.java, com.example.data.Badge::class.java)
        )
    }

    private val bankFraudClashAdapter by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        moshi.adapter<List<com.example.data.BankFraudClashRecord>>(
            com.squareup.moshi.Types.newParameterizedType(List::class.java, com.example.data.BankFraudClashRecord::class.java)
        )
    }

    // --- Badges & Achievements State ---
    private val _allBadges = kotlinx.coroutines.flow.MutableStateFlow<List<com.example.data.Badge>>(emptyList())
    val allBadges: kotlinx.coroutines.flow.StateFlow<List<com.example.data.Badge>> = _allBadges.asStateFlow()

    private val _claimedBadges = kotlinx.coroutines.flow.MutableStateFlow<Set<String>>(emptySet())
    val claimedBadges: kotlinx.coroutines.flow.StateFlow<Set<String>> = _claimedBadges.asStateFlow()

    private val _bankFraudClashes = MutableStateFlow<List<com.example.data.BankFraudClashRecord>>(emptyList())
    val bankFraudClashes: StateFlow<List<com.example.data.BankFraudClashRecord>> = _bankFraudClashes.asStateFlow()

    private val _historicalWithdrawals = MutableStateFlow(
        WithdrawalAlertCodec.decodeHistoricalEntries(
            sharedPrefs.getString(WithdrawalAlertCodec.SETTING_HISTORICAL_WITHDRAWALS, "")
        )
    )
    val historicalWithdrawals: StateFlow<List<HistoricalWithdrawalEntry>> = _historicalWithdrawals.asStateFlow()

    private val _cloudWithdrawalFeed = MutableStateFlow(
        WithdrawalAlertCodec.decodeFeed(
            sharedPrefs.getString(WithdrawalAlertCodec.SETTING_GLOBAL_FEED, "")
        )
    )

    private val _showDashboardWithdrawalTicker = MutableStateFlow(
        sharedPrefs.getBoolean(WithdrawalAlertCodec.PREF_SHOW_WITHDRAWAL_TICKER, true)
    )
    val showDashboardWithdrawalTicker: StateFlow<Boolean> = _showDashboardWithdrawalTicker.asStateFlow()

    private val _maintenanceModeState = MutableStateFlow(
        MaintenanceModeState(
            enabled = sharedPrefs.getBoolean(Phase1LedgerRules.PREF_MAINTENANCE_ENABLED, false),
            message = sharedPrefs.getString(
                Phase1LedgerRules.PREF_MAINTENANCE_MESSAGE,
                Phase1LedgerRules.DEFAULT_MAINTENANCE_MESSAGE
            ) ?: Phase1LedgerRules.DEFAULT_MAINTENANCE_MESSAGE,
            eta = sharedPrefs.getString(Phase1LedgerRules.PREF_MAINTENANCE_ETA, "") ?: ""
        )
    )
    val maintenanceModeState: StateFlow<MaintenanceModeState> = _maintenanceModeState.asStateFlow()

    // Phase 2: Persisted Home wallet balance hide/show toggle
    private val _isBalanceHidden = MutableStateFlow(
        sharedPrefs.getBoolean("pref_hide_wallet_balance", false)
    )
    val isBalanceHidden: StateFlow<Boolean> = _isBalanceHidden.asStateFlow()

    fun toggleBalanceVisibility() {
        val next = !_isBalanceHidden.value
        _isBalanceHidden.value = next
        sharedPrefs.edit().putBoolean("pref_hide_wallet_balance", next).apply()
    }

    // Phase 2: Browse-first on-demand security setup prompt (Face KYC / Bank & PIN)
    enum class SecuritySetupRequest {
        NONE,
        FACE_KYC,
        PAYOUT_SETUP
    }

    private val _requestedSecuritySetup = MutableStateFlow(SecuritySetupRequest.NONE)
    val requestedSecuritySetup: StateFlow<SecuritySetupRequest> = _requestedSecuritySetup.asStateFlow()

    fun requestSecuritySetup(target: SecuritySetupRequest) {
        _requestedSecuritySetup.value = target
    }

    fun clearSecuritySetupRequest() {
        _requestedSecuritySetup.value = SecuritySetupRequest.NONE
    }

    fun sendAccountStatementEmail(
        request: com.example.data.AccountStatementEmailRequest,
        onResult: (Result<String>) -> Unit
    ) {
        viewModelScope.launch {
            val res = syncronEmailClient.sendAccountStatement(request)
            onResult(res.map { it.message })
        }
    }

    private val globalSettingKeys = listOf(
        "spin_ticket_price",
        "min_deposit",
        "min_withdrawal",
        "admin_naira_rate", 
        "admin_withdrawal_naira_rate", 
        "max_withdrawals_per_day",
        "ref_level_1_pct", 
        "ref_level_2_pct", 
        "legacy_ref_rebate", 
        "site_name", 
        "launch_date_time", 
        "color_primary", 
        "color_secondary", 
        "global_withdrawal_lock", 
        "admin_bank_detail_bank", 
        "admin_bank_detail_name", 
        "admin_bank_detail_num", 
        "admin_bank_name",
        "admin_bank_account_number",
        "admin_bank_account_name",
        "admin_crypto_address", 
        "admin_crypto_network", 
        "admin_popup_message", 
        "deposit_rules_bank", 
        "deposit_rules_crypto", 
        "withdrawal_rules_bank", 
        "withdrawal_rules_crypto", 
        "admin_popup_title", 
        "admin_telegram_link", 
        "admin_whatsapp_link",
        "admin_activation_telegram_link",
        "admin_telegram_bot_username",
        "admin_gift_codes_list",
        "admin_support_agents_list",
        "admin_system_faqs_list",
        "admin_bank_accounts_list",
        "admin_bank_fraud_clashes",
        "daily_drop_enabled",
        "lock_chrono_wheel",
        "lock_achievements",
        "lock_reward_missions",
        "auto_withdrawal_activation_fee",
        "auto_withdrawal_time_options",
        "face_min_match_threshold",
        "banned_fraud_emails_list",
        "withdrawal_tax_percentage",
        "auto_withdrawal_start_time",
        "auto_withdrawal_end_time",
        "admin_notification_accounts",
        "force_app_update_enabled",
        "required_app_version",
        "update_download_url",
        "update_notice_message",
        "admin_authorized_accounts",
        "referral_migration_day",
        "admin_analytics_reset_timestamp",
        "roi_auto_enabled",
        "roi_auto_time",
        "roi_distribution_history",
        "chrono_wheel_slices",
        "admin_badges_list",
        "admin_access_code",
        "min_deposit_customized",
        "min_withdrawal_customized",
        "gateway_base_url",
        "gateway_naira_rate",
        "local_deposits_2_enabled",
        "bank_deposit_enabled",
        "crypto_deposit_enabled",
        "syncron_deposit_enabled",
        "require_signup_email_otp",
        "require_new_device_login_otp",
        WithdrawalAlertCodec.PREF_SHOW_WITHDRAWAL_TICKER,
        PlanOrderHelper.PREF_KEY_PLAN_DISPLAY_ORDER,
        com.example.ui.festive.FestiveThemeResolver.PREF_KEY_ADMIN_OVERRIDE,
        Phase1LedgerRules.PREF_MAINTENANCE_ENABLED,
        Phase1LedgerRules.PREF_MAINTENANCE_MESSAGE,
        Phase1LedgerRules.PREF_MAINTENANCE_ETA
    )

    // --- Active User Session ---
    @OptIn(ExperimentalCoroutinesApi::class)
    val currentUser: StateFlow<User?> = _currentUsername
        .flatMapLatest { username ->
            if (username == null) flowOf(null)
            else repository.observeUser(username)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    // --- Market Streams & History ---
    val allPlans: StateFlow<List<InvestmentPlan>> = combine(
        repository.observeAllPlans(),
        _planOrderIds
    ) { plans, orderedIds ->
        PlanOrderHelper.sortPlansByOrder(plans, orderedIds)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // --- Outdated App Version Blocking State ---
    data class OutdatedVersionBlock(
        val localVersion: String,
        val requiredVersion: String,
        val downloadUrl: String,
        val message: String
    )

    private val _outdatedVersionBlock = MutableStateFlow<OutdatedVersionBlock?>(null)
    val outdatedVersionBlock: StateFlow<OutdatedVersionBlock?> = _outdatedVersionBlock.asStateFlow()

    fun dismissOutdatedVersionBlock() {
        _outdatedVersionBlock.value = null
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    val userHoldings: StateFlow<List<UserInvestment>> = _currentUsername
        .flatMapLatest { username ->
            if (username == null) flowOf(emptyList())
            else repository.observeUserHoldings(username)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val userTransactions: StateFlow<List<InvestmentTransaction>> = _currentUsername
        .flatMapLatest { username ->
            if (username == null) flowOf(emptyList())
            else repository.observeTransactions(username)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val userTransactionReports: StateFlow<List<TransactionReport>> = _currentUsername
        .flatMapLatest { username ->
            if (username == null) flowOf(emptyList())
            else repository.observeReportsForUser(username)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val userRewardSubmissions: StateFlow<List<RewardSubmission>> = _currentUsername
        .flatMapLatest { username ->
            if (username == null) flowOf(emptyList())
            else repository.observeRewardSubmissionsForUser(username)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val portfolioHistory: StateFlow<List<PortfolioHistory>> = _currentUsername
        .flatMapLatest { username ->
            if (username == null) flowOf(emptyList())
            else repository.observeHistory(username)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val notifications: StateFlow<List<com.example.data.Notification>> = _currentUsername
        .flatMapLatest { username ->
            if (username == null) flowOf(emptyList())
            else repository.observeNotificationsForUser(username)
        }
        .map { list ->
            if (isCurrentUserAuthorizedForAdminNotifications()) {
                list
            } else {
                list.filter { notif ->
                    val isAdminNotif = notif.title.contains("Daily ROI Distributed", ignoreCase = true) ||
                            notif.title.contains("Manual ROI Distributed", ignoreCase = true) ||
                            notif.title.contains("Database", ignoreCase = true) ||
                            notif.title.contains("Firestore", ignoreCase = true) ||
                            notif.title.contains("Synchronized", ignoreCase = true) ||
                            notif.title.contains("Sync", ignoreCase = true) ||
                            notif.description.contains("database", ignoreCase = true) ||
                            notif.description.contains("firestore", ignoreCase = true) ||
                            notif.category == "ADMIN"
                    !isAdminNotif
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // --- Support Message Flow Helpers ---
    @OptIn(ExperimentalCoroutinesApi::class)
    val supportMessages: StateFlow<List<com.example.data.SupportMessage>> = _currentUsername
        .flatMapLatest { username ->
            if (username == null) flowOf(emptyList())
            else repository.observeSupportMessagesForUser(username)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allSupportMessages: StateFlow<List<com.example.data.SupportMessage>> = repository.observeAllSupportMessages()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _analyticsResetTimestamp = MutableStateFlow(sharedPrefs.getLong("admin_analytics_reset_timestamp", 0L))
    val analyticsResetTimestamp: StateFlow<Long> = _analyticsResetTimestamp.asStateFlow()

    fun resetAdminAnalyticsLedger() {
        val now = System.currentTimeMillis()
        sharedPrefs.edit().putLong("admin_analytics_reset_timestamp", now).apply()
        _analyticsResetTimestamp.value = now
        syncGlobalSettingsToCloud()
        viewModelScope.launch {
            _actionResult.emit(Result.success("Financial Analytics ledger reset successfully. Recording started from fresh."))
        }
    }

    init {
        // One-time migration: move any legacy plaintext Remember Me credentials into Keystore encrypted storage and scrub old keys
        securityRepository.migrateLegacySavedLogin(sharedPrefs)

        // Clean up legacy non-resolving dummy Supabase credentials if present in SharedPreferences
        val existingUrl = sharedPrefs.getString("supabase_url", "") ?: ""
        if (existingUrl.contains("dqfrvfinbdevkegrylpi")) {
            sharedPrefs.edit()
                .putString("supabase_url", "")
                .putString("supabase_key", "")
                .putBoolean("supabase_disconnected", true)
                .apply()
        }

        // Auto-migrate deprecated HTTP 401 Vercel preview gateway URL to public Production base URL
        val savedGatewayUrl = sharedPrefs.getString("gateway_base_url", "") ?: ""
        if (savedGatewayUrl.contains(com.example.data.ExternalPaymentGatewayConfig.DEPRECATED_PREVIEW_HOST, ignoreCase = true)) {
            sharedPrefs.edit()
                .putString("gateway_base_url", com.example.data.ExternalPaymentGatewayConfig.PRODUCTION_BASE_URL)
                .apply()
        }

        // Clean up legacy hardcoded dummy bank accounts from SharedPreferences
        val legacyBank = sharedPrefs.getString("admin_bank_name", "") ?: ""
        if (legacyBank == "Access Bank PLC" || legacyBank.contains("Access Bank")) {
            sharedPrefs.edit().putString("admin_bank_name", "").apply()
        }
        val legacyAcc = sharedPrefs.getString("admin_bank_account_number", "") ?: ""
        if (legacyAcc == "0498175491") {
            sharedPrefs.edit().putString("admin_bank_account_number", "").apply()
        }
        val legacyAccName = sharedPrefs.getString("admin_bank_account_name", "") ?: ""
        if (legacyAccName.contains("Zelox Invest Corp")) {
            sharedPrefs.edit().putString("admin_bank_account_name", "").apply()
        }
        val legacyDetailBank = sharedPrefs.getString("admin_bank_detail_bank", "") ?: ""
        if (legacyDetailBank == "Kuda MFB") {
            sharedPrefs.edit().putString("admin_bank_detail_bank", "").apply()
        }
        val legacyDetailNum = sharedPrefs.getString("admin_bank_detail_num", "") ?: ""
        if (legacyDetailNum == "3003013095") {
            sharedPrefs.edit().putString("admin_bank_detail_num", "").apply()
        }

        // Initialize quantum node announcement into settings if not customized yet
        val existingPopup = sharedPrefs.getString("admin_popup_message", "") ?: ""
        if (existingPopup.isBlank() || !sharedPrefs.contains("admin_popup_quantum_init_v1")) {
            val defaultNoticeTitle = "ZELOX CORP QUANTUM NODE ANNOUNCEMENT"
            val defaultNoticeMsg = "➡️Launched on the 9th of November\n" +
                "➡️Signups bonus of $1\n" +
                "➡️Withdrawal takes place by 10am to 5pm\n" +
                "➡️Daily return of investment (ROI) drops from 5am to 8am daily\n" +
                "➡️Coupon codes drops daily by 4/5pm \n" +
                "➡️Join our telegram group to keep yourself updated and access our agent through the support page if you have any problems\n\n" +
                "➡️ Activate your withdrawal by joining both the main telegram group and the withdrawal activation group, once you have joined successfully, drop your account username so the admin will activate it for you\n\n" +
                "➡️There will be special giveaways on Sundays so please do well to join our WhatsApp group to be able to grab up to 10$\n\n" +
                "➡️ Please abstain from creating multiple accounts to avoid your account been flagged for suspicion of fraudulent activities, if you are being caught you might lose your account.\n\n" +
                "➡️If you have any issues with depositing or withdrawal process, please go to the \"SUPPORT STREAM TAB\" on the app and chat directly with your account manager for clarification and if you still feel confused, go to the telegram group and watch the video on how to withdraw , deposit, buy contracts/plans and claim gift codes\n\n" +
                "Telegram link: https://t.me/+en0anWpy0-s2ZmQ0\n\n" +
                "WhatsApp link: https://chat.whatsapp.com/CU7zO6mFjp681k8uquxul2?s=cl&p=a&mlu=4&ilr=4&iam=2\n\n" +
                "Withdrawal Activation telegram group: https://t.me/zeloxcorp"

            sharedPrefs.edit()
                .putString("admin_popup_title", defaultNoticeTitle)
                .putString("admin_popup_message", defaultNoticeMsg)
                .putString("admin_telegram_link", "https://t.me/+en0anWpy0-s2ZmQ0")
                .putString("admin_whatsapp_link", "https://chat.whatsapp.com/CU7zO6mFjp681k8uquxul2?s=cl&p=a&mlu=4&ilr=4&iam=2")
                .putString("admin_activation_telegram_link", "https://t.me/zeloxcorp")
                .putBoolean("admin_popup_quantum_init_v1", true)
                .apply()
        }

        // Warm encrypted security preferences on IO without blocking initial frame
        viewModelScope.launch(Dispatchers.IO) {
            _securityMethod.value = securityRepository.getSecurityMethod() ?: "none"
        }

        // Validate any persisted active session on startup and load user state cleanly
        viewModelScope.launch(Dispatchers.IO) {
            val restored = _currentUsername.value
            if (!restored.isNullOrBlank()) {
                var localUser = repository.getUserOneShot(restored)
                if (localUser == null) {
                    val fbRes = try {
                        firebaseManager.downloadUserBackup(restored)
                    } catch (_: Exception) {
                        Result.failure(Exception("Cloud lookup failed"))
                    }
                    fbRes.getOrNull()?.let { backup ->
                        repository.restoreUserFromBackup(backup)
                        localUser = repository.getUserOneShot(restored)
                    }
                }
                if (localUser == null || localUser?.isDeactivated == true) {
                    clearActiveSession()
                }
            }

            _currentUsername.collect { username ->
                loadBadgesAndClaimedForUser(username)
                if (!username.isNullOrBlank()) {
                    triggerPopupNoticeRefresh()
                    checkAndApplyIndividualUserRoi(username)
                }
            }
        }

        // Seed default index funds and assets on startup off the Main thread
        viewModelScope.launch(Dispatchers.IO) {
            repository.seedMockMarketPlansIfNeeded()
            // Sync custom plans, reward missions, withdrawal alert feed, and global rules from Firebase / Cloud
            syncGlobalPlansFromCloudSuspend()
            syncGlobalMissionsFromCloudSuspend()
            syncWithdrawalFeedFromCloudSuspend()
            if (_currentUsername.value == "admin") {
                syncHistoricalWithdrawalsFromCloudSuspend()
            }
            syncGlobalSettingsFromCloudSuspend()

            loadDistributionHistory()
            loadGiftCodes()
            loadSupportAgents()
            loadSystemFaqs()
            loadAdminBankAccounts()
            loadBankFraudClashes()

            checkForAppUpdate()
            
            // Robust Daily ROI Check
            checkAndTriggerAutoRoi()

            // Automatically migrate & replicate all existing local database users and records to Firebase & Supabase
            pushAllLocalDataToFirebase()
            pushAllLocalDataToSupabase()

            triggerPopupNoticeRefresh()
        }

        // Periodically check for updates every 25 seconds
        viewModelScope.launch(Dispatchers.IO) {
            while (true) {
                delay(25000)
                checkForAppUpdate()
            }
        }

        // Continuous Real-Time Cloud Polling (checks for announcements, bank updates, deposit approvals)
        viewModelScope.launch(Dispatchers.IO) {
            while (true) {
                delay(12000)
                try {
                    syncGlobalSettingsFromCloudSuspend()
                    syncGlobalMissionsFromCloudSuspend()
                    syncWithdrawalFeedFromCloudSuspend()
                    val active = _currentUsername.value
                    if (active == "admin") {
                        syncHistoricalWithdrawalsFromCloudSuspend()
                        firebaseManager.downloadAllRewardSubmissions().getOrNull()?.let { remoteSubs ->
                            repository.mergeRemoteRewardSubmissions(remoteSubs)
                        }
                    } else if (!active.isNullOrBlank()) {
                        pollAndVerifyUserTransactions(active)
                    }
                } catch (e: Exception) {
                    // Suppress transient network hiccups
                }
            }
        }

        // Start real-time live market ticker service
        startMarketTicker()

        initializeAutoDistributor()
        startNetworkMonitoring()
        startAutoWithdrawalScheduler()

        // Reactive real-time system notification push observer for login and new alerts
        viewModelScope.launch {
            var lastNotificationList: List<com.example.data.Notification>? = null
            notifications.collect { newList ->
                val current = _currentUsername.value
                if (current != null) {
                    val candidates = if (lastNotificationList != null) {
                        val lastIds = lastNotificationList!!.map { it.id }.toSet()
                        newList.filter { it.id !in lastIds && !it.isRead }
                    } else {
                        newList.filter { !it.isRead }
                    }
                    candidates.forEach { notif ->
                        if (!com.example.notifications.AlertPayloadHelper.hasRoomNotifBeenShown(sharedPrefs, notif.id)) {
                            showSystemNotification(
                                title = notif.title,
                                message = notif.description,
                                channelId = com.example.notifications.ZeloxNotificationHelper.channelForCategory(notif.category),
                                alertId = "room_${notif.id}",
                                category = notif.category
                            )
                            com.example.notifications.AlertPayloadHelper.recordTrayNotifiedRoomIds(
                                sharedPrefs,
                                listOf(notif.id)
                            )
                        }
                    }
                }
                lastNotificationList = newList
            }
        }

        // Diagnostics & error log sync to Firestore
        com.example.diagnostics.AppErrorLogger.init(getApplication()) {
            _currentUsername.value ?: "guest"
        }
        viewModelScope.launch(Dispatchers.IO) {
            com.example.diagnostics.AppErrorLogger.logs.collect { entries ->
                val unsynced = entries.filter { !it.syncedToCloud }
                if (unsynced.isNotEmpty()) {
                    val syncedIds = mutableListOf<String>()
                    for (entry in unsynced.take(15)) {
                        if (firebaseManager.saveAppErrorLog(entry).isSuccess) {
                            syncedIds += entry.errorId
                        }
                    }
                    if (syncedIds.isNotEmpty()) {
                        com.example.diagnostics.AppErrorLogger.markSynced(syncedIds)
                    }
                }
            }
        }
    }

    private suspend fun syncPersonalCloudAndEmitAlerts(username: String, applyIndividualRoi: Boolean = false): User? {
        val pollStartMs = System.currentTimeMillis()
        val localUser = repository.getUserOneShot(username)
        val localTxs = repository.getTransactionsForUserOneShot(username)
        val localSupportMsgs = repository.getSupportMessagesForUserOneShot(username)
        val localReports = repository.getReportsForUserOneShot(username)
        val localMissionSubmissions = repository.getRewardSubmissionsForUserOneShot(username)

        val fbUserRes = firebaseManager.downloadUserBackup(username)
        val remoteBackup = fbUserRes.getOrNull()
        val remoteReports = firebaseManager.downloadTransactionReportsForUser(username).getOrNull().orEmpty()
        val remoteMissionSubmissions = firebaseManager.downloadRewardSubmissionsForUser(username).getOrNull().orEmpty()

        if (lastLocalLedgerMutationMs >= pollStartMs) {
            return remoteBackup?.user
        }

        val detectedEvents = buildList {
            addAll(
                com.example.notifications.PersonalAlertDiffEngine.detectBackupDiffEvents(
                    localUser = localUser,
                    localTransactions = localTxs,
                    localSupportMessages = localSupportMsgs,
                    remoteBackup = remoteBackup
                )
            )
            addAll(
                com.example.notifications.PersonalAlertDiffEngine.detectReportDiffEvents(
                    localReports = localReports,
                    remoteReports = remoteReports
                )
            )
            addAll(
                com.example.notifications.PersonalAlertDiffEngine.detectMissionSubmissionDiffEvents(
                    localSubmissions = localMissionSubmissions,
                    remoteSubmissions = remoteMissionSubmissions
                )
            )
        }

        if (remoteBackup != null) {
            repository.restoreUserFromBackup(remoteBackup)
            if (remoteBackup.user.isDeactivated) {
                clearActiveSession()
                return remoteBackup.user
            }
            if (applyIndividualRoi) {
                checkAndApplyIndividualUserRoi(username)
            }
        }

        if (remoteReports.isNotEmpty()) {
            repository.mergeRemoteReports(remoteReports)
        }
        if (remoteMissionSubmissions.isNotEmpty()) {
            repository.mergeRemoteRewardSubmissions(remoteMissionSubmissions)
        }

        for (event in detectedEvents) {
            if (com.example.notifications.AlertPayloadHelper.shouldEmitPersonalEventAndRecord(sharedPrefs, username, event.eventKey)) {
                repository.addNotification(
                    username = username,
                    title = event.title,
                    description = event.description,
                    category = event.category
                )
                if (event.category == "DEPOSIT" || event.category == "WITHDRAW" || event.eventKey.startsWith("mission_")) {
                    _actionResult.emit(Result.success(event.description))
                }
            }
        }
        return remoteBackup?.user
    }

    private suspend fun pollAndVerifyUserTransactions(username: String) {
        cloudSyncMutex.withLock {
            try {
                // First reconcile any pending ZLX Pay deposits & withdrawals with the gateway backend
                val depChanged = syncPendingExternalGatewayDepositsInternal(username)
                val wthChanged = syncPendingExternalGatewayWithdrawalsInternal(username)
                if (depChanged || wthChanged) {
                    backupUserToCloudSuspend(username)
                }
                syncPersonalCloudAndEmitAlerts(username, applyIndividualRoi = false)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                android.util.Log.w("UserPoll", "pollAndVerifyUserTransactions error: $e")
            }
        }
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

    fun getNextScheduledRoiRunString(): String {
        if (!isAutoRoiEnabled()) {
            return "Disabled (Auto ROI is OFF)"
        }
        val schedTime = getAutoRoiTime() // "HH:mm"
        val todayDateStr = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
        val lastRanAutoDay = sharedPrefs.getString("last_ran_auto_day", "") ?: ""
        
        val currentTime = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
        val isTodayPassed = isTimeReachedOrPassed(currentTime, schedTime)
        
        val targetDateStr = if (lastRanAutoDay == todayDateStr || isTodayPassed) {
            // Next run is tomorrow!
            val cal = Calendar.getInstance()
            cal.add(Calendar.DAY_OF_YEAR, 1)
            SimpleDateFormat("MM/dd/yyyy", Locale.getDefault()).format(cal.time)
        } else {
            // Next run is today!
            SimpleDateFormat("MM/dd/yyyy", Locale.getDefault()).format(Date())
        }
        
        // Convert schedTime to beautiful 12h format
        val formattedTime = try {
            val sdf24 = SimpleDateFormat("HH:mm", Locale.getDefault())
            val sdf12 = SimpleDateFormat("hh:mm a", Locale.getDefault())
            val date = sdf24.parse(schedTime)
            if (date != null) sdf12.format(date) else schedTime
        } catch (e: Exception) {
            schedTime
        }
        
        return "$targetDateStr, $formattedTime"
    }

    fun showSystemNotification(
        title: String,
        message: String,
        channelId: String = com.example.notifications.ZeloxNotificationHelper.CHANNEL_ROI_UPDATES,
        alertId: String? = null,
        category: String? = null
    ) {
        val isAdminNotif = title.contains("Daily ROI Distributed", ignoreCase = true) ||
                title.contains("Manual ROI Distributed", ignoreCase = true) ||
                title.contains("Database", ignoreCase = true) ||
                title.contains("Firestore", ignoreCase = true) ||
                title.contains("Synchronized", ignoreCase = true) ||
                title.contains("Sync", ignoreCase = true) ||
                message.contains("database", ignoreCase = true) ||
                message.contains("firestore", ignoreCase = true) ||
                message.contains("synchronized", ignoreCase = true)
        if (isAdminNotif && !isCurrentUserAuthorizedForAdminNotifications()) {
            android.util.Log.d("ZeloxNotification", "Suppressing internal admin/database notification for unauthorized user: $title")
            return
        }
        com.example.notifications.ZeloxNotificationHelper.showAlertNotification(
            context = getApplication<Application>(),
            title = title,
            message = message,
            alertId = alertId,
            ctaUrl = null,
            channelId = channelId,
            category = category,
            deduplicate = false
        )
    }

    private suspend fun publishCloudBroadcastAlert(
        title: String,
        message: String,
        ctaUrl: String = ""
    ) {
        val cleanTitle = title.trim().ifBlank { "Zelox Official Alert" }
        val cleanMessage = message.trim()
        if (cleanMessage.isBlank()) return
        val alert = com.example.notifications.CloudBroadcastAlert(
            id = "alert_${System.currentTimeMillis()}",
            title = cleanTitle,
            message = cleanMessage,
            ctaUrl = ctaUrl.trim(),
            timestamp = System.currentTimeMillis()
        )
        // Prevent the publishing admin device from firing a redundant WorkManager alert for its own send.
        com.example.notifications.AlertPayloadHelper.recordNotifiedAlert(sharedPrefs, alert.id, alert.title, alert.message)
        com.example.notifications.AlertPayloadHelper.recordSyncedGlobalAlert(sharedPrefs, alert.id, alert.title, alert.message)
        val jsonPayload = com.example.notifications.AlertPayloadHelper.serializeCloudBroadcastAlert(alert)
        try {
            firebaseManager.saveAdminSetting("global_broadcast_alert", jsonPayload)
        } catch (e: Exception) {
            android.util.Log.w("ZeloxBroadcastSync", "Firestore broadcast snapshot save note: ${e.message}")
        }
        val url = getSupabaseUrl()
        val key = getSupabaseKey()
        if (url.isNotBlank() && key.isNotBlank()) {
            try {
                supabaseClient.saveSharedString(url, key, "global_broadcast_alert", jsonPayload)
            } catch (e: Exception) {
                android.util.Log.w("ZeloxBroadcastSync", "Supabase broadcast snapshot save note: ${e.message}")
            }
        }
    }

    private suspend fun syncLatestCloudBroadcastAlertIntoRoom() {
        try {
            var alertJson = firebaseManager.downloadAdminSetting("global_broadcast_alert").getOrNull()
            if (alertJson.isNullOrBlank()) {
                val url = getSupabaseUrl()
                val key = getSupabaseKey()
                if (url.isNotBlank() && key.isNotBlank()) {
                    alertJson = supabaseClient.downloadSharedString(url, key, "global_broadcast_alert").getOrNull()
                }
            }
            val cloudAlert = com.example.notifications.AlertPayloadHelper.parseCloudBroadcastAlert(alertJson)
                ?: return
            if (cloudAlert.message.isBlank()) return
            if (com.example.notifications.AlertPayloadHelper.shouldSyncGlobalRoomRowAndRecord(
                    sharedPrefs,
                    cloudAlert.id,
                    cloudAlert.title,
                    cloudAlert.message
                )
            ) {
                com.example.notifications.AlertPayloadHelper.recordNotifiedAlert(
                    sharedPrefs,
                    cloudAlert.id,
                    cloudAlert.title,
                    cloudAlert.message
                )
                repository.addNotification(
                    username = "global",
                    title = cloudAlert.title,
                    description = cloudAlert.message,
                    category = "GLOBAL",
                    link = cloudAlert.ctaUrl
                )
            }
        } catch (e: Exception) {
            android.util.Log.w("ZeloxBroadcastSync", "Notice syncing cloud broadcast alert: ${e.message}")
        }
    }

    private fun checkAndTriggerAutoRoi() {
        viewModelScope.launch {
            if (!isAutoRoiEnabled()) return@launch
            
            val todayDate = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
            val lastRanAutoDay = sharedPrefs.getString("last_ran_auto_day", "") ?: ""
            
            if (lastRanAutoDay == todayDate) return@launch
            
            val schedTime = getAutoRoiTime()
            val currentTime = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
            
            if (isTimeReachedOrPassed(currentTime, schedTime)) {
                sharedPrefs.edit().putString("last_ran_auto_day", todayDate).apply()
                android.util.Log.d("ZeloxSync", "Daily distribution execution sequence active.")
                
                val res = repository.distributeRoiToAllActivePlans(isAuto = true, schedTime = schedTime)
                if (res.isSuccess) {
                    val pair = res.getOrThrow()
                    val logMsg = "[${SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date())}] " + pair.first
                    saveDistributionHistory(logMsg)
                    _actionResult.emit(Result.success(pair.first))
                    
                    showSystemNotification("Daily ROI Distributed!", pair.first)
                    
                    backupUsersBatchToCloud(pair.second)
                } else {
                    // Reset on failure so we can try again
                    sharedPrefs.edit().putString("last_ran_auto_day", lastRanAutoDay).apply()
                }
            }
        }
    }

    fun checkAndApplyIndividualUserRoi(username: String) {
        viewModelScope.launch {
            val schedTime = getAutoRoiTime()
            val res = repository.checkAndDistributeRoiForUser(username, schedTime)
            if (res.isSuccess) {
                val pair = res.getOrThrow()
                if (pair.first > 0) {
                    val logMsg = "[${SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date())}] Automatic login/sync ROI claim executed for @$username: ${pair.first} payouts worth $${String.format("%.2f", pair.second)} processed."
                    saveDistributionHistory(logMsg)
                    
                    showSystemNotification("Daily Dividends Distributed", "Processed ${pair.first} daily payouts for your active contracts.", category = "ROI")
                    
                    // Immediately back up the updated state to Cloud
                    backupUserToSupabase(username)
                }
            }
        }
    }

    fun syncGlobalPlansToCloud() {
        viewModelScope.launch {
            try {
                val plans = repository.observeAllPlans().first()
                val jsonValue = plansListAdapter.toJson(plans)
                firebaseManager.saveAdminSetting("global_investment_plans", jsonValue)

                val url = getSupabaseUrl()
                val key = getSupabaseKey()
                if (url.isNotBlank() && key.isNotBlank()) {
                    val res = supabaseClient.saveSharedString(url, key, "global_investment_plans", jsonValue)
                    if (res.isSuccess) {
                        android.util.Log.d("ZeloxSupabase", "Global plans successfully saved to Supabase.")
                    }
                }
            } catch (e: Exception) {
                android.util.Log.w("GlobalPlansSync", "Failed to sync global plans to cloud: $e")
            }
        }
    }

    suspend fun syncGlobalPlansFromCloudSuspend() {
        try {
            val fbRes = firebaseManager.downloadAdminSetting("global_investment_plans")
            fbRes.getOrNull()?.let { jsonValue ->
                val plans = plansListAdapter.fromJson(jsonValue)
                if (plans != null && plans.isNotEmpty()) {
                    repository.syncPlansFromCloudList(plans)
                    android.util.Log.d("FirebaseSync", "Global plans synced successfully from Firebase.")
                    return
                }
            }
        } catch (e: Exception) {
            android.util.Log.w("FirebaseSync", "Firebase plans sync skipped: $e")
        }

        val url = getSupabaseUrl()
        val key = getSupabaseKey()
        if (url.isBlank() || key.isBlank()) return
        try {
            val res = supabaseClient.downloadSharedString(url, key, "global_investment_plans")
            android.util.Log.d("ZeloxSupabaseSync", "Plans Result: ${res.isSuccess}, Value: ${res.getOrNull()}")
            res.getOrNull()?.let { jsonValue ->
                val plans = plansListAdapter.fromJson(jsonValue)
                if (plans != null && plans.isNotEmpty()) {
                    repository.syncPlansFromCloudList(plans)
                    android.util.Log.d("ZeloxSupabase", "Global plans synced successfully from cloud.")
                }
            }
        } catch (e: Exception) {
            android.util.Log.w("ZeloxSupabase", "Failed to sync global plans from cloud: $e")
        }
    }

    fun syncGlobalPlansFromCloud() {
        viewModelScope.launch {
            syncGlobalPlansFromCloudSuspend()
        }
    }

    private suspend fun syncGlobalMissionsToCloudSuspend() {
        try {
            val missions = repository.getAllMissionsOneShot()
            val jsonValue = RewardMissionCodec.encodeMissions(missions)
            firebaseManager.saveAdminSetting(RewardMissionCodec.SETTING_GLOBAL_MISSIONS, jsonValue)

            val url = getSupabaseUrl()
            val key = getSupabaseKey()
            if (url.isNotBlank() && key.isNotBlank()) {
                supabaseClient.saveSharedString(url, key, RewardMissionCodec.SETTING_GLOBAL_MISSIONS, jsonValue)
            }
        } catch (e: Exception) {
            android.util.Log.w("GlobalMissionsSync", "Failed syncing global missions to cloud: ${e.message}")
        }
    }

    fun syncGlobalMissionsToCloud() {
        viewModelScope.launch(Dispatchers.IO) {
            syncGlobalMissionsToCloudSuspend()
        }
    }

    suspend fun syncGlobalMissionsFromCloudSuspend() {
        try {
            val fbRes = firebaseManager.downloadAdminSetting(RewardMissionCodec.SETTING_GLOBAL_MISSIONS)
            val fbJson = fbRes.getOrNull()
            if (!fbJson.isNullOrBlank()) {
                val missions = RewardMissionCodec.decodeMissions(fbJson)
                repository.replaceAllMissionsFromCloud(missions)
                return
            }
        } catch (e: Exception) {
            android.util.Log.w("FirebaseSync", "Firebase missions sync skipped: ${e.message}")
        }

        val url = getSupabaseUrl()
        val key = getSupabaseKey()
        if (url.isBlank() || key.isBlank()) return
        try {
            val res = supabaseClient.downloadSharedString(url, key, RewardMissionCodec.SETTING_GLOBAL_MISSIONS)
            val supaJson = res.getOrNull()
            if (!supaJson.isNullOrBlank()) {
                val missions = RewardMissionCodec.decodeMissions(supaJson)
                repository.replaceAllMissionsFromCloud(missions)
            }
        } catch (e: Exception) {
            android.util.Log.w("ZeloxSupabase", "Failed syncing global missions from cloud: ${e.message}")
        }
    }

    fun syncGlobalSettingsToCloud() {
        viewModelScope.launch {
            try {
                val map = mutableMapOf<String, String>()
                val allPrefs = sharedPrefs.all
                for (k in globalSettingKeys) {
                    if (allPrefs.containsKey(k)) {
                        map[k] = allPrefs[k].toString()
                    }
                }
                val jsonValue = settingsMapAdapter.toJson(map)
                firebaseManager.saveAdminSetting("global_admin_settings", jsonValue)

                val url = getSupabaseUrl()
                val key = getSupabaseKey()
                if (url.isNotBlank() && key.isNotBlank()) {
                    val res = supabaseClient.saveSharedString(url, key, "global_admin_settings", jsonValue)
                    if (res.isSuccess) {
                        android.util.Log.d("ZeloxSupabase", "Global settings successfully saved to Supabase.")
                    }
                }
            } catch (e: Exception) {
                android.util.Log.w("GlobalSettingsSync", "Failed to sync global settings to cloud: $e")
            }
        }
    }

    suspend fun syncGlobalSettingsFromCloudSuspend() {
        var map: Map<String, String>? = null
        try {
            val fbRes = firebaseManager.downloadAdminSetting("global_admin_settings")
            fbRes.getOrNull()?.let { jsonValue ->
                map = settingsMapAdapter.fromJson(jsonValue)
                if (map != null && map.isNotEmpty()) {
                    android.util.Log.d("FirebaseSync", "Fetched global settings from Firebase Firestore.")
                }
            }
        } catch (e: Exception) {
            android.util.Log.w("FirebaseSync", "Firebase settings sync skipped: $e")
        }

        if (map == null || map.isEmpty()) {
            val url = getSupabaseUrl()
            val key = getSupabaseKey()
            if (url.isNotBlank() && key.isNotBlank()) {
                try {
                    val res = supabaseClient.downloadSharedString(url, key, "global_admin_settings")
                    res.getOrNull()?.let { jsonValue ->
                        map = settingsMapAdapter.fromJson(jsonValue)
                    }
                } catch (e: Exception) {
                    android.util.Log.w("ZeloxSupabase", "Skipped syncing global settings from cloud: ${e.message}")
                }
            }
        }

        map?.let { settings ->
            if (settings.isNotEmpty()) {
                val editor = sharedPrefs.edit()
                for ((k, v) in settings) {
                    when (k) {
                        "spin_ticket_price", "min_deposit", "min_withdrawal", "admin_naira_rate", "admin_withdrawal_naira_rate", 
                        "ref_level_1_pct", "ref_level_2_pct", "legacy_ref_rebate", 
                        "auto_withdrawal_activation_fee", "withdrawal_tax_percentage" -> {
                            v.toFloatOrNull()?.let { editor.putFloat(k, it) }
                        }
                        "max_withdrawals_per_day" -> {
                            v.toIntOrNull()?.let { editor.putInt(k, it) }
                        }
                        "global_withdrawal_lock", "daily_drop_enabled", "lock_chrono_wheel", "lock_achievements", 
                        "lock_reward_missions", "force_app_update_enabled", "roi_auto_enabled", 
                        "min_deposit_customized", "min_withdrawal_customized", "local_deposits_2_enabled",
                        "bank_deposit_enabled", "crypto_deposit_enabled", "syncron_deposit_enabled",
                        "require_signup_email_otp", "require_new_device_login_otp",
                        WithdrawalAlertCodec.PREF_SHOW_WITHDRAWAL_TICKER,
                        Phase1LedgerRules.PREF_MAINTENANCE_ENABLED -> {
                            editor.putBoolean(k, v.toBoolean())
                        }
                        "admin_analytics_reset_timestamp" -> {
                            v.toLongOrNull()?.let {
                                editor.putLong(k, it)
                                _analyticsResetTimestamp.value = it
                            }
                        }
                        "admin_popup_message", "admin_popup_title" -> {
                            // Only overwrite if cloud has an actual non-blank announcement
                            if (v.isNotBlank()) {
                                editor.putString(k, v)
                            }
                        }
                        "gateway_base_url" -> {
                            if (v.contains(com.example.data.ExternalPaymentGatewayConfig.DEPRECATED_PREVIEW_HOST, ignoreCase = true)) {
                                editor.putString(k, com.example.data.ExternalPaymentGatewayConfig.PRODUCTION_BASE_URL)
                            } else if (v.isNotBlank()) {
                                editor.putString(k, com.example.data.ExternalPaymentGatewayConfig.normalizeBaseUrl(v))
                            }
                        }
                        else -> {
                            editor.putString(k, v)
                        }
                    }
                }
                editor.apply()
                _planOrderIds.value = PlanOrderHelper.decodePlanOrder(
                    sharedPrefs.getString(PlanOrderHelper.PREF_KEY_PLAN_DISPLAY_ORDER, "")
                )
                _showDashboardWithdrawalTicker.value = sharedPrefs.getBoolean(
                    WithdrawalAlertCodec.PREF_SHOW_WITHDRAWAL_TICKER,
                    true
                )
                refreshMaintenanceModeState()
                refreshFestiveThemeState(triggerFlybyPreview = false)
                android.util.Log.d("CloudSync", "Global settings applied to local state successfully.")
                triggerSettingsUpdate()
                
                loadGiftCodes()
                loadSupportAgents()
                loadSystemFaqs()
                loadAdminBankAccounts()
                loadBankFraudClashes()
                loadDistributionHistory()
                loadBadgesAndClaimedForUser(_currentUsername.value)

                triggerPopupNoticeRefresh()
            }
        }

        triggerPopupNoticeRefresh()
        syncLatestCloudBroadcastAlertIntoRoom()
        
        // If the cloud didn't have the announcement yet, write the full quantum announcement to cloud
        val currentMsg = getAdminPopupMessage()
        if (currentMsg.isNotBlank() && (map == null || map?.get("admin_popup_message").isNullOrBlank())) {
            syncGlobalSettingsToCloud()
        }
    }

    fun syncGlobalSettingsFromCloud() {
        viewModelScope.launch {
            syncGlobalSettingsFromCloudSuspend()
        }
    }

    fun forceSyncAllFromCloud(
        isAdmin: Boolean = false,
        showTimeoutFeedback: Boolean = false,
        onComplete: () -> Unit = {}
    ) {
        android.util.Log.d("ZeloxSync", "forceSyncAllFromCloud: Starting.")
        if (showTimeoutFeedback && !firebaseManager.isNetworkConnected()) {
            viewModelScope.launch {
                _actionResult.emit(Result.failure(Exception(NetworkTimeoutConfig.OFFLINE_MESSAGE)))
                onComplete()
            }
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val isAdminSync = isAdmin || _currentUsername.value == "admin"
            val syncTimeoutMs = if (isAdminSync) {
                NetworkTimeoutConfig.ADMIN_SYNC_TIMEOUT_MS
            } else {
                NetworkTimeoutConfig.DEFAULT_TIMEOUT_MS
            }
            try {
                withTimeout(syncTimeoutMs) {
                cloudSyncMutex.withLock {
                    // 1. Sync public plans, reward missions, withdrawal feed, and administrative settings
                    syncGlobalPlansFromCloudSuspend()
                    syncGlobalMissionsFromCloudSuspend()
                    syncWithdrawalFeedFromCloudSuspend()
                    syncGlobalSettingsFromCloudSuspend()

                    // 2. Fetch from Firebase Firestore
                    val active = _currentUsername.value
                    var fbRestoredUser: User? = null
                    android.util.Log.d("ZeloxSync", "forceSyncAllFromCloud: Active user: $active")
                    if (isAdminSync) {
                        fetchDeletedAccounts()
                        syncHistoricalWithdrawalsFromCloudSuspend()
                        val adminSyncStartedAt = System.currentTimeMillis()
                        val lastAdminTxSyncMs = sharedPrefs.getLong("admin_last_tx_sync_ms", 0L)
                        val hasCachedUsers = repository.getAllUsersOneShot().any { !it.username.equals("admin", ignoreCase = true) }
                        val txSinceMs = if (hasCachedUsers && lastAdminTxSyncMs > 0L) {
                            (lastAdminTxSyncMs - 300_000L).coerceAtLeast(0L)
                        } else {
                            0L
                        }
                        val fbUsersRes = firebaseManager.downloadAllUsers(txSinceTimestampMs = txSinceMs)
                        if (fbUsersRes.isSuccess) {
                            val fbBackups = fbUsersRes.getOrNull() ?: emptyList()
                            if (fbBackups.isNotEmpty()) {
                                repository.restoreMultipleUsersFromBackup(fbBackups)
                                android.util.Log.d("FirebaseSync", "Successfully restored ${fbBackups.size} users from Firebase.")
                                checkAndTriggerAutoRoi()
                            }
                            sharedPrefs.edit().putLong("admin_last_tx_sync_ms", adminSyncStartedAt).apply()
                        }
                        rebuildAndPublishWithdrawalFeedSuspend()
                        val fbReportsRes = firebaseManager.downloadAllTransactionReports()
                        if (fbReportsRes.isSuccess) {
                            fbReportsRes.getOrNull()?.let { repository.mergeRemoteReports(it) }
                        }
                        val fbMissionsRes = firebaseManager.downloadAllRewardSubmissions()
                        if (fbMissionsRes.isSuccess) {
                            fbMissionsRes.getOrNull()?.let { repository.mergeRemoteRewardSubmissions(it) }
                        }
                        val tgFraudRes = firebaseManager.downloadTelegramFraudLogs()
                        if (tgFraudRes.isSuccess) {
                            _telegramFraudLogs.value = tgFraudRes.getOrDefault(emptyList())
                        }
                        val fbErrorLogsRes = firebaseManager.downloadAppErrorLogs()
                        if (fbErrorLogsRes.isSuccess) {
                            fbErrorLogsRes.getOrNull()?.let {
                                com.example.diagnostics.AppErrorLogger.mergeRemoteLogs(it)
                            }
                        }
                    } else if (!active.isNullOrBlank()) {
                        fbRestoredUser = syncPersonalCloudAndEmitAlerts(active, applyIndividualRoi = true)
                        if (fbRestoredUser != null) {
                            android.util.Log.d("FirebaseSync", "Restored user @$active from Firebase.")
                        }
                    }
                    repository.backfillMissingTransactionReferenceIds()

                    // 3. Fallback / parallel check with Supabase if credentials present
                    val url = getSupabaseUrl()
                    val key = getSupabaseKey()
                    if (url.isNotBlank() && key.isNotBlank()) {
                        if (isAdmin || active == "admin") {
                            val allRowsRes = supabaseClient.downloadAllRows(url, key)
                            if (allRowsRes.isSuccess) {
                                val rows = allRowsRes.getOrNull() ?: emptyList()
                                val backups = rows.mapNotNull { row ->
                                    try {
                                        supabaseClient.backupAdapter.fromJson(row.value)
                                    } catch (e: Exception) {
                                        null
                                    }
                                }
                                if (backups.isNotEmpty()) {
                                    repository.restoreMultipleUsersFromBackup(backups)
                                }
                                checkAndTriggerAutoRoi()
                            }
                        } else if (!active.isNullOrBlank()) {
                            val remoteBackupRes = supabaseClient.downloadBackup(url, key, active.trim().lowercase())
                            if (remoteBackupRes.isSuccess) {
                                remoteBackupRes.getOrNull()?.let { backup ->
                                    val reconciledBackup = if (
                                        fbRestoredUser != null &&
                                        fbRestoredUser.boundTelegramId.isNotBlank() &&
                                        backup.user.boundTelegramId.isBlank()
                                    ) {
                                        backup.copy(
                                            user = backup.user.copy(
                                                isWithdrawalActivated = fbRestoredUser.isWithdrawalActivated,
                                                boundTelegramId = fbRestoredUser.boundTelegramId
                                            )
                                        )
                                    } else {
                                        backup
                                    }
                                    repository.restoreUserFromBackup(reconciledBackup)
                                    checkAndApplyIndividualUserRoi(active)
                                }
                            }
                        }
                    }

                    // 4. Check external payment gateway for any PENDING Local Deposits 2 & Gateway Withdrawals
                    if (!active.isNullOrBlank()) {
                        val depChanged = syncPendingExternalGatewayDepositsInternal(active)
                        val wthChanged = syncPendingExternalGatewayWithdrawalsInternal(active)
                        if (depChanged || wthChanged) {
                            backupUserToCloudSuspend(active)
                        }
                    }
                }
                }
            } catch (_: TimeoutCancellationException) {
                android.util.Log.w("ZeloxSync", "Cloud sync timed out after ${syncTimeoutMs}ms")
                if (showTimeoutFeedback) {
                    _actionResult.emit(Result.failure(Exception(NetworkTimeoutConfig.TIMEOUT_MESSAGE)))
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                android.util.Log.w("ZeloxSync", "Cloud sync skipped: $e")
            } finally {
                withContext(Dispatchers.Main + NonCancellable) {
                    onComplete()
                }
            }
        }
    }

    // --- Supabase Cloud Database Sync Syncing Helpers ---
    fun getSupabaseUrl(): String {
        val disconnected = sharedPrefs.getBoolean("supabase_disconnected", false)
        if (disconnected) return ""
        val url = sharedPrefs.getString("supabase_url", "")?.trim() ?: ""
        if (url.contains("dqfrvfinbdevkegrylpi") || url.isBlank()) {
            return ""
        }
        return url
    }

    fun getSupabaseKey(): String {
        val disconnected = sharedPrefs.getBoolean("supabase_disconnected", false)
        if (disconnected) return ""
        val url = getSupabaseUrl()
        if (url.isBlank()) return ""
        return sharedPrefs.getString("supabase_key", "")?.trim() ?: ""
    }

    fun saveSupabaseCredentials(url: String, key: String) {
        val cleanUrl = url.trim().removeSuffix("/")
        val cleanKey = key.trim()
        val isBlank = cleanUrl.isBlank() || cleanKey.isBlank()
        sharedPrefs.edit()
            .putString("supabase_url", cleanUrl)
            .putString("supabase_key", cleanKey)
            .putBoolean("supabase_disconnected", isBlank)
            .apply()
        triggerSettingsUpdate()
    }

    fun disconnectSupabase() {
        sharedPrefs.edit()
            .putString("supabase_url", "")
            .putString("supabase_key", "")
            .putBoolean("supabase_disconnected", true)
            .apply()
        triggerSettingsUpdate()
        viewModelScope.launch {
            if (isCurrentUserAuthorizedForAdminNotifications()) {
                _actionResult.emit(Result.success("Disconnected from cloud database. App is running in offline local mode."))
            }
        }
    }

    fun syncCurrentUserDataToCloud() {
        val username = _currentUsername.value ?: return
        viewModelScope.launch {
            val backup = repository.getUserBackupData(username)
            if (backup != null) {
                val fbRes = firebaseManager.saveUserBackup(username, backup)
                val url = getSupabaseUrl()
                val key = getSupabaseKey()
                if (url.isNotBlank() && key.isNotBlank()) {
                    supabaseClient.saveBackup(url, key, username, backup)
                }
                if (isCurrentUserAuthorizedForAdminNotifications()) {
                    if (fbRes.isSuccess) {
                        _actionResult.emit(Result.success("Success: Saved all account data & portfolio metrics directly to Firebase Firestore!"))
                    } else {
                        _actionResult.emit(Result.failure(fbRes.exceptionOrNull() ?: Exception("Sync failed.")))
                    }
                }
            }
        }
    }

    private suspend fun backupUserToCloudSuspend(
        username: String,
        forceSyncActivationFlag: Boolean = false
    ) = withContext(Dispatchers.IO) {
        val backup = repository.getUserBackupData(username) ?: return@withContext
        // 1. Primary Firebase Firestore sync
        try {
            val fbRes = firebaseManager.saveUserBackup(
                backup.user.username,
                backup,
                forceSyncActivationFlag = forceSyncActivationFlag
            )
            if (fbRes.isSuccess) {
                android.util.Log.d("FirebaseSync", "Cloud backup saved successfully to Firebase Firestore for user: ${backup.user.username}.")
            } else {
                android.util.Log.w("FirebaseSync", "Firebase backup note for ${backup.user.username}: ${fbRes.exceptionOrNull()?.message}")
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            android.util.Log.w("FirebaseSync", "Error saving user backup to Firebase: $e")
        }

        // 2. Secondary Supabase sync if credentials provided
        val url = getSupabaseUrl()
        val key = getSupabaseKey()
        if (url.isNotBlank() && key.isNotBlank()) {
            val canonical = backup.user.username
            val res = supabaseClient.saveBackup(url, key, canonical, backup)
            val email = backup.user.email.trim().lowercase()
            if (email.isNotBlank() && email != canonical) {
                supabaseClient.saveBackup(url, key, email, backup)
            }
            val cleanRefCode = backup.user.referralCode.trim().uppercase()
            if (cleanRefCode.length >= 4 && publishedSupabaseRefCodes[cleanRefCode] != canonical) {
                val refRes = supabaseClient.saveSharedString(url, key, "ref_code_$cleanRefCode", canonical)
                if (refRes.isSuccess) {
                    publishedSupabaseRefCodes[cleanRefCode] = canonical
                }
            }
            if (res.isSuccess) {
                android.util.Log.d("ZeloxSupabase", "Cloud backup saved successfully for user: $canonical.")
            } else {
                val err = res.exceptionOrNull()?.message ?: "Unknown error"
                android.util.Log.w("ZeloxSupabase", "Cloud backup skipped for user $canonical: $err")
            }
        }
    }

    private val publishedSupabaseRefCodes = ConcurrentHashMap<String, String>()

    private suspend fun backupUsersBatchToCloud(usernames: List<String>, chunkSize: Int = 10) {
        val distinctUsers = usernames.map { it.trim().lowercase() }.filter { it.isNotBlank() }.distinct()
        if (distinctUsers.isEmpty()) return
        coroutineScope {
            distinctUsers.chunked(chunkSize).forEach { targetChunk ->
                targetChunk.map { targetUser ->
                    async(Dispatchers.IO) {
                        runCatching { backupUserToCloudSuspend(targetUser) }
                    }
                }.awaitAll()
            }
        }
    }

    fun backupUserToSupabase(username: String, forceSyncActivationFlag: Boolean = false) {
        viewModelScope.launch(Dispatchers.IO) {
            cloudSyncMutex.withLock {
                backupUserToCloudSuspend(username, forceSyncActivationFlag = forceSyncActivationFlag)
            }
        }
    }

    fun backupActiveUserToSupabase() {
        val username = _currentUsername.value ?: return
        backupUserToSupabase(username)
    }

    fun testFirebaseConnection(onResult: (Boolean, String) -> Unit = { _, _ -> }) {
        viewModelScope.launch {
            val res = firebaseManager.testConnection()
            if (res.isSuccess) {
                val msg = "Connected to Firebase Firestore! (Database: ${firebaseManager.databaseId})"
                if (isCurrentUserAuthorizedForAdminNotifications()) {
                    _actionResult.emit(Result.success(msg))
                }
                onResult(true, msg)
            } else {
                val err = res.exceptionOrNull()?.message ?: "Failed to connect to Firebase Firestore."
                if (isCurrentUserAuthorizedForAdminNotifications()) {
                    _actionResult.emit(Result.failure(Exception(err)))
                }
                onResult(false, err)
            }
        }
    }

    fun refreshCloudAfterGoogleSignIn() {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { syncGlobalSettingsFromCloudSuspend() }
            runCatching { syncGlobalPlansFromCloudSuspend() }
            runCatching { syncGlobalMissionsFromCloudSuspend() }
            runCatching { syncLatestCloudBroadcastAlertIntoRoom() }
            val activeUser = _currentUsername.value?.trim()?.lowercase()
            if (!activeUser.isNullOrBlank()) {
                runCatching { backupUserToCloudSuspend(activeUser) }
            }
        }
    }

    private fun suggestUsernameFromEmail(email: String): String {
        val raw = email.substringBefore("@").lowercase().replace(Regex("[^a-z0-9._]"), "")
        val trimmed = raw.trim('.', '_').take(18)
        return when {
            trimmed.length < 3 -> ""
            !trimmed.first().isLetter() -> ""
            ReservedUsernamePolicy.validateNewUsername(trimmed) != null -> ""
            else -> trimmed
        }
    }

    /**
     * Handles interactive Google Sign-In on Login or Sign-Up screens:
     * - If an account with this verified Google email already exists locally or in cloud,
     *   signs the user directly into their account (no password/email re-entry required).
     * - Otherwise opens the Google Sign-Up completion form with their verified email locked.
     */
    fun handleGoogleAccountAuthenticated(
        firebaseUser: com.google.firebase.auth.FirebaseUser,
        fromSignUp: Boolean = false,
        onError: (String) -> Unit = {}
    ) {
        if (!SessionGuard.canProceedWithAuthentication(_isCookiesAccepted.value)) {
            val msg = SessionGuard.COOKIE_GATE_REQUIRED_ERROR
            if (fromSignUp) _signUpState.value = AuthState.Error(msg) else _loginState.value = AuthState.Error(msg)
            onError(msg)
            return
        }
        val verifiedEmail = firebaseUser.email?.trim()?.lowercase().orEmpty()
        if (verifiedEmail.isBlank() || !EmailOtpConfig.isValidEmailFormat(verifiedEmail)) {
            val msg = "Google Sign-In did not return a valid email address. Please try again."
            if (fromSignUp) _signUpState.value = AuthState.Error(msg) else _loginState.value = AuthState.Error(msg)
            onError(msg)
            return
        }

        if (fromSignUp) _signUpState.value = AuthState.Loading else _loginState.value = AuthState.Loading

        viewModelScope.launch {
            try {
                // Immediately block banned Google / email accounts before loading or creating any profile
                if (checkIsEmailBannedAny(verifiedEmail)) {
                    runCatching { com.google.firebase.auth.FirebaseAuth.getInstance().signOut() }
                    val msg = com.example.ui.face.BannedEmailCodec.BANNED_EMAIL_LOGIN_ERROR
                    if (fromSignUp) _signUpState.value = AuthState.Error(msg) else _loginState.value = AuthState.Error(msg)
                    onError(msg)
                    return@launch
                }

                // Background global sync
                launch(Dispatchers.IO) {
                    runCatching { syncGlobalSettingsFromCloudSuspend() }
                    runCatching { syncGlobalPlansFromCloudSuspend() }
                    runCatching { syncGlobalMissionsFromCloudSuspend() }
                    runCatching { syncLatestCloudBroadcastAlertIntoRoom() }
                }

                val isOnline = firebaseManager.isNetworkConnected()
                val url = getSupabaseUrl()
                val key = getSupabaseKey()

                // 1. Check Firestore cloud backup strictly by verified email (never redirect to the seeded "admin" account)
                var fbMatchedBackup: UserBackup? = null
                if (isOnline) {
                    withTimeoutOrNull(8_000L) {
                        runCatching {
                            fbMatchedBackup = firebaseManager.downloadUserBackup(verifiedEmail).getOrNull()
                            if (fbMatchedBackup != null && !fbMatchedBackup!!.user.username.equals("admin", ignoreCase = true)) {
                                repository.restoreUserFromBackup(fbMatchedBackup!!)
                            }
                        }
                    }
                }

                // 2. Check Supabase cloud backup strictly by verified email
                if (isOnline && fbMatchedBackup == null && url.isNotBlank() && key.isNotBlank()) {
                    withTimeoutOrNull(8_000L) {
                        runCatching {
                            val sbBackup = supabaseClient.downloadBackup(url, key, verifiedEmail).getOrNull()
                            if (sbBackup != null && !sbBackup.user.username.equals("admin", ignoreCase = true)) {
                                repository.restoreUserFromBackup(sbBackup)
                            }
                        }
                    }
                }

                val existingUser = repository.findUserByEmailOrUsernameNormalized(verifiedEmail)
                if (existingUser != null) {
                    _pendingGoogleSignUp.value = null
                    securityRepository.rateLimiter.recordSuccess(AuthRateLimiter.Scope.LOGIN, existingUser.username)
                    securityRepository.rateLimiter.recordSuccess(AuthRateLimiter.Scope.LOGIN, verifiedEmail)
                    _loginLockoutSeconds.value = 0L

                    if (existingUser.isDeactivated) {
                        val reason = existingUser.deactivationReason.ifBlank {
                            "Your account has been disabled due to suspicious activity. Please contact customer support."
                        }
                        val msg = "ACCOUNT DISABLED: $reason Please contact customer support for help."
                        if (fromSignUp) _signUpState.value = AuthState.Error(msg) else _loginState.value = AuthState.Error(msg)
                        return@launch
                    }

                    val isUserAdmin = isUserAdminAuthorized(existingUser.username)
                    val updateEnforced = isForceAppUpdateEnabled()
                    val isOutdated = isAppVersionOutdated(com.example.BuildConfig.VERSION_NAME, getRequiredAppVersion())
                    if (updateEnforced && isOutdated && !isUserAdmin) {
                        _outdatedVersionBlock.value = OutdatedVersionBlock(
                            localVersion = com.example.BuildConfig.VERSION_NAME,
                            requiredVersion = getRequiredAppVersion(),
                            downloadUrl = getUpdateDownloadUrl(),
                            message = getUpdateNoticeMessage()
                        )
                        val msg = "APP UPDATE REQUIRED: Version ${com.example.BuildConfig.VERSION_NAME} is out of date. Please download version ${getRequiredAppVersion()} from our website to continue."
                        if (fromSignUp) _signUpState.value = AuthState.Error(msg) else _loginState.value = AuthState.Error(msg)
                        return@launch
                    }

                    completeAuthenticatedLogin(
                        user = existingUser,
                        loginIdentifier = existingUser.username,
                        passwordRaw = null,
                        rememberMe = false
                    )
                    if (fromSignUp) {
                        _loginState.value = AuthState.Idle
                        _signUpState.value = AuthState.Success
                    }
                } else {
                    // Brand-new Google user -> open completion form for real full name, username, and backup password
                    val suggestedName = firebaseUser.displayName?.trim().orEmpty()
                    val suggestedUser = suggestUsernameFromEmail(verifiedEmail)
                    _pendingGoogleSignUp.value = PendingGoogleSignUp(
                        email = verifiedEmail,
                        suggestedFullName = suggestedName,
                        suggestedUsername = suggestedUser
                    )
                    _loginState.value = AuthState.Idle
                    _signUpState.value = AuthState.Idle
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                val safeMsg = com.example.diagnostics.AppErrorLogger.sanitizeAndLogIfTechnical(
                    context = getApplication(),
                    throwable = e,
                    category = com.example.diagnostics.ErrorCategory.UI_ACTION,
                    screenOrSource = "GoogleAuth"
                )
                if (fromSignUp) _signUpState.value = AuthState.Error(safeMsg) else _loginState.value = AuthState.Error(safeMsg)
                onError(safeMsg)
            }
        }
    }

    /**
     * Completes registration for a Google-verified user (no pattern challenge or email OTP required).
     * Requires real legal name, username, and a strong backup password in case Google Sign-In times out.
     */
    fun completeGoogleSignUp(
        username: String,
        passwordRaw: String,
        confirmPasswordRaw: String,
        fullName: String,
        agreedToTerms: Boolean,
        referralCodeUsed: String?
    ) {
        val pending = _pendingGoogleSignUp.value
        if (pending == null) {
            _signUpState.value = AuthState.Error("Google session expired. Please tap 'Continue with Google' again.")
            return
        }
        val validationError = validateSignUpFields(
            username = username,
            passwordRaw = passwordRaw,
            confirmPasswordRaw = confirmPasswordRaw,
            fullName = fullName,
            email = pending.email,
            agreedToTerms = agreedToTerms
        )
        if (validationError != null) {
            _signUpState.value = AuthState.Error(validationError)
            return
        }
        viewModelScope.launch {
            val cleanUsername = username.trim().removePrefix("@").lowercase()
            val cleanEmail = pending.email.trim().lowercase()
            if (checkIsEmailBannedAny(cleanEmail)) {
                runCatching { com.google.firebase.auth.FirebaseAuth.getInstance().signOut() }
                _pendingGoogleSignUp.value = null
                _signUpState.value = AuthState.Error(com.example.ui.face.BannedEmailCodec.BANNED_EMAIL_LOGIN_ERROR)
                return@launch
            }
            if (repository.getUserOneShot(cleanUsername) != null) {
                _signUpState.value = AuthState.Error("Username @$cleanUsername is already taken. Please choose another.")
                return@launch
            }
            if (repository.findUserByEmailOrUsernameNormalized(cleanEmail) != null) {
                _signUpState.value = AuthState.Error("An account already exists for $cleanEmail. Please sign in with Google.")
                return@launch
            }
            if (firebaseManager.isNetworkConnected()) {
                val cloudByEmail = withTimeoutOrNull(6_000L) {
                    firebaseManager.downloadUserBackup(cleanEmail).getOrNull()
                }
                if (cloudByEmail != null) {
                    _pendingGoogleSignUp.value = null
                    _signUpState.value = AuthState.Error("An account already exists for $cleanEmail. Please tap 'Continue with Google' on Login.")
                    return@launch
                }
                val cloudByUsername = withTimeoutOrNull(6_000L) {
                    firebaseManager.downloadUserBackup(cleanUsername).getOrNull()
                }
                if (cloudByUsername != null) {
                    _signUpState.value = AuthState.Error("Username @$cleanUsername is already registered. Please choose another.")
                    return@launch
                }
            }
            executeSignUpInternal(
                username = cleanUsername,
                passwordRaw = passwordRaw,
                fullName = fullName,
                email = cleanEmail,
                referralCodeUsed = referralCodeUsed,
                onCreated = { _pendingGoogleSignUp.value = null }
            )
        }
    }

    fun pushAllLocalDataToFirebase(showUiFeedback: Boolean = false, onResult: (Boolean, String) -> Unit = { _, _ -> }) {
        viewModelScope.launch {
            if (!firebaseManager.isVerifiedFirebaseAdmin()) {
                val msg = "Sign in with the verified admin Google account to push all data to Firebase."
                if (showUiFeedback && isCurrentUserAuthorizedForAdminNotifications()) {
                    _actionResult.emit(Result.failure(SecurityException(msg)))
                }
                onResult(false, msg)
                return@launch
            }
            try {
                // 1. Sync global plans & global admin settings
                val allPlans = repository.getAllPlansOneShot()
                if (allPlans.isNotEmpty()) {
                    val plansJson = plansListAdapter.toJson(allPlans)
                    firebaseManager.saveAdminSetting("global_investment_plans", plansJson)
                }
                syncGlobalSettingsToCloud()

                // 2. Upload all existing users and their portfolio data in bounded concurrent chunks
                val allUsers = repository.getAllUsersOneShot()
                var uploadCount = 0
                coroutineScope {
                    allUsers.chunked(10).forEach { chunk ->
                        val results = chunk.map { user ->
                            async(Dispatchers.IO) {
                                val backup = repository.getUserBackupData(user.username) ?: return@async false
                                firebaseManager.saveUserBackup(
                                    user.username,
                                    backup,
                                    forceFullSubcollectionSync = true
                                ).isSuccess
                            }
                        }.awaitAll()
                        uploadCount += results.count { it }
                    }
                }
                val msg = "Successfully synchronized $uploadCount user accounts, portfolios & admin settings to Firebase Firestore!"
                android.util.Log.d("FirebaseSync", msg)
                if (showUiFeedback && isCurrentUserAuthorizedForAdminNotifications()) {
                    _actionResult.emit(Result.success(msg))
                }
                onResult(true, msg)
            } catch (e: Exception) {
                val err = e.message ?: "Failed to push local data to Firebase."
                android.util.Log.w("FirebaseSync", "Could not push local data to Firebase: $e")
                if (showUiFeedback && isCurrentUserAuthorizedForAdminNotifications()) {
                    _actionResult.emit(Result.failure(e))
                }
                onResult(false, err)
            }
        }
    }

    fun pushAllLocalDataToSupabase(showUiFeedback: Boolean = false) {
        val url = getSupabaseUrl()
        val key = getSupabaseKey()
        if (url.isBlank() || key.isBlank()) return

        viewModelScope.launch {
            try {
                // 1. Sync global plans & global admin settings
                val allPlans = repository.getAllPlansOneShot()
                if (allPlans.isNotEmpty()) {
                    val plansJson = plansListAdapter.toJson(allPlans)
                    supabaseClient.saveSharedString(url, key, "global_investment_plans", plansJson)
                }
                syncGlobalSettingsToCloud()

                // 2. Upload all existing users and their portfolio data
                val allUsers = repository.getAllUsersOneShot()
                var uploadCount = 0
                for (user in allUsers) {
                    val backup = repository.getUserBackupData(user.username)
                    if (backup != null) {
                        val res = supabaseClient.saveBackup(url, key, user.username, backup)
                        val email = backup.user.email.trim().lowercase()
                        if (email.isNotBlank() && email != user.username) {
                            supabaseClient.saveBackup(url, key, email, backup)
                        }
                        if (res.isSuccess) uploadCount++
                    }
                }
                android.util.Log.d("ZeloxSupabase", "Migrated $uploadCount local users & portfolios to new Supabase database.")
                if (showUiFeedback && isCurrentUserAuthorizedForAdminNotifications()) {
                    _actionResult.emit(Result.success("Transferred $uploadCount local user accounts & system settings to your new Supabase database!"))
                }
            } catch (e: Exception) {
                android.util.Log.w("ZeloxSupabase", "Could not push local data to cloud: $e")
                if (showUiFeedback && isCurrentUserAuthorizedForAdminNotifications()) {
                    _actionResult.emit(Result.failure(e))
                }
            }
        }
    }

    fun testSupabaseAndSync(url: String, key: String) {
        if (url.isBlank() || key.isBlank()) {
            viewModelScope.launch {
                _actionResult.emit(Result.failure(Exception("Supabase URL and API Key cannot be blank.")))
            }
            return
        }
        viewModelScope.launch {
            val res = supabaseClient.testConnection(url, key)
            if (res.isSuccess) {
                saveSupabaseCredentials(url, key)
                _actionResult.emit(Result.success("Successfully Connected to Supabase Cloud!"))
                
                // If there's an active user sessions, immediately upload their local data!
                val active = _currentUsername.value
                if (active != null) {
                    val backup = repository.getUserBackupData(active)
                    if (backup != null) {
                        supabaseClient.saveBackup(url, key, active, backup)
                        val email = backup.user.email.trim().lowercase()
                        if (email.isNotBlank() && email != active) {
                            supabaseClient.saveBackup(url, key, email, backup)
                        }
                        _actionResult.emit(Result.success("Connected & synchronized local active portfolio to the cloud!"))
                    }
                }
            } else {
                val err = res.exceptionOrNull()?.message ?: ""
                if (err == "TABLE_MISSING") {
                    _actionResult.emit(Result.failure(Exception("Connected to Supabase, but the 'zelox_cloud_sync' table was not found. Please run the SQL setup script first in Supabase.")))
                } else {
                    _actionResult.emit(Result.failure(Exception("Connection failed: $err")))
                }
            }
        }
    }



    fun addNotification(title: String, description: String, category: String = "INFO", link: String = "") {
        val username = _currentUsername.value ?: return
        viewModelScope.launch {
            repository.addNotification(username, title, description, category, link)
        }
    }

    fun addGlobalNotification(title: String, description: String, link: String = "") {
        viewModelScope.launch {
            repository.addGlobalNotification(title, description, link)
        }
    }

    fun markNotificationAsRead(id: Int) {
        viewModelScope.launch {
            repository.markNotificationAsRead(id)
        }
    }

    fun markAllNotificationsAsRead() {
        val username = _currentUsername.value ?: return
        viewModelScope.launch {
            repository.markAllNotificationsAsRead(username)
        }
    }

    fun deleteNotification(id: Int) {
        viewModelScope.launch {
            repository.deleteNotification(id)
        }
    }

    fun clearNotifications() {
        val username = _currentUsername.value ?: return
        viewModelScope.launch {
            repository.clearNotifications(username)
        }
    }



    fun isChatbotBypassed(username: String): Boolean {
        return sharedPrefs.getBoolean("chatbot_bypassed_$username", false)
    }

    fun setChatbotBypassed(username: String, bypassed: Boolean) {
        sharedPrefs.edit().putBoolean("chatbot_bypassed_$username", bypassed).apply()
    }

    fun sendUserSupportMessage(messageText: String, mediaUrl: String? = null) {
        val username = _currentUsername.value ?: return
        viewModelScope.launch {
            val user = repository.getUserOneShot(username)
            val displayName = user?.fullName ?: username
            repository.addSupportMessage(username, "USER", displayName, messageText, mediaUrl)

            // Check if chatbot is bypassed/muted for this user
            val bypassed = isChatbotBypassed(username)
            if (!bypassed) {
                val queryLower = messageText.lowercase().trim()

                // 1. Check for human support handover keyword trigger
                val handoverKeywords = listOf(
                    "human", "admin", "agent", "person", "support agent", "live support",
                    "speak with a human", "chat with a human", "talk to human", "talk to agent",
                    "contact admin", "talk with admin", "speak with admin", "chat with admin"
                )

                val triggerHandover = handoverKeywords.any { queryLower.contains(it) }
                if (triggerHandover) {
                    setChatbotBypassed(username, true)
                    kotlinx.coroutines.delay(1000)
                    repository.addSupportMessage(
                        username,
                        "SYSTEM",
                        "🤖 Support Bot",
                        "Transferring you to a human support agent. I have notified the administration team. You will be connected directly. The chatbot is now offline for this session.",
                        null
                    )
                    repository.addSupportMessage(
                        username,
                        "SYSTEM",
                        "System Alert",
                        "⚠️ Chatbot bypassed. User requested direct human assistance. Please attend to this client.",
                        null
                    )
                } else if (queryLower == "hi" || queryLower == "hello" || queryLower == "hey" || queryLower == "help") {
                    kotlinx.coroutines.delay(1000)
                    repository.addSupportMessage(
                        username,
                        "SYSTEM",
                        "🤖 Support Bot",
                        "Hello! I am your automated support assistant. How can I help you today?\n\nYou can ask me about deposits, withdrawals, or tickets, or type **'chat with a human'** to connect directly to the administrators.",
                        null
                    )
                } else {
                    // 2. Perform FAQ keyword matching
                    val faqs = _systemFaqs.value
                    val match = findMatchingFaq(queryLower, faqs)
                    kotlinx.coroutines.delay(1000)
                    if (match != null) {
                        repository.addSupportMessage(
                            username,
                            "SYSTEM",
                            "🤖 Support Bot",
                            "Here is what I found regarding your question:\n\n${match.answer}\n\n_If you need further assistance or want to talk to an admin directly, type_ **'chat with a human'**.",
                            null
                        )
                    } else {
                        repository.addSupportMessage(
                            username,
                            "SYSTEM",
                            "🤖 Support Bot",
                            "I couldn't find a direct answer to that in our FAQs. Here are a few topics you can ask me about:\n- How to deposit / Process of deposits\n- What is the deposit processing time?\n- Withdrawal tax percentage / limits\n- Daily rewards / Chrono Spin tickets\n\nIf you want to connect directly to our administrative team, type **'chat with a human'** and I will hand over the chat.",
                            null
                        )
                    }
                }
            }
            backupActiveUserToSupabase()
        }
    }

    private fun findMatchingFaq(queryText: String, faqs: List<com.example.data.SystemFaq>): com.example.data.SystemFaq? {
        val normalizedQuery = queryText.lowercase()
            .replace(Regex("[^a-zA-Z0-9\\s]"), "")
            .trim()

        val queryWords = normalizedQuery.split("\\s+".toRegex())
            .filter { it.length > 2 }
            .filter { it !in listOf("the", "and", "how", "what", "where", "can", "you", "for", "with", "this", "that", "your", "does", "will", "from") }

        if (queryWords.isEmpty()) return null

        var bestFaq: com.example.data.SystemFaq? = null
        var maxScore = 0

        for (faq in faqs) {
            val qNorm = faq.question.lowercase().replace(Regex("[^a-zA-Z0-9\\s]"), "")
            val aNorm = faq.answer.lowercase().replace(Regex("[^a-zA-Z0-9\\s]"), "")

            var score = 0
            for (word in queryWords) {
                if (qNorm.contains(word)) {
                    score += 3
                } else if (aNorm.contains(word)) {
                    score += 1
                }
            }

            if (score > maxScore) {
                maxScore = score
                bestFaq = faq
            }
        }

        return if (maxScore >= 3) bestFaq else null
    }

    fun sendSystemSupportMessage(senderDisplayName: String, messageText: String) {
        val username = _currentUsername.value ?: return
        viewModelScope.launch {
            repository.addSupportMessage(username, "SYSTEM", senderDisplayName, messageText, null)
            backupActiveUserToSupabase()
        }
    }

    fun sendAdminSupportMessage(targetUsername: String, messageText: String, mediaUrl: String? = null) {
        viewModelScope.launch {
            setChatbotBypassed(targetUsername, true)
            repository.addSupportMessage(targetUsername, "ADMIN", "Customer Support", messageText, mediaUrl)
            backupUserToSupabase(targetUsername)
        }
    }

    fun markSupportMessagesAsReadByAdmin(username: String) {
        viewModelScope.launch {
            repository.markSupportMessagesAsReadByAdmin(username)
        }
    }

    fun markSupportMessagesAsReadByUser(username: String) {
        viewModelScope.launch {
            repository.markSupportMessagesAsReadByUser(username)
        }
    }

    fun deleteSupportMessage(id: Int) {
        viewModelScope.launch {
            val msg = repository.getSupportMessageById(id)
            repository.deleteSupportMessage(id)
            if (msg != null) {
                backupUserToSupabase(msg.username)
            }
        }
    }

    fun clearUserSupportMessages(username: String) {
        viewModelScope.launch {
            repository.clearSupportMessagesForUser(username)
            backupUserToSupabase(username)
        }
    }

    fun activateUserWithdrawal(username: String) {
        setUserWithdrawalActivation(username, true)
    }

    fun deactivateUserWithdrawal(username: String) {
        setUserWithdrawalActivation(username, false)
    }

    fun setUserWithdrawalActivation(username: String, activated: Boolean) {
        viewModelScope.launch {
            val clean = username.trim().lowercase()
            val user = repository.getUserOneShot(clean)
            if (user != null) {
                repository.updateUser(user.copy(isWithdrawalActivated = activated))
                backupUserToSupabase(clean, forceSyncActivationFlag = true)
                val statusText = if (activated) "activated" else "deactivated"
                _actionResult.emit(Result.success("Withdrawal status successfully $statusText for @${user.username}."))
            } else {
                _actionResult.emit(Result.failure(Exception("User @$username not found in database.")))
            }
        }
    }

    fun adminUnlinkUserTelegram(username: String, revokeWithdrawalActivation: Boolean = true) {
        viewModelScope.launch {
            val clean = username.trim().lowercase()
            val user = repository.getUserOneShot(clean)
            if (user == null) {
                _actionResult.emit(Result.failure(Exception("User @$username not found.")))
                return@launch
            }
            val oldTelegramId = user.boundTelegramId
            val updatedUser = user.copy(
                boundTelegramId = "",
                isWithdrawalActivated = if (revokeWithdrawalActivation) false else user.isWithdrawalActivated
            )
            repository.updateUser(updatedUser)
            val unlinkRes = firebaseManager.unlinkUserTelegramLock(
                username = clean,
                telegramId = oldTelegramId,
                revokeWithdrawalActivation = revokeWithdrawalActivation
            )
            backupUserToSupabase(clean, forceSyncActivationFlag = true)
            if (unlinkRes.isSuccess) {
                val msg = if (revokeWithdrawalActivation) {
                    "Unlinked Telegram ID & locked withdrawals for @${user.username}."
                } else {
                    "Unlinked Telegram ID for @${user.username}."
                }
                _actionResult.emit(Result.success(msg))
            } else {
                _actionResult.emit(
                    Result.failure(
                        Exception("Local Telegram link cleared, but cloud cleanup had an issue: ${unlinkRes.exceptionOrNull()?.message}")
                    )
                )
            }
        }
    }

    fun checkWithdrawalActivationStatus(onComplete: (Boolean) -> Unit = {}) {
        val active = _currentUsername.value?.trim()?.lowercase()
        if (active.isNullOrBlank()) {
            onComplete(false)
            return
        }
        if (_isCheckingActivationStatus.value) return
        _isCheckingActivationStatus.value = true
        viewModelScope.launch(Dispatchers.IO) {
            var isActivatedNow = false
            try {
                cloudSyncMutex.withLock {
                    val fbRes = firebaseManager.downloadUserBackup(active)
                    if (fbRes.isSuccess) {
                        val fbBackup = fbRes.getOrNull()
                        if (fbBackup != null) {
                            repository.restoreUserFromBackup(fbBackup)
                            isActivatedNow = fbBackup.user.isWithdrawalActivated
                            val updated = repository.getUserOneShot(active)
                            isActivatedNow = updated?.isWithdrawalActivated ?: isActivatedNow
                            val boundTg = updated?.boundTelegramId?.takeIf { it.isNotBlank() }
                                ?: fbBackup.user.boundTelegramId
                            if (isActivatedNow) {
                                val tgSuffix = if (boundTg.isNotBlank()) " (Telegram ID: $boundTg)" else ""
                                _actionResult.emit(Result.success("Withdrawal page activated!$tgSuffix"))
                            } else {
                                _actionResult.emit(
                                    Result.failure(
                                        Exception(
                                            "Not activated yet. Send ${TelegramActivationHelper.formatActivateCommand(active)} in our Telegram group, then tap Check Status again."
                                        )
                                    )
                                )
                            }
                        } else {
                            _actionResult.emit(
                                Result.failure(
                                    Exception("Cloud profile not found yet. Send ${TelegramActivationHelper.formatActivateCommand(active)} after syncing.")
                                )
                            )
                        }
                    } else {
                        _actionResult.emit(
                            Result.failure(
                                fbRes.exceptionOrNull() ?: Exception("Unable to verify activation status right now.")
                            )
                        )
                    }
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                _actionResult.emit(Result.failure(Exception("Status check failed: ${e.message ?: "Network error"}")))
            } finally {
                _isCheckingActivationStatus.value = false
                withContext(Dispatchers.Main) {
                    onComplete(isActivatedNow)
                }
            }
        }
    }

    fun refreshTelegramFraudLogs(showFeedback: Boolean = false) {
        if (_isLoadingTelegramFraudLogs.value) return
        _isLoadingTelegramFraudLogs.value = true
        viewModelScope.launch {
            try {
                val res = firebaseManager.downloadTelegramFraudLogs()
                if (res.isSuccess) {
                    val logs = res.getOrDefault(emptyList())
                    _telegramFraudLogs.value = logs
                    if (showFeedback) {
                        _actionResult.emit(Result.success("Loaded ${logs.size} Telegram fraud audit record(s)."))
                    }
                } else if (showFeedback) {
                    _actionResult.emit(
                        Result.failure(res.exceptionOrNull() ?: Exception("Failed to load Telegram fraud logs."))
                    )
                }
            } finally {
                _isLoadingTelegramFraudLogs.value = false
            }
        }
    }

    // --- Withdrawal Tax Settings System ---
    fun getWithdrawalTaxPercentage(): Double {
        return sharedPrefs.getFloat("withdrawal_tax_percentage", 5.0f).toDouble() // Default to 5.0%
    }

    fun saveWithdrawalTaxPercentage(pct: Double) {
        sharedPrefs.edit()
            .putFloat("withdrawal_tax_percentage", pct.toFloat())
            .apply()
        syncGlobalSettingsToCloud()
    }

    // Safe aggregated calculation of Total Asset Holdings Valuation
    val totalHoldingsValue: StateFlow<Double> = userHoldings.map { holdings ->
        holdings.sumOf { it.amount }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0.0)

    val totalNetWorth: StateFlow<Double> = combine(currentUser, totalHoldingsValue) { user, holdingsVal ->
        val cash = user?.cashBalance ?: 500.00
        cash + holdingsVal
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 500.00)

    // --- Action flows / state triggers ---
    private val _loginState = MutableStateFlow<AuthState>(AuthState.Idle)
    val loginState: StateFlow<AuthState> = _loginState.asStateFlow()

    private val _signUpState = MutableStateFlow<AuthState>(AuthState.Idle)
    val signUpState: StateFlow<AuthState> = _signUpState.asStateFlow()

    private val _emailOtpChallenge = MutableStateFlow<EmailOtpChallengeState?>(null)
    val emailOtpChallenge: StateFlow<EmailOtpChallengeState?> = _emailOtpChallenge.asStateFlow()

    private val _forgotPasswordState = MutableStateFlow(ForgotPasswordUiState())
    val forgotPasswordState: StateFlow<ForgotPasswordUiState> = _forgotPasswordState.asStateFlow()

    private val _forgotPasswordSuccessNotice = MutableStateFlow<String?>(null)
    val forgotPasswordSuccessNotice: StateFlow<String?> = _forgotPasswordSuccessNotice.asStateFlow()

    private val _pendingGoogleSignUp = MutableStateFlow<PendingGoogleSignUp?>(null)
    val pendingGoogleSignUp: StateFlow<PendingGoogleSignUp?> = _pendingGoogleSignUp.asStateFlow()

    fun clearPendingGoogleSignUp() {
        _pendingGoogleSignUp.value = null
    }

    fun isVerifiedGoogleAdmin(): Boolean = firebaseManager.isVerifiedFirebaseAdmin()

    private var forgotPasswordInternalEmail: String? = null
    private var forgotPasswordInternalFullName: String? = null

    // --- Remember Me Preferences ---

    private val _loginLockoutSeconds = MutableStateFlow(0L)
    val loginLockoutSeconds: StateFlow<Long> = _loginLockoutSeconds.asStateFlow()

    fun refreshLoginLockout(identifier: String) {
        val clean = identifier.trim().removePrefix("@").lowercase()
        _loginLockoutSeconds.value = if (clean.isBlank()) {
            0L
        } else {
            securityRepository.rateLimiter.getRemainingLockSeconds(AuthRateLimiter.Scope.LOGIN, clean)
        }
    }

    fun getSavedLogin(): Pair<String, String>? {
        if (!securityRepository.isRememberMeEnabled()) return null
        val identifier = securityRepository.getSavedIdentifier()
        val pass = securityRepository.getSavedPassword()
        return if (identifier.isNotBlank() && pass.isNotBlank() && !PasswordHasher.isHashed(pass)) {
            Pair(identifier, pass)
        } else {
            null
        }
    }

    fun saveLogin(identifier: String, pass: String, remember: Boolean) {
        if (!remember || PasswordHasher.isHashed(pass)) {
            clearSavedLogin()
            return
        }
        securityRepository.setSavedLogin(identifier, pass, remember = true)
    }

    fun clearSavedLogin() {
        securityRepository.clearSavedLogin()
        sharedPrefs.edit()
            .remove("remember_me")
            .remove("saved_identifier")
            .remove("saved_pass")
            .apply()
    }

    // --- Core Operations ---
    fun login(username: String, passwordRaw: String, rememberMe: Boolean = false) {
        if (!SessionGuard.canProceedWithAuthentication(_isCookiesAccepted.value)) {
            _loginState.value = AuthState.Error(SessionGuard.COOKIE_GATE_REQUIRED_ERROR)
            return
        }
        if (username.isBlank() || passwordRaw.isBlank()) {
            _loginState.value = AuthState.Error("Email/Username and password cannot be empty.")
            return
        }
        val cleanKey = username.trim().removePrefix("@").lowercase()
        val gate = securityRepository.rateLimiter.checkAllowed(AuthRateLimiter.Scope.LOGIN, cleanKey)
        if (!gate.allowed) {
            _loginLockoutSeconds.value = gate.remainingLockSeconds
            _loginState.value = AuthState.Error(gate.message ?: "Too many attempts. Please wait before trying again.")
            return
        }
        securityRepository.rateLimiter.recordAttemptStarted(AuthRateLimiter.Scope.LOGIN, cleanKey)
        _loginState.value = AuthState.Loading
        viewModelScope.launch {
            try {
                val cleanUsername = username.trim().removePrefix("@").lowercase()
                if (isEmailFraudBannedLocally(cleanUsername)) {
                    _loginState.value = AuthState.Error(com.example.ui.face.BannedEmailCodec.BANNED_EMAIL_LOGIN_ERROR)
                    return@launch
                }
                val isOnline = firebaseManager.isNetworkConnected()
                if (!isOnline) {
                    val hasLocalUser = repository.getUserOneShot(cleanUsername) != null ||
                        repository.getUserByEmailOneShot(cleanUsername) != null
                    if (!hasLocalUser) {
                        _loginState.value = AuthState.Error(NetworkTimeoutConfig.OFFLINE_MESSAGE)
                        return@launch
                    }
                }

                val url = getSupabaseUrl()
                val key = getSupabaseKey()

                // 1. Try automatic Firebase Firestore cloud check and restoration (bounded so slow network never blocks local login)
                var fbLoginUser: User? = null
                var fbAuthRequired = false
                var fbPermissionDenied = false
                if (isOnline) {
                    withTimeoutOrNull(8_000L) {
                        try {
                            android.util.Log.d("FirebaseSync", "Checking Firebase Firestore cloud restore for username/email: $cleanUsername")
                            val fbBackupRes = firebaseManager.downloadUserBackup(cleanUsername)
                            if (fbBackupRes.isSuccess) {
                                val fbBackup = fbBackupRes.getOrNull()
                                if (fbBackup != null) {
                                    fbLoginUser = fbBackup.user
                                    repository.restoreUserFromBackup(fbBackup)
                                    android.util.Log.d("FirebaseSync", "Successfully downloaded cloud backup and restored user local data from Firebase: balance=${fbBackup.user.cashBalance}, refBal=${fbBackup.user.referralBalance}, txs=${fbBackup.transactions.size}")
                                }
                            } else {
                                val err = fbBackupRes.exceptionOrNull()
                                if (err is SecurityException) {
                                    if (!firebaseManager.isFirebaseSignedIn()) {
                                        fbAuthRequired = true
                                    } else {
                                        fbPermissionDenied = true
                                    }
                                }
                                android.util.Log.w("FirebaseSync", "Firebase user check note: ${err?.message}")
                            }
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (e: Exception) {
                            android.util.Log.w("FirebaseSync", "Exception during Firebase login restore: $e")
                        }
                    }
                }

                // 2. Try secondary Supabase cloud check if configured and online (bounded separately)
                if (isOnline && url.isNotBlank() && key.isNotBlank()) {
                    withTimeoutOrNull(8_000L) {
                        try {
                            android.util.Log.d("ZeloxSupabase", "Checking cloud restore for username/email: $cleanUsername")
                            val remoteBackupRes = supabaseClient.downloadBackup(url, key, cleanUsername)
                            if (remoteBackupRes.isSuccess) {
                                val backup = remoteBackupRes.getOrNull()
                                if (backup != null) {
                                    val reconciledBackup = if (
                                        fbLoginUser != null &&
                                        fbLoginUser.boundTelegramId.isNotBlank() &&
                                        backup.user.boundTelegramId.isBlank()
                                    ) {
                                        backup.copy(
                                            user = backup.user.copy(
                                                isWithdrawalActivated = fbLoginUser.isWithdrawalActivated,
                                                boundTelegramId = fbLoginUser.boundTelegramId
                                            )
                                        )
                                    } else {
                                        backup
                                    }
                                    repository.restoreUserFromBackup(reconciledBackup)
                                    android.util.Log.d("ZeloxSupabase", "Successfully downloaded cloud backup and restored user local data.")
                                }
                            } else {
                                val err = remoteBackupRes.exceptionOrNull()?.message ?: ""
                                android.util.Log.w("ZeloxSupabase", "Cloud restoration skipped or unavailable: $err")
                            }
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (e: Exception) {
                            android.util.Log.w("ZeloxSupabase", "Exception during Supabase login restore: $e")
                        }
                    }
                }

                val localExistingUser = repository.findUserByEmailOrUsernameNormalized(cleanUsername)

                withTimeout(NetworkTimeoutConfig.DEFAULT_TIMEOUT_MS) {
                    val user = repository.verifyLogin(cleanUsername, passwordRaw)
                    if (user != null) {
                        if (checkIsEmailBannedAny(user.email)) {
                            _loginState.value = AuthState.Error(com.example.ui.face.BannedEmailCodec.BANNED_EMAIL_LOGIN_ERROR)
                            return@withTimeout
                        }
                        securityRepository.rateLimiter.recordSuccess(AuthRateLimiter.Scope.LOGIN, cleanUsername)
                        _loginLockoutSeconds.value = 0L
                        if (user.isDeactivated) {
                            val reason = if (user.deactivationReason.isNotBlank()) user.deactivationReason else "Your account has been disabled due to suspicious activity. Please contact customer support."
                            _loginState.value = AuthState.Error("ACCOUNT DISABLED: $reason Please contact customer support for help.")
                            return@withTimeout
                        }

                        // Check Forced Version Gate & Admin OTP exemption (strictly main "admin" and explicitly appointed admins,
                        // never inherited from a cached Google session on the same device).
                        val isOtpExemptAdmin = isPasswordLoginOtpExemptAdmin(user.username)
                        val isUserAdmin = isOtpExemptAdmin
                        val updateEnforced = isForceAppUpdateEnabled()
                        val isOutdated = isAppVersionOutdated(com.example.BuildConfig.VERSION_NAME, getRequiredAppVersion())
                        if (updateEnforced && isOutdated && !isUserAdmin) {
                            _outdatedVersionBlock.value = OutdatedVersionBlock(
                                localVersion = com.example.BuildConfig.VERSION_NAME,
                                requiredVersion = getRequiredAppVersion(),
                                downloadUrl = getUpdateDownloadUrl(),
                                message = getUpdateNoticeMessage()
                            )
                            _loginState.value = AuthState.Error("APP UPDATE REQUIRED: Version ${com.example.BuildConfig.VERSION_NAME} is out of date. Please download version ${getRequiredAppVersion()} from our website to continue.")
                            return@withTimeout
                        }

                        // No OTP required on normal username/password or new-device logins;
                        // proceed straight into the authenticated session.
                        completeAuthenticatedLogin(
                            user = user,
                            loginIdentifier = cleanUsername,
                            passwordRaw = passwordRaw,
                            rememberMe = rememberMe
                        )
                    } else if (localExistingUser != null && localExistingUser.passwordHash.isEmpty()) {
                        _loginState.value = AuthState.Error(
                            "This account does not have a password configured yet. Please use Forgot Password or sign in with Google."
                        )
                    } else if (localExistingUser == null && fbAuthRequired) {
                        _loginState.value = AuthState.Error(
                            "Account @$cleanUsername is not saved on this device yet. Tap 'Continue with Google' below to load your cloud account, then sign in."
                        )
                    } else if (localExistingUser == null && fbPermissionDenied) {
                        _loginState.value = AuthState.Error(
                            "Unable to load @$cleanUsername from the cloud with the connected Google account. Connect the same verified email used on your Zelox account."
                        )
                    } else {
                        val outcome = securityRepository.rateLimiter.recordFailure(
                            scope = AuthRateLimiter.Scope.LOGIN,
                            identifier = cleanUsername,
                            actionLabel = "email/username or password"
                        )
                        _loginLockoutSeconds.value = outcome.remainingLockSeconds
                        _loginState.value = AuthState.Error(outcome.message)
                    }
                }
            } catch (_: TimeoutCancellationException) {
                _loginState.value = AuthState.Error(NetworkTimeoutConfig.TIMEOUT_MESSAGE)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                val safeMsg = com.example.diagnostics.AppErrorLogger.sanitizeAndLogIfTechnical(
                    context = getApplication(),
                    throwable = e,
                    category = com.example.diagnostics.ErrorCategory.UI_ACTION,
                    screenOrSource = "Login"
                )
                _loginState.value = AuthState.Error(safeMsg)
            }
        }
    }

    private suspend fun completeAuthenticatedLogin(
        user: User,
        loginIdentifier: String,
        passwordRaw: String?,
        rememberMe: Boolean
    ) {
        val resolvedIp = IpTracker.getIpAddress()
        repository.updateUserIpAndLogin(user.username, resolvedIp)

        markDeviceTrustedForUser(user.username)
        if (passwordRaw != null) {
            saveLogin(loginIdentifier, passwordRaw, rememberMe)
        } else if (!rememberMe) {
            clearSavedLogin()
        }
        persistActiveSession(user.username)
        sharedPrefs.edit()
            .putString(com.example.notifications.AlertPayloadHelper.KEY_LAST_ACTIVE_USERNAME, user.username)
            .apply()
        com.example.notifications.ZeloxFirebaseInitializer.subscribeToGlobalAlertsTopic(getApplication())
        com.example.notifications.AlertSyncWorker.schedulePeriodic(getApplication())
        triggerPopupNoticeRefresh()
        repository.logCurrentPortfolioHistory(user.username, user.cashBalance)

        // Sync latest global settings, plans & reward missions in background without delaying user experience
        viewModelScope.launch {
            syncGlobalPlansFromCloudSuspend()
            syncGlobalMissionsFromCloudSuspend()
            syncGlobalSettingsFromCloudSuspend()
        }

        _loginState.value = AuthState.Success

        // Real-time automatic individual ROI calculation and crediting on login
        checkAndApplyIndividualUserRoi(user.username)

        backupActiveUserToSupabase()
    }

    fun setSignUpError(message: String) {
        _signUpState.value = AuthState.Error(message)
    }

    private fun validateSignUpFields(
        username: String,
        passwordRaw: String,
        confirmPasswordRaw: String,
        fullName: String,
        email: String,
        agreedToTerms: Boolean
    ): String? {
        val passwordError = ForgotPasswordHelper.validateStrongPassword(passwordRaw)
        val usernameError = ReservedUsernamePolicy.validateNewUsername(username)
        return when {
            !SessionGuard.canProceedWithAuthentication(_isCookiesAccepted.value) -> SessionGuard.COOKIE_GATE_REQUIRED_ERROR
            fullName.isBlank() || !WithdrawalProfilePolicy.hasValidAccountHolderName(fullName) -> WithdrawalProfilePolicy.REAL_NAME_VALIDATION_ERROR
            email.isBlank() || !EmailOtpConfig.isValidEmailFormat(email) -> "Please enter a valid email address."
            usernameError != null -> usernameError
            passwordError != null -> passwordError
            passwordRaw != confirmPasswordRaw -> "Passwords do not match. Please re-type your password."
            !agreedToTerms -> "Please agree to the Zelox terms and policies to create your account."
            else -> null
        }
    }

    fun initiateSignUpWithOtp(
        username: String,
        passwordRaw: String,
        confirmPasswordRaw: String,
        fullName: String,
        email: String,
        agreedToTerms: Boolean,
        referralCodeUsed: String?
    ) {
        val validationError = validateSignUpFields(
            username = username,
            passwordRaw = passwordRaw,
            confirmPasswordRaw = confirmPasswordRaw,
            fullName = fullName,
            email = email,
            agreedToTerms = agreedToTerms
        )
        if (validationError != null) {
            _signUpState.value = AuthState.Error(validationError)
            return
        }

        if (!isSignUpEmailOtpEnabled()) {
            signUp(
                username = username,
                passwordRaw = passwordRaw,
                confirmPasswordRaw = confirmPasswordRaw,
                fullName = fullName,
                email = email,
                agreedToTerms = agreedToTerms,
                referralCodeUsed = referralCodeUsed
            )
            return
        }

        val cleanUsername = username.trim().removePrefix("@").lowercase()
        val cleanEmail = email.trim().lowercase()
        val cleanFullName = WithdrawalProfilePolicy.normalizeAccountHolderName(fullName)

        if (!firebaseManager.isNetworkConnected()) {
            _signUpState.value = AuthState.Error(NetworkTimeoutConfig.OFFLINE_MESSAGE)
            return
        }

        _signUpState.value = AuthState.Loading
        viewModelScope.launch {
            try {
                withTimeout(NetworkTimeoutConfig.DEFAULT_TIMEOUT_MS) {
                    // Pre-checks before sending OTP so we don't spend Brevo quota on duplicate/invalid accounts
                    val (isRestricted, restrictionReason) = firebaseManager.checkIsCredentialRestricted(cleanUsername, cleanEmail)
                    if (isRestricted) {
                        _signUpState.value = AuthState.Error(restrictionReason.ifBlank { "This username or email cannot be used." })
                        return@withTimeout
                    }

                    if (repository.getUserOneShot(cleanUsername) != null) {
                        _signUpState.value = AuthState.Error("Username @$cleanUsername is already registered.")
                        return@withTimeout
                    }
                    if (repository.getUserByEmailOneShot(cleanEmail) != null) {
                        _signUpState.value = AuthState.Error("Email address $cleanEmail is already registered.")
                        return@withTimeout
                    }

                    val cloudUserByUsername = firebaseManager.downloadUserBackup(cleanUsername).getOrNull()
                    if (cloudUserByUsername != null) {
                        _signUpState.value = AuthState.Error("Username @$cleanUsername is already registered.")
                        return@withTimeout
                    }
                    val cloudUserByEmail = firebaseManager.downloadUserBackup(cleanEmail).getOrNull()
                    if (cloudUserByEmail != null) {
                        _signUpState.value = AuthState.Error("Email address $cleanEmail is already registered.")
                        return@withTimeout
                    }

                    val refResolution = resolveReferralCodeBeforeSignUp(referralCodeUsed)
                    if (!refResolution.isValid) {
                        _signUpState.value = AuthState.Error("The invite code you entered is not valid.")
                        return@withTimeout
                    }

                    val sendRes = emailOtpClient.sendOtp(
                        email = cleanEmail,
                        purpose = EmailOtpConfig.OtpPurpose.SIGNUP,
                        username = cleanUsername,
                        fullName = cleanFullName
                    )
                    if (sendRes.isSuccess) {
                        val resBody = sendRes.getOrNull()
                        val cooldownSec = (resBody?.cooldownSeconds ?: EmailOtpConfig.DEFAULT_COOLDOWN_SECONDS)
                            .coerceAtLeast(15)
                        val masked = EmailOtpConfig.maskEmail(cleanEmail)
                        _emailOtpChallenge.value = EmailOtpChallengeState(
                            purpose = EmailOtpConfig.OtpPurpose.SIGNUP,
                            email = cleanEmail,
                            maskedEmail = masked,
                            username = cleanUsername,
                            fullName = cleanFullName,
                            passwordRaw = passwordRaw,
                            confirmPasswordRaw = confirmPasswordRaw,
                            agreedToTerms = agreedToTerms,
                            referralCodeUsed = referralCodeUsed?.trim()?.takeIf { it.isNotBlank() },
                            infoMessage = resBody?.message?.takeIf { it.isNotBlank() }
                                ?: "Enter the 6-digit verification code sent to $masked.",
                            cooldownUntilMs = System.currentTimeMillis() + (cooldownSec * 1000L)
                        )
                        _signUpState.value = AuthState.Idle
                    } else {
                        val safeMsg = com.example.diagnostics.AppErrorLogger.sanitizeAndLogIfTechnical(
                            context = getApplication(),
                            throwable = sendRes.exceptionOrNull(),
                            rawMessage = sendRes.exceptionOrNull()?.message,
                            category = com.example.diagnostics.ErrorCategory.UI_ACTION,
                            screenOrSource = "SignUp.EmailOtp"
                        )
                        _signUpState.value = AuthState.Error(safeMsg)
                    }
                }
            } catch (_: TimeoutCancellationException) {
                _signUpState.value = AuthState.Error(NetworkTimeoutConfig.TIMEOUT_MESSAGE)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                val safeMsg = com.example.diagnostics.AppErrorLogger.sanitizeAndLogIfTechnical(
                    context = getApplication(),
                    throwable = e,
                    category = com.example.diagnostics.ErrorCategory.UI_ACTION,
                    screenOrSource = "SignUp.EmailOtp"
                )
                _signUpState.value = AuthState.Error(safeMsg)
            }
        }
    }

    fun verifyEmailOtpChallenge(code: String) {
        val challenge = _emailOtpChallenge.value ?: return
        val cleanCode = code.trim()
        if (!EmailOtpConfig.isValidOtpFormat(cleanCode)) {
            _emailOtpChallenge.value = challenge.copy(
                errorMessage = "Please enter the 6-digit code from your email."
            )
            return
        }

        if (!firebaseManager.isNetworkConnected()) {
            _emailOtpChallenge.value = challenge.copy(
                errorMessage = NetworkTimeoutConfig.OFFLINE_MESSAGE
            )
            return
        }

        _emailOtpChallenge.value = challenge.copy(
            isVerifying = true,
            errorMessage = null
        )

        viewModelScope.launch {
            val verifyRes = try {
                withTimeout(NetworkTimeoutConfig.DEFAULT_TIMEOUT_MS) {
                    emailOtpClient.verifyOtp(
                        email = challenge.email,
                        purpose = challenge.purpose,
                        code = cleanCode,
                        username = challenge.username
                    )
                }
            } catch (_: TimeoutCancellationException) {
                _emailOtpChallenge.value = _emailOtpChallenge.value?.copy(
                    isVerifying = false,
                    errorMessage = NetworkTimeoutConfig.TIMEOUT_MESSAGE
                )
                return@launch
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                _emailOtpChallenge.value = _emailOtpChallenge.value?.copy(
                    isVerifying = false,
                    errorMessage = e.message ?: "Could not verify the code. Please try again."
                )
                return@launch
            }

            if (verifyRes.isFailure) {
                val errMsg = verifyRes.exceptionOrNull()?.message
                    ?: "Invalid or expired verification code."
                _emailOtpChallenge.value = _emailOtpChallenge.value?.copy(
                    isVerifying = false,
                    errorMessage = errMsg
                )
                return@launch
            }

            when (challenge.purpose) {
                EmailOtpConfig.OtpPurpose.SIGNUP -> {
                    markDeviceTrustedForUser(challenge.username)
                    _emailOtpChallenge.value = null
                    executeSignUpInternal(
                        username = challenge.username,
                        passwordRaw = challenge.passwordRaw,
                        fullName = challenge.fullName,
                        email = challenge.email,
                        referralCodeUsed = challenge.referralCodeUsed
                    )
                }
                EmailOtpConfig.OtpPurpose.LOGIN_NEW_DEVICE -> {
                    markDeviceTrustedForUser(challenge.username)
                    _emailOtpChallenge.value = null
                    _loginState.value = AuthState.Loading
                    try {
                        withTimeout(NetworkTimeoutConfig.DEFAULT_TIMEOUT_MS) {
                            val user = repository.getUserOneShot(challenge.username)
                                ?: repository.getUserByEmailOneShot(challenge.email)
                            if (user != null) {
                                completeAuthenticatedLogin(
                                    user = user,
                                    loginIdentifier = challenge.username,
                                    passwordRaw = null,
                                    rememberMe = challenge.rememberMe
                                )
                            } else {
                                _loginState.value = AuthState.Error("Your session expired. Please sign in again.")
                            }
                        }
                    } catch (_: TimeoutCancellationException) {
                        _loginState.value = AuthState.Error(NetworkTimeoutConfig.TIMEOUT_MESSAGE)
                    } catch (ce: CancellationException) {
                        throw ce
                    }
                }
                EmailOtpConfig.OtpPurpose.ADMIN_TEST -> {
                    _emailOtpChallenge.value = null
                }
            }
        }
    }

    fun resendEmailOtpChallenge() {
        val challenge = _emailOtpChallenge.value ?: return
        if (challenge.isSending || challenge.isVerifying) return

        val remainingMs = challenge.cooldownUntilMs - System.currentTimeMillis()
        if (remainingMs > 0L) {
            val secs = ((remainingMs + 999L) / 1000L).toInt()
            _emailOtpChallenge.value = challenge.copy(
                errorMessage = "Please wait ${secs}s before requesting another code."
            )
            return
        }

        if (!firebaseManager.isNetworkConnected()) {
            _emailOtpChallenge.value = challenge.copy(
                errorMessage = NetworkTimeoutConfig.OFFLINE_MESSAGE
            )
            return
        }

        _emailOtpChallenge.value = challenge.copy(
            isSending = true,
            errorMessage = null,
            infoMessage = "Sending a fresh 6-digit code to ${challenge.maskedEmail}..."
        )

        viewModelScope.launch {
            val sendRes = try {
                withTimeout(NetworkTimeoutConfig.DEFAULT_TIMEOUT_MS) {
                    emailOtpClient.sendOtp(
                        email = challenge.email,
                        purpose = challenge.purpose,
                        username = challenge.username,
                        fullName = challenge.fullName
                    )
                }
            } catch (_: TimeoutCancellationException) {
                _emailOtpChallenge.value = _emailOtpChallenge.value?.copy(
                    isSending = false,
                    errorMessage = NetworkTimeoutConfig.TIMEOUT_MESSAGE
                )
                return@launch
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                _emailOtpChallenge.value = _emailOtpChallenge.value?.copy(
                    isSending = false,
                    errorMessage = e.message ?: "Failed to resend verification code."
                )
                return@launch
            }
            if (sendRes.isSuccess) {
                val resBody = sendRes.getOrNull()
                val cooldownSec = (resBody?.cooldownSeconds ?: EmailOtpConfig.DEFAULT_COOLDOWN_SECONDS)
                    .coerceAtLeast(15)
                _emailOtpChallenge.value = _emailOtpChallenge.value?.copy(
                    isSending = false,
                    errorMessage = null,
                    infoMessage = resBody?.message?.takeIf { it.isNotBlank() }
                        ?: "A new 6-digit code was sent to ${challenge.maskedEmail}.",
                    cooldownUntilMs = System.currentTimeMillis() + (cooldownSec * 1000L)
                )
            } else {
                _emailOtpChallenge.value = _emailOtpChallenge.value?.copy(
                    isSending = false,
                    errorMessage = sendRes.exceptionOrNull()?.message
                        ?: "Failed to resend verification code."
                )
            }
        }
    }

    fun dismissEmailOtpChallenge() {
        _emailOtpChallenge.value = null
    }

    // --- Forgot Password Recovery Flow (Username -> Full Name -> Email OTP -> New Password) ---

    fun openForgotPasswordDialog(prefillUsername: String = "") {
        forgotPasswordInternalEmail = null
        forgotPasswordInternalFullName = null
        _forgotPasswordSuccessNotice.value = null
        val candidate = if (prefillUsername.contains("@") && !prefillUsername.trim().startsWith("@")) {
            ""
        } else {
            ForgotPasswordHelper.normalizeUsername(prefillUsername)
        }
        _forgotPasswordState.value = ForgotPasswordUiState(
            isOpen = true,
            step = ForgotPasswordStep.ENTER_USERNAME,
            username = candidate
        )
    }

    fun dismissForgotPasswordDialog() {
        val current = _forgotPasswordState.value
        if (current.isLoading || current.isResendingOtp) return
        forgotPasswordInternalEmail = null
        forgotPasswordInternalFullName = null
        _forgotPasswordState.value = ForgotPasswordUiState(isOpen = false)
    }

    fun clearForgotPasswordSuccessNotice() {
        _forgotPasswordSuccessNotice.value = null
    }

    fun backForgotPasswordStep() {
        val current = _forgotPasswordState.value
        if (!current.isOpen || current.isLoading || current.isResendingOtp) return
        when (current.step) {
            ForgotPasswordStep.ENTER_USERNAME -> dismissForgotPasswordDialog()
            ForgotPasswordStep.VERIFY_FULL_NAME,
            ForgotPasswordStep.VERIFY_FACE -> {
                forgotPasswordInternalEmail = null
                forgotPasswordInternalFullName = null
                _forgotPasswordState.value = ForgotPasswordUiState(
                    isOpen = true,
                    step = ForgotPasswordStep.ENTER_USERNAME,
                    username = current.username
                )
            }
            ForgotPasswordStep.VERIFY_OTP -> {
                val hasFace = current.expectedFaceSignature.isNotBlank()
                _forgotPasswordState.value = current.copy(
                    step = if (hasFace) ForgotPasswordStep.VERIFY_FACE else ForgotPasswordStep.VERIFY_FULL_NAME,
                    maskedEmail = "",
                    errorMessage = null,
                    infoMessage = if (hasFace) {
                        "Complete the quick face verification check for @${current.username}."
                    } else {
                        "Enter the Full Identification Name used to open @${current.username}."
                    },
                    cooldownUntilMs = 0L,
                    isOtpVerified = false
                )
            }
            ForgotPasswordStep.SET_NEW_PASSWORD -> {
                forgotPasswordInternalEmail = null
                forgotPasswordInternalFullName = null
                _forgotPasswordState.value = ForgotPasswordUiState(
                    isOpen = true,
                    step = ForgotPasswordStep.ENTER_USERNAME,
                    username = current.username,
                    infoMessage = "Restarted recovery verification for your security."
                )
            }
        }
    }

    fun lookupUsernameForPasswordReset(rawUsername: String) {
        if (!SessionGuard.canProceedWithAuthentication(_isCookiesAccepted.value)) {
            _forgotPasswordState.value = _forgotPasswordState.value.copy(
                errorMessage = SessionGuard.COOKIE_GATE_REQUIRED_ERROR
            )
            return
        }
        val trimmedRaw = rawUsername.trim()
        if (trimmedRaw.isBlank()) {
            _forgotPasswordState.value = _forgotPasswordState.value.copy(
                errorMessage = "Please enter your account username."
            )
            return
        }
        if (trimmedRaw.contains("@") && !trimmedRaw.startsWith("@")) {
            _forgotPasswordState.value = _forgotPasswordState.value.copy(
                errorMessage = "Please enter your username (not your email address)."
            )
            return
        }
        val cleanUsername = ForgotPasswordHelper.normalizeUsername(trimmedRaw)
        if (cleanUsername.isBlank()) {
            _forgotPasswordState.value = _forgotPasswordState.value.copy(
                errorMessage = "Please enter a valid username."
            )
            return
        }
        if (cleanUsername == "admin" || isPasswordLoginOtpExemptAdmin(cleanUsername)) {
            _forgotPasswordState.value = _forgotPasswordState.value.copy(
                errorMessage = "Administrator accounts sign in with Google. Close this dialog and tap 'Continue with Google' using your admin email."
            )
            return
        }
        val fpGate = securityRepository.rateLimiter.checkAllowed(AuthRateLimiter.Scope.FORGOT_PASSWORD, cleanUsername)
        if (!fpGate.allowed) {
            _forgotPasswordState.value = _forgotPasswordState.value.copy(
                errorMessage = fpGate.message ?: "Too many attempts. Please wait before trying again."
            )
            return
        }
        securityRepository.rateLimiter.recordAttemptStarted(AuthRateLimiter.Scope.FORGOT_PASSWORD, cleanUsername)

        _forgotPasswordState.value = _forgotPasswordState.value.copy(
            username = cleanUsername,
            isLoading = true,
            errorMessage = null,
            infoMessage = null
        )

        viewModelScope.launch {
            try {
                // Attempt cloud restoration first in case user is recovering on a new device
                var fbUser: User? = null
                try {
                    val fbRes = firebaseManager.downloadUserBackup(cleanUsername)
                    val fbBackup = fbRes.getOrNull()
                    if (fbBackup != null && fbBackup.user.username.equals(cleanUsername, ignoreCase = true)) {
                        fbUser = fbBackup.user
                        repository.restoreUserFromBackup(fbBackup)
                    }
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                }

                val url = getSupabaseUrl()
                val key = getSupabaseKey()
                if (url.isNotBlank() && key.isNotBlank()) {
                    try {
                        val sbRes = supabaseClient.downloadBackup(url, key, cleanUsername)
                        val sbBackup = sbRes.getOrNull()
                        if (sbBackup != null && sbBackup.user.username.equals(cleanUsername, ignoreCase = true)) {
                            val reconciled = if (
                                fbUser != null &&
                                fbUser.boundTelegramId.isNotBlank() &&
                                sbBackup.user.boundTelegramId.isBlank()
                            ) {
                                sbBackup.copy(
                                    user = sbBackup.user.copy(
                                        isWithdrawalActivated = fbUser.isWithdrawalActivated,
                                        boundTelegramId = fbUser.boundTelegramId
                                    )
                                )
                            } else {
                                sbBackup
                            }
                            repository.restoreUserFromBackup(reconciled)
                        }
                    } catch (e: Exception) {
                        if (e is kotlinx.coroutines.CancellationException) throw e
                    }
                }

                val user = repository.findUserByUsernameNormalized(cleanUsername)
                when {
                    user == null -> {
                        _forgotPasswordState.value = _forgotPasswordState.value.copy(
                            isLoading = false,
                            errorMessage = "No account found for username @$cleanUsername. Check the spelling and try again."
                        )
                    }
                    user.isDeactivated -> {
                        _forgotPasswordState.value = _forgotPasswordState.value.copy(
                            isLoading = false,
                            errorMessage = "This account is deactivated. Please contact customer support."
                        )
                    }
                    !EmailOtpConfig.isValidEmailFormat(user.email) || user.fullName.isBlank() -> {
                        _forgotPasswordState.value = _forgotPasswordState.value.copy(
                            isLoading = false,
                            errorMessage = "Recovery details are incomplete for this account. Please contact customer support."
                        )
                    }
                    else -> {
                        forgotPasswordInternalEmail = user.email.trim().lowercase()
                        forgotPasswordInternalFullName = user.fullName
                        val hasFaceRegistered = user.faceSignature.isNotBlank()
                        _forgotPasswordState.value = ForgotPasswordUiState(
                            isOpen = true,
                            step = if (hasFaceRegistered) ForgotPasswordStep.VERIFY_FACE else ForgotPasswordStep.VERIFY_FULL_NAME,
                            username = user.username,
                            isLoading = false,
                            expectedFaceSignature = user.faceSignature,
                            infoMessage = if (hasFaceRegistered) {
                                "Complete 2 quick live face checks to verify @${user.username}."
                            } else {
                                "Enter the Full Identification Name used when opening @${user.username}, or contact support on Telegram."
                            }
                        )
                    }
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                val safeMsg = com.example.diagnostics.AppErrorLogger.sanitizeAndLogIfTechnical(
                    context = getApplication(),
                    throwable = e,
                    category = com.example.diagnostics.ErrorCategory.UI_ACTION,
                    screenOrSource = "ForgotPassword.Lookup"
                )
                _forgotPasswordState.value = _forgotPasswordState.value.copy(
                    isLoading = false,
                    errorMessage = safeMsg
                )
            }
        }
    }

    fun verifyFullNameAndSendOtpForReset(enteredFullName: String) {
        val current = _forgotPasswordState.value
        if (!current.isOpen || current.step != ForgotPasswordStep.VERIFY_FULL_NAME || current.isLoading) return

        val trimmedName = enteredFullName.trim()
        if (trimmedName.isBlank()) {
            _forgotPasswordState.value = current.copy(
                errorMessage = "Please enter the Full Identification Name used to open your account."
            )
            return
        }
        val fpGate = securityRepository.rateLimiter.checkAllowed(AuthRateLimiter.Scope.FORGOT_PASSWORD, current.username)
        if (!fpGate.allowed) {
            _forgotPasswordState.value = current.copy(
                errorMessage = fpGate.message ?: "Too many incorrect name attempts. Please wait before trying again."
            )
            return
        }

        val storedFullName = forgotPasswordInternalFullName.orEmpty()
        val targetEmail = forgotPasswordInternalEmail.orEmpty()
        if (storedFullName.isBlank() || !EmailOtpConfig.isValidEmailFormat(targetEmail)) {
            _forgotPasswordState.value = current.copy(
                errorMessage = "Recovery session expired. Please go back and enter your username again."
            )
            return
        }

        if (!ForgotPasswordHelper.matchesFullIdentificationName(storedFullName, trimmedName)) {
            val outcome = securityRepository.rateLimiter.recordFailure(
                scope = AuthRateLimiter.Scope.FORGOT_PASSWORD,
                identifier = current.username,
                actionLabel = "Full Identification Name"
            )
            _forgotPasswordState.value = current.copy(
                failedFullNameAttempts = current.failedFullNameAttempts + 1,
                errorMessage = outcome.message
            )
            return
        }
        securityRepository.rateLimiter.recordSuccess(AuthRateLimiter.Scope.FORGOT_PASSWORD, current.username)

        val masked = ForgotPasswordHelper.maskEmailFirstTwoAndLast(targetEmail)
        _forgotPasswordState.value = current.copy(
            isLoading = true,
            errorMessage = null,
            infoMessage = "Identity verified. Sending OTP to $masked..."
        )

        viewModelScope.launch {
            try {
                // Reuse existing accepted OTP purpose so no backend/Vercel changes are needed
                val sendRes = emailOtpClient.sendOtp(
                    email = targetEmail,
                    purpose = EmailOtpConfig.OtpPurpose.LOGIN_NEW_DEVICE,
                    username = current.username,
                    fullName = storedFullName
                )
                if (sendRes.isSuccess) {
                    val resBody = sendRes.getOrNull()
                    val cooldownSec = (resBody?.cooldownSeconds ?: EmailOtpConfig.DEFAULT_COOLDOWN_SECONDS)
                        .coerceAtLeast(15)
                    _forgotPasswordState.value = current.copy(
                        step = ForgotPasswordStep.VERIFY_OTP,
                        maskedEmail = masked,
                        isLoading = false,
                        errorMessage = null,
                        infoMessage = "Check the email connected to this account ($masked). A 6-digit OTP has been sent to it.",
                        cooldownUntilMs = System.currentTimeMillis() + (cooldownSec * 1000L),
                        isOtpVerified = false
                    )
                } else {
                    val rawErr = sendRes.exceptionOrNull()?.message
                    val safeMsg = com.example.diagnostics.AppErrorLogger.sanitizeAndLogIfTechnical(
                        context = getApplication(),
                        throwable = sendRes.exceptionOrNull(),
                        rawMessage = rawErr,
                        category = com.example.diagnostics.ErrorCategory.UI_ACTION,
                        screenOrSource = "ForgotPassword.SendOtp"
                    )
                    _forgotPasswordState.value = current.copy(
                        isLoading = false,
                        errorMessage = safeMsg
                    )
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                val safeMsg = com.example.diagnostics.AppErrorLogger.sanitizeAndLogIfTechnical(
                    context = getApplication(),
                    throwable = e,
                    category = com.example.diagnostics.ErrorCategory.UI_ACTION,
                    screenOrSource = "ForgotPassword.SendOtp"
                )
                _forgotPasswordState.value = current.copy(
                    isLoading = false,
                    errorMessage = safeMsg
                )
            }
        }
    }

    fun onForgotPasswordFaceVerified(matchScore: Float) {
        val current = _forgotPasswordState.value
        if (!current.isOpen || current.step != ForgotPasswordStep.VERIFY_FACE || current.isLoading) return
        val threshold = getFaceMinMatchThreshold()
        if (matchScore < threshold) {
            val pct = com.example.ui.face.FaceSignatureCodec.similarityPercent(matchScore)
            val req = com.example.ui.face.FaceSignatureCodec.similarityPercent(threshold)
            _forgotPasswordState.value = current.copy(
                errorMessage = "Face match was $pct% — minimum required is $req%."
            )
            return
        }
        val storedFullName = forgotPasswordInternalFullName.orEmpty()
        val targetEmail = forgotPasswordInternalEmail.orEmpty()
        if (!EmailOtpConfig.isValidEmailFormat(targetEmail)) {
            _forgotPasswordState.value = current.copy(
                errorMessage = "Recovery email is unavailable for this account. Please contact support on Telegram."
            )
            return
        }
        securityRepository.rateLimiter.recordSuccess(AuthRateLimiter.Scope.FORGOT_PASSWORD, current.username)
        val masked = ForgotPasswordHelper.maskEmailFirstTwoAndLast(targetEmail)
        val pct = com.example.ui.face.FaceSignatureCodec.similarityPercent(matchScore)
        _forgotPasswordState.value = current.copy(
            isLoading = true,
            isFaceVerified = true,
            errorMessage = null,
            infoMessage = "Face verified ($pct%). Sending 6-digit OTP to $masked..."
        )
        viewModelScope.launch {
            try {
                val sendRes = emailOtpClient.sendOtp(
                    email = targetEmail,
                    purpose = EmailOtpConfig.OtpPurpose.LOGIN_NEW_DEVICE,
                    username = current.username,
                    fullName = storedFullName
                )
                if (sendRes.isSuccess) {
                    val resBody = sendRes.getOrNull()
                    val cooldownSec = (resBody?.cooldownSeconds ?: EmailOtpConfig.DEFAULT_COOLDOWN_SECONDS)
                        .coerceAtLeast(15)
                    _forgotPasswordState.value = current.copy(
                        step = ForgotPasswordStep.VERIFY_OTP,
                        maskedEmail = masked,
                        isFaceVerified = true,
                        isLoading = false,
                        errorMessage = null,
                        infoMessage = "Face verified ($pct%)! Enter the 6-digit OTP sent to $masked.",
                        cooldownUntilMs = System.currentTimeMillis() + (cooldownSec * 1000L),
                        isOtpVerified = false
                    )
                } else {
                    val safeMsg = com.example.diagnostics.AppErrorLogger.sanitizeAndLogIfTechnical(
                        context = getApplication(),
                        throwable = sendRes.exceptionOrNull(),
                        rawMessage = sendRes.exceptionOrNull()?.message,
                        category = com.example.diagnostics.ErrorCategory.UI_ACTION,
                        screenOrSource = "ForgotPassword.FaceSendOtp"
                    )
                    _forgotPasswordState.value = current.copy(
                        step = ForgotPasswordStep.VERIFY_FULL_NAME,
                        isLoading = false,
                        errorMessage = safeMsg
                    )
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                val safeMsg = com.example.diagnostics.AppErrorLogger.sanitizeAndLogIfTechnical(
                    context = getApplication(),
                    throwable = e,
                    category = com.example.diagnostics.ErrorCategory.UI_ACTION,
                    screenOrSource = "ForgotPassword.FaceSendOtp"
                )
                _forgotPasswordState.value = current.copy(
                    step = ForgotPasswordStep.VERIFY_FULL_NAME,
                    isLoading = false,
                    errorMessage = safeMsg
                )
            }
        }
    }

    fun verifyForgotPasswordOtp(code: String) {
        val current = _forgotPasswordState.value
        if (!current.isOpen || current.step != ForgotPasswordStep.VERIFY_OTP || current.isLoading) return

        val cleanCode = code.trim()
        if (!EmailOtpConfig.isValidOtpFormat(cleanCode)) {
            _forgotPasswordState.value = current.copy(
                errorMessage = "Please enter the 6-digit OTP sent to ${current.maskedEmail}."
            )
            return
        }
        val targetEmail = forgotPasswordInternalEmail.orEmpty()
        if (!EmailOtpConfig.isValidEmailFormat(targetEmail)) {
            _forgotPasswordState.value = current.copy(
                errorMessage = "Recovery session expired. Please restart forgot password."
            )
            return
        }

        _forgotPasswordState.value = current.copy(
            isLoading = true,
            errorMessage = null
        )

        viewModelScope.launch {
            try {
                val verifyRes = emailOtpClient.verifyOtp(
                    email = targetEmail,
                    purpose = EmailOtpConfig.OtpPurpose.LOGIN_NEW_DEVICE,
                    code = cleanCode,
                    username = current.username
                )
                if (verifyRes.isSuccess && verifyRes.getOrNull()?.verified == true) {
                    _forgotPasswordState.value = current.copy(
                        step = ForgotPasswordStep.SET_NEW_PASSWORD,
                        isLoading = false,
                        errorMessage = null,
                        infoMessage = "OTP verified! Create a strong new password for @${current.username}.",
                        isOtpVerified = true
                    )
                } else {
                    val rawErr = verifyRes.exceptionOrNull()?.message
                    val safeMsg = com.example.diagnostics.AppErrorLogger.sanitizeAndLogIfTechnical(
                        context = getApplication(),
                        throwable = verifyRes.exceptionOrNull(),
                        rawMessage = rawErr ?: "Invalid or expired verification code.",
                        category = com.example.diagnostics.ErrorCategory.UI_ACTION,
                        screenOrSource = "ForgotPassword.VerifyOtp"
                    )
                    _forgotPasswordState.value = _forgotPasswordState.value.copy(
                        isLoading = false,
                        errorMessage = safeMsg
                    )
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                val safeMsg = com.example.diagnostics.AppErrorLogger.sanitizeAndLogIfTechnical(
                    context = getApplication(),
                    throwable = e,
                    category = com.example.diagnostics.ErrorCategory.UI_ACTION,
                    screenOrSource = "ForgotPassword.VerifyOtp"
                )
                _forgotPasswordState.value = _forgotPasswordState.value.copy(
                    isLoading = false,
                    errorMessage = safeMsg
                )
            }
        }
    }

    fun resendForgotPasswordOtp() {
        val current = _forgotPasswordState.value
        if (!current.isOpen || current.step != ForgotPasswordStep.VERIFY_OTP) return
        if (current.isLoading || current.isResendingOtp) return

        val remainingMs = current.cooldownUntilMs - System.currentTimeMillis()
        if (remainingMs > 0L) {
            val secs = ((remainingMs + 999L) / 1000L).toInt()
            _forgotPasswordState.value = current.copy(
                errorMessage = "Please wait ${secs}s before requesting another code."
            )
            return
        }

        val targetEmail = forgotPasswordInternalEmail.orEmpty()
        val storedFullName = forgotPasswordInternalFullName.orEmpty()
        if (!EmailOtpConfig.isValidEmailFormat(targetEmail)) {
            _forgotPasswordState.value = current.copy(
                errorMessage = "Recovery session expired. Please restart forgot password."
            )
            return
        }

        _forgotPasswordState.value = current.copy(
            isResendingOtp = true,
            errorMessage = null,
            infoMessage = "Sending a fresh 6-digit OTP to ${current.maskedEmail}..."
        )

        viewModelScope.launch {
            try {
                val sendRes = emailOtpClient.sendOtp(
                    email = targetEmail,
                    purpose = EmailOtpConfig.OtpPurpose.LOGIN_NEW_DEVICE,
                    username = current.username,
                    fullName = storedFullName
                )
                if (sendRes.isSuccess) {
                    val resBody = sendRes.getOrNull()
                    val cooldownSec = (resBody?.cooldownSeconds ?: EmailOtpConfig.DEFAULT_COOLDOWN_SECONDS)
                        .coerceAtLeast(15)
                    _forgotPasswordState.value = _forgotPasswordState.value.copy(
                        isResendingOtp = false,
                        errorMessage = null,
                        infoMessage = "A new 6-digit OTP was sent to ${current.maskedEmail}.",
                        cooldownUntilMs = System.currentTimeMillis() + (cooldownSec * 1000L)
                    )
                } else {
                    val safeMsg = com.example.diagnostics.AppErrorLogger.sanitizeAndLogIfTechnical(
                        context = getApplication(),
                        throwable = sendRes.exceptionOrNull(),
                        rawMessage = sendRes.exceptionOrNull()?.message ?: "Failed to resend OTP.",
                        category = com.example.diagnostics.ErrorCategory.UI_ACTION,
                        screenOrSource = "ForgotPassword.ResendOtp"
                    )
                    _forgotPasswordState.value = _forgotPasswordState.value.copy(
                        isResendingOtp = false,
                        errorMessage = safeMsg
                    )
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                val safeMsg = com.example.diagnostics.AppErrorLogger.sanitizeAndLogIfTechnical(
                    context = getApplication(),
                    throwable = e,
                    category = com.example.diagnostics.ErrorCategory.UI_ACTION,
                    screenOrSource = "ForgotPassword.ResendOtp"
                )
                _forgotPasswordState.value = _forgotPasswordState.value.copy(
                    isResendingOtp = false,
                    errorMessage = safeMsg
                )
            }
        }
    }

    fun completeForgotPasswordReset(
        newPasswordRaw: String,
        confirmPasswordRaw: String,
        onPasswordUpdated: (String) -> Unit = {}
    ) {
        val current = _forgotPasswordState.value
        if (!current.isOpen || current.step != ForgotPasswordStep.SET_NEW_PASSWORD || !current.isOtpVerified) {
            _forgotPasswordState.value = current.copy(
                errorMessage = "Please complete email OTP verification before resetting your password."
            )
            return
        }
        if (current.isLoading) return

        val strengthError = ForgotPasswordHelper.validateStrongPassword(newPasswordRaw)
        if (strengthError != null) {
            _forgotPasswordState.value = current.copy(errorMessage = strengthError)
            return
        }
        if (newPasswordRaw != confirmPasswordRaw) {
            _forgotPasswordState.value = current.copy(
                errorMessage = "Passwords do not match. Please re-enter the same new password."
            )
            return
        }

        _forgotPasswordState.value = current.copy(
            isLoading = true,
            errorMessage = null
        )

        viewModelScope.launch {
            try {
                val resetRes = repository.resetPasswordVerified(current.username, newPasswordRaw)
                if (resetRes.isFailure) {
                    val safeMsg = com.example.diagnostics.AppErrorLogger.sanitizeAndLogIfTechnical(
                        context = getApplication(),
                        throwable = resetRes.exceptionOrNull(),
                        rawMessage = resetRes.exceptionOrNull()?.message,
                        category = com.example.diagnostics.ErrorCategory.UI_ACTION,
                        screenOrSource = "ForgotPassword.SavePassword"
                    )
                    _forgotPasswordState.value = _forgotPasswordState.value.copy(
                        isLoading = false,
                        errorMessage = safeMsg
                    )
                    return@launch
                }

                val updatedUser = resetRes.getOrThrow()
                // Sync updated passwordHash to Firebase & Supabase immediately so login works across devices
                cloudSyncMutex.withLock {
                    backupUserToCloudSuspend(updatedUser.username)
                }

                // Clear stale saved credentials if Remember Me held the previous password for this account
                val savedId = securityRepository.getSavedIdentifier().trim().lowercase()
                if (savedId == updatedUser.username.lowercase() ||
                    (updatedUser.email.isNotBlank() && savedId == updatedUser.email.trim().lowercase())
                ) {
                    clearSavedLogin()
                }

                forgotPasswordInternalEmail = null
                forgotPasswordInternalFullName = null
                _forgotPasswordState.value = ForgotPasswordUiState(isOpen = false)
                _forgotPasswordSuccessNotice.value =
                    "Password updated for @${updatedUser.username}. Sign in with your new password."
                onPasswordUpdated(updatedUser.username)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                val safeMsg = com.example.diagnostics.AppErrorLogger.sanitizeAndLogIfTechnical(
                    context = getApplication(),
                    throwable = e,
                    category = com.example.diagnostics.ErrorCategory.UI_ACTION,
                    screenOrSource = "ForgotPassword.SavePassword"
                )
                _forgotPasswordState.value = _forgotPasswordState.value.copy(
                    isLoading = false,
                    errorMessage = safeMsg
                )
            }
        }
    }

    fun signUp(
        username: String,
        passwordRaw: String,
        confirmPasswordRaw: String,
        fullName: String,
        email: String,
        agreedToTerms: Boolean,
        referralCodeUsed: String?
    ) {
        val validationError = validateSignUpFields(
            username = username,
            passwordRaw = passwordRaw,
            confirmPasswordRaw = confirmPasswordRaw,
            fullName = fullName,
            email = email,
            agreedToTerms = agreedToTerms
        )
        if (validationError != null) {
            _signUpState.value = AuthState.Error(validationError)
            return
        }
        viewModelScope.launch {
            executeSignUpInternal(
                username = username,
                passwordRaw = passwordRaw,
                fullName = fullName,
                email = email,
                referralCodeUsed = referralCodeUsed
            )
        }
    }

    private data class ReferralResolutionResult(
        val isValid: Boolean,
        val verifiedCloudCode: String? = null,
        val allowUnverifiedFallback: Boolean = false
    )

    private suspend fun resolveReferralCodeBeforeSignUp(rawCode: String?): ReferralResolutionResult {
        val cleanCode = rawCode?.trim()?.uppercase().orEmpty()
        if (cleanCode.isBlank()) {
            return ReferralResolutionResult(isValid = true)
        }
        if (!cleanCode.matches(Regex("^[A-Za-z0-9]{4,24}$"))) {
            return ReferralResolutionResult(isValid = false)
        }
        if (repository.isReferralCodeValid(cleanCode)) {
            return ReferralResolutionResult(isValid = true, verifiedCloudCode = cleanCode)
        }
        var cloudLookupErrored = false
        if (firebaseManager.isFirebaseSignedIn() && firebaseManager.isNetworkConnected()) {
            val cloudRes = withTimeoutOrNull(5_000L) {
                firebaseManager.lookupReferralCode(cleanCode)
            }
            if (cloudRes == null || cloudRes.isFailure) {
                cloudLookupErrored = true
            } else {
                val record = cloudRes.getOrNull()
                if (record != null) {
                    return ReferralResolutionResult(isValid = true, verifiedCloudCode = record.code)
                }
            }
        }
        val url = getSupabaseUrl()
        val key = getSupabaseKey()
        if (url.isNotBlank() && key.isNotBlank()) {
            val supaOwner = withTimeoutOrNull(5_000L) {
                supabaseClient.downloadSharedString(url, key, "ref_code_$cleanCode").getOrNull()
            }
            if (!supaOwner.isNullOrBlank()) {
                return ReferralResolutionResult(isValid = true, verifiedCloudCode = cleanCode)
            }
        }
        if (!firebaseManager.isFirebaseSignedIn() || cloudLookupErrored || !firebaseManager.isNetworkConnected()) {
            return ReferralResolutionResult(isValid = true, allowUnverifiedFallback = true)
        }
        return ReferralResolutionResult(isValid = false)
    }

    private suspend fun executeSignUpInternal(
        username: String,
        passwordRaw: String,
        fullName: String,
        email: String,
        referralCodeUsed: String?,
        onCreated: () -> Unit = {}
    ) {
        if (!firebaseManager.isNetworkConnected()) {
            _signUpState.value = AuthState.Error(NetworkTimeoutConfig.OFFLINE_MESSAGE)
            return
        }
        _signUpState.value = AuthState.Loading
        try {
            val cleanUsername = username.trim().removePrefix("@").lowercase()
            val cleanEmail = email.trim().lowercase()
            val cleanFullName = WithdrawalProfilePolicy.normalizeAccountHolderName(fullName)

            val created = withTimeout(NetworkTimeoutConfig.DEFAULT_TIMEOUT_MS) {
                if (isEmailFraudBannedLocally(cleanEmail)) {
                    _signUpState.value = AuthState.Error(com.example.ui.face.BannedEmailCodec.BANNED_EMAIL_LOGIN_ERROR)
                    return@withTimeout false
                }
                // Check if username or email is restricted / deleted / banned
                val (isRestricted, restrictionReason) = firebaseManager.checkIsCredentialRestricted(cleanUsername, cleanEmail)
                if (isRestricted) {
                    _signUpState.value = AuthState.Error(restrictionReason.ifBlank { "This username is not available. Please choose another." })
                    return@withTimeout false
                }

                val refResolution = resolveReferralCodeBeforeSignUp(referralCodeUsed)
                if (!refResolution.isValid) {
                    _signUpState.value = AuthState.Error("The entered referral invite code is invalid.")
                    return@withTimeout false
                }

                val resolvedIp = IpTracker.getIpAddress()
                val success = repository.signUp(
                    username = cleanUsername,
                    passwordRaw = passwordRaw,
                    fullName = cleanFullName,
                    email = cleanEmail,
                    referralCodeUsed = referralCodeUsed,
                    ipAddress = resolvedIp,
                    verifiedCloudReferralCode = refResolution.verifiedCloudCode,
                    allowUnverifiedCrossDeviceReferral = refResolution.allowUnverifiedFallback
                )
                if (!success) {
                    _signUpState.value = AuthState.Error("Username already exists or contains invalid characters.")
                }
                success
            }

            if (created) {
                onCreated()
                consumePendingDeepLinkReferralCode()
                markDeviceTrustedForUser(cleanUsername)
                securityRepository.markPendingNewAccountTutorial(cleanUsername)
                persistActiveSession(cleanUsername)
                triggerPopupNoticeRefresh()

                // Best-effort quick sync of global plans/settings before opening Dashboard so slow networks never stall signup
                withTimeoutOrNull(4_000L) {
                    syncGlobalPlansFromCloudSuspend()
                    syncGlobalMissionsFromCloudSuspend()
                    syncGlobalSettingsFromCloudSuspend()
                }

                _signUpState.value = AuthState.Success
                backupActiveUserToSupabase()
            }
        } catch (_: TimeoutCancellationException) {
            _signUpState.value = AuthState.Error(NetworkTimeoutConfig.TIMEOUT_MESSAGE)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            val safeMsg = com.example.diagnostics.AppErrorLogger.sanitizeAndLogIfTechnical(
                context = getApplication(),
                throwable = e,
                category = com.example.diagnostics.ErrorCategory.UI_ACTION,
                screenOrSource = "SignUp.CreateAccount"
            )
            _signUpState.value = AuthState.Error(safeMsg)
        }
    }

    fun logout() {
        clearActiveSession()
        _emailOtpChallenge.value = null
        _loginState.value = AuthState.Idle
        _signUpState.value = AuthState.Idle
        clearSavedLogin()
        securityRepository.clearGatewayAdminSession()
        _supportConversationsUiState.value = SupportConversationsUiState()
        _activeTutorialStepIndex.value = null
        _isDashboardTutorialObstructed.value = false
        _activeReceiptModal.value = null
    }

    fun signOutAllDevices(onComplete: () -> Unit = {}) {
        val now = System.currentTimeMillis()
        sharedPrefs.edit().putLong("session_revoked_at", now).apply()
        val username = _currentUsername.value?.trim()?.lowercase()
        logout()
        if (!username.isNullOrBlank()) {
            viewModelScope.launch(Dispatchers.IO) {
                runCatching { backupUserToCloudSuspend(username) }
            }
        }
        viewModelScope.launch {
            _actionResult.emit(Result.success("Signed out safely. Saved logins on this device were cleared."))
        }
        onComplete()
    }

    fun decommissionUserAccount(
        pin: String,
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        val username = _currentUsername.value?.trim()?.lowercase()
        if (username.isNullOrBlank()) {
            onError("Active session not found. Please log in again.")
            return
        }
        if (username == "admin") {
            onError("The main admin account cannot be deleted.")
            return
        }

        viewModelScope.launch {
            try {
                val user = repository.getUserOneShot(username)
                if (user == null) {
                    onError("User account record not found.")
                    return@launch
                }

                if (user.withdrawalPin.isBlank()) {
                    onError("PIN_NOT_SET")
                    return@launch
                }

                if (user.withdrawalPin.trim() != pin.trim()) {
                    onError("Incorrect withdrawal security PIN. Access denied.")
                    return@launch
                }

                // 1. Compile full backup snapshot
                val backup = repository.getFullUserBackup(username) ?: UserBackup(
                    user = user,
                    investments = emptyList(),
                    transactions = emptyList(),
                    portfolioHistory = emptyList()
                )
                val backupJson = supabaseClient.backupAdapter.toJson(backup)

                // 2. Build anti-fraud archive record
                val archive = DeletedAccountArchive(
                    username = user.username,
                    email = user.email,
                    fullName = user.fullName,
                    deletionTimestamp = System.currentTimeMillis(),
                    deletionReason = "Decommissioned by user with verified withdrawal PIN",
                    backupJson = backupJson,
                    cashBalance = user.cashBalance,
                    referralBalance = user.referralBalance,
                    chronoTickets = user.chronoTickets,
                    boundBankName = user.boundBankName,
                    boundBankAccount = user.boundBankAccount,
                    boundCryptoAddress = user.boundCryptoAddress,
                    investmentsCount = backup.investments.size,
                    transactionsCount = backup.transactions.size,
                    ipAddress = user.ipAddress
                )

                // 3. Save to Firebase deleted_accounts and restricted_credentials
                val archiveRes = firebaseManager.archiveDeletedAccount(username, archive)
                if (archiveRes.isFailure) {
                    val err = archiveRes.exceptionOrNull()?.message ?: "Unknown cloud error"
                    onError("Failed archiving to security vault: $err")
                    return@launch
                }

                // 4. Remove active user document from Firebase /users
                firebaseManager.deleteActiveUser(username)

                // 5. Delete completely from local database
                repository.deleteUserCompletely(username)

                // 6. Terminate session
                clearActiveSession()
                _loginState.value = AuthState.Idle
                _signUpState.value = AuthState.Idle
                clearSavedLogin()
                fetchDeletedAccounts()

                onSuccess()
            } catch (e: Exception) {
                onError(e.message ?: "Failed decommissioning account.")
            }
        }
    }

    // --- Client Transactions ---
    fun buyPlan(planId: String) {
        val username = _currentUsername.value ?: return
        viewModelScope.launch {
            val result = repository.buyPlan(username, planId)
            if (result.isSuccess) {
                _actionResult.emit(Result.success("Successfully purchased investment plan! Status is active."))
                backupActiveUserToSupabase()
            } else {
                _actionResult.emit(Result.failure(result.exceptionOrNull() ?: Exception("Purchase failed.")))
            }
        }
    }

    // Sell / Revoke active investment
    fun sellPlan(planId: String) {
        val username = _currentUsername.value ?: return
        viewModelScope.launch {
            val result = repository.sellPlan(username, planId)
            if (result.isSuccess) {
                _actionResult.emit(Result.success("Position liquidated. Balance refunded."))
                backupActiveUserToSupabase()
            } else {
                _actionResult.emit(Result.failure(result.exceptionOrNull() ?: Exception("Liquidation failed.")))
            }
        }
    }

    // Collect daily ROI
    fun collectRoi(holdingId: Int) {
        val username = _currentUsername.value ?: return
        viewModelScope.launch {
            val result = repository.collectPlanRoi(username, holdingId)
            if (result.isSuccess) {
                _actionResult.emit(Result.success("Succesfully collected daily platform ROI dividends!"))
                backupActiveUserToSupabase()
            } else {
                _actionResult.emit(Result.failure(result.exceptionOrNull() ?: Exception("ROI collection failed.")))
            }
        }
    }

    // --- Admin Platform Settings ---
    // --- Auto Withdrawal Settings ---
    fun getAutoWithdrawalActivationFee(): Double {
        return sharedPrefs.getFloat("auto_withdrawal_activation_fee", 10.0f).toDouble()
    }

    fun saveAutoWithdrawalActivationFee(fee: Double) {
        sharedPrefs.edit().putFloat("auto_withdrawal_activation_fee", fee.toFloat()).apply()
        syncGlobalSettingsToCloud()
    }

    fun getAutoWithdrawalTimeOptions(): String {
        return sharedPrefs.getString("auto_withdrawal_time_options", "08:00 AM, 12:00 PM, 06:00 PM, 10:00 PM") ?: "08:00 AM, 12:00 PM, 06:00 PM, 10:00 PM"
    }

    fun saveAutoWithdrawalTimeOptions(options: String) {
        sharedPrefs.edit().putString("auto_withdrawal_time_options", options).apply()
        syncGlobalSettingsToCloud()
    }

    fun getAutoWithdrawalStartTime(): String {
        return sharedPrefs.getString("auto_withdrawal_start_time", "08:00") ?: "08:00"
    }

    fun getAutoWithdrawalEndTime(): String {
        return sharedPrefs.getString("auto_withdrawal_end_time", "22:00") ?: "22:00"
    }

    fun saveAutoWithdrawalTimeRange(startTime: String, endTime: String) {
        sharedPrefs.edit()
            .putString("auto_withdrawal_start_time", startTime)
            .putString("auto_withdrawal_end_time", endTime)
            .apply()
        syncGlobalSettingsToCloud()
    }

    // --- Auto Withdrawal User Actions ---
    fun setupAutoWithdrawal(time: String, amount: Double, type: String) {
        val username = _currentUsername.value ?: return
        val fee = getAutoWithdrawalActivationFee()
        viewModelScope.launch {
            val result = repository.activateAutoWithdrawal(username, time, amount, fee, type)
            if (result.isSuccess) {
                _actionResult.emit(Result.success("Success: Auto-withdrawal configured at $time for $$amount via $type!"))
                backupActiveUserToSupabase()
            } else {
                _actionResult.emit(Result.failure(result.exceptionOrNull() ?: Exception("Failed to configure auto-withdrawal.")))
            }
        }
    }

    fun disableAutoWithdrawal() {
        val username = _currentUsername.value ?: return
        viewModelScope.launch {
            val result = repository.cancelAutoWithdrawal(username)
            if (result.isSuccess) {
                _actionResult.emit(Result.success("Success: Auto-withdrawal cancelled."))
                backupActiveUserToSupabase()
            } else {
                _actionResult.emit(Result.failure(result.exceptionOrNull() ?: Exception("Failed to cancel auto-withdrawal.")))
            }
        }
    }

    // --- Auto Withdrawal Admin Action ---
    fun triggerAutoWithdrawalsTick() {
        viewModelScope.launch {
            val users = repository.getAllUsersOneShot()
            val sdfDate = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            val currentDateStr = sdfDate.format(Date())

            val activeAutoUsers = users.filter { it.isAutoWithdrawalActive && it.lastAutoWithdrawalDate != currentDateStr }
            if (activeAutoUsers.isEmpty()) {
                _actionResult.emit(Result.success("No active eligible auto-withdrawal clients found for today ($currentDateStr)."))
                return@launch
            }

            var successCount = 0
            var failCount = 0
            for (user in activeAutoUsers) {
                val taxPercentage = round2(getWithdrawalTaxPercentage())
                val isCrypto = user.autoWithdrawalType.equals("CRYPTO", ignoreCase = true)
                val convertToNaira = !isCrypto
                val conversionRate = if (convertToNaira) round2(getAdminWithdrawalNairaRate()) else 1.0
                val dailyKey = java.util.UUID.nameUUIDFromBytes(
                    "auto|${user.username}|$currentDateStr|${user.autoWithdrawalAmount}".toByteArray(Charsets.UTF_8)
                ).toString()

                val prereq = repository.validateWithdrawalPrerequisites(
                    username = user.username,
                    amount = user.autoWithdrawalAmount,
                    isCrypto = isCrypto,
                    maxWithdrawalsPerDay = 100,
                    globalWithdrawalLocked = false,
                    minWithdrawal = getMinWithdrawal()
                )
                val result: Result<Unit> = if (prereq.isFailure) {
                    Result.failure(prereq.exceptionOrNull() ?: Exception("Prerequisite failed"))
                } else {
                    val gwReq = buildCreateWithdrawalRequest(
                        user = prereq.getOrThrow(),
                        amount = user.autoWithdrawalAmount,
                        isCrypto = isCrypto,
                        convertToNaira = convertToNaira,
                        taxPercentage = taxPercentage,
                        exchangeRate = conversionRate,
                        isAuto = true,
                        idempotencyKey = dailyKey
                    )
                    val gwRes = externalGatewayClient.createWithdrawal(gwReq)
                    if (gwRes.isFailure) {
                        Result.failure(gwRes.exceptionOrNull() ?: Exception("Gateway submission failed"))
                    } else {
                        repository.withdrawCash(
                            username = user.username,
                            amount = user.autoWithdrawalAmount,
                            isCrypto = isCrypto,
                            maxWithdrawalsPerDay = 100, // bypass frequency check for auto-withdrawal cron
                            globalWithdrawalLocked = false, // bypass lock
                            taxPercentage = taxPercentage,
                            conversionRate = conversionRate,
                            convertToNaira = convertToNaira,
                            isAuto = true,
                            minWithdrawal = getMinWithdrawal(),
                            externalWithdrawalId = gwRes.getOrThrow().withdrawalId
                        )
                    }
                }

                // Mark today's execution date regardless of outcome to prevent repetitive failure loops
                repository.updateUserAutoWithdrawalDate(user.username, currentDateStr)

                if (result.isSuccess) {
                    successCount++
                    backupUserToSupabase(user.username)
                } else {
                    failCount++
                    repository.addNotification(
                        username = user.username,
                        title = "Auto-Withdrawal Failed",
                        description = "Your scheduled auto-withdrawal of $${String.format(Locale.US, "%.2f", user.autoWithdrawalAmount)} failed: ${result.exceptionOrNull()?.message ?: "unknown error"}",
                        category = "WITHDRAW"
                    )
                }
            }

            _actionResult.emit(Result.success("Chrono Cron Tick Complete: Processed $successCount successful and $failCount failed automatic withdrawals."))
        }
    }

    // --- Auto-Pilot Daemon Execution Loop ---
    private fun startAutoWithdrawalScheduler() {
        viewModelScope.launch(Dispatchers.IO) {
            while (isActive) {
                delay(15000) // Execute check cycle every 15 seconds
                val username = _currentUsername.value ?: continue
                val user = repository.getUserOneShot(username) ?: continue
                
                if (user.isAutoWithdrawalActive) {
                    val sdfDate = SimpleDateFormat("yyyy-MM-dd", Locale.US)
                    val currentDateStr = sdfDate.format(Date())
                    
                    if (user.lastAutoWithdrawalDate != currentDateStr) {
                        val sdfTime = SimpleDateFormat("HH:mm", Locale.US)
                        val currentTimeStr = sdfTime.format(Date())
                        
                        try {
                            val (curH, curM) = currentTimeStr.split(":").map { it.trim().toInt() }
                            val (userH, userM) = user.autoWithdrawalTime.split(":").map { it.trim().toInt() }
                            
                            val curMins = curH * 60 + curM
                            val userMins = userH * 60 + userM
                            
                            if (curMins >= userMins) {
                                // Double check against the admin allowed time window
                                val adminStart = getAutoWithdrawalStartTime()
                                val adminEnd = getAutoWithdrawalEndTime()
                                
                                val (startH, startM) = adminStart.split(":").map { it.trim().toInt() }
                                val (endH, endM) = adminEnd.split(":").map { it.trim().toInt() }
                                
                                val startMins = startH * 60 + startM
                                val endMins = endH * 60 + endM
                                
                                if (userMins in startMins..endMins) {
                                    withContext(Dispatchers.Main) {
                                        executeAutoWithdrawalForUser(user, currentDateStr)
                                    }
                                }
                            }
                        } catch (e: Exception) {
                            android.util.Log.e("InvestmentViewModel", "Error comparing schedule times", e)
                        }
                    }
                }
            }
        }
    }

    private fun executeAutoWithdrawalForUser(user: User, currentDateStr: String) {
        viewModelScope.launch {
            // Re-verify freshness under main thread coroutine
            val freshUser = repository.getUserOneShot(user.username) ?: return@launch
            if (freshUser.lastAutoWithdrawalDate == currentDateStr || !freshUser.isAutoWithdrawalActive) return@launch

            val taxPercentage = round2(getWithdrawalTaxPercentage())
            val isCrypto = freshUser.autoWithdrawalType.equals("CRYPTO", ignoreCase = true)
            val convertToNaira = !isCrypto
            val conversionRate = if (convertToNaira) round2(getAdminWithdrawalNairaRate()) else 1.0
            val dailyKey = java.util.UUID.nameUUIDFromBytes(
                "auto|${freshUser.username}|$currentDateStr|${freshUser.autoWithdrawalAmount}".toByteArray(Charsets.UTF_8)
            ).toString()

            val prereq = repository.validateWithdrawalPrerequisites(
                username = freshUser.username,
                amount = freshUser.autoWithdrawalAmount,
                isCrypto = isCrypto,
                maxWithdrawalsPerDay = 100,
                globalWithdrawalLocked = false,
                minWithdrawal = getMinWithdrawal()
            )
            val result: Result<Unit> = if (prereq.isFailure) {
                Result.failure(prereq.exceptionOrNull() ?: Exception("Prerequisite failed"))
            } else {
                val gwReq = buildCreateWithdrawalRequest(
                    user = prereq.getOrThrow(),
                    amount = freshUser.autoWithdrawalAmount,
                    isCrypto = isCrypto,
                    convertToNaira = convertToNaira,
                    taxPercentage = taxPercentage,
                    exchangeRate = conversionRate,
                    isAuto = true,
                    idempotencyKey = dailyKey
                )
                val gwRes = externalGatewayClient.createWithdrawal(gwReq)
                if (gwRes.isFailure) {
                    Result.failure(gwRes.exceptionOrNull() ?: Exception("Gateway submission failed"))
                } else {
                    repository.withdrawCash(
                        username = freshUser.username,
                        amount = freshUser.autoWithdrawalAmount,
                        isCrypto = isCrypto,
                        maxWithdrawalsPerDay = 100, // bypass frequency
                        globalWithdrawalLocked = false,
                        taxPercentage = taxPercentage,
                        conversionRate = conversionRate,
                        convertToNaira = convertToNaira,
                        isAuto = true,
                        minWithdrawal = getMinWithdrawal(),
                        externalWithdrawalId = gwRes.getOrThrow().withdrawalId
                    )
                }
            }

            repository.updateUserAutoWithdrawalDate(freshUser.username, currentDateStr)

            if (result.isSuccess) {
                backupUserToSupabase(freshUser.username)

                _actionResult.emit(Result.success("Auto-Pilot Executed: Your daily withdrawal of $${String.format(Locale.US, "%.2f", freshUser.autoWithdrawalAmount)} has been deployed to the gateway!"))

                repository.addNotification(
                    username = freshUser.username,
                    title = "Auto-Withdrawal Deployed",
                    description = "Your scheduled daily automatic withdrawal of $${String.format(Locale.US, "%.2f", freshUser.autoWithdrawalAmount)} was submitted to the payout gateway.",
                    category = "WITHDRAW"
                )
            } else {
                repository.addNotification(
                    username = freshUser.username,
                    title = "Auto-Withdrawal Failed",
                    description = "Your scheduled auto-withdrawal of $${String.format(Locale.US, "%.2f", freshUser.autoWithdrawalAmount)} failed: ${result.exceptionOrNull()?.message ?: "unknown error"}",
                    category = "WITHDRAW"
                )
            }
        }
    }

    fun getAdminNairaRate(): Double {
        return sharedPrefs.getFloat("admin_naira_rate", 1500.0f).toDouble()
    }

    fun getAdminWithdrawalNairaRate(): Double {
        return sharedPrefs.getFloat("admin_withdrawal_naira_rate", 1450.0f).toDouble()
    }

    fun getAdminBankName(): String {
        val v = sharedPrefs.getString("admin_bank_name", "") ?: ""
        if (v.isNotBlank() && v != "Access Bank PLC" && !v.contains("Access Bank")) return v
        val fallback = sharedPrefs.getString("admin_bank_detail_bank", "") ?: ""
        return if (fallback == "Access Bank PLC" || fallback.contains("Access Bank")) "" else fallback
    }

    fun getAdminBankAccountNumber(): String {
        val v = sharedPrefs.getString("admin_bank_account_number", "") ?: ""
        if (v.isNotBlank() && v != "0498175491") return v
        val fallback = sharedPrefs.getString("admin_bank_detail_num", "") ?: ""
        return if (fallback == "0498175491") "" else fallback
    }

    fun getAdminBankAccountName(): String {
        val v = sharedPrefs.getString("admin_bank_account_name", "") ?: ""
        if (v.isNotBlank() && !v.contains("Zelox Invest Corp")) return v
        val fallback = sharedPrefs.getString("admin_bank_detail_name", "") ?: ""
        return if (fallback.contains("Zelox Invest Corp")) "" else fallback
    }

    fun saveAdminPlatformSettings(depositRate: Double, withdrawalRate: Double, bankName: String, accountNumber: String, accountName: String) {
        sharedPrefs.edit()
            .putFloat("admin_naira_rate", depositRate.toFloat())
            .putFloat("admin_withdrawal_naira_rate", withdrawalRate.toFloat())
            .putString("admin_bank_name", bankName.trim())
            .putString("admin_bank_account_number", accountNumber.trim())
            .putString("admin_bank_account_name", accountName.trim())
            .putString("admin_bank_detail_bank", bankName.trim())
            .putString("admin_bank_detail_num", accountNumber.trim())
            .putString("admin_bank_detail_name", accountName.trim())
            .apply()
        
        triggerSettingsUpdate()
        syncGlobalSettingsToCloud()

        viewModelScope.launch {
            _actionResult.emit(Result.success("Platform financial parameters updated successfully!"))
        }
    }

    // Deposit cash into wallet
    fun deposit(
        amount: Double,
        senderName: String? = null,
        senderAccountNumber: String? = null,
        senderBankName: String? = null,
        paymentTransactionId: String? = null,
        conversionRate: Double? = null,
        localCurrencyAmount: Double? = null,
        depositMethod: String? = "BANK",
        adminAccountNumber: String? = null
    ) {
        val username = _currentUsername.value ?: return
        viewModelScope.launch {
            val result = repository.depositCash(
                username = username,
                amount = amount,
                senderName = senderName,
                senderAccountNumber = senderAccountNumber,
                senderBankName = senderBankName,
                paymentTransactionId = paymentTransactionId,
                conversionRate = conversionRate,
                localCurrencyAmount = localCurrencyAmount,
                depositMethod = depositMethod,
                adminAccountNumber = adminAccountNumber
            )
            if (result.isSuccess) {
                val insertedTx = repository.getTransactionsForUserOneShot(username)
                    .firstOrNull { it.type == "DEPOSIT" }
                if (insertedTx != null) {
                    _activeReceiptModal.value = TransactionReceiptMapper.fromInvestmentTransaction(
                        tx = insertedTx,
                        user = currentUser.value
                    )
                }
                val notifMsg = "Your deposit of $${String.format("%,.2f", amount)} has been received and is awaiting verification."
                _actionResult.emit(Result.success(notifMsg))
                showSystemNotification(
                    title = "Deposit Pending Audit",
                    message = notifMsg,
                    channelId = com.example.notifications.ZeloxNotificationHelper.CHANNEL_ACCOUNT_ALERTS,
                    category = "DEPOSIT"
                )
                backupActiveUserToSupabase()
            } else {
                _actionResult.emit(Result.failure(result.exceptionOrNull() ?: Exception("Deposit failed.")))
            }
        }
    }

    // --- Reusable Animated Transaction Receipt Modal State ---
    private val _activeReceiptModal = MutableStateFlow<TransactionReceiptModel?>(null)
    val activeReceiptModal: StateFlow<TransactionReceiptModel?> = _activeReceiptModal.asStateFlow()

    fun openReceiptModal(receipt: TransactionReceiptModel) {
        _activeReceiptModal.value = receipt
    }

    fun dismissReceiptModal() {
        _activeReceiptModal.value = null
    }

    fun openReceiptForTransaction(tx: InvestmentTransaction) {
        _activeReceiptModal.value = TransactionReceiptMapper.fromInvestmentTransaction(
            tx = tx,
            user = currentUser.value
        )
    }

    fun openGatewayDepositReceipt(
        payment: com.example.data.PaymentResponse,
        statusResponse: com.example.data.PaymentStatusResponse?
    ) {
        val activeUser = _currentUsername.value?.takeIf { it.isNotBlank() } ?: payment.username.trim()
        if (activeUser.isBlank()) return
        viewModelScope.launch {
            val matchedTx = repository.getTransactionsForUserOneShot(activeUser)
                .firstOrNull { it.type == "DEPOSIT" && it.paymentTransactionId == payment.paymentId }
            _activeReceiptModal.value = TransactionReceiptMapper.fromGatewayDeposit(
                payment = payment,
                statusResponse = statusResponse,
                username = activeUser,
                referenceId = matchedTx?.resolvedReferenceId()
            )
        }
    }

    fun openGatewayWithdrawalReceipt(
        response: com.example.data.WithdrawalResponse,
        statusResponse: com.example.data.WithdrawalStatusResponse?
    ) {
        val activeUser = _currentUsername.value?.takeIf { it.isNotBlank() } ?: return
        viewModelScope.launch {
            val matchedTx = repository.getTransactionsForUserOneShot(activeUser)
                .firstOrNull { it.type == "WITHDRAWAL" && it.paymentTransactionId == response.withdrawalId }
            _activeReceiptModal.value = TransactionReceiptMapper.fromGatewayWithdrawal(
                response = response,
                statusResponse = statusResponse,
                username = activeUser,
                user = currentUser.value,
                referenceId = matchedTx?.resolvedReferenceId()
            )
        }
    }

    // --- Local Deposits 2 (External Payment Gateway) Integration ---
    val externalGatewayClient = com.example.data.ExternalPaymentGatewayClient {
        getGatewayBaseUrl()
    }

    // --- Email OTP & Admin Broadcast Clients ---
    val emailOtpClient = EmailOtpClient(
        getBaseUrl = { getGatewayBaseUrl() }
    )

    val adminBroadcastClient = AdminBroadcastClient(
        getBaseUrl = { getGatewayBaseUrl() }
    )

    // --- Admin Support Conversations Client (Runtime Gateway Session Only) ---
    private val _supportConversationsUiState = MutableStateFlow(SupportConversationsUiState())
    val supportConversationsUiState: StateFlow<SupportConversationsUiState> = _supportConversationsUiState.asStateFlow()

    val adminSupportClient = AdminSupportClient(
        getBaseUrl = { getGatewayBaseUrl() },
        getSessionAuth = { resolveGatewayAdminSessionAuth() },
        onSetCookieReceived = { url, setCookies -> persistGatewaySetCookies(url, setCookies) }
    )

    private fun resolveGatewayAdminSessionAuth(): AdminGatewaySessionAuth {
        val baseUrl = ExternalPaymentGatewayConfig.normalizeBaseUrl(getGatewayBaseUrl())
        val webViewCookie = try {
            if (baseUrl.isNotBlank()) {
                android.webkit.CookieManager.getInstance().getCookie(baseUrl)
            } else {
                null
            }
        } catch (_: Throwable) {
            null
        }
        val storedCookie = securityRepository.getGatewayAdminCookie()
        val mergedCookie = AdminSupportConfig.mergeCookieHeaders(storedCookie, webViewCookie)
        val storedToken = securityRepository.getGatewayAdminToken()
        return AdminGatewaySessionAuth(
            cookieHeader = mergedCookie,
            bearerToken = storedToken
        )
    }

    private fun persistGatewaySetCookies(baseUrl: String, setCookies: List<String>) {
        if (setCookies.isEmpty()) return
        val extractedPairs = setCookies.mapNotNull { header ->
            header.substringBefore(';').trim().takeIf { it.contains('=') }
        }
        if (extractedPairs.isNotEmpty()) {
            val merged = AdminSupportConfig.mergeCookieHeaders(
                securityRepository.getGatewayAdminCookie(),
                extractedPairs.joinToString("; ")
            )
            securityRepository.setGatewayAdminSession(
                cookieHeader = merged,
                bearerToken = securityRepository.getGatewayAdminToken()
            )
        }
        try {
            if (baseUrl.isNotBlank()) {
                val cm = android.webkit.CookieManager.getInstance()
                cm.setAcceptCookie(true)
                setCookies.forEach { cookie ->
                    cm.setCookie(baseUrl, cookie)
                }
                cm.flush()
            }
        } catch (_: Throwable) {
        }
        refreshGatewaySessionStatus()
    }

    fun refreshGatewaySessionStatus() {
        val hasSession = resolveGatewayAdminSessionAuth().hasCredentials()
        _supportConversationsUiState.update { it.copy(hasGatewaySession = hasSession) }
    }

    fun updateSupportTicketIdInput(value: String) {
        _supportConversationsUiState.update { state ->
            state.copy(
                ticketIdInput = value,
                error = if (state.error is SupportLookupError.Validation) null else state.error
            )
        }
    }

    fun saveManualGatewaySession(rawSessionInput: String) {
        val trimmed = rawSessionInput.trim()
        if (trimmed.isBlank()) {
            viewModelScope.launch {
                _actionResult.emit(Result.failure(IllegalArgumentException("Enter a valid session cookie or token.")))
            }
            return
        }

        val isBearer = trimmed.startsWith("Authorization:", ignoreCase = true) ||
            trimmed.startsWith("Bearer ", ignoreCase = true) ||
            !trimmed.contains('=')

        if (isBearer) {
            val cleanedToken = trimmed
                .replace(Regex("^Authorization:\\s*", RegexOption.IGNORE_CASE), "")
                .replace(Regex("^Bearer\\s+", RegexOption.IGNORE_CASE), "")
                .trim()
            securityRepository.setGatewayAdminSession(
                cookieHeader = securityRepository.getGatewayAdminCookie(),
                bearerToken = cleanedToken
            )
        } else {
            val cleanedCookie = AdminSupportConfig.mergeCookieHeaders(
                securityRepository.getGatewayAdminCookie(),
                trimmed
            )
            securityRepository.setGatewayAdminSession(
                cookieHeader = cleanedCookie,
                bearerToken = securityRepository.getGatewayAdminToken()
            )
            val baseUrl = ExternalPaymentGatewayConfig.normalizeBaseUrl(getGatewayBaseUrl())
            try {
                if (baseUrl.isNotBlank() && !cleanedCookie.isNullOrBlank()) {
                    val cm = android.webkit.CookieManager.getInstance()
                    cm.setAcceptCookie(true)
                    cleanedCookie.split(";").forEach { segment ->
                        val pair = segment.trim()
                        if (pair.contains('=')) {
                            cm.setCookie(baseUrl, "$pair; Path=/; Secure")
                        }
                    }
                    cm.flush()
                }
            } catch (_: Throwable) {
            }
        }

        val currentErr = _supportConversationsUiState.value.error
        _supportConversationsUiState.update {
            it.copy(
                hasGatewaySession = resolveGatewayAdminSessionAuth().hasCredentials(),
                error = if (currentErr is SupportLookupError.Unauthorized) null else currentErr,
                photoStates = it.photoStates.filterValues { state ->
                    state !is SupportMessagePhotoState.Failed || !state.isUnauthorized
                }
            )
        }
        viewModelScope.launch {
            _actionResult.emit(Result.success("Gateway admin session updated."))
        }
    }

    fun clearGatewaySignInError() {
        _supportConversationsUiState.update { it.copy(gatewaySignInError = null) }
    }

    fun signInGatewayAdminWithKey(
        adminKey: String,
        onSuccess: () -> Unit = {}
    ) {
        val activeUser = _currentUsername.value
        if (activeUser != null && !isCurrentUserAuthorizedForAdminNotifications()) {
            _supportConversationsUiState.update {
                it.copy(
                    isSigningInGateway = false,
                    gatewaySignInError = "You are not authorized to sign in as a gateway admin."
                )
            }
            return
        }

        val cleanKey = adminKey.trim()
        if (cleanKey.isBlank()) {
            _supportConversationsUiState.update {
                it.copy(
                    isSigningInGateway = false,
                    gatewaySignInError = "Please enter your gateway admin key."
                )
            }
            return
        }

        if (_supportConversationsUiState.value.isSigningInGateway) return

        _supportConversationsUiState.update {
            it.copy(
                isSigningInGateway = true,
                gatewaySignInError = null
            )
        }

        viewModelScope.launch {
            when (val result = adminSupportClient.createAdminSession(cleanKey)) {
                is SupportSessionResult.Success -> {
                    val token = result.bearerToken?.trim()?.takeIf { it.isNotBlank() }
                    if (token != null) {
                        securityRepository.setGatewayAdminSession(
                            cookieHeader = securityRepository.getGatewayAdminCookie(),
                            bearerToken = token
                        )
                    }
                    val hasSession = resolveGatewayAdminSessionAuth().hasCredentials()
                    _supportConversationsUiState.update { state ->
                        state.copy(
                            isSigningInGateway = false,
                            gatewaySignInError = null,
                            hasGatewaySession = hasSession,
                            error = if (state.error is SupportLookupError.Unauthorized) null else state.error,
                            paginationError = if (state.paginationError is SupportLookupError.Unauthorized) null else state.paginationError,
                            photoStates = state.photoStates.filterValues { photoState ->
                                photoState !is SupportMessagePhotoState.Failed || !photoState.isUnauthorized
                            }
                        )
                    }
                    _actionResult.emit(Result.success(result.message))
                    onSuccess()
                }
                is SupportSessionResult.Failure -> {
                    val errMsg = when (val err = result.error) {
                        is SupportLookupError.Unauthorized -> {
                            purgeStoredGatewaySessionCredentials()
                            err.message
                        }
                        is SupportLookupError.Validation -> err.message
                        is SupportLookupError.MissingTicket -> err.message
                        is SupportLookupError.Unavailable -> err.message
                    }
                    _supportConversationsUiState.update { state ->
                        state.copy(
                            isSigningInGateway = false,
                            gatewaySignInError = errMsg,
                            hasGatewaySession = resolveGatewayAdminSessionAuth().hasCredentials()
                        )
                    }
                }
            }
        }
    }

    private fun purgeStoredGatewaySessionCredentials() {
        securityRepository.clearGatewayAdminSession()
        val baseUrl = ExternalPaymentGatewayConfig.normalizeBaseUrl(getGatewayBaseUrl())
        try {
            val cm = android.webkit.CookieManager.getInstance()
            if (baseUrl.isNotBlank()) {
                val existing = cm.getCookie(baseUrl).orEmpty()
                existing.split(";").forEach { segment ->
                    val name = segment.trim().substringBefore('=').trim()
                    if (name.isNotBlank()) {
                        cm.setCookie(baseUrl, "$name=; Max-Age=0; Path=/")
                    }
                }
            }
            cm.removeSessionCookies(null)
            cm.flush()
        } catch (_: Throwable) {
        }
    }

    fun clearGatewayAdminSession() {
        purgeStoredGatewaySessionCredentials()
        _supportConversationsUiState.update {
            it.copy(
                hasGatewaySession = false,
                gatewaySignInError = null,
                paginationError = null,
                photoStates = emptyMap()
            )
        }
        viewModelScope.launch {
            _actionResult.emit(Result.success("Gateway admin session cleared."))
        }
    }

    fun fetchSupportConversation(ticketIdOverride: String? = null) {
        val rawTicket = (ticketIdOverride ?: _supportConversationsUiState.value.ticketIdInput).trim()
        val activeUser = _currentUsername.value
        if (activeUser != null && !isCurrentUserAuthorizedForAdminNotifications()) {
            _supportConversationsUiState.update {
                it.copy(
                    isLoading = false,
                    isLoadingMore = false,
                    error = SupportLookupError.Unauthorized("You are not authorized to inspect admin support tickets.")
                )
            }
            return
        }

        val validTicket = AdminSupportConfig.validateTicketId(rawTicket)
        val cleanTicket = validTicket.getOrElse { err ->
            _supportConversationsUiState.update {
                it.copy(
                    ticketIdInput = rawTicket,
                    isLoading = false,
                    error = SupportLookupError.Validation(err.message ?: "Please enter a full support ticket ID.")
                )
            }
            return
        }

        if (_supportConversationsUiState.value.isLoading) return

        _supportConversationsUiState.update {
            it.copy(
                ticketIdInput = cleanTicket,
                isLoading = true,
                isLoadingMore = false,
                error = null,
                paginationError = null,
                photoStates = emptyMap(),
                hasGatewaySession = resolveGatewayAdminSessionAuth().hasCredentials()
            )
        }

        viewModelScope.launch {
            when (val result = adminSupportClient.getTicketConversation(ticketId = cleanTicket, after = null)) {
                is SupportLookupResult.Success -> {
                    val page = result.page
                    _supportConversationsUiState.update {
                        it.copy(
                            activeTicketId = page.ticketId,
                            status = page.status,
                            topic = page.topic,
                            messages = page.messages,
                            nextCursor = page.nextCursor,
                            historyIncomplete = page.historyIncomplete,
                            isLoading = false,
                            isLoadingMore = false,
                            error = null,
                            paginationError = null,
                            photoStates = emptyMap(),
                            hasGatewaySession = resolveGatewayAdminSessionAuth().hasCredentials()
                        )
                    }
                }
                is SupportLookupResult.Failure -> {
                    if (result.error is SupportLookupError.Unauthorized) {
                        purgeStoredGatewaySessionCredentials()
                    }
                    _supportConversationsUiState.update {
                        it.copy(
                            activeTicketId = if (result.error is SupportLookupError.MissingTicket) null else it.activeTicketId,
                            status = if (result.error is SupportLookupError.MissingTicket) null else it.status,
                            topic = if (result.error is SupportLookupError.MissingTicket) null else it.topic,
                            messages = if (result.error is SupportLookupError.MissingTicket) emptyList() else it.messages,
                            nextCursor = if (result.error is SupportLookupError.MissingTicket) null else it.nextCursor,
                            historyIncomplete = if (result.error is SupportLookupError.MissingTicket) false else it.historyIncomplete,
                            isLoading = false,
                            isLoadingMore = false,
                            error = result.error,
                            hasGatewaySession = resolveGatewayAdminSessionAuth().hasCredentials()
                        )
                    }
                }
            }
        }
    }

    fun loadMoreSupportMessages() {
        val state = _supportConversationsUiState.value
        val activeTicket = state.activeTicketId?.takeIf { it.isNotBlank() } ?: return
        val cursor = state.nextCursor?.takeIf { it.isNotBlank() } ?: return
        if (state.isLoading || state.isLoadingMore) return

        val activeUser = _currentUsername.value
        if (activeUser != null && !isCurrentUserAuthorizedForAdminNotifications()) {
            _supportConversationsUiState.update {
                it.copy(
                    paginationError = SupportLookupError.Unauthorized("You are not authorized to load more support messages.")
                )
            }
            return
        }

        _supportConversationsUiState.update {
            it.copy(
                isLoadingMore = true,
                paginationError = null
            )
        }

        viewModelScope.launch {
            when (val result = adminSupportClient.getTicketConversation(ticketId = activeTicket, after = cursor)) {
                is SupportLookupResult.Success -> {
                    val page = result.page
                    _supportConversationsUiState.update { latest ->
                        if (latest.activeTicketId != activeTicket) {
                            latest
                        } else {
                            val seenIds = latest.messages.asSequence().map { it.id }.toHashSet()
                            val appended = page.messages.filter { seenIds.add(it.id) }
                            val updatedCursor = page.nextCursor?.takeIf { it.isNotBlank() && it != cursor }
                            latest.copy(
                                status = page.status.ifBlank { latest.status.orEmpty() }.ifBlank { "UNKNOWN" },
                                topic = page.topic.ifBlank { latest.topic.orEmpty() }.ifBlank { "General Support" },
                                messages = latest.messages + appended,
                                nextCursor = updatedCursor,
                                historyIncomplete = latest.historyIncomplete || page.historyIncomplete,
                                isLoadingMore = false,
                                paginationError = null,
                                hasGatewaySession = resolveGatewayAdminSessionAuth().hasCredentials()
                            )
                        }
                    }
                }
                is SupportLookupResult.Failure -> {
                    if (result.error is SupportLookupError.Unauthorized) {
                        purgeStoredGatewaySessionCredentials()
                    }
                    _supportConversationsUiState.update { latest ->
                        latest.copy(
                            isLoadingMore = false,
                            paginationError = result.error,
                            hasGatewaySession = resolveGatewayAdminSessionAuth().hasCredentials()
                        )
                    }
                }
            }
        }
    }

    fun clearSupportConversationSearch() {
        _supportConversationsUiState.update { state ->
            SupportConversationsUiState(
                hasGatewaySession = state.hasGatewaySession
            )
        }
    }

    fun supportPhotoKey(ticketId: String, updateId: String): String = "${ticketId.trim()}::${updateId.trim()}"

    fun resetUnauthorizedSupportPhotos() {
        _supportConversationsUiState.update { state ->
            state.copy(
                hasGatewaySession = resolveGatewayAdminSessionAuth().hasCredentials(),
                photoStates = state.photoStates.filterValues { photoState ->
                    photoState !is SupportMessagePhotoState.Failed || !photoState.isUnauthorized
                }
            )
        }
    }

    fun loadSupportMessagePhoto(
        ticketId: String,
        updateId: String?,
        forceRetry: Boolean = false
    ) {
        val cleanTicket = ticketId.trim()
        val cleanUpdateId = updateId?.trim().orEmpty()
        if (cleanTicket.isBlank() || cleanUpdateId.isBlank()) return

        val key = supportPhotoKey(cleanTicket, cleanUpdateId)
        val existing = _supportConversationsUiState.value.photoStates[key]
        if (!forceRetry && (existing is SupportMessagePhotoState.Loading || existing is SupportMessagePhotoState.Loaded)) {
            return
        }

        val activeUser = _currentUsername.value
        if (activeUser != null && !isCurrentUserAuthorizedForAdminNotifications()) {
            _supportConversationsUiState.update { state ->
                state.copy(
                    photoStates = state.photoStates + (
                        key to SupportMessagePhotoState.Failed(
                            message = "Admin authorization required to load photo.",
                            isUnauthorized = true
                        )
                    )
                )
            }
            return
        }

        _supportConversationsUiState.update { state ->
            state.copy(
                photoStates = state.photoStates + (key to SupportMessagePhotoState.Loading)
            )
        }

        viewModelScope.launch {
            val photoResult = adminSupportClient.getSupportMessagePhoto(
                ticketId = cleanTicket,
                updateId = cleanUpdateId
            )
            val resolvedState = when (photoResult) {
                is SupportPhotoResult.Success -> {
                    val decoded = withContext(Dispatchers.Default) {
                        decodeSampledImageBitmap(photoResult.bytes, maxDimensionPx = 1440)
                    }
                    if (decoded != null) {
                        SupportMessagePhotoState.Loaded(decoded)
                    } else {
                        SupportMessagePhotoState.Failed("Photo is unavailable (unreadable image data).")
                    }
                }
                is SupportPhotoResult.Failure -> {
                    when (val err = photoResult.error) {
                        is SupportLookupError.Unauthorized -> {
                            purgeStoredGatewaySessionCredentials()
                            SupportMessagePhotoState.Failed(
                                message = err.message,
                                isUnauthorized = true
                            )
                        }
                        is SupportLookupError.MissingTicket -> SupportMessagePhotoState.Failed(
                            message = err.message
                        )
                        is SupportLookupError.Unavailable -> SupportMessagePhotoState.Failed(
                            message = err.message
                        )
                        is SupportLookupError.Validation -> SupportMessagePhotoState.Failed(
                            message = err.message
                        )
                    }
                }
            }

            val unauthorizedPhotoError = (photoResult as? SupportPhotoResult.Failure)?.error as? SupportLookupError.Unauthorized
            _supportConversationsUiState.update { latest ->
                if (latest.activeTicketId != cleanTicket) {
                    latest
                } else {
                    latest.copy(
                        photoStates = latest.photoStates + (key to resolvedState),
                        error = unauthorizedPhotoError ?: latest.error,
                        hasGatewaySession = resolveGatewayAdminSessionAuth().hasCredentials()
                    )
                }
            }
        }
    }

    private fun decodeSampledImageBitmap(
        bytes: ByteArray,
        maxDimensionPx: Int
    ): androidx.compose.ui.graphics.ImageBitmap? {
        return try {
            val boundsOptions = android.graphics.BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }
            android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, boundsOptions)
            val width = boundsOptions.outWidth
            val height = boundsOptions.outHeight
            if (width <= 0 || height <= 0) return null

            var sampleSize = 1
            while ((width / sampleSize) > maxDimensionPx || (height / sampleSize) > maxDimensionPx) {
                sampleSize *= 2
            }

            val decodeOptions = android.graphics.BitmapFactory.Options().apply {
                inSampleSize = sampleSize
            }
            val bitmap = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOptions)
                ?: return null
            bitmap.asImageBitmap()
        } catch (_: Throwable) {
            null
        }
    }

    private val _broadcastDispatchState = MutableStateFlow(BroadcastDispatchState())
    val broadcastDispatchState: StateFlow<BroadcastDispatchState> = _broadcastDispatchState.asStateFlow()

    fun resetBroadcastDispatchState() {
        if (!_broadcastDispatchState.value.isSending) {
            _broadcastDispatchState.value = BroadcastDispatchState()
        }
    }

    fun dispatchCustomMassMessage(
        subject: String,
        message: String,
        ctaLabel: String = "",
        ctaUrl: String = "",
        sendEmail: Boolean = true,
        sendInAppAlert: Boolean = true,
        testRecipientEmail: String? = null
    ) {
        val cleanSubject = subject.trim()
        val cleanMessage = message.trim()
        val cleanCtaLabel = ctaLabel.trim()
        val cleanCtaUrl = AdminBroadcastConfig.normalizeCtaUrl(ctaUrl).orEmpty()
        val adminCode = getAdminAccessCode().trim()
        val adminUsername = _currentUsername.value?.trim()?.takeIf { it.isNotBlank() } ?: "admin"

        if (cleanSubject.isBlank() || cleanMessage.isBlank()) {
            _broadcastDispatchState.value = BroadcastDispatchState(
                errorMessage = "Please enter both a subject/title and a message."
            )
            return
        }
        if (!sendEmail && !sendInAppAlert && testRecipientEmail == null) {
            _broadcastDispatchState.value = BroadcastDispatchState(
                errorMessage = "Select at least one channel (Email or In-App Notification)."
            )
            return
        }
        if (_broadcastDispatchState.value.isSending) return

        viewModelScope.launch {
            if (testRecipientEmail != null) {
                val cleanTestEmail = testRecipientEmail.trim().lowercase()
                if (!EmailOtpConfig.isValidEmailFormat(cleanTestEmail)) {
                    _broadcastDispatchState.value = BroadcastDispatchState(
                        errorMessage = "Enter a valid test email address first."
                    )
                    return@launch
                }
                val activeAdmin = _currentUsername.value?.let { repository.getUserOneShot(it) }
                val testRecipient = BroadcastRecipient(
                    email = cleanTestEmail,
                    username = activeAdmin?.username ?: "admin",
                    fullName = activeAdmin?.fullName?.ifBlank { "Valued Member" } ?: "Valued Member"
                )
                _broadcastDispatchState.value = BroadcastDispatchState(
                    isSending = true,
                    totalRecipients = 1,
                    statusMessage = "Sending test broadcast email to $cleanTestEmail..."
                )
                val res = adminBroadcastClient.sendBroadcastBatch(
                    subject = cleanSubject,
                    message = cleanMessage,
                    ctaLabel = cleanCtaLabel.ifBlank { null },
                    ctaUrl = cleanCtaUrl.ifBlank { null },
                    adminCode = adminCode,
                    adminUsername = adminUsername,
                    recipients = listOf(testRecipient)
                )
                if (res.isSuccess) {
                    val msg = "Test broadcast email sent to $cleanTestEmail!"
                    _broadcastDispatchState.value = BroadcastDispatchState(
                        isSending = false,
                        totalRecipients = 1,
                        processedCount = 1,
                        sentCount = 1,
                        statusMessage = msg
                    )
                    _actionResult.emit(Result.success(msg))
                } else {
                    val err = res.exceptionOrNull()?.message ?: "Test broadcast failed."
                    _broadcastDispatchState.value = BroadcastDispatchState(
                        isSending = false,
                        totalRecipients = 1,
                        processedCount = 1,
                        failedCount = 1,
                        errorMessage = err
                    )
                    _actionResult.emit(Result.failure(Exception(err)))
                }
                return@launch
            }

            _broadcastDispatchState.value = BroadcastDispatchState(
                isSending = true,
                statusMessage = "Preparing user list..."
            )

            // 1. Optional In-App Global Notification + Cloud Closed-App Broadcast Snapshot
            if (sendInAppAlert) {
                val sampleInAppText = cleanMessage
                    .replace("{name}", "Member", ignoreCase = true)
                    .replace("{username}", "Investor", ignoreCase = true)
                repository.addGlobalNotification(cleanSubject, sampleInAppText, cleanCtaUrl)
                publishCloudBroadcastAlert(cleanSubject, sampleInAppText, cleanCtaUrl)
            }

            if (!sendEmail) {
                val msg = "Alert published to all user terminals and closed-app cloud sync!"
                _broadcastDispatchState.value = BroadcastDispatchState(
                    isSending = false,
                    statusMessage = msg
                )
                _actionResult.emit(Result.success(msg))
                return@launch
            }

            // 2. Collect fresh cloud + local registered user emails
            val localUsers = repository.getAllUsersOneShot()
            val cloudUsers = try {
                firebaseManager.downloadAllUsers().getOrNull()?.map { it.user } ?: emptyList()
            } catch (_: Exception) {
                emptyList()
            }
            val recipients = AdminBroadcastConfig.deduplicateValidRecipients(cloudUsers + localUsers)
            if (recipients.isEmpty()) {
                val msg = if (sendInAppAlert) {
                    "In-app notification sent! No registered user email addresses found yet."
                } else {
                    "No registered user email addresses found."
                }
                _broadcastDispatchState.value = BroadcastDispatchState(
                    isSending = false,
                    statusMessage = if (sendInAppAlert) msg else null,
                    errorMessage = if (sendInAppAlert) null else msg
                )
                return@launch
            }

            val batches = AdminBroadcastConfig.chunkRecipients(recipients)
            var totalSent = 0
            var totalFailed = 0
            var processed = 0
            var lastError: String? = null

            _broadcastDispatchState.value = BroadcastDispatchState(
                isSending = true,
                totalRecipients = recipients.size,
                statusMessage = "Sending customized email to ${recipients.size} user(s)..."
            )

            for (batch in batches) {
                val res = adminBroadcastClient.sendBroadcastBatch(
                    subject = cleanSubject,
                    message = cleanMessage,
                    ctaLabel = cleanCtaLabel.ifBlank { null },
                    ctaUrl = cleanCtaUrl.ifBlank { null },
                    adminCode = adminCode,
                    adminUsername = adminUsername,
                    recipients = batch
                )
                processed += batch.size
                if (res.isSuccess) {
                    val body = res.getOrNull()
                    val sent = (body?.sentCount ?: batch.size).coerceAtLeast(0)
                    val failed = (body?.failedCount ?: 0).coerceAtLeast(0)
                    totalSent += sent
                    totalFailed += failed
                } else {
                    totalFailed += batch.size
                    lastError = res.exceptionOrNull()?.message
                }

                _broadcastDispatchState.value = BroadcastDispatchState(
                    isSending = true,
                    totalRecipients = recipients.size,
                    processedCount = processed,
                    sentCount = totalSent,
                    failedCount = totalFailed,
                    statusMessage = "Sending $processed / ${recipients.size}..."
                )
            }

            val summary = when {
                totalSent == 0 && totalFailed > 0 && sendInAppAlert ->
                    "In-App Alert posted (email broadcast blocked below)."
                else -> buildString {
                    append("Sent to $totalSent user(s)")
                    if (totalFailed > 0) append(" ($totalFailed failed)")
                    if (sendInAppAlert) append(" + In-App Alert posted")
                    append("!")
                }
            }

            _broadcastDispatchState.value = BroadcastDispatchState(
                isSending = false,
                totalRecipients = recipients.size,
                processedCount = recipients.size,
                sentCount = totalSent,
                failedCount = totalFailed,
                statusMessage = if (totalSent > 0 || sendInAppAlert) summary else null,
                errorMessage = if (totalSent == 0 && totalFailed > 0) (lastError ?: "Email broadcast failed.") else null
            )

            if (totalSent > 0) {
                _actionResult.emit(Result.success(summary))
            } else if (lastError != null) {
                _actionResult.emit(Result.failure(Exception(lastError)))
            }
        }
    }

    private fun trustedDevicePrefKey(username: String): String =
        "otp_trusted_user_${username.trim().removePrefix("@").lowercase()}"

    fun isDeviceTrustedForUser(username: String): Boolean {
        val clean = username.trim().removePrefix("@").lowercase()
        if (clean.isBlank()) return false
        return sharedPrefs.getBoolean(trustedDevicePrefKey(clean), false)
    }

    private fun markDeviceTrustedForUser(username: String) {
        val clean = username.trim().removePrefix("@").lowercase()
        if (clean.isNotBlank()) {
            sharedPrefs.edit().putBoolean(trustedDevicePrefKey(clean), true).apply()
        }
    }

    fun isSignUpEmailOtpEnabled(): Boolean =
        sharedPrefs.getBoolean("require_signup_email_otp", false)

    fun isNewDeviceLoginOtpEnabled(): Boolean =
        sharedPrefs.getBoolean("require_new_device_login_otp", false)

    fun saveEmailOtpSettings(requireSignUpOtp: Boolean, requireNewDeviceLoginOtp: Boolean) {
        sharedPrefs.edit()
            .putBoolean("require_signup_email_otp", requireSignUpOtp)
            .putBoolean("require_new_device_login_otp", requireNewDeviceLoginOtp)
            .apply()
        triggerSettingsUpdate()
        syncGlobalSettingsToCloud()
    }

    fun sendAdminTestEmailOtp(email: String) {
        val cleanEmail = email.trim().lowercase()
        viewModelScope.launch {
            if (!EmailOtpConfig.isValidEmailFormat(cleanEmail)) {
                _actionResult.emit(Result.failure(Exception("Please enter a valid recipient email address.")))
                return@launch
            }
            val res = emailOtpClient.sendOtp(
                email = cleanEmail,
                purpose = EmailOtpConfig.OtpPurpose.ADMIN_TEST,
                username = _currentUsername.value,
                fullName = "Admin Test"
            )
            if (res.isSuccess) {
                val msg = res.getOrNull()?.message?.takeIf { it.isNotBlank() }
                    ?: "Test OTP email dispatched to $cleanEmail!"
                _actionResult.emit(Result.success(msg))
            } else {
                _actionResult.emit(
                    Result.failure(res.exceptionOrNull() ?: Exception("Failed to dispatch test OTP email."))
                )
            }
        }
    }

    fun getGatewayBaseUrl(): String {
        val saved = sharedPrefs.getString("gateway_base_url", "") ?: ""
        if (saved.isBlank() || saved.contains(com.example.data.ExternalPaymentGatewayConfig.DEPRECATED_PREVIEW_HOST, ignoreCase = true)) {
            return com.example.data.ExternalPaymentGatewayConfig.PRODUCTION_BASE_URL
        }
        return com.example.data.ExternalPaymentGatewayConfig.normalizeBaseUrl(saved)
    }

    fun saveGatewayBaseUrl(url: String) {
        val normalized = com.example.data.ExternalPaymentGatewayConfig.normalizeBaseUrl(url)
        sharedPrefs.edit().putString("gateway_base_url", normalized).apply()
        syncGlobalSettingsToCloud()
        triggerSettingsUpdate()
    }

    fun buildHostedGatewayCheckoutUrl(paymentId: String): String =
        com.example.data.ExternalPaymentGatewayConfig.hostedCheckoutUrl(getGatewayBaseUrl(), paymentId)

    fun buildHostedGatewayCheckoutUrl(payment: com.example.data.PaymentResponse): String =
        com.example.data.ExternalPaymentGatewayConfig.hostedCheckoutUrl(getGatewayBaseUrl(), payment)

    suspend fun recordPendingExternalGatewayDeposit(
        payment: com.example.data.PaymentResponse,
        openReceiptModal: Boolean = true,
        senderName: String? = null,
        senderAccountNumber: String? = null,
        senderBankName: String? = null,
        proofReference: String? = null
    ): Boolean {
        val username = _currentUsername.value?.takeIf { it.isNotBlank() } ?: payment.username.trim()
        if (username.isBlank()) return false
        val hasExplicitSenderInfo = !senderName.isNullOrBlank() ||
            !senderAccountNumber.isNullOrBlank() ||
            !senderBankName.isNullOrBlank() ||
            !proofReference.isNullOrBlank()
        val result = repository.recordPendingExternalGatewayDeposit(
            username = username,
            paymentId = payment.paymentId,
            uniqueCode = payment.uniqueCode,
            dollarAmount = payment.dollarAmount,
            nairaAmount = payment.nairaAmount,
            exchangeRate = payment.exchangeRate,
            adminAccountNumber = payment.assignedAccountNumber,
            senderName = senderName,
            senderAccountNumber = senderAccountNumber,
            senderBankName = senderBankName,
            assignedBankName = payment.assignedBankName,
            proofReference = proofReference
        )
        val newlyInserted = result.getOrNull() == true
        if (newlyInserted || hasExplicitSenderInfo) {
            lastLocalLedgerMutationMs = System.currentTimeMillis()
            if (newlyInserted && openReceiptModal) {
                val matchedTx = repository.getTransactionsForUserOneShot(username)
                    .firstOrNull { it.type == "DEPOSIT" && it.paymentTransactionId == payment.paymentId }
                _activeReceiptModal.value = TransactionReceiptMapper.fromGatewayDeposit(
                    payment = payment,
                    statusResponse = null,
                    username = username,
                    referenceId = matchedTx?.resolvedReferenceId()
                )
            }
            cloudSyncMutex.withLock {
                backupUserToCloudSuspend(username)
            }
        }
        return newlyInserted
    }

    suspend fun markExternalGatewayDepositRejected(paymentId: String, uniqueCode: String): Boolean {
        val username = _currentUsername.value?.takeIf { it.isNotBlank() } ?: return false
        val updated = repository.markExternalGatewayDepositRejected(username, paymentId, uniqueCode).getOrNull() == true
        if (updated) {
            lastLocalLedgerMutationMs = System.currentTimeMillis()
            val matchedTx = repository.getTransactionsForUserOneShot(username)
                .firstOrNull { it.type == "DEPOSIT" && it.paymentTransactionId == paymentId }
            if (matchedTx != null) {
                _activeReceiptModal.value = TransactionReceiptMapper.fromInvestmentTransaction(
                    tx = matchedTx,
                    user = currentUser.value
                )
            }
            cloudSyncMutex.withLock {
                backupUserToCloudSuspend(username)
            }
        }
        return updated
    }

    private suspend fun syncPendingExternalGatewayDepositsInternal(username: String): Boolean {
        if (username.isBlank()) return false
        val pendingGatewayTxs = repository.getTransactionsForUserOneShot(username).filter {
            it.type == "DEPOSIT" &&
                it.status == "PENDING" &&
                it.depositMethod == "LOCAL_DEPOSIT_2" &&
                !it.paymentTransactionId.isNullOrBlank()
        }
        if (pendingGatewayTxs.isEmpty()) return false

        var anyChanged = false
        for (tx in pendingGatewayTxs) {
            val paymentId = tx.paymentTransactionId ?: continue
            val statusRes = externalGatewayClient.checkStatus(paymentId)
            val statusObj = statusRes.getOrNull() ?: continue
            when (statusObj.status) {
                com.example.data.ExternalPaymentStatus.APPROVED -> {
                    val creditAmount = if (statusObj.dollarAmount > 0.0) statusObj.dollarAmount else tx.totalAmount
                    val nairaAmount = if (statusObj.nairaAmount > 0.0) statusObj.nairaAmount else (tx.localCurrencyAmount ?: 0.0)
                    val credited = repository.creditExternalGatewayDeposit(
                        username = username,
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
                        anyChanged = true
                        lastLocalLedgerMutationMs = System.currentTimeMillis()
                        val updatedTx = repository.getTransactionsForUserOneShot(username)
                            .firstOrNull { it.type == "DEPOSIT" && it.paymentTransactionId == paymentId }
                        if (updatedTx != null) {
                            _activeReceiptModal.value = TransactionReceiptMapper.fromInvestmentTransaction(
                                tx = updatedTx,
                                user = currentUser.value
                            )
                        }
                        val idKey = com.example.notifications.PersonalAlertDiffEngine.transactionIdentityKey(tx)
                        com.example.notifications.AlertPayloadHelper.markPersonalEventsSeen(
                            sharedPrefs,
                            username,
                            listOf("tx_deposit_approved_$idKey")
                        )
                        val msg = "Gateway deposit of $${String.format("%,.2f", creditAmount)} confirmed & credited to your wallet!"
                        _actionResult.emit(Result.success(msg))
                    }
                }
                com.example.data.ExternalPaymentStatus.INVALID,
                com.example.data.ExternalPaymentStatus.EXPIRED -> {
                    val rejected = repository.markExternalGatewayDepositRejected(
                        username = username,
                        paymentId = statusObj.paymentId.ifBlank { paymentId },
                        uniqueCode = statusObj.uniqueCode
                    ).getOrNull() == true
                    if (rejected) {
                        anyChanged = true
                        lastLocalLedgerMutationMs = System.currentTimeMillis()
                        val updatedTx = repository.getTransactionsForUserOneShot(username)
                            .firstOrNull { it.type == "DEPOSIT" && it.paymentTransactionId == paymentId }
                        if (updatedTx != null) {
                            _activeReceiptModal.value = TransactionReceiptMapper.fromInvestmentTransaction(
                                tx = updatedTx,
                                user = currentUser.value
                            )
                        }
                    }
                }
                com.example.data.ExternalPaymentStatus.CUSTOMER_SUBMITTED_PROOF,
                com.example.data.ExternalPaymentStatus.PENDING_REVIEW -> {
                    if (!statusObj.resolvedSenderName.isNullOrBlank() ||
                        !statusObj.senderAccountNumber.isNullOrBlank() ||
                        !statusObj.senderBankName.isNullOrBlank()
                    ) {
                        repository.recordPendingExternalGatewayDeposit(
                            username = username,
                            paymentId = statusObj.paymentId.ifBlank { paymentId },
                            uniqueCode = statusObj.uniqueCode,
                            dollarAmount = if (statusObj.dollarAmount > 0.0) statusObj.dollarAmount else tx.totalAmount,
                            nairaAmount = if (statusObj.nairaAmount > 0.0) statusObj.nairaAmount else (tx.localCurrencyAmount ?: 0.0),
                            exchangeRate = tx.conversionRate ?: 0.0,
                            adminAccountNumber = statusObj.assignedAccountNumber ?: tx.adminAccountNumber,
                            senderName = statusObj.resolvedSenderName,
                            senderAccountNumber = statusObj.senderAccountNumber,
                            senderBankName = statusObj.senderBankName,
                            assignedBankName = statusObj.assignedBankName,
                            proofReference = statusObj.proofReference
                        )
                        anyChanged = true
                        lastLocalLedgerMutationMs = System.currentTimeMillis()
                    }
                }
                else -> Unit
            }
        }
        return anyChanged
    }

    suspend fun syncPendingExternalGatewayDeposits(username: String) {
        if (username.isBlank()) return
        cloudSyncMutex.withLock {
            val depChanged = syncPendingExternalGatewayDepositsInternal(username)
            val wthChanged = syncPendingExternalGatewayWithdrawalsInternal(username)
            if (depChanged || wthChanged) {
                backupUserToCloudSuspend(username)
            }
        }
    }

    fun syncPendingGatewayTransactionsForActiveUser() {
        val active = _currentUsername.value ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val expiredCount = runCatching {
                repository.expireStaleSyncronPendingDeposits(active)
            }.getOrDefault(0)
            if (expiredCount > 0) {
                lastLocalLedgerMutationMs = System.currentTimeMillis()
                backupUserToSupabase(active)
            }
            syncPendingExternalGatewayDeposits(active)
        }
    }

    fun cancelPendingTransaction(transactionId: Int, onResult: (Boolean) -> Unit = {}) {
        val active = _currentUsername.value?.takeIf { it.isNotBlank() }
        if (active == null) {
            onResult(false)
            return
        }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                repository.cancelPendingTransaction(transactionId, active)
            }
            if (result.isSuccess) {
                lastLocalLedgerMutationMs = System.currentTimeMillis()
                backupUserToSupabase(result.getOrDefault(active))
                _actionResult.emit(Result.success("Request cancelled. Any reserved withdrawal funds have been returned to your wallet."))
                onResult(true)
            } else {
                _actionResult.emit(
                    Result.failure(
                        result.exceptionOrNull() ?: Exception("Could not cancel this transaction.")
                    )
                )
                onResult(false)
            }
        }
    }

    private suspend fun syncPendingExternalGatewayWithdrawalsInternal(username: String): Boolean {
        if (username.isBlank()) return false
        val pendingGatewayWithdrawals = repository.getTransactionsForUserOneShot(username).filter {
            it.type == "WITHDRAWAL" &&
                it.status == "PENDING" &&
                !it.paymentTransactionId.isNullOrBlank()
        }
        if (pendingGatewayWithdrawals.isEmpty()) return false

        var anyChanged = false
        for (tx in pendingGatewayWithdrawals) {
            val withdrawalId = tx.paymentTransactionId ?: continue
            val statusRes = externalGatewayClient.checkWithdrawalStatus(withdrawalId)
            val statusObj = statusRes.getOrNull() ?: continue
            val reconciled = repository.reconcileExternalGatewayWithdrawal(
                username = username,
                withdrawalId = statusObj.withdrawalId.ifBlank { withdrawalId },
                status = statusObj.status,
                payoutReference = statusObj.payoutReference,
                rejectionReason = statusObj.rejectionReason
            ).getOrNull() == true
            if (reconciled) {
                anyChanged = true
                lastLocalLedgerMutationMs = System.currentTimeMillis()
                if (statusObj.status.isTerminal) {
                    val refreshedTx = repository.getTransactionsForUserOneShot(username)
                        .firstOrNull { it.type == "WITHDRAWAL" && it.paymentTransactionId == withdrawalId }
                    val resolvedId = statusObj.withdrawalId.ifBlank { withdrawalId }
                    val synthesized = WithdrawalResponse(
                        withdrawalId = resolvedId,
                        status = statusObj.status,
                        channel = statusObj.channel ?: (refreshedTx?.depositMethod ?: "BANK"),
                        grossDollarAmount = statusObj.grossDollarAmount.takeIf { it > 0.0 } ?: (refreshedTx?.totalAmount ?: 0.0),
                        taxPercentage = statusObj.taxPercentage,
                        netDollarAmount = statusObj.netDollarAmount,
                        exchangeRate = statusObj.exchangeRate.takeIf { it > 0.0 } ?: (refreshedTx?.conversionRate ?: 0.0),
                        localCurrencyAmount = statusObj.localCurrencyAmount.takeIf { it > 0.0 } ?: (refreshedTx?.localCurrencyAmount ?: 0.0),
                        localCurrencyCode = statusObj.localCurrencyCode ?: if (refreshedTx?.depositMethod.equals("CRYPTO", ignoreCase = true)) "USDT" else "NGN",
                        isAuto = refreshedTx?.isAuto == true,
                        createdAt = statusObj.createdAt,
                        updatedAt = statusObj.updatedAt
                    )
                    _activeReceiptModal.value = TransactionReceiptMapper.fromGatewayWithdrawal(
                        response = synthesized,
                        statusResponse = statusObj,
                        username = username,
                        user = currentUser.value,
                        referenceId = refreshedTx?.resolvedReferenceId()
                    )
                }
            }
            val currentUi = _gatewayWithdrawalState.value
            if (currentUi is GatewayWithdrawalUiState.Submitted &&
                currentUi.response.withdrawalId == withdrawalId
            ) {
                _gatewayWithdrawalState.value = currentUi.copy(
                    statusResponse = statusObj,
                    isRefreshingStatus = false
                )
            }
        }
        if (anyChanged) {
            appendLiveWithdrawalAlertAndPublishSuspend(username)
        }
        return anyChanged
    }

    suspend fun hasApprovedGatewayDeposit(paymentId: String, uniqueCode: String): Boolean {
        val username = _currentUsername.value?.takeIf { it.isNotBlank() } ?: return false
        return repository.hasApprovedGatewayDeposit(username, paymentId, uniqueCode)
    }

    suspend fun creditExternalGatewayDeposit(
        payment: com.example.data.PaymentResponse,
        statusResponse: com.example.data.PaymentStatusResponse
    ): Boolean {
        val username = _currentUsername.value?.takeIf { it.isNotBlank() } ?: payment.username.trim()
        if (username.isBlank()) return false
        val creditAmount = if (statusResponse.dollarAmount > 0.0) statusResponse.dollarAmount else payment.dollarAmount
        val nairaAmount = if (statusResponse.nairaAmount > 0.0) statusResponse.nairaAmount else payment.nairaAmount
        val result = repository.creditExternalGatewayDeposit(
            username = username,
            paymentId = payment.paymentId,
            uniqueCode = payment.uniqueCode,
            dollarAmount = creditAmount,
            nairaAmount = nairaAmount,
            exchangeRate = payment.exchangeRate,
            adminAccountNumber = statusResponse.assignedAccountNumber?.takeIf { it.isNotBlank() } ?: payment.assignedAccountNumber,
            senderName = statusResponse.resolvedSenderName,
            senderAccountNumber = statusResponse.senderAccountNumber,
            senderBankName = statusResponse.senderBankName,
            assignedBankName = statusResponse.assignedBankName?.takeIf { it.isNotBlank() } ?: payment.assignedBankName
        )
        if (result.getOrNull() == true) {
            lastLocalLedgerMutationMs = System.currentTimeMillis()
            val matchedTx = repository.getTransactionsForUserOneShot(username)
                .firstOrNull { it.type == "DEPOSIT" && it.paymentTransactionId == payment.paymentId }
            _activeReceiptModal.value = TransactionReceiptMapper.fromGatewayDeposit(
                payment = payment,
                statusResponse = statusResponse,
                username = username,
                referenceId = matchedTx?.resolvedReferenceId()
            )
            val msg = "Gateway deposit of $${String.format("%,.2f", creditAmount)} has been verified and credited to your wallet."
            _actionResult.emit(Result.success(msg))
            showSystemNotification(
                title = "Deposit Approved & Credited",
                message = msg,
                channelId = com.example.notifications.ZeloxNotificationHelper.CHANNEL_ACCOUNT_ALERTS,
                category = "DEPOSIT"
            )
            cloudSyncMutex.withLock {
                backupUserToCloudSuspend(username)
            }
            viewModelScope.launch(Dispatchers.IO) {
                val recipient = repository.getUserByUsernameNormalized(username)
                val email = recipient?.email?.trim().orEmpty()
                if (com.example.data.SyncronEmailRules.isValidEmail(email)) {
                    val rate = payment.exchangeRate.takeIf { it > 0.0 } ?: getAdminNairaRate()
                    val ref = matchedTx?.resolvedReferenceId()?.ifBlank { payment.paymentId } ?: payment.paymentId
                    val emailRes = syncronEmailClient.sendDepositReceipt(
                        com.example.data.DepositReceiptRequest(
                            toEmail = email,
                            fullName = recipient?.fullName?.ifBlank { recipient.username } ?: username,
                            usdAmount = creditAmount,
                            ngnAmount = if (nairaAmount > 0.0) nairaAmount else creditAmount * rate,
                            exchangeRate = rate,
                            newBalance = recipient?.cashBalance ?: 0.0,
                            reference = ref,
                            paymentMethod = com.example.data.SyncronEmailRules.resolveDepositMethodLabel("LOCAL_DEPOSIT_2"),
                            date = com.example.data.SyncronEmailRules.formatReceiptDate(matchedTx?.timestamp ?: System.currentTimeMillis())
                        )
                    )
                    if (emailRes.isFailure) {
                        android.util.Log.w("ZeloxEmail", "Local Deposits 2 receipt email failed: ${emailRes.exceptionOrNull()?.message}")
                    }
                }
            }
            return true
        }
        return false
    }

    fun isLocalDeposits2Enabled(): Boolean = sharedPrefs.getBoolean("local_deposits_2_enabled", true)
    fun saveLocalDeposits2Enabled(enabled: Boolean) {
        sharedPrefs.edit().putBoolean("local_deposits_2_enabled", enabled).apply()
        syncGlobalSettingsToCloud()
        triggerSettingsUpdate()
    }

    private val syncronBridgeClient: com.example.data.SyncronBridgeClient by lazy {
        com.example.data.SyncronBridgeClient(getApplication())
    }

    fun isBankDepositEnabled(): Boolean = sharedPrefs.getBoolean("bank_deposit_enabled", true)
    fun isCryptoDepositEnabled(): Boolean = sharedPrefs.getBoolean("crypto_deposit_enabled", true)
    fun isSyncronDepositEnabled(): Boolean = sharedPrefs.getBoolean("syncron_deposit_enabled", true)

    fun saveDepositMethodToggles(
        bankEnabled: Boolean,
        cryptoEnabled: Boolean,
        localDeposits2Enabled: Boolean,
        syncronEnabled: Boolean
    ) {
        sharedPrefs.edit()
            .putBoolean("bank_deposit_enabled", bankEnabled)
            .putBoolean("crypto_deposit_enabled", cryptoEnabled)
            .putBoolean("local_deposits_2_enabled", localDeposits2Enabled)
            .putBoolean("syncron_deposit_enabled", syncronEnabled)
            .apply()
        syncGlobalSettingsToCloud()
        triggerSettingsUpdate()
    }

    fun observeOwnSyncronDeposits(): Flow<List<com.example.data.BridgeDepositRecord>> =
        syncronBridgeClient.observeOwnDeposits()

    suspend fun createSyncronBridgeDeposit(
        ngnAmount: Double,
        idempotencyKey: String,
        usdAmount: Double? = null
    ): Result<com.example.data.BridgeDepositRecord> {
        val result = syncronBridgeClient.createDeposit(ngnAmount, idempotencyKey, usdAmount)
        val created = result.getOrNull()
        val active = _currentUsername.value?.takeIf { it.isNotBlank() }
        if (created != null && created.reference.isNotBlank() && active != null) {
            val resolvedUsd = when {
                created.usdAmount > 0.0 -> created.usdAmount
                usdAmount != null && usdAmount > 0.0 -> usdAmount
                created.exchangeRate > 0.0 && created.ngnAmount > 0.0 -> created.ngnAmount / created.exchangeRate
                else -> 0.0
            }
            val resolvedRate = created.exchangeRate.takeIf { it > 0.0 } ?: getAdminNairaRate()
            if (resolvedUsd > 0.0) {
                withContext(Dispatchers.IO) {
                    val inserted = repository.recordPendingSyncronDeposit(
                        username = active,
                        reference = created.reference,
                        usdAmount = resolvedUsd,
                        ngnAmount = created.ngnAmount.takeIf { it > 0.0 } ?: ngnAmount,
                        exchangeRate = resolvedRate,
                        createdAtMs = created.createdAtMs.takeIf { it > 0L } ?: System.currentTimeMillis()
                    ).getOrDefault(false)
                    if (inserted) {
                        lastLocalLedgerMutationMs = System.currentTimeMillis()
                        backupUserToSupabase(active)
                    }
                }
            }
        }
        return result
    }

    suspend fun getSyncronBridgeDepositStatus(
        reference: String
    ): Result<com.example.data.BridgeDepositRecord> {
        val result = syncronBridgeClient.getDepositStatus(reference)
        val updated = result.getOrNull()
        if (updated != null && updated.status == com.example.data.BridgeDepositStatus.CREDITED) {
            syncSyncronDepositCredited(updated)
        }
        return result
    }

    suspend fun syncSyncronDepositCredited(record: com.example.data.BridgeDepositRecord) {
        val active = _currentUsername.value?.takeIf { it.isNotBlank() } ?: return
        if (record.reference.isBlank()) return
        withContext(Dispatchers.IO) {
            val resolvedRate = record.exchangeRate.takeIf { it > 0.0 } ?: getAdminNairaRate()
            val resolvedUsd = when {
                record.usdAmount > 0.0 -> record.usdAmount
                resolvedRate > 0.0 && record.ngnAmount > 0.0 -> record.ngnAmount / resolvedRate
                else -> 0.0
            }
            val changed = repository.markSyncronDepositCredited(
                username = active,
                reference = record.reference,
                usdAmount = resolvedUsd,
                ngnAmount = record.ngnAmount,
                exchangeRate = resolvedRate,
                createdAtMs = record.createdAtMs.takeIf { it > 0L } ?: System.currentTimeMillis()
            ).getOrDefault(false)
            if (changed) {
                lastLocalLedgerMutationMs = System.currentTimeMillis()
                backupUserToSupabase(active)
            }
        }
    }

    fun refreshActiveUserBalanceFromCloud() {
        val activeUsername = _currentUsername.value?.takeIf { it.isNotBlank() } ?: return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val res = firebaseManager.downloadUserBackup(activeUsername)
                val backup = res.getOrNull() ?: return@launch
                repository.restoreUserFromBackup(backup)
            }
        }
    }

    private val _gatewayWithdrawalState = MutableStateFlow<GatewayWithdrawalUiState>(GatewayWithdrawalUiState.Idle)
    val gatewayWithdrawalState: StateFlow<GatewayWithdrawalUiState> = _gatewayWithdrawalState.asStateFlow()

    fun resetGatewayWithdrawalState() {
        _gatewayWithdrawalState.value = GatewayWithdrawalUiState.Idle
    }

    private fun round2(value: Double): Double = kotlin.math.round(value * 100.0) / 100.0

    internal fun buildCreateWithdrawalRequest(
        user: User,
        amount: Double,
        isCrypto: Boolean,
        convertToNaira: Boolean,
        taxPercentage: Double,
        exchangeRate: Double,
        isAuto: Boolean,
        idempotencyKey: String
    ): CreateWithdrawalRequest {
        val gross = round2(amount)
        val taxPct = round2(taxPercentage)
        val netDollar = round2(gross * (1.0 - taxPct / 100.0))
        val rate = round2(exchangeRate)
        val localAmount = round2(netDollar * rate)
        val localCode = when {
            convertToNaira -> "NGN"
            isCrypto -> "USDT"
            else -> "USD"
        }
        val cleanUser = user.username.trim()
        return CreateWithdrawalRequest(
            idempotencyKey = idempotencyKey,
            username = cleanUser,
            userId = cleanUser,
            channel = if (isCrypto) "CRYPTO" else "BANK",
            grossDollarAmount = gross,
            taxPercentage = taxPct,
            netDollarAmount = netDollar,
            exchangeRate = rate,
            localCurrencyAmount = localAmount,
            localCurrencyCode = localCode,
            bankName = if (!isCrypto) user.boundBankName?.trim().orEmpty() else null,
            accountNumber = if (!isCrypto) user.boundBankAccount?.trim().orEmpty() else null,
            accountName = if (!isCrypto) user.fullName.trim().ifBlank { cleanUser } else null,
            cryptoNetwork = if (isCrypto) "USDT_TRC20" else null,
            walletAddress = if (isCrypto) user.boundCryptoAddress?.trim().orEmpty() else null,
            isAuto = isAuto
        )
    }

    // Withdraw cash via live Vercel Withdrawal Gateway (POST /api/v1/withdrawals/create)
    fun withdraw(
        amount: Double,
        isCrypto: Boolean = false,
        convertToNaira: Boolean = true,
        idempotencyKey: String = java.util.UUID.randomUUID().toString()
    ) {
        val username = _currentUsername.value ?: return
        val taxPercentage = round2(getWithdrawalTaxPercentage())
        val exchangeRate = if (convertToNaira) round2(getAdminWithdrawalNairaRate()) else 1.0

        viewModelScope.launch {
            _gatewayWithdrawalState.value = GatewayWithdrawalUiState.Submitting(idempotencyKey)

            val prereq = withContext(Dispatchers.IO) {
                repository.validateWithdrawalPrerequisites(
                    username = username,
                    amount = amount,
                    isCrypto = isCrypto,
                    maxWithdrawalsPerDay = getMaxWithdrawalsPerDay(),
                    globalWithdrawalLocked = isGlobalWithdrawalLocked(),
                    minWithdrawal = getMinWithdrawal()
                )
            }
            if (prereq.isFailure) {
                val msg = prereq.exceptionOrNull()?.message ?: "Withdrawal validation failed."
                _gatewayWithdrawalState.value = GatewayWithdrawalUiState.Error(msg, idempotencyKey)
                _actionResult.emit(Result.failure(Exception(msg)))
                return@launch
            }
            val user = prereq.getOrThrow()

            val request = buildCreateWithdrawalRequest(
                user = user,
                amount = amount,
                isCrypto = isCrypto,
                convertToNaira = convertToNaira,
                taxPercentage = taxPercentage,
                exchangeRate = exchangeRate,
                isAuto = false,
                idempotencyKey = idempotencyKey
            )

            val gatewayResult = externalGatewayClient.createWithdrawal(request)
            if (gatewayResult.isFailure) {
                val err = gatewayResult.exceptionOrNull()
                val isConflict = (err as? GatewayHttpException)?.statusCode == 409
                val msg = err?.message ?: "Could not submit withdrawal to gateway."
                _gatewayWithdrawalState.value = GatewayWithdrawalUiState.Error(
                    message = msg,
                    idempotencyKey = idempotencyKey,
                    isConflict409 = isConflict
                )
                _actionResult.emit(Result.failure(Exception(msg)))
                return@launch
            }

            val gwResponse = gatewayResult.getOrThrow()
            val localResult = repository.withdrawCash(
                username = user.username,
                amount = amount,
                isCrypto = isCrypto,
                maxWithdrawalsPerDay = getMaxWithdrawalsPerDay(),
                globalWithdrawalLocked = isGlobalWithdrawalLocked(),
                taxPercentage = taxPercentage,
                conversionRate = exchangeRate,
                convertToNaira = convertToNaira,
                minWithdrawal = getMinWithdrawal(),
                externalWithdrawalId = gwResponse.withdrawalId
            )

            if (localResult.isSuccess) {
                lastLocalLedgerMutationMs = System.currentTimeMillis()
                _gatewayWithdrawalState.value = GatewayWithdrawalUiState.Submitted(response = gwResponse)
                val insertedTx = repository.getTransactionsForUserOneShot(user.username)
                    .firstOrNull { it.type == "WITHDRAWAL" && it.paymentTransactionId == gwResponse.withdrawalId }
                _activeReceiptModal.value = TransactionReceiptMapper.fromGatewayWithdrawal(
                    response = gwResponse,
                    statusResponse = null,
                    username = user.username,
                    user = user,
                    referenceId = insertedTx?.resolvedReferenceId()
                )
                _actionResult.emit(
                    Result.success("Withdrawal submitted (${gwResponse.withdrawalId}). Status: ${gwResponse.status.displayLabel}.")
                )
                backupActiveUserToSupabase()
            } else {
                val msg = localResult.exceptionOrNull()?.message ?: "Withdrawal local recording failed."
                _gatewayWithdrawalState.value = GatewayWithdrawalUiState.Error(msg, idempotencyKey)
                _actionResult.emit(Result.failure(Exception(msg)))
            }
        }
    }

    fun refreshGatewayWithdrawalStatus(withdrawalId: String, showFeedback: Boolean = true) {
        val active = _currentUsername.value ?: return
        val cleanId = withdrawalId.trim()
        if (cleanId.isBlank()) return

        viewModelScope.launch {
            val currentUi = _gatewayWithdrawalState.value
            if (currentUi is GatewayWithdrawalUiState.Submitted && currentUi.response.withdrawalId == cleanId) {
                _gatewayWithdrawalState.value = currentUi.copy(isRefreshingStatus = true)
            }

            val statusRes = externalGatewayClient.checkWithdrawalStatus(cleanId)
            if (statusRes.isFailure) {
                val err = statusRes.exceptionOrNull()
                val msg = err?.message ?: "Could not check withdrawal status."
                if (currentUi is GatewayWithdrawalUiState.Submitted && currentUi.response.withdrawalId == cleanId) {
                    _gatewayWithdrawalState.value = currentUi.copy(isRefreshingStatus = false)
                }
                if (showFeedback) {
                    _actionResult.emit(Result.failure(Exception(msg)))
                }
                return@launch
            }

            val statusObj = statusRes.getOrThrow()
            val latestUi = _gatewayWithdrawalState.value
            if (latestUi is GatewayWithdrawalUiState.Submitted && latestUi.response.withdrawalId == cleanId) {
                _gatewayWithdrawalState.value = latestUi.copy(
                    statusResponse = statusObj,
                    isRefreshingStatus = false
                )
            } else if (showFeedback) {
                val resolvedId = statusObj.withdrawalId.ifBlank { cleanId }
                val synthesized = WithdrawalResponse(
                    withdrawalId = resolvedId,
                    status = statusObj.status,
                    channel = statusObj.channel ?: "BANK",
                    grossDollarAmount = statusObj.grossDollarAmount,
                    taxPercentage = statusObj.taxPercentage,
                    netDollarAmount = statusObj.netDollarAmount,
                    exchangeRate = statusObj.exchangeRate,
                    localCurrencyAmount = statusObj.localCurrencyAmount,
                    localCurrencyCode = statusObj.localCurrencyCode ?: "NGN",
                    createdAt = statusObj.createdAt,
                    updatedAt = statusObj.updatedAt
                )
                _gatewayWithdrawalState.value = GatewayWithdrawalUiState.Submitted(
                    response = synthesized,
                    statusResponse = statusObj,
                    isRefreshingStatus = false
                )
            }

            val changed = repository.reconcileExternalGatewayWithdrawal(
                username = active,
                withdrawalId = statusObj.withdrawalId.ifBlank { cleanId },
                status = statusObj.status,
                payoutReference = statusObj.payoutReference,
                rejectionReason = statusObj.rejectionReason
            ).getOrNull() == true

            if (changed) {
                lastLocalLedgerMutationMs = System.currentTimeMillis()
                if (statusObj.status.isTerminal) {
                    val refreshedTx = repository.getTransactionsForUserOneShot(active)
                        .firstOrNull { it.type == "WITHDRAWAL" && it.paymentTransactionId == (statusObj.withdrawalId.ifBlank { cleanId }) }
                    val modalResponse = (_gatewayWithdrawalState.value as? GatewayWithdrawalUiState.Submitted)?.response
                        ?: WithdrawalResponse(
                            withdrawalId = statusObj.withdrawalId.ifBlank { cleanId },
                            status = statusObj.status,
                            channel = statusObj.channel ?: "BANK",
                            grossDollarAmount = statusObj.grossDollarAmount,
                            taxPercentage = statusObj.taxPercentage,
                            netDollarAmount = statusObj.netDollarAmount,
                            exchangeRate = statusObj.exchangeRate,
                            localCurrencyAmount = statusObj.localCurrencyAmount,
                            localCurrencyCode = statusObj.localCurrencyCode ?: "NGN",
                            createdAt = statusObj.createdAt,
                            updatedAt = statusObj.updatedAt
                        )
                    _activeReceiptModal.value = TransactionReceiptMapper.fromGatewayWithdrawal(
                        response = modalResponse,
                        statusResponse = statusObj,
                        username = active,
                        user = currentUser.value,
                        referenceId = refreshedTx?.resolvedReferenceId()
                    )
                }
                cloudSyncMutex.withLock {
                    backupUserToCloudSuspend(active)
                }
            }

            if (showFeedback) {
                val info = buildString {
                    append("Withdrawal Status: ${statusObj.status.displayLabel}")
                    statusObj.payoutReference?.takeIf { it.isNotBlank() }?.let { append(" • Payout Ref: $it") }
                    statusObj.rejectionReason?.takeIf { it.isNotBlank() }?.let { append(" • Reason: $it") }
                }
                _actionResult.emit(Result.success(info))
            }
        }
    }

    // Bindings
    fun bindBank(bankName: String, accountNumber: String, pin: String) {
        val username = _currentUsername.value ?: return
        viewModelScope.launch {
            val result = repository.bindBankAccount(username, bankName, accountNumber, pin) { clashRecord ->
                recordBankFraudClash(clashRecord)
            }
            if (result.isSuccess) {
                _actionResult.emit(Result.success("Success: Recipient settlement bank account updated."))
                backupActiveUserToSupabase()
            } else {
                _actionResult.emit(Result.failure(result.exceptionOrNull() ?: Exception("Task failed.")))
            }
        }
    }

    fun completeMandatoryPayoutSetup(
        fullName: String,
        bankName: String,
        accountNumber: String,
        withdrawalPin: String,
        confirmPin: String,
        onResult: (Result<String>) -> Unit
    ) {
        val username = _currentUsername.value ?: run {
            onResult(Result.failure(Exception("Session expired. Please log in again.")))
            return
        }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                repository.completeMandatoryPayoutProfile(
                    username = username,
                    fullName = fullName,
                    bankName = bankName,
                    accountNumber = accountNumber,
                    withdrawalPin = withdrawalPin,
                    confirmPin = confirmPin
                ) { clashRecord ->
                    recordBankFraudClash(clashRecord)
                }
            }
            if (result.isSuccess) {
                lastLocalLedgerMutationMs = System.currentTimeMillis()
                backupActiveUserToSupabase()
                val msg = "Payout profile verified! PIN, bank details, and matching account name saved."
                onResult(Result.success(msg))
                _actionResult.emit(Result.success(msg))
            } else {
                val err = result.exceptionOrNull() ?: Exception("Failed to save payout profile.")
                onResult(Result.failure(err))
            }
        }
    }

    fun bindCrypto(address: String, pin: String) {
        val username = _currentUsername.value ?: return
        viewModelScope.launch {
            val result = repository.bindCryptoAddress(username, address, pin)
            if (result.isSuccess) {
                _actionResult.emit(Result.success("Success: Crypto wallet address bound."))
                backupActiveUserToSupabase()
            } else {
                _actionResult.emit(Result.failure(result.exceptionOrNull() ?: Exception("Task failed.")))
            }
        }
    }

    fun changePassword(oldPass: String, newPass: String) {
        val username = _currentUsername.value ?: return
        viewModelScope.launch {
            val result = repository.updatePassword(username, oldPass, newPass)
            if (result.isSuccess) {
                _actionResult.emit(Result.success("Success: Security password altered."))
                backupActiveUserToSupabase()
            } else {
                _actionResult.emit(Result.failure(result.exceptionOrNull() ?: Exception("Security update failed.")))
            }
        }
    }

    fun adminChangeUserFullName(targetUsername: String, newName: String) {
        val actor = _currentUsername.value
        if (actor.isNullOrBlank() || !isUserAdminAuthorized(actor)) {
            viewModelScope.launch {
                _actionResult.emit(Result.failure(Exception("Admin permission is required to edit a user's name.")))
            }
            return
        }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                repository.adminUpdateUserFullName(targetUsername, newName)
            }
            if (result.isSuccess) {
                val updated = result.getOrNull()!!
                recordAdminAudit(
                    target = updated.username,
                    action = AdminAuditAction.NAME_UPDATED,
                    details = "Full name updated to \"${updated.fullName}\""
                )
                _actionResult.emit(Result.success("Admin Panel: Updated full name for @${updated.username} to \"${updated.fullName}\"."))
                backupUserToSupabase(updated.username)
            } else {
                _actionResult.emit(Result.failure(result.exceptionOrNull() ?: Exception("Failed to update full name.")))
            }
        }
    }

    fun adminChangeUserPassword(targetUsername: String, newPass: String) {
        val actor = _currentUsername.value
        if (actor.isNullOrBlank() || !isUserAdminAuthorized(actor)) {
            viewModelScope.launch {
                _actionResult.emit(Result.failure(Exception("Admin permission is required to reset a user's password.")))
            }
            return
        }
        viewModelScope.launch {
            val result = repository.adminUpdateUserPassword(targetUsername, newPass)
            if (result.isSuccess) {
                securityRepository.rateLimiter.recordSuccess(AuthRateLimiter.Scope.LOGIN, targetUsername)
                recordAdminAudit(
                    target = targetUsername,
                    action = AdminAuditAction.PASSWORD_RESET,
                    details = "Account password reset and login lockout cleared"
                )
                _actionResult.emit(Result.success("Admin Panel: Successfully updated password for @$targetUsername."))
                backupUserToSupabase(targetUsername)
            } else {
                _actionResult.emit(Result.failure(result.exceptionOrNull() ?: Exception("Failed to update password.")))
            }
        }
    }

    fun adminChangeUserWithdrawalPin(targetUsername: String, newPin: String) {
        val actor = _currentUsername.value
        if (actor.isNullOrBlank() || !isUserAdminAuthorized(actor)) {
            viewModelScope.launch {
                _actionResult.emit(Result.failure(Exception("Admin permission is required to edit a user's withdrawal PIN.")))
            }
            return
        }
        viewModelScope.launch {
            val result = repository.updateUserWithdrawalPin(targetUsername, newPin)
            if (result.isSuccess) {
                securityRepository.rateLimiter.recordSuccess(AuthRateLimiter.Scope.PIN_CHECK, targetUsername)
                val actionDesc = if (newPin.isBlank()) "cleared" else "updated"
                recordAdminAudit(
                    target = targetUsername,
                    action = if (newPin.isBlank()) AdminAuditAction.PIN_CLEARED else AdminAuditAction.PIN_UPDATED,
                    details = "Withdrawal PIN $actionDesc and PIN lockout cleared"
                )
                _actionResult.emit(Result.success("Admin Panel: Successfully $actionDesc withdrawal PIN for @$targetUsername."))
                backupUserToSupabase(targetUsername)
            } else {
                _actionResult.emit(Result.failure(result.exceptionOrNull() ?: Exception("Failed to update withdrawal PIN.")))
            }
        }
    }

    fun getFaceMinMatchThreshold(): Float {
        val raw = sharedPrefs.getString("face_min_match_threshold", null)?.toFloatOrNull()
            ?: com.example.ui.face.FaceSignatureCodec.DEFAULT_MIN_MATCH_THRESHOLD
        return com.example.ui.face.FaceSignatureCodec.clampThreshold(raw)
    }

    fun saveFaceMinMatchThreshold(threshold: Float) {
        val clamped = com.example.ui.face.FaceSignatureCodec.clampThreshold(threshold)
        sharedPrefs.edit()
            .putString("face_min_match_threshold", clamped.toString())
            .apply()
        triggerSettingsUpdate()
        syncGlobalSettingsToCloud()
    }

    private val _fraudBanNotice = MutableStateFlow<com.example.ui.face.FraudBanNotice?>(null)
    val fraudBanNotice: StateFlow<com.example.ui.face.FraudBanNotice?> = _fraudBanNotice.asStateFlow()

    fun dismissFraudBanNotice() {
        _fraudBanNotice.value = null
    }

    private val _duplicateFaceReviewNotice = MutableStateFlow<com.example.ui.face.DuplicateFaceReviewNotice?>(null)
    val duplicateFaceReviewNotice: StateFlow<com.example.ui.face.DuplicateFaceReviewNotice?> = _duplicateFaceReviewNotice.asStateFlow()

    fun dismissDuplicateFaceReviewNotice() {
        _duplicateFaceReviewNotice.value = null
    }

    fun getBannedFraudEmails(): Set<String> =
        com.example.ui.face.BannedEmailCodec.decode(
            sharedPrefs.getString("banned_fraud_emails_list", "")
        )

    private fun isEmailFraudBannedLocally(email: String): Boolean =
        com.example.ui.face.BannedEmailCodec.isBanned(email, getBannedFraudEmails())

    private fun addBannedFraudEmailLocally(email: String) {
        val clean = com.example.ui.face.BannedEmailCodec.normalizeEmail(email)
        if (clean.isBlank()) return
        val updated = getBannedFraudEmails() + clean
        sharedPrefs.edit()
            .putString("banned_fraud_emails_list", com.example.ui.face.BannedEmailCodec.encode(updated))
            .apply()
        triggerSettingsUpdate()
    }

    private suspend fun checkIsEmailBannedAny(email: String): Boolean {
        val clean = com.example.ui.face.BannedEmailCodec.normalizeEmail(email)
        if (clean.isBlank()) return false
        if (isEmailFraudBannedLocally(clean)) return true
        if (firebaseManager.isNetworkConnected() && firebaseManager.isFirebaseSignedIn()) {
            val (restricted, reason) = firebaseManager.checkIsCredentialRestricted("", clean)
            if (restricted && reason.contains("banned", ignoreCase = true)) {
                addBannedFraudEmailLocally(clean)
                return true
            }
        }
        return false
    }

    fun adminUnbanFraudEmail(email: String) {
        val actor = _currentUsername.value
        if (actor.isNullOrBlank() || !isUserAdminAuthorized(actor)) {
            viewModelScope.launch {
                _actionResult.emit(Result.failure(Exception("Admin permission is required to unban an email.")))
            }
            return
        }
        val clean = com.example.ui.face.BannedEmailCodec.normalizeEmail(email)
        if (clean.isBlank()) return
        viewModelScope.launch {
            val updated = getBannedFraudEmails().filterNot { it == clean }.toSet()
            sharedPrefs.edit()
                .putString("banned_fraud_emails_list", com.example.ui.face.BannedEmailCodec.encode(updated))
                .apply()
            firebaseManager.unbanFraudEmail(clean)
            triggerSettingsUpdate()
            syncGlobalSettingsToCloud()
            _actionResult.emit(Result.success("Email $clean has been unbanned."))
        }
    }

    fun enrollUserFace(signature: String, onComplete: ((Boolean) -> Unit)? = null) {
        val username = _currentUsername.value ?: run {
            onComplete?.invoke(false)
            return
        }
        val cleanSig = signature.trim()
        if (cleanSig.isBlank() || com.example.ui.face.FaceSignatureCodec.decode(cleanSig) == null) {
            viewModelScope.launch {
                _actionResult.emit(Result.failure(Exception("Invalid face verification profile. Please try again.")))
            }
            onComplete?.invoke(false)
            return
        }
        viewModelScope.launch {
            val cleanUsername = username.trim().removePrefix("@").lowercase()
            // Strictly only the built-in "admin" account is exempt from duplicate-face checks;
            // never bypass based on a cached Google session on the same device.
            val isBuiltInAdmin = cleanUsername == "admin"
            val threshold = getFaceMinMatchThreshold()

            // Anti-fraud cross-reference check across ALL local & cloud registered face profiles (fail-closed)
            if (!isBuiltInAdmin) {
                if (!firebaseManager.isNetworkConnected()) {
                    _actionResult.emit(Result.failure(Exception("Internet connection is required to verify your face uniqueness. Please reconnect and try again.")))
                    onComplete?.invoke(false)
                    return@launch
                }
                if (!firebaseManager.isFirebaseSignedIn()) {
                    _actionResult.emit(Result.failure(Exception("Please sign in with Google first to complete Face KYC verification.")))
                    onComplete?.invoke(false)
                    return@launch
                }

                val cloudRes = withTimeoutOrNull(15_000L) {
                    firebaseManager.downloadCandidateFaceRegistryEntriesStrict(cleanSig)
                } ?: Result.failure(Exception("Timed out checking face registry. Please check your connection and try again."))

                if (cloudRes.isFailure) {
                    val reason = cloudRes.exceptionOrNull()?.message ?: "Could not verify face registry."
                    _actionResult.emit(Result.failure(Exception("Face KYC paused: $reason Please try again.")))
                    onComplete?.invoke(false)
                    return@launch
                }
                val cloudProfiles = cloudRes.getOrDefault(emptyList())

                val localProfiles = runCatching {
                    repository.getAllUsersOneShot()
                        .filter { it.faceSignature.isNotBlank() }
                        .map {
                            com.example.ui.face.FaceRegistryRecord(
                                username = it.username,
                                signature = it.faceSignature,
                                enrolledAt = it.faceEnrolledAt
                            )
                        }
                }.getOrDefault(emptyList())

                val duplicate = com.example.ui.face.FaceSignatureCodec.findDuplicateFaceMatch(
                    candidateEncoded = cleanSig,
                    existingProfiles = localProfiles + cloudProfiles,
                    excludeUsername = username,
                    minThreshold = threshold
                )

                if (duplicate != null) {
                    val matchPct = com.example.ui.face.FaceSignatureCodec.similarityPercent(duplicate.similarity)
                    val reviewReason = "${com.example.ui.face.FaceSignatureCodec.DUPLICATE_REVIEW_REASON_PREFIX} ($matchPct% match with @${duplicate.matchedUsername}). Pending admin verification."
                    val flaggedAt = System.currentTimeMillis()

                    // 1. Flag account for admin review & lock withdrawals WITHOUT deleting the account or banning the email
                    runCatching { repository.adminSetUserWithdrawalLock(username, true, reviewReason) }
                    // Save face signature locally so the user isn't trapped in an infinite scan loop;
                    // do NOT upload to shared cloud face_registry until an admin clears this review.
                    runCatching { repository.updateUserFaceProfile(username, cleanSig, flaggedAt) }

                    // 2. Log review flag in admin audit log
                    recordAdminAudit(
                        target = username,
                        action = AdminAuditAction.FACE_DUPLICATE_FLAGGED,
                        details = "Similar face ($matchPct% match with @${duplicate.matchedUsername}). Kept account open; withdrawals locked for admin review."
                    )

                    backupActiveUserToSupabase()

                    // 3. Present calm non-destructive review notice
                    _duplicateFaceReviewNotice.value = com.example.ui.face.DuplicateFaceReviewNotice(
                        flaggedUsername = username,
                        matchedMaskedAccount = duplicate.maskedUsername,
                        matchPercent = matchPct,
                        message = "Your face scan closely matches an existing account (${duplicate.maskedUsername}) at $matchPct% similarity.\n\nYour account has NOT been deleted and your email has NOT been banned. Withdrawals are temporarily locked while an admin reviews this match.\n\nIf you already own that account, please sign into it instead. Otherwise, continue to the app or contact Support to clear this review."
                    )
                    onComplete?.invoke(false)
                    return@launch
                }
            }

            val enrolledAt = System.currentTimeMillis()
            // Persist to shared cloud face_registry BEFORE marking local KYC complete so every future user is cross-checked
            if (!isBuiltInAdmin) {
                var uploadRes = firebaseManager.uploadFaceRegistryEntry(username, cleanSig, enrolledAt)
                if (uploadRes.isFailure) {
                    uploadRes = firebaseManager.uploadFaceRegistryEntry(username, cleanSig, enrolledAt)
                }
                if (uploadRes.isFailure) {
                    val err = uploadRes.exceptionOrNull()?.message ?: "Could not save your face profile to cloud."
                    _actionResult.emit(Result.failure(Exception("Face KYC could not be saved: $err Please retry.")))
                    onComplete?.invoke(false)
                    return@launch
                }
            }

            val result = repository.updateUserFaceProfile(username, cleanSig, enrolledAt)
            if (result.isSuccess) {
                if (isBuiltInAdmin && firebaseManager.isFirebaseSignedIn()) {
                    runCatching { firebaseManager.uploadFaceRegistryEntry(username, cleanSig, enrolledAt) }
                }
                backupActiveUserToSupabase()
                _actionResult.emit(Result.success("Face Verification registered successfully!"))
                onComplete?.invoke(true)
            } else {
                _actionResult.emit(Result.failure(result.exceptionOrNull() ?: Exception("Failed to save face verification.")))
                onComplete?.invoke(false)
            }
        }
    }

    fun adminResetUserFace(targetUsername: String) {
        val actor = _currentUsername.value
        if (actor.isNullOrBlank() || !isUserAdminAuthorized(actor)) {
            viewModelScope.launch {
                _actionResult.emit(Result.failure(Exception("Admin permission is required to reset face verification.")))
            }
            return
        }
        viewModelScope.launch {
            val result = repository.updateUserFaceProfile(targetUsername, "", 0L)
            if (result.isSuccess) {
                runCatching { firebaseManager.deleteFaceRegistryEntry(targetUsername) }
                recordAdminAudit(
                    target = targetUsername,
                    action = AdminAuditAction.FACE_RESET,
                    details = "Face verification profile cleared; user will re-enroll on next open"
                )
                backupUserToSupabase(targetUsername)
                _actionResult.emit(Result.success("Admin Panel: Face verification reset for @$targetUsername. They will re-enroll on next launch."))
            } else {
                _actionResult.emit(Result.failure(result.exceptionOrNull() ?: Exception("Failed to reset face verification.")))
            }
        }
    }

    fun openTelegramSupportBot(context: android.content.Context) {
        val bot = getAdminTelegramBotUsername().trim().removePrefix("@")
        val targetUrl = if (bot.isNotBlank()) "https://t.me/$bot" else getAdminTelegramLink()
        runCatching {
            val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(targetUrl)).apply {
                addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }.onFailure {
            viewModelScope.launch {
                _actionResult.emit(Result.failure(Exception("Could not open Telegram. Please message @$bot for support.")))
            }
        }
    }

    fun setUserWithdrawalPin(pin: String, onComplete: ((Boolean) -> Unit)? = null) {
        val username = _currentUsername.value ?: return
        viewModelScope.launch {
            val result = repository.updateUserWithdrawalPin(username, pin)
            if (result.isSuccess) {
                _actionResult.emit(Result.success("Success: Withdrawal security PIN configured!"))
                backupActiveUserToSupabase()
                onComplete?.invoke(true)
            } else {
                _actionResult.emit(Result.failure(result.exceptionOrNull() ?: Exception("Failed to configure PIN.")))
                onComplete?.invoke(false)
            }
        }
    }

    fun changeUserWithdrawalPin(currentPinOrPass: String, newPin: String) {
        val username = _currentUsername.value ?: return
        viewModelScope.launch {
            val result = repository.changeUserWithdrawalPin(username, currentPinOrPass, newPin)
            if (result.isSuccess) {
                _actionResult.emit(Result.success("Success: Withdrawal security PIN updated."))
                backupActiveUserToSupabase()
            } else {
                _actionResult.emit(Result.failure(result.exceptionOrNull() ?: Exception("PIN update failed.")))
            }
        }
    }

    fun verifyWithdrawalPin(pin: String): Boolean {
        val activeUser = _currentUsername.value.orEmpty().ifBlank { "__pin__" }
        val gate = securityRepository.rateLimiter.checkAllowed(AuthRateLimiter.Scope.PIN_CHECK, activeUser)
        if (!gate.allowed) {
            viewModelScope.launch {
                _actionResult.emit(Result.failure(Exception(gate.message ?: "Too many wrong PIN attempts. Please wait before trying again.")))
            }
            return false
        }
        val userPin = currentUser.value?.withdrawalPin ?: ""
        val matches = userPin.isNotBlank() && userPin == pin.trim()
        if (matches) {
            securityRepository.rateLimiter.recordSuccess(AuthRateLimiter.Scope.PIN_CHECK, activeUser)
        } else {
            val outcome = securityRepository.rateLimiter.recordFailure(
                scope = AuthRateLimiter.Scope.PIN_CHECK,
                identifier = activeUser,
                actionLabel = "withdrawal PIN"
            )
            viewModelScope.launch {
                _actionResult.emit(Result.failure(Exception(outcome.message)))
            }
        }
        return matches
    }

    // Lucky Wheel Spin
    fun spinLuckyWheel() {
        val username = _currentUsername.value ?: return
        viewModelScope.launch {
            val costPrice = getSpinTicketPrice()
            val result = repository.playLuckySpin(username, costPrice)
            if (result.isSuccess) {
                val prize = result.getOrNull() ?: 0.0
                _actionResult.emit(Result.success("Lucky Wheel: You won $$prize cash!"))
                backupActiveUserToSupabase()
            } else {
                _actionResult.emit(Result.failure(result.exceptionOrNull() ?: Exception("Lucky spin failed.")))
            }
        }
    }

    // Dynamic Chrono Wheel Configurations
    fun getChronoWheelSlices(): List<com.example.data.ChronoSlice> {
        val json = sharedPrefs.getString("chrono_wheel_slices", "") ?: ""
        if (json.isNotBlank()) {
            try {
                val list = chronoSliceListAdapter.fromJson(json)
                if (list != null && list.size == 12) {
                    return list
                }
            } catch (e: Exception) {
                // fallback
            }
        }
        
        // Define default 12 nodes beautifully!
        val defaults = listOf(
            com.example.data.ChronoSlice(1, "$5.00 Cash", "CASH", 5.0, 30.0, "#1E1E1E"),
            com.example.data.ChronoSlice(2, "$10.00 Cash", "CASH", 10.0, 20.0, "#333333"),
            com.example.data.ChronoSlice(3, "$20.00 Cash", "CASH", 20.0, 12.0, "#1E40AF"),
            com.example.data.ChronoSlice(4, "Spin Ticket", "TICKET", 0.0, 15.0, "#E5A93B"),
            com.example.data.ChronoSlice(5, "Try Again", "NONE", 0.0, 12.0, "#EF4444"),
            com.example.data.ChronoSlice(6, "$50.00 Cash", "CASH", 50.0, 5.0, "#10B981"),
            com.example.data.ChronoSlice(7, "iPhone 15 Pro", "SHOWCASE", 0.0, 0.0, "#9CA3AF"),
            com.example.data.ChronoSlice(8, "Try Again", "NONE", 0.0, 3.0, "#1E1E1E"),
            com.example.data.ChronoSlice(9, "$100.00 Cash", "CASH", 100.0, 1.0, "#E5A93B"),
            com.example.data.ChronoSlice(10, "Spin Ticket", "TICKET", 0.0, 1.5, "#3B82F6"),
            com.example.data.ChronoSlice(11, "MacBook Pro", "SHOWCASE", 0.0, 0.0, "#4B5563"),
            com.example.data.ChronoSlice(12, "$200.00 Cash", "CASH", 200.0, 0.5, "#059669")
        )
        return defaults
    }

    fun saveChronoWheelSlices(slices: List<com.example.data.ChronoSlice>) {
        try {
            val json = chronoSliceListAdapter.toJson(slices)
            sharedPrefs.edit().putString("chrono_wheel_slices", json).apply()
            triggerSettingsUpdate()
            syncGlobalSettingsToCloud()
            viewModelScope.launch {
                _actionResult.emit(Result.success("Chrono Wheel configuration saved successfully!"))
            }
        } catch (e: Exception) {
            viewModelScope.launch {
                _actionResult.emit(Result.failure(Exception("Failed to serialize Chrono Wheel configuration.")))
            }
        }
    }

    fun rollChronoWheelSlice(): com.example.data.ChronoSlice {
        val slices = getChronoWheelSlices()
        val activeSlices = slices.filter { it.probability > 0.0 }
        if (activeSlices.isEmpty()) {
            return slices.first()
        }
        val sum = activeSlices.sumOf { it.probability }
        val rand = kotlin.random.Random.nextDouble() * sum
        var runningSum = 0.0
        for (slice in activeSlices) {
            runningSum += slice.probability
            if (rand <= runningSum) {
                return slice
            }
        }
        return activeSlices.last()
    }

    fun executeChronoSpin(wonSlice: com.example.data.ChronoSlice) {
        val username = _currentUsername.value ?: return
        viewModelScope.launch {
            val result = repository.executeLuckySpin(username, wonSlice)
            if (result.isSuccess) {
                val msg = when (wonSlice.rewardType) {
                    "CASH" -> "Chrono Spin: You won ${wonSlice.label} (+$${String.format("%.2f", wonSlice.rewardValue)})!"
                    "TICKET" -> "Chrono Spin: ${wonSlice.label}! Your Spin Ticket has been refunded!"
                    "NONE" -> "Chrono Spin: Try again! Better luck next time!"
                    else -> "Chrono Spin: ${wonSlice.label}!"
                }
                _actionResult.emit(Result.success(msg))
                backupActiveUserToSupabase()
            } else {
                _actionResult.emit(Result.failure(result.exceptionOrNull() ?: Exception("Chrono spin failed.")))
            }
        }
    }

    fun buyChronoTickets(quantity: Int) {
        val username = _currentUsername.value ?: return
        val ticketPrice = getSpinTicketPrice()
        viewModelScope.launch {
            val result = repository.buyChronoTickets(username, quantity, ticketPrice)
            if (result.isSuccess) {
                _actionResult.emit(Result.success("Successfully purchased $quantity Chrono Spin Tickets!"))
                backupActiveUserToSupabase()
            } else {
                _actionResult.emit(Result.failure(result.exceptionOrNull() ?: Exception("Ticket purchase failed.")))
            }
        }
    }

    // Complete Task
    fun completeTask(taskId: String, title: String, rewardAmount: Double) {
        val username = _currentUsername.value ?: return
        viewModelScope.launch {
            val result = repository.completePlatformTask(username, taskId, title, rewardAmount)
            if (result.isSuccess) {
                _actionResult.emit(Result.success("Task completed: +$$rewardAmount credited!"))
                backupActiveUserToSupabase()
            } else {
                _actionResult.emit(Result.failure(result.exceptionOrNull() ?: Exception("Task completion failed.")))
            }
        }
    }

    // --- Admin Panel ---
    fun addAdminPlan(name: String, amount: Double, dailyPercentage: Double, durationDays: Int, description: String) {
        viewModelScope.launch {
            val result = repository.createPlanByAdmin(name, amount, dailyPercentage, durationDays, description)
            if (result.isSuccess) {
                _actionResult.emit(Result.success("Admin Panel: Successfully published custom plan '$name'!"))
                syncGlobalPlansToCloud()
            } else {
                _actionResult.emit(Result.failure(result.exceptionOrNull() ?: Exception("Plan creation failed.")))
            }
        }
    }

    private suspend fun persistPlanOrderInternal(orderedIds: List<String>) {
        val encoded = PlanOrderHelper.encodePlanOrder(orderedIds)
        sharedPrefs.edit()
            .putString(PlanOrderHelper.PREF_KEY_PLAN_DISPLAY_ORDER, encoded)
            .apply()
        _planOrderIds.value = PlanOrderHelper.decodePlanOrder(encoded)
        triggerSettingsUpdate()
        syncGlobalSettingsToCloud()
    }

    fun moveAdminPlan(fromIndex: Int, toIndex: Int) {
        viewModelScope.launch {
            val currentOrderedIds = allPlans.value.map { it.id }
            if (fromIndex !in currentOrderedIds.indices) return@launch
            val targetIdx = toIndex.coerceIn(0, currentOrderedIds.lastIndex)
            if (fromIndex == targetIdx) return@launch
            val updatedIds = PlanOrderHelper.movePlan(currentOrderedIds, fromIndex, targetIdx)
            persistPlanOrderInternal(updatedIds)
        }
    }

    fun moveAdminPlanToPosition(planId: String, oneBasedPosition: Int) {
        viewModelScope.launch {
            val currentPlans = allPlans.value
            val currentIds = currentPlans.map { it.id }
            val fromIdx = currentIds.indexOf(planId)
            if (fromIdx == -1 || currentIds.isEmpty()) return@launch
            val targetIdx = (oneBasedPosition - 1).coerceIn(0, currentIds.lastIndex)
            if (fromIdx == targetIdx) return@launch
            val updatedIds = PlanOrderHelper.movePlan(currentIds, fromIdx, targetIdx)
            persistPlanOrderInternal(updatedIds)
            val planName = currentPlans.getOrNull(fromIdx)?.name ?: "Plan"
            _actionResult.emit(Result.success("Moved '$planName' to position #${targetIdx + 1}."))
        }
    }

    fun deleteAdminPlan(planId: String) {
        viewModelScope.launch {
            val result = repository.deletePlanByAdmin(planId)
            if (result.isSuccess) {
                val remaining = _planOrderIds.value.filterNot { it == planId }
                persistPlanOrderInternal(remaining)
                _actionResult.emit(Result.success("Admin Panel: Terminated investment plan."))
                syncGlobalPlansToCloud()
            } else {
                _actionResult.emit(Result.failure(result.exceptionOrNull() ?: Exception("Plan deletion failed.")))
            }
        }
    }

    fun updateAdminPlan(planId: String, name: String, amount: Double, dailyPercentage: Double, durationDays: Int, description: String) {
        viewModelScope.launch {
            val result = repository.updatePlanByAdmin(planId, name, amount, dailyPercentage, durationDays, description)
            if (result.isSuccess) {
                _actionResult.emit(Result.success("Admin Panel: Successfully updated investment plan '$name'!"))
                syncGlobalPlansToCloud()
            } else {
                _actionResult.emit(Result.failure(result.exceptionOrNull() ?: Exception("Plan update failed.")))
            }
        }
    }

    fun adminDeleteUser(targetUsername: String) {
        viewModelScope.launch {
            val result = repository.adminDeleteUser(targetUsername)
            if (result.isSuccess) {
                _actionResult.emit(Result.success("User account @$targetUsername has been permanently deleted."))
                val url = getSupabaseUrl()
                val key = getSupabaseKey()
                if (url.isNotBlank() && key.isNotBlank()) {
                    // Robust deletion: download all rows, find those belonging to targetUsername, delete them
                    val allRowsRes = supabaseClient.downloadAllRows(url, key)
                    if (allRowsRes.isSuccess) {
                        val rows = allRowsRes.getOrNull() ?: emptyList()
                        for (row in rows) {
                            try {
                                val backup = supabaseClient.backupAdapter.fromJson(row.value)
                                if (backup != null && backup.user.username.trim().lowercase() == targetUsername.trim().lowercase()) {
                                    supabaseClient.deleteBackupByKey(url, key, row.key)
                                }
                            } catch (e: Exception) {
                                // Skip
                            }
                        }
                    }
                }
            } else {
                _actionResult.emit(Result.failure(result.exceptionOrNull() ?: Exception("Failed to delete user.")))
            }
        }
    }

    fun updateAdminUserBalance(targetUsername: String, newBalance: Double) {
        viewModelScope.launch {
            repository.updateUserBalance(targetUsername, newBalance)
            _actionResult.emit(Result.success("Admin Panel: Successfully updated user $targetUsername balance to $${String.format("%,.2f", newBalance)}."))
            backupUserToSupabase(targetUsername)
        }
    }

    fun adminSetUserWithdrawalLock(targetUsername: String, isLocked: Boolean, reason: String) {
        viewModelScope.launch {
            val previousReason = repository.getUserOneShot(targetUsername)?.withdrawalLockReason.orEmpty()
            val result = repository.adminSetUserWithdrawalLock(targetUsername, isLocked, reason)
            val actionWord = if (isLocked) "locked" else "unlocked"
            if (result.isSuccess) {
                // When admin clears a duplicate-face review lock, register their verified face in cloud face_registry
                if (!isLocked && previousReason.startsWith(com.example.ui.face.FaceSignatureCodec.DUPLICATE_REVIEW_REASON_PREFIX, ignoreCase = true)) {
                    val user = repository.getUserOneShot(targetUsername)
                    if (user != null && user.faceSignature.isNotBlank() && firebaseManager.isFirebaseSignedIn()) {
                        runCatching {
                            firebaseManager.uploadFaceRegistryEntry(
                                user.username,
                                user.faceSignature,
                                user.faceEnrolledAt.takeIf { it > 0L } ?: System.currentTimeMillis()
                            )
                        }
                    }
                    recordAdminAudit(
                        target = targetUsername,
                        action = AdminAuditAction.WITHDRAWAL_LOCK_CHANGED,
                        details = "Cleared duplicate face review flag and unlocked withdrawals"
                    )
                }
                _actionResult.emit(Result.success("User @$targetUsername withdrawal access has been successfully $actionWord."))
                backupUserToSupabase(targetUsername)
            } else {
                _actionResult.emit(Result.failure(result.exceptionOrNull() ?: Exception("Failed to update user lock.")))
            }
        }
    }

    fun resetDemoAccount() {
        val username = _currentUsername.value ?: return
        viewModelScope.launch {
            repository.resetUserAccount(username)
            _actionResult.emit(Result.success("Account portfolio has been safely reset to $500.00 cash!"))
            backupActiveUserToSupabase()
        }
    }

    // --- Admin Platform Actions and Subscriptions ---
    val allRegisteredUsers: StateFlow<List<User>> = repository.observeAllUsers()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val suspiciousUsers: StateFlow<List<User>> = allRegisteredUsers.map { users ->
        val nonAdminUsers = users.filter { it.ipAddress.isNotBlank() && it.username.lowercase() != "admin" }
        val ipCounts = nonAdminUsers.groupingBy { it.ipAddress.trim() }.eachCount()
        val duplicateIps = ipCounts.filter { it.value > 1 }.keys
        nonAdminUsers.filter { it.ipAddress.trim() in duplicateIps }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val suspiciousAccountGroups: StateFlow<List<SuspiciousAccountGroup>> = allRegisteredUsers.map { users ->
        val nonAdminUsers = users.filter { it.ipAddress.isNotBlank() && it.username.lowercase() != "admin" }
        nonAdminUsers.groupBy { it.ipAddress.trim() }
            .filter { it.value.size > 1 }
            .map { (ip, groupUsers) -> SuspiciousAccountGroup(ip, groupUsers) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val bankClashAuditGroups: StateFlow<List<com.example.data.BankClashAuditGroup>> = kotlinx.coroutines.flow.combine(
        allRegisteredUsers,
        bankFraudClashes
    ) { users, clashRecords ->
        val groups = mutableListOf<com.example.data.BankClashAuditGroup>()
        val nonAdminUsers = users.filter { it.username.lowercase() != "admin" }

        // 1. Clashes from active user accounts sharing the exact same account number in DB
        val usersWithBank = nonAdminUsers.filter { !it.boundBankAccount.isNullOrBlank() }
        val groupedByAcc = usersWithBank.groupBy { it.boundBankAccount!!.filter { c -> c.isDigit() }.trim() }
        for ((accNum, userList) in groupedByAcc) {
            if (userList.size > 1 && accNum.isNotBlank()) {
                val firstUser = userList[0]
                val secondUser = userList[1]
                groups.add(
                    com.example.data.BankClashAuditGroup(
                        bankName = firstUser.boundBankName ?: secondUser.boundBankName ?: "Nigerian Bank",
                        accountNumber = accNum,
                        primaryUser = firstUser,
                        secondaryUser = secondUser,
                        allInvolvedUsernames = userList.map { it.username },
                        latestTimestamp = System.currentTimeMillis(),
                        isAttemptOnly = false,
                        clashRecordId = null
                    )
                )
            }
        }

        // 2. Clashes from attempted duplicate bindings recorded in clash records
        for (record in clashRecords.filter { !it.isResolved }) {
            val primaryUser = nonAdminUsers.firstOrNull { it.username.equals(record.primaryUsername, ignoreCase = true) }
            val attemptingUser = nonAdminUsers.firstOrNull { it.username.equals(record.attemptingUsername, ignoreCase = true) }
            
            val alreadyAdded = groups.any { 
                it.accountNumber == record.accountNumber && 
                it.allInvolvedUsernames.contains(record.primaryUsername) &&
                it.allInvolvedUsernames.contains(record.attemptingUsername)
            }
            if (!alreadyAdded) {
                groups.add(
                    com.example.data.BankClashAuditGroup(
                        bankName = record.bankName,
                        accountNumber = record.accountNumber,
                        primaryUser = primaryUser,
                        secondaryUser = attemptingUser,
                        allInvolvedUsernames = listOf(record.primaryUsername, record.attemptingUsername),
                        latestTimestamp = record.timestamp,
                        isAttemptOnly = true,
                        clashRecordId = record.id
                    )
                )
            }
        }

        groups.sortedByDescending { it.latestTimestamp }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun isUserSuspicious(user: User, allUsersList: List<User>): Boolean {
        if (user.ipAddress.isBlank() || user.username.lowercase() == "admin") return false
        return allUsersList.count { 
            it.username.lowercase() != "admin" && 
            it.ipAddress.isNotBlank() && 
            it.ipAddress.trim() == user.ipAddress.trim() 
        } > 1
    }

    fun getClashingUsernames(user: User, allUsersList: List<User>): List<String> {
        if (user.ipAddress.isBlank() || user.username.lowercase() == "admin") return emptyList()
        return allUsersList.filter { 
            it.username != user.username && 
            it.username.lowercase() != "admin" && 
            it.ipAddress.isNotBlank() && 
            it.ipAddress.trim() == user.ipAddress.trim() 
        }.map { it.username }
    }

    fun adminSetUserDeactivation(targetUsername: String, isDeactivated: Boolean, reason: String = "") {
        viewModelScope.launch {
            val res = repository.setUserDeactivated(targetUsername, isDeactivated, reason)
            val actionText = if (isDeactivated) "deactivated" else "re-activated"
            if (res.isSuccess) {
                _actionResult.emit(Result.success("User @$targetUsername account has been successfully $actionText."))
                backupUserToSupabase(targetUsername)
            } else {
                _actionResult.emit(Result.failure(res.exceptionOrNull() ?: Exception("Failed to update user status.")))
            }
        }
    }

    fun adminDeactivateMultipleUsers(usernames: List<String>, reason: String = "") {
        viewModelScope.launch {
            for (u in usernames) {
                repository.setUserDeactivated(u, true, reason)
                backupUserToSupabase(u)
                recordAdminAudit(
                    target = u,
                    action = AdminAuditAction.USER_DEACTIVATED,
                    details = if (reason.isNotBlank()) "Deactivated: $reason" else "Account deactivated"
                )
            }
            _actionResult.emit(Result.success("Deactivated ${usernames.size} suspicious accounts."))
        }
    }

    fun adminActivateMultipleUsers(usernames: List<String>) {
        viewModelScope.launch {
            for (u in usernames) {
                repository.setUserDeactivated(u, false, "")
                backupUserToSupabase(u)
                recordAdminAudit(
                    target = u,
                    action = AdminAuditAction.USER_REACTIVATED,
                    details = "Account reactivated"
                )
            }
            _actionResult.emit(Result.success("Re-activated ${usernames.size} accounts."))
        }
    }

    val allGlobalHoldings: StateFlow<List<UserInvestment>> = repository.observeAllHoldings()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allGlobalTransactions: StateFlow<List<InvestmentTransaction>> = repository.observeAllTransactions()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val dashboardWithdrawalAlerts: StateFlow<List<WithdrawalAlertRecord>> = combine(
        _cloudWithdrawalFeed,
        allGlobalTransactions
    ) { cloudFeed, allTxs ->
        WithdrawalAlertCodec.mergeUserDashboardFeed(cloudFeed, allTxs)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allGlobalTransactionReports: StateFlow<List<TransactionReport>> = repository.observeAllReports()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allRewardMissions: StateFlow<List<RewardMission>> = repository.observeAllMissions()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allGlobalRewardSubmissions: StateFlow<List<RewardSubmission>> = repository.observeAllRewardSubmissions()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val pendingTransactions: StateFlow<List<InvestmentTransaction>> = repository.observePendingTransactions()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun submitTransactionReport(
        tx: InvestmentTransaction,
        reason: String,
        onSuccess: (TransactionReport) -> Unit = {}
    ) {
        viewModelScope.launch {
            val result = repository.submitTransactionReport(tx, reason)
            if (result.isSuccess) {
                val report = result.getOrNull()!!
                launch(Dispatchers.IO) {
                    firebaseManager.saveTransactionReport(report)
                    backupUserToCloudSuspend(report.username)
                }
                _actionResult.emit(Result.success("Report logged (Ref #${report.referenceId}). Track updates in the Reports tab."))
                onSuccess(report)
            } else {
                _actionResult.emit(Result.failure(result.exceptionOrNull() ?: Exception("Could not submit transaction report.")))
            }
        }
    }

    fun markReportOpenedByAdmin(report: TransactionReport) {
        if (DisputeStatus.fromCode(report.disputeStatus) != DisputeStatus.LOGGED) return
        viewModelScope.launch {
            val result = repository.updateTransactionReportStatus(
                reportId = report.reportId,
                newStatus = DisputeStatus.UNDER_REVIEW,
                notifyUser = true
            )
            result.getOrNull()?.let { updated ->
                launch(Dispatchers.IO) { firebaseManager.saveTransactionReport(updated) }
            }
        }
    }

    fun updateTransactionReportStatus(
        reportId: String,
        newStatus: DisputeStatus,
        adminNote: String? = null
    ) {
        viewModelScope.launch {
            val result = repository.updateTransactionReportStatus(
                reportId = reportId,
                newStatus = newStatus,
                adminNote = adminNote,
                notifyUser = true
            )
            if (result.isSuccess) {
                val updated = result.getOrNull()!!
                launch(Dispatchers.IO) { firebaseManager.saveTransactionReport(updated) }
                _actionResult.emit(Result.success("Dispute Ref #${updated.referenceId} updated to ${newStatus.displayLabel}."))
            } else {
                _actionResult.emit(Result.failure(result.exceptionOrNull() ?: Exception("Failed to update dispute status.")))
            }
        }
    }

    // ==========================================
    // Admin & User Reward Missions Actions
    // ==========================================

    fun saveAdminRewardMission(
        existingMissionId: String? = null,
        title: String,
        description: String,
        inputPrompt: String,
        screenshotsRequired: Boolean,
        rewardAmount: Double,
        isActive: Boolean = true,
        onSuccess: () -> Unit = {}
    ) {
        val cleanTitle = title.trim()
        val cleanDesc = description.trim()
        val cleanPrompt = inputPrompt.trim()
        if (cleanTitle.isBlank()) {
            viewModelScope.launch { _actionResult.emit(Result.failure(Exception("Task title cannot be empty."))) }
            return
        }
        if (cleanDesc.isBlank()) {
            viewModelScope.launch { _actionResult.emit(Result.failure(Exception("Task description cannot be empty."))) }
            return
        }
        if (cleanPrompt.isBlank()) {
            viewModelScope.launch { _actionResult.emit(Result.failure(Exception("User input field prompt cannot be empty."))) }
            return
        }
        if (rewardAmount <= 0.0) {
            viewModelScope.launch { _actionResult.emit(Result.failure(Exception("Reward amount must be greater than $0.00."))) }
            return
        }

        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val existing = existingMissionId?.let { id ->
                repository.getAllMissionsOneShot().firstOrNull { it.missionId == id }
            }
            val mission = RewardMission(
                missionId = existing?.missionId ?: "MIS_$now",
                title = cleanTitle,
                description = cleanDesc,
                inputPrompt = cleanPrompt,
                screenshotsRequired = screenshotsRequired,
                rewardAmount = rewardAmount,
                isActive = isActive,
                createdAt = existing?.createdAt ?: now,
                updatedAt = now
            )
            repository.upsertMission(mission)
            launch(Dispatchers.IO) { syncGlobalMissionsToCloudSuspend() }
            _actionResult.emit(
                Result.success(
                    if (existing == null) "Mission \"${mission.title}\" published!"
                    else "Mission \"${mission.title}\" updated!"
                )
            )
            onSuccess()
        }
    }

    fun toggleAdminRewardMissionActive(mission: RewardMission) {
        viewModelScope.launch {
            val updated = mission.copy(
                isActive = !mission.isActive,
                updatedAt = System.currentTimeMillis()
            )
            repository.upsertMission(updated)
            launch(Dispatchers.IO) { syncGlobalMissionsToCloudSuspend() }
            _actionResult.emit(
                Result.success(
                    if (updated.isActive) "Mission \"${updated.title}\" activated."
                    else "Mission \"${updated.title}\" paused."
                )
            )
        }
    }

    fun deleteAdminRewardMission(mission: RewardMission) {
        viewModelScope.launch {
            repository.deleteMission(mission.missionId)
            launch(Dispatchers.IO) { syncGlobalMissionsToCloudSuspend() }
            _actionResult.emit(Result.success("Mission \"${mission.title}\" deleted."))
        }
    }

    fun syncAdminMissionSubmissionsFromCloud(
        showTimeoutFeedback: Boolean = false,
        onComplete: () -> Unit = {}
    ) {
        if (showTimeoutFeedback && !firebaseManager.isNetworkConnected()) {
            viewModelScope.launch {
                _actionResult.emit(Result.failure(Exception(NetworkTimeoutConfig.OFFLINE_MESSAGE)))
                onComplete()
            }
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                withTimeout(NetworkTimeoutConfig.DEFAULT_TIMEOUT_MS) {
                    syncGlobalMissionsFromCloudSuspend()
                    firebaseManager.downloadAllRewardSubmissions().getOrNull()?.let { remoteSubs ->
                        repository.mergeRemoteRewardSubmissions(remoteSubs)
                    }
                }
            } catch (_: TimeoutCancellationException) {
                if (showTimeoutFeedback) {
                    _actionResult.emit(Result.failure(Exception(NetworkTimeoutConfig.TIMEOUT_MESSAGE)))
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                android.util.Log.w("MissionsSync", "Failed refreshing submissions: ${e.message}")
            } finally {
                withContext(Dispatchers.Main + NonCancellable) { onComplete() }
            }
        }
    }

    fun submitUserRewardMission(
        mission: RewardMission,
        responseText: String,
        screenshotDataUrls: List<String>,
        onSuccess: () -> Unit = {}
    ) {
        val username = _currentUsername.value
        if (username.isNullOrBlank()) {
            viewModelScope.launch { _actionResult.emit(Result.failure(Exception("You must be signed in to submit a task."))) }
            return
        }
        viewModelScope.launch {
            lastLocalLedgerMutationMs = System.currentTimeMillis()
            val result = repository.submitMissionProof(
                username = username,
                mission = mission,
                responseText = responseText,
                screenshotDataUrls = screenshotDataUrls
            )
            if (result.isSuccess) {
                val submission = result.getOrNull()!!
                launch(Dispatchers.IO) {
                    firebaseManager.saveRewardSubmission(submission)
                }
                _actionResult.emit(Result.success("Task submitted! Waiting for admin review."))
                onSuccess()
            } else {
                _actionResult.emit(Result.failure(result.exceptionOrNull() ?: Exception("Could not submit task proof.")))
            }
        }
    }

    fun openSubmissionForAdminReview(submissionId: String) {
        viewModelScope.launch {
            val result = repository.markMissionSubmissionPendingOnAdminOpen(submissionId)
            result.getOrNull()?.let { updated ->
                launch(Dispatchers.IO) {
                    firebaseManager.saveRewardSubmission(updated)
                }
            }
        }
    }

    fun leaveMissionSubmissionPending(
        submissionId: String,
        adminNote: String,
        onSuccess: () -> Unit = {}
    ) {
        viewModelScope.launch {
            val result = repository.leaveMissionSubmissionPending(submissionId, adminNote)
            if (result.isSuccess) {
                val updated = result.getOrNull()!!
                launch(Dispatchers.IO) {
                    firebaseManager.saveRewardSubmission(updated)
                }
                _actionResult.emit(Result.success("Submission for @${updated.username} left on Pending Review."))
                onSuccess()
            } else {
                _actionResult.emit(Result.failure(result.exceptionOrNull() ?: Exception("Failed to update submission.")))
            }
        }
    }

    fun approveMissionSubmission(
        submissionId: String,
        adminNote: String,
        onSuccess: () -> Unit = {}
    ) {
        viewModelScope.launch {
            lastLocalLedgerMutationMs = System.currentTimeMillis()
            val result = repository.approveMissionSubmission(submissionId, adminNote)
            if (result.isSuccess) {
                val updated = result.getOrNull()!!
                recordAdminAudit(
                    target = updated.username,
                    action = AdminAuditAction.MISSION_APPROVED,
                    details = "Mission \"${updated.missionTitle}\" approved ($${String.format(Locale.US, "%,.2f", updated.rewardAmount)})"
                )
                launch(Dispatchers.IO) {
                    firebaseManager.saveRewardSubmission(updated)
                    backupUserToCloudSuspend(updated.username)
                }
                _actionResult.emit(
                    Result.success(
                        "Approved! $${String.format(Locale.US, "%,.2f", updated.rewardAmount)} credited to @${updated.username}'s Main Cash Balance and screenshots cleared."
                    )
                )
                onSuccess()
            } else {
                _actionResult.emit(Result.failure(result.exceptionOrNull() ?: Exception("Failed to approve submission.")))
            }
        }
    }

    fun rejectMissionSubmission(
        submissionId: String,
        adminNote: String,
        restrictResubmit: Boolean,
        onSuccess: () -> Unit = {}
    ) {
        viewModelScope.launch {
            val result = repository.rejectMissionSubmission(
                submissionId = submissionId,
                adminNote = adminNote,
                restrictResubmit = restrictResubmit
            )
            if (result.isSuccess) {
                val updated = result.getOrNull()!!
                recordAdminAudit(
                    target = updated.username,
                    action = AdminAuditAction.MISSION_REJECTED,
                    details = "Mission \"${updated.missionTitle}\" rejected" + if (restrictResubmit) " (retry restricted)" else ""
                )
                launch(Dispatchers.IO) {
                    firebaseManager.saveRewardSubmission(updated)
                }
                val suffix = if (restrictResubmit) " (resubmission restricted)" else ""
                _actionResult.emit(Result.success("Submission rejected$suffix and screenshots cleared."))
                onSuccess()
            } else {
                _actionResult.emit(Result.failure(result.exceptionOrNull() ?: Exception("Failed to reject submission.")))
            }
        }
    }

    fun approveTransaction(id: Int) {
        viewModelScope.launch {
            val l1Pct = getRefLevel1Pct()
            val l2Pct = getRefLevel2Pct()
            val result = repository.approveTransaction(id, l1Pct, l2Pct)
            if (result.isSuccess) {
                val clientUsername = result.getOrNull()
                recordAdminAudit(
                    target = clientUsername ?: "tx_$id",
                    action = AdminAuditAction.TRANSACTION_APPROVED,
                    details = "Approved transaction #$id"
                )
                _actionResult.emit(Result.success("Success: Approved and finalized transaction!"))
                if (!clientUsername.isNullOrBlank()) {
                    backupUserToSupabase(clientUsername)
                    launch(Dispatchers.IO) {
                        repository.getAllReportsOneShot()
                            .filter { it.username.equals(clientUsername, ignoreCase = true) }
                            .forEach { firebaseManager.saveTransactionReport(it) }
                        rebuildAndPublishWithdrawalFeedSuspend()
                        val approvedTx = repository.getTransactionById(id)
                        if (approvedTx != null) {
                            val recipient = repository.getUserByUsernameNormalized(clientUsername)
                            val email = recipient?.email?.trim().orEmpty()
                            if (com.example.data.SyncronEmailRules.isValidEmail(email)) {
                                val rate = approvedTx.conversionRate?.takeIf { it > 0.0 } ?: getAdminNairaRate()
                                val ngnAmount = approvedTx.localCurrencyAmount?.takeIf { it > 0.0 }
                                    ?: (approvedTx.totalAmount * rate)
                                val emailRes = when {
                                    approvedTx.type.equals("WITHDRAWAL", ignoreCase = true) -> {
                                        val destination = com.example.data.SyncronEmailRules.formatWithdrawalDestination(
                                            bankName = recipient?.boundBankName ?: approvedTx.senderBankName,
                                            accountNumber = recipient?.boundBankAccount ?: approvedTx.senderAccountNumber,
                                            cryptoAddress = recipient?.boundCryptoAddress,
                                            method = approvedTx.depositMethod
                                        )
                                        val withdrawalId = approvedTx.referenceId.ifBlank {
                                            approvedTx.paymentTransactionId?.takeIf { it.isNotBlank() } ?: "WD-${approvedTx.id}"
                                        }
                                        syncronEmailClient.sendWithdrawalReceipt(
                                            com.example.data.WithdrawalReceiptRequest(
                                                toEmail = email,
                                                fullName = recipient?.fullName?.ifBlank { recipient.username } ?: clientUsername,
                                                usdAmount = approvedTx.totalAmount,
                                                ngnAmount = ngnAmount,
                                                destination = destination,
                                                withdrawalId = withdrawalId,
                                                status = "APPROVED",
                                                date = com.example.data.SyncronEmailRules.formatReceiptDate(approvedTx.timestamp)
                                            )
                                        )
                                    }
                                    approvedTx.type.equals("DEPOSIT", ignoreCase = true) -> {
                                        val ref = approvedTx.referenceId.ifBlank {
                                            approvedTx.paymentTransactionId?.takeIf { it.isNotBlank() } ?: "DEP-${approvedTx.id}"
                                        }
                                        syncronEmailClient.sendDepositReceipt(
                                            com.example.data.DepositReceiptRequest(
                                                toEmail = email,
                                                fullName = recipient?.fullName?.ifBlank { recipient.username } ?: clientUsername,
                                                usdAmount = approvedTx.totalAmount,
                                                ngnAmount = ngnAmount,
                                                exchangeRate = rate,
                                                newBalance = recipient?.cashBalance ?: 0.0,
                                                reference = ref,
                                                paymentMethod = com.example.data.SyncronEmailRules.resolveDepositMethodLabel(approvedTx.depositMethod),
                                                date = com.example.data.SyncronEmailRules.formatReceiptDate(approvedTx.timestamp)
                                            )
                                        )
                                    }
                                    else -> null
                                }
                                if (emailRes != null && emailRes.isFailure) {
                                    val err = emailRes.exceptionOrNull()?.message ?: "unknown error"
                                    android.util.Log.w("ZeloxEmail", "Receipt email failed for tx #$id (${approvedTx.type}): $err")
                                    _actionResult.emit(Result.failure(Exception("Approved, but email receipt was not sent: $err")))
                                }
                            } else if (approvedTx.type.equals("DEPOSIT", ignoreCase = true) || approvedTx.type.equals("WITHDRAWAL", ignoreCase = true)) {
                                android.util.Log.w("ZeloxEmail", "Skipping receipt email for @$clientUsername tx #$id: invalid/missing email '$email'")
                            }
                        }
                    }
                }
            } else {
                _actionResult.emit(Result.failure(result.exceptionOrNull() ?: Exception("Failed to approve transaction.")))
            }
        }
    }

    fun rejectTransaction(id: Int) {
        viewModelScope.launch {
            val result = repository.rejectTransaction(id)
            if (result.isSuccess) {
                val clientUsername = result.getOrNull()
                recordAdminAudit(
                    target = clientUsername ?: "tx_$id",
                    action = AdminAuditAction.TRANSACTION_REJECTED,
                    details = "Rejected transaction #$id (refund applied if eligible)"
                )
                _actionResult.emit(Result.success("Success: Rejected transaction and processed any payouts refund."))
                if (!clientUsername.isNullOrBlank()) {
                    backupUserToSupabase(clientUsername)
                    launch(Dispatchers.IO) {
                        repository.getAllReportsOneShot()
                            .filter { it.username.equals(clientUsername, ignoreCase = true) }
                            .forEach { firebaseManager.saveTransactionReport(it) }
                    }
                }
            } else {
                _actionResult.emit(Result.failure(result.exceptionOrNull() ?: Exception("Failed to reject transaction.")))
            }
        }
    }

    fun clearAuthStates() {
        _emailOtpChallenge.value = null
        _loginState.value = AuthState.Idle
        _signUpState.value = AuthState.Idle
    }

    // --- Internal Live Fluctuation Loop ---
    private fun startMarketTicker() {
        viewModelScope.launch {
            while (isActive) {
                delay(12000) // minor ROI percentage drift every 12 seconds
                repository.fluctuateMarketPrices()
                
                val activeUser = _currentUsername.value
                if (activeUser != null) {
                    val userObj = repository.observeUser(activeUser).first()
                    if (userObj != null) {
                        repository.logCurrentPortfolioHistory(activeUser, userObj.cashBalance)
                    }
                }
            }
        }
    }

    // --- ROI Distribution Configuration & Logging ---
    private fun loadDistributionHistory() {
        val raw = sharedPrefs.getString("roi_distribution_history", "") ?: ""
        if (raw.isNotBlank()) {
            _distributionHistory.value = raw.split("\n")
        } else {
            _distributionHistory.value = emptyList()
        }
    }

    private fun saveDistributionHistory(newEvent: String) {
        val currentList = _distributionHistory.value.toMutableList()
        currentList.add(0, newEvent)
        val text = currentList.take(30).joinToString("\n")
        sharedPrefs.edit().putString("roi_distribution_history", text).apply()
        _distributionHistory.value = currentList.take(30)
    }

    fun loadBadgesAndClaimedForUser(username: String?) {
        val badgesJson = sharedPrefs.getString("admin_badges_list", null)
        val badges = if (badgesJson != null) {
            try {
                badgeListAdapter.fromJson(badgesJson) ?: emptyList()
            } catch (e: Exception) {
                getDefaultBadges()
            }
        } else {
            getDefaultBadges()
        }
        _allBadges.value = badges

        if (badgesJson == null) {
            sharedPrefs.edit().putString("admin_badges_list", badgeListAdapter.toJson(badges)).apply()
        }

        if (username != null) {
            val claimedJson = sharedPrefs.getString("claimed_badges_$username", null)
            val claimedSet = if (claimedJson != null) {
                claimedJson.split(",").filter { it.isNotEmpty() }.toSet()
            } else {
                emptySet()
            }
            _claimedBadges.value = claimedSet
        } else {
            _claimedBadges.value = emptySet()
        }
    }

    private fun getDefaultBadges(): List<com.example.data.Badge> {
        return listOf(
            com.example.data.Badge("bronze_capital", "Bronze Anchor", "total_capital", 500.0, 10.0, "#CD7F32", "Star"),
            com.example.data.Badge("silver_capital", "Silver Vanguard", "total_capital", 2000.0, 50.0, "#C0C0C0", "Favorite"),
            com.example.data.Badge("gold_capital", "Gold Sovereign", "total_capital", 5000.0, 150.0, "#FFD700", "Star"),
            com.example.data.Badge("platinum_apex", "Platinum Overlord", "total_capital", 15000.0, 500.0, "#E5E4E2", "Build"),
            com.example.data.Badge("bronze_referrals", "Recruit Catalyst", "referrals", 1.0, 5.0, "#CD7F32", "AccountBox"),
            com.example.data.Badge("silver_referrals", "Node Multiplier", "referrals", 3.0, 20.0, "#C0C0C0", "CheckCircle"),
            com.example.data.Badge("gold_referrals", "Network Emperor", "referrals", 10.0, 100.0, "#FFD700", "Star")
        )
    }

    fun claimBadge(badgeId: String) {
        val username = _currentUsername.value ?: return
        val user = currentUser.value ?: return
        val badge = _allBadges.value.find { it.id == badgeId } ?: return
        
        val currentClaimed = _claimedBadges.value
        if (currentClaimed.contains(badgeId)) return

        val totalCapital = totalHoldingsValue.value
        val referrals = user.referredCount.toDouble()
        val currentProgressValue = if (badge.targetVariable == "total_capital") totalCapital else referrals
        if (currentProgressValue < badge.targetValue) return

        viewModelScope.launch {
            val updatedBalance = user.cashBalance + badge.usdReward
            repository.updateUserBalance(username, updatedBalance)
            
            val newClaimed = currentClaimed + badgeId
            _claimedBadges.value = newClaimed
            sharedPrefs.edit().putString("claimed_badges_$username", newClaimed.joinToString(",")).apply()

            val tx = com.example.data.InvestmentTransaction(
                username = username,
                planId = badgeId,
                planName = "ACHIEVEMENT CLAIM: ${badge.name}",
                type = "TASK_REWARD",
                shares = 1.0,
                pricePerShare = badge.usdReward,
                totalAmount = badge.usdReward,
                timestamp = System.currentTimeMillis(),
                status = "APPROVED"
            )
            repository.insertTransaction(tx)

            repository.addNotification(
                username = username,
                title = "Milestone Unlocked!",
                description = "Congratulations! You claimed $${badge.usdReward} USD bonus for completing the '${badge.name}' achievement milestone.",
                category = "BONUS"
            )
            _actionResult.emit(Result.success("Successfully claimed achievement: ${badge.name}!"))
        }
    }

    fun adminCreateBadge(name: String, variable: String, target: Double, reward: Double, color: String, icon: String) {
        val current = _allBadges.value.toMutableList()
        val newBadge = com.example.data.Badge(
            id = "badge_${System.currentTimeMillis()}",
            name = name,
            targetVariable = variable,
            targetValue = target,
            usdReward = reward,
            themeColorHex = color,
            iconName = icon
        )
        current.add(newBadge)
        _allBadges.value = current
        sharedPrefs.edit().putString("admin_badges_list", badgeListAdapter.toJson(current)).apply()
        triggerSettingsUpdate()
        syncGlobalSettingsToCloud()
        
        viewModelScope.launch {
            _actionResult.emit(Result.success("Admin Panel: Successfully created custom milestone badge: $name."))
        }
    }

    fun adminDeleteBadge(badgeId: String) {
        val current = _allBadges.value.filter { it.id != badgeId }
        _allBadges.value = current
        sharedPrefs.edit().putString("admin_badges_list", badgeListAdapter.toJson(current)).apply()
        triggerSettingsUpdate()
        syncGlobalSettingsToCloud()

        viewModelScope.launch {
            _actionResult.emit(Result.success("Admin Panel: Milestone badge deleted."))
        }
    }

    fun isAutoRoiEnabled(): Boolean = sharedPrefs.getBoolean("roi_auto_enabled", true)
    fun getAutoRoiTime(): String = sharedPrefs.getString("roi_auto_time", "12:00") ?: "12:00"

    fun saveAutoRoiSettings(enabled: Boolean, time: String) {
        sharedPrefs.edit()
            .putBoolean("roi_auto_enabled", enabled)
            .putString("roi_auto_time", time)
            .apply()
        triggerSettingsUpdate()
        syncGlobalSettingsToCloud()
        viewModelScope.launch {
            _actionResult.emit(Result.success("Auto ROI payout schedule saved and synchronized to Cloud Database."))
        }
    }

    fun distributeUserRoiManually() {
        viewModelScope.launch {
            val res = repository.distributeRoiToAllActivePlans(isAuto = false)
            if (res.isSuccess) {
                val pair = res.getOrThrow()
                val logMsg = "[${SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date())}] " + pair.first
                saveDistributionHistory(logMsg)
                _actionResult.emit(Result.success(pair.first))
                
                showSystemNotification("Manual ROI Distributed!", pair.first)
                
                // Backup all affected users to cloud in bounded concurrent chunks
                backupUsersBatchToCloud(pair.second)
            } else {
                _actionResult.emit(Result.failure(res.exceptionOrNull() ?: Exception("Manual distribution failed.")))
            }
        }
    }

    private fun startNetworkMonitoring() {
        try {
            val connectivityManager = getApplication<Application>().getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            if (connectivityManager == null) {
                _connectionStatus.value = ConnectionStatus.CONNECTED
                return
            }

            updateConnectionState(connectivityManager)

            val networkRequest = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()

            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    super.onAvailable(network)
                    _connectionStatus.value = ConnectionStatus.CONNECTING
                    verifyRealInternet()
                }

                override fun onLost(network: Network) {
                    super.onLost(network)
                    _connectionStatus.value = ConnectionStatus.DISCONNECTED
                }

                override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                    super.onCapabilitiesChanged(network, capabilities)
                    val hasCellular = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
                    val hasWifi = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                    val hasEthernet = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)

                    if (hasCellular || hasWifi || hasEthernet) {
                        if (capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) {
                            _connectionStatus.value = ConnectionStatus.CONNECTED
                            viewModelScope.launch(Dispatchers.IO) {
                                firebaseManager.ensureNetworkEnabled()
                                syncLatestCloudBroadcastAlertIntoRoom()
                            }
                        } else {
                            if (_connectionStatus.value != ConnectionStatus.CONNECTED) {
                                _connectionStatus.value = ConnectionStatus.CONNECTING
                            }
                            verifyRealInternet()
                        }
                    } else {
                        _connectionStatus.value = ConnectionStatus.DISCONNECTED
                    }
                }
            }

            connectivityManager.registerNetworkCallback(networkRequest, callback)
        } catch (e: Exception) {
            android.util.Log.e("InvestmentViewModel", "Failed to register network callback", e)
            _connectionStatus.value = ConnectionStatus.CONNECTED
        }
    }

    private fun updateConnectionState(connectivityManager: ConnectivityManager) {
        try {
            val activeNetwork = connectivityManager.activeNetwork
            if (activeNetwork == null) {
                _connectionStatus.value = ConnectionStatus.DISCONNECTED
                return
            }
            val capabilities = connectivityManager.getNetworkCapabilities(activeNetwork)
            if (capabilities == null) {
                _connectionStatus.value = ConnectionStatus.DISCONNECTED
                return
            }

            val hasCellular = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
            val hasWifi = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
            val hasEthernet = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)

            if (hasCellular || hasWifi || hasEthernet) {
                _connectionStatus.value = ConnectionStatus.CONNECTING
                verifyRealInternet()
            } else {
                _connectionStatus.value = ConnectionStatus.DISCONNECTED
            }
        } catch (e: Exception) {
            android.util.Log.e("InvestmentViewModel", "Error updating connection state", e)
            _connectionStatus.value = ConnectionStatus.CONNECTED
        }
    }

    fun verifyRealInternet() {
        viewModelScope.launch(Dispatchers.IO) {
            var isRealInternet = false
            for (i in 1..3) {
                try {
                    val url = java.net.URL("https://clients3.google.com/generate_204")
                    val connection = url.openConnection() as java.net.HttpURLConnection
                    connection.connectTimeout = 3000
                    connection.readTimeout = 3000
                    connection.requestMethod = "GET"
                    val responseCode = connection.responseCode
                    if (responseCode == 204 || responseCode == 200) {
                        isRealInternet = true
                        break
                    }
                } catch (e: Exception) {
                    try {
                        val socket = java.net.Socket()
                        val address = java.net.InetSocketAddress("8.8.8.8", 53)
                        socket.connect(address, 2000)
                        socket.close()
                        isRealInternet = true
                        break
                    } catch (e2: Exception) {
                        delay(1000)
                    }
                }
            }
            withContext(Dispatchers.Main) {
                if (isRealInternet) {
                    _connectionStatus.value = ConnectionStatus.CONNECTED
                } else {
                    _connectionStatus.value = ConnectionStatus.CONNECTING
                }
            }
        }
    }

    private fun initializeAutoDistributor() {
        viewModelScope.launch {
            while (isActive) {
                delay(15000) // check every 15 seconds
                checkAndTriggerAutoRoi()
            }
        }
    }

    fun updateFullName(newName: String) {
        val username = _currentUsername.value ?: return
        viewModelScope.launch {
            val res = repository.updateFullName(username, newName)
            if (res.isSuccess) {
                _actionResult.emit(Result.success("Success: Full name updated."))
                backupActiveUserToSupabase()
            } else {
                _actionResult.emit(Result.failure(res.exceptionOrNull() ?: Exception("Failed to update name.")))
            }
        }
    }

    fun updateAge(newAge: Int) {
        val username = _currentUsername.value ?: return
        viewModelScope.launch {
            val res = repository.updateAge(username, newAge)
            if (res.isSuccess) {
                _actionResult.emit(Result.success("Success: Profile age updated."))
                backupActiveUserToSupabase()
            } else {
                _actionResult.emit(Result.failure(res.exceptionOrNull() ?: Exception("Failed to update age.")))
            }
        }
    }

    private val _isClaimingArrivalBonus = MutableStateFlow(false)
    val isClaimingArrivalBonus: StateFlow<Boolean> = _isClaimingArrivalBonus.asStateFlow()

    fun claimArrivalBonus() {
        val username = _currentUsername.value ?: return
        if (_isClaimingArrivalBonus.value) return
        viewModelScope.launch {
            if (!isDailyDropEnabled()) {
                _actionResult.emit(Result.failure(Exception("Daily claim is currently disabled for system maintenance.")))
                return@launch
            }
            _isClaimingArrivalBonus.value = true
            try {
                val bonusAmounts = getDailyDropBonusList()
                val res = repository.claimArrivalBonus(username, bonusAmounts)
                if (res.isSuccess) {
                    val pair = res.getOrThrow()
                    lastLocalLedgerMutationMs = System.currentTimeMillis()
                    // Flush directly to cloud before releasing the claim lock so an immediate refresh never rolls it back
                    cloudSyncMutex.withLock {
                        backupUserToCloudSuspend(username)
                    }
                    _actionResult.emit(Result.success("Success: Claimed $${String.format(java.util.Locale.US, "%.2f", pair.first)} Daily Arrival Bonus for Day ${pair.second}!"))
                } else {
                    _actionResult.emit(Result.failure(res.exceptionOrNull() ?: Exception("Failed to claim daily bonus.")))
                }
            } finally {
                _isClaimingArrivalBonus.value = false
            }
        }
    }

    // --- Detailed Replicated Settings Getters & Setters ---
    fun isDailyDropEnabled(): Boolean = sharedPrefs.getBoolean("daily_drop_enabled", true)
    
    fun setDailyDropEnabled(enabled: Boolean) {
        sharedPrefs.edit().putBoolean("daily_drop_enabled", enabled).apply()
        syncGlobalSettingsToCloud()
        viewModelScope.launch {
            _actionResult.emit(Result.success(if (enabled) "Daily Bonus Enabled successfully" else "Daily Bonus Disabled successfully"))
        }
    }

    fun getDailyDropBonusList(): List<Double> {
        // Permanently hardcoded daily bonus values as requested:
        // Day 1: 0.01, Day 2: 0.02, Day 3: 0.03, Day 4: 0.04, Day 5: 0.06, Day 6: 0.07, Day 7: 0.08
        return listOf(0.01, 0.02, 0.03, 0.04, 0.06, 0.07, 0.08)
    }

    fun saveDailyDropBonuses(list: List<Float>) {
        viewModelScope.launch {
            _actionResult.emit(Result.success("Daily Drop sequence is permanently hardcoded (Day 1: $0.01 -> Day 7: $0.08)."))
        }
    }

    // --- Feature Locks (Chrono Wheel, Achievements, Reward Missions) ---
    // By default, each feature is LOCKED (true) upon download/new account unless unlocked by Admin
    fun isChronoWheelLocked(): Boolean = sharedPrefs.getBoolean("lock_chrono_wheel", true)
    fun setChronoWheelLocked(locked: Boolean) {
        sharedPrefs.edit().putBoolean("lock_chrono_wheel", locked).apply()
        syncGlobalSettingsToCloud()
        triggerSettingsUpdate()
        viewModelScope.launch {
            _actionResult.emit(Result.success(if (locked) "Chrono Wheel is now LOCKED for all users." else "Chrono Wheel is now UNLOCKED for all users."))
        }
    }

    fun isAchievementsLocked(): Boolean = sharedPrefs.getBoolean("lock_achievements", true)
    fun setAchievementsLocked(locked: Boolean) {
        sharedPrefs.edit().putBoolean("lock_achievements", locked).apply()
        syncGlobalSettingsToCloud()
        triggerSettingsUpdate()
        viewModelScope.launch {
            _actionResult.emit(Result.success(if (locked) "Achievements is now LOCKED (Under Development) for all users." else "Achievements is now UNLOCKED for all users."))
        }
    }

    fun isRewardMissionsLocked(): Boolean = sharedPrefs.getBoolean("lock_reward_missions", true)
    fun setRewardMissionsLocked(locked: Boolean) {
        sharedPrefs.edit().putBoolean("lock_reward_missions", locked).apply()
        syncGlobalSettingsToCloud()
        triggerSettingsUpdate()
        viewModelScope.launch {
            _actionResult.emit(Result.success(if (locked) "Reward Missions is now LOCKED for all users." else "Reward Missions is now UNLOCKED for all users."))
        }
    }

    fun setAllFeaturesLocked(locked: Boolean) {
        sharedPrefs.edit()
            .putBoolean("lock_chrono_wheel", locked)
            .putBoolean("lock_achievements", locked)
            .putBoolean("lock_reward_missions", locked)
            .apply()
        syncGlobalSettingsToCloud()
        triggerSettingsUpdate()
        viewModelScope.launch {
            _actionResult.emit(Result.success(if (locked) "All client features are now LOCKED by default." else "All client features are now UNLOCKED for users."))
        }
    }

    fun getSpinTicketPrice(): Double {
        return sharedPrefs.getFloat("spin_ticket_price", 20.0f).toDouble()
    }

    fun saveSpinTicketPrice(p: Double) {
        sharedPrefs.edit().putFloat("spin_ticket_price", p.toFloat()).apply()
        syncGlobalSettingsToCloud()
        viewModelScope.launch {
            _actionResult.emit(Result.success("Spin ticket price set to $$p successfully!"))
        }
    }

    fun getMinDeposit(): Double {
        val current = sharedPrefs.getFloat("min_deposit", 3.0f)
        if (current == 10.0f && !sharedPrefs.getBoolean("min_deposit_customized", false)) {
            return 3.0
        }
        return current.toDouble()
    }

    fun saveMinDeposit(p: Double) {
        sharedPrefs.edit()
            .putFloat("min_deposit", p.toFloat())
            .putBoolean("min_deposit_customized", true)
            .apply()
        syncGlobalSettingsToCloud()
        triggerSettingsUpdate()
        viewModelScope.launch {
            _actionResult.emit(Result.success("Minimum deposit amount set to $$p successfully!"))
        }
    }

    fun getMinWithdrawal(): Double {
        val current = sharedPrefs.getFloat("min_withdrawal", 0.80f)
        if (current == 10.0f && !sharedPrefs.getBoolean("min_withdrawal_customized", false)) {
            return 0.80
        }
        return current.toDouble()
    }

    fun saveMinWithdrawal(p: Double) {
        sharedPrefs.edit()
            .putFloat("min_withdrawal", p.toFloat())
            .putBoolean("min_withdrawal_customized", true)
            .apply()
        syncGlobalSettingsToCloud()
        triggerSettingsUpdate()
        viewModelScope.launch {
            _actionResult.emit(Result.success("Minimum withdrawal amount set to $$p successfully!"))
        }
    }

    fun getMaxWithdrawalsPerDay(): Int {
        return sharedPrefs.getInt("max_withdrawals_per_day", 1)
    }

    fun saveMaxWithdrawalsPerDay(v: Int) {
        sharedPrefs.edit().putInt("max_withdrawals_per_day", v).apply()
        syncGlobalSettingsToCloud()
        viewModelScope.launch {
            _actionResult.emit(Result.success("Daily withdrawal limit saved successfully!"))
        }
    }

    // --- Direct Referral Program & Migration Schedule ---
    fun getReferralMigrationDay(): String {
        return sharedPrefs.getString("referral_migration_day", "Friday") ?: "Friday"
    }

    fun saveReferralMigrationDay(day: String) {
        sharedPrefs.edit().putString("referral_migration_day", day).apply()
        syncGlobalSettingsToCloud()
        triggerSettingsUpdate()
        viewModelScope.launch {
            _actionResult.emit(Result.success("Referral bonus migration day set to $day!"))
        }
    }

    fun isTodayReferralMigrationDay(): Boolean {
        val configuredDay = getReferralMigrationDay().trim()
        if (configuredDay.equals("Everyday", ignoreCase = true) || configuredDay.equals("Any Day", ignoreCase = true)) {
            return true
        }
        val calendar = Calendar.getInstance()
        val todayName = calendar.getDisplayName(Calendar.DAY_OF_WEEK, Calendar.LONG, Locale.US) ?: ""
        return todayName.equals(configuredDay, ignoreCase = true)
    }

    fun migrateReferralBalanceToCash() {
        val username = _currentUsername.value ?: return
        if (!isTodayReferralMigrationDay()) {
            val day = getReferralMigrationDay()
            viewModelScope.launch {
                _actionResult.emit(Result.failure(Exception("Referral bonus migration is only unlocked on $day!")))
            }
            return
        }
        viewModelScope.launch {
            val result = repository.migrateReferralBalanceToCash(username)
            if (result.isSuccess) {
                val amt = result.getOrNull() ?: 0.0
                _actionResult.emit(Result.success("Success: Transferred $${String.format("%.2f", amt)} from Referral Balance to Main Cash!"))
                backupActiveUserToSupabase()
            } else {
                _actionResult.emit(Result.failure(result.exceptionOrNull() ?: Exception("Migration failed.")))
            }
        }
    }

    fun adminApproveReferral(downlineUsername: String) {
        viewModelScope.launch {
            val result = repository.adminApproveReferralReward(downlineUsername)
            if (result.isSuccess) {
                _actionResult.emit(Result.success("Referral Bonus: Successfully approved $0.60 reward for @$downlineUsername."))
                backupUserToSupabase(downlineUsername)
                val downline = repository.getUserOneShot(downlineUsername)
                if (downline?.referredBy != null) {
                    val referrer = repository.getUserByReferralCode(downline.referredBy)
                    if (referrer != null) {
                        backupUserToSupabase(referrer.username)
                    }
                }
            } else {
                _actionResult.emit(Result.failure(result.exceptionOrNull() ?: Exception("Approval failed.")))
            }
        }
    }

    fun adminRejectReferral(downlineUsername: String, reason: String = "") {
        viewModelScope.launch {
            val result = repository.adminRejectReferralReward(downlineUsername, reason)
            if (result.isSuccess) {
                _actionResult.emit(Result.success("Referral verification rejected for @$downlineUsername."))
                backupUserToSupabase(downlineUsername)
            } else {
                _actionResult.emit(Result.failure(result.exceptionOrNull() ?: Exception("Rejection failed.")))
            }
        }
    }

    fun getRefLevel1Pct(): Double = 0.0
    fun getRefLevel2Pct(): Double = 0.0

    fun saveReferralRates(l1: Double, l2: Double) {
        // Maintained for backward compatibility
    }

    fun getAdminAccessCode(): String {
        val saved = sharedPrefs.getString("admin_access_code", "")?.trim().orEmpty()
        return saved.ifBlank { AdminAuthPolicy.DEFAULT_ADMIN_ACCESS_CODE }
    }

    fun saveAdminAccessCode(code: String) {
        sharedPrefs.edit().putString("admin_access_code", code.trim()).apply()
        triggerSettingsUpdate()
        syncGlobalSettingsToCloud()
        viewModelScope.launch {
            _actionResult.emit(Result.success("Admin secure passcode altered and synchronized to Cloud!"))
        }
    }

    fun getAdminNotificationAccounts(): String = sharedPrefs.getString("admin_notification_accounts", "") ?: ""

    fun saveAdminNotificationAccounts(accountsList: String) {
        sharedPrefs.edit().putString("admin_notification_accounts", accountsList).apply()
        triggerSettingsUpdate()
        syncGlobalSettingsToCloud()
        viewModelScope.launch {
            _actionResult.emit(Result.success("Authorized notification accounts updated!"))
        }
    }

    fun getAdminAuthorizedAccounts(): String = sharedPrefs.getString("admin_authorized_accounts", "") ?: ""

    fun saveAdminAuthorizedAccounts(accountsList: String) {
        sharedPrefs.edit().putString("admin_authorized_accounts", accountsList).apply()
        triggerSettingsUpdate()
        syncGlobalSettingsToCloud()
    }

    fun isPasswordLoginOtpExemptAdmin(username: String?): Boolean {
        val authorized = getAdminAuthorizedAccounts().split(",")
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
        val notifAccounts = getAdminNotificationAccounts().split(",")
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
        return AdminAuthPolicy.isAdminAccountUsername(
            username = username,
            explicitAuthorizedUsernames = authorized + notifAccounts
        )
    }

    fun isUserAdminAuthorized(username: String?): Boolean {
        val authorized = getAdminAuthorizedAccounts().split(",")
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
        val notifAccounts = getAdminNotificationAccounts().split(",")
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
        val fbUser = runCatching { Firebase.auth.currentUser }.getOrNull()
        return AdminAuthPolicy.isUserAdminAuthorized(
            username = username,
            explicitAuthorizedUsernames = authorized + notifAccounts,
            firebaseAuthEmail = fbUser?.email,
            isFirebaseEmailVerified = fbUser?.isEmailVerified == true
        )
    }

    fun toggleUserAdminPermission(targetUsername: String) {
        val clean = targetUsername.trim().lowercase()
        if (clean == "admin") {
            viewModelScope.launch {
                _actionResult.emit(Result.failure(Exception("Base global 'admin' account already possesses absolute system permissions.")))
            }
            return
        }
        val currentList = getAdminAuthorizedAccounts().split(",")
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
            .toMutableList()
        val willGrant = !currentList.contains(clean)
        if (willGrant) {
            currentList.add(clean)
        } else {
            currentList.remove(clean)
        }
        saveAdminAuthorizedAccounts(currentList.joinToString(","))
        recordAdminAudit(
            target = clean,
            action = AdminAuditAction.ADMIN_PERMISSION_CHANGED,
            details = if (willGrant) "Granted Admin panel permission" else "Revoked Admin panel permission"
        )
        viewModelScope.launch {
            _actionResult.emit(Result.success(if (willGrant) "Granted Admin permission to @$targetUsername" else "Revoked Admin permission from @$targetUsername"))
        }
    }

    fun isCurrentUserAuthorizedForAdminNotifications(): Boolean {
        val current = _currentUsername.value ?: return false
        return isUserAdminAuthorized(current)
    }

    // --- Forced App Version Control & Outdated Protection ---
    fun isForceAppUpdateEnabled(): Boolean = sharedPrefs.getBoolean("force_app_update_enabled", false)

    fun setForceAppUpdateEnabled(enabled: Boolean) {
        sharedPrefs.edit().putBoolean("force_app_update_enabled", enabled).apply()
        syncGlobalSettingsToCloud()
        triggerSettingsUpdate()
        viewModelScope.launch {
            _actionResult.emit(Result.success(if (enabled) "Forced App Version Check is now ACTIVE. Outdated apps will be locked out." else "Forced App Version Check is now DISABLED."))
        }
    }

    fun getRequiredAppVersion(): String = sharedPrefs.getString("required_app_version", "2.0.1") ?: "2.0.1"

    fun getUpdateDownloadUrl(): String = sharedPrefs.getString("update_download_url", "https://zelox.net/download") ?: "https://zelox.net/download"

    fun getUpdateNoticeMessage(): String = sharedPrefs.getString("update_notice_message", "Your current application version is out of date. Please download and install the latest version from our official link to access your account.") ?: "Your current application version is out of date. Please download and install the latest version from our official link to access your account."

    fun isAppVersionOutdated(localVer: String = com.example.BuildConfig.VERSION_NAME, requiredVer: String = getRequiredAppVersion()): Boolean {
        return try {
            val localParts = localVer.split(".").mapNotNull { it.toIntOrNull() }
            val reqParts = requiredVer.split(".").mapNotNull { it.toIntOrNull() }
            val len = maxOf(localParts.size, reqParts.size)
            for (i in 0 until len) {
                val l = if (i < localParts.size) localParts[i] else 0
                val r = if (i < reqParts.size) reqParts[i] else 0
                if (l < r) return true
                if (l > r) return false
            }
            false
        } catch (e: Exception) {
            localVer.trim() != requiredVer.trim()
        }
    }

    // --- Cloud-Synced App-Wide Maintenance Mode ---
    private fun refreshMaintenanceModeState() {
        _maintenanceModeState.value = MaintenanceModeState(
            enabled = sharedPrefs.getBoolean(Phase1LedgerRules.PREF_MAINTENANCE_ENABLED, false),
            message = sharedPrefs.getString(
                Phase1LedgerRules.PREF_MAINTENANCE_MESSAGE,
                Phase1LedgerRules.DEFAULT_MAINTENANCE_MESSAGE
            ) ?: Phase1LedgerRules.DEFAULT_MAINTENANCE_MESSAGE,
            eta = sharedPrefs.getString(Phase1LedgerRules.PREF_MAINTENANCE_ETA, "") ?: ""
        )
    }

    fun isMaintenanceModeEnabled(): Boolean = _maintenanceModeState.value.enabled

    fun saveMaintenanceModeSettings(enabled: Boolean, message: String, eta: String) {
        val cleanMsg = message.trim().ifBlank { Phase1LedgerRules.DEFAULT_MAINTENANCE_MESSAGE }
        val cleanEta = eta.trim()
        sharedPrefs.edit()
            .putBoolean(Phase1LedgerRules.PREF_MAINTENANCE_ENABLED, enabled)
            .putString(Phase1LedgerRules.PREF_MAINTENANCE_MESSAGE, cleanMsg)
            .putString(Phase1LedgerRules.PREF_MAINTENANCE_ETA, cleanEta)
            .apply()
        _maintenanceModeState.value = MaintenanceModeState(
            enabled = enabled,
            message = cleanMsg,
            eta = cleanEta
        )
        syncGlobalSettingsToCloud()
        triggerSettingsUpdate()
        viewModelScope.launch {
            _actionResult.emit(
                Result.success(
                    if (enabled) "Maintenance Mode is now ON. Only admins can access the app."
                    else "Maintenance Mode is now OFF. All users have access again."
                )
            )
        }
    }

    fun refreshMaintenanceStatusFromCloud(onDone: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                syncGlobalSettingsFromCloudSuspend()
            }
            onDone(_maintenanceModeState.value.enabled)
        }
    }

    fun saveVersionUpdateSettings(enabled: Boolean, reqVersion: String, downloadUrl: String, noticeMsg: String) {
        sharedPrefs.edit()
            .putBoolean("force_app_update_enabled", enabled)
            .putString("required_app_version", reqVersion.trim())
            .putString("update_download_url", downloadUrl.trim())
            .putString("update_notice_message", noticeMsg.trim())
            .apply()
        syncGlobalSettingsToCloud()
        triggerSettingsUpdate()
        viewModelScope.launch {
            _actionResult.emit(Result.success("Version update matrix rules saved and synchronized! (Status: ${if (enabled) "ACTIVE LOCK" else "OFF"}, Required: v${reqVersion.trim()})"))
        }
    }

    fun getLegacyRefRebate(): Double = sharedPrefs.getFloat("legacy_ref_rebate", 2.0f).toDouble()

    fun saveLegacyRefRebate(pct: Double) {
        sharedPrefs.edit().putFloat("legacy_ref_rebate", pct.toFloat()).apply()
        syncGlobalSettingsToCloud()
    }

    fun getSiteName(): String = sharedPrefs.getString("site_name", "Zelox") ?: "Zelox"
    fun getLaunchDateTime(): String = sharedPrefs.getString("launch_date_time", "2026-12-25 12:00:00") ?: "2026-12-25 12:00:00"
    fun getColorPrimary(): String = sharedPrefs.getString("color_primary", "#E5A93B") ?: "#E5A93B"
    fun getColorSecondary(): String = sharedPrefs.getString("color_secondary", "#D1D5DB") ?: "#D1D5DB"

    fun saveSiteCustomization(siteName: String, launchDateTime: String, pColor: String, sColor: String) {
        sharedPrefs.edit()
            .putString("site_name", siteName)
            .putString("launch_date_time", launchDateTime)
            .putString("color_primary", pColor)
            .putString("color_secondary", sColor)
            .apply()
        syncGlobalSettingsToCloud()
        viewModelScope.launch {
            _actionResult.emit(Result.success("Site customizations saved successfully!"))
        }
    }

    private val _isCookiesAccepted = MutableStateFlow(sharedPrefs.getBoolean("cookies_accepted", false))
    val isCookiesAccepted: StateFlow<Boolean> = _isCookiesAccepted.asStateFlow()

    private val _isNecessaryCookiesAccepted = MutableStateFlow(true)
    val isNecessaryCookiesAccepted: StateFlow<Boolean> = _isNecessaryCookiesAccepted.asStateFlow()

    private val _isFunctionalCookiesAccepted = MutableStateFlow(sharedPrefs.getBoolean("cookies_functional_accepted", true))
    val isFunctionalCookiesAccepted: StateFlow<Boolean> = _isFunctionalCookiesAccepted.asStateFlow()

    private val _isPerformanceCookiesAccepted = MutableStateFlow(sharedPrefs.getBoolean("cookies_performance_accepted", true))
    val isPerformanceCookiesAccepted: StateFlow<Boolean> = _isPerformanceCookiesAccepted.asStateFlow()

    fun acceptCookies(necessary: Boolean, functional: Boolean, performance: Boolean) {
        sharedPrefs.edit()
            .putBoolean("cookies_accepted", true)
            .putBoolean("cookies_functional_accepted", functional)
            .putBoolean("cookies_performance_accepted", performance)
            .apply()
        _isCookiesAccepted.value = true
        _isFunctionalCookiesAccepted.value = functional
        _isPerformanceCookiesAccepted.value = performance
        viewModelScope.launch {
            _actionResult.emit(Result.success("Cookie preferences saved successfully!"))
        }
    }

    fun rejectCookies() {
        sharedPrefs.edit()
            .putBoolean("cookies_accepted", false)
            .putBoolean("cookies_functional_accepted", false)
            .putBoolean("cookies_performance_accepted", false)
            .apply()
        clearActiveSession()
        _isCookiesAccepted.value = false
        _isFunctionalCookiesAccepted.value = false
        _isPerformanceCookiesAccepted.value = false
    }

    fun isGlobalWithdrawalLocked(): Boolean = sharedPrefs.getBoolean("global_withdrawal_lock", false)

    fun setGlobalWithdrawalLock(locked: Boolean) {
        sharedPrefs.edit().putBoolean("global_withdrawal_lock", locked).apply()
        syncGlobalSettingsToCloud()
        viewModelScope.launch {
            _actionResult.emit(Result.success(if (locked) "Withdrawals locked globally" else "Withdrawals unlocked globally"))
        }
    }

    fun getAdminBankDetailBank(): String = getAdminBankName()
    fun getAdminBankDetailName(): String = getAdminBankAccountName()
    fun getAdminBankDetailNum(): String = getAdminBankAccountNumber()

    fun saveAdminBankDetails(bank: String, name: String, num: String) {
        sharedPrefs.edit()
            .putString("admin_bank_detail_bank", bank.trim())
            .putString("admin_bank_detail_name", name.trim())
            .putString("admin_bank_detail_num", num.trim())
            .putString("admin_bank_name", bank.trim())
            .putString("admin_bank_account_name", name.trim())
            .putString("admin_bank_account_number", num.trim())
            .apply()
        triggerSettingsUpdate()
        syncGlobalSettingsToCloud()
    }

    fun getAdminCryptoAddress(): String = sharedPrefs.getString("admin_crypto_address", "") ?: ""
    fun getAdminCryptoNetwork(): String = sharedPrefs.getString("admin_crypto_network", "BEP20") ?: "BEP20"

    fun saveAdminCryptoDetails(addr: String, net: String) {
        sharedPrefs.edit()
            .putString("admin_crypto_address", addr)
            .putString("admin_crypto_network", net)
            .apply()
        syncGlobalSettingsToCloud()
    }

    fun getAdminPopupMessage(): String {
        val msg = sharedPrefs.getString("admin_popup_message", "") ?: ""
        return if (msg.isNotBlank()) msg else (
            "➡️Launched on the 9th of November\n" +
            "➡️Signups bonus of $1\n" +
            "➡️Withdrawal takes place by 10am to 5pm\n" +
            "➡️Daily return of investment (ROI) drops from 5am to 8am daily\n" +
            "➡️Coupon codes drops daily by 4/5pm \n" +
            "➡️Join our telegram group to keep yourself updated and access our agent through the support page if you have any problems\n\n" +
            "➡️ Activate your withdrawal by joining both the main telegram group and the withdrawal activation group, once you have joined successfully, drop your account username so the admin will activate it for you\n\n" +
            "➡️There will be special giveaways on Sundays so please do well to join our WhatsApp group to be able to grab up to 10$\n\n" +
            "➡️ Please abstain from creating multiple accounts to avoid your account been flagged for suspicion of fraudulent activities, if you are being caught you might lose your account.\n\n" +
            "➡️If you have any issues with depositing or withdrawal process, please go to the \"SUPPORT STREAM TAB\" on the app and chat directly with your account manager for clarification and if you still feel confused, go to the telegram group and watch the video on how to withdraw , deposit, buy contracts/plans and claim gift codes\n\n" +
            "Telegram link: https://t.me/+en0anWpy0-s2ZmQ0\n\n" +
            "WhatsApp link: https://chat.whatsapp.com/CU7zO6mFjp681k8uquxul2?s=cl&p=a&mlu=4&ilr=4&iam=2\n\n" +
            "Withdrawal Activation telegram group: https://t.me/zeloxcorp"
        )
    }

    fun getAdminPopupTitle(): String {
        val title = sharedPrefs.getString("admin_popup_title", "") ?: ""
        return if (title.isNotBlank()) title else "ZELOX CORP QUANTUM NODE ANNOUNCEMENT"
    }

    fun getAdminTelegramLink(): String {
        val link = sharedPrefs.getString("admin_telegram_link", "") ?: ""
        return if (link.isNotBlank() && !link.contains("yourchannel")) link else "https://t.me/+en0anWpy0-s2ZmQ0"
    }

    fun getAdminWhatsappLink(): String {
        val link = sharedPrefs.getString("admin_whatsapp_link", "") ?: ""
        return if (link.isNotBlank() && !link.contains("yournumber")) link else "https://chat.whatsapp.com/CU7zO6mFjp681k8uquxul2?s=cl&p=a&mlu=4&ilr=4&iam=2"
    }

    fun getAdminActivationTelegramLink(): String {
        val link = sharedPrefs.getString("admin_activation_telegram_link", "") ?: ""
        return if (link.isNotBlank()) link else "https://t.me/zeloxcorp"
    }

    fun getAdminTelegramBotUsername(): String {
        val raw = sharedPrefs.getString("admin_telegram_bot_username", "") ?: ""
        val normalized = TelegramActivationHelper.normalizeBotUsername(raw)
        return normalized.ifBlank { "zelcorpbot" }
    }

    fun saveAdminTelegramBotUsername(rawBotUsername: String) {
        val normalized = TelegramActivationHelper.normalizeBotUsername(rawBotUsername)
            .ifBlank { "zelcorpbot" }
        sharedPrefs.edit()
            .putString("admin_telegram_bot_username", normalized)
            .apply()
        triggerSettingsUpdate()
        syncGlobalSettingsToCloud()
    }

    fun saveAdminTelegramActivationConfig(activationGroupLink: String, rawBotUsername: String) {
        val normalizedBot = TelegramActivationHelper.normalizeBotUsername(rawBotUsername)
            .ifBlank { "zelcorpbot" }
        val cleanGroupLink = activationGroupLink.trim().ifBlank { "https://t.me/zeloxcorp" }
        sharedPrefs.edit()
            .putString("admin_activation_telegram_link", cleanGroupLink)
            .putString("admin_telegram_bot_username", normalizedBot)
            .apply()
        triggerSettingsUpdate()
        triggerPopupNoticeRefresh()
        syncGlobalSettingsToCloud()
        viewModelScope.launch {
            _actionResult.emit(
                Result.success("Telegram settings saved! Bot: @$normalizedBot")
            )
        }
    }

    fun saveAdminPopupMessage(msg: String) {
        sharedPrefs.edit().putString("admin_popup_message", msg).apply()
        triggerPopupNoticeRefresh()
        syncGlobalSettingsToCloud()
        if (msg.isNotBlank()) {
            viewModelScope.launch {
                publishCloudBroadcastAlert(getAdminPopupTitle(), msg, getAdminTelegramLink())
            }
        }
    }

    fun getDepositRulesBank(): String = sharedPrefs.getString("deposit_rules_bank", "") ?: ""
    fun getDepositRulesCrypto(): String = sharedPrefs.getString("deposit_rules_crypto", "") ?: ""
    fun getWithdrawalRulesBank(): String = sharedPrefs.getString("withdrawal_rules_bank", "") ?: ""
    fun getWithdrawalRulesCrypto(): String = sharedPrefs.getString("withdrawal_rules_crypto", "") ?: ""

    fun saveRuleTexts(depBank: String, depCrypto: String, wthBank: String, wthCrypto: String) {
        sharedPrefs.edit()
            .putString("deposit_rules_bank", depBank)
            .putString("deposit_rules_crypto", depCrypto)
            .putString("withdrawal_rules_bank", wthBank)
            .putString("withdrawal_rules_crypto", wthCrypto)
            .apply()
        syncGlobalSettingsToCloud()
    }

    fun saveAllGlobalSettings(
        ticketPrice: Double,
        depositRate: Double,
        withdrawRate: Double,
        maxWithdrawals: Int,
        l1Pct: Double,
        l2Pct: Double,
        legacyRefRebate: Double,
        siteName: String,
        launchDateTime: String,
        pColor: String,
        sColor: String,
        withdrawalLocked: Boolean,
        bank: String,
        bankActName: String,
        bankActNum: String,
        cryptoAddr: String,
        cryptoNet: String,
        popupMsg: String,
        depositRulesBank: String,
        depositRulesCrypto: String,
        withdrawalRulesBank: String,
        withdrawalRulesCrypto: String,
        popupTitle: String = "PROTOCOL UPDATE",
        telegramLink: String = "https://t.me/yourchannel",
        whatsappLink: String = "https://wa.me/yournumber",
        activationTelegramLink: String = "https://t.me/zeloxcorp"
    ) {
        val prevPopupMsg = sharedPrefs.getString("admin_popup_message", "") ?: ""
        val prevPopupTitle = sharedPrefs.getString("admin_popup_title", "") ?: ""
        sharedPrefs.edit()
            .putFloat("spin_ticket_price", ticketPrice.toFloat())
            .putFloat("admin_naira_rate", depositRate.toFloat())
            .putFloat("admin_withdrawal_naira_rate", withdrawRate.toFloat())
            .putInt("max_withdrawals_per_day", maxWithdrawals)
            .putFloat("ref_level_1_pct", l1Pct.toFloat())
            .putFloat("ref_level_2_pct", l2Pct.toFloat())
            .putFloat("legacy_ref_rebate", legacyRefRebate.toFloat())
            .putString("site_name", siteName)
            .putString("launch_date_time", launchDateTime)
            .putString("color_primary", pColor)
            .putString("color_secondary", sColor)
            .putBoolean("global_withdrawal_lock", withdrawalLocked)
            .putString("admin_bank_detail_bank", bank)
            .putString("admin_bank_detail_name", bankActName)
            .putString("admin_bank_detail_num", bankActNum)
            .putString("admin_crypto_address", cryptoAddr)
            .putString("admin_crypto_network", cryptoNet)
            .putString("admin_popup_message", popupMsg)
            .putString("deposit_rules_bank", depositRulesBank)
            .putString("deposit_rules_crypto", depositRulesCrypto)
            .putString("withdrawal_rules_bank", withdrawalRulesBank)
            .putString("withdrawal_rules_crypto", withdrawalRulesCrypto)
            .putString("admin_popup_title", popupTitle)
            .putString("admin_telegram_link", telegramLink)
            .putString("admin_whatsapp_link", whatsappLink)
            .putString("admin_activation_telegram_link", activationTelegramLink)
            .apply()
        
        triggerSettingsUpdate()
        triggerPopupNoticeRefresh()
        syncGlobalSettingsToCloud()
        if (popupMsg.isNotBlank() && (popupMsg.trim() != prevPopupMsg.trim() || popupTitle.trim() != prevPopupTitle.trim())) {
            viewModelScope.launch {
                publishCloudBroadcastAlert(popupTitle, popupMsg, telegramLink)
            }
        }
        
        viewModelScope.launch {
            _actionResult.emit(Result.success("All settings saved successfully!"))
        }
    }

    // --- Gift Code Management & Operations ---

    fun loadGiftCodes() {
        val json = sharedPrefs.getString("admin_gift_codes_list", "") ?: ""
        if (json.isNotBlank()) {
            try {
                val list = giftCodeListAdapter.fromJson(json) ?: emptyList()
                _giftCodes.value = list
            } catch (e: Exception) {
                _giftCodes.value = emptyList()
            }
        } else {
            val seeded = listOf(
                GiftCode(
                    code = "7467797",
                    amount = 0.25,
                    maxClaimsTotal = 100,
                    maxClaimsPerUser = 1,
                    expiryDate = "None",
                    claimsCount = 1,
                    batchId = "WKYVW114",
                    userClaims = listOf("mock_user_1")
                )
            )
            saveGiftCodes(seeded, syncCloud = false)
        }
    }

    fun saveGiftCodes(codes: List<GiftCode>, syncCloud: Boolean = true) {
        try {
            val json = giftCodeListAdapter.toJson(codes)
            sharedPrefs.edit().putString("admin_gift_codes_list", json).apply()
            _giftCodes.value = codes
            if (syncCloud) syncGlobalSettingsToCloud()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun generateGiftCode(amount: Double, maxClaimsTotal: Int, maxClaimsPerUser: Int, expiryDate: String) {
        val chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
        // Generate a 7-character alphanumeric code
        val generatedCode = (1..7).map { chars.random() }.joinToString("")
        val randomNum = (100..999).random().toString()
        val batch = "WKYV$randomNum"

        val newCode = GiftCode(
            code = generatedCode,
            amount = amount,
            maxClaimsTotal = maxClaimsTotal,
            maxClaimsPerUser = maxClaimsPerUser,
            expiryDate = expiryDate.ifBlank { "None" },
            claimsCount = 0,
            batchId = batch,
            userClaims = emptyList()
        )

        val updatedList = _giftCodes.value + newCode
        saveGiftCodes(updatedList)

        viewModelScope.launch {
            _actionResult.emit(Result.success("Successfully generated Gift Code: $generatedCode"))
        }
    }

    fun deleteGiftCode(codeToDelete: String) {
        val updatedList = _giftCodes.value.filter { it.code != codeToDelete }
        saveGiftCodes(updatedList)
        viewModelScope.launch {
            _actionResult.emit(Result.success("Gift Code $codeToDelete removed successfully."))
        }
    }

    fun redeemUserGiftCode(codeStr: String) {
        val username = _currentUsername.value
        if (username == null) {
            viewModelScope.launch {
                _actionResult.emit(Result.failure(Exception("You must be logged in to redeem codes.")))
            }
            return
        }

        val inputCode = codeStr.trim().uppercase()
        val codesList = _giftCodes.value.toMutableList()
        val giftCodeIndex = codesList.indexOfFirst { it.code.uppercase() == inputCode }

        if (giftCodeIndex == -1) {
            viewModelScope.launch {
                _actionResult.emit(Result.failure(Exception("Invalid or non-existent redemption code.")))
            }
            return
        }

        val codeObj = codesList[giftCodeIndex]

        if (codeObj.claimsCount >= codeObj.maxClaimsTotal) {
            viewModelScope.launch {
                _actionResult.emit(Result.failure(Exception("This code's maximum claims limit has been reached.")))
            }
            return
        }

        val userClaimsCount = codeObj.userClaims.count { it == username }
        if (userClaimsCount >= codeObj.maxClaimsPerUser) {
            viewModelScope.launch {
                _actionResult.emit(Result.failure(Exception("You have reached your redemption limit for this code.")))
            }
            return
        }

        viewModelScope.launch {
            val result = repository.redeemGiftCode(username, codeObj.code, codeObj.amount)
            if (result.isSuccess) {
                val newUserClaims = codeObj.userClaims + username
                val updatedCode = codeObj.copy(
                    claimsCount = codeObj.claimsCount + 1,
                    userClaims = newUserClaims
                )
                codesList[giftCodeIndex] = updatedCode
                saveGiftCodes(codesList)

                _actionResult.emit(Result.success("Redeemed! $${String.format("%.2f", codeObj.amount)} credited to your account."))
                backupActiveUserToSupabase()
            } else {
                _actionResult.emit(Result.failure(result.exceptionOrNull() ?: Exception("Redemption failed.")))
            }
        }
    }

    // --- Support Agents and FAQs Management ---

    fun loadSupportAgents() {
        val json = sharedPrefs.getString("admin_support_agents_list", "") ?: ""
        if (json.isNotBlank()) {
            try {
                val list = agentListAdapter.fromJson(json) ?: emptyList()
                _supportAgents.value = list
            } catch (e: Exception) {
                _supportAgents.value = emptyList()
            }
        } else {
            // Seed default support agents
            val seeded = listOf(
                com.example.data.SupportAgent(
                    id = "A001",
                    name = "Agent Alex",
                    role = "Senior Technical Support Lead",
                    nodeAddress = "NODE-001@AUTH",
                    status = "ONLINE",
                    rating = 4.95,
                    completedTickets = 1142
                ),
                com.example.data.SupportAgent(
                    id = "A002",
                    name = "Agent Sarah",
                    role = "Withdrawal Disbursals Officer",
                    nodeAddress = "NODE-002@AUTH",
                    status = "ONLINE",
                    rating = 4.90,
                    completedTickets = 842
                )
            )
            saveSupportAgents(seeded, syncCloud = false)
        }
    }

    fun sendDirectSupportAppeal(usernameOrEmail: String, messageText: String) {
        viewModelScope.launch {
            val clean = usernameOrEmail.trim().lowercase().ifBlank { "anonymous" }
            repository.addSupportMessage(
                username = clean,
                sender = "USER",
                senderDisplayName = "@$clean (Deactivation Appeal)",
                messageText = "[DEACTIVATION APPEAL]: $messageText"
            )
            _actionResult.emit(Result.success("Appeal submitted to Support Agents. We will review your account."))
        }
    }

    fun saveSupportAgents(agents: List<com.example.data.SupportAgent>, syncCloud: Boolean = true) {
        try {
            val json = agentListAdapter.toJson(agents)
            sharedPrefs.edit().putString("admin_support_agents_list", json).apply()
            _supportAgents.value = agents
            if (syncCloud) syncGlobalSettingsToCloud()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun onboardSupportAgent(name: String, role: String, nodeAddress: String, status: String) {
        val id = "A" + (100..999).random().toString()
        val defaultNode = if (nodeAddress.isBlank()) "NODE-${(100..999).random()}@AUTH" else nodeAddress
        val newAgent = com.example.data.SupportAgent(
            id = id,
            name = name.ifBlank { "Agent ${(1..99).random()}" },
            role = role.ifBlank { "Support Specialist" },
            nodeAddress = defaultNode,
            status = status,
            rating = 5.0,
            completedTickets = 0
        )
        val updatedList = _supportAgents.value + newAgent
        saveSupportAgents(updatedList)

        viewModelScope.launch {
            _actionResult.emit(Result.success("Success: $name successfully onboarded!"))
        }
    }

    fun deleteSupportAgent(agentId: String) {
        val updatedList = _supportAgents.value.filter { it.id != agentId }
        saveSupportAgents(updatedList)
        viewModelScope.launch {
            _actionResult.emit(Result.success("Onboarded Agent removed successfully."))
        }
    }

    fun loadSystemFaqs() {
        val json = sharedPrefs.getString("admin_system_faqs_list", "") ?: ""
        var list: List<com.example.data.SystemFaq> = emptyList()
        if (json.isNotBlank()) {
            try {
                list = faqListAdapter.fromJson(json) ?: emptyList()
            } catch (e: Exception) {
                list = emptyList()
            }
        }

        if (list.size < 12) {
            // Seed 12 highly-styled official default FAQ questions and answers
            val seeded = listOf(
                com.example.data.SystemFaq(
                    id = "F001",
                    category = "DEPOSITS",
                    question = "How do I deposit money?",
                    answer = "Tap 'Deposit' on your home screen. Choose your payment option (Local Bank Transfer or Crypto) and enter the exact amount you want to add. The minimum deposit is $3."
                ),
                com.example.data.SystemFaq(
                    id = "F002",
                    category = "DEPOSITS",
                    question = "How do deposits work?",
                    answer = "After entering your amount, the app shows the bank account or crypto address to pay into. Send the exact amount shown, then fill in your payment details so our team can confirm it."
                ),
                com.example.data.SystemFaq(
                    id = "F003",
                    category = "DEPOSITS",
                    question = "How long do deposits take?",
                    answer = "Both bank transfers and crypto deposits are reviewed and added to your balance within 1 to 12 hours after you submit them."
                ),
                com.example.data.SystemFaq(
                    id = "F004",
                    category = "WITHDRAWALS",
                    question = "How long do withdrawals take?",
                    answer = "Withdrawals are sent to your saved bank account or crypto wallet within 1 to 48 hours. Both options take the same amount of time."
                ),
                com.example.data.SystemFaq(
                    id = "F005",
                    category = "WITHDRAWALS",
                    question = "What are the withdrawal rules?",
                    answer = "Before making a withdrawal, make sure you have saved your bank account or crypto wallet details, and that your account name matches your bank account. You must also have at least one active investment plan."
                ),
                com.example.data.SystemFaq(
                    id = "F006",
                    category = "WITHDRAWALS",
                    question = "Can I withdraw to any bank?",
                    answer = "Yes, we support major local banks and digital wallets as well as crypto wallets. Withdrawals take 1 to 48 hours regardless of which option you pick."
                ),
                com.example.data.SystemFaq(
                    id = "F007",
                    category = "GIFT CODES",
                    question = "How many times can I use a gift code?",
                    answer = "Each gift code has a limit set by the admin. Most gift codes can only be used once per account."
                ),
                com.example.data.SystemFaq(
                    id = "F008",
                    category = "GIFT CODES",
                    question = "What if my gift code does not work?",
                    answer = "Check that you typed the code carefully with no extra spaces. If the code has expired or reached its limit, it will not work. Check your Alerts for active gift codes."
                ),
                com.example.data.SystemFaq(
                    id = "F009",
                    category = "SECURITY",
                    question = "How can I change my password?",
                    answer = "Open 'Settings' from your home screen and tap the 'Security' tab. Enter your current password, then type and confirm your new password to save it."
                ),
                com.example.data.SystemFaq(
                    id = "F010",
                    category = "INVESTMENTS",
                    question = "How do I buy an investment plan?",
                    answer = "Open the 'Plans' (Market) tab at the bottom of the screen. Pick a plan you like, check the daily profit and duration, and pay from your available balance to start earning."
                ),
                com.example.data.SystemFaq(
                    id = "F011",
                    category = "INVESTMENTS",
                    question = "How do I use the profit calculator?",
                    answer = "Open 'Profit Calculator' to see what a plan can earn. Pick a plan or enter an amount to preview your daily profit and total return when the plan ends."
                ),
                com.example.data.SystemFaq(
                    id = "F012",
                    category = "INVESTMENTS",
                    question = "How does inviting friends work?",
                    answer = "Share your personal invite link or code. When a friend signs up and deposits (at least $3), their status shows as pending. Both you and your friend should message customer support and join our official Telegram group. Once confirmed, you get a $0.60 reward in your referral balance, which can be moved to your main balance on the scheduled payout day."
                )
            )
            saveSystemFaqs(seeded, syncCloud = false)
        } else {
            _systemFaqs.value = list
        }
    }

    fun saveSystemFaqs(faqs: List<com.example.data.SystemFaq>, syncCloud: Boolean = true) {
        try {
            val json = faqListAdapter.toJson(faqs)
            sharedPrefs.edit().putString("admin_system_faqs_list", json).apply()
            _systemFaqs.value = faqs
            if (syncCloud) syncGlobalSettingsToCloud()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun createSystemFaq(question: String, answer: String, category: String) {
        val id = "F" + (100..999).random().toString()
        val newFaq = com.example.data.SystemFaq(
            id = id,
            question = question,
            answer = answer,
            category = category.uppercase()
        )
        val updatedList = _systemFaqs.value + newFaq
        saveSystemFaqs(updatedList)

        viewModelScope.launch {
            _actionResult.emit(Result.success("New FAQ published to the help desk!"))
        }
    }

    fun deleteSystemFaq(faqId: String) {
        val updatedList = _systemFaqs.value.filter { it.id != faqId }
        saveSystemFaqs(updatedList)
        viewModelScope.launch {
            _actionResult.emit(Result.success("FAQ article content removed successfully."))
        }
    }



    fun loadAdminBankAccounts() {
        val json = sharedPrefs.getString("admin_bank_accounts_list", "") ?: ""
        var list: List<com.example.data.AdminPrefBankAccount> = emptyList()
        if (json.isNotBlank()) {
            try {
                list = (adminBankAccountsAdapter.fromJson(json) ?: emptyList()).filter {
                    it.bankName != "Access Bank PLC" && it.accountNumber != "0498175491" && it.accountNumber != "3003013095"
                }
            } catch (e: java.lang.Exception) {
                list = emptyList()
            }
        }
        _adminBankAccounts.value = list
    }

    fun saveAdminBankAccounts(accounts: List<com.example.data.AdminPrefBankAccount>, syncCloud: Boolean = true) {
        try {
            val json = adminBankAccountsAdapter.toJson(accounts)
            sharedPrefs.edit().putString("admin_bank_accounts_list", json).apply()
            _adminBankAccounts.value = accounts
            if (syncCloud) syncGlobalSettingsToCloud()
        } catch (e: java.lang.Exception) {
            e.printStackTrace()
        }
    }

    fun addAdminBankAccount(bankName: String, accountNumber: String, accountName: String) {
        val id = "B" + (100..999).random().toString()
        val newAccount = com.example.data.AdminPrefBankAccount(
            id = id,
            bankName = bankName.trim(),
            accountNumber = accountNumber.trim(),
            accountName = accountName.trim(),
            isActive = true
        )
        val updatedList = _adminBankAccounts.value + newAccount
        saveAdminBankAccounts(updatedList)
        sharedPrefs.edit()
            .putString("admin_bank_name", bankName.trim())
            .putString("admin_bank_account_number", accountNumber.trim())
            .putString("admin_bank_account_name", accountName.trim())
            .putString("admin_bank_detail_bank", bankName.trim())
            .putString("admin_bank_detail_num", accountNumber.trim())
            .putString("admin_bank_detail_name", accountName.trim())
            .apply()
        triggerSettingsUpdate()
        syncGlobalSettingsToCloud()
        viewModelScope.launch {
            _actionResult.emit(Result.success("New administrative bank account registered: ${accountName.trim()}!"))
        }
    }

    fun deleteAdminBankAccount(id: String) {
        val updatedList = _adminBankAccounts.value.filter { it.id != id }
        saveAdminBankAccounts(updatedList)
        val activeAccount = updatedList.firstOrNull { it.isActive }
        sharedPrefs.edit()
            .putString("admin_bank_name", activeAccount?.bankName ?: "")
            .putString("admin_bank_account_number", activeAccount?.accountNumber ?: "")
            .putString("admin_bank_account_name", activeAccount?.accountName ?: "")
            .putString("admin_bank_detail_bank", activeAccount?.bankName ?: "")
            .putString("admin_bank_detail_num", activeAccount?.accountNumber ?: "")
            .putString("admin_bank_detail_name", activeAccount?.accountName ?: "")
            .apply()
        triggerSettingsUpdate()
        syncGlobalSettingsToCloud()
        viewModelScope.launch {
            _actionResult.emit(Result.success("Administrative bank account removed."))
        }
    }

    fun editAdminBankAccount(id: String, bankName: String, accountNumber: String, accountName: String) {
        val updatedList = _adminBankAccounts.value.map {
            if (it.id == id) {
                it.copy(
                    bankName = bankName.trim(),
                    accountNumber = accountNumber.trim(),
                    accountName = accountName.trim()
                )
            } else it
        }
        saveAdminBankAccounts(updatedList)
        val activeAccount = updatedList.firstOrNull { it.isActive }
        if (activeAccount != null) {
            sharedPrefs.edit()
                .putString("admin_bank_name", activeAccount.bankName)
                .putString("admin_bank_account_number", activeAccount.accountNumber)
                .putString("admin_bank_account_name", activeAccount.accountName)
                .putString("admin_bank_detail_bank", activeAccount.bankName)
                .putString("admin_bank_detail_num", activeAccount.accountNumber)
                .putString("admin_bank_detail_name", activeAccount.accountName)
                .apply()
        }
        triggerSettingsUpdate()
        syncGlobalSettingsToCloud()
        viewModelScope.launch {
            _actionResult.emit(Result.success("Administrative bank account updated!"))
        }
    }

    fun toggleAdminBankAccountActive(id: String) {
        val updatedList = _adminBankAccounts.value.map {
            if (it.id == id) it.copy(isActive = !it.isActive) else it
        }
        saveAdminBankAccounts(updatedList)
        val activeAccount = updatedList.firstOrNull { it.isActive }
        if (activeAccount != null) {
            sharedPrefs.edit()
                .putString("admin_bank_name", activeAccount.bankName)
                .putString("admin_bank_account_number", activeAccount.accountNumber)
                .putString("admin_bank_account_name", activeAccount.accountName)
                .putString("admin_bank_detail_bank", activeAccount.bankName)
                .putString("admin_bank_detail_num", activeAccount.accountNumber)
                .putString("admin_bank_detail_name", activeAccount.accountName)
                .apply()
        }
        triggerSettingsUpdate()
        syncGlobalSettingsToCloud()
    }

    fun loadBankFraudClashes() {
        val json = sharedPrefs.getString("admin_bank_fraud_clashes", "") ?: ""
        var list: List<com.example.data.BankFraudClashRecord> = emptyList()
        if (json.isNotBlank()) {
            try {
                list = bankFraudClashAdapter.fromJson(json) ?: emptyList()
            } catch (e: Exception) {
                list = emptyList()
            }
        }
        _bankFraudClashes.value = list
    }

    fun saveBankFraudClashes(list: List<com.example.data.BankFraudClashRecord>, syncCloud: Boolean = true) {
        try {
            val json = bankFraudClashAdapter.toJson(list)
            sharedPrefs.edit().putString("admin_bank_fraud_clashes", json).apply()
            _bankFraudClashes.value = list
            if (syncCloud) syncGlobalSettingsToCloud()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun recordBankFraudClash(clash: com.example.data.BankFraudClashRecord) {
        val current = _bankFraudClashes.value
        val exists = current.any { 
            it.accountNumber == clash.accountNumber && 
            it.primaryUsername.equals(clash.primaryUsername, ignoreCase = true) && 
            it.attemptingUsername.equals(clash.attemptingUsername, ignoreCase = true) &&
            !it.isResolved
        }
        if (!exists) {
            val updated = current + clash
            saveBankFraudClashes(updated, syncCloud = true)
        }
    }

    fun resolveBankFraudClash(recordId: String) {
        val updated = _bankFraudClashes.value.map {
            if (it.id == recordId) it.copy(isResolved = true) else it
        }
        saveBankFraudClashes(updated, syncCloud = true)
        viewModelScope.launch {
            _actionResult.emit(Result.success("Bank clash incident marked as resolved."))
        }
    }

    private val _appUpdateInfo = MutableStateFlow<com.example.data.AppUpdateInfo?>(null)
    val appUpdateInfo: StateFlow<com.example.data.AppUpdateInfo?> = _appUpdateInfo.asStateFlow()

    fun checkForAppUpdate() {
        val url = getSupabaseUrl()
        val key = getSupabaseKey()
        if (url.isBlank() || key.isBlank()) return
        viewModelScope.launch {
            try {
                val res = supabaseClient.downloadSharedString(url, key, "global_app_update_info")
                val jsonValue = res.getOrNull()
                if (!jsonValue.isNullOrBlank()) {
                    val updateInfo = try {
                        moshi.adapter(com.example.data.AppUpdateInfo::class.java).fromJson(jsonValue)
                    } catch (e: Exception) {
                        null
                    }
                    if (updateInfo != null) {
                        val localVersion = com.example.BuildConfig.VERSION_NAME
                        if (isNewerVersion(updateInfo.version, localVersion)) {
                            _appUpdateInfo.value = updateInfo
                        } else {
                            _appUpdateInfo.value = null
                        }
                    } else {
                        _appUpdateInfo.value = null
                    }
                } else {
                    _appUpdateInfo.value = null
                }
            } catch (e: Exception) {
                android.util.Log.w("ZeloxUpdate", "Skipped app update check while offline/unavailable: ${e.message}")
            }
        }
    }

    private fun isNewerVersion(cloudVer: String, localVer: String): Boolean {
        return try {
            val cloudParts = cloudVer.split(".").mapNotNull { it.toIntOrNull() }
            val localParts = localVer.split(".").mapNotNull { it.toIntOrNull() }
            for (i in 0 until minOf(cloudParts.size, localParts.size)) {
                if (cloudParts[i] > localParts[i]) return true
                if (cloudParts[i] < localParts[i]) return false
            }
            cloudParts.size > localParts.size
        } catch (e: Exception) {
            cloudVer.trim() != localVer.trim()
        }
    }

    fun uploadUpdateApk(version: String, fileName: String, fileSize: Long, base64Data: String) {
        val url = getSupabaseUrl()
        val key = getSupabaseKey()
        if (url.isBlank() || key.isBlank()) {
            viewModelScope.launch {
                _actionResult.emit(Result.failure(Exception("Supabase credentials are not configured!")))
            }
            return
        }
        viewModelScope.launch {
            try {
                val updateInfo = com.example.data.AppUpdateInfo(
                    version = version.trim(),
                    fileName = fileName,
                    fileSize = fileSize,
                    base64Data = base64Data,
                    uploadedAt = System.currentTimeMillis()
                )
                val jsonValue = moshi.adapter(com.example.data.AppUpdateInfo::class.java).toJson(updateInfo)
                val res = supabaseClient.saveSharedString(url, key, "global_app_update_info", jsonValue)
                if (res.isSuccess) {
                    _appUpdateInfo.value = updateInfo
                    _actionResult.emit(Result.success("Update APK v$version successfully uploaded and deployed!"))
                } else {
                    _actionResult.emit(Result.failure(res.exceptionOrNull() ?: Exception("Failed to upload update.")))
                }
            } catch (e: Exception) {
                _actionResult.emit(Result.failure(e))
            }
        }
    }

    fun deleteAppUpdate() {
        val url = getSupabaseUrl()
        val key = getSupabaseKey()
        if (url.isBlank() || key.isBlank()) return
        viewModelScope.launch {
            try {
                val res = supabaseClient.saveSharedString(url, key, "global_app_update_info", "")
                if (res.isSuccess) {
                    _appUpdateInfo.value = null
                    _actionResult.emit(Result.success("Pre-uploaded update APK deleted successfully!"))
                } else {
                    _actionResult.emit(Result.failure(res.exceptionOrNull() ?: Exception("Failed to delete update.")))
                }
            } catch (e: Exception) {
                _actionResult.emit(Result.failure(e))
            }
        }
    }

    private val _pendingDepositShortcutAmount = MutableStateFlow<Double?>(null)
    val pendingDepositShortcutAmount: StateFlow<Double?> = _pendingDepositShortcutAmount.asStateFlow()

    fun requestDepositShortcut(suggestedDollarAmount: Double) {
        _pendingDepositShortcutAmount.value = suggestedDollarAmount.coerceAtLeast(0.0)
    }

    fun consumeDepositShortcut(): Double? {
        val current = _pendingDepositShortcutAmount.value
        _pendingDepositShortcutAmount.value = null
        return current
    }

    private val _pendingOpenAlertsInbox = MutableStateFlow(false)
    val pendingOpenAlertsInbox: StateFlow<Boolean> = _pendingOpenAlertsInbox.asStateFlow()

    fun requestOpenAlertsInbox() {
        _pendingOpenAlertsInbox.value = true
    }

    fun consumeOpenAlertsInbox() {
        _pendingOpenAlertsInbox.value = false
    }

    private val _pendingDeepLinkReferralCode = MutableStateFlow<String?>(
        com.example.data.ReferralLinkHelper.sanitizeReferralCode(
            sharedPrefs.getString("pending_deep_link_referral_code", null)
        )
    )
    val pendingDeepLinkReferralCode: StateFlow<String?> = _pendingDeepLinkReferralCode.asStateFlow()

    data class ReferralNavEvent(val eventId: Long, val code: String)

    private val _pendingReferralNavEvent = MutableStateFlow<ReferralNavEvent?>(null)
    val pendingReferralNavEvent: StateFlow<ReferralNavEvent?> = _pendingReferralNavEvent.asStateFlow()

    fun captureIncomingReferralLink(rawCodeOrUri: String?, navigateNow: Boolean = true): String? {
        val clean = com.example.data.ReferralLinkHelper.extractReferralCode(rawCodeOrUri)
            ?: com.example.data.ReferralLinkHelper.sanitizeReferralCode(rawCodeOrUri)
            ?: return null
        _pendingDeepLinkReferralCode.value = clean
        sharedPrefs.edit().putString("pending_deep_link_referral_code", clean).apply()
        if (navigateNow) {
            _pendingReferralNavEvent.value = ReferralNavEvent(System.nanoTime(), clean)
        }
        return clean
    }

    fun consumeReferralNavEvent() {
        _pendingReferralNavEvent.value = null
    }

    fun consumePendingDeepLinkReferralCode(): String? {
        val current = _pendingDeepLinkReferralCode.value
        _pendingDeepLinkReferralCode.value = null
        sharedPrefs.edit().remove("pending_deep_link_referral_code").apply()
        return current
    }

    // ==========================================
    // App Diagnostics & Admin Error Logs
    // ==========================================

    val appErrorLogs: StateFlow<List<com.example.diagnostics.AppErrorLog>> =
        com.example.diagnostics.AppErrorLogger.logs

    fun reportCaughtError(
        throwable: Throwable?,
        rawMessage: String? = null,
        category: com.example.diagnostics.ErrorCategory = com.example.diagnostics.ErrorCategory.UI_ACTION,
        screenOrSource: String = "App"
    ): String {
        return com.example.diagnostics.AppErrorLogger.sanitizeAndLogIfTechnical(
            context = getApplication(),
            throwable = throwable,
            rawMessage = rawMessage,
            category = category,
            screenOrSource = screenOrSource,
            username = _currentUsername.value
        )
    }

    fun syncAdminErrorLogsFromCloud(
        showTimeoutFeedback: Boolean = false,
        onComplete: () -> Unit = {}
    ) {
        if (showTimeoutFeedback && !firebaseManager.isNetworkConnected()) {
            viewModelScope.launch {
                _actionResult.emit(Result.failure(Exception(NetworkTimeoutConfig.OFFLINE_MESSAGE)))
                onComplete()
            }
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                withTimeout(NetworkTimeoutConfig.DEFAULT_TIMEOUT_MS) {
                    // First push any local unsynced logs
                    val unsynced = com.example.diagnostics.AppErrorLogger.getUnsyncedLogs()
                    val syncedIds = mutableListOf<String>()
                    for (entry in unsynced.take(25)) {
                        if (firebaseManager.saveAppErrorLog(entry).isSuccess) {
                            syncedIds += entry.errorId
                        }
                    }
                    if (syncedIds.isNotEmpty()) {
                        com.example.diagnostics.AppErrorLogger.markSynced(syncedIds)
                    }

                    // Then pull remote logs from all users
                    firebaseManager.downloadAppErrorLogs().getOrNull()?.let { remoteLogs ->
                        com.example.diagnostics.AppErrorLogger.mergeRemoteLogs(remoteLogs)
                    }
                }
            } catch (_: TimeoutCancellationException) {
                if (showTimeoutFeedback) {
                    _actionResult.emit(Result.failure(Exception(NetworkTimeoutConfig.TIMEOUT_MESSAGE)))
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                android.util.Log.w("ErrorLogSync", "Skipped syncing cloud error logs: ${e.message}")
            } finally {
                withContext(Dispatchers.Main + NonCancellable) { onComplete() }
            }
        }
    }

    fun toggleAppErrorResolved(errorId: String, resolved: Boolean) {
        viewModelScope.launch {
            val updated = com.example.diagnostics.AppErrorLogger.markResolved(errorId, resolved)
            if (updated != null) {
                launch(Dispatchers.IO) {
                    firebaseManager.saveAppErrorLog(updated)
                }
                _actionResult.emit(
                    Result.success(
                        if (resolved) "Error $errorId marked as resolved."
                        else "Error $errorId reopened."
                    )
                )
            }
        }
    }

    fun deleteAppErrorLog(errorId: String) {
        viewModelScope.launch {
            com.example.diagnostics.AppErrorLogger.deleteLog(errorId)
            launch(Dispatchers.IO) {
                firebaseManager.deleteAppErrorLog(errorId)
            }
            _actionResult.emit(Result.success("Error log $errorId removed."))
        }
    }

    fun clearResolvedAppErrorLogs() {
        viewModelScope.launch {
            val resolvedIds = appErrorLogs.value.filter { it.isResolved }.map { it.errorId }
            com.example.diagnostics.AppErrorLogger.clearResolvedLogs()
            launch(Dispatchers.IO) {
                for (id in resolvedIds) {
                    firebaseManager.deleteAppErrorLog(id)
                }
            }
            _actionResult.emit(Result.success("Cleared ${resolvedIds.size} resolved error log(s)."))
        }
    }

    // --- Dashboard Withdrawal Alerts Feed & Admin Historical Records ---

    private suspend fun downloadSharedSettingValue(settingKey: String): String? {
        try {
            val fbVal = firebaseManager.downloadAdminSetting(settingKey).getOrNull()
            if (!fbVal.isNullOrBlank()) return fbVal
        } catch (_: Exception) {
        }
        val url = getSupabaseUrl()
        val key = getSupabaseKey()
        if (url.isNotBlank() && key.isNotBlank()) {
            try {
                val supaVal = supabaseClient.downloadSharedString(url, key, settingKey).getOrNull()
                if (!supaVal.isNullOrBlank()) return supaVal
            } catch (_: Exception) {
            }
        }
        return null
    }

    private suspend fun saveSharedSettingValue(settingKey: String, jsonValue: String) {
        try {
            firebaseManager.saveAdminSetting(settingKey, jsonValue)
        } catch (e: Exception) {
            android.util.Log.w("WithdrawalFeedSync", "Firebase save note for $settingKey: ${e.message}")
        }
        val url = getSupabaseUrl()
        val key = getSupabaseKey()
        if (url.isNotBlank() && key.isNotBlank()) {
            try {
                supabaseClient.saveSharedString(url, key, settingKey, jsonValue)
            } catch (e: Exception) {
                android.util.Log.w("WithdrawalFeedSync", "Supabase save note for $settingKey: ${e.message}")
            }
        }
    }

    suspend fun syncWithdrawalFeedFromCloudSuspend() {
        val raw = downloadSharedSettingValue(WithdrawalAlertCodec.SETTING_GLOBAL_FEED) ?: return
        val remoteFeed = WithdrawalAlertCodec.decodeFeed(raw)
        if (remoteFeed.isNotEmpty() || raw.trim() == "[]") {
            sharedPrefs.edit()
                .putString(WithdrawalAlertCodec.SETTING_GLOBAL_FEED, WithdrawalAlertCodec.encodeFeed(remoteFeed))
                .apply()
            _cloudWithdrawalFeed.value = remoteFeed
        }
    }

    suspend fun syncHistoricalWithdrawalsFromCloudSuspend() {
        val raw = downloadSharedSettingValue(WithdrawalAlertCodec.SETTING_HISTORICAL_WITHDRAWALS) ?: return
        val remoteHistorical = WithdrawalAlertCodec.decodeHistoricalEntries(raw)
        if (remoteHistorical.isNotEmpty() || raw.trim() == "[]") {
            sharedPrefs.edit()
                .putString(
                    WithdrawalAlertCodec.SETTING_HISTORICAL_WITHDRAWALS,
                    WithdrawalAlertCodec.encodeHistoricalEntries(remoteHistorical)
                )
                .apply()
            _historicalWithdrawals.value = remoteHistorical
        }
    }

    private suspend fun rebuildAndPublishWithdrawalFeedSuspend() {
        val remoteFeedRaw = downloadSharedSettingValue(WithdrawalAlertCodec.SETTING_GLOBAL_FEED)
        val remoteFeed = WithdrawalAlertCodec.decodeFeed(remoteFeedRaw).ifEmpty { _cloudWithdrawalFeed.value }
        val dbTxs = repository.getAllTransactionsOneShot()
        val merged = WithdrawalAlertCodec.mergeAdminFeed(
            existingRemoteFeed = remoteFeed,
            liveApprovedFromDb = dbTxs,
            historicalEntries = _historicalWithdrawals.value
        )
        val encodedFeed = WithdrawalAlertCodec.encodeFeed(merged)
        sharedPrefs.edit().putString(WithdrawalAlertCodec.SETTING_GLOBAL_FEED, encodedFeed).apply()
        _cloudWithdrawalFeed.value = merged
        saveSharedSettingValue(WithdrawalAlertCodec.SETTING_GLOBAL_FEED, encodedFeed)
    }

    private suspend fun appendLiveWithdrawalAlertAndPublishSuspend(username: String) {
        val userApproved = repository.getTransactionsForUserOneShot(username)
            .filter { it.type.equals("WITHDRAWAL", ignoreCase = true) && it.status.equals("APPROVED", ignoreCase = true) }
        if (userApproved.isEmpty()) return
        val remoteFeedRaw = downloadSharedSettingValue(WithdrawalAlertCodec.SETTING_GLOBAL_FEED)
        val remoteFeed = WithdrawalAlertCodec.decodeFeed(remoteFeedRaw).ifEmpty { _cloudWithdrawalFeed.value }
        val merged = WithdrawalAlertCodec.mergeUserDashboardFeed(remoteFeed, userApproved)
        val encodedFeed = WithdrawalAlertCodec.encodeFeed(merged)
        sharedPrefs.edit().putString(WithdrawalAlertCodec.SETTING_GLOBAL_FEED, encodedFeed).apply()
        _cloudWithdrawalFeed.value = merged
        saveSharedSettingValue(WithdrawalAlertCodec.SETTING_GLOBAL_FEED, encodedFeed)
    }

    fun setDashboardWithdrawalTickerEnabled(enabled: Boolean) {
        sharedPrefs.edit().putBoolean(WithdrawalAlertCodec.PREF_SHOW_WITHDRAWAL_TICKER, enabled).apply()
        _showDashboardWithdrawalTicker.value = enabled
        syncGlobalSettingsToCloud()
        viewModelScope.launch {
            _actionResult.emit(
                Result.success(
                    if (enabled) "Dashboard withdrawal scroll alert enabled for users."
                    else "Dashboard withdrawal scroll alert hidden from users."
                )
            )
        }
    }

    fun addHistoricalWithdrawalRows(
        rows: List<Pair<String, Double>>,
        onSuccess: (Int) -> Unit = {}
    ) {
        val validRows = rows.mapNotNull { (rawUser, amt) ->
            val cleanUser = rawUser.trim().removePrefix("@").trim()
            if (cleanUser.isNotBlank() && amt > 0.0) cleanUser to amt else null
        }
        if (validRows.isEmpty()) {
            viewModelScope.launch {
                _actionResult.emit(Result.failure(Exception("Enter at least one valid username and positive dollar amount.")))
            }
            return
        }

        val baseTime = System.currentTimeMillis()
        val newEntries = validRows.mapIndexed { idx, (cleanUser, amt) ->
            HistoricalWithdrawalEntry(
                username = cleanUser,
                maskedUsername = WithdrawalAlertCodec.maskUsername(cleanUser),
                amount = amt,
                createdAt = baseTime - idx
            )
        }

        val updatedHistorical = newEntries + _historicalWithdrawals.value
        val encodedHistorical = WithdrawalAlertCodec.encodeHistoricalEntries(updatedHistorical)
        sharedPrefs.edit()
            .putString(WithdrawalAlertCodec.SETTING_HISTORICAL_WITHDRAWALS, encodedHistorical)
            .apply()
        _historicalWithdrawals.value = updatedHistorical

        viewModelScope.launch(Dispatchers.IO) {
            saveSharedSettingValue(WithdrawalAlertCodec.SETTING_HISTORICAL_WITHDRAWALS, encodedHistorical)
            rebuildAndPublishWithdrawalFeedSuspend()
            withContext(Dispatchers.Main) {
                onSuccess(newEntries.size)
            }
            _actionResult.emit(
                Result.success("Added ${newEntries.size} historical withdrawal record(s) to the dashboard scroll!")
            )
        }
    }

    fun updateHistoricalWithdrawalEntry(
        id: String,
        username: String,
        amount: Double,
        onSuccess: () -> Unit = {}
    ) {
        val cleanUser = username.trim().removePrefix("@").trim()
        if (cleanUser.isBlank() || amount <= 0.0) {
            viewModelScope.launch {
                _actionResult.emit(Result.failure(Exception("Provide a valid username and withdrawal amount.")))
            }
            return
        }
        val updatedHistorical = _historicalWithdrawals.value.map { entry ->
            if (entry.id == id) {
                entry.copy(
                    username = cleanUser,
                    maskedUsername = WithdrawalAlertCodec.maskUsername(cleanUser),
                    amount = amount
                )
            } else entry
        }
        val encodedHistorical = WithdrawalAlertCodec.encodeHistoricalEntries(updatedHistorical)
        sharedPrefs.edit()
            .putString(WithdrawalAlertCodec.SETTING_HISTORICAL_WITHDRAWALS, encodedHistorical)
            .apply()
        _historicalWithdrawals.value = updatedHistorical

        viewModelScope.launch(Dispatchers.IO) {
            saveSharedSettingValue(WithdrawalAlertCodec.SETTING_HISTORICAL_WITHDRAWALS, encodedHistorical)
            rebuildAndPublishWithdrawalFeedSuspend()
            withContext(Dispatchers.Main) { onSuccess() }
            _actionResult.emit(Result.success("Historical withdrawal entry updated."))
        }
    }

    fun deleteHistoricalWithdrawalEntry(id: String) {
        val updatedHistorical = _historicalWithdrawals.value.filterNot { it.id == id }
        val encodedHistorical = WithdrawalAlertCodec.encodeHistoricalEntries(updatedHistorical)
        sharedPrefs.edit()
            .putString(WithdrawalAlertCodec.SETTING_HISTORICAL_WITHDRAWALS, encodedHistorical)
            .apply()
        _historicalWithdrawals.value = updatedHistorical

        viewModelScope.launch(Dispatchers.IO) {
            saveSharedSettingValue(WithdrawalAlertCodec.SETTING_HISTORICAL_WITHDRAWALS, encodedHistorical)
            rebuildAndPublishWithdrawalFeedSuspend()
            _actionResult.emit(Result.success("Removed historical withdrawal entry from feed."))
        }
    }

    fun clearAllHistoricalWithdrawals() {
        val encodedHistorical = "[]"
        sharedPrefs.edit()
            .putString(WithdrawalAlertCodec.SETTING_HISTORICAL_WITHDRAWALS, encodedHistorical)
            .apply()
        _historicalWithdrawals.value = emptyList()

        viewModelScope.launch(Dispatchers.IO) {
            saveSharedSettingValue(WithdrawalAlertCodec.SETTING_HISTORICAL_WITHDRAWALS, encodedHistorical)
            rebuildAndPublishWithdrawalFeedSuspend()
            _actionResult.emit(Result.success("Cleared all past historical withdrawal records."))
        }
    }

    fun syncAdminWithdrawalFeedNow(onComplete: () -> Unit = {}) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                syncHistoricalWithdrawalsFromCloudSuspend()
                rebuildAndPublishWithdrawalFeedSuspend()
                _actionResult.emit(Result.success("Live & historical withdrawal alert feed synchronized!"))
            } catch (e: Exception) {
                _actionResult.emit(Result.failure(e))
            } finally {
                withContext(Dispatchers.Main) { onComplete() }
            }
        }
    }
}
