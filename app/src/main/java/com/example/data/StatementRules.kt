package com.example.data

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

enum class StatementPeriod(val label: String, val shortLabel: String, val days: Int?) {
    LAST_7_DAYS("Last 7 Days", "7 Days", 7),
    LAST_30_DAYS("Last 30 Days", "30 Days", 30),
    LAST_90_DAYS("Last 90 Days", "90 Days", 90),
    ALL_TIME("All Time", "All Time", null)
}

enum class StatementFormat(val label: String, val subtitle: String, val extension: String, val mimeType: String) {
    PDF("PDF Document", "Formatted report with Zelox seal", "pdf", "application/pdf"),
    XLS("Excel (.XLS)", "Spreadsheet for Excel & Sheets", "xls", "application/vnd.ms-excel")
}

data class StatementRow(
    val referenceId: String,
    val timestampMs: Long,
    val dateLabel: String,
    val timeLabel: String,
    val typeLabel: String,
    val methodOrDetail: String,
    val amountUsd: Double,
    val isCredit: Boolean,
    val rawStatus: String,
    val politeStatus: String
)

data class AccountStatementData(
    val fullName: String,
    val username: String,
    val email: String,
    val accountStatus: String,
    val period: StatementPeriod,
    val periodRangeLabel: String,
    val generatedAtMs: Long,
    val stampDate: String,
    val stampTime: String,
    val stampCode: String,
    val authorizedSignature: String,
    val currentBalanceUsd: Double,
    val totalDepositsUsd: Double,
    val totalWithdrawalsUsd: Double,
    val totalReturnsUsd: Double,
    val totalRewardsUsd: Double,
    val rows: List<StatementRow>
)

/**
 * Pure Kotlin helpers for Account Statement building, Excel (.xls SpreadsheetML) export,
 * and Official Zelox Verification Stamp metadata. Zero Android dependencies so all rules
 * are directly JVM unit-testable.
 */
object StatementRules {
    const val OFFICIAL_SIGNER_NAME = "Zelox Treasury Operations"
    const val OFFICIAL_STAMP_TITLE = "OFFICIAL ZELOX STATEMENT"

    fun computeStatementStartMs(period: StatementPeriod, nowMs: Long): Long? {
        val days = period.days ?: return null
        return nowMs - (days.toLong() * 24L * 60L * 60L * 1000L)
    }

    fun formatReferenceId(tx: InvestmentTransaction): String {
        val existingRef = tx.referenceId.trim()
        if (existingRef.isNotBlank()) return existingRef
        val fromHash = abs(tx.id.toLong() * 7919L + tx.timestamp % 100000L) % 100_000_000L
        return if (tx.id > 0) {
            String.format(Locale.US, "%08d", tx.id % 100_000_000)
        } else {
            String.format(Locale.US, "%08d", fromHash)
        }
    }

    fun formatTypeLabel(rawType: String): String =
        when (rawType.trim().uppercase(Locale.US)) {
            "DEPOSIT" -> "Deposit"
            "WITHDRAWAL" -> "Withdrawal"
            "BUY", "INVESTMENT" -> "Plan Purchase"
            "RETURN", "ROI", "ROI_CLAIM", "YIELD", "DIVIDEND" -> "Investment Return"
            "REFERRAL", "REFERRAL_BONUS", "REFERRAL_MIGRATION" -> "Referral Reward"
            "BONUS", "DAILY_BONUS", "PROMO", "GIFT_CODE", "TASK_REWARD", "SPIN_WIN", "SPIN_REWARD" -> "Bonus / Reward"
            "REFUND" -> "Refund"
            else -> rawType.trim().replace('_', ' ').lowercase(Locale.US)
                .replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.US) else it.toString() }
                .ifBlank { "Account Activity" }
        }

    fun isCreditTransaction(rawType: String): Boolean =
        when (rawType.trim().uppercase(Locale.US)) {
            "WITHDRAWAL", "BUY", "INVESTMENT", "FEE", "CHARGE", "DEBIT" -> false
            else -> true
        }

    fun formatMethodLabel(tx: InvestmentTransaction): String {
        val method = tx.depositMethod?.trim()?.uppercase(Locale.US).orEmpty()
        return when {
            method == Phase1LedgerRules.SYNCRON_DEPOSIT_METHOD -> "Syncron Checkout"
            method == "LOCAL_DEPOSIT_2" || method == "GATEWAY" -> "Automated Gateway"
            method == "CRYPTO" || method == "USDT" -> "Crypto (USDT)"
            method == "BANK" || method == "LOCAL_BANK" -> "Bank Transfer"
            tx.planName.isNotBlank() && !tx.planName.startsWith("SYNCRON_", ignoreCase = true) -> tx.planName.trim()
            else -> formatTypeLabel(tx.type)
        }
    }

    fun buildStampCode(username: String, generatedAtMs: Long, txCount: Int): String {
        val seed = "${username.trim().lowercase(Locale.US)}|$generatedAtMs|$txCount|ZELOX"
        var hash = 1125899906842597L
        for (ch in seed) {
            hash = 31L * hash + ch.code.toLong()
        }
        val hex = abs(hash).toString(16).uppercase(Locale.US).padStart(8, '0').takeLast(8)
        return "ZLX-STM-$hex"
    }

    fun buildStatementFileName(
        username: String,
        period: StatementPeriod,
        format: StatementFormat,
        generatedAtMs: Long,
        timeZone: TimeZone = TimeZone.getDefault()
    ): String {
        val safeUser = username.trim().lowercase(Locale.US)
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .ifBlank { "member" }
            .take(20)
        val periodSlug = when (period) {
            StatementPeriod.LAST_7_DAYS -> "7d"
            StatementPeriod.LAST_30_DAYS -> "30d"
            StatementPeriod.LAST_90_DAYS -> "90d"
            StatementPeriod.ALL_TIME -> "all"
        }
        val dateFmt = SimpleDateFormat("yyyyMMdd", Locale.US).apply { this.timeZone = timeZone }
        val dateStr = dateFmt.format(Date(generatedAtMs))
        return "zelox_statement_${safeUser}_${periodSlug}_$dateStr.${format.extension}"
    }

    fun buildAccountStatementData(
        user: User,
        allTransactions: List<InvestmentTransaction>,
        period: StatementPeriod,
        nowMs: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): AccountStatementData {
        val startMs = computeStatementStartMs(period, nowMs)
        val filtered = allTransactions
            .filter { startMs == null || it.timestamp >= startMs }
            .sortedByDescending { it.timestamp }

        val dateFmt = SimpleDateFormat("MMM dd, yyyy", Locale.US).apply { this.timeZone = timeZone }
        val timeFmt = SimpleDateFormat("hh:mm:ss a z", Locale.US).apply { this.timeZone = timeZone }
        val shortTimeFmt = SimpleDateFormat("hh:mm a", Locale.US).apply { this.timeZone = timeZone }

        val periodRangeLabel = if (startMs != null) {
            "${dateFmt.format(Date(startMs))} – ${dateFmt.format(Date(nowMs))}"
        } else {
            val earliest = filtered.minOfOrNull { it.timestamp }
            if (earliest != null) "${dateFmt.format(Date(earliest))} – ${dateFmt.format(Date(nowMs))}"
            else "All Recorded Activity"
        }

        var deposits = 0.0
        var withdrawals = 0.0
        var returnsTotal = 0.0
        var rewardsTotal = 0.0

        val rows = filtered.map { tx ->
            val upperType = tx.type.trim().uppercase(Locale.US)
            val upperStatus = tx.status.trim().uppercase(Locale.US)
            val isApproved = upperStatus == Phase1LedgerRules.STATUS_APPROVED ||
                upperStatus == "COMPLETED" || upperStatus == "SUCCESS"
            if (isApproved) {
                when (upperType) {
                    "DEPOSIT" -> deposits += tx.totalAmount
                    "WITHDRAWAL" -> withdrawals += tx.totalAmount
                    "RETURN", "ROI", "ROI_CLAIM", "YIELD", "DIVIDEND" -> returnsTotal += tx.totalAmount
                    "REFERRAL", "REFERRAL_BONUS", "REFERRAL_MIGRATION",
                    "BONUS", "DAILY_BONUS", "PROMO", "GIFT_CODE", "TASK_REWARD", "SPIN_WIN", "SPIN_REWARD" ->
                        rewardsTotal += tx.totalAmount
                }
            }
            val politeStatus = Phase1LedgerRules.formatTransactionStatusLabel(tx.status)
            StatementRow(
                referenceId = formatReferenceId(tx),
                timestampMs = tx.timestamp,
                dateLabel = dateFmt.format(Date(tx.timestamp)),
                timeLabel = shortTimeFmt.format(Date(tx.timestamp)),
                typeLabel = formatTypeLabel(tx.type),
                methodOrDetail = formatMethodLabel(tx),
                amountUsd = tx.totalAmount,
                isCredit = isCreditTransaction(tx.type),
                rawStatus = upperStatus,
                politeStatus = politeStatus
            )
        }

        val statusLabel = when {
            user.isDeactivated -> "Restricted"
            user.faceSignature.isNotBlank() -> "Verified Member"
            else -> "Active Member"
        }

        return AccountStatementData(
            fullName = user.fullName.trim().ifBlank { user.username.trim().ifBlank { "Zelox Member" } },
            username = user.username.trim(),
            email = user.email.trim(),
            accountStatus = statusLabel,
            period = period,
            periodRangeLabel = periodRangeLabel,
            generatedAtMs = nowMs,
            stampDate = dateFmt.format(Date(nowMs)),
            stampTime = timeFmt.format(Date(nowMs)),
            stampCode = buildStampCode(user.username, nowMs, rows.size),
            authorizedSignature = OFFICIAL_SIGNER_NAME,
            currentBalanceUsd = user.cashBalance,
            totalDepositsUsd = deposits,
            totalWithdrawalsUsd = withdrawals,
            totalReturnsUsd = returnsTotal,
            totalRewardsUsd = rewardsTotal,
            rows = rows
        )
    }

    fun escapeXml(raw: String): String =
        raw.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")

    /**
     * Generates a standards-compliant Excel SpreadsheetML XML (.xls) workbook that opens
     * cleanly in Microsoft Excel, Google Sheets, WPS Office, and LibreOffice without adding
     * large third-party JAR dependencies.
     */
    fun buildStatementSpreadsheetXml(data: AccountStatementData): String {
        val sb = StringBuilder(4096)
        sb.appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
        sb.appendLine("""<?mso-application progid="Excel.Sheet"?>""")
        sb.appendLine(
            """<Workbook xmlns="urn:schemas-microsoft-com:office:spreadsheet" """ +
                """xmlns:o="urn:schemas-microsoft-com:office:office" """ +
                """xmlns:x="urn:schemas-microsoft-com:office:excel" """ +
                """xmlns:ss="urn:schemas-microsoft-com:office:spreadsheet">"""
        )
        sb.appendLine("<Styles>")
        sb.appendLine("""  <Style ss:ID="Default" ss:Name="Normal"><Font ss:FontName="Calibri" ss:Size="10" ss:Color="#1A2421"/></Style>""")
        sb.appendLine("""  <Style ss:ID="Title"><Font ss:FontName="Calibri" ss:Size="16" ss:Bold="1" ss:Color="#FFFFFF"/><Interior ss:Color="#0A1F18" ss:Pattern="Solid"/><Alignment ss:Vertical="Center"/></Style>""")
        sb.appendLine("""  <Style ss:ID="SubTitle"><Font ss:FontName="Calibri" ss:Size="10" ss:Bold="1" ss:Color="#00E676"/><Interior ss:Color="#0A1F18" ss:Pattern="Solid"/><Alignment ss:Vertical="Center"/></Style>""")
        sb.appendLine("""  <Style ss:ID="Section"><Font ss:FontName="Calibri" ss:Size="10" ss:Bold="1" ss:Color="#0B3D2E"/><Interior ss:Color="#D9F7E6" ss:Pattern="Solid"/></Style>""")
        sb.appendLine("""  <Style ss:ID="Label"><Font ss:FontName="Calibri" ss:Size="10" ss:Bold="1" ss:Color="#2F443C"/></Style>""")
        sb.appendLine("""  <Style ss:ID="Header"><Font ss:FontName="Calibri" ss:Size="10" ss:Bold="1" ss:Color="#FFFFFF"/><Interior ss:Color="#0F4C3A" ss:Pattern="Solid"/><Alignment ss:Horizontal="Left" ss:Vertical="Center"/></Style>""")
        sb.appendLine("""  <Style ss:ID="AltRow"><Interior ss:Color="#F4FAF6" ss:Pattern="Solid"/></Style>""")
        sb.appendLine("""  <Style ss:ID="Money"><NumberFormat ss:Format="&quot;$&quot;#,##0.00"/></Style>""")
        sb.appendLine("""  <Style ss:ID="MoneyAlt"><Interior ss:Color="#F4FAF6" ss:Pattern="Solid"/><NumberFormat ss:Format="&quot;$&quot;#,##0.00"/></Style>""")
        sb.appendLine("""  <Style ss:ID="MoneyBold"><Font ss:FontName="Calibri" ss:Size="10" ss:Bold="1" ss:Color="#0B3D2E"/><NumberFormat ss:Format="&quot;$&quot;#,##0.00"/></Style>""")
        sb.appendLine("""  <Style ss:ID="Stamp"><Font ss:FontName="Calibri" ss:Size="10" ss:Bold="1" ss:Color="#0B3D2E"/><Interior ss:Color="#E8FBF0" ss:Pattern="Solid"/><Borders><Border ss:Position="Bottom" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#00A854"/><Border ss:Position="Top" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#00A854"/><Border ss:Position="Left" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#00A854"/><Border ss:Position="Right" ss:LineStyle="Continuous" ss:Weight="1" ss:Color="#00A854"/></Borders></Style>""")
        sb.appendLine("</Styles>")
        sb.appendLine("""<Worksheet ss:Name="Account Statement">""")
        sb.appendLine("<Table>")
        listOf(88, 92, 68, 120, 140, 96, 150).forEach { w ->
            sb.appendLine("""  <Column ss:AutoFitWidth="0" ss:Width="$w"/>""")
        }

        // Banner
        sb.appendLine("""  <Row ss:Height="28"><Cell ss:MergeAcross="6" ss:StyleID="Title"><Data ss:Type="String">ZELOX OFFICIAL ACCOUNT STATEMENT</Data></Cell></Row>""")
        sb.appendLine("""  <Row ss:Height="20"><Cell ss:MergeAcross="6" ss:StyleID="SubTitle"><Data ss:Type="String">${escapeXml("${data.period.label} (${data.periodRangeLabel}) • Stamp: ${data.stampCode}")}</Data></Cell></Row>""")
        sb.appendLine("""  <Row/>""")

        // Account Information Section
        sb.appendLine("""  <Row><Cell ss:MergeAcross="6" ss:StyleID="Section"><Data ss:Type="String">ACCOUNT HOLDER INFORMATION</Data></Cell></Row>""")
        appendKvRow(sb, "Full Name", data.fullName, "Account Status", data.accountStatus)
        appendKvRow(sb, "Username", "@${data.username}", "Statement Period", data.period.label)
        appendKvRow(sb, "Email Address", data.email.ifBlank { "Not set" }, "Date Range", data.periodRangeLabel)
        sb.appendLine("""  <Row/>""")

        // Summary Totals Section
        sb.appendLine("""  <Row><Cell ss:MergeAcross="6" ss:StyleID="Section"><Data ss:Type="String">SUMMARY TOTALS (USD — APPROVED ENTRIES)</Data></Cell></Row>""")
        appendMoneyPairRow(sb, "Total Deposits", data.totalDepositsUsd, "Total Withdrawals", data.totalWithdrawalsUsd)
        appendMoneyPairRow(sb, "Investment Returns", data.totalReturnsUsd, "Bonuses & Rewards", data.totalRewardsUsd)
        sb.appendLine(
            """  <Row>""" +
                """<Cell ss:StyleID="Label"><Data ss:Type="String">Current Available Balance</Data></Cell>""" +
                """<Cell ss:StyleID="MoneyBold"><Data ss:Type="Number">${fmtNum(data.currentBalanceUsd)}</Data></Cell>""" +
                """<Cell/>""" +
                """<Cell ss:StyleID="Label"><Data ss:Type="String">Total Transactions Listed</Data></Cell>""" +
                """<Cell><Data ss:Type="Number">${data.rows.size}</Data></Cell>""" +
                """</Row>"""
        )
        sb.appendLine("""  <Row/>""")

        // Transaction History Table
        sb.appendLine("""  <Row><Cell ss:MergeAcross="6" ss:StyleID="Section"><Data ss:Type="String">TRANSACTION HISTORY</Data></Cell></Row>""")
        sb.appendLine(
            """  <Row ss:Height="22">""" +
                listOf("Reference ID", "Date", "Time", "Type", "Method / Plan", "Amount (USD)", "Status")
                    .joinToString("") { """<Cell ss:StyleID="Header"><Data ss:Type="String">$it</Data></Cell>""" } +
                """</Row>"""
        )
        if (data.rows.isEmpty()) {
            sb.appendLine("""  <Row><Cell ss:MergeAcross="6"><Data ss:Type="String">No transactions recorded during this statement period.</Data></Cell></Row>""")
        } else {
            data.rows.forEachIndexed { idx, row ->
                val textStyle = if (idx % 2 == 1) """ ss:StyleID="AltRow"""" else ""
                val moneyStyle = if (idx % 2 == 1) "MoneyAlt" else "Money"
                val signedAmount = if (row.isCredit) row.amountUsd else -row.amountUsd
                sb.appendLine(
                    """  <Row>""" +
                        """<Cell$textStyle><Data ss:Type="String">${escapeXml(row.referenceId)}</Data></Cell>""" +
                        """<Cell$textStyle><Data ss:Type="String">${escapeXml(row.dateLabel)}</Data></Cell>""" +
                        """<Cell$textStyle><Data ss:Type="String">${escapeXml(row.timeLabel)}</Data></Cell>""" +
                        """<Cell$textStyle><Data ss:Type="String">${escapeXml(row.typeLabel)}</Data></Cell>""" +
                        """<Cell$textStyle><Data ss:Type="String">${escapeXml(row.methodOrDetail)}</Data></Cell>""" +
                        """<Cell ss:StyleID="$moneyStyle"><Data ss:Type="Number">${fmtNum(signedAmount)}</Data></Cell>""" +
                        """<Cell$textStyle><Data ss:Type="String">${escapeXml(row.politeStatus)}</Data></Cell>""" +
                        """</Row>"""
                )
            }
        }
        sb.appendLine("""  <Row/>""")

        // Official Zelox Verification Stamp Block
        sb.appendLine("""  <Row><Cell ss:MergeAcross="6" ss:StyleID="Stamp"><Data ss:Type="String">${escapeXml("$OFFICIAL_STAMP_TITLE — VERIFIED & AUTHENTICATED")}</Data></Cell></Row>""")
        sb.appendLine("""  <Row><Cell ss:StyleID="Label"><Data ss:Type="String">Issued Date</Data></Cell><Cell ss:MergeAcross="1"><Data ss:Type="String">${escapeXml(data.stampDate)}</Data></Cell><Cell ss:StyleID="Label"><Data ss:Type="String">Issued Time</Data></Cell><Cell ss:MergeAcross="2"><Data ss:Type="String">${escapeXml(data.stampTime)}</Data></Cell></Row>""")
        sb.appendLine("""  <Row><Cell ss:StyleID="Label"><Data ss:Type="String">Authorized Signature</Data></Cell><Cell ss:MergeAcross="1"><Data ss:Type="String">${escapeXml(data.authorizedSignature)}</Data></Cell><Cell ss:StyleID="Label"><Data ss:Type="String">Stamp Verification ID</Data></Cell><Cell ss:MergeAcross="2"><Data ss:Type="String">${escapeXml(data.stampCode)}</Data></Cell></Row>""")

        sb.appendLine("</Table>")
        sb.appendLine("</Worksheet>")
        sb.appendLine("</Workbook>")
        return sb.toString()
    }

    private fun appendKvRow(sb: StringBuilder, k1: String, v1: String, k2: String, v2: String) {
        sb.appendLine(
            """  <Row>""" +
                """<Cell ss:StyleID="Label"><Data ss:Type="String">${escapeXml(k1)}</Data></Cell>""" +
                """<Cell ss:MergeAcross="1"><Data ss:Type="String">${escapeXml(v1)}</Data></Cell>""" +
                """<Cell ss:StyleID="Label"><Data ss:Type="String">${escapeXml(k2)}</Data></Cell>""" +
                """<Cell ss:MergeAcross="2"><Data ss:Type="String">${escapeXml(v2)}</Data></Cell>""" +
                """</Row>"""
        )
    }

    private fun appendMoneyPairRow(sb: StringBuilder, k1: String, v1: Double, k2: String, v2: Double) {
        sb.appendLine(
            """  <Row>""" +
                """<Cell ss:StyleID="Label"><Data ss:Type="String">${escapeXml(k1)}</Data></Cell>""" +
                """<Cell ss:StyleID="Money"><Data ss:Type="Number">${fmtNum(v1)}</Data></Cell>""" +
                """<Cell/>""" +
                """<Cell ss:StyleID="Label"><Data ss:Type="String">${escapeXml(k2)}</Data></Cell>""" +
                """<Cell ss:StyleID="Money"><Data ss:Type="Number">${fmtNum(v2)}</Data></Cell>""" +
                """</Row>"""
        )
    }

    private fun fmtNum(v: Double): String = String.format(Locale.US, "%.2f", if (v.isFinite()) v else 0.0)
}
