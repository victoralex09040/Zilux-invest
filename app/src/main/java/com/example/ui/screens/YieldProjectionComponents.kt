package com.example.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

// High-fidelity Colors from the theme or customized neon accents
private val EmeraldNeon = Color(0xFF00FF87)
private val ElectricCyan = Color(0xFF00E5FF)
private val DeepSlateBg = Color(0xFF0F131D)
private val SubtleGridColor = Color(0xFF1E2638)
private val BorderColor = Color(0xFF232B39)
private val DarkSlateCard = Color(0xFF171C26)
private val GoldAccent = Color(0xFFFFD700)
private val SilverGray = Color(0xFFB0BEC5)

@Composable
fun YieldProjectionGraph(
    durationDays: Int,
    dailyPercentage: Double,
    principal: Double,
    isCompounding: Boolean,
    modifier: Modifier = Modifier
) {
    val animationProgress by animateFloatAsState(
        targetValue = 1f,
        animationSpec = tween(durationMillis = 1000),
        label = "graph_animation"
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(DeepSlateBg, RoundedCornerShape(16.dp))
            .border(1.dp, BorderColor, RoundedCornerShape(16.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Legend & Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(modifier = Modifier.size(8.dp).background(EmeraldNeon, RoundedCornerShape(2.dp)))
                    Text("Standard ROI", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(modifier = Modifier.size(8.dp).background(ElectricCyan, RoundedCornerShape(2.dp)))
                    Text("Compounded", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }
            Text(
                text = "YIELD TRAJECTORY",
                color = GoldAccent,
                fontSize = 9.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 1.sp
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(180.dp)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val width = size.width
                val height = size.height
                val paddingBottom = 20.dp.toPx()
                val paddingLeft = 10.dp.toPx()
                val graphWidth = width - paddingLeft
                val graphHeight = height - paddingBottom

                // 1. Draw Grid Lines & Borders
                val gridLinesCount = 4
                for (i in 0..gridLinesCount) {
                    val y = i * (graphHeight / gridLinesCount)
                    drawLine(
                        color = SubtleGridColor,
                        start = Offset(paddingLeft, y),
                        end = Offset(width, y),
                        strokeWidth = 1f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f), 0f)
                    )
                }

                // 2. Generate points for standard and compounded projections
                val days = durationDays.coerceAtLeast(1)
                val standardPoints = ArrayList<Offset>()
                val compoundPoints = ArrayList<Offset>()

                // Calculate maximum projected yield value to scale the Y-axis
                val standardMax = principal * (dailyPercentage / 100.0) * days
                val compoundMax = principal * (Math.pow(1.0 + (dailyPercentage / 100.0), days.toDouble()) - 1.0)
                val maxYVal = if (isCompounding) compoundMax else standardMax
                val scaleMaxY = if (maxYVal <= 0.0) 100.0 else maxYVal * 1.1

                for (day in 0..days) {
                    val x = paddingLeft + (day.toFloat() / days.toFloat()) * graphWidth * animationProgress
                    
                    // Standard (Linear) profit
                    val standardYield = principal * (dailyPercentage / 100.0) * day
                    val yStandard = graphHeight - (standardYield / scaleMaxY).toFloat() * graphHeight
                    standardPoints.add(Offset(x, yStandard.coerceAtMost(graphHeight).coerceAtLeast(0f)))

                    // Compounded (Exponential) profit
                    val compoundYield = principal * (Math.pow(1.0 + (dailyPercentage / 100.0), day.toDouble()) - 1.0)
                    val yCompound = graphHeight - (compoundYield / scaleMaxY).toFloat() * graphHeight
                    compoundPoints.add(Offset(x, yCompound.coerceAtMost(graphHeight).coerceAtLeast(0f)))
                }

                // Draw Standard path (Staircase / Linear)
                if (standardPoints.isNotEmpty()) {
                    val standardPath = Path().apply {
                        moveTo(standardPoints[0].x, standardPoints[0].y)
                        for (i in 1 until standardPoints.size) {
                            // Draw staircase connection
                            lineTo(standardPoints[i].x, standardPoints[i - 1].y)
                            lineTo(standardPoints[i].x, standardPoints[i].y)
                        }
                    }
                    drawPath(
                        path = standardPath,
                        color = EmeraldNeon.copy(alpha = if (isCompounding) 0.4f else 1.0f),
                        style = Stroke(width = 3f)
                    )
                }

                // Draw Compounded path
                if (compoundPoints.isNotEmpty()) {
                    val compoundPath = Path().apply {
                        moveTo(compoundPoints[0].x, compoundPoints[0].y)
                        for (i in 1 until compoundPoints.size) {
                            // Smooth trajectory
                            lineTo(compoundPoints[i].x, compoundPoints[i].y)
                        }
                    }

                    // Fill under compounded curve if enabled
                    if (isCompounding) {
                        val fillPath = Path().apply {
                            moveTo(compoundPoints[0].x, graphHeight)
                            for (p in compoundPoints) {
                                lineTo(p.x, p.y)
                            }
                            lineTo(compoundPoints.last().x, graphHeight)
                            close()
                        }
                        drawPath(
                            path = fillPath,
                            brush = Brush.verticalGradient(
                                colors = listOf(ElectricCyan.copy(alpha = 0.25f), Color.Transparent)
                            )
                        )
                    }

                    drawPath(
                        path = compoundPath,
                        color = ElectricCyan,
                        style = Stroke(
                            width = 4f,
                            pathEffect = if (isCompounding) null else PathEffect.dashPathEffect(floatArrayOf(5f, 5f), 0f)
                        )
                    )
                }

                // Draw Timeline labels at bottom
                drawLine(
                    color = BorderColor,
                    start = Offset(paddingLeft, graphHeight),
                    end = Offset(width, graphHeight),
                    strokeWidth = 2f
                )
            }
        }
        
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("Day 0", color = Color.Gray, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
            Text("Day ${durationDays / 2}", color = Color.Gray, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
            Text("Day $durationDays (Maturity)", color = Color.Gray, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
        }
    }
}

@Composable
fun DigitalLedgerSlip(
    planName: String,
    principal: Double,
    dailyPercentage: Double,
    durationDays: Int,
    dailyYield: Double,
    totalProfit: Double,
    nairaRate: Double,
    isCompounding: Boolean,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = DeepSlateBg),
        border = borderStrokeTick(),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Receipt Header Style
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "QUANT LEDGER RECEIPT",
                    color = GoldAccent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold,
                    fontFamily = FontFamily.Monospace,
                    letterSpacing = 1.sp
                )
                Box(
                    modifier = Modifier
                        .background(EmeraldNeon.copy(alpha = 0.15f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "VERIFIED SECURE",
                        color = EmeraldNeon,
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }

            DashedDivider(color = BorderColor)

            // Ledger breakdown items
            LedgerRow(label = "Ledger Name ID", value = planName.uppercase())
            LedgerRow(label = "Contract principal", value = "$${String.format(Locale.getDefault(), "%,.2f", principal)}")
            LedgerRow(label = "NGN principal conversion", value = "₦${String.format(Locale.getDefault(), "%,.2f", principal * nairaRate)} NGN")
            LedgerRow(label = "Standard daily yield rate", value = "${dailyPercentage}% / Day")
            LedgerRow(label = "Settlement conversion rate", value = "₦${String.format(Locale.getDefault(), "%,.2f", nairaRate)} / $")
            LedgerRow(label = "Daily payout drop value", value = "$${String.format(Locale.getDefault(), "%,.2f", dailyYield)}")
            LedgerRow(label = "Contract lock cycle duration", value = "$durationDays Days")

            DashedDivider(color = BorderColor)

            LedgerRow(
                label = if (isCompounding) "EST. COMPOUNDING PROFIT" else "EST. STANDARD PROFIT",
                value = "$${String.format(Locale.getDefault(), "%,.2f", totalProfit)}",
                valueColor = if (isCompounding) ElectricCyan else EmeraldNeon,
                isBold = true
            )
            LedgerRow(
                label = "EST. NGN PROFIT RETURN",
                value = "₦${String.format(Locale.getDefault(), "%,.2f", totalProfit * nairaRate)} NGN",
                valueColor = GoldAccent,
                isBold = true
            )

            Spacer(modifier = Modifier.height(4.dp))

            // Quant stamp or terminal notice
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(DarkSlateCard, RoundedCornerShape(8.dp))
                    .border(1.dp, BorderColor, RoundedCornerShape(8.dp))
                    .padding(10.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "REINVESTMENT COEFFICIENT ACTIVATED",
                        color = if (isCompounding) ElectricCyan else Color.Gray,
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                    Text(
                        text = "All daily yields drop automatically every 24 hours to your ledger account. Compounding can be turned on during active lifecycle.",
                        color = SilverGray,
                        fontSize = 8.sp,
                        lineHeight = 12.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }
    }
}

@Composable
fun LedgerRow(
    label: String,
    value: String,
    valueColor: Color = Color.White,
    isBold: Boolean = false
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label.uppercase(),
            color = SilverGray,
            fontSize = 9.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Normal
        )
        Text(
            text = value,
            color = valueColor,
            fontSize = if (isBold) 11.sp else 10.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = if (isBold) FontWeight.Bold else FontWeight.SemiBold
        )
    }
}

@Composable
fun DashedDivider(
    color: Color,
    modifier: Modifier = Modifier
) {
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(1.dp)
    ) {
        drawLine(
            color = color,
            start = Offset(0f, 0f),
            end = Offset(size.width, 0f),
            strokeWidth = 2f,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f), 0f)
        )
    }
}

private fun borderStrokeTick() = androidx.compose.foundation.BorderStroke(
    width = 1.dp,
    brush = Brush.verticalGradient(
        colors = listOf(BorderColor, BorderColor.copy(alpha = 0.5f))
    )
)
