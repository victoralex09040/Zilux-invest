package com.example.ui.screens

import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SupportAgent
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.BridgeDepositRecord
import com.example.data.BridgeDepositStatus
import com.example.data.SyncronBridgeRules
import com.example.data.User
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID

/**
 * Syncron Checkout deposit flow (server-authoritative via Syncron Checkout on Vercel).
 * - User enters USD amount ONCE (either passed in from Deposit screen or edited here).
 * - Shows Naira conversion at the app's deposit rate + estimated Paystack fee.
 * - Opens checkoutUrl strictly in Chrome Custom Tabs.
 * - Shows recent PENDING/PAID deposit from last 30 minutes at the top.
 * - Polls /api/v1/deposits/status every 2.5 seconds while visible and on ON_RESUME.
 * - Never credits balance locally and never shows "Failed" for PENDING or PAID.
 */
@Composable
fun SyncronCheckoutFlow(
    viewModel: InvestmentViewModel,
    user: User?,
    initialUsdAmount: Double? = null,
    onBackToSelection: () -> Unit,
    onDepositCredited: () -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    val appDepositRate = remember {
        viewModel.getAdminNairaRate().takeIf { it > 0.0 } ?: SyncronBridgeRules.DEFAULT_PREVIEW_NGN_PER_USD
    }
    val minDepositUsd = remember { viewModel.getMinDeposit().coerceAtLeast(0.0) }
    val ownDeposits by viewModel.observeOwnSyncronDeposits().collectAsState(initial = emptyList())

    var usdInput by remember {
        mutableStateOf(
            initialUsdAmount?.takeIf { it > 0.0 }?.let {
                if (it % 1.0 == 0.0) it.toInt().toString() else String.format(Locale.US, "%.2f", it)
            }.orEmpty()
        )
    }
    var currentAttemptKey by remember { mutableStateOf<String?>(null) }
    var autoLaunched by remember { mutableStateOf(false) }
    var isCreating by remember { mutableStateOf(false) }
    var isChecking by remember { mutableStateOf(false) }
    var activeRecord by remember { mutableStateOf<BridgeDepositRecord?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val recentActiveDeposit = remember(ownDeposits) {
        ownDeposits.firstOrNull { SyncronBridgeRules.isRecentActiveDeposit(it) }
    }

    val displayedRecord = remember(activeRecord, ownDeposits, recentActiveDeposit) {
        val local = activeRecord
        if (local != null) {
            ownDeposits.firstOrNull { it.reference == local.reference } ?: local
        } else {
            recentActiveDeposit
        }
    }

    val parsedUsd = remember(usdInput) { usdInput.trim().toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 } }
    val breakdown = remember(parsedUsd, appDepositRate) {
        parsedUsd?.let { SyncronBridgeRules.calculateSyncronBreakdown(it, appDepositRate) }
    }
    val usdValidationError = remember(usdInput, parsedUsd, breakdown, minDepositUsd) {
        when {
            usdInput.isBlank() -> null
            parsedUsd == null -> "Enter a valid dollar amount."
            parsedUsd < minDepositUsd -> "Minimum deposit allowed is $${String.format(Locale.US, "%.2f", minDepositUsd)}."
            breakdown != null && breakdown.baseNgn < SyncronBridgeRules.MIN_NGN ->
                "Converted Naira amount must be at least ₦${String.format(Locale.US, "%,.0f", SyncronBridgeRules.MIN_NGN)}."
            breakdown != null && breakdown.baseNgn > SyncronBridgeRules.MAX_NGN ->
                "Maximum single deposit is ₦1,000,000."
            else -> null
        }
    }

    fun launchCustomTab(checkoutUrl: String) {
        if (checkoutUrl.isBlank()) {
            errorMessage = "Checkout link is missing. Please try again."
            return
        }
        runCatching {
            CustomTabsIntent.Builder()
                .setShowTitle(true)
                .build()
                .launchUrl(context, Uri.parse(checkoutUrl))
        }.onFailure {
            errorMessage = "Could not open Chrome Custom Tabs for checkout."
        }
    }

    suspend fun startCheckoutSession() {
        val currentBreakdown = breakdown ?: return
        if (usdValidationError != null || isCreating) return
        if (user == null) {
            errorMessage = "Please sign in with Google before depositing."
            return
        }
        errorMessage = null
        isCreating = true
        val attemptKey = currentAttemptKey ?: UUID.randomUUID().toString().also {
            currentAttemptKey = it
        }
        val res = viewModel.createSyncronBridgeDeposit(
            ngnAmount = currentBreakdown.baseNgn,
            idempotencyKey = attemptKey,
            usdAmount = currentBreakdown.usdAmount
        )
        isCreating = false
        val created = res.getOrNull()
        if (created != null) {
            activeRecord = created
            currentAttemptKey = null
            launchCustomTab(created.checkoutUrl)
        } else {
            // Keep currentAttemptKey so retrying this same attempt reuses the same key.
            errorMessage = res.exceptionOrNull()?.message
                ?: "Could not start deposit. Tap Retry to try again safely."
        }
    }

    suspend fun refreshStatus(reference: String) {
        if (reference.isBlank() || isChecking) return
        isChecking = true
        val res = viewModel.getSyncronBridgeDepositStatus(reference)
        isChecking = false
        val updated = res.getOrNull()
        if (updated != null) {
            activeRecord = updated
            if (updated.status == BridgeDepositStatus.CREDITED) {
                viewModel.refreshActiveUserBalanceFromCloud()
                onDepositCredited()
            }
        }
    }

    // Automatically launch checkout ONCE when coming straight from the Deposit page with a valid USD amount
    LaunchedEffect(initialUsdAmount) {
        if (!autoLaunched && initialUsdAmount != null && breakdown != null && usdValidationError == null) {
            autoLaunched = true
            startCheckoutSession()
        }
    }

    // Refresh status and balance whenever user returns to the app (e.g. from Chrome Custom Tab / bank app)
    DisposableEffect(lifecycleOwner, displayedRecord?.reference) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshActiveUserBalanceFromCloud()
                val ref = displayedRecord?.reference
                if (!ref.isNullOrBlank()) {
                    scope.launch { refreshStatus(ref) }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Poll /api/v1/deposits/status every 2.5 seconds while visible and non-terminal
    LaunchedEffect(displayedRecord?.reference, displayedRecord?.status) {
        val rec = displayedRecord ?: return@LaunchedEffect
        if (rec.status != BridgeDepositStatus.PENDING && rec.status != BridgeDepositStatus.PAID) {
            if (rec.status == BridgeDepositStatus.CREDITED) {
                viewModel.syncSyncronDepositCredited(rec)
                viewModel.refreshActiveUserBalanceFromCloud()
                onDepositCredited()
            }
            return@LaunchedEffect
        }
        while (true) {
            delay(SyncronBridgeRules.POLL_INTERVAL_MS)
            refreshStatus(rec.reference)
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        OutlinedButton(
            onClick = onBackToSelection,
            border = BorderStroke(1.dp, BorderColor),
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier.minimumInteractiveComponentSize()
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "Back",
                tint = SilverGray,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text("BACK TO METHODS", color = SilverGray, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }

        // Active / Status card
        displayedRecord?.let { rec ->
            val copy = SyncronBridgeRules.statusDisplayCopy(rec)
            val accent = when (rec.status) {
                BridgeDepositStatus.PENDING -> GoldAccent
                BridgeDepositStatus.PAID -> ElectricBlue
                BridgeDepositStatus.CREDITED -> EmeraldGreen
                BridgeDepositStatus.FAILED -> LossRed
            }
            val icon = when (rec.status) {
                BridgeDepositStatus.PENDING -> Icons.Default.HourglassTop
                BridgeDepositStatus.PAID -> Icons.Default.Payments
                BridgeDepositStatus.CREDITED -> Icons.Default.CheckCircle
                BridgeDepositStatus.FAILED -> Icons.Default.ErrorOutline
            }

            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("syncron_status_card"),
                colors = CardDefaults.cardColors(containerColor = accent.copy(alpha = 0.08f)),
                border = BorderStroke(1.5.dp, accent.copy(alpha = 0.7f)),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(accent.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(imageVector = icon, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(copy.title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)
                            Text(copy.subtitle, color = SilverGray, fontSize = 11.sp, lineHeight = 15.sp)
                        }
                    }

                    HorizontalDivider(color = BorderColor.copy(alpha = 0.4f))

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("You deposit:", color = SilverGray, fontSize = 11.sp)
                        Text(
                            "$${String.format(Locale.US, "%,.2f", rec.usdAmount)}",
                            color = EmeraldGreen,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Naira amount:", color = SilverGray, fontSize = 11.sp)
                        Text(
                            "₦${String.format(Locale.US, "%,.2f", rec.ngnAmount)}",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Reference:", color = SilverGray, fontSize = 11.sp)
                        Text(
                            rec.reference,
                            color = Color.White,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    if (rec.status == BridgeDepositStatus.PENDING || rec.status == BridgeDepositStatus.PAID) {
                        Button(
                            onClick = { launchCustomTab(rec.checkoutUrl) },
                            colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = DeepObsidian),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("syncron_continue_payment_btn")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("CONTINUE PAYMENT", fontWeight = FontWeight.ExtraBold, fontSize = 11.sp)
                        }
                        OutlinedButton(
                            onClick = { scope.launch { refreshStatus(rec.reference) } },
                            enabled = !isChecking,
                            border = BorderStroke(1.dp, EmeraldGreen),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("syncron_check_status_btn")
                        ) {
                            if (isChecking) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), color = EmeraldGreen, strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.width(6.dp))
                            } else {
                                Icon(Icons.Default.Refresh, contentDescription = null, tint = EmeraldGreen, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                            }
                            Text("I'VE ALREADY PAID — CHECK AGAIN", color = EmeraldGreen, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                        }
                        if (rec.status == BridgeDepositStatus.PAID && !rec.message.isNullOrBlank()) {
                            OutlinedButton(
                                onClick = { viewModel.openTelegramSupportBot(context) },
                                border = BorderStroke(1.dp, GoldAccent),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("syncron_paid_support_btn")
                            ) {
                                Icon(Icons.Default.SupportAgent, contentDescription = null, tint = GoldAccent, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("CONTACT SUPPORT (REF: ${rec.reference})", color = GoldAccent, fontWeight = FontWeight.Bold, fontSize = 10.sp)
                            }
                        }
                    } else if (rec.status == BridgeDepositStatus.FAILED) {
                        OutlinedButton(
                            onClick = { viewModel.openTelegramSupportBot(context) },
                            border = BorderStroke(1.dp, LossRed),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) {
                            Icon(Icons.Default.SupportAgent, contentDescription = null, tint = LossRed, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("CONTACT SUPPORT", color = LossRed, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                        }
                        Button(
                            onClick = {
                                activeRecord = null
                                currentAttemptKey = null
                                errorMessage = null
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue, contentColor = DeepObsidian),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) {
                            Text("START NEW DEPOSIT", fontWeight = FontWeight.Bold, fontSize = 11.sp)
                        }
                    } else {
                        Button(
                            onClick = {
                                activeRecord = null
                                currentAttemptKey = null
                                usdInput = ""
                                onBackToSelection()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = EmeraldGreen, contentColor = DeepObsidian),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) {
                            Text("DONE", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        // USD deposit form (only hidden after a CREDITED completion card)
        if (displayedRecord?.status != BridgeDepositStatus.CREDITED) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = DeepObsidian),
                border = BorderStroke(1.dp, ElectricBlue.copy(alpha = 0.5f)),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = if (recentActiveDeposit != null && activeRecord == null) "OR START A NEW SYNCRON DEPOSIT" else "SYNCRON CHECKOUT",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Text(
                        text = "Enter your deposit amount in USD (min $${String.format(Locale.US, "%.2f", minDepositUsd)}). Syncron creates a secure one-time checkout session and credits your balance automatically.",
                        color = SilverGray,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        lineHeight = 17.sp
                    )

                    OutlinedTextField(
                        value = usdInput,
                        onValueChange = { raw ->
                            val filtered = raw.filter { it.isDigit() || it == '.' }
                            if (filtered != usdInput) {
                                usdInput = filtered
                                currentAttemptKey = null
                            }
                        },
                        label = { Text("Deposit Amount ($)", fontSize = 11.sp) },
                        leadingIcon = {
                            Text("$", color = EmeraldGreen, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 12.dp))
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("syncron_usd_input"),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedBorderColor = ElectricBlue,
                            unfocusedBorderColor = BorderColor,
                            focusedLabelColor = ElectricBlue,
                            unfocusedLabelColor = DarkGreyText
                        )
                    )

                    if (usdValidationError != null) {
                        Text(usdValidationError, color = LossRed, fontSize = 11.sp)
                    } else if (breakdown != null) {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
                            border = BorderStroke(1.dp, ElectricBlue.copy(alpha = 0.35f)),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("App Deposit Rate:", color = SilverGray, fontSize = 11.sp)
                                    Text(
                                        "1 USD = ₦${String.format(Locale.US, "%,.2f", breakdown.exchangeRate)}",
                                        color = Color.White,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("Deposit in Naira:", color = SilverGray, fontSize = 11.sp)
                                    Text(
                                        "₦${String.format(Locale.US, "%,.2f", breakdown.baseNgn)}",
                                        color = Color.White,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.Monospace
                                    )
                                }
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("Est. Paystack Charge:", color = SilverGray, fontSize = 11.sp)
                                    Text(
                                        "₦${String.format(Locale.US, "%,.2f", breakdown.paystackFeeNgn)}",
                                        color = GoldAccent,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.Monospace
                                    )
                                }
                                HorizontalDivider(color = BorderColor.copy(alpha = 0.4f), modifier = Modifier.padding(vertical = 2.dp))
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("Est. Total to Pay:", color = SilverGray, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    Text(
                                        "₦${String.format(Locale.US, "%,.2f", breakdown.totalNgnWithFee)}",
                                        color = ElectricBlue,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontFamily = FontFamily.Monospace
                                    )
                                }
                            }
                        }
                        Text(
                            text = "Estimated Paystack fee: 1.5% + ₦100 (₦100 waived below ₦2,500, capped at ₦2,000).",
                            color = SilverGray,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }

                    errorMessage?.let { err ->
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = LossRed.copy(alpha = 0.14f)),
                            border = BorderStroke(1.dp, LossRed.copy(alpha = 0.6f))
                        ) {
                            Text(err, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(12.dp))
                        }
                    }

                    Button(
                        onClick = { scope.launch { startCheckoutSession() } },
                        enabled = breakdown != null && usdValidationError == null && !isCreating,
                        colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue, contentColor = DeepObsidian),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("syncron_continue_btn")
                    ) {
                        if (isCreating) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), color = DeepObsidian, strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("OPENING SECURE CHECKOUT...", fontWeight = FontWeight.Bold, fontSize = 11.sp)
                        } else {
                            Text(
                                if (errorMessage != null) "RETRY CHECKOUT" else "OPEN SYNCRON CHECKOUT",
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }
        }
    }
}
