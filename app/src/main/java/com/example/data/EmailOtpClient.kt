package com.example.data

import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

object EmailOtpConfig {
    const val PATH_SEND_OTP = "/api/v1/auth/send-otp"
    const val PATH_VERIFY_OTP = "/api/v1/auth/verify-otp"
    const val DEFAULT_COOLDOWN_SECONDS = 60
    const val OTP_LENGTH = 6

    enum class OtpPurpose(val wireValue: String) {
        SIGNUP("SIGNUP"),
        LOGIN_NEW_DEVICE("LOGIN_NEW_DEVICE"),
        ADMIN_TEST("ADMIN_TEST")
    }

    fun sendOtpUrl(rawBaseUrl: String): String =
        ExternalPaymentGatewayConfig.buildEndpointUrl(rawBaseUrl, PATH_SEND_OTP)

    fun verifyOtpUrl(rawBaseUrl: String): String =
        ExternalPaymentGatewayConfig.buildEndpointUrl(rawBaseUrl, PATH_VERIFY_OTP)

    fun isValidOtpFormat(code: String): Boolean {
        val trimmed = code.trim()
        return trimmed.length == OTP_LENGTH && trimmed.all { it.isDigit() }
    }

    fun isValidEmailFormat(email: String): Boolean {
        val trimmed = email.trim()
        val atIdx = trimmed.indexOf('@')
        if (atIdx <= 0 || atIdx >= trimmed.lastIndex) return false
        val domain = trimmed.substring(atIdx + 1)
        return domain.contains('.') && !domain.startsWith('.') && !domain.endsWith('.')
    }

    fun maskEmail(email: String): String {
        val trimmed = email.trim()
        val atIdx = trimmed.indexOf('@')
        if (atIdx <= 1) return trimmed
        val local = trimmed.substring(0, atIdx)
        val domain = trimmed.substring(atIdx)
        val visibleCount = if (local.length <= 2) 1 else 2
        return local.take(visibleCount) + "***" + domain
    }
}

@JsonClass(generateAdapter = true)
data class SendOtpRequest(
    val email: String,
    val purpose: String,
    val username: String? = null,
    val fullName: String? = null
)

@JsonClass(generateAdapter = true)
data class SendOtpResponse(
    val success: Boolean = false,
    val message: String = "",
    val expiresInSeconds: Int = 600,
    val cooldownSeconds: Int = EmailOtpConfig.DEFAULT_COOLDOWN_SECONDS,
    val cooldownRemainingSeconds: Int? = null,
    val error: String? = null
)

@JsonClass(generateAdapter = true)
data class VerifyOtpRequest(
    val email: String,
    val purpose: String,
    val code: String,
    val username: String? = null
)

@JsonClass(generateAdapter = true)
data class VerifyOtpResponse(
    val success: Boolean = false,
    val verified: Boolean = false,
    val message: String = "",
    val attemptsRemaining: Int? = null,
    val error: String? = null
)

class EmailOtpClient(
    private val getBaseUrl: () -> String,
    private val client: OkHttpClient = defaultHttpClient()
) {
    companion object {
        private fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(25, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    private val moshi: Moshi = Moshi.Builder()
        .add(KotlinJsonAdapterFactory())
        .build()

    private val sendReqAdapter = moshi.adapter(SendOtpRequest::class.java)
    private val sendResAdapter = moshi.adapter(SendOtpResponse::class.java)
    private val verifyReqAdapter = moshi.adapter(VerifyOtpRequest::class.java)
    private val verifyResAdapter = moshi.adapter(VerifyOtpResponse::class.java)
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun sendOtp(
        email: String,
        purpose: EmailOtpConfig.OtpPurpose,
        username: String? = null,
        fullName: String? = null
    ): Result<SendOtpResponse> = withContext(Dispatchers.IO) {
        val cleanEmail = email.trim().lowercase()
        if (!EmailOtpConfig.isValidEmailFormat(cleanEmail)) {
            return@withContext Result.failure(IllegalArgumentException("Please enter a valid email address."))
        }

        val rawBase = getBaseUrl()
        val baseUrl = ExternalPaymentGatewayConfig.normalizeBaseUrl(rawBase)
        if (baseUrl.isBlank()) {
            return@withContext Result.failure(IllegalStateException("OTP server URL is not configured."))
        }

        val payload = SendOtpRequest(
            email = cleanEmail,
            purpose = purpose.wireValue,
            username = username?.trim()?.lowercase()?.takeIf { it.isNotBlank() },
            fullName = fullName?.trim()?.takeIf { it.isNotBlank() }
        )

        val request = Request.Builder()
            .url(EmailOtpConfig.sendOtpUrl(baseUrl))
            .post(sendReqAdapter.toJson(payload).toRequestBody(jsonMediaType))
            .addHeader("Accept", "application/json")
            .build()

        try {
            client.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                val parsed = if (rawBody.isNotBlank()) {
                    try {
                        sendResAdapter.fromJson(rawBody)
                    } catch (_: Exception) {
                        null
                    }
                } else null

                if (response.isSuccessful && parsed?.success == true) {
                    Result.success(parsed)
                } else {
                    val cooldownHint = parsed?.cooldownRemainingSeconds?.let { sec ->
                        if (sec > 0) " Please wait ${sec}s before requesting another code." else ""
                    } ?: ""
                    val errMsg = parsed?.error?.takeIf { it.isNotBlank() }
                        ?: parsed?.message?.takeIf { it.isNotBlank() }
                        ?: "Failed to send verification code (HTTP ${response.code})."
                    Result.failure(Exception("$errMsg$cooldownHint".trim()))
                }
            }
        } catch (e: IOException) {
            Result.failure(Exception("Network error while sending verification email. Please check your connection and try again.", e))
        } catch (e: Exception) {
            Result.failure(Exception(e.message ?: "Unexpected error sending verification email.", e))
        }
    }

    suspend fun verifyOtp(
        email: String,
        purpose: EmailOtpConfig.OtpPurpose,
        code: String,
        username: String? = null
    ): Result<VerifyOtpResponse> = withContext(Dispatchers.IO) {
        val cleanEmail = email.trim().lowercase()
        val cleanCode = code.trim()
        if (!EmailOtpConfig.isValidEmailFormat(cleanEmail)) {
            return@withContext Result.failure(IllegalArgumentException("Invalid email address."))
        }
        if (!EmailOtpConfig.isValidOtpFormat(cleanCode)) {
            return@withContext Result.failure(IllegalArgumentException("Enter the 6-digit verification code."))
        }

        val rawBase = getBaseUrl()
        val baseUrl = ExternalPaymentGatewayConfig.normalizeBaseUrl(rawBase)
        if (baseUrl.isBlank()) {
            return@withContext Result.failure(IllegalStateException("OTP server URL is not configured."))
        }

        val payload = VerifyOtpRequest(
            email = cleanEmail,
            purpose = purpose.wireValue,
            code = cleanCode,
            username = username?.trim()?.lowercase()?.takeIf { it.isNotBlank() }
        )

        val request = Request.Builder()
            .url(EmailOtpConfig.verifyOtpUrl(baseUrl))
            .post(verifyReqAdapter.toJson(payload).toRequestBody(jsonMediaType))
            .addHeader("Accept", "application/json")
            .build()

        try {
            client.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                val parsed = if (rawBody.isNotBlank()) {
                    try {
                        verifyResAdapter.fromJson(rawBody)
                    } catch (_: Exception) {
                        null
                    }
                } else null

                if (response.isSuccessful && parsed?.success == true && parsed.verified) {
                    Result.success(parsed)
                } else {
                    val errMsg = parsed?.error?.takeIf { it.isNotBlank() }
                        ?: parsed?.message?.takeIf { it.isNotBlank() }
                        ?: "Verification failed (HTTP ${response.code})."
                    Result.failure(Exception(errMsg))
                }
            }
        } catch (e: IOException) {
            Result.failure(Exception("Network error while verifying code. Please try again.", e))
        } catch (e: Exception) {
            Result.failure(Exception(e.message ?: "Unexpected error verifying code.", e))
        }
    }
}
