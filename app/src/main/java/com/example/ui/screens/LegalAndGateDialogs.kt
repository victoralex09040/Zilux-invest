package com.example.ui.screens

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.ui.InvestmentViewModel
import com.example.ui.theme.*

@Composable
fun ZeloxTermsDialog(onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 560.dp)
                .padding(16.dp),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
            border = BorderStroke(1.5.dp, GoldAccent.copy(alpha = 0.5f))
        ) {
            Column(
                modifier = Modifier
                    .padding(20.dp)
                    .fillMaxSize()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Default.Info,
                        contentDescription = null,
                        tint = GoldAccent,
                        modifier = Modifier.size(24.dp)
                    )
                    Column {
                        Text(
                            text = "TERMS OF SERVICE",
                            color = Color.White,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.5.sp
                        )
                        Text(
                            text = "ZELOX QUANTITATIVE PROTOCOL • v2.9",
                            color = DarkGreyText,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                HorizontalDivider(color = BorderColor)
                Spacer(modifier = Modifier.height(12.dp))

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    val scrollState = rememberScrollState()
                    Column(
                        modifier = Modifier
                            .verticalScroll(scrollState)
                            .padding(end = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Text(
                            text = "IMPORTANT LEGAL COVENANT: READ CAREFULLY",
                            color = GoldAccent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )

                        Text(
                            text = "This legal agreement is a binding protocol between you (\"Node Holder\", \"User\") and Zelox Global Digital Networks (\"Company\", \"Operator\"). By initiating a connection, registering a profile node, or utilizing our mathematical simulators, you declare complete and unconditional acceptance of these terms. If you do not accept these codes, you must disconnect immediately.",
                            color = Color.White.copy(alpha = 0.9f),
                            fontSize = 11.sp,
                            lineHeight = 16.sp
                        )

                        Text(
                            text = "1. ELIGIBILITY & NODE IDENTITY",
                            color = GoldAccent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Users must be at least 18 years of age and hold full legal jurisdiction clearance. The user remains solely responsible for safeguarding access tokens, password vault credentials, and security pattern paths. Device-level keylogging, credential theft, or shared-device breaches fall entirely outside the platform operator's purview.",
                            color = Color.White.copy(alpha = 0.9f),
                            fontSize = 11.sp,
                            lineHeight = 16.sp
                        )

                        Text(
                            text = "2. SYSTEM DATA COLLECTION & FORM INPUT (OWNER'S RISK)",
                            color = GoldAccent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "The application operator implements secure transit tunnels (TLS 1.3) and locally isolated database frameworks to preserve server-side ledger integrity. However, the manual entry and submission of any information form inside this application—such as payment routing numbers, cryptocurrency wallet codes, or personal profiles—is executed completely and strictly at the user's own risk. The operator disclaims any and all liabilities arising from incorrect entries, user interface spoofing on compromised hardware, or intermediate telecom packet interceptions.",
                            color = Color.White.copy(alpha = 0.9f),
                            fontSize = 11.sp,
                            lineHeight = 16.sp
                        )

                        Text(
                            text = "3. SYSTEM FINALITY & FRACTIONAL REFUND LIMITATION",
                            color = GoldAccent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Every transaction, simulator ledger entry, user investment plan activation, and capital deposit registered on Zelox is final, instantly processed, and irreversible. Concurrent or duplicate deposit, plan purchase, or ROI payout requests are processed atomically on a single-execution basis to prevent double-crediting or double-spending, and referral or invite-link rewards require valid cross-device verification and anti-fraud clearance. To cover computing resource allocations, refer-and-earn commissions, and early contract termination slippage, a full 100% refund of active capital deposits is strictly impossible. In the event of an approved system dispute, premature plan termination, or verified administrative withdrawal, payouts are legally capped at a maximum fractional rate of 20% to 30% of the active, non-settled capital deposits currently held in the user node's ledger. The remaining 70% to 80% is non-refundable and permanently retained as structural system maintenance reserve fees.",
                            color = Color.White.copy(alpha = 0.9f),
                            fontSize = 11.sp,
                            lineHeight = 16.sp
                        )

                        Text(
                            text = "4. COMPLIANCE WITH GOOGLE PLAY POLICIES",
                            color = GoldAccent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "This application operates in full compliance with the Google Play Developer Distribution Agreement. All financial simulator metrics, virtual assets, and educational tutorials align with the play store distribution regulations. We strictly reject deceptive representations or promises of guaranteed non-simulated real-world returns without user verification.",
                            color = Color.White.copy(alpha = 0.9f),
                            fontSize = 11.sp,
                            lineHeight = 16.sp
                        )

                        Text(
                            text = "5. INTELLECTUAL PROPERTY & ALGORITHMS",
                            color = GoldAccent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "The Zelox codebase, UI architectures, quantitative tickers, visual styles, and logos are owned exclusively by Zelox Corp. Unauthorized reverse-engineering, compilation, or scraping of our simulated ledgers will lead to immediate node ban and legal prosecution under international intellectual copyright codes.",
                            color = Color.White.copy(alpha = 0.9f),
                            fontSize = 11.sp,
                            lineHeight = 16.sp
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                HorizontalDivider(color = BorderColor)
                Spacer(modifier = Modifier.height(14.dp))

                Button(
                    onClick = onDismiss,
                    colors = ButtonDefaults.buttonColors(containerColor = GoldAccent),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(
                        text = "ACCEPT & CLOSE PROTOCOL",
                        color = DeepObsidian,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp
                    )
                }
            }
        }
    }
}

@Composable
fun ZeloxPrivacyDialog(onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 560.dp)
                .padding(16.dp),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
            border = BorderStroke(1.5.dp, EmeraldGreen.copy(alpha = 0.5f))
        ) {
            Column(
                modifier = Modifier
                    .padding(20.dp)
                    .fillMaxSize()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = null,
                        tint = EmeraldGreen,
                        modifier = Modifier.size(24.dp)
                    )
                    Column {
                        Text(
                            text = "PRIVACY POLICY",
                            color = Color.White,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.5.sp
                        )
                        Text(
                            text = "DATA ENCRYPTION STANDARD • PRIVACY SECURE",
                            color = DarkGreyText,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                HorizontalDivider(color = BorderColor)
                Spacer(modifier = Modifier.height(12.dp))

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    val scrollState = rememberScrollState()
                    Column(
                        modifier = Modifier
                            .verticalScroll(scrollState)
                            .padding(end = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Text(
                            text = "ZELOX CORE PRIVACY PROTOCOLS",
                            color = EmeraldGreen,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )

                        Text(
                            text = "Zelox Global Digital Networks (\"we\", \"us\", \"our\") is committed to protecting your personal data and financial account security. This Privacy Policy explains what information is processed across our app, cloud synchronization, payment gateway, and notification services.",
                            color = Color.White.copy(alpha = 0.9f),
                            fontSize = 11.sp,
                            lineHeight = 16.sp
                        )

                        Text(
                            text = "1. ACCOUNT, KYC & ANTI-FRAUD DATA WE COLLECT",
                            color = EmeraldGreen,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "We collect only the information required to verify eligibility, secure your node, and process transactions:\n\n• Full Identification Name, Username, Email Address, and Legal Age Eligibility (18+)\n• Encrypted Password & Withdrawal PIN Vault Tokens (raw passwords are never exposed)\n• Email OTP verification codes and anti-fraud device/IP/Telegram binding checks to prevent duplicate or unauthorized account activity\n• Face KYC Verification: Mathematical facial descriptors and compact similarity hash buckets (never raw camera photos or video) transmitted over encrypted TLS/HTTPS connections to our cloud registry solely to verify account uniqueness and prevent duplicate or fraudulent accounts. You may request a Face KYC reset anytime via Support.",
                            color = Color.White.copy(alpha = 0.9f),
                            fontSize = 11.sp,
                            lineHeight = 16.sp
                        )

                        Text(
                            text = "2. PAYMENT GATEWAY, RECEIPT PROOFS & SUPPORT MEDIA",
                            color = EmeraldGreen,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "When initiating deposits, withdrawals, or transaction dispute reports, we process:\n\n• Bound bank payout details or cryptocurrency wallet addresses and transaction references\n• Payment proof screenshots or support chat attachments that you intentionally select using Android's zero-permission Photo Picker (Zelox never scans or accesses your broader photo gallery)",
                            color = Color.White.copy(alpha = 0.9f),
                            fontSize = 11.sp,
                            lineHeight = 16.sp
                        )

                        Text(
                            text = "3. CLOUD SYNC, STORAGE & PUSH ALERTS",
                            color = EmeraldGreen,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "• Cloud Backup & Recovery: Account balances, contracts, and transaction records sync over TLS/HTTPS with Firebase Firestore and Supabase so you can recover your account across sessions. Quick recovery snapshots keep a recent window of history while full investment and transaction ledgers sync in batches.\n• Cross-Device Invite Links: Public referral code indexes are synced across devices so invite links (including https://v0-zelox-mobile.vercel.app/ app links) can validate and pre-fill referral codes during sign-up.\n• Real-Time & Closed-App Alerts: With your notification permission (POST_NOTIFICATIONS), Zelox uses Firebase Cloud Messaging (topic 'zelox_all_users') and staggered periodic WorkManager background checks to deliver urgent alerts and announcements even when the app is closed.",
                            color = Color.White.copy(alpha = 0.9f),
                            fontSize = 11.sp,
                            lineHeight = 16.sp
                        )

                        Text(
                            text = "4. ENCRYPTION & STRICT THIRD-PARTY RESTRICTION",
                            color = EmeraldGreen,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "All network traffic uses encrypted TLS/HTTPS channels, and local security preferences are protected on-device. We enforce a strict NO-SALE policy: your identity records, payout credentials, and proof attachments are never sold or shared with third-party advertisers.",
                            color = Color.White.copy(alpha = 0.9f),
                            fontSize = 11.sp,
                            lineHeight = 16.sp
                        )

                        Text(
                            text = "5. YOUR RIGHTS & ACCOUNT DELETION",
                            color = EmeraldGreen,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "You may inspect your profile, manage optional storage preferences, or permanently delete your account anytime under Settings > Decommission (or via Support). Account decommission removes active session access and restricts re-use of archived credentials.",
                            color = Color.White.copy(alpha = 0.9f),
                            fontSize = 11.sp,
                            lineHeight = 16.sp
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                HorizontalDivider(color = BorderColor)
                Spacer(modifier = Modifier.height(14.dp))

                Button(
                    onClick = onDismiss,
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldGreen),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(
                        text = "DISMISS PRIVACY NOTICE",
                        color = DeepObsidian,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp
                    )
                }
            }
        }
    }
}

@Composable
fun ZeloxCookieDialog(onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 560.dp)
                .padding(16.dp),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
            border = BorderStroke(1.5.dp, ElectricBlue.copy(alpha = 0.5f))
        ) {
            Column(
                modifier = Modifier
                    .padding(20.dp)
                    .fillMaxSize()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Default.Settings,
                        contentDescription = null,
                        tint = ElectricBlue,
                        modifier = Modifier.size(24.dp)
                    )
                    Column {
                        Text(
                            text = "COOKIE POLICY",
                            color = Color.White,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.5.sp
                        )
                        Text(
                            text = "SANDBOX STORAGE & PREFERENCES RULES",
                            color = DarkGreyText,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                HorizontalDivider(color = BorderColor)
                Spacer(modifier = Modifier.height(12.dp))

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    val scrollState = rememberScrollState()
                    Column(
                        modifier = Modifier
                            .verticalScroll(scrollState)
                            .padding(end = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Text(
                            text = "HOW MOBILE APPLICATIONS UTILIZE COOKIES",
                            color = ElectricBlue,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )

                        Text(
                            text = "While traditional web browsers write text files to your computer, native mobile apps like Zelox utilize secure persistent sandboxed key-value files (SharedPreferences), local databases (such as SQLite/Room), and device hardware identifier tokens. We refer to these as 'Cookies & Storage Tokens' for transparency and regulatory compliance.",
                            color = Color.White.copy(alpha = 0.9f),
                            fontSize = 11.sp,
                            lineHeight = 16.sp
                        )

                        Text(
                            text = "1. MANDATORY: STRICTLY NECESSARY COOKIES",
                            color = ElectricBlue,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "These tokens cannot be toggled off because they are critical to basic functionality:\n\n• User Login Session Key (keeps you logged in securely so you don't have to retype your credentials every session)\n• Biometric/Pattern State Flags (validates that you have completed security locks)\n• Security Routing Seeds (authenticates communication endpoints with our database API)",
                            color = Color.White.copy(alpha = 0.9f),
                            fontSize = 11.sp,
                            lineHeight = 16.sp
                        )

                        Text(
                            text = "2. OPTIONAL: QUANTITATIVE CACHE TOKENS",
                            color = ElectricBlue,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "These items are stored inside our encrypted SQLite database layer to significantly speed up your user experience:\n\n• ROI Histograms & Investment Plan Caches\n• Support Message Log Caches\n• Site Theme & Interface Preferences",
                            color = Color.White.copy(alpha = 0.9f),
                            fontSize = 11.sp,
                            lineHeight = 16.sp
                        )

                        Text(
                            text = "3. OPTIONAL: DIAGNOSTIC & ANALYTICS DATA",
                            color = ElectricBlue,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "These identifiers transmit telemetry metadata anonymously to enable active system optimization:\n\n• Application Load Speeds and Network Sync Latencies\n• Crash Dump Files (enabling engineers to resolve bugs immediately)\n• Referral Reward Trigger Nodes",
                            color = Color.White.copy(alpha = 0.9f),
                            fontSize = 11.sp,
                            lineHeight = 16.sp
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                HorizontalDivider(color = BorderColor)
                Spacer(modifier = Modifier.height(14.dp))

                Button(
                    onClick = onDismiss,
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(
                        text = "I UNDERSTAND COOKIE USE",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp
                    )
                }
            }
        }
    }
}

@Composable
fun CookiePreferencesDialog(
    viewModel: InvestmentViewModel,
    onDismiss: () -> Unit
) {
    val currentFunctional by viewModel.isFunctionalCookiesAccepted.collectAsState()
    val currentPerformance by viewModel.isPerformanceCookiesAccepted.collectAsState()
    var checkedFunctional by remember(currentFunctional) { mutableStateOf(currentFunctional) }
    var checkedPerformance by remember(currentPerformance) { mutableStateOf(currentPerformance) }

    Dialog(onDismissRequest = onDismiss) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
            border = BorderStroke(1.5.dp, GoldAccent.copy(alpha = 0.5f))
        ) {
            Column(
                modifier = Modifier
                    .padding(20.dp)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Settings,
                        contentDescription = null,
                        tint = GoldAccent,
                        modifier = Modifier.size(24.dp)
                    )
                    Text(
                        text = "CONFIGURE STORAGE TOKENS",
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }

                HorizontalDivider(color = BorderColor)

                Text(
                    text = "Configure how Zelox manages secure device data storage. Toggling off optional items may degrade visual speed or transaction logging latency.",
                    color = SilverGray,
                    fontSize = 11.sp,
                    lineHeight = 14.sp
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "STRICTLY NECESSARY KEYS (MANDATORY)",
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Required for node login session preservation and secure challenge locks.",
                            color = DarkGreyText,
                            fontSize = 9.sp,
                            lineHeight = 12.sp
                        )
                    }
                    Switch(
                        checked = true,
                        onCheckedChange = null,
                        enabled = false,
                        colors = SwitchDefaults.colors(
                            disabledUncheckedThumbColor = GoldAccent,
                            disabledCheckedTrackColor = GoldAccent.copy(alpha = 0.3f),
                            disabledCheckedThumbColor = GoldAccent
                        )
                    )
                }

                HorizontalDivider(color = BorderColor.copy(alpha = 0.5f))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "QUANTITATIVE LEDGER CACHING (RECOMMENDED)",
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Stores ROI histories, plans, and charts locally for instantaneous startup times.",
                            color = DarkGreyText,
                            fontSize = 9.sp,
                            lineHeight = 12.sp
                        )
                    }
                    Switch(
                        checked = checkedFunctional,
                        onCheckedChange = { checkedFunctional = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = EmeraldGreen,
                            checkedTrackColor = EmeraldGreen.copy(alpha = 0.3f),
                            uncheckedBorderColor = BorderColor
                        )
                    )
                }

                HorizontalDivider(color = BorderColor.copy(alpha = 0.5f))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "DIAGNOSTIC TELEMETRY & LATENCY LOGS",
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Transmits load speeds and crash logs anonymously to alert engineers of ledger sync bugs.",
                            color = DarkGreyText,
                            fontSize = 9.sp,
                            lineHeight = 12.sp
                        )
                    }
                    Switch(
                        checked = checkedPerformance,
                        onCheckedChange = { checkedPerformance = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = EmeraldGreen,
                            checkedTrackColor = EmeraldGreen.copy(alpha = 0.3f),
                            uncheckedBorderColor = BorderColor
                        )
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        border = BorderStroke(1.dp, BorderColor),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = "CANCEL",
                            color = Color.White,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Button(
                        onClick = {
                            viewModel.acceptCookies(true, checkedFunctional, checkedPerformance)
                            onDismiss()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = GoldAccent),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = "SAVE & AUTHORIZE",
                            color = DeepObsidian,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

private tailrec fun findContextActivity(context: Context): Activity? = when (context) {
    is Activity -> context
    is ContextWrapper -> findContextActivity(context.baseContext)
    else -> null
}

@Composable
fun CookieConsentGateHost(
    viewModel: InvestmentViewModel,
    cookiesAccepted: Boolean,
    showPreferencesDialog: Boolean,
    onShowPreferencesChange: (Boolean) -> Unit
) {
    val context = LocalContext.current
    var showPrivacyFromGate by remember { mutableStateOf(false) }
    var showCookieFromGate by remember { mutableStateOf(false) }

    if (showPrivacyFromGate) {
        ZeloxPrivacyDialog(onDismiss = { showPrivacyFromGate = false })
    }
    if (showCookieFromGate) {
        ZeloxCookieDialog(onDismiss = { showCookieFromGate = false })
    }

    if (showPreferencesDialog) {
        CookiePreferencesDialog(
            viewModel = viewModel,
            onDismiss = { onShowPreferencesChange(false) }
        )
    } else if (!cookiesAccepted && !showPrivacyFromGate && !showCookieFromGate) {
        CookieConsentGateDialog(
            onAcceptAll = { viewModel.acceptCookies(true, true, true) },
            onManagePreferences = { onShowPreferencesChange(true) },
            onRejectAndExit = {
                viewModel.rejectCookies()
                findContextActivity(context)?.let { activity ->
                    activity.finishAffinity()
                    activity.finishAndRemoveTask()
                }
            },
            onOpenPrivacyPolicy = { showPrivacyFromGate = true },
            onOpenCookiePolicy = { showCookieFromGate = true }
        )
    }
}

@Composable
fun CookieConsentGateDialog(
    onAcceptAll: () -> Unit,
    onManagePreferences: () -> Unit,
    onRejectAndExit: () -> Unit,
    onOpenPrivacyPolicy: () -> Unit,
    onOpenCookiePolicy: () -> Unit
) {
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false
        )
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 440.dp)
                .padding(20.dp)
                .testTag("cookie_consent_gate_dialog"),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
            border = BorderStroke(1.5.dp, GoldAccent.copy(alpha = 0.65f)),
            elevation = CardDefaults.cardElevation(defaultElevation = 12.dp)
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(GoldAccent.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = "Required Cookie & Storage Consent",
                            tint = GoldAccent,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column {
                        Text(
                            text = "COOKIE & STORAGE CONSENT",
                            color = GoldAccent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.6.sp
                        )
                        Text(
                            text = "REQUIRED BEFORE LOGIN OR SIGN-UP",
                            color = DarkGreyText,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                HorizontalDivider(color = BorderColor)

                Text(
                    text = "Zelox uses essential on-device storage keys, security session tokens, and encrypted cloud sync identifiers to authenticate your login safely and protect your account. You must accept required cookies to continue; rejecting will close the app.",
                    color = SilverGray,
                    fontSize = 12.sp,
                    lineHeight = 17.sp
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Read Privacy Policy",
                        color = EmeraldGreen,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clickable { onOpenPrivacyPolicy() }
                            .padding(vertical = 4.dp)
                            .testTag("cookie_gate_privacy_link")
                    )
                    Text(text = "•", color = DarkGreyText, fontSize = 11.sp)
                    Text(
                        text = "Read Cookie Policy",
                        color = ElectricBlue,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clickable { onOpenCookiePolicy() }
                            .padding(vertical = 4.dp)
                            .testTag("cookie_gate_policy_link")
                    )
                }

                Button(
                    onClick = onAcceptAll,
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldGreen),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("cookie_accept_button")
                ) {
                    Text(
                        text = "ACCEPT & CONTINUE",
                        color = DeepObsidian,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }

                OutlinedButton(
                    onClick = onManagePreferences,
                    border = BorderStroke(1.dp, GoldAccent.copy(alpha = 0.55f)),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("cookie_manage_button")
                ) {
                    Text(
                        text = "MANAGE PREFERENCES",
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                OutlinedButton(
                    onClick = onRejectAndExit,
                    border = BorderStroke(1.dp, LossRed.copy(alpha = 0.7f)),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = LossRed.copy(alpha = 0.10f)
                    ),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("cookie_reject_exit_button")
                ) {
                    Text(
                        text = "REJECT & EXIT APP",
                        color = LossRed,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }
        }
    }
}

@Composable
fun OutdatedAppVersionDialog(
    blockInfo: InvestmentViewModel.OutdatedVersionBlock,
    onDismiss: () -> Unit,
    context: Context
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = DarkSlateCard,
        shape = RoundedCornerShape(18.dp),
        icon = {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(LossRed.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Warning,
                    contentDescription = "App Out of Date",
                    tint = LossRed,
                    modifier = Modifier.size(32.dp)
                )
            }
        },
        title = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "APPLICATION OUT OF DATE",
                    color = Color.White,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 16.sp,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "UPGRADE REQUIRED TO ACCESS ACCOUNT",
                    color = LossRed,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.5.sp
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = blockInfo.message.ifBlank {
                        "This version of the app is out of date. To access your account securely and continue using all features, please download and install the new version from our official website."
                    },
                    color = SilverGray,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    textAlign = TextAlign.Center
                )

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(DeepObsidian)
                        .border(1.dp, BorderColor, RoundedCornerShape(8.dp))
                        .padding(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("YOUR VERSION", color = DarkGreyText, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
                            Text(
                                "v${blockInfo.localVersion}",
                                color = LossRed,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                        Icon(imageVector = Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, tint = DarkGreyText, modifier = Modifier.size(16.dp))
                        Column(horizontalAlignment = Alignment.End) {
                            Text("REQUIRED LATEST", color = DarkGreyText, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
                            Text(
                                "v${blockInfo.requiredVersion}",
                                color = EmeraldGreen,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                }

                Text(
                    text = "OFFICIAL DOWNLOAD SHORT LINK:",
                    color = GoldAccent,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.Start)
                )

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(DeepObsidian)
                        .border(1.dp, GoldAccent.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = blockInfo.downloadUrl,
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                val clip = ClipData.newPlainText("Update Link", blockInfo.downloadUrl)
                                clipboard.setPrimaryClip(clip)
                                Toast.makeText(context, "Download link copied to clipboard!", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(imageVector = Icons.Default.Share, contentDescription = "Copy Link", tint = GoldAccent, modifier = Modifier.size(16.dp))
                        }
                    }
                }

                Button(
                    onClick = {
                        try {
                            val uri = Uri.parse(
                                if (!blockInfo.downloadUrl.startsWith("http://") && !blockInfo.downloadUrl.startsWith("https://")) {
                                    "https://${blockInfo.downloadUrl}"
                                } else {
                                    blockInfo.downloadUrl
                                }
                            )
                            val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            context.startActivity(intent)
                        } catch (e: Exception) {
                            Toast.makeText(context, "Could not open browser: ${e.message}", Toast.LENGTH_LONG).show()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = GoldAccent),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Icon(imageVector = Icons.Default.PlayArrow, contentDescription = null, tint = DeepObsidian, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        "DOWNLOAD NEW VERSION (BROWSER)",
                        color = DeepObsidian,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 11.sp
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("CLOSE", color = DarkGreyText, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
    )
}
