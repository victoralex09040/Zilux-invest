package com.example.data

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import com.example.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

/**
 * Generates PDF (multi-page A4 with vector Official Zelox Stamp, date, time, signature, and logo)
 * and Excel-compatible SpreadsheetML (.xls) account statements inside cacheDir/statements/.
 */
object StatementFileGenerator {
    private const val PAGE_WIDTH = 595
    private const val PAGE_HEIGHT = 842
    private const val MARGIN_X = 36f
    private const val CONTENT_WIDTH = PAGE_WIDTH - MARGIN_X * 2f

    private fun statementsDir(context: Context): File =
        File(context.cacheDir, "statements").apply { if (!exists()) mkdirs() }

    suspend fun generateStatementFile(
        context: Context,
        data: AccountStatementData,
        format: StatementFormat
    ): File = withContext(Dispatchers.IO) {
        when (format) {
            StatementFormat.PDF -> generatePdfStatement(context, data)
            StatementFormat.XLS -> generateXlsStatement(context, data)
        }
    }

    private fun generateXlsStatement(context: Context, data: AccountStatementData): File {
        val fileName = StatementRules.buildStatementFileName(
            username = data.username,
            period = data.period,
            format = StatementFormat.XLS,
            generatedAtMs = data.generatedAtMs
        )
        val outFile = File(statementsDir(context), fileName)
        val xml = StatementRules.buildStatementSpreadsheetXml(data)
        outFile.writeText(xml, Charsets.UTF_8)
        return outFile
    }

    private fun generatePdfStatement(context: Context, data: AccountStatementData): File {
        val fileName = StatementRules.buildStatementFileName(
            username = data.username,
            period = data.period,
            format = StatementFormat.PDF,
            generatedAtMs = data.generatedAtMs
        )
        val outFile = File(statementsDir(context), fileName)
        val logoBitmap = runCatching {
            BitmapFactory.decodeResource(context.resources, R.drawable.ic_zelox_logo)
        }.getOrNull()

        val pdf = PdfDocument()
        try {
            val obsidian = Color.parseColor("#0A1F18")
            val emerald = Color.parseColor("#00A854")
            val emeraldBright = Color.parseColor("#00E676")
            val gold = Color.parseColor("#D4AF37")
            val slateText = Color.parseColor("#1D2A26")
            val mutedText = Color.parseColor("#5B6B65")
            val altRowBg = Color.parseColor("#F3FAF6")
            val cardBg = Color.parseColor("#F7FBF9")
            val borderGray = Color.parseColor("#CFE3D8")

            val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
            val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)

            var pageNumber = 1
            var page = pdf.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create())
            var canvas = page.canvas
            var y = 0f

            fun drawPageFooter(c: Canvas, pNum: Int) {
                strokePaint.color = borderGray
                strokePaint.strokeWidth = 0.8f
                c.drawLine(MARGIN_X, PAGE_HEIGHT - 38f, PAGE_WIDTH - MARGIN_X, PAGE_HEIGHT - 38f, strokePaint)
                textPaint.color = mutedText
                textPaint.textSize = 7.5f
                textPaint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
                textPaint.textAlign = Paint.Align.LEFT
                c.drawText("Zelox Official Statement • Stamp ID: ${data.stampCode}", MARGIN_X, PAGE_HEIGHT - 24f, textPaint)
                textPaint.textAlign = Paint.Align.RIGHT
                c.drawText("Page $pNum", PAGE_WIDTH - MARGIN_X, PAGE_HEIGHT - 24f, textPaint)
                textPaint.textAlign = Paint.Align.LEFT
            }

            fun startContinuationPage() {
                drawPageFooter(canvas, pageNumber)
                pdf.finishPage(page)
                pageNumber++
                page = pdf.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create())
                canvas = page.canvas
                // Slim continuation header
                fillPaint.color = obsidian
                canvas.drawRect(0f, 0f, PAGE_WIDTH.toFloat(), 44f, fillPaint)
                fillPaint.color = emeraldBright
                canvas.drawRect(0f, 44f, PAGE_WIDTH.toFloat(), 47f, fillPaint)
                textPaint.color = Color.WHITE
                textPaint.textSize = 11f
                textPaint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                textPaint.textAlign = Paint.Align.LEFT
                canvas.drawText("ZELOX ACCOUNT STATEMENT (CONT.)", MARGIN_X, 27f, textPaint)
                textPaint.color = emeraldBright
                textPaint.textSize = 9f
                textPaint.textAlign = Paint.Align.RIGHT
                canvas.drawText("${data.fullName} • @${data.username}", PAGE_WIDTH - MARGIN_X, 27f, textPaint)
                textPaint.textAlign = Paint.Align.LEFT
                y = 66f
            }

            fun drawTableHeader(c: Canvas, topY: Float): Float {
                fillPaint.color = obsidian
                c.drawRoundRect(RectF(MARGIN_X, topY, MARGIN_X + CONTENT_WIDTH, topY + 24f), 4f, 4f, fillPaint)
                textPaint.color = Color.WHITE
                textPaint.textSize = 7.5f
                textPaint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                textPaint.textAlign = Paint.Align.LEFT
                c.drawText("REF ID", MARGIN_X + 8f, topY + 15f, textPaint)
                c.drawText("DATE", MARGIN_X + 68f, topY + 15f, textPaint)
                c.drawText("TYPE", MARGIN_X + 142f, topY + 15f, textPaint)
                c.drawText("METHOD / PLAN", MARGIN_X + 236f, topY + 15f, textPaint)
                textPaint.textAlign = Paint.Align.RIGHT
                c.drawText("AMOUNT (USD)", MARGIN_X + 412f, topY + 15f, textPaint)
                textPaint.textAlign = Paint.Align.LEFT
                c.drawText("STATUS", MARGIN_X + 424f, topY + 15f, textPaint)
                return topY + 24f
            }

            // First Page Hero Header
            fillPaint.color = obsidian
            canvas.drawRect(0f, 0f, PAGE_WIDTH.toFloat(), 96f, fillPaint)
            fillPaint.color = emeraldBright
            canvas.drawRect(0f, 96f, PAGE_WIDTH.toFloat(), 99.5f, fillPaint)

            val logoLeft = MARGIN_X
            if (logoBitmap != null) {
                val dst = Rect(logoLeft.toInt(), 24, (logoLeft + 46).toInt(), 70)
                canvas.drawBitmap(logoBitmap, null, dst, null)
            }
            val titleX = if (logoBitmap != null) MARGIN_X + 58f else MARGIN_X
            textPaint.color = Color.WHITE
            textPaint.textSize = 20f
            textPaint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            canvas.drawText("ZELOX", titleX, 46f, textPaint)
            textPaint.color = emeraldBright
            textPaint.textSize = 9.5f
            textPaint.letterSpacing = 0.08f
            canvas.drawText("OFFICIAL ACCOUNT STATEMENT", titleX, 62f, textPaint)
            textPaint.letterSpacing = 0f

            textPaint.textAlign = Paint.Align.RIGHT
            textPaint.color = Color.WHITE
            textPaint.textSize = 10f
            canvas.drawText(data.period.label.uppercase(Locale.US), PAGE_WIDTH - MARGIN_X, 44f, textPaint)
            textPaint.color = Color.parseColor("#B9F6CA")
            textPaint.textSize = 8.5f
            textPaint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            canvas.drawText(data.periodRangeLabel, PAGE_WIDTH - MARGIN_X, 58f, textPaint)
            canvas.drawText("Issued: ${data.stampDate}", PAGE_WIDTH - MARGIN_X, 72f, textPaint)
            textPaint.textAlign = Paint.Align.LEFT

            y = 118f

            // Account Holder Info Card
            val infoRect = RectF(MARGIN_X, y, MARGIN_X + CONTENT_WIDTH, y + 66f)
            fillPaint.color = cardBg
            canvas.drawRoundRect(infoRect, 8f, 8f, fillPaint)
            strokePaint.color = borderGray
            strokePaint.strokeWidth = 1f
            canvas.drawRoundRect(infoRect, 8f, 8f, strokePaint)

            textPaint.color = emerald
            textPaint.textSize = 7.5f
            textPaint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            canvas.drawText("ACCOUNT HOLDER DETAILS", MARGIN_X + 12f, y + 16f, textPaint)

            textPaint.color = mutedText
            textPaint.textSize = 8f
            textPaint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            canvas.drawText("Full Name", MARGIN_X + 12f, y + 32f, textPaint)
            canvas.drawText("Username", MARGIN_X + 190f, y + 32f, textPaint)
            canvas.drawText("Email Address", MARGIN_X + 320f, y + 32f, textPaint)

            textPaint.color = slateText
            textPaint.textSize = 9.5f
            textPaint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            canvas.drawText(truncate(data.fullName, 26), MARGIN_X + 12f, y + 48f, textPaint)
            canvas.drawText("@${truncate(data.username, 18)}", MARGIN_X + 190f, y + 48f, textPaint)
            canvas.drawText(truncate(data.email.ifBlank { "Not set" }, 30), MARGIN_X + 320f, y + 48f, textPaint)
            y += 82f

            // 5 Summary KPI Boxes
            val kpis = listOf(
                Triple("CURRENT BALANCE", money(data.currentBalanceUsd), emerald),
                Triple("DEPOSITS", money(data.totalDepositsUsd), slateText),
                Triple("WITHDRAWALS", money(data.totalWithdrawalsUsd), slateText),
                Triple("RETURNS", money(data.totalReturnsUsd), emerald),
                Triple("REWARDS", money(data.totalRewardsUsd), gold)
            )
            val gap = 6f
            val boxW = (CONTENT_WIDTH - gap * (kpis.size - 1)) / kpis.size
            kpis.forEachIndexed { idx, (label, value, color) ->
                val bx = MARGIN_X + idx * (boxW + gap)
                val rect = RectF(bx, y, bx + boxW, y + 48f)
                fillPaint.color = if (idx == 0) obsidian else cardBg
                canvas.drawRoundRect(rect, 6f, 6f, fillPaint)
                strokePaint.color = if (idx == 0) emerald else borderGray
                strokePaint.strokeWidth = 1f
                canvas.drawRoundRect(rect, 6f, 6f, strokePaint)

                textPaint.color = if (idx == 0) Color.parseColor("#B9F6CA") else mutedText
                textPaint.textSize = 6.5f
                textPaint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                canvas.drawText(label, bx + 8f, y + 17f, textPaint)

                textPaint.color = if (idx == 0) emeraldBright else color
                textPaint.textSize = 10f
                textPaint.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                canvas.drawText(value, bx + 8f, y + 36f, textPaint)
            }
            y += 66f

            // Section Title
            textPaint.color = slateText
            textPaint.textSize = 10.5f
            textPaint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            canvas.drawText("TRANSACTION HISTORY (${data.rows.size} RECORDS)", MARGIN_X, y, textPaint)
            y += 10f

            y = drawTableHeader(canvas, y)

            if (data.rows.isEmpty()) {
                fillPaint.color = altRowBg
                canvas.drawRect(MARGIN_X, y, MARGIN_X + CONTENT_WIDTH, y + 36f, fillPaint)
                textPaint.color = mutedText
                textPaint.textSize = 9f
                textPaint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.ITALIC)
                canvas.drawText("No transactions recorded in this statement period.", MARGIN_X + 12f, y + 22f, textPaint)
                y += 44f
            } else {
                data.rows.forEachIndexed { idx, row ->
                    if (y + 22f > PAGE_HEIGHT - 60f) {
                        startContinuationPage()
                        y = drawTableHeader(canvas, y)
                    }
                    if (idx % 2 == 1) {
                        fillPaint.color = altRowBg
                        canvas.drawRect(MARGIN_X, y, MARGIN_X + CONTENT_WIDTH, y + 21f, fillPaint)
                    }
                    strokePaint.color = Color.parseColor("#E3EEE8")
                    strokePaint.strokeWidth = 0.5f
                    canvas.drawLine(MARGIN_X, y + 21f, MARGIN_X + CONTENT_WIDTH, y + 21f, strokePaint)

                    textPaint.textSize = 7.3f
                    textPaint.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
                    textPaint.color = slateText
                    textPaint.textAlign = Paint.Align.LEFT
                    canvas.drawText(row.referenceId, MARGIN_X + 8f, y + 13.5f, textPaint)

                    textPaint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
                    textPaint.color = mutedText
                    canvas.drawText(row.dateLabel, MARGIN_X + 68f, y + 13.5f, textPaint)

                    textPaint.color = slateText
                    textPaint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                    canvas.drawText(truncate(row.typeLabel, 17), MARGIN_X + 142f, y + 13.5f, textPaint)

                    textPaint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
                    textPaint.color = mutedText
                    canvas.drawText(truncate(row.methodOrDetail, 20), MARGIN_X + 236f, y + 13.5f, textPaint)

                    val sign = if (row.isCredit) "+" else "-"
                    textPaint.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                    textPaint.color = if (row.isCredit) emerald else Color.parseColor("#B3261E")
                    textPaint.textAlign = Paint.Align.RIGHT
                    canvas.drawText("$sign${money(row.amountUsd)}", MARGIN_X + 412f, y + 13.5f, textPaint)

                    textPaint.textAlign = Paint.Align.LEFT
                    textPaint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                    textPaint.color = when {
                        row.rawStatus in setOf("APPROVED", "COMPLETED", "SUCCESS") -> emerald
                        row.rawStatus == "PENDING" -> Color.parseColor("#A67C00")
                        row.rawStatus == "EXPIRED" || row.rawStatus == "CANCELLED" -> mutedText
                        else -> Color.parseColor("#B3261E")
                    }
                    canvas.drawText(truncate(row.politeStatus, 22), MARGIN_X + 424f, y + 13.5f, textPaint)
                    y += 21f
                }
            }

            // Ensure room for Official Zelox Stamp card (height 128pt)
            if (y + 150f > PAGE_HEIGHT - 50f) {
                startContinuationPage()
            } else {
                y += 22f
            }

            drawOfficialZeloxStampBlock(canvas, y, data, fillPaint, strokePaint, textPaint, obsidian, emerald, emeraldBright, gold, slateText, mutedText)
            drawPageFooter(canvas, pageNumber)
            pdf.finishPage(page)

            FileOutputStream(outFile).use { fos ->
                pdf.writeTo(fos)
            }
        } finally {
            pdf.close()
        }
        return outFile
    }

    private fun drawOfficialZeloxStampBlock(
        canvas: Canvas,
        topY: Float,
        data: AccountStatementData,
        fillPaint: Paint,
        strokePaint: Paint,
        textPaint: Paint,
        obsidian: Int,
        emerald: Int,
        emeraldBright: Int,
        gold: Int,
        slateText: Int,
        mutedText: Int
    ) {
        val blockH = 122f
        val blockRect = RectF(MARGIN_X, topY, MARGIN_X + CONTENT_WIDTH, topY + blockH)
        fillPaint.color = Color.parseColor("#F1FBF5")
        canvas.drawRoundRect(blockRect, 10f, 10f, fillPaint)
        strokePaint.color = emerald
        strokePaint.strokeWidth = 1.4f
        canvas.drawRoundRect(blockRect, 10f, 10f, strokePaint)

        // Left metadata & signature
        textPaint.textAlign = Paint.Align.LEFT
        textPaint.color = emerald
        textPaint.textSize = 8f
        textPaint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        canvas.drawText("OFFICIAL ZELOX VERIFICATION STAMP", MARGIN_X + 16f, topY + 22f, textPaint)

        textPaint.color = mutedText
        textPaint.textSize = 7.8f
        textPaint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        canvas.drawText("Issued Date: ${data.stampDate}", MARGIN_X + 16f, topY + 39f, textPaint)
        canvas.drawText("Issued Time: ${data.stampTime}", MARGIN_X + 16f, topY + 53f, textPaint)
        canvas.drawText("Stamp Code: ${data.stampCode}", MARGIN_X + 16f, topY + 67f, textPaint)

        // Handwritten-style vector signature flourish
        val sigPath = Path().apply {
            moveTo(MARGIN_X + 18f, topY + 95f)
            cubicTo(MARGIN_X + 34f, topY + 78f, MARGIN_X + 46f, topY + 102f, MARGIN_X + 64f, topY + 86f)
            cubicTo(MARGIN_X + 76f, topY + 76f, MARGIN_X + 86f, topY + 98f, MARGIN_X + 108f, topY + 89f)
            cubicTo(MARGIN_X + 124f, topY + 82f, MARGIN_X + 144f, topY + 96f, MARGIN_X + 170f, topY + 88f)
        }
        strokePaint.color = obsidian
        strokePaint.strokeWidth = 1.6f
        strokePaint.strokeCap = Paint.Cap.ROUND
        canvas.drawPath(sigPath, strokePaint)

        strokePaint.color = mutedText
        strokePaint.strokeWidth = 0.8f
        canvas.drawLine(MARGIN_X + 16f, topY + 101f, MARGIN_X + 220f, topY + 101f, strokePaint)
        textPaint.color = slateText
        textPaint.textSize = 7.5f
        textPaint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        canvas.drawText("Authorized Signature: ${data.authorizedSignature}", MARGIN_X + 16f, topY + 113f, textPaint)

        // Right Circular Vector Official Seal
        val cx = MARGIN_X + CONTENT_WIDTH - 78f
        val cy = topY + blockH / 2f
        val outerR = 46f

        canvas.save()
        canvas.rotate(-10f, cx, cy)

        fillPaint.color = Color.argb(26, 0, 168, 84)
        canvas.drawCircle(cx, cy, outerR, fillPaint)

        strokePaint.color = emerald
        strokePaint.strokeWidth = 2.4f
        canvas.drawCircle(cx, cy, outerR, strokePaint)

        strokePaint.color = gold
        strokePaint.strokeWidth = 1.2f
        strokePaint.pathEffect = DashPathEffect(floatArrayOf(3f, 2f), 0f)
        canvas.drawCircle(cx, cy, outerR - 5f, strokePaint)
        strokePaint.pathEffect = null

        textPaint.textAlign = Paint.Align.CENTER
        textPaint.color = emerald
        textPaint.textSize = 6.8f
        textPaint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        canvas.drawText("• ZELOX OFFICIAL •", cx, cy - 21f, textPaint)

        textPaint.color = obsidian
        textPaint.textSize = 11.5f
        textPaint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        canvas.drawText("VERIFIED", cx, cy - 4f, textPaint)

        // Thin horizontal stamp dividers
        strokePaint.color = emerald
        strokePaint.strokeWidth = 1f
        canvas.drawLine(cx - 28f, cy + 2f, cx + 28f, cy + 2f, strokePaint)

        textPaint.color = slateText
        textPaint.textSize = 6.2f
        textPaint.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        canvas.drawText(data.stampDate.uppercase(Locale.US), cx, cy + 12f, textPaint)
        canvas.drawText(data.stampTime.substringBefore(" "), cx, cy + 21f, textPaint)

        textPaint.color = emerald
        textPaint.textSize = 5.4f
        canvas.drawText("SIGNED • ${data.stampCode.takeLast(8)}", cx, cy + 31f, textPaint)

        // Tiny glowing center emblem accent
        fillPaint.color = emeraldBright
        canvas.drawCircle(cx, cy - 31f, 2.2f, fillPaint)

        canvas.restore()
        textPaint.textAlign = Paint.Align.LEFT
    }

    private fun money(value: Double): String = String.format(Locale.US, "$%,.2f", value)

    private fun truncate(raw: String, maxChars: Int): String =
        if (raw.length <= maxChars) raw else raw.take(maxChars - 1) + "…"

    fun shareStatementFile(context: Context, file: File, format: StatementFormat) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = format.mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Zelox Official Account Statement (${format.label})")
            putExtra(Intent.EXTRA_TEXT, "Attached is your official Zelox account statement.")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(shareIntent, "Save or Share Account Statement").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }
}
