package com.example.data

data class PasswordStrengthCheck(
    val hasMinLength: Boolean = false,
    val hasUppercase: Boolean = false,
    val hasLowercase: Boolean = false,
    val hasDigit: Boolean = false,
    val hasSpecialChar: Boolean = false
) {
    val isValid: Boolean
        get() = hasMinLength && hasUppercase && hasLowercase && hasDigit
}

object ForgotPasswordHelper {
    const val MIN_PASSWORD_LENGTH = 8

    fun normalizeUsername(raw: String): String =
        raw.trim().removePrefix("@").lowercase()

    fun normalizeFullName(raw: String): String =
        raw.trim().replace(Regex("\\s+"), " ")

    fun matchesFullIdentificationName(
        storedFullName: String,
        enteredFullName: String
    ): Boolean {
        val normalizedStored = normalizeFullName(storedFullName)
        val normalizedEntered = normalizeFullName(enteredFullName)
        if (normalizedStored.isBlank() || normalizedEntered.isBlank()) return false
        return normalizedStored.equals(normalizedEntered, ignoreCase = true)
    }

    /**
     * Masks an email keeping the first 2 characters and the last character before '@',
     * replacing the characters in between with asterisks while preserving the domain.
     * Short local parts (<= 3 chars) are masked safely so the address is never leaked in full.
     */
    fun maskEmailFirstTwoAndLast(email: String): String {
        val trimmed = email.trim()
        val atIdx = trimmed.indexOf('@')
        if (atIdx <= 0 || atIdx >= trimmed.lastIndex) return "***"

        val local = trimmed.substring(0, atIdx)
        val domain = trimmed.substring(atIdx)

        return when {
            local.length >= 4 -> {
                val middleMaskLen = (local.length - 3).coerceAtLeast(3)
                "${local.take(2)}${"*".repeat(middleMaskLen)}${local.last()}$domain"
            }
            local.length == 3 -> {
                "${local.first()}***${local.last()}$domain"
            }
            local.length == 2 -> {
                "${local.first()}***$domain"
            }
            else -> "***$domain"
        }
    }

    fun evaluatePasswordStrength(password: String): PasswordStrengthCheck =
        PasswordStrengthCheck(
            hasMinLength = password.length >= MIN_PASSWORD_LENGTH,
            hasUppercase = password.any { it.isUpperCase() },
            hasLowercase = password.any { it.isLowerCase() },
            hasDigit = password.any { it.isDigit() },
            hasSpecialChar = password.any { !it.isLetterOrDigit() && !it.isWhitespace() }
        )

    fun validateStrongPassword(password: String): String? {
        if (password.isBlank()) {
            return "Please enter a new password."
        }
        if (password != password.trim()) {
            return "Password cannot begin or end with spaces."
        }
        val check = evaluatePasswordStrength(password)
        return when {
            !check.hasMinLength -> "Password must be at least $MIN_PASSWORD_LENGTH characters long."
            !check.hasUppercase -> "Password must include at least one uppercase letter (A-Z)."
            !check.hasLowercase -> "Password must include at least one lowercase letter (a-z)."
            !check.hasDigit -> "Password must include at least one number (0-9)."
            else -> null
        }
    }
}
