package com.example.data

import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale

object TelegramActivationHelper {
    private val safeStartPayloadRegex = Regex("^[A-Za-z0-9_-]{1,50}$")

    fun normalizeUsername(username: String): String {
        return username.trim().removePrefix("@").lowercase(Locale.US)
    }

    fun formatActivateCommand(username: String): String {
        val clean = normalizeUsername(username)
        return if (clean.isBlank()) "/activate" else "/activate $clean"
    }

    fun buildShareCommandUrl(username: String): String {
        val command = formatActivateCommand(username)
        val encoded = URLEncoder.encode(command, StandardCharsets.UTF_8.name())
            .replace("+", "%20")
        return "https://t.me/share/url?url=$encoded"
    }

    fun normalizeBotUsername(rawBotUsername: String): String {
        var cleaned = rawBotUsername.trim()
        if (cleaned.isBlank()) return ""
        cleaned = cleaned
            .removePrefix("https://")
            .removePrefix("http://")
        if (cleaned.startsWith("t.me/", ignoreCase = true)) {
            cleaned = cleaned.substring(5)
        } else if (cleaned.startsWith("telegram.me/", ignoreCase = true)) {
            cleaned = cleaned.substring(12)
        }
        cleaned = cleaned
            .substringBefore("?")
            .substringBefore("/")
            .trim()
            .removePrefix("@")
        return cleaned
    }

    fun buildBotStartDeepLink(botUsername: String, username: String): String? {
        val cleanBot = normalizeBotUsername(botUsername)
        val cleanUser = normalizeUsername(username)
        if (cleanBot.isBlank() || cleanUser.isBlank()) return null
        if (!safeStartPayloadRegex.matches(cleanUser)) {
            return "https://t.me/$cleanBot"
        }
        return "https://t.me/$cleanBot?start=activate_$cleanUser"
    }

    fun normalizeTelegramUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.isBlank()) return ""
        return when {
            trimmed.startsWith("https://", ignoreCase = true) ||
                trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("tg://", ignoreCase = true) -> trimmed
            trimmed.startsWith("@") -> "https://t.me/${trimmed.removePrefix("@")}"
            else -> "https://$trimmed"
        }
    }
}
