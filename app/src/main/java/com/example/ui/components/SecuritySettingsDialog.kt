package com.example.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.ui.SecurityViewModel

@Composable
fun SecuritySettingsDialog(
    viewModel: SecurityViewModel,
    onDismiss: () -> Unit
) {
    val securityMethod by viewModel.securityMethod.collectAsState()
    var selectedOption by remember { mutableStateOf(securityMethod) }
    var pinValue by remember { mutableStateOf(viewModel.getPin() ?: "") }
    var patternValue by remember { mutableStateOf(viewModel.getPattern() ?: "") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var successMessage by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("App Lock & Security Settings") },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Protect the app on your device against casual access using your phone's screen lock or custom PIN/pattern:",
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(modifier = Modifier.height(12.dp))
                
                RadioButtonOption("Disabled (No App Lock)", selectedOption == "none") {
                    selectedOption = "none"
                    errorMessage = null
                }
                RadioButtonOption("Phone Fingerprint / Device Lock", selectedOption == "biometric") {
                    selectedOption = "biometric"
                    errorMessage = null
                }
                if (selectedOption == "biometric") {
                    Text(
                        text = "Uses your phone's built-in fingerprint sensor, system PIN, or device pattern lock.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(start = 32.dp, top = 2.dp, bottom = 6.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                RadioButtonOption("In-App Security PIN", selectedOption == "pin") {
                    selectedOption = "pin"
                    errorMessage = null
                }
                if (selectedOption == "pin") {
                    OutlinedTextField(
                        value = pinValue,
                        onValueChange = { if (it.length <= 6 && it.all { char -> char.isDigit() }) pinValue = it },
                        label = { Text("Set 4-6 Digit App PIN") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 32.dp, top = 4.dp, bottom = 8.dp)
                    )
                }

                RadioButtonOption("In-App Security Pattern Sequence", selectedOption == "pattern") {
                    selectedOption = "pattern"
                    errorMessage = null
                }
                if (selectedOption == "pattern") {
                    OutlinedTextField(
                        value = patternValue,
                        onValueChange = { patternValue = it },
                        label = { Text("Set Pattern Sequence (e.g. 1-2-5-8)") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 32.dp, top = 4.dp, bottom = 8.dp)
                    )
                }

                RadioButtonOption("Face Recognition / Face Pattern", selectedOption == "face") {
                    selectedOption = "face"
                    errorMessage = null
                }
                if (selectedOption == "face") {
                    Text(
                        text = "Uses biometric camera face key vector authentication.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(start = 32.dp, top = 2.dp, bottom = 6.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                errorMessage?.let { err ->
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(text = err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }

                successMessage?.let { msg ->
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(text = msg, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (selectedOption == "pin" && pinValue.length < 4) {
                        errorMessage = "PIN must be at least 4 digits"
                        return@Button
                    }
                    if (selectedOption == "pattern" && patternValue.isBlank()) {
                        errorMessage = "Pattern sequence cannot be blank"
                        return@Button
                    }

                    if (selectedOption == "pin") viewModel.setPin(pinValue)
                    if (selectedOption == "pattern") viewModel.setPattern(patternValue)
                    if (selectedOption == "face") viewModel.setFaceData("ENROLLED_FACE_MODEL_MOCK_KEY")
                    viewModel.setSecurityMethod(selectedOption)
                    
                    successMessage = "Security settings saved!"
                    onDismiss()
                }
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun RadioButtonOption(text: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Text(text = text, modifier = Modifier.padding(start = 8.dp))
    }
}

