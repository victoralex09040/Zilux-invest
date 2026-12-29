package com.example.data

object WithdrawalProfilePolicy {

    const val REAL_NAME_VALIDATION_ERROR: String =
        "Please enter your real first and last name (letters only, no numbers or symbols) as shown on your bank account."

    const val NAME_LOCKED_ERROR: String =
        "Your account name is locked because a withdrawal was already made after linking your bank account. Please contact customer service to change it."

    private val NON_LOCKING_WITHDRAWAL_STATUSES = setOf("REJECTED", "FAILED", "DECLINED")

    fun isValidWithdrawalPin(pin: String): Boolean {
        val clean = pin.trim()
        return clean.length in 4..6 && clean.all { it.isDigit() }
    }

    fun isValidNubanAccount(accountNumber: String): Boolean {
        val digits = accountNumber.filter { it.isDigit() }
        return digits.length == 10
    }

    fun normalizeAccountHolderName(fullName: String): String {
        return fullName.trim().replace(Regex("\\s+"), " ")
    }

    fun hasValidAccountHolderName(fullName: String): Boolean {
        val normalized = normalizeAccountHolderName(fullName)
        if (normalized.length < 4) return false
        if (normalized.any { it.isDigit() }) return false
        if (normalized.any { ch -> !(ch.isLetter() || ch == ' ' || ch == '-' || ch == '\'' || ch == '.') }) {
            return false
        }
        val words = normalized.split(' ').filter { it.isNotBlank() }
        if (words.size < 2) return false
        return words.all { word ->
            word.any { it.isLetter() }
        }
    }

    fun hasCompletedWithdrawalPin(user: User?): Boolean {
        if (user == null) return false
        return isValidWithdrawalPin(user.withdrawalPin)
    }

    fun hasCompletedBankDetails(user: User?): Boolean {
        if (user == null) return false
        return !user.boundBankName.isNullOrBlank() &&
            isValidNubanAccount(user.boundBankAccount.orEmpty())
    }

    /**
     * Locks self-service full-name edits once a user has successfully linked a bank account
     * and submitted a withdrawal afterward (pending or approved). Rejected/failed withdrawals
     * do not lock so a typo-rejected attempt never traps the user.
     */
    fun isFullNameLockedByWithdrawal(
        user: User?,
        transactions: List<InvestmentTransaction>
    ): Boolean {
        if (user == null) return false
        if (user.username.trim().equals("admin", ignoreCase = true)) return false
        if (!hasCompletedBankDetails(user)) return false
        val targetUsername = user.username.trim().lowercase()
        val qualifyingWithdrawals = transactions.filter { tx ->
            tx.username.trim().lowercase() == targetUsername &&
                tx.type.equals("WITHDRAWAL", ignoreCase = true) &&
                tx.status.trim().uppercase() !in NON_LOCKING_WITHDRAWAL_STATUSES
        }
        return if (user.bankBoundAt > 0L) {
            qualifyingWithdrawals.any { it.timestamp >= user.bankBoundAt }
        } else {
            qualifyingWithdrawals.isNotEmpty()
        }
    }

    fun requiresMandatoryPayoutSetup(user: User?): Boolean {
        if (user == null) return false
        if (user.username.trim().lowercase() == "admin") return false
        return !hasCompletedWithdrawalPin(user) || !hasCompletedBankDetails(user)
    }
}
