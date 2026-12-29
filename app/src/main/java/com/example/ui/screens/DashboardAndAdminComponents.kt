package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.AdminAuthPolicy
import com.example.data.User
import com.example.ui.InvestmentViewModel
import com.example.ui.components.GoogleSignInButton
import com.example.ui.theme.BorderColor
import com.example.ui.theme.DarkGreyText
import com.example.ui.theme.DarkSlateCard
import com.example.ui.theme.DeepObsidian
import com.example.ui.theme.EmeraldGreen
import com.example.ui.theme.GoldAccent
import com.example.ui.theme.LossRed
import com.example.ui.theme.SilverGray
import kotlinx.coroutines.delay
import java.util.Locale

@Composable
fun DailyArrivalBonusCard(
    user: User?,
    viewModel: InvestmentViewModel,
    modifier: Modifier = Modifier
) {
    if (user == null) return

    val settingsUpdateTick by viewModel.settingsUpdateTick.collectAsState()
    val isClaimingBonus by viewModel.isClaimingArrivalBonus.collectAsState()
    val lastClaim = user.lastArrivalClaimTime
    val streakDay = user.arrivalStreak

    val bonusList = viewModel.getDailyDropBonusList()
    val isSystemEnabled = viewModel.isDailyDropEnabled()

    var timeRemainingText by remember(lastClaim, isSystemEnabled, settingsUpdateTick) { mutableStateOf("") }
    var buttonEnabled by remember(lastClaim, isSystemEnabled, settingsUpdateTick) { mutableStateOf(false) }
    var streakStatusLabel by remember(lastClaim, isSystemEnabled, settingsUpdateTick) { mutableStateOf("") }

    LaunchedEffect(lastClaim, isSystemEnabled, settingsUpdateTick) {
        if (!isSystemEnabled) {
            timeRemainingText = "System Offline (Maintenance)"
            buttonEnabled = false
            streakStatusLabel = "Daily Drops Disabled"
        } else {
            while (true) {
                val now = System.currentTimeMillis()
                if (lastClaim == 0L) {
                    timeRemainingText = "Ready to claim instantly!"
                    buttonEnabled = true
                    streakStatusLabel = "Streak: Day 1 (Pending Check-in)"
                } else {
                    val msDiff = now - lastClaim
                    val hoursDiff = msDiff / (1000.0 * 3600.0)

                    if (hoursDiff < 24.0) {
                        val msLeft = (24.0 * 3600.0 * 1000.0) - msDiff
                        val hrs = (msLeft / (3600.0 * 1000.0)).toInt()
                        val mins = ((msLeft % (3600.0 * 1000.0)) / (60.0 * 1000.0)).toInt()
                        val secs = (((msLeft % (1000.0 * 60.0 * 60.0)) % (60.0 * 1000.0)) / 1000.0).toInt()
                        timeRemainingText = String.format(Locale.US, "Next claim unlocks in: %02d:%02d:%02d", hrs, mins, secs)
                        buttonEnabled = false
                        streakStatusLabel = "Streak: Day $streakDay (Claimed)"
                    } else if (hoursDiff < 48.0) {
                        val nextStreak = (streakDay % 7) + 1
                        timeRemainingText = "Ready to claim Day $nextStreak!"
                        buttonEnabled = true
                        streakStatusLabel = "Streak: Day $streakDay -> Day $nextStreak"
                    } else {
                        timeRemainingText = "Window missed! Start over."
                        buttonEnabled = true
                        streakStatusLabel = "Streak expired (missed check-in)"
                    }
                }
                delay(1000)
            }
        }
    }

    val brush = Brush.linearGradient(
        colors = listOf(GoldAccent.copy(alpha = 0.4f), GoldAccent.copy(alpha = 0.1f))
    )

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("daily_arrival_bonus_card"),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
        border = BorderStroke(1.2.dp, brush)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Star,
                        contentDescription = "Daily Arrival",
                        tint = GoldAccent,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "DAILY ARRIVAL BONUS",
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = streakStatusLabel,
                            color = GoldAccent,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (buttonEnabled) EmeraldGreen.copy(alpha = 0.2f) else DarkGreyText.copy(alpha = 0.2f))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = if (buttonEnabled) "AVAIL" else "LOCKED",
                        color = if (buttonEnabled) EmeraldGreen else DarkGreyText,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                for (day in 1..7) {
                    val isCurrentOrPast = if (lastClaim == 0L) false else {
                        val hours = (System.currentTimeMillis() - lastClaim) / (1000.0 * 3600.0)
                        hours < 48.0 && day <= streakDay
                    }
                    val isNextToClaim = if (lastClaim == 0L) day == 1 else {
                        val hours = (System.currentTimeMillis() - lastClaim) / (1000.0 * 3600.0)
                        if (hours >= 48.0) day == 1
                        else if (hours >= 24.0) day == (streakDay % 7) + 1
                        else false
                    }

                    val circleBg = when {
                        isCurrentOrPast -> EmeraldGreen
                        isNextToClaim -> GoldAccent
                        else -> DeepObsidian
                    }
                    val textColor = if (isCurrentOrPast || isNextToClaim) DeepObsidian else SilverGray

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(circleBg),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "D$day",
                                color = textColor,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        val bonusVal = bonusList.getOrElse(day - 1) { 1.00 }
                        val bonusText = if (bonusVal % 1.0 == 0.0) {
                            "$${bonusVal.toInt()}"
                        } else {
                            String.format(Locale.US, "$%.2f", bonusVal)
                        }
                        Text(
                            text = bonusText,
                            color = if (isCurrentOrPast) EmeraldGreen else if (isNextToClaim) GoldAccent else DarkGreyText,
                            fontSize = 8.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = timeRemainingText,
                    color = if (buttonEnabled) GoldAccent else SilverGray,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = FontFamily.Monospace
                )

                Button(
                    onClick = { viewModel.claimArrivalBonus() },
                    enabled = buttonEnabled && !isClaimingBonus,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = GoldAccent,
                        disabledContainerColor = DeepObsidian,
                        contentColor = DeepObsidian,
                        disabledContentColor = DarkGreyText
                    ),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("claim_arrival_bonus_button")
                ) {
                    Text(
                        text = when {
                            isClaimingBonus -> "SAVING..."
                            buttonEnabled -> "CLAIM"
                            else -> "CLAIMED"
                        },
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }
        }
    }
}

@Composable
fun AdminPasscodeDialog(
    viewModel: InvestmentViewModel,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var code by remember { mutableStateOf("") }
    var showError by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf("ALERT: Invalid access code key provided. Authorization rejected.") }
    var googleAdminVerified by remember { mutableStateOf(viewModel.isVerifiedGoogleAdmin()) }
    val configuredCode = remember { viewModel.getAdminAccessCode().trim() }
    val needsInitialCodeSetup = configuredCode.isBlank()

    val currentUsername by viewModel.currentUsername.collectAsState()
    val isAuthorized = remember(currentUsername, googleAdminVerified) {
        val current = currentUsername
        if (googleAdminVerified || current == null) true
        else viewModel.isCurrentUserAuthorizedForAdminNotifications()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Lock, contentDescription = null, tint = GoldAccent)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "AUTHORIZE SYSTEM CORE",
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.5.sp
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = when {
                        needsInitialCodeSetup && googleAdminVerified ->
                            "No 6-digit Tech Code is saved on this device yet. Create a new 6-digit code below to unlock and secure the Core Node Console."
                        needsInitialCodeSetup ->
                            "No 6-digit Tech Code is configured on this device yet. Sign in with the verified admin Google account to unlock or set a new code."
                        else ->
                            "Enter your 6-digit administrative Tech Code, or verify with the admin Google account to connect into the Core Node Console."
                    },
                    color = DarkGreyText,
                    fontSize = 12.sp,
                    lineHeight = 16.sp
                )

                if (!needsInitialCodeSetup || googleAdminVerified) {
                    OutlinedTextField(
                        value = code,
                        onValueChange = {
                            if (it.length <= 6) {
                                code = it.filter { c -> c.isDigit() }
                                showError = false
                            }
                        },
                        label = {
                            Text(if (needsInitialCodeSetup) "Set New 6-Digit Tech Code" else "6-Digit Tech Code")
                        },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = GoldAccent,
                            unfocusedBorderColor = BorderColor,
                            focusedLabelColor = GoldAccent
                        ),
                        enabled = isAuthorized
                    )
                }

                if (googleAdminVerified) {
                    Button(
                        onClick = {
                            if (needsInitialCodeSetup && code.length == 6) {
                                viewModel.saveAdminAccessCode(code)
                            }
                            onConfirm(code.ifBlank { "google_verified_admin" })
                        },
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldGreen),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.VerifiedUser,
                            contentDescription = null,
                            tint = DeepObsidian,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (needsInitialCodeSetup && code.length == 6) "SAVE CODE & ENTER CONSOLE" else "ENTER AS VERIFIED ADMIN",
                            color = DeepObsidian,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                } else {
                    GoogleSignInButton(
                        text = "Verify with Admin Google",
                        enabled = true,
                        onAuthSuccess = { fbUser ->
                            val isAdminEmail = AdminAuthPolicy.isVerifiedAdminEmail(
                                fbUser.email,
                                fbUser.isEmailVerified
                            )
                            if (isAdminEmail) {
                                googleAdminVerified = true
                                showError = false
                                viewModel.refreshCloudAfterGoogleSignIn()
                            } else {
                                errorMessage = "This Google account is not authorized as an administrator."
                                showError = true
                            }
                        },
                        onAuthError = { msg ->
                            errorMessage = msg
                            showError = true
                        }
                    )
                }

                if (showError) {
                    Text(
                        text = errorMessage,
                        color = LossRed,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                if (!isAuthorized) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = LossRed.copy(alpha = 0.15f)),
                        border = BorderStroke(1.dp, LossRed)
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("SECURITY ALERT", color = LossRed, fontWeight = FontWeight.Bold, fontSize = 10.sp)
                            Text(
                                "Unauthorized Client Account. Your profile lacks administrative developer clearance to connect with Core Systems.",
                                color = Color.White,
                                fontSize = 11.sp,
                                lineHeight = 15.sp
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (!needsInitialCodeSetup) {
                Button(
                    onClick = {
                        if (configuredCode.isNotBlank() && code == configuredCode) {
                            onConfirm(code)
                        } else {
                            errorMessage = "ALERT: Invalid access code key provided. Authorization rejected."
                            showError = true
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = GoldAccent),
                    enabled = isAuthorized
                ) {
                    Text(text = "AUTHORIZE LINK", color = DeepObsidian, fontWeight = FontWeight.Bold)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = "CANCEL", color = DarkGreyText)
            }
        },
        containerColor = DarkSlateCard,
        shape = RoundedCornerShape(16.dp),
        tonalElevation = 8.dp
    )
}
