package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.BankClashAuditGroup
import com.example.data.User
import com.example.ui.InvestmentViewModel
import com.example.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun AdminBankFraudClashesTab(
    viewModel: InvestmentViewModel
) {
    val clashGroups by viewModel.bankClashAuditGroups.collectAsState()
    val allUsers by viewModel.allRegisteredUsers.collectAsState()

    var searchQuery by remember { mutableStateOf("") }
    var userToDeactivate by remember { mutableStateOf<Pair<String, String>?>(null) } // username to default reason
    var customDeactivationReason by remember { mutableStateOf("") }
    var groupToDeactivateBoth by remember { mutableStateOf<BankClashAuditGroup?>(null) }
    var batchDeactivationReason by remember { mutableStateOf("") }

    val clipboardManager = LocalClipboardManager.current

    val filteredGroups = remember(clashGroups, searchQuery) {
        if (searchQuery.isBlank()) clashGroups else {
            clashGroups.filter { group ->
                group.accountNumber.contains(searchQuery.trim()) ||
                group.bankName.contains(searchQuery.trim(), ignoreCase = true) ||
                group.allInvolvedUsernames.any { it.contains(searchQuery.trim(), ignoreCase = true) } ||
                (group.primaryUser?.fullName ?: "").contains(searchQuery.trim(), ignoreCase = true) ||
                (group.secondaryUser?.fullName ?: "").contains(searchQuery.trim(), ignoreCase = true)
            }
        }
    }

    val totalIncidents = clashGroups.size
    val totalAccountsInvolved = remember(clashGroups) {
        clashGroups.flatMap { it.allInvolvedUsernames }.distinct().size
    }
    val deactivatedCount = remember(clashGroups, allUsers) {
        val flaggedUsernames = clashGroups.flatMap { it.allInvolvedUsernames }.distinct()
        allUsers.count { it.username in flaggedUsernames && it.isDeactivated }
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // 1. TOP HEADER BANNER
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
            border = BorderStroke(1.dp, if (totalIncidents > 0) LossRed.copy(alpha = 0.6f) else BorderColor)
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(if (totalIncidents > 0) LossRed.copy(alpha = 0.2f) else EmeraldGreen.copy(alpha = 0.2f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (totalIncidents > 0) Icons.Default.Warning else Icons.Default.CheckCircle,
                                contentDescription = null,
                                tint = if (totalIncidents > 0) LossRed else EmeraldGreen,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        Column {
                            Text(
                                text = "DUPLICATE BANK FRAUD AUDIT & CLASH DETECTION",
                                color = if (totalIncidents > 0) LossRed else EmeraldGreen,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 0.5.sp
                            )
                            Text(
                                text = "Multiple users are prohibited from using the same bank account details",
                                color = DarkGreyText,
                                fontSize = 9.sp
                            )
                        }
                    }
                }

                HorizontalDivider(color = BorderColor)

                // METRICS ROW
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(DeepObsidian)
                            .padding(8.dp)
                    ) {
                        Column {
                            Text("FLAGGED CLASHES", color = DarkGreyText, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                            Text("$totalIncidents", color = if (totalIncidents > 0) LossRed else SilverGray, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(DeepObsidian)
                            .padding(8.dp)
                    ) {
                        Column {
                            Text("ACCOUNTS FLAGGED", color = DarkGreyText, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                            Text("$totalAccountsInvolved", color = GoldAccent, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(DeepObsidian)
                            .padding(8.dp)
                    ) {
                        Column {
                            Text("DEACTIVATED", color = DarkGreyText, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                            Text("$deactivatedCount", color = EmeraldGreen, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }
            }
        }

        // SEARCH BAR
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("Search by account number, bank name, or username...", fontSize = 10.sp, color = DarkGreyText) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = DarkGreyText, modifier = Modifier.size(18.dp)) },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { searchQuery = "" }) {
                        Icon(Icons.Default.Close, contentDescription = "Clear", tint = DarkGreyText, modifier = Modifier.size(16.dp))
                    }
                }
            },
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = GoldAccent,
                unfocusedBorderColor = BorderColor,
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                focusedContainerColor = DarkSlateCard,
                unfocusedContainerColor = DarkSlateCard
            )
        )

        // CONTENT BODY
        if (filteredGroups.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(DarkSlateCard)
                    .border(1.dp, BorderColor, RoundedCornerShape(12.dp))
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = null,
                        tint = EmeraldGreen,
                        modifier = Modifier.size(44.dp)
                    )
                    Text(
                        text = if (searchQuery.isBlank()) "NO BANK ACCOUNT CLASHES DETECTED" else "NO MATCHING INCIDENTS",
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (searchQuery.isBlank()) 
                            "All registered user accounts hold 100% unique settlement bank details. Any duplicate binding attempt will immediately be blocked and flagged here." 
                            else "No bank fraud clash records match '$searchQuery'.",
                        color = DarkGreyText,
                        fontSize = 10.sp,
                        textAlign = TextAlign.Center
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(filteredGroups) { group ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
                        border = BorderStroke(1.dp, LossRed.copy(alpha = 0.6f)),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            // INCIDENT HEADER
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(26.dp)
                                            .clip(CircleShape)
                                            .background(LossRed.copy(alpha = 0.2f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Warning,
                                            contentDescription = null,
                                            tint = LossRed,
                                            modifier = Modifier.size(15.dp)
                                        )
                                    }
                                    Column {
                                        Text(
                                            text = group.bankName,
                                            color = Color.White,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.ExtraBold
                                        )
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = "NUBAN: ${group.accountNumber}",
                                                color = GoldAccent,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                fontFamily = FontFamily.Monospace
                                            )
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(4.dp))
                                                    .background(GoldAccent.copy(alpha = 0.15f))
                                                    .clickable { clipboardManager.setText(AnnotatedString(group.accountNumber)) }
                                                    .padding(horizontal = 4.dp, vertical = 2.dp)
                                            ) {
                                                Text("COPY", color = GoldAccent, fontSize = 7.sp, fontWeight = FontWeight.Bold)
                                            }
                                        }
                                    }
                                }

                                // Status Tag
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(if (group.isAttemptOnly) GoldAccent.copy(alpha = 0.2f) else LossRed.copy(alpha = 0.2f))
                                        .border(1.dp, if (group.isAttemptOnly) GoldAccent.copy(alpha = 0.5f) else LossRed.copy(alpha = 0.5f), RoundedCornerShape(6.dp))
                                        .padding(horizontal = 6.dp, vertical = 3.dp)
                                ) {
                                    Text(
                                        text = if (group.isAttemptOnly) "BLOCKED ATTEMPT" else "ACTIVE DUPLICATE",
                                        color = if (group.isAttemptOnly) GoldAccent else LossRed,
                                        fontSize = 8.sp,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                }
                            }

                            val dateStr = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(group.latestTimestamp))
                            Text(
                                text = "Detected: $dateStr • Security policy violation: duplicate settlement coordinates",
                                color = DarkGreyText,
                                fontSize = 9.sp
                            )

                            HorizontalDivider(color = BorderColor.copy(alpha = 0.5f))

                            // SIDE-BY-SIDE / STACKED FLAGGED ACCOUNTS
                            Text("FLAGGED ACCOUNTS INVOLVED:", color = SilverGray, fontSize = 9.sp, fontWeight = FontWeight.Bold)

                            val u1 = group.primaryUser
                            val u2 = group.secondaryUser

                            // Account 1 (Primary Holder)
                            AccountClashBox(
                                roleTitle = "PRIMARY HOLDER",
                                username = group.allInvolvedUsernames.firstOrNull() ?: "Unknown",
                                user = u1,
                                onDeactivate = { uName ->
                                    userToDeactivate = uName to "Duplicate Bank Account Fraud: ${group.bankName} (${group.accountNumber})"
                                    customDeactivationReason = "Duplicate Bank Account Fraud: ${group.bankName} (${group.accountNumber})"
                                },
                                onReactivate = { uName ->
                                    viewModel.adminSetUserDeactivation(uName, false)
                                }
                            )

                            // Account 2 (Attempting / Colliding User)
                            val secondaryUsername = group.allInvolvedUsernames.getOrNull(1) ?: "Unknown"
                            AccountClashBox(
                                roleTitle = if (group.isAttemptOnly) "ATTEMPTED RE-USE (BLOCKED)" else "COLLIDING ACCOUNT",
                                username = secondaryUsername,
                                user = u2,
                                onDeactivate = { uName ->
                                    userToDeactivate = uName to "Duplicate Bank Account Fraud: Attempted re-use of ${group.bankName} (${group.accountNumber})"
                                    customDeactivationReason = "Duplicate Bank Account Fraud: Attempted re-use of ${group.bankName} (${group.accountNumber})"
                                },
                                onReactivate = { uName ->
                                    viewModel.adminSetUserDeactivation(uName, false)
                                }
                            )

                            HorizontalDivider(color = BorderColor.copy(alpha = 0.5f))

                            // BOTTOM INCIDENT ACTIONS
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = {
                                        groupToDeactivateBoth = group
                                        batchDeactivationReason = "Duplicate Bank Account Fraud Violation: Collision on ${group.bankName} (${group.accountNumber})"
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = LossRed),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier
                                        .weight(1.3f)
                                        .height(34.dp),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                ) {
                                    Icon(Icons.Default.Lock, contentDescription = null, tint = Color.White, modifier = Modifier.size(13.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("DEACTIVATE BOTH ACCOUNTS", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                }

                                if (group.clashRecordId != null) {
                                    OutlinedButton(
                                        onClick = {
                                            viewModel.resolveBankFraudClash(group.clashRecordId)
                                        },
                                        shape = RoundedCornerShape(8.dp),
                                        border = BorderStroke(1.dp, BorderColor),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = SilverGray),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(34.dp),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                    ) {
                                        Text("DISMISS INCIDENT", fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // DIALOG: Deactivate Single Account
    userToDeactivate?.let { (targetUser, defReason) ->
        AlertDialog(
            onDismissRequest = { userToDeactivate = null },
            title = {
                Text(
                    text = "Deactivate @$targetUser for Bank Fraud?",
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "This will immediately revoke @$targetUser's login token, freeze withdrawals, and lock their dashboard on suspicion of fraud.",
                        color = SilverGray,
                        fontSize = 11.sp
                    )
                    OutlinedTextField(
                        value = customDeactivationReason,
                        onValueChange = { customDeactivationReason = it },
                        label = { Text("Fraud Reason Statement", fontSize = 11.sp) },
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White
                        )
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val reason = customDeactivationReason.ifBlank { defReason }
                        viewModel.adminSetUserDeactivation(targetUser, true, reason)
                        userToDeactivate = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = LossRed)
                ) {
                    Text("CONFIRM DEACTIVATION", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                }
            },
            dismissButton = {
                TextButton(onClick = { userToDeactivate = null }) {
                    Text("CANCEL", color = DarkGreyText)
                }
            },
            containerColor = DarkSlateCard
        )
    }

    // DIALOG: Deactivate Both Accounts
    groupToDeactivateBoth?.let { grp ->
        AlertDialog(
            onDismissRequest = { groupToDeactivateBoth = null },
            title = {
                Text(
                    text = "Deactivate BOTH Flagged Accounts?",
                    color = LossRed,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Both @${grp.allInvolvedUsernames.joinToString(" and @")} will be permanently locked out and flagged in the system for duplicate bank coordinate fraud.",
                        color = SilverGray,
                        fontSize = 11.sp
                    )
                    OutlinedTextField(
                        value = batchDeactivationReason,
                        onValueChange = { batchDeactivationReason = it },
                        label = { Text("Audit Reason Description", fontSize = 11.sp) },
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White
                        )
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val reason = batchDeactivationReason.ifBlank { "Duplicate Bank Coordinates Policy Violation" }
                        viewModel.adminDeactivateMultipleUsers(grp.allInvolvedUsernames, reason)
                        groupToDeactivateBoth = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = LossRed)
                ) {
                    Text("DEACTIVATE ALL INVOLVED", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                }
            },
            dismissButton = {
                TextButton(onClick = { groupToDeactivateBoth = null }) {
                    Text("CANCEL", color = DarkGreyText)
                }
            },
            containerColor = DarkSlateCard
        )
    }
}

@Composable
private fun AccountClashBox(
    roleTitle: String,
    username: String,
    user: User?,
    onDeactivate: (String) -> Unit,
    onReactivate: (String) -> Unit
) {
    val isDeactivated = user?.isDeactivated ?: false

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(DeepObsidian)
            .border(1.dp, if (isDeactivated) LossRed.copy(alpha = 0.5f) else BorderColor.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
            .padding(10.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(roleTitle, color = GoldAccent, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                    Text(
                        text = "@$username",
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(if (isDeactivated) LossRed.copy(alpha = 0.2f) else EmeraldGreen.copy(alpha = 0.2f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = if (isDeactivated) "DEACTIVATED FOR FRAUD" else "ACCOUNT ACTIVE",
                        color = if (isDeactivated) LossRed else EmeraldGreen,
                        fontSize = 7.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }

            if (user != null) {
                Text(
                    text = "Name: ${user.fullName} • Email: ${user.email.ifBlank { "N/A" }}",
                    color = SilverGray,
                    fontSize = 10.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Cash: $${String.format("%.2f", user.cashBalance)} | Ref Bal: $${String.format("%.2f", user.referralBalance)} | IP: ${user.ipAddress.ifBlank { "Unknown" }}",
                        color = DarkGreyText,
                        fontSize = 9.sp,
                        fontFamily = FontFamily.Monospace
                    )

                    if (!isDeactivated) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(LossRed.copy(alpha = 0.2f))
                                .border(1.dp, LossRed.copy(alpha = 0.6f), RoundedCornerShape(4.dp))
                                .clickable { onDeactivate(user.username) }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text("DEACTIVATE", color = LossRed, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(EmeraldGreen.copy(alpha = 0.2f))
                                .border(1.dp, EmeraldGreen.copy(alpha = 0.6f), RoundedCornerShape(4.dp))
                                .clickable { onReactivate(user.username) }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text("RE-ACTIVATE", color = EmeraldGreen, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            } else {
                Text("User profile record not found in local table.", color = DarkGreyText, fontSize = 9.sp)
            }
        }
    }
}
