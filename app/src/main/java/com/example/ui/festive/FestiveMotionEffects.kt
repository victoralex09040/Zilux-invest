package com.example.ui.festive

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * Adds a smooth rotating light-sweep glowing border inspired by the empty chat input shimmer vibe.
 * Best applied on empty inputs (isCard = false) or featured cards (isCard = true).
 */
fun Modifier.festiveGlowBorder(
    enabled: Boolean,
    cornerRadius: Dp = 8.dp,
    strokeWidth: Dp = 1.6.dp,
    speedMs: Int = 3400,
    isCard: Boolean = false
): Modifier = composed {
    val themeState = LocalFestiveTheme.current
    if (!enabled || !themeState.effectsEnabled) return@composed this

    val spec = remember(themeState.season) { themeState.season.toSpec() }
    val transition = rememberInfiniteTransition(label = "festive_glow_border")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (isCard) speedMs + 1800 else speedMs,
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "festive_glow_angle"
    )
    val pulse by transition.animateFloat(
        initialValue = 0.65f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "festive_glow_pulse"
    )

    val colorInts = remember(spec.borderSweepColors, isCard) {
        spec.borderSweepColors.map { c ->
            val adjusted = if (isCard) c.copy(alpha = c.alpha * 0.72f) else c
            android.graphics.Color.argb(
                (adjusted.alpha * 255f).toInt().coerceIn(0, 255),
                (adjusted.red * 255f).toInt().coerceIn(0, 255),
                (adjusted.green * 255f).toInt().coerceIn(0, 255),
                (adjusted.blue * 255f).toInt().coerceIn(0, 255)
            )
        }.toIntArray()
    }
    val shaderMatrix = remember { android.graphics.Matrix() }

    this.drawWithContent {
        drawContent()
        val strokePx = strokeWidth.toPx()
        val radiusPx = cornerRadius.toPx()
        val halfStroke = strokePx / 2f
        val insetSize = Size(
            width = (size.width - strokePx).coerceAtLeast(1f),
            height = (size.height - strokePx).coerceAtLeast(1f)
        )
        val topLeft = Offset(halfStroke, halfStroke)
        val center = Offset(size.width / 2f, size.height / 2f)

        val sweepShader = android.graphics.SweepGradient(center.x, center.y, colorInts, null)
        shaderMatrix.setRotate(angle, center.x, center.y)
        sweepShader.setLocalMatrix(shaderMatrix)
        val sweepBrush = androidx.compose.ui.graphics.ShaderBrush(sweepShader)

        // Soft fixed outer glow hugging the exact card/container perimeter
        drawRoundRect(
            brush = sweepBrush,
            topLeft = topLeft,
            size = insetSize,
            cornerRadius = CornerRadius(radiusPx, radiusPx),
            style = Stroke(width = strokePx * if (isCard) 2.0f else 2.2f),
            alpha = (if (isCard) 0.14f else 0.20f) * pulse
        )
        // Crisp fixed highlight line tracing the exact border (never rotates the box itself)
        drawRoundRect(
            brush = sweepBrush,
            topLeft = topLeft,
            size = insetSize,
            cornerRadius = CornerRadius(radiusPx, radiusPx),
            style = Stroke(width = strokePx),
            alpha = (if (isCard) 0.72f else 0.88f) * pulse
        )
    }
}

private data class AmbientParticle(
    val startX: Float,
    val startY: Float,
    val speedY: Float,
    val driftAmp: Float,
    val driftFreq: Float,
    val phase: Float,
    val sizeDp: Float,
    val alpha: Float,
    val colorIndex: Int,
    val spinSpeed: Float
)

/**
 * Lightweight, non-interactive ambient falling particle canvas layer tailored to each season.
 */
@Composable
fun FestiveParticleOverlay(
    season: FestiveSeason,
    enabled: Boolean,
    modifier: Modifier = Modifier
) {
    if (!enabled || season == FestiveSeason.NONE) return
    val spec = remember(season) { season.toSpec() }
    if (spec.particleStyle == FestiveParticleStyle.NONE || spec.particleColors.isEmpty()) return

    val particleCount = remember(spec.particleStyle) {
        when (spec.particleStyle) {
            FestiveParticleStyle.SNOW -> 24
            FestiveParticleStyle.CONFETTI -> 22
            FestiveParticleStyle.RIBBONS -> 20
            FestiveParticleStyle.EMBERS -> 20
            else -> 18
        }
    }

    val particles = remember(season, particleCount) {
        val rng = Random(season.ordinal * 997 + 17)
        List(particleCount) {
            AmbientParticle(
                startX = rng.nextFloat(),
                startY = rng.nextFloat(),
                speedY = 0.032f + rng.nextFloat() * 0.055f,
                driftAmp = 0.014f + rng.nextFloat() * 0.032f,
                driftFreq = 0.7f + rng.nextFloat() * 1.1f,
                phase = rng.nextFloat() * (2f * PI.toFloat()),
                sizeDp = 3.5f + rng.nextFloat() * 4.5f,
                alpha = 0.35f + rng.nextFloat() * 0.42f,
                colorIndex = rng.nextInt(spec.particleColors.size),
                spinSpeed = (rng.nextFloat() * 2f - 1f) * 60f
            )
        }
    }

    var elapsedSeconds by remember(season) { mutableFloatStateOf(0f) }
    LaunchedEffect(season, enabled) {
        var lastNanos = 0L
        while (true) {
            withFrameNanos { frameNanos ->
                if (lastNanos != 0L) {
                    val deltaSec = ((frameNanos - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    elapsedSeconds += deltaSec
                }
                lastNanos = frameNanos
            }
        }
    }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .clearAndSetSemantics {}
    ) {
        val w = size.width
        val h = size.height
        val t = elapsedSeconds
        val colors = spec.particleColors
        val risesUp = spec.particleStyle == FestiveParticleStyle.EMBERS ||
            spec.particleStyle == FestiveParticleStyle.HEARTS

        for (p in particles) {
            val rawProgress = (p.startY + t * p.speedY) % 1.12f
            val yNorm = if (risesUp) 1.06f - rawProgress else rawProgress - 0.06f
            val xNorm = (p.startX + sin(t * p.driftFreq + p.phase) * p.driftAmp)
            val center = Offset(x = xNorm * w, y = yNorm * h)
            val r = p.sizeDp.dp.toPx()
            val color = colors[p.colorIndex].copy(alpha = p.alpha)

            when (spec.particleStyle) {
                FestiveParticleStyle.SNOW -> {
                    drawCircle(color = color.copy(alpha = p.alpha * 0.28f), radius = r * 1.4f, center = center)
                    drawCircle(color = color, radius = r * 0.58f, center = center)
                    if (r > 5.5.dp.toPx()) {
                        for (i in 0 until 3) {
                            val ang = (i * 60f + t * p.spinSpeed * 0.35f) * (PI / 180f).toFloat()
                            val dx = cos(ang) * r * 0.95f
                            val dy = sin(ang) * r * 0.95f
                            drawLine(
                                color = color.copy(alpha = p.alpha * 0.7f),
                                start = Offset(center.x - dx, center.y - dy),
                                end = Offset(center.x + dx, center.y + dy),
                                strokeWidth = 1.dp.toPx(),
                                cap = StrokeCap.Round
                            )
                        }
                    }
                }

                FestiveParticleStyle.CONFETTI -> {
                    rotate(degrees = p.spinSpeed * t, pivot = center) {
                        drawRoundRect(
                            color = color,
                            topLeft = Offset(center.x - r * 0.7f, center.y - r * 0.35f),
                            size = Size(r * 1.4f, r * 0.7f),
                            cornerRadius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx())
                        )
                    }
                }

                FestiveParticleStyle.RIBBONS -> {
                    rotate(degrees = p.spinSpeed * t * 0.7f, pivot = center) {
                        drawRoundRect(
                            color = color,
                            topLeft = Offset(center.x - r * 1.0f, center.y - r * 0.28f),
                            size = Size(r * 2.0f, r * 0.56f),
                            cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                        )
                    }
                }

                FestiveParticleStyle.HEARTS -> {
                    val path = Path().apply {
                        val s = r * 0.95f
                        moveTo(center.x, center.y + s * 0.65f)
                        cubicTo(
                            center.x - s * 1.15f, center.y + s * 0.05f,
                            center.x - s * 0.95f, center.y - s * 0.95f,
                            center.x, center.y - s * 0.3f
                        )
                        cubicTo(
                            center.x + s * 0.95f, center.y - s * 0.95f,
                            center.x + s * 1.15f, center.y + s * 0.05f,
                            center.x, center.y + s * 0.65f
                        )
                        close()
                    }
                    drawPath(path = path, color = color)
                }

                FestiveParticleStyle.CRESCENTS_STARS -> {
                    if (p.colorIndex % 2 == 0) {
                        // Crisp 4-point twinkling star
                        val twinkle = 0.55f + 0.45f * sin(t * 2.4f + p.phase)
                        val s = r * 1.05f * twinkle
                        val star = Path().apply {
                            moveTo(center.x, center.y - s)
                            quadraticTo(center.x, center.y, center.x + s, center.y)
                            quadraticTo(center.x, center.y, center.x, center.y + s)
                            quadraticTo(center.x, center.y, center.x - s, center.y)
                            quadraticTo(center.x, center.y, center.x, center.y - s)
                            close()
                        }
                        drawPath(star, color = color)
                    } else {
                        drawCircle(color = color.copy(alpha = p.alpha * 0.28f), radius = r * 1.2f, center = center)
                        drawCircle(color = color, radius = r * 0.5f, center = center)
                    }
                }

                FestiveParticleStyle.PETALS -> {
                    rotate(degrees = p.spinSpeed * t * 0.8f, pivot = center) {
                        drawOval(
                            color = color,
                            topLeft = Offset(center.x - r * 0.9f, center.y - r * 0.45f),
                            size = Size(r * 1.8f, r * 0.9f)
                        )
                    }
                }

                FestiveParticleStyle.EMBERS -> {
                    val flicker = 0.55f + 0.45f * sin(t * 4.2f + p.phase)
                    drawCircle(
                        color = color.copy(alpha = p.alpha * 0.35f * flicker),
                        radius = r * 1.7f,
                        center = center
                    )
                    drawCircle(
                        color = color.copy(alpha = p.alpha * flicker),
                        radius = r * 0.52f,
                        center = center
                    )
                }

                FestiveParticleStyle.NONE -> Unit
            }
        }
    }
}
