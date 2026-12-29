package com.example.ui.screens

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.InvestmentTransaction
import com.example.data.PortfolioHistory
import com.example.data.User
import com.example.data.UserInvestment
import com.example.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

import com.example.data.EmailOtpConfig
import com.example.data.TelegramActivationHelper
import com.example.ui.EmailOtpChallengeState
import com.example.ui.InvestmentViewModel
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.ui.components.LocalTutorialTargetRegistry
import com.example.ui.components.TutorialTargetId
import com.example.ui.components.tutorialTarget
import android.widget.Toast
import kotlinx.coroutines.delay

@Composable
fun WithdrawalActivationDialog(
    viewModel: InvestmentViewModel,
    onDismiss: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val currentUser by viewModel.currentUser.collectAsState()
    val currentUsernameState by viewModel.currentUsername.collectAsState()
    val isCheckingStatus by viewModel.isCheckingActivationStatus.collectAsState()
    val settingsTick by viewModel.settingsUpdateTick.collectAsState()

    val cleanUsername = remember(currentUser?.username, currentUsernameState) {
        TelegramActivationHelper.normalizeUsername(
            currentUser?.username ?: currentUsernameState ?: "user"
        ).ifBlank { "user" }
    }
    val activateCommand = remember(cleanUsername) {
        TelegramActivationHelper.formatActivateCommand(cleanUsername)
    }
    val sharePreFillUrl = remember(cleanUsername) {
        TelegramActivationHelper.buildShareCommandUrl(cleanUsername)
    }
    val activationGroupUrl = remember(settingsTick) {
        viewModel.getAdminActivationTelegramLink()
    }
    val botStartUrl = remember(settingsTick, cleanUsername) {
        TelegramActivationHelper.buildBotStartDeepLink(
            botUsername = viewModel.getAdminTelegramBotUsername(),
            username = cleanUsername
        )
    }

    LaunchedEffect(currentUser?.isWithdrawalActivated) {
        if (currentUser?.isWithdrawalActivated == true) {
            Toast.makeText(context, "Withdrawal page unlocked!", Toast.LENGTH_SHORT).show()
            onDismiss()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = DarkSlateCard,
        shape = RoundedCornerShape(16.dp),
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.VerifiedUser,
                    contentDescription = "Telegram Activation",
                    tint = ElectricBlue,
                    modifier = Modifier.size(22.dp)
                )
                Text(
                    text = "Telegram Auto-Activation",
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Unlock withdrawals automatically by sending your pre-written command in our official Telegram Activation Group.",
                    color = Color.LightGray,
                    fontSize = 12.sp,
                    lineHeight = 17.sp
                )

                // Anti-fraud 1-to-1 policy notice
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(GoldAccent.copy(alpha = 0.12f))
                        .border(1.dp, GoldAccent.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                        .padding(10.dp)
                ) {
                    Text(
                        text = "Anti-Fraud Policy: Each Telegram account (ID) can permanently activate only ONE Zelox account.",
                        color = GoldAccent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        lineHeight = 15.sp
                    )
                }

                // Pre-written command box with copy
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(DeepObsidian)
                        .border(1.dp, ElectricBlue.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "YOUR ACTIVATION COMMAND",
                            color = DarkGreyText,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.5.sp
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = activateCommand,
                            color = EmeraldGreen,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.ExtraBold,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(
                        onClick = {
                            clipboardManager.setText(AnnotatedString(activateCommand))
                            Toast.makeText(context, "Copied: $activateCommand", Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("copy_activate_cmd_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Default.ContentCopy,
                            contentDescription = "Copy activation command",
                            tint = ElectricBlue,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                // 1. Pre-fill composer via Telegram Share
                Button(
                    onClick = {
                        clipboardManager.setText(AnnotatedString(activateCommand))
                        Toast.makeText(
                            context,
                            "Select the Activation Group & tap Send!",
                            Toast.LENGTH_LONG
                        ).show()
                        openExternalLink(context, sharePreFillUrl, "Telegram")
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("prefill_telegram_btn"),
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Send,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "PRE-FILL & SEND IN TELEGRAM",
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                // 2. Direct open Activation Group (copies command automatically)
                OutlinedButton(
                    onClick = {
                        clipboardManager.setText(AnnotatedString(activateCommand))
                        Toast.makeText(
                            context,
                            "$activateCommand copied — paste & send in group",
                            Toast.LENGTH_LONG
                        ).show()
                        openExternalLink(context, activationGroupUrl, "Activation Telegram Group")
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("open_activation_group_btn"),
                    border = BorderStroke(1.dp, EmeraldGreen.copy(alpha = 0.7f)),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(
                        text = "OPEN ACTIVATION GROUP",
                        color = EmeraldGreen,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                // Optional 1-tap bot /start deep link if Admin configured a bot username
                if (!botStartUrl.isNullOrBlank()) {
                    OutlinedButton(
                        onClick = {
                            openExternalLink(context, botStartUrl, "Activation Bot")
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("open_activation_bot_btn"),
                        border = BorderStroke(1.dp, GoldAccent.copy(alpha = 0.65f)),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(
                            text = "1-TAP BOT START (/start)",
                            color = GoldAccent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                HorizontalDivider(color = BorderColor.copy(alpha = 0.5f))

                // 3. Refresh / Check Activation Status button
                Button(
                    onClick = { viewModel.checkWithdrawalActivationStatus() },
                    enabled = !isCheckingStatus,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("check_activation_status_btn"),
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldGreen),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    if (isCheckingStatus) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            color = DeepObsidian,
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "CHECKING STATUS...",
                            color = DeepObsidian,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = null,
                            tint = DeepObsidian,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "CHECK ACTIVATION STATUS",
                            color = DeepObsidian,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.height(48.dp)
            ) {
                Text("CLOSE", color = GoldAccent, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    openExternalLink(context, viewModel.getAdminWhatsappLink(), "WhatsApp Support")
                },
                modifier = Modifier.height(48.dp)
            ) {
                Text("WhatsApp Help", color = Color(0xFF25D366), fontSize = 11.sp)
            }
        }
    )
}

// ==========================================
// 1. Custom Vector Canvas Line Chart
// ==========================================

data class DashboardSummaryMetrics(
    val totalDeposited: Double,
    val totalWithdrawn: Double,
    val totalInvestmentEarnings: Double
)

fun computeDashboardSummaryMetrics(
    transactions: List<InvestmentTransaction>,
    holdings: List<UserInvestment>
): DashboardSummaryMetrics {
    val totalDeposited = transactions
        .filter { it.type == "DEPOSIT" && it.status == "APPROVED" }
        .sumOf { it.totalAmount }

    val totalWithdrawn = transactions
        .filter { it.type == "WITHDRAWAL" && it.status == "APPROVED" }
        .sumOf { it.totalAmount }

    val roiFromTransactions = transactions
        .filter {
            it.status == "APPROVED" &&
                (it.type == "ROI_CLAIM" || it.type == "DAILY_ROI" || it.type == "ROI")
        }
        .sumOf { it.totalAmount }

    val roiFromHoldings = holdings.sumOf { it.totalClaimed }
    val totalInvestmentEarnings = maxOf(roiFromTransactions, roiFromHoldings)

    return DashboardSummaryMetrics(
        totalDeposited = totalDeposited,
        totalWithdrawn = totalWithdrawn,
        totalInvestmentEarnings = totalInvestmentEarnings
    )
}

fun extractUserFirstName(user: User?): String {
    val candidate = user?.fullName
        ?.trim()
        ?.split(Regex("\\s+"))
        ?.firstOrNull { it.isNotBlank() }
        ?: user?.username?.trim()?.takeIf { it.isNotBlank() }
        ?: "Trader"
    return candidate.replaceFirstChar { ch ->
        if (ch.isLowerCase()) ch.titlecase(Locale.getDefault()) else ch.toString()
    }
}

fun buildDashboardGreeting(
    user: User?,
    hourOfDay: Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
): String {
    val salutation = when {
        hourOfDay in 5..11 -> "Good morning"
        hourOfDay in 12..16 -> "Good afternoon"
        else -> "Good evening"
    }
    return "$salutation, ${extractUserFirstName(user)} 🌟"
}

@Composable
fun DashboardBalanceMetricCell(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = label,
            color = DarkGreyText,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.6.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = value,
            color = valueColor,
            fontSize = 12.sp,
            fontWeight = FontWeight.ExtraBold,
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun PortfolioLineChart(
    historyList: List<PortfolioHistory>,
    modifier: Modifier = Modifier
) {
    if (historyList.size < 2) {
        // Compact fallback for insufficient data
        Card(
            modifier = modifier.testTag("portfolio_trend_card"),
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
            border = BorderStroke(1.dp, BorderColor)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Info,
                    contentDescription = "No Chart Data",
                    tint = DarkGreyText,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "Portfolio trend activates after your first transactions",
                    color = DarkGreyText,
                    fontSize = 11.sp
                )
            }
        }
        return
    }

    val netWorths = historyList.map { it.netWorth }
    val maxNetWorth = netWorths.maxOrNull() ?: 500.0
    val minNetWorth = netWorths.minOrNull() ?: 500.0

    val range = maxNetWorth - minNetWorth
    val paddingFactor = if (range == 0.0) 50.0 else range * 0.1
    val yMax = maxNetWorth + paddingFactor
    val yMin = Math.max(0.0, minNetWorth - paddingFactor)
    val yRange = yMax - yMin

    Card(
        modifier = modifier.testTag("portfolio_trend_card"),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
        border = BorderStroke(1.dp, BorderColor)
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "PORTFOLIO TREND",
                    fontSize = 10.sp,
                    color = DarkGreyText,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(EmeraldGreen.copy(alpha = 0.14f))
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(5.dp)
                                .background(EmeraldGreen, shape = CircleShape)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = "Live Sync",
                            color = EmeraldGreen,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Compact Canvas drawing so Terminal Control Cards remain immediately discoverable below
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(74.dp)
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val width = size.width
                    val height = size.height

                    val gridTiers = 2
                    for (i in 0..gridTiers) {
                        val y = (height / gridTiers) * i
                        drawLine(
                            color = BorderColor,
                            start = Offset(0f, y),
                            end = Offset(width, y),
                            strokeWidth = 0.8.dp.toPx()
                        )
                    }

                    val points = historyList.mapIndexed { idx, history ->
                        val x = (width / (historyList.size - 1)) * idx
                        val normY = if (yRange != 0.0) {
                            (history.netWorth - yMin) / yRange
                        } else 0.5
                        val y = height - (normY * height).toFloat()
                        Offset(x, y)
                    }

                    if (points.isNotEmpty()) {
                        val strokePath = Path().apply {
                            moveTo(points.first().x, points.first().y)
                            for (i in 1 until points.size) {
                                val current = points[i]
                                val prev = points[i - 1]
                                val cpX = (current.x + prev.x) / 2f
                                cubicTo(cpX, prev.y, cpX, current.y, current.x, current.y)
                            }
                        }

                        val fillPath = Path().apply {
                            addPath(strokePath)
                            lineTo(width, height)
                            lineTo(0f, height)
                            close()
                        }

                        drawPath(
                            path = fillPath,
                            brush = Brush.verticalGradient(
                                colors = listOf(EmeraldGreen.copy(alpha = 0.24f), Color.Transparent)
                            )
                        )

                        drawPath(
                            path = strokePath,
                            color = EmeraldGreen,
                            style = Stroke(width = 2.5.dp.toPx())
                        )

                        val finalPoint = points.last()
                        drawCircle(
                            color = EmeraldGreen,
                            radius = 5.dp.toPx(),
                            center = finalPoint
                        )
                        drawCircle(
                            color = Color.White,
                            radius = 2.5.dp.toPx(),
                            center = finalPoint
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                val formatter = SimpleDateFormat("HH:mm", Locale.getDefault())
                val startTimeStr = formatter.format(Date(historyList.first().timestamp))
                val endTimeStr = formatter.format(Date(historyList.last().timestamp))

                Text(
                    text = "Start: $startTimeStr",
                    color = DarkGreyText,
                    fontSize = 10.sp
                )
                Text(
                    text = "Latest: $endTimeStr",
                    color = DarkGreyText,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}

// ==========================================
// 2. M3 Dark Terminal Responsive Navigation Options bar
// ==========================================
// ULTRA-GLOSSY FLOATING CRYSTAL PILL ISLAND NAVIGATION BAR
// ==========================================

data class CrystalNavItem(
    val route: String,
    val label: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val testTag: String
)

@Composable
fun InteractiveBottomBar(
    currentRoute: String,
    onNavigate: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val items = remember {
        listOf(
            CrystalNavItem("dashboard", "Home", Icons.Default.Home, "nav_portfolio"),
            CrystalNavItem("my_plans", "My Plans", Icons.Default.Favorite, "nav_my_plans"),
            CrystalNavItem("market", "Plans", Icons.Default.ShoppingCart, "nav_market"),
            CrystalNavItem("referrals", "Referrals", Icons.Default.Share, "nav_referrals"),
            CrystalNavItem("transactions", "History", Icons.AutoMirrored.Filled.List, "nav_history")
        )
    }

    val selectedIndex = remember(currentRoute) {
        val idx = items.indexOfFirst { it.route == currentRoute }
        if (idx >= 0) idx else 0
    }

    val tutorialRegistry = LocalTutorialTargetRegistry.current

    // Outer floating container wrapper with insets padding
    Box(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        // Floating Crystal Pill Dock Island
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(72.dp)
                .tutorialTarget(TutorialTargetId.BOTTOM_NAV_BAR, tutorialRegistry)
                // Ambient neon emerald bloom cast on the surface below
                .drawBehind {
                    drawRoundRect(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                Color(0x6600E676),
                                Color(0x2200E676),
                                Color.Transparent
                            ),
                            center = Offset(size.width / 2f, size.height / 2f),
                            radius = size.width / 1.8f
                        ),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(36.dp.toPx(), 36.dp.toPx())
                    )
                }
                .clip(RoundedCornerShape(36.dp))
                // Deep obsidian-emerald crystal glass substrate
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color(0xEE092617),
                            Color(0xF604160E),
                            Color(0xFB020B06)
                        )
                    )
                )
                // Refractive bevel glass rim border with crystalline top specular highlight
                .border(
                    BorderStroke(
                        1.5.dp,
                        Brush.linearGradient(
                            0.0f to Color(0xCCE8FFED),
                            0.25f to Color(0x8800E676),
                            0.6f to Color(0x33004D25),
                            0.85f to Color(0x5540C4FF),
                            1.0f to Color(0x1A000000),
                            start = Offset(0f, 0f),
                            end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY)
                        )
                    ),
                    shape = RoundedCornerShape(36.dp)
                )
        ) {
            val totalWidth = maxWidth
            val tabWidth = totalWidth / items.size
            val density = androidx.compose.ui.platform.LocalDensity.current
            val tabWidthPx = with(density) { tabWidth.toPx() }

            // Smooth liquid spring sliding animation for the active capsule
            val animatedOffsetX by animateFloatAsState(
                targetValue = selectedIndex * tabWidthPx,
                animationSpec = spring(
                    dampingRatio = 0.76f,
                    stiffness = Spring.StiffnessMediumLow
                ),
                label = "crystal_capsule_slide"
            )

            // Canvas for Diagonal Crystal Specular Light Streak
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(36.dp))
            ) {
                // Diagonal curved glass glare across the top half
                val glarePath = Path().apply {
                    moveTo(0f, 0f)
                    lineTo(size.width * 0.75f, 0f)
                    lineTo(size.width * 0.45f, size.height * 0.65f)
                    lineTo(0f, size.height * 0.35f)
                    close()
                }
                drawPath(
                    path = glarePath,
                    brush = Brush.linearGradient(
                        0.0f to Color(0x28FFFFFF),
                        0.5f to Color(0x0CFFFFFF),
                        1.0f to Color.Transparent,
                        start = Offset(0f, 0f),
                        end = Offset(size.width * 0.6f, size.height * 0.5f)
                    )
                )
            }

            // Animated Sliding 3D Emerald Gem Glass Capsule
            Box(
                modifier = Modifier
                    .offset {
                        androidx.compose.ui.unit.IntOffset(animatedOffsetX.toInt(), 0)
                    }
                    .width(tabWidth)
                    .fillMaxHeight()
                    .padding(horizontal = 4.dp, vertical = 6.dp)
            ) {
                // 3D Illuminated Gem Capsule Body
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        // Ambient radial glow behind the gem
                        .drawBehind {
                            drawRoundRect(
                                brush = Brush.radialGradient(
                                    colors = listOf(
                                        Color(0x9900E676),
                                        Color(0x4476FF03),
                                        Color.Transparent
                                    ),
                                    center = Offset(size.width / 2f, size.height / 2f),
                                    radius = size.width * 0.9f
                                ),
                                cornerRadius = androidx.compose.ui.geometry.CornerRadius(26.dp.toPx(), 26.dp.toPx())
                            )
                        }
                        .clip(RoundedCornerShape(26.dp))
                        // Luminescent 3D Emerald & Lime gradient core
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color(0xFF69F0AE),
                                    Color(0xFF00E676),
                                    Color(0xFF00C853),
                                    Color(0xFF00701A)
                                )
                            )
                        )
                        // Beveled specular glass border
                        .border(
                            BorderStroke(
                                1.5.dp,
                                Brush.verticalGradient(
                                    listOf(
                                        Color(0xFFFFFFFF),
                                        Color(0x99B9F6CA),
                                        Color(0x44004D25)
                                    )
                                )
                            ),
                            shape = RoundedCornerShape(26.dp)
                        )
                ) {
                    // Convex Specular Dome Highlight (Upper Gloss Cap)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .fillMaxHeight(0.52f)
                            .clip(
                                RoundedCornerShape(
                                    topStart = 26.dp,
                                    topEnd = 26.dp,
                                    bottomStart = 14.dp,
                                    bottomEnd = 14.dp
                                )
                            )
                            .background(
                                Brush.verticalGradient(
                                    listOf(
                                        Color(0x99FFFFFF),
                                        Color(0x33FFFFFF),
                                        Color.Transparent
                                    )
                                )
                            )
                    )
                }
            }

            // Tabs Row (Icons and Labels overlayed above the sliding capsule)
            Row(
                modifier = Modifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                items.forEachIndexed { index, item ->
                    val isSelected = selectedIndex == index
                    val interactionSource = remember { MutableInteractionSource() }
                    val isPressed by interactionSource.collectIsPressedAsState()

                    // Micro-scale bounce on touch
                    val scale by animateFloatAsState(
                        targetValue = if (isPressed) 0.92f else if (isSelected) 1.05f else 1.0f,
                        animationSpec = spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium),
                        label = "tab_scale_${item.route}"
                    )

                    // Text and icon color transition
                    val iconScale by animateFloatAsState(
                        targetValue = if (isSelected) 1.15f else 1.0f,
                        animationSpec = spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium),
                        label = "icon_scale_${item.route}"
                    )

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .scale(scale)
                            .clickable(
                                interactionSource = interactionSource,
                                indication = null
                            ) {
                                onNavigate(item.route)
                            }
                            .testTag(item.testTag),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                            modifier = Modifier.padding(vertical = 4.dp)
                        ) {
                            Icon(
                                imageVector = item.icon,
                                contentDescription = item.label,
                                tint = if (isSelected) Color.White else Color(0xAA88D4A0),
                                modifier = Modifier
                                    .size(21.dp)
                                    .scale(iconScale)
                            )

                            Spacer(modifier = Modifier.height(3.dp))

                            Text(
                                text = item.label,
                                fontSize = if (isSelected) 9.8.sp else 9.2.sp,
                                fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.SemiBold,
                                color = if (isSelected) Color.White else Color(0x9988D4A0),
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                letterSpacing = if (isSelected) 0.1.sp else 0.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun EmailOtpVerificationDialog(
    challenge: EmailOtpChallengeState,
    onVerify: (String) -> Unit,
    onResend: () -> Unit,
    onDismiss: () -> Unit
) {
    var otpCode by remember(challenge.email, challenge.purpose) { mutableStateOf("") }
    var remainingCooldownSeconds by remember(challenge.cooldownUntilMs) {
        mutableStateOf(((challenge.cooldownUntilMs - System.currentTimeMillis()).coerceAtLeast(0L) / 1000L).toInt())
    }

    LaunchedEffect(challenge.cooldownUntilMs) {
        while (true) {
            val secs = (((challenge.cooldownUntilMs - System.currentTimeMillis()).coerceAtLeast(0L) + 999L) / 1000L).toInt()
            remainingCooldownSeconds = secs
            if (secs <= 0) break
            delay(1000L)
        }
    }

    val isSignUp = challenge.purpose == EmailOtpConfig.OtpPurpose.SIGNUP
    val titleText = if (isSignUp) "VERIFY YOUR EMAIL" else "SIGN-IN VERIFICATION"
    val subtitleText = if (isSignUp) {
        "Confirm your email address to activate your Zelox account."
    } else {
        "Enter the 6-digit code sent to your email to sign in without Google."
    }

    Dialog(
        onDismissRequest = {
            if (!challenge.isVerifying && !challenge.isSending) onDismiss()
        },
        properties = DialogProperties(
            dismissOnBackPress = !challenge.isVerifying && !challenge.isSending,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false
        )
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 420.dp)
                .padding(horizontal = 20.dp),
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
            border = BorderStroke(1.5.dp, EmeraldGreen.copy(alpha = 0.55f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .clip(CircleShape)
                        .background(EmeraldGreen.copy(alpha = 0.16f))
                        .border(1.5.dp, EmeraldGreen.copy(alpha = 0.5f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.MarkEmailRead,
                        contentDescription = "Email OTP Verification",
                        tint = EmeraldGreen,
                        modifier = Modifier.size(28.dp)
                    )
                }

                Text(
                    text = titleText,
                    color = Color.White,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.8.sp,
                    textAlign = TextAlign.Center
                )

                Text(
                    text = subtitleText,
                    color = SilverGray,
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center,
                    lineHeight = 16.sp
                )

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(DeepObsidian)
                        .border(1.dp, EmeraldGreen.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = challenge.maskedEmail,
                        color = EmeraldGreen,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                }

                if (!challenge.infoMessage.isNullOrBlank()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(EmeraldGreen.copy(alpha = 0.1f))
                            .border(1.dp, EmeraldGreen.copy(alpha = 0.3f), RoundedCornerShape(10.dp))
                            .padding(10.dp)
                    ) {
                        Text(
                            text = challenge.infoMessage,
                            color = Color.White,
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                if (!challenge.errorMessage.isNullOrBlank()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(LossRed.copy(alpha = 0.15f))
                            .border(1.dp, LossRed.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                            .padding(10.dp)
                    ) {
                        Text(
                            text = challenge.errorMessage,
                            color = LossRed,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            lineHeight = 15.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                OutlinedTextField(
                    value = otpCode,
                    onValueChange = { raw ->
                        val digitsOnly = raw.filter { it.isDigit() }.take(EmailOtpConfig.OTP_LENGTH)
                        otpCode = digitsOnly
                    },
                    label = { Text("6-Digit Verification Code", fontSize = 12.sp) },
                    placeholder = {
                        Text(
                            text = "• • • • • •",
                            color = DarkGreyText,
                            fontSize = 18.sp,
                            fontFamily = FontFamily.Monospace,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    },
                    singleLine = true,
                    textStyle = LocalTextStyle.current.copy(
                        color = Color.White,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.ExtraBold,
                        fontFamily = FontFamily.Monospace,
                        textAlign = TextAlign.Center,
                        letterSpacing = 6.sp
                    ),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            if (EmailOtpConfig.isValidOtpFormat(otpCode) && !challenge.isVerifying && !challenge.isSending) {
                                onVerify(otpCode)
                            }
                        }
                    ),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = EmeraldGreen,
                        unfocusedBorderColor = BorderColor,
                        focusedLabelColor = EmeraldGreen,
                        unfocusedLabelColor = SilverGray,
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("email_otp_code_input")
                )

                Text(
                    text = "Check your Spam/Junk folder if you don't see it within 30 seconds.",
                    color = DarkGreyText,
                    fontSize = 10.sp,
                    textAlign = TextAlign.Center
                )

                Button(
                    onClick = { onVerify(otpCode) },
                    enabled = EmailOtpConfig.isValidOtpFormat(otpCode) && !challenge.isVerifying && !challenge.isSending,
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldGreen),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("email_otp_verify_btn")
                ) {
                    if (challenge.isVerifying) {
                        CircularProgressIndicator(
                            color = DeepObsidian,
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "VERIFYING...",
                            color = DeepObsidian,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 13.sp
                        )
                    } else {
                        Text(
                            text = "VERIFY & CONTINUE",
                            color = DeepObsidian,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 13.sp,
                            letterSpacing = 0.6.sp
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onResend,
                        enabled = remainingCooldownSeconds == 0 && !challenge.isSending && !challenge.isVerifying,
                        border = BorderStroke(
                            1.dp,
                            if (remainingCooldownSeconds == 0) GoldAccent.copy(alpha = 0.7f) else BorderColor
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .testTag("email_otp_resend_btn")
                    ) {
                        if (challenge.isSending) {
                            CircularProgressIndicator(
                                color = GoldAccent,
                                modifier = Modifier.size(15.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Text(
                                text = if (remainingCooldownSeconds > 0) {
                                    "RESEND (${remainingCooldownSeconds}s)"
                                } else {
                                    "RESEND CODE"
                                },
                                color = if (remainingCooldownSeconds == 0) GoldAccent else DarkGreyText,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = onDismiss,
                        enabled = !challenge.isVerifying && !challenge.isSending,
                        border = BorderStroke(1.dp, BorderColor),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(0.8f)
                            .height(44.dp)
                            .testTag("email_otp_cancel_btn")
                    ) {
                        Text(
                            text = "CANCEL",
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
