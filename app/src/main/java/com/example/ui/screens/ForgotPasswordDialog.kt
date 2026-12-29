package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.LockReset
import androidx.compose.material.icons.filled.MarkEmailRead
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.SupportAgent
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.EmailOtpConfig
import com.example.data.ForgotPasswordHelper
import com.example.ui.ForgotPasswordStep
import com.example.ui.ForgotPasswordUiState
import com.example.ui.face.FaceSignatureCodec
import com.example.ui.face.FaceVerificationMode
import com.example.ui.face.FaceVerificationScreen
import com.example.ui.theme.BorderColor
import com.example.ui.theme.DarkGreyText
import com.example.ui.theme.DarkSlateCard
import com.example.ui.theme.DeepObsidian
import com.example.ui.theme.EmeraldGreen
import com.example.ui.theme.GoldAccent
import com.example.ui.theme.LossRed
import com.example.ui.theme.SilverGray
import kotlinx.coroutines.delay

@Composable
fun ForgotPasswordDialog(
    state: ForgotPasswordUiState,
    onLookupUsername: (String) -> Unit,
    onVerifyFullName: (String) -> Unit,
    onVerifyOtp: (String) -> Unit,
    onResendOtp: () -> Unit,
    onSubmitNewPassword: (String, String) -> Unit,
    onBackStep: () -> Unit,
    onDismiss: () -> Unit,
    minFaceMatchThreshold: Float = FaceSignatureCodec.DEFAULT_MIN_MATCH_THRESHOLD,
    onFaceVerified: (Float) -> Unit = {},
    onContactTelegramSupport: () -> Unit = {}
) {
    if (!state.isOpen) return

    if (state.step == ForgotPasswordStep.VERIFY_FACE && !state.isLoading) {
        Dialog(
            onDismissRequest = onBackStep,
            properties = DialogProperties(
                dismissOnBackPress = true,
                dismissOnClickOutside = false,
                usePlatformDefaultWidth = false
            )
        ) {
            FaceVerificationScreen(
                mode = FaceVerificationMode.VERIFY,
                title = "Verify Face to Reset Password",
                subtitle = "Complete 2 quick live checks to verify @${state.username}.",
                expectedSignature = state.expectedFaceSignature,
                minMatchThreshold = minFaceMatchThreshold,
                isMandatoryEnrollment = false,
                onVerified = onFaceVerified,
                onCancel = onBackStep,
                onFallbackSupport = onContactTelegramSupport,
                fallbackSupportLabel = "Need help? Contact Support on Telegram"
            )
        }
        return
    }

    var usernameInput by remember(state.isOpen) { mutableStateOf(state.username) }
    var fullNameInput by remember(state.isOpen, state.username) { mutableStateOf("") }
    var otpInput by remember(state.isOpen, state.step, state.maskedEmail) { mutableStateOf("") }
    var newPasswordInput by remember(state.isOpen, state.step) { mutableStateOf("") }
    var confirmPasswordInput by remember(state.isOpen, state.step) { mutableStateOf("") }
    var newPasswordVisible by remember { mutableStateOf(false) }
    var confirmPasswordVisible by remember { mutableStateOf(false) }

    var remainingCooldownSeconds by remember(state.cooldownUntilMs) {
        mutableStateOf((((state.cooldownUntilMs - System.currentTimeMillis()).coerceAtLeast(0L) + 999L) / 1000L).toInt())
    }

    LaunchedEffect(state.cooldownUntilMs, state.step) {
        if (state.step != ForgotPasswordStep.VERIFY_OTP) return@LaunchedEffect
        while (true) {
            val secs = (((state.cooldownUntilMs - System.currentTimeMillis()).coerceAtLeast(0L) + 999L) / 1000L).toInt()
            remainingCooldownSeconds = secs
            if (secs <= 0) break
            delay(1000L)
        }
    }

    val stepNumber = when (state.step) {
        ForgotPasswordStep.ENTER_USERNAME -> 1
        ForgotPasswordStep.VERIFY_FULL_NAME, ForgotPasswordStep.VERIFY_FACE -> 2
        ForgotPasswordStep.VERIFY_OTP -> 3
        ForgotPasswordStep.SET_NEW_PASSWORD -> 4
    }

    val headerIcon = when (state.step) {
        ForgotPasswordStep.ENTER_USERNAME -> Icons.Default.Person
        ForgotPasswordStep.VERIFY_FULL_NAME, ForgotPasswordStep.VERIFY_FACE -> Icons.Default.Badge
        ForgotPasswordStep.VERIFY_OTP -> Icons.Default.MarkEmailRead
        ForgotPasswordStep.SET_NEW_PASSWORD -> Icons.Default.LockReset
    }

    val titleText = when (state.step) {
        ForgotPasswordStep.ENTER_USERNAME -> "FORGOT PASSWORD"
        ForgotPasswordStep.VERIFY_FULL_NAME -> "VERIFY FULL NAME"
        ForgotPasswordStep.VERIFY_FACE -> "VERIFYING FACE..."
        ForgotPasswordStep.VERIFY_OTP -> "VERIFY EMAIL OTP"
        ForgotPasswordStep.SET_NEW_PASSWORD -> "SET NEW PASSWORD"
    }

    val subtitleText = when (state.step) {
        ForgotPasswordStep.ENTER_USERNAME ->
            "Enter the username of your Zelox account to begin identity verification."
        ForgotPasswordStep.VERIFY_FULL_NAME ->
            "Confirm the Full Identification Name that was used when opening @${state.username}."
        ForgotPasswordStep.VERIFY_FACE ->
            "Face matched! Sending verification OTP for @${state.username}."
        ForgotPasswordStep.VERIFY_OTP ->
            "Check your email connected to this account — a 6-digit OTP has been sent."
        ForgotPasswordStep.SET_NEW_PASSWORD ->
            "Create a strong new password to protect @${state.username}."
    }

    val passwordCheck = remember(newPasswordInput) {
        ForgotPasswordHelper.evaluatePasswordStrength(newPasswordInput)
    }
    val passwordsMatch = newPasswordInput.isNotEmpty() && newPasswordInput == confirmPasswordInput

    Dialog(
        onDismissRequest = {
            if (!state.isLoading && !state.isResendingOtp) onDismiss()
        },
        properties = DialogProperties(
            dismissOnBackPress = !state.isLoading && !state.isResendingOtp,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false
        )
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 440.dp)
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .testTag("forgot_password_dialog"),
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = DarkSlateCard),
            border = BorderStroke(1.5.dp, EmeraldGreen.copy(alpha = 0.5f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = onBackStep,
                        enabled = !state.isLoading && !state.isResendingOtp,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("forgot_back_btn")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Previous step",
                            tint = SilverGray,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (state.step == ForgotPasswordStep.ENTER_USERNAME) "CLOSE" else "BACK",
                            color = SilverGray,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(GoldAccent.copy(alpha = 0.14f))
                            .border(1.dp, GoldAccent.copy(alpha = 0.45f), RoundedCornerShape(999.dp))
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = "STEP $stepNumber OF 4",
                            color = GoldAccent,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.6.sp
                        )
                    }
                }

                // Step progress bars
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    for (idx in 1..4) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(4.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(
                                    if (idx <= stepNumber) EmeraldGreen else BorderColor.copy(alpha = 0.7f)
                                )
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(EmeraldGreen.copy(alpha = 0.16f))
                        .border(1.5.dp, EmeraldGreen.copy(alpha = 0.5f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = headerIcon,
                        contentDescription = titleText,
                        tint = EmeraldGreen,
                        modifier = Modifier.size(26.dp)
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
                    lineHeight = 17.sp
                )

                if (!state.infoMessage.isNullOrBlank()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(EmeraldGreen.copy(alpha = 0.1f))
                            .border(1.dp, EmeraldGreen.copy(alpha = 0.3f), RoundedCornerShape(10.dp))
                            .padding(10.dp)
                    ) {
                        Text(
                            text = state.infoMessage,
                            color = Color.White,
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                if (!state.errorMessage.isNullOrBlank()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(LossRed.copy(alpha = 0.15f))
                            .border(1.dp, LossRed.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                            .padding(10.dp)
                    ) {
                        Text(
                            text = state.errorMessage,
                            color = LossRed,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            lineHeight = 16.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("forgot_error_banner")
                        )
                    }
                }

                when (state.step) {
                    ForgotPasswordStep.ENTER_USERNAME -> {
                        OutlinedTextField(
                            value = usernameInput,
                            onValueChange = { usernameInput = it },
                            label = { Text("Account Username", fontSize = 12.sp) },
                            placeholder = { Text("e.g. victor_trader", color = DarkGreyText, fontSize = 12.sp) },
                            singleLine = true,
                            leadingIcon = {
                                Icon(Icons.Default.Person, contentDescription = null, tint = DarkGreyText)
                            },
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Text,
                                imeAction = ImeAction.Done
                            ),
                            keyboardActions = KeyboardActions(
                                onDone = {
                                    if (!state.isLoading) onLookupUsername(usernameInput)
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
                                .testTag("forgot_username_input")
                        )

                        Button(
                            onClick = { onLookupUsername(usernameInput) },
                            enabled = usernameInput.isNotBlank() && !state.isLoading,
                            colors = ButtonDefaults.buttonColors(containerColor = EmeraldGreen),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("forgot_username_next_btn")
                        ) {
                            if (state.isLoading) {
                                CircularProgressIndicator(
                                    color = DeepObsidian,
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "LOCATING ACCOUNT...",
                                    color = DeepObsidian,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 12.sp
                                )
                            } else {
                                Text(
                                    text = "CONTINUE",
                                    color = DeepObsidian,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 13.sp,
                                    letterSpacing = 0.6.sp
                                )
                            }
                        }
                    }

                    ForgotPasswordStep.VERIFY_FULL_NAME -> {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(DeepObsidian)
                                .border(1.dp, BorderColor, RoundedCornerShape(10.dp))
                                .padding(horizontal = 14.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = "Account: @${state.username}",
                                color = GoldAccent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        OutlinedTextField(
                            value = fullNameInput,
                            onValueChange = { fullNameInput = it },
                            label = { Text("Full Identification Name", fontSize = 12.sp) },
                            placeholder = {
                                Text("Enter exact full name from registration", color = DarkGreyText, fontSize = 12.sp)
                            },
                            singleLine = true,
                            leadingIcon = {
                                Icon(Icons.Default.Badge, contentDescription = null, tint = DarkGreyText)
                            },
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Text,
                                imeAction = ImeAction.Done
                            ),
                            keyboardActions = KeyboardActions(
                                onDone = {
                                    if (!state.isLoading) onVerifyFullName(fullNameInput)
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
                                .testTag("forgot_fullname_input")
                        )

                        Button(
                            onClick = { onVerifyFullName(fullNameInput) },
                            enabled = fullNameInput.isNotBlank() && !state.isLoading,
                            colors = ButtonDefaults.buttonColors(containerColor = EmeraldGreen),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("forgot_fullname_verify_btn")
                        ) {
                            if (state.isLoading) {
                                CircularProgressIndicator(
                                    color = DeepObsidian,
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "VERIFYING & SENDING OTP...",
                                    color = DeepObsidian,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 12.sp
                                )
                            } else {
                                Text(
                                    text = "VERIFY & SEND OTP",
                                    color = DeepObsidian,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 13.sp,
                                    letterSpacing = 0.6.sp
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(4.dp))

                        OutlinedButton(
                            onClick = onContactTelegramSupport,
                            border = BorderStroke(1.dp, Color(0xFF38BDF8).copy(alpha = 0.65f)),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("forgot_telegram_support_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Default.SupportAgent,
                                contentDescription = "Contact support on Telegram",
                                tint = Color(0xFF38BDF8),
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "CAN'T MATCH NAME? TELEGRAM SUPPORT",
                                color = Color(0xFF38BDF8),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    ForgotPasswordStep.VERIFY_FACE -> {
                        Row(
                            modifier = Modifier.padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(
                                color = EmeraldGreen,
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp
                            )
                            Text(
                                text = "Sending email verification code...",
                                color = SilverGray,
                                fontSize = 12.sp
                            )
                        }
                    }

                    ForgotPasswordStep.VERIFY_OTP -> {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "Connected Email Address",
                                color = DarkGreyText,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(DeepObsidian)
                                    .border(1.dp, EmeraldGreen.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
                                    .padding(horizontal = 14.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    text = state.maskedEmail,
                                    color = EmeraldGreen,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace,
                                    modifier = Modifier.testTag("forgot_masked_email_text")
                                )
                            }
                        }

                        OutlinedTextField(
                            value = otpInput,
                            onValueChange = { raw ->
                                otpInput = raw.filter { it.isDigit() }.take(EmailOtpConfig.OTP_LENGTH)
                            },
                            label = { Text("6-Digit Email OTP", fontSize = 12.sp) },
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
                                    if (EmailOtpConfig.isValidOtpFormat(otpInput) && !state.isLoading && !state.isResendingOtp) {
                                        onVerifyOtp(otpInput)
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
                                .testTag("forgot_otp_input")
                        )

                        Text(
                            text = "Check your Inbox and Spam/Junk folder for the verification email.",
                            color = DarkGreyText,
                            fontSize = 10.sp,
                            textAlign = TextAlign.Center
                        )

                        Button(
                            onClick = { onVerifyOtp(otpInput) },
                            enabled = EmailOtpConfig.isValidOtpFormat(otpInput) && !state.isLoading && !state.isResendingOtp,
                            colors = ButtonDefaults.buttonColors(containerColor = EmeraldGreen),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("forgot_otp_verify_btn")
                        ) {
                            if (state.isLoading) {
                                CircularProgressIndicator(
                                    color = DeepObsidian,
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "VERIFYING OTP...",
                                    color = DeepObsidian,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 12.sp
                                )
                            } else {
                                Text(
                                    text = "VERIFY OTP",
                                    color = DeepObsidian,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 13.sp,
                                    letterSpacing = 0.6.sp
                                )
                            }
                        }

                        OutlinedButton(
                            onClick = onResendOtp,
                            enabled = remainingCooldownSeconds == 0 && !state.isLoading && !state.isResendingOtp,
                            border = BorderStroke(
                                1.dp,
                                if (remainingCooldownSeconds == 0) GoldAccent.copy(alpha = 0.7f) else BorderColor
                            ),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("forgot_otp_resend_btn")
                        ) {
                            if (state.isResendingOtp) {
                                CircularProgressIndicator(
                                    color = GoldAccent,
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Text(
                                    text = if (remainingCooldownSeconds > 0) {
                                        "RESEND OTP (${remainingCooldownSeconds}s)"
                                    } else {
                                        "RESEND OTP CODE"
                                    },
                                    color = if (remainingCooldownSeconds == 0) GoldAccent else DarkGreyText,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    ForgotPasswordStep.SET_NEW_PASSWORD -> {
                        OutlinedTextField(
                            value = newPasswordInput,
                            onValueChange = { newPasswordInput = it },
                            label = { Text("New Password", fontSize = 12.sp) },
                            placeholder = { Text("Minimum 8 characters", color = DarkGreyText, fontSize = 12.sp) },
                            singleLine = true,
                            visualTransformation = if (newPasswordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(
                                    onClick = { newPasswordVisible = !newPasswordVisible },
                                    modifier = Modifier.testTag("forgot_new_password_toggle")
                                ) {
                                    Icon(
                                        imageVector = if (newPasswordVisible) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                                        contentDescription = if (newPasswordVisible) "Hide password" else "Show password",
                                        tint = DarkGreyText
                                    )
                                }
                            },
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Password,
                                imeAction = ImeAction.Next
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
                                .testTag("forgot_new_password_input")
                        )

                        OutlinedTextField(
                            value = confirmPasswordInput,
                            onValueChange = { confirmPasswordInput = it },
                            label = { Text("Confirm New Password", fontSize = 12.sp) },
                            placeholder = { Text("Re-enter new password", color = DarkGreyText, fontSize = 12.sp) },
                            singleLine = true,
                            visualTransformation = if (confirmPasswordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(
                                    onClick = { confirmPasswordVisible = !confirmPasswordVisible },
                                    modifier = Modifier.testTag("forgot_confirm_password_toggle")
                                ) {
                                    Icon(
                                        imageVector = if (confirmPasswordVisible) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                                        contentDescription = if (confirmPasswordVisible) "Hide confirm password" else "Show confirm password",
                                        tint = DarkGreyText
                                    )
                                }
                            },
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Password,
                                imeAction = ImeAction.Done
                            ),
                            keyboardActions = KeyboardActions(
                                onDone = {
                                    if (!state.isLoading) onSubmitNewPassword(newPasswordInput, confirmPasswordInput)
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
                                .testTag("forgot_confirm_password_input")
                        )

                        PasswordProtectionRulesCard(
                            password = newPasswordInput,
                            confirmPassword = confirmPasswordInput,
                            testTag = "forgot_password_rules_box"
                        )

                        Button(
                            onClick = { onSubmitNewPassword(newPasswordInput, confirmPasswordInput) },
                            enabled = passwordCheck.isValid && passwordsMatch && !state.isLoading,
                            colors = ButtonDefaults.buttonColors(containerColor = EmeraldGreen),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("forgot_save_password_btn")
                        ) {
                            if (state.isLoading) {
                                CircularProgressIndicator(
                                    color = DeepObsidian,
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "UPDATING PASSWORD...",
                                    color = DeepObsidian,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 12.sp
                                )
                            } else {
                                Text(
                                    text = "UPDATE PASSWORD",
                                    color = DeepObsidian,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 13.sp,
                                    letterSpacing = 0.6.sp
                                )
                            }
                        }
                    }
                }

                OutlinedButton(
                    onClick = onDismiss,
                    enabled = !state.isLoading && !state.isResendingOtp,
                    border = BorderStroke(1.dp, BorderColor),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("forgot_cancel_btn")
                ) {
                    Text(
                        text = "CANCEL",
                        color = SilverGray,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
fun PasswordProtectionRulesCard(
    password: String,
    confirmPassword: String,
    modifier: Modifier = Modifier,
    testTag: String = "password_rules_box"
) {
    val passwordCheck = remember(password) {
        ForgotPasswordHelper.evaluatePasswordStrength(password)
    }
    val passwordsMatch = password.isNotEmpty() && password == confirmPassword

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(DeepObsidian)
            .border(1.dp, BorderColor, RoundedCornerShape(12.dp))
            .padding(12.dp)
            .testTag(testTag),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = "PASSWORD PROTECTION RULES",
            color = GoldAccent,
            fontSize = 10.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 0.6.sp
        )
        PasswordRequirementRow(
            label = "At least 8 characters",
            met = passwordCheck.hasMinLength
        )
        PasswordRequirementRow(
            label = "At least one uppercase letter (A-Z)",
            met = passwordCheck.hasUppercase
        )
        PasswordRequirementRow(
            label = "At least one lowercase letter (a-z)",
            met = passwordCheck.hasLowercase
        )
        PasswordRequirementRow(
            label = "At least one number (0-9)",
            met = passwordCheck.hasDigit
        )
        PasswordRequirementRow(
            label = "Special character (e.g. !@#$, optional)",
            met = passwordCheck.hasSpecialChar,
            isOptional = true
        )
        PasswordRequirementRow(
            label = "Passwords match",
            met = passwordsMatch
        )
    }
}

@Composable
private fun PasswordRequirementRow(
    label: String,
    met: Boolean,
    isOptional: Boolean = false
) {
    val tint = when {
        met -> EmeraldGreen
        isOptional -> SilverGray
        else -> DarkGreyText
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = if (met) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(14.dp)
        )
        Text(
            text = label,
            color = if (met) Color.White else tint,
            fontSize = 11.sp,
            fontWeight = if (met) FontWeight.SemiBold else FontWeight.Normal
        )
    }
}
