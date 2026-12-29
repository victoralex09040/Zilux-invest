package com.example.data

import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.URI
import java.net.URLEncoder
import java.util.Base64
import java.util.Collections
import java.util.concurrent.TimeUnit

/**
 * Centralized API configuration for Local Deposits 2 (ZLX Pay Nigerian Bank Transfer Gateway).
 * The Production base URL is stored in this single configuration value and shared
 * across ViewModel defaults, HTTP client endpoint resolution, and verification tests.
 */
object ExternalPaymentGatewayConfig {
    const val PRODUCTION_BASE_URL = "https://bank-transfer-gateway-design.vercel.app"
    const val DEPRECATED_PREVIEW_HOST = "v0-project-bdj2q67zf-victoralex09040-7464s-projects.vercel.app"

    const val PATH_CREATE_PAYMENT = "/api/v1/payments/create"
    const val PATH_SUBMIT_PROOF = "/api/v1/payments/submit-proof"
    const val PATH_PAYMENT_STATUS_PREFIX = "/api/v1/payments/status"

    const val PATH_CREATE_WITHDRAWAL = "/api/v1/withdrawals/create"
    const val PATH_WITHDRAWAL_STATUS_PREFIX = "/api/v1/withdrawals/status"

    const val POLL_INTERVAL_MS = 15_000L
    const val MAX_PROOF_IMAGE_BYTES = 3 * 1024 * 1024

    private val SUPPORTED_PROOF_MIME_MAP = mapOf(
        "image/jpeg" to "image/jpeg",
        "image/jpg" to "image/jpeg",
        "image/png" to "image/png",
        "image/webp" to "image/webp"
    )

    private val PROOF_DATA_URL_REGEX =
        Regex("^data:image/(jpeg|jpg|png|webp);base64,([A-Za-z0-9+/=\\r\\n]+)$", RegexOption.IGNORE_CASE)

    fun normalizeBaseUrl(rawBaseUrl: String): String {
        var normalized = rawBaseUrl.trim().trimEnd('/')
        if (normalized.isBlank()) return ""

        while (normalized.endsWith("/api/v1", ignoreCase = true)) {
            normalized = normalized.dropLast("/api/v1".length).trimEnd('/')
        }
        if (normalized.endsWith("/api", ignoreCase = true)) {
            normalized = normalized.dropLast("/api".length).trimEnd('/')
        }

        // Enforce HTTPS for all non-loopback production hosts
        if (normalized.startsWith("http://", ignoreCase = true)) {
            val host = try {
                URI(normalized).host?.lowercase().orEmpty()
            } catch (_: Exception) {
                ""
            }
            val isLoopback = host == "localhost" || host == "127.0.0.1" || host == "10.0.2.2"
            if (!isLoopback) {
                normalized = "https://" + normalized.substring("http://".length)
            }
        }
        return normalized
    }

    fun buildEndpointUrl(rawBaseUrl: String, path: String): String {
        val base = normalizeBaseUrl(rawBaseUrl)
        val cleanPath = path.trim().trimStart('/')
        return "$base/$cleanPath"
    }

    private fun encodeUrlComponent(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    fun createPaymentUrl(rawBaseUrl: String): String =
        buildEndpointUrl(rawBaseUrl, PATH_CREATE_PAYMENT)

    fun submitProofUrl(rawBaseUrl: String): String =
        buildEndpointUrl(rawBaseUrl, PATH_SUBMIT_PROOF)

    fun paymentStatusUrl(rawBaseUrl: String, paymentId: String): String {
        val cleanPaymentId = paymentId.trim().trim('/')
        val encodedPaymentId = encodeUrlComponent(cleanPaymentId)
        return buildEndpointUrl(rawBaseUrl, "$PATH_PAYMENT_STATUS_PREFIX/$encodedPaymentId")
    }

    fun createWithdrawalUrl(rawBaseUrl: String): String =
        buildEndpointUrl(rawBaseUrl, PATH_CREATE_WITHDRAWAL)

    fun withdrawalStatusUrl(rawBaseUrl: String, withdrawalId: String): String {
        val cleanWithdrawalId = withdrawalId.trim().trim('/')
        val encodedWithdrawalId = encodeUrlComponent(cleanWithdrawalId)
        return buildEndpointUrl(rawBaseUrl, "$PATH_WITHDRAWAL_STATUS_PREFIX/$encodedWithdrawalId")
    }

    /**
     * Builds the ZLX Pay hosted website URL:
     * <PRODUCTION_BASE_URL>/?payment_id=<URL-ENCODED-PAYMENT_ID>
     */
    fun hostedCheckoutUrl(rawBaseUrl: String, paymentId: String): String {
        val base = normalizeBaseUrl(rawBaseUrl)
        val cleanPaymentId = paymentId.trim()
        require(base.isNotBlank()) { "Gateway backend URL is not configured." }
        require(cleanPaymentId.isNotBlank()) { "Payment ID is required to open ZLX Pay." }
        return "$base/?payment_id=${encodeUrlComponent(cleanPaymentId)}"
    }

    fun hostedCheckoutUrl(rawBaseUrl: String, payment: PaymentResponse): String =
        hostedCheckoutUrl(rawBaseUrl, payment.paymentId)

    /**
     * Validates that a proof image is a JPG, PNG, or WebP base64 data URL and
     * that its decoded payload does not exceed 3 MB.
     */
    fun validateProofDataUrl(dataUrl: String): Result<Unit> {
        val trimmed = dataUrl.trim()
        val match = PROOF_DATA_URL_REGEX.matchEntire(trimmed)
            ?: return Result.failure(
                IllegalArgumentException("Receipt image must be a JPG, PNG, or WebP data URL.")
            )
        val base64Payload = match.groupValues[2].replace("\r", "").replace("\n", "")
        val decodedBytes = try {
            Base64.getDecoder().decode(base64Payload)
        } catch (_: IllegalArgumentException) {
            return Result.failure(IllegalArgumentException("Receipt image encoding is invalid."))
        }
        if (decodedBytes.isEmpty()) {
            return Result.failure(IllegalArgumentException("Receipt image cannot be empty."))
        }
        if (decodedBytes.size > MAX_PROOF_IMAGE_BYTES || trimmed.toByteArray(Charsets.UTF_8).size > MAX_PROOF_IMAGE_BYTES) {
            return Result.failure(IllegalArgumentException("Receipt image exceeds the 3 MB maximum limit."))
        }
        return Result.success(Unit)
    }

    /**
     * Formats raw image bytes and MIME type into a validated JPG, PNG, or WebP data URL (max 3 MB).
     */
    fun formatProofImageDataUrl(mimeType: String?, imageBytes: ByteArray): Result<String> {
        if (imageBytes.isEmpty()) {
            return Result.failure(IllegalArgumentException("Receipt image cannot be empty."))
        }
        val normalizedMime = SUPPORTED_PROOF_MIME_MAP[mimeType?.trim()?.lowercase()]
            ?: return Result.failure(IllegalArgumentException("Unsupported receipt format. Use JPG, PNG, or WebP."))
        val base64 = Base64.getEncoder().encodeToString(imageBytes)
        val dataUrl = "data:$normalizedMime;base64,$base64"
        return validateProofDataUrl(dataUrl).map { dataUrl }
    }
}

/**
 * HTTP Client for communicating with the ZLX Pay Gateway backend.
 * Uses OkHttp directly (HTTPS, no browser session/cookies or admin credentials) with Moshi serialization.
 * Avoids logging private user or payment data.
 */
class ExternalPaymentGatewayClient(
    private val getBaseUrl: () -> String
) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val moshi: Moshi = Moshi.Builder()
        .add(ExternalPaymentStatusAdapter())
        .add(ExternalWithdrawalStatusAdapter())
        .add(KotlinJsonAdapterFactory())
        .build()

    private val createReqAdapter = moshi.adapter(CreatePaymentRequest::class.java)
    private val paymentResAdapter = moshi.adapter(PaymentResponse::class.java)
    private val submitProofReqAdapter = moshi.adapter(SubmitPaymentProofRequest::class.java)
    private val statusResAdapter = moshi.adapter(PaymentStatusResponse::class.java)
    private val createWithdrawalReqAdapter = moshi.adapter(CreateWithdrawalRequest::class.java)
    private val withdrawalResAdapter = moshi.adapter(WithdrawalResponse::class.java)
    private val withdrawalStatusResAdapter = moshi.adapter(WithdrawalStatusResponse::class.java)
    private val errorAdapter = moshi.adapter(GatewayApiError::class.java)

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private val inFlightProofPaymentIds = Collections.synchronizedSet(mutableSetOf<String>())
    private val submittedProofPaymentIds = Collections.synchronizedSet(mutableSetOf<String>())

    internal fun resolveCreatePaymentUrl(): String =
        ExternalPaymentGatewayConfig.createPaymentUrl(getBaseUrl())

    internal fun resolveSubmitProofUrl(): String =
        ExternalPaymentGatewayConfig.submitProofUrl(getBaseUrl())

    internal fun resolvePaymentStatusUrl(paymentId: String): String =
        ExternalPaymentGatewayConfig.paymentStatusUrl(getBaseUrl(), paymentId)

    internal fun resolveCreateWithdrawalUrl(): String =
        ExternalPaymentGatewayConfig.createWithdrawalUrl(getBaseUrl())

    internal fun resolveWithdrawalStatusUrl(withdrawalId: String): String =
        ExternalPaymentGatewayConfig.withdrawalStatusUrl(getBaseUrl(), withdrawalId)

    fun hasSubmittedProofFor(paymentId: String): Boolean =
        submittedProofPaymentIds.contains(paymentId.trim())

    internal fun extractErrorMessage(code: Int, statusMessage: String, bodyString: String, fallbackPrefix: String): String {
        val parsed = try {
            if (bodyString.trimStart().startsWith("{")) errorAdapter.fromJson(bodyString) else null
        } catch (_: Exception) {
            null
        }
        val structuredMsg = listOfNotNull(
            parsed?.message?.takeIf { it.isNotBlank() },
            parsed?.error?.takeIf { it.isNotBlank() },
            parsed?.details?.takeIf { it.isNotBlank() }
        ).firstOrNull()
        if (code == 401) {
            val detail = structuredMsg ?: "Gateway requires authentication or Vercel Deployment Protection is enabled."
            return "HTTP 401 Unauthorized: $detail"
        }
        if (code == 403) {
            val detail = structuredMsg ?: "Access to the payment API was forbidden. Verify unauthenticated public route access on the server."
            return "HTTP 403 Forbidden: $detail"
        }
        if (code == 404) {
            val detail = structuredMsg ?: "Requested gateway record was not found."
            return "HTTP 404 Not Found: $detail"
        }
        if (code == 409) {
            val detail = structuredMsg ?: "Idempotency key conflict: request parameters do not match the original attempt."
            return "HTTP 409 Conflict: $detail"
        }
        if (structuredMsg != null) {
            return structuredMsg
        }
        val cleanStatus = statusMessage.trim()
        return if (cleanStatus.isNotBlank()) {
            "$fallbackPrefix ($code): $cleanStatus"
        } else {
            "$fallbackPrefix ($code)"
        }
    }

    /**
     * Request official conversion & dynamic bank coordinates from gateway backend.
     * Sends X-Idempotency-Key header and idempotency_key JSON field with the caller-supplied fresh UUID.
     */
    suspend fun createPayment(request: CreatePaymentRequest): Result<PaymentResponse> = withContext(Dispatchers.IO) {
        val baseUrl = ExternalPaymentGatewayConfig.normalizeBaseUrl(getBaseUrl())
        if (baseUrl.isBlank()) {
            return@withContext Result.failure(IllegalStateException("Gateway backend URL is not configured. Please contact admin."))
        }
        if (request.username.isBlank() || request.userId.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("User account details are required to create a deposit."))
        }
        if (request.dollarAmount <= 0.0) {
            return@withContext Result.failure(IllegalArgumentException("Deposit amount must be greater than zero."))
        }
        if (request.idempotencyKey.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("A fresh idempotency key is required for each payment attempt."))
        }

        try {
            val jsonPayload = createReqAdapter.toJson(request)
            val httpRequest = Request.Builder()
                .url(resolveCreatePaymentUrl())
                .addHeader("Content-Type", "application/json")
                .addHeader("Accept", "application/json")
                .addHeader("X-Idempotency-Key", request.idempotencyKey)
                .post(jsonPayload.toRequestBody(jsonMediaType))
                .build()

            client.newCall(httpRequest).execute().use { response ->
                val bodyString = response.body?.string().orEmpty()
                if (response.isSuccessful) {
                    val parsed = paymentResAdapter.fromJson(bodyString)
                    if (parsed != null && parsed.paymentId.isNotBlank()) {
                        Result.success(parsed)
                    } else {
                        Result.failure(IOException("Invalid response payload from gateway server."))
                    }
                } else {
                    Result.failure(IOException(extractErrorMessage(response.code, response.message, bodyString, "Gateway error")))
                }
            }
        } catch (e: Exception) {
            Result.failure(IOException(e.message ?: "Network connection failed. Please check your internet connection and try again."))
        }
    }

    /**
     * Submit transfer proof details to gateway backend.
     * Enforces JPG/PNG/WebP data URL format (<= 3 MB) when proofImageBase64 is supplied
     * and blocks duplicate submissions for the same payment_id.
     */
    suspend fun submitProof(request: SubmitPaymentProofRequest): Result<PaymentStatusResponse> = withContext(Dispatchers.IO) {
        val baseUrl = ExternalPaymentGatewayConfig.normalizeBaseUrl(getBaseUrl())
        if (baseUrl.isBlank()) {
            return@withContext Result.failure(IllegalStateException("Gateway backend URL is not configured."))
        }
        val cleanPaymentId = request.paymentId.trim()
        if (cleanPaymentId.isBlank() || request.uniqueCode.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Valid payment ID and unique code are required."))
        }
        val proofDataUrl = request.proofImageBase64?.takeIf { it.isNotBlank() }
        if (proofDataUrl != null) {
            val validation = ExternalPaymentGatewayConfig.validateProofDataUrl(proofDataUrl)
            if (validation.isFailure) {
                return@withContext Result.failure(
                    validation.exceptionOrNull() ?: IllegalArgumentException("Invalid receipt image.")
                )
            }
        }
        if (submittedProofPaymentIds.contains(cleanPaymentId) || !inFlightProofPaymentIds.add(cleanPaymentId)) {
            return@withContext Result.failure(
                IllegalStateException("Transfer proof has already been submitted for this payment.")
            )
        }

        try {
            val jsonPayload = submitProofReqAdapter.toJson(request)
            val httpRequest = Request.Builder()
                .url(resolveSubmitProofUrl())
                .addHeader("Content-Type", "application/json")
                .addHeader("Accept", "application/json")
                .post(jsonPayload.toRequestBody(jsonMediaType))
                .build()

            client.newCall(httpRequest).execute().use { response ->
                val bodyString = response.body?.string().orEmpty()
                if (response.isSuccessful) {
                    val parsed = statusResAdapter.fromJson(bodyString)
                    if (parsed != null) {
                        submittedProofPaymentIds.add(cleanPaymentId)
                        Result.success(parsed)
                    } else {
                        Result.failure(IOException("Invalid response payload from gateway server."))
                    }
                } else {
                    if (response.code == 409) {
                        submittedProofPaymentIds.add(cleanPaymentId)
                    }
                    Result.failure(IOException(extractErrorMessage(response.code, response.message, bodyString, "Submission error")))
                }
            }
        } catch (e: Exception) {
            Result.failure(IOException(e.message ?: "Failed to submit transfer proof. Please try again."))
        } finally {
            inFlightProofPaymentIds.remove(cleanPaymentId)
        }
    }

    /**
     * Poll / check payment status by URL-encoded paymentId
     */
    suspend fun checkStatus(paymentId: String): Result<PaymentStatusResponse> = withContext(Dispatchers.IO) {
        val baseUrl = ExternalPaymentGatewayConfig.normalizeBaseUrl(getBaseUrl())
        if (baseUrl.isBlank()) {
            return@withContext Result.failure(IllegalStateException("Gateway backend URL is not configured."))
        }
        val cleanPaymentId = paymentId.trim()
        if (cleanPaymentId.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Payment ID is required."))
        }

        try {
            val httpRequest = Request.Builder()
                .url(resolvePaymentStatusUrl(cleanPaymentId))
                .addHeader("Accept", "application/json")
                .get()
                .build()

            client.newCall(httpRequest).execute().use { response ->
                val bodyString = response.body?.string().orEmpty()
                if (response.isSuccessful) {
                    val parsed = statusResAdapter.fromJson(bodyString)
                    if (parsed != null) {
                        if (parsed.proofSubmitted ||
                            parsed.status == ExternalPaymentStatus.CUSTOMER_SUBMITTED_PROOF ||
                            parsed.status == ExternalPaymentStatus.PENDING_REVIEW ||
                            parsed.status == ExternalPaymentStatus.APPROVED
                        ) {
                            submittedProofPaymentIds.add(cleanPaymentId)
                        }
                        Result.success(parsed)
                    } else {
                        Result.failure(IOException("Invalid response payload from gateway server."))
                    }
                } else {
                    Result.failure(IOException(extractErrorMessage(response.code, response.message, bodyString, "Status query error")))
                }
            }
        } catch (e: Exception) {
            Result.failure(IOException(e.message ?: "Could not verify payment status with server."))
        }
    }

    /**
     * Submits a withdrawal payout request to POST /api/v1/withdrawals/create.
     * Reuses caller-supplied idempotency_key in both X-Idempotency-Key header and JSON body.
     * Accepts HTTP 201 (new) and HTTP 200 (idempotent retry).
     * Never logs sensitive bank account numbers or wallet addresses.
     */
    suspend fun createWithdrawal(request: CreateWithdrawalRequest): Result<WithdrawalResponse> = withContext(Dispatchers.IO) {
        val baseUrl = ExternalPaymentGatewayConfig.normalizeBaseUrl(getBaseUrl())
        if (baseUrl.isBlank()) {
            return@withContext Result.failure(IllegalStateException("Gateway backend URL is not configured. Please contact admin."))
        }
        if (request.username.isBlank() || request.userId.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("User account details are required to submit a withdrawal."))
        }
        if (request.idempotencyKey.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("A fresh idempotency key is required for each withdrawal attempt."))
        }
        if (request.grossDollarAmount <= 0.0 || request.netDollarAmount <= 0.0 || request.localCurrencyAmount <= 0.0 || request.exchangeRate <= 0.0) {
            return@withContext Result.failure(IllegalArgumentException("Withdrawal amounts and exchange rate must be greater than zero."))
        }
        val normalizedChannel = request.channel.trim().uppercase()
        if (normalizedChannel != "BANK" && normalizedChannel != "CRYPTO") {
            return@withContext Result.failure(IllegalArgumentException("Withdrawal channel must be BANK or CRYPTO."))
        }
        if (normalizedChannel == "BANK" && (request.bankName.isNullOrBlank() || request.accountNumber.isNullOrBlank() || request.accountName.isNullOrBlank())) {
            return@withContext Result.failure(IllegalArgumentException("Complete bank name, account number, and account name are required."))
        }
        if (normalizedChannel == "CRYPTO" && (request.cryptoNetwork.isNullOrBlank() || request.walletAddress.isNullOrBlank())) {
            return@withContext Result.failure(IllegalArgumentException("Crypto network and wallet address are required."))
        }

        val sanitizedRequest = if (normalizedChannel == "BANK") {
            request.copy(
                channel = "BANK",
                cryptoNetwork = null,
                walletAddress = null
            )
        } else {
            request.copy(
                channel = "CRYPTO",
                bankName = null,
                accountNumber = null,
                accountName = null
            )
        }

        try {
            val jsonPayload = createWithdrawalReqAdapter.toJson(sanitizedRequest)
            val httpRequest = Request.Builder()
                .url(resolveCreateWithdrawalUrl())
                .addHeader("Content-Type", "application/json")
                .addHeader("Accept", "application/json")
                .addHeader("X-Idempotency-Key", sanitizedRequest.idempotencyKey)
                .post(jsonPayload.toRequestBody(jsonMediaType))
                .build()

            client.newCall(httpRequest).execute().use { response ->
                val bodyString = response.body?.string().orEmpty()
                if (response.isSuccessful) {
                    val parsed = withdrawalResAdapter.fromJson(bodyString)
                    if (parsed != null && parsed.withdrawalId.isNotBlank()) {
                        Result.success(parsed)
                    } else {
                        Result.failure(IOException("Invalid withdrawal response payload from gateway server."))
                    }
                } else {
                    val errMsg = extractErrorMessage(response.code, response.message, bodyString, "Withdrawal gateway error")
                    Result.failure(GatewayHttpException(response.code, errMsg))
                }
            }
        } catch (e: Exception) {
            Result.failure(IOException(e.message ?: "Network connection failed while submitting withdrawal. Please retry."))
        }
    }

    /**
     * Checks live withdrawal status from GET /api/v1/withdrawals/status/{withdrawal_id}.
     * Handles PENDING_REVIEW, PROCESSING, APPROVED, REJECTED, FAILED, and HTTP 404.
     */
    suspend fun checkWithdrawalStatus(withdrawalId: String): Result<WithdrawalStatusResponse> = withContext(Dispatchers.IO) {
        val baseUrl = ExternalPaymentGatewayConfig.normalizeBaseUrl(getBaseUrl())
        if (baseUrl.isBlank()) {
            return@withContext Result.failure(IllegalStateException("Gateway backend URL is not configured."))
        }
        val cleanWithdrawalId = withdrawalId.trim()
        if (cleanWithdrawalId.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Withdrawal ID is required."))
        }

        try {
            val httpRequest = Request.Builder()
                .url(resolveWithdrawalStatusUrl(cleanWithdrawalId))
                .addHeader("Accept", "application/json")
                .get()
                .build()

            client.newCall(httpRequest).execute().use { response ->
                val bodyString = response.body?.string().orEmpty()
                if (response.isSuccessful) {
                    val parsed = withdrawalStatusResAdapter.fromJson(bodyString)
                    if (parsed != null && parsed.withdrawalId.isNotBlank()) {
                        Result.success(parsed)
                    } else {
                        Result.failure(IOException("Invalid withdrawal status payload from gateway server."))
                    }
                } else {
                    val errMsg = extractErrorMessage(response.code, response.message, bodyString, "Withdrawal status error")
                    Result.failure(GatewayHttpException(response.code, errMsg))
                }
            }
        } catch (e: Exception) {
            Result.failure(IOException(e.message ?: "Could not verify withdrawal status with server."))
        }
    }
}

class GatewayHttpException(
    val statusCode: Int,
    override val message: String
) : IOException(message)
