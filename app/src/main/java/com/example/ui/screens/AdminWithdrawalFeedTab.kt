package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.HistoricalWithdrawalEntry
import com.example.data.WithdrawalAlertCodec
import com.example.data.WithdrawalAlertSource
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
import java.util.Locale

private data class HistoricalDraftRow(
    val rowKey: Int,
    val username: String = "",
    val amountText: String = ""
)

@Composable
fun AdminWithdrawalFeedTab(viewModel: InvestmentViewModel) {
    val historicalEntries by viewModel.historicalWithdrawals.collectAsState()
    val combinedAlerts by viewModel.dashboardWithdrawalAlerts.collectAsState()
    val showTicker by viewModel.showDashboardWithdrawalTicker.collectAsState()

    var isSyncing by remember { mutableStateOf(false) }
    var nextRowKey by remember { mutableIntStateOf(4) }
    var draftRows by remember {
        mutableStateOf(
            listOf(
                HistoricalDraftRow(rowKey = 1),
                HistoricalDraftRow(rowKey = 2),
                HistoricalDraftRow(rowKey = 3)
            )
        )
    }

    var searchQuery by remember { mutableStateOf("") }
    var showBulkPasteDialog by remember { mutableStateOf(false) }
    var bulkPasteText by remember { mutableStateOf("") }
    var editingEntry by remember { mutableStateOf<HistoricalWithdrawalEntry?>(null) }
    var showClearConfirmDialog by remember { mutableStateOf(false) }

    val liveOnlyAlerts = remember(combinedAlerts) {
        combinedAlerts.filter { WithdrawalAlertSource.fromCode(it.source) == WithdrawalAlertSource.LIVE }
    }

    val filteredHistorical = remember(historicalEntries, searchQuery) {
        val q = searchQuery.trim().lowercase(Locale.US)
        if (q.isBlank()) historicalEntries
        else historicalEntries.filter {
            it.username.lowercase(Locale.US).contains(q) ||
                it.maskedUsername.lowercase(Locale.US).contains(q)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.syncAdminWithdrawalFeedNow()
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 720.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(bottom = 28.dp)
    ) {
        // 1. Overview & Dashboard Scroll Control Card
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
                border = BorderStroke(1.dp, EmeraldGreen.copy(alpha = 0.4f)),
                shape = RoundedCornerShape(14.dp)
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
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "WITHDRAWAL ALERT SCROLL FEED",
                                color = GoldAccent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 1.sp
                            )
                            Text(
                                text = "Combines live approved withdrawals and past organization records with masked @usernames.",
                                color = DarkGreyText,
                                fontSize = 11.sp
                            )
                        }
                        IconButton(
                            onClick = {
                                isSyncing = true
                                viewModel.syncAdminWithdrawalFeedNow { isSyncing = false }
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("admin_withdrawal_feed_sync_btn")
                        ) {
                            if (isSyncing) {
                                CircularProgressIndicator(
                                    color = GoldAccent,
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = "Sync withdrawal alert feed",
                                    tint = GoldAccent
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FeedStatChip(
                            label = "Live Approved",
                            value = "${liveOnlyAlerts.size}",
                            color = EmeraldGreen,
                            modifier = Modifier.weight(1f)
                        )
                        FeedStatChip(
                            label = "Past Records",
                            value = "${historicalEntries.size}",
                            color = ElectricBlue,
                            modifier = Modifier.weight(1f)
                        )
                        FeedStatChip(
                            label = "Total Scrolling",
                            value = "${combinedAlerts.size}",
                            color = GoldAccent,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(DeepObsidian)
                            .border(1.dp, BorderColor, RoundedCornerShape(10.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Show Alert Scroll on User Dashboard",
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (showTicker) {
                                    "Visible between Balance Card and Daily Drop."
                                } else {
                                    "Currently hidden from user dashboards."
                                },
                                color = DarkGreyText,
                                fontSize = 10.sp
                            )
                        }
                        Switch(
                            checked = showTicker,
                            onCheckedChange = { viewModel.setDashboardWithdrawalTickerEnabled(it) },
                            modifier = Modifier.testTag("admin_withdrawal_ticker_visibility_switch"),
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = DeepObsidian,
                                checkedTrackColor = EmeraldGreen,
                                uncheckedThumbColor = DarkGreyText,
                                uncheckedTrackColor = DarkSlateCard
                            )
                        )
                    }

                    if (combinedAlerts.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "LIVE USER DASHBOARD PREVIEW",
                                color = DarkGreyText,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.8.sp
                            )
                            WithdrawalAlertTicker(alerts = combinedAlerts)
                        }
                    }
                }
            }
        }

        // 2. Interactive Past Withdrawal Entry Table Card
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
                border = BorderStroke(1.dp, GoldAccent.copy(alpha = 0.4f)),
                shape = RoundedCornerShape(14.dp)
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
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "ADD PAST WITHDRAWAL RECORDS (TABLE)",
                                color = GoldAccent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 0.8.sp
                            )
                            Text(
                                text = "Enter old members' username and USD amount withdrawn. Usernames are auto-masked (e.g. @us***) on the scroll.",
                                color = DarkGreyText,
                                fontSize = 11.sp
                            )
                        }
                        OutlinedButton(
                            onClick = { showBulkPasteDialog = true },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("admin_bulk_paste_withdrawals_btn"),
                            shape = RoundedCornerShape(9.dp),
                            border = BorderStroke(1.dp, ElectricBlue.copy(alpha = 0.6f))
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.PlaylistAdd,
                                contentDescription = null,
                                tint = ElectricBlue,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Bulk Paste", color = ElectricBlue, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    // Table Header
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(DeepObsidian)
                            .border(1.dp, BorderColor, RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "#",
                            color = GoldAccent,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.width(22.dp)
                        )
                        Text(
                            text = "USERNAME",
                            color = GoldAccent,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.weight(1.25f)
                        )
                        Text(
                            text = "AMOUNT ($)",
                            color = GoldAccent,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(36.dp))
                    }

                    // Editable Draft Rows
                    draftRows.forEachIndexed { idx, row ->
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "${idx + 1}",
                                    color = SilverGray,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace,
                                    modifier = Modifier.width(22.dp)
                                )
                                OutlinedTextField(
                                    value = row.username,
                                    onValueChange = { input ->
                                        draftRows = draftRows.map {
                                            if (it.rowKey == row.rowKey) it.copy(username = input) else it
                                        }
                                    },
                                    placeholder = { Text("username", fontSize = 11.sp) },
                                    singleLine = true,
                                    modifier = Modifier
                                        .weight(1.25f)
                                        .testTag("admin_past_row_user_$idx"),
                                    colors = feedFieldColors()
                                )
                                OutlinedTextField(
                                    value = row.amountText,
                                    onValueChange = { raw ->
                                        val clean = raw.filter { it.isDigit() || it == '.' }
                                        draftRows = draftRows.map {
                                            if (it.rowKey == row.rowKey) it.copy(amountText = clean) else it
                                        }
                                    },
                                    placeholder = { Text("7.42", fontSize = 11.sp) },
                                    prefix = { Text("$", color = EmeraldGreen, fontSize = 12.sp, fontWeight = FontWeight.Bold) },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    singleLine = true,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("admin_past_row_amount_$idx"),
                                    colors = feedFieldColors()
                                )
                                IconButton(
                                    onClick = {
                                        if (draftRows.size > 1) {
                                            draftRows = draftRows.filterNot { it.rowKey == row.rowKey }
                                        } else {
                                            draftRows = listOf(HistoricalDraftRow(rowKey = row.rowKey))
                                        }
                                    },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("admin_past_row_remove_$idx")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.RemoveCircleOutline,
                                        contentDescription = "Remove table row ${idx + 1}",
                                        tint = LossRed.copy(alpha = 0.8f),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            val previewAmt = row.amountText.toDoubleOrNull()
                            if (row.username.isNotBlank() && previewAmt != null && previewAmt > 0.0) {
                                Text(
                                    text = "Preview: ${WithdrawalAlertCodec.maskUsername(row.username)} withdrew ${WithdrawalAlertCodec.formatWithdrawalAmount(previewAmt)}",
                                    color = EmeraldGreen.copy(alpha = 0.9f),
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace,
                                    modifier = Modifier.padding(start = 28.dp)
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                draftRows = draftRows + HistoricalDraftRow(rowKey = nextRowKey++)
                            },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("admin_past_table_add_row_btn"),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, GoldAccent.copy(alpha = 0.6f))
                        ) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = null,
                                tint = GoldAccent,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Add Row", color = GoldAccent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }

                        Button(
                            onClick = {
                                val parsedRows = draftRows.mapNotNull { r ->
                                    val cleanUser = r.username.trim().removePrefix("@").trim()
                                    val amt = r.amountText.toDoubleOrNull()
                                    if (cleanUser.isNotBlank() && amt != null && amt > 0.0) {
                                        cleanUser to amt
                                    } else null
                                }
                                viewModel.addHistoricalWithdrawalRows(parsedRows) {
                                    val baseKey = nextRowKey
                                    nextRowKey += 3
                                    draftRows = listOf(
                                        HistoricalDraftRow(rowKey = baseKey),
                                        HistoricalDraftRow(rowKey = baseKey + 1),
                                        HistoricalDraftRow(rowKey = baseKey + 2)
                                    )
                                }
                            },
                            modifier = Modifier
                                .weight(1.4f)
                                .heightIn(min = 48.dp)
                                .testTag("admin_past_table_save_btn"),
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = EmeraldGreen)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Save,
                                contentDescription = null,
                                tint = DeepObsidian,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "SAVE TO SCROLL",
                                color = DeepObsidian,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }
                }
            }
        }

        // 3. Saved Past Withdrawal Records Table
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
                border = BorderStroke(1.dp, BorderColor),
                shape = RoundedCornerShape(14.dp)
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
                        Text(
                            text = "SAVED PAST RECORDS TABLE (${historicalEntries.size})",
                            color = ElectricBlue,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.8.sp
                        )
                        if (historicalEntries.isNotEmpty()) {
                            TextButton(
                                onClick = { showClearConfirmDialog = true },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("admin_clear_historical_withdrawals_btn")
                            ) {
                                Text("Clear All", color = LossRed, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    if (historicalEntries.isNotEmpty()) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text("Filter saved table by username...", fontSize = 12.sp) },
                            leadingIcon = {
                                Icon(Icons.Default.Search, contentDescription = null, tint = GoldAccent)
                            },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("admin_historical_search_input"),
                            colors = feedFieldColors()
                        )
                    }

                    if (filteredHistorical.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(DeepObsidian)
                                .border(1.dp, BorderColor, RoundedCornerShape(10.dp))
                                .padding(20.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (historicalEntries.isEmpty()) {
                                    "No past withdrawal records saved yet. Use the input table above to add records."
                                } else {
                                    "No past records match \"$searchQuery\"."
                                },
                                color = DarkGreyText,
                                fontSize = 11.sp
                            )
                        }
                    } else {
                        // Table Column Header
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(DeepObsidian)
                                .border(1.dp, BorderColor, RoundedCornerShape(8.dp))
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("USER", color = GoldAccent, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f))
                            Text("MASKED", color = GoldAccent, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(0.9f))
                            Text("AMOUNT", color = GoldAccent, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(0.8f))
                            Text("ACTION", color = GoldAccent, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.width(88.dp))
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            filteredHistorical.forEach { entry ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(DeepObsidian)
                                        .border(1.dp, BorderColor.copy(alpha = 0.7f), RoundedCornerShape(9.dp))
                                        .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
                                        .testTag("admin_saved_historical_row_${entry.id}"),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "@${entry.username}",
                                        color = Color.White,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = entry.maskedUsername,
                                        color = SilverGray,
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(0.9f)
                                    )
                                    Text(
                                        text = WithdrawalAlertCodec.formatWithdrawalAmount(entry.amount),
                                        color = EmeraldGreen,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.Monospace,
                                        modifier = Modifier.weight(0.8f)
                                    )
                                    Row(
                                        modifier = Modifier.width(88.dp),
                                        horizontalArrangement = Arrangement.End
                                    ) {
                                        IconButton(
                                            onClick = { editingEntry = entry },
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .testTag("admin_edit_historical_${entry.id}")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Edit,
                                                contentDescription = "Edit ${entry.username}",
                                                tint = ElectricBlue,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                        IconButton(
                                            onClick = { viewModel.deleteHistoricalWithdrawalEntry(entry.id) },
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .testTag("admin_delete_historical_${entry.id}")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Delete,
                                                contentDescription = "Delete ${entry.username}",
                                                tint = LossRed,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 4. Automatic Live In-App Approved Withdrawals Section
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
                border = BorderStroke(1.dp, BorderColor),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "LIVE IN-APP APPROVED WITHDRAWALS (${liveOnlyAlerts.size})",
                        color = EmeraldGreen,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.8.sp
                    )
                    Text(
                        text = "Automatically added whenever an in-app user withdrawal is approved.",
                        color = DarkGreyText,
                        fontSize = 11.sp
                    )
                    if (liveOnlyAlerts.isEmpty()) {
                        Text(
                            text = "No approved in-app withdrawals recorded yet.",
                            color = DarkGreyText,
                            fontSize = 11.sp
                        )
                    } else {
                        liveOnlyAlerts.take(25).forEach { live ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(DeepObsidian)
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${WithdrawalAlertCodec.maskUsername(live.maskedUsername)} withdrew",
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace
                                )
                                Text(
                                    text = WithdrawalAlertCodec.formatWithdrawalAmount(live.amount),
                                    color = EmeraldGreen,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Bulk Paste Dialog
    if (showBulkPasteDialog) {
        val parsedPreview = remember(bulkPasteText) {
            WithdrawalAlertCodec.parseBulkLines(bulkPasteText)
        }
        Dialog(
            onDismissRequest = { showBulkPasteDialog = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth(0.92f)
                    .widthIn(max = 520.dp),
                shape = RoundedCornerShape(16.dp),
                color = DarkSlateCard,
                border = BorderStroke(1.dp, ElectricBlue.copy(alpha = 0.45f))
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "BULK PASTE PAST RECORDS",
                        color = GoldAccent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.sp
                    )
                    Text(
                        text = "Enter one record per line as: username, amount\nExample:\nalex99, 7.42\nmary_k, 15.00",
                        color = DarkGreyText,
                        fontSize = 11.sp
                    )
                    OutlinedTextField(
                        value = bulkPasteText,
                        onValueChange = { bulkPasteText = it },
                        minLines = 5,
                        maxLines = 10,
                        placeholder = { Text("alex99, 7.42\njohn_d, 14.50", fontSize = 12.sp) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("admin_bulk_paste_input"),
                        colors = feedFieldColors()
                    )
                    Text(
                        text = "Detected ${parsedPreview.size} valid row(s)",
                        color = if (parsedPreview.isNotEmpty()) EmeraldGreen else DarkGreyText,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { showBulkPasteDialog = false },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                        ) {
                            Text("Cancel", color = Color.White)
                        }
                        Button(
                            onClick = {
                                viewModel.addHistoricalWithdrawalRows(parsedPreview) {
                                    bulkPasteText = ""
                                    showBulkPasteDialog = false
                                }
                            },
                            enabled = parsedPreview.isNotEmpty(),
                            modifier = Modifier
                                .weight(1.3f)
                                .heightIn(min = 48.dp)
                                .testTag("admin_bulk_paste_save_btn"),
                            colors = ButtonDefaults.buttonColors(containerColor = EmeraldGreen)
                        ) {
                            Text("Import ${parsedPreview.size} Rows", color = DeepObsidian, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }

    // Edit Row Dialog
    editingEntry?.let { target ->
        var editUser by remember(target.id) { mutableStateOf(target.username) }
        var editAmount by remember(target.id) { mutableStateOf(String.format(Locale.US, "%.2f", target.amount)) }

        AlertDialog(
            onDismissRequest = { editingEntry = null },
            containerColor = DarkSlateCard,
            title = {
                Text("Edit Past Record", color = Color.White, fontWeight = FontWeight.Bold)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = editUser,
                        onValueChange = { editUser = it },
                        label = { Text("Username", fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        colors = feedFieldColors()
                    )
                    OutlinedTextField(
                        value = editAmount,
                        onValueChange = { raw -> editAmount = raw.filter { it.isDigit() || it == '.' } },
                        label = { Text("Amount ($ USD)", fontSize = 12.sp) },
                        prefix = { Text("$", color = EmeraldGreen, fontWeight = FontWeight.Bold) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        colors = feedFieldColors()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val amt = editAmount.toDoubleOrNull() ?: 0.0
                        viewModel.updateHistoricalWithdrawalEntry(target.id, editUser, amt) {
                            editingEntry = null
                        }
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldGreen)
                ) {
                    Text("Save", color = DeepObsidian, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { editingEntry = null },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Cancel", color = DarkGreyText)
                }
            }
        )
    }

    if (showClearConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showClearConfirmDialog = false },
            containerColor = DarkSlateCard,
            title = {
                Text("Clear All Past Records?", color = Color.White, fontWeight = FontWeight.Bold)
            },
            text = {
                Text(
                    "This removes all ${historicalEntries.size} manually entered past withdrawal records from the table and user dashboard scroll. Live approved withdrawals will remain.",
                    color = DarkGreyText,
                    fontSize = 12.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.clearAllHistoricalWithdrawals()
                        showClearConfirmDialog = false
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = LossRed)
                ) {
                    Text("Clear All", color = Color.White, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showClearConfirmDialog = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Cancel", color = DarkGreyText)
                }
            }
        )
    }
}

@Composable
private fun FeedStatChip(
    label: String,
    value: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(9.dp))
            .background(DeepObsidian)
            .border(1.dp, BorderColor, RoundedCornerShape(9.dp))
            .padding(horizontal = 8.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(text = value, color = color, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
        Text(text = label, color = DarkGreyText, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun feedFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = Color.White,
    unfocusedTextColor = Color.White,
    focusedBorderColor = GoldAccent,
    unfocusedBorderColor = BorderColor,
    focusedLabelColor = GoldAccent,
    unfocusedLabelColor = DarkGreyText,
    focusedContainerColor = DeepObsidian,
    unfocusedContainerColor = DeepObsidian
)
