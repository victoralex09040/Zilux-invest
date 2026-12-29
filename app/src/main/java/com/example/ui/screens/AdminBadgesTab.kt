package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.InvestmentViewModel
import com.example.ui.theme.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminBadgesTab(
    viewModel: InvestmentViewModel
) {
    val badges by viewModel.allBadges.collectAsState()

    // Form states
    var badgeName by remember { mutableStateOf("") }
    var targetVariable by remember { mutableStateOf("total_capital") } // "total_capital" or "referrals"
    var targetValueStr by remember { mutableStateOf("") }
    var usdRewardStr by remember { mutableStateOf("") }
    var themeColorHex by remember { mutableStateOf("#FFD700") }
    var iconName by remember { mutableStateOf("Star") }

    val variables = listOf("total_capital" to "Total Capital Locked ($)", "referrals" to "Referred Affiliates (Count)")
    val icons = listOf("Star", "Favorite", "CheckCircle", "AccountBox", "Build", "Info")
    val defaultColors = listOf("#CD7F32" to "Bronze", "#C0C0C0" to "Silver", "#FFD700" to "Gold", "#E5E4E2" to "Platinum", "#E6E6FA" to "Lavender", "#FF4500" to "Neon Red", "#9400D3" to "Purple Apex")

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(DeepObsidian),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        // Lock Status Card
        item {
            var achievementsLocked by remember { mutableStateOf(viewModel.isAchievementsLocked()) }
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
                border = BorderStroke(1.2.dp, if (!achievementsLocked) EmeraldGreen.copy(alpha = 0.5f) else GoldAccent.copy(alpha = 0.5f)),
                shape = RoundedCornerShape(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(imageVector = if (achievementsLocked) Icons.Default.Lock else Icons.Default.LockOpen, contentDescription = null, tint = if (achievementsLocked) GoldAccent else EmeraldGreen, modifier = Modifier.size(24.dp))
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text("Achievements Lock Gate", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            Text(if (achievementsLocked) "UNDER DEVELOPMENT (LOCKED FOR USERS)" else "UNLOCKED & AVAILABLE", color = if (achievementsLocked) GoldAccent else EmeraldGreen, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    Switch(
                        checked = !achievementsLocked,
                        onCheckedChange = { isUnlocked ->
                            achievementsLocked = !isUnlocked
                            viewModel.setAchievementsLocked(!isUnlocked)
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = EmeraldGreen,
                            checkedTrackColor = EmeraldGreen.copy(alpha = 0.35f)
                        )
                    )
                }
            }
        }

        // Form Header & Entry
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, GoldAccent.copy(alpha = 0.2f))
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "CREATE CUSTOM MILESTONE BADGE",
                        color = GoldAccent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.sp
                    )

                    // Badge Name Input
                    OutlinedTextField(
                        value = badgeName,
                        onValueChange = { badgeName = it },
                        label = { Text("Badge/Milestone Name") },
                        modifier = Modifier.fillMaxWidth().testTag("admin_badge_name_input"),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = GoldAccent,
                            unfocusedBorderColor = Color.Gray,
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White
                        ),
                        singleLine = true
                    )

                    // Target Variable Selection
                    Column {
                        Text(
                            text = "Target Metric Variable:",
                            color = Color.Gray,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            variables.forEach { (variableKey, label) ->
                                val selected = targetVariable == variableKey
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clickable { targetVariable = variableKey }
                                        .background(
                                            if (selected) GoldAccent.copy(alpha = 0.2f) else Color.Transparent,
                                            shape = RoundedCornerShape(8.dp)
                                        )
                                        .border(
                                            1.dp,
                                            if (selected) GoldAccent else Color.Gray.copy(alpha = 0.3f),
                                            shape = RoundedCornerShape(8.dp)
                                        )
                                        .padding(8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = label,
                                        color = if (selected) GoldAccent else Color.White,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        // Target Value Input
                        OutlinedTextField(
                            value = targetValueStr,
                            onValueChange = { targetValueStr = it },
                            label = { Text("Target Threshold") },
                            modifier = Modifier.weight(1f).testTag("admin_badge_target_input"),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = GoldAccent,
                                unfocusedBorderColor = Color.Gray,
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White
                            ),
                            singleLine = true
                        )

                        // USD Reward Input
                        OutlinedTextField(
                            value = usdRewardStr,
                            onValueChange = { usdRewardStr = it },
                            label = { Text("USD Bonus ($)") },
                            modifier = Modifier.weight(1f).testTag("admin_badge_reward_input"),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = GoldAccent,
                                unfocusedBorderColor = Color.Gray,
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White
                            ),
                            singleLine = true
                        )
                    }

                    // Choose Theme/Design Colors
                    Column {
                        Text(
                            text = "Design Visual Color Theme:",
                            color = Color.Gray,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            defaultColors.forEach { (colorHex, colorLabel) ->
                                val selected = themeColorHex.lowercase() == colorHex.lowercase()
                                val colorParsed = try { Color(android.graphics.Color.parseColor(colorHex)) } catch (e: Exception) { GoldAccent }
                                Box(
                                    modifier = Modifier
                                        .size(24.dp)
                                        .background(colorParsed, shape = RoundedCornerShape(4.dp))
                                        .clickable { themeColorHex = colorHex }
                                        .border(
                                            2.dp,
                                            if (selected) Color.White else Color.Transparent,
                                            shape = RoundedCornerShape(4.dp)
                                        )
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        OutlinedTextField(
                            value = themeColorHex,
                            onValueChange = { themeColorHex = it },
                            label = { Text("Theme Hex String") },
                            modifier = Modifier.fillMaxWidth(),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = GoldAccent,
                                unfocusedBorderColor = Color.Gray,
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White
                            ),
                            singleLine = true
                        )
                    }

                    // Choose Icon Name
                    Column {
                        Text(
                            text = "Visual Emblem Icon:",
                            color = Color.Gray,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            icons.forEach { iconKey ->
                                val selected = iconName == iconKey
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clickable { iconName = iconKey }
                                        .background(
                                            if (selected) GoldAccent.copy(alpha = 0.2f) else Color.Transparent,
                                            shape = RoundedCornerShape(6.dp)
                                        )
                                        .border(
                                            1.dp,
                                            if (selected) GoldAccent else Color.Gray.copy(alpha = 0.3f),
                                            shape = RoundedCornerShape(6.dp)
                                        )
                                        .padding(vertical = 6.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = iconKey,
                                        color = if (selected) GoldAccent else Color.White,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }

                    // Create Action Button
                    Button(
                        onClick = {
                            val targetVal = targetValueStr.toDoubleOrNull() ?: 0.0
                            val rewardVal = usdRewardStr.toDoubleOrNull() ?: 0.0
                            if (badgeName.isNotBlank() && targetVal > 0 && rewardVal > 0) {
                                viewModel.adminCreateBadge(
                                    name = badgeName,
                                    variable = targetVariable,
                                    target = targetVal,
                                    reward = rewardVal,
                                    color = themeColorHex,
                                    icon = iconName
                                )
                                // Clear form
                                badgeName = ""
                                targetValueStr = ""
                                usdRewardStr = ""
                            }
                        },
                        modifier = Modifier.fillMaxWidth().testTag("admin_create_badge_button"),
                        colors = ButtonDefaults.buttonColors(containerColor = GoldAccent, contentColor = Color.Black),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text("CREATE MILESTONE BADGE NODE", fontWeight = FontWeight.Black, fontSize = 11.sp)
                    }
                }
            }
        }

        // List Header
        item {
            Text(
                text = "ACTIVE MILESTONE MATRIX (${badges.size})",
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 1.sp
            )
        }

        // Badges Matrix List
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
                            text = "No milestones configured yet.",
                            color = Color.Gray,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        } else {
            items(badges) { badge ->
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
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.2f))
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // Badge visual bubble
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .background(badgeColor.copy(alpha = 0.12f), shape = RoundedCornerShape(8.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = badgeIcon,
                                contentDescription = badge.name,
                                tint = badgeColor,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        // Badge details
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = badge.name,
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (badge.targetVariable == "total_capital") {
                                    "Target: $${String.format("%,.2f", badge.targetValue)} locked"
                                } else {
                                    "Target: ${badge.targetValue.toInt()} referrals"
                                },
                                color = Color.Gray,
                                fontSize = 10.sp
                            )
                            Text(
                                text = "Reward: $${String.format("%,.2f", badge.usdReward)} USD • Color: ${badge.themeColorHex}",
                                color = EmeraldGreen,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        // Delete button
                        IconButton(
                            onClick = { viewModel.adminDeleteBadge(badge.id) },
                            modifier = Modifier.testTag("admin_delete_badge_${badge.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = "Delete Milestone",
                                tint = Color.Red
                            )
                        }
                    }
                }
            }
        }
    }
}
