package com.example.ui.screens

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.DisputeStatus
import com.example.data.InvestmentTransaction
import com.example.data.TransactionReferenceUtils
import com.example.data.TransactionReport
import com.example.data.User
import com.example.data.resolvedReferenceId
import com.example.ui.InvestmentViewModel
import com.example.ui.theme.BorderColor
import com.example.ui.theme.DarkGreyText
import com.example.ui.theme.DarkSlateCard
import com.example.ui.theme.DeepObsidian
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.EmeraldGreen
import com.example.ui.theme.GoldAccent
import com.example.ui.theme.LossRed
import com.example.ui.theme.SilverGray
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun AdminAllTransactionsTab(viewModel: InvestmentViewModel) {
    val allTransactions by viewModel.allGlobalTransactions.collectAsState()
    val allUsers by viewModel.allRegisteredUsers.collectAsState()
    val allReports by viewModel.allGlobalTransactionReports.collectAsState()

    val usersByUsername = remember(allUsers) {
        allUsers.associateBy { it.username.trim().lowercase(Locale.US) }
    }
    val reportsByRefId = remember(allReports) {
        allReports.associateBy { it.referenceId }
    }

    var referenceQuery by remember { mutableStateOf("") }
    var accountQuery by remember { mutableStateOf("") }
    var selectedTypeFilter by remember { mutableStateOf("ALL") }
    var selectedTxForDetail by remember { mutableStateOf<InvestmentTransaction?>(null) }

    val filteredTransactions = remember(allTransactions, referenceQuery, accountQuery, selectedTypeFilter) {
        TransactionReferenceUtils.filterTransactionsForAdminLookup(
            transactions = allTransactions,
            referenceQuery = referenceQuery,
            accountOrTypeQuery = accountQuery,
            selectedTypeFilter = selectedTypeFilter
        )
    }

    val typeFilters = listOf(
        "ALL" to "All",
        "DEPOSIT" to "Deposits",
        "WITHDRAWAL" to "Withdrawals",
        "RETURNS" to "Returns",
        "REWARDS" to "Rewards"
    )

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
                border = BorderStroke(1.dp, GoldAccent.copy(alpha = 0.4f)),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "GLOBAL TRANSACTIONS EXPLORER",
                                color = GoldAccent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 0.8.sp
                            )
                            Text(
                                text = "${filteredTransactions.size} of ${allTransactions.size} ledger entries",
                                color = SilverGray,
                                fontSize = 11.sp
                            )
                        }
                    }

                    // Dedicated Reference ID Search Field
                    OutlinedTextField(
                        value = referenceQuery,
                        onValueChange = { referenceQuery = it.filter { ch -> ch.isLetterOrDigit() || ch == '-' } },
                        label = { Text("Search by 8-Digit Reference ID") },
                        placeholder = { Text("e.g. 48291035") },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = "Search Reference ID",
                                tint = GoldAccent
                            )
                        },
                        trailingIcon = {
                            if (referenceQuery.isNotBlank()) {
                                IconButton(onClick = { referenceQuery = "" }) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Clear reference search",
                                        tint = SilverGray
                                    )
                                }
                            }
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("admin_tx_ref_search"),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = GoldAccent,
                            unfocusedBorderColor = BorderColor,
                            focusedLabelColor = GoldAccent,
                            unfocusedLabelColor = SilverGray,
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White
                        )
                    )

                    // Account / Keyword Filter
                    OutlinedTextField(
                        value = accountQuery,
                        onValueChange = { accountQuery = it },
                        label = { Text("Filter by Account Username or Description") },
                        placeholder = { Text("e.g. john, deposit, ROI...") },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.Person,
                                contentDescription = "Filter by account",
                                tint = ElectricBlue
                            )
                        },
                        trailingIcon = {
                            if (accountQuery.isNotBlank()) {
                                IconButton(onClick = { accountQuery = "" }) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Clear account filter",
                                        tint = SilverGray
                                    )
                                }
                            }
                        },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("admin_tx_account_search"),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = ElectricBlue,
                            unfocusedBorderColor = BorderColor,
                            focusedLabelColor = ElectricBlue,
                            unfocusedLabelColor = SilverGray,
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White
                        )
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        typeFilters.forEach { (key, label) ->
                            val selected = selectedTypeFilter == key
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (selected) EmeraldGreen.copy(alpha = 0.18f) else DeepObsidian)
                                    .border(
                                        1.dp,
                                        if (selected) EmeraldGreen else BorderColor,
                                        RoundedCornerShape(8.dp)
                                    )
                                    .clickable { selectedTypeFilter = key }
                                    .padding(horizontal = 10.dp, vertical = 7.dp)
                            ) {
                                Text(
                                    text = label,
                                    color = if (selected) EmeraldGreen else SilverGray,
                                    fontSize = 11.sp,
                                    fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }
        }

        if (filteredTransactions.isEmpty()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
                    border = BorderStroke(1.dp, BorderColor)
                ) {
                    Text(
                        text = if (referenceQuery.isNotBlank()) {
                            "No transaction matched Reference ID \"$referenceQuery\"."
                        } else {
                            "No transactions found for the current filters."
                        },
                        color = SilverGray,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(20.dp)
                    )
                }
            }
        } else {
            items(
                items = filteredTransactions,
                key = { "${it.id}_${it.resolvedReferenceId()}_${it.timestamp}" }
            ) { tx ->
                val refId = tx.resolvedReferenceId()
                val owner = usersByUsername[tx.username.trim().lowercase(Locale.US)]
                AdminGlobalTransactionCard(
                    tx = tx,
                    refId = refId,
                    owner = owner,
                    linkedReport = reportsByRefId[refId],
                    onInspectClick = { selectedTxForDetail = tx }
                )
            }
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }

    selectedTxForDetail?.let { tx ->
        val refId = tx.resolvedReferenceId()
        TransactionDetailDialog(
            tx = tx,
            existingReport = reportsByRefId[refId],
            onDismiss = { selectedTxForDetail = null },
            onReportClick = null,
            onViewInReportsTab = { selectedTxForDetail = null }
        )
    }
}

@Composable
private fun AdminGlobalTransactionCard(
    tx: InvestmentTransaction,
    refId: String,
    owner: User?,
    linkedReport: TransactionReport?,
    onInspectClick: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val dayDateText = remember(tx.timestamp) {
        SimpleDateFormat("EEEE, MMM dd, yyyy", Locale.getDefault()).format(Date(tx.timestamp))
    }
    val timeText = remember(tx.timestamp) {
        SimpleDateFormat("hh:mm:ss a", Locale.getDefault()).format(Date(tx.timestamp))
    }
    val statusColor = when (tx.status) {
        "PENDING" -> GoldAccent
        "REJECTED" -> LossRed
        else -> EmeraldGreen
    }
    val isPositive = isPositiveTransactionType(tx.type)
    val prefix = if (isPositive) "+" else "-"

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onInspectClick)
            .testTag("admin_tx_card_$refId"),
        colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
        border = BorderStroke(
            1.dp,
            if (linkedReport != null) LossRed.copy(alpha = 0.5f) else BorderColor
        ),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(GoldAccent.copy(alpha = 0.14f))
                            .border(1.dp, GoldAccent.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = "REF #$refId",
                            color = GoldAccent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                    IconButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(refId))
                            Toast.makeText(context, "Reference ID $refId copied!", Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ContentCopy,
                            contentDescription = "Copy reference ID",
                            tint = GoldAccent,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(statusColor.copy(alpha = 0.15f))
                        .border(1.dp, statusColor, RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = tx.status,
                        color = statusColor,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Account: @${tx.username}" + (owner?.fullName?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""),
                        color = ElectricBlue,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Text(
                        text = "Type: ${formatTransactionTypeLabel(tx.type)} (${tx.type})",
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Text(
                    text = "$prefix$${String.format(Locale.getDefault(), "%,.2f", kotlin.math.abs(tx.totalAmount))}",
                    color = if (isPositive) EmeraldGreen else Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.ExtraBold,
                    fontFamily = FontFamily.Monospace
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(DeepObsidian)
                    .border(1.dp, BorderColor, RoundedCornerShape(10.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                AdminMetaLine("Day & Date", dayDateText)
                AdminMetaLine("Time", timeText)
                if (!tx.depositMethod.isNullOrBlank()) {
                    AdminMetaLine("Method", tx.depositMethod)
                }
                if (tx.planName.isNotBlank()) {
                    AdminMetaLine("Details", tx.planName)
                }
            }

            if (linkedReport != null) {
                val dispute = DisputeStatus.fromCode(linkedReport.disputeStatus)
                val disputeColor = disputeStatusAccentColor(dispute)
                Text(
                    text = "Reported Dispute: ${dispute.displayLabel} — \"${linkedReport.reason}\"",
                    color = disputeColor,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun AdminMetaLine(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text = label, color = DarkGreyText, fontSize = 10.sp)
        Text(
            text = value,
            color = SilverGray,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 12.dp)
        )
    }
}

@Composable
fun AdminDisputeReportsTab(viewModel: InvestmentViewModel) {
    val reports by viewModel.allGlobalTransactionReports.collectAsState()
    var searchQuery by remember { mutableStateOf("") }
    var selectedStageFilter by remember { mutableStateOf("ALL") }
    var expandedReportId by remember { mutableStateOf<String?>(null) }

    val filteredReports = remember(reports, searchQuery, selectedStageFilter) {
        val q = searchQuery.trim().lowercase(Locale.US)
        reports.filter { r ->
            val matchesStage = selectedStageFilter == "ALL" || r.disputeStatus == selectedStageFilter
            val matchesSearch = q.isEmpty() ||
                r.referenceId.lowercase(Locale.US).contains(q) ||
                r.username.lowercase(Locale.US).contains(q) ||
                r.reason.lowercase(Locale.US).contains(q)
            matchesStage && matchesSearch
        }
    }

    val stageFilters = listOf(
        "ALL" to "All (${reports.size})",
        DisputeStatus.LOGGED.code to "Logged",
        DisputeStatus.UNDER_REVIEW.code to "Reviewing",
        DisputeStatus.PROCESSED.code to "Processed",
        DisputeStatus.DISPUTE_COMPLETED.code to "Completed"
    )

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
                border = BorderStroke(1.dp, LossRed.copy(alpha = 0.45f)),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "USER DISPUTE & TRANSACTION REPORTS",
                        color = GoldAccent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.8.sp
                    )
                    Text(
                        text = "Opening a newly logged report automatically moves it to Under Review for the user.",
                        color = SilverGray,
                        fontSize = 11.sp
                    )

                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        label = { Text("Search Reference ID or Username") },
                        placeholder = { Text("e.g. 48291035 or @user") },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = "Search reports",
                                tint = GoldAccent
                            )
                        },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("admin_reports_search"),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = GoldAccent,
                            unfocusedBorderColor = BorderColor,
                            focusedLabelColor = GoldAccent,
                            unfocusedLabelColor = SilverGray,
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White
                        )
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        stageFilters.forEach { (code, label) ->
                            val selected = selectedStageFilter == code
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (selected) GoldAccent.copy(alpha = 0.16f) else DeepObsidian)
                                    .border(1.dp, if (selected) GoldAccent else BorderColor, RoundedCornerShape(8.dp))
                                    .clickable { selectedStageFilter = code }
                                    .padding(horizontal = 10.dp, vertical = 7.dp)
                            ) {
                                Text(
                                    text = label,
                                    color = if (selected) GoldAccent else SilverGray,
                                    fontSize = 11.sp,
                                    fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }
        }

        if (filteredReports.isEmpty()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
                    border = BorderStroke(1.dp, BorderColor)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Flag,
                            contentDescription = "No reports",
                            tint = SilverGray,
                            modifier = Modifier.size(28.dp)
                        )
                        Text(
                            text = "No transaction reports match this filter.",
                            color = SilverGray,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        } else {
            items(items = filteredReports, key = { it.reportId }) { report ->
                val isExpanded = expandedReportId == report.reportId
                AdminDisputeReportCard(
                    report = report,
                    isExpanded = isExpanded,
                    onToggleExpand = {
                        if (!isExpanded) {
                            expandedReportId = report.reportId
                            viewModel.markReportOpenedByAdmin(report)
                        } else {
                            expandedReportId = null
                        }
                    },
                    onUpdateStatus = { newStatus, note ->
                        viewModel.updateTransactionReportStatus(
                            reportId = report.reportId,
                            newStatus = newStatus,
                            adminNote = note
                        )
                    }
                )
            }
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}

@Composable
private fun AdminDisputeReportCard(
    report: TransactionReport,
    isExpanded: Boolean,
    onToggleExpand: () -> Unit,
    onUpdateStatus: (DisputeStatus, String) -> Unit
) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val status = DisputeStatus.fromCode(report.disputeStatus)
    val accent = disputeStatusAccentColor(status)
    var noteInput by remember(report.reportId, report.adminNote) { mutableStateOf(report.adminNote) }

    val txDateStr = remember(report.transactionTimestamp) {
        SimpleDateFormat("EEE, MMM dd, yyyy • hh:mm a", Locale.getDefault()).format(Date(report.transactionTimestamp))
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggleExpand)
            .testTag("admin_report_card_${report.referenceId}"),
        colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.55f)),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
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
                        text = "REF #${report.referenceId}",
                        color = GoldAccent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold,
                        fontFamily = FontFamily.Monospace
                    )
                    IconButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(report.referenceId))
                            Toast.makeText(context, "Reference ID ${report.referenceId} copied!", Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.size(30.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ContentCopy,
                            contentDescription = "Copy reference ID",
                            tint = GoldAccent,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(accent.copy(alpha = 0.16f))
                        .border(1.dp, accent, RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = status.displayLabel.uppercase(Locale.US),
                        color = accent,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Account: @${report.username}",
                        color = ElectricBlue,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Text(
                        text = "${formatTransactionTypeLabel(report.transactionType)} • $txDateStr",
                        color = SilverGray,
                        fontSize = 11.sp
                    )
                }
                Text(
                    text = "$${String.format(Locale.getDefault(), "%,.2f", kotlin.math.abs(report.totalAmount))}",
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.ExtraBold,
                    fontFamily = FontFamily.Monospace
                )
            }

            Text(
                text = "Reason: ${report.reason}",
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )

            DisputeProgressTimeline(currentStatus = status)

            if (!isExpanded) {
                Text(
                    text = "Tap to inspect & manage dispute actions",
                    color = GoldAccent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            } else {
                OutlinedTextField(
                    value = noteInput,
                    onValueChange = { noteInput = it },
                    label = { Text("Admin Resolution Note (Shown to User)") },
                    placeholder = { Text("Enter update or payout resolution note...") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("admin_report_note_${report.referenceId}"),
                    minLines = 2,
                    maxLines = 4,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = EmeraldGreen,
                        unfocusedBorderColor = BorderColor,
                        focusedLabelColor = EmeraldGreen,
                        unfocusedLabelColor = SilverGray,
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White
                    )
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { onUpdateStatus(DisputeStatus.UNDER_REVIEW, noteInput) },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("admin_report_review_btn_${report.referenceId}"),
                        border = BorderStroke(1.dp, ElectricBlue),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(
                            text = "REVIEWING",
                            color = ElectricBlue,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                    Button(
                        onClick = { onUpdateStatus(DisputeStatus.PROCESSED, noteInput) },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("admin_report_process_btn_${report.referenceId}"),
                        colors = ButtonDefaults.buttonColors(containerColor = GoldAccent),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(
                            text = "PROCESSED",
                            color = DeepObsidian,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                    Button(
                        onClick = { onUpdateStatus(DisputeStatus.DISPUTE_COMPLETED, noteInput) },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("admin_report_complete_btn_${report.referenceId}"),
                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldGreen),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(
                            text = "COMPLETED",
                            color = DeepObsidian,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }
            }
        }
    }
}
