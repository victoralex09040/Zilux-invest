package com.example.ui.face

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.random.Random

enum class LivenessCommand(
    val code: String,
    val instruction: String,
    val shortLabel: String
) {
    LOOK_LEFT("LOOK_LEFT", "Turn your head slowly to the left", "Look Left"),
    LOOK_RIGHT("LOOK_RIGHT", "Turn your head slowly to the right", "Look Right"),
    LOOK_UP("LOOK_UP", "Tilt your head slightly upward", "Look Up"),
    LOOK_DOWN("LOOK_DOWN", "Tilt your head slightly downward", "Look Down"),
    BLINK("BLINK", "Blink both eyes naturally", "Blink"),
    OPEN_MOUTH("OPEN_MOUTH", "Open your mouth briefly", "Open Mouth")
}

object LivenessCommandGenerator {
    const val VERIFY_COMMAND_COUNT = 2

    fun forRegistration(random: Random = Random.Default): List<LivenessCommand> =
        LivenessCommand.entries.shuffled(random)

    fun forVerification(
        count: Int = VERIFY_COMMAND_COUNT,
        random: Random = Random.Default
    ): List<LivenessCommand> {
        val safeCount = count.coerceIn(1, LivenessCommand.entries.size)
        return LivenessCommand.entries.shuffled(random).take(safeCount)
    }
}

enum class BlinkPhase {
    WAITING_FOR_OPEN,
    WAITING_FOR_CLOSE,
    WAITING_FOR_REOPEN,
    COMPLETE
}

/**
 * Requires a full open -> closed -> open transition so a static photograph cannot pass a blink check.
 */
class BlinkStateMachine(
    private val openThreshold: Float = 0.65f,
    private val closedThreshold: Float = 0.30f
) {
    var phase: BlinkPhase = BlinkPhase.WAITING_FOR_OPEN
        private set

    fun reset() {
        phase = BlinkPhase.WAITING_FOR_OPEN
    }

    fun update(leftEyeOpenProb: Float?, rightEyeOpenProb: Float?): Boolean {
        if (leftEyeOpenProb == null || rightEyeOpenProb == null) return false
        val avgOpen = (leftEyeOpenProb + rightEyeOpenProb) / 2f
        val bothClosed = leftEyeOpenProb <= closedThreshold && rightEyeOpenProb <= closedThreshold
        val bothOpen = leftEyeOpenProb >= openThreshold && rightEyeOpenProb >= openThreshold

        phase = when (phase) {
            BlinkPhase.WAITING_FOR_OPEN -> {
                if (bothOpen || avgOpen >= openThreshold) BlinkPhase.WAITING_FOR_CLOSE else phase
            }
            BlinkPhase.WAITING_FOR_CLOSE -> {
                if (bothClosed || avgOpen <= closedThreshold) BlinkPhase.WAITING_FOR_REOPEN else phase
            }
            BlinkPhase.WAITING_FOR_REOPEN -> {
                if (bothOpen || avgOpen >= openThreshold) BlinkPhase.COMPLETE else phase
            }
            BlinkPhase.COMPLETE -> BlinkPhase.COMPLETE
        }
        return phase == BlinkPhase.COMPLETE
    }
}

enum class FaceVerificationMode {
    ENROLL,
    VERIFY
}

enum class FaceMatchDecision {
    ACCEPTED,
    REJECTED,
    INVALID_SIGNATURE
}

object FaceSignatureCodec {
    const val PREFIX_V1 = "v1:"
    const val PREFIX_MFN1 = "mfn1:"
    const val MFN_EMBEDDING_SIZE = 192
    const val DEFAULT_MIN_MATCH_THRESHOLD = 0.75f
    const val DEFAULT_MFN_MATCH_THRESHOLD = 0.62f
    const val MFN_DUPLICATE_FLAG_THRESHOLD = 0.58f
    const val MIN_CONFIGURABLE_THRESHOLD = 0.75f
    const val MAX_CONFIGURABLE_THRESHOLD = 0.95f
    const val REGISTRATION_SAMPLE_FRAMES = 3
    const val VERIFICATION_SAMPLE_FRAMES = 3
    const val DUPLICATE_REVIEW_REASON_PREFIX = "Duplicate face review"

    fun clampThreshold(value: Float): Float {
        if (value.isNaN() || value.isInfinite()) return DEFAULT_MIN_MATCH_THRESHOLD
        return value.coerceIn(MIN_CONFIGURABLE_THRESHOLD, MAX_CONFIGURABLE_THRESHOLD)
    }

    /**
     * Maps the admin threshold (0.75–0.95 for legacy v1) into a calibrated cosine threshold
     * for 192-D MobileFaceNet embeddings (0.58–0.78, defaulting around 0.62).
     */
    fun mfnThresholdFromAdminSetting(adminThreshold: Float): Float {
        val t = clampThreshold(adminThreshold)
        // Linear map: 0.75 -> 0.62, 0.95 -> 0.78
        return (DEFAULT_MFN_MATCH_THRESHOLD + (t - MIN_CONFIGURABLE_THRESHOLD) * 0.80f)
            .coerceIn(0.58f, 0.78f)
    }

    fun mfnDuplicateThresholdFromAdminSetting(adminThreshold: Float): Float {
        val t = clampThreshold(adminThreshold)
        // Slightly lower for review flagging so near-duplicates get reviewed by an admin instead of missed
        return (MFN_DUPLICATE_FLAG_THRESHOLD + (t - MIN_CONFIGURABLE_THRESHOLD) * 0.70f)
            .coerceIn(0.55f, 0.72f)
    }

    fun isMobileFaceNet(encoded: String?): Boolean =
        encoded?.trim()?.startsWith(PREFIX_MFN1) == true

    fun signatureVersion(encoded: String?): String {
        val raw = encoded?.trim().orEmpty()
        return when {
            raw.isBlank() -> ""
            raw.startsWith(PREFIX_MFN1) -> PREFIX_MFN1
            else -> PREFIX_V1
        }
    }

    fun normalize(vector: FloatArray): FloatArray {
        if (vector.isEmpty()) return FloatArray(0)
        var sumSq = 0.0
        for (v in vector) {
            if (v.isNaN() || v.isInfinite()) continue
            sumSq += (v * v).toDouble()
        }
        val norm = sqrt(sumSq).toFloat()
        if (norm <= 1e-6f) return FloatArray(vector.size)
        return FloatArray(vector.size) { i ->
            val v = vector[i]
            if (v.isNaN() || v.isInfinite()) 0f else v / norm
        }
    }

    fun encode(vector: FloatArray): String = encodeWithPrefix(vector, PREFIX_V1)

    fun encodeMobileFaceNet(vector: FloatArray): String {
        if (vector.size != MFN_EMBEDDING_SIZE) return ""
        return encodeWithPrefix(vector, PREFIX_MFN1)
    }

    private fun encodeWithPrefix(vector: FloatArray, prefix: String): String {
        val normalized = normalize(vector)
        if (normalized.isEmpty()) return ""
        val body = normalized.joinToString(separator = ",") { value ->
            val rounded = (value * 10000f).roundToInt() / 10000f
            if (abs(rounded) < 1e-4f) "0" else rounded.toString()
        }
        return "$prefix$body"
    }

    fun decode(encoded: String?): FloatArray? {
        val raw = encoded?.trim().orEmpty()
        if (raw.isBlank()) return null
        val payload = when {
            raw.startsWith(PREFIX_MFN1) -> raw.removePrefix(PREFIX_MFN1)
            raw.startsWith(PREFIX_V1) -> raw.removePrefix(PREFIX_V1)
            else -> raw
        }
        val parts = payload.split(',')
        if (parts.size < 8) return null
        if (raw.startsWith(PREFIX_MFN1) && parts.size != MFN_EMBEDDING_SIZE) return null
        val out = FloatArray(parts.size)
        for (i in parts.indices) {
            val parsed = parts[i].toFloatOrNull() ?: return null
            if (parsed.isNaN() || parsed.isInfinite()) return null
            out[i] = parsed
        }
        return normalize(out)
    }

    fun average(samples: List<FloatArray>): FloatArray? {
        val valid = samples.filter { it.isNotEmpty() }
        if (valid.isEmpty()) return null
        val size = valid.first().size
        if (valid.any { it.size != size }) return null
        val mean = FloatArray(size)
        for (sample in valid) {
            for (i in 0 until size) {
                mean[i] += sample[i]
            }
        }
        val inv = 1f / valid.size.toFloat()
        for (i in 0 until size) {
            mean[i] *= inv
        }
        return normalize(mean)
    }

    /**
     * Computes cosine similarity in [0f, 1f] between two L2-normalized face descriptors.
     */
    fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
        if (a.isEmpty() || b.isEmpty() || a.size != b.size) return 0f
        var dot = 0.0
        var normA = 0.0
        var normB = 0.0
        for (i in a.indices) {
            val va = a[i]
            val vb = b[i]
            if (va.isNaN() || vb.isNaN() || va.isInfinite() || vb.isInfinite()) return 0f
            dot += (va * vb).toDouble()
            normA += (va * va).toDouble()
            normB += (vb * vb).toDouble()
        }
        if (normA <= 1e-12 || normB <= 1e-12) return 0f
        val cosine = (dot / (sqrt(normA) * sqrt(normB))).toFloat()
        return cosine.coerceIn(0f, 1f)
    }

    fun evaluateMatch(
        storedEncoded: String?,
        liveVector: FloatArray,
        minThreshold: Float = DEFAULT_MIN_MATCH_THRESHOLD
    ): Pair<FaceMatchDecision, Float> {
        val stored = decode(storedEncoded) ?: return FaceMatchDecision.INVALID_SIGNATURE to 0f
        if (liveVector.isEmpty() || stored.size != liveVector.size) {
            return FaceMatchDecision.INVALID_SIGNATURE to 0f
        }
        val score = cosineSimilarity(stored, liveVector)
        val threshold = if (isMobileFaceNet(storedEncoded)) {
            mfnThresholdFromAdminSetting(minThreshold)
        } else {
            clampThreshold(minThreshold)
        }
        val decision = if (score >= threshold) FaceMatchDecision.ACCEPTED else FaceMatchDecision.REJECTED
        return decision to score
    }

    fun similarityPercent(score: Float): Int =
        (score.coerceIn(0f, 1f) * 100f).roundToInt().coerceIn(0, 100)

    fun maskUsername(username: String): String {
        val clean = username.trim().removePrefix("@")
        if (clean.length <= 2) return "***"
        if (clean.length <= 4) return "${clean.first()}***${clean.last()}"
        return "${clean.take(2)}***${clean.takeLast(1)}"
    }

    /**
     * Generates 10 deterministic 5-bit locality-sensitive hash (LSH) bucket keys from a normalized
     * face descriptor so Firestore duplicate detection can fetch candidate matches via
     * `whereArrayContainsAny("buckets", ...)` without downloading the full collection.
     */
    fun computeLshBuckets(encoded: String?): List<String> {
        val vector = decode(encoded) ?: return emptyList()
        if (vector.isEmpty()) return emptyList()
        val versionTag = if (isMobileFaceNet(encoded)) "mfn" else "v1"
        val tableCount = 10
        val bitsPerTable = 5
        val buckets = ArrayList<String>(tableCount)
        for (table in 0 until tableCount) {
            var code = 0
            for (bit in 0 until bitsPerTable) {
                var seed = 0x9E3779B97F4A7C15UL.toLong() xor
                    (table.toLong() * 0x517cc1b727220a95L) xor
                    (bit.toLong() * 0x94D049BB133111EBUL.toLong())
                var dot = 0.0
                for (i in vector.indices) {
                    // SplitMix64 step for deterministic Rademacher sign {-1, +1}
                    seed += 0x9E3779B97F4A7C15UL.toLong()
                    var z = seed
                    z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
                    z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
                    z = z xor (z ushr 31)
                    val sign = if ((z and 1L) == 0L) 1.0 else -1.0
                    dot += vector[i] * sign
                }
                if (dot >= 0.0) {
                    code = code or (1 shl bit)
                }
            }
            buckets.add("${versionTag}_t${table}_$code")
        }
        return buckets
    }

    fun findDuplicateFaceMatch(
        candidateEncoded: String,
        existingProfiles: List<FaceRegistryRecord>,
        excludeUsername: String,
        minThreshold: Float = DEFAULT_MIN_MATCH_THRESHOLD
    ): DuplicateFaceMatch? {
        val candidateVersion = signatureVersion(candidateEncoded)
        if (candidateVersion.isBlank()) return null
        val candidateVector = decode(candidateEncoded) ?: return null
        val safeExclude = excludeUsername.trim().removePrefix("@").lowercase()
        val threshold = if (candidateVersion == PREFIX_MFN1) {
            mfnDuplicateThresholdFromAdminSetting(minThreshold)
        } else {
            clampThreshold(minThreshold)
        }

        var bestMatch: DuplicateFaceMatch? = null
        val deduped = LinkedHashMap<String, FaceRegistryRecord>()
        for (record in existingProfiles) {
            val key = record.username.trim().removePrefix("@").lowercase()
            if (key.isBlank() || key == safeExclude || record.signature.isBlank()) continue
            // Never cross-compare different embedding versions (e.g., mfn1: vs legacy v1:)
            if (signatureVersion(record.signature) != candidateVersion) continue
            val prev = deduped[key]
            if (prev == null || record.enrolledAt >= prev.enrolledAt) {
                deduped[key] = record
            }
        }

        for ((cleanKey, record) in deduped) {
            val existingVector = decode(record.signature) ?: continue
            if (existingVector.size != candidateVector.size) continue
            val score = cosineSimilarity(existingVector, candidateVector)
            if (score >= threshold && (bestMatch == null || score > bestMatch.similarity)) {
                bestMatch = DuplicateFaceMatch(
                    matchedUsername = cleanKey,
                    maskedUsername = maskUsername(cleanKey),
                    similarity = score
                )
            }
        }
        return bestMatch
    }
}

data class FaceRegistryRecord(
    val username: String,
    val signature: String,
    val enrolledAt: Long = 0L
)

data class DuplicateFaceMatch(
    val matchedUsername: String,
    val maskedUsername: String,
    val similarity: Float
)

data class DuplicateFaceReviewNotice(
    val flaggedUsername: String,
    val matchedMaskedAccount: String,
    val matchPercent: Int,
    val message: String
)

data class FraudBanNotice(
    val bannedEmail: String,
    val deletedUsername: String,
    val matchedMaskedAccount: String,
    val matchPercent: Int,
    val message: String
)

object BannedEmailCodec {
    const val BANNED_EMAIL_LOGIN_ERROR =
        "This email has already been banned from Zelox due to a duplicate account / fraud violation."
    const val REASON_DUPLICATE_FACE = "DUPLICATE_FACE_FRAUD"

    fun normalizeEmail(raw: String?): String =
        raw?.trim()?.lowercase().orEmpty()

    fun encode(emails: Set<String>): String =
        emails.map { normalizeEmail(it) }
            .filter { it.isNotBlank() }
            .distinct()
            .sorted()
            .joinToString("\n")

    fun decode(raw: String?): Set<String> {
        if (raw.isNullOrBlank()) return emptySet()
        return raw.split('\n', ',', ';')
            .map { normalizeEmail(it) }
            .filter { it.isNotBlank() }
            .toSet()
    }

    fun isBanned(rawEmail: String?, bannedSet: Set<String>): Boolean {
        val clean = normalizeEmail(rawEmail)
        if (clean.isBlank()) return false
        return bannedSet.any { normalizeEmail(it) == clean }
    }
}
