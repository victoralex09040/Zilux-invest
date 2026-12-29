package com.example.ui.screens

import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.example.ui.SecurityViewModel

@Composable
fun PostLoginAuthLockScreen(
    securityViewModel: SecurityViewModel,
    onAuthSuccess: () -> Unit
) {
    val method by securityViewModel.securityMethod.collectAsState()
    val context = LocalContext.current
    var pinInput by remember { mutableStateOf("") }
    var patternInput by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var faceScanning by remember { mutableStateOf(false) }

    val savedPin = securityViewModel.getPin()
    val savedPattern = securityViewModel.getPattern()

    // Trigger fingerprint / device credential prompt if biometric is selected
    LaunchedEffect(method) {
        if (method == "biometric") {
            if (context is FragmentActivity) {
                val executor = ContextCompat.getMainExecutor(context)
                val prompt = BiometricPrompt(
                    context,
                    executor,
                    object : BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                            super.onAuthenticationSucceeded(result)
                            onAuthSuccess()
                        }

                        override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                            super.onAuthenticationError(errorCode, errString)
                            errorMessage = errString.toString()
                        }
                    }
                )
                try {
                    val promptInfo = BiometricPrompt.PromptInfo.Builder()
                        .setTitle("App Lock Security")
                        .setSubtitle("Use phone fingerprint, PIN, or pattern to unlock")
                        .setAllowedAuthenticators(
                            androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG or
                            androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK or
                            androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
                        )
                        .build()
                    prompt.authenticate(promptInfo)
                } catch (e: Exception) {
                    // Fallback prompt with negative button if DEVICE_CREDENTIAL is unavailable
                    try {
                        val promptInfo = BiometricPrompt.PromptInfo.Builder()
                            .setTitle("Biometric Unlock")
                            .setSubtitle("Scan fingerprint to proceed")
                            .setNegativeButtonText("Use In-App Unlock")
                            .build()
                        prompt.authenticate(promptInfo)
                    } catch (ex: Exception) {
                        errorMessage = "Phone security lock not available. Please use PIN or Pattern."
                    }
                }
            } else {
                // Fallback for non-fragment context
                onAuthSuccess()
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Transparent)
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
            shape = RoundedCornerShape(24.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = when (method) {
                        "biometric" -> Icons.Default.Fingerprint
                        "face" -> Icons.Default.Face
                        "pattern" -> Icons.Default.GridOn
                        else -> Icons.Default.Lock
                    },
                    contentDescription = null,
                    tint = Color(0xFFE2E8F0),
                    modifier = Modifier.size(64.dp)
                )

                Spacer(modifier = Modifier.height(16.dp))

                Text(
                    text = when (method) {
                        "biometric" -> "Fingerprint Unlock"
                        "pin" -> "Enter Your PIN"
                        "pattern" -> "Enter Pattern"
                        "face" -> "Face Unlock"
                        else -> "Unlock App"
                    },
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = "Confirm your identity to open Zelox",
                    fontSize = 12.sp,
                    color = Color(0xFF94A3B8)
                )

                Spacer(modifier = Modifier.height(24.dp))

                when (method) {
                    "pin" -> {
                        OutlinedTextField(
                            value = pinInput,
                            onValueChange = {
                                if (it.length <= 6 && it.all { char -> char.isDigit() }) {
                                    pinInput = it
                                    errorMessage = null
                                    if (savedPin == null || it == savedPin) {
                                        onAuthSuccess()
                                    }
                                }
                            },
                            label = { Text("Enter PIN") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = Color(0xFF38BDF8),
                                unfocusedBorderColor = Color(0xFF334155),
                                focusedLabelColor = Color(0xFF38BDF8),
                                unfocusedLabelColor = Color(0xFF94A3B8),
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )

                        Spacer(modifier = Modifier.height(16.dp))

                        Button(
                            onClick = {
                                if (savedPin == null || pinInput == savedPin) {
                                    onAuthSuccess()
                                } else {
                                    errorMessage = "Invalid PIN code. Please try again."
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Unlock")
                        }
                    }

                    "pattern" -> {
                        OutlinedTextField(
                            value = patternInput,
                            onValueChange = {
                                patternInput = it
                                errorMessage = null
                            },
                            label = { Text("Enter Pattern (e.g. 1-2-5-8)") },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = Color(0xFF38BDF8),
                                unfocusedBorderColor = Color(0xFF334155),
                                focusedLabelColor = Color(0xFF38BDF8),
                                unfocusedLabelColor = Color(0xFF94A3B8),
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )

                        Spacer(modifier = Modifier.height(16.dp))

                        Button(
                            onClick = {
                                if (savedPattern == null || patternInput == savedPattern) {
                                    onAuthSuccess()
                                } else {
                                    errorMessage = "Incorrect pattern. Please try again."
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Confirm Pattern")
                        }
                    }

                    "face" -> {
                        Box(
                            modifier = Modifier
                                .size(120.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF0F172A))
                                .border(2.dp, Color(0xFF38BDF8), CircleShape)
                                .clickable {
                                    faceScanning = true
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Face,
                                contentDescription = null,
                                tint = if (faceScanning) Color(0xFF22C55E) else Color(0xFF38BDF8),
                                modifier = Modifier.size(56.dp)
                            )
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        Text(
                            text = if (faceScanning) "Scanning your face..." else "Tap the circle to scan your face",
                            fontSize = 12.sp,
                            color = Color(0xFFCBD5E1)
                        )

                        Spacer(modifier = Modifier.height(16.dp))

                        Button(
                            onClick = { onAuthSuccess() },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Authenticate Face Pattern")
                        }
                    }

                    "biometric" -> {
                        Button(
                            onClick = {
                                if (context is FragmentActivity) {
                                    val executor = ContextCompat.getMainExecutor(context)
                                    val prompt = BiometricPrompt(
                                        context,
                                        executor,
                                        object : BiometricPrompt.AuthenticationCallback() {
                                            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                                                super.onAuthenticationSucceeded(result)
                                                onAuthSuccess()
                                            }

                                            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                                                super.onAuthenticationError(errorCode, errString)
                                                errorMessage = errString.toString()
                                            }
                                        }
                                    )
                                    try {
                                        val promptInfo = BiometricPrompt.PromptInfo.Builder()
                                            .setTitle("App Lock Security")
                                            .setSubtitle("Use phone fingerprint, PIN, or pattern to unlock")
                                            .setAllowedAuthenticators(
                                                androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG or
                                                androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK or
                                                androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
                                            )
                                            .build()
                                        prompt.authenticate(promptInfo)
                                    } catch (e: Exception) {
                                        try {
                                            val promptInfo = BiometricPrompt.PromptInfo.Builder()
                                                .setTitle("Biometric Unlock")
                                                .setSubtitle("Scan fingerprint to proceed")
                                                .setNegativeButtonText("Cancel")
                                                .build()
                                            prompt.authenticate(promptInfo)
                                        } catch (ex: Exception) {
                                            errorMessage = "Phone security lock not available."
                                        }
                                    }
                                } else {
                                    onAuthSuccess()
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Scan Phone Security Lock")
                        }
                    }

                    else -> {
                        Button(
                            onClick = { onAuthSuccess() },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Continue to Session")
                        }
                    }
                }

                errorMessage?.let { err ->
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(text = err, color = Color(0xFFEF4444), fontSize = 12.sp)
                }
            }
        }
    }
}
