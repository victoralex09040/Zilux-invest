package com.example.data

import android.content.Context
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToLong

enum class BridgeDepositStatus {
    PENDING,
    PAID,
    CREDITED,
    FAILED;

    companion object {
        fun fromRaw(raw: String?): BridgeDepositStatus = when (raw?.trim()?.uppercase(Locale.US)) {
            "PAID" -> PAID
            "CREDITED" -> CREDITED
            "FAILED" -> FAILED
            else -> PENDING
        }
    }
}

data class BridgeDepositRecord(
    val reference: String = "",
    val checkoutUrl: String = "",
    val ngnAmount: Double = 0.0,
    val usdAmount: Double = 0.0,
    val exchangeRate: Double = 0.0,
    val status: BridgeDepositStatus = BridgeDepositStatus.PENDING,
    val paidAt: String? = null,
    val creditedAt: String? = null,
    val ziloxTransactionId: String? = null,
    val message: String? = null,
    val createdAtMs: Long = 0L
)

data class BridgeStatusCopy(
    val title: String,
    val subtitle: String,
    val isTerminal: Boolean
)

data class SyncronDepositBreakdown(
    val usdAmount: Double,
    val exchangeRate: Double,
    val baseNgn: Double,
    val paystackFeeNgn: Double,
    val totalNgnWithFee: Double
)

/**
 * Pure Kotlin validation and display rules for the Zilox -> Syncron Checkout bridge.
 * Never credits balance locally and never displays "Failed" for PENDING or PAID.
 */
object SyncronBridgeRules {
    const val SYNCRON_BASE_URL = "https://v0-syncron-checkout.vercel.app"
    const val MIN_NGN = 100.0
    const val MAX_NGN = 1_000_000.0
    const val DEFAULT_PREVIEW_NGN_PER_USD = 1446.98
    const val ACTIVE_PENDING_WINDOW_MS = 30L * 60L * 1000L // 30 minutes
    const val POLL_INTERVAL_MS = 2_500L // 2-3 seconds while deposit screen is visible
    const val RETURN_DEEP_LINK = "zilox://wallet/deposit"
    private const val PAYSTACK_PERCENT_FEE = 0.015
    private const val PAYSTACK_FLAT_FEE_NGN = 100.0
    private const val PAYSTACK_FLAT_THRESHOLD_NGN = 2_500.0
    private const val PAYSTACK_FEE_CAP_NGN = 2_000.0

    private fun round2(value: Double): Double = (value * 100.0).roundToLong() / 100.0

    /**
     * Standard Nigerian Paystack local transaction fee estimate:
     * 1.5% (+ ₦100 when amount >= ₦2,500), capped at ₦2,000.
     */
    fun calculatePaystackFeeNgn(baseNgn: Double): Double {
        if (!baseNgn.isFinite() || baseNgn <= 0.0) return 0.0
        val rawFee = (baseNgn * PAYSTACK_PERCENT_FEE) +
            if (baseNgn >= PAYSTACK_FLAT_THRESHOLD_NGN) PAYSTACK_FLAT_FEE_NGN else 0.0
        return round2(minOf(PAYSTACK_FEE_CAP_NGN, rawFee))
    }

    fun calculateSyncronBreakdown(usdAmount: Double, ngnPerUsd: Double): SyncronDepositBreakdown {
        val safeUsd = if (usdAmount.isFinite() && usdAmount > 0.0) round2(usdAmount) else 0.0
        val rate = if (ngnPerUsd.isFinite() && ngnPerUsd > 0.0) ngnPerUsd else DEFAULT_PREVIEW_NGN_PER_USD
        val baseNgn = round2(safeUsd * rate)
        val feeNgn = calculatePaystackFeeNgn(baseNgn)
        return SyncronDepositBreakdown(
            usdAmount = safeUsd,
            exchangeRate = rate,
            baseNgn = baseNgn,
            paystackFeeNgn = feeNgn,
            totalNgnWithFee = round2(baseNgn + feeNgn)
        )
    }

    fun minimumNgnAmount(
        minDepositUsd: Double,
        ngnPerUsd: Double = DEFAULT_PREVIEW_NGN_PER_USD
    ): Double {
        if (!minDepositUsd.isFinite() || minDepositUsd <= 0.0) return MIN_NGN
        val rate = if (ngnPerUsd > 0.0 && ngnPerUsd.isFinite()) ngnPerUsd else DEFAULT_PREVIEW_NGN_PER_USD
        val needed = kotlin.math.ceil(minDepositUsd * rate)
        return maxOf(MIN_NGN, needed)
    }

    fun validateNgnAmount(
        raw: String,
        minNgn: Double = MIN_NGN,
        minUsdLabel: Double? = null
    ): Pair<Double?, String?> {
        val cleaned = raw.trim().replace(",", "")
        if (cleaned.isBlank()) return null to null
        val parsed = cleaned.toDoubleOrNull()
            ?: return null to "Enter a valid Naira amount."
        if (!parsed.isFinite()) return null to "Enter a valid Naira amount."
        val effectiveMin = maxOf(MIN_NGN, minNgn)
        if (parsed < effectiveMin) {
            val minFormatted = String.format(Locale.US, "%,.0f", effectiveMin)
            val usdHint = minUsdLabel?.takeIf { it > 0.0 }?.let {
                " (~$${String.format(Locale.US, "%.2f", it)} USD)"
            }.orEmpty()
            return null to "Minimum deposit is ₦$minFormatted$usdHint."
        }
        if (parsed > MAX_NGN) {
            return null to "Maximum deposit per session is ₦1,000,000."
        }
        val rounded = (parsed * 100.0).roundToLong() / 100.0
        if (abs(rounded - parsed) > 1e-6) {
            return null to "Amount can have at most 2 decimal places."
        }
        return rounded to null
    }

    fun previewUsdAmount(ngnAmount: Double, ngnPerUsd: Double): Double {
        val rate = if (ngnPerUsd > 0.0) ngnPerUsd else DEFAULT_PREVIEW_NGN_PER_USD
        return ((ngnAmount / rate) * 100.0).roundToLong() / 100.0
    }

    fun isRecentActiveDeposit(record: BridgeDepositRecord, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (record.status != BridgeDepositStatus.PENDING && record.status != BridgeDepositStatus.PAID) {
            return false
        }
        if (record.createdAtMs <= 0L) return true
        return (nowMs - record.createdAtMs) <= ACTIVE_PENDING_WINDOW_MS
    }

    fun statusDisplayCopy(record: BridgeDepositRecord): BridgeStatusCopy = when (record.status) {
        BridgeDepositStatus.PENDING -> BridgeStatusCopy(
            title = "Waiting for payment confirmation",
            subtitle = "Bank transfers can take a few minutes.",
            isTerminal = false
        )
        BridgeDepositStatus.PAID -> {
            val serverMessage = record.message?.takeIf { it.isNotBlank() }
            BridgeStatusCopy(
                title = "Payment received — adding to your Zilox balance",
                subtitle = if (serverMessage != null) {
                    "$serverMessage Please contact support with reference ${record.reference}."
                } else {
                    "Syncron is completing the credit to your Zilox balance automatically."
                },
                isTerminal = false
            )
        }
        BridgeDepositStatus.CREDITED -> BridgeStatusCopy(
            title = "Balance updated",
            subtitle = "Your deposit has been verified and added to your USD balance.",
            isTerminal = true
        )
        BridgeDepositStatus.FAILED -> BridgeStatusCopy(
            title = "Payment was not completed. No balance was added.",
            subtitle = record.message?.takeIf { it.isNotBlank() }
                ?: "If you were charged, contact support with reference ${record.reference}.",
            isTerminal = true
        )
    }

    fun mapApiError(httpCode: Int, errorCode: String?, serverMessage: String?): String {
        val code = errorCode?.trim()?.uppercase(Locale.US).orEmpty()
        val msg = serverMessage?.trim()?.takeIf { it.isNotBlank() }
        return when (code) {
            "UNAUTHORIZED" -> "Your session expired. Please sign in again."
            "EMAIL_NOT_VERIFIED" -> "Please verify your email address before making a deposit."
            "EMAIL_MISMATCH" -> msg ?: "Your email does not match your Zilox account."
            "ZILOX_USER_NOT_FOUND" -> msg ?: "Your Zilox account profile was not found. Please finish setting up your account."
            "INVALID_REQUEST" -> msg ?: "Invalid deposit request. Please check your amount."
            "AMOUNT_TOO_SMALL" -> msg ?: "Amount is too small. Please enter at least ₦100."
            "RATE_LIMITED" -> "Too many requests. Please wait a moment and try again."
            "PAYSTACK_ERROR" -> msg ?: "Payment service is temporarily unavailable. Please try again."
            else -> when (httpCode) {
                401 -> "Your session expired. Please sign in again."
                403 -> msg ?: "You are not authorized to complete this deposit."
                404 -> msg ?: "Deposit or account was not found."
                422 -> msg ?: "Amount could not be accepted. Please enter at least ₦100."
                429 -> "Too many requests. Please wait a moment and try again."
                502 -> msg ?: "Payment service is temporarily unavailable. Please try again."
                500, 503 -> msg ?: "Temporary server issue. Please retry in a moment."
                else -> msg ?: "Request failed (HTTP $httpCode). Please try again."
            }
        }
    }

    fun createDepositUrl(baseUrl: String = SYNCRON_BASE_URL): String =
        "${baseUrl.trim().trimEnd('/')}/api/v1/deposits/create"

    fun depositStatusUrl(reference: String, baseUrl: String = SYNCRON_BASE_URL): String {
        val encoded = URLEncoder.encode(reference.trim(), "UTF-8").replace("+", "%20")
        return "${baseUrl.trim().trimEnd('/')}/api/v1/deposits/status/$encoded"
    }
}

/**
 * Android client talking directly to Syncron Checkout on Vercel using the signed-in user's
 * Firebase Auth ID Token (`Authorization: Bearer <idToken>`), plus a read-only Firestore
 * listener on `deposits` owned by the authenticated user.
 * Zero secret API keys exist on the Android client.
 */
class SyncronBridgeClient(private val context: Context) {

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private val firestore: FirebaseFirestore by lazy {
        FirebaseFirestore.getInstance(context.getString(R.string.firestore_database_id))
    }

    suspend fun createDeposit(
        ngnAmount: Double,
        idempotencyKey: String,
        usdAmount: Double? = null
    ): Result<BridgeDepositRecord> =
        withContext(Dispatchers.IO) {
            val currentUser = Firebase.auth.currentUser
                ?: return@withContext Result.failure(IllegalStateException("Please sign in with Google before depositing."))
            if (currentUser.email.isNullOrBlank()) {
                return@withContext Result.failure(IllegalStateException("Your account needs an email address before depositing."))
            }

            val cleanKey = idempotencyKey.trim()
            val bodyJson = JSONObject()
                .put("ngnAmount", ngnAmount)
                .put("idempotencyKey", cleanKey)
                .put("returnUrl", SyncronBridgeRules.RETURN_DEEP_LINK)
                .apply {
                    if (usdAmount != null && usdAmount.isFinite() && usdAmount > 0.0) {
                        put("usdAmount", usdAmount)
                    }
                }
                .toString()

            executeAuthenticated(
                forceRetryOn401 = true,
                buildRequest = { token ->
                    Request.Builder()
                        .url(SyncronBridgeRules.createDepositUrl())
                        .post(bodyJson.toRequestBody(jsonMediaType))
                        .addHeader("Authorization", "Bearer $token")
                        .addHeader("Accept", "application/json")
                        .addHeader("Idempotency-Key", cleanKey)
                        .build()
                },
                errorPrefix = "Could not start deposit",
                requireCheckoutUrl = true
            )
        }

    suspend fun getDepositStatus(reference: String): Result<BridgeDepositRecord> =
        withContext(Dispatchers.IO) {
            val cleanRef = reference.trim()
            if (cleanRef.isBlank()) {
                return@withContext Result.failure(IllegalArgumentException("Deposit reference is missing."))
            }
            Firebase.auth.currentUser
                ?: return@withContext Result.failure(IllegalStateException("Sign in to check deposit status."))

            executeAuthenticated(
                forceRetryOn401 = true,
                buildRequest = { token ->
                    Request.Builder()
                        .url(SyncronBridgeRules.depositStatusUrl(cleanRef))
                        .get()
                        .addHeader("Authorization", "Bearer $token")
                        .addHeader("Accept", "application/json")
                        .build()
                },
                errorPrefix = "Could not check deposit status",
                requireCheckoutUrl = false
            )
        }

    private suspend fun executeAuthenticated(
        forceRetryOn401: Boolean,
        buildRequest: (String) -> Request,
        errorPrefix: String,
        requireCheckoutUrl: Boolean
    ): Result<BridgeDepositRecord> {
        val currentUser = Firebase.auth.currentUser
            ?: return Result.failure(IllegalStateException("Please sign in with Google to continue."))

        var token = runCatching { currentUser.getIdToken(false).await().token }.getOrNull()
        if (token.isNullOrBlank()) {
            token = runCatching { currentUser.getIdToken(true).await().token }.getOrNull()
        }
        if (token.isNullOrBlank()) {
            return Result.failure(IllegalStateException("Could not verify your sign-in session. Please sign in again."))
        }

        return try {
            var responseCode: Int
            var rawBody: String
            httpClient.newCall(buildRequest(token)).execute().use { response ->
                responseCode = response.code
                rawBody = response.body?.string().orEmpty()
            }

            if (responseCode == 401 && forceRetryOn401) {
                val refreshed = runCatching { currentUser.getIdToken(true).await().token }.getOrNull()
                if (!refreshed.isNullOrBlank()) {
                    httpClient.newCall(buildRequest(refreshed)).execute().use { retryResponse ->
                        responseCode = retryResponse.code
                        rawBody = retryResponse.body?.string().orEmpty()
                    }
                }
            }

            val json = runCatching { JSONObject(rawBody) }.getOrNull()
            if (responseCode !in 200..299 || json == null) {
                val friendly = SyncronBridgeRules.mapApiError(
                    httpCode = responseCode,
                    errorCode = json?.optNullableString("error"),
                    serverMessage = json?.optNullableString("message")
                )
                return Result.failure(IllegalStateException(friendly))
            }

            if (json.has("success") && !json.optBoolean("success", true)) {
                val friendly = SyncronBridgeRules.mapApiError(
                    httpCode = responseCode,
                    errorCode = json.optNullableString("error"),
                    serverMessage = json.optNullableString("message")
                )
                return Result.failure(IllegalStateException(friendly))
            }

            val record = jsonToRecord(json)
            if (record.reference.isBlank() || (requireCheckoutUrl && record.checkoutUrl.isBlank())) {
                return Result.failure(IllegalStateException("Incomplete checkout session returned by server."))
            }
            Result.success(record)
        } catch (e: Exception) {
            Result.failure(IllegalStateException("$errorPrefix: ${e.message ?: "check your connection"}", e))
        }
    }

    fun observeOwnDeposits(): Flow<List<BridgeDepositRecord>> = callbackFlow {
        val uid = Firebase.auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            trySend(emptyList())
            close()
            return@callbackFlow
        }
        val registration = firestore.collection("deposits")
            .whereEqualTo("userId", uid)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    close(error)
                    return@addSnapshotListener
                }
                val records = snapshot?.documents
                    ?.mapNotNull { doc ->
                        val data = doc.data ?: return@mapNotNull null
                        mapToRecord(data)
                    }
                    ?.sortedByDescending { it.createdAtMs }
                    .orEmpty()
                trySend(records)
            }
        awaitClose { registration.remove() }
    }

    private fun jsonToRecord(json: JSONObject): BridgeDepositRecord = BridgeDepositRecord(
        reference = json.optString("reference", ""),
        checkoutUrl = json.optString("checkoutUrl", ""),
        ngnAmount = json.optDouble("ngnAmount", 0.0).takeIf { it.isFinite() } ?: 0.0,
        usdAmount = json.optDouble("usdAmount", 0.0).takeIf { it.isFinite() } ?: 0.0,
        exchangeRate = json.optDouble("exchangeRate", 0.0).takeIf { it.isFinite() } ?: 0.0,
        status = BridgeDepositStatus.fromRaw(json.optString("status", "PENDING")),
        paidAt = json.optNullableString("paidAt"),
        creditedAt = json.optNullableString("creditedAt"),
        ziloxTransactionId = json.optNullableString("ziloxTransactionId"),
        message = json.optNullableString("message"),
        createdAtMs = json.optLong("createdAtMs", 0L)
    )

    private fun JSONObject.optNullableString(key: String): String? {
        if (!has(key) || isNull(key)) return null
        return optString(key).takeIf { it.isNotBlank() && it != "null" }
    }

    private fun mapToRecord(map: Map<*, *>): BridgeDepositRecord = BridgeDepositRecord(
        reference = (map["reference"] as? String).orEmpty(),
        checkoutUrl = (map["checkoutUrl"] as? String).orEmpty(),
        ngnAmount = (map["ngnAmount"] as? Number)?.toDouble() ?: 0.0,
        usdAmount = (map["usdAmount"] as? Number)?.toDouble() ?: 0.0,
        exchangeRate = (map["exchangeRate"] as? Number)?.toDouble() ?: 0.0,
        status = BridgeDepositStatus.fromRaw(map["status"] as? String),
        paidAt = map["paidAt"] as? String,
        creditedAt = map["creditedAt"] as? String,
        ziloxTransactionId = map["ziloxTransactionId"] as? String,
        message = map["message"] as? String,
        createdAtMs = (map["createdAtMs"] as? Number)?.toLong() ?: 0L
    )
}
