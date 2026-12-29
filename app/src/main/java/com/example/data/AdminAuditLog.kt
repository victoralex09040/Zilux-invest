package com.example.data

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.UUID

enum class AdminAuditAction(
    val code: String,
    val label: String,
    val category: String
) {
    NAME_UPDATED("NAME_UPDATED", "Name Updated", "ACCOUNTS"),
    PASSWORD_RESET("PASSWORD_RESET", "Password Reset", "SECURITY"),
    PIN_UPDATED("PIN_UPDATED", "Withdrawal PIN Updated", "SECURITY"),
    PIN_CLEARED("PIN_CLEARED", "Withdrawal PIN Cleared", "SECURITY"),
    ADMIN_PERMISSION_CHANGED("ADMIN_PERMISSION_CHANGED", "Admin Access Changed", "SECURITY"),
    USER_DEACTIVATED("USER_DEACTIVATED", "Account Deactivated", "ACCOUNTS"),
    USER_REACTIVATED("USER_REACTIVATED", "Account Reactivated", "ACCOUNTS"),
    TRANSACTION_APPROVED("TRANSACTION_APPROVED", "Transaction Approved", "PAYOUTS"),
    TRANSACTION_REJECTED("TRANSACTION_REJECTED", "Transaction Rejected", "PAYOUTS"),
    MISSION_APPROVED("MISSION_APPROVED", "Mission Approved", "MISSIONS"),
    MISSION_REJECTED("MISSION_REJECTED", "Mission Rejected", "MISSIONS"),
    BALANCE_ADJUSTED("BALANCE_ADJUSTED", "Balance Adjusted", "PAYOUTS"),
    WITHDRAWAL_LOCK_CHANGED("WITHDRAWAL_LOCK_CHANGED", "Withdrawal Lock Changed", "SECURITY"),
    FACE_RESET("FACE_RESET", "Face Verification Reset", "SECURITY"),
    FACE_DUPLICATE_BANNED("FACE_DUPLICATE_BANNED", "Duplicate Face Banned", "SECURITY"),
    FACE_DUPLICATE_FLAGGED("FACE_DUPLICATE_FLAGGED", "Duplicate Face Flagged", "SECURITY"),
    EMAIL_BROADCAST_SENT("EMAIL_BROADCAST_SENT", "Promo Email Sent", "MARKETING");

    companion object {
        fun fromCode(code: String): AdminAuditAction =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: NAME_UPDATED
    }
}

data class AdminAuditEntry(
    val id: String,
    val actor: String,
    val target: String,
    val action: AdminAuditAction,
    val details: String,
    val timestampMs: Long
)

object AdminAuditCodec {
    fun sanitizeDetails(raw: String): String {
        val cleaned = raw
            .replace(Regex("pbkdf2_sha256\\$[^\\s]+", RegexOption.IGNORE_CASE), "[redacted]")
            .replace(Regex("(password|pin)\\s*[:=]\\s*\\S+", RegexOption.IGNORE_CASE), "$1: [redacted]")
            .trim()
        return cleaned.take(280)
    }

    fun encode(entries: List<AdminAuditEntry>): String {
        val arr = JSONArray()
        for (entry in entries) {
            val obj = JSONObject()
            obj.put("id", entry.id)
            obj.put("actor", entry.actor)
            obj.put("target", entry.target)
            obj.put("action", entry.action.code)
            obj.put("details", sanitizeDetails(entry.details))
            obj.put("timestampMs", entry.timestampMs)
            arr.put(obj)
        }
        return arr.toString()
    }

    fun decode(json: String?): List<AdminAuditEntry> {
        if (json.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(json)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id").trim()
                    if (id.isBlank()) continue
                    add(
                        AdminAuditEntry(
                            id = id,
                            actor = obj.optString("actor").ifBlank { "admin" },
                            target = obj.optString("target").ifBlank { "system" },
                            action = AdminAuditAction.fromCode(obj.optString("action")),
                            details = sanitizeDetails(obj.optString("details")),
                            timestampMs = obj.optLong("timestampMs", 0L)
                        )
                    )
                }
            }.sortedByDescending { it.timestampMs }
        }.getOrDefault(emptyList())
    }
}

class AdminAuditLogStore(
    private val readJson: () -> String?,
    private val writeJson: (String) -> Unit,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val maxEntries: Int = MAX_ENTRIES
) {
    fun getAll(): List<AdminAuditEntry> = AdminAuditCodec.decode(readJson())

    fun record(
        actor: String,
        target: String,
        action: AdminAuditAction,
        details: String
    ): AdminAuditEntry {
        val entry = AdminAuditEntry(
            id = "aud_${nowMs()}_${UUID.randomUUID().toString().take(8)}",
            actor = actor.trim().removePrefix("@").lowercase(Locale.US).ifBlank { "admin" },
            target = target.trim().removePrefix("@").lowercase(Locale.US).ifBlank { "system" },
            action = action,
            details = AdminAuditCodec.sanitizeDetails(details),
            timestampMs = nowMs()
        )
        val updated = (listOf(entry) + getAll())
            .distinctBy { it.id }
            .sortedByDescending { it.timestampMs }
            .take(maxEntries)
        writeJson(AdminAuditCodec.encode(updated))
        return entry
    }

    fun mergeRemote(remote: List<AdminAuditEntry>): List<AdminAuditEntry> {
        if (remote.isEmpty()) return getAll()
        val merged = (remote + getAll())
            .distinctBy { it.id }
            .sortedByDescending { it.timestampMs }
            .take(maxEntries)
        writeJson(AdminAuditCodec.encode(merged))
        return merged
    }

    companion object {
        const val MAX_ENTRIES = 250
        const val PREF_KEY = "admin_audit_logs_json"
        val FILTER_CATEGORIES = listOf("ALL", "SECURITY", "ACCOUNTS", "PAYOUTS", "MISSIONS")

        fun filter(
            entries: List<AdminAuditEntry>,
            query: String,
            category: String
        ): List<AdminAuditEntry> {
            val cleanQuery = query.trim().lowercase(Locale.US)
            val cleanCategory = category.trim().uppercase(Locale.US)
            return entries.filter { entry ->
                val matchesCategory = cleanCategory == "ALL" || entry.action.category == cleanCategory
                val matchesQuery = cleanQuery.isEmpty() ||
                    entry.actor.contains(cleanQuery, ignoreCase = true) ||
                    entry.target.contains(cleanQuery, ignoreCase = true) ||
                    entry.action.label.contains(cleanQuery, ignoreCase = true) ||
                    entry.details.contains(cleanQuery, ignoreCase = true)
                matchesCategory && matchesQuery
            }
        }
    }
}
