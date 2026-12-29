package com.example.data

import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import java.util.Locale
import java.util.UUID

enum class WithdrawalAlertSource(val code: String) {
    LIVE("LIVE"),
    HISTORICAL("HISTORICAL");

    companion object {
        fun fromCode(raw: String?): WithdrawalAlertSource {
            return if (raw.equals(HISTORICAL.code, ignoreCase = true)) HISTORICAL else LIVE
        }
    }
}

@JsonClass(generateAdapter = true)
data class WithdrawalAlertRecord(
    val id: String,
    val maskedUsername: String,
    val amount: Double,
    val source: String = WithdrawalAlertSource.LIVE.code,
    val timestamp: Long = System.currentTimeMillis()
)

@JsonClass(generateAdapter = true)
data class HistoricalWithdrawalEntry(
    val id: String = "HIST_${UUID.randomUUID().toString().take(8).uppercase(Locale.US)}",
    val username: String,
    val maskedUsername: String,
    val amount: Double,
    val createdAt: Long = System.currentTimeMillis()
)

object WithdrawalAlertCodec {
    const val SETTING_GLOBAL_FEED = "global_withdrawal_alerts_feed"
    const val SETTING_HISTORICAL_WITHDRAWALS = "admin_historical_withdrawals"
    const val PREF_SHOW_WITHDRAWAL_TICKER = "show_dashboard_withdrawal_ticker"
    const val MAX_FEED_ITEMS = 250

    private val moshi: Moshi = Moshi.Builder()
        .add(KotlinJsonAdapterFactory())
        .build()

    private val alertListType = Types.newParameterizedType(List::class.java, WithdrawalAlertRecord::class.java)
    private val alertListAdapter = moshi.adapter<List<WithdrawalAlertRecord>>(alertListType)

    private val historicalListType = Types.newParameterizedType(List::class.java, HistoricalWithdrawalEntry::class.java)
    private val historicalListAdapter = moshi.adapter<List<HistoricalWithdrawalEntry>>(historicalListType)

    fun maskUsername(rawUsername: String): String {
        val clean = rawUsername.trim().removePrefix("@").trim()
        if (clean.isBlank()) return "@us***"
        if (clean.contains("*")) {
            val normalized = clean.replace(Regex("\\s+"), "")
            return "@$normalized"
        }
        return when (clean.length) {
            1 -> "@${clean}***"
            2 -> "@${clean}***"
            3, 4 -> "@${clean.take(2)}***"
            else -> "@${clean.take(2)}***${clean.last()}"
        }
    }

    fun formatWithdrawalAmount(amount: Double): String {
        return String.format(Locale.US, "$%,.2f", amount.coerceAtLeast(0.0))
    }

    fun formatAlertText(record: WithdrawalAlertRecord): String {
        val safeHandle = maskUsername(record.maskedUsername)
        return "$safeHandle withdrew ${formatWithdrawalAmount(record.amount)}"
    }

    fun buildLiveAlertsFromTransactions(transactions: List<InvestmentTransaction>): List<WithdrawalAlertRecord> {
        return transactions
            .asSequence()
            .filter {
                it.type.equals("WITHDRAWAL", ignoreCase = true) &&
                    it.status.equals("APPROVED", ignoreCase = true) &&
                    it.totalAmount > 0.0 &&
                    it.username.isNotBlank()
            }
            .map { tx ->
                val cleanUser = tx.username.trim().lowercase(Locale.US)
                val roundedAmt = String.format(Locale.US, "%.2f", tx.totalAmount)
                WithdrawalAlertRecord(
                    id = "LIVE_${cleanUser}_${tx.timestamp}_$roundedAmt",
                    maskedUsername = maskUsername(cleanUser),
                    amount = tx.totalAmount,
                    source = WithdrawalAlertSource.LIVE.code,
                    timestamp = tx.timestamp
                )
            }
            .distinctBy { it.id }
            .sortedByDescending { it.timestamp }
            .toList()
    }

    fun buildHistoricalAlert(entry: HistoricalWithdrawalEntry): WithdrawalAlertRecord {
        val safeMask = maskUsername(entry.maskedUsername.ifBlank { entry.username })
        return WithdrawalAlertRecord(
            id = entry.id,
            maskedUsername = safeMask,
            amount = entry.amount,
            source = WithdrawalAlertSource.HISTORICAL.code,
            timestamp = entry.createdAt
        )
    }

    fun mergeAdminFeed(
        existingRemoteFeed: List<WithdrawalAlertRecord>,
        liveApprovedFromDb: List<InvestmentTransaction>,
        historicalEntries: List<HistoricalWithdrawalEntry>
    ): List<WithdrawalAlertRecord> {
        val liveFromExisting = existingRemoteFeed
            .filter { WithdrawalAlertSource.fromCode(it.source) == WithdrawalAlertSource.LIVE && it.amount > 0.0 }
            .map { it.copy(maskedUsername = maskUsername(it.maskedUsername)) }

        val liveFromDb = buildLiveAlertsFromTransactions(liveApprovedFromDb)

        val mergedLive = (liveFromDb + liveFromExisting)
            .distinctBy { it.id }

        val historicalAlerts = historicalEntries
            .filter { it.username.isNotBlank() && it.amount > 0.0 }
            .map { buildHistoricalAlert(it) }

        return (mergedLive + historicalAlerts)
            .distinctBy { it.id }
            .sortedByDescending { it.timestamp }
            .take(MAX_FEED_ITEMS)
    }

    fun mergeUserDashboardFeed(
        cloudFeed: List<WithdrawalAlertRecord>,
        localApprovedWithdrawals: List<InvestmentTransaction>
    ): List<WithdrawalAlertRecord> {
        val normalizedCloud = cloudFeed
            .filter { it.maskedUsername.isNotBlank() && it.amount > 0.0 }
            .map { it.copy(maskedUsername = maskUsername(it.maskedUsername)) }
        val localLive = buildLiveAlertsFromTransactions(localApprovedWithdrawals)
        return (localLive + normalizedCloud)
            .distinctBy { it.id }
            .sortedByDescending { it.timestamp }
            .take(MAX_FEED_ITEMS)
    }

    fun parseBulkLines(rawText: String): List<Pair<String, Double>> {
        if (rawText.isBlank()) return emptyList()
        val results = mutableListOf<Pair<String, Double>>()
        rawText.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isBlank()) return@forEach

            val delimited = line.split(Regex("[,;|\\t]+"))
                .map { it.trim() }
                .filter { it.isNotBlank() }

            val candidatePair: Pair<String, Double>? = if (delimited.size >= 2) {
                val rawUser = delimited[0].removePrefix("@").trim()
                val rawAmt = delimited[1].replace("$", "").replace(",", "").trim().toDoubleOrNull()
                if (rawUser.isNotBlank() && rawAmt != null && rawAmt > 0.0) rawUser to rawAmt else null
            } else {
                val tokens = line.split(Regex("\\s+")).filter { it.isNotBlank() }
                if (tokens.size >= 2) {
                    val lastAmt = tokens.last().replace("$", "").replace(",", "").trim().toDoubleOrNull()
                    val firstUser = tokens.first().removePrefix("@").trim()
                    if (firstUser.isNotBlank() && lastAmt != null && lastAmt > 0.0) firstUser to lastAmt else null
                } else null
            }

            if (candidatePair != null) {
                results.add(candidatePair)
            }
        }
        return results
    }

    fun encodeFeed(records: List<WithdrawalAlertRecord>): String {
        return try {
            alertListAdapter.toJson(records.take(MAX_FEED_ITEMS))
        } catch (_: Throwable) {
            "[]"
        }
    }

    fun decodeFeed(json: String?): List<WithdrawalAlertRecord> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            alertListAdapter.fromJson(json)
                ?.filter { it.maskedUsername.isNotBlank() && it.amount > 0.0 }
                ?: emptyList()
        } catch (_: Throwable) {
            emptyList()
        }
    }

    fun encodeHistoricalEntries(entries: List<HistoricalWithdrawalEntry>): String {
        return try {
            historicalListAdapter.toJson(entries)
        } catch (_: Throwable) {
            "[]"
        }
    }

    fun decodeHistoricalEntries(json: String?): List<HistoricalWithdrawalEntry> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            historicalListAdapter.fromJson(json)
                ?.filter { it.username.isNotBlank() && it.amount > 0.0 }
                ?: emptyList()
        } catch (_: Throwable) {
            emptyList()
        }
    }
}
