package com.example.ui.festive

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Celebration
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.NightlightRound
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Spa
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.BorderColor
import com.example.ui.theme.DarkGreyText
import com.example.ui.theme.DarkSlateCard
import com.example.ui.theme.DeepObsidian
import com.example.ui.theme.EmeraldGreen
import com.example.ui.theme.GoldAccent
import com.example.ui.theme.SilverGray

/**
 * Rotating glowing halo behind the Zelox logo that adapts smoothly to the active season.
 * Purely decorative — never intercepts clicks or obscures the top-center admin status dot.
 */
@Composable
fun FestiveLogoHalo(
    season: FestiveSeason,
    enabled: Boolean,
    modifier: Modifier = Modifier
) {
    if (!enabled) return
    val spec = remember(season) { season.toSpec() }
    val infinite = rememberInfiniteTransition(label = "logo_halo")
    val angle by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (season == FestiveSeason.NONE) 6000 else 3800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "logo_halo_angle"
    )
    val pulse by infinite.animateFloat(
        initialValue = 0.55f,
        targetValue = 0.95f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1700, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "logo_halo_pulse"
    )

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .clearAndSetSemantics {}
    ) {
        val center = Offset(size.width / 2f, size.height / 2f)
        val radius = size.minDimension / 2f
        val ringWidth = (size.minDimension * 0.055f).coerceIn(1.5.dp.toPx(), 4.dp.toPx())

        // Ambient radial backing glow
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    spec.primaryAccent.copy(alpha = (if (season == FestiveSeason.NONE) 0.14f else 0.30f) * pulse),
                    Color.Transparent
                ),
                center = center,
                radius = radius * 1.18f
            ),
            radius = radius * 1.18f,
            center = center
        )

        rotate(degrees = angle, pivot = center) {
            drawCircle(
                brush = Brush.sweepGradient(colors = spec.borderSweepColors, center = center),
                radius = radius * 0.98f,
                center = center,
                style = Stroke(width = ringWidth),
                alpha = if (season == FestiveSeason.NONE) 0.45f * pulse else 0.92f * pulse
            )
        }
    }
}

/**
 * Lightweight seasonal corner accent perched delicately on the Zelox logo.
 * Positioned away from the top-center so the hidden blinking admin trigger dot remains unobstructed.
 */
@Composable
fun FestiveLogoOrnament(
    season: FestiveSeason,
    enabled: Boolean,
    modifier: Modifier = Modifier
) {
    if (!enabled || season == FestiveSeason.NONE) return
    val spec = remember(season) { season.toSpec() }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .clearAndSetSemantics {}
    ) {
        val w = size.width
        val h = size.height
        val s = size.minDimension

        when (spec.logoAccent) {
            FestiveLogoAccent.SANTA_CAP_HOLLY -> {
                // Festive tilted Santa cap perched on the upper-left edge (leaves top-center dot open!)
                val hat = Path().apply {
                    moveTo(w * 0.08f, h * 0.24f)
                    lineTo(w * 0.36f, h * 0.06f)
                    lineTo(w * 0.02f, h * -0.02f)
                    close()
                }
                drawPath(hat, color = Color(0xFFD32F2F))
                drawLine(
                    color = Color.White,
                    start = Offset(w * 0.07f, h * 0.25f),
                    end = Offset(w * 0.37f, h * 0.06f),
                    strokeWidth = (s * 0.08f).coerceAtLeast(2.dp.toPx()),
                    cap = StrokeCap.Round
                )
                drawCircle(
                    color = Color.White,
                    radius = (s * 0.065f).coerceAtLeast(2.dp.toPx()),
                    center = Offset(w * 0.02f, h * -0.02f)
                )
                // Tiny holly berries bottom-right
                drawCircle(Color(0xFF2E7D32), s * 0.06f, Offset(w * 0.85f, h * 0.80f))
                drawCircle(Color(0xFFEF5350), s * 0.036f, Offset(w * 0.84f, h * 0.82f))
                drawCircle(Color(0xFFEF5350), s * 0.036f, Offset(w * 0.89f, h * 0.78f))
            }

            FestiveLogoAccent.STARBURST_CROWN -> {
                val c = Offset(w * 0.86f, h * 0.18f)
                val starR = s * 0.12f
                val star = Path().apply {
                    moveTo(c.x, c.y - starR)
                    quadraticTo(c.x, c.y, c.x + starR, c.y)
                    quadraticTo(c.x, c.y, c.x, c.y + starR)
                    quadraticTo(c.x, c.y, c.x - starR, c.y)
                    quadraticTo(c.x, c.y, c.x, c.y - starR)
                    close()
                }
                drawPath(star, color = GoldAccent)
                drawCircle(Color(0xFF40C4FF), s * 0.045f, Offset(w * 0.14f, h * 0.22f))
            }

            FestiveLogoAccent.HEART_HALO -> {
                val c = Offset(w * 0.84f, h * 0.22f)
                val hs = s * 0.11f
                val heart = Path().apply {
                    moveTo(c.x, c.y + hs * 0.65f)
                    cubicTo(c.x - hs * 1.1f, c.y, c.x - hs * 0.9f, c.y - hs * 0.9f, c.x, c.y - hs * 0.25f)
                    cubicTo(c.x + hs * 0.9f, c.y - hs * 0.9f, c.x + hs * 1.1f, c.y, c.x, c.y + hs * 0.65f)
                    close()
                }
                drawPath(heart, color = Color(0xFFFF4D8D))
            }

            FestiveLogoAccent.CRESCENT_LANTERN -> {
                val cx = w * 0.86f
                val cy = h * 0.18f
                val r = s * 0.12f
                val outer = Path().apply {
                    addOval(androidx.compose.ui.geometry.Rect(cx - r, cy - r, cx + r, cy + r))
                }
                val inner = Path().apply {
                    addOval(androidx.compose.ui.geometry.Rect(cx - r * 0.45f, cy - r * 1.05f, cx + r * 1.25f, cy + r * 0.75f))
                }
                drawPath(Path.combine(PathOperation.Difference, outer, inner), color = Color(0xFFFFCA28))
            }

            FestiveLogoAccent.SPRING_WREATH -> {
                drawCircle(Color(0xFF69F0AE), s * 0.06f, Offset(w * 0.14f, h * 0.78f))
                drawCircle(Color(0xFFCE93D8), s * 0.055f, Offset(w * 0.86f, h * 0.20f))
                drawCircle(Color(0xFFFFE082), s * 0.048f, Offset(w * 0.84f, h * 0.78f))
            }

            FestiveLogoAccent.NIGERIA_RIBBON -> {
                // Green-White-Green mini ribbon badge on bottom-right rim
                val baseW = s * 0.08f
                val baseH = s * 0.18f
                val startX = w * 0.76f
                val startY = h * 0.72f
                drawRect(Color(0xFF00B248), Offset(startX, startY), androidx.compose.ui.geometry.Size(baseW, baseH))
                drawRect(Color.White, Offset(startX + baseW, startY), androidx.compose.ui.geometry.Size(baseW, baseH))
                drawRect(Color(0xFF00B248), Offset(startX + baseW * 2f, startY), androidx.compose.ui.geometry.Size(baseW, baseH))
            }

            FestiveLogoAccent.EMBER_JACK -> {
                drawCircle(Color(0xFFFF7043).copy(alpha = 0.45f), s * 0.10f, Offset(w * 0.84f, h * 0.20f))
                drawCircle(Color(0xFFFFCA28), s * 0.055f, Offset(w * 0.84f, h * 0.20f))
                drawCircle(Color(0xFFAB47BC), s * 0.05f, Offset(w * 0.14f, h * 0.78f))
            }

            FestiveLogoAccent.NONE -> Unit
        }
    }
}

private fun FestiveSeason.iconVector(): ImageVector = when (this) {
    FestiveSeason.CHRISTMAS -> Icons.Default.AutoAwesome
    FestiveSeason.NEW_YEAR -> Icons.Default.Celebration
    FestiveSeason.VALENTINES -> Icons.Default.Favorite
    FestiveSeason.RAMADAN_EID -> Icons.Default.NightlightRound
    FestiveSeason.EASTER -> Icons.Default.Spa
    FestiveSeason.NIGERIA_INDEPENDENCE -> Icons.Default.Flag
    FestiveSeason.HALLOWEEN -> Icons.Default.Star
    FestiveSeason.NONE -> Icons.Default.AutoAwesome
}

/**
 * Compact, dismissible festive greeting banner shown on Login and Dashboard.
 */
@Composable
fun FestiveGreetingBanner(
    themeState: FestiveThemeState,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val visible = themeState.effectsEnabled && themeState.season != FestiveSeason.NONE
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(260)),
        exit = fadeOut(tween(200))
    ) {
        val spec = remember(themeState.season) { themeState.season.toSpec() }
        Box(
            modifier = modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(
                            spec.primaryAccent.copy(alpha = 0.18f),
                            DarkSlateCard,
                            spec.secondaryAccent.copy(alpha = 0.14f)
                        )
                    )
                )
                .festiveGlowBorder(
                    enabled = true,
                    cornerRadius = 14.dp,
                    strokeWidth = 1.2.dp,
                    isCard = true
                )
                .testTag("festive_greeting_banner")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(spec.primaryAccent.copy(alpha = 0.22f))
                        .border(1.dp, spec.secondaryAccent.copy(alpha = 0.45f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = themeState.season.iconVector(),
                        contentDescription = null,
                        tint = spec.secondaryAccent,
                        modifier = Modifier.size(18.dp)
                    )
                }

                Spacer(modifier = Modifier.width(10.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = spec.badgeLabel,
                        color = spec.secondaryAccent,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.8.sp
                    )
                    Text(
                        text = spec.bannerTitle,
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Text(
                        text = spec.bannerSubtitle,
                        color = SilverGray,
                        fontSize = 11.sp,
                        lineHeight = 14.sp
                    )
                }

                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("festive_banner_close_btn")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Dismiss seasonal greeting",
                        tint = SilverGray,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

/**
 * User-level local toggle in Settings so users can switch festive effects off anytime.
 */
@Composable
fun FestiveSettingsToggleCard(
    enabled: Boolean,
    activeSeason: FestiveSeason,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
        border = BorderStroke(1.dp, if (enabled && activeSeason != FestiveSeason.NONE) activeSeason.toSpec().primaryAccent.copy(alpha = 0.45f) else BorderColor)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 12.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = "Festive Themes & Animations",
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = if (enabled) {
                        val seasonLabel = if (activeSeason == FestiveSeason.NONE) "Classic glow" else activeSeason.displayName
                        "On ($seasonLabel). Shows glowing borders, falling particles, logo accents, and seasonal flybys."
                    } else {
                        "Off. App stays in calm Classic Zelox mode without seasonal animations."
                    },
                    color = SilverGray,
                    fontSize = 11.sp,
                    lineHeight = 15.sp
                )
            }
            Switch(
                checked = enabled,
                onCheckedChange = onToggle,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = DeepObsidian,
                    checkedTrackColor = EmeraldGreen,
                    uncheckedThumbColor = SilverGray,
                    uncheckedTrackColor = DeepObsidian
                ),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("festive_effects_toggle")
                    .semantics {
                        contentDescription = if (enabled) {
                            "Festive themes and animations are on. Double tap to turn off."
                        } else {
                            "Festive themes and animations are off. Double tap to turn on."
                        }
                    }
            )
        }
    }
}

/**
 * Admin Settings card allowing instant global override and live preview of every festive season.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AdminFestiveThemeCard(
    currentOverride: String,
    activeSeason: FestiveSeason,
    onSelectOverride: (String) -> Unit,
    onPreviewFlyby: () -> Unit,
    modifier: Modifier = Modifier,
    logoPreview: (@Composable () -> Unit)? = null,
    bannerPreview: (@Composable () -> Unit)? = null
) {
    val options = remember {
        listOf(
            FestiveThemeResolver.OVERRIDE_AUTO to "Auto (Date)",
            FestiveThemeResolver.OVERRIDE_NONE to "Off",
            FestiveSeason.CHRISTMAS.id to "Christmas",
            FestiveSeason.NEW_YEAR.id to "New Year",
            FestiveSeason.VALENTINES.id to "Valentine's",
            FestiveSeason.RAMADAN_EID.id to "Ramadan & Eid",
            FestiveSeason.EASTER.id to "Easter",
            FestiveSeason.NIGERIA_INDEPENDENCE.id to "Nigeria Day",
            FestiveSeason.HALLOWEEN.id to "Halloween"
        )
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .festiveGlowBorder(
                enabled = activeSeason != FestiveSeason.NONE,
                cornerRadius = 14.dp,
                strokeWidth = 1.2.dp,
                isCard = true
            ),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
        border = BorderStroke(1.dp, BorderColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(GoldAccent.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Celebration,
                        contentDescription = null,
                        tint = GoldAccent,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "SEASONAL THEME CONTROL",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                    Text(
                        text = "ACTIVE: ${activeSeason.displayName.uppercase()} • MODE: ${currentOverride.uppercase()}",
                        color = DarkGreyText,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Text(
                text = "Tap any season below to switch right now—even outside its real holiday date—so you can inspect the logo, banner, particles, and flyby animation. Select Auto (Date) when finished to restore automatic scheduling.",
                color = SilverGray,
                fontSize = 11.sp,
                lineHeight = 15.sp
            )

            if (logoPreview != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(DeepObsidian)
                        .border(1.dp, BorderColor, RoundedCornerShape(12.dp))
                        .padding(vertical = 14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        logoPreview()
                        Text(
                            text = "${activeSeason.displayName} Logo Preview",
                            color = SilverGray,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            if (bannerPreview != null && activeSeason != FestiveSeason.NONE) {
                bannerPreview()
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                options.forEach { (key, label) ->
                    val isSelected = currentOverride.equals(key, ignoreCase = true)
                    val accent = FestiveSeason.fromId(key)?.toSpec()?.primaryAccent ?: EmeraldGreen
                    FilterChip(
                        selected = isSelected,
                        onClick = { onSelectOverride(key) },
                        label = {
                            Text(
                                text = label,
                                fontSize = 11.sp,
                                fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.Medium
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = accent.copy(alpha = 0.24f),
                            selectedLabelColor = Color.White,
                            containerColor = DeepObsidian,
                            labelColor = SilverGray
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = isSelected,
                            borderColor = BorderColor,
                            selectedBorderColor = accent
                        ),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("admin_festive_chip_${key.lowercase()}")
                    )
                }
            }

            if (activeSeason != FestiveSeason.NONE) {
                Spacer(modifier = Modifier.height(2.dp))
                OutlinedButton(
                    onClick = onPreviewFlyby,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("admin_festive_preview_flyby_btn"),
                    border = BorderStroke(1.dp, activeSeason.toSpec().secondaryAccent.copy(alpha = 0.7f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = activeSeason.toSpec().secondaryAccent),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "PREVIEW ${activeSeason.displayName.uppercase()} FLYBY NOW",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}
