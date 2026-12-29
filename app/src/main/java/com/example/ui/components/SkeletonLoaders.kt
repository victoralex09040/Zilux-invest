package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.ui.theme.BorderColor
import com.example.ui.theme.DarkSlateCard
import com.example.ui.theme.DeepObsidian
import com.example.ui.theme.EmeraldGreen
import com.example.ui.theme.GoldAccent
import kotlinx.coroutines.delay

const val ZELOX_SKELETON_MIN_DURATION_MS = 850L
const val ZELOX_SKELETON_SWEEP_DURATION_MS = 900

private val SlateBoneBase = Color(0xFF1E2634)
private val SlateBoneMid = Color(0xFF263143)
private val EmeraldGlowCrest = lerp(SlateBoneMid, EmeraldGreen, 0.14f)

enum class ZeloxSkeletonKind {
    DASHBOARD,
    MY_PLANS,
    MARKET,
    HISTORY,
    PLAN_DETAIL
}

fun shouldDisplaySkeleton(
    dataReady: Boolean,
    minWindowElapsed: Boolean,
    isRefreshing: Boolean = false
): Boolean = !dataReady || !minWindowElapsed || isRefreshing

fun resolveSkeletonKindForRoute(route: String?): ZeloxSkeletonKind = when {
    route == null -> ZeloxSkeletonKind.DASHBOARD
    route.startsWith("plan_detail") -> ZeloxSkeletonKind.PLAN_DETAIL
    route == "my_plans" -> ZeloxSkeletonKind.MY_PLANS
    route == "market" -> ZeloxSkeletonKind.MARKET
    route == "transactions" -> ZeloxSkeletonKind.HISTORY
    else -> ZeloxSkeletonKind.DASHBOARD
}

@Composable
fun rememberSkeletonLoadingState(
    dataReady: Boolean,
    refreshTrigger: Any? = Unit,
    minDurationMs: Long = ZELOX_SKELETON_MIN_DURATION_MS,
    isRefreshing: Boolean = false
): Boolean {
    var refreshEpoch by remember { mutableIntStateOf(0) }
    LaunchedEffect(isRefreshing) {
        if (isRefreshing) {
            refreshEpoch++
        }
    }

    var minWindowElapsed by remember(refreshTrigger, refreshEpoch) { mutableStateOf(false) }
    LaunchedEffect(refreshTrigger, refreshEpoch, minDurationMs) {
        minWindowElapsed = false
        delay(minDurationMs)
        minWindowElapsed = true
    }

    return shouldDisplaySkeleton(
        dataReady = dataReady,
        minWindowElapsed = minWindowElapsed,
        isRefreshing = isRefreshing
    )
}

@Composable
fun rememberZeloxShimmerBrush(): Brush {
    val transition = rememberInfiniteTransition(label = "zelox_shimmer_transition")
    val progress by transition.animateFloat(
        initialValue = -0.6f,
        targetValue = 1.8f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = ZELOX_SKELETON_SWEEP_DURATION_MS,
                easing = FastOutSlowInEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "zelox_shimmer_progress"
    )

    val startX = progress * 650f
    val startY = progress * 420f
    val span = 420f

    return Brush.linearGradient(
        colors = listOf(
            SlateBoneBase,
            SlateBoneMid,
            EmeraldGlowCrest,
            SlateBoneMid,
            SlateBoneBase
        ),
        start = Offset(startX, startY),
        end = Offset(startX + span, startY + span)
    )
}

@Composable
fun SkeletonBone(
    brush: Brush,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(8.dp)
) {
    Box(
        modifier = modifier
            .clip(shape)
            .background(brush)
    )
}

@Composable
fun RouteAwareSessionSkeleton(
    route: String?,
    modifier: Modifier = Modifier
) {
    when (resolveSkeletonKindForRoute(route)) {
        ZeloxSkeletonKind.DASHBOARD -> DashboardSkeleton(modifier = modifier)
        ZeloxSkeletonKind.MY_PLANS -> MyPlansSkeleton(modifier = modifier)
        ZeloxSkeletonKind.MARKET -> MarketSkeleton(modifier = modifier)
        ZeloxSkeletonKind.HISTORY -> HistorySkeleton(modifier = modifier)
        ZeloxSkeletonKind.PLAN_DETAIL -> PlanDetailSkeleton(modifier = modifier)
    }
}

@Composable
fun DashboardSkeleton(modifier: Modifier = Modifier) {
    val brush = rememberZeloxShimmerBrush()
    Column(
        modifier = modifier
            .fillMaxSize()
            .semantics { contentDescription = "Loading dashboard" }
            .testTag("dashboard_skeleton")
    ) {
        // Top identity header matching ZELOX + Notice / Alerts pills
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                SkeletonBone(brush = brush, modifier = Modifier.size(38.dp), shape = CircleShape)
                SkeletonBone(brush = brush, modifier = Modifier.width(74.dp).height(18.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SkeletonBone(
                    brush = brush,
                    modifier = Modifier.width(72.dp).height(30.dp),
                    shape = RoundedCornerShape(30.dp)
                )
                SkeletonBone(
                    brush = brush,
                    modifier = Modifier.width(72.dp).height(30.dp),
                    shape = RoundedCornerShape(30.dp)
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Hero Balance Vault Skeleton Card
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(DarkSlateCard)
                    .border(
                        width = 1.5.dp,
                        color = EmeraldGreen.copy(alpha = 0.25f),
                        shape = RoundedCornerShape(16.dp)
                    )
                    .padding(16.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SkeletonBone(brush = brush, modifier = Modifier.width(136.dp).height(15.dp))
                        SkeletonBone(
                            brush = brush,
                            modifier = Modifier.width(92.dp).height(22.dp),
                            shape = RoundedCornerShape(50)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        SkeletonBone(brush = brush, modifier = Modifier.width(104.dp).height(10.dp))
                        SkeletonBone(brush = brush, modifier = Modifier.width(88.dp).height(10.dp))
                    }

                    SkeletonBone(
                        brush = brush,
                        modifier = Modifier.width(176.dp).height(28.dp),
                        shape = RoundedCornerShape(10.dp)
                    )

                    // NGN Equivalent highlight strip
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(EmeraldGreen.copy(alpha = 0.06f))
                            .border(1.dp, EmeraldGreen.copy(alpha = 0.2f), RoundedCornerShape(10.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            SkeletonBone(brush = brush, modifier = Modifier.width(96.dp).height(11.dp))
                            SkeletonBone(brush = brush, modifier = Modifier.width(110.dp).height(12.dp))
                        }
                    }

                    // 3-metric bar (Deposited / Withdrawn / Invest Profit)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(DeepObsidian.copy(alpha = 0.8f))
                            .border(1.dp, BorderColor, RoundedCornerShape(12.dp))
                            .padding(horizontal = 10.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        repeat(3) { index ->
                            Column(
                                modifier = Modifier.weight(1f),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                SkeletonBone(brush = brush, modifier = Modifier.width(54.dp).height(9.dp))
                                SkeletonBone(brush = brush, modifier = Modifier.width(64.dp).height(13.dp))
                            }
                            if (index < 2) {
                                Box(
                                    modifier = Modifier
                                        .width(1.dp)
                                        .height(26.dp)
                                        .background(BorderColor)
                                )
                            }
                        }
                    }
                }
            }

            // Daily Arrival Bonus Skeleton Card
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
                border = BorderStroke(1.dp, BorderColor)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        SkeletonBone(
                            brush = brush,
                            modifier = Modifier.size(38.dp),
                            shape = RoundedCornerShape(10.dp)
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            SkeletonBone(brush = brush, modifier = Modifier.width(126.dp).height(13.dp))
                            SkeletonBone(brush = brush, modifier = Modifier.width(96.dp).height(10.dp))
                        }
                    }
                    SkeletonBone(
                        brush = brush,
                        modifier = Modifier.width(74.dp).height(32.dp),
                        shape = RoundedCornerShape(10.dp)
                    )
                }
            }

            // Quick Actions 2x2 Grid Skeleton
            repeat(2) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    repeat(2) {
                        Card(
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
                            border = BorderStroke(1.dp, BorderColor)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                SkeletonBone(
                                    brush = brush,
                                    modifier = Modifier.size(34.dp),
                                    shape = RoundedCornerShape(9.dp)
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    SkeletonBone(brush = brush, modifier = Modifier.width(68.dp).height(12.dp))
                                    SkeletonBone(brush = brush, modifier = Modifier.width(48.dp).height(9.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun MyPlansSkeleton(modifier: Modifier = Modifier) {
    val brush = rememberZeloxShimmerBrush()
    Column(
        modifier = modifier
            .fillMaxSize()
            .semantics { contentDescription = "Loading active plans" }
            .testTag("my_plans_skeleton")
    ) {
        // Top Bar silhouette
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp)
                .background(DarkSlateCard.copy(alpha = 0.85f))
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            SkeletonBone(brush = brush, modifier = Modifier.width(210.dp).height(16.dp))
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            SkeletonBone(brush = brush, modifier = Modifier.width(230.dp).height(11.dp))

            repeat(3) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
                    border = BorderStroke(1.dp, EmeraldGreen.copy(alpha = 0.22f))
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
                            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                SkeletonBone(brush = brush, modifier = Modifier.width(136.dp).height(15.dp))
                                SkeletonBone(brush = brush, modifier = Modifier.width(96.dp).height(10.dp))
                            }
                            SkeletonBone(
                                brush = brush,
                                modifier = Modifier.width(72.dp).height(22.dp),
                                shape = RoundedCornerShape(50)
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                SkeletonBone(brush = brush, modifier = Modifier.width(66.dp).height(10.dp))
                                SkeletonBone(brush = brush, modifier = Modifier.width(86.dp).height(16.dp))
                            }
                            Column(
                                horizontalAlignment = Alignment.End,
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                SkeletonBone(brush = brush, modifier = Modifier.width(60.dp).height(10.dp))
                                SkeletonBone(brush = brush, modifier = Modifier.width(82.dp).height(15.dp))
                            }
                        }

                        SkeletonBone(
                            brush = brush,
                            modifier = Modifier.fillMaxWidth().height(8.dp),
                            shape = RoundedCornerShape(50)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun MarketSkeleton(modifier: Modifier = Modifier) {
    val brush = rememberZeloxShimmerBrush()
    Column(
        modifier = modifier
            .fillMaxSize()
            .semantics { contentDescription = "Loading market plans" }
            .testTag("market_skeleton")
    ) {
        // TopAppBar silhouette
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(DeepObsidian.copy(alpha = 0.72f))
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            SkeletonBone(brush = brush, modifier = Modifier.width(128.dp).height(10.dp))
            SkeletonBone(brush = brush, modifier = Modifier.width(196.dp).height(16.dp))
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Emerald Info Banner Skeleton
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = EmeraldGreen.copy(alpha = 0.06f)),
                border = BorderStroke(1.dp, EmeraldGreen.copy(alpha = 0.22f))
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SkeletonBone(brush = brush, modifier = Modifier.size(20.dp), shape = CircleShape)
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        SkeletonBone(brush = brush, modifier = Modifier.fillMaxWidth(0.88f).height(11.dp))
                        SkeletonBone(brush = brush, modifier = Modifier.fillMaxWidth(0.55f).height(10.dp))
                    }
                }
            }

            // 3 Investment Plan Card Skeletons
            repeat(3) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
                    border = BorderStroke(1.dp, BorderColor)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SkeletonBone(brush = brush, modifier = Modifier.width(114.dp).height(10.dp))
                            SkeletonBone(
                                brush = brush,
                                modifier = Modifier.width(72.dp).height(18.dp),
                                shape = RoundedCornerShape(4.dp)
                            )
                        }

                        Spacer(modifier = Modifier.height(10.dp))
                        SkeletonBone(brush = brush, modifier = Modifier.width(156.dp).height(17.dp))
                        Spacer(modifier = Modifier.height(6.dp))
                        SkeletonBone(brush = brush, modifier = Modifier.fillMaxWidth(0.84f).height(11.dp))

                        Spacer(modifier = Modifier.height(12.dp))
                        HorizontalDivider(color = BorderColor)
                        Spacer(modifier = Modifier.height(12.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                SkeletonBone(brush = brush, modifier = Modifier.width(78.dp).height(10.dp))
                                SkeletonBone(brush = brush, modifier = Modifier.width(92.dp).height(20.dp))
                            }
                            Column(
                                horizontalAlignment = Alignment.End,
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                SkeletonBone(brush = brush, modifier = Modifier.width(74.dp).height(10.dp))
                                SkeletonBone(brush = brush, modifier = Modifier.width(86.dp).height(17.dp))
                                SkeletonBone(brush = brush, modifier = Modifier.width(80.dp).height(10.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun HistorySkeleton(modifier: Modifier = Modifier) {
    val brush = rememberZeloxShimmerBrush()
    Column(
        modifier = modifier
            .fillMaxSize()
            .semantics { contentDescription = "Loading transaction history" }
            .testTag("history_skeleton")
    ) {
        // TopAppBar silhouette
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(DeepObsidian.copy(alpha = 0.72f))
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                SkeletonBone(brush = brush, modifier = Modifier.width(126.dp).height(10.dp))
                SkeletonBone(brush = brush, modifier = Modifier.width(154.dp).height(16.dp))
            }
            SkeletonBone(brush = brush, modifier = Modifier.size(34.dp), shape = CircleShape)
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Mode Switcher Bar (Ledger / Dispute Reports)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(DarkSlateCard)
                    .border(1.dp, BorderColor, RoundedCornerShape(14.dp))
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SkeletonBone(
                    brush = brush,
                    modifier = Modifier.weight(1f).height(38.dp),
                    shape = RoundedCornerShape(10.dp)
                )
                SkeletonBone(
                    brush = brush,
                    modifier = Modifier.weight(1f).height(38.dp),
                    shape = RoundedCornerShape(10.dp)
                )
            }

            // Section filter chips row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(62.dp, 80.dp, 92.dp, 68.dp).forEach { chipWidth ->
                    SkeletonBone(
                        brush = brush,
                        modifier = Modifier.width(chipWidth).height(30.dp),
                        shape = RoundedCornerShape(50)
                    )
                }
            }

            // 5 Transaction Row Skeletons
            repeat(5) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
                    border = BorderStroke(1.dp, BorderColor)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            SkeletonBone(brush = brush, modifier = Modifier.size(40.dp), shape = CircleShape)
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                SkeletonBone(brush = brush, modifier = Modifier.width(128.dp).height(13.dp))
                                SkeletonBone(brush = brush, modifier = Modifier.width(92.dp).height(10.dp))
                            }
                        }
                        Column(
                            horizontalAlignment = Alignment.End,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            SkeletonBone(brush = brush, modifier = Modifier.width(70.dp).height(14.dp))
                            SkeletonBone(
                                brush = brush,
                                modifier = Modifier.width(56.dp).height(16.dp),
                                shape = RoundedCornerShape(50)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PlanDetailSkeleton(
    modifier: Modifier = Modifier,
    showTopBar: Boolean = true
) {
    val brush = rememberZeloxShimmerBrush()
    Column(
        modifier = modifier
            .fillMaxSize()
            .semantics { contentDescription = "Loading plan details" }
            .testTag("plan_detail_skeleton"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (showTopBar) {
            // TopAppBar silhouette matching PlanDetailScreen
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(58.dp)
                    .background(DeepObsidian.copy(alpha = 0.78f))
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                SkeletonBone(brush = brush, modifier = Modifier.size(36.dp), shape = CircleShape)
                SkeletonBone(brush = brush, modifier = Modifier.width(106.dp).height(16.dp))
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .widthIn(max = 600.dp)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Card 1: Plan Name + Deposit Rate + Cost Well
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
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SkeletonBone(brush = brush, modifier = Modifier.width(136.dp).height(20.dp))
                        SkeletonBone(
                            brush = brush,
                            modifier = Modifier.width(108.dp).height(22.dp),
                            shape = RoundedCornerShape(50)
                        )
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(DeepObsidian)
                            .border(1.dp, BorderColor, RoundedCornerShape(12.dp))
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                SkeletonBone(brush = brush, modifier = Modifier.width(86.dp).height(9.dp))
                                SkeletonBone(brush = brush, modifier = Modifier.width(108.dp).height(24.dp))
                                SkeletonBone(brush = brush, modifier = Modifier.width(120.dp).height(12.dp))
                            }
                            Column(
                                horizontalAlignment = Alignment.End,
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                SkeletonBone(brush = brush, modifier = Modifier.width(62.dp).height(9.dp))
                                SkeletonBone(brush = brush, modifier = Modifier.width(76.dp).height(18.dp))
                                SkeletonBone(brush = brush, modifier = Modifier.width(66.dp).height(11.dp))
                            }
                        }
                    }
                }
            }

            // Card 2: Daily Return + Pure Profit / Total Payout + Payback Strip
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
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            SkeletonBone(
                                brush = brush,
                                modifier = Modifier.size(32.dp),
                                shape = RoundedCornerShape(8.dp)
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                SkeletonBone(brush = brush, modifier = Modifier.width(114.dp).height(11.dp))
                                SkeletonBone(brush = brush, modifier = Modifier.width(76.dp).height(9.dp))
                            }
                        }
                        Column(
                            horizontalAlignment = Alignment.End,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            SkeletonBone(brush = brush, modifier = Modifier.width(96.dp).height(16.dp))
                            SkeletonBone(brush = brush, modifier = Modifier.width(82.dp).height(11.dp))
                        }
                    }

                    HorizontalDivider(color = BorderColor.copy(alpha = 0.6f))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(EmeraldGreen.copy(alpha = 0.05f))
                                .border(1.dp, EmeraldGreen.copy(alpha = 0.16f), RoundedCornerShape(12.dp))
                                .padding(11.dp)
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                SkeletonBone(brush = brush, modifier = Modifier.width(74.dp).height(10.dp))
                                SkeletonBone(brush = brush, modifier = Modifier.width(88.dp).height(18.dp))
                                SkeletonBone(brush = brush, modifier = Modifier.width(80.dp).height(11.dp))
                                SkeletonBone(brush = brush, modifier = Modifier.width(72.dp).height(9.dp))
                            }
                        }

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(GoldAccent.copy(alpha = 0.05f))
                                .border(1.dp, GoldAccent.copy(alpha = 0.16f), RoundedCornerShape(12.dp))
                                .padding(11.dp)
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                SkeletonBone(brush = brush, modifier = Modifier.width(78.dp).height(10.dp))
                                SkeletonBone(brush = brush, modifier = Modifier.width(88.dp).height(18.dp))
                                SkeletonBone(brush = brush, modifier = Modifier.width(80.dp).height(11.dp))
                                SkeletonBone(brush = brush, modifier = Modifier.width(86.dp).height(9.dp))
                            }
                        }
                    }

                    // Initial Amount Back Strip Skeleton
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
                            SkeletonBone(brush = brush, modifier = Modifier.width(136.dp).height(12.dp))
                            SkeletonBone(brush = brush, modifier = Modifier.width(74.dp).height(13.dp))
                        }
                        SkeletonBone(
                            brush = brush,
                            modifier = Modifier.fillMaxWidth().height(5.dp),
                            shape = RoundedCornerShape(50)
                        )
                    }
                }
            }

            // Card 3: Wallet Readiness Skeleton
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
                border = BorderStroke(1.dp, BorderColor)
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
                        SkeletonBone(brush = brush, modifier = Modifier.width(114.dp).height(13.dp))
                        SkeletonBone(brush = brush, modifier = Modifier.width(96.dp).height(14.dp))
                    }
                    SkeletonBone(
                        brush = brush,
                        modifier = Modifier.fillMaxWidth().height(32.dp),
                        shape = RoundedCornerShape(10.dp)
                    )
                }
            }
        }

        // Pinned Action Bar Skeleton
        Box(
            modifier = Modifier
                .widthIn(max = 600.dp)
                .fillMaxWidth()
                .background(DeepObsidian.copy(alpha = 0.92f))
                .border(BorderStroke(1.dp, BorderColor))
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            SkeletonBone(
                brush = brush,
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(12.dp)
            )
        }
    }
}
