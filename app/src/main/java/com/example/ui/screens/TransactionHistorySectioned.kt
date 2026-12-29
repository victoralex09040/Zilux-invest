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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CardGiftcard
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.ReportProblem
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.DisputeStatus
import com.example.data.InvestmentTransaction
import com.example.data.Phase1LedgerRules
import com.example.data.TransactionReceiptMapper
import com.example.data.TransactionReport
import com.example.data.TransactionStatusFilter
import com.example.data.User
import com.example.data.resolvedReferenceId
import com.example.ui.components.TransactionReceiptModal
import com.example.ui.theme.BorderColor
import com.example.ui.theme.DarkGreyText
import com.example.ui.theme.DarkSlateCard
import com.example.ui.theme.DeepObsidian
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.EmeraldGreen
import com.example.ui.theme.GoldAccent
import com.example.ui.theme.LossRed
import com.example.ui.theme.SilverGray
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class TransactionHistorySection(
    val label: String,
    val testTag: String
) {
    ALL("All", "tx_tab_all"),
    DEPOSIT("Deposit", "tx_tab_deposit"),
    WITHDRAWAL("Withdrawal", "tx_tab_withdrawal"),
    INVESTMENT_RETURNS("Returns", "tx_tab_returns"),
    REWARDS("Rewards", "tx_tab_rewards")
}

data class SectionSummaryStats(
    val totalCount: Int,
    val approvedAmount: Double,
    val pendingCount: Int
)

private val INVESTMENT_RETURN_EXACT_TYPES = setOf(
    "ROI_CLAIM",
    "DAILY_ROI",
    "ROI",
    "INVESTMENT_RETURN",
    "YIELD_PAYOUT"
)

private val REWARD_EXACT_TYPES = setOf(
    "GIFT_CODE_REDEEM",
    "GIFT_CODE",
    "REFERRAL_BONUS",
    "REFERRAL_REWARD",
    "COMMISSION",
    "TASK_REWARD",
    "SPIN_WIN",
    "REGISTRATION_BONUS",
    "ARRIVAL_BONUS",
    "REWARD",
    "BONUS"
)

fun isInvestmentReturnTransactionType(type: String): Boolean {
    val normalized = type.trim().uppercase(Locale.US)
    if (normalized in INVESTMENT_RETURN_EXACT_TYPES) return true
    return normalized.contains("ROI") || normalized.contains("YIELD")
}

fun isRewardTransactionType(type: String): Boolean {
    val normalized = type.trim().uppercase(Locale.US)
    if (isInvestmentReturnTransactionType(normalized)) return false
    if (normalized in REWARD_EXACT_TYPES) return true
    return normalized.contains("REWARD") ||
        normalized.contains("BONUS") ||
        normalized.contains("GIFT") ||
        normalized.contains("SPIN") ||
        normalized.contains("REFERRAL")
}

fun isPositiveTransactionType(type: String): Boolean {
    val normalized = type.trim().uppercase(Locale.US)
    return normalized == "DEPOSIT" ||
        normalized == "SELL" ||
        isInvestmentReturnTransactionType(normalized) ||
        isRewardTransactionType(normalized)
}

fun filterTransactionsBySection(
    transactions: List<InvestmentTransaction>,
    section: TransactionHistorySection
): List<InvestmentTransaction> {
    return when (section) {
        TransactionHistorySection.ALL -> transactions
        TransactionHistorySection.DEPOSIT -> transactions.filter {
            it.type.trim().uppercase(Locale.US) == "DEPOSIT"
        }
        TransactionHistorySection.WITHDRAWAL -> transactions.filter {
            it.type.trim().uppercase(Locale.US) == "WITHDRAWAL"
        }
        TransactionHistorySection.INVESTMENT_RETURNS -> transactions.filter {
            isInvestmentReturnTransactionType(it.type)
        }
        TransactionHistorySection.REWARDS -> transactions.filter {
            isRewardTransactionType(it.type)
        }
    }
}

fun computeSectionCounts(
    transactions: List<InvestmentTransaction>
): Map<TransactionHistorySection, Int> {
    return TransactionHistorySection.entries.associateWith { section ->
        filterTransactionsBySection(transactions, section).size
    }
}

fun computeSectionSummaryStats(
    transactions: List<InvestmentTransaction>,
    section: TransactionHistorySection
): SectionSummaryStats {
    val filtered = filterTransactionsBySection(transactions, section)
    return SectionSummaryStats(
        totalCount = filtered.size,
        approvedAmount = filtered
            .filter { it.status.trim().uppercase(Locale.US) == "APPROVED" }
            .sumOf { it.totalAmount },
        pendingCount = filtered.count { it.status.trim().uppercase(Locale.US) == "PENDING" }
    )
}

fun formatTransactionTypeLabel(type: String): String {
    return when (type.trim().uppercase(Locale.US)) {
        "DEPOSIT" -> "Deposit"
        "WITHDRAWAL" -> "Withdrawal"
        "GIFT_CODE_REDEEM", "GIFT_CODE" -> "Gift Code Reward"
        "REFERRAL_BONUS", "REFERRAL_REWARD" -> "Referral Reward"
        "COMMISSION" -> "Referral Commission"
        "TASK_REWARD" -> "Task / Check-in Reward"
        "SPIN_WIN" -> "Chrono Wheel Reward"
        "REGISTRATION_BONUS" -> "Welcome Bonus"
        "ROI_CLAIM", "DAILY_ROI", "ROI", "INVESTMENT_RETURN", "YIELD_PAYOUT" -> "Investment Return"
        "BUY" -> "Contract Purchase"
        "SELL" -> "Asset Sale"
        "BUY_TICKET" -> "Wheel Ticket"
        else -> type.replace('_', ' ')
    }
}

fun disputeStatusAccentColor(status: DisputeStatus): Color {
    return when (status) {
        DisputeStatus.LOGGED -> GoldAccent
        DisputeStatus.UNDER_REVIEW -> ElectricBlue
        DisputeStatus.PROCESSED -> EmeraldGreen
        DisputeStatus.DISPUTE_COMPLETED -> EmeraldGreen
    }
}

private fun sectionAccentColor(section: TransactionHistorySection): Color {
    return when (section) {
        TransactionHistorySection.ALL -> EmeraldGreen
        TransactionHistorySection.DEPOSIT -> EmeraldGreen
        TransactionHistorySection.WITHDRAWAL -> ElectricBlue
        TransactionHistorySection.INVESTMENT_RETURNS -> EmeraldGreen
        TransactionHistorySection.REWARDS -> GoldAccent
    }
}

private fun sectionEmptyStateDetails(section: TransactionHistorySection): Pair<ImageVector, String> {
    return when (section) {
        TransactionHistorySection.ALL ->
            Icons.AutoMirrored.Filled.List to "No recorded transactions on your ledger yet."
        TransactionHistorySection.DEPOSIT ->
            Icons.Default.ArrowDownward to "No deposit transactions yet. Tap Deposit Cash to fund your wallet."
        TransactionHistorySection.WITHDRAWAL ->
            Icons.Default.ArrowUpward to "No withdrawal requests recorded yet."
        TransactionHistorySection.INVESTMENT_RETURNS ->
            Icons.AutoMirrored.Filled.TrendingUp to "No investment returns yet. Active plans distribute daily ROI payouts here."
        TransactionHistorySection.REWARDS ->
            Icons.Default.CardGiftcard to "No rewards yet. Redeem gift codes, invite referrals, spin, or complete tasks."
    }
}

@Composable
fun SectionedTransactionHistoryContent(
    transactions: List<InvestmentTransaction>,
    cardContainerColor: Color,
    modifier: Modifier = Modifier,
    reports: List<TransactionReport> = emptyList(),
    onSubmitReport: (InvestmentTransaction, String) -> Unit = { _, _ -> },
    onCancelPendingTransaction: ((InvestmentTransaction, (Boolean) -> Unit) -> Unit)? = null
) {
    val sections = TransactionHistorySection.entries
    val reportsPageIndex = sections.size
    val totalPages = sections.size + 1 // 5 ledger sections + 1 special Reports tab
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { totalPages })
    val coroutineScope = rememberCoroutineScope()

    var searchQuery by remember { mutableStateOf("") }
    var selectedStatusFilter by remember { mutableStateOf(TransactionStatusFilter.ALL) }
    var transactionPendingCancel by remember { mutableStateOf<InvestmentTransaction?>(null) }
    var isCancelling by remember { mutableStateOf(false) }

    val filteredBySearchAndStatus = remember(transactions, selectedStatusFilter, searchQuery) {
        Phase1LedgerRules.filterTransactionsBySearchAndStatus(
            transactions = transactions,
            statusFilter = selectedStatusFilter,
            query = searchQuery
        )
    }

    val sectionCounts = remember(filteredBySearchAndStatus) { computeSectionCounts(filteredBySearchAndStatus) }
    val reportsByRefId = remember(reports) { reports.associateBy { it.referenceId } }
    val txByRefId = remember(transactions) { transactions.associateBy { it.resolvedReferenceId() } }
    val tabScrollState = rememberScrollState()
    val statusChipScrollState = rememberScrollState()
    val fontScale = LocalDensity.current.fontScale

    var selectedTransactionForDetail by remember { mutableStateOf<InvestmentTransaction?>(null) }
    var transactionPendingReport by remember { mutableStateOf<InvestmentTransaction?>(null) }
    var lastLedgerPageIndex by remember { mutableStateOf(0) }

    LaunchedEffect(pagerState.currentPage) {
        if (pagerState.currentPage in 0 until reportsPageIndex) {
            lastLedgerPageIndex = pagerState.currentPage
        }
        if (tabScrollState.maxValue > 0 && sections.size > 1 && pagerState.currentPage < reportsPageIndex) {
            val targetScroll = (tabScrollState.maxValue * pagerState.currentPage) / (sections.size - 1)
            tabScrollState.animateScrollTo(targetScroll)
        }
    }

    val isReportsSelected = pagerState.currentPage == reportsPageIndex
    val activeDisputesCount = remember(reports) {
        reports.count { DisputeStatus.fromCode(it.disputeStatus) != DisputeStatus.DISPUTE_COMPLETED }
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Prominent Top Mode Switcher: Ledger History vs Dispute Reports (always 100% visible, never clipped)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(if (cardContainerColor == DeepObsidian) DeepObsidian else DarkSlateCard)
                .border(1.dp, BorderColor, RoundedCornerShape(14.dp))
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Mode 1: Ledger History
            Row(
                modifier = Modifier
                    .weight(1f)
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (!isReportsSelected) EmeraldGreen.copy(alpha = 0.16f) else Color.Transparent)
                    .border(
                        width = if (!isReportsSelected) 1.dp else 0.dp,
                        color = if (!isReportsSelected) EmeraldGreen.copy(alpha = 0.7f) else Color.Transparent,
                        shape = RoundedCornerShape(10.dp)
                    )
                    .clickable {
                        coroutineScope.launch {
                            pagerState.animateScrollToPage(lastLedgerPageIndex.coerceIn(0, sections.lastIndex))
                        }
                    }
                    .padding(horizontal = 10.dp, vertical = 9.dp)
                    .testTag("tx_mode_ledger"),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.List,
                    contentDescription = "Ledger History",
                    tint = if (!isReportsSelected) EmeraldGreen else SilverGray,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Ledger (${transactions.size})",
                    color = if (!isReportsSelected) Color.White else SilverGray,
                    fontSize = 11.sp,
                    fontWeight = if (!isReportsSelected) FontWeight.ExtraBold else FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Mode 2: Dispute Reports Tab (harmonious styling; highlights when selected or when open disputes exist)
            val reportsTint = when {
                isReportsSelected -> GoldAccent
                activeDisputesCount > 0 -> GoldAccent
                else -> SilverGray
            }
            Row(
                modifier = Modifier
                    .weight(1f)
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (isReportsSelected) GoldAccent.copy(alpha = 0.16f) else Color.Transparent
                    )
                    .border(
                        width = if (isReportsSelected) 1.dp else 0.dp,
                        color = if (isReportsSelected) GoldAccent.copy(alpha = 0.7f) else Color.Transparent,
                        shape = RoundedCornerShape(10.dp)
                    )
                    .clickable {
                        coroutineScope.launch {
                            pagerState.animateScrollToPage(reportsPageIndex)
                        }
                    }
                    .padding(horizontal = 10.dp, vertical = 9.dp)
                    .testTag("tx_tab_reports"),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.Flag,
                    contentDescription = "Dispute Reports",
                    tint = reportsTint,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (activeDisputesCount > 0) "Reports (${reports.size} • $activeDisputesCount Open)" else "Reports (${reports.size})",
                    color = if (isReportsSelected) Color.White else reportsTint,
                    fontSize = 11.sp,
                    fontWeight = if (isReportsSelected || activeDisputesCount > 0) FontWeight.ExtraBold else FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // 5 Equal-Width Ledger Category Tabs (All | Deposit | Withdrawal | Returns | Rewards) — Zero Clipping
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(if (cardContainerColor == DeepObsidian) DeepObsidian else DarkSlateCard)
                .border(1.dp, BorderColor, RoundedCornerShape(14.dp))
                .padding(4.dp)
        ) {
            val useEqualColumns = maxWidth >= 320.dp && fontScale <= 1.15f
            val rowModifier = if (useEqualColumns) {
                Modifier.fillMaxWidth()
            } else {
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(tabScrollState)
            }

            Row(
                modifier = rowModifier,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                sections.forEachIndexed { index, section ->
                    val isSelected = pagerState.currentPage == index
                    val accent = sectionAccentColor(section)
                    val count = sectionCounts[section] ?: 0
                    val tabSizeModifier = if (useEqualColumns) {
                        Modifier.weight(1f)
                    } else {
                        Modifier.widthIn(min = 66.dp)
                    }

                    Column(
                        modifier = tabSizeModifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                if (isSelected) accent.copy(alpha = 0.16f) else Color.Transparent
                            )
                            .border(
                                width = if (isSelected) 1.dp else 0.dp,
                                color = if (isSelected) accent.copy(alpha = 0.65f) else Color.Transparent,
                                shape = RoundedCornerShape(10.dp)
                            )
                            .clickable {
                                coroutineScope.launch {
                                    pagerState.animateScrollToPage(index)
                                }
                            }
                            .padding(horizontal = 4.dp, vertical = 7.dp)
                            .testTag(section.testTag),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = count.toString(),
                            color = if (isSelected) accent else SilverGray,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = section.label,
                            color = if (isSelected) Color.White else DarkGreyText,
                            fontSize = 10.sp,
                            fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // Search bar + Status filter chips (only shown in Ledger mode)
        if (!isReportsSelected) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = {
                        Text(
                            text = "Search ref ID, amount, bank, or note...",
                            color = DarkGreyText,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = "Search transactions",
                            tint = EmeraldGreen,
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    trailingIcon = {
                        if (searchQuery.isNotBlank()) {
                            IconButton(
                                onClick = { searchQuery = "" },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("tx_search_clear_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Clear search",
                                    tint = SilverGray,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = EmeraldGreen,
                        unfocusedBorderColor = BorderColor,
                        focusedContainerColor = DeepObsidian.copy(alpha = 0.7f),
                        unfocusedContainerColor = DeepObsidian.copy(alpha = 0.5f),
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        cursorColor = EmeraldGreen
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("tx_search_input")
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(statusChipScrollState),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TransactionStatusFilter.entries.forEach { chip ->
                        val isSelected = selectedStatusFilter == chip
                        val chipAccent = when (chip) {
                            TransactionStatusFilter.ALL -> EmeraldGreen
                            TransactionStatusFilter.PENDING -> GoldAccent
                            TransactionStatusFilter.APPROVED -> EmeraldGreen
                            TransactionStatusFilter.EXPIRED -> Color(0xFFF59E0B)
                            TransactionStatusFilter.CANCELLED -> SilverGray
                            TransactionStatusFilter.REJECTED -> LossRed
                        }
                        FilterChip(
                            selected = isSelected,
                            onClick = { selectedStatusFilter = chip },
                            label = {
                                Text(
                                    text = chip.label,
                                    fontSize = 11.sp,
                                    fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.SemiBold,
                                    maxLines = 1
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = chipAccent.copy(alpha = 0.2f),
                                selectedLabelColor = chipAccent,
                                containerColor = DeepObsidian.copy(alpha = 0.75f),
                                labelColor = SilverGray
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = isSelected,
                                borderColor = BorderColor,
                                selectedBorderColor = chipAccent.copy(alpha = 0.8f)
                            ),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag(chip.testTag)
                        )
                    }
                }
            }
        }

        // Swipeable & tappable pages
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) { pageIndex ->
            if (pageIndex == reportsPageIndex) {
                UserTransactionReportsTabContent(
                    reports = reports,
                    cardContainerColor = cardContainerColor,
                    onOpenReportTransaction = { report ->
                        val matchingTx = txByRefId[report.referenceId] ?: InvestmentTransaction(
                            id = report.transactionId,
                            username = report.username,
                            planName = report.planName,
                            type = report.transactionType,
                            totalAmount = report.totalAmount,
                            timestamp = report.transactionTimestamp,
                            status = report.transactionStatus,
                            conversionRate = report.conversionRate,
                            localCurrencyAmount = report.localCurrencyAmount,
                            depositMethod = report.depositMethod,
                            referenceId = report.referenceId
                        )
                        selectedTransactionForDetail = matchingTx
                    }
                )
            } else {
                val section = sections[pageIndex]
                val filtered = remember(filteredBySearchAndStatus, section) {
                    filterTransactionsBySection(filteredBySearchAndStatus, section)
                }
                val stats = remember(filteredBySearchAndStatus, section) {
                    computeSectionSummaryStats(filteredBySearchAndStatus, section)
                }
                val accent = sectionAccentColor(section)

                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SectionSummaryHeaderBar(
                        section = section,
                        stats = stats,
                        accentColor = accent,
                        containerColor = cardContainerColor
                    )

                    if (filtered.isEmpty()) {
                        val (emptyIcon, emptyMessage) = if (searchQuery.isNotBlank() || selectedStatusFilter != TransactionStatusFilter.ALL) {
                            Icons.Default.Search to "No matching transactions for your current search or filter."
                        } else {
                            sectionEmptyStateDetails(section)
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .testTag("tx_empty_state_${section.name.lowercase(Locale.US)}"),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(accent.copy(alpha = 0.1f))
                                        .border(1.dp, accent.copy(alpha = 0.25f), RoundedCornerShape(16.dp)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = emptyIcon,
                                        contentDescription = section.label,
                                        tint = accent,
                                        modifier = Modifier.size(28.dp)
                                    )
                                }
                                Text(
                                    text = emptyMessage,
                                    color = SilverGray,
                                    fontSize = 12.sp,
                                    textAlign = TextAlign.Center
                                )
                                if (searchQuery.isNotBlank() || selectedStatusFilter != TransactionStatusFilter.ALL) {
                                    OutlinedButton(
                                        onClick = {
                                            searchQuery = ""
                                            selectedStatusFilter = TransactionStatusFilter.ALL
                                        },
                                        border = BorderStroke(1.dp, EmeraldGreen.copy(alpha = 0.7f)),
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("tx_reset_filters_btn")
                                    ) {
                                        Text(
                                            text = "Reset Filters",
                                            color = EmeraldGreen,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .testTag("tx_ledger_list_${section.name.lowercase(Locale.US)}"),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(
                                items = filtered,
                                key = { "${it.id}_${it.resolvedReferenceId()}_${it.timestamp}" }
                            ) { tx ->
                                val refId = tx.resolvedReferenceId()
                                val existingReport = reportsByRefId[refId]
                                TransactionLedgerItemCard(
                                    tx = tx,
                                    cardContainerColor = cardContainerColor,
                                    existingReport = existingReport,
                                    onClick = { selectedTransactionForDetail = tx },
                                    onTrackReportClick = {
                                        coroutineScope.launch {
                                            pagerState.animateScrollToPage(reportsPageIndex)
                                        }
                                    },
                                    onCancelClick = if (
                                        onCancelPendingTransaction != null &&
                                        Phase1LedgerRules.canUserCancelPendingTransaction(tx)
                                    ) {
                                        { transactionPendingCancel = tx }
                                    } else null
                                )
                            }
                            item {
                                Spacer(modifier = Modifier.height(16.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    // Full Transaction Detail Modal
    selectedTransactionForDetail?.let { tx ->
        val refId = tx.resolvedReferenceId()
        val existingReport = reportsByRefId[refId]
        TransactionDetailDialog(
            tx = tx,
            existingReport = existingReport,
            onDismiss = { selectedTransactionForDetail = null },
            onReportClick = {
                selectedTransactionForDetail = null
                transactionPendingReport = tx
            },
            onViewInReportsTab = {
                selectedTransactionForDetail = null
                coroutineScope.launch {
                    pagerState.animateScrollToPage(reportsPageIndex)
                }
            }
        )
    }

    // Report Reason Submission Modal
    transactionPendingReport?.let { tx ->
        ReportTransactionReasonDialog(
            tx = tx,
            onDismiss = { transactionPendingReport = null },
            onSubmit = { reason ->
                onSubmitReport(tx, reason)
                transactionPendingReport = null
                coroutineScope.launch {
                    pagerState.animateScrollToPage(reportsPageIndex)
                }
            }
        )
    }

    // Cancel Pending Transaction Confirmation Dialog
    transactionPendingCancel?.let { tx ->
        val refId = tx.resolvedReferenceId()
        val isWithdrawal = tx.type.trim().equals("WITHDRAWAL", ignoreCase = true)
        AlertDialog(
            onDismissRequest = { if (!isCancelling) transactionPendingCancel = null },
            containerColor = DarkSlateCard,
            title = {
                Text(
                    text = if (isWithdrawal) "Cancel Withdrawal Request?" else "Cancel Deposit Request?",
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = if (isWithdrawal) {
                        "Cancel Ref #$refId for $${String.format(Locale.getDefault(), "%,.2f", kotlin.math.abs(tx.totalAmount))}? The full amount will be returned immediately to your wallet balance. This record stays in your history as Cancelled."
                    } else {
                        "Cancel pending deposit Ref #$refId for $${String.format(Locale.getDefault(), "%,.2f", kotlin.math.abs(tx.totalAmount))}? If you already sent funds, do not cancel—tap Report Issue instead. This record stays in your history as Cancelled."
                    },
                    color = SilverGray,
                    fontSize = 13.sp,
                    lineHeight = 19.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (!isCancelling) {
                            isCancelling = true
                            onCancelPendingTransaction?.invoke(tx) {
                                isCancelling = false
                                transactionPendingCancel = null
                            } ?: run {
                                isCancelling = false
                                transactionPendingCancel = null
                            }
                        }
                    },
                    enabled = !isCancelling,
                    colors = ButtonDefaults.buttonColors(containerColor = LossRed),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("tx_confirm_cancel_btn")
                ) {
                    Text(
                        text = if (isCancelling) "Cancelling..." else "Yes, Cancel",
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { if (!isCancelling) transactionPendingCancel = null },
                    enabled = !isCancelling,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("tx_keep_pending_btn")
                ) {
                    Text(
                        text = "Keep Pending",
                        color = SilverGray,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        )
    }
}

@Composable
private fun UserTransactionReportsTabContent(
    reports: List<TransactionReport>,
    cardContainerColor: Color,
    onOpenReportTransaction: (TransactionReport) -> Unit
) {
    val activeCount = reports.count {
        DisputeStatus.fromCode(it.disputeStatus) != DisputeStatus.DISPUTE_COMPLETED
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(cardContainerColor.copy(alpha = 0.85f))
                .border(1.dp, BorderColor, RoundedCornerShape(10.dp))
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "TRANSACTION REPORTS (${reports.size})",
                color = SilverGray,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.7.sp
            )
            Text(
                text = if (activeCount > 0) "$activeCount Active Dispute(s)" else "All Resolved",
                color = if (activeCount > 0) GoldAccent else EmeraldGreen,
                fontSize = 10.sp,
                fontWeight = FontWeight.ExtraBold,
                fontFamily = FontFamily.Monospace
            )
        }

        if (reports.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .testTag("tx_empty_state_reports"),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(LossRed.copy(alpha = 0.1f))
                            .border(1.dp, LossRed.copy(alpha = 0.3f), RoundedCornerShape(16.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Flag,
                            contentDescription = "No transaction reports",
                            tint = LossRed,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                    Text(
                        text = "No reported transactions yet. Tap any transaction in your ledger to view full details or report an issue.",
                        color = SilverGray,
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .testTag("tx_reports_list"),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(items = reports, key = { it.reportId }) { report ->
                    UserDisputeReportCard(
                        report = report,
                        cardContainerColor = cardContainerColor,
                        onClick = { onOpenReportTransaction(report) }
                    )
                }
                item { Spacer(modifier = Modifier.height(16.dp)) }
            }
        }
    }
}

@Composable
private fun UserDisputeReportCard(
    report: TransactionReport,
    cardContainerColor: Color,
    onClick: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val status = DisputeStatus.fromCode(report.disputeStatus)
    val accent = disputeStatusAccentColor(status)
    val updatedFormatted = remember(report.updatedAt) {
        SimpleDateFormat("MMM dd, yyyy • hh:mm a", Locale.getDefault()).format(Date(report.updatedAt))
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("user_report_card_${report.referenceId}"),
        colors = CardDefaults.cardColors(containerColor = cardContainerColor),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.5f)),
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
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(DeepObsidian)
                            .border(1.dp, GoldAccent.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = "REF #${report.referenceId}",
                            color = GoldAccent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                    IconButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(report.referenceId))
                            Toast.makeText(context, "Reference ID ${report.referenceId} copied!", Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier
                            .size(32.dp)
                            .testTag("report_copy_ref_${report.referenceId}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.ContentCopy,
                            contentDescription = "Copy reference ID",
                            tint = GoldAccent,
                            modifier = Modifier.size(16.dp)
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
                        text = formatTransactionTypeLabel(report.transactionType),
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                    if (report.planName.isNotBlank()) {
                        Text(
                            text = report.planName,
                            color = SilverGray,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Text(
                    text = "$${String.format(Locale.getDefault(), "%,.2f", kotlin.math.abs(report.totalAmount))}",
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.ExtraBold,
                    fontFamily = FontFamily.Monospace
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(DeepObsidian)
                    .border(1.dp, BorderColor, RoundedCornerShape(10.dp))
                    .padding(10.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "REPORT REASON",
                        color = DarkGreyText,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.6.sp
                    )
                    Text(
                        text = report.reason,
                        color = Color.White,
                        fontSize = 12.sp
                    )
                }
            }

            DisputeProgressTimeline(currentStatus = status)

            if (report.adminNote.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(EmeraldGreen.copy(alpha = 0.08f))
                        .border(1.dp, EmeraldGreen.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                        .padding(10.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = "ADMIN UPDATE",
                            color = EmeraldGreen,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.6.sp
                        )
                        Text(
                            text = report.adminNote,
                            color = Color.White,
                            fontSize = 11.sp
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Updated: $updatedFormatted",
                    color = DarkGreyText,
                    fontSize = 10.sp
                )
                Text(
                    text = "Tap for full receipt",
                    color = ElectricBlue,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
fun DisputeProgressTimeline(
    currentStatus: DisputeStatus,
    modifier: Modifier = Modifier
) {
    val stages = DisputeStatus.entries
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            stages.forEachIndexed { idx, stage ->
                val isCompleted = idx <= currentStatus.stepIndex
                val isCurrent = idx == currentStatus.stepIndex
                val stageColor = when {
                    isCurrent -> disputeStatusAccentColor(stage)
                    isCompleted -> EmeraldGreen
                    else -> BorderColor
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(5.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(if (isCompleted) stageColor else BorderColor)
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            stages.forEach { stage ->
                val reached = stage.stepIndex <= currentStatus.stepIndex
                val isCurrent = stage == currentStatus
                val labelColor = when {
                    isCurrent -> disputeStatusAccentColor(stage)
                    reached -> EmeraldGreen
                    else -> DarkGreyText
                }
                val shortName = when (stage) {
                    DisputeStatus.LOGGED -> "Logged"
                    DisputeStatus.UNDER_REVIEW -> "Reviewing"
                    DisputeStatus.PROCESSED -> "Processed"
                    DisputeStatus.DISPUTE_COMPLETED -> "Completed"
                }
                Text(
                    text = shortName,
                    color = labelColor,
                    fontSize = 9.sp,
                    fontWeight = if (isCurrent || reached) FontWeight.ExtraBold else FontWeight.Medium,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun SectionSummaryHeaderBar(
    section: TransactionHistorySection,
    stats: SectionSummaryStats,
    accentColor: Color,
    containerColor: Color
) {
    val leftTitle = when (section) {
        TransactionHistorySection.ALL -> "ALL LEDGER ENTRIES (${stats.totalCount})"
        TransactionHistorySection.DEPOSIT -> "DEPOSITS (${stats.totalCount})"
        TransactionHistorySection.WITHDRAWAL -> "WITHDRAWALS (${stats.totalCount})"
        TransactionHistorySection.INVESTMENT_RETURNS -> "INVESTMENT RETURNS (${stats.totalCount})"
        TransactionHistorySection.REWARDS -> "REWARDS & BONUSES (${stats.totalCount})"
    }

    val rightSummary = when (section) {
        TransactionHistorySection.ALL -> {
            if (stats.pendingCount > 0) "${stats.pendingCount} Pending" else "Tap entry for details"
        }
        TransactionHistorySection.DEPOSIT -> {
            val base = "Approved: $${String.format(Locale.getDefault(), "%,.2f", stats.approvedAmount)}"
            if (stats.pendingCount > 0) "$base • ${stats.pendingCount} pending" else base
        }
        TransactionHistorySection.WITHDRAWAL -> {
            val base = "Approved: $${String.format(Locale.getDefault(), "%,.2f", stats.approvedAmount)}"
            if (stats.pendingCount > 0) "$base • ${stats.pendingCount} pending" else base
        }
        TransactionHistorySection.INVESTMENT_RETURNS -> {
            "Returned: +$${String.format(Locale.getDefault(), "%,.2f", stats.approvedAmount)}"
        }
        TransactionHistorySection.REWARDS -> {
            "Earned: +$${String.format(Locale.getDefault(), "%,.2f", stats.approvedAmount)}"
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(containerColor.copy(alpha = 0.85f))
            .border(1.dp, BorderColor, RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = leftTitle,
            color = SilverGray,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.7.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = rightSummary,
            color = accentColor,
            fontSize = 10.sp,
            fontWeight = FontWeight.ExtraBold,
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun TransactionLedgerItemCard(
    tx: InvestmentTransaction,
    cardContainerColor: Color,
    existingReport: TransactionReport? = null,
    onClick: (() -> Unit)? = null,
    onTrackReportClick: (() -> Unit)? = null,
    onCancelClick: (() -> Unit)? = null
) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val isInvestmentReturn = isInvestmentReturnTransactionType(tx.type)
    val isReward = isRewardTransactionType(tx.type)
    val isPositive = isPositiveTransactionType(tx.type)
    val prefix = if (isPositive) "+" else "-"
    val refId = remember(tx) { tx.resolvedReferenceId() }

    val normalizedStatus = tx.status.trim().uppercase(Locale.US)
    val isPending = normalizedStatus == Phase1LedgerRules.STATUS_PENDING
    val isRejected = normalizedStatus == Phase1LedgerRules.STATUS_REJECTED
    val isExpired = normalizedStatus == Phase1LedgerRules.STATUS_EXPIRED
    val isCancelled = normalizedStatus == Phase1LedgerRules.STATUS_CANCELLED

    val statusLabel = remember(normalizedStatus) {
        Phase1LedgerRules.formatTransactionStatusBadge(normalizedStatus)
    }

    val statusColor = when (normalizedStatus) {
        Phase1LedgerRules.STATUS_PENDING -> GoldAccent
        Phase1LedgerRules.STATUS_EXPIRED -> Color(0xFFF59E0B)
        Phase1LedgerRules.STATUS_CANCELLED -> SilverGray
        Phase1LedgerRules.STATUS_REJECTED -> LossRed
        else -> EmeraldGreen
    }

    val amountColor = when {
        isPending -> GoldAccent
        isExpired -> Color(0xFFF59E0B)
        isCancelled -> SilverGray
        isRejected -> LossRed
        isReward -> GoldAccent
        isInvestmentReturn -> EmeraldGreen
        isPositive -> EmeraldGreen
        else -> LossRed
    }

    val categoryColor = when {
        tx.type == "DEPOSIT" -> EmeraldGreen
        tx.type == "WITHDRAWAL" -> ElectricBlue
        isInvestmentReturn -> EmeraldGreen
        isReward -> GoldAccent
        else -> SilverGray
    }

    val categoryIcon = when {
        tx.type == "DEPOSIT" -> Icons.Default.ArrowDownward
        tx.type == "WITHDRAWAL" -> Icons.Default.ArrowUpward
        isInvestmentReturn -> Icons.AutoMirrored.Filled.TrendingUp
        isReward -> Icons.Default.CardGiftcard
        else -> Icons.Default.AccountBalanceWallet
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (onClick != null) {
                    Modifier.clickable(onClick = onClick)
                } else {
                    Modifier
                }
            )
            .testTag("tx_item_$refId"),
        colors = CardDefaults.cardColors(containerColor = cardContainerColor),
        border = BorderStroke(
            width = 1.dp,
            color = when {
                existingReport != null -> disputeStatusAccentColor(DisputeStatus.fromCode(existingReport.disputeStatus)).copy(alpha = 0.6f)
                isPending -> GoldAccent.copy(alpha = 0.4f)
                isExpired -> Color(0xFFF59E0B).copy(alpha = 0.45f)
                isCancelled -> SilverGray.copy(alpha = 0.3f)
                isRejected -> LossRed.copy(alpha = 0.4f)
                else -> BorderColor
            }
        )
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 11.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(categoryColor.copy(alpha = 0.14f))
                        .border(1.dp, categoryColor.copy(alpha = 0.35f), RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = categoryIcon,
                        contentDescription = formatTransactionTypeLabel(tx.type),
                        tint = categoryColor,
                        modifier = Modifier.size(18.dp)
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = tx.planName.ifBlank { formatTransactionTypeLabel(tx.type) },
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = formatTransactionTypeLabel(tx.type),
                            color = categoryColor.copy(alpha = 0.9f),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (!tx.depositMethod.isNullOrBlank()) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(Color.White.copy(alpha = 0.08f))
                                    .padding(horizontal = 4.dp, vertical = 1.dp)
                            ) {
                                Text(
                                    text = tx.depositMethod,
                                    color = SilverGray,
                                    fontSize = 8.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    val dateStr = remember(tx.timestamp) {
                        SimpleDateFormat("MMM dd, yyyy • hh:mm a", Locale.getDefault()).format(Date(tx.timestamp))
                    }
                    Text(
                        text = dateStr,
                        color = DarkGreyText,
                        fontSize = 10.sp
                    )
                }

                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = "$prefix$${String.format(Locale.getDefault(), "%,.2f", kotlin.math.abs(tx.totalAmount))}",
                        color = if (isRejected || isCancelled) DarkGreyText else amountColor,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.ExtraBold,
                        fontFamily = FontFamily.Monospace
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(statusColor.copy(alpha = 0.12f))
                            .border(1.dp, statusColor, RoundedCornerShape(6.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = statusLabel,
                            color = statusColor,
                            fontSize = 8.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }
            }

            // Visible Quick-Action Footer Strip: Copyable Reference ID + Details + Prominent Report / Track CTA
            HorizontalDivider(color = BorderColor.copy(alpha = 0.55f))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(DeepObsidian.copy(alpha = 0.55f))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(GoldAccent.copy(alpha = 0.1f))
                        .border(1.dp, GoldAccent.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                        .clickable {
                            clipboard.setText(AnnotatedString(refId))
                            Toast.makeText(context, "Reference ID $refId copied!", Toast.LENGTH_SHORT).show()
                        }
                        .padding(horizontal = 8.dp, vertical = 5.dp)
                        .testTag("tx_card_copy_ref_$refId"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = "REF #$refId",
                        color = GoldAccent,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        fontFamily = FontFamily.Monospace
                    )
                    Icon(
                        imageVector = Icons.Default.ContentCopy,
                        contentDescription = "Copy reference ID $refId",
                        tint = GoldAccent,
                        modifier = Modifier.size(12.dp)
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (onCancelClick != null) {
                        Row(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(8.dp))
                                .background(LossRed.copy(alpha = 0.14f))
                                .border(1.dp, LossRed.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                                .clickable(onClick = onCancelClick)
                                .padding(horizontal = 9.dp, vertical = 6.dp)
                                .testTag("tx_card_cancel_btn_$refId"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Cancel,
                                contentDescription = "Cancel pending request",
                                tint = LossRed,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = "Cancel",
                                color = LossRed,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1
                            )
                        }
                    }

                    if (onClick != null) {
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color.White.copy(alpha = 0.06f))
                                .border(1.dp, BorderColor, RoundedCornerShape(8.dp))
                                .clickable(onClick = onClick)
                                .padding(horizontal = 9.dp, vertical = 6.dp)
                                .testTag("tx_card_details_btn_$refId"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Details",
                                color = SilverGray,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    if (existingReport != null) {
                        val dispute = DisputeStatus.fromCode(existingReport.disputeStatus)
                        val disputeColor = disputeStatusAccentColor(dispute)
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(disputeColor.copy(alpha = 0.16f))
                                .border(1.dp, disputeColor.copy(alpha = 0.75f), RoundedCornerShape(8.dp))
                                .clickable {
                                    (onTrackReportClick ?: onClick)?.invoke()
                                }
                                .padding(horizontal = 9.dp, vertical = 5.dp)
                                .testTag("tx_card_report_status_$refId"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Flag,
                                contentDescription = "Dispute status ${dispute.displayLabel}",
                                tint = disputeColor,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = "${dispute.displayLabel} • Track",
                                color = disputeColor,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun TransactionDetailDialog(
    tx: InvestmentTransaction,
    existingReport: TransactionReport?,
    onDismiss: () -> Unit,
    onReportClick: (() -> Unit)? = null,
    onViewInReportsTab: () -> Unit,
    user: User? = null
) {
    val receipt = remember(tx, user) {
        TransactionReceiptMapper.fromInvestmentTransaction(tx = tx, user = user)
    }
    TransactionReceiptModal(
        receipt = receipt,
        onDismiss = onDismiss,
        existingReport = existingReport,
        onReportClick = onReportClick,
        onViewInReportsTab = onViewInReportsTab
    )
}

@Composable
private fun ReportTransactionReasonDialog(
    tx: InvestmentTransaction,
    onDismiss: () -> Unit,
    onSubmit: (String) -> Unit
) {
    val refId = remember(tx) { tx.resolvedReferenceId() }
    var reasonText by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    val quickReasons = listOf(
        "Balance was not updated",
        "Wrong amount credited or deducted",
        "Withdrawal payout delayed",
        "Duplicate transaction logged",
        "Unrecognized transaction"
    )

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp)
                .padding(16.dp),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
            border = BorderStroke(1.5.dp, LossRed.copy(alpha = 0.6f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "REPORT TRANSACTION • REF #$refId",
                    color = LossRed,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.8.sp
                )
                Text(
                    text = "Submitting this report automatically logs the transaction into the Reports tab and notifies the Admin team.",
                    color = SilverGray,
                    fontSize = 12.sp,
                    lineHeight = 17.sp
                )

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "QUICK SELECT REASON",
                        color = DarkGreyText,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                    quickReasons.forEach { preset ->
                        val selected = reasonText == preset
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (selected) GoldAccent.copy(alpha = 0.14f) else DeepObsidian)
                                .border(
                                    1.dp,
                                    if (selected) GoldAccent else BorderColor,
                                    RoundedCornerShape(10.dp)
                                )
                                .clickable {
                                    reasonText = preset
                                    errorMessage = null
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            Text(
                                text = preset,
                                color = if (selected) GoldAccent else Color.White,
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = reasonText,
                    onValueChange = {
                        reasonText = it
                        errorMessage = null
                    },
                    label = { Text("Reason for Report") },
                    placeholder = { Text("Describe what happened with Ref #$refId...") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("tx_report_reason_input"),
                    minLines = 3,
                    maxLines = 5,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = GoldAccent,
                        unfocusedBorderColor = BorderColor,
                        focusedLabelColor = GoldAccent,
                        unfocusedLabelColor = SilverGray,
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White
                    )
                )

                if (errorMessage != null) {
                    Text(
                        text = errorMessage!!,
                        color = LossRed,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp),
                        border = BorderStroke(1.dp, BorderColor),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            text = "CANCEL",
                            color = SilverGray,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Button(
                        onClick = {
                            if (reasonText.trim().isBlank()) {
                                errorMessage = "Please enter or select a reason before submitting."
                            } else {
                                onSubmit(reasonText.trim())
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("tx_submit_report_btn"),
                        colors = ButtonDefaults.buttonColors(containerColor = LossRed),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            text = "SUBMIT REPORT",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }
            }
        }
    }
}
