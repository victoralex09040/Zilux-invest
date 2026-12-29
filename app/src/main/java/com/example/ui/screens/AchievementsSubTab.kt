package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.InvestmentViewModel
import com.example.ui.theme.*

@Composable
fun AchievementsSubTab(
    viewModel: InvestmentViewModel
) {
    val user by viewModel.currentUser.collectAsState()
    val holdings by viewModel.userHoldings.collectAsState()
    val totalCapital by viewModel.totalHoldingsValue.collectAsState()
    val badges by viewModel.allBadges.collectAsState()
    val claimedBadges by viewModel.claimedBadges.collectAsState()

    val totalReferrals = user?.referredCount ?: 0

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(DeepObsidian)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 1. Header Hero Panel
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, GoldAccent.copy(alpha = 0.3f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    GoldAccent.copy(alpha = 0.15f),
                                    Color.Transparent
                                )
                            )
                        )
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Default.Star,
                        contentDescription = "Achievements",
                        tint = GoldAccent,
                        modifier = Modifier.size(48.dp)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "CHRONO MILESTONE REWARDS",
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.5.sp
                    )
                    Text(
                        text = "Unlock milestones through capital expansion and referral nodes to claim direct USD bonuses.",
                        color = Color.Gray,
                        fontSize = 11.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 4.dp, start = 8.dp, end = 8.dp)
                    )
                }
            }
        }

        // 2. Metrics Quick Status
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Capital Column Card
                Card(
                    modifier = Modifier.weight(1f),
                    colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, ElectricBlue.copy(alpha = 0.2f))
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "TOTAL CAPITAL LOCKED",
                            color = Color.Gray,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "$${String.format("%,.2f", totalCapital)}",
                            color = ElectricBlue,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Black
                        )
                    }
                }

                // Referral Node Card
                Card(
                    modifier = Modifier.weight(1f),
                    colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, EmeraldGreen.copy(alpha = 0.2f))
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "REFERRALS RECRUITED",
                            color = Color.Gray,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "$totalReferrals Ref(s)",
                            color = EmeraldGreen,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Black
                        )
                    }
                }
            }
        }

        // 3. Milestone Anchors List Header
        item {
            Text(
                text = "AVAILABLE MILESTONES (${badges.size})",
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp,
                modifier = Modifier.padding(top = 8.dp)
            )
        }

        // 4. Badges List
        if (badges.isEmpty()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "No milestones configured by administration.",
                            color = Color.Gray,
                            fontSize = 13.sp
                        )
                    }
                }
            }
        } else {
            items(badges) { badge ->
                val isClaimed = claimedBadges.contains(badge.id)
                val currentProgressValue = if (badge.targetVariable == "total_capital") {
                    totalCapital
                } else {
                    totalReferrals.toDouble()
                }

                val progressPercent = if (badge.targetValue > 0) {
                    (currentProgressValue / badge.targetValue).coerceIn(0.0, 1.0)
                } else {
                    1.0
                }

                val isUnlocked = currentProgressValue >= badge.targetValue

                // Safely parse color hex
                val badgeColor = try {
                    Color(android.graphics.Color.parseColor(badge.themeColorHex))
                } catch (e: Exception) {
                    GoldAccent
                }

                val badgeIcon = when (badge.iconName) {
                    "Favorite" -> Icons.Default.Favorite
                    "CheckCircle" -> Icons.Default.CheckCircle
                    "AccountBox" -> Icons.Default.AccountBox
                    "Build" -> Icons.Default.Build
                    "Info" -> Icons.Default.Info
                    else -> Icons.Default.Star
                }

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("badge_card_${badge.id}"),
                    colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(
                        1.dp,
                        if (isUnlocked && !isClaimed) badgeColor else badgeColor.copy(alpha = 0.2f)
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            // Badge visual sphere
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .background(
                                        badgeColor.copy(alpha = 0.15f),
                                        shape = RoundedCornerShape(10.dp)
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = badgeIcon,
                                    contentDescription = badge.name,
                                    tint = badgeColor,
                                    modifier = Modifier.size(24.dp)
                                )
                            }

                            // Badge info titles
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = badge.name,
                                    color = Color.White,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = if (badge.targetVariable == "total_capital") {
                                        "Target: $${String.format("%,.2f", badge.targetValue)} locked"
                                    } else {
                                        "Target: ${badge.targetValue.toInt()} referrals"
                                    },
                                    color = Color.Gray,
                                    fontSize = 11.sp
                                )
                            }

                            // Reward Tag
                            Box(
                                modifier = Modifier
                                    .background(
                                        EmeraldGreen.copy(alpha = 0.15f),
                                        shape = RoundedCornerShape(4.dp)
                                    )
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = "+$${String.format("%,.2f", badge.usdReward)} USD",
                                    color = EmeraldGreen,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        // Progress Trajectory Bar
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Progress: " + if (badge.targetVariable == "total_capital") {
                                    "$${String.format("%,.2f", currentProgressValue)} / $${String.format("%,.2f", badge.targetValue)}"
                                } else {
                                    "${currentProgressValue.toInt()} / ${badge.targetValue.toInt()} refs"
                                },
                                color = Color.Gray,
                                fontSize = 10.sp
                            )
                            Text(
                                text = "${(progressPercent * 100).toInt()}%",
                                color = if (isUnlocked) EmeraldGreen else Color.White,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        LinearProgressIndicator(
                            progress = { progressPercent.toFloat() },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp),
                            color = badgeColor,
                            trackColor = Color.White.copy(alpha = 0.08f),
                            strokeCap = androidx.compose.ui.graphics.StrokeCap.Round
                        )

                        Spacer(modifier = Modifier.height(14.dp))

                        // Claim direct payout node action button
                        if (isClaimed) {
                            Button(
                                onClick = {},
                                enabled = false,
                                modifier = Modifier.fillMaxWidth(),
                                colors = ButtonDefaults.buttonColors(
                                    disabledContainerColor = Color.White.copy(alpha = 0.05f),
                                    disabledContentColor = Color.Gray
                                ),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = "Claimed",
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "DIRECT PAYOUT CLAIMED",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 1.sp
                                )
                            }
                        } else if (isUnlocked) {
                            Button(
                                onClick = { viewModel.claimBadge(badge.id) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("claim_badge_button_${badge.id}"),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = EmeraldGreen,
                                    contentColor = Color.Black
                                ),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Star,
                                    contentDescription = "Claim Bonus",
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "CLAIM DIRECT PAYOUT bonus",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Black,
                                    letterSpacing = 1.sp
                                )
                            }
                        } else {
                            Button(
                                onClick = {},
                                enabled = false,
                                modifier = Modifier.fillMaxWidth(),
                                colors = ButtonDefaults.buttonColors(
                                    disabledContainerColor = Color.White.copy(alpha = 0.03f),
                                    disabledContentColor = Color.White.copy(alpha = 0.2f)
                                ),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Lock,
                                    contentDescription = "Locked",
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "LOCKED (COLLECT METRICS)",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 1.sp
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
