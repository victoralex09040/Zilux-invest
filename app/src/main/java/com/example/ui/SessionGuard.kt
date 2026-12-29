package com.example.ui

import java.util.Locale

/**
 * Shared session persistence & route protection logic.
 * Ensures signed-in sessions survive app restarts until explicit logout/decommission,
 * and prevents unauthenticated users from ever landing on empty protected screens.
 */
object SessionGuard {
    const val PREF_ACTIVE_SESSION_USERNAME = "active_session_username"

    fun normalizeSessionUsername(raw: String?): String? {
        return raw?.trim()?.lowercase(Locale.US)?.takeIf { it.isNotBlank() }
    }

    fun isProtectedAppRoute(route: String?): Boolean {
        val clean = route?.trim()?.takeIf { it.isNotBlank() } ?: return false
        if (clean == "splash" || clean == "login" || clean == "admin_panel") {
            return false
        }
        if (clean == "signup" || clean.startsWith("signup?")) {
            return false
        }
        return true
    }

    const val COOKIE_GATE_REQUIRED_ERROR =
        "You must accept the required cookie and storage policies before logging in."

    fun canProceedWithAuthentication(cookiesAccepted: Boolean): Boolean = cookiesAccepted

    fun shouldAutoLoginFromSplash(
        currentUsername: String?,
        hasSavedLogin: Boolean,
        cookiesAccepted: Boolean
    ): Boolean = normalizeSessionUsername(currentUsername) == null && hasSavedLogin && cookiesAccepted

    fun shouldRedirectToLogin(currentUsername: String?, currentRoute: String?): Boolean {
        return normalizeSessionUsername(currentUsername) == null && isProtectedAppRoute(currentRoute)
    }
}
