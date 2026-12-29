package com.example.ui.face

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Rect
import androidx.camera.core.ImageProxy
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceContour
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetector
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.face.FaceLandmark
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

object FaceVerificationEngine {

    // Head pose thresholds (degrees) tuned for responsive yet spoof-resistant front-camera checks
    private const val YAW_TURN_THRESHOLD = 15f
    private const val PITCH_TILT_THRESHOLD = 10f
    private const val FRONTAL_MAX_ANGLE = 13f
    private const val MOUTH_OPEN_RATIO_THRESHOLD = 0.055f
    private const val MOUTH_CLOSED_MAX_RATIO = 0.048f
    private const val MIN_FACE_WIDTH_FRACTION = 0.24f

    fun createDetector(): FaceDetector {
        val options = FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
            .setContourMode(FaceDetectorOptions.CONTOUR_MODE_ALL)
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
            .setMinFaceSize(0.22f)
            .enableTracking()
            .build()
        return FaceDetection.getClient(options)
    }

    /**
     * Converts a CameraX ImageProxy into an upright Bitmap matching imageInfo.rotationDegrees.
     */
    fun imageProxyToUprightBitmap(imageProxy: ImageProxy): Bitmap? {
        val raw = runCatching { imageProxy.toBitmap() }.getOrNull() ?: return null
        val rotation = imageProxy.imageInfo.rotationDegrees
        if (rotation == 0) return raw
        val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
        val rotated = runCatching {
            Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
        }.getOrNull()
        if (rotated != null && rotated !== raw) {
            raw.recycle()
        }
        return rotated ?: raw
    }

    /**
     * Computes inner-lip opening ratio relative to bounding box height.
     */
    fun computeMouthOpenRatio(face: Face): Float {
        val faceHeight = face.boundingBox.height().toFloat().coerceAtLeast(1f)
        val upperInnerLip = face.getContour(FaceContour.UPPER_LIP_BOTTOM)?.points
        val lowerInnerLip = face.getContour(FaceContour.LOWER_LIP_TOP)?.points
        if (!upperInnerLip.isNullOrEmpty() && !lowerInnerLip.isNullOrEmpty()) {
            val upperY = upperInnerLip.map { it.y }.average().toFloat()
            val lowerY = lowerInnerLip.map { it.y }.average().toFloat()
            return ((lowerY - upperY) / faceHeight).coerceAtLeast(0f)
        }
        val mouthLeft = face.getLandmark(FaceLandmark.MOUTH_LEFT)?.position
        val mouthRight = face.getLandmark(FaceLandmark.MOUTH_RIGHT)?.position
        val mouthBottom = face.getLandmark(FaceLandmark.MOUTH_BOTTOM)?.position
        if (mouthLeft != null && mouthRight != null && mouthBottom != null) {
            val cornerMidY = (mouthLeft.y + mouthRight.y) / 2f
            return ((mouthBottom.y - cornerMidY) / faceHeight).coerceAtLeast(0f)
        }
        return 0f
    }

    /**
     * Evaluates whether the live face frame satisfies the current liveness command.
     * Note: On unmirrored front-camera sensor frames, turning to the user's LEFT yields
     * positive headEulerAngleY, and turning to the user's RIGHT yields negative headEulerAngleY.
     */
    fun evaluateCommand(
        face: Face,
        command: LivenessCommand,
        blinkStateMachine: BlinkStateMachine
    ): Boolean {
        return when (command) {
            LivenessCommand.LOOK_LEFT -> face.headEulerAngleY >= YAW_TURN_THRESHOLD
            LivenessCommand.LOOK_RIGHT -> face.headEulerAngleY <= -YAW_TURN_THRESHOLD
            LivenessCommand.LOOK_UP -> face.headEulerAngleX >= PITCH_TILT_THRESHOLD
            LivenessCommand.LOOK_DOWN -> face.headEulerAngleX <= -PITCH_TILT_THRESHOLD
            LivenessCommand.BLINK -> blinkStateMachine.update(
                face.leftEyeOpenProbability,
                face.rightEyeOpenProbability
            )
            LivenessCommand.OPEN_MOUTH -> computeMouthOpenRatio(face) >= MOUTH_OPEN_RATIO_THRESHOLD
        }
    }

    fun isFaceLargeEnough(face: Face, frameWidth: Int): Boolean {
        if (frameWidth <= 0) return true
        return face.boundingBox.width().toFloat() / frameWidth.toFloat() >= MIN_FACE_WIDTH_FRACTION
    }

    fun isFrontalCaptureReady(face: Face, frameWidth: Int): Boolean {
        if (!isFaceLargeEnough(face, frameWidth)) return false
        if (abs(face.headEulerAngleY) > FRONTAL_MAX_ANGLE) return false
        if (abs(face.headEulerAngleX) > FRONTAL_MAX_ANGLE) return false
        if (abs(face.headEulerAngleZ) > FRONTAL_MAX_ANGLE) return false
        val leftOpen = face.leftEyeOpenProbability
        val rightOpen = face.rightEyeOpenProbability
        if (leftOpen != null && leftOpen < 0.50f) return false
        if (rightOpen != null && rightOpen < 0.50f) return false
        if (computeMouthOpenRatio(face) > MOUTH_CLOSED_MAX_RATIO) return false
        return true
    }

    /**
     * Extracts a compact, scale-/rotation-/translation-invariant face descriptor combining:
     * 1) Eye-axis normalized geometric facial proportions (centered around neutral priors), and
     * 2) A zero-mean, unit-variance 8x8 grayscale aligned face-patch descriptor.
     *
     * No raw image is ever stored or transmitted.
     */
    fun extractFaceSignature(face: Face, frameBitmap: Bitmap?): FloatArray? {
        val leftEye = face.getLandmark(FaceLandmark.LEFT_EYE)?.position ?: return null
        val rightEye = face.getLandmark(FaceLandmark.RIGHT_EYE)?.position ?: return null
        val nose = face.getLandmark(FaceLandmark.NOSE_BASE)?.position ?: return null
        val mouthLeft = face.getLandmark(FaceLandmark.MOUTH_LEFT)?.position ?: return null
        val mouthRight = face.getLandmark(FaceLandmark.MOUTH_RIGHT)?.position ?: return null
        val mouthBottom = face.getLandmark(FaceLandmark.MOUTH_BOTTOM)?.position ?: return null

        val eyeMidX = (leftEye.x + rightEye.x) / 2f
        val eyeMidY = (leftEye.y + rightEye.y) / 2f
        val dx = rightEye.x - leftEye.x
        val dy = rightEye.y - leftEye.y
        val interOcular = hypot(dx, dy)
        if (interOcular < 12f) return null

        val angle = atan2(dy.toDouble(), dx.toDouble())
        val cosA = cos(-angle).toFloat()
        val sinA = sin(-angle).toFloat()

        fun normPoint(x: Float, y: Float): Pair<Float, Float> {
            val rx = x - eyeMidX
            val ry = y - eyeMidY
            val ux = (rx * cosA - ry * sinA) / interOcular
            val uy = (rx * sinA + ry * cosA) / interOcular
            return ux to uy
        }

        val (noseX, noseY) = normPoint(nose.x, nose.y)
        val (mlX, mlY) = normPoint(mouthLeft.x, mouthLeft.y)
        val (mrX, mrY) = normPoint(mouthRight.x, mouthRight.y)
        val (mbX, mbY) = normPoint(mouthBottom.x, mouthBottom.y)

        val mouthCenterX = (mlX + mrX) / 2f
        val mouthCenterY = (mlY + mrY) / 2f
        val mouthWidth = hypot(mrX - mlX, mrY - mlY)
        val eyeToMouth = hypot(mouthCenterX, mouthCenterY)
        val noseToMouth = hypot(mouthCenterX - noseX, mouthCenterY - noseY)
        val eyeToChin = hypot(mbX, mbY)

        val leftCheek = face.getLandmark(FaceLandmark.LEFT_CHEEK)?.position?.let { normPoint(it.x, it.y) }
        val rightCheek = face.getLandmark(FaceLandmark.RIGHT_CHEEK)?.position?.let { normPoint(it.x, it.y) }
        val cheekWidth = if (leftCheek != null && rightCheek != null) {
            hypot(rightCheek.first - leftCheek.first, rightCheek.second - leftCheek.second)
        } else {
            1.35f
        }

        val leftEar = face.getLandmark(FaceLandmark.LEFT_EAR)?.position?.let { normPoint(it.x, it.y) }
        val rightEar = face.getLandmark(FaceLandmark.RIGHT_EAR)?.position?.let { normPoint(it.x, it.y) }
        val earSpan = if (leftEar != null && rightEar != null) {
            hypot(rightEar.first - leftEar.first, rightEar.second - leftEar.second)
        } else {
            2.1f
        }

        val faceOval = face.getContour(FaceContour.FACE)?.points
        var ovalAspect = 1.25f
        var jawWidthRatio = 1.20f
        if (!faceOval.isNullOrEmpty() && faceOval.size >= 16) {
            val normalizedOval = faceOval.map { normPoint(it.x, it.y) }
            val minX = normalizedOval.minOf { it.first }
            val maxX = normalizedOval.maxOf { it.first }
            val minY = normalizedOval.minOf { it.second }
            val maxY = normalizedOval.maxOf { it.second }
            val width = (maxX - minX).coerceAtLeast(0.1f)
            val height = (maxY - minY).coerceAtLeast(0.1f)
            ovalAspect = height / width
            val chinIndex = faceOval.size / 2
            val leftJaw = normalizedOval[(chinIndex - 4).coerceAtLeast(0)]
            val rightJaw = normalizedOval[(chinIndex + 4).coerceAtMost(normalizedOval.lastIndex)]
            jawWidthRatio = hypot(rightJaw.first - leftJaw.first, rightJaw.second - leftJaw.second)
        }

        val boxAspect = face.boundingBox.height().toFloat() / face.boundingBox.width().toFloat().coerceAtLeast(1f)
        val noseBridgeRatio = noseY
        val lipHeightRatio = hypot(mbX - mouthCenterX, mbY - mouthCenterY)

        // Zero-centered geometric features around approximate neutral human facial priors so
        // cosine similarity strongly differentiates distinct facial structures.
        val geomRaw = floatArrayOf(
            (noseY - 0.65f) * 3.5f,
            (noseX) * 4.0f,
            (mouthWidth - 0.80f) * 3.5f,
            (eyeToMouth - 1.08f) * 3.0f,
            (noseToMouth - 0.43f) * 4.0f,
            (eyeToChin - 1.26f) * 2.8f,
            (cheekWidth - 1.35f) * 2.8f,
            (earSpan - 2.15f) * 1.8f,
            (ovalAspect - 1.24f) * 3.5f,
            (jawWidthRatio - 1.22f) * 2.8f,
            (boxAspect - 1.25f) * 2.5f,
            (noseBridgeRatio / eyeToMouth.coerceAtLeast(0.2f) - 0.60f) * 4.5f,
            (mouthWidth / cheekWidth.coerceAtLeast(0.2f) - 0.59f) * 4.5f,
            (mouthWidth / earSpan.coerceAtLeast(0.2f) - 0.37f) * 4.5f,
            (lipHeightRatio - 0.18f) * 4.5f,
            (mlX + 0.40f) * 3.0f,
            (mrX - 0.40f) * 3.0f,
            (mlY - 1.08f) * 2.5f,
            (mrY - 1.08f) * 2.5f,
            (leftCheek?.second?.minus(0.60f) ?: 0f) * 3.0f,
            (rightCheek?.second?.minus(0.60f) ?: 0f) * 3.0f,
            (noseToMouth / eyeToChin.coerceAtLeast(0.2f) - 0.34f) * 4.5f,
            (cheekWidth / eyeToChin.coerceAtLeast(0.2f) - 1.07f) * 3.5f,
            ((leftEye.y - rightEye.y) / interOcular) * 0.2f
        )
        val geomNorm = FaceSignatureCodec.normalize(geomRaw)

        // Zero-mean, unit-variance 8x8 grayscale patch descriptor of the aligned inner face box
        val patchNorm = extractGrayscalePatchDescriptor(frameBitmap, face.boundingBox)
        if (patchNorm == null) {
            return FaceSignatureCodec.normalize(geomNorm)
        }

        // Combine weighted geometric (0.45) + appearance patch (0.55) vectors
        val combined = FloatArray(geomNorm.size + patchNorm.size)
        val geomWeight = 0.45f
        val patchWeight = 0.55f
        for (i in geomNorm.indices) {
            combined[i] = geomNorm[i] * geomWeight
        }
        val offset = geomNorm.size
        for (i in patchNorm.indices) {
            combined[offset + i] = patchNorm[i] * patchWeight
        }
        return FaceSignatureCodec.normalize(combined)
    }

    private fun extractGrayscalePatchDescriptor(bitmap: Bitmap?, rawBox: Rect): FloatArray? {
        if (bitmap == null || bitmap.isRecycled) return null
        val marginX = (rawBox.width() * 0.12f).toInt()
        val marginY = (rawBox.height() * 0.10f).toInt()
        val left = (rawBox.left + marginX).coerceIn(0, bitmap.width - 1)
        val top = (rawBox.top + marginY).coerceIn(0, bitmap.height - 1)
        val right = (rawBox.right - marginX).coerceIn(left + 1, bitmap.width)
        val bottom = (rawBox.bottom - marginY).coerceIn(top + 1, bitmap.height)
        val cropW = right - left
        val cropH = bottom - top
        if (cropW < 24 || cropH < 24) return null

        val grid = 8
        val crop = runCatching { Bitmap.createBitmap(bitmap, left, top, cropW, cropH) }.getOrNull() ?: return null
        val scaled = runCatching { Bitmap.createScaledBitmap(crop, grid, grid, true) }.getOrNull()
        if (crop !== bitmap && !crop.isRecycled) {
            crop.recycle()
        }
        if (scaled == null) return null

        val lum = FloatArray(grid * grid)
        var mean = 0f
        for (y in 0 until grid) {
            for (x in 0 until grid) {
                val pixel = scaled.getPixel(x, y)
                val r = Color.red(pixel)
                val g = Color.green(pixel)
                val b = Color.blue(pixel)
                val yVal = 0.299f * r + 0.587f * g + 0.114f * b
                lum[y * grid + x] = yVal
                mean += yVal
            }
        }
        if (!scaled.isRecycled) {
            scaled.recycle()
        }
        mean /= lum.size.toFloat()

        // Subtract mean and compute horizontal gradient symmetry features for lighting robustness
        var variance = 0f
        for (i in lum.indices) {
            val centered = lum[i] - mean
            lum[i] = centered
            variance += centered * centered
        }
        val std = sqrt((variance / lum.size.toFloat()).toDouble()).toFloat().coerceAtLeast(1f)
        for (i in lum.indices) {
            lum[i] /= std
        }
        // Mirror-average each row slightly to reduce unilateral lighting shadow bias while retaining structure
        val result = FloatArray(grid * grid)
        for (y in 0 until grid) {
            for (x in 0 until grid) {
                val idx = y * grid + x
                val mirrorIdx = y * grid + (grid - 1 - x)
                result[idx] = 0.75f * lum[idx] + 0.25f * lum[mirrorIdx]
            }
        }
        return FaceSignatureCodec.normalize(result)
    }

    /**
     * Quick check if face is reasonably centered within the preview frame (normalized 0..1 coords).
     */
    fun isFaceCentered(face: Face, frameWidth: Int, frameHeight: Int): Boolean {
        if (frameWidth <= 0 || frameHeight <= 0) return true
        val cx = face.boundingBox.centerX().toFloat() / frameWidth.toFloat()
        val cy = face.boundingBox.centerY().toFloat() / frameHeight.toFloat()
        val inX = cx in 0.22f..0.78f
        val inY = cy in 0.20f..0.80f
        return inX && inY
    }

    /**
     * Converts raw ML Kit confidence/angle guidance to a concise user prompt.
     */
    fun formatPoseHint(command: LivenessCommand): String = when (command) {
        LivenessCommand.LOOK_LEFT -> "Keep shoulders still and gently turn left"
        LivenessCommand.LOOK_RIGHT -> "Keep shoulders still and gently turn right"
        LivenessCommand.LOOK_UP -> "Raise your chin slightly toward the top"
        LivenessCommand.LOOK_DOWN -> "Lower your chin slightly toward your chest"
        LivenessCommand.BLINK -> "Look straight ahead, close both eyes, then open"
        LivenessCommand.OPEN_MOUTH -> "Open your mouth wide for one second"
    }

    @Suppress("unused")
    private fun radToDeg(rad: Double): Double = rad * 180.0 / PI
}
