package com.example

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.example.diagnostics.AppErrorLog
import com.example.diagnostics.AppErrorLogger
import com.example.diagnostics.ErrorCategory
import com.example.diagnostics.ErrorSanitizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.UnknownHostException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AppErrorLoggerTest {

    private lateinit var context: Application

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        AppErrorLogger.init(context) { "alice" }
        AppErrorLogger.clearAllLogs()
    }

    @Test
    fun sanitizer_hidesTechnicalStackTracesAndPreservesFriendlyBusinessMessages() {
        val stackMsg = "java.lang.IllegalStateException: Failed at com.example.MainActivity.onCreate(MainActivity.kt:95)"
        assertTrue(ErrorSanitizer.isTechnicalLeak(stackMsg))
        assertFalse(ErrorSanitizer.isTechnicalLeak("Insufficient cash balance to complete this purchase."))

        val friendlyFromCrash = ErrorSanitizer.sanitize(
            throwable = IllegalStateException("com.google.firebase.firestore.FirebaseFirestoreException: PERMISSION_DENIED"),
            contextHint = "startup",
            refCode = "ERR-123ABC"
        )
        assertFalse(friendlyFromCrash.contains("firebase", ignoreCase = true))
        assertFalse(friendlyFromCrash.contains("IllegalStateException"))
        assertTrue(friendlyFromCrash.contains("ERR-123ABC"))

        val safeValidation = ErrorSanitizer.sanitize(
            throwable = Exception("Please enter a valid 6-digit code."),
            rawMessage = "Please enter a valid 6-digit code."
        )
        assertEquals("Please enter a valid 6-digit code.", safeValidation)
    }

    @Test
    fun logger_recordsTechnicalFailuresHidesRawDetailsAndSupportsAdminResolution() {
        val networkErr = UnknownHostException("Unable to resolve host \"api.zelox.internal\": No address associated with hostname")
        val shownToUser = AppErrorLogger.sanitizeAndLogIfTechnical(
            context = context,
            throwable = networkErr,
            category = ErrorCategory.NETWORK_SYNC,
            screenOrSource = "DepositFlow",
            username = "bob"
        )

        assertFalse(shownToUser.contains("UnknownHostException"))
        assertFalse(shownToUser.contains("api.zelox.internal"))
        assertTrue(shownToUser.contains("Connection issue", ignoreCase = true))

        val logs = AppErrorLogger.logs.value
        assertEquals(1, logs.size)
        val entry = logs.first()
        assertEquals("bob", entry.username)
        assertEquals(ErrorCategory.NETWORK_SYNC.code, entry.category)
        assertTrue(entry.technicalTitle.contains("UnknownHostException"))
        assertTrue(entry.rawMessage.contains("api.zelox.internal"))
        assertFalse(entry.isResolved)

        val formattedReport = AppErrorLogger.formatDiagnosticSummary(entry)
        assertTrue(formattedReport.contains(entry.errorId))
        assertTrue(formattedReport.contains("@bob"))
        assertTrue(formattedReport.contains("UnknownHostException"))

        // Plain business validation error should NOT clutter admin error logs
        val validationShown = AppErrorLogger.sanitizeAndLogIfTechnical(
            context = context,
            throwable = Exception("Incorrect password."),
            category = ErrorCategory.UI_ACTION,
            screenOrSource = "Login"
        )
        assertEquals("Incorrect password.", validationShown)
        assertEquals(1, AppErrorLogger.logs.value.size)

        // Admin resolve & clear resolved
        AppErrorLogger.markResolved(entry.errorId, resolved = true)
        assertTrue(AppErrorLogger.logs.value.first().isResolved)

        AppErrorLogger.clearResolvedLogs()
        assertTrue(AppErrorLogger.logs.value.isEmpty())
    }

    @Test
    fun logger_mergesRemoteCloudLogsAndPreservesResolvedFlag() {
        val local = AppErrorLogger.recordRawMessage(
            context = context,
            rawMessage = "android.database.sqlite.SQLiteException: no such table",
            category = ErrorCategory.DATABASE,
            screenOrSource = "Portfolio",
            username = "carol"
        )
        val remoteResolved = local.copy(isResolved = true, syncedToCloud = true)
        val remoteOtherUser = AppErrorLog(
            errorId = "ERR-CLOUD1",
            category = ErrorCategory.STARTUP.code,
            screenOrSource = "MainActivity.onCreate",
            username = "dave",
            userFriendlyMessage = "We hit a snag while opening Zelox.",
            technicalTitle = "NullPointerException",
            rawMessage = "Attempt to invoke virtual method",
            stackTrace = "at com.example.MainActivity.onCreate(MainActivity.kt:95)",
            appVersion = "2.0.1",
            androidVersion = "Android 15 (SDK 35)",
            deviceModel = "Pixel",
            isFatal = true,
            isResolved = false,
            syncedToCloud = true,
            timestamp = System.currentTimeMillis() + 5000L
        )

        AppErrorLogger.mergeRemoteLogs(listOf(remoteResolved, remoteOtherUser))
        val merged = AppErrorLogger.logs.value
        assertEquals(2, merged.size)
        assertEquals("ERR-CLOUD1", merged[0].errorId)
        assertTrue(merged.first { it.errorId == local.errorId }.isResolved)
    }
}
