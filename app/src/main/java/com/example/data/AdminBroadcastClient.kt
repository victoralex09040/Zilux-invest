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

object AdminBroadcastConfig {
    const val PATH_BROADCAST_EMAIL = "/api/v1/admin/broadcast-email"
    const val DEFAULT_BATCH_SIZE = 15

    fun broadcastEmailUrl(rawBaseUrl: String): String =
        ExternalPaymentGatewayConfig.buildEndpointUrl(rawBaseUrl, PATH_BROADCAST_EMAIL)

    fun deduplicateValidRecipients(
        users: List<User>,
        excludeSystemPlaceholderEmails: Boolean = true
    ): List<BroadcastRecipient> {
        val seenEmails = HashSet<String>()
        val result = ArrayList<BroadcastRecipient>(users.size)
        for (user in users) {
            val cleanEmail = user.email.trim().lowercase()
            if (!EmailOtpConfig.isValidEmailFormat(cleanEmail)) continue
            if (excludeSystemPlaceholderEmails && cleanEmail == "admin@zelox.com") continue
            if (seenEmails.add(cleanEmail)) {
                result.add(
                    BroadcastRecipient(
                        email = cleanEmail,
                        username = user.username.trim().removePrefix("@").lowercase(),
                        fullName = user.fullName.trim().ifBlank { user.username.trim() }
                    )
                )
            }
        }
        return result
    }

    fun chunkRecipients(
        recipients: List<BroadcastRecipient>,
        batchSize: Int = DEFAULT_BATCH_SIZE
    ): List<List<BroadcastRecipient>> {
        if (recipients.isEmpty()) return emptyList()
        val safeBatch = batchSize.coerceAtLeast(1)
        return recipients.chunked(safeBatch)
    }

    fun personalizeTemplate(
        template: String,
        fullName: String,
        username: String
    ): String {
        val safeName = fullName.trim().ifBlank { username.trim().ifBlank { "Member" } }
        val safeUsername = username.trim().removePrefix("@").ifBlank { "member" }
        return template
            .replace("{name}", safeName, ignoreCase = true)
            .replace("{username}", "@$safeUsername", ignoreCase = true)
    }

    fun normalizeCtaUrl(rawUrl: String?): String? {
        val trimmed = rawUrl?.trim().orEmpty()
        if (trimmed.isBlank()) return null
        return when {
            trimmed.startsWith("https://", ignoreCase = true) -> trimmed
            trimmed.startsWith("http://", ignoreCase = true) -> trimmed
            trimmed.startsWith("ttps://", ignoreCase = true) -> "h$trimmed"
            trimmed.startsWith("ttp://", ignoreCase = true) -> "h$trimmed"
            trimmed.contains(".") -> "https://$trimmed"
            else -> trimmed
        }
    }
}

@JsonClass(generateAdapter = true)
data class BroadcastRecipient(
    val email: String,
    val username: String = "",
    val fullName: String = ""
)

@JsonClass(generateAdapter = true)
data class BroadcastEmailRequest(
    val subject: String,
    val message: String,
    val ctaLabel: String? = null,
    val ctaUrl: String? = null,
    val adminCode: String? = null,
    val adminUsername: String? = null,
    val recipients: List<BroadcastRecipient>
)

@JsonClass(generateAdapter = true)
data class BroadcastEmailResponse(
    val success: Boolean = false,
    val sentCount: Int = 0,
    val failedCount: Int = 0,
    val message: String = "",
    val error: String? = null
)

class AdminBroadcastClient(
    private val getBaseUrl: () -> String,
    private val client: OkHttpClient = defaultHttpClient()
) {
    companion object {
        private fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(25, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    private val moshi: Moshi = Moshi.Builder()
        .add(KotlinJsonAdapterFactory())
        .build()

    private val reqAdapter = moshi.adapter(BroadcastEmailRequest::class.java)
    private val resAdapter = moshi.adapter(BroadcastEmailResponse::class.java)
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun sendBroadcastBatch(
        subject: String,
        message: String,
        ctaLabel: String? = null,
        ctaUrl: String? = null,
        adminCode: String? = null,
        adminUsername: String? = null,
        recipients: List<BroadcastRecipient>
    ): Result<BroadcastEmailResponse> = withContext(Dispatchers.IO) {
        val cleanSubject = subject.trim()
        val cleanMessage = message.trim()
        if (cleanSubject.isBlank() || cleanMessage.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Subject and message cannot be empty."))
        }
        if (recipients.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("No valid recipient emails provided."))
        }

        val baseUrl = ExternalPaymentGatewayConfig.normalizeBaseUrl(getBaseUrl())
        if (baseUrl.isBlank()) {
            return@withContext Result.failure(IllegalStateException("Backend server URL is not configured."))
        }

        val cleanAdminCode = adminCode?.trim()?.takeIf { it.isNotBlank() }
        val payload = BroadcastEmailRequest(
            subject = cleanSubject,
            message = cleanMessage,
            ctaLabel = ctaLabel?.trim()?.takeIf { it.isNotBlank() },
            ctaUrl = AdminBroadcastConfig.normalizeCtaUrl(ctaUrl),
            adminCode = cleanAdminCode,
            adminUsername = adminUsername?.trim()?.takeIf { it.isNotBlank() },
            recipients = recipients
        )

        val requestBuilder = Request.Builder()
            .url(AdminBroadcastConfig.broadcastEmailUrl(baseUrl))
            .post(reqAdapter.toJson(payload).toRequestBody(jsonMediaType))
            .addHeader("Accept", "application/json")
        if (cleanAdminCode != null) {
            requestBuilder.addHeader("x-admin-code", cleanAdminCode)
        }
        val request = requestBuilder.build()

        try {
            client.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                val parsed = if (rawBody.isNotBlank()) {
                    try {
                        resAdapter.fromJson(rawBody)
                    } catch (_: Exception) {
                        null
                    }
                } else null

                if (response.isSuccessful && parsed?.success == true) {
                    Result.success(parsed)
                } else {
                    val errMsg = parsed?.error?.takeIf { it.isNotBlank() }
                        ?: parsed?.message?.takeIf { it.isNotBlank() }
                        ?: "Failed to send broadcast email (HTTP ${response.code})."
                    Result.failure(Exception(errMsg))
                }
            }
        } catch (e: IOException) {
            Result.failure(Exception("Network error while sending broadcast emails. Check connection.", e))
        } catch (e: Exception) {
            Result.failure(Exception(e.message ?: "Unexpected error sending broadcast emails.", e))
        }
    }
}
