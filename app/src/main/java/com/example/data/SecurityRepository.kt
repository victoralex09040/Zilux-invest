package com.example.data

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.util.concurrent.ConcurrentHashMap

class SecurityRepository(context: Context) {
    private val appContext = context.applicationContext

    // Non-sensitive UI preference flags (e.g., whether the walkthrough has been viewed).
    private val metaPrefs: SharedPreferences =
        appContext.getSharedPreferences("zelox_security_meta", Context.MODE_PRIVATE)

    // Process-only ephemeral fallback when Android Keystore is unavailable (never written to plaintext disk).
    private val ephemeralRateLimitStore = ConcurrentHashMap<String, String>()

    // Strictly fail-closed Keystore-backed encrypted preferences — never falls back to plaintext SharedPreferences.
    private val encryptedPrefs: SharedPreferences? by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        try {
            val masterKey = MasterKey.Builder(appContext)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                appContext,
                ENCRYPTED_PREFS_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (e: Throwable) {
            Log.e(TAG, "Encrypted storage unavailable; refusing plaintext fallback: ${e.message}")
            null
        }
    }

    val isEncryptionAvailable: Boolean
        get() = encryptedPrefs != null

    val rateLimiter: AuthRateLimiter by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        AuthRateLimiter(
            readString = { key ->
                encryptedPrefs?.getString(key, null) ?: ephemeralRateLimitStore[key]
            },
            writeString = { key, value ->
                val prefs = encryptedPrefs
                if (prefs != null) {
                    prefs.edit().apply {
                        if (value == null) remove(key) else putString(key, value)
                    }.apply()
                } else {
                    if (value == null) ephemeralRateLimitStore.remove(key)
                    else ephemeralRateLimitStore[key] = value
                }
            }
        )
    }

    fun setSecurityMethod(method: String) {
        metaPrefs.edit().putString("security_method", method).apply()
        encryptedPrefs?.edit()?.putString("security_method", method)?.apply()
    }

    fun getSecurityMethod(): String? {
        metaPrefs.getString("security_method", null)?.let { return it }
        return encryptedPrefs?.getString("security_method", null)?.also { method ->
            metaPrefs.edit().putString("security_method", method).apply()
        }
    }

    fun getCachedSecurityMethodFast(): String? =
        metaPrefs.getString("security_method", null)

    fun setPin(pin: String): Boolean {
        val prefs = encryptedPrefs ?: return false
        prefs.edit().putString("user_pin", pin).apply()
        return true
    }

    fun getPin(): String? = encryptedPrefs?.getString("user_pin", null)

    fun setPattern(pattern: String): Boolean {
        val prefs = encryptedPrefs ?: return false
        prefs.edit().putString("user_pattern", pattern).apply()
        return true
    }

    fun getPattern(): String? = encryptedPrefs?.getString("user_pattern", null)

    fun setFaceData(data: String): Boolean {
        val prefs = encryptedPrefs ?: return false
        prefs.edit().putString("user_face_data", data).apply()
        return true
    }

    fun getFaceData(): String? = encryptedPrefs?.getString("user_face_data", null)

    fun setSavedLogin(identifier: String, password: String, remember: Boolean): Boolean {
        if (!remember) {
            clearSavedLogin()
            return true
        }
        val prefs = encryptedPrefs ?: run {
            // Fail closed: do not persist plaintext passwords when Keystore encryption is unavailable.
            metaPrefs.edit().putBoolean(KEY_REMEMBER_ME, false).apply()
            return false
        }
        metaPrefs.edit().putBoolean(KEY_REMEMBER_ME, true).apply()
        prefs.edit()
            .putString(KEY_SAVED_IDENTIFIER, identifier)
            .putString(KEY_SAVED_PASSWORD, password)
            .apply()
        return true
    }

    fun isRememberMeEnabled(): Boolean = metaPrefs.getBoolean(KEY_REMEMBER_ME, false)

    fun getSavedIdentifier(): String =
        encryptedPrefs?.getString(KEY_SAVED_IDENTIFIER, "").orEmpty()

    fun getSavedPassword(): String =
        encryptedPrefs?.getString(KEY_SAVED_PASSWORD, "").orEmpty()

    fun clearSavedLogin() {
        metaPrefs.edit().putBoolean(KEY_REMEMBER_ME, false).apply()
        encryptedPrefs?.edit()
            ?.remove(KEY_SAVED_IDENTIFIER)
            ?.remove(KEY_SAVED_PASSWORD)
            ?.apply()
    }

    /**
     * One-time migration moving legacy plaintext Remember Me credentials out of `zelox_prefs`
     * into Keystore-backed encrypted storage, scrubbing the legacy plaintext keys immediately.
     */
    fun migrateLegacySavedLogin(legacyPrefs: SharedPreferences) {
        val hasLegacyPass = legacyPrefs.contains("saved_pass")
        val hasLegacyId = legacyPrefs.contains("saved_identifier")
        if (!hasLegacyPass && !hasLegacyId) return

        val remember = legacyPrefs.getBoolean("remember_me", false)
        val legacyId = legacyPrefs.getString("saved_identifier", "").orEmpty()
        val legacyPass = legacyPrefs.getString("saved_pass", "").orEmpty()

        if (remember && legacyId.isNotBlank() && legacyPass.isNotBlank() && isEncryptionAvailable) {
            if (!PasswordHasher.isHashed(legacyPass)) {
                setSavedLogin(legacyId, legacyPass, remember = true)
            }
        }
        legacyPrefs.edit()
            .remove("saved_pass")
            .remove("saved_identifier")
            .remove("remember_me")
            .apply()
    }

    fun setGatewayAdminSession(cookieHeader: String?, bearerToken: String?): Boolean {
        val prefs = encryptedPrefs ?: return false
        prefs.edit().apply {
            val cleanCookie = cookieHeader?.trim()?.takeIf { it.isNotBlank() }
            if (cleanCookie != null) {
                putString(KEY_GATEWAY_ADMIN_COOKIE, cleanCookie)
            } else {
                remove(KEY_GATEWAY_ADMIN_COOKIE)
            }
            val cleanToken = bearerToken?.trim()?.takeIf { it.isNotBlank() }
            if (cleanToken != null) {
                putString(KEY_GATEWAY_ADMIN_TOKEN, cleanToken)
            } else {
                remove(KEY_GATEWAY_ADMIN_TOKEN)
            }
        }.apply()
        return true
    }

    fun getGatewayAdminCookie(): String? =
        encryptedPrefs?.getString(KEY_GATEWAY_ADMIN_COOKIE, null)?.takeIf { it.isNotBlank() }

    fun getGatewayAdminToken(): String? =
        encryptedPrefs?.getString(KEY_GATEWAY_ADMIN_TOKEN, null)?.takeIf { it.isNotBlank() }

    fun clearGatewayAdminSession() {
        encryptedPrefs?.edit()
            ?.remove(KEY_GATEWAY_ADMIN_COOKIE)
            ?.remove(KEY_GATEWAY_ADMIN_TOKEN)
            ?.apply()
    }

    fun markPendingNewAccountTutorial(username: String) {
        val clean = normalizeTutorialUsername(username)
        if (clean.isBlank()) return
        metaPrefs.edit()
            .putString(KEY_PENDING_TUTORIAL_USERNAME, clean)
            .apply()
    }

    fun getPendingNewAccountTutorialUsername(): String? =
        metaPrefs.getString(KEY_PENDING_TUTORIAL_USERNAME, null)
            ?.let(::normalizeTutorialUsername)
            ?.takeIf { it.isNotBlank() }

    fun clearPendingNewAccountTutorial() {
        metaPrefs.edit()
            .remove(KEY_PENDING_TUTORIAL_USERNAME)
            .apply()
    }

    fun hasCompletedDashboardTutorial(username: String): Boolean {
        val clean = normalizeTutorialUsername(username)
        if (clean.isBlank()) return true
        return metaPrefs.getBoolean("$KEY_TUTORIAL_COMPLETED_PREFIX$clean", false)
    }

    fun markDashboardTutorialCompleted(username: String) {
        val clean = normalizeTutorialUsername(username)
        if (clean.isBlank()) return
        metaPrefs.edit()
            .putBoolean("$KEY_TUTORIAL_COMPLETED_PREFIX$clean", true)
            .apply()
        if (getPendingNewAccountTutorialUsername() == clean) {
            clearPendingNewAccountTutorial()
        }
    }

    private fun normalizeTutorialUsername(username: String): String =
        username.trim().removePrefix("@").lowercase(java.util.Locale.US)

    private companion object {
        const val TAG = "SecurityRepository"
        const val ENCRYPTED_PREFS_NAME = "secure_security_prefs"
        const val KEY_REMEMBER_ME = "remember_me_enabled"
        const val KEY_SAVED_IDENTIFIER = "encrypted_saved_identifier"
        const val KEY_SAVED_PASSWORD = "encrypted_saved_password"
        const val KEY_GATEWAY_ADMIN_COOKIE = "gateway_admin_cookie"
        const val KEY_GATEWAY_ADMIN_TOKEN = "gateway_admin_token"
        const val KEY_PENDING_TUTORIAL_USERNAME = "pending_dashboard_tutorial_username"
        const val KEY_TUTORIAL_COMPLETED_PREFIX = "dashboard_tutorial_completed_"
    }
}
