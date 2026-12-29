package com.example

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.example.data.ReceiptCustomStampDrawable
import com.example.data.ReceiptStampStatus
import com.example.ui.components.AnimatedReceiptStamp
import com.example.ui.components.ReceiptStampSoundPlayer
import com.example.ui.components.ReceiptStampSoundPlayer.StampSoundProfile
import com.example.ui.theme.MyApplicationTheme
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp")
class ReceiptStampSoundPlayerTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun fromStatus_mapsAllReceiptStatusesToExpectedProfile() {
        assertEquals(StampSoundProfile.POSITIVE, StampSoundProfile.fromStatus(ReceiptStampStatus.APPROVED))
        assertEquals(StampSoundProfile.POSITIVE, StampSoundProfile.fromStatus(ReceiptStampStatus.SUCCESSFUL))
        assertEquals(StampSoundProfile.PENDING, StampSoundProfile.fromStatus(ReceiptStampStatus.PENDING))
        assertEquals(StampSoundProfile.PENDING, StampSoundProfile.fromStatus(ReceiptStampStatus.PROCESSING))
        assertEquals(StampSoundProfile.NEGATIVE, StampSoundProfile.fromStatus(ReceiptStampStatus.REJECTED))
        assertEquals(StampSoundProfile.NEGATIVE, StampSoundProfile.fromStatus(ReceiptStampStatus.FAILED))
    }

    @Test
    fun synthesizePcm_producesNormalizedDeterministicDistinctBuffers() {
        val buffers = StampSoundProfile.entries.associateWith { profile ->
            val first = ReceiptStampSoundPlayer.synthesizePcm(profile)
            val second = ReceiptStampSoundPlayer.synthesizePcm(profile)
            assertArrayEquals("Synthesis should be deterministic for $profile", first, second)

            val expectedLength = (ReceiptStampSoundPlayer.SAMPLE_RATE.toLong() * profile.durationMs / 1_000L).toInt()
            assertEquals(expectedLength, first.size)

            val peak = first.maxOf { abs(it.toInt()) }
            assertTrue("Expected audible peak for $profile, got $peak", peak in 26_000..30_000)

            // Strong punch transient in the first 30 ms of the hit
            val transientWindow = (ReceiptStampSoundPlayer.SAMPLE_RATE * 0.03).toInt()
            val transientPeak = first.take(transientWindow).maxOf { abs(it.toInt()) }
            assertTrue("Expected punchy initial transient for $profile, got $transientPeak", transientPeak > 15_000)

            // Smooth fade-out ending at silence to avoid clicks
            assertEquals("Expected silent final sample for $profile", 0, first.last().toInt())
            first
        }

        assertFalse(buffers.getValue(StampSoundProfile.POSITIVE).contentEquals(buffers.getValue(StampSoundProfile.PENDING)))
        assertFalse(buffers.getValue(StampSoundProfile.POSITIVE).contentEquals(buffers.getValue(StampSoundProfile.NEGATIVE)))
        assertFalse(buffers.getValue(StampSoundProfile.PENDING).contentEquals(buffers.getValue(StampSoundProfile.NEGATIVE)))
    }

    @Test
    fun animatedReceiptStamp_completesImpactSafelyWithSoundEnabled() {
        composeTestRule.setContent {
            MyApplicationTheme {
                AnimatedReceiptStamp(
                    stampStatus = ReceiptStampStatus.APPROVED,
                    customStamp = ReceiptCustomStampDrawable.DEPOSIT_CREDITED,
                    animationKey = "DEPOSIT_12345678_APPROVED_1",
                    playSound = true
                )
            }
        }

        composeTestRule.mainClock.advanceTimeBy(900L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("receipt_stamp_badge").assertExists()
    }
}
