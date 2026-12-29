package com.example.data

import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

data class DepositReceiptRequest(
    val toEmail: String,
    val fullName: String,
    val usdAmount: Double,
    val ngnAmount: Double,
    val exchangeRate: Double,
    val newBalance: Double,
    val reference: String,
    val paymentMethod: String,
    val date: String
)

data class WithdrawalReceiptRequest(
    val toEmail: String,
    val fullName: String,
    val usdAmount: Double,
    val ngnAmount: Double,
    val destination: String,
    val withdrawalId: String,
    val status: String,
    val date: String
)

data class PromoBroadcastResult(
    val sent: Int,
    val skipped: Int,
    val failed: Int,
    val message: String
)

data class EmailActionResult(
    val message: String
)

data class AccountStatementEmailRequest(
    val toEmail: String,
    val fullName: String,
    val format: StatementFormat,
    val fileName: String,
    val attachmentBase64: String,
    val periodLabel: String,
    val stampCode: String,
    val generatedAt: String,
    val totalDepositsUsd: Double,
    val totalWithdrawalsUsd: Double,
    val totalReturnsUsd: Double,
    val totalRewardsUsd: Double,
    val currentBalanceUsd: Double,
    val transactionCount: Int
)

/**
 * Pure Kotlin validation and formatting helpers for Syncron Gmail SMTP email endpoints.
 * Keeps zero secrets on the Android client — every request uses the signed-in user's
 * Firebase Auth ID Token (`Authorization: Bearer <idToken>`).
 */
object SyncronEmailRules {
    fun depositReceiptUrl(baseUrl: String = SyncronBridgeRules.SYNCRON_BASE_URL): String =
        "${baseUrl.trim().trimEnd('/')}/api/v1/emails/deposit-receipt"

    fun withdrawalReceiptUrl(baseUrl: String = SyncronBridgeRules.SYNCRON_BASE_URL): String =
        "${baseUrl.trim().trimEnd('/')}/api/v1/emails/withdrawal-receipt"

    fun promoBroadcastUrl(baseUrl: String = SyncronBridgeRules.SYNCRON_BASE_URL): String =
        "${baseUrl.trim().trimEnd('/')}/api/v1/emails/broadcast"

    fun testEmailUrl(baseUrl: String = SyncronBridgeRules.SYNCRON_BASE_URL): String =
        "${baseUrl.trim().trimEnd('/')}/api/v1/emails/test"

    fun statementEmailUrl(baseUrl: String = SyncronBridgeRules.SYNCRON_BASE_URL): String =
        "${baseUrl.trim().trimEnd('/')}/api/v1/emails/statement"

    fun resolveDepositMethodLabel(depositMethod: String?): String =
        when (depositMethod?.trim()?.uppercase(Locale.US)) {
            "SYNCRON", "SYNCRON_CHECKOUT" -> "Syncron Checkout"
            "LOCAL_DEPOSIT_2", "GATEWAY", "ZLX_PAY" -> "Local Deposits 2 (Automated Gateway)"
            "CRYPTO", "USDT" -> "Crypto Deposit (USDT)"
            else -> "Local Bank Transfer (Manual Review)"
        }

    fun isValidEmail(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isBlank() || trimmed.contains(' ')) return false
        val at = trimmed.indexOf('@')
        if (at <= 0 || at == trimmed.lastIndex) return false
        val domain = trimmed.substring(at + 1)
        return domain.contains('.') && !domain.startsWith('.') && !domain.endsWith('.')
    }

    fun validatePromoInput(
        headline: String,
        message: String,
        ctaLabel: String,
        ctaUrl: String
    ): String? {
        val h = headline.trim()
        val m = message.trim()
        val label = ctaLabel.trim()
        val url = ctaUrl.trim()
        if (h.isBlank()) return "Enter a headline for the promotional email."
        if (h.length > 120) return "Headline must be 120 characters or fewer."
        if (m.isBlank()) return "Enter a message body before sending."
        if (m.length > 4000) return "Message must be 4,000 characters or fewer."
        if (url.isNotEmpty() && !url.startsWith("https://", ignoreCase = true) && !url.startsWith("http://", ignoreCase = true)) {
            return "Button link must start with https:// or http://."
        }
        if (url.isNotEmpty() && label.isEmpty()) {
            return "Add a short button label (for example: Open Zelox) for your link."
        }
        if (label.isNotEmpty() && url.isEmpty()) {
            return "Add a button URL starting with https:// or clear the button label."
        }
        return null
    }

    fun formatWithdrawalDestination(
        bankName: String?,
        accountNumber: String?,
        cryptoAddress: String?,
        method: String?
    ): String {
        val cleanMethod = method?.trim()?.uppercase(Locale.US).orEmpty()
        val cleanCrypto = cryptoAddress?.trim().orEmpty()
        val cleanBank = bankName?.trim().orEmpty()
        val cleanAcc = accountNumber?.trim().orEmpty()
        if (cleanMethod.contains("CRYPTO") || (cleanCrypto.isNotBlank() && cleanAcc.isBlank())) {
            return if (cleanCrypto.length > 14) {
                "USDT (${cleanCrypto.take(6)}...${cleanCrypto.takeLast(4)})"
            } else {
                "USDT ($cleanCrypto)"
            }
        }
        val maskedAcc = if (cleanAcc.length >= 4) "••••${cleanAcc.takeLast(4)}" else cleanAcc
        return when {
            cleanBank.isNotBlank() && maskedAcc.isNotBlank() -> "$cleanBank ($maskedAcc)"
            cleanBank.isNotBlank() -> cleanBank
            maskedAcc.isNotBlank() -> "Bank ($maskedAcc)"
            else -> "Saved Destination"
        }
    }

    fun formatReceiptDate(timestampMs: Long = System.currentTimeMillis()): String {
        val fmt = SimpleDateFormat("MMM dd, yyyy · hh:mm a", Locale.US)
        return fmt.format(Date(timestampMs))
    }

    fun mapEmailApiError(httpCode: Int, errorCode: String?, serverMessage: String?): String {
        val code = errorCode?.trim()?.uppercase(Locale.US).orEmpty()
        val msg = serverMessage?.trim()?.takeIf { it.isNotBlank() }
        // Make raw schema validation messages readable for admins
        if (msg != null && (msg.contains("valid email", ignoreCase = true) || msg.equals("to be a valid email address", ignoreCase = true))) {
            return "Please enter a valid recipient email address (for example: name@gmail.com)."
        }
        return when (code) {
            "UNAUTHORIZED" -> "Your session expired. Please sign in again."
            "FORBIDDEN", "NOT_ADMIN" -> msg ?: "Only an authorized admin can send this email."
            "INVALID_REQUEST" -> msg ?: "Check the email details and try again."
            "RATE_LIMITED" -> "Too many email requests. Please wait a minute and try again."
            "EMAIL_NOT_CONFIGURED", "SMTP_NOT_CONFIGURED" ->
                "Gmail SMTP isn't configured on Vercel yet. Check GMAIL_USER and GMAIL_APP_PASSWORD."
            else -> when (httpCode) {
                401 -> "Your session expired. Please sign in again."
                403 -> msg ?: "Only an authorized admin can send this email."
                404 -> msg ?: "This email route is not on Vercel yet. Update Syncron on Vercel to enable it."
                429 -> "Too many email requests. Please wait a minute and try again."
                500, 502, 503 -> msg ?: "Email server error (HTTP $httpCode). Check Vercel Gmail SMTP logs."
                else -> msg ?: "Email request failed (HTTP $httpCode)."
            }
        }
    }
}

/**
 * Authenticated Android client for Syncron's Gmail SMTP email routes on Vercel.
 * All secrets (`GMAIL_USER`, `GMAIL_APP_PASSWORD`, `EMAIL_UNSUBSCRIBE_SECRET`) live strictly on Vercel.
 */
class SyncronEmailClient {

    private val tag = "ZeloxEmail"

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS) // broadcasts can take longer as Gmail sends sequentially
            .writeTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private fun round2(value: Double): Double {
        if (!value.isFinite() || value < 0.0) return 0.0
        return kotlin.math.round(value * 100.0) / 100.0
    }

    suspend fun sendDepositReceipt(req: DepositReceiptRequest): Result<EmailActionResult> =
        withContext(Dispatchers.IO) {
            val cleanEmail = req.toEmail.trim().lowercase(Locale.US)
            if (!SyncronEmailRules.isValidEmail(cleanEmail)) {
                return@withContext Result.failure(IllegalArgumentException("User does not have a valid email address."))
            }
            if (!req.usdAmount.isFinite() || req.usdAmount <= 0.0) {
                return@withContext Result.failure(IllegalArgumentException("Deposit USD amount must be a positive number."))
            }
            val cleanUsd = round2(req.usdAmount)
            val cleanNgn = round2(req.ngnAmount)
            val cleanRate = round2(req.exchangeRate)
            val cleanBalance = round2(req.newBalance)
            val cleanName = req.fullName.trim().ifBlank { "Zelox Member" }
            val cleanRef = req.reference.trim()
            val cleanMethod = req.paymentMethod.trim().ifBlank { "Local Bank Transfer (Manual Review)" }
            val payload = JSONObject()
                .put("to", cleanEmail)
                .put("toEmail", cleanEmail)
                .put("email", cleanEmail)
                .put("fullName", cleanName)
                .put("name", cleanName)
                .put("amountUsd", cleanUsd)
                .put("usdAmount", cleanUsd)
                .put("amountNgn", cleanNgn)
                .put("ngnAmount", cleanNgn)
                .put("exchangeRate", cleanRate)
                .put("rate", cleanRate)
                .put("newBalance", cleanBalance)
                .put("balanceAfter", cleanBalance)
                .put("reference", cleanRef)
                .put("method", cleanMethod)
                .put("paymentMethod", cleanMethod)
                .put("date", req.date.trim())
                .toString()

            postAuthenticated(SyncronEmailRules.depositReceiptUrl(), payload) { json ->
                EmailActionResult(json.optString("message").ifBlank { "Deposit receipt sent." })
            }
        }

    suspend fun sendWithdrawalReceipt(req: WithdrawalReceiptRequest): Result<EmailActionResult> =
        withContext(Dispatchers.IO) {
            val cleanEmail = req.toEmail.trim().lowercase(Locale.US)
            if (!SyncronEmailRules.isValidEmail(cleanEmail)) {
                return@withContext Result.failure(IllegalArgumentException("User does not have a valid email address."))
            }
            if (!req.usdAmount.isFinite() || req.usdAmount <= 0.0) {
                return@withContext Result.failure(IllegalArgumentException("Withdrawal USD amount must be a positive number."))
            }
            val cleanUsd = round2(req.usdAmount)
            val cleanNgn = round2(req.ngnAmount)
            val cleanName = req.fullName.trim().ifBlank { "Zelox Member" }
            val cleanId = req.withdrawalId.trim()
            val payload = JSONObject()
                .put("to", cleanEmail)
                .put("toEmail", cleanEmail)
                .put("email", cleanEmail)
                .put("fullName", cleanName)
                .put("name", cleanName)
                .put("amountUsd", cleanUsd)
                .put("usdAmount", cleanUsd)
                .put("amountNgn", cleanNgn)
                .put("ngnAmount", cleanNgn)
                .put("destination", req.destination.trim().ifBlank { "Saved Destination" })
                .put("withdrawalId", cleanId)
                .put("reference", cleanId)
                .put("status", req.status.trim().uppercase(Locale.US))
                .put("date", req.date.trim())
                .toString()

            postAuthenticated(SyncronEmailRules.withdrawalReceiptUrl(), payload) { json ->
                EmailActionResult(json.optString("message").ifBlank { "Withdrawal receipt sent." })
            }
        }

    suspend fun sendPromoBroadcast(
        headline: String,
        message: String,
        ctaLabel: String = "",
        ctaUrl: String = ""
    ): Result<PromoBroadcastResult> = withContext(Dispatchers.IO) {
        val validationError = SyncronEmailRules.validatePromoInput(headline, message, ctaLabel, ctaUrl)
        if (validationError != null) {
            return@withContext Result.failure(IllegalArgumentException(validationError))
        }
        val payload = JSONObject()
            .put("headline", headline.trim())
            .put("subject", headline.trim())
            .put("message", message.trim())
            .apply {
                if (ctaUrl.isNotBlank() && ctaLabel.isNotBlank()) {
                    put("ctaLabel", ctaLabel.trim())
                    put("ctaUrl", ctaUrl.trim())
                }
            }
            .toString()

        postAuthenticated(SyncronEmailRules.promoBroadcastUrl(), payload) { json ->
            val sent = json.optInt("sent", json.optInt("sentCount", 0))
            val skipped = json.optInt("skipped", json.optInt("skippedCount", 0))
            val failed = json.optInt("failed", json.optInt("failedCount", 0))
            val msg = json.optString("message").ifBlank {
                "Sent: $sent · Skipped (unsubscribed): $skipped" + if (failed > 0) " · Failed: $failed" else ""
            }
            PromoBroadcastResult(sent = sent, skipped = skipped, failed = failed, message = msg)
        }
    }

    suspend fun sendTestEmail(
        toEmail: String,
        template: String
    ): Result<EmailActionResult> = withContext(Dispatchers.IO) {
        val cleanEmail = toEmail.trim().lowercase(Locale.US)
        if (!SyncronEmailRules.isValidEmail(cleanEmail)) {
            return@withContext Result.failure(IllegalArgumentException("Please enter a valid recipient email address (for example: name@gmail.com)."))
        }
        val cleanTemplate = when (template.trim().lowercase(Locale.US)) {
            "withdrawal" -> "withdrawal"
            "promo" -> "promo"
            else -> "deposit"
        }
        val payload = JSONObject()
            .put("to", cleanEmail)
            .put("toEmail", cleanEmail)
            .put("email", cleanEmail)
            .put("template", cleanTemplate)
            .put("type", cleanTemplate)
            .toString()

        postAuthenticated(SyncronEmailRules.testEmailUrl(), payload) { json ->
            EmailActionResult(json.optString("message").ifBlank { "Test email sent to $cleanEmail!" })
        }
    }

    suspend fun sendAccountStatement(req: AccountStatementEmailRequest): Result<EmailActionResult> =
        withContext(Dispatchers.IO) {
            val cleanEmail = req.toEmail.trim().lowercase(Locale.US)
            if (!SyncronEmailRules.isValidEmail(cleanEmail)) {
                return@withContext Result.failure(IllegalArgumentException("Please enter a valid email address (for example: name@gmail.com)."))
            }
            if (req.attachmentBase64.isBlank()) {
                return@withContext Result.failure(IllegalArgumentException("Generated statement file was empty. Please try again."))
            }
            val cleanName = req.fullName.trim().ifBlank { "Zelox Member" }
            val payload = JSONObject()
                .put("to", cleanEmail)
                .put("toEmail", cleanEmail)
                .put("email", cleanEmail)
                .put("fullName", cleanName)
                .put("format", req.format.name)
                .put("fileName", req.fileName.trim())
                .put("mimeType", req.format.mimeType)
                .put("attachmentBase64", req.attachmentBase64)
                .put("periodLabel", req.periodLabel.trim())
                .put("stampCode", req.stampCode.trim())
                .put("generatedAt", req.generatedAt.trim())
                .put("totalDepositsUsd", round2(req.totalDepositsUsd))
                .put("totalWithdrawalsUsd", round2(req.totalWithdrawalsUsd))
                .put("totalReturnsUsd", round2(req.totalReturnsUsd))
                .put("totalRewardsUsd", round2(req.totalRewardsUsd))
                .put("currentBalanceUsd", round2(req.currentBalanceUsd))
                .put("transactionCount", req.transactionCount)
                .toString()

            postAuthenticated(SyncronEmailRules.statementEmailUrl(), payload) { json ->
                EmailActionResult(
                    json.optString("message").ifBlank {
                        "Your ${req.format.label} account statement has been emailed to $cleanEmail."
                    }
                )
            }
        }

    private suspend fun <T> postAuthenticated(
        url: String,
        jsonBody: String,
        parser: (JSONObject) -> T
    ): Result<T> {
        val currentUser = Firebase.auth.currentUser
            ?: return Result.failure(IllegalStateException("Please sign in with Google first."))

        var token = runCatching { currentUser.getIdToken(false).await().token }.getOrNull()
        if (token.isNullOrBlank()) {
            token = runCatching { currentUser.getIdToken(true).await().token }.getOrNull()
        }
        if (token.isNullOrBlank()) {
            return Result.failure(IllegalStateException("Could not verify your session. Please sign in again."))
        }

        fun buildReq(bearer: String): Request = Request.Builder()
            .url(url)
            .post(jsonBody.toRequestBody(jsonMediaType))
            .addHeader("Authorization", "Bearer $bearer")
            .addHeader("Accept", "application/json")
            .build()

        return try {
            var code: Int
            var raw: String
            httpClient.newCall(buildReq(token)).execute().use { resp ->
                code = resp.code
                raw = resp.body?.string().orEmpty()
            }
            if (code == 401) {
                val refreshed = runCatching { currentUser.getIdToken(true).await().token }.getOrNull()
                if (!refreshed.isNullOrBlank()) {
                    httpClient.newCall(buildReq(refreshed)).execute().use { retry ->
                        code = retry.code
                        raw = retry.body?.string().orEmpty()
                    }
                }
            }

            val json = runCatching { JSONObject(raw) }.getOrNull()
            if (code !in 200..299 || (json != null && json.has("success") && !json.optBoolean("success", true))) {
                val errField = json?.optString("error")?.takeIf { it.isNotBlank() && it != "null" }
                val msgField = json?.optString("message")?.takeIf { it.isNotBlank() && it != "null" }
                val friendly = SyncronEmailRules.mapEmailApiError(
                    httpCode = code,
                    errorCode = errField,
                    serverMessage = msgField ?: errField?.takeIf { it.contains(' ') }
                )
                Log.w(tag, "Email POST $url failed HTTP $code: error=$errField msg=$msgField")
                return Result.failure(IllegalStateException(friendly))
            }
            Result.success(parser(json ?: JSONObject()))
        } catch (e: Exception) {
            Log.w(tag, "Email POST $url exception: ${e.message}")
            Result.failure(IllegalStateException("Could not reach email server: ${e.message ?: "check your connection"}", e))
        }
    }
}
