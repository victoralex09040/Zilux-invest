package com.example

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.example.data.AdminAuditAction
import com.example.data.AdminAuditCodec
import com.example.data.AdminAuditLogStore
import com.example.ui.components.ReceiptStampSoundPlayer
import com.example.ui.screens.AdminAuditLogContent
import com.example.ui.theme.MyApplicationTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp")
class Section2FeaturesTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun adminAuditLogStore_sanitizesSecrets_capsFifo_mergesAndFilters() {
        var now = 1_700_000_000_000L
        var json: String? = null
        val store = AdminAuditLogStore(
            readJson = { json },
            writeJson = { json = it },
            nowMs = { now++ },
            maxEntries = 3
        )

        val e1 = store.record(
            actor = "@Admin",
            target = "@Alice",
            action = AdminAuditAction.PASSWORD_RESET,
            details = "Reset password: MySecret99 hash pbkdf2_sha256\$60000\$abc\$def"
        )
        assertFalse(e1.details.contains("MySecret99"))
        assertFalse(e1.details.contains("pbkdf2_sha256"))
        assertTrue(e1.details.contains("[redacted]"))
        assertEquals("admin", e1.actor)
        assertEquals("alice", e1.target)

        store.record("admin", "bob", AdminAuditAction.TRANSACTION_APPROVED, "Approved deposit #12")
        store.record("admin", "cara", AdminAuditAction.NAME_UPDATED, "Updated full name")
        val e4 = store.record("ops", "dan", AdminAuditAction.MISSION_APPROVED, "Approved mission")

        val all = store.getAll()
        assertEquals(3, all.size)
        assertEquals(e4.id, all.first().id)

        val securityOnly = AdminAuditLogStore.filter(all, "", "SECURITY")
        assertEquals(0, securityOnly.size)

        val payouts = AdminAuditLogStore.filter(all, "bob", "PAYOUTS")
        assertEquals(1, payouts.size)
        assertEquals("bob", payouts.first().target)

        val decoded = AdminAuditCodec.decode(json)
        assertEquals(3, decoded.size)
    }

    @Test
    fun receiptStampSoundPlayer_persistsMuteTogglePreference() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        assertTrue(ReceiptStampSoundPlayer.isSoundEnabled(context))

        ReceiptStampSoundPlayer.setSoundEnabled(context, false)
        assertFalse(ReceiptStampSoundPlayer.isSoundEnabled(context))

        ReceiptStampSoundPlayer.setSoundEnabled(context, true)
        assertTrue(ReceiptStampSoundPlayer.isSoundEnabled(context))
    }

    @Test
    fun adminAuditLogContent_displaysEntriesAndFiltersByCategoryAndSearch() {
        var json: String? = null
        var now = 1_700_000_000_000L
        val store = AdminAuditLogStore(
            readJson = { json },
            writeJson = { json = it },
            nowMs = { now += 1000L; now }
        )
        store.record("admin", "alice", AdminAuditAction.PASSWORD_RESET, "Password reset completed")
        store.record("admin", "bob", AdminAuditAction.TRANSACTION_APPROVED, "Approved withdrawal #88")
        val entries = store.getAll()

        var selectedCategory = "ALL"
        var searchQuery = ""

        composeTestRule.setContent {
            MyApplicationTheme {
                AdminAuditLogContent(
                    entries = AdminAuditLogStore.filter(entries, searchQuery, selectedCategory),
                    totalCount = entries.size,
                    searchQuery = searchQuery,
                    selectedCategory = selectedCategory,
                    onSearchQueryChange = { searchQuery = it },
                    onSelectCategory = { selectedCategory = it },
                    onRefresh = {}
                )
            }
        }

        composeTestRule.onNodeWithText("ADMIN AUDIT LOG (2)").assertIsDisplayed()
        composeTestRule.onNodeWithText("@alice").assertIsDisplayed()
        composeTestRule.onNodeWithText("@bob").assertIsDisplayed()
        composeTestRule.onNodeWithTag("audit_filter_security").performClick()
        composeTestRule.onNodeWithTag("audit_log_search_input").performTextInput("alice")
        assertEquals("SECURITY", selectedCategory)
        assertEquals("alice", searchQuery)
    }
}
