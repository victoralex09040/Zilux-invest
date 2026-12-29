package com.example.ui.festive

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * Full-screen non-interactive roaming seasonal flyby overlay.
 * Passes smoothly from one random edge/point to another every ~25 seconds
 * (e.g. Santa riding a sleigh pulled by reindeer for Christmas, plus matching seasonal characters).
 */
@Composable
fun FestiveFlybyOverlay(
    themeState: FestiveThemeState,
    modifier: Modifier = Modifier
) {
    if (!themeState.effectsEnabled || themeState.season == FestiveSeason.NONE) return

    val spec = remember(themeState.season) { themeState.season.toSpec() }
    if (spec.flybyType == FestiveFlybyType.NONE) return

    var activeTrajectory by remember(themeState.season) { mutableStateOf<FlybyTrajectory?>(null) }
    val progress = remember(themeState.season) { Animatable(0f) }

    LaunchedEffect(themeState.season, themeState.effectsEnabled, themeState.previewFlybyNonce) {
        if (!themeState.effectsEnabled || themeState.season == FestiveSeason.NONE) {
            activeTrajectory = null
            return@LaunchedEffect
        }

        // First flyby fires immediately on admin preview tap; otherwise brief natural pause after load.
        val isManualPreview = themeState.previewFlybyNonce > 0L
        if (!isManualPreview) {
            delay(3500L)
        }

        while (true) {
            val traj = FlybyTrajectoryGenerator.generate()
            activeTrajectory = traj
            progress.snapTo(0f)
            progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = traj.durationMs, easing = LinearEasing)
            )
            activeTrajectory = null
            delay(FlybyTrajectoryGenerator.FLYBY_INTERVAL_MS)
        }
    }

    val traj = activeTrajectory ?: return

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .clearAndSetSemantics {}
    ) {
        val t = progress.value
        val w = size.width
        val h = size.height

        fun evalPoint(u: Float): Offset {
            val x = (traj.startX + (traj.endX - traj.startX) * u) * w
            val linearY = traj.startY + (traj.endY - traj.startY) * u
            val arc = sin(u * PI.toFloat()) * traj.arcOffsetY
            val y = (linearY + arc) * h
            return Offset(x, y)
        }

        val currentPos = evalPoint(t)
        val aheadPos = evalPoint((t + 0.02f).coerceAtMost(1f))
        val dx = aheadPos.x - currentPos.x
        val dy = aheadPos.y - currentPos.y
        val rawAngleDeg = atan2(dy, dx) * (180f / PI.toFloat())
        val tiltDeg = if (traj.goingRight) {
            rawAngleDeg.coerceIn(-18f, 18f)
        } else {
            val mirrored = if (rawAngleDeg > 0f) rawAngleDeg - 180f else rawAngleDeg + 180f
            (-mirrored).coerceIn(-18f, 18f)
        }

        // Soft sparkle trail behind the moving character
        drawSparkleTrail(
            evalPoint = ::evalPoint,
            currentT = t,
            trailColor = spec.secondaryAccent,
            primaryColor = spec.primaryAccent,
            flybyType = spec.flybyType
        )

        val bobOffsetY = sin(t * 22f).dp.toPx() * if (spec.flybyType == FestiveFlybyType.EASTER_BUNNY) 9f else 3f
        val unitPx = 1.dp.toPx()

        withTransform({
            translate(left = currentPos.x, top = currentPos.y + bobOffsetY)
            scale(scaleX = if (traj.goingRight) 1f else -1f, scaleY = 1f, pivot = Offset.Zero)
            rotate(degrees = tiltDeg, pivot = Offset.Zero)
        }) {
            when (spec.flybyType) {
                FestiveFlybyType.SANTA_SLEIGH -> drawSantaSleighWithReindeer(phase = t * 24f, unit = unitPx)
                FestiveFlybyType.FIREWORK_ROCKET -> drawNewYearFireworkRocket(t = t, unit = unitPx)
                FestiveFlybyType.CUPID_HEARTS -> drawValentineCupidRibbon(phase = t * 20f, unit = unitPx)
                FestiveFlybyType.CRESCENT_LANTERN -> drawRamadanCrescentLantern(phase = t * 14f, unit = unitPx)
                FestiveFlybyType.EASTER_BUNNY -> drawEasterBunny(phase = t * 26f, unit = unitPx)
                FestiveFlybyType.NIGERIA_EAGLE_RIBBON -> drawNigeriaEagleAndRibbon(phase = t * 22f, unit = unitPx)
                FestiveFlybyType.WITCH_BROOM -> drawHalloweenWitchAndBats(phase = t * 22f, unit = unitPx)
                FestiveFlybyType.NONE -> Unit
            }
        }
    }
}

private fun DrawScope.drawSparkleTrail(
    evalPoint: (Float) -> Offset,
    currentT: Float,
    trailColor: Color,
    primaryColor: Color,
    flybyType: FestiveFlybyType
) {
    val steps = 12
    for (i in 1..steps) {
        val u = currentT - i * 0.015f
        if (u <= 0f) continue
        val pt = evalPoint(u)
        val fade = (1f - i / (steps + 1f))
        val jitterY = sin(u * 65f + i * 2.1f) * 9.dp.toPx()
        val pos = Offset(pt.x, pt.y + jitterY)
        val r = (1.6f + fade * 2.8f).dp.toPx()
        val tint = if (i % 3 == 0) primaryColor else trailColor
        drawCircle(
            color = tint.copy(alpha = fade * 0.24f),
            radius = r * 2.1f,
            center = pos
        )
        if (flybyType == FestiveFlybyType.CUPID_HEARTS && i % 3 == 0) {
            drawMiniHeart(pos, r * 1.4f, tint.copy(alpha = fade * 0.72f))
        } else {
            drawFourPointStar(pos, r * 1.25f, tint.copy(alpha = fade * 0.78f))
        }
    }
}

private fun DrawScope.drawFourPointStar(center: Offset, size: Float, color: Color) {
    val p = Path().apply {
        moveTo(center.x, center.y - size)
        quadraticTo(center.x, center.y, center.x + size, center.y)
        quadraticTo(center.x, center.y, center.x, center.y + size)
        quadraticTo(center.x, center.y, center.x - size, center.y)
        quadraticTo(center.x, center.y, center.x, center.y - size)
        close()
    }
    drawPath(p, color = color)
}

private fun DrawScope.drawMiniHeart(center: Offset, s: Float, color: Color) {
    val p = Path().apply {
        moveTo(center.x, center.y + s * 0.6f)
        cubicTo(center.x - s * 1.1f, center.y, center.x - s * 0.9f, center.y - s * 0.9f, center.x, center.y - s * 0.25f)
        cubicTo(center.x + s * 0.9f, center.y - s * 0.9f, center.x + s * 1.1f, center.y, center.x, center.y + s * 0.6f)
        close()
    }
    drawPath(p, color = color)
}

/**
 * Christmas: Santa riding a crimson-gold sleigh pulled by two animated reindeer.
 */
private fun DrawScope.drawSantaSleighWithReindeer(phase: Float, unit: Float) {
    val gold = Color(0xFFFFD54F)
    val crimson = Color(0xFFD32F2F)
    val darkBrown = Color(0xFF8D5B4C)
    val warmWhite = Color(0xFFFFF8E1)

    // Soft golden sky halo behind ensemble
    drawCircle(
        color = gold.copy(alpha = 0.14f),
        radius = 48f * unit,
        center = Offset(10f * unit, -2f * unit)
    )

    // Golden reins linking sleigh to both reindeer
    drawLine(
        color = gold.copy(alpha = 0.85f),
        start = Offset(-16f * unit, -2f * unit),
        end = Offset(16f * unit, -1f * unit),
        strokeWidth = 1.4f * unit,
        cap = StrokeCap.Round
    )
    drawLine(
        color = gold.copy(alpha = 0.85f),
        start = Offset(-16f * unit, -2f * unit),
        end = Offset(46f * unit, -2f * unit),
        strokeWidth = 1.2f * unit,
        cap = StrokeCap.Round
    )

    // Sleigh runner ski (gold curved rail)
    val runner = Path().apply {
        moveTo(-64f * unit, 11f * unit)
        lineTo(-22f * unit, 11f * unit)
        quadraticTo(-10f * unit, 11f * unit, -10f * unit, 3f * unit)
    }
    drawPath(runner, color = gold, style = Stroke(width = 2.4f * unit, cap = StrokeCap.Round))
    drawLine(color = gold, start = Offset(-52f * unit, 6f * unit), end = Offset(-52f * unit, 11f * unit), strokeWidth = 1.8f * unit)
    drawLine(color = gold, start = Offset(-28f * unit, 6f * unit), end = Offset(-28f * unit, 11f * unit), strokeWidth = 1.8f * unit)

    // Gift sack in back of sleigh
    drawCircle(color = Color(0xFF2E7D32), radius = 7.5f * unit, center = Offset(-53f * unit, -5f * unit))
    drawCircle(color = gold, radius = 2.2f * unit, center = Offset(-51f * unit, -12f * unit))

    // Sleigh body
    val sleigh = Path().apply {
        moveTo(-62f * unit, 5f * unit)
        lineTo(-24f * unit, 5f * unit)
        quadraticTo(-15f * unit, 4f * unit, -16f * unit, -6f * unit)
        lineTo(-25f * unit, -3f * unit)
        quadraticTo(-33f * unit, -1f * unit, -38f * unit, -6f * unit)
        lineTo(-59f * unit, -6f * unit)
        quadraticTo(-64f * unit, -5f * unit, -62f * unit, 5f * unit)
        close()
    }
    drawPath(sleigh, color = crimson)
    drawPath(sleigh, color = gold, style = Stroke(width = 1.3f * unit, join = StrokeJoin.Round))

    // Santa torso, beard, face, and iconic hat
    drawRoundRect(
        color = crimson,
        topLeft = Offset(-46f * unit, -16f * unit),
        size = Size(13f * unit, 12f * unit),
        cornerRadius = CornerRadius(4f * unit, 4f * unit)
    )
    drawCircle(color = Color(0xFFFFCCBC), radius = 4.5f * unit, center = Offset(-38f * unit, -19.5f * unit))
    drawCircle(color = warmWhite, radius = 3.8f * unit, center = Offset(-35.5f * unit, -17f * unit))
    val hat = Path().apply {
        moveTo(-43f * unit, -22f * unit)
        lineTo(-33f * unit, -22f * unit)
        lineTo(-47f * unit, -30f * unit)
        close()
    }
    drawPath(hat, color = crimson)
    drawLine(color = warmWhite, start = Offset(-43.5f * unit, -22f * unit), end = Offset(-32.5f * unit, -22f * unit), strokeWidth = 2.6f * unit, cap = StrokeCap.Round)
    drawCircle(color = warmWhite, radius = 2.2f * unit, center = Offset(-47.5f * unit, -30f * unit))

    // Two galloping reindeer (rear + lead Rudolph!)
    drawReindeer(offsetX = 16f * unit, offsetY = 0f, legSwing = sin(phase) * 5f * unit, bodyColor = darkBrown, isRudolph = false, unit = unit)
    drawReindeer(offsetX = 48f * unit, offsetY = -1.5f * unit, legSwing = sin(phase + 1.4f) * 5.5f * unit, bodyColor = Color(0xFFA16B58), isRudolph = true, unit = unit)
}

private fun DrawScope.drawReindeer(
    offsetX: Float,
    offsetY: Float,
    legSwing: Float,
    bodyColor: Color,
    isRudolph: Boolean,
    unit: Float
) {
    // Legs
    drawLine(bodyColor, Offset(offsetX - 6f * unit, offsetY + 3f * unit), Offset(offsetX - 10f * unit - legSwing, offsetY + 12f * unit), 2f * unit, StrokeCap.Round)
    drawLine(bodyColor, Offset(offsetX - 3f * unit, offsetY + 3f * unit), Offset(offsetX - 4f * unit + legSwing, offsetY + 12f * unit), 2f * unit, StrokeCap.Round)
    drawLine(bodyColor, Offset(offsetX + 5f * unit, offsetY + 2f * unit), Offset(offsetX + 9f * unit + legSwing, offsetY + 11f * unit), 2f * unit, StrokeCap.Round)
    drawLine(bodyColor, Offset(offsetX + 8f * unit, offsetY + 2f * unit), Offset(offsetX + 12f * unit - legSwing, offsetY + 11f * unit), 2f * unit, StrokeCap.Round)

    // Body oval & neck/head
    drawOval(bodyColor, Offset(offsetX - 9f * unit, offsetY - 4f * unit), Size(18f * unit, 9f * unit))
    drawLine(bodyColor, Offset(offsetX + 6f * unit, offsetY - 2f * unit), Offset(offsetX + 12f * unit, offsetY - 10f * unit), 4.2f * unit, StrokeCap.Round)
    drawOval(bodyColor, Offset(offsetX + 9f * unit, offsetY - 13.5f * unit), Size(9f * unit, 6f * unit))

    // Antlers
    val antlerColor = Color(0xFFFFE082)
    drawLine(antlerColor, Offset(offsetX + 11f * unit, offsetY - 13f * unit), Offset(offsetX + 8f * unit, offsetY - 21f * unit), 1.4f * unit, StrokeCap.Round)
    drawLine(antlerColor, Offset(offsetX + 9.5f * unit, offsetY - 17f * unit), Offset(offsetX + 13.5f * unit, offsetY - 20f * unit), 1.2f * unit, StrokeCap.Round)

    // Glowing red Rudolph nose!
    if (isRudolph) {
        drawCircle(Color(0xFFFF1744).copy(alpha = 0.42f), 6f * unit, Offset(offsetX + 18.5f * unit, offsetY - 10.5f * unit))
        drawCircle(Color(0xFFFF1744), 2.3f * unit, Offset(offsetX + 18.5f * unit, offsetY - 10.5f * unit))
    }
    // Tail tuft
    drawCircle(Color(0xFFFFF8E1), 2f * unit, Offset(offsetX - 10f * unit, offsetY - 1f * unit))
}

/**
 * New Year: Golden firework rocket soaring across and bursting into a crisp starburst.
 */
private fun DrawScope.drawNewYearFireworkRocket(t: Float, unit: Float) {
    val gold = Color(0xFFFFD700)
    val cyan = Color(0xFF40C4FF)
    val white = Color.White

    // Flame plume
    val flame = Path().apply {
        moveTo(-14f * unit, -4f * unit)
        lineTo(-32f * unit, 0f)
        lineTo(-14f * unit, 4f * unit)
        close()
    }
    drawPath(flame, color = Color(0xFFFF9100).copy(alpha = 0.9f))
    drawRoundRect(color = gold, topLeft = Offset(-14f * unit, -5f * unit), size = Size(24f * unit, 10f * unit), cornerRadius = CornerRadius(3f * unit, 3f * unit))
    drawRect(color = cyan, topLeft = Offset(-6f * unit, -5f * unit), size = Size(6f * unit, 10f * unit))
    val nose = Path().apply {
        moveTo(10f * unit, -6.5f * unit)
        lineTo(24f * unit, 0f)
        lineTo(10f * unit, 6.5f * unit)
        close()
    }
    drawPath(nose, color = white)

    // Celebratory starburst pop during the middle-late transit window
    val burstWindow = ((t - 0.35f) / 0.38f).coerceIn(0f, 1f)
    if (burstWindow in 0.02f..0.98f) {
        val alpha = 1f - burstWindow
        val burstR = (10f + burstWindow * 38f) * unit
        for (i in 0 until 10) {
            val ang = i * (2f * PI / 10f).toFloat()
            val p = Offset(cos(ang) * burstR, sin(ang) * burstR)
            val tint = if (i % 2 == 0) gold else cyan
            drawLine(tint.copy(alpha = alpha * 0.8f), Offset.Zero, p, 1.8f * unit, StrokeCap.Round)
            drawCircle(white.copy(alpha = alpha), 2.2f * unit, p)
        }
    }
}

/**
 * Valentine's Day: Winged golden heart arrow trailing rose-pink ribbon.
 */
private fun DrawScope.drawValentineCupidRibbon(phase: Float, unit: Float) {
    val rose = Color(0xFFFF4D8D)
    val softPink = Color(0xFFFF80AB)
    val gold = Color(0xFFFFD54F)

    // Ribbon wave behind
    val ribbon = Path().apply {
        moveTo(-42f * unit, sin(phase) * 5f * unit)
        quadraticTo(-24f * unit, -sin(phase) * 8f * unit, -6f * unit, 0f)
    }
    drawPath(ribbon, color = softPink.copy(alpha = 0.85f), style = Stroke(width = 3.2f * unit, cap = StrokeCap.Round))

    // Golden arrow shaft + head
    drawLine(gold, Offset(-24f * unit, 0f), Offset(24f * unit, 0f), 2.2f * unit, StrokeCap.Round)
    val head = Path().apply {
        moveTo(18f * unit, -6f * unit)
        lineTo(30f * unit, 0f)
        lineTo(18f * unit, 6f * unit)
        close()
    }
    drawPath(head, color = gold)

    // Glowing heart centerpiece with gentle wings
    val wingFlap = sin(phase) * 5f * unit
    val wingLeft = Path().apply {
        moveTo(-4f * unit, -3f * unit)
        quadraticTo(-14f * unit, -18f * unit + wingFlap, -22f * unit, -8f * unit + wingFlap)
        quadraticTo(-12f * unit, -4f * unit, -4f * unit, 0f)
        close()
    }
    drawPath(wingLeft, color = Color.White.copy(alpha = 0.88f))
    drawCircle(rose.copy(alpha = 0.28f), 18f * unit, Offset(0f, 0f))
    drawMiniHeart(Offset(0f, 0f), 11f * unit, rose)
}

/**
 * Ramadan & Eid: Luminous golden crescent carrying a swaying ornate lantern.
 */
private fun DrawScope.drawRamadanCrescentLantern(phase: Float, unit: Float) {
    val gold = Color(0xFFFFCA28)
    val teal = Color(0xFF26A69A)
    val lanternGlow = Color(0xFFFFF59D)

    drawCircle(gold.copy(alpha = 0.18f), 34f * unit, Offset.Zero)
    // Crescent moon
    val crescent = Path().apply {
        addOval(androidx.compose.ui.geometry.Rect(-18f * unit, -18f * unit, 18f * unit, 18f * unit))
    }
    val cutout = Path().apply {
        addOval(androidx.compose.ui.geometry.Rect(-10f * unit, -20f * unit, 22f * unit, 12f * unit))
    }
    val moon = Path.combine(androidx.compose.ui.graphics.PathOperation.Difference, crescent, cutout)
    drawPath(moon, color = gold)

    // Hanging glowing lantern swaying gently
    val swayX = sin(phase) * 4f * unit
    drawLine(gold, Offset(8f * unit, -12f * unit), Offset(8f * unit + swayX, 3f * unit), 1.4f * unit)
    drawCircle(lanternGlow.copy(alpha = 0.35f), 12f * unit, Offset(8f * unit + swayX, 9f * unit))
    val lantern = Path().apply {
        moveTo(8f * unit + swayX, 2f * unit)
        lineTo(14f * unit + swayX, 8f * unit)
        lineTo(11f * unit + swayX, 16f * unit)
        lineTo(5f * unit + swayX, 16f * unit)
        lineTo(2f * unit + swayX, 8f * unit)
        close()
    }
    drawPath(lantern, color = teal)
    drawPath(lantern, color = gold, style = Stroke(1.5f * unit, join = StrokeJoin.Round))
    drawCircle(lanternGlow, 3.2f * unit, Offset(8f * unit + swayX, 10f * unit))
    drawFourPointStar(Offset(-14f * unit, -10f * unit), 5.5f * unit, lanternGlow)
}

/**
 * Easter: Hopping white-mint bunny carrying a tiny pastel egg basket.
 */
private fun DrawScope.drawEasterBunny(phase: Float, unit: Float) {
    val fur = Color(0xFFF5F5F5)
    val mint = Color(0xFF69F0AE)
    val lavender = Color(0xFFCE93D8)
    val eggGold = Color(0xFFFFE082)
    val hop = sin(phase) * 3.5f * unit

    drawCircle(mint.copy(alpha = 0.16f), 28f * unit, Offset.Zero)
    // Tail & body
    drawCircle(Color.White, 5f * unit, Offset(-15f * unit, 2f * unit))
    drawOval(fur, Offset(-12f * unit, -7f * unit), Size(22f * unit, 16f * unit))
    // Head + floppy ears
    drawCircle(fur, 8.5f * unit, Offset(12f * unit, -9f * unit))
    drawOval(fur, Offset(5f * unit, -28f * unit + hop * 0.4f), Size(6f * unit, 17f * unit))
    drawOval(Color(0xFFF8BBD0), Offset(6.8f * unit, -24f * unit + hop * 0.4f), Size(2.4f * unit, 10f * unit))
    drawOval(fur, Offset(11.5f * unit, -26f * unit - hop * 0.3f), Size(5.5f * unit, 15f * unit))
    drawCircle(Color(0xFF171C26), 1.6f * unit, Offset(16f * unit, -10.5f * unit))
    drawCircle(Color(0xFFF48FB1), 1.8f * unit, Offset(20f * unit, -8f * unit))

    // Pastel eggs floating/tucked in basket
    drawRoundRect(Color(0xFFD7CCC8), Offset(-2f * unit, -12f * unit), Size(13f * unit, 8f * unit), CornerRadius(3f * unit, 3f * unit))
    drawOval(mint, Offset(-1f * unit, -16f * unit), Size(5.5f * unit, 7f * unit))
    drawOval(lavender, Offset(3.5f * unit, -16.5f * unit), Size(5.5f * unit, 7.5f * unit))
    drawOval(eggGold, Offset(7.5f * unit, -15.5f * unit), Size(5f * unit, 6.5f * unit))
}

/**
 * Nigeria Independence Day: Soaring eagle towing a waving green-white-green ribbon streamer.
 */
private fun DrawScope.drawNigeriaEagleAndRibbon(phase: Float, unit: Float) {
    val ngGreen = Color(0xFF00B248)
    val white = Color.White
    val gold = Color(0xFFFFD54F)
    val wave = sin(phase) * 5f * unit

    // Green-White-Green waving ribbon banner
    val topBand = Path().apply {
        moveTo(-64f * unit, -7f * unit + wave)
        quadraticTo(-38f * unit, -12f * unit - wave, -10f * unit, -6f * unit)
    }
    val midBand = Path().apply {
        moveTo(-64f * unit, -2f * unit + wave)
        quadraticTo(-38f * unit, -7f * unit - wave, -10f * unit, -1f * unit)
    }
    val botBand = Path().apply {
        moveTo(-64f * unit, 3f * unit + wave)
        quadraticTo(-38f * unit, -2f * unit - wave, -10f * unit, 4f * unit)
    }
    drawPath(topBand, color = ngGreen, style = Stroke(4.5f * unit, cap = StrokeCap.Round))
    drawPath(midBand, color = white, style = Stroke(4.5f * unit, cap = StrokeCap.Round))
    drawPath(botBand, color = ngGreen, style = Stroke(4.5f * unit, cap = StrokeCap.Round))

    // Golden-emerald soaring eagle towing the banner
    val flap = sin(phase) * 9f * unit
    val wing = Path().apply {
        moveTo(-4f * unit, 0f)
        quadraticTo(6f * unit, -20f * unit + flap, 24f * unit, -12f * unit + flap)
        quadraticTo(14f * unit, -4f * unit, 8f * unit, 2f * unit)
        close()
    }
    drawPath(wing, color = white)
    drawPath(wing, color = ngGreen, style = Stroke(1.6f * unit, join = StrokeJoin.Round))
    drawOval(ngGreen, Offset(-6f * unit, -4f * unit), Size(24f * unit, 10f * unit))
    drawCircle(gold, 4.2f * unit, Offset(19f * unit, -1f * unit))
    val beak = Path().apply {
        moveTo(22.5f * unit, -2.5f * unit)
        lineTo(29f * unit, 0f)
        lineTo(22.5f * unit, 2.5f * unit)
        close()
    }
    drawPath(beak, color = Color(0xFFFFCA28))
}

/**
 * Halloween: Witch silhouette on a broomstick flanked by two tiny flapping bats.
 */
private fun DrawScope.drawHalloweenWitchAndBats(phase: Float, unit: Float) {
    val violet = Color(0xFFAB47BC)
    val amber = Color(0xFFFF7043)
    val broomBrown = Color(0xFF8D6E63)
    val silhouette = Color(0xFF1A1026)

    // Ember glow aura
    drawCircle(violet.copy(alpha = 0.24f), 32f * unit, Offset.Zero)
    drawCircle(amber.copy(alpha = 0.14f), 20f * unit, Offset(6f * unit, 0f))

    // Broomstick + bristles
    drawLine(broomBrown, Offset(-32f * unit, 8f * unit), Offset(28f * unit, 2f * unit), 3f * unit, StrokeCap.Round)
    val bristles = Path().apply {
        moveTo(-28f * unit, 8f * unit)
        lineTo(-46f * unit, 1f * unit)
        lineTo(-44f * unit, 15f * unit)
        close()
    }
    drawPath(bristles, color = amber)

    // Witch cape, body & pointed hat
    val cape = Path().apply {
        moveTo(-6f * unit, -8f * unit)
        quadraticTo(-22f * unit, -4f * unit + sin(phase) * 3f * unit, -26f * unit, 6f * unit)
        lineTo(-2f * unit, 5f * unit)
        close()
    }
    drawPath(cape, color = silhouette)
    drawPath(cape, color = violet.copy(alpha = 0.85f), style = Stroke(1.3f * unit))
    drawCircle(silhouette, 5f * unit, Offset(1f * unit, -12f * unit))
    // Pointed hat
    val hat = Path().apply {
        moveTo(-9f * unit, -14f * unit)
        lineTo(11f * unit, -14f * unit)
        lineTo(-4f * unit, -30f * unit)
        close()
    }
    drawPath(hat, color = silhouette)
    drawPath(hat, color = amber, style = Stroke(1.3f * unit, join = StrokeJoin.Round))

    // Two tiny flapping bats accompanying
    val flap = sin(phase * 1.6f) * 4f * unit
    listOf(Offset(26f * unit, -16f * unit), Offset(-38f * unit, -18f * unit)).forEach { bp ->
        val bat = Path().apply {
            moveTo(bp.x, bp.y)
            quadraticTo(bp.x - 6f * unit, bp.y - 8f * unit + flap, bp.x - 10f * unit, bp.y + 1f * unit + flap)
            lineTo(bp.x, bp.y + 3f * unit)
            lineTo(bp.x + 10f * unit, bp.y + 1f * unit + flap)
            quadraticTo(bp.x + 6f * unit, bp.y - 8f * unit + flap, bp.x, bp.y)
            close()
        }
        drawPath(bat, color = violet)
    }
}
