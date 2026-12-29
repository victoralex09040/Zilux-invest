package com.example.ui.screens

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.User
import com.example.ui.InvestmentViewModel
import com.example.ui.theme.*

@Composable
fun AccountDecommissionSubTab(
    user: User?,
    viewModel: InvestmentViewModel,
    onNavigateToAccessKeys: () -> Unit
) {
    val context = LocalContext.current

    // Dialog state management
    var showStep1IntentDialog by remember { mutableStateOf(false) }
    var showStep2PinDialog by remember { mutableStateOf(false) }
    var showStep2MissingPinDialog by remember { mutableStateOf(false) }
    var showStep3FinalWarningDialog by remember { mutableStateOf(false) }

    var enteredPin by remember { mutableStateOf("") }
    var pinError by remember { mutableStateOf<String?>(null) }
    var isDecommissioning by remember { mutableStateOf(false) }
    var generalError by remember { mutableStateOf<String?>(null) }

    val hasPinConfigured = !user?.withdrawalPin.isNullOrBlank()

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("account_decommission_subtab_card"),
        colors = CardDefaults.cardColors(containerColor = LossRed.copy(alpha = 0.05f)),
        border = BorderStroke(1.dp, LossRed.copy(alpha = 0.35f)),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Header with Security Icon
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(LossRed.copy(alpha = 0.15f))
                        .border(1.dp, LossRed.copy(alpha = 0.4f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Warning,
                        contentDescription = "Warning",
                        tint = LossRed,
                        modifier = Modifier.size(20.dp)
                    )
                }

                Column {
                    Text(
                        text = "DELETE ACCOUNT",
                        color = LossRed,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp,
                        fontFamily = FontFamily.Monospace
                    )
                    Text(
                        text = "Permanently close and remove your account",
                        color = SilverGray,
                        fontSize = 11.sp
                    )
                }
            }

            HorizontalDivider(color = LossRed.copy(alpha = 0.2f), thickness = 1.dp)

            // Warning Explanation Card
            Card(
                colors = CardDefaults.cardColors(containerColor = DeepObsidian.copy(alpha = 0.6f)),
                border = BorderStroke(1.dp, BorderColor),
                shape = RoundedCornerShape(12.dp)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Info,
                            contentDescription = null,
                            tint = GoldAccent,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Please read carefully before continuing:",
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    Column(
                        modifier = Modifier.padding(start = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "• All active investment plans will be stopped and closed.",
                            color = SilverGray,
                            fontSize = 11.sp
                        )
                        Text(
                            text = "• Any remaining balance and spin tickets cannot be recovered.",
                            color = SilverGray,
                            fontSize = 11.sp
                        )
                        Text(
                            text = "• A safety record of your account is kept for security checks.",
                            color = SilverGray,
                            fontSize = 11.sp
                        )
                        Text(
                            text = "• This username and email cannot be used to sign up again.",
                            color = LossRed.copy(alpha = 0.9f),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            // Node Status Summary
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(DeepObsidian.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
                    .padding(12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "ACCOUNT USERNAME",
                        color = DarkGreyText,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                    Text(
                        text = "@${user?.username ?: "unknown"}",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = "WITHDRAWAL PIN STATUS",
                        color = DarkGreyText,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                    Text(
                        text = if (hasPinConfigured) "Configured & Active" else "Not Configured",
                        color = if (hasPinConfigured) EmeraldGreen else GoldAccent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            if (generalError != null) {
                Text(
                    text = generalError ?: "",
                    color = LossRed,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            // Primary Action Button
            Button(
                onClick = {
                    generalError = null
                    showStep1IntentDialog = true
                },
                colors = ButtonDefaults.buttonColors(containerColor = LossRed),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("initiate_decommission_button")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.DeleteForever,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "DELETE ACCOUNT PERMANENTLY",
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp
                    )
                }
            }
        }
    }

    // ==========================================
    // STEP 1: INITIAL INTENT CONFIRMATION DIALOG
    // ==========================================
    if (showStep1IntentDialog) {
        AlertDialog(
            onDismissRequest = { showStep1IntentDialog = false },
            containerColor = DeepObsidian,
            icon = {
                Icon(
                    imageVector = Icons.Default.Warning,
                    contentDescription = null,
                    tint = LossRed,
                    modifier = Modifier.size(32.dp)
                )
            },
            title = {
                Text(
                    text = "Are you sure you want to do this?",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    textAlign = TextAlign.Center
                )
            },
            text = {
                Text(
                    text = "You are about to permanently delete your Zelox account (@${user?.username}). All active plans, balance, and account access will be permanently closed.",
                    color = SilverGray,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    textAlign = TextAlign.Center
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showStep1IntentDialog = false
                        if (!hasPinConfigured) {
                            showStep2MissingPinDialog = true
                        } else {
                            enteredPin = ""
                            pinError = null
                            showStep2PinDialog = true
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = LossRed),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.testTag("step1_confirm_button")
                ) {
                    Text("Yes, Continue", fontWeight = FontWeight.Bold, color = Color.White)
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { showStep1IntentDialog = false },
                    border = BorderStroke(1.dp, BorderColor),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text("Cancel", color = SilverGray)
                }
            }
        )
    }

    // ========================================================
    // STEP 2A: PIN NOT CONFIGURED DIALOG (REQUIRES REDIRECT)
    // ========================================================
    if (showStep2MissingPinDialog) {
        AlertDialog(
            onDismissRequest = { showStep2MissingPinDialog = false },
            containerColor = DeepObsidian,
            icon = {
                Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = null,
                    tint = GoldAccent,
                    modifier = Modifier.size(32.dp)
                )
            },
            title = {
                Text(
                    text = "Withdrawal Security PIN Required",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    textAlign = TextAlign.Center
                )
            },
            text = {
                Text(
                    text = "For your safety, you must set a 4 to 6-digit withdrawal PIN before deleting your account. Go to the Security tab to create your PIN first.",
                    color = SilverGray,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    textAlign = TextAlign.Center
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showStep2MissingPinDialog = false
                        onNavigateToAccessKeys()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = GoldAccent),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.testTag("configure_pin_now_button")
                ) {
                    Text("Set PIN in Security", fontWeight = FontWeight.Bold, color = DeepObsidian)
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { showStep2MissingPinDialog = false },
                    border = BorderStroke(1.dp, BorderColor),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text("Cancel", color = SilverGray)
                }
            }
        )
    }

    // ==========================================
    // STEP 2B: PIN VERIFICATION CHALLENGE DIALOG
    // ==========================================
    if (showStep2PinDialog) {
        AlertDialog(
            onDismissRequest = { showStep2PinDialog = false },
            containerColor = DeepObsidian,
            icon = {
                Icon(
                    imageVector = Icons.Default.VpnKey,
                    contentDescription = null,
                    tint = LossRed,
                    modifier = Modifier.size(32.dp)
                )
            },
            title = {
                Text(
                    text = "Confirm with Withdrawal PIN",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    textAlign = TextAlign.Center
                )
            },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "Enter your 4 to 6-digit withdrawal PIN to confirm it is you:",
                        color = SilverGray,
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center
                    )

                    OutlinedTextField(
                        value = enteredPin,
                        onValueChange = {
                            if (it.length <= 6 && it.all { ch -> ch.isDigit() }) {
                                enteredPin = it
                                pinError = null
                            }
                        },
                        label = { Text("Withdrawal PIN", fontSize = 11.sp) },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        isError = pinError != null,
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = LossRed,
                            unfocusedBorderColor = BorderColor,
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedContainerColor = DarkSlateCard,
                            unfocusedContainerColor = DarkSlateCard
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("decommission_pin_input")
                    )

                    if (pinError != null) {
                        Text(
                            text = pinError ?: "",
                            color = LossRed,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val trimmed = enteredPin.trim()
                        if (trimmed.length < 4) {
                            pinError = "PIN must be between 4 and 6 digits."
                            return@Button
                        }
                        if (trimmed != (user?.withdrawalPin ?: "").trim()) {
                            pinError = "Incorrect withdrawal PIN. Verification failed."
                            return@Button
                        }
                        showStep2PinDialog = false
                        showStep3FinalWarningDialog = true
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = LossRed),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.testTag("verify_pin_continue_button")
                ) {
                    Text("Verify PIN & Continue", fontWeight = FontWeight.Bold, color = Color.White)
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { showStep2PinDialog = false },
                    border = BorderStroke(1.dp, BorderColor),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text("Cancel", color = SilverGray)
                }
            }
        )
    }

    // ==========================================
    // STEP 3: FINAL IRREVERSIBLE CONFIRMATION
    // ==========================================
    if (showStep3FinalWarningDialog) {
        AlertDialog(
            onDismissRequest = {
                if (!isDecommissioning) showStep3FinalWarningDialog = false
            },
            containerColor = DeepObsidian,
            icon = {
                Icon(
                    imageVector = Icons.Default.DeleteForever,
                    contentDescription = null,
                    tint = LossRed,
                    modifier = Modifier.size(36.dp)
                )
            },
            title = {
                Text(
                    text = "Final Irreversible Warning",
                    color = LossRed,
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp,
                    textAlign = TextAlign.Center
                )
            },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "This account cannot be recovered anymore. Are you sure you want to proceed?",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = "Your account will be permanently closed. A safety record will be kept for security, and your username and email cannot be used again.",
                        color = SilverGray,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        textAlign = TextAlign.Center
                    )
                    if (isDecommissioning) {
                        Spacer(modifier = Modifier.height(8.dp))
                        CircularProgressIndicator(
                            color = LossRed,
                            modifier = Modifier.size(24.dp),
                            strokeWidth = 2.dp
                        )
                        Text(
                            text = "Deleting your account...",
                            color = SilverGray,
                            fontSize = 10.sp
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        isDecommissioning = true
                        viewModel.decommissionUserAccount(
                            pin = enteredPin,
                            onSuccess = {
                                isDecommissioning = false
                                showStep3FinalWarningDialog = false
                                Toast.makeText(
                                    context,
                                    "Your account has been permanently deleted.",
                                    Toast.LENGTH_LONG
                                ).show()
                            },
                            onError = { err ->
                                isDecommissioning = false
                                showStep3FinalWarningDialog = false
                                if (err == "PIN_NOT_SET") {
                                    showStep2MissingPinDialog = true
                                } else {
                                    generalError = err
                                    Toast.makeText(context, err, Toast.LENGTH_LONG).show()
                                }
                            }
                        )
                    },
                    enabled = !isDecommissioning,
                    colors = ButtonDefaults.buttonColors(containerColor = LossRed),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.testTag("step3_permanently_delete_button")
                ) {
                    Text(
                        text = if (isDecommissioning) "DELETING..." else "PERMANENTLY DELETE ACCOUNT",
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
            },
            dismissButton = {
                if (!isDecommissioning) {
                    OutlinedButton(
                        onClick = { showStep3FinalWarningDialog = false },
                        border = BorderStroke(1.dp, BorderColor),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text("Keep Account", color = SilverGray)
                    }
                }
            }
        )
    }
}
