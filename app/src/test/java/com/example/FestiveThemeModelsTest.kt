package com.example

import com.example.ui.festive.FestiveCalendar
import com.example.ui.festive.FestiveDate
import com.example.ui.festive.FestiveSeason
import com.example.ui.festive.FestiveThemeResolver
import com.example.ui.festive.FlybyTrajectoryGenerator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class FestiveThemeModelsTest {

    @Test
    fun detectSeason_fixedRangesAndYearWrap() {
        assertEquals(FestiveSeason.CHRISTMAS, FestiveCalendar.detectSeason(FestiveDate(2026, 12, 15)))
        assertEquals(FestiveSeason.CHRISTMAS, FestiveCalendar.detectSeason(FestiveDate(2026, 12, 25)))
        assertEquals(FestiveSeason.CHRISTMAS, FestiveCalendar.detectSeason(FestiveDate(2026, 12, 28)))

        assertEquals(FestiveSeason.NEW_YEAR, FestiveCalendar.detectSeason(FestiveDate(2026, 12, 29)))
        assertEquals(FestiveSeason.NEW_YEAR, FestiveCalendar.detectSeason(FestiveDate(2026, 12, 31)))
        assertEquals(FestiveSeason.NEW_YEAR, FestiveCalendar.detectSeason(FestiveDate(2027, 1, 1)))
        assertEquals(FestiveSeason.NEW_YEAR, FestiveCalendar.detectSeason(FestiveDate(2027, 1, 7)))
        assertEquals(FestiveSeason.NONE, FestiveCalendar.detectSeason(FestiveDate(2027, 1, 8)))

        assertEquals(FestiveSeason.VALENTINES, FestiveCalendar.detectSeason(FestiveDate(2026, 2, 14)))
        assertEquals(FestiveSeason.NIGERIA_INDEPENDENCE, FestiveCalendar.detectSeason(FestiveDate(2026, 9, 28)))
        assertEquals(FestiveSeason.NIGERIA_INDEPENDENCE, FestiveCalendar.detectSeason(FestiveDate(2026, 10, 1)))
        assertEquals(FestiveSeason.NIGERIA_INDEPENDENCE, FestiveCalendar.detectSeason(FestiveDate(2026, 10, 3)))

        assertEquals(FestiveSeason.HALLOWEEN, FestiveCalendar.detectSeason(FestiveDate(2026, 10, 25)))
        assertEquals(FestiveSeason.HALLOWEEN, FestiveCalendar.detectSeason(FestiveDate(2026, 10, 31)))
        assertEquals(FestiveSeason.HALLOWEEN, FestiveCalendar.detectSeason(FestiveDate(2026, 11, 1)))

        // Ordinary date outside all holiday windows
        assertEquals(FestiveSeason.NONE, FestiveCalendar.detectSeason(FestiveDate(2026, 7, 15)))
    }

    @Test
    fun computeEasterSunday_matchesKnownYears() {
        assertEquals(FestiveDate(2025, 4, 20), FestiveCalendar.computeEasterSunday(2025))
        assertEquals(FestiveDate(2026, 4, 5), FestiveCalendar.computeEasterSunday(2026))
        assertEquals(FestiveDate(2027, 3, 28), FestiveCalendar.computeEasterSunday(2027))

        assertEquals(FestiveSeason.EASTER, FestiveCalendar.detectSeason(FestiveDate(2026, 4, 3)))
        assertEquals(FestiveSeason.EASTER, FestiveCalendar.detectSeason(FestiveDate(2026, 4, 5)))
        assertEquals(FestiveSeason.EASTER, FestiveCalendar.detectSeason(FestiveDate(2026, 4, 7)))
    }

    @Test
    fun detectSeason_ramadanAndEidLookup() {
        assertEquals(FestiveSeason.RAMADAN_EID, FestiveCalendar.detectSeason(FestiveDate(2025, 3, 15)))
        assertEquals(FestiveSeason.RAMADAN_EID, FestiveCalendar.detectSeason(FestiveDate(2026, 3, 1)))
        assertEquals(FestiveSeason.RAMADAN_EID, FestiveCalendar.detectSeason(FestiveDate(2026, 5, 27)))
        assertEquals(FestiveSeason.RAMADAN_EID, FestiveCalendar.detectSeason(FestiveDate(2027, 2, 20)))
    }

    @Test
    fun resolver_precedenceOrderIsStrict() {
        val christmasDate = FestiveDate(2026, 12, 25)
        val ordinaryDate = FestiveDate(2026, 7, 15)

        // User OFF always wins even over admin override or holiday date
        assertEquals(
            FestiveSeason.NONE,
            FestiveThemeResolver.resolve(userEnabled = false, adminOverride = "CHRISTMAS", today = christmasDate)
        )

        // Admin override wins over calendar when user effects are ON
        assertEquals(
            FestiveSeason.HALLOWEEN,
            FestiveThemeResolver.resolve(userEnabled = true, adminOverride = "HALLOWEEN", today = christmasDate)
        )
        assertEquals(
            FestiveSeason.NONE,
            FestiveThemeResolver.resolve(userEnabled = true, adminOverride = "NONE", today = christmasDate)
        )

        // AUTO falls back to calendar detection
        assertEquals(
            FestiveSeason.CHRISTMAS,
            FestiveThemeResolver.resolve(userEnabled = true, adminOverride = "AUTO", today = christmasDate)
        )
        assertEquals(
            FestiveSeason.NONE,
            FestiveThemeResolver.resolve(userEnabled = true, adminOverride = "AUTO", today = ordinaryDate)
        )
        // Unknown override string safely normalizes to AUTO
        assertEquals(
            FestiveSeason.CHRISTMAS,
            FestiveThemeResolver.resolve(userEnabled = true, adminOverride = "UNKNOWN_KEY", today = christmasDate)
        )
    }

    @Test
    fun flybyTrajectoryGenerator_spansOpposingEdgesWithinBounds() {
        assertEquals(25_000L, FlybyTrajectoryGenerator.FLYBY_INTERVAL_MS)
        val rng = Random(42)
        repeat(50) {
            val traj = FlybyTrajectoryGenerator.generate(rng)
            if (traj.goingRight) {
                assertTrue(traj.startX < 0f && traj.endX > 1f)
            } else {
                assertTrue(traj.startX > 1f && traj.endX < 0f)
            }
            assertTrue(traj.startY in 0.10f..0.82f)
            assertTrue(traj.endY in 0.10f..0.82f)
            assertTrue(traj.arcOffsetY in -0.15f..0.15f)
            assertTrue(traj.durationMs in 5000..7000)
        }
    }
}
