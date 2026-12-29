package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.User
import com.example.data.WithdrawalProfilePolicy
import com.example.ui.theme.BorderColor
import com.example.ui.theme.DarkGreyText
import com.example.ui.theme.DarkSlateCard
import com.example.ui.theme.DeepObsidian
import com.example.ui.theme.EmeraldGreen
import com.example.ui.theme.GoldAccent
import com.example.ui.theme.LossRed
import com.example.ui.theme.SilverGray

@Composable
fun MandatoryPayoutSetupOverlay(
    user: User,
    isSubmitting: Boolean,
    errorMessage: String?,
    onClearError: () -> Unit,
    onSignOut: () -> Unit,
    onSubmit: (
        fullName: String,
        bankName: String,
        accountNumber: String,
        withdrawalPin: String,
        confirmPin: String
    ) -> Unit,
    modifier: Modifier = Modifier,
    isNameLocked: Boolean = false,
    onDismiss: (() -> Unit)? = null
) {
    // Allow dismissing back to browse when launched on-demand via browse-first flow
    BackHandler(enabled = true) {
        onDismiss?.invoke()
    }

    val hasExistingPin = remember(user.withdrawalPin) {
        WithdrawalProfilePolicy.isValidWithdrawalPin(user.withdrawalPin)
    }

    var accountHolderName by rememberSaveable(user.username) {
        mutableStateOf(user.fullName)
    }
    LaunchedEffect(user.fullName, isNameLocked) {
        if (isNameLocked) {
            accountHolderName = user.fullName
        }
    }
    var nameMatchesBankConfirmed by rememberSaveable(user.username) {
        mutableStateOf(isNameLocked)
    }
    var selectedBankName by rememberSaveable(user.username) {
        mutableStateOf(user.boundBankName.orEmpty())
    }
    var bankAccountNumber by rememberSaveable(user.username) {
        mutableStateOf(user.boundBankAccount.orEmpty().filter { it.isDigit() }.take(10))
    }
    var withdrawalPin by rememberSaveable(user.username) {
        mutableStateOf("")
    }
    var confirmWithdrawalPin by rememberSaveable(user.username) {
        mutableStateOf("")
    }
    var showBankPickerModal by remember { mutableStateOf(false) }

    if (showBankPickerModal) {
        NigerianBankPickerDialog(
            selectedBankName = selectedBankName,
            onBankSelected = { chosenBank ->
                selectedBankName = chosenBank
                onClearError()
            },
            onDismissRequest = { showBankPickerModal = false }
        )
    }

    val normalizedName = WithdrawalProfilePolicy.normalizeAccountHolderName(accountHolderName)
    val isNameValid = isNameLocked || WithdrawalProfilePolicy.hasValidAccountHolderName(normalizedName)
    val isBankSelected = selectedBankName.isNotBlank()
    val isAccountValid = WithdrawalProfilePolicy.isValidNubanAccount(bankAccountNumber)
    val isPinValid = WithdrawalProfilePolicy.isValidWithdrawalPin(withdrawalPin)
    val pinsMatch = hasExistingPin || (withdrawalPin.isNotEmpty() && withdrawalPin == confirmWithdrawalPin)
    val isFormReady = isNameValid &&
        nameMatchesBankConfirmed &&
        isBankSelected &&
        isAccountValid &&
        isPinValid &&
        pinsMatch

    val blockingInteractionSource = remember { MutableInteractionSource() }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(DeepObsidian.copy(alpha = 0.94f))
            .clickable(
                interactionSource = blockingInteractionSource,
                indication = null,
                onClick = { }
            )
            .safeDrawingPadding()
            .imePadding()
            .testTag("mandatory_payout_setup_overlay"),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 560.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Top Banner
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
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(GoldAccent.copy(alpha = 0.16f))
                            .border(1.5.dp, GoldAccent.copy(alpha = 0.65f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = "Mandatory Payout Setup",
                            tint = GoldAccent,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Column {
                        Text(
                            text = "REQUIRED ACCOUNT SETUP",
                            color = GoldAccent,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 1.sp
                        )
                        Text(
                            text = "Set PIN, Bank & Bank Name",
                            color = Color.White,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Black
                        )
                    }
                }

                TextButton(
                    onClick = { onDismiss?.invoke() ?: onSignOut() },
                    enabled = !isSubmitting,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag(if (onDismiss != null) "forced_setup_not_now_btn" else "forced_setup_logout_btn")
                ) {
                    Text(
                        text = if (onDismiss != null) "Not Now" else "Sign Out",
                        color = SilverGray,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // Anti-Rejection Policy Notice
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = GoldAccent.copy(alpha = 0.10f)),
                border = BorderStroke(1.dp, GoldAccent.copy(alpha = 0.45f))
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = Icons.Default.Warning,
                        contentDescription = "Withdrawal Rejection Warning",
                        tint = GoldAccent,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "Before using your account, set your Withdrawal PIN and Bank Details, and update your Account Name to match your exact bank account holder name so payouts are not rejected.",
                        color = Color.White.copy(alpha = 0.92f),
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            // Section 1: Account Holder Name (Must match Bank Account)
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
                border = BorderStroke(1.dp, if (isNameValid && nameMatchesBankConfirmed) EmeraldGreen.copy(alpha = 0.5f) else BorderColor)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Person,
                            contentDescription = "Account Name",
                            tint = EmeraldGreen,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "1. ACCOUNT NAME (MUST MATCH BANK)",
                            color = EmeraldGreen,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.6.sp
                        )
                    }

                    Text(
                        text = if (isNameLocked) {
                            "Your name is locked after a withdrawal on your linked bank account. Contact customer service if you need it updated."
                        } else {
                            "Current saved name: ${user.fullName.ifBlank { "Not Set" }} — make sure this matches the exact name on your bank account."
                        },
                        color = if (isNameLocked) GoldAccent else SilverGray,
                        fontSize = 11.sp,
                        lineHeight = 15.sp
                    )

                    OutlinedTextField(
                        value = accountHolderName,
                        onValueChange = {
                            if (!isNameLocked) {
                                accountHolderName = it
                                nameMatchesBankConfirmed = false
                                onClearError()
                            }
                        },
                        enabled = !isNameLocked,
                        readOnly = isNameLocked,
                        label = {
                            Text(
                                if (isNameLocked) "Account Full Name (Locked)" else "Account Full Name (First & Last Name)",
                                fontSize = 11.sp
                            )
                        },
                        placeholder = { Text("e.g. Chinedu Okafor", fontSize = 12.sp, color = DarkGreyText) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("forced_setup_fullname_input"),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                        textStyle = TextStyle(color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            disabledTextColor = Color.White.copy(alpha = 0.85f),
                            focusedContainerColor = DeepObsidian,
                            unfocusedContainerColor = DeepObsidian,
                            disabledContainerColor = DeepObsidian.copy(alpha = 0.7f),
                            focusedBorderColor = EmeraldGreen,
                            unfocusedBorderColor = BorderColor,
                            disabledBorderColor = GoldAccent.copy(alpha = 0.5f),
                            focusedLabelColor = EmeraldGreen,
                            unfocusedLabelColor = SilverGray,
                            disabledLabelColor = GoldAccent
                        )
                    )

                    if (accountHolderName.isNotEmpty() && !isNameValid) {
                        Text(
                            text = "Enter both your first and last legal name (letters only, no numbers) matching your bank account.",
                            color = LossRed,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(10.dp))
                            .background(DeepObsidian.copy(alpha = 0.7f))
                            .border(
                                1.dp,
                                if (nameMatchesBankConfirmed) EmeraldGreen.copy(alpha = 0.6f) else BorderColor,
                                RoundedCornerShape(10.dp)
                            )
                            .clickable(enabled = isNameValid) {
                                nameMatchesBankConfirmed = !nameMatchesBankConfirmed
                                onClearError()
                            }
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                            .testTag("forced_setup_name_confirm_checkbox"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = nameMatchesBankConfirmed,
                            onCheckedChange = { checked ->
                                if (isNameValid) {
                                    nameMatchesBankConfirmed = checked
                                    onClearError()
                                }
                            },
                            enabled = isNameValid,
                            colors = CheckboxDefaults.colors(
                                checkedColor = EmeraldGreen,
                                uncheckedColor = SilverGray,
                                checkmarkColor = DeepObsidian
                            )
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (normalizedName.isNotBlank()) {
                                "I confirm \"$normalizedName\" matches the registered name on my bank account."
                            } else {
                                "I confirm this name matches the registered name on my bank account."
                            },
                            color = if (isNameValid) Color.White else SilverGray,
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // Section 2: Bank Details
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
                border = BorderStroke(1.dp, if (isBankSelected && isAccountValid) EmeraldGreen.copy(alpha = 0.5f) else BorderColor)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.AccountBalance,
                            contentDescription = "Bank Details",
                            tint = EmeraldGreen,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "2. BANK ACCOUNT DETAILS",
                            color = EmeraldGreen,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.6.sp
                        )
                    }

                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { showBankPickerModal = true }
                            .testTag("forced_setup_bank_picker_btn"),
                        colors = CardDefaults.cardColors(containerColor = DeepObsidian),
                        border = BorderStroke(1.dp, if (isBankSelected) EmeraldGreen else BorderColor),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "BANK / FINTECH PROVIDER",
                                    color = SilverGray,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = if (isBankSelected) selectedBankName else "Tap to choose bank (OPay, Kuda, GTBank, Zenith...)",
                                    color = if (isBankSelected) Color.White else DarkGreyText,
                                    fontSize = 12.sp,
                                    fontWeight = if (isBankSelected) FontWeight.Bold else FontWeight.Normal
                                )
                            }
                            Icon(
                                imageVector = Icons.Default.ArrowDropDown,
                                contentDescription = "Select Bank",
                                tint = GoldAccent,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }

                    OutlinedTextField(
                        value = bankAccountNumber,
                        onValueChange = { input ->
                            val digits = input.filter { it.isDigit() }
                            if (digits.length <= 10) {
                                bankAccountNumber = digits
                                onClearError()
                            }
                        },
                        label = { Text("10-Digit NUBAN Account Number", fontSize = 11.sp) },
                        placeholder = { Text("e.g. 0123456789", fontSize = 12.sp, color = DarkGreyText) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("forced_setup_account_num_input"),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        textStyle = TextStyle(
                            color = Color.White,
                            fontSize = 14.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold
                        ),
                        trailingIcon = {
                            if (isAccountValid) {
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = "Valid Account Number",
                                    tint = EmeraldGreen,
                                    modifier = Modifier.size(18.dp)
                                )
                            } else if (bankAccountNumber.isNotEmpty()) {
                                Text(
                                    text = "${bankAccountNumber.length}/10",
                                    color = SilverGray,
                                    fontSize = 10.sp,
                                    modifier = Modifier.padding(end = 8.dp)
                                )
                            }
                        },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedContainerColor = DeepObsidian,
                            unfocusedContainerColor = DeepObsidian,
                            focusedBorderColor = if (isAccountValid) EmeraldGreen else GoldAccent,
                            unfocusedBorderColor = if (isAccountValid) EmeraldGreen.copy(alpha = 0.6f) else BorderColor,
                            focusedLabelColor = EmeraldGreen,
                            unfocusedLabelColor = SilverGray
                        )
                    )

                    if (bankAccountNumber.isNotEmpty() && !isAccountValid) {
                        Text(
                            text = "Account number must be exactly 10 digits (${10 - bankAccountNumber.length} remaining).",
                            color = LossRed,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            // Section 3: Withdrawal Security PIN
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
                border = BorderStroke(1.dp, if (isPinValid && pinsMatch) EmeraldGreen.copy(alpha = 0.5f) else BorderColor)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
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
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = "Withdrawal PIN",
                                tint = EmeraldGreen,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "3. WITHDRAWAL SECURITY PIN",
                                color = EmeraldGreen,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 0.6.sp
                            )
                        }
                        if (hasExistingPin) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(EmeraldGreen.copy(alpha = 0.16f))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = "PIN SET",
                                    color = EmeraldGreen,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    Text(
                        text = if (hasExistingPin) {
                            "Enter your existing 4 to 6 digit Withdrawal PIN to authorize binding your bank details."
                        } else {
                            "Create a 4 to 6 digit numeric PIN used to authorize every withdrawal."
                        },
                        color = SilverGray,
                        fontSize = 11.sp,
                        lineHeight = 15.sp
                    )

                    OutlinedTextField(
                        value = withdrawalPin,
                        onValueChange = { input ->
                            if (input.length <= 6 && input.all { it.isDigit() }) {
                                withdrawalPin = input
                                onClearError()
                            }
                        },
                        label = {
                            Text(
                                if (hasExistingPin) "Current 4-6 Digit Withdrawal PIN" else "Create 4-6 Digit Withdrawal PIN",
                                fontSize = 11.sp
                            )
                        },
                        placeholder = { Text("e.g. 1234", fontSize = 12.sp, color = DarkGreyText) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("forced_setup_pin_input"),
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        textStyle = TextStyle(color = Color.White, fontSize = 13.sp, fontFamily = FontFamily.Monospace),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedContainerColor = DeepObsidian,
                            unfocusedContainerColor = DeepObsidian,
                            focusedBorderColor = EmeraldGreen,
                            unfocusedBorderColor = BorderColor,
                            focusedLabelColor = EmeraldGreen,
                            unfocusedLabelColor = SilverGray
                        )
                    )

                    if (!hasExistingPin) {
                        OutlinedTextField(
                            value = confirmWithdrawalPin,
                            onValueChange = { input ->
                                if (input.length <= 6 && input.all { it.isDigit() }) {
                                    confirmWithdrawalPin = input
                                    onClearError()
                                }
                            },
                            label = { Text("Confirm 4-6 Digit Withdrawal PIN", fontSize = 11.sp) },
                            placeholder = { Text("Re-enter PIN", fontSize = 12.sp, color = DarkGreyText) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("forced_setup_confirm_pin_input"),
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                            textStyle = TextStyle(color = Color.White, fontSize = 13.sp, fontFamily = FontFamily.Monospace),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White,
                                focusedContainerColor = DeepObsidian,
                                unfocusedContainerColor = DeepObsidian,
                                focusedBorderColor = EmeraldGreen,
                                unfocusedBorderColor = BorderColor,
                                focusedLabelColor = EmeraldGreen,
                                unfocusedLabelColor = SilverGray
                            )
                        )

                        if (withdrawalPin.isNotEmpty() || confirmWithdrawalPin.isNotEmpty()) {
                            val pinHint = when {
                                !isPinValid -> "Withdrawal PIN must be 4 to 6 digits."
                                confirmWithdrawalPin.isEmpty() -> "Confirm your PIN in the field above."
                                !pinsMatch -> "PIN confirmation does not match."
                                else -> "✓ PIN verified and matching."
                            }
                            Text(
                                text = pinHint,
                                color = if (isPinValid && pinsMatch) EmeraldGreen else LossRed,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            if (!errorMessage.isNullOrBlank()) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = LossRed.copy(alpha = 0.16f)),
                    border = BorderStroke(1.dp, LossRed.copy(alpha = 0.7f))
                ) {
                    Text(
                        text = errorMessage,
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 16.sp,
                        modifier = Modifier
                            .padding(12.dp)
                            .testTag("forced_setup_error_text")
                    )
                }
            }

            HorizontalDivider(color = BorderColor.copy(alpha = 0.5f))

            Button(
                onClick = {
                    onSubmit(
                        normalizedName,
                        selectedBankName.trim(),
                        bankAccountNumber.trim(),
                        withdrawalPin.trim(),
                        confirmWithdrawalPin.trim()
                    )
                },
                enabled = isFormReady && !isSubmitting,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 50.dp)
                    .testTag("forced_setup_submit_btn"),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = EmeraldGreen,
                    contentColor = DeepObsidian,
                    disabledContainerColor = DarkSlateCard,
                    disabledContentColor = SilverGray
                )
            ) {
                if (isSubmitting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = DeepObsidian,
                        strokeWidth = 2.dp
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "SAVING PAYOUT PROFILE...",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Black
                    )
                } else {
                    Text(
                        text = "SAVE DETAILS & UNLOCK ACCOUNT",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 0.5.sp
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}
