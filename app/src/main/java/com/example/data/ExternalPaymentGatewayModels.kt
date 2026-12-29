package com.example.data

import com.squareup.moshi.FromJson
import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import com.squareup.moshi.ToJson

/**
 * Payment lifecycle state machine for External Nigerian Bank Gateway (Local Deposits 2 / ZLX Pay)
 */
enum class ExternalPaymentStatus {
    @Json(name = "CREATED")
    CREATED,

    @Json(name = "PAYMENT_DETAILS_SHOWN")
    PAYMENT_DETAILS_SHOWN,

    @Json(name = "CUSTOMER_SUBMITTED_PROOF")
    CUSTOMER_SUBMITTED_PROOF,

    @Json(name = "PENDING_REVIEW")
    PENDING_REVIEW,

    @Json(name = "APPROVED")
    APPROVED,

    @Json(name = "INVALID")
    INVALID,

    @Json(name = "EXPIRED")
    EXPIRED;

    val isTerminal: Boolean
        get() = this == APPROVED || this == INVALID || this == EXPIRED

    val isActive: Boolean
        get() = !isTerminal
}

/**
 * Case-insensitive Moshi adapter for ExternalPaymentStatus that maps
 * failed / rejected backend variants safely to INVALID.
 */
class ExternalPaymentStatusAdapter {
    @ToJson
    fun toJson(status: ExternalPaymentStatus): String = status.name

    @FromJson
    fun fromJson(raw: String): ExternalPaymentStatus {
        return when (raw.trim().uppercase()) {
            "CREATED" -> ExternalPaymentStatus.CREATED
            "PAYMENT_DETAILS_SHOWN" -> ExternalPaymentStatus.PAYMENT_DETAILS_SHOWN
            "CUSTOMER_SUBMITTED_PROOF" -> ExternalPaymentStatus.CUSTOMER_SUBMITTED_PROOF
            "PENDING_REVIEW" -> ExternalPaymentStatus.PENDING_REVIEW
            "APPROVED" -> ExternalPaymentStatus.APPROVED
            "INVALID", "REJECTED", "FAILED" -> ExternalPaymentStatus.INVALID
            "EXPIRED" -> ExternalPaymentStatus.EXPIRED
            else -> ExternalPaymentStatus.PAYMENT_DETAILS_SHOWN
        }
    }
}

/**
 * Step 1 Request: Initiate payment session & request official conversion
 */
@JsonClass(generateAdapter = true)
data class CreatePaymentRequest(
    @Json(name = "username") val username: String,
    @Json(name = "user_id") val userId: String,
    @Json(name = "dollar_amount") val dollarAmount: Double,
    @Json(name = "idempotency_key") val idempotencyKey: String
)

/**
 * Step 1 Response: Official conversion and dynamic assigned bank account coordinates
 */
@JsonClass(generateAdapter = true)
data class PaymentResponse(
    @Json(name = "payment_id") val paymentId: String,
    @Json(name = "unique_code") val uniqueCode: String,
    @Json(name = "username") val username: String,
    @Json(name = "dollar_amount") val dollarAmount: Double,
    @Json(name = "exchange_rate") val exchangeRate: Double,
    @Json(name = "naira_amount") val nairaAmount: Double,
    @Json(name = "assigned_bank_name") val assignedBankName: String,
    @Json(name = "assigned_account_number") val assignedAccountNumber: String,
    @Json(name = "assigned_account_name") val assignedAccountName: String,
    @Json(name = "expires_at_timestamp") val expiresAtTimestamp: Long,
    @Json(name = "countdown_seconds") val countdownSeconds: Long = 1800L,
    @Json(name = "status") val status: ExternalPaymentStatus = ExternalPaymentStatus.PAYMENT_DETAILS_SHOWN
)

/**
 * Step 2 Request: Customer submits transfer proof details
 */
@JsonClass(generateAdapter = true)
data class SubmitPaymentProofRequest(
    @Json(name = "payment_id") val paymentId: String,
    @Json(name = "unique_code") val uniqueCode: String,
    @Json(name = "sender_full_name") val senderFullName: String,
    @Json(name = "sender_account_number") val senderAccountNumber: String,
    @Json(name = "sender_bank_name") val senderBankName: String,
    @Json(name = "proof_reference") val proofReference: String = "",
    @Json(name = "proof_image_base64") val proofImageBase64: String? = null
)

/**
 * Step 3 Response: Polling / Status check response
 */
@JsonClass(generateAdapter = true)
data class PaymentStatusResponse(
    @Json(name = "payment_id") val paymentId: String,
    @Json(name = "unique_code") val uniqueCode: String,
    @Json(name = "status") val status: ExternalPaymentStatus,
    @Json(name = "status_message") val statusMessage: String? = null,
    @Json(name = "dollar_amount") val dollarAmount: Double = 0.0,
    @Json(name = "naira_amount") val nairaAmount: Double = 0.0,
    @Json(name = "credited_to_balance") val creditedToBalance: Boolean = false,
    @Json(name = "proof_submitted") val proofSubmitted: Boolean = false,
    @Json(name = "reviewed_at_timestamp") val reviewedAtTimestamp: Long? = null,
    @Json(name = "sender_full_name") val senderFullName: String? = null,
    @Json(name = "sender_name") val senderName: String? = null,
    @Json(name = "sender_account_number") val senderAccountNumber: String? = null,
    @Json(name = "sender_bank_name") val senderBankName: String? = null,
    @Json(name = "proof_reference") val proofReference: String? = null,
    @Json(name = "assigned_bank_name") val assignedBankName: String? = null,
    @Json(name = "assigned_account_number") val assignedAccountNumber: String? = null,
    @Json(name = "assigned_account_name") val assignedAccountName: String? = null
) {
    val resolvedSenderName: String?
        get() = senderFullName?.trim()?.takeIf { it.isNotBlank() }
            ?: senderName?.trim()?.takeIf { it.isNotBlank() }
}

/**
 * Generic API Error Envelope (supports both {"error": "..."} and {"error_code", "message", "details"})
 */
@JsonClass(generateAdapter = true)
data class GatewayApiError(
    @Json(name = "error") val error: String? = null,
    @Json(name = "error_code") val errorCode: String? = null,
    @Json(name = "message") val message: String? = null,
    @Json(name = "details") val details: String? = null
)

// =====================================================================
// Withdrawal Gateway Models (POST /api/v1/withdrawals/create & GET status)
// =====================================================================

enum class ExternalWithdrawalStatus {
    @Json(name = "PENDING_REVIEW")
    PENDING_REVIEW,

    @Json(name = "PROCESSING")
    PROCESSING,

    @Json(name = "APPROVED")
    APPROVED,

    @Json(name = "REJECTED")
    REJECTED,

    @Json(name = "FAILED")
    FAILED;

    val isTerminal: Boolean
        get() = this == APPROVED || this == REJECTED || this == FAILED

    val isFailureOrRejected: Boolean
        get() = this == REJECTED || this == FAILED

    val displayLabel: String
        get() = when (this) {
            PENDING_REVIEW -> "Pending Review"
            PROCESSING -> "Processing"
            APPROVED -> "Approved"
            REJECTED -> "Rejected"
            FAILED -> "Failed"
        }
}

class ExternalWithdrawalStatusAdapter {
    @ToJson
    fun toJson(status: ExternalWithdrawalStatus): String = status.name

    @FromJson
    fun fromJson(raw: String): ExternalWithdrawalStatus {
        return when (raw.trim().uppercase()) {
            "PENDING_REVIEW" -> ExternalWithdrawalStatus.PENDING_REVIEW
            "PROCESSING" -> ExternalWithdrawalStatus.PROCESSING
            "APPROVED", "COMPLETED", "PAID" -> ExternalWithdrawalStatus.APPROVED
            "REJECTED" -> ExternalWithdrawalStatus.REJECTED
            "FAILED" -> ExternalWithdrawalStatus.FAILED
            else -> ExternalWithdrawalStatus.PENDING_REVIEW
        }
    }
}

@JsonClass(generateAdapter = true)
data class CreateWithdrawalRequest(
    @Json(name = "idempotency_key") val idempotencyKey: String,
    @Json(name = "username") val username: String,
    @Json(name = "user_id") val userId: String,
    @Json(name = "channel") val channel: String, // "BANK" or "CRYPTO"
    @Json(name = "gross_dollar_amount") val grossDollarAmount: Double,
    @Json(name = "tax_percentage") val taxPercentage: Double,
    @Json(name = "net_dollar_amount") val netDollarAmount: Double,
    @Json(name = "exchange_rate") val exchangeRate: Double,
    @Json(name = "local_currency_amount") val localCurrencyAmount: Double,
    @Json(name = "local_currency_code") val localCurrencyCode: String,
    @Json(name = "bank_name") val bankName: String? = null,
    @Json(name = "account_number") val accountNumber: String? = null,
    @Json(name = "account_name") val accountName: String? = null,
    @Json(name = "crypto_network") val cryptoNetwork: String? = null,
    @Json(name = "wallet_address") val walletAddress: String? = null,
    @Json(name = "is_auto") val isAuto: Boolean = false
)

@JsonClass(generateAdapter = true)
data class WithdrawalResponse(
    @Json(name = "withdrawal_id") val withdrawalId: String,
    @Json(name = "status") val status: ExternalWithdrawalStatus = ExternalWithdrawalStatus.PENDING_REVIEW,
    @Json(name = "channel") val channel: String = "BANK",
    @Json(name = "gross_dollar_amount") val grossDollarAmount: Double = 0.0,
    @Json(name = "tax_percentage") val taxPercentage: Double = 0.0,
    @Json(name = "net_dollar_amount") val netDollarAmount: Double = 0.0,
    @Json(name = "exchange_rate") val exchangeRate: Double = 0.0,
    @Json(name = "local_currency_amount") val localCurrencyAmount: Double = 0.0,
    @Json(name = "local_currency_code") val localCurrencyCode: String = "NGN",
    @Json(name = "bank_name") val bankName: String? = null,
    @Json(name = "account_number") val accountNumber: String? = null,
    @Json(name = "account_name") val accountName: String? = null,
    @Json(name = "crypto_network") val cryptoNetwork: String? = null,
    @Json(name = "wallet_address") val walletAddress: String? = null,
    @Json(name = "is_auto") val isAuto: Boolean = false,
    @Json(name = "created_at") val createdAt: String? = null,
    @Json(name = "updated_at") val updatedAt: String? = null
)

@JsonClass(generateAdapter = true)
data class WithdrawalStatusResponse(
    @Json(name = "withdrawal_id") val withdrawalId: String,
    @Json(name = "status") val status: ExternalWithdrawalStatus,
    @Json(name = "channel") val channel: String? = null,
    @Json(name = "gross_dollar_amount") val grossDollarAmount: Double = 0.0,
    @Json(name = "tax_percentage") val taxPercentage: Double = 0.0,
    @Json(name = "net_dollar_amount") val netDollarAmount: Double = 0.0,
    @Json(name = "exchange_rate") val exchangeRate: Double = 0.0,
    @Json(name = "local_currency_amount") val localCurrencyAmount: Double = 0.0,
    @Json(name = "local_currency_code") val localCurrencyCode: String? = null,
    @Json(name = "payout_reference") val payoutReference: String? = null,
    @Json(name = "rejection_reason") val rejectionReason: String? = null,
    @Json(name = "created_at") val createdAt: String? = null,
    @Json(name = "updated_at") val updatedAt: String? = null
)
