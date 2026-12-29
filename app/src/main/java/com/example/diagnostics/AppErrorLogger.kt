package com.example.diagnostics

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import com.example.BuildConfig
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.PrintWriter
import java.io.StringWriter
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Locale
import java.util.UUID

enum class ErrorCategory(val code: String, val displayLabel: String) {
    STARTUP("STARTUP", "App Startup"),
    CRASH("CRASH", "App Crash"),
    NETWORK_SYNC("NETWORK_SYNC", "Network / Sync"),
    UI_ACTION("UI_ACTION", "User Action"),
    DATABASE("DATABASE", "Database");

    companion object {
        fun fromCode(raw: String?): ErrorCategory {
            val clean = raw?.trim()?.uppercase(Locale.US).orEmpty()
            return entries.firstOrNull { it.code == clean } ?: UI_ACTION
        }
    }
}

data class AppErrorLog(
    val errorId: String,
    val category: String,
    val screenOrSource: String,
    val username: String,
    val userFriendlyMessage: String,
    val technicalTitle: String,
    val rawMessage: String,
    val stackTrace: String,
    val appVersion: String,
    val androidVersion: String,
    val deviceModel: String,
    val isFatal: Boolean = false,
    val isResolved: Boolean = false,
    val syncedToCloud: Boolean = false,
    val timestamp: Long = System.currentTimeMillis()
)

object ErrorSanitizer {
    private val technicalMarkers = listOf(
        "\tat ",
        "at com.",
        "at java.",
        "at javax.",
        "at android.",
        "at androidx.",
        "at kotlin.",
        "at kotlinx.",
        ".kt:",
        ".java:",
        "com.google.",
        "com.squareup.",
        "retrofit2.",
        "okhttp3.",
        "java.lang.",
        "java.io.",
        "java.net.",
        "android.database.",
        "androidx.room.",
        "exception:",
        "throwable",
        "nullpointerexception",
        "illegalstateexception",
        "illegalargumentexception",
        "classcastexception",
        "indexoutofboundsexception",
        "sqliteexception",
        "sqlite",
        "firebasefirestoreexception",
        "jsondataexception",
        "jsonencodingexception",
        "unknownhostexception",
        "sockettimeoutexception",
        "connectexception",
        "sslexception",
        "certificate",
        "unable to resolve host",
        "failed to connect to",
        "client is offline",
        "failed to get document because the client is offline",
        "permission_denied",
        "failed_precondition",
        "deadline_exceeded",
        "end of input at line",
        "select ",
        "insert into",
        "create table",
        "http 40",
        "http 50"
    )

    fun isTechnicalLeak(raw: String?): Boolean {
        val text = raw?.trim().orEmpty()
        if (text.isBlank()) return false
        val lower = text.lowercase(Locale.US)
        if (text.startsWith("{") || text.startsWith("[")) return true
        if (text.contains('\n') && (lower.contains("\tat ") || lower.contains("exception") || lower.contains(".kt:"))) {
            return true
        }
        if (technicalMarkers.any { lower.contains(it) }) {
            return true
        }
        if (text.length > 260 && (text.contains("::") || text.contains("():"))) {
            return true
        }
        return false
    }

    fun isNetworkIssue(throwable: Throwable?, rawMessage: String?): Boolean {
        var cur = throwable
        var depth = 0
        while (cur != null && depth < 8) {
            if (cur is UnknownHostException || cur is SocketTimeoutException || cur is ConnectException) {
                return true
            }
            val msg = cur.message?.lowercase(Locale.US).orEmpty()
            if (msg.contains("unable to resolve host") ||
                msg.contains("failed to connect") ||
                msg.contains("timeout") ||
                msg.contains("timed out") ||
                msg.contains("client is offline") ||
                msg.contains("network is unreachable") ||
                msg.contains("unavailable")
            ) {
                return true
            }
            cur = cur.cause
            depth++
        }
        val rawLower = rawMessage?.lowercase(Locale.US).orEmpty()
        return rawLower.contains("unable to resolve host") ||
            rawLower.contains("failed to connect") ||
            rawLower.contains("timeout") ||
            rawLower.contains("client is offline") ||
            rawLower.contains("network is unreachable")
    }

    fun sanitize(
        throwable: Throwable? = null,
        rawMessage: String? = null,
        contextHint: String = "action",
        refCode: String? = null
    ): String {
        val candidate = rawMessage?.takeIf { it.isNotBlank() } ?: throwable?.message
        if (throwable == null && !candidate.isNullOrBlank() && !isTechnicalLeak(candidate)) {
            return candidate.trim()
        }
        if (throwable != null && !candidate.isNullOrBlank() && isDirectSafeValidationException(throwable, candidate)) {
            return candidate.trim()
        }

        val refSuffix = refCode?.takeIf { it.isNotBlank() }?.let { " (Ref: $it)" } ?: ""
        if (isNetworkIssue(throwable, candidate)) {
            return "Connection issue detected. Please check your internet and try again.$refSuffix"
        }

        val hint = contextHint.lowercase(Locale.US)
        return when {
            hint.contains("startup") || hint.contains("init") ->
                "We hit a snag while opening Zelox. Please tap Retry or restart the app.$refSuffix"
            hint.contains("auth") || hint.contains("login") || hint.contains("signup") ->
                "We couldn't complete sign-in right now. Please verify your details and try again.$refSuffix"
            hint.contains("deposit") || hint.contains("withdraw") || hint.contains("payment") || hint.contains("gateway") ->
                "We couldn't complete that transaction request right now. Your balance is safe—please try again shortly.$refSuffix"
            hint.contains("install") || hint.contains("update") ->
                "Unable to open the app update installer right now. Please try again.$refSuffix"
            else ->
                "Something went wrong while completing your request. Please try again shortly.$refSuffix"
        }
    }

    private fun isDirectSafeValidationException(throwable: Throwable, message: String): Boolean {
        val simpleName = throwable::class.java.simpleName
        val isPlainWrapper = simpleName == "Exception" || simpleName == "RuntimeException"
        return isPlainWrapper && !isTechnicalLeak(message)
    }

    fun stackTraceString(throwable: Throwable?): String {
        if (throwable == null) return ""
        return try {
            val sw = StringWriter()
            throwable.printStackTrace(PrintWriter(sw))
            sw.toString().take(8000)
        } catch (_: Throwable) {
            throwable.toString()
        }
    }
}

object AppErrorLogger {
    private const val PREFS_NAME = "zelox_error_logs_store"
    private const val KEY_LOGS_JSON = "error_logs_json_v1"
    private const val MAX_STORED_LOGS = 150

    private val moshi: Moshi = Moshi.Builder()
        .add(KotlinJsonAdapterFactory())
        .build()
    private val listType = Types.newParameterizedType(List::class.java, AppErrorLog::class.java)
    private val listAdapter = moshi.adapter<List<AppErrorLog>>(listType)

    private val _logs = MutableStateFlow<List<AppErrorLog>>(emptyList())
    val logs: StateFlow<List<AppErrorLog>> = _logs.asStateFlow()

    @Volatile
    private var appPrefs: SharedPreferences? = null

    @Volatile
    private var activeUsernameProvider: () -> String = { "guest" }

    @Volatile
    private var crashHandlerInstalled = false

    private val lock = Any()

    fun init(
        context: Context,
        usernameProvider: (() -> String)? = null
    ) {
        val appCtx = context.applicationContext ?: context
        if (usernameProvider != null) {
            activeUsernameProvider = usernameProvider
        }
        synchronized(lock) {
            if (appPrefs == null) {
                appPrefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                _logs.value = readFromPrefsLocked()
            }
            if (!crashHandlerInstalled) {
                val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
                Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                    try {
                        recordThrowable(
                            context = appCtx,
                            throwable = throwable,
                            category = ErrorCategory.CRASH,
                            screenOrSource = "Uncaught:${thread.name}",
                            username = runCatching { activeUsernameProvider() }.getOrDefault("guest"),
                            isFatal = true,
                            synchronousCommit = true
                        )
                    } catch (_: Throwable) {
                        // Never mask original crash inside crash handler
                    } finally {
                        previousHandler?.uncaughtException(thread, throwable)
                    }
                }
                crashHandlerInstalled = true
            }
        }
    }

    fun setUsernameProvider(provider: () -> String) {
        activeUsernameProvider = provider
    }

    fun generateErrorRefCode(): String {
        val token = UUID.randomUUID().toString().replace("-", "").take(6).uppercase(Locale.US)
        return "ERR-$token"
    }

    fun recordThrowable(
        context: Context? = null,
        throwable: Throwable,
        category: ErrorCategory = ErrorCategory.UI_ACTION,
        screenOrSource: String = "App",
        username: String? = null,
        contextHint: String = screenOrSource,
        isFatal: Boolean = false,
        synchronousCommit: Boolean = false
    ): AppErrorLog {
        context?.let { ensurePrefs(it) }
        val errorId = generateErrorRefCode()
        val rawMsg = throwable.message?.trim().orEmpty().ifBlank { throwable::class.java.simpleName }
        val friendly = ErrorSanitizer.sanitize(
            throwable = throwable,
            rawMessage = rawMsg,
            contextHint = contextHint,
            refCode = errorId
        )
        val entry = AppErrorLog(
            errorId = errorId,
            category = category.code,
            screenOrSource = screenOrSource.trim().ifBlank { "App" },
            username = resolveUser(username),
            userFriendlyMessage = friendly,
            technicalTitle = "${throwable::class.java.simpleName}: ${rawMsg.take(140)}",
            rawMessage = rawMsg.take(2000),
            stackTrace = ErrorSanitizer.stackTraceString(throwable),
            appVersion = resolveAppVersion(),
            androidVersion = "Android ${Build.VERSION.RELEASE ?: "?"} (SDK ${Build.VERSION.SDK_INT})",
            deviceModel = "${Build.MANUFACTURER ?: ""} ${Build.MODEL ?: ""}".trim().ifBlank { "Android Device" },
            isFatal = isFatal,
            isResolved = false,
            syncedToCloud = false,
            timestamp = System.currentTimeMillis()
        )
        appendEntry(entry, synchronousCommit = synchronousCommit)
        return entry
    }

    fun recordRawMessage(
        context: Context? = null,
        rawMessage: String,
        category: ErrorCategory = ErrorCategory.UI_ACTION,
        screenOrSource: String = "App",
        username: String? = null,
        contextHint: String = screenOrSource
    ): AppErrorLog {
        context?.let { ensurePrefs(it) }
        val errorId = generateErrorRefCode()
        val cleanRaw = rawMessage.trim().ifBlank { "Unexpected error" }
        val friendly = ErrorSanitizer.sanitize(
            throwable = null,
            rawMessage = cleanRaw,
            contextHint = contextHint,
            refCode = errorId
        )
        val entry = AppErrorLog(
            errorId = errorId,
            category = category.code,
            screenOrSource = screenOrSource.trim().ifBlank { "App" },
            username = resolveUser(username),
            userFriendlyMessage = friendly,
            technicalTitle = cleanRaw.lines().firstOrNull()?.take(140) ?: "Error",
            rawMessage = cleanRaw.take(2000),
            stackTrace = "",
            appVersion = resolveAppVersion(),
            androidVersion = "Android ${Build.VERSION.RELEASE ?: "?"} (SDK ${Build.VERSION.SDK_INT})",
            deviceModel = "${Build.MANUFACTURER ?: ""} ${Build.MODEL ?: ""}".trim().ifBlank { "Android Device" },
            isFatal = false,
            isResolved = false,
            syncedToCloud = false,
            timestamp = System.currentTimeMillis()
        )
        appendEntry(entry, synchronousCommit = false)
        return entry
    }

    /**
     * Sanitizes an error for user display. If the failure represents an unexpected technical/system
     * error (or any non-plain exception), automatically records full diagnostics in [AppErrorLogger].
     */
    fun sanitizeAndLogIfTechnical(
        context: Context? = null,
        throwable: Throwable? = null,
        rawMessage: String? = null,
        category: ErrorCategory = ErrorCategory.UI_ACTION,
        screenOrSource: String = "Action",
        username: String? = null
    ): String {
        val candidate = rawMessage?.takeIf { it.isNotBlank() } ?: throwable?.message
        val isPlainExpected = throwable == null ||
            ((throwable::class.java.simpleName == "Exception" || throwable::class.java.simpleName == "RuntimeException") &&
                !ErrorSanitizer.isTechnicalLeak(candidate))

        if (isPlainExpected && !candidate.isNullOrBlank() && !ErrorSanitizer.isTechnicalLeak(candidate)) {
            return candidate.trim()
        }

        val entry = if (throwable != null) {
            recordThrowable(
                context = context,
                throwable = throwable,
                category = category,
                screenOrSource = screenOrSource,
                username = username,
                contextHint = screenOrSource
            )
        } else {
            recordRawMessage(
                context = context,
                rawMessage = candidate ?: "Unknown failure",
                category = category,
                screenOrSource = screenOrSource,
                username = username,
                contextHint = screenOrSource
            )
        }
        return entry.userFriendlyMessage
    }

    fun getUnsyncedLogs(): List<AppErrorLog> {
        return _logs.value.filter { !it.syncedToCloud }
    }

    fun markSynced(errorIds: Collection<String>) {
        if (errorIds.isEmpty()) return
        val idSet = errorIds.toSet()
        synchronized(lock) {
            val updated = _logs.value.map { log ->
                if (log.errorId in idSet && !log.syncedToCloud) log.copy(syncedToCloud = true) else log
            }
            persistLocked(updated, synchronousCommit = false)
        }
    }

    fun markResolved(errorId: String, resolved: Boolean = true): AppErrorLog? {
        synchronized(lock) {
            var updatedTarget: AppErrorLog? = null
            val updated = _logs.value.map { log ->
                if (log.errorId == errorId) {
                    log.copy(isResolved = resolved).also { updatedTarget = it }
                } else {
                    log
                }
            }
            if (updatedTarget != null) {
                persistLocked(updated, synchronousCommit = false)
            }
            return updatedTarget
        }
    }

    fun mergeRemoteLogs(remoteLogs: List<AppErrorLog>) {
        if (remoteLogs.isEmpty()) return
        synchronized(lock) {
            val map = LinkedHashMap<String, AppErrorLog>()
            for (local in _logs.value) {
                map[local.errorId] = local
            }
            for (remote in remoteLogs) {
                val cleanRemote = remote.copy(syncedToCloud = true)
                val existing = map[cleanRemote.errorId]
                if (existing == null) {
                    map[cleanRemote.errorId] = cleanRemote
                } else {
                    map[cleanRemote.errorId] = existing.copy(
                        isResolved = existing.isResolved || cleanRemote.isResolved,
                        syncedToCloud = true
                    )
                }
            }
            val merged = map.values
                .sortedByDescending { it.timestamp }
                .take(MAX_STORED_LOGS)
            persistLocked(merged, synchronousCommit = false)
        }
    }

    fun deleteLog(errorId: String) {
        synchronized(lock) {
            val updated = _logs.value.filterNot { it.errorId == errorId }
            persistLocked(updated, synchronousCommit = false)
        }
    }

    fun clearResolvedLogs() {
        synchronized(lock) {
            val updated = _logs.value.filterNot { it.isResolved }
            persistLocked(updated, synchronousCommit = false)
        }
    }

    fun clearAllLogs() {
        synchronized(lock) {
            persistLocked(emptyList(), synchronousCommit = false)
        }
    }

    fun formatDiagnosticSummary(log: AppErrorLog): String {
        return buildString {
            appendLine("=== ZELOX DIAGNOSTIC REPORT ===")
            appendLine("Ref ID: ${log.errorId}")
            appendLine("Category: ${log.category} | Fatal: ${log.isFatal} | Resolved: ${log.isResolved}")
            appendLine("Source: ${log.screenOrSource} | User: @${log.username}")
            appendLine("Version: v${log.appVersion} | ${log.androidVersion} | ${log.deviceModel}")
            appendLine("Timestamp: ${log.timestamp}")
            appendLine("Technical Title: ${log.technicalTitle}")
            appendLine("User Message Shown: ${log.userFriendlyMessage}")
            if (log.rawMessage.isNotBlank()) {
                appendLine("Raw Message: ${log.rawMessage}")
            }
            if (log.stackTrace.isNotBlank()) {
                appendLine("--- Stack Trace ---")
                appendLine(log.stackTrace.take(3500))
            }
        }.trim()
    }

    private fun ensurePrefs(context: Context) {
        if (appPrefs == null) {
            synchronized(lock) {
                if (appPrefs == null) {
                    val appCtx = context.applicationContext ?: context
                    appPrefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    _logs.value = readFromPrefsLocked()
                }
            }
        }
    }

    private fun appendEntry(entry: AppErrorLog, synchronousCommit: Boolean) {
        synchronized(lock) {
            val current = _logs.value.toMutableList()
            current.add(0, entry)
            val trimmed = current.take(MAX_STORED_LOGS)
            persistLocked(trimmed, synchronousCommit = synchronousCommit)
        }
    }

    private fun persistLocked(entries: List<AppErrorLog>, synchronousCommit: Boolean) {
        _logs.value = entries
        val prefs = appPrefs ?: return
        val json = try {
            listAdapter.toJson(entries)
        } catch (_: Throwable) {
            "[]"
        }
        val editor = prefs.edit().putString(KEY_LOGS_JSON, json)
        if (synchronousCommit) {
            editor.commit()
        } else {
            editor.apply()
        }
    }

    private fun readFromPrefsLocked(): List<AppErrorLog> {
        val json = appPrefs?.getString(KEY_LOGS_JSON, null) ?: return emptyList()
        return try {
            (listAdapter.fromJson(json) ?: emptyList()).sortedByDescending { it.timestamp }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun resolveUser(explicitUsername: String?): String {
        val cleanExplicit = explicitUsername?.trim()?.removePrefix("@")?.takeIf { it.isNotBlank() }
        if (cleanExplicit != null) return cleanExplicit.lowercase(Locale.US)
        val resolved = runCatching { activeUsernameProvider() }.getOrNull()
            ?.trim()
            ?.removePrefix("@")
            ?.takeIf { it.isNotBlank() }
        return resolved?.lowercase(Locale.US) ?: "guest"
    }

    private fun resolveAppVersion(): String {
        return try {
            BuildConfig.VERSION_NAME
        } catch (_: Throwable) {
            "unknown"
        }
    }
}
