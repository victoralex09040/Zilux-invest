package com.example

import com.example.notifications.AlertPayloadHelper
import com.example.notifications.CloudBroadcastAlert
import com.example.ui.SessionGuard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CookieGateAndAlertsTest {

    @Test
    fun alertDeduplication_suppressesSameAlertIdOrSameContent() {
        assertFalse(
            AlertPayloadHelper.isNewAlert(
                lastAlertId = "alert_100",
                lastContentKey = "promo:::details",
                incomingAlertId = "alert_100",
                title = "Promo",
                message = "Details"
            )
        )

        // Missing alertId from FCM console falls back to normalized content comparison
        assertFalse(
            AlertPayloadHelper.isNewAlert(
                lastAlertId = "alert_100",
                lastContentKey = AlertPayloadHelper.normalizeContentKey("System Update", "New bonuses live"),
                incomingAlertId = null,
                title = "  system update ",
                message = "NEW BONUSES LIVE  "
            )
        )

        // Different alertId triggers notification even if body resembles previous message
        assertTrue(
            AlertPayloadHelper.isNewAlert(
                lastAlertId = "alert_100",
                lastContentKey = "promo:::details",
                incomingAlertId = "alert_101",
                title = "Promo",
                message = "Details"
            )
        )

        // Blank payload never triggers notification
        assertFalse(
            AlertPayloadHelper.isNewAlert(
                lastAlertId = null,
                lastContentKey = null,
                incomingAlertId = "alert_102",
                title = "  ",
                message = "  "
            )
        )
    }

    @Test
    fun cloudBroadcastAlert_serializesAndParsesRoundTrip() {
        val original = CloudBroadcastAlert(
            id = "alert_999",
            title = "Weekend Bonus",
            message = "Claim your Sunday reward in Alerts.",
            ctaUrl = "https://t.me/zeloxcorp",
            timestamp = 1765600000000L
        )
        val json = AlertPayloadHelper.serializeCloudBroadcastAlert(original)
        val parsed = AlertPayloadHelper.parseCloudBroadcastAlert(json)
        assertNotNull(parsed)
        assertEquals(original, parsed)
        assertNull(AlertPayloadHelper.parseCloudBroadcastAlert(""))
        assertNull(AlertPayloadHelper.parseCloudBroadcastAlert("{invalid-json"))
    }

    @Test
    fun notificationTapTarget_routesOnlyWhenTargetMatchesAlerts() {
        assertTrue(AlertPayloadHelper.shouldOpenAlertsTarget(AlertPayloadHelper.TARGET_ALERTS))
        assertTrue(AlertPayloadHelper.shouldOpenAlertsTarget("  ALERTS "))
        assertFalse(AlertPayloadHelper.shouldOpenAlertsTarget(null))
        assertFalse(AlertPayloadHelper.shouldOpenAlertsTarget(""))
        assertFalse(AlertPayloadHelper.shouldOpenAlertsTarget("market"))
    }

    @Test
    fun cookieConsentGate_blocksLoginAndSplashAutoLoginUntilAccepted() {
        assertFalse(SessionGuard.canProceedWithAuthentication(cookiesAccepted = false))
        assertTrue(SessionGuard.canProceedWithAuthentication(cookiesAccepted = true))

        // Saved login must NOT bypass unaccepted cookie gate on SplashScreen
        assertFalse(
            SessionGuard.shouldAutoLoginFromSplash(
                currentUsername = null,
                hasSavedLogin = true,
                cookiesAccepted = false
            )
        )
        assertTrue(
            SessionGuard.shouldAutoLoginFromSplash(
                currentUsername = null,
                hasSavedLogin = true,
                cookiesAccepted = true
            )
        )
        // Already authenticated user should not re-trigger auto-login
        assertFalse(
            SessionGuard.shouldAutoLoginFromSplash(
                currentUsername = "alice",
                hasSavedLogin = true,
                cookiesAccepted = true
            )
        )
    }
}
