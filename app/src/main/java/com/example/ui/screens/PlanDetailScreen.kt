package com.example.ui.screens

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.InvestmentPlan
import com.example.ui.InvestmentViewModel
import com.example.ui.components.PlanDetailSkeleton
import com.example.ui.components.rememberSkeletonLoadingState
import com.example.ui.theme.BorderColor
import com.example.ui.theme.DarkGreyText
import com.example.ui.theme.DarkSlateCard
import com.example.ui.theme.DeepObsidian
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.EmeraldGreen
import com.example.ui.theme.GoldAccent
import com.example.ui.theme.SilverGray
import java.util.Locale
import kotlin.math.ceil

data class PlanDetailMetrics(
    val costUsd: Double,
    val costNgn: Double,
    val depositRate: Double,
    val dailyPercentage: Double,
    val dailyPayoutUsd: Double,
    val dailyPayoutNgn: Double,
    val durationDays: Int,
    val totalPayoutUsd: Double,
    val totalPayoutNgn: Double,
    val totalPayoutPercent: Double,
    val pureProfitUsd: Double,
    val pureProfitNgn: Double,
    val pureProfitPercent: Double,
    val hasPureProfitAboveCost: Boolean,
    val daysToCollectPrincipal: Int,
    val recoversPrincipalWithinTerm: Boolean,
    val pureProfitDaysRemaining: Int,
    val principalCollectedAtBreakEvenUsd: Double,
    val principalCollectedAtBreakEvenNgn: Double,
    val walletBalanceUsd: Double,
    val walletBalanceNgn: Double,
    val canAfford: Boolean,
    val shortfallUsd: Double,
    val shortfallNgn: Double,
    val suggestedDepositUsd: Double,
    val remainingAfterPurchaseUsd: Double
)

fun computePlanDetailMetrics(
    plan: InvestmentPlan,
    depositRate: Double,
    walletBalanceUsd: Double,
    minDepositUsd: Double = 3.0
): PlanDetailMetrics {
    val costUsd = plan.amount.coerceAtLeast(0.0)
    val safeRate = depositRate.takeIf { it > 0.0 } ?: 1492.52
    val costNgn = costUsd * safeRate

    val dailyPct = plan.dailyPercentage.coerceAtLeast(0.0)
    val dailyUsd = costUsd * (dailyPct / 100.0)
    val dailyNgn = dailyUsd * safeRate

    val duration = plan.durationDays.coerceAtLeast(1)
    val totalPayoutUsd = dailyUsd * duration
    val totalPayoutNgn = totalPayoutUsd * safeRate
    val totalPayoutPercent = dailyPct * duration

    val hasPureProfitAboveCost = totalPayoutUsd > costUsd + 1e-6
    val pureProfitUsd = (totalPayoutUsd - costUsd).coerceAtLeast(0.0)
    val pureProfitNgn = pureProfitUsd * safeRate
    val pureProfitPercent = if (costUsd > 0.0 && hasPureProfitAboveCost) {
        (pureProfitUsd / costUsd) * 100.0
    } else {
        0.0
    }

    val recoveryDays = if (dailyPct > 0.0) ceil(100.0 / dailyPct).toInt() else Int.MAX_VALUE
    val recoversWithinTerm = recoveryDays <= duration
    val profitDaysRemaining = (duration - recoveryDays).coerceAtLeast(0)
    val breakEvenUsd = if (dailyPct > 0.0) dailyUsd * recoveryDays else 0.0
    val breakEvenNgn = breakEvenUsd * safeRate

    val safeWallet = walletBalanceUsd.coerceAtLeast(0.0)
    val walletNgn = safeWallet * safeRate
    val canAfford = safeWallet + 1e-6 >= costUsd
    val shortfallUsd = (costUsd - safeWallet).coerceAtLeast(0.0)
    val shortfallNgn = shortfallUsd * safeRate
    val suggestedDeposit = if (shortfallUsd > 0.0) maxOf(shortfallUsd, minDepositUsd.coerceAtLeast(0.0)) else 0.0
    val remainingAfterPurchase = (safeWallet - costUsd).coerceAtLeast(0.0)

    return PlanDetailMetrics(
        costUsd = costUsd,
        costNgn = costNgn,
        depositRate = safeRate,
        dailyPercentage = dailyPct,
        dailyPayoutUsd = dailyUsd,
        dailyPayoutNgn = dailyNgn,
        durationDays = duration,
        totalPayoutUsd = totalPayoutUsd,
        totalPayoutNgn = totalPayoutNgn,
        totalPayoutPercent = totalPayoutPercent,
        pureProfitUsd = pureProfitUsd,
        pureProfitNgn = pureProfitNgn,
        pureProfitPercent = pureProfitPercent,
        hasPureProfitAboveCost = hasPureProfitAboveCost,
        daysToCollectPrincipal = recoveryDays,
        recoversPrincipalWithinTerm = recoversWithinTerm,
        pureProfitDaysRemaining = profitDaysRemaining,
        principalCollectedAtBreakEvenUsd = breakEvenUsd,
        principalCollectedAtBreakEvenNgn = breakEvenNgn,
        walletBalanceUsd = safeWallet,
        walletBalanceNgn = walletNgn,
        canAfford = canAfford,
        shortfallUsd = shortfallUsd,
        shortfallNgn = shortfallNgn,
        suggestedDepositUsd = suggestedDeposit,
        remainingAfterPurchaseUsd = remainingAfterPurchase
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlanDetailScreen(
    planId: String,
    viewModel: InvestmentViewModel,
    onBack: () -> Unit,
    onNavigateToDeposit: (Double) -> Unit = {}
) {
    val plans by viewModel.allPlans.collectAsState()
    val plan = remember(plans, planId) { plans.find { it.id == planId } }
    val activeUser by viewModel.currentUser.collectAsState()
    val settingsUpdateTick by viewModel.settingsUpdateTick.collectAsState()
    val depositRate = remember(settingsUpdateTick) { viewModel.getAdminNairaRate() }
    val minDeposit = remember(settingsUpdateTick) { viewModel.getMinDeposit() }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Plan Details",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back to Market",
                            tint = Color.White
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = DeepObsidian.copy(alpha = 0.78f))
            )
        }
    ) { innerPadding ->
        val isShowingSkeleton = rememberSkeletonLoadingState(
            dataReady = plan != null,
            refreshTrigger = planId
        )

        Crossfade(
            targetState = isShowingSkeleton,
            animationSpec = tween(durationMillis = 250),
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            label = "plan_detail_skeleton_crossfade"
        ) { showSkeleton ->
            if (showSkeleton || plan == null) {
                PlanDetailSkeleton(
                    showTopBar = false,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                val metrics = remember(plan, depositRate, activeUser?.cashBalance, minDeposit) {
                    computePlanDetailMetrics(
                        plan = plan,
                        depositRate = depositRate,
                        walletBalanceUsd = activeUser?.cashBalance ?: 0.0,
                        minDepositUsd = minDeposit
                    )
                }
                val tier = remember(plan, plans) {
                    com.example.data.PlanTierRules.resolvePlanTier(plan, plans)
                }

                PlanDetailContent(
                    plan = plan,
                    metrics = metrics,
                    tier = tier,
                    onBuyPlan = {
                        viewModel.buyPlan(plan.id)
                        onBack()
                    },
                    onQuickDeposit = { onNavigateToDeposit(metrics.suggestedDepositUsd) },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}

@Composable
fun PlanDetailContent(
    plan: InvestmentPlan,
    metrics: PlanDetailMetrics,
    onBuyPlan: () -> Unit,
    onQuickDeposit: () -> Unit,
    modifier: Modifier = Modifier,
    tier: com.example.data.PlanVisualTier = com.example.data.PlanVisualTier.STARTER
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .widthIn(max = 600.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // 1. Calm Hero Plan Cost & Deposit Rate Card
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
                border = BorderStroke(1.dp, tier.accentColor().copy(alpha = 0.4f))
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    PlanTierBanner(
                        tier = tier,
                        isOfficial = plan.isAdminCreated,
                        height = 82.dp
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = plan.name,
                            color = Color.White,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(GoldAccent.copy(alpha = 0.12f))
                                .border(1.dp, GoldAccent.copy(alpha = 0.35f), RoundedCornerShape(50))
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "Rate: ₦${formatNgn(metrics.depositRate)}/$1",
                                color = GoldAccent,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier.testTag("plan_detail_rate_badge")
                            )
                        }
                    }

                    // Cost Conversion Well
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                Brush.linearGradient(
                                    colors = listOf(DeepObsidian, Color(0xFF111824))
                                )
                            )
                            .border(1.dp, BorderColor, RoundedCornerShape(12.dp))
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "CONTRACT COST",
                                    color = DarkGreyText,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.8.sp
                                )
                                Text(
                                    text = "$${formatUsd(metrics.costUsd)}",
                                    color = Color.White,
                                    fontSize = 23.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontFamily = FontFamily.Monospace,
                                    modifier = Modifier.testTag("plan_detail_cost_usd")
                                )
                                Text(
                                    text = "≈ ₦${formatNgn(metrics.costNgn)} NGN",
                                    color = GoldAccent,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace,
                                    modifier = Modifier.testTag("plan_detail_cost_ngn")
                                )
                            }

                            Column(
                                horizontalAlignment = Alignment.End,
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = "DURATION",
                                    color = DarkGreyText,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.8.sp
                                )
                                Text(
                                    text = "${metrics.durationDays} Days",
                                    color = ElectricBlue,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontFamily = FontFamily.Monospace
                                )
                                Text(
                                    text = "+${formatPercent(metrics.dailyPercentage)}% daily",
                                    color = EmeraldGreen,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            // 2. Daily Payout, Pure Profit vs Total Payout, and Plain-Language Payback Strip
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
                border = BorderStroke(1.dp, BorderColor)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Daily Return Row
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
                                    .size(32.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(EmeraldGreen.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.TrendingUp,
                                    contentDescription = "Daily return",
                                    tint = EmeraldGreen,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            Column {
                                Text(
                                    text = "DAILY PAYOUT (${formatPercent(metrics.dailyPercentage)}%)",
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.5.sp
                                )
                                Text(
                                    text = "Paid every 24h",
                                    color = DarkGreyText,
                                    fontSize = 10.sp
                                )
                            }
                        }

                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = "+$${formatUsd(metrics.dailyPayoutUsd)} / day",
                                color = EmeraldGreen,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.ExtraBold,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier.testTag("plan_detail_daily_usd")
                            )
                            Text(
                                text = "+₦${formatNgn(metrics.dailyPayoutNgn)} NGN",
                                color = GoldAccent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier.testTag("plan_detail_daily_ngn")
                            )
                        }
                    }

                    HorizontalDivider(color = BorderColor.copy(alpha = 0.6f))

                    // Pure Profit vs Total Payout over full duration
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Left: Pure Profit
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(EmeraldGreen.copy(alpha = 0.08f))
                                .border(1.dp, EmeraldGreen.copy(alpha = 0.28f), RoundedCornerShape(12.dp))
                                .padding(11.dp)
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    text = "PURE PROFIT",
                                    color = EmeraldGreen,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = 0.5.sp
                                )
                                Text(
                                    text = if (metrics.hasPureProfitAboveCost) {
                                        "+$${formatUsd(metrics.pureProfitUsd)}"
                                    } else {
                                        "$${formatUsd(metrics.pureProfitUsd)}"
                                    },
                                    color = Color.White,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontFamily = FontFamily.Monospace,
                                    modifier = Modifier.testTag("plan_detail_pure_profit_usd")
                                )
                                Text(
                                    text = if (metrics.hasPureProfitAboveCost) {
                                        "+₦${formatNgn(metrics.pureProfitNgn)}"
                                    } else {
                                        "₦${formatNgn(metrics.pureProfitNgn)}"
                                    },
                                    color = EmeraldGreen,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace,
                                    modifier = Modifier.testTag("plan_detail_pure_profit_ngn")
                                )
                                Text(
                                    text = if (metrics.hasPureProfitAboveCost) {
                                        "+${formatPercent(metrics.pureProfitPercent)}% net gain"
                                    } else {
                                        "Below 100% cost"
                                    },
                                    color = SilverGray,
                                    fontSize = 9.sp
                                )
                            }
                        }

                        // Right: Total Payout
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(GoldAccent.copy(alpha = 0.08f))
                                .border(1.dp, GoldAccent.copy(alpha = 0.28f), RoundedCornerShape(12.dp))
                                .padding(11.dp)
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    text = "TOTAL PAYOUT",
                                    color = GoldAccent,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = 0.5.sp
                                )
                                Text(
                                    text = "$${formatUsd(metrics.totalPayoutUsd)}",
                                    color = Color.White,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontFamily = FontFamily.Monospace,
                                    modifier = Modifier.testTag("plan_detail_total_payout_usd")
                                )
                                Text(
                                    text = "₦${formatNgn(metrics.totalPayoutNgn)}",
                                    color = GoldAccent,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace,
                                    modifier = Modifier.testTag("plan_detail_total_payout_ngn")
                                )
                                Text(
                                    text = "${formatPercent(metrics.totalPayoutPercent)}% in ${metrics.durationDays} days",
                                    color = SilverGray,
                                    fontSize = 9.sp
                                )
                            }
                        }
                    }

                    // Compact, Plain-Language Initial Amount Back Strip
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(DeepObsidian)
                            .border(1.dp, BorderColor, RoundedCornerShape(10.dp))
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Schedule,
                                    contentDescription = "Days to get your money back",
                                    tint = GoldAccent,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = "Get your $${formatUsd(metrics.costUsd)} back",
                                    color = SilverGray,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Text(
                                text = when {
                                    metrics.daysToCollectPrincipal == Int.MAX_VALUE -> "N/A"
                                    metrics.recoversPrincipalWithinTerm -> "In ${metrics.daysToCollectPrincipal} days"
                                    else -> "Needs ${metrics.daysToCollectPrincipal} days"
                                },
                                color = GoldAccent,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.ExtraBold,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier.testTag("plan_detail_recovery_days")
                            )
                        }

                        if (metrics.daysToCollectPrincipal != Int.MAX_VALUE) {
                            val recoveryFraction = if (metrics.recoversPrincipalWithinTerm) {
                                (metrics.daysToCollectPrincipal.toFloat() / metrics.durationDays.toFloat())
                                    .coerceIn(0.08f, 1f)
                            } else {
                                1f
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(5.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(BorderColor)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .weight(recoveryFraction)
                                        .height(5.dp)
                                        .background(GoldAccent)
                                )
                                if (recoveryFraction < 0.999f) {
                                    Box(
                                        modifier = Modifier
                                            .weight(1f - recoveryFraction)
                                            .height(5.dp)
                                            .background(EmeraldGreen)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 3. Wallet Balance Readiness & Quick Deposit Shortcut Card
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
                border = BorderStroke(
                    width = 1.dp,
                    color = if (metrics.canAfford) EmeraldGreen.copy(alpha = 0.4f) else GoldAccent.copy(alpha = 0.4f)
                )
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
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
                            Icon(
                                imageVector = Icons.Default.AccountBalanceWallet,
                                contentDescription = "Wallet balance",
                                tint = if (metrics.canAfford) EmeraldGreen else GoldAccent,
                                modifier = Modifier.size(17.dp)
                            )
                            Text(
                                text = "WALLET BALANCE",
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.6.sp
                            )
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "$${formatUsd(metrics.walletBalanceUsd)}",
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.ExtraBold,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier.testTag("plan_detail_wallet_usd")
                            )
                            Text(
                                text = "(₦${formatNgn(metrics.walletBalanceNgn)})",
                                color = SilverGray,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }

                    if (metrics.canAfford) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(EmeraldGreen.copy(alpha = 0.1f))
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = null,
                                tint = EmeraldGreen,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = "Ready • $${formatUsd(metrics.remainingAfterPurchaseUsd)} remains after purchase",
                                color = EmeraldGreen,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.testTag("plan_detail_ready_status")
                            )
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(GoldAccent.copy(alpha = 0.1f))
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = "Need +$${formatUsd(metrics.shortfallUsd)} (₦${formatNgn(metrics.shortfallNgn)} NGN) more to buy.",
                                color = GoldAccent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.testTag("plan_detail_shortfall_text")
                            )
                        }

                        OutlinedButton(
                            onClick = onQuickDeposit,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("plan_detail_quick_deposit_btn"),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, GoldAccent),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = GoldAccent),
                            contentPadding = PaddingValues(horizontal = 16.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.AddCircleOutline,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "DEPOSIT $${formatUsd(metrics.suggestedDepositUsd)} (₦${formatNgn(metrics.suggestedDepositUsd * metrics.depositRate)}) NOW",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 0.4.sp
                            )
                        }
                    }
                }
            }
        }

        // Pinned Calm Purchase Action Bar
        Box(
            modifier = Modifier
                .widthIn(max = 600.dp)
                .fillMaxWidth()
                .background(DeepObsidian.copy(alpha = 0.92f))
                .border(BorderStroke(1.dp, BorderColor))
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            Button(
                onClick = onBuyPlan,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("plan_detail_buy_btn"),
                colors = ButtonDefaults.buttonColors(
                    containerColor = EmeraldGreen,
                    disabledContainerColor = BorderColor,
                    disabledContentColor = DarkGreyText
                ),
                shape = RoundedCornerShape(12.dp),
                enabled = metrics.canAfford
            ) {
                Text(
                    text = if (metrics.canAfford) {
                        "BUY & DEPLOY FOR $${formatUsd(metrics.costUsd)}"
                    } else {
                        "INSUFFICIENT BALANCE • FUND WALLET FIRST"
                    },
                    color = if (metrics.canAfford) DeepObsidian else DarkGreyText,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 12.sp,
                    letterSpacing = 0.5.sp
                )
            }
        }
    }
}

private fun formatUsd(amount: Double): String = String.format(Locale.US, "%,.2f", amount)

private fun formatNgn(amount: Double): String = String.format(Locale.US, "%,.2f", amount)

private fun formatPercent(pct: Double): String =
    if (pct % 1.0 == 0.0) String.format(Locale.US, "%.0f", pct) else String.format(Locale.US, "%.1f", pct)
