package com.example.ui.festive

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import com.example.ui.theme.EmeraldGreen
import com.example.ui.theme.GoldAccent

data class FestiveThemeState(
    val season: FestiveSeason = FestiveSeason.NONE,
    val effectsEnabled: Boolean = true,
    val adminOverride: String = FestiveThemeResolver.OVERRIDE_AUTO,
    val previewFlybyNonce: Long = 0L
)

data class FestiveThemeSpec(
    val season: FestiveSeason,
    val badgeLabel: String,
    val bannerTitle: String,
    val bannerSubtitle: String,
    val primaryAccent: Color,
    val secondaryAccent: Color,
    val tertiaryAccent: Color,
    val borderSweepColors: List<Color>,
    val particleColors: List<Color>,
    val particleStyle: FestiveParticleStyle,
    val flybyType: FestiveFlybyType,
    val logoAccent: FestiveLogoAccent
)

val LocalFestiveTheme = compositionLocalOf { FestiveThemeState() }

fun FestiveSeason.toSpec(): FestiveThemeSpec = when (this) {
    FestiveSeason.NONE -> FestiveThemeSpec(
        season = FestiveSeason.NONE,
        badgeLabel = "CLASSIC",
        bannerTitle = "",
        bannerSubtitle = "",
        primaryAccent = EmeraldGreen,
        secondaryAccent = GoldAccent,
        tertiaryAccent = Color(0xFF69F0AE),
        borderSweepColors = listOf(
            Color.Transparent,
            EmeraldGreen.copy(alpha = 0.72f),
            GoldAccent.copy(alpha = 0.55f),
            EmeraldGreen.copy(alpha = 0.25f),
            Color.Transparent
        ),
        particleColors = emptyList(),
        particleStyle = FestiveParticleStyle.NONE,
        flybyType = FestiveFlybyType.NONE,
        logoAccent = FestiveLogoAccent.NONE
    )

    FestiveSeason.CHRISTMAS -> FestiveThemeSpec(
        season = FestiveSeason.CHRISTMAS,
        badgeLabel = "CHRISTMAS SEASON",
        bannerTitle = "Merry Christmas from Zelox",
        bannerSubtitle = "Wishing you warmth, joy, and bright milestones this festive season.",
        primaryAccent = Color(0xFFEF5350),
        secondaryAccent = Color(0xFFFFD54F),
        tertiaryAccent = Color(0xFF2E7D32),
        borderSweepColors = listOf(
            Color.Transparent,
            Color(0xFFEF5350).copy(alpha = 0.90f),
            Color(0xFFFFD54F).copy(alpha = 0.92f),
            Color(0xFF00E676).copy(alpha = 0.75f),
            Color.Transparent
        ),
        particleColors = listOf(
            Color.White.copy(alpha = 0.85f),
            Color(0xFFE3F2FD).copy(alpha = 0.75f),
            Color(0xFFFFF8E1).copy(alpha = 0.65f)
        ),
        particleStyle = FestiveParticleStyle.SNOW,
        flybyType = FestiveFlybyType.SANTA_SLEIGH,
        logoAccent = FestiveLogoAccent.SANTA_CAP_HOLLY
    )

    FestiveSeason.NEW_YEAR -> FestiveThemeSpec(
        season = FestiveSeason.NEW_YEAR,
        badgeLabel = "HAPPY NEW YEAR",
        bannerTitle = "Cheers to a Prosperous New Year",
        bannerSubtitle = "May the year ahead bring steady growth, smart moves, and big wins.",
        primaryAccent = Color(0xFFFFD700),
        secondaryAccent = Color(0xFF40C4FF),
        tertiaryAccent = Color(0xFFFFFFFF),
        borderSweepColors = listOf(
            Color.Transparent,
            Color(0xFFFFD700).copy(alpha = 0.95f),
            Color.White.copy(alpha = 0.85f),
            Color(0xFF40C4FF).copy(alpha = 0.88f),
            Color.Transparent
        ),
        particleColors = listOf(
            Color(0xFFFFD700),
            Color(0xFF40C4FF),
            Color(0xFFFF80AB),
            Color.White
        ),
        particleStyle = FestiveParticleStyle.CONFETTI,
        flybyType = FestiveFlybyType.FIREWORK_ROCKET,
        logoAccent = FestiveLogoAccent.STARBURST_CROWN
    )

    FestiveSeason.VALENTINES -> FestiveThemeSpec(
        season = FestiveSeason.VALENTINES,
        badgeLabel = "VALENTINE'S DAY",
        bannerTitle = "Happy Valentine's Day",
        bannerSubtitle = "Thank you for being part of the Zelox community—sending love your way.",
        primaryAccent = Color(0xFFFF4D8D),
        secondaryAccent = Color(0xFFFF80AB),
        tertiaryAccent = Color(0xFFFFD54F),
        borderSweepColors = listOf(
            Color.Transparent,
            Color(0xFFFF4D8D).copy(alpha = 0.92f),
            Color(0xFFFF80AB).copy(alpha = 0.85f),
            Color(0xFFFFD54F).copy(alpha = 0.72f),
            Color.Transparent
        ),
        particleColors = listOf(
            Color(0xFFFF4D8D),
            Color(0xFFFF80AB),
            Color(0xFFFF1744)
        ),
        particleStyle = FestiveParticleStyle.HEARTS,
        flybyType = FestiveFlybyType.CUPID_HEARTS,
        logoAccent = FestiveLogoAccent.HEART_HALO
    )

    FestiveSeason.RAMADAN_EID -> FestiveThemeSpec(
        season = FestiveSeason.RAMADAN_EID,
        badgeLabel = "RAMADAN & EID",
        bannerTitle = "Ramadan & Eid Mubarak",
        bannerSubtitle = "Wishing you peace, blessings, and abundant prosperity this sacred season.",
        primaryAccent = Color(0xFFFFCA28),
        secondaryAccent = Color(0xFF26A69A),
        tertiaryAccent = Color(0xFF00E676),
        borderSweepColors = listOf(
            Color.Transparent,
            Color(0xFFFFCA28).copy(alpha = 0.95f),
            Color(0xFF26A69A).copy(alpha = 0.82f),
            Color(0xFFFFF176).copy(alpha = 0.78f),
            Color.Transparent
        ),
        particleColors = listOf(
            Color(0xFFFFD54F),
            Color(0xFF80CBC4),
            Color(0xFFFFF8E1)
        ),
        particleStyle = FestiveParticleStyle.CRESCENTS_STARS,
        flybyType = FestiveFlybyType.CRESCENT_LANTERN,
        logoAccent = FestiveLogoAccent.CRESCENT_LANTERN
    )

    FestiveSeason.EASTER -> FestiveThemeSpec(
        season = FestiveSeason.EASTER,
        badgeLabel = "EASTER BLESSINGS",
        bannerTitle = "Happy Easter from Zelox",
        bannerSubtitle = "Celebrating renewal, hope, and brighter seasons ahead with you.",
        primaryAccent = Color(0xFF69F0AE),
        secondaryAccent = Color(0xFFCE93D8),
        tertiaryAccent = Color(0xFFFFE082),
        borderSweepColors = listOf(
            Color.Transparent,
            Color(0xFF69F0AE).copy(alpha = 0.88f),
            Color(0xFFFFE082).copy(alpha = 0.88f),
            Color(0xFFCE93D8).copy(alpha = 0.84f),
            Color.Transparent
        ),
        particleColors = listOf(
            Color(0xFFCE93D8),
            Color(0xFFFFE082),
            Color(0xFF80E27E),
            Color(0xFFF8BBD0)
        ),
        particleStyle = FestiveParticleStyle.PETALS,
        flybyType = FestiveFlybyType.EASTER_BUNNY,
        logoAccent = FestiveLogoAccent.SPRING_WREATH
    )

    FestiveSeason.NIGERIA_INDEPENDENCE -> FestiveThemeSpec(
        season = FestiveSeason.NIGERIA_INDEPENDENCE,
        badgeLabel = "OCT 1 • NIGERIA",
        bannerTitle = "Happy Independence Day!",
        bannerSubtitle = "Celebrating Nigeria's unity, strength, and unstoppable spirit.",
        primaryAccent = Color(0xFF00B248),
        secondaryAccent = Color(0xFFFFFFFF),
        tertiaryAccent = Color(0xFF00E676),
        borderSweepColors = listOf(
            Color.Transparent,
            Color(0xFF00B248).copy(alpha = 0.96f),
            Color.White.copy(alpha = 0.92f),
            Color(0xFF00E676).copy(alpha = 0.90f),
            Color.Transparent
        ),
        particleColors = listOf(
            Color(0xFF00C853),
            Color.White,
            Color(0xFF69F0AE)
        ),
        particleStyle = FestiveParticleStyle.RIBBONS,
        flybyType = FestiveFlybyType.NIGERIA_EAGLE_RIBBON,
        logoAccent = FestiveLogoAccent.NIGERIA_RIBBON
    )

    FestiveSeason.HALLOWEEN -> FestiveThemeSpec(
        season = FestiveSeason.HALLOWEEN,
        badgeLabel = "SPOOKY SEASON",
        bannerTitle = "Happy Halloween from Zelox",
        bannerSubtitle = "No tricks here—just glowing vibes and smooth portfolio tracking.",
        primaryAccent = Color(0xFFFF7043),
        secondaryAccent = Color(0xFFAB47BC),
        tertiaryAccent = Color(0xFFFFCA28),
        borderSweepColors = listOf(
            Color.Transparent,
            Color(0xFFFF7043).copy(alpha = 0.95f),
            Color(0xFFAB47BC).copy(alpha = 0.88f),
            Color(0xFFFFCA28).copy(alpha = 0.85f),
            Color.Transparent
        ),
        particleColors = listOf(
            Color(0xFFFF7043),
            Color(0xFFFFCA28),
            Color(0xFFCE93D8)
        ),
        particleStyle = FestiveParticleStyle.EMBERS,
        flybyType = FestiveFlybyType.WITCH_BROOM,
        logoAccent = FestiveLogoAccent.EMBER_JACK
    )
}
