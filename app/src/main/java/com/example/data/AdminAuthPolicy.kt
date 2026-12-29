package com.example.data

import java.util.Locale
import kotlin.math.ceil

/**
 * Single source of truth for admin role checks.
 * Never grants admin access by substring matching (e.g. username containing "admin").
 */
object AdminAuthPolicy {
    const val PRIMARY_ADMIN_EMAIL: String = "victoralex09040@gmail.com"
    const val DEFAULT_ADMIN_ACCESS_CODE: String = "791379"

    val DEFAULT_ADMIN_EMAILS: Set<String> = setOf(
        PRIMARY_ADMIN_EMAIL
    )

    private val PLACEHOLDER_ADMIN_EMAILS: Set<String> = setOf(
        "admin@zelox.com",
        "no_email@zelox.net"
    )

    fun isPlaceholderAdminEmail(email: String?): Boolean {
        val clean = email?.trim()?.lowercase(Locale.US).orEmpty()
        if (clean.isBlank()) return true
        if (clean in PLACEHOLDER_ADMIN_EMAILS) return true
        if (clean.endsWith("@zelox.com") || clean.endsWith("@zelox.net")) return true
        return false
    }

    fun resolveAdminEmail(existingEmail: String?, fallbackEmail: String = PRIMARY_ADMIN_EMAIL): String {
        val cleanFallback = fallbackEmail.trim().lowercase(Locale.US)
        return if (isPlaceholderAdminEmail(existingEmail)) {
            cleanFallback
        } else {
            existingEmail!!.trim().lowercase(Locale.US)
        }
    }

    fun isVerifiedAdminEmail(email: String?, isEmailVerified: Boolean): Boolean {
        if (!isEmailVerified || email.isNullOrBlank()) return false
        return email.trim().lowercase(Locale.US) in DEFAULT_ADMIN_EMAILS
    }

    fun isAdminAccountUsername(
        username: String?,
        explicitAuthorizedUsernames: Collection<String>
    ): Boolean {
        if (username.isNullOrBlank()) return false
        val clean = username.trim().removePrefix("@").lowercase(Locale.US)
        if (clean == "admin") return true
        return explicitAuthorizedUsernames.any {
            it.trim().removePrefix("@").lowercase(Locale.US) == clean && clean.isNotEmpty()
        }
    }

    fun isUserAdminAuthorized(
        username: String?,
        explicitAuthorizedUsernames: Collection<String>,
        firebaseAuthEmail: String? = null,
        isFirebaseEmailVerified: Boolean = false
    ): Boolean {
        if (isVerifiedAdminEmail(firebaseAuthEmail, isFirebaseEmailVerified)) {
            return true
        }
        return isAdminAccountUsername(username, explicitAuthorizedUsernames)
    }
}

/**
 * Persistent rate-limiting & 5-attempt lockout guard for sign-in, forgot-password lookups,
 * and withdrawal PIN verification.
 */
class AuthRateLimiter(
    private val readString: (String) -> String?,
    private val writeString: (String, String?) -> Unit,
    private val nowMs: () -> Long = { System.currentTimeMillis() }
) {
    enum class Scope(val keyPrefix: String) {
        LOGIN("login"),
        FORGOT_PASSWORD("forgot_pw"),
        PIN_CHECK("pin_check")
    }

    data class AttemptState(
        val failedAttempts: Int = 0,
        val lockoutUntilMs: Long = 0L,
        val lockoutTier: Int = 0,
        val lastAttemptMs: Long = 0L
    )

    data class GateCheck(
        val allowed: Boolean,
        val remainingLockSeconds: Long = 0L,
        val message: String? = null
    )

    data class FailureOutcome(
        val lockedOut: Boolean,
        val remainingAttempts: Int,
        val remainingLockSeconds: Long,
        val message: String
    )

    private fun storageKey(scope: Scope, identifier: String): String {
        val cleanId = identifier.trim().removePrefix("@").lowercase(Locale.US)
            .ifBlank { "__global__" }
        return "rate_limit_${scope.keyPrefix}_$cleanId"
    }

    private fun readState(scope: Scope, identifier: String): AttemptState {
        val raw = readString(storageKey(scope, identifier)) ?: return AttemptState()
        val parts = raw.split("|")
        if (parts.size != 4) return AttemptState()
        return AttemptState(
            failedAttempts = parts[0].toIntOrNull()?.coerceAtLeast(0) ?: 0,
            lockoutUntilMs = parts[1].toLongOrNull()?.coerceAtLeast(0L) ?: 0L,
            lockoutTier = parts[2].toIntOrNull()?.coerceAtLeast(0) ?: 0,
            lastAttemptMs = parts[3].toLongOrNull()?.coerceAtLeast(0L) ?: 0L
        )
    }

    private fun writeState(scope: Scope, identifier: String, state: AttemptState) {
        val key = storageKey(scope, identifier)
        if (state.failedAttempts == 0 && state.lockoutUntilMs == 0L && state.lockoutTier == 0 && state.lastAttemptMs == 0L) {
            writeString(key, null)
        } else {
            writeString(
                key,
                "${state.failedAttempts}|${state.lockoutUntilMs}|${state.lockoutTier}|${state.lastAttemptMs}"
            )
        }
    }

    fun checkAllowed(scope: Scope, identifier: String): GateCheck {
        val now = nowMs()
        val state = readState(scope, identifier)
        if (state.lockoutUntilMs > now) {
            val remainingSec = ceil((state.lockoutUntilMs - now) / 1000.0).toLong().coerceAtLeast(1L)
            return GateCheck(
                allowed = false,
                remainingLockSeconds = remainingSec,
                message = "Too many wrong attempts. Please wait ${formatCountdown(remainingSec)} before trying again."
            )
        }
        val sinceLast = now - state.lastAttemptMs
        if (state.lastAttemptMs > 0L && sinceLast in 0 until THROTTLE_COOLDOWN_MS) {
            val waitSec = ceil((THROTTLE_COOLDOWN_MS - sinceLast) / 1000.0).toLong().coerceAtLeast(1L)
            return GateCheck(
                allowed = false,
                remainingLockSeconds = waitSec,
                message = "Please wait a moment before trying again."
            )
        }
        return GateCheck(allowed = true)
    }

    fun recordAttemptStarted(scope: Scope, identifier: String) {
        val current = readState(scope, identifier)
        writeState(scope, identifier, current.copy(lastAttemptMs = nowMs()))
    }

    fun recordFailure(
        scope: Scope,
        identifier: String,
        actionLabel: String = "details"
    ): FailureOutcome {
        val now = nowMs()
        val current = readState(scope, identifier)
        val baseFailures = if (current.lockoutUntilMs in 1..now) 0 else current.failedAttempts
        val newFailures = baseFailures + 1

        return if (newFailures >= MAX_FAILED_ATTEMPTS) {
            val newTier = (current.lockoutTier + 1).coerceAtMost(LOCKOUT_STEPS_MS.size)
            val durationMs = LOCKOUT_STEPS_MS[newTier - 1]
            val until = now + durationMs
            writeState(
                scope,
                identifier,
                AttemptState(
                    failedAttempts = newFailures,
                    lockoutUntilMs = until,
                    lockoutTier = newTier,
                    lastAttemptMs = now
                )
            )
            val secs = ceil(durationMs / 1000.0).toLong()
            FailureOutcome(
                lockedOut = true,
                remainingAttempts = 0,
                remainingLockSeconds = secs,
                message = "Too many wrong attempts. This account is locked for ${formatCountdown(secs)} to keep it safe."
            )
        } else {
            val remaining = MAX_FAILED_ATTEMPTS - newFailures
            writeState(
                scope,
                identifier,
                current.copy(
                    failedAttempts = newFailures,
                    lockoutUntilMs = 0L,
                    lastAttemptMs = now
                )
            )
            val triesWord = if (remaining == 1) "try" else "tries"
            FailureOutcome(
                lockedOut = false,
                remainingAttempts = remaining,
                remainingLockSeconds = 0L,
                message = "Incorrect $actionLabel. $remaining $triesWord left before a short lock."
            )
        }
    }

    fun recordSuccess(scope: Scope, identifier: String) {
        writeState(scope, identifier, AttemptState())
    }

    fun getRemainingLockSeconds(scope: Scope, identifier: String): Long {
        val now = nowMs()
        val state = readState(scope, identifier)
        if (state.lockoutUntilMs <= now) return 0L
        return ceil((state.lockoutUntilMs - now) / 1000.0).toLong().coerceAtLeast(1L)
    }

    companion object {
        const val MAX_FAILED_ATTEMPTS = 5
        const val THROTTLE_COOLDOWN_MS = 1_500L
        val LOCKOUT_STEPS_MS: LongArray = longArrayOf(
            5 * 60 * 1_000L,   // 5 min
            15 * 60 * 1_000L,  // 15 min
            30 * 60 * 1_000L,  // 30 min
            60 * 60 * 1_000L   // 60 min
        )

        fun formatCountdown(totalSeconds: Long): String {
            val clamped = totalSeconds.coerceAtLeast(0L)
            val mins = clamped / 60L
            val secs = clamped % 60L
            return String.format(Locale.US, "%02d:%02d", mins, secs)
        }
    }
}
