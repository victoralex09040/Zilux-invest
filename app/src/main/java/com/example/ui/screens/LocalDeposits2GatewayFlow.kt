package com.example.ui.screens

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.*
import com.example.ui.InvestmentViewModel
import com.example.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.util.UUID

/**
 * Opens the ZLX Pay website URL (`<PRODUCTION_BASE_URL>/?payment_id=<URL-ENCODED-PAYMENT_ID>`)
 * inside a Chrome Custom Tab when available, falling back to the device browser.
 * Returns true if an external browser/Custom Tab activity was launched.
 */
internal fun openGatewayInCustomTabOrBrowser(context: Context, checkoutUrl: String): Boolean {
    val uri = Uri.parse(checkoutUrl)
    val customTabIntent = Intent(Intent.ACTION_VIEW, uri).apply {
        putExtras(
            Bundle().apply {
                putBinder("android.support.customtabs.extra.SESSION", null)
            }
        )
        putExtra("android.support.customtabs.extra.TOOLBAR_COLOR", android.graphics.Color.parseColor("#0B0F19"))
        putExtra("android.support.customtabs.extra.TITLE_VISIBILITY", 1)
        addCategory(Intent.CATEGORY_BROWSABLE)
        if (context !is Activity) {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    return try {
        context.startActivity(customTabIntent)
        true
    } catch (_: ActivityNotFoundException) {
        val fallbackIntent = Intent(Intent.ACTION_VIEW, uri).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
            if (context !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        try {
            context.startActivity(fallbackIntent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        }
    }
}

/**
 * Local Deposits 2 (ZLX Pay External Nigerian Bank Transfer Gateway) Flow.
 *
 * Lifecycle:
 * 1. Calls POST /api/v1/payments/create with a fresh UUID idempotency key per attempt.
 * 2. Only on create success, opens <PRODUCTION_BASE_URL>/?payment_id=<URL-ENCODED-PAYMENT_ID>
 *    in a Custom Tab or browser so the user never has to re-enter amount or username.
 * 3. Polls GET /api/v1/payments/status/<URL-ENCODED-PAYMENT_ID> every ~15 seconds while active
 *    and immediately when the app returns to the foreground (ON_RESUME).
 * 4. Admin website review is the single source of truth; stops polling on APPROVED, INVALID, or EXPIRED.
 * 5. Supports fallback in-app proof submission with JPG/PNG/WebP data URL (<= 3 MB) & duplicate guard.
 */
@Composable
fun LocalDeposits2GatewayFlow(
    viewModel: InvestmentViewModel,
    user: User?,
    dollarAmount: Double,
    onBackToSelection: () -> Unit,
    onDepositApproved: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val clipboardManager = LocalClipboardManager.current
    val coroutineScope = rememberCoroutineScope()

    var currentStatus by remember { mutableStateOf(ExternalPaymentStatus.CREATED) }
    var paymentResponse by remember { mutableStateOf<PaymentResponse?>(null) }
    var statusResponse by remember { mutableStateOf<PaymentStatusResponse?>(null) }

    var isLoading by remember { mutableStateOf(true) }
    var isSubmittingProof by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var browserNotice by remember { mutableStateOf<String?>(null) }

    // Form inputs for optional fallback proof submission
    var senderFullName by remember { mutableStateOf(user?.fullName ?: "") }
    var senderAccountNumber by remember { mutableStateOf("") }
    var senderBankName by remember { mutableStateOf("") }
    var proofReference by remember { mutableStateOf("") }
    var proofImageDataUrl by remember { mutableStateOf<String?>(null) }
    var proofImageName by remember { mutableStateOf<String?>(null) }

    // Countdown timer in seconds
    var remainingSeconds by remember { mutableLongStateOf(1800L) }

    var hasOpenedGatewayPage by remember { mutableStateOf(false) }
    var showManualFallback by remember { mutableStateOf(false) }
    var isManualCheckingStatus by remember { mutableStateOf(false) }
    var lastCheckedLabel by remember { mutableStateOf<String?>(null) }
    var creditedConfirmed by remember { mutableStateOf(false) }

    // Fresh UUID per deposit attempt (sent in X-Idempotency-Key header and idempotency_key body field)
    var idempotencyKey by remember { mutableStateOf(UUID.randomUUID().toString()) }

    BackHandler {
        onBackToSelection()
    }

    // Zero-permission Android Photo Picker formatting receipt as a JPG/PNG/WebP Data URL (<= 3 MB)
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            try {
                val detectedMime = context.contentResolver.getType(uri)?.lowercase()
                val rawBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                if (rawBytes == null || rawBytes.isEmpty()) {
                    errorMessage = "Could not read selected receipt image."
                    return@rememberLauncherForActivityResult
                }

                val directFormat = if (
                    (detectedMime == "image/jpeg" || detectedMime == "image/jpg" ||
                        detectedMime == "image/png" || detectedMime == "image/webp") &&
                    rawBytes.size <= (ExternalPaymentGatewayConfig.MAX_PROOF_IMAGE_BYTES * 3) / 4
                ) {
                    ExternalPaymentGatewayConfig.formatProofImageDataUrl(detectedMime, rawBytes)
                } else {
                    null
                }

                if (directFormat != null && directFormat.isSuccess) {
                    proofImageDataUrl = directFormat.getOrNull()
                    val ext = when (detectedMime) {
                        "image/png" -> "png"
                        "image/webp" -> "webp"
                        else -> "jpg"
                    }
                    proofImageName = "transfer_receipt_${System.currentTimeMillis()}.$ext"
                    errorMessage = null
                    return@rememberLauncherForActivityResult
                }

                // Scale & compress to JPEG within the 3 MB Data URL limit
                val bitmap = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size)
                if (bitmap == null) {
                    errorMessage = "Unsupported image format. Please pick a JPG, PNG, or WebP receipt."
                    return@rememberLauncherForActivityResult
                }

                val maxDim = 1200
                val ratio = minOf(1.0f, maxDim.toFloat() / maxOf(bitmap.width, bitmap.height))
                val scaledBitmap = if (ratio < 1.0f) {
                    Bitmap.createScaledBitmap(
                        bitmap,
                        (bitmap.width * ratio).toInt().coerceAtLeast(1),
                        (bitmap.height * ratio).toInt().coerceAtLeast(1),
                        true
                    )
                } else {
                    bitmap
                }

                var encodedResult: Result<String> = Result.failure(IllegalArgumentException("Could not encode receipt."))
                for (quality in listOf(80, 65, 50, 35)) {
                    val out = ByteArrayOutputStream()
                    scaledBitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
                    encodedResult = ExternalPaymentGatewayConfig.formatProofImageDataUrl("image/jpeg", out.toByteArray())
                    if (encodedResult.isSuccess) break
                }

                if (encodedResult.isSuccess) {
                    proofImageDataUrl = encodedResult.getOrNull()
                    proofImageName = "transfer_receipt_${System.currentTimeMillis()}.jpg"
                    errorMessage = null
                } else {
                    errorMessage = encodedResult.exceptionOrNull()?.message
                        ?: "Receipt image exceeds 3 MB limit. Please choose a smaller image."
                }
            } catch (e: Exception) {
                errorMessage = "Failed to load proof image: ${e.message ?: "unknown error"}"
            }
        }
    }

    var hasShownPendingReceiptForSession by remember(paymentResponse?.paymentId) { mutableStateOf(false) }

    suspend fun handleGatewayStatusUpdate(statusObj: PaymentStatusResponse) {
        val payment = paymentResponse ?: return
        statusResponse = statusObj
        lastCheckedLabel = "Synced with ZLX Pay"
        when (statusObj.status) {
            ExternalPaymentStatus.APPROVED -> {
                if (!creditedConfirmed) {
                    val newlyCredited = viewModel.creditExternalGatewayDeposit(payment, statusObj)
                    val alreadyApproved = newlyCredited ||
                        viewModel.hasApprovedGatewayDeposit(payment.paymentId, payment.uniqueCode)
                    if (alreadyApproved) {
                        creditedConfirmed = true
                        onDepositApproved()
                    }
                }
                currentStatus = ExternalPaymentStatus.APPROVED
            }
            ExternalPaymentStatus.CUSTOMER_SUBMITTED_PROOF,
            ExternalPaymentStatus.PENDING_REVIEW -> {
                val opened = viewModel.recordPendingExternalGatewayDeposit(
                    payment = payment,
                    openReceiptModal = !hasShownPendingReceiptForSession,
                    senderName = statusObj.resolvedSenderName ?: senderFullName.trim().takeIf { it.isNotBlank() },
                    senderAccountNumber = statusObj.senderAccountNumber ?: senderAccountNumber.trim().takeIf { it.isNotBlank() },
                    senderBankName = statusObj.senderBankName ?: senderBankName.trim().takeIf { it.isNotBlank() },
                    proofReference = statusObj.proofReference ?: proofReference.trim().takeIf { it.isNotBlank() }
                )
                if (opened) {
                    hasShownPendingReceiptForSession = true
                }
                if (statusObj.status != currentStatus) {
                    currentStatus = statusObj.status
                }
            }
            ExternalPaymentStatus.INVALID,
            ExternalPaymentStatus.EXPIRED -> {
                viewModel.markExternalGatewayDepositRejected(payment.paymentId, payment.uniqueCode)
                currentStatus = statusObj.status
            }
            else -> {
                if (statusObj.status != currentStatus) {
                    currentStatus = statusObj.status
                }
            }
        }
    }

    fun checkGatewayStatusOnce(
        markPendingIfStillOpen: Boolean = false,
        openPendingReceiptOnResume: Boolean = false
    ) {
        val payment = paymentResponse ?: return
        if (currentStatus.isTerminal || isManualCheckingStatus) return
        isManualCheckingStatus = true
        coroutineScope.launch {
            try {
                val res = viewModel.externalGatewayClient.checkStatus(payment.paymentId)
                val statusObj = res.getOrNull()
                if (statusObj != null) {
                    handleGatewayStatusUpdate(statusObj)
                    if (markPendingIfStillOpen && !statusObj.status.isTerminal) {
                        viewModel.recordPendingExternalGatewayDeposit(
                            payment = payment,
                            openReceiptModal = !hasShownPendingReceiptForSession,
                            senderName = statusObj.resolvedSenderName ?: senderFullName.trim().takeIf { it.isNotBlank() },
                            senderAccountNumber = statusObj.senderAccountNumber ?: senderAccountNumber.trim().takeIf { it.isNotBlank() },
                            senderBankName = statusObj.senderBankName ?: senderBankName.trim().takeIf { it.isNotBlank() },
                            proofReference = statusObj.proofReference ?: proofReference.trim().takeIf { it.isNotBlank() }
                        )
                        hasShownPendingReceiptForSession = true
                    } else if (openPendingReceiptOnResume && !statusObj.status.isTerminal && !hasShownPendingReceiptForSession) {
                        viewModel.openGatewayDepositReceipt(payment, statusObj)
                        hasShownPendingReceiptForSession = true
                    }
                } else {
                    lastCheckedLabel = "Waiting for ZLX Pay sync"
                    if (markPendingIfStillOpen) {
                        viewModel.recordPendingExternalGatewayDeposit(
                            payment = payment,
                            openReceiptModal = !hasShownPendingReceiptForSession,
                            senderName = senderFullName.trim().takeIf { it.isNotBlank() },
                            senderAccountNumber = senderAccountNumber.trim().takeIf { it.isNotBlank() },
                            senderBankName = senderBankName.trim().takeIf { it.isNotBlank() },
                            proofReference = proofReference.trim().takeIf { it.isNotBlank() }
                        )
                        hasShownPendingReceiptForSession = true
                    } else if (openPendingReceiptOnResume && !hasShownPendingReceiptForSession) {
                        viewModel.openGatewayDepositReceipt(payment, null)
                        hasShownPendingReceiptForSession = true
                    }
                }
            } finally {
                isManualCheckingStatus = false
            }
        }
    }

    fun launchZlxPayWebsite(payment: PaymentResponse) {
        val checkoutUrl = viewModel.buildHostedGatewayCheckoutUrl(payment.paymentId)
        val launched = openGatewayInCustomTabOrBrowser(context, checkoutUrl)
        hasOpenedGatewayPage = launched
        if (!launched) {
            showManualFallback = true
            browserNotice = "Could not open an external browser or Custom Tab on this device. You can use the manual bank details below."
        } else {
            browserNotice = null
        }
    }

    // Step 1: Create payment session on gateway backend; ONLY open ZLX Pay website on success
    fun initiatePaymentSession(newAttempt: Boolean = true) {
        if (newAttempt) {
            idempotencyKey = UUID.randomUUID().toString()
            paymentResponse = null
            statusResponse = null
            creditedConfirmed = false
            hasOpenedGatewayPage = false
            showManualFallback = false
            isSubmittingProof = false
            proofImageDataUrl = null
            proofImageName = null
            browserNotice = null
        }
        isLoading = true
        errorMessage = null
        coroutineScope.launch {
            val safeUsername = user?.username?.trim().orEmpty().ifBlank { "zelox_guest" }
            val req = CreatePaymentRequest(
                username = safeUsername,
                userId = safeUsername,
                dollarAmount = dollarAmount,
                idempotencyKey = idempotencyKey
            )
            val result = viewModel.externalGatewayClient.createPayment(req)
            if (result.isSuccess) {
                val res = result.getOrNull()
                if (res != null && res.paymentId.isNotBlank()) {
                    paymentResponse = res
                    remainingSeconds = res.countdownSeconds
                    currentStatus = res.status
                    isLoading = false
                    // Open <PRODUCTION_BASE_URL>/?payment_id=<URL-ENCODED-PAYMENT_ID> in Custom Tab / Browser
                    launchZlxPayWebsite(res)
                    // Immediately persist as PENDING in Transaction History so ON_RESUME & ledger refresh track it.
                    // If staying in-app (manual fallback), open the stamped pending receipt right away;
                    // if Custom Tab opened, wait for ON_RESUME so the user sees the stamp punch animation live.
                    val newlyLogged = viewModel.recordPendingExternalGatewayDeposit(
                        payment = res,
                        openReceiptModal = !hasOpenedGatewayPage
                    )
                    if (!hasOpenedGatewayPage && newlyLogged) {
                        hasShownPendingReceiptForSession = true
                    }
                } else {
                    errorMessage = "Gateway did not return a valid payment ID. Please retry."
                    isLoading = false
                }
            } else {
                // Do NOT open the payment page when /create fails
                errorMessage = result.exceptionOrNull()?.message ?: "Gateway connection failed."
                isLoading = false
            }
        }
    }

    // Step 2 (Fallback): Submit proof natively with duplicate guard & JPG/PNG/WebP data URL (<= 3 MB)
    fun submitTransferProof() {
        val payment = paymentResponse ?: return
        if (isSubmittingProof || viewModel.externalGatewayClient.hasSubmittedProofFor(payment.paymentId)) {
            errorMessage = "Transfer proof has already been submitted for this payment."
            return
        }
        if (senderFullName.isBlank() || senderAccountNumber.isBlank() || senderBankName.isBlank()) {
            errorMessage = "Please enter sender full name, account number, and bank name."
            return
        }
        if (proofImageDataUrl == null) {
            errorMessage = "Please attach a transfer receipt image (JPG, PNG, or WebP, max 3 MB)."
            return
        }

        isSubmittingProof = true
        isLoading = true
        errorMessage = null
        coroutineScope.launch {
            try {
                val req = SubmitPaymentProofRequest(
                    paymentId = payment.paymentId,
                    uniqueCode = payment.uniqueCode,
                    senderFullName = senderFullName.trim(),
                    senderAccountNumber = senderAccountNumber.trim(),
                    senderBankName = senderBankName.trim(),
                    proofReference = proofReference.trim().ifBlank { payment.uniqueCode },
                    proofImageBase64 = proofImageDataUrl
                )

                val result = viewModel.externalGatewayClient.submitProof(req)
                if (result.isSuccess) {
                    val res = result.getOrNull()
                    statusResponse = res
                    currentStatus = res?.status ?: ExternalPaymentStatus.PENDING_REVIEW
                    val opened = viewModel.recordPendingExternalGatewayDeposit(
                        payment = payment,
                        openReceiptModal = !hasShownPendingReceiptForSession,
                        senderName = senderFullName.trim(),
                        senderAccountNumber = senderAccountNumber.trim(),
                        senderBankName = senderBankName.trim(),
                        proofReference = proofReference.trim().ifBlank { payment.uniqueCode }
                    )
                    if (!opened && !hasShownPendingReceiptForSession) {
                        viewModel.openGatewayDepositReceipt(payment, res)
                    }
                    hasShownPendingReceiptForSession = true
                } else {
                    errorMessage = result.exceptionOrNull()?.message ?: "Failed to submit transfer proof to gateway."
                }
            } finally {
                isSubmittingProof = false
                isLoading = false
            }
        }
    }

    // Step 3a: Poll GET /api/v1/payments/status/<URL-ENCODED-PAYMENT_ID> every ~15 seconds while active;
    // stop polling when settled (APPROVED / INVALID) or EXPIRED.
    LaunchedEffect(paymentResponse?.paymentId, currentStatus) {
        val paymentId = paymentResponse?.paymentId ?: return@LaunchedEffect
        if (!currentStatus.isTerminal && currentStatus != ExternalPaymentStatus.CREATED) {
            var attempts = 0
            while (attempts < 150) {
                delay(ExternalPaymentGatewayConfig.POLL_INTERVAL_MS)
                attempts++
                val res = viewModel.externalGatewayClient.checkStatus(paymentId)
                val statusObj = res.getOrNull()
                if (statusObj != null) {
                    handleGatewayStatusUpdate(statusObj)
                    if (statusObj.status.isTerminal) {
                        break
                    }
                }
            }
        }
    }

    // Step 3b: Immediately check payment status when returning to the app foreground (e.g. from Custom Tab / browser)
    DisposableEffect(lifecycleOwner, paymentResponse?.paymentId, currentStatus) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val active = paymentResponse
                if (active != null && !currentStatus.isTerminal) {
                    checkGatewayStatusOnce(
                        markPendingIfStillOpen = false,
                        openPendingReceiptOnResume = hasOpenedGatewayPage && !hasShownPendingReceiptForSession
                    )
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Countdown timer ticker
    LaunchedEffect(currentStatus, remainingSeconds) {
        if (currentStatus == ExternalPaymentStatus.PAYMENT_DETAILS_SHOWN && remainingSeconds > 0) {
            delay(1000)
            remainingSeconds--
            if (remainingSeconds <= 0) {
                checkGatewayStatusOnce(markPendingIfStillOpen = false)
                if (!currentStatus.isTerminal) {
                    currentStatus = ExternalPaymentStatus.EXPIRED
                }
            }
        }
    }

    // Initial session creation
    LaunchedEffect(Unit) {
        initiatePaymentSession(newAttempt = true)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Gateway Top Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clickable { onBackToSelection() }
                    .padding(vertical = 4.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back to deposit methods",
                    tint = SilverGray,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "BACK TO METHODS",
                    color = SilverGray,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .background(EmeraldGreen.copy(alpha = 0.15f))
                    .border(1.dp, EmeraldGreen.copy(alpha = 0.4f), RoundedCornerShape(20.dp))
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(EmeraldGreen)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "ZLX PAY GATEWAY",
                        color = EmeraldGreen,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // Error Banner
        if (errorMessage != null) {
            Card(
                colors = CardDefaults.cardColors(containerColor = LossRed.copy(alpha = 0.15f)),
                border = BorderStroke(1.dp, LossRed.copy(alpha = 0.5f)),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = "Gateway error",
                            tint = LossRed,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "GATEWAY CONNECTION ERROR",
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = { errorMessage = null },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Dismiss error",
                                tint = SilverGray,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    Text(
                        text = errorMessage ?: "",
                        color = Color.White,
                        fontSize = 11.sp,
                        lineHeight = 15.sp
                    )

                    if (paymentResponse == null) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Button(
                            onClick = { initiatePaymentSession(newAttempt = true) },
                            colors = ButtonDefaults.buttonColors(containerColor = LossRed),
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("retry_create_payment_button")
                        ) {
                            Text("RETRY PAYMENT SESSION", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        if (browserNotice != null) {
            Card(
                colors = CardDefaults.cardColors(containerColor = GoldAccent.copy(alpha = 0.12f)),
                border = BorderStroke(1.dp, GoldAccent.copy(alpha = 0.4f)),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = browserNotice ?: "",
                    color = GoldAccent,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        // LOADING STATE
        if (isLoading && paymentResponse == null) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
                border = BorderStroke(1.dp, BorderColor)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(40.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    CircularProgressIndicator(color = EmeraldGreen, modifier = Modifier.size(44.dp))
                    Text(
                        text = "CREATING ZLX PAY SESSION...",
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp
                    )
                    Text(
                        text = "Securing official Naira conversion and assigned bank coordinates before opening ZLX Pay.",
                        color = SilverGray,
                        fontSize = 11.sp,
                        textAlign = TextAlign.Center,
                        lineHeight = 15.sp
                    )
                }
            }
            return
        }

        // STATE 1: PAYMENT_DETAILS_SHOWN
        if (currentStatus == ExternalPaymentStatus.PAYMENT_DETAILS_SHOWN && paymentResponse != null) {
            val payment = paymentResponse!!

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
                border = BorderStroke(1.dp, GoldAccent.copy(alpha = 0.5f)),
                shape = RoundedCornerShape(12.dp)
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
                                text = "ZLX PAY CHECKOUT READY",
                                color = GoldAccent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 0.5.sp
                            )
                            Text(
                                text = "Complete your bank transfer and upload receipt on the ZLX Pay page, then return here.",
                                color = SilverGray,
                                fontSize = 11.sp,
                                lineHeight = 15.sp
                            )
                        }

                        val minutes = remainingSeconds / 60
                        val secs = remainingSeconds % 60
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(DeepObsidian)
                                .border(1.dp, GoldAccent.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.Timer,
                                    contentDescription = "Session countdown",
                                    tint = GoldAccent,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = String.format("%02d:%02d", minutes, secs),
                                    color = GoldAccent,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Amount to Pay:", color = SilverGray, fontSize = 11.sp)
                        Text(
                            text = "₦${String.format("%,.2f", payment.nairaAmount)} ($${String.format("%,.2f", payment.dollarAmount)})",
                            color = EmeraldGreen,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.ExtraBold,
                            fontFamily = FontFamily.Monospace
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Unique Payment Code:", color = SilverGray, fontSize = 11.sp)
                        Text(
                            text = payment.uniqueCode,
                            color = GoldAccent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                    }

                    Button(
                        onClick = { launchZlxPayWebsite(payment) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("open_gateway_browser_button"),
                        colors = ButtonDefaults.buttonColors(containerColor = GoldAccent),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.OpenInBrowser,
                            contentDescription = "Open ZLX Pay in browser",
                            tint = DeepObsidian
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (hasOpenedGatewayPage) "REOPEN ZLX PAY WEBSITE" else "OPEN ZLX PAY WEBSITE",
                            color = DeepObsidian,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }

                    OutlinedButton(
                        onClick = { checkGatewayStatusOnce(markPendingIfStillOpen = true) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("manual_check_status_button"),
                        enabled = !isManualCheckingStatus,
                        border = BorderStroke(1.dp, EmeraldGreen.copy(alpha = 0.6f)),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        if (isManualCheckingStatus) {
                            CircularProgressIndicator(color = EmeraldGreen, modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("CHECKING ZLX PAY STATUS...", color = EmeraldGreen, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        } else {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Refresh status",
                                tint = EmeraldGreen,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("I'VE PAID • CHECK APPROVAL STATUS", color = EmeraldGreen, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(
                            color = EmeraldGreen,
                            modifier = Modifier.size(10.dp),
                            strokeWidth = 1.5.dp
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = lastCheckedLabel?.let { "$it • Syncing every 15s & on resume" }
                                ?: "Auto-syncing with ZLX Pay every 15s & on app resume",
                            color = DarkGreyText,
                            fontSize = 10.sp
                        )
                    }
                }
            }

            TextButton(
                onClick = { showManualFallback = !showManualFallback },
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .heightIn(min = 48.dp)
            ) {
                Text(
                    text = if (showManualFallback) "Hide Manual Fallback Details" else "Browser unavailable? View Manual Fallback Details",
                    color = SilverGray,
                    fontSize = 11.sp
                )
            }

            if (showManualFallback) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = DeepObsidian),
                    border = BorderStroke(1.dp, BorderColor),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "DESTINATION BANK COORDINATES",
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.5.sp
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text("BANK NAME", color = DarkGreyText, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                Text(payment.assignedBankName, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            }
                            TextButton(onClick = { clipboardManager.setText(AnnotatedString(payment.assignedBankName)) }) {
                                Text("COPY", color = SilverGray, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                        }

                        HorizontalDivider(color = BorderColor.copy(alpha = 0.3f))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text("ACCOUNT NUMBER", color = DarkGreyText, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                Text(
                                    text = payment.assignedAccountNumber,
                                    color = EmeraldGreen,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                            TextButton(onClick = { clipboardManager.setText(AnnotatedString(payment.assignedAccountNumber)) }) {
                                Text("COPY NUM", color = EmeraldGreen, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                        }

                        HorizontalDivider(color = BorderColor.copy(alpha = 0.3f))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("BENEFICIARY ACCOUNT NAME", color = DarkGreyText, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                Text(
                                    text = payment.assignedAccountName,
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            TextButton(onClick = { clipboardManager.setText(AnnotatedString(payment.assignedAccountName)) }) {
                                Text("COPY", color = SilverGray, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                        }

                        HorizontalDivider(color = BorderColor.copy(alpha = 0.3f))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text("UNIQUE CODE & EXACT NAIRA", color = DarkGreyText, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                Text(
                                    text = "${payment.uniqueCode} • ₦${String.format("%,.2f", payment.nairaAmount)}",
                                    color = GoldAccent,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                            TextButton(
                                onClick = {
                                    clipboardManager.setText(AnnotatedString(String.format(java.util.Locale.US, "%.2f", payment.nairaAmount)))
                                }
                            ) {
                                Text("COPY ₦", color = SilverGray, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                Button(
                    onClick = { currentStatus = ExternalPaymentStatus.CUSTOMER_SUBMITTED_PROOF },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("open_fallback_proof_form_button"),
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldGreen),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(imageVector = Icons.Default.Check, contentDescription = null, tint = DeepObsidian)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "SUBMIT TRANSFER PROOF MANUALLY",
                        color = DeepObsidian,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }
        }

        // STATE 2: CUSTOMER_SUBMITTED_PROOF (Fallback In-App Proof Submission Form or Submitted Waiting State)
        if (currentStatus == ExternalPaymentStatus.CUSTOMER_SUBMITTED_PROOF && paymentResponse != null) {
            val payment = paymentResponse!!
            val proofAlreadySubmitted = viewModel.externalGatewayClient.hasSubmittedProofFor(payment.paymentId) ||
                statusResponse?.proofSubmitted == true

            if (proofAlreadySubmitted) {
                PendingReviewGatewayCard(
                    payment = payment,
                    statusLabel = "PROOF SUBMITTED • AWAITING ADMIN",
                    statusDescription = "Your transfer proof was received by ZLX Pay. Once the website admin approves it, Zelox will credit your wallet automatically.",
                    isChecking = isManualCheckingStatus,
                    onCheckNow = { checkGatewayStatusOnce(markPendingIfStillOpen = false) },
                    onBack = onBackToSelection
                )
            } else {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
                    border = BorderStroke(1.dp, BorderColor),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "SUBMIT SENDER TRANSFER VERIFICATION",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.5.sp
                        )
                        Text(
                            text = "Attach your transfer receipt (JPG, PNG, or WebP, max 3 MB) and sender bank details.",
                            color = SilverGray,
                            fontSize = 11.sp,
                            lineHeight = 15.sp
                        )

                        OutlinedTextField(
                            value = senderFullName,
                            onValueChange = { senderFullName = it },
                            label = { Text("Sender Full Name (as on bank account)", fontSize = 11.sp) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("proof_sender_name_input"),
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = EmeraldGreen,
                                unfocusedBorderColor = BorderColor,
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White
                            )
                        )

                        OutlinedTextField(
                            value = senderAccountNumber,
                            onValueChange = { senderAccountNumber = it.filter { c -> c.isDigit() } },
                            label = { Text("Sender Account Number", fontSize = 11.sp) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("proof_sender_account_input"),
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = EmeraldGreen,
                                unfocusedBorderColor = BorderColor,
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White
                            )
                        )

                        OutlinedTextField(
                            value = senderBankName,
                            onValueChange = { senderBankName = it },
                            label = { Text("Sender Bank Name (e.g. OPay, GTBank, Kuda)", fontSize = 11.sp) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("proof_sender_bank_input"),
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = EmeraldGreen,
                                unfocusedBorderColor = BorderColor,
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White
                            )
                        )

                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clickable {
                                    photoPickerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                }
                                .testTag("attach_proof_receipt_card"),
                            colors = CardDefaults.cardColors(containerColor = DeepObsidian),
                            border = BorderStroke(1.dp, if (proofImageDataUrl != null) EmeraldGreen else BorderColor),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                    Icon(
                                        imageVector = if (proofImageDataUrl != null) Icons.Default.CheckCircle else Icons.Default.AttachFile,
                                        contentDescription = "Attach receipt",
                                        tint = if (proofImageDataUrl != null) EmeraldGreen else GoldAccent,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column {
                                        Text(
                                            text = if (proofImageDataUrl != null) "Receipt Attached (Data URL Ready)" else "Attach Transfer Receipt (JPG/PNG/WebP, max 3 MB)",
                                            color = Color.White,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = proofImageName ?: "Tap to choose receipt from Photo Picker",
                                            color = SilverGray,
                                            fontSize = 10.sp
                                        )
                                    }
                                }

                                if (proofImageDataUrl != null) {
                                    TextButton(onClick = {
                                        proofImageDataUrl = null
                                        proofImageName = null
                                    }) {
                                        Text("Remove", color = LossRed, fontSize = 10.sp)
                                    }
                                }
                            }
                        }

                        Button(
                            onClick = { submitTransferProof() },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("submit_proof_button"),
                            enabled = !isLoading &&
                                !isSubmittingProof &&
                                !proofAlreadySubmitted &&
                                senderFullName.isNotBlank() &&
                                senderAccountNumber.isNotBlank() &&
                                senderBankName.isNotBlank() &&
                                proofImageDataUrl != null,
                            colors = ButtonDefaults.buttonColors(containerColor = EmeraldGreen),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            if (isSubmittingProof || isLoading) {
                                CircularProgressIndicator(color = DeepObsidian, modifier = Modifier.size(20.dp))
                            } else {
                                Icon(imageVector = Icons.AutoMirrored.Filled.Send, contentDescription = null, tint = DeepObsidian)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "SUBMIT DETAILS FOR VERIFICATION",
                                    color = DeepObsidian,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                        }

                        TextButton(
                            onClick = { currentStatus = ExternalPaymentStatus.PAYMENT_DETAILS_SHOWN },
                            modifier = Modifier
                                .align(Alignment.CenterHorizontally)
                                .heightIn(min = 48.dp)
                        ) {
                            Text("Back to ZLX Pay Options", color = SilverGray, fontSize = 11.sp)
                        }
                    }
                }
            }
        }

        // STATE 3: PENDING_REVIEW
        if (currentStatus == ExternalPaymentStatus.PENDING_REVIEW && paymentResponse != null) {
            PendingReviewGatewayCard(
                payment = paymentResponse!!,
                statusLabel = "PENDING REVIEW",
                statusDescription = statusResponse?.statusMessage
                    ?: "Your transfer proof is queued for ZLX Pay admin review. Zelox checks every 15s and whenever you return to the app.",
                isChecking = isManualCheckingStatus,
                onCheckNow = { checkGatewayStatusOnce(markPendingIfStillOpen = false) },
                onBack = onBackToSelection
            )
        }

        // STATE 4: APPROVED (Driven exclusively by backend/admin status)
        if (currentStatus == ExternalPaymentStatus.APPROVED) {
            val payment = paymentResponse
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
                border = BorderStroke(1.dp, EmeraldGreen),
                shape = RoundedCornerShape(12.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .clip(CircleShape)
                            .background(EmeraldGreen.copy(alpha = 0.15f))
                            .border(2.dp, EmeraldGreen, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = "Deposit approved",
                            tint = EmeraldGreen,
                            modifier = Modifier.size(48.dp)
                        )
                    }

                    Text(
                        text = "DEPOSIT APPROVED & CREDITED!",
                        color = EmeraldGreen,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.ExtraBold
                    )

                    Text(
                        text = "$${String.format("%,.2f", statusResponse?.dollarAmount ?: payment?.dollarAmount ?: dollarAmount)} has been verified by ZLX Pay admin and credited to your active cash balance.",
                        color = Color.White,
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center
                    )

                    paymentResponse?.let { approvedPayment ->
                        OutlinedButton(
                            onClick = {
                                viewModel.openGatewayDepositReceipt(approvedPayment, statusResponse)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("approved_view_receipt_button"),
                            border = BorderStroke(1.dp, GoldAccent),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ReceiptLong,
                                contentDescription = "View approved receipt",
                                tint = GoldAccent,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "VIEW APPROVED RECEIPT",
                                color = GoldAccent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }

                    Button(
                        onClick = { onBackToSelection() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("approved_return_dashboard_button"),
                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldGreen)
                    ) {
                        Text("VIEW BALANCE IN DASHBOARD", color = DeepObsidian, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // STATE 5: INVALID OR EXPIRED
        if (currentStatus == ExternalPaymentStatus.INVALID || currentStatus == ExternalPaymentStatus.EXPIRED) {
            val isExpired = currentStatus == ExternalPaymentStatus.EXPIRED
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
                border = BorderStroke(1.dp, LossRed),
                shape = RoundedCornerShape(12.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .clip(CircleShape)
                            .background(LossRed.copy(alpha = 0.15f))
                            .border(2.dp, LossRed, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isExpired) Icons.Default.TimerOff else Icons.Default.Cancel,
                            contentDescription = if (isExpired) "Session expired" else "Transfer invalid",
                            tint = LossRed,
                            modifier = Modifier.size(44.dp)
                        )
                    }

                    Text(
                        text = if (isExpired) "PAYMENT SESSION EXPIRED" else "TRANSFER REJECTED / INVALID",
                        color = LossRed,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )

                    Text(
                        text = statusResponse?.statusMessage
                            ?: if (isExpired) "The 30-minute ZLX Pay window has ended. Start a new payment session to receive updated bank coordinates."
                            else "The ZLX Pay admin marked this transfer invalid/rejected. Please verify your receipt and start a new deposit request.",
                        color = Color.White,
                        fontSize = 11.sp,
                        textAlign = TextAlign.Center,
                        lineHeight = 15.sp
                    )

                    Button(
                        onClick = {
                            currentStatus = ExternalPaymentStatus.CREATED
                            initiatePaymentSession(newAttempt = true)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("start_new_payment_session_button"),
                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldGreen)
                    ) {
                        Text("START NEW PAYMENT SESSION", color = DeepObsidian, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun PendingReviewGatewayCard(
    payment: PaymentResponse,
    statusLabel: String,
    statusDescription: String,
    isChecking: Boolean,
    onCheckNow: () -> Unit,
    onBack: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
        border = BorderStroke(1.dp, GoldAccent.copy(alpha = 0.5f)),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .background(GoldAccent.copy(alpha = 0.15f))
                    .border(2.dp, GoldAccent, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    color = GoldAccent,
                    strokeWidth = 3.dp,
                    modifier = Modifier.size(54.dp)
                )
                Icon(
                    imageVector = Icons.Default.HourglassTop,
                    contentDescription = "Awaiting admin approval",
                    tint = GoldAccent,
                    modifier = Modifier.size(26.dp)
                )
            }

            Text(
                text = "AWAITING ZLX PAY ADMIN REVIEW",
                color = GoldAccent,
                fontSize = 14.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 1.sp
            )

            Text(
                text = statusDescription,
                color = Color.White,
                fontSize = 11.sp,
                textAlign = TextAlign.Center,
                lineHeight = 16.sp
            )

            Card(
                colors = CardDefaults.cardColors(containerColor = DeepObsidian),
                border = BorderStroke(1.dp, BorderColor),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Unique Code:", color = SilverGray, fontSize = 10.sp)
                        Text(payment.uniqueCode, color = GoldAccent, fontSize = 11.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Amount Submitted:", color = SilverGray, fontSize = 10.sp)
                        Text("₦${String.format("%,.2f", payment.nairaAmount)} ($${String.format("%,.2f", payment.dollarAmount)})", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Status:", color = SilverGray, fontSize = 10.sp)
                        Text(statusLabel, color = GoldAccent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            OutlinedButton(
                onClick = onCheckNow,
                enabled = !isChecking,
                border = BorderStroke(1.dp, EmeraldGreen.copy(alpha = 0.6f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("pending_refresh_status_button")
            ) {
                Text(
                    text = if (isChecking) "REFRESHING STATUS..." else "REFRESH APPROVAL STATUS",
                    color = EmeraldGreen,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            Button(
                onClick = onBack,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("pending_return_wallet_button"),
                colors = ButtonDefaults.buttonColors(containerColor = DarkSlateCard),
                border = BorderStroke(1.dp, BorderColor)
            ) {
                Text("RETURN TO WALLET", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}
