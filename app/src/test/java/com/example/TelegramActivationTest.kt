package com.example

import com.example.data.TelegramActivationHelper
import com.example.data.User
import com.example.data.UserBackup
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class TelegramActivationTest {

    @Test
    fun formatActivateCommand_normalizesUsername() {
        assertEquals("/activate alice99", TelegramActivationHelper.formatActivateCommand("  @Alice99  "))
        assertEquals("/activate trader_1", TelegramActivationHelper.formatActivateCommand("TRADER_1"))
        assertEquals("/activate", TelegramActivationHelper.formatActivateCommand("   "))
    }

    @Test
    fun buildShareCommandUrl_encodesPreWrittenActivateCommand() {
        assertEquals(
            "https://t.me/share/url?url=%2Factivate%20alice99",
            TelegramActivationHelper.buildShareCommandUrl(" @Alice99 ")
        )
    }

    @Test
    fun botDeepLink_normalizesHandleAndBuildsStartPayload() {
        assertEquals("zelox_act_bot", TelegramActivationHelper.normalizeBotUsername(" @zelox_act_bot "))
        assertEquals("zelox_act_bot", TelegramActivationHelper.normalizeBotUsername("https://t.me/zelox_act_bot?start=old"))
        assertEquals(
            "https://t.me/zelox_act_bot?start=activate_alice99",
            TelegramActivationHelper.buildBotStartDeepLink("https://t.me/@zelox_act_bot", "Alice99")
        )
        assertNull(TelegramActivationHelper.buildBotStartDeepLink("  ", "alice99"))
        assertNull(TelegramActivationHelper.buildBotStartDeepLink("zelox_act_bot", " "))
    }

    @Test
    fun userBackupMoshi_decodesLegacyJsonWithoutBoundTelegramIdAndPreservesNewField() {
        val moshi = Moshi.Builder().add(KotlinJsonAdapterFactory()).build()
        val adapter = moshi.adapter(UserBackup::class.java)

        val legacyJson = """
            {
              "user": {
                "username": "alice",
                "passwordHash": "secret",
                "fullName": "Alice Trader",
                "isWithdrawalActivated": true
              },
              "investments": [],
              "transactions": [],
              "portfolioHistory": []
            }
        """.trimIndent()

        val decodedLegacy = adapter.fromJson(legacyJson)
        assertNotNull(decodedLegacy)
        assertEquals("", decodedLegacy!!.user.boundTelegramId)
        assertEquals(true, decodedLegacy.user.isWithdrawalActivated)

        val linkedBackup = decodedLegacy.copy(
            user = decodedLegacy.user.copy(boundTelegramId = "778899001")
        )
        val roundTrip = adapter.fromJson(adapter.toJson(linkedBackup))
        assertNotNull(roundTrip)
        assertEquals("778899001", roundTrip!!.user.boundTelegramId)
    }
}
