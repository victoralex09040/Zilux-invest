package com.example.ui.face

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Custom animated OPay-style face illustration that continuously demonstrates the active
 * liveness command (turning left/right, tilting up/down, blinking both eyes, or opening mouth).
 */
@Composable
fun AnimatedFaceGuideEmoji(
    command: LivenessCommand,
    modifier: Modifier = Modifier,
    size: Dp = 64.dp,
    accentColor: Color = Color(0xFF10B981),
    glowColor: Color = Color(0xFF34D399)
) {
    val transition = rememberInfiniteTransition(label = "face_guide_${command.code}")

    // Directional smooth motion wave: 0 -> 1 -> 0
    val motion by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = keyframes {
                durationMillis = 1900
                0f at 0 using FastOutSlowInEasing
                1f at 650 using FastOutSlowInEasing
                1f at 1150 using LinearEasing
                0f at 1700 using FastOutSlowInEasing
                0f at 1900
            },
            repeatMode = RepeatMode.Restart
        ),
        label = "face_motion"
    )

    // Natural blink rhythm: open -> quick shut -> open
    val blinkClose by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = keyframes {
                durationMillis = 1800
                0f at 0
                0f at 380
                1f at 540 using FastOutSlowInEasing
                1f at 740
                0f at 920 using FastOutSlowInEasing
                0f at 1300
                1f at 1460 using FastOutSlowInEasing
                0f at 1640 using FastOutSlowInEasing
                0f at 1800
            },
            repeatMode = RepeatMode.Restart
        ),
        label = "face_blink"
    )

    // Smooth chevron pulse for directional guidance
    val arrowPulse by transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 750, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "arrow_pulse"
    )

    Canvas(
        modifier = modifier
            .size(size)
            .semantics { contentDescription = "Animated guide showing: ${command.shortLabel}" }
    ) {
        val w = this.size.width
        val h = this.size.height
        val cx = w / 2f
        val cy = h / 2f
        val faceR = minOf(w, h) * 0.36f

        // Compute directional head tilt / parallax shifts so the face looks like it turns in 3D
        val shiftX = when (command) {
            LivenessCommand.LOOK_LEFT -> -faceR * 0.42f * motion
            LivenessCommand.LOOK_RIGHT -> faceR * 0.42f * motion
            else -> 0f
        }
        val shiftY = when (command) {
            LivenessCommand.LOOK_UP -> -faceR * 0.36f * motion
            LivenessCommand.LOOK_DOWN -> faceR * 0.36f * motion
            else -> 0f
        }
        val headCenter = Offset(cx + shiftX * 0.28f, cy + shiftY * 0.28f)
        val featureCenter = Offset(headCenter.x + shiftX * 0.72f, headCenter.y + shiftY * 0.72f)

        // Subtle outer glow ring
        drawCircle(
            color = accentColor.copy(alpha = 0.16f + 0.10f * arrowPulse),
            radius = faceR * 1.24f,
            center = Offset(cx, cy)
        )

        // 3D-style head base gradient
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xFFFFE082), Color(0xFFF5B731), Color(0xFFD98E10)),
                center = Offset(headCenter.x - faceR * 0.26f, headCenter.y - faceR * 0.28f),
                radius = faceR * 1.55f
            ),
            radius = faceR,
            center = headCenter
        )

        // Crisp head border
        drawCircle(
            color = glowColor.copy(alpha = 0.75f),
            radius = faceR,
            center = headCenter,
            style = Stroke(width = (w * 0.032f).coerceAtLeast(1.5f))
        )

        // Cheek blush marks
        val eyeOffsetX = faceR * 0.36f
        val eyeOffsetY = -faceR * 0.14f
        val leftEyeCenter = Offset(featureCenter.x - eyeOffsetX, featureCenter.y + eyeOffsetY)
        val rightEyeCenter = Offset(featureCenter.x + eyeOffsetX, featureCenter.y + eyeOffsetY)
        val cheekColor = Color(0xFFF87171).copy(alpha = 0.34f)
        drawCircle(
            color = cheekColor,
            radius = faceR * 0.13f,
            center = Offset(leftEyeCenter.x - faceR * 0.10f, featureCenter.y + faceR * 0.20f)
        )
        drawCircle(
            color = cheekColor,
            radius = faceR * 0.13f,
            center = Offset(rightEyeCenter.x + faceR * 0.10f, featureCenter.y + faceR * 0.20f)
        )

        // Eyes (squeeze smoothly shut during BLINK)
        val eyeInk = Color(0xFF1F2937)
        val eyeWidth = faceR * 0.20f
        val eyeHeightOpen = faceR * 0.24f
        val isBlink = command == LivenessCommand.BLINK
        val openness = if (isBlink) (1f - blinkClose).coerceIn(0.06f, 1f) else 1f

        listOf(leftEyeCenter, rightEyeCenter).forEach { eyeCenter ->
            if (isBlink && blinkClose > 0.72f) {
                // Closed happy blink curve
                val arcPath = Path().apply {
                    moveTo(eyeCenter.x - eyeWidth * 0.7f, eyeCenter.y)
                    quadraticTo(
                        eyeCenter.x,
                        eyeCenter.y + faceR * 0.12f,
                        eyeCenter.x + eyeWidth * 0.7f,
                        eyeCenter.y
                    )
                }
                drawPath(
                    path = arcPath,
                    color = eyeInk,
                    style = Stroke(width = (w * 0.042f).coerceAtLeast(2f), cap = StrokeCap.Round)
                )
            } else {
                val hEye = eyeHeightOpen * openness
                drawOval(
                    color = eyeInk,
                    topLeft = Offset(eyeCenter.x - eyeWidth / 2f, eyeCenter.y - hEye / 2f),
                    size = Size(eyeWidth, hEye)
                )
                // Eye highlight glint when open
                if (openness > 0.5f) {
                    drawCircle(
                        color = Color.White,
                        radius = (eyeWidth * 0.22f).coerceAtLeast(1f),
                        center = Offset(eyeCenter.x - eyeWidth * 0.14f, eyeCenter.y - hEye * 0.18f)
                    )
                }
            }
        }

        // Raised eyebrows subtly follow BLINK / OPEN_MOUTH / LOOK_UP
        val browLift = when (command) {
            LivenessCommand.LOOK_UP -> -faceR * 0.08f * motion
            LivenessCommand.OPEN_MOUTH -> -faceR * 0.07f * motion
            else -> 0f
        }
        val browY = featureCenter.y - faceR * 0.36f + browLift
        listOf(-1f, 1f).forEach { side ->
            val bx = featureCenter.x + side * eyeOffsetX
            drawLine(
                color = Color(0xFF78350F).copy(alpha = 0.75f),
                start = Offset(bx - eyeWidth * 0.65f, browY),
                end = Offset(bx + eyeWidth * 0.65f, browY),
                strokeWidth = (w * 0.032f).coerceAtLeast(1.6f),
                cap = StrokeCap.Round
            )
        }

        // Mouth (opens wide into an animated oval during OPEN_MOUTH, smiles otherwise)
        val mouthCenter = Offset(featureCenter.x, featureCenter.y + faceR * 0.34f)
        if (command == LivenessCommand.OPEN_MOUTH) {
            val openAmt = (0.20f + 0.80f * motion).coerceIn(0.2f, 1f)
            val mw = faceR * 0.44f
            val mh = faceR * 0.36f * openAmt
            drawRoundRect(
                color = Color(0xFF450A0A),
                topLeft = Offset(mouthCenter.x - mw / 2f, mouthCenter.y - mh / 2f),
                size = Size(mw, mh),
                cornerRadius = CornerRadius(mw * 0.5f, mh * 0.5f)
            )
            // Subtle tongue inside open mouth
            if (openAmt > 0.45f) {
                drawArc(
                    color = Color(0xFFFB7185),
                    startAngle = 0f,
                    sweepAngle = 180f,
                    useCenter = true,
                    topLeft = Offset(mouthCenter.x - mw * 0.32f, mouthCenter.y - mh * 0.12f),
                    size = Size(mw * 0.64f, mh * 0.60f)
                )
            }
        } else {
            val smileRect = Rect(
                left = mouthCenter.x - faceR * 0.28f,
                top = mouthCenter.y - faceR * 0.18f,
                right = mouthCenter.x + faceR * 0.28f,
                bottom = mouthCenter.y + faceR * 0.16f
            )
            val smilePath = Path().apply {
                arcTo(smileRect, startAngleDegrees = 15f, sweepAngleDegrees = 150f, forceMoveTo = true)
            }
            drawPath(
                path = smilePath,
                color = eyeInk,
                style = Stroke(
                    width = (w * 0.042f).coerceAtLeast(2f),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round
                )
            )
        }

        // Animated directional chevron indicator around the head
        val chevStroke = Stroke(
            width = (w * 0.055f).coerceAtLeast(2.4f),
            cap = StrokeCap.Round,
            join = StrokeJoin.Round
        )
        val chevColor = glowColor.copy(alpha = arrowPulse)
        val arm = w * 0.085f
        when (command) {
            LivenessCommand.LOOK_LEFT -> {
                val tipX = w * 0.06f
                val path = Path().apply {
                    moveTo(tipX + arm, cy - arm)
                    lineTo(tipX, cy)
                    lineTo(tipX + arm, cy + arm)
                }
                drawPath(path, chevColor, style = chevStroke)
            }
            LivenessCommand.LOOK_RIGHT -> {
                val tipX = w * 0.94f
                val path = Path().apply {
                    moveTo(tipX - arm, cy - arm)
                    lineTo(tipX, cy)
                    lineTo(tipX - arm, cy + arm)
                }
                drawPath(path, chevColor, style = chevStroke)
            }
            LivenessCommand.LOOK_UP -> {
                val tipY = h * 0.06f
                val path = Path().apply {
                    moveTo(cx - arm, tipY + arm)
                    lineTo(cx, tipY)
                    lineTo(cx + arm, tipY + arm)
                }
                drawPath(path, chevColor, style = chevStroke)
            }
            LivenessCommand.LOOK_DOWN -> {
                val tipY = h * 0.94f
                val path = Path().apply {
                    moveTo(cx - arm, tipY - arm)
                    lineTo(cx, tipY)
                    lineTo(cx + arm, tipY - arm)
                }
                drawPath(path, chevColor, style = chevStroke)
            }
            else -> Unit
        }
    }
}
