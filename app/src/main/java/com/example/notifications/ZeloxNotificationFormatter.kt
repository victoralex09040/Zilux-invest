package com.example.notifications

import java.util.Locale

data class StyledZeloxNotification(
    val title: String,
    val message: String,
    val subText: String,
    val summaryText: String,
    val actionLabel: String,
    val accentColorArgb: Int
)

/**
 * Normalizes notification copy into a refined, executive Zelox presentation
 * and assigns semantic branding metadata (subText, action label, accent color).
 */
object ZeloxNotificationFormatter {

    const val COLOR_EMERALD = 0xFF00C864.toInt()
    const val COLOR_GOLD = 0xFFD4A017.toInt()
    const val COLOR_BLUE = 0xFF1E88E5.toInt()
    const val COLOR_CRIMSON = 0xFFE53935.toInt()

    private val LEADING_OR_TRAILING_DECORATION = listOf(
        "🎉", "⏳", "✅", "⚠", "⚠️", "🔒", "🔓", "📢", "🚀", "💎"
    )

    fun cleanCopy(raw: String): String {
        var text = raw.trim()
        for (symbol in LEADING_OR_TRAILING_DECORATION) {
            text = text.replace(symbol, "")
        }
        text = text.replace(Regex("\\s{2,}"), " ").trim()
        if (text.isNotEmpty() && text[0].isLowerCase()) {
            text = text[0].uppercaseChar() + text.substring(1)
        }
        return text
    }

    fun inferCategory(channelId: String, rawCategory: String?, title: String): String {
        val cat = rawCategory?.trim()?.uppercase(Locale.US).orEmpty()
        if (cat.isNotBlank()) return cat
        if (channelId == ZeloxNotificationHelper.CHANNEL_BROADCAST_ALERTS) return "GLOBAL"
        if (channelId == ZeloxNotificationHelper.CHANNEL_ROI_UPDATES) return "ROI"
        val lowerTitle = title.lowercase(Locale.US)
        return when {
            lowerTitle.contains("deposit") -> "DEPOSIT"
            lowerTitle.contains("withdrawal") || lowerTitle.contains("payout") -> "WITHDRAW"
            lowerTitle.contains("dispute") || lowerTitle.contains("support") || lowerTitle.contains("report") -> "SUPPORT"
            lowerTitle.contains("roi") || lowerTitle.contains("dividend") -> "ROI"
            else -> "INFO"
        }
    }

    fun format(
        rawTitle: String,
        rawMessage: String,
        channelId: String,
        rawCategory: String? = null
    ): StyledZeloxNotification {
        val cleanedTitle = cleanCopy(rawTitle).ifBlank { "Zelox Official Notice" }
        val cleanedMessage = cleanCopy(rawMessage)
        val category = inferCategory(channelId, rawCategory, cleanedTitle)
        val lowerCombined = "${cleanedTitle.lowercase(Locale.US)} ${cleanedMessage.lowercase(Locale.US)}"

        val isNegative = lowerCombined.contains("rejected") ||
            lowerCombined.contains("declined") ||
            lowerCombined.contains("failed") ||
            lowerCombined.contains("restricted") ||
            lowerCombined.contains("locked") ||
            lowerCombined.contains("exhausted")

        val isPendingOrReview = lowerCombined.contains("pending") ||
            lowerCombined.contains("processing") ||
            lowerCombined.contains("under review") ||
            lowerCombined.contains("awaiting")

        val accentColor = when {
            isNegative -> COLOR_CRIMSON
            category == "GLOBAL" || category == "BROADCAST" -> COLOR_GOLD
            category == "SUPPORT" -> COLOR_BLUE
            isPendingOrReview -> COLOR_GOLD
            else -> COLOR_EMERALD
        }

        val subText = when (category) {
            "GLOBAL", "BROADCAST" -> "Official Announcement"
            "DEPOSIT" -> if (isNegative) "Deposit Notice" else if (isPendingOrReview) "Deposit Pending" else "Wallet Credit"
            "WITHDRAW", "WITHDRAWAL" -> if (isNegative) "Payout Notice" else if (isPendingOrReview) "Disbursement Status" else "Payout Disbursed"
            "SUPPORT" -> if (lowerCombined.contains("dispute") || lowerCombined.contains("ref #")) "Dispute Desk" else "Client Support"
            "ROI" -> "Portfolio Yield"
            else -> "Account Security"
        }

        val actionLabel = when (category) {
            "GLOBAL", "BROADCAST" -> "Read Notice"
            "SUPPORT" -> "View Details"
            "DEPOSIT", "WITHDRAW", "WITHDRAWAL" -> "View Alerts"
            else -> "Open Alerts"
        }

        return StyledZeloxNotification(
            title = cleanedTitle,
            message = cleanedMessage,
            subText = subText,
            summaryText = "Zelox • $subText",
            actionLabel = actionLabel,
            accentColorArgb = accentColor
        )
    }
}
