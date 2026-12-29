package com.example.data

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Pure RFC 2898 PBKDF2-HMAC-SHA256 password hasher built on [Mac] so it works identically
 * across Android API 24+ (including devices below API 26 where SecretKeyFactory lacks
 * PBKDF2WithHmacSHA256) and local JVM/Robolectric tests.
 */
object PasswordHasher {
    private const val PREFIX = "pbkdf2_sha256"
    const val DEFAULT_ITERATIONS = 60_000
    private const val SALT_BYTES = 16
    private const val KEY_BYTES = 32
    private const val HMAC_ALGO = "HmacSHA256"

    private val secureRandom = SecureRandom()

    data class VerificationResult(
        val verified: Boolean,
        val needsMigration: Boolean = false,
        val upgradedHash: String? = null
    )

    fun isHashed(stored: String?): Boolean {
        if (stored.isNullOrBlank()) return false
        return stored.startsWith("$PREFIX$")
    }

    fun hashPassword(rawPassword: String, iterations: Int = DEFAULT_ITERATIONS): String {
        val safeIterations = iterations.coerceAtLeast(10_000)
        val salt = ByteArray(SALT_BYTES)
        secureRandom.nextBytes(salt)
        val derived = pbkdf2HmacSha256(
            password = rawPassword.toByteArray(Charsets.UTF_8),
            salt = salt,
            iterations = safeIterations,
            dkLen = KEY_BYTES
        )
        return "$PREFIX$$safeIterations$${encodeBase64(salt)}$${encodeBase64(derived)}"
    }

    suspend fun hashPasswordAsync(rawPassword: String, iterations: Int = DEFAULT_ITERATIONS): String =
        withContext(Dispatchers.Default) {
            hashPassword(rawPassword, iterations)
        }

    fun verifyAndMigrate(rawPassword: String, stored: String): VerificationResult {
        if (stored.isEmpty()) {
            return VerificationResult(verified = false)
        }
        if (!isHashed(stored)) {
            val matchesLegacy = MessageDigest.isEqual(
                rawPassword.toByteArray(Charsets.UTF_8),
                stored.toByteArray(Charsets.UTF_8)
            )
            return if (matchesLegacy) {
                VerificationResult(
                    verified = true,
                    needsMigration = true,
                    upgradedHash = hashPassword(rawPassword)
                )
            } else {
                VerificationResult(verified = false)
            }
        }

        val parts = stored.split("$")
        if (parts.size != 4 || parts[0] != PREFIX) {
            return VerificationResult(verified = false)
        }
        val iterations = parts[1].toIntOrNull()?.takeIf { it > 0 }
            ?: return VerificationResult(verified = false)
        val salt = runCatching { decodeBase64(parts[2]) }.getOrNull()
            ?.takeIf { it.isNotEmpty() }
            ?: return VerificationResult(verified = false)
        val expected = runCatching { decodeBase64(parts[3]) }.getOrNull()
            ?.takeIf { it.isNotEmpty() }
            ?: return VerificationResult(verified = false)

        val actual = pbkdf2HmacSha256(
            password = rawPassword.toByteArray(Charsets.UTF_8),
            salt = salt,
            iterations = iterations,
            dkLen = expected.size
        )
        val matches = MessageDigest.isEqual(actual, expected)
        val needsUpgrade = matches && iterations < DEFAULT_ITERATIONS
        return VerificationResult(
            verified = matches,
            needsMigration = needsUpgrade,
            upgradedHash = if (needsUpgrade) hashPassword(rawPassword) else null
        )
    }

    suspend fun verifyAndMigrateAsync(rawPassword: String, stored: String): VerificationResult =
        withContext(Dispatchers.Default) {
            verifyAndMigrate(rawPassword, stored)
        }

    fun matches(rawPassword: String, stored: String): Boolean =
        verifyAndMigrate(rawPassword, stored).verified

    private fun pbkdf2HmacSha256(
        password: ByteArray,
        salt: ByteArray,
        iterations: Int,
        dkLen: Int
    ): ByteArray {
        val mac = Mac.getInstance(HMAC_ALGO)
        mac.init(SecretKeySpec(password, HMAC_ALGO))
        val hLen = mac.macLength
        val blocks = (dkLen + hLen - 1) / hLen
        val output = ByteArray(blocks * hLen)
        val intBuf = ByteArray(4)

        for (block in 1..blocks) {
            intBuf[0] = ((block ushr 24) and 0xFF).toByte()
            intBuf[1] = ((block ushr 16) and 0xFF).toByte()
            intBuf[2] = ((block ushr 8) and 0xFF).toByte()
            intBuf[3] = (block and 0xFF).toByte()

            mac.update(salt)
            mac.update(intBuf)
            var u = mac.doFinal()
            val t = u.copyOf()

            for (i in 1 until iterations) {
                u = mac.doFinal(u)
                for (j in t.indices) {
                    t[j] = (t[j].toInt() xor u[j].toInt()).toByte()
                }
            }
            System.arraycopy(t, 0, output, (block - 1) * hLen, hLen)
        }
        return if (output.size == dkLen) output else output.copyOf(dkLen)
    }

    private fun encodeBase64(bytes: ByteArray): String =
        Base64.encodeToString(bytes, Base64.NO_WRAP)

    private fun decodeBase64(text: String): ByteArray =
        Base64.decode(text, Base64.NO_WRAP)
}
