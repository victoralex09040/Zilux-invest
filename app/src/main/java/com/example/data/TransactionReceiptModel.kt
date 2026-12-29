package com.example.data

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

enum class ReceiptCategory(
    val headerTitle: String,
    val subtitle: String
) {
    DEPOSIT(
        headerTitle = "DEPOSIT RECEIPT",
        subtitle = "FUNDS CREDIT / INFLOW"
    ),
    WITHDRAWAL(
        headerTitle = "WITHDRAWAL RECEIPT",
        subtitle = "PAYOUT / OUTFLOW"
    ),
    GENERAL(
        headerTitle = "TRANSACTION RECEIPT",
        subtitle = "LEDGER CONFIRMATION"
    )
}

enum class ReceiptStampStatus(
    val stampLabel: String,
    val badgeTitle: String
) {
    APPROVED(
        stampLabel = "APPROVED",
        badgeTitle = "Confirmed & Credited"
    ),
    SUCCESSFUL(
        stampLabel = "SUCCESSFUL",
        badgeTitle = "Payout Dispatched"
    ),
    PENDING(
        stampLabel = "PENDING",
        badgeTitle = "Awaiting Audit"
    ),
    PROCESSING(
        stampLabel = "PROCESSING",
        badgeTitle = "Settlement In Progress"
    ),
    REJECTED(
        stampLabel = "REJECTED",
        badgeTitle = "Declined"
    ),
    FAILED(
        stampLabel = "FAILED",
        badgeTitle = "Failed"
    ),
    EXPIRED(
        stampLabel = "EXPIRED",
        badgeTitle = "Expired — Not Completed"
    ),
    CANCELLED(
        stampLabel = "CANCELLED",
        badgeTitle = "Cancelled"
    );

    val isPositiveOutcome: Boolean
        get() = this == APPROVED || this == SUCCESSFUL
}

enum class ReceiptCustomStampDrawable {
    DEPOSIT_CREDITED,
    DEPOSIT_PENDING,
    DEPOSIT_DECLINED,
    WITHDRAWAL_SUCCESSFUL,
    WITHDRAWAL_PENDING,
    WITHDRAWAL_DECLINED
}


data class ReceiptDetailLine(
    val label: String,
    val value: String
)

data class TransactionReceiptModel(
    val category: ReceiptCategory,
    val title: String,
    val stampStatus: ReceiptStampStatus,
    val amountPrefix: String,
    val primaryUsdAmount: Double,
    val netUsdAmount: Double? = null,
    val taxPercentage: Double? = null,
    val localCurrencyAmount: Double? = null,
    val localCurrencyCode: String? = null,
    val exchangeRate: Double? = null,
    val referenceId: String,
    val externalTransactionId: String? = null,
    val accountHandle: String,
    val channelLabel: String? = null,
    val partyLabel: String? = null,
    val partyAccount: String? = null,
    val partyBankOrNetwork: String? = null,
    val destinationSummary: String? = null,
    val gatewayStage: String? = null,
    val timestampMs: Long = System.currentTimeMillis(),
    val notes: String? = null,
    val isAuto: Boolean = false,
    val isPositiveCredit: Boolean = category == ReceiptCategory.DEPOSIT,
    val sourceTransaction: InvestmentTransaction? = null
) {
    val animationKey: String
        get() = "${category.name}_${referenceId}_${stampStatus.name}_${timestampMs}"

    fun resolveCustomStamp(): ReceiptCustomStampDrawable? = when (category) {
        ReceiptCategory.WITHDRAWAL -> when (stampStatus) {
            ReceiptStampStatus.SUCCESSFUL,
            ReceiptStampStatus.APPROVED -> ReceiptCustomStampDrawable.WITHDRAWAL_SUCCESSFUL
            ReceiptStampStatus.PENDING,
            ReceiptStampStatus.PROCESSING -> ReceiptCustomStampDrawable.WITHDRAWAL_PENDING
            ReceiptStampStatus.REJECTED,
            ReceiptStampStatus.FAILED,
            ReceiptStampStatus.EXPIRED,
            ReceiptStampStatus.CANCELLED -> ReceiptCustomStampDrawable.WITHDRAWAL_DECLINED
        }
        ReceiptCategory.DEPOSIT -> when (stampStatus) {
            ReceiptStampStatus.APPROVED,
            ReceiptStampStatus.SUCCESSFUL -> ReceiptCustomStampDrawable.DEPOSIT_CREDITED
            ReceiptStampStatus.PENDING,
            ReceiptStampStatus.PROCESSING -> ReceiptCustomStampDrawable.DEPOSIT_PENDING
            ReceiptStampStatus.REJECTED,
            ReceiptStampStatus.FAILED,
            ReceiptStampStatus.EXPIRED,
            ReceiptStampStatus.CANCELLED -> ReceiptCustomStampDrawable.DEPOSIT_DECLINED
        }
        ReceiptCategory.GENERAL -> when {
            isPositiveCredit && stampStatus.isPositiveOutcome -> ReceiptCustomStampDrawable.DEPOSIT_CREDITED
            else -> null
        }
    }

    fun formattedUsdAmount(): String {
        val absAmt = abs(primaryUsdAmount)
        return "$amountPrefix$${String.format(Locale.US, "%,.2f", absAmt)}"
    }

    fun formattedLocalEquivalent(): String? {
        val local = localCurrencyAmount?.takeIf { it > 0.0 } ?: return null
        val code = localCurrencyCode?.trim()?.uppercase(Locale.US).orEmpty()
        return when (code) {
            "USDT", "CRYPTO" -> "$${String.format(Locale.US, "%,.2f", local)} USDT"
            else -> "₦${String.format(Locale.US, "%,.2f", local)} NGN"
        }
    }

    fun formattedDate(): String =
        SimpleDateFormat("EEE, MMM dd, yyyy", Locale.getDefault()).format(Date(timestampMs))

    fun formattedTime(): String =
        SimpleDateFormat("hh:mm:ss a", Locale.getDefault()).format(Date(timestampMs))

    fun buildLedgerLines(): List<ReceiptDetailLine> {
        val lines = mutableListOf<ReceiptDetailLine>()
        lines += ReceiptDetailLine("Account", if (accountHandle.startsWith("@")) accountHandle else "@$accountHandle")
        lines += ReceiptDetailLine("Transaction Type", title)
        lines += ReceiptDetailLine("Date", formattedDate())
        lines += ReceiptDetailLine("Time", formattedTime())

        channelLabel?.takeIf { it.isNotBlank() }?.let {
            lines += ReceiptDetailLine("Channel / Method", it)
        }
        if (isAuto) {
            lines += ReceiptDetailLine("Execution Mode", "Auto-Withdrawal Pilot")
        }
        if (category == ReceiptCategory.WITHDRAWAL && taxPercentage != null && taxPercentage > 0.0) {
            lines += ReceiptDetailLine(
                "Gateway Tax",
                "${String.format(Locale.US, "%.2f", taxPercentage)}%"
            )
        }
        if (category == ReceiptCategory.WITHDRAWAL && netUsdAmount != null && netUsdAmount > 0.0) {
            lines += ReceiptDetailLine(
                "Net Payout (USD)",
                "$${String.format(Locale.US, "%,.2f", netUsdAmount)}"
            )
        }
        formattedLocalEquivalent()?.let { localFormatted ->
            val label = if (category == ReceiptCategory.WITHDRAWAL) "Payout Equivalent" else "Local Equivalent"
            lines += ReceiptDetailLine(label, localFormatted)
        }
        exchangeRate?.takeIf { it > 0.0 }?.let { rate ->
            lines += ReceiptDetailLine("Exchange Rate", String.format(Locale.US, "%,.2f", rate))
        }
        partyLabel?.takeIf { it.isNotBlank() }?.let {
            val label = if (category == ReceiptCategory.WITHDRAWAL) "Recipient Name" else "Sender / Label"
            lines += ReceiptDetailLine(label, it)
        }
        partyBankOrNetwork?.takeIf { it.isNotBlank() }?.let {
            val label = if (category == ReceiptCategory.WITHDRAWAL) "Destination Bank / Net" else "Bank / Network"
            lines += ReceiptDetailLine(label, it)
        }
        partyAccount?.takeIf { it.isNotBlank() }?.let {
            val label = if (category == ReceiptCategory.WITHDRAWAL) "Destination Account" else "Sender Account"
            lines += ReceiptDetailLine(label, it)
        }
        destinationSummary?.takeIf { it.isNotBlank() }?.let {
            val label = if (category == ReceiptCategory.WITHDRAWAL && !externalTransactionId.isNullOrBlank()) {
                "Payout Reference"
            } else {
                "Settlement Account"
            }
            lines += ReceiptDetailLine(label, it)
        }
        externalTransactionId?.takeIf { it.isNotBlank() }?.let {
            lines += ReceiptDetailLine("Gateway / External ID", it)
        }
        gatewayStage?.takeIf { it.isNotBlank() }?.let {
            lines += ReceiptDetailLine("Gateway Stage", it)
        }
        return lines
    }
}

object TransactionReceiptMapper {

    private val TAX_REGEX = Regex("Tax:\\s*([0-9]+(?:\\.[0-9]+)?)%", RegexOption.IGNORE_CASE)
    private val NET_REGEX = Regex("Net:\\s*\\$([0-9,]+(?:\\.[0-9]+)?)", RegexOption.IGNORE_CASE)

    fun fromInvestmentTransaction(
        tx: InvestmentTransaction,
        user: User? = null
    ): TransactionReceiptModel {
        val normalizedType = tx.type.trim().uppercase(Locale.US)
        val category = when (normalizedType) {
            "DEPOSIT" -> ReceiptCategory.DEPOSIT
            "WITHDRAWAL" -> ReceiptCategory.WITHDRAWAL
            else -> ReceiptCategory.GENERAL
        }

        val normalizedStatus = tx.status.trim().uppercase(Locale.US)
        val normalizedPlanId = tx.planId.trim().uppercase(Locale.US)

        val stampStatus = when (category) {
            ReceiptCategory.WITHDRAWAL -> when {
                normalizedPlanId == "GATEWAY_PROCESSING" -> ReceiptStampStatus.PROCESSING
                normalizedPlanId == "GATEWAY_FAILED" -> ReceiptStampStatus.FAILED
                normalizedStatus == "APPROVED" -> ReceiptStampStatus.SUCCESSFUL
                normalizedStatus == "REJECTED" -> ReceiptStampStatus.REJECTED
                normalizedStatus == "EXPIRED" -> ReceiptStampStatus.EXPIRED
                normalizedStatus == "CANCELLED" -> ReceiptStampStatus.CANCELLED
                else -> ReceiptStampStatus.PENDING
            }
            ReceiptCategory.DEPOSIT -> when (normalizedStatus) {
                "APPROVED" -> ReceiptStampStatus.APPROVED
                "REJECTED" -> ReceiptStampStatus.REJECTED
                "EXPIRED" -> ReceiptStampStatus.EXPIRED
                "CANCELLED" -> ReceiptStampStatus.CANCELLED
                else -> ReceiptStampStatus.PENDING
            }
            ReceiptCategory.GENERAL -> when (normalizedStatus) {
                "APPROVED" -> ReceiptStampStatus.APPROVED
                "REJECTED" -> ReceiptStampStatus.REJECTED
                "EXPIRED" -> ReceiptStampStatus.EXPIRED
                "CANCELLED" -> ReceiptStampStatus.CANCELLED
                else -> ReceiptStampStatus.PENDING
            }
        }

        val isPositive = when (category) {
            ReceiptCategory.DEPOSIT -> true
            ReceiptCategory.WITHDRAWAL -> false
            ReceiptCategory.GENERAL -> normalizedType in setOf(
                "TASK_REWARD", "SPIN_WIN", "REFERRAL_BONUS", "REFERRAL_REWARD",
                "COMMISSION", "ROI_CLAIM", "DAILY_ROI", "ROI",
                "INVESTMENT_RETURN", "YIELD_PAYOUT", "GIFT_CODE_REDEEM",
                "GIFT_CODE", "REGISTRATION_BONUS", "ARRIVAL_BONUS", "REWARD"
            )
        }

        val isCrypto = tx.depositMethod.equals("CRYPTO", ignoreCase = true)
        val localCode = if (tx.localCurrencyAmount != null && tx.localCurrencyAmount > 0.0) {
            if (isCrypto) "USDT" else "NGN"
        } else null

        val parsedTax = if (category == ReceiptCategory.WITHDRAWAL) {
            TAX_REGEX.find(tx.planName)?.groupValues?.getOrNull(1)?.toDoubleOrNull()
        } else null
        val parsedNet = if (category == ReceiptCategory.WITHDRAWAL) {
            NET_REGEX.find(tx.planName)?.groupValues?.getOrNull(1)?.replace(",", "")?.toDoubleOrNull()
        } else null

        val cleanTitle = when (normalizedType) {
            "DEPOSIT" -> when {
                tx.depositMethod.equals("SYNCRON", ignoreCase = true) -> "Syncron Checkout Deposit"
                isCrypto -> "Crypto Deposit (USDT)"
                else -> "Bank Transfer Deposit"
            }
            "WITHDRAWAL" -> if (isCrypto) "Crypto Withdrawal (USDT)" else "Bank Payout Withdrawal"
            "BUY" -> "Investment Plan Purchase"
            "ROI_CLAIM", "DAILY_ROI", "ROI" -> "Daily ROI Yield Claim"
            "REFERRAL_BONUS", "REFERRAL_REWARD", "COMMISSION" -> "Referral Commission"
            "GIFT_CODE_REDEEM", "GIFT_CODE" -> "Gift Code Redemption"
            "TASK_REWARD" -> "Task Reward"
            "SPIN_WIN" -> "Spin Wheel Reward"
            else -> normalizedType.replace('_', ' ')
                .lowercase(Locale.US)
                .replaceFirstChar { it.titlecase(Locale.US) }
        }

        val recipientName = if (category == ReceiptCategory.WITHDRAWAL) {
            user?.fullName?.takeIf { it.isNotBlank() }
        } else {
            tx.senderName
        }

        val accountNumberOrWallet = if (category == ReceiptCategory.WITHDRAWAL) {
            if (isCrypto) user?.boundCryptoAddress else user?.boundBankAccount
        } else {
            tx.senderAccountNumber
        }

        val bankOrNetwork = if (category == ReceiptCategory.WITHDRAWAL) {
            if (isCrypto) "USDT (TRC20)" else user?.boundBankName
        } else {
            tx.senderBankName
        }

        val stage = when {
            normalizedStatus == "EXPIRED" -> Phase1LedgerRules.formatTransactionStatusLabel(normalizedStatus)
            normalizedStatus == "CANCELLED" -> "Cancelled by User"
            normalizedPlanId.startsWith("GATEWAY_") -> normalizedPlanId.removePrefix("GATEWAY_").replace('_', ' ')
            normalizedPlanId == Phase1LedgerRules.SYNCRON_PENDING_PLAN_ID -> "Awaiting Checkout Completion (24h window)"
            normalizedPlanId == Phase1LedgerRules.SYNCRON_EXPIRED_PLAN_ID -> "Expired — Not Completed"
            normalizedPlanId == Phase1LedgerRules.SYNCRON_CREDITED_PLAN_ID -> "Credited via Syncron Checkout"
            else -> null
        }

        return TransactionReceiptModel(
            category = category,
            title = cleanTitle,
            stampStatus = stampStatus,
            amountPrefix = if (isPositive) "+" else "-",
            primaryUsdAmount = abs(tx.totalAmount),
            netUsdAmount = parsedNet,
            taxPercentage = parsedTax,
            localCurrencyAmount = tx.localCurrencyAmount,
            localCurrencyCode = localCode,
            exchangeRate = tx.conversionRate,
            referenceId = tx.resolvedReferenceId(),
            externalTransactionId = tx.paymentTransactionId,
            accountHandle = tx.username,
            channelLabel = tx.depositMethod,
            partyLabel = recipientName,
            partyAccount = accountNumberOrWallet,
            partyBankOrNetwork = bankOrNetwork,
            destinationSummary = tx.adminAccountNumber,
            gatewayStage = stage,
            timestampMs = tx.timestamp,
            notes = tx.planName.takeIf { it.isNotBlank() },
            isAuto = tx.isAuto,
            isPositiveCredit = isPositive,
            sourceTransaction = tx
        )
    }

    fun fromGatewayDeposit(
        payment: PaymentResponse,
        statusResponse: PaymentStatusResponse?,
        username: String,
        referenceId: String? = null
    ): TransactionReceiptModel {
        val status = statusResponse?.status ?: payment.status
        val stampStatus = when (status) {
            ExternalPaymentStatus.APPROVED -> ReceiptStampStatus.APPROVED
            ExternalPaymentStatus.INVALID -> ReceiptStampStatus.REJECTED
            ExternalPaymentStatus.EXPIRED -> ReceiptStampStatus.FAILED
            else -> ReceiptStampStatus.PENDING
        }

        val usdAmt = statusResponse?.dollarAmount?.takeIf { it > 0.0 } ?: payment.dollarAmount
        val ngnAmt = statusResponse?.nairaAmount?.takeIf { it > 0.0 } ?: payment.nairaAmount
        val resolvedRef = referenceId?.takeIf { TransactionReferenceUtils.isValidEightDigitReferenceId(it) }
            ?: TransactionReferenceUtils.deterministicEightDigitReferenceId(
                InvestmentTransaction(
                    username = username,
                    type = "DEPOSIT",
                    totalAmount = usdAmt,
                    paymentTransactionId = payment.paymentId,
                    timestamp = statusResponse?.reviewedAtTimestamp ?: System.currentTimeMillis()
                )
            )

        return TransactionReceiptModel(
            category = ReceiptCategory.DEPOSIT,
            title = "ZLX Pay Bank Deposit",
            stampStatus = stampStatus,
            amountPrefix = "+",
            primaryUsdAmount = usdAmt,
            localCurrencyAmount = ngnAmt,
            localCurrencyCode = "NGN",
            exchangeRate = payment.exchangeRate,
            referenceId = resolvedRef,
            externalTransactionId = payment.paymentId,
            accountHandle = username,
            channelLabel = "ZLX Pay (BANK)",
            partyLabel = payment.assignedAccountName,
            partyBankOrNetwork = payment.assignedBankName,
            destinationSummary = payment.assignedAccountNumber,
            gatewayStage = status.name.replace('_', ' '),
            timestampMs = statusResponse?.reviewedAtTimestamp ?: System.currentTimeMillis(),
            notes = statusResponse?.statusMessage?.takeIf { it.isNotBlank() }
                ?: "Payment code ${payment.uniqueCode} settled via ZLX Pay Gateway."
        )
    }

    fun fromGatewayWithdrawal(
        response: WithdrawalResponse,
        statusResponse: WithdrawalStatusResponse?,
        username: String,
        user: User? = null,
        referenceId: String? = null
    ): TransactionReceiptModel {
        val status = statusResponse?.status ?: response.status
        val stampStatus = when (status) {
            ExternalWithdrawalStatus.APPROVED -> ReceiptStampStatus.SUCCESSFUL
            ExternalWithdrawalStatus.PROCESSING -> ReceiptStampStatus.PROCESSING
            ExternalWithdrawalStatus.REJECTED -> ReceiptStampStatus.REJECTED
            ExternalWithdrawalStatus.FAILED -> ReceiptStampStatus.FAILED
            ExternalWithdrawalStatus.PENDING_REVIEW -> ReceiptStampStatus.PENDING
        }

        val channel = statusResponse?.channel?.takeIf { it.isNotBlank() } ?: response.channel
        val isCrypto = channel.equals("CRYPTO", ignoreCase = true)
        val grossUsd = statusResponse?.grossDollarAmount?.takeIf { it > 0.0 } ?: response.grossDollarAmount
        val taxPct = statusResponse?.taxPercentage?.takeIf { it > 0.0 } ?: response.taxPercentage
        val netUsd = statusResponse?.netDollarAmount?.takeIf { it > 0.0 } ?: response.netDollarAmount
        val localAmt = statusResponse?.localCurrencyAmount?.takeIf { it > 0.0 } ?: response.localCurrencyAmount
        val localCode = statusResponse?.localCurrencyCode?.takeIf { it.isNotBlank() }
            ?: response.localCurrencyCode.ifBlank { if (isCrypto) "USDT" else "NGN" }
        val rate = statusResponse?.exchangeRate?.takeIf { it > 0.0 } ?: response.exchangeRate

        val resolvedRef = referenceId?.takeIf { TransactionReferenceUtils.isValidEightDigitReferenceId(it) }
            ?: TransactionReferenceUtils.deterministicEightDigitReferenceId(
                InvestmentTransaction(
                    username = username,
                    type = "WITHDRAWAL",
                    totalAmount = grossUsd,
                    paymentTransactionId = response.withdrawalId
                )
            )

        val payoutBank = response.bankName?.takeIf { it.isNotBlank() }
            ?: if (isCrypto) (response.cryptoNetwork ?: "USDT (TRC20)") else user?.boundBankName
        val payoutAcct = response.accountNumber?.takeIf { it.isNotBlank() }
            ?: if (isCrypto) (response.walletAddress ?: user?.boundCryptoAddress) else user?.boundBankAccount
        val payoutHolder = response.accountName?.takeIf { it.isNotBlank() }
            ?: user?.fullName?.takeIf { it.isNotBlank() }

        val note = when {
            !statusResponse?.rejectionReason.isNullOrBlank() -> "Reason: ${statusResponse?.rejectionReason}"
            status == ExternalWithdrawalStatus.APPROVED -> "Payout confirmed by ZLX Pay settlement engine."
            status == ExternalWithdrawalStatus.PROCESSING -> "Settlement transfer is currently in progress."
            else -> "Withdrawal queued for ZLX Pay verification and dispatch."
        }

        return TransactionReceiptModel(
            category = ReceiptCategory.WITHDRAWAL,
            title = if (isCrypto) "Crypto Payout Withdrawal" else "Bank Payout Withdrawal",
            stampStatus = stampStatus,
            amountPrefix = "-",
            primaryUsdAmount = grossUsd,
            netUsdAmount = netUsd.takeIf { it > 0.0 },
            taxPercentage = taxPct.takeIf { it > 0.0 },
            localCurrencyAmount = localAmt.takeIf { it > 0.0 },
            localCurrencyCode = localCode,
            exchangeRate = rate.takeIf { it > 0.0 },
            referenceId = resolvedRef,
            externalTransactionId = response.withdrawalId,
            accountHandle = username,
            channelLabel = channel,
            partyLabel = payoutHolder,
            partyAccount = payoutAcct,
            partyBankOrNetwork = payoutBank,
            destinationSummary = statusResponse?.payoutReference?.takeIf { it.isNotBlank() },
            gatewayStage = status.displayLabel,
            timestampMs = System.currentTimeMillis(),
            notes = note,
            isAuto = response.isAuto,
            isPositiveCredit = false
        )
    }

    fun formatPlainTextSummary(receipt: TransactionReceiptModel): String {
        val sb = StringBuilder()
        sb.appendLine("====================================")
        sb.appendLine("ZELOX QUANTUM FINANCE")
        sb.appendLine("${receipt.category.headerTitle} [${receipt.stampStatus.stampLabel}]")
        sb.appendLine("====================================")
        sb.appendLine("Amount: ${receipt.formattedUsdAmount()} USD")
        receipt.formattedLocalEquivalent()?.let {
            sb.appendLine("Equivalent: $it")
        }
        sb.appendLine("Reference ID: ${receipt.referenceId}")
        sb.appendLine("------------------------------------")
        for (line in receipt.buildLedgerLines()) {
            sb.appendLine("${line.label}: ${line.value}")
        }
        receipt.notes?.takeIf { it.isNotBlank() }?.let {
            sb.appendLine("------------------------------------")
            sb.appendLine("Notes: $it")
        }
        sb.appendLine("====================================")
        return sb.toString()
    }
}
