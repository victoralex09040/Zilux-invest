package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.notifications.BackgroundRunStatus
import com.example.ui.theme.BorderColor
import com.example.ui.theme.DarkSlateCard
import com.example.ui.theme.DeepObsidian
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.EmeraldGreen
import com.example.ui.theme.GoldAccent
import com.example.ui.theme.LossRed
import com.example.ui.theme.SilverGray

@Composable
fun BackgroundRunPopupDialog(
    status: BackgroundRunStatus,
    onOpenBatterySettings: () -> Unit,
    onOpenAllAppsBatteryList: () -> Unit,
    onDismiss: () -> Unit
) {
    val isActivated = status == BackgroundRunStatus.ALREADY_ACTIVATED
    val isRestricted = status == BackgroundRunStatus.BACKGROUND_RESTRICTED
    val accentColor = when (status) {
        BackgroundRunStatus.ALREADY_ACTIVATED -> EmeraldGreen
        BackgroundRunStatus.BACKGROUND_RESTRICTED -> LossRed
        BackgroundRunStatus.BATTERY_OPTIMIZED -> GoldAccent
    }
    val statusBadgeText = when (status) {
        BackgroundRunStatus.ALREADY_ACTIVATED -> "ALREADY ACTIVATED"
        BackgroundRunStatus.BACKGROUND_RESTRICTED -> "BACKGROUND RESTRICTED"
        BackgroundRunStatus.BATTERY_OPTIMIZED -> "BATTERY OPTIMIZATION ON"
    }
    val headerTitle = when (status) {
        BackgroundRunStatus.ALREADY_ACTIVATED -> "BACKGROUND RUN ACTIVE"
        BackgroundRunStatus.BACKGROUND_RESTRICTED -> "BACKGROUND RUN BLOCKED"
        BackgroundRunStatus.BATTERY_OPTIMIZED -> "ALLOW 24/7 BACKGROUND ALERTS"
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 12.dp)
                .testTag("background_run_popup_dialog"),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = DeepObsidian),
            border = BorderStroke(1.5.dp, accentColor)
        ) {
            Column(
                modifier = Modifier
                    .padding(18.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Header row matching Zelox announcement dialog
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(accentColor.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = when (status) {
                                    BackgroundRunStatus.ALREADY_ACTIVATED -> Icons.Default.CheckCircle
                                    BackgroundRunStatus.BACKGROUND_RESTRICTED -> Icons.Default.BatteryChargingFull
                                    BackgroundRunStatus.BATTERY_OPTIMIZED -> Icons.Default.NotificationsActive
                                },
                                contentDescription = headerTitle,
                                tint = accentColor,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                text = headerTitle,
                                color = accentColor,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 0.5.sp
                            )
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(accentColor.copy(alpha = 0.14f))
                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                                    .testTag("background_run_status_badge")
                            ) {
                                Text(
                                    text = statusBadgeText,
                                    color = accentColor,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        }
                    }

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("background_run_popup_close_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close Background Setup Dialog",
                            tint = Color.White.copy(alpha = 0.75f),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                if (isActivated) {
                    Text(
                        text = "Background run is already activated. Battery optimization is turned OFF (Unrestricted), so Zelox can stay active in the background and alert you immediately for deposits, withdrawals, dispute tickets, support messages, and announcements.",
                        color = SilverGray,
                        fontSize = 12.sp,
                        lineHeight = 18.sp
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(DarkSlateCard)
                            .border(1.dp, EmeraldGreen.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                            .padding(12.dp)
                    ) {
                        Text(
                            text = "Power-on auto-start is armed. You can also review or adjust background battery settings anytime in Profile Settings.",
                            color = SilverGray,
                            fontSize = 11.sp,
                            lineHeight = 16.sp
                        )
                    }

                    Button(
                        onClick = onDismiss,
                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldGreen),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("popup_background_done_btn")
                    ) {
                        Text(
                            text = "DONE — KEEP RUNNING",
                            color = DeepObsidian,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                } else {
                    Text(
                        text = if (isRestricted) {
                            "Background execution is currently RESTRICTED for Zelox. Android will block closed-app alerts for your deposits, withdrawals, dispute updates, and messages until you switch it to Unrestricted."
                        } else {
                            "Battery optimization is turned ON for Zelox. Turn it OFF so Zelox stays active whenever your phone is on and never delays closed-app alerts for deposits, withdrawals, disputes, or messages."
                        },
                        color = SilverGray,
                        fontSize = 12.sp,
                        lineHeight = 18.sp
                    )

                    // Plain-English 1-2-3 guide for the two Android settings
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(DarkSlateCard)
                            .border(1.dp, BorderColor, RoundedCornerShape(12.dp))
                            .padding(12.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "HOW TO TURN BATTERY OPTIMIZATION OFF",
                                color = Color.White,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.6.sp
                            )
                            SetupStepLine("1", "Tap \"Open Zelox Battery Settings\" below.")
                            SetupStepLine("2", "Tap Battery (or App battery usage) and choose Unrestricted (or Don't optimize).")
                            SetupStepLine("3", "If your phone lists Auto-Start or Allow background activity, switch it ON so Zelox starts automatically when you power on your phone.")
                        }
                    }

                    Button(
                        onClick = onOpenBatterySettings,
                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldGreen),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 50.dp)
                            .testTag("popup_open_battery_settings_btn")
                    ) {
                        Text(
                            text = "OPEN ZELOX BATTERY SETTINGS",
                            color = DeepObsidian,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }

                    OutlinedButton(
                        onClick = onDismiss,
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = Color(0xFF233044),
                            contentColor = Color.White
                        ),
                        border = BorderStroke(1.5.dp, Color.White.copy(alpha = 0.80f)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .testTag("popup_dismiss_later_btn")
                    ) {
                        Text(
                            text = "LATER",
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.8.sp
                        )
                    }

                    TextButton(
                        onClick = onOpenAllAppsBatteryList,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("popup_all_apps_battery_list_btn")
                    ) {
                        Text(
                            text = "All Apps Battery List",
                            color = ElectricBlue,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SetupStepLine(stepNumber: String, text: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .size(18.dp)
                .clip(CircleShape)
                .background(GoldAccent.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = stepNumber,
                color = GoldAccent,
                fontSize = 10.sp,
                fontWeight = FontWeight.ExtraBold
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = text,
            color = SilverGray,
            fontSize = 11.sp,
            lineHeight = 15.sp,
            modifier = Modifier.weight(1f)
        )
    }
}
