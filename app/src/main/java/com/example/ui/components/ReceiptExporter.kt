package com.example.ui.components

import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.example.data.ReceiptCategory
import com.example.data.ReceiptStampStatus
import com.example.data.TransactionReceiptMapper
import com.example.data.TransactionReceiptModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.Locale

object ReceiptExporter {

    private fun fileProviderAuthority(context: Context): String = "${context.packageName}.fileprovider"

    private const val COLOR_BG_OBSIDIAN = 0xFF0B0E14.toInt()
    private const val COLOR_IVORY_PAPER = 0xFFFAF7F0.toInt()
    private const val COLOR_WARM_SAND_WELL = 0xFFF1EAE0.toInt()
    private const val COLOR_IVORY_BORDER = 0xFFD8CEBE.toInt()
    private const val COLOR_INK_OBSIDIAN = 0xFF0B0E14.toInt()
    private const val COLOR_INK_MUTED = 0xFF4A5568.toInt()
    private const val COLOR_DEEP_EMERALD = 0xFF146B3A.toInt()
    private const val COLOR_WARM_AMBER = 0xFFB45309.toInt()
    private const val COLOR_CRIMSON_INK = 0xFFA61B1B.toInt()
    private const val COLOR_GOLD_FOIL = 0xFFC89B2B.toInt()
    private const val COLOR_GOLD_DARK = 0xFF8C6610.toInt()
    private const val COLOR_GOLD_WASH = 0xFFFFF8E6.toInt()

    private fun stampColorInt(status: ReceiptStampStatus): Int = when (status) {
        ReceiptStampStatus.APPROVED,
        ReceiptStampStatus.SUCCESSFUL -> COLOR_DEEP_EMERALD
        ReceiptStampStatus.PENDING,
        ReceiptStampStatus.PROCESSING,
        ReceiptStampStatus.EXPIRED -> COLOR_WARM_AMBER
        ReceiptStampStatus.REJECTED,
        ReceiptStampStatus.FAILED,
        ReceiptStampStatus.CANCELLED -> COLOR_CRIMSON_INK
    }

    fun renderReceiptBitmap(context: Context, receipt: TransactionReceiptModel): Bitmap {
        val lines = receipt.buildLedgerLines()
        val notes = receipt.notes?.takeIf { it.isNotBlank() }

        val width = 1080
        val padOuter = 56f
        val padCard = 52f
        val rowHeight = 64f
        val notesHeight = if (notes != null) 140f else 0f
        val height = (1000f + (lines.size * rowHeight) + notesHeight).toInt().coerceAtLeast(1400)

        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(COLOR_BG_OBSIDIAN)

        val cardRect = RectF(padOuter, padOuter, width - padOuter, height - padOuter)
        val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = COLOR_IVORY_PAPER }
        val cardBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = (COLOR_GOLD_FOIL and 0x00FFFFFF) or 0xB8000000.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 3.5f
        }
        canvas.drawRoundRect(cardRect, 40f, 40f, cardPaint)
        canvas.drawRoundRect(cardRect, 40f, 40f, cardBorderPaint)

        // Gold metallic top foil bar inside card
        val goldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = COLOR_GOLD_FOIL }
        val topBarRect = RectF(cardRect.left + 12f, cardRect.top + 4f, cardRect.right - 12f, cardRect.top + 16f)
        canvas.drawRoundRect(topBarRect, 10f, 10f, goldPaint)

        val leftX = cardRect.left + padCard
        val rightX = cardRect.right - padCard
        var cursorY = cardRect.top + 86f

        val categoryInk = when (receipt.category) {
            ReceiptCategory.DEPOSIT -> COLOR_DEEP_EMERALD
            ReceiptCategory.WITHDRAWAL -> COLOR_GOLD_DARK
            ReceiptCategory.GENERAL -> COLOR_INK_OBSIDIAN
        }
        val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = categoryInk
            textSize = 25f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.14f
        }
        canvas.drawText("ZELOX • ${receipt.category.headerTitle}", leftX, cursorY, brandPaint)

        cursorY += 50f
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_INK_OBSIDIAN
            textSize = 44f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        canvas.drawText(receipt.title, leftX, cursorY, titlePaint)

        cursorY += 34f
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_INK_MUTED
            textSize = 23f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
        }
        canvas.drawText(receipt.category.subtitle, leftX, cursorY, subPaint)

        // Hero Amount Well (Warm Sand on Ivory)
        cursorY += 46f
        val statusInk = stampColorInt(receipt.stampStatus)
        val hasWithdrawalNet = receipt.category == ReceiptCategory.WITHDRAWAL &&
            receipt.netUsdAmount != null &&
            receipt.netUsdAmount > 0.0
        val heroHeight = when {
            receipt.formattedLocalEquivalent() != null && hasWithdrawalNet -> 252f
            receipt.formattedLocalEquivalent() != null || hasWithdrawalNet -> 212f
            else -> 174f
        }
        val heroRect = RectF(leftX, cursorY, rightX, cursorY + heroHeight)
        val wellPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = COLOR_WARM_SAND_WELL }
        val heroBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = (statusInk and 0x00FFFFFF) or 0x5C000000
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
        }
        canvas.drawRoundRect(heroRect, 28f, 28f, wellPaint)
        canvas.drawRoundRect(heroRect, 28f, 28f, heroBorderPaint)

        val amountOverline = when (receipt.category) {
            ReceiptCategory.WITHDRAWAL -> "WITHDRAWAL AMOUNT"
            ReceiptCategory.DEPOSIT -> "DEPOSIT AMOUNT"
            ReceiptCategory.GENERAL -> "TRANSACTION AMOUNT"
        }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_INK_MUTED
            textSize = 23f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
        canvas.drawText(amountOverline, heroRect.left + 32f, heroRect.top + 48f, labelPaint)

        val amountPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_INK_OBSIDIAN
            textSize = 62f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
        canvas.drawText(receipt.formattedUsdAmount(), heroRect.left + 32f, heroRect.top + 122f, amountPaint)

        var heroSubY = heroRect.top + 170f
        receipt.formattedLocalEquivalent()?.let { localStr ->
            val localPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_GOLD_DARK
                textSize = 28f
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            }
            canvas.drawText("≈ $localStr", heroRect.left + 32f, heroSubY, localPaint)
            heroSubY += 40f
        }

        if (hasWithdrawalNet) {
            val taxStr = receipt.taxPercentage?.takeIf { it > 0.0 }?.let {
                " • Tax ${String.format(Locale.US, "%.1f", it)}%"
            } ?: ""
            val netPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_DEEP_EMERALD
                textSize = 25f
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            }
            canvas.drawText(
                "Net Payout: $${String.format(Locale.US, "%,.2f", receipt.netUsdAmount)}$taxStr",
                heroRect.left + 32f,
                heroSubY,
                netPaint
            )
        }

        // Prominent Angled Stamp Seal overlapping top-right amount corner
        val customStamp = receipt.resolveCustomStamp()
        val stampCenterX = rightX - 134f
        val stampCenterY = heroRect.top + 86f
        val decodedStamp = customStamp?.let { stamp ->
            BitmapFactory.decodeResource(context.resources, customStampDrawableRes(stamp))
        }
        if (decodedStamp != null) {
            try {
                drawCustomImageStamp(
                    canvas = canvas,
                    stampBitmap = decodedStamp,
                    centerX = stampCenterX,
                    centerY = stampCenterY,
                    sizePx = 276f
                )
            } finally {
                decodedStamp.recycle()
            }
        } else {
            drawFallbackTextStamp(
                canvas = canvas,
                centerX = rightX - 160f,
                centerY = heroRect.top + 78f,
                stampText = receipt.stampStatus.stampLabel,
                colorInt = statusInk
            )
        }

        // Perforated Paper Tear Line + Dark Obsidian Cutout Semicircles
        cursorY = heroRect.bottom + 54f
        val notchPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = COLOR_BG_OBSIDIAN }
        canvas.drawCircle(cardRect.left, cursorY, 20f, notchPaint)
        canvas.drawCircle(cardRect.right, cursorY, 20f, notchPaint)

        val dashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_IVORY_BORDER
            style = Paint.Style.STROKE
            strokeWidth = 3f
            pathEffect = DashPathEffect(floatArrayOf(18f, 14f), 0f)
        }
        canvas.drawLine(cardRect.left + 34f, cursorY, cardRect.right - 34f, cursorY, dashPaint)

        // 8-Digit Reference ID Highlight Pill
        cursorY += 44f
        val refRect = RectF(leftX, cursorY, rightX, cursorY + 114f)
        val refFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = COLOR_GOLD_WASH }
        val refStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = (COLOR_GOLD_FOIL and 0x00FFFFFF) or 0xB0000000.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
        }
        canvas.drawRoundRect(refRect, 22f, 22f, refFill)
        canvas.drawRoundRect(refRect, 22f, 22f, refStroke)

        val refCaption = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_GOLD_DARK
            textSize = 22f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
        canvas.drawText("8-DIGIT REFERENCE ID", refRect.left + 28f, refRect.top + 42f, refCaption)

        val refValuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_INK_OBSIDIAN
            textSize = 44f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
        canvas.drawText(receipt.referenceId, refRect.left + 28f, refRect.top + 92f, refValuePaint)

        // Ledger Rows Box
        cursorY = refRect.bottom + 34f
        val ledgerHeight = (lines.size * rowHeight) + 56f + notesHeight
        val ledgerRect = RectF(leftX, cursorY, rightX, (cursorY + ledgerHeight).coerceAtMost(cardRect.bottom - 52f))
        val ledgerBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_IVORY_BORDER
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
        }
        canvas.drawRoundRect(ledgerRect, 26f, 26f, wellPaint)
        canvas.drawRoundRect(ledgerRect, 26f, 26f, ledgerBorderPaint)

        val rowLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_INK_MUTED
            textSize = 25f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val rowValuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_INK_OBSIDIAN
            textSize = 26f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textAlign = Paint.Align.RIGHT
        }

        var rowY = ledgerRect.top + 56f
        for (line in lines) {
            if (rowY > ledgerRect.bottom - 24f) break
            canvas.drawText(line.label, ledgerRect.left + 28f, rowY, rowLabelPaint)
            val truncated = if (line.value.length > 30) line.value.take(27) + "..." else line.value
            canvas.drawText(truncated, ledgerRect.right - 28f, rowY, rowValuePaint)
            rowY += rowHeight
        }

        if (notes != null && rowY < ledgerRect.bottom - 40f) {
            canvas.drawLine(ledgerRect.left + 28f, rowY - 22f, ledgerRect.right - 28f, rowY - 22f, dashPaint)
            val notePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_INK_MUTED
                textSize = 22f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            }
            val safeNote = if (notes.length > 84) notes.take(81) + "..." else notes
            canvas.drawText(safeNote, ledgerRect.left + 28f, rowY + 22f, notePaint)
        }

        // Subtle gold foil footer trim inside card
        val bottomBarRect = RectF(cardRect.left + 12f, cardRect.bottom - 12f, cardRect.right - 12f, cardRect.bottom - 4f)
        canvas.drawRoundRect(bottomBarRect, 8f, 8f, goldPaint)

        return bitmap
    }

    private fun drawCustomImageStamp(
        canvas: Canvas,
        stampBitmap: Bitmap,
        centerX: Float,
        centerY: Float,
        sizePx: Float
    ) {
        canvas.save()
        canvas.translate(centerX, centerY)
        canvas.rotate(-10f)
        val half = sizePx / 2f
        val dst = RectF(-half, -half, half, half)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            alpha = 240
        }
        canvas.drawBitmap(stampBitmap, null, dst, paint)
        canvas.restore()
    }

    private fun drawFallbackTextStamp(
        canvas: Canvas,
        centerX: Float,
        centerY: Float,
        stampText: String,
        colorInt: Int
    ) {
        canvas.save()
        canvas.translate(centerX, centerY)
        canvas.rotate(-10f)

        val boxW = 300f
        val boxH = 96f
        val outer = RectF(-boxW / 2f, -boxH / 2f, boxW / 2f, boxH / 2f)
        val inner = RectF(-boxW / 2f + 8f, -boxH / 2f + 8f, boxW / 2f - 8f, boxH / 2f - 8f)

        val paperBackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = (COLOR_IVORY_PAPER and 0x00FFFFFF) or 0xF0000000.toInt()
        }
        val tintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = (colorInt and 0x00FFFFFF) or 0x1A000000
        }
        val outerStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorInt
            style = Paint.Style.STROKE
            strokeWidth = 5f
        }
        val innerStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = (colorInt and 0x00FFFFFF) or 0xB3000000.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        canvas.drawRoundRect(outer, 16f, 16f, paperBackPaint)
        canvas.drawRoundRect(outer, 16f, 16f, tintPaint)
        canvas.drawRoundRect(outer, 16f, 16f, outerStroke)
        canvas.drawRoundRect(inner, 11f, 11f, innerStroke)

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorInt
            textSize = 36f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.12f
        }
        val fm = textPaint.fontMetrics
        val textBaseline = -(fm.ascent + fm.descent) / 2f
        canvas.drawText(stampText, 0f, textBaseline, textPaint)
        canvas.restore()
    }

    private fun writeTempReceiptPng(context: Context, receipt: TransactionReceiptModel): File {
        val dir = File(context.cacheDir, "receipts").apply { mkdirs() }
        val safeRef = receipt.referenceId.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val file = File(dir, "zelox_receipt_${safeRef}.png")
        val bmp = renderReceiptBitmap(context, receipt)
        try {
            FileOutputStream(file).use { out ->
                bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
        } finally {
            bmp.recycle()
        }
        return file
    }

    suspend fun saveReceiptImage(
        context: Context,
        receipt: TransactionReceiptModel
    ): Result<Uri> = withContext(Dispatchers.IO) {
        try {
            val safeRef = receipt.referenceId.replace(Regex("[^A-Za-z0-9_-]"), "_")
            val fileName = "Zelox_Receipt_${safeRef}_${System.currentTimeMillis()}.png"

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(
                        MediaStore.Images.Media.RELATIVE_PATH,
                        "${Environment.DIRECTORY_PICTURES}/Zelox Receipts"
                    )
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: return@withContext Result.failure(IOException("Could not create MediaStore entry."))

                val bmp = renderReceiptBitmap(context, receipt)
                try {
                    resolver.openOutputStream(uri)?.use { out ->
                        if (!bmp.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                            throw IOException("Failed to encode PNG receipt.")
                        }
                    } ?: throw IOException("Could not open MediaStore output stream.")
                } catch (e: Exception) {
                    resolver.delete(uri, null, null)
                    throw e
                } finally {
                    bmp.recycle()
                }

                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                Result.success(uri)
            } else {
                // Zero-permission fallback for API 24-28: save to app cache & share/export via FileProvider
                val file = writeTempReceiptPng(context, receipt)
                val uri = FileProvider.getUriForFile(context, fileProviderAuthority(context), file)
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "image/png"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, "Zelox ${receipt.category.headerTitle} #${receipt.referenceId}")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                val chooser = Intent.createChooser(shareIntent, "Save Receipt Image").apply {
                    if (findActivity(context) == null) {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                }
                withContext(Dispatchers.Main) {
                    context.startActivity(chooser)
                }
                Result.success(uri)
            }
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    suspend fun shareReceipt(
        context: Context,
        receipt: TransactionReceiptModel
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val file = writeTempReceiptPng(context, receipt)
            val uri = FileProvider.getUriForFile(context, fileProviderAuthority(context), file)
            val summary = TransactionReceiptMapper.formatPlainTextSummary(receipt)

            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "Zelox ${receipt.category.headerTitle} #${receipt.referenceId}")
                putExtra(Intent.EXTRA_TEXT, summary)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(shareIntent, "Share Transaction Receipt").apply {
                if (findActivity(context) == null) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            withContext(Dispatchers.Main) {
                context.startActivity(chooser)
            }
            Result.success(Unit)
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    fun printReceipt(
        context: Context,
        receipt: TransactionReceiptModel
    ): Result<Unit> {
        return try {
            val activity = findActivity(context)
                ?: return Result.failure(IllegalStateException("Printing requires an active screen context."))
            val printManager = activity.getSystemService(Context.PRINT_SERVICE) as? PrintManager
                ?: return Result.failure(IllegalStateException("Print service is unavailable on this device."))

            val jobName = "Zelox_Receipt_${receipt.referenceId}"
            val adapter = object : PrintDocumentAdapter() {
                private var currentAttributes: PrintAttributes? = null

                override fun onLayout(
                    oldAttributes: PrintAttributes?,
                    newAttributes: PrintAttributes,
                    cancellationSignal: CancellationSignal?,
                    callback: LayoutResultCallback,
                    extras: Bundle?
                ) {
                    if (cancellationSignal?.isCanceled == true) {
                        callback.onLayoutCancelled()
                        return
                    }
                    currentAttributes = newAttributes
                    val info = PrintDocumentInfo.Builder("$jobName.pdf")
                        .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                        .setPageCount(1)
                        .build()
                    callback.onLayoutFinished(info, true)
                }

                override fun onWrite(
                    pages: Array<out PageRange>,
                    destination: ParcelFileDescriptor,
                    cancellationSignal: CancellationSignal?,
                    callback: WriteResultCallback
                ) {
                    val bmp = renderReceiptBitmap(activity, receipt)
                    val pdfDoc = PdfDocument()
                    try {
                        val pageWidth = 595 // A4 points
                        val pageHeight = 842
                        val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, 1).create()
                        val page = pdfDoc.startPage(pageInfo)

                        val margin = 24f
                        val availW = pageWidth - margin * 2f
                        val availH = pageHeight - margin * 2f
                        val scale = minOf(availW / bmp.width, availH / bmp.height)
                        val drawW = bmp.width * scale
                        val drawH = bmp.height * scale
                        val left = (pageWidth - drawW) / 2f
                        val top = (pageHeight - drawH) / 2f

                        page.canvas.drawColor(COLOR_BG_OBSIDIAN)
                        page.canvas.drawBitmap(
                            bmp,
                            null,
                            RectF(left, top, left + drawW, top + drawH),
                            Paint(Paint.FILTER_BITMAP_FLAG)
                        )
                        pdfDoc.finishPage(page)

                        if (cancellationSignal?.isCanceled == true) {
                            callback.onWriteCancelled()
                            return
                        }
                        FileOutputStream(destination.fileDescriptor).use { out ->
                            pdfDoc.writeTo(out)
                        }
                        callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                    } catch (e: Throwable) {
                        callback.onWriteFailed(e.message ?: "Failed generating receipt PDF.")
                    } finally {
                        pdfDoc.close()
                        bmp.recycle()
                    }
                }
            }

            printManager.print(jobName, adapter, PrintAttributes.Builder().build())
            Result.success(Unit)
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    private tailrec fun findActivity(context: Context): Activity? = when (context) {
        is Activity -> context
        is ContextWrapper -> findActivity(context.baseContext)
        else -> null
    }
}
