package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.DeletedAccountArchive
import com.example.data.UserBackup
import com.example.ui.InvestmentViewModel
import com.example.ui.theme.*
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun AdminDeletedAccountsTab(
    viewModel: InvestmentViewModel
) {
    val deletedAccounts by viewModel.deletedAccounts.collectAsState()
    var searchQuery by remember { mutableStateOf("") }
    var selectedArchiveForInspection by remember { mutableStateOf<DeletedAccountArchive?>(null) }
    val clipboardManager = LocalClipboardManager.current

    LaunchedEffect(Unit) {
        viewModel.fetchDeletedAccounts()
    }

    val filteredList = remember(deletedAccounts, searchQuery) {
        if (searchQuery.isBlank()) deletedAccounts else {
            val q = searchQuery.trim().lowercase()
            deletedAccounts.filter {
                it.username.lowercase().contains(q) ||
                it.email.lowercase().contains(q) ||
                it.fullName.lowercase().contains(q) ||
                (it.boundBankAccount ?: "").contains(q) ||
                (it.boundBankName ?: "").lowercase().contains(q) ||
                (it.boundCryptoAddress ?: "").lowercase().contains(q)
            }
        }
    }

    val totalPreservedCash = remember(deletedAccounts) {
        deletedAccounts.sumOf { it.cashBalance }
    }
    val totalPreservedRef = remember(deletedAccounts) {
        deletedAccounts.sumOf { it.referralBalance }
    }
    val totalTickets = remember(deletedAccounts) {
        deletedAccounts.sumOf { it.chronoTickets }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Header Banner
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
            border = BorderStroke(1.dp, BorderColor),
            shape = RoundedCornerShape(12.dp)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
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
                                imageVector = Icons.Default.DeleteForever,
                                contentDescription = null,
                                tint = LossRed,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        Column {
                            Text(
                                text = "ARCHIVED DELETED ACCOUNTS",
                                color = GoldAccent,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.sp,
                                fontFamily = FontFamily.Monospace
                            )
                            Text(
                                text = "Anti-Fraud Forensic Vault & Immutable Records",
                                color = SilverGray,
                                fontSize = 11.sp
                            )
                        }
                    }

                    IconButton(
                        onClick = { viewModel.fetchDeletedAccounts() },
                        modifier = Modifier.testTag("refresh_deleted_accounts_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Refresh Archives",
                            tint = GoldAccent
                        )
                    }
                }

                Text(
                    text = "Complete immutable snapshots of all decommissioned nodes. Even if a bad actor deletes their account to destroy evidence, their financial ledger, plans, spin tickets, and bank bindings are permanently preserved here for investigation.",
                    color = SilverGray,
                    fontSize = 10.sp,
                    lineHeight = 14.sp
                )

                // Stats Metrics Grid
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(DeepObsidian.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(horizontalAlignment = Alignment.Start) {
                        Text("TOTAL DECOMMISSIONED", color = DarkGreyText, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                        Text("${deletedAccounts.size} Nodes", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("PRESERVED CASH", color = DarkGreyText, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                        Text("$${String.format(Locale.US, "%.2f", totalPreservedCash)}", color = EmeraldGreen, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("PRESERVED REF", color = DarkGreyText, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                        Text("$${String.format(Locale.US, "%.2f", totalPreservedRef)}", color = GoldAccent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // 2. Search & Filter Bar
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("Search by username, email, name, bank account, crypto...", fontSize = 11.sp, color = DarkGreyText) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = GoldAccent, modifier = Modifier.size(18.dp)) },
            trailingIcon = {
                if (searchQuery.isNotBlank()) {
                    IconButton(onClick = { searchQuery = "" }) {
                        Icon(Icons.Default.Close, contentDescription = "Clear", tint = SilverGray, modifier = Modifier.size(16.dp))
                    }
                }
            },
            singleLine = true,
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = GoldAccent,
                unfocusedBorderColor = BorderColor,
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                focusedContainerColor = DarkSlateCard,
                unfocusedContainerColor = DarkSlateCard
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("search_deleted_accounts_input")
        )

        // 3. Deleted Accounts List
        if (filteredList.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .background(DarkSlateCard, RoundedCornerShape(12.dp))
                    .border(1.dp, BorderColor, RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Shield,
                        contentDescription = null,
                        tint = DarkGreyText,
                        modifier = Modifier.size(40.dp)
                    )
                    Text(
                        text = if (searchQuery.isNotBlank()) "No archived accounts match '$searchQuery'" else "No Deleted Accounts Archived",
                        color = DarkGreyText,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "When users decommission an account with withdrawal PIN verification, full forensic snapshots will appear here.",
                        color = DarkGreyText.copy(alpha = 0.7f),
                        fontSize = 11.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 32.dp)
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(filteredList, key = { it.username }) { item ->
                    DeletedAccountCard(
                        item = item,
                        onInspect = { selectedArchiveForInspection = item }
                    )
                }
            }
        }
    }

    // ==========================================
    // DEEP FORENSIC AUDIT INSPECTOR DIALOG
    // ==========================================
    if (selectedArchiveForInspection != null) {
        ForensicAuditInspectorDialog(
            archive = selectedArchiveForInspection!!,
            onDismiss = { selectedArchiveForInspection = null },
            onCopyData = { data ->
                clipboardManager.setText(AnnotatedString(data))
            }
        )
    }
}

@Composable
fun DeletedAccountCard(
    item: DeletedAccountArchive,
    onInspect: () -> Unit
) {
    val dateStr = remember(item.deletionTimestamp) {
        val sdf = SimpleDateFormat("MMM dd, yyyy HH:mm", Locale.US)
        sdf.format(Date(item.deletionTimestamp))
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("deleted_account_card_${item.username}"),
        colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
        border = BorderStroke(1.dp, BorderColor),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header: Username + Badge + Date
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "@${item.username}",
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Box(
                        modifier = Modifier
                            .background(LossRed.copy(alpha = 0.2f), RoundedCornerShape(4.dp))
                            .border(1.dp, LossRed.copy(alpha = 0.5f), RoundedCornerShape(4.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "DECOMMISSIONED",
                            color = LossRed,
                            fontSize = 8.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }

                Text(
                    text = dateStr,
                    color = SilverGray,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace
                )
            }

            // User Info Row
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (item.fullName.isNotBlank()) {
                    Text(
                        text = "Full Name: ${item.fullName}",
                        color = SilverGray,
                        fontSize = 11.sp
                    )
                }
                if (item.email.isNotBlank()) {
                    Text(
                        text = "Email: ${item.email}",
                        color = SilverGray,
                        fontSize = 11.sp
                    )
                }
                if (item.ipAddress.isNotBlank()) {
                    Text(
                        text = "Last Known IP: ${item.ipAddress}",
                        color = DarkGreyText,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }

            // Balance Snapshot Chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(DeepObsidian.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                    .padding(8.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text("CASH BALANCE", color = DarkGreyText, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                    Text("$${String.format(Locale.US, "%.2f", item.cashBalance)}", color = EmeraldGreen, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
                Column {
                    Text("REF BALANCE", color = DarkGreyText, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                    Text("$${String.format(Locale.US, "%.2f", item.referralBalance)}", color = GoldAccent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
                Column {
                    Text("SPIN TICKETS", color = DarkGreyText, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                    Text("${item.chronoTickets}", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
                Column {
                    Text("PLANS / LEDGER", color = DarkGreyText, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                    Text("${item.investmentsCount}p / ${item.transactionsCount}tx", color = SilverGray, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }

            // Bound Banking / Crypto Footprint
            if (!item.boundBankAccount.isNullOrBlank() || !item.boundCryptoAddress.isNullOrBlank()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(DeepObsidian.copy(alpha = 0.3f), RoundedCornerShape(6.dp))
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (!item.boundBankAccount.isNullOrBlank()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.AccountBalance, contentDescription = null, tint = GoldAccent, modifier = Modifier.size(12.dp))
                            Text(
                                text = "Bank: ${item.boundBankName ?: "N/A"} • ${item.boundBankAccount}",
                                color = SilverGray,
                                fontSize = 10.sp
                            )
                        }
                    }
                    if (!item.boundCryptoAddress.isNullOrBlank()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.AccountBalanceWallet, contentDescription = null, tint = EmeraldGreen, modifier = Modifier.size(12.dp))
                            Text(
                                text = "Crypto: ${item.boundCryptoAddress}",
                                color = SilverGray,
                                fontSize = 10.sp,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            // Action Button
            Button(
                onClick = onInspect,
                colors = ButtonDefaults.buttonColors(containerColor = GoldAccent),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(38.dp)
                    .testTag("inspect_archive_btn_${item.username}")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Visibility,
                        contentDescription = null,
                        tint = DeepObsidian,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = "INSPECT FULL FORENSIC AUDIT",
                        color = DeepObsidian,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.5.sp
                    )
                }
            }
        }
    }
}

@Composable
fun ForensicAuditInspectorDialog(
    archive: DeletedAccountArchive,
    onDismiss: () -> Unit,
    onCopyData: (String) -> Unit
) {
    val moshi = remember {
        try {
            Moshi.Builder().add(KotlinJsonAdapterFactory()).build()
        } catch (e: Throwable) {
            Moshi.Builder().build()
        }
    }
    val backupAdapter = remember { moshi.adapter(UserBackup::class.java) }

    val parsedBackup = remember(archive.backupJson) {
        if (archive.backupJson.isNotBlank()) {
            try {
                backupAdapter.fromJson(archive.backupJson)
            } catch (e: Exception) {
                null
            }
        } else null
    }

    val dateStr = remember(archive.deletionTimestamp) {
        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss z", Locale.US)
        sdf.format(Date(archive.deletionTimestamp))
    }

    val dumpText = remember(archive, parsedBackup) {
        buildString {
            appendLine("=== ZELOX FORENSIC AUDIT REPORT ===")
            appendLine("Username: @${archive.username}")
            appendLine("Full Name: ${archive.fullName}")
            appendLine("Email: ${archive.email}")
            appendLine("Deletion Time: $dateStr")
            appendLine("Deletion Reason: ${archive.deletionReason}")
            appendLine("Cash Balance: $${archive.cashBalance}")
            appendLine("Referral Balance: $${archive.referralBalance}")
            appendLine("Chrono Tickets: ${archive.chronoTickets}")
            appendLine("Bank Account: ${archive.boundBankName} - ${archive.boundBankAccount}")
            appendLine("Crypto Address: ${archive.boundCryptoAddress}")
            appendLine("IP Address: ${archive.ipAddress}")
            appendLine("\n--- INVESTMENT PLANS (${parsedBackup?.investments?.size ?: archive.investmentsCount}) ---")
            parsedBackup?.investments?.forEach { inv ->
                appendLine("Plan: ${inv.planName} | Cost: $${inv.amount} | ROI: ${inv.dailyPercentage}% | Days: ${inv.daysElapsed}/${inv.durationDays} | Claimed: $${inv.totalClaimed}")
            }
            appendLine("\n--- TRANSACTIONS (${parsedBackup?.transactions?.size ?: archive.transactionsCount}) ---")
            parsedBackup?.transactions?.forEach { tx ->
                val txDate = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(tx.timestamp))
                appendLine("[$txDate] ${tx.type} - $${tx.totalAmount} (${tx.status}) | Plan: ${tx.planName} | Sender: ${tx.senderName} (${tx.senderAccountNumber})")
            }
            appendLine("\nSTATUS: Credentials strictly restricted from re-registration.")
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = DeepObsidian,
        modifier = Modifier
            .fillMaxWidth(0.96f)
            .fillMaxHeight(0.88f)
            .testTag("forensic_audit_dialog"),
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Shield,
                        contentDescription = null,
                        tint = LossRed,
                        modifier = Modifier.size(24.dp)
                    )
                    Text(
                        text = "Forensic Audit: @${archive.username}",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp
                    )
                }

                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = SilverGray)
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Anti-Fraud Warning Callout
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(LossRed.copy(alpha = 0.1f), RoundedCornerShape(8.dp))
                        .border(1.dp, LossRed.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                        .padding(10.dp)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Default.Security,
                            contentDescription = null,
                            tint = LossRed,
                            modifier = Modifier.size(16.dp)
                        )
                        Column {
                            Text(
                                text = "CRIMINAL FRAUD EVASION SAFEGUARD",
                                color = LossRed,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                            Text(
                                text = "This user attempted to erase footprints. All active plans, ledger history, payment destinations, and IP addresses remain cryptographically retained. Credentials (@${archive.username} / ${archive.email}) cannot be re-registered.",
                                color = SilverGray,
                                fontSize = 10.sp,
                                lineHeight = 13.sp
                            )
                        }
                    }
                }

                // 1. Account Profile Snapshot
                Card(
                    colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
                    border = BorderStroke(1.dp, BorderColor),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text("IDENTIFICATION & TELEMETRY", color = GoldAccent, fontSize = 10.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                        DetailRow("Username", "@${archive.username}")
                        DetailRow("Full Name", archive.fullName.ifBlank { "Not Specified" })
                        DetailRow("Email", archive.email.ifBlank { "Not Specified" })
                        DetailRow("Deletion Timestamp", dateStr)
                        DetailRow("Authorization Reason", archive.deletionReason)
                        DetailRow("Last Known IP", archive.ipAddress.ifBlank { "Unknown" })
                    }
                }

                // 2. Financial Metrics Snapshot
                Card(
                    colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
                    border = BorderStroke(1.dp, BorderColor),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text("BALANCES AT CLOSURE", color = GoldAccent, fontSize = 10.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                        DetailRow("Cash Balance", "$${String.format(Locale.US, "%.2f", archive.cashBalance)}")
                        DetailRow("Referral Balance", "$${String.format(Locale.US, "%.2f", archive.referralBalance)}")
                        DetailRow("Spin Tickets Available", "${archive.chronoTickets}")
                        parsedBackup?.user?.let { u ->
                            DetailRow("Personal Referral Code", u.referralCode)
                            DetailRow("Invited By", u.referredBy ?: "None")
                            DetailRow("Affiliate Referrals Count", "${u.referredCount}")
                        }
                    }
                }

                // 3. Payment Destination Bindings
                Card(
                    colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
                    border = BorderStroke(1.dp, BorderColor),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text("PAYMENT & BANKING DESTINATIONS", color = GoldAccent, fontSize = 10.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                        DetailRow("Bank Name", archive.boundBankName ?: "None Bound")
                        DetailRow("Bank Account Number", archive.boundBankAccount ?: "None Bound")
                        DetailRow("Crypto Address", archive.boundCryptoAddress ?: "None Bound")
                    }
                }

                // 4. Investment Plans (Active & Matured)
                Card(
                    colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
                    border = BorderStroke(1.dp, BorderColor),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "INVESTMENT PLANS CONTRACTS (${parsedBackup?.investments?.size ?: archive.investmentsCount})",
                            color = GoldAccent,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )

                        if (parsedBackup?.investments.isNullOrEmpty()) {
                            Text(
                                text = "No investment contracts were recorded on this account.",
                                color = DarkGreyText,
                                fontSize = 11.sp
                            )
                        } else {
                            parsedBackup?.investments?.forEach { inv ->
                                val isMatured = inv.daysElapsed >= inv.durationDays
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(DeepObsidian.copy(alpha = 0.5f), RoundedCornerShape(6.dp))
                                        .padding(8.dp)
                                ) {
                                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(
                                                text = inv.planName,
                                                color = Color.White,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                text = if (isMatured) "MATURED" else "ACTIVE",
                                                color = if (isMatured) SilverGray else EmeraldGreen,
                                                fontSize = 9.sp,
                                                fontWeight = FontWeight.Bold,
                                                fontFamily = FontFamily.Monospace
                                            )
                                        }
                                        Text(
                                            text = "Invested: $${String.format(Locale.US, "%.2f", inv.amount)} • Daily Yield: ${inv.dailyPercentage}%",
                                            color = SilverGray,
                                            fontSize = 10.sp
                                        )
                                        Text(
                                            text = "Progress: Day ${inv.daysElapsed} of ${inv.durationDays} • Total Claimed: $${String.format(Locale.US, "%.2f", inv.totalClaimed)}",
                                            color = GoldAccent,
                                            fontSize = 10.sp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 5. Complete Transaction Ledger History
                Card(
                    colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
                    border = BorderStroke(1.dp, BorderColor),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "FINANCIAL TRANSACTION LEDGER (${parsedBackup?.transactions?.size ?: archive.transactionsCount})",
                            color = GoldAccent,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )

                        if (parsedBackup?.transactions.isNullOrEmpty()) {
                            Text(
                                text = "No transactions recorded in archive.",
                                color = DarkGreyText,
                                fontSize = 11.sp
                            )
                        } else {
                            parsedBackup?.transactions?.forEach { tx ->
                                val txDate = SimpleDateFormat("MMM dd, yyyy HH:mm", Locale.US).format(Date(tx.timestamp))
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(DeepObsidian.copy(alpha = 0.5f), RoundedCornerShape(6.dp))
                                        .padding(8.dp)
                                ) {
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(
                                                text = tx.type,
                                                color = if (tx.type.contains("WITHDRAWAL")) LossRed else EmeraldGreen,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                fontFamily = FontFamily.Monospace
                                            )
                                            Text(
                                                text = "$${String.format(Locale.US, "%.2f", tx.totalAmount)}",
                                                color = Color.White,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                        Text(
                                            text = "$txDate • Status: ${tx.status}",
                                            color = SilverGray,
                                            fontSize = 9.sp
                                        )
                                        if (!tx.senderName.isNullOrBlank() || !tx.senderAccountNumber.isNullOrBlank()) {
                                            Text(
                                                text = "Sender: ${tx.senderName ?: "N/A"} (${tx.senderAccountNumber ?: "N/A"})",
                                                color = DarkGreyText,
                                                fontSize = 9.sp
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onCopyData(dumpText) },
                colors = ButtonDefaults.buttonColors(containerColor = GoldAccent),
                shape = RoundedCornerShape(8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, tint = DeepObsidian, modifier = Modifier.size(16.dp))
                    Text("Copy Audit Report", color = DeepObsidian, fontWeight = FontWeight.Bold)
                }
            }
        },
        dismissButton = {
            OutlinedButton(
                onClick = onDismiss,
                border = BorderStroke(1.dp, BorderColor),
                shape = RoundedCornerShape(8.dp)
            ) {
                Text("Close", color = SilverGray)
            }
        }
    )
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            color = DarkGreyText,
            fontSize = 11.sp
        )
        Text(
            text = value,
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.End,
            modifier = Modifier.padding(start = 12.dp)
        )
    }
}
