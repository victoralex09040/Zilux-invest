package com.example.data

import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

object NetworkTimeoutConfig {
    const val DEFAULT_TIMEOUT_MS: Long = 15_000L
    const val ADMIN_SYNC_TIMEOUT_MS: Long = 90_000L
    const val PULL_REFRESH_GUARD_MS: Long = 16_000L

    const val TIMEOUT_MESSAGE: String =
        "Taking too long to load. Please check your internet connection and try again."

    const val OFFLINE_MESSAGE: String =
        "No internet connection. Please check your connection and try again."

    suspend fun <T> withNetworkTimeout(
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
        timeoutMessage: String = TIMEOUT_MESSAGE,
        block: suspend () -> T
    ): Result<T> {
        return try {
            Result.success(withTimeout(timeoutMs) { block() })
        } catch (_: TimeoutCancellationException) {
            Result.failure(Exception(timeoutMessage))
        }
    }
}
