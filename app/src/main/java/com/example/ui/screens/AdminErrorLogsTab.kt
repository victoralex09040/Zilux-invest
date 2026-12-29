package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.diagnostics.AppErrorLog
import com.example.diagnostics.AppErrorLogger
import com.example.diagnostics.ErrorCategory
import com.example.ui.InvestmentViewModel
import com.example.ui.theme.BorderColor
import com.example.ui.theme.DarkGreyText
import com.example.ui.theme.DarkSlateCard
import com.example.ui.theme.DeepObsidian
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.EmeraldGreen
import com.example.ui.theme.GoldAccent
import com.example.ui.theme.LossRed

private val LogAmber = Color(0xFFFFB300)

@Composable
fun AdminErrorLogsTab(viewModel: InvestmentViewModel) {
    val logs by viewModel.appErrorLogs.collectAsState()
    val clipboard = LocalClipboardManager.current

    var selectedFilter by remember { mutableStateOf("UNRESOLVED") }
    var searchQuery by remember { mutableStateOf("") }
    var isRefreshing by remember { mutableStateOf(false) }
    var inspectedErrorId by remember { mutableStateOf<String?>(null) }
    var copiedBannerId by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        viewModel.syncAdminErrorLogsFromCloud()
    }

    val unresolvedCount = remember(logs) { logs.count { !it.isResolved } }
    val crashCount = remember(logs) { logs.count { it.isFatal && !it.isResolved } }
    val resolvedCount = remember(logs) { logs.count { it.isResolved } }

    val filtered = remember(logs, selectedFilter, searchQuery) {
        val base = when (selectedFilter) {
            "UNRESOLVED" -> logs.filter { !it.isResolved }
            "CRASH" -> logs.filter { it.isFatal || it.category == ErrorCategory.CRASH.code || it.category == ErrorCategory.STARTUP.code }
            "NETWORK" -> logs.filter { it.category == ErrorCategory.NETWORK_SYNC.code }
            "RESOLVED" -> logs.filter { it.isResolved }
            else -> logs
        }
        val q = searchQuery.trim().lowercase()
        if (q.isBlank()) base
        else base.filter {
            it.errorId.lowercase().contains(q) ||
                it.username.lowercase().contains(q) ||
                it.screenOrSource.lowercase().contains(q) ||
                it.technicalTitle.lowercase().contains(q) ||
                it.rawMessage.lowercase().contains(q)
        }
    }

    val inspectedLog = remember(logs, inspectedErrorId) {
        inspectedErrorId?.let { id -> logs.firstOrNull { it.errorId == id } }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 680.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Summary strip + Actions
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
            border = BorderStroke(
                1.dp,
                if (unresolvedCount > 0) LossRed.copy(alpha = 0.45f) else BorderColor
            ),
            shape = RoundedCornerShape(12.dp)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "DIAGNOSTICS & ERROR LOGS",
                            color = GoldAccent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 1.sp
                        )
                        Text(
                            text = "Errors are hidden from users and logged here automatically for debugging.",
                            color = DarkGreyText,
                            fontSize = 11.sp
                        )
                    }
                    IconButton(
                        onClick = {
                            isRefreshing = true
                            viewModel.syncAdminErrorLogsFromCloud(showTimeoutFeedback = true) {
                                isRefreshing = false
                            }
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("admin_error_logs_refresh_btn")
                    ) {
                        if (isRefreshing) {
                            CircularProgressIndicator(
                                color = GoldAccent,
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Sync error logs from cloud",
                                tint = GoldAccent
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ErrorMetricPill(
                        label = "Open Issues",
                        value = "$unresolvedCount",
                        color = if (unresolvedCount > 0) LossRed else EmeraldGreen,
                        modifier = Modifier.weight(1f)
                    )
                    ErrorMetricPill(
                        label = "Fatal / Startup",
                        value = "$crashCount",
                        color = if (crashCount > 0) LogAmber else DarkGreyText,
                        modifier = Modifier.weight(1f)
                    )
                    ErrorMetricPill(
                        label = "Total Logged",
                        value = "${logs.size}",
                        color = ElectricBlue,
                        modifier = Modifier.weight(1f)
                    )
                }

                if (resolvedCount > 0) {
                    OutlinedButton(
                        onClick = { viewModel.clearResolvedAppErrorLogs() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("admin_clear_resolved_errors_btn"),
                        shape = RoundedCornerShape(9.dp),
                        border = BorderStroke(1.dp, BorderColor)
                    ) {
                        Icon(
                            imageVector = Icons.Default.DeleteSweep,
                            contentDescription = null,
                            tint = DarkGreyText,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Clear Resolved Logs ($resolvedCount)",
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        // Search input
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("Search by Ref ID (ERR-...), @user, screen, or error...", fontSize = 12.sp) },
            leadingIcon = {
                Icon(Icons.Default.Search, contentDescription = null, tint = GoldAccent)
            },
            trailingIcon = {
                if (searchQuery.isNotBlank()) {
                    IconButton(
                        onClick = { searchQuery = "" },
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Clear search", tint = DarkGreyText)
                    }
                }
            },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("admin_error_logs_search"),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                focusedBorderColor = GoldAccent,
                unfocusedBorderColor = BorderColor,
                focusedContainerColor = DeepObsidian,
                unfocusedContainerColor = DeepObsidian
            )
        )

        // Filter strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val filters = listOf(
                "UNRESOLVED" to "Open ($unresolvedCount)",
                "ALL" to "All (${logs.size})",
                "CRASH" to "Fatal / Startup",
                "NETWORK" to "Network / Sync",
                "RESOLVED" to "Resolved ($resolvedCount)"
            )
            filters.forEach { (code, label) ->
                val isSel = selectedFilter == code
                FilterChip(
                    selected = isSel,
                    onClick = { selectedFilter = code },
                    label = {
                        Text(
                            text = label,
                            fontSize = 11.sp,
                            fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = GoldAccent,
                        selectedLabelColor = DeepObsidian,
                        containerColor = DarkSlateCard,
                        labelColor = Color.White
                    )
                )
            }
        }

        if (filtered.isEmpty()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
                border = BorderStroke(1.dp, BorderColor)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.VerifiedUser,
                        contentDescription = null,
                        tint = EmeraldGreen,
                        modifier = Modifier.size(34.dp)
                    )
                    Text(
                        text = "No Matching Error Logs",
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Any startup crash or unexpected runtime error encountered by users will appear here with copyable diagnostics.",
                        color = DarkGreyText,
                        fontSize = 11.sp
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                items(filtered, key = { it.errorId }) { log ->
                    val cat = ErrorCategory.fromCode(log.category)
                    Card(
                        onClick = { inspectedErrorId = log.errorId },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("admin_error_card_${log.errorId}"),
                        colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
                        border = BorderStroke(
                            1.dp,
                            when {
                                log.isResolved -> EmeraldGreen.copy(alpha = 0.3f)
                                log.isFatal -> LossRed.copy(alpha = 0.55f)
                                else -> BorderColor
                            }
                        ),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = log.errorId,
                                        color = GoldAccent,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontFamily = FontFamily.Monospace
                                    )
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(ElectricBlue.copy(alpha = 0.16f))
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = cat.displayLabel,
                                            color = ElectricBlue,
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    if (log.isFatal) {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(5.dp))
                                                .background(LossRed.copy(alpha = 0.2f))
                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                        ) {
                                            Text(
                                                text = "FATAL",
                                                color = LossRed,
                                                fontSize = 9.sp,
                                                fontWeight = FontWeight.ExtraBold
                                            )
                                        }
                                    }
                                }

                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(
                                            if (log.isResolved) EmeraldGreen.copy(alpha = 0.16f)
                                            else LogAmber.copy(alpha = 0.16f)
                                        )
                                        .padding(horizontal = 7.dp, vertical = 3.dp)
                                ) {
                                    Text(
                                        text = if (log.isResolved) "RESOLVED" else "OPEN",
                                        color = if (log.isResolved) EmeraldGreen else LogAmber,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                }
                            }

                            Text(
                                text = log.technicalTitle,
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )

                            Text(
                                text = "@${log.username} • ${log.screenOrSource} • ${formatMissionTimestamp(log.timestamp)}",
                                color = DarkGreyText,
                                fontSize = 10.sp
                            )

                            Text(
                                text = "User saw: ${log.userFriendlyMessage}",
                                color = Color.White.copy(alpha = 0.78f),
                                fontSize = 11.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }

    inspectedLog?.let { target ->
        Dialog(
            onDismissRequest = { inspectedErrorId = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth(0.94f)
                    .widthIn(max = 600.dp)
                    .heightIn(max = 720.dp),
                shape = RoundedCornerShape(16.dp),
                color = DarkSlateCard,
                border = BorderStroke(1.dp, GoldAccent.copy(alpha = 0.45f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "ERROR DIAGNOSTIC DETAILS",
                                color = GoldAccent,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 1.sp
                            )
                            Text(
                                text = "${target.errorId} • ${ErrorCategory.fromCode(target.category).displayLabel}",
                                color = Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        IconButton(
                            onClick = { inspectedErrorId = null },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Close diagnostic dialog", tint = Color.White)
                        }
                    }

                    Text(
                        text = "User: @${target.username} | Source: ${target.screenOrSource}\nVersion: v${target.appVersion} | ${target.androidVersion} | ${target.deviceModel}\nLogged: ${formatMissionTimestamp(target.timestamp)}",
                        color = DarkGreyText,
                        fontSize = 11.sp
                    )

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(DeepObsidian)
                            .border(1.dp, BorderColor, RoundedCornerShape(10.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text("Message Shown to User (Sanitized)", color = EmeraldGreen, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        Text(target.userFriendlyMessage, color = Color.White, fontSize = 12.sp)
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(DeepObsidian)
                            .border(1.dp, LossRed.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text("Raw Technical Error", color = LossRed, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        Text(target.rawMessage.ifBlank { target.technicalTitle }, color = Color.White, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                    }

                    if (target.stackTrace.isNotBlank()) {
                        Text("STACK TRACE", color = DarkGreyText, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 220.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(DeepObsidian)
                                .border(1.dp, BorderColor, RoundedCornerShape(10.dp))
                                .verticalScroll(rememberScrollState())
                                .padding(10.dp)
                        ) {
                            Text(
                                text = target.stackTrace,
                                color = Color.White.copy(alpha = 0.85f),
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }

                    if (copiedBannerId == target.errorId) {
                        Text(
                            text = "Diagnostic report copied to clipboard!",
                            color = EmeraldGreen,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Button(
                        onClick = {
                            clipboard.setText(AnnotatedString(AppErrorLogger.formatDiagnosticSummary(target)))
                            copiedBannerId = target.errorId
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("admin_copy_error_report_btn"),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = GoldAccent)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ContentCopy,
                            contentDescription = null,
                            tint = DeepObsidian,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "COPY FULL DIAGNOSTIC REPORT",
                            color = DeepObsidian,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                viewModel.toggleAppErrorResolved(target.errorId, !target.isResolved)
                            },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("admin_resolve_error_btn"),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(
                                1.dp,
                                (if (target.isResolved) LogAmber else EmeraldGreen).copy(alpha = 0.7f)
                            )
                        ) {
                            Text(
                                text = if (target.isResolved) "Reopen" else "Mark Resolved",
                                color = if (target.isResolved) LogAmber else EmeraldGreen,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        OutlinedButton(
                            onClick = {
                                viewModel.deleteAppErrorLog(target.errorId)
                                inspectedErrorId = null
                            },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("admin_delete_error_btn"),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, LossRed.copy(alpha = 0.7f))
                        ) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = "Delete error log",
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

@Composable
private fun ErrorMetricPill(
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
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = value,
            color = color,
            fontSize = 15.sp,
            fontWeight = FontWeight.ExtraBold
        )
        Text(
            text = label,
            color = DarkGreyText,
            fontSize = 10.sp
        )
    }
}
