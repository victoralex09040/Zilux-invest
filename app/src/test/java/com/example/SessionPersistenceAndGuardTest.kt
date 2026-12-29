package com.example

import com.example.ui.SessionGuard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionPersistenceAndGuardTest {

    @Test
    fun normalizeSessionUsername_trimsLowercasesAndRejectsBlank() {
        assertEquals("alice", SessionGuard.normalizeSessionUsername("  Alice  "))
        assertNull(SessionGuard.normalizeSessionUsername(null))
        assertNull(SessionGuard.normalizeSessionUsername(""))
        assertNull(SessionGuard.normalizeSessionUsername("   "))
    }

    @Test
    fun isProtectedAppRoute_allowsAuthRoutesAndProtectsUserScreens() {
        assertFalse(SessionGuard.isProtectedAppRoute(null))
        assertFalse(SessionGuard.isProtectedAppRoute(""))
        assertFalse(SessionGuard.isProtectedAppRoute("splash"))
        assertFalse(SessionGuard.isProtectedAppRoute("login"))
        assertFalse(SessionGuard.isProtectedAppRoute("signup"))
        assertFalse(SessionGuard.isProtectedAppRoute("signup?ref={ref}"))
        assertFalse(SessionGuard.isProtectedAppRoute("signup?ref=ZLX123"))
        assertFalse(SessionGuard.isProtectedAppRoute("admin_panel"))

        assertTrue(SessionGuard.isProtectedAppRoute("dashboard"))
        assertTrue(SessionGuard.isProtectedAppRoute("my_plans"))
        assertTrue(SessionGuard.isProtectedAppRoute("market"))
        assertTrue(SessionGuard.isProtectedAppRoute("transactions"))
        assertTrue(SessionGuard.isProtectedAppRoute("auth_lock"))
        assertTrue(SessionGuard.isProtectedAppRoute("plan_detail/{planId}"))
    }

    @Test
    fun shouldRedirectToLogin_blocksEmptyDashboardWhenLoggedOut() {
        assertTrue(SessionGuard.shouldRedirectToLogin(currentUsername = null, currentRoute = "dashboard"))
        assertTrue(SessionGuard.shouldRedirectToLogin(currentUsername = "   ", currentRoute = "transactions"))
        assertTrue(SessionGuard.shouldRedirectToLogin(currentUsername = null, currentRoute = "market"))
        assertTrue(SessionGuard.shouldRedirectToLogin(currentUsername = null, currentRoute = "my_plans"))

        // Allowed public routes when logged out
        assertFalse(SessionGuard.shouldRedirectToLogin(currentUsername = null, currentRoute = "splash"))
        assertFalse(SessionGuard.shouldRedirectToLogin(currentUsername = null, currentRoute = "login"))
        assertFalse(SessionGuard.shouldRedirectToLogin(currentUsername = null, currentRoute = "signup?ref={ref}"))

        // Authenticated user stays on protected screens
        assertFalse(SessionGuard.shouldRedirectToLogin(currentUsername = "alice", currentRoute = "dashboard"))
        assertFalse(SessionGuard.shouldRedirectToLogin(currentUsername = "alice", currentRoute = "transactions"))
    }
}
