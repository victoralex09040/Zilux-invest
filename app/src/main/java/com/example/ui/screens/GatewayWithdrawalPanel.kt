package com.example.ui.screens

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.ExternalPaymentGatewayConfig
import com.example.data.ExternalWithdrawalStatus
import com.example.data.InvestmentTransaction
import com.example.data.WithdrawalResponse
import com.example.data.WithdrawalStatusResponse
import com.example.ui.GatewayWithdrawalUiState
import com.example.ui.theme.BorderColor
import com.example.ui.theme.DarkGreyText
import com.example.ui.theme.DarkSlateCard
import com.example.ui.theme.DeepObsidian
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.EmeraldGreen
import com.example.ui.theme.GoldAccent
import com.example.ui.theme.LossRed
import com.example.ui.theme.SilverGray
import kotlinx.coroutines.delay
import java.util.Locale

private fun withdrawalStatusAccentColor(status: ExternalWithdrawalStatus): Color {
    return when (status) {
        ExternalWithdrawalStatus.PENDING_REVIEW -> GoldAccent
        ExternalWithdrawalStatus.PROCESSING -> ElectricBlue
        ExternalWithdrawalStatus.APPROVED -> EmeraldGreen
        ExternalWithdrawalStatus.REJECTED,
        ExternalWithdrawalStatus.FAILED -> LossRed
    }
}

private fun resolveTxGatewayStatus(tx: InvestmentTransaction): ExternalWithdrawalStatus {
    return when (tx.planId.trim().uppercase(Locale.US)) {
        "GATEWAY_PROCESSING" -> ExternalWithdrawalStatus.PROCESSING
        "GATEWAY_APPROVED" -> ExternalWithdrawalStatus.APPROVED
        "GATEWAY_REJECTED" -> ExternalWithdrawalStatus.REJECTED
        "GATEWAY_FAILED" -> ExternalWithdrawalStatus.FAILED
        "GATEWAY_PENDING_REVIEW" -> ExternalWithdrawalStatus.PENDING_REVIEW
        else -> when (tx.status.trim().uppercase(Locale.US)) {
            "APPROVED" -> ExternalWithdrawalStatus.APPROVED
            "REJECTED" -> ExternalWithdrawalStatus.REJECTED
            else -> ExternalWithdrawalStatus.PENDING_REVIEW
        }
    }
}

@Composable
fun GatewayWithdrawalStatusPanel(
    gwState: GatewayWithdrawalUiState,
    userTransactions: List<InvestmentTransaction>,
    canRetryLastAttempt: Boolean,
    onRetrySameKey: (String) -> Unit,
    onStartFreshAttempt: () -> Unit,
    onRefreshStatus: (withdrawalId: String, showFeedback: Boolean) -> Unit,
    onViewReceipt: ((WithdrawalResponse, WithdrawalStatusResponse?) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        when (gwState) {
            is GatewayWithdrawalUiState.Submitting -> {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("wth_submitting_card"),
                    colors = CardDefaults.cardColors(containerColor = DeepObsidian),
                    border = BorderStroke(1.dp, EmeraldGreen.copy(alpha = 0.55f)),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            color = EmeraldGreen,
                            strokeWidth = 2.5.dp
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "DISPATCHING TO ZLX PAY GATEWAY...",
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Text(
                                text = "Idempotency Key: ${gwState.idempotencyKey.take(8)}… (safe retry active)",
                                color = SilverGray,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                }
            }

            is GatewayWithdrawalUiState.Error -> {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("wth_error_card"),
                    colors = CardDefaults.cardColors(containerColor = LossRed.copy(alpha = 0.08f)),
                    border = BorderStroke(1.dp, LossRed.copy(alpha = 0.65f)),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = "Withdrawal error",
                                tint = LossRed,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = if (gwState.isConflict409) {
                                    "IDEMPOTENCY CONFLICT (HTTP 409)"
                                } else {
                                    "WITHDRAWAL GATEWAY ERROR"
                                },
                                color = LossRed,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                        Text(
                            text = gwState.message,
                            color = Color.White,
                            fontSize = 11.sp,
                            lineHeight = 16.sp
                        )
                        if (gwState.isConflict409) {
                            Text(
                                text = "This idempotency key was previously used with different details. Generate a fresh key for your new withdrawal parameters.",
                                color = SilverGray,
                                fontSize = 10.sp,
                                lineHeight = 14.sp
                            )
                            Button(
                                onClick = onStartFreshAttempt,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("wth_new_attempt_btn"),
                                colors = ButtonDefaults.buttonColors(containerColor = GoldAccent),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(
                                    text = "START FRESH ATTEMPT (NEW KEY)",
                                    color = DeepObsidian,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (canRetryLastAttempt) {
                                    Button(
                                        onClick = { onRetrySameKey(gwState.idempotencyKey) },
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("wth_retry_same_key_btn"),
                                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldGreen),
                                        shape = RoundedCornerShape(10.dp)
                                    ) {
                                        Text(
                                            text = "RETRY SAME REQUEST",
                                            color = DeepObsidian,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.ExtraBold
                                        )
                                    }
                                }
                                OutlinedButton(
                                    onClick = onStartFreshAttempt,
                                    modifier = Modifier
                                        .weight(if (canRetryLastAttempt) 0.7f else 1f)
                                        .height(48.dp)
                                        .testTag("wth_dismiss_error_btn"),
                                    border = BorderStroke(1.dp, BorderColor),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text(
                                        text = "DISMISS",
                                        color = SilverGray,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            }

            is GatewayWithdrawalUiState.Submitted -> {
                val res = gwState.response
                val statusObj = gwState.statusResponse
                val liveStatus = statusObj?.status ?: res.status
                val accent = withdrawalStatusAccentColor(liveStatus)
                val payoutRef = statusObj?.payoutReference?.trim()?.takeIf { it.isNotBlank() }
                val rejectionReason = statusObj?.rejectionReason?.trim()?.takeIf { it.isNotBlank() }
                val localAmt = statusObj?.localCurrencyAmount?.takeIf { it > 0.0 } ?: res.localCurrencyAmount
                val localCode = statusObj?.localCurrencyCode?.takeIf { it.isNotBlank() } ?: res.localCurrencyCode
                val netUsd = statusObj?.netDollarAmount?.takeIf { it > 0.0 } ?: res.netDollarAmount
                val channel = statusObj?.channel?.takeIf { it.isNotBlank() } ?: res.channel
                val updatedAt = statusObj?.updatedAt ?: res.updatedAt

                // Auto-poll live status while non-terminal
                LaunchedEffect(res.withdrawalId, liveStatus) {
                    while (!liveStatus.isTerminal) {
                        delay(ExternalPaymentGatewayConfig.POLL_INTERVAL_MS)
                        onRefreshStatus(res.withdrawalId, false)
                    }
                }

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("wth_live_status_card"),
                    colors = CardDefaults.cardColors(containerColor = DeepObsidian),
                    border = BorderStroke(1.5.dp, accent.copy(alpha = 0.65f)),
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
                                    text = "LIVE GATEWAY WITHDRAWAL",
                                    color = SilverGray,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = 0.6.sp
                                )
                                Text(
                                    text = "$channel • ${if (res.isAuto) "Auto Pilot" else "Manual"}",
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(accent.copy(alpha = 0.16f))
                                    .border(1.dp, accent, RoundedCornerShape(8.dp))
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = liveStatus.name,
                                    color = accent,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        }

                        // Progress bar: Pending Review -> Processing -> Terminal
                        val stageIndex = when (liveStatus) {
                            ExternalWithdrawalStatus.PENDING_REVIEW -> 0
                            ExternalWithdrawalStatus.PROCESSING -> 1
                            ExternalWithdrawalStatus.APPROVED,
                            ExternalWithdrawalStatus.REJECTED,
                            ExternalWithdrawalStatus.FAILED -> 2
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val labels = listOf(
                                "Pending Review",
                                "Processing",
                                when (liveStatus) {
                                    ExternalWithdrawalStatus.REJECTED -> "Rejected"
                                    ExternalWithdrawalStatus.FAILED -> "Failed"
                                    else -> "Approved"
                                }
                            )
                            labels.forEachIndexed { idx, label ->
                                val reached = idx <= stageIndex
                                val stepColor = when {
                                    idx == stageIndex -> accent
                                    reached -> EmeraldGreen
                                    else -> BorderColor
                                }
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(5.dp)
                                            .clip(RoundedCornerShape(3.dp))
                                            .background(if (reached) stepColor else BorderColor)
                                    )
                                    Text(
                                        text = label,
                                        color = if (reached) stepColor else DarkGreyText,
                                        fontSize = 9.sp,
                                        fontWeight = if (reached) FontWeight.ExtraBold else FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        HorizontalDivider(color = BorderColor.copy(alpha = 0.5f))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Withdrawal ID", color = DarkGreyText, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                Text(
                                    text = res.withdrawalId,
                                    color = GoldAccent,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontFamily = FontFamily.Monospace,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(
                                onClick = {
                                    clipboard.setText(AnnotatedString(res.withdrawalId))
                                    Toast.makeText(context, "Withdrawal ID copied", Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ContentCopy,
                                    contentDescription = "Copy withdrawal ID",
                                    tint = GoldAccent,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Net Payout:", color = SilverGray, fontSize = 11.sp)
                            Text(
                                text = "$${String.format(Locale.US, "%,.2f", netUsd)} -> ${String.format(Locale.US, "%,.2f", localAmt)} $localCode",
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                        }

                        if (!updatedAt.isNullOrBlank()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Last Updated:", color = SilverGray, fontSize = 10.sp)
                                Text(updatedAt, color = DarkGreyText, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                            }
                        }

                        if (payoutRef != null) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(EmeraldGreen.copy(alpha = 0.1f))
                                    .border(1.dp, EmeraldGreen.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("PAYOUT REFERENCE", color = EmeraldGreen, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold)
                                    Text(
                                        text = payoutRef,
                                        color = Color.White,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.Monospace
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        clipboard.setText(AnnotatedString(payoutRef))
                                        Toast.makeText(context, "Payout reference copied", Toast.LENGTH_SHORT).show()
                                    },
                                    modifier = Modifier.size(40.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.CheckCircle,
                                        contentDescription = "Copy payout reference",
                                        tint = EmeraldGreen,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }

                        if (rejectionReason != null) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(LossRed.copy(alpha = 0.1f))
                                    .border(1.dp, LossRed.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                                    .padding(10.dp)
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text("REJECTION / FAILURE REASON", color = LossRed, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold)
                                    Text(
                                        text = rejectionReason,
                                        color = Color.White,
                                        fontSize = 11.sp
                                    )
                                    if (liveStatus.isFailureOrRejected) {
                                        Text(
                                            text = "Funds are automatically refunded to your cash wallet balance.",
                                            color = SilverGray,
                                            fontSize = 10.sp
                                        )
                                    }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { onRefreshStatus(res.withdrawalId, true) },
                                enabled = !gwState.isRefreshingStatus,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("wth_refresh_status_btn"),
                                border = BorderStroke(1.dp, accent.copy(alpha = 0.7f)),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                if (gwState.isRefreshingStatus) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(14.dp),
                                        color = accent,
                                        strokeWidth = 2.dp
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                } else {
                                    Icon(
                                        imageVector = Icons.Default.Refresh,
                                        contentDescription = "Refresh status",
                                        tint = accent,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                }
                                Text(
                                    text = if (gwState.isRefreshingStatus) "CHECKING..." else "REFRESH STATUS",
                                    color = accent,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }

                            if (liveStatus.isTerminal) {
                                Button(
                                    onClick = onStartFreshAttempt,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("wth_reset_submitted_btn"),
                                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldGreen),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text(
                                        text = "NEW WITHDRAWAL",
                                        color = DeepObsidian,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                }
                            }
                        }

                        if (onViewReceipt != null) {
                            OutlinedButton(
                                onClick = { onViewReceipt(res, statusObj) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("wth_view_receipt_btn"),
                                border = BorderStroke(1.dp, GoldAccent.copy(alpha = 0.7f)),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ReceiptLong,
                                    contentDescription = "View withdrawal receipt",
                                    tint = GoldAccent,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "VIEW WITHDRAWAL RECEIPT",
                                    color = GoldAccent,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                        }
                    }
                }
            }

            GatewayWithdrawalUiState.Idle -> Unit
        }

        // Show recent gateway-tracked withdrawals persisted in Room so users can re-check after app restart
        val activeOrRecentGatewayTxs = remember(userTransactions, gwState) {
            val activeSubmittedId = (gwState as? GatewayWithdrawalUiState.Submitted)?.response?.withdrawalId
            userTransactions
                .filter {
                    it.type == "WITHDRAWAL" &&
                        !it.paymentTransactionId.isNullOrBlank() &&
                        it.paymentTransactionId != activeSubmittedId
                }
                .sortedByDescending { it.timestamp }
                .take(3)
        }

        if (activeOrRecentGatewayTxs.isNotEmpty()) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("wth_recent_gateway_list"),
                colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
                border = BorderStroke(1.dp, BorderColor),
                shape = RoundedCornerShape(12.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "RECENT GATEWAY WITHDRAWALS",
                        color = SilverGray,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.6.sp
                    )
                    activeOrRecentGatewayTxs.forEach { tx ->
                        val wId = tx.paymentTransactionId ?: return@forEach
                        val resolvedStatus = resolveTxGatewayStatus(tx)
                        val accent = withdrawalStatusAccentColor(resolvedStatus)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(DeepObsidian)
                                .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "$${String.format(Locale.US, "%,.2f", tx.totalAmount)} • ${resolvedStatus.displayLabel}",
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "ID: $wId",
                                    color = accent,
                                    fontSize = 9.sp,
                                    fontFamily = FontFamily.Monospace,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (!tx.adminAccountNumber.isNullOrBlank()) {
                                    Text(
                                        text = "Payout Ref: ${tx.adminAccountNumber}",
                                        color = EmeraldGreen,
                                        fontSize = 9.sp,
                                        fontFamily = FontFamily.Monospace,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            OutlinedButton(
                                onClick = { onRefreshStatus(wId, true) },
                                modifier = Modifier
                                    .height(40.dp)
                                    .testTag("wth_recent_check_$wId"),
                                border = BorderStroke(1.dp, accent.copy(alpha = 0.7f)),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(
                                    text = "CHECK",
                                    color = accent,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
