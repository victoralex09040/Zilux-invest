package com.example.data

import java.net.URLDecoder
import java.util.Locale

/**
 * Pure Kotlin parser & builder for Zelox referral deep links (`zelox://` and `https://`).
 * Safely extracts referral codes across query parameters and path segments without requiring
 * Android runtime classes so unit tests run directly on the JVM.
 */
object ReferralLinkHelper {
    const val WEB_INVITE_BASE_URL = "https://v0-zelox-mobile.vercel.app"
    private val PLACEHOLDER_CODES = setOf("ZEL-OFFLINE", "ZEL-CODE-OFFLINE", "N/A", "NONE", "NULL")
    private val ALLOWED_CODE_REGEX = Regex("[^A-Za-z0-9_-]")
    private val VALID_HOSTS = setOf(
        "v0-zelox-mobile.vercel.app",
        "zelox.com",
        "www.zelox.com",
        "zelox.app",
        "www.zelox.app"
    )
    private val VALID_APP_HOSTS = setOf("signup", "invite", "ref", "register")

    fun sanitizeReferralCode(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val decoded = runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
        val cleaned = decoded
            .trim()
            .replace(ALLOWED_CODE_REGEX, "")
            .uppercase(Locale.US)
            .take(32)
        if (cleaned.length < 3 || cleaned in PLACEHOLDER_CODES) return null
        return cleaned
    }

    fun extractReferralCode(rawUri: String?): String? {
        val uriStr = rawUri?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val schemeSplit = uriStr.split("://", limit = 2)
        if (schemeSplit.size != 2) return null

        val scheme = schemeSplit[0].lowercase(Locale.US)
        val remainder = schemeSplit[1]
        val withoutFragment = remainder.substringBefore('#')
        val authorityAndPath = withoutFragment.substringBefore('?')
        val query = withoutFragment.substringAfter('?', missingDelimiterValue = "")

        val host = authorityAndPath.substringBefore('/').lowercase(Locale.US)
        val path = authorityAndPath.substringAfter('/', missingDelimiterValue = "")

        val isZeloxScheme = scheme == "zelox" && host in VALID_APP_HOSTS
        val isSupportedWebScheme = (scheme == "https" || scheme == "http") &&
            host in VALID_HOSTS &&
            (path.startsWith("signup", ignoreCase = true) ||
                path.startsWith("invite", ignoreCase = true) ||
                path.startsWith("ref", ignoreCase = true))

        if (!isZeloxScheme && !isSupportedWebScheme) return null

        // 1. Check query parameters (`ref=`, `code=`, `referral=`)
        if (query.isNotBlank()) {
            val params = query.split('&')
            for (pair in params) {
                val key = pair.substringBefore('=').lowercase(Locale.US)
                if (key == "ref" || key == "code" || key == "referral" || key == "invite") {
                    val value = pair.substringAfter('=', missingDelimiterValue = "")
                    sanitizeReferralCode(value)?.let { return it }
                }
            }
        }

        // 2. Fallback to path segments, e.g. `zelox://invite/ZLX8K4M2` or `https://.../invite/ZLX8K4M2`
        val segments = path.split('/').filter { it.isNotBlank() }
        val candidateSegment = when {
            isZeloxScheme && (host == "invite" || host == "ref") && segments.isNotEmpty() -> segments.first()
            segments.size >= 2 && (
                segments[0].equals("signup", ignoreCase = true) ||
                    segments[0].equals("invite", ignoreCase = true) ||
                    segments[0].equals("ref", ignoreCase = true)
                ) -> segments[1]
            isZeloxScheme && host == "signup" && segments.isNotEmpty() -> segments.first()
            else -> null
        }
        return sanitizeReferralCode(candidateSegment)
    }

    fun buildAppDeepLink(referralCode: String?): String {
        val clean = sanitizeReferralCode(referralCode) ?: "ZEL-OFFLINE"
        return "zelox://signup?ref=$clean"
    }

    fun buildWebInviteLink(referralCode: String?): String {
        val clean = sanitizeReferralCode(referralCode)
        return if (clean != null) {
            "$WEB_INVITE_BASE_URL/invite/$clean"
        } else {
            WEB_INVITE_BASE_URL
        }
    }
}
