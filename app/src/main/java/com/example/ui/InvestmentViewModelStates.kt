package com.example.ui

import androidx.compose.ui.graphics.ImageBitmap
import com.example.data.EmailOtpConfig
import com.example.data.SupportConversationMessage
import com.example.data.SupportLookupError
import com.example.data.User
import com.example.data.WithdrawalResponse
import com.example.data.WithdrawalStatusResponse

enum class ConnectionStatus {
    CONNECTED,
    CONNECTING,
    DISCONNECTED
}

sealed class GatewayWithdrawalUiState {
    data object Idle : GatewayWithdrawalUiState()
    data class Submitting(val idempotencyKey: String) : GatewayWithdrawalUiState()
    data class Submitted(
        val response: WithdrawalResponse,
        val statusResponse: WithdrawalStatusResponse? = null,
        val isRefreshingStatus: Boolean = false
    ) : GatewayWithdrawalUiState()
    data class Error(
        val message: String,
        val idempotencyKey: String,
        val isConflict409: Boolean = false
    ) : GatewayWithdrawalUiState()
}

sealed interface AuthState {
    object Idle : AuthState
    object Loading : AuthState
    object Success : AuthState
    data class Error(val message: String) : AuthState
}

data class SuspiciousAccountGroup(
    val ipAddress: String,
    val accounts: List<User>
)

data class EmailOtpChallengeState(
    val purpose: EmailOtpConfig.OtpPurpose,
    val email: String,
    val maskedEmail: String,
    val username: String,
    val fullName: String = "",
    val passwordRaw: String = "",
    val confirmPasswordRaw: String = "",
    val agreedToTerms: Boolean = false,
    val referralCodeUsed: String? = null,
    val rememberMe: Boolean = false,
    val isSending: Boolean = false,
    val isVerifying: Boolean = false,
    val errorMessage: String? = null,
    val infoMessage: String? = null,
    val cooldownUntilMs: Long = 0L
)

enum class ForgotPasswordStep {
    ENTER_USERNAME,
    VERIFY_FULL_NAME,
    VERIFY_FACE,
    VERIFY_OTP,
    SET_NEW_PASSWORD
}

data class ForgotPasswordUiState(
    val isOpen: Boolean = false,
    val step: ForgotPasswordStep = ForgotPasswordStep.ENTER_USERNAME,
    val username: String = "",
    val maskedEmail: String = "",
    val isLoading: Boolean = false,
    val isResendingOtp: Boolean = false,
    val errorMessage: String? = null,
    val infoMessage: String? = null,
    val cooldownUntilMs: Long = 0L,
    val isOtpVerified: Boolean = false,
    val failedFullNameAttempts: Int = 0,
    val expectedFaceSignature: String = "",
    val isFaceVerified: Boolean = false
)

data class BroadcastDispatchState(
    val isSending: Boolean = false,
    val totalRecipients: Int = 0,
    val processedCount: Int = 0,
    val sentCount: Int = 0,
    val failedCount: Int = 0,
    val statusMessage: String? = null,
    val errorMessage: String? = null
)

sealed class SupportMessagePhotoState {
    data object Idle : SupportMessagePhotoState()
    data object Loading : SupportMessagePhotoState()
    data class Loaded(val bitmap: ImageBitmap) : SupportMessagePhotoState()
    data class Failed(val message: String, val isUnauthorized: Boolean = false) : SupportMessagePhotoState()
}

data class SupportConversationsUiState(
    val ticketIdInput: String = "",
    val activeTicketId: String? = null,
    val status: String? = null,
    val topic: String? = null,
    val messages: List<SupportConversationMessage> = emptyList(),
    val nextCursor: String? = null,
    val historyIncomplete: Boolean = false,
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val isSigningInGateway: Boolean = false,
    val gatewaySignInError: String? = null,
    val error: SupportLookupError? = null,
    val paginationError: SupportLookupError? = null,
    val hasGatewaySession: Boolean = false,
    val photoStates: Map<String, SupportMessagePhotoState> = emptyMap()
)

data class PendingGoogleSignUp(
    val email: String,
    val suggestedFullName: String = "",
    val suggestedUsername: String = ""
)
