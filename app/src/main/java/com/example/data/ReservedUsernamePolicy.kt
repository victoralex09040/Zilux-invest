package com.example.data

/**
 * Validates new account usernames and blocks privileged, brand, or support impersonation names.
 */
object ReservedUsernamePolicy {
    const val MIN_LENGTH = 3
    const val MAX_LENGTH = 24

    private val USERNAME_REGEX = Regex("^[a-z][a-z0-9._]*[a-z0-9]$")

    private val RESERVED_EXACT: Set<String> = setOf(
        "admin",
        "administrator",
        "superadmin",
        "superuser",
        "root",
        "system",
        "owner",
        "zelox",
        "zeloxapp",
        "zeloxofficial",
        "zeloxsupport",
        "support",
        "helpdesk",
        "customerservice",
        "customer_service",
        "customer.service",
        "staff",
        "moderator",
        "mod",
        "official",
        "security",
        "finance",
        "payout",
        "payouts",
        "treasury",
        "noreply",
        "info",
        "contact",
        "billing",
        "compliance",
        "team",
        "global",
        "null",
        "undefined"
    )

    private val BLOCKED_SUBSTRINGS: List<String> = listOf(
        "admin",
        "superadmin",
        "zeloxsupport",
        "zeloxofficial",
        "zeloxteam",
        "customerservice",
        "helpdesk"
    )

    fun normalize(raw: String): String =
        raw.trim().removePrefix("@").lowercase()

    fun isReserved(raw: String): Boolean {
        val clean = normalize(raw)
        if (clean.isEmpty()) return false
        val collapsed = clean.replace(".", "").replace("_", "")
        if (clean in RESERVED_EXACT || collapsed in RESERVED_EXACT) return true
        return BLOCKED_SUBSTRINGS.any { token ->
            clean.contains(token) || collapsed.contains(token)
        }
    }

    /**
     * Returns a plain-language error message if the username is invalid or reserved, or null if OK.
     */
    fun validateNewUsername(raw: String): String? {
        val clean = normalize(raw)
        if (clean.isBlank()) return "Please choose a username."
        if (clean.length < MIN_LENGTH) {
            return "Username must be at least $MIN_LENGTH characters long."
        }
        if (clean.length > MAX_LENGTH) {
            return "Username must be $MAX_LENGTH characters or fewer."
        }
        if (!USERNAME_REGEX.matches(clean) || clean.contains("..") || clean.contains("__")) {
            return "Username must start with a letter and use only letters, numbers, dots, or underscores."
        }
        if (isReserved(clean)) {
            return "That username is reserved and cannot be used. Please choose a different username."
        }
        return null
    }
}
