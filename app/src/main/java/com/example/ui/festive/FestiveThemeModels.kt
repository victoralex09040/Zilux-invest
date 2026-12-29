package com.example.ui.festive

import java.util.Calendar
import kotlin.random.Random

/**
 * Supported festive seasons for Zelox seasonal theming.
 */
enum class FestiveSeason(val id: String, val displayName: String) {
    NONE("NONE", "Classic Zelox"),
    CHRISTMAS("CHRISTMAS", "Christmas"),
    NEW_YEAR("NEW_YEAR", "New Year"),
    VALENTINES("VALENTINES", "Valentine's Day"),
    RAMADAN_EID("RAMADAN_EID", "Ramadan & Eid"),
    EASTER("EASTER", "Easter"),
    NIGERIA_INDEPENDENCE("NIGERIA_INDEPENDENCE", "Nigeria Day"),
    HALLOWEEN("HALLOWEEN", "Halloween");

    companion object {
        fun fromId(raw: String?): FestiveSeason? {
            if (raw.isNullOrBlank()) return null
            val normalized = raw.trim().uppercase()
            return entries.firstOrNull { it.id == normalized }
        }
    }
}

enum class FestiveParticleStyle {
    NONE,
    SNOW,
    CONFETTI,
    HEARTS,
    CRESCENTS_STARS,
    PETALS,
    RIBBONS,
    EMBERS
}

enum class FestiveFlybyType {
    NONE,
    SANTA_SLEIGH,
    FIREWORK_ROCKET,
    CUPID_HEARTS,
    CRESCENT_LANTERN,
    EASTER_BUNNY,
    NIGERIA_EAGLE_RIBBON,
    WITCH_BROOM
}

enum class FestiveLogoAccent {
    NONE,
    SANTA_CAP_HOLLY,
    STARBURST_CROWN,
    HEART_HALO,
    CRESCENT_LANTERN,
    SPRING_WREATH,
    NIGERIA_RIBBON,
    EMBER_JACK
}

/**
 * Lightweight, API-level-independent calendar date (month 1..12, day 1..31).
 */
data class FestiveDate(
    val year: Int,
    val month: Int,
    val day: Int
) : Comparable<FestiveDate> {
    private fun key(): Int = year * 10000 + month * 100 + day

    override fun compareTo(other: FestiveDate): Int = key().compareTo(other.key())

    fun isBetweenInclusive(start: FestiveDate, end: FestiveDate): Boolean =
        this >= start && this <= end

    fun addDays(days: Int): FestiveDate {
        val cal = Calendar.getInstance().apply {
            clear()
            set(year, month - 1, day, 12, 0, 0)
            add(Calendar.DAY_OF_MONTH, days)
        }
        return FestiveDate(
            year = cal.get(Calendar.YEAR),
            month = cal.get(Calendar.MONTH) + 1,
            day = cal.get(Calendar.DAY_OF_MONTH)
        )
    }
}

/**
 * Offline seasonal calendar detector supporting fixed dates, year-wrap windows,
 * Gregorian Easter Computus, and bundled 2025-2035 Ramadan & Eid windows.
 */
object FestiveCalendar {

    private data class DateWindow(val start: FestiveDate, val end: FestiveDate)

    // Bundled approximate/expected Ramadan + Eid al-Fitr + Eid al-Adha windows (offline, no API).
    private val ramadanAndEidWindows: List<DateWindow> = listOf(
        // 2025
        DateWindow(FestiveDate(2025, 2, 28), FestiveDate(2025, 4, 2)),
        DateWindow(FestiveDate(2025, 6, 5), FestiveDate(2025, 6, 9)),
        // 2026
        DateWindow(FestiveDate(2026, 2, 17), FestiveDate(2026, 3, 22)),
        DateWindow(FestiveDate(2026, 5, 26), FestiveDate(2026, 5, 30)),
        // 2027
        DateWindow(FestiveDate(2027, 2, 7), FestiveDate(2027, 3, 12)),
        DateWindow(FestiveDate(2027, 5, 15), FestiveDate(2027, 5, 19)),
        // 2028
        DateWindow(FestiveDate(2028, 1, 27), FestiveDate(2028, 3, 1)),
        DateWindow(FestiveDate(2028, 5, 4), FestiveDate(2028, 5, 8)),
        // 2029
        DateWindow(FestiveDate(2029, 1, 15), FestiveDate(2029, 2, 18)),
        DateWindow(FestiveDate(2029, 4, 23), FestiveDate(2029, 4, 27)),
        // 2030
        DateWindow(FestiveDate(2030, 1, 5), FestiveDate(2030, 2, 8)),
        DateWindow(FestiveDate(2030, 4, 12), FestiveDate(2030, 4, 16)),
        DateWindow(FestiveDate(2030, 12, 25), FestiveDate(2030, 12, 26)), // guarded by Christmas precedence
        // 2031
        DateWindow(FestiveDate(2031, 1, 8), FestiveDate(2031, 1, 28)),
        DateWindow(FestiveDate(2031, 4, 1), FestiveDate(2031, 4, 5)),
        DateWindow(FestiveDate(2031, 12, 14), FestiveDate(2031, 12, 14)),
        // 2032
        DateWindow(FestiveDate(2032, 1, 8), FestiveDate(2032, 1, 17)),
        DateWindow(FestiveDate(2032, 3, 21), FestiveDate(2032, 3, 25)),
        DateWindow(FestiveDate(2032, 12, 3), FestiveDate(2032, 12, 14)),
        // 2033
        DateWindow(FestiveDate(2033, 1, 1), FestiveDate(2033, 1, 5)),
        DateWindow(FestiveDate(2033, 3, 10), FestiveDate(2033, 3, 14)),
        DateWindow(FestiveDate(2033, 11, 22), FestiveDate(2033, 12, 14)),
        // 2034
        DateWindow(FestiveDate(2034, 2, 27), FestiveDate(2034, 3, 3)),
        DateWindow(FestiveDate(2034, 11, 11), FestiveDate(2034, 12, 13)),
        // 2035
        DateWindow(FestiveDate(2035, 2, 16), FestiveDate(2035, 2, 21)),
        DateWindow(FestiveDate(2035, 11, 2), FestiveDate(2035, 12, 4))
    )

    fun today(): FestiveDate {
        val cal = Calendar.getInstance()
        return FestiveDate(
            year = cal.get(Calendar.YEAR),
            month = cal.get(Calendar.MONTH) + 1,
            day = cal.get(Calendar.DAY_OF_MONTH)
        )
    }

    /**
     * Anonymous Gregorian algorithm (Computus) for exact Easter Sunday.
     */
    fun computeEasterSunday(year: Int): FestiveDate {
        val a = year % 19
        val b = year / 100
        val c = year % 100
        val d = b / 4
        val e = b % 4
        val f = (b + 8) / 25
        val g = (b - f + 1) / 3
        val h = (19 * a + b - d - g + 15) % 30
        val i = c / 4
        val k = c % 4
        val l = (32 + 2 * e + 2 * i - h - k) % 7
        val m = (a + 11 * h + 22 * l) / 451
        val month = (h + l - 7 * m + 114) / 31
        val day = ((h + l - 7 * m + 114) % 31) + 1
        return FestiveDate(year, month, day)
    }

    fun detectSeason(date: FestiveDate): FestiveSeason {
        // 1. Christmas: Dec 15 - Dec 28
        if (date.month == 12 && date.day in 15..28) {
            return FestiveSeason.CHRISTMAS
        }

        // 2. New Year (year-wrap): Dec 29 - Jan 7
        if ((date.month == 12 && date.day >= 29) || (date.month == 1 && date.day <= 7)) {
            return FestiveSeason.NEW_YEAR
        }

        // 3. Valentine's Day: Feb 10 - Feb 16
        if (date.month == 2 && date.day in 10..16) {
            return FestiveSeason.VALENTINES
        }

        // 4. Nigeria Independence Day: Sep 28 - Oct 3
        if ((date.month == 9 && date.day >= 28) || (date.month == 10 && date.day <= 3)) {
            return FestiveSeason.NIGERIA_INDEPENDENCE
        }

        // 5. Halloween: Oct 25 - Nov 1
        if ((date.month == 10 && date.day >= 25) || (date.month == 11 && date.day == 1)) {
            return FestiveSeason.HALLOWEEN
        }

        // 6. Easter spring window: Good Friday (-2 days) through Easter Tuesday (+2 days)
        val easter = computeEasterSunday(date.year)
        if (date.isBetweenInclusive(easter.addDays(-2), easter.addDays(2))) {
            return FestiveSeason.EASTER
        }

        // 7. Ramadan & Eid windows (2025-2035 lookup table)
        if (ramadanAndEidWindows.any { date.isBetweenInclusive(it.start, it.end) }) {
            return FestiveSeason.RAMADAN_EID
        }

        return FestiveSeason.NONE
    }
}

/**
 * Resolves the active festive theme respecting precedence:
 * User Toggle OFF -> Classic (NONE)
 * Admin Override != AUTO -> Admin Override
 * Otherwise -> Calendar Auto-Detection
 */
object FestiveThemeResolver {
    const val PREF_KEY_ADMIN_OVERRIDE = "festive_theme_override"
    const val PREF_KEY_USER_ENABLED = "festive_effects_enabled"
    const val OVERRIDE_AUTO = "AUTO"
    const val OVERRIDE_NONE = "NONE"

    fun normalizeOverride(raw: String?): String {
        val cleaned = raw?.trim()?.uppercase().orEmpty()
        if (cleaned.isEmpty() || cleaned == OVERRIDE_AUTO) return OVERRIDE_AUTO
        if (cleaned == OVERRIDE_NONE) return OVERRIDE_NONE
        return FestiveSeason.fromId(cleaned)?.id ?: OVERRIDE_AUTO
    }

    fun resolve(
        userEnabled: Boolean,
        adminOverride: String?,
        today: FestiveDate
    ): FestiveSeason {
        if (!userEnabled) return FestiveSeason.NONE
        val normalized = normalizeOverride(adminOverride)
        return when (normalized) {
            OVERRIDE_NONE -> FestiveSeason.NONE
            OVERRIDE_AUTO -> FestiveCalendar.detectSeason(today)
            else -> FestiveSeason.fromId(normalized) ?: FestiveCalendar.detectSeason(today)
        }
    }
}

/**
 * Normalized cross-screen curved arc for the roaming seasonal flyby.
 * Coordinates are fractions of container width/height (may exceed 0..1 to enter/exit off-screen).
 */
data class FlybyTrajectory(
    val startX: Float,
    val startY: Float,
    val endX: Float,
    val endY: Float,
    val arcOffsetY: Float,
    val goingRight: Boolean,
    val durationMs: Int
)

object FlybyTrajectoryGenerator {
    const val FLYBY_INTERVAL_MS = 25_000L

    fun generate(random: Random = Random.Default): FlybyTrajectory {
        val goingRight = random.nextBoolean()
        val startX = if (goingRight) -0.28f else 1.28f
        val endX = if (goingRight) 1.28f else -0.28f
        val startY = 0.12f + random.nextFloat() * 0.64f
        val endY = (0.12f + random.nextFloat() * 0.64f).coerceIn(0.10f, 0.80f)
        val arcOffsetY = (random.nextFloat() * 2f - 1f) * 0.14f
        val durationMs = 5400 + random.nextInt(1400) // 5.4s - 6.8s smooth glide

        return FlybyTrajectory(
            startX = startX,
            startY = startY,
            endX = endX,
            endY = endY,
            arcOffsetY = arcOffsetY,
            goingRight = goingRight,
            durationMs = durationMs
        )
    }
}
