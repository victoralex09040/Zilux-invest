package com.example.ui.screens

import android.util.Base64
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.AccountStatementEmailRequest
import com.example.data.InvestmentTransaction
import com.example.data.StatementFileGenerator
import com.example.data.StatementFormat
import com.example.data.StatementPeriod
import com.example.data.StatementRules
import com.example.data.SyncronEmailRules
import com.example.data.User
import com.example.ui.InvestmentViewModel
import com.example.ui.theme.BorderColor
import com.example.ui.theme.DarkSlateCard
import com.example.ui.theme.DeepObsidian
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.EmeraldGreen
import com.example.ui.theme.GoldAccent
import com.example.ui.theme.LossRed
import com.example.ui.theme.SilverGray
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
fun StatementGeneratorDialog(
    user: User,
    transactions: List<InvestmentTransaction>,
    viewModel: InvestmentViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedPeriod by remember { mutableStateOf(StatementPeriod.LAST_30_DAYS) }
    var selectedFormat by remember { mutableStateOf(StatementFormat.PDF) }
    var recipientEmail by remember(user.username) { mutableStateOf(user.email) }
    var isWorking by remember { mutableStateOf(false) }
    var activeAction by remember { mutableStateOf<String?>(null) } // "email" | "share"
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var statusIsError by remember { mutableStateOf(false) }

    val generatedAtMs = remember(selectedPeriod, transactions.size, user.cashBalance) {
        System.currentTimeMillis()
    }
    val previewData = remember(user, transactions, selectedPeriod, generatedAtMs) {
        StatementRules.buildAccountStatementData(
            user = user,
            allTransactions = transactions,
            period = selectedPeriod,
            nowMs = generatedAtMs
        )
    }

    Dialog(
        onDismissRequest = { if (!isWorking) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 20.dp)
                .testTag("statement_generator_dialog"),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = DeepObsidian),
            border = BorderStroke(1.5.dp, EmeraldGreen.copy(alpha = 0.55f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(EmeraldGreen.copy(alpha = 0.16f))
                                .border(1.dp, EmeraldGreen.copy(alpha = 0.5f), RoundedCornerShape(12.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Description,
                                contentDescription = "Account Statement",
                                tint = EmeraldGreen,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Column {
                            Text(
                                text = "OFFICIAL STATEMENT",
                                color = EmeraldGreen,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 0.8.sp
                            )
                            Text(
                                text = "Generate & Export",
                                color = Color.White,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    IconButton(
                        onClick = onDismiss,
                        enabled = !isWorking,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("statement_close_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close Statement Generator",
                            tint = SilverGray
                        )
                    }
                }

                // Period selector chips
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "STATEMENT PERIOD",
                        color = SilverGray,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.6.sp
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        StatementPeriod.entries.forEach { period ->
                            val selected = selectedPeriod == period
                            Box(
                                modifier = Modifier
                                    .heightIn(min = 42.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(if (selected) EmeraldGreen else DarkSlateCard)
                                    .border(
                                        1.dp,
                                        if (selected) EmeraldGreen else BorderColor,
                                        RoundedCornerShape(50)
                                    )
                                    .clickable(enabled = !isWorking) {
                                        selectedPeriod = period
                                        statusMessage = null
                                    }
                                    .padding(horizontal = 14.dp, vertical = 10.dp)
                                    .testTag("statement_period_${period.name.lowercase(Locale.US)}"),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = period.shortLabel,
                                    color = if (selected) DeepObsidian else Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }

                // Format Selector (PDF vs XLS)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "FILE FORMAT",
                        color = SilverGray,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.6.sp
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        StatementFormat.entries.forEach { fmt ->
                            val selected = selectedFormat == fmt
                            val accent = if (fmt == StatementFormat.PDF) EmeraldGreen else ElectricBlue
                            Card(
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable(enabled = !isWorking) {
                                        selectedFormat = fmt
                                        statusMessage = null
                                    }
                                    .testTag("statement_format_${fmt.extension}"),
                                shape = RoundedCornerShape(14.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = if (selected) accent.copy(alpha = 0.14f) else DarkSlateCard
                                ),
                                border = BorderStroke(
                                    width = if (selected) 1.6.dp else 1.dp,
                                    color = if (selected) accent else BorderColor
                                )
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = if (fmt == StatementFormat.PDF) {
                                                Icons.Default.Description
                                            } else {
                                                Icons.Default.TableChart
                                            },
                                            contentDescription = fmt.label,
                                            tint = if (selected) accent else SilverGray,
                                            modifier = Modifier.size(22.dp)
                                        )
                                        if (selected) {
                                            Icon(
                                                imageVector = Icons.Default.CheckCircle,
                                                contentDescription = "Selected",
                                                tint = accent,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                    Text(
                                        text = fmt.label,
                                        color = Color.White,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = fmt.subtitle,
                                        color = SilverGray,
                                        fontSize = 10.5.sp,
                                        lineHeight = 14.sp,
                                        maxLines = 2
                                    )
                                }
                            }
                        }
                    }
                }

                // Live Statement & Official Zelox Stamp Preview
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
                    border = BorderStroke(1.dp, EmeraldGreen.copy(alpha = 0.35f))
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
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = previewData.fullName,
                                    color = Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "@${previewData.username} • ${previewData.rows.size} records",
                                    color = SilverGray,
                                    fontSize = 11.5.sp
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(EmeraldGreen.copy(alpha = 0.14f))
                                    .border(1.dp, EmeraldGreen.copy(alpha = 0.5f), RoundedCornerShape(50))
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = selectedFormat.extension.uppercase(Locale.US),
                                    color = EmeraldGreen,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            StatementMiniStat(
                                label = "DEPOSITS",
                                value = "$${String.format(Locale.US, "%,.2f", previewData.totalDepositsUsd)}",
                                color = EmeraldGreen,
                                modifier = Modifier.weight(1f)
                            )
                            StatementMiniStat(
                                label = "WITHDRAWN",
                                value = "$${String.format(Locale.US, "%,.2f", previewData.totalWithdrawalsUsd)}",
                                color = ElectricBlue,
                                modifier = Modifier.weight(1f)
                            )
                            StatementMiniStat(
                                label = "RETURNS",
                                value = "$${String.format(Locale.US, "%,.2f", previewData.totalReturnsUsd + previewData.totalRewardsUsd)}",
                                color = GoldAccent,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        HorizontalDivider(color = BorderColor.copy(alpha = 0.6f))

                        // Official Stamp Preview Row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Verified,
                                        contentDescription = "Official Zelox Stamp",
                                        tint = GoldAccent,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = "OFFICIAL ZELOX STAMP INCLUDED",
                                        color = GoldAccent,
                                        fontSize = 9.5.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        letterSpacing = 0.4.sp
                                    )
                                }
                                Text(
                                    text = "${previewData.stampDate} • ${previewData.stampTime}",
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace
                                )
                                Text(
                                    text = "Signed: ${previewData.authorizedSignature}",
                                    color = SilverGray,
                                    fontSize = 10.5.sp
                                )
                                Text(
                                    text = "ID: ${previewData.stampCode}",
                                    color = EmeraldGreen,
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            ZeloxSealMiniPreview(
                                dateText = previewData.stampDate,
                                modifier = Modifier.size(66.dp)
                            )
                        }
                    }
                }

                // Email input
                OutlinedTextField(
                    value = recipientEmail,
                    onValueChange = {
                        recipientEmail = it
                        if (statusIsError) statusMessage = null
                    },
                    label = { Text("Send Statement to Email", fontSize = 12.sp) },
                    placeholder = { Text("name@gmail.com", fontSize = 12.sp) },
                    singleLine = true,
                    enabled = !isWorking,
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Email,
                            contentDescription = "Email Address",
                            tint = EmeraldGreen
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("statement_email_input"),
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = EmeraldGreen,
                        unfocusedBorderColor = BorderColor,
                        focusedLabelColor = EmeraldGreen,
                        unfocusedLabelColor = SilverGray,
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White
                    )
                )

                // Feedback Banner
                if (!statusMessage.isNullOrBlank()) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = (if (statusIsError) LossRed else EmeraldGreen).copy(alpha = 0.14f)
                        ),
                        border = BorderStroke(
                            1.dp,
                            (if (statusIsError) LossRed else EmeraldGreen).copy(alpha = 0.5f)
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(
                                imageVector = if (statusIsError) Icons.Default.ErrorOutline else Icons.Default.CheckCircle,
                                contentDescription = null,
                                tint = if (statusIsError) LossRed else EmeraldGreen,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = statusMessage.orEmpty(),
                                color = Color.White,
                                fontSize = 11.5.sp,
                                lineHeight = 16.sp
                            )
                        }
                    }
                }

                // Actions: Email Statement & Save / Share File
                Button(
                    onClick = {
                        val cleanEmail = recipientEmail.trim()
                        if (!SyncronEmailRules.isValidEmail(cleanEmail)) {
                            statusIsError = true
                            statusMessage = "Please enter a valid email address (for example: name@gmail.com)."
                            return@Button
                        }
                        isWorking = true
                        activeAction = "email"
                        statusMessage = null
                        scope.launch {
                            val fileResult = runCatching {
                                StatementFileGenerator.generateStatementFile(context, previewData, selectedFormat)
                            }
                            if (fileResult.isFailure) {
                                isWorking = false
                                activeAction = null
                                statusIsError = true
                                statusMessage = "Could not build statement file: ${fileResult.exceptionOrNull()?.message ?: "unexpected error"}."
                                return@launch
                            }
                            val file = fileResult.getOrThrow()
                            val bytesBase64 = runCatching {
                                Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)
                            }.getOrElse {
                                isWorking = false
                                activeAction = null
                                statusIsError = true
                                statusMessage = "Could not read statement file for emailing."
                                return@launch
                            }

                            val req = AccountStatementEmailRequest(
                                toEmail = cleanEmail,
                                fullName = previewData.fullName,
                                format = selectedFormat,
                                fileName = file.name,
                                attachmentBase64 = bytesBase64,
                                periodLabel = "${previewData.period.label} (${previewData.periodRangeLabel})",
                                stampCode = previewData.stampCode,
                                generatedAt = "${previewData.stampDate} · ${previewData.stampTime}",
                                totalDepositsUsd = previewData.totalDepositsUsd,
                                totalWithdrawalsUsd = previewData.totalWithdrawalsUsd,
                                totalReturnsUsd = previewData.totalReturnsUsd,
                                totalRewardsUsd = previewData.totalRewardsUsd,
                                currentBalanceUsd = previewData.currentBalanceUsd,
                                transactionCount = previewData.rows.size
                            )

                            viewModel.sendAccountStatementEmail(req) { emailResult ->
                                isWorking = false
                                activeAction = null
                                if (emailResult.isSuccess) {
                                    statusIsError = false
                                    statusMessage = emailResult.getOrNull()
                                        ?: "Your ${selectedFormat.label} statement has been sent to $cleanEmail."
                                } else {
                                    statusIsError = true
                                    val err = emailResult.exceptionOrNull()?.message
                                        ?: "Could not send statement email right now."
                                    statusMessage = "$err You can tap Save / Share File below to export it right away."
                                }
                            }
                        }
                    },
                    enabled = !isWorking,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("statement_email_send_btn"),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = EmeraldGreen,
                        contentColor = DeepObsidian
                    )
                ) {
                    if (isWorking && activeAction == "email") {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            color = DeepObsidian,
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("PREPARING & EMAILING...", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
                    } else {
                        Icon(
                            imageVector = Icons.Default.Email,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "EMAIL ${selectedFormat.extension.uppercase(Locale.US)} STATEMENT",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }

                OutlinedButton(
                    onClick = {
                        isWorking = true
                        activeAction = "share"
                        statusMessage = null
                        scope.launch {
                            val fileResult = runCatching {
                                StatementFileGenerator.generateStatementFile(context, previewData, selectedFormat)
                            }
                            isWorking = false
                            activeAction = null
                            if (fileResult.isSuccess) {
                                val file = fileResult.getOrThrow()
                                runCatching {
                                    StatementFileGenerator.shareStatementFile(context, file, selectedFormat)
                                }.onFailure { err ->
                                    statusIsError = true
                                    statusMessage = "Saved file, but could not open share sheet: ${err.message}"
                                }.onSuccess {
                                    statusIsError = false
                                    statusMessage = "Ready to save or share ${file.name} with Official Zelox Stamp."
                                    Toast.makeText(context, "Generated ${file.name}", Toast.LENGTH_SHORT).show()
                                }
                            } else {
                                statusIsError = true
                                statusMessage = "Could not create statement file: ${fileResult.exceptionOrNull()?.message}"
                            }
                        }
                    },
                    enabled = !isWorking,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("statement_share_btn"),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.2.dp, ElectricBlue.copy(alpha = 0.7f)),
                    contentPadding = PaddingValues(horizontal = 12.dp)
                ) {
                    if (isWorking && activeAction == "share") {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            color = ElectricBlue,
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("GENERATING FILE...", color = ElectricBlue, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    } else {
                        Icon(
                            imageVector = Icons.Default.Share,
                            contentDescription = null,
                            tint = ElectricBlue,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "SAVE / SHARE ${selectedFormat.extension.uppercase(Locale.US)} FILE",
                            color = ElectricBlue,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StatementMiniStat(
    label: String,
    value: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(DeepObsidian.copy(alpha = 0.75f))
            .border(1.dp, BorderColor, RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = label,
            color = SilverGray,
            fontSize = 8.5.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            color = color,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.ExtraBold,
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ZeloxSealMiniPreview(
    dateText: String,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val r = size.minDimension / 2f - 2f
            val center = Offset(size.width / 2f, size.height / 2f)
            rotate(-10f, pivot = center) {
                drawCircle(
                    color = EmeraldGreen.copy(alpha = 0.14f),
                    radius = r,
                    center = center
                )
                drawCircle(
                    color = EmeraldGreen,
                    radius = r,
                    center = center,
                    style = Stroke(width = 2.dp.toPx())
                )
                drawCircle(
                    color = GoldAccent,
                    radius = r - 4.5.dp.toPx(),
                    center = center,
                    style = Stroke(
                        width = 1.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 4f), 0f)
                    )
                )
                // Mini signature flourish
                val sig = Path().apply {
                    moveTo(center.x - r * 0.42f, center.y + r * 0.25f)
                    cubicTo(
                        center.x - r * 0.18f, center.y + r * 0.05f,
                        center.x + r * 0.08f, center.y + r * 0.40f,
                        center.x + r * 0.42f, center.y + r * 0.18f
                    )
                }
                drawPath(
                    path = sig,
                    color = Color.White.copy(alpha = 0.9f),
                    style = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round)
                )
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "ZELOX",
                color = EmeraldGreen,
                fontSize = 8.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 0.6.sp
            )
            Text(
                text = "VERIFIED",
                color = Color.White,
                fontSize = 6.5.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}
