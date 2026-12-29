package com.example.ui.face

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FaceRetouchingNatural
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.SentimentSatisfiedAlt
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetector
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

private enum class ScanPhase {
    CONSENT,
    PERMISSION_DENIED,
    LIVENESS_COMMANDS,
    CAPTURING_PROFILE,
    SUCCESS,
    FAILED_MATCH
}

@Composable
fun FaceVerificationScreen(
    mode: FaceVerificationMode,
    title: String = if (mode == FaceVerificationMode.ENROLL) "Face Verification Setup" else "Verify Your Face",
    subtitle: String = if (mode == FaceVerificationMode.ENROLL) {
        "Complete this one-time live scan to protect withdrawals, PIN resets, and password recovery."
    } else {
        "Complete the 2 quick liveness checks below to confirm it's you."
    },
    expectedSignature: String? = null,
    minMatchThreshold: Float = FaceSignatureCodec.DEFAULT_MIN_MATCH_THRESHOLD,
    isMandatoryEnrollment: Boolean = false,
    onEnrolled: (signature: String) -> Unit = {},
    onVerified: (score: Float) -> Unit = {},
    onCancel: (() -> Unit)? = null,
    onSignOut: (() -> Unit)? = null,
    onFallbackSupport: (() -> Unit)? = null,
    fallbackSupportLabel: String? = null
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val safeThreshold = remember(minMatchThreshold) { FaceSignatureCodec.clampThreshold(minMatchThreshold) }
    val requiresMfnModel = mode == FaceVerificationMode.ENROLL || FaceSignatureCodec.isMobileFaceNet(expectedSignature)
    val effectiveThreshold = remember(safeThreshold, requiresMfnModel) {
        if (requiresMfnModel) FaceSignatureCodec.mfnThresholdFromAdminSetting(safeThreshold) else safeThreshold
    }
    val thresholdPct = remember(effectiveThreshold) { FaceSignatureCodec.similarityPercent(effectiveThreshold) }
    val coroutineScope = rememberCoroutineScope()
    var sessionKey by remember { mutableIntStateOf(0) }
    var mfnEmbedder by remember { mutableStateOf<MobileFaceNetEmbedder?>(null) }
    var mfnLoading by remember { mutableStateOf(requiresMfnModel) }
    var mfnLoadError by remember { mutableStateOf<String?>(null) }
    val isExtractingEmbedding = remember(sessionKey) { AtomicBoolean(false) }

    DisposableEffect(requiresMfnModel) {
        if (!requiresMfnModel) {
            mfnLoading = false
            mfnLoadError = null
            return@DisposableEffect onDispose {}
        }
        var cancelled = false
        mfnLoading = true
        mfnLoadError = null
        val job = coroutineScope.launch {
            val res = MobileFaceNetEmbedder.create(context)
            if (cancelled) {
                res.getOrNull()?.close()
                return@launch
            }
            res.onSuccess { embedder ->
                mfnEmbedder = embedder
                mfnLoading = false
            }.onFailure { err ->
                mfnLoadError = err.message ?: "Could not start the on-device AI face model."
                mfnLoading = false
            }
        }
        onDispose {
            cancelled = true
            job.cancel()
            mfnEmbedder?.close()
            mfnEmbedder = null
        }
    }

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    var commands by remember(mode, sessionKey) {
        mutableStateOf(
            if (mode == FaceVerificationMode.ENROLL) {
                LivenessCommandGenerator.forRegistration()
            } else {
                LivenessCommandGenerator.forVerification()
            }
        )
    }
    var currentCommandIndex by remember(sessionKey) { mutableIntStateOf(0) }
    var phase by remember {
        mutableStateOf(if (hasCameraPermission) ScanPhase.LIVENESS_COMMANDS else ScanPhase.CONSENT)
    }
    var statusMessage by remember(sessionKey) { mutableStateOf("Position your face inside the oval") }
    var faceReadyForGuide by remember(sessionKey) { mutableStateOf(false) }
    var capturedSamples by remember(sessionKey) { mutableStateOf<List<FloatArray>>(emptyList()) }
    var matchScore by remember(sessionKey) { mutableFloatStateOf(0f) }
    var failureReason by remember(sessionKey) { mutableStateOf("") }
    var enrolledSignatureToEmit by remember(sessionKey) { mutableStateOf("") }
    var verifiedScoreToEmit by remember(sessionKey) { mutableFloatStateOf(0f) }

    val blinkStateMachine = remember(sessionKey) { BlinkStateMachine() }
    val commandCooldownUntil = remember(sessionKey) { longArrayOf(0L) }
    val lastCapturedAt = remember(sessionKey) { longArrayOf(0L) }
    val sampleFramesNeeded = if (mode == FaceVerificationMode.ENROLL) {
        FaceSignatureCodec.REGISTRATION_SAMPLE_FRAMES
    } else {
        FaceSignatureCodec.VERIFICATION_SAMPLE_FRAMES
    }

    val currentPhaseRef by rememberUpdatedState(phase)
    val currentCommandsRef by rememberUpdatedState(commands)
    val currentCmdIdxRef by rememberUpdatedState(currentCommandIndex)
    val currentSamplesRef by rememberUpdatedState(capturedSamples)
    val expectedSignatureRef by rememberUpdatedState(expectedSignature)
    val thresholdRef by rememberUpdatedState(safeThreshold)
    val onEnrolledRef by rememberUpdatedState(onEnrolled)
    val onVerifiedRef by rememberUpdatedState(onVerified)

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        phase = if (granted) ScanPhase.LIVENESS_COMMANDS else ScanPhase.PERMISSION_DENIED
    }

    var isVoiceEnabled by remember { mutableStateOf(true) }
    val voiceGuide = remember(context) { FaceVoiceGuide(context) }

    DisposableEffect(voiceGuide) {
        onDispose {
            voiceGuide.release()
        }
    }

    // Automatically boost volume while scanner is active and restore it on mute/exit
    LaunchedEffect(phase, isVoiceEnabled) {
        val isActiveScanner = phase == ScanPhase.LIVENESS_COMMANDS ||
            phase == ScanPhase.CAPTURING_PROFILE ||
            phase == ScanPhase.SUCCESS ||
            phase == ScanPhase.FAILED_MATCH
        voiceGuide.applyBoostedVolume(enabled = isVoiceEnabled && isActiveScanner)
        if (!isVoiceEnabled) {
            voiceGuide.stop()
        }
    }

    // Speak every command immediately and auto-repeat every 4 seconds until completed or exited
    LaunchedEffect(phase, currentCommandIndex, sessionKey, isVoiceEnabled, mode) {
        if (!isVoiceEnabled) return@LaunchedEffect
        when (phase) {
            ScanPhase.LIVENESS_COMMANDS -> {
                val activeCmd = commands.getOrNull(currentCommandIndex) ?: return@LaunchedEffect
                val spoken = FaceVoiceScript.spokenPromptFor(activeCmd)
                while (true) {
                    voiceGuide.speak(spoken)
                    delay(FaceVoiceScript.REPEAT_INTERVAL_MS)
                }
            }
            ScanPhase.CAPTURING_PROFILE -> {
                voiceGuide.speak(FaceVoiceScript.CAPTURING_PROMPT)
            }
            ScanPhase.SUCCESS -> {
                val msg = if (mode == FaceVerificationMode.ENROLL) {
                    FaceVoiceScript.ENROLL_CHECKING_PROMPT
                } else {
                    FaceVoiceScript.VERIFY_SUCCESS_PROMPT
                }
                voiceGuide.speak(msg)
            }
            ScanPhase.FAILED_MATCH -> {
                voiceGuide.speak(FaceVoiceScript.FAILED_PROMPT)
            }
            else -> Unit
        }
    }

    // Emit success callback cleanly after a brief visual confirmation
    LaunchedEffect(phase, enrolledSignatureToEmit, verifiedScoreToEmit) {
        if (phase == ScanPhase.SUCCESS) {
            delay(950L)
            if (mode == FaceVerificationMode.ENROLL && enrolledSignatureToEmit.isNotBlank()) {
                onEnrolledRef(enrolledSignatureToEmit)
            } else if (mode == FaceVerificationMode.VERIFY) {
                onVerifiedRef(verifiedScoreToEmit)
            }
        }
    }

    BackHandler(enabled = true) {
        if (!isMandatoryEnrollment) {
            onCancel?.invoke()
        }
    }

    val resetSession = {
        blinkStateMachine.reset()
        sessionKey += 1
        phase = if (hasCameraPermission) ScanPhase.LIVENESS_COMMANDS else ScanPhase.CONSENT
    }

    val obsidianBg = Color(0xFF070C10)
    val cardBg = Color(0xFF101920)
    val emeraldAccent = Color(0xFF10B981)
    val emeraldGlow = Color(0xFF34D399)
    val amberAccent = Color(0xFFF59E0B)
    val dangerAccent = Color(0xFFEF4444)

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .testTag("face_verification_screen"),
        color = obsidianBg
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xFF0A141A), obsidianBg, Color(0xFF05080B))
                    )
                )
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 500.dp)
                    .align(Alignment.Center)
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Header bar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(emeraldAccent.copy(alpha = 0.14f))
                                .border(1.dp, emeraldAccent.copy(alpha = 0.35f), RoundedCornerShape(12.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Security,
                                contentDescription = "Face Verification Security",
                                tint = emeraldGlow,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                ),
                                maxLines = 1
                            )
                            Text(
                                text = if (mode == FaceVerificationMode.ENROLL) {
                                    "REQUIRED • 6 LIVENESS CHECKS"
                                } else {
                                    "QUICK CHECK • ${thresholdPct}%+ MATCH"
                                },
                                style = MaterialTheme.typography.labelSmall.copy(
                                    color = emeraldGlow,
                                    fontWeight = FontWeight.SemiBold,
                                    letterSpacing = 0.6.sp
                                )
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { isVoiceEnabled = !isVoiceEnabled },
                            modifier = Modifier.testTag("face_voice_toggle_button")
                        ) {
                            Icon(
                                imageVector = if (isVoiceEnabled) Icons.Default.VolumeUp else Icons.Default.VolumeOff,
                                contentDescription = if (isVoiceEnabled) "Mute voice guidance" else "Unmute voice guidance",
                                tint = if (isVoiceEnabled) emeraldGlow else Color(0xFF9CA3AF)
                            )
                        }
                        if (!isMandatoryEnrollment && onCancel != null) {
                            IconButton(
                                onClick = onCancel,
                                modifier = Modifier.testTag("face_cancel_icon_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Cancel face verification",
                                    tint = Color(0xFF9CA3AF)
                                )
                            }
                        } else if (isMandatoryEnrollment && onSignOut != null) {
                        TextButton(
                            onClick = onSignOut,
                            modifier = Modifier.testTag("face_sign_out_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Logout,
                                contentDescription = "Sign out",
                                tint = Color(0xFF9CA3AF),
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Sign Out",
                                color = Color(0xFFD1D5DB),
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                when (phase) {
                    ScanPhase.CONSENT -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .verticalScroll(rememberScrollState()),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(92.dp)
                                    .clip(CircleShape)
                                    .background(emeraldAccent.copy(alpha = 0.14f))
                                    .border(2.dp, emeraldAccent.copy(alpha = 0.45f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.FaceRetouchingNatural,
                                    contentDescription = "Camera consent illustration",
                                    tint = emeraldGlow,
                                    modifier = Modifier.size(46.dp)
                                )
                            }
                            Spacer(modifier = Modifier.height(22.dp))
                            Text(
                                text = title,
                                style = MaterialTheme.typography.headlineSmall.copy(
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold
                                ),
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    color = Color(0xFF9CA3AF),
                                    lineHeight = 20.sp
                                ),
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(22.dp))
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(cardBg)
                                    .border(1.dp, Color(0xFF1F2E38), RoundedCornerShape(18.dp))
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                ConsentPointRow(
                                    icon = Icons.Default.CameraAlt,
                                    tint = emeraldGlow,
                                    text = "Front camera access is used strictly during active liveness checks."
                                )
                                ConsentPointRow(
                                    icon = Icons.Default.Lock,
                                    tint = emeraldGlow,
                                    text = "No selfie photos or videos are saved. Only a compact numeric face signature is stored on your account."
                                )
                                ConsentPointRow(
                                    icon = Icons.Default.Security,
                                    tint = amberAccent,
                                    text = "Never required for normal login — only for withdrawals, PIN resets, and password recovery."
                                )
                            }
                            Spacer(modifier = Modifier.height(24.dp))
                            Button(
                                onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(52.dp)
                                    .testTag("face_grant_camera_button"),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = emeraldAccent,
                                    contentColor = Color(0xFF04140D)
                                )
                            ) {
                                Icon(
                                    imageVector = Icons.Default.CameraAlt,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Allow Camera & Start Scan",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp
                                )
                            }
                            if (onFallbackSupport != null && !fallbackSupportLabel.isNullOrBlank()) {
                                Spacer(modifier = Modifier.height(10.dp))
                                TextButton(
                                    onClick = onFallbackSupport,
                                    modifier = Modifier.testTag("face_consent_support_button")
                                ) {
                                    Text(
                                        text = fallbackSupportLabel,
                                        color = emeraldGlow,
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                }
                            }
                        }
                    }

                    ScanPhase.PERMISSION_DENIED -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(84.dp)
                                    .clip(CircleShape)
                                    .background(dangerAccent.copy(alpha = 0.14f))
                                    .border(1.5.dp, dangerAccent.copy(alpha = 0.5f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ErrorOutline,
                                    contentDescription = "Camera permission needed",
                                    tint = dangerAccent,
                                    modifier = Modifier.size(42.dp)
                                )
                            }
                            Spacer(modifier = Modifier.height(20.dp))
                            Text(
                                text = "Camera Access Required",
                                style = MaterialTheme.typography.titleLarge.copy(
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold
                                ),
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = "Please allow camera permission in Settings so Zelox can complete live facial verification.",
                                style = MaterialTheme.typography.bodyMedium.copy(color = Color(0xFF9CA3AF)),
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(24.dp))
                            Button(
                                onClick = {
                                    val intent = Intent(
                                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                        Uri.fromParts("package", context.packageName, null)
                                    )
                                    runCatching { context.startActivity(intent) }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                                    .testTag("face_open_settings_button"),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = emeraldAccent,
                                    contentColor = Color(0xFF04140D)
                                )
                            ) {
                                Text("Open App Settings", fontWeight = FontWeight.Bold)
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            OutlinedButton(
                                onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("face_retry_permission_button"),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Text("Try Again", color = Color.White)
                            }
                        }
                    }

                    else -> {
                        val totalSteps = commands.size + 1
                        val completedSteps = when (phase) {
                            ScanPhase.LIVENESS_COMMANDS -> currentCommandIndex
                            ScanPhase.CAPTURING_PROFILE -> commands.size
                            ScanPhase.SUCCESS -> totalSteps
                            else -> currentCommandIndex
                        }
                        val progressFraction by animateFloatAsState(
                            targetValue = (completedSteps.toFloat() / totalSteps.coerceAtLeast(1)).coerceIn(0f, 1f),
                            animationSpec = tween(durationMillis = 380),
                            label = "face_progress"
                        )

                        // Progress bar dots
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            commands.forEachIndexed { idx, _ ->
                                val active = phase == ScanPhase.LIVENESS_COMMANDS && idx == currentCommandIndex
                                val done = idx < currentCommandIndex ||
                                    phase == ScanPhase.CAPTURING_PROFILE ||
                                    phase == ScanPhase.SUCCESS
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(5.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(
                                            when {
                                                done -> emeraldAccent
                                                active -> emeraldGlow.copy(alpha = 0.65f)
                                                else -> Color(0xFF1F2D37)
                                            }
                                        )
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall.copy(
                                color = Color(0xFF9CA3AF),
                                textAlign = TextAlign.Center
                            ),
                            modifier = Modifier.padding(horizontal = 8.dp)
                        )

                        Spacer(modifier = Modifier.height(14.dp))

                        // Oval CameraX viewfinder
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f, fill = true),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .widthIn(max = 320.dp)
                                    .fillMaxWidth(0.88f)
                                    .aspectRatio(0.76f)
                                    .clip(RoundedCornerShape(28.dp))
                                    .background(Color(0xFF0C1318))
                                    .border(1.dp, Color(0xFF1D2D38), RoundedCornerShape(28.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                if (hasCameraPermission &&
                                    (phase == ScanPhase.LIVENESS_COMMANDS || phase == ScanPhase.CAPTURING_PROFILE)
                                ) {
                                    CameraXFacePreview(
                                        sessionKey = sessionKey,
                                        lifecycleOwner = lifecycleOwner,
                                        modifier = Modifier.fillMaxSize(),
                                        onFrameAnalyzed = { faceCount, primaryFace, frameBitmap, frameWidth, frameHeight ->
                                            val activePhase = currentPhaseRef
                                            if (activePhase != ScanPhase.LIVENESS_COMMANDS &&
                                                activePhase != ScanPhase.CAPTURING_PROFILE
                                            ) {
                                                frameBitmap?.recycle()
                                                return@CameraXFacePreview
                                            }

                                            when {
                                                faceCount == 0 || primaryFace == null -> {
                                                    faceReadyForGuide = false
                                                    statusMessage = "Position your face inside the oval"
                                                    frameBitmap?.recycle()
                                                    return@CameraXFacePreview
                                                }
                                                faceCount > 1 -> {
                                                    faceReadyForGuide = false
                                                    statusMessage = "Only one person should be visible"
                                                    frameBitmap?.recycle()
                                                    return@CameraXFacePreview
                                                }
                                                !FaceVerificationEngine.isFaceLargeEnough(primaryFace, frameWidth) -> {
                                                    faceReadyForGuide = false
                                                    statusMessage = "Move slightly closer to the camera"
                                                    frameBitmap?.recycle()
                                                    return@CameraXFacePreview
                                                }
                                                !FaceVerificationEngine.isFaceCentered(primaryFace, frameWidth, frameHeight) -> {
                                                    faceReadyForGuide = false
                                                    statusMessage = "Center your face inside the oval"
                                                    frameBitmap?.recycle()
                                                    return@CameraXFacePreview
                                                }
                                            }

                                            faceReadyForGuide = true

                                            if (activePhase == ScanPhase.LIVENESS_COMMANDS) {
                                                val cmdList = currentCommandsRef
                                                val idx = currentCmdIdxRef
                                                if (idx >= cmdList.size) {
                                                    frameBitmap?.recycle()
                                                    phase = ScanPhase.CAPTURING_PROFILE
                                                    return@CameraXFacePreview
                                                }
                                                val now = System.currentTimeMillis()
                                                if (now < commandCooldownUntil[0]) {
                                                    frameBitmap?.recycle()
                                                    return@CameraXFacePreview
                                                }
                                                val command = cmdList[idx]
                                                statusMessage = when (command) {
                                                    LivenessCommand.BLINK -> when (blinkStateMachine.phase) {
                                                        BlinkPhase.WAITING_FOR_OPEN -> "Open both eyes clearly"
                                                        BlinkPhase.WAITING_FOR_CLOSE -> "Now close both eyes"
                                                        BlinkPhase.WAITING_FOR_REOPEN -> "Open your eyes again"
                                                        BlinkPhase.COMPLETE -> "Blink confirmed"
                                                    }
                                                    else -> FaceVerificationEngine.formatPoseHint(command)
                                                }

                                                val passed = FaceVerificationEngine.evaluateCommand(
                                                    face = primaryFace,
                                                    command = command,
                                                    blinkStateMachine = blinkStateMachine
                                                )
                                                frameBitmap?.recycle()

                                                if (passed) {
                                                    commandCooldownUntil[0] = now + 520L
                                                    blinkStateMachine.reset()
                                                    if (idx + 1 < cmdList.size) {
                                                        currentCommandIndex = idx + 1
                                                        statusMessage = "Great! Next check..."
                                                    } else {
                                                        currentCommandIndex = cmdList.size
                                                        lastCapturedAt[0] = now
                                                        statusMessage = "Look straight ahead & hold still..."
                                                        phase = ScanPhase.CAPTURING_PROFILE
                                                    }
                                                }
                                            } else if (activePhase == ScanPhase.CAPTURING_PROFILE) {
                                                val now = System.currentTimeMillis()
                                                if (!FaceVerificationEngine.isFrontalCaptureReady(primaryFace, frameWidth)) {
                                                    statusMessage = "Look straight ahead with eyes open"
                                                    frameBitmap?.recycle()
                                                    return@CameraXFacePreview
                                                }
                                                if (now - lastCapturedAt[0] < 240L) {
                                                    frameBitmap?.recycle()
                                                    return@CameraXFacePreview
                                                }
                                                val useMfn = mode == FaceVerificationMode.ENROLL ||
                                                    FaceSignatureCodec.isMobileFaceNet(expectedSignatureRef)

                                                val handleSignature: (FloatArray?) -> Unit = { sig ->
                                                    if (sig == null || sig.isEmpty()) {
                                                        statusMessage = "Hold steady — clear lighting helps"
                                                    } else if (currentPhaseRef == ScanPhase.CAPTURING_PROFILE) {
                                                        lastCapturedAt[0] = System.currentTimeMillis()
                                                        val nextSamples = currentSamplesRef + sig
                                                        capturedSamples = nextSamples
                                                        statusMessage = "Capturing profile (${nextSamples.size}/$sampleFramesNeeded)..."

                                                        if (nextSamples.size >= sampleFramesNeeded) {
                                                            val averaged = FaceSignatureCodec.average(nextSamples)
                                                            if (averaged == null) {
                                                                failureReason = "Unable to capture a clean face profile. Please try in brighter lighting."
                                                                phase = ScanPhase.FAILED_MATCH
                                                            } else if (mode == FaceVerificationMode.ENROLL) {
                                                                val encoded = if (useMfn) {
                                                                    FaceSignatureCodec.encodeMobileFaceNet(averaged)
                                                                } else {
                                                                    FaceSignatureCodec.encode(averaged)
                                                                }
                                                                if (encoded.isBlank()) {
                                                                    failureReason = "Failed to encode face profile. Please retry."
                                                                    phase = ScanPhase.FAILED_MATCH
                                                                } else {
                                                                    enrolledSignatureToEmit = encoded
                                                                    phase = ScanPhase.SUCCESS
                                                                }
                                                            } else {
                                                                val (decision, score) = FaceSignatureCodec.evaluateMatch(
                                                                    storedEncoded = expectedSignatureRef,
                                                                    liveVector = averaged,
                                                                    minThreshold = thresholdRef
                                                                )
                                                                matchScore = score
                                                                val pct = FaceSignatureCodec.similarityPercent(score)
                                                                val appliedThreshold = if (FaceSignatureCodec.isMobileFaceNet(expectedSignatureRef)) {
                                                                    FaceSignatureCodec.mfnThresholdFromAdminSetting(thresholdRef)
                                                                } else {
                                                                    thresholdRef
                                                                }
                                                                val reqPct = FaceSignatureCodec.similarityPercent(appliedThreshold)
                                                                when (decision) {
                                                                    FaceMatchDecision.ACCEPTED -> {
                                                                        verifiedScoreToEmit = score
                                                                        phase = ScanPhase.SUCCESS
                                                                    }
                                                                    FaceMatchDecision.REJECTED -> {
                                                                        failureReason = "Face match was $pct% — minimum required is $reqPct%."
                                                                        phase = ScanPhase.FAILED_MATCH
                                                                    }
                                                                    FaceMatchDecision.INVALID_SIGNATURE -> {
                                                                        failureReason = "Stored face profile needs to be re-registered by an admin."
                                                                        phase = ScanPhase.FAILED_MATCH
                                                                    }
                                                                }
                                                            }
                                                        }
                                                    }
                                                }

                                                if (useMfn) {
                                                    val activeEmbedder = mfnEmbedder
                                                    if (activeEmbedder == null) {
                                                        frameBitmap?.recycle()
                                                        if (mfnLoadError != null) {
                                                            failureReason = "On-device AI face scanner failed to load (${mfnLoadError}). Ensure Google Play services is updated and try again."
                                                            phase = ScanPhase.FAILED_MATCH
                                                        } else {
                                                            statusMessage = if (mfnLoading) "Loading AI face model..." else "Preparing face scanner..."
                                                        }
                                                        return@CameraXFacePreview
                                                    }
                                                    if (frameBitmap == null) {
                                                        statusMessage = "Hold steady — clear lighting helps"
                                                        return@CameraXFacePreview
                                                    }
                                                    if (!isExtractingEmbedding.compareAndSet(false, true)) {
                                                        frameBitmap.recycle()
                                                        return@CameraXFacePreview
                                                    }
                                                    coroutineScope.launch {
                                                        val embedding = try {
                                                            activeEmbedder.extractEmbedding(primaryFace, frameBitmap)
                                                        } finally {
                                                            if (!frameBitmap.isRecycled) frameBitmap.recycle()
                                                            isExtractingEmbedding.set(false)
                                                        }
                                                        handleSignature(embedding)
                                                    }
                                                } else {
                                                    val sig = if (frameBitmap != null) {
                                                        FaceVerificationEngine.extractFaceSignature(primaryFace, frameBitmap)
                                                    } else {
                                                        null
                                                    }
                                                    frameBitmap?.recycle()
                                                    handleSignature(sig)
                                                }
                                            }
                                        }
                                    )
                                }

                                // Translucent mask + oval ring overlay
                                val ringColor = when (phase) {
                                    ScanPhase.SUCCESS -> emeraldAccent
                                    ScanPhase.FAILED_MATCH -> dangerAccent
                                    else -> if (faceReadyForGuide) emeraldGlow else Color(0xFF4B5563)
                                }
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    val ovalW = size.width * 0.72f
                                    val ovalH = size.height * 0.70f
                                    val ovalLeft = (size.width - ovalW) / 2f
                                    val ovalTop = (size.height - ovalH) / 2f
                                    val maskPath = Path().apply {
                                        fillType = PathFillType.EvenOdd
                                        addRect(androidx.compose.ui.geometry.Rect(0f, 0f, size.width, size.height))
                                        addOval(
                                            androidx.compose.ui.geometry.Rect(
                                                ovalLeft,
                                                ovalTop,
                                                ovalLeft + ovalW,
                                                ovalTop + ovalH
                                            )
                                        )
                                    }
                                    drawPath(maskPath, Color(0xA605090C))
                                    drawOval(
                                        color = ringColor.copy(alpha = 0.45f),
                                        topLeft = Offset(ovalLeft, ovalTop),
                                        size = Size(ovalW, ovalH),
                                        style = Stroke(width = 3.dp.toPx())
                                    )
                                    drawArc(
                                        color = if (phase == ScanPhase.FAILED_MATCH) dangerAccent else emeraldAccent,
                                        startAngle = -90f,
                                        sweepAngle = 360f * progressFraction,
                                        useCenter = false,
                                        topLeft = Offset(ovalLeft - 3.dp.toPx(), ovalTop - 3.dp.toPx()),
                                        size = Size(ovalW + 6.dp.toPx(), ovalH + 6.dp.toPx()),
                                        style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
                                    )
                                }

                                // Center status overlays for Success / Failed states
                                if (phase == ScanPhase.SUCCESS) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(Color(0xD904140D)),
                                        verticalArrangement = Arrangement.Center,
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.CheckCircle,
                                            contentDescription = "Face verification succeeded",
                                            tint = emeraldGlow,
                                            modifier = Modifier.size(64.dp)
                                        )
                                        Spacer(modifier = Modifier.height(12.dp))
                                        Text(
                                            text = if (mode == FaceVerificationMode.ENROLL) {
                                                "Checking Face Profile..."
                                            } else {
                                                "Match Confirmed (${FaceSignatureCodec.similarityPercent(verifiedScoreToEmit)}%)"
                                            },
                                            style = MaterialTheme.typography.titleMedium.copy(
                                                color = Color.White,
                                                fontWeight = FontWeight.Bold
                                            )
                                        )
                                    }
                                } else if (phase == ScanPhase.FAILED_MATCH) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(Color(0xD91A0A0A))
                                            .padding(20.dp),
                                        verticalArrangement = Arrangement.Center,
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.ErrorOutline,
                                            contentDescription = "Face verification failed",
                                            tint = dangerAccent,
                                            modifier = Modifier.size(56.dp)
                                        )
                                        Spacer(modifier = Modifier.height(10.dp))
                                        Text(
                                            text = "Verification Failed",
                                            style = MaterialTheme.typography.titleMedium.copy(
                                                color = Color.White,
                                                fontWeight = FontWeight.Bold
                                            )
                                        )
                                        Spacer(modifier = Modifier.height(6.dp))
                                        Text(
                                            text = failureReason,
                                            style = MaterialTheme.typography.bodySmall.copy(
                                                color = Color(0xFFFCA5A5),
                                                textAlign = TextAlign.Center
                                            )
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        // Active command instruction card
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(20.dp))
                                .background(cardBg)
                                .border(1.dp, Color(0xFF1E2D38), RoundedCornerShape(20.dp))
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            when (phase) {
                                ScanPhase.LIVENESS_COMMANDS -> {
                                    val cmd = commands.getOrNull(currentCommandIndex) ?: commands.last()
                                    AnimatedContent(
                                        targetState = currentCommandIndex to cmd,
                                        label = "command_transition"
                                    ) { (idx, activeCmd) ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            AnimatedFaceGuideEmoji(
                                                command = activeCmd,
                                                size = 76.dp,
                                                accentColor = emeraldAccent,
                                                glowColor = emeraldGlow,
                                                modifier = Modifier.testTag("face_guide_emoji_${activeCmd.code}")
                                            )
                                            Spacer(modifier = Modifier.width(12.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "Step ${idx + 1} of ${commands.size} • ${activeCmd.shortLabel}",
                                                    style = MaterialTheme.typography.labelSmall.copy(
                                                        color = emeraldGlow,
                                                        fontWeight = FontWeight.Bold
                                                    )
                                                )
                                                Text(
                                                    text = activeCmd.instruction,
                                                    style = MaterialTheme.typography.titleSmall.copy(
                                                        color = Color.White,
                                                        fontWeight = FontWeight.SemiBold
                                                    )
                                                )
                                                if (isVoiceEnabled) {
                                                    Spacer(modifier = Modifier.height(2.dp))
                                                    Text(
                                                        text = "Voice guide repeating every 4s",
                                                        style = MaterialTheme.typography.labelSmall.copy(
                                                            color = Color(0xFF9CA3AF),
                                                            fontSize = 10.sp
                                                        )
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = statusMessage,
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            color = if (faceReadyForGuide) Color(0xFFD1FAE5) else amberAccent
                                        ),
                                        textAlign = TextAlign.Center
                                    )
                                }

                                ScanPhase.CAPTURING_PROFILE -> {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center
                                    ) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(20.dp),
                                            color = emeraldGlow,
                                            strokeWidth = 2.5.dp
                                        )
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Text(
                                            text = if (mode == FaceVerificationMode.ENROLL) {
                                                "Saving Face Profile (${capturedSamples.size}/$sampleFramesNeeded)"
                                            } else {
                                                "Matching Your Face (${capturedSamples.size}/$sampleFramesNeeded)"
                                            },
                                            style = MaterialTheme.typography.titleSmall.copy(
                                                color = Color.White,
                                                fontWeight = FontWeight.Bold
                                            )
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = statusMessage,
                                        style = MaterialTheme.typography.bodySmall.copy(color = Color(0xFF9CA3AF)),
                                        textAlign = TextAlign.Center
                                    )
                                }

                                ScanPhase.SUCCESS -> {
                                    Text(
                                        text = if (mode == FaceVerificationMode.ENROLL) {
                                            "Cross-referencing your face profile with existing accounts..."
                                        } else {
                                            "Identity confirmed at ${FaceSignatureCodec.similarityPercent(verifiedScoreToEmit)}% match. Continuing..."
                                        },
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            color = emeraldGlow,
                                            fontWeight = FontWeight.SemiBold
                                        ),
                                        textAlign = TextAlign.Center
                                    )
                                }

                                ScanPhase.FAILED_MATCH -> {
                                    Button(
                                        onClick = resetSession,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("face_retry_scan_button"),
                                        shape = RoundedCornerShape(12.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = emeraldAccent,
                                            contentColor = Color(0xFF04140D)
                                        )
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Refresh,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Try Again", fontWeight = FontWeight.Bold)
                                    }
                                    if (onFallbackSupport != null && !fallbackSupportLabel.isNullOrBlank()) {
                                        Spacer(modifier = Modifier.height(6.dp))
                                        TextButton(
                                            onClick = onFallbackSupport,
                                            modifier = Modifier.testTag("face_failed_support_button")
                                        ) {
                                            Text(
                                                text = fallbackSupportLabel,
                                                color = emeraldGlow,
                                                style = MaterialTheme.typography.labelLarge
                                            )
                                        }
                                    }
                                }

                                else -> Unit
                            }
                        }

                        if (!isMandatoryEnrollment && onCancel != null && phase != ScanPhase.SUCCESS) {
                            Spacer(modifier = Modifier.height(6.dp))
                            TextButton(
                                onClick = onCancel,
                                modifier = Modifier.testTag("face_cancel_bottom_button")
                            ) {
                                Text("Cancel", color = Color(0xFF9CA3AF))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ConsentPointRow(
    icon: ImageVector,
    tint: Color,
    text: String
) {
    Row(verticalAlignment = Alignment.Top) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier
                .padding(top = 2.dp)
                .size(18.dp)
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall.copy(
                color = Color(0xFFD1D5DB),
                lineHeight = 18.sp
            )
        )
    }
}

private fun commandIcon(command: LivenessCommand): ImageVector = when (command) {
    // Preview is mirrored on front camera, so turning left visually points left
    LivenessCommand.LOOK_LEFT -> Icons.AutoMirrored.Filled.ArrowBack
    LivenessCommand.LOOK_RIGHT -> Icons.AutoMirrored.Filled.ArrowForward
    LivenessCommand.LOOK_UP -> Icons.Default.ArrowUpward
    LivenessCommand.LOOK_DOWN -> Icons.Default.ArrowDownward
    LivenessCommand.BLINK -> Icons.Default.Visibility
    LivenessCommand.OPEN_MOUTH -> Icons.Default.SentimentSatisfiedAlt
}

@Composable
private fun CameraXFacePreview(
    sessionKey: Int,
    lifecycleOwner: androidx.lifecycle.LifecycleOwner,
    modifier: Modifier = Modifier,
    onFrameAnalyzed: (
        faceCount: Int,
        primaryFace: com.google.mlkit.vision.face.Face?,
        frameBitmap: android.graphics.Bitmap?,
        frameWidth: Int,
        frameHeight: Int
    ) -> Unit
) {
    val context = LocalContext.current
    val callbackRef by rememberUpdatedState(onFrameAnalyzed)
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    val executor = remember { Executors.newSingleThreadExecutor() }
    val detector: FaceDetector = remember { FaceVerificationEngine.createDetector() }
    val isBusy = remember { AtomicBoolean(false) }

    DisposableEffect(sessionKey, lifecycleOwner) {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        val mainExecutor = ContextCompat.getMainExecutor(context)
        var boundProvider: ProcessCameraProvider? = null

        val bindRunnable = Runnable {
            runCatching {
                val provider = cameraProviderFuture.get()
                boundProvider = provider
                val preview = Preview.Builder().build().also {
                    it.surfaceProvider = previewView.surfaceProvider
                }
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                analysis.setAnalyzer(executor) { imageProxy: ImageProxy ->
                    if (!isBusy.compareAndSet(false, true)) {
                        imageProxy.close()
                        return@setAnalyzer
                    }
                    val uprightBitmap = FaceVerificationEngine.imageProxyToUprightBitmap(imageProxy)
                    if (uprightBitmap == null) {
                        imageProxy.close()
                        isBusy.set(false)
                        return@setAnalyzer
                    }
                    val inputImage = InputImage.fromBitmap(uprightBitmap, 0)
                    val frameW = uprightBitmap.width
                    val frameH = uprightBitmap.height
                    detector.process(inputImage)
                        .addOnSuccessListener { faces ->
                            val primary = faces.maxByOrNull { it.boundingBox.width() * it.boundingBox.height() }
                            callbackRef(faces.size, primary, uprightBitmap, frameW, frameH)
                        }
                        .addOnFailureListener {
                            uprightBitmap.recycle()
                        }
                        .addOnCompleteListener {
                            imageProxy.close()
                            isBusy.set(false)
                        }
                }
                provider.unbindAll()
                provider.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_FRONT_CAMERA,
                    preview,
                    analysis
                )
            }
        }
        cameraProviderFuture.addListener(bindRunnable, mainExecutor)

        onDispose {
            runCatching { boundProvider?.unbindAll() }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { detector.close() }
            runCatching { executor.shutdown() }
        }
    }

    AndroidView(
        factory = { previewView },
        modifier = modifier
    )
}

@Composable
fun DuplicateFaceFraudOverlay(
    notice: FraudBanNotice,
    onBackToLogin: () -> Unit
) {
    BackHandler(enabled = true) { /* User must acknowledge warning */ }

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .testTag("duplicate_face_fraud_overlay"),
        color = Color(0xFF0A0607)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xFF2B0B0E), Color(0xFF0D0607), Color(0xFF070405))
                    )
                )
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 460.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color(0xFF160B0D))
                    .border(1.5.dp, Color(0xFFEF4444).copy(alpha = 0.7f), RoundedCornerShape(24.dp))
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(76.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFEF4444).copy(alpha = 0.16f))
                        .border(2.dp, Color(0xFFEF4444), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.ErrorOutline,
                        contentDescription = "Duplicate face fraud warning",
                        tint = Color(0xFFEF4444),
                        modifier = Modifier.size(40.dp)
                    )
                }

                Text(
                    text = "DUPLICATE ACCOUNT DETECTED",
                    color = Color(0xFFFCA5A5),
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.sp
                    ),
                    textAlign = TextAlign.Center
                )

                Text(
                    text = "Do Not Commit Fraud",
                    color = Color.White,
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontWeight = FontWeight.ExtraBold
                    ),
                    textAlign = TextAlign.Center
                )

                Text(
                    text = notice.message,
                    color = Color(0xFFE5E7EB),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        lineHeight = 20.sp
                    ),
                    textAlign = TextAlign.Center
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFF220E11))
                        .border(1.dp, Color(0xFFEF4444).copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Deleted Account: @${notice.deletedUsername}",
                        color = Color(0xFFFCA5A5),
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold)
                    )
                    Text(
                        text = "Banned Email: ${notice.bannedEmail}",
                        color = Color(0xFFFCA5A5),
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold)
                    )
                    Text(
                        text = "Existing Match: ${notice.matchedMaskedAccount} (${notice.matchPercent}%)",
                        color = Color(0xFFFDE68A),
                        style = MaterialTheme.typography.labelMedium
                    )
                }

                Button(
                    onClick = onBackToLogin,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("fraud_ban_back_to_login_btn"),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFEF4444),
                        contentColor = Color.White
                    )
                ) {
                    Text("LOG INTO EXISTING ACCOUNT", fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
fun DuplicateFaceReviewOverlay(
    notice: DuplicateFaceReviewNotice,
    onContinueToApp: () -> Unit,
    onSignOut: () -> Unit
) {
    BackHandler(enabled = true) { onContinueToApp() }

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .testTag("duplicate_face_review_overlay"),
        color = Color(0xFF070C10)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xFF1F1A0B), Color(0xFF0C1014), Color(0xFF070A0D))
                    )
                )
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 460.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color(0xFF12181E))
                    .border(1.5.dp, Color(0xFFF59E0B).copy(alpha = 0.65f), RoundedCornerShape(24.dp))
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFF59E0B).copy(alpha = 0.16f))
                        .border(2.dp, Color(0xFFF59E0B), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Security,
                        contentDescription = "Face review notice",
                        tint = Color(0xFFF59E0B),
                        modifier = Modifier.size(36.dp)
                    )
                }

                Text(
                    text = "FLAGGED FOR ADMIN REVIEW",
                    color = Color(0xFFFCD34D),
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.sp
                    ),
                    textAlign = TextAlign.Center
                )

                Text(
                    text = "Similar Face Detected",
                    color = Color.White,
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontWeight = FontWeight.ExtraBold
                    ),
                    textAlign = TextAlign.Center
                )

                Text(
                    text = notice.message,
                    color = Color(0xFFE5E7EB),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        lineHeight = 20.sp
                    ),
                    textAlign = TextAlign.Center
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFF1B1910))
                        .border(1.dp, Color(0xFFF59E0B).copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Account: @${notice.flaggedUsername} (Kept Open)",
                        color = Color(0xFF34D399),
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold)
                    )
                    Text(
                        text = "Matched Account: ${notice.matchedMaskedAccount} (${notice.matchPercent}% similarity)",
                        color = Color(0xFFFDE68A),
                        style = MaterialTheme.typography.labelMedium
                    )
                    Text(
                        text = "Withdrawals: Temporarily locked pending review",
                        color = Color(0xFFFCA5A5),
                        style = MaterialTheme.typography.labelMedium
                    )
                }

                Button(
                    onClick = onContinueToApp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("face_review_continue_btn"),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF10B981),
                        contentColor = Color(0xFF04130D)
                    )
                ) {
                    Text("CONTINUE TO APP", fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
                }

                TextButton(
                    onClick = onSignOut,
                    modifier = Modifier.testTag("face_review_sign_out_btn")
                ) {
                    Text("Sign Out & Log Into Existing Account", color = Color(0xFF9CA3AF))
                }
            }
        }
    }
}

