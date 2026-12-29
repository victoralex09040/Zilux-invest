package com.example.data

import com.squareup.moshi.FromJson
import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import com.squareup.moshi.JsonReader
import com.squareup.moshi.JsonWriter
import com.squareup.moshi.Moshi
import com.squareup.moshi.ToJson
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

object AdminSupportConfig {
    const val PATH_ADMIN_SUPPORT_PREFIX = "/api/admin/support"
    const val PATH_ADMIN_SESSION = "/api/admin/session"

    fun validateTicketId(rawTicketId: String): Result<String> =
        validatePathSegment(rawTicketId, "support ticket ID")

    fun validatePathSegment(rawValue: String, label: String): Result<String> {
        val clean = rawValue.trim()
        if (clean.isBlank()) {
            return Result.failure(IllegalArgumentException("Please enter a valid $label."))
        }
        if (clean.contains('/') || clean.contains('\\') || clean.contains("..")) {
            return Result.failure(IllegalArgumentException("$label contains invalid path characters."))
        }
        if (clean.length > 160) {
            return Result.failure(IllegalArgumentException("$label is too long."))
        }
        return Result.success(clean)
    }

    private fun encodeUrlComponent(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    fun supportConversationUrl(
        rawBaseUrl: String,
        ticketId: String,
        after: String? = null
    ): String {
        val cleanTicket = validateTicketId(ticketId).getOrThrow()
        val base = ExternalPaymentGatewayConfig.normalizeBaseUrl(rawBaseUrl)
        require(base.isNotBlank()) { "Gateway backend URL is not configured." }
        val encodedTicket = encodeUrlComponent(cleanTicket)
        val baseEndpoint = "$base$PATH_ADMIN_SUPPORT_PREFIX/$encodedTicket"
        val cleanAfter = after?.trim()?.takeIf { it.isNotBlank() }
        return if (cleanAfter != null) {
            "$baseEndpoint?after=${encodeUrlComponent(cleanAfter)}"
        } else {
            baseEndpoint
        }
    }

    fun supportPhotoUrl(
        rawBaseUrl: String,
        ticketId: String,
        updateId: String
    ): String {
        val cleanTicket = validateTicketId(ticketId).getOrThrow()
        val cleanUpdateId = validatePathSegment(updateId, "update ID").getOrThrow()
        val base = ExternalPaymentGatewayConfig.normalizeBaseUrl(rawBaseUrl)
        require(base.isNotBlank()) { "Gateway backend URL is not configured." }
        return "$base$PATH_ADMIN_SUPPORT_PREFIX/${encodeUrlComponent(cleanTicket)}/photos/${encodeUrlComponent(cleanUpdateId)}"
    }

    fun adminSessionUrl(rawBaseUrl: String): String {
        val base = ExternalPaymentGatewayConfig.normalizeBaseUrl(rawBaseUrl)
        require(base.isNotBlank()) { "Gateway backend URL is not configured." }
        return "$base$PATH_ADMIN_SESSION"
    }

    fun gatewayAdminSignInUrl(rawBaseUrl: String): String {
        val base = ExternalPaymentGatewayConfig.normalizeBaseUrl(rawBaseUrl)
        return if (base.isBlank()) "" else "$base/admin"
    }

    fun mergeCookieHeaders(vararg cookieStrings: String?): String? {
        val parts = linkedMapOf<String, String>()
        for (raw in cookieStrings) {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isBlank()) continue
            val stripped = if (trimmed.startsWith("Cookie:", ignoreCase = true)) {
                trimmed.substringAfter(':').trim()
            } else {
                trimmed
            }
            for (segment in stripped.split(";")) {
                val pair = segment.trim()
                val eqIdx = pair.indexOf('=')
                if (eqIdx > 0) {
                    val name = pair.substring(0, eqIdx).trim()
                    val value = pair.substring(eqIdx + 1).trim()
                    if (name.isNotBlank()) {
                        parts[name] = value
                    }
                }
            }
        }
        if (parts.isEmpty()) return null
        return parts.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    fun formatTimestamp(ts: SupportTimestamp?): String {
        if (ts == null) return "Unknown time"
        val epochMs = ts.epochMillis ?: parseIsoToEpochMillis(ts.rawText)
        if (epochMs != null && epochMs > 0L) {
            val normalizedMs = if (epochMs < 10_000_000_000L) epochMs * 1000L else epochMs
            val outFmt = SimpleDateFormat("MMM d, yyyy • h:mm:ss a", Locale.getDefault())
            return outFmt.format(Date(normalizedMs))
        }
        return ts.rawText?.takeIf { it.isNotBlank() } ?: "Unknown time"
    }

    private fun parseIsoToEpochMillis(raw: String?): Long? {
        val text = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
        text.toLongOrNull()?.let { return it }

        val normalized = text.replace(Regex("\\.\\d+(Z|[+-]\\d{2}:?\\d{2})$"), "$1")
        val patterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm:ssZ",
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyy-MM-dd'T'HH:mm:ss",
            "yyyy-MM-dd HH:mm:ss"
        )
        for (pattern in patterns) {
            try {
                val fmt = SimpleDateFormat(pattern, Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                }
                val parsed = fmt.parse(normalized)
                if (parsed != null) return parsed.time
            } catch (_: Exception) {
            }
        }
        return null
    }
}

data class SupportTimestamp(
    val rawText: String? = null,
    val epochMillis: Long? = null
)

class SupportTimestampAdapter {
    @ToJson
    fun toJson(writer: JsonWriter, value: SupportTimestamp?) {
        if (value == null) {
            writer.nullValue()
        } else if (value.epochMillis != null) {
            writer.value(value.epochMillis)
        } else {
            writer.value(value.rawText)
        }
    }

    @FromJson
    fun fromJson(reader: JsonReader): SupportTimestamp? {
        return when (reader.peek()) {
            JsonReader.Token.NULL -> {
                reader.nextNull<Unit>()
                null
            }
            JsonReader.Token.NUMBER -> {
                val num = reader.nextDouble().toLong()
                SupportTimestamp(rawText = num.toString(), epochMillis = num)
            }
            JsonReader.Token.STRING -> {
                val str = reader.nextString()
                SupportTimestamp(rawText = str, epochMillis = str.trim().toLongOrNull())
            }
            else -> {
                reader.skipValue()
                null
            }
        }
    }
}

data class AdminGatewaySessionAuth(
    val cookieHeader: String? = null,
    val bearerToken: String? = null
) {
    fun hasCredentials(): Boolean =
        !cookieHeader.isNullOrBlank() || !bearerToken.isNullOrBlank()
}

@JsonClass(generateAdapter = true)
data class SupportTicketSummaryDto(
    val id: String? = null,
    @Json(name = "ticketId") val ticketId: String? = null,
    @Json(name = "ticket_id") val ticketIdSnake: String? = null,
    val status: String? = null,
    val topic: String? = null,
    val subject: String? = null
)

@JsonClass(generateAdapter = true)
data class SupportConversationMessageDto(
    val id: String? = null,
    @Json(name = "messageId") val messageId: String? = null,
    @Json(name = "message_id") val messageIdSnake: String? = null,
    val sender: String? = null,
    @Json(name = "senderName") val senderName: String? = null,
    @Json(name = "senderRole") val senderRole: String? = null,
    val author: String? = null,
    val role: String? = null,
    val from: String? = null,
    val text: String? = null,
    val body: String? = null,
    val message: String? = null,
    val content: String? = null,
    val timestamp: SupportTimestamp? = null,
    @Json(name = "createdAt") val createdAt: SupportTimestamp? = null,
    @Json(name = "created_at") val createdAtSnake: SupportTimestamp? = null,
    @Json(name = "sentAt") val sentAt: SupportTimestamp? = null,
    @Json(name = "deliveryStatus") val deliveryStatus: String? = null,
    @Json(name = "delivery_status") val deliveryStatusSnake: String? = null,
    val status: String? = null,
    @Json(name = "updateId") val updateId: String? = null,
    @Json(name = "update_id") val updateIdSnake: String? = null,
    @Json(name = "hasPhoto") val hasPhoto: Boolean? = null,
    @Json(name = "has_photo") val hasPhotoSnake: Boolean? = null,
    @Json(name = "photoSent") val photoSent: Boolean? = null,
    @Json(name = "photo_sent") val photoSentSnake: Boolean? = null,
    @Json(name = "photoAvailable") val photoAvailable: Boolean? = null,
    @Json(name = "photo_available") val photoAvailableSnake: Boolean? = null,
    @Json(name = "hasImage") val hasImage: Boolean? = null,
    @Json(name = "photoUrl") val photoUrl: String? = null,
    @Json(name = "photo_url") val photoUrlSnake: String? = null,
    @Json(name = "imageUrl") val imageUrl: String? = null,
    @Json(name = "image_url") val imageUrlSnake: String? = null,
    @Json(name = "mediaType") val mediaType: String? = null
)

@JsonClass(generateAdapter = true)
data class SupportConversationResponseDto(
    @Json(name = "ticketId") val ticketId: String? = null,
    @Json(name = "ticket_id") val ticketIdSnake: String? = null,
    val status: String? = null,
    val topic: String? = null,
    val subject: String? = null,
    val ticket: SupportTicketSummaryDto? = null,
    val messages: List<SupportConversationMessageDto> = emptyList(),
    @Json(name = "nextCursor") val nextCursor: String? = null,
    @Json(name = "next_cursor") val nextCursorSnake: String? = null,
    @Json(name = "historyIncomplete") val historyIncomplete: Boolean? = null,
    @Json(name = "history_incomplete") val historyIncompleteSnake: Boolean? = null,
    val error: String? = null,
    val message: String? = null
)

data class SupportConversationMessage(
    val id: String,
    val updateId: String?,
    val sender: String,
    val text: String,
    val formattedTimestamp: String,
    val deliveryStatus: String,
    val photoSent: Boolean,
    val photoAvailable: Boolean = false
)

data class SupportConversationPage(
    val ticketId: String,
    val status: String,
    val topic: String,
    val messages: List<SupportConversationMessage>,
    val nextCursor: String?,
    val historyIncomplete: Boolean
)

sealed class SupportLookupError {
    data class Validation(val message: String) : SupportLookupError()
    data class Unauthorized(val message: String) : SupportLookupError()
    data class MissingTicket(val message: String) : SupportLookupError()
    data class Unavailable(val message: String) : SupportLookupError()
}

sealed class SupportLookupResult {
    data class Success(val page: SupportConversationPage) : SupportLookupResult()
    data class Failure(val error: SupportLookupError) : SupportLookupResult()
}

@JsonClass(generateAdapter = true)
data class AdminSessionRequestDto(
    val key: String
)

@JsonClass(generateAdapter = true)
data class AdminSessionResponseDto(
    val ok: Boolean? = null,
    val authenticated: Boolean? = null,
    val token: String? = null,
    @Json(name = "sessionToken") val sessionToken: String? = null,
    val message: String? = null,
    val error: String? = null
)

sealed class SupportSessionResult {
    data class Success(
        val message: String,
        val bearerToken: String? = null
    ) : SupportSessionResult()

    data class Failure(
        val error: SupportLookupError
    ) : SupportSessionResult()
}

sealed class SupportPhotoResult {
    data class Success(
        val bytes: ByteArray,
        val contentType: String?
    ) : SupportPhotoResult() {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is Success) return false
            return bytes.contentEquals(other.bytes) && contentType == other.contentType
        }

        override fun hashCode(): Int = 31 * bytes.contentHashCode() + (contentType?.hashCode() ?: 0)
    }

    data class Failure(val error: SupportLookupError) : SupportPhotoResult()
}

class AdminSupportClient(
    private val getBaseUrl: () -> String,
    private val getSessionAuth: () -> AdminGatewaySessionAuth = { AdminGatewaySessionAuth() },
    private val onSetCookieReceived: (url: String, setCookies: List<String>) -> Unit = { _, _ -> },
    private val client: OkHttpClient = defaultHttpClient()
) {
    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        private fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .cache(null)
            .connectTimeout(25, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(25, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    private val moshi: Moshi = Moshi.Builder()
        .add(SupportTimestampAdapter())
        .add(KotlinJsonAdapterFactory())
        .build()

    private val sessionRequestAdapter = moshi.adapter(AdminSessionRequestDto::class.java)
    private val sessionResponseAdapter = moshi.adapter(AdminSessionResponseDto::class.java)
    private val responseAdapter = moshi.adapter(SupportConversationResponseDto::class.java)
    private val errorAdapter = moshi.adapter(GatewayApiError::class.java)

    suspend fun createAdminSession(adminKey: String): SupportSessionResult = withContext(Dispatchers.IO) {
        val cleanKey = adminKey.trim()
        if (cleanKey.isBlank()) {
            return@withContext SupportSessionResult.Failure(
                SupportLookupError.Validation("Please enter your gateway admin key.")
            )
        }

        val baseUrl = ExternalPaymentGatewayConfig.normalizeBaseUrl(getBaseUrl())
        if (baseUrl.isBlank()) {
            return@withContext SupportSessionResult.Failure(
                SupportLookupError.Unavailable("Gateway backend URL is not configured.")
            )
        }

        val endpointUrl = try {
            AdminSupportConfig.adminSessionUrl(baseUrl)
        } catch (e: Exception) {
            return@withContext SupportSessionResult.Failure(
                SupportLookupError.Unavailable(e.message ?: "Invalid gateway session endpoint.")
            )
        }

        val payload = sessionRequestAdapter.toJson(AdminSessionRequestDto(key = cleanKey))
        val request = Request.Builder()
            .url(endpointUrl)
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .addHeader("Accept", "application/json")
            .addHeader("Cache-Control", "no-store")
            .addHeader("Pragma", "no-cache")
            .build()

        try {
            client.newCall(request).execute().use { response ->
                val setCookies = response.headers("Set-Cookie")
                if (setCookies.isNotEmpty()) {
                    onSetCookieReceived(baseUrl, setCookies)
                }

                val rawBody = response.body?.string().orEmpty()
                if (response.code == 401 || response.code == 403) {
                    val serverMsg = extractServerErrorMessage(rawBody)
                        ?: "Invalid gateway admin key or unauthorized access (HTTP ${response.code})."
                    return@withContext SupportSessionResult.Failure(
                        SupportLookupError.Unauthorized(serverMsg)
                    )
                }

                if (response.code == 400 || response.code == 422) {
                    val serverMsg = extractServerErrorMessage(rawBody)
                        ?: "Gateway rejected the admin key format (HTTP ${response.code})."
                    return@withContext SupportSessionResult.Failure(
                        SupportLookupError.Validation(serverMsg)
                    )
                }

                if (!response.isSuccessful) {
                    val serverMsg = extractServerErrorMessage(rawBody)
                        ?: "Gateway sign-in unavailable (HTTP ${response.code}). Please try again shortly."
                    return@withContext SupportSessionResult.Failure(
                        SupportLookupError.Unavailable(serverMsg)
                    )
                }

                val dto = if (rawBody.isNotBlank()) {
                    try {
                        sessionResponseAdapter.fromJson(rawBody)
                    } catch (_: Exception) {
                        null
                    }
                } else {
                    null
                }

                if (dto?.ok == false || dto?.authenticated == false) {
                    val serverMsg = extractServerErrorMessage(rawBody)
                        ?: "Gateway admin authentication was rejected."
                    return@withContext SupportSessionResult.Failure(
                        SupportLookupError.Unauthorized(serverMsg)
                    )
                }

                val token = dto?.token?.takeIf { it.isNotBlank() }
                    ?: dto?.sessionToken?.takeIf { it.isNotBlank() }

                val successMsg = dto?.message?.takeIf { it.isNotBlank() }
                    ?: "Gateway admin session established."

                SupportSessionResult.Success(
                    message = successMsg,
                    bearerToken = token
                )
            }
        } catch (_: IOException) {
            SupportSessionResult.Failure(
                SupportLookupError.Unavailable("Unable to reach the gateway server. Check your internet connection and retry.")
            )
        } catch (_: Exception) {
            SupportSessionResult.Failure(
                SupportLookupError.Unavailable("Unexpected error authenticating with the gateway.")
            )
        }
    }

    suspend fun getTicketConversation(
        ticketId: String,
        after: String? = null
    ): SupportLookupResult = withContext(Dispatchers.IO) {
        val validTicketResult = AdminSupportConfig.validateTicketId(ticketId)
        val cleanTicketId = validTicketResult.getOrElse { err ->
            return@withContext SupportLookupResult.Failure(
                SupportLookupError.Validation(err.message ?: "Invalid support ticket ID.")
            )
        }

        val baseUrl = ExternalPaymentGatewayConfig.normalizeBaseUrl(getBaseUrl())
        if (baseUrl.isBlank()) {
            return@withContext SupportLookupResult.Failure(
                SupportLookupError.Unavailable("Gateway backend URL is not configured.")
            )
        }

        val endpointUrl = try {
            AdminSupportConfig.supportConversationUrl(baseUrl, cleanTicketId, after)
        } catch (e: Exception) {
            return@withContext SupportLookupResult.Failure(
                SupportLookupError.Validation(e.message ?: "Invalid ticket lookup request.")
            )
        }

        val sessionAuth = getSessionAuth()
        val reqBuilder = Request.Builder()
            .url(endpointUrl)
            .get()
            .addHeader("Accept", "application/json")
            .addHeader("Cache-Control", "no-store")
            .addHeader("Pragma", "no-cache")

        sessionAuth.cookieHeader?.trim()?.takeIf { it.isNotBlank() }?.let { cookie ->
            reqBuilder.addHeader("Cookie", cookie)
        }
        sessionAuth.bearerToken?.trim()?.takeIf { it.isNotBlank() }?.let { token ->
            reqBuilder.addHeader("Authorization", "Bearer $token")
        }

        try {
            client.newCall(reqBuilder.build()).execute().use { response ->
                val setCookies = response.headers("Set-Cookie")
                if (setCookies.isNotEmpty()) {
                    onSetCookieReceived(baseUrl, setCookies)
                }

                val rawBody = response.body?.string().orEmpty()
                if (response.code == 401 || response.code == 403) {
                    val serverMsg = extractServerErrorMessage(rawBody)
                        ?: "Admin gateway session is unauthorized or expired (HTTP ${response.code}). Please sign in with your gateway admin session."
                    return@withContext SupportLookupResult.Failure(
                        SupportLookupError.Unauthorized(serverMsg)
                    )
                }

                if (response.code == 404) {
                    val serverMsg = extractServerErrorMessage(rawBody)
                        ?: "Ticket \"$cleanTicketId\" was not found on the gateway."
                    return@withContext SupportLookupResult.Failure(
                        SupportLookupError.MissingTicket(serverMsg)
                    )
                }

                if (!response.isSuccessful) {
                    val serverMsg = extractServerErrorMessage(rawBody)
                        ?: "Support service unavailable (HTTP ${response.code}). Please try again shortly."
                    return@withContext SupportLookupResult.Failure(
                        SupportLookupError.Unavailable(serverMsg)
                    )
                }

                val dto = if (rawBody.isNotBlank()) {
                    try {
                        responseAdapter.fromJson(rawBody)
                    } catch (_: Exception) {
                        null
                    }
                } else {
                    null
                }

                if (dto == null) {
                    return@withContext SupportLookupResult.Failure(
                        SupportLookupError.Unavailable("Gateway returned an unreadable support conversation response.")
                    )
                }

                val resolvedTicketId = dto.ticketId?.takeIf { it.isNotBlank() }
                    ?: dto.ticketIdSnake?.takeIf { it.isNotBlank() }
                    ?: dto.ticket?.ticketId?.takeIf { it.isNotBlank() }
                    ?: dto.ticket?.ticketIdSnake?.takeIf { it.isNotBlank() }
                    ?: dto.ticket?.id?.takeIf { it.isNotBlank() }
                    ?: cleanTicketId

                val resolvedStatus = dto.status?.takeIf { it.isNotBlank() }
                    ?: dto.ticket?.status?.takeIf { it.isNotBlank() }
                    ?: "UNKNOWN"

                val resolvedTopic = dto.topic?.takeIf { it.isNotBlank() }
                    ?: dto.subject?.takeIf { it.isNotBlank() }
                    ?: dto.ticket?.topic?.takeIf { it.isNotBlank() }
                    ?: dto.ticket?.subject?.takeIf { it.isNotBlank() }
                    ?: "General Support"

                val mappedMessages = dto.messages.mapIndexed { idx, msg ->
                    val resolvedId = msg.id?.takeIf { it.isNotBlank() }
                        ?: msg.messageId?.takeIf { it.isNotBlank() }
                        ?: msg.messageIdSnake?.takeIf { it.isNotBlank() }
                        ?: "msg_${after.orEmpty()}_$idx"

                    val resolvedSender = msg.sender?.takeIf { it.isNotBlank() }
                        ?: msg.senderName?.takeIf { it.isNotBlank() }
                        ?: msg.author?.takeIf { it.isNotBlank() }
                        ?: msg.from?.takeIf { it.isNotBlank() }
                        ?: msg.senderRole?.takeIf { it.isNotBlank() }
                        ?: msg.role?.takeIf { it.isNotBlank() }
                        ?: "Unknown"

                    val resolvedText = msg.text?.takeIf { it.isNotBlank() }
                        ?: msg.body?.takeIf { it.isNotBlank() }
                        ?: msg.message?.takeIf { it.isNotBlank() }
                        ?: msg.content?.takeIf { it.isNotBlank() }
                        ?: ""

                    val resolvedTs = msg.timestamp
                        ?: msg.createdAt
                        ?: msg.createdAtSnake
                        ?: msg.sentAt

                    val resolvedDelivery = msg.deliveryStatus?.takeIf { it.isNotBlank() }
                        ?: msg.deliveryStatusSnake?.takeIf { it.isNotBlank() }
                        ?: msg.status?.takeIf { it.isNotBlank() }
                        ?: "UNKNOWN"

                    val resolvedUpdateId = msg.updateId?.takeIf { it.isNotBlank() }
                        ?: msg.updateIdSnake?.takeIf { it.isNotBlank() }
                        ?: msg.id?.takeIf { it.isNotBlank() }
                        ?: msg.messageId?.takeIf { it.isNotBlank() }
                        ?: msg.messageIdSnake?.takeIf { it.isNotBlank() }

                    val resolvedPhotoAvailable = msg.photoAvailable
                        ?: msg.photoAvailableSnake
                        ?: false

                    val hasMediaUrl = listOf(
                        msg.photoUrl,
                        msg.photoUrlSnake,
                        msg.imageUrl,
                        msg.imageUrlSnake
                    ).any { !it.isNullOrBlank() }

                    val isPhoto = msg.hasPhoto
                        ?: msg.hasPhotoSnake
                        ?: msg.photoSent
                        ?: msg.photoSentSnake
                        ?: msg.hasImage
                        ?: (resolvedPhotoAvailable || hasMediaUrl || (msg.mediaType?.contains("image", ignoreCase = true) == true))

                    SupportConversationMessage(
                        id = resolvedId,
                        updateId = resolvedUpdateId,
                        sender = resolvedSender,
                        text = resolvedText,
                        formattedTimestamp = AdminSupportConfig.formatTimestamp(resolvedTs),
                        deliveryStatus = resolvedDelivery,
                        photoSent = isPhoto,
                        photoAvailable = resolvedPhotoAvailable
                    )
                }

                val resolvedNextCursor = dto.nextCursor?.takeIf { it.isNotBlank() }
                    ?: dto.nextCursorSnake?.takeIf { it.isNotBlank() }

                val resolvedIncomplete = dto.historyIncomplete
                    ?: dto.historyIncompleteSnake
                    ?: false

                SupportLookupResult.Success(
                    SupportConversationPage(
                        ticketId = resolvedTicketId,
                        status = resolvedStatus,
                        topic = resolvedTopic,
                        messages = mappedMessages,
                        nextCursor = resolvedNextCursor,
                        historyIncomplete = resolvedIncomplete
                    )
                )
            }
        } catch (e: IOException) {
            SupportLookupResult.Failure(
                SupportLookupError.Unavailable("Unable to reach the gateway server. Check your internet connection and retry.")
            )
        } catch (e: Exception) {
            SupportLookupResult.Failure(
                SupportLookupError.Unavailable(e.message ?: "Unexpected error retrieving support conversation.")
            )
        }
    }

    suspend fun getSupportMessagePhoto(
        ticketId: String,
        updateId: String
    ): SupportPhotoResult = withContext(Dispatchers.IO) {
        val cleanTicketId = AdminSupportConfig.validateTicketId(ticketId).getOrElse { err ->
            return@withContext SupportPhotoResult.Failure(
                SupportLookupError.Validation(err.message ?: "Invalid support ticket ID.")
            )
        }
        val cleanUpdateId = AdminSupportConfig.validatePathSegment(updateId, "update ID").getOrElse { err ->
            return@withContext SupportPhotoResult.Failure(
                SupportLookupError.Validation(err.message ?: "Invalid update ID.")
            )
        }

        val baseUrl = ExternalPaymentGatewayConfig.normalizeBaseUrl(getBaseUrl())
        if (baseUrl.isBlank()) {
            return@withContext SupportPhotoResult.Failure(
                SupportLookupError.Unavailable("Gateway backend URL is not configured.")
            )
        }

        val endpointUrl = try {
            AdminSupportConfig.supportPhotoUrl(baseUrl, cleanTicketId, cleanUpdateId)
        } catch (e: Exception) {
            return@withContext SupportPhotoResult.Failure(
                SupportLookupError.Validation(e.message ?: "Invalid photo lookup request.")
            )
        }

        val sessionAuth = getSessionAuth()
        val reqBuilder = Request.Builder()
            .url(endpointUrl)
            .get()
            .addHeader("Accept", "image/*")
            .addHeader("Cache-Control", "no-store")
            .addHeader("Pragma", "no-cache")

        sessionAuth.cookieHeader?.trim()?.takeIf { it.isNotBlank() }?.let { cookie ->
            reqBuilder.addHeader("Cookie", cookie)
        }
        sessionAuth.bearerToken?.trim()?.takeIf { it.isNotBlank() }?.let { token ->
            reqBuilder.addHeader("Authorization", "Bearer $token")
        }

        try {
            client.newCall(reqBuilder.build()).execute().use { response ->
                val setCookies = response.headers("Set-Cookie")
                if (setCookies.isNotEmpty()) {
                    onSetCookieReceived(baseUrl, setCookies)
                }

                if (response.code == 401 || response.code == 403) {
                    val errText = response.body?.string().orEmpty()
                    val serverMsg = extractServerErrorMessage(errText)
                        ?: "Admin gateway session is unauthorized or expired (HTTP ${response.code})."
                    return@withContext SupportPhotoResult.Failure(
                        SupportLookupError.Unauthorized(serverMsg)
                    )
                }

                if (response.code == 404) {
                    val errText = response.body?.string().orEmpty()
                    val serverMsg = extractServerErrorMessage(errText)
                        ?: "Photo is unavailable (HTTP 404)."
                    return@withContext SupportPhotoResult.Failure(
                        SupportLookupError.MissingTicket(serverMsg)
                    )
                }

                if (!response.isSuccessful) {
                    val errText = response.body?.string().orEmpty()
                    val serverMsg = extractServerErrorMessage(errText)
                        ?: "Photo unavailable (HTTP ${response.code})."
                    return@withContext SupportPhotoResult.Failure(
                        SupportLookupError.Unavailable(serverMsg)
                    )
                }

                val contentType = response.header("Content-Type")?.trim()
                if (contentType != null &&
                    contentType.contains("json", ignoreCase = true)
                ) {
                    val errText = response.body?.string().orEmpty()
                    val serverMsg = extractServerErrorMessage(errText)
                        ?: "Photo is unavailable."
                    return@withContext SupportPhotoResult.Failure(
                        SupportLookupError.Unavailable(serverMsg)
                    )
                }

                val body = response.body
                val bytes = body?.bytes() ?: ByteArray(0)
                if (bytes.isEmpty()) {
                    return@withContext SupportPhotoResult.Failure(
                        SupportLookupError.Unavailable("Gateway returned an empty image.")
                    )
                }
                if (bytes.size > 10 * 1024 * 1024) {
                    return@withContext SupportPhotoResult.Failure(
                        SupportLookupError.Unavailable("Photo exceeds maximum preview size limit.")
                    )
                }

                SupportPhotoResult.Success(
                    bytes = bytes,
                    contentType = contentType
                )
            }
        } catch (_: IOException) {
            SupportPhotoResult.Failure(
                SupportLookupError.Unavailable("Photo unavailable right now. Check your connection and retry.")
            )
        } catch (e: Exception) {
            SupportPhotoResult.Failure(
                SupportLookupError.Unavailable(e.message ?: "Photo unavailable.")
            )
        }
    }

    private fun extractServerErrorMessage(rawBody: String): String? {
        if (!rawBody.trimStart().startsWith("{")) return null
        return try {
            val err = errorAdapter.fromJson(rawBody)
            listOfNotNull(
                err?.message?.takeIf { it.isNotBlank() },
                err?.error?.takeIf { it.isNotBlank() },
                err?.details?.takeIf { it.isNotBlank() }
            ).firstOrNull()
        } catch (_: Exception) {
            null
        }
    }
}
