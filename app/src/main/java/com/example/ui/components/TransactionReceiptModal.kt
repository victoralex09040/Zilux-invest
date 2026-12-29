package com.example.ui.components

import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.ReportProblem
import androidx.compose.material.icons.filled.Share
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
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.data.DisputeStatus
import com.example.data.ReceiptCategory
import com.example.data.ReceiptCustomStampDrawable
import com.example.data.ReceiptStampStatus
import com.example.data.TransactionReceiptModel
import com.example.data.TransactionReport
import com.example.ui.screens.DisputeProgressTimeline
import com.example.ui.theme.CobaltInk
import com.example.ui.theme.CrimsonInk
import com.example.ui.theme.DeepEmeraldInk
import com.example.ui.theme.DeepObsidian
import com.example.ui.theme.GoldAccent
import com.example.ui.theme.GoldFoil
import com.example.ui.theme.GoldFoilWash
import com.example.ui.theme.GoldInkDark
import com.example.ui.theme.InkMuted
import com.example.ui.theme.InkObsidian
import com.example.ui.theme.IvoryBorder
import com.example.ui.theme.IvoryPaper
import com.example.ui.theme.WarmAmberInk
import com.example.ui.theme.WarmSandWell
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

fun receiptStampAccentColor(status: ReceiptStampStatus): Color = when (status) {
    ReceiptStampStatus.APPROVED,
    ReceiptStampStatus.SUCCESSFUL -> DeepEmeraldInk
    ReceiptStampStatus.PENDING,
    ReceiptStampStatus.PROCESSING,
    ReceiptStampStatus.EXPIRED -> WarmAmberInk
    ReceiptStampStatus.REJECTED,
    ReceiptStampStatus.FAILED,
    ReceiptStampStatus.CANCELLED -> CrimsonInk
}

@DrawableRes
fun customStampDrawableRes(stamp: ReceiptCustomStampDrawable): Int = when (stamp) {
    ReceiptCustomStampDrawable.DEPOSIT_CREDITED -> R.drawable.stamp_deposit_credited
    ReceiptCustomStampDrawable.DEPOSIT_PENDING -> R.drawable.stamp_deposit_pending
    ReceiptCustomStampDrawable.DEPOSIT_DECLINED -> R.drawable.stamp_deposit_declined
    ReceiptCustomStampDrawable.WITHDRAWAL_SUCCESSFUL -> R.drawable.stamp_withdrawal_successful
    ReceiptCustomStampDrawable.WITHDRAWAL_PENDING -> R.drawable.stamp_withdrawal_pending
    ReceiptCustomStampDrawable.WITHDRAWAL_DECLINED -> R.drawable.stamp_withdrawal_declined
}

private fun disputeInkOnIvory(status: DisputeStatus): Color = when (status) {
    DisputeStatus.LOGGED -> WarmAmberInk
    DisputeStatus.UNDER_REVIEW -> CobaltInk
    DisputeStatus.PROCESSED -> GoldInkDark
    DisputeStatus.DISPUTE_COMPLETED -> DeepEmeraldInk
}

/**
 * Reusable overlay modal displaying a high-contrast bespoke Ivory Parchment Zelox receipt
 * inside a deep obsidian scrim, integrating the 6 custom transparent Zelox ink seals
 * (or a high-contrast text seal fallback for general non-credit entries) with a physical
 * roll-over & punch impact animation. Users opt out cleanly via the X close button.
 */
@Composable
fun TransactionReceiptModal(
    receipt: TransactionReceiptModel,
    onDismiss: () -> Unit,
    existingReport: TransactionReport? = null,
    onReportClick: (() -> Unit)? = null,
    onViewInReportsTab: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val cardScale = remember(receipt.animationKey) { Animatable(0.92f) }
    val cardAlpha = remember(receipt.animationKey) { Animatable(0f) }

    LaunchedEffect(receipt.animationKey) {
        launch {
            cardAlpha.snapTo(0f)
            cardAlpha.animateTo(1f, animationSpec = tween(durationMillis = 160))
        }
        launch {
            cardScale.snapTo(0.92f)
            cardScale.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = 0.8f,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(DeepObsidian.copy(alpha = 0.84f))
                .padding(horizontal = 16.dp, vertical = 20.dp),
            contentAlignment = Alignment.Center
        ) {
            TransactionReceiptCard(
                receipt = receipt,
                onDismiss = onDismiss,
                existingReport = existingReport,
                onReportClick = onReportClick,
                onViewInReportsTab = onViewInReportsTab,
                modifier = modifier
                    .fillMaxWidth()
                    .widthIn(max = 480.dp)
                    .graphicsLayer {
                        scaleX = cardScale.value
                        scaleY = cardScale.value
                        alpha = cardAlpha.value
                    }
            )
        }
    }
}

@Composable
fun TransactionReceiptCard(
    receipt: TransactionReceiptModel,
    onDismiss: () -> Unit,
    existingReport: TransactionReport? = null,
    onReportClick: (() -> Unit)? = null,
    onViewInReportsTab: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val density = LocalDensity.current
    val coroutineScope = rememberCoroutineScope()

    var copiedJustNow by remember(receipt.referenceId) { mutableStateOf(false) }
    var isExportingImage by remember { mutableStateOf(false) }
    var isSharing by remember { mutableStateOf(false) }

    // Physical paper punch recoil synced with stamp impact (~510ms into modal lifecycle)
    val punchCardScale = remember(receipt.animationKey) { Animatable(1f) }
    val punchCardOffsetY = remember(receipt.animationKey) { Animatable(0f) }
    val punchDropPx = with(density) { 6.dp.toPx() }

    LaunchedEffect(receipt.animationKey) {
        punchCardScale.snapTo(1f)
        punchCardOffsetY.snapTo(0f)
        delay(505L)
        launch {
            punchCardScale.animateTo(0.968f, animationSpec = tween(durationMillis = 45))
            punchCardScale.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = 0.52f,
                    stiffness = 720f
                )
            )
        }
        launch {
            punchCardOffsetY.animateTo(punchDropPx, animationSpec = tween(durationMillis = 45))
            punchCardOffsetY.animateTo(
                targetValue = 0f,
                animationSpec = spring(
                    dampingRatio = 0.52f,
                    stiffness = 720f
                )
            )
        }
    }

    val statusInk = receiptStampAccentColor(receipt.stampStatus)
    val categoryAccent = when (receipt.category) {
        ReceiptCategory.DEPOSIT -> DeepEmeraldInk
        ReceiptCategory.WITHDRAWAL -> GoldInkDark
        ReceiptCategory.GENERAL -> InkObsidian
    }
    val customStamp = remember(receipt) { receipt.resolveCustomStamp() }
    val ledgerLines = remember(receipt) { receipt.buildLedgerLines() }
    val localEquivalent = remember(receipt) { receipt.formattedLocalEquivalent() }

    Card(
        modifier = modifier
            .graphicsLayer {
                scaleX = punchCardScale.value
                scaleY = punchCardScale.value
                translationY = punchCardOffsetY.value
            }
            .testTag("transaction_receipt_modal"),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = IvoryPaper),
        border = BorderStroke(1.5.dp, GoldFoil.copy(alpha = 0.72f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 16.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Top metallic gold foil bar
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                GoldFoil.copy(alpha = 0.65f),
                                GoldAccent,
                                GoldFoil,
                                GoldAccent.copy(alpha = 0.85f)
                            )
                        )
                    )
            )
            HorizontalDivider(color = GoldFoil.copy(alpha = 0.35f), thickness = 1.dp)

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Header Row — Editorial Hierarchy
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "ZELOX • ${receipt.category.headerTitle}",
                                color = categoryAccent,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 1.3.sp,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier.testTag("receipt_category_header")
                            )
                        }
                        Text(
                            text = receipt.title,
                            color = InkObsidian,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = (-0.3).sp,
                            modifier = Modifier.testTag("receipt_title_text")
                        )
                        Text(
                            text = receipt.category.subtitle,
                            color = InkMuted,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.8.sp,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(CircleShape)
                            .background(WarmSandWell)
                            .border(1.dp, IvoryBorder, CircleShape)
                            .testTag("receipt_close_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close transaction receipt",
                            tint = InkObsidian
                        )
                    }
                }

                // Hero Amount Well + Prominent Angled Transparent Stamp Seal Overlay
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(WarmSandWell)
                            .border(
                                1.2.dp,
                                statusInk.copy(alpha = 0.36f),
                                RoundedCornerShape(14.dp)
                            )
                            .padding(horizontal = 16.dp, vertical = 18.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(end = 104.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Text(
                                text = when (receipt.category) {
                                    ReceiptCategory.WITHDRAWAL -> "WITHDRAWAL AMOUNT"
                                    ReceiptCategory.DEPOSIT -> "DEPOSIT AMOUNT"
                                    ReceiptCategory.GENERAL -> "TRANSACTION AMOUNT"
                                },
                                color = InkMuted,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.0.sp,
                                fontFamily = FontFamily.Monospace
                            )
                            Text(
                                text = receipt.formattedUsdAmount(),
                                color = InkObsidian,
                                fontSize = 27.sp,
                                fontWeight = FontWeight.Black,
                                fontFamily = FontFamily.Monospace,
                                letterSpacing = (-0.5).sp,
                                modifier = Modifier.testTag("receipt_amount_text")
                            )
                            if (localEquivalent != null) {
                                Text(
                                    text = "≈ $localEquivalent",
                                    color = GoldInkDark,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                            if (receipt.category == ReceiptCategory.WITHDRAWAL &&
                                receipt.netUsdAmount != null &&
                                receipt.netUsdAmount > 0.0
                            ) {
                                val taxStr = receipt.taxPercentage?.takeIf { it > 0.0 }?.let {
                                    " • Tax ${String.format(Locale.US, "%.1f", it)}%"
                                } ?: ""
                                Text(
                                    text = "Net Payout: $${String.format(Locale.US, "%,.2f", receipt.netUsdAmount)}$taxStr",
                                    color = DeepEmeraldInk,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        }
                    }

                    // Animated Ink Stamp Seal overlapping top-right amount border & text
                    AnimatedReceiptStamp(
                        stampStatus = receipt.stampStatus,
                        customStamp = customStamp,
                        animationKey = receipt.animationKey,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .offset(x = 6.dp, y = (-14).dp)
                    )
                }

                // Perforated Paper Tear Seam with Dark Obsidian Side Cutouts
                ThermalPerforatedDivider()

                // 8-Digit Copyable Reference ID Gold Foil Pill
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(GoldFoilWash)
                        .border(1.2.dp, GoldFoil.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "8-DIGIT REFERENCE ID",
                            color = GoldInkDark,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.9.sp,
                            fontFamily = FontFamily.Monospace
                        )
                        Text(
                            text = receipt.referenceId,
                            color = InkObsidian,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 1.2.sp,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.testTag("tx_detail_ref_id")
                        )
                    }

                    OutlinedButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(receipt.referenceId))
                            copiedJustNow = true
                            Toast.makeText(
                                context,
                                "Reference ID ${receipt.referenceId} copied!",
                                Toast.LENGTH_SHORT
                            ).show()
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("tx_detail_copy_ref_btn"),
                        border = BorderStroke(1.2.dp, GoldFoil),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = IvoryPaper,
                            contentColor = if (copiedJustNow) DeepEmeraldInk else GoldInkDark
                        ),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Icon(
                            imageVector = if (copiedJustNow) Icons.Default.CheckCircle else Icons.Default.ContentCopy,
                            contentDescription = "Copy reference ID",
                            tint = if (copiedJustNow) DeepEmeraldInk else GoldInkDark,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (copiedJustNow) "COPIED" else "COPY",
                            color = if (copiedJustNow) DeepEmeraldInk else GoldInkDark,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }

                // Dynamic High-Contrast Ledger Summary Block
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(WarmSandWell)
                        .border(1.dp, IvoryBorder, RoundedCornerShape(14.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "OFFICIAL LEDGER SUMMARY",
                        color = GoldInkDark,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.1.sp,
                        fontFamily = FontFamily.Monospace
                    )
                    HorizontalDivider(color = IvoryBorder)

                    ledgerLines.forEach { line ->
                        ReceiptLedgerRow(label = line.label, value = line.value)
                    }

                    receipt.notes?.takeIf { it.isNotBlank() }?.let { note ->
                        HorizontalDivider(color = IvoryBorder)
                        Text(
                            text = "AUDIT / SETTLEMENT NOTE",
                            color = InkMuted,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.8.sp,
                            fontFamily = FontFamily.Monospace
                        )
                        Text(
                            text = note,
                            color = InkObsidian.copy(alpha = 0.88f),
                            fontSize = 12.sp,
                            lineHeight = 17.sp
                        )
                    }
                }

                // History Dispute Status / Report Action (when opened from History)
                if (existingReport != null && onViewInReportsTab != null) {
                    val dispute = DisputeStatus.fromCode(existingReport.disputeStatus)
                    val disputeColor = disputeInkOnIvory(dispute)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(disputeColor.copy(alpha = 0.08f))
                            .border(1.dp, disputeColor.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "DISPUTE REPORT STATUS",
                                color = disputeColor,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Text(
                                text = dispute.displayLabel.uppercase(Locale.US),
                                color = InkObsidian,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                        Text(
                            text = "Reason: ${existingReport.reason}",
                            color = InkMuted,
                            fontSize = 12.sp
                        )
                        DisputeProgressTimeline(currentStatus = dispute)
                        if (existingReport.adminNote.isNotBlank()) {
                            Text(
                                text = "Admin note: ${existingReport.adminNote}",
                                color = DeepEmeraldInk,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        OutlinedButton(
                            onClick = onViewInReportsTab,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp),
                            border = BorderStroke(1.2.dp, disputeColor),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = IvoryPaper,
                                contentColor = disputeColor
                            ),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(
                                text = "OPEN REPORTS TAB",
                                color = disputeColor,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }
                } else if (onReportClick != null) {
                    Button(
                        onClick = onReportClick,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("tx_detail_report_btn"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = CrimsonInk.copy(alpha = 0.08f),
                            contentColor = CrimsonInk
                        ),
                        border = BorderStroke(1.dp, CrimsonInk.copy(alpha = 0.55f)),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ReportProblem,
                            contentDescription = "Report transaction",
                            tint = CrimsonInk,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "REPORT THIS TRANSACTION",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }
            }

            HorizontalDivider(color = IvoryBorder)

            // Bottom Action Bar: Copy Reference ID, Share Summary, Save Image, Print / PDF
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(WarmSandWell.copy(alpha = 0.65f))
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ReceiptActionButton(
                        label = if (copiedJustNow) "COPIED ID" else "COPY ID",
                        icon = if (copiedJustNow) Icons.Default.CheckCircle else Icons.Default.ContentCopy,
                        accent = if (copiedJustNow) DeepEmeraldInk else GoldInkDark,
                        isLoading = false,
                        onClick = {
                            clipboard.setText(AnnotatedString(receipt.referenceId))
                            copiedJustNow = true
                            Toast.makeText(
                                context,
                                "Reference ID ${receipt.referenceId} copied!",
                                Toast.LENGTH_SHORT
                            ).show()
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("receipt_action_copy_btn")
                    )

                    ReceiptActionButton(
                        label = "SHARE",
                        icon = Icons.Default.Share,
                        accent = DeepEmeraldInk,
                        isLoading = isSharing,
                        onClick = {
                            if (!isSharing) {
                                isSharing = true
                                coroutineScope.launch {
                                    val res = ReceiptExporter.shareReceipt(context, receipt)
                                    isSharing = false
                                    res.onFailure { err ->
                                        Toast.makeText(
                                            context,
                                            err.message ?: "Unable to share receipt.",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                }
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("receipt_action_share_btn")
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ReceiptActionButton(
                        label = "SAVE PNG",
                        icon = Icons.Default.Download,
                        accent = CobaltInk,
                        isLoading = isExportingImage,
                        onClick = {
                            if (!isExportingImage) {
                                isExportingImage = true
                                coroutineScope.launch {
                                    val res = ReceiptExporter.saveReceiptImage(context, receipt)
                                    isExportingImage = false
                                    res.fold(
                                        onSuccess = {
                                            Toast.makeText(
                                                context,
                                                "Receipt saved to Pictures/Zelox Receipts",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        },
                                        onFailure = { err ->
                                            Toast.makeText(
                                                context,
                                                err.message ?: "Failed saving receipt image.",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    )
                                }
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("receipt_action_save_btn")
                    )

                    ReceiptActionButton(
                        label = "PRINT / PDF",
                        icon = Icons.Default.Print,
                        accent = InkObsidian,
                        isLoading = false,
                        onClick = {
                            ReceiptExporter.printReceipt(context, receipt).onFailure { err ->
                                Toast.makeText(
                                    context,
                                    err.message ?: "Print unavailable on this screen.",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("receipt_action_print_btn")
                    )
                }
            }

            // Bottom gold foil trim
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                GoldFoil.copy(alpha = 0.55f),
                                GoldAccent,
                                GoldFoil
                            )
                        )
                    )
            )
        }
    }
}

/**
 * Animated stamp seal: rolls across from the upper-right edge, then punches down onto
 * the ivory receipt with an ink shockwave ring and card impact recoil.
 * Renders the user's transparent custom Zelox ink seal for Deposits, Withdrawals,
 * and approved positive credits, or a clean typographic seal badge for other entries.
 */
@Composable
fun AnimatedReceiptStamp(
    stampStatus: ReceiptStampStatus,
    customStamp: ReceiptCustomStampDrawable?,
    animationKey: String,
    modifier: Modifier = Modifier,
    playSound: Boolean = true
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val soundHolder = remember(animationKey) {
        AtomicReference<ReceiptStampSoundPlayer.PreparedClip?>(null)
    }
    val isDisposed = remember(animationKey) { AtomicBoolean(false) }

    DisposableEffect(animationKey, playSound) {
        isDisposed.set(false)
        val prepJob = if (playSound) {
            ReceiptStampSoundPlayer.prepareAsync(context.applicationContext, stampStatus) { clip ->
                if (isDisposed.get() || !soundHolder.compareAndSet(null, clip)) {
                    clip.stopAndRelease()
                } else if (isDisposed.get()) {
                    soundHolder.getAndSet(null)?.stopAndRelease()
                }
            }
        } else {
            null
        }
        onDispose {
            isDisposed.set(true)
            prepJob?.cancel()
            soundHolder.getAndSet(null)?.stopAndRelease()
        }
    }
    val startSlideX = with(density) { 170.dp.toPx() }
    val startSlideY = with(density) { (-68).dp.toPx() }
    val hoverSlideX = with(density) { 8.dp.toPx() }
    val hoverSlideY = with(density) { (-22).dp.toPx() }

    val animAlpha = remember(animationKey) { Animatable(0f) }
    val animScale = remember(animationKey) { Animatable(2.6f) }
    val animRotation = remember(animationKey) { Animatable(142f) }
    val animTranslateX = remember(animationKey) { Animatable(startSlideX) }
    val animTranslateY = remember(animationKey) { Animatable(startSlideY) }
    val impactRingScale = remember(animationKey) { Animatable(0.55f) }
    val impactRingAlpha = remember(animationKey) { Animatable(0f) }

    LaunchedEffect(animationKey) {
        animAlpha.snapTo(0f)
        animScale.snapTo(2.6f)
        animRotation.snapTo(142f)
        animTranslateX.snapTo(startSlideX)
        animTranslateY.snapTo(startSlideY)
        impactRingScale.snapTo(0.55f)
        impactRingAlpha.snapTo(0f)

        // Wait briefly for ivory receipt sheet to glide in
        delay(140L)

        // Phase 1: Roll across from upper-right into lifted strike position (~255ms)
        val rollX = launch {
            animTranslateX.animateTo(
                targetValue = hoverSlideX,
                animationSpec = tween(durationMillis = 255, easing = FastOutSlowInEasing)
            )
        }
        val rollY = launch {
            animTranslateY.animateTo(
                targetValue = hoverSlideY,
                animationSpec = tween(durationMillis = 255, easing = FastOutSlowInEasing)
            )
        }
        val rollSpin = launch {
            animRotation.animateTo(
                targetValue = -17f,
                animationSpec = tween(durationMillis = 255, easing = FastOutSlowInEasing)
            )
        }
        val rollScale = launch {
            animScale.animateTo(
                targetValue = 1.85f,
                animationSpec = tween(durationMillis = 255, easing = FastOutSlowInEasing)
            )
        }
        launch {
            animAlpha.animateTo(1f, animationSpec = tween(durationMillis = 100))
        }
        rollX.join()
        rollY.join()
        rollSpin.join()
        rollScale.join()

        // Phase 2: Punch straight down onto the receipt paper (~110ms accelerating slam)
        val punchEasing = CubicBezierEasing(0.4f, 0f, 1f, 1f)
        val punchX = launch {
            animTranslateX.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = 110, easing = punchEasing)
            )
        }
        val punchY = launch {
            animTranslateY.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = 110, easing = punchEasing)
            )
        }
        val punchScale = launch {
            animScale.animateTo(
                targetValue = 0.87f,
                animationSpec = tween(durationMillis = 110, easing = punchEasing)
            )
        }
        val punchRot = launch {
            animRotation.animateTo(
                targetValue = -8.5f,
                animationSpec = tween(durationMillis = 110, easing = punchEasing)
            )
        }
        punchX.join()
        punchY.join()
        punchScale.join()
        punchRot.join()

        // Impact contact: haptic thud + synced punch tune + ink shockwave ring + elastic paper settle
        runCatching { haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
        if (playSound && !isDisposed.get()) {
            soundHolder.get()?.playOnce()
        }

        launch {
            impactRingAlpha.snapTo(0.55f)
            impactRingScale.snapTo(0.58f)
            launch {
                impactRingScale.animateTo(
                    targetValue = 1.48f,
                    animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing)
                )
            }
            launch {
                impactRingAlpha.animateTo(
                    targetValue = 0f,
                    animationSpec = tween(durationMillis = 260)
                )
            }
        }
        launch {
            animScale.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = 0.48f,
                    stiffness = 540f
                )
            )
        }
        launch {
            animRotation.animateTo(
                targetValue = -10f,
                animationSpec = spring(
                    dampingRatio = 0.62f,
                    stiffness = 420f
                )
            )
        }
    }

    val stampColor = receiptStampAccentColor(stampStatus)

    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        if (impactRingAlpha.value > 0.01f) {
            Canvas(
                modifier = Modifier
                    .size(116.dp)
                    .graphicsLayer {
                        scaleX = impactRingScale.value
                        scaleY = impactRingScale.value
                        alpha = impactRingAlpha.value
                    }
            ) {
                drawCircle(
                    color = stampColor,
                    radius = size.minDimension * 0.44f,
                    style = Stroke(width = 3.dp.toPx())
                )
            }
        }

        if (customStamp != null) {
            Box(
                modifier = Modifier
                    .graphicsLayer {
                        alpha = animAlpha.value * 0.94f
                        scaleX = animScale.value
                        scaleY = animScale.value
                        rotationZ = animRotation.value
                        translationX = animTranslateX.value
                        translationY = animTranslateY.value
                    }
                    .testTag("receipt_stamp_badge")
                    .semantics {
                        contentDescription = "Receipt status stamp: ${stampStatus.stampLabel}"
                    },
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(id = customStampDrawableRes(customStamp)),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .size(116.dp)
                        .testTag("receipt_custom_stamp_image")
                )
            }
        } else {
            Box(
                modifier = Modifier
                    .graphicsLayer {
                        alpha = animAlpha.value
                        scaleX = animScale.value
                        scaleY = animScale.value
                        rotationZ = animRotation.value
                        translationX = animTranslateX.value
                        translationY = animTranslateY.value
                    }
                    .clip(RoundedCornerShape(10.dp))
                    .background(IvoryPaper.copy(alpha = 0.95f))
                    .border(2.dp, stampColor, RoundedCornerShape(10.dp))
                    .padding(3.dp)
                    .testTag("receipt_stamp_badge")
                    .semantics {
                        contentDescription = "Receipt status stamp: ${stampStatus.stampLabel}"
                    }
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(7.dp))
                        .background(stampColor.copy(alpha = 0.1f))
                        .border(1.dp, stampColor.copy(alpha = 0.7f), RoundedCornerShape(7.dp))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stampStatus.stampLabel,
                        color = stampColor,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 1.4.sp,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.testTag("receipt_stamp_text")
                    )
                }
            }
        }
    }
}

@Composable
private fun ThermalPerforatedDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(18.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val midY = size.height / 2f
            val notchRadius = 9.dp.toPx()
            drawLine(
                color = IvoryBorder,
                start = Offset(notchRadius + 6.dp.toPx(), midY),
                end = Offset(size.width - notchRadius - 6.dp.toPx(), midY),
                strokeWidth = 1.5.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f), 0f)
            )
            drawCircle(
                color = DeepObsidian,
                radius = notchRadius,
                center = Offset(0f, midY)
            )
            drawCircle(
                color = DeepObsidian,
                radius = notchRadius,
                center = Offset(size.width, midY)
            )
        }
    }
}

@Composable
private fun ReceiptLedgerRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            color = InkMuted,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(0.42f)
        )
        Text(
            text = value,
            color = InkObsidian,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(0.58f)
        )
    }
}

@Composable
private fun ReceiptActionButton(
    label: String,
    icon: ImageVector,
    accent: Color,
    isLoading: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    OutlinedButton(
        onClick = onClick,
        enabled = !isLoading,
        modifier = modifier.heightIn(min = 48.dp),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.2.dp, accent.copy(alpha = 0.55f)),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = IvoryPaper,
            contentColor = accent
        ),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
    ) {
        if (isLoading) {
            CircularProgressIndicator(
                modifier = Modifier.size(15.dp),
                color = accent,
                strokeWidth = 2.dp
            )
        } else {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = accent,
                modifier = Modifier.size(16.dp)
            )
        }
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            color = accent,
            fontSize = 11.sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
