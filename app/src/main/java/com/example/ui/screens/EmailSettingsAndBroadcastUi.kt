package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.MarkEmailRead
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.SyncronEmailRules
import com.example.data.User
import com.example.ui.InvestmentViewModel
import com.example.ui.theme.BorderColor
import com.example.ui.theme.DarkSlateCard
import com.example.ui.theme.DeepObsidian
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.EmeraldGreen
import com.example.ui.theme.GoldAccent
import com.example.ui.theme.LossRed
import com.example.ui.theme.SilverGray

@Composable
fun PromotionalEmailsToggleCard(
    promotionalEmailsEnabled: Boolean,
    isSaving: Boolean,
    onToggle: (Boolean) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
        border = BorderStroke(1.dp, BorderColor)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 12.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = "Promotional Emails",
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = if (promotionalEmailsEnabled) {
                        "Subscribed to Zelox updates and offers. You can opt out anytime. Deposit & withdrawal receipts are always sent."
                    } else {
                        "Unsubscribed from promotional emails. You will still receive deposit & withdrawal receipts."
                    },
                    color = SilverGray,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight.Medium
                )
            }
            if (isSaving) {
                CircularProgressIndicator(
                    color = EmeraldGreen,
                    strokeWidth = 2.dp,
                    modifier = Modifier
                        .size(24.dp)
                        .padding(end = 4.dp)
                )
            } else {
                Switch(
                    checked = promotionalEmailsEnabled,
                    onCheckedChange = onToggle,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = DeepObsidian,
                        checkedTrackColor = EmeraldGreen,
                        uncheckedThumbColor = SilverGray,
                        uncheckedTrackColor = DeepObsidian
                    ),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("promotional_emails_toggle")
                        .semantics {
                            contentDescription = if (promotionalEmailsEnabled) {
                                "Promotional emails are enabled. Double tap to unsubscribe."
                            } else {
                                "Promotional emails are disabled. Double tap to subscribe."
                            }
                        }
                )
            }
        }
    }
}

@Composable
fun AdminEmailCenterPanel(
    viewModel: InvestmentViewModel,
    allUsers: List<User>,
    adminEmail: String
) {
    val validEmailUsersCount = remember(allUsers) {
        allUsers.count { SyncronEmailRules.isValidEmail(it.email) }
    }

    var testRecipient by remember(adminEmail) { mutableStateOf(adminEmail) }
    var testTemplate by remember { mutableStateOf("deposit") }
    var isSendingTest by remember { mutableStateOf(false) }
    var testFeedback by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

    var headline by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var ctaLabel by remember { mutableStateOf("") }
    var ctaUrl by remember { mutableStateOf("") }
    var isSendingPromo by remember { mutableStateOf(false) }
    var promoFeedback by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var showConfirmDialog by remember { mutableStateOf(false) }

    val textFieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = Color.White,
        unfocusedTextColor = Color.White,
        focusedBorderColor = EmeraldGreen,
        unfocusedBorderColor = BorderColor,
        focusedLabelColor = EmeraldGreen,
        unfocusedLabelColor = SilverGray,
        focusedContainerColor = DeepObsidian,
        unfocusedContainerColor = DeepObsidian
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Test Email Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
            border = BorderStroke(1.dp, ElectricBlue.copy(alpha = 0.45f)),
            shape = RoundedCornerShape(14.dp)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.MarkEmailRead,
                        contentDescription = null,
                        tint = ElectricBlue,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = "TEST GMAIL SMTP",
                            color = ElectricBlue,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.8.sp
                        )
                        Text(
                            text = "Send a single preview email through Syncron on Vercel.",
                            color = SilverGray,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                OutlinedTextField(
                    value = testRecipient,
                    onValueChange = {
                        testRecipient = it
                        testFeedback = null
                    },
                    label = { Text("Recipient email") },
                    singleLine = true,
                    colors = textFieldColors,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("admin_test_email_input")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf("deposit" to "Deposit", "withdrawal" to "Withdrawal", "promo" to "Promo").forEach { (key, label) ->
                        val selected = testTemplate == key
                        FilterChip(
                            selected = selected,
                            onClick = { testTemplate = key },
                            label = {
                                Text(
                                    text = label,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ElectricBlue.copy(alpha = 0.22f),
                                selectedLabelColor = ElectricBlue,
                                containerColor = DeepObsidian,
                                labelColor = SilverGray
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = selected,
                                borderColor = BorderColor,
                                selectedBorderColor = ElectricBlue
                            ),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("admin_test_template_$key")
                        )
                    }
                }

                Button(
                    onClick = {
                        isSendingTest = true
                        testFeedback = null
                        viewModel.sendSyncronTestEmail(testRecipient, testTemplate) { result ->
                            isSendingTest = false
                            testFeedback = result.fold(
                                onSuccess = { true to it.message },
                                onFailure = { false to (it.message ?: "Failed to send test email.") }
                            )
                        }
                    },
                    enabled = !isSendingTest && testRecipient.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ElectricBlue,
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("admin_send_test_email_btn")
                ) {
                    if (isSendingTest) {
                        CircularProgressIndicator(
                            color = Color.White,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("SENDING TEST...", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
                    } else {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("SEND TEST EMAIL", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
                    }
                }

                testFeedback?.let { (ok, text) ->
                    EmailFeedbackBanner(isSuccess = ok, message = text)
                }
            }
        }

        // Promotional Broadcast Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
            border = BorderStroke(1.dp, GoldAccent.copy(alpha = 0.45f)),
            shape = RoundedCornerShape(14.dp)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Campaign,
                        contentDescription = null,
                        tint = GoldAccent,
                        modifier = Modifier.size(22.dp)
                    )
                    Column {
                        Text(
                            text = "PROMOTIONAL BROADCAST",
                            color = GoldAccent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.8.sp
                        )
                        Text(
                            text = "$validEmailUsersCount users have an email on file. Unsubscribed members are automatically skipped.",
                            color = SilverGray,
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                OutlinedTextField(
                    value = headline,
                    onValueChange = {
                        headline = it
                        promoFeedback = null
                    },
                    label = { Text("Email headline / subject") },
                    singleLine = true,
                    colors = textFieldColors,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("admin_promo_headline_input")
                )

                OutlinedTextField(
                    value = message,
                    onValueChange = {
                        message = it
                        promoFeedback = null
                    },
                    label = { Text("Message body") },
                    minLines = 4,
                    maxLines = 8,
                    colors = textFieldColors,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("admin_promo_message_input")
                )

                OutlinedTextField(
                    value = ctaLabel,
                    onValueChange = {
                        ctaLabel = it
                        promoFeedback = null
                    },
                    label = { Text("Button label (optional)") },
                    placeholder = { Text("e.g. Open Zelox") },
                    singleLine = true,
                    colors = textFieldColors,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("admin_promo_cta_label_input")
                )

                OutlinedTextField(
                    value = ctaUrl,
                    onValueChange = {
                        ctaUrl = it
                        promoFeedback = null
                    },
                    label = { Text("Button URL (optional)") },
                    placeholder = { Text("https://...") },
                    singleLine = true,
                    colors = textFieldColors,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("admin_promo_cta_url_input")
                )

                Button(
                    onClick = {
                        val err = SyncronEmailRules.validatePromoInput(headline, message, ctaLabel, ctaUrl)
                        if (err != null) {
                            promoFeedback = false to err
                        } else {
                            showConfirmDialog = true
                        }
                    },
                    enabled = !isSendingPromo,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = EmeraldGreen,
                        contentColor = DeepObsidian
                    ),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("admin_send_promo_broadcast_btn")
                ) {
                    if (isSendingPromo) {
                        CircularProgressIndicator(
                            color = DeepObsidian,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("SENDING BROADCAST...", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
                    } else {
                        Icon(
                            imageVector = Icons.Default.Campaign,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("SEND PROMO BROADCAST", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
                    }
                }

                promoFeedback?.let { (ok, text) ->
                    EmailFeedbackBanner(isSuccess = ok, message = text)
                }
            }
        }
    }

    if (showConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showConfirmDialog = false },
            containerColor = DarkSlateCard,
            title = {
                Text(
                    text = "Send promotional email?",
                    color = Color.White,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 16.sp
                )
            },
            text = {
                Text(
                    text = "This will email subscribed Zelox users via Syncron Gmail SMTP with a one-click unsubscribe link included automatically. Subject: \"${headline.trim()}\"",
                    color = SilverGray,
                    fontSize = 13.sp,
                    lineHeight = 19.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showConfirmDialog = false
                        isSendingPromo = true
                        promoFeedback = null
                        viewModel.sendSyncronPromoBroadcast(headline, message, ctaLabel, ctaUrl) { result ->
                            isSendingPromo = false
                            promoFeedback = result.fold(
                                onSuccess = {
                                    headline = ""
                                    message = ""
                                    ctaLabel = ""
                                    ctaUrl = ""
                                    true to it.message
                                },
                                onFailure = { false to (it.message ?: "Broadcast failed.") }
                            )
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = EmeraldGreen,
                        contentColor = DeepObsidian
                    ),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("admin_promo_confirm_send_btn")
                ) {
                    Text("SEND NOW", fontWeight = FontWeight.ExtraBold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showConfirmDialog = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("CANCEL", color = SilverGray, fontWeight = FontWeight.Bold)
                }
            }
        )
    }
}

@Composable
private fun EmailFeedbackBanner(isSuccess: Boolean, message: String) {
    val accent = if (isSuccess) EmeraldGreen else LossRed
    Surface(
        color = accent.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = if (isSuccess) Icons.Default.CheckCircle else Icons.Default.ErrorOutline,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = message,
                color = Color.White,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}
