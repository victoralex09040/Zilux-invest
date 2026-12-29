package com.example.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.PlanVisualTier
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.EmeraldGreen
import com.example.ui.theme.GoldAccent
import com.example.ui.theme.SilverGray
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

fun PlanVisualTier.accentColor(): Color = when (this) {
    PlanVisualTier.STARTER -> EmeraldGreen
    PlanVisualTier.GROWTH -> Color(0xFF2EE6A6)
    PlanVisualTier.PRO -> ElectricBlue
    PlanVisualTier.ELITE -> GoldAccent
}

private fun PlanVisualTier.gradientColors(): List<Color> = when (this) {
    PlanVisualTier.STARTER -> listOf(Color(0xFF0A261B), Color(0xFF071611), Color(0xFF040D0A))
    PlanVisualTier.GROWTH -> listOf(Color(0xFF0B2E26), Color(0xFF081C18), Color(0xFF040E0C))
    PlanVisualTier.PRO -> listOf(Color(0xFF0B2233), Color(0xFF071923), Color(0xFF040D12))
    PlanVisualTier.ELITE -> listOf(Color(0xFF2A220D), Color(0xFF10201A), Color(0xFF060E0B))
}

/**
 * Logo-matched layered emerald/obsidian/gold geometric artwork banner for Investment Plan cards
 * and PlanDetailScreen. Scales cleanly to any dynamic admin-created plan via PlanVisualTier.
 */
@Composable
fun PlanTierBanner(
    tier: PlanVisualTier,
    isOfficial: Boolean,
    modifier: Modifier = Modifier,
    height: Dp = 84.dp
) {
    val accent = tier.accentColor()
    val bgColors = tier.gradientColors()

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(12.dp))
            .background(Brush.linearGradient(bgColors))
            .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            // Soft ambient glow on the right side behind the geometric emblem
            val emblemCenter = Offset(size.width - 54.dp.toPx(), size.height / 2f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(accent.copy(alpha = 0.34f), accent.copy(alpha = 0.08f), Color.Transparent),
                    center = emblemCenter,
                    radius = size.height * 0.95f
                ),
                center = emblemCenter,
                radius = size.height * 0.95f
            )

            // Subtle diagonal crystalline grid lines
            drawLine(
                color = accent.copy(alpha = 0.08f),
                start = Offset(size.width * 0.45f, 0f),
                end = Offset(size.width * 0.72f, size.height),
                strokeWidth = 1.dp.toPx()
            )
            drawLine(
                color = accent.copy(alpha = 0.06f),
                start = Offset(size.width * 0.62f, 0f),
                end = Offset(size.width * 0.88f, size.height),
                strokeWidth = 1.dp.toPx()
            )

            val r = size.height * 0.34f
            when (tier) {
                PlanVisualTier.STARTER -> {
                    // Minimal glowing emerald hexagon seed node
                    val hex = hexagonPath(emblemCenter, r)
                    drawPath(hex, color = accent.copy(alpha = 0.2f))
                    drawPath(hex, color = accent, style = Stroke(width = 1.8.dp.toPx()))
                    val inner = hexagonPath(emblemCenter, r * 0.48f)
                    drawPath(inner, color = accent.copy(alpha = 0.85f))
                }

                PlanVisualTier.GROWTH -> {
                    // Ascending twin emerald crystal pillars + growth arc
                    val baseLine = emblemCenter.y + r * 0.9f
                    drawRoundRect(
                        color = accent.copy(alpha = 0.35f),
                        topLeft = Offset(emblemCenter.x - r * 0.85f, baseLine - r * 0.95f),
                        size = Size(r * 0.55f, r * 0.95f),
                        cornerRadius = CornerRadius(4.dp.toPx())
                    )
                    drawRoundRect(
                        color = accent.copy(alpha = 0.8f),
                        topLeft = Offset(emblemCenter.x - r * 0.1f, baseLine - r * 1.45f),
                        size = Size(r * 0.65f, r * 1.45f),
                        cornerRadius = CornerRadius(4.dp.toPx())
                    )
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.22f),
                        topLeft = Offset(emblemCenter.x + r * 0.65f, baseLine - r * 1.75f),
                        size = Size(r * 0.3f, r * 1.75f),
                        cornerRadius = CornerRadius(3.dp.toPx())
                    )
                    val arc = Path().apply {
                        moveTo(emblemCenter.x - r * 1.0f, baseLine - r * 0.55f)
                        quadraticTo(emblemCenter.x - r * 0.2f, baseLine - r * 1.05f, emblemCenter.x + r * 0.95f, baseLine - r * 1.82f)
                    }
                    drawPath(arc, color = GoldAccent, style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round))
                }

                PlanVisualTier.PRO -> {
                    // Armored isometric emerald/teal vault cube with gold edge trim
                    val top = Offset(emblemCenter.x, emblemCenter.y - r)
                    val left = Offset(emblemCenter.x - r * 0.9f, emblemCenter.y - r * 0.35f)
                    val right = Offset(emblemCenter.x + r * 0.9f, emblemCenter.y - r * 0.35f)
                    val bottom = Offset(emblemCenter.x, emblemCenter.y + r)
                    val bLeft = Offset(emblemCenter.x - r * 0.9f, emblemCenter.y + r * 0.45f)
                    val bRight = Offset(emblemCenter.x + r * 0.9f, emblemCenter.y + r * 0.45f)

                    val topFace = Path().apply {
                        moveTo(top.x, top.y); lineTo(right.x, right.y); lineTo(emblemCenter.x, emblemCenter.y + r * 0.25f); lineTo(left.x, left.y); close()
                    }
                    val leftFace = Path().apply {
                        moveTo(left.x, left.y); lineTo(emblemCenter.x, emblemCenter.y + r * 0.25f); lineTo(bottom.x, bottom.y); lineTo(bLeft.x, bLeft.y); close()
                    }
                    val rightFace = Path().apply {
                        moveTo(right.x, right.y); lineTo(bRight.x, bRight.y); lineTo(bottom.x, bottom.y); lineTo(emblemCenter.x, emblemCenter.y + r * 0.25f); close()
                    }
                    drawPath(topFace, color = accent.copy(alpha = 0.42f))
                    drawPath(leftFace, color = EmeraldGreen.copy(alpha = 0.28f))
                    drawPath(rightFace, color = accent.copy(alpha = 0.16f))
                    drawPath(topFace, color = GoldAccent.copy(alpha = 0.85f), style = Stroke(width = 1.4.dp.toPx()))
                    drawPath(leftFace, color = accent, style = Stroke(width = 1.3.dp.toPx()))
                    drawPath(rightFace, color = accent.copy(alpha = 0.8f), style = Stroke(width = 1.3.dp.toPx()))
                }

                PlanVisualTier.ELITE -> {
                    // Crowned obsidian-emerald prism with radiant gold aura
                    val outerHex = hexagonPath(emblemCenter, r * 1.12f)
                    drawPath(outerHex, color = GoldAccent.copy(alpha = 0.45f), style = Stroke(width = 1.2.dp.toPx()))
                    val prism = Path().apply {
                        moveTo(emblemCenter.x, emblemCenter.y - r * 0.92f)
                        lineTo(emblemCenter.x + r * 0.82f, emblemCenter.y)
                        lineTo(emblemCenter.x, emblemCenter.y + r * 0.92f)
                        lineTo(emblemCenter.x - r * 0.82f, emblemCenter.y)
                        close()
                    }
                    drawPath(
                        prism,
                        brush = Brush.verticalGradient(
                            colors = listOf(GoldAccent.copy(alpha = 0.65f), EmeraldGreen.copy(alpha = 0.35f))
                        )
                    )
                    drawPath(prism, color = GoldAccent, style = Stroke(width = 1.8.dp.toPx()))
                    drawCircle(color = Color.White.copy(alpha = 0.9f), radius = 3.dp.toPx(), center = emblemCenter)
                    drawLine(
                        color = GoldAccent.copy(alpha = 0.6f),
                        start = Offset(emblemCenter.x - r * 0.82f, emblemCenter.y),
                        end = Offset(emblemCenter.x + r * 0.82f, emblemCenter.y),
                        strokeWidth = 1.dp.toPx()
                    )
                }
            }
        }

        // Foreground labels
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(accent.copy(alpha = 0.16f))
                            .border(1.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(50))
                            .padding(horizontal = 9.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = tier.badgeText,
                            color = accent,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.5.sp
                        )
                    }
                    if (isOfficial) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(GoldAccent.copy(alpha = 0.14f))
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = "Official",
                                color = GoldAccent,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
                Text(
                    text = tier.tagline,
                    color = SilverGray,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}

private fun hexagonPath(center: Offset, radius: Float): Path = Path().apply {
    for (i in 0 until 6) {
        val angle = (PI / 3.0) * i - (PI / 6.0)
        val px = center.x + radius * cos(angle).toFloat()
        val py = center.y + radius * sin(angle).toFloat()
        if (i == 0) moveTo(px, py) else lineTo(px, py)
    }
    close()
}
