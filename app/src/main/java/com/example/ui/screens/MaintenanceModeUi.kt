package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.MaintenanceModeState
import com.example.data.Phase1LedgerRules
import com.example.ui.theme.BorderColor
import com.example.ui.theme.DarkGreyText
import com.example.ui.theme.DarkSlateCard
import com.example.ui.theme.DeepObsidian
import com.example.ui.theme.EmeraldGreen
import com.example.ui.theme.GoldAccent
import com.example.ui.theme.LossRed
import com.example.ui.theme.SilverGray

/**
 * Full-screen Maintenance Mode lock shown exclusively to non-admin users while
 * Maintenance Mode is enabled in cloud global_admin_settings.
 * Blocks back navigation and provides a manual Check Again refresh + Sign Out.
 */
@Composable
fun MaintenanceModeLockOverlay(
    state: MaintenanceModeState,
    onCheckAgain: (onFinished: (stillEnabled: Boolean) -> Unit) -> Unit,
    onSignOut: () -> Unit,
    showSignOut: Boolean
) {
    BackHandler(enabled = true) {
        // Intentionally swallow back presses while maintenance lock is active
    }

    var isChecking by remember { mutableStateOf(false) }
    var statusFeedback by remember { mutableStateOf<String?>(null) }

    val pulseTransition = rememberInfiniteTransition(label = "maintenance_pulse")
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "maintenance_dot_alpha"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF040908),
                        DeepObsidian,
                        Color(0xFF06130E)
                    )
                )
            )
            .statusBarsPadding()
            .navigationBarsPadding()
            .testTag("maintenance_mode_overlay"),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // Pulsing live status pill
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = EmeraldGreen.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, EmeraldGreen.copy(alpha = 0.45f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .alpha(pulseAlpha)
                            .clip(CircleShape)
                            .background(EmeraldGreen)
                    )
                    Text(
                        text = "SYSTEM UPGRADE IN PROGRESS",
                        color = EmeraldGreen,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.8.sp
                    )
                }
            }

            // Custom generated emerald hero artwork
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 320.dp)
                    .aspectRatio(4f / 3f)
                    .clip(RoundedCornerShape(24.dp))
                    .border(1.dp, EmeraldGreen.copy(alpha = 0.35f), RoundedCornerShape(24.dp))
                    .background(Color(0xFF060E0C))
            ) {
                if (LocalInspectionMode.current) {
                    Image(
                        painter = painterResource(id = R.drawable.img_maintenance_mode),
                        contentDescription = "Zelox scheduled maintenance shield illustration",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    AsyncImage(
                        model = R.drawable.img_maintenance_mode,
                        contentDescription = "Zelox scheduled maintenance shield illustration",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "We'll Be Right Back",
                    color = Color.White,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = state.normalizedMessage(),
                    color = SilverGray,
                    fontSize = 14.sp,
                    lineHeight = 21.sp,
                    textAlign = TextAlign.Center
                )
            }

            val etaText = state.normalizedEta()
            if (etaText.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = DarkSlateCard,
                    border = BorderStroke(1.dp, GoldAccent.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Schedule,
                            contentDescription = "Estimated return time",
                            tint = GoldAccent,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "ESTIMATED RETURN",
                                color = GoldAccent,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 0.8.sp
                            )
                            Text(
                                text = etaText,
                                color = Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                }
            }

            // Reassurance badge
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = EmeraldGreen.copy(alpha = 0.08f),
                border = BorderStroke(1.dp, EmeraldGreen.copy(alpha = 0.25f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Shield,
                        contentDescription = "Funds safe",
                        tint = EmeraldGreen,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Your wallet balance, active plans, and referral records are protected during this update.",
                        color = SilverGray,
                        fontSize = 12.sp,
                        lineHeight = 17.sp
                    )
                }
            }

            statusFeedback?.let { msg ->
                Text(
                    text = msg,
                    color = GoldAccent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center
                )
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = {
                        if (!isChecking) {
                            isChecking = true
                            statusFeedback = null
                            onCheckAgain { stillEnabled ->
                                isChecking = false
                                if (stillEnabled) {
                                    statusFeedback = "Maintenance is still underway. Thank you for your patience."
                                }
                            }
                        }
                    },
                    enabled = !isChecking,
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldGreen),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .testTag("maintenance_check_again_btn")
                ) {
                    if (isChecking) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            color = DeepObsidian,
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Checking Status...",
                            color = DeepObsidian,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Check again",
                            tint = DeepObsidian,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Check Again",
                            color = DeepObsidian,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }

                if (showSignOut) {
                    OutlinedButton(
                        onClick = onSignOut,
                        border = BorderStroke(1.dp, BorderColor),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("maintenance_sign_out_btn")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Logout,
                            contentDescription = "Sign out",
                            tint = SilverGray,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Sign Out",
                            color = SilverGray,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

/**
 * Compact reminder banner shown inside the Admin Panel when Maintenance Mode is active,
 * reminding administrators that regular users are currently blocked.
 */
@Composable
fun AdminMaintenanceActiveBanner(
    eta: String,
    onManageClick: () -> Unit
) {
    Surface(
        onClick = onManageClick,
        shape = RoundedCornerShape(12.dp),
        color = GoldAccent.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, GoldAccent.copy(alpha = 0.65f)),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .testTag("admin_maintenance_active_banner")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Default.Warning,
                    contentDescription = "Maintenance mode active",
                    tint = GoldAccent,
                    modifier = Modifier.size(18.dp)
                )
                Column {
                    Text(
                        text = "MAINTENANCE MODE ACTIVE",
                        color = GoldAccent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.5.sp
                    )
                    Text(
                        text = if (eta.isNotBlank()) "Regular users locked • ETA: $eta" else "Regular users are currently locked out",
                        color = SilverGray,
                        fontSize = 11.sp
                    )
                }
            }
            Text(
                text = "MANAGE",
                color = GoldAccent,
                fontSize = 11.sp,
                fontWeight = FontWeight.ExtraBold
            )
        }
    }
}

/**
 * Admin Panel → Settings control card to toggle app-wide Maintenance Mode,
 * customize the user-facing message, and optionally set an ETA.
 */
@Composable
fun AdminMaintenanceControlCard(
    currentState: MaintenanceModeState,
    onSave: (enabled: Boolean, message: String, eta: String) -> Unit
) {
    var enabled by remember(currentState.enabled) { mutableStateOf(currentState.enabled) }
    var message by remember(currentState.message) { mutableStateOf(currentState.message) }
    var eta by remember(currentState.eta) { mutableStateOf(currentState.eta) }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("admin_maintenance_control_card"),
        colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
        border = BorderStroke(
            1.5.dp,
            if (enabled) GoldAccent.copy(alpha = 0.7f) else BorderColor
        ),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(if (enabled) GoldAccent.copy(alpha = 0.16f) else EmeraldGreen.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Build,
                            contentDescription = "Maintenance mode",
                            tint = if (enabled) GoldAccent else EmeraldGreen,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "App-Wide Maintenance Mode",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        )
                        Text(
                            text = if (enabled) "USERS LOCKED • ADMINS ALLOWED" else "ALL USERS CAN ACCESS",
                            color = if (enabled) GoldAccent else DarkGreyText,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                Switch(
                    checked = enabled,
                    onCheckedChange = { newValue ->
                        enabled = newValue
                        onSave(newValue, message, eta)
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = DeepObsidian,
                        checkedTrackColor = GoldAccent,
                        uncheckedThumbColor = SilverGray,
                        uncheckedTrackColor = DeepObsidian
                    ),
                    modifier = Modifier.testTag("admin_maintenance_switch")
                )
            }

            Text(
                text = "When switched ON, regular users see a full-screen maintenance lock with your custom message and ETA. Admin accounts can still sign in and manage the app normally.",
                color = SilverGray,
                fontSize = 11.sp,
                lineHeight = 16.sp
            )

            OutlinedTextField(
                value = message,
                onValueChange = { message = it },
                label = { Text("Maintenance Message", fontSize = 11.sp) },
                placeholder = { Text(Phase1LedgerRules.DEFAULT_MAINTENANCE_MESSAGE, fontSize = 11.sp) },
                minLines = 3,
                maxLines = 5,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedBorderColor = if (enabled) GoldAccent else EmeraldGreen,
                    unfocusedBorderColor = BorderColor,
                    focusedLabelColor = if (enabled) GoldAccent else EmeraldGreen,
                    unfocusedLabelColor = SilverGray
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("admin_maintenance_message_input")
            )

            OutlinedTextField(
                value = eta,
                onValueChange = { eta = it },
                label = { Text("Estimated Return Time / ETA (optional)", fontSize = 11.sp) },
                placeholder = { Text("e.g. Back by 4:30 PM WAT", fontSize = 11.sp) },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedBorderColor = if (enabled) GoldAccent else EmeraldGreen,
                    unfocusedBorderColor = BorderColor,
                    focusedLabelColor = if (enabled) GoldAccent else EmeraldGreen,
                    unfocusedLabelColor = SilverGray
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("admin_maintenance_eta_input")
            )

            Button(
                onClick = { onSave(enabled, message, eta) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (enabled) GoldAccent else EmeraldGreen
                ),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("admin_maintenance_save_btn")
            ) {
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = "Save maintenance settings",
                    tint = DeepObsidian,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (enabled) "UPDATE & KEEP MAINTENANCE ON" else "SAVE MAINTENANCE SETTINGS",
                    color = DeepObsidian,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }
        }
    }
}
