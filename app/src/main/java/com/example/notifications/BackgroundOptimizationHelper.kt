package com.example.notifications

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.util.Log

enum class BackgroundRunStatus {
    ALREADY_ACTIVATED,
    BATTERY_OPTIMIZED,
    BACKGROUND_RESTRICTED
}

/**
 * Google Play-compliant evaluator and settings launcher for Zelox's background run state.
 * Combines PowerManager.isIgnoringBatteryOptimizations and ActivityManager.isBackgroundRestricted
 * so Zelox accurately detects whether battery optimization is ON or Already Activated (Unrestricted).
 */
object BackgroundOptimizationHelper {
    private const val TAG = "ZeloxBackgroundOpt"
    const val KEY_BATTERY_PROMPT_DISMISSED = "battery_prompt_dismissed_v1"

    fun resolveBackgroundRunStatus(
        ignoringBatteryOptimizations: Boolean,
        backgroundRestricted: Boolean
    ): BackgroundRunStatus {
        return when {
            backgroundRestricted -> BackgroundRunStatus.BACKGROUND_RESTRICTED
            !ignoringBatteryOptimizations -> BackgroundRunStatus.BATTERY_OPTIMIZED
            else -> BackgroundRunStatus.ALREADY_ACTIVATED
        }
    }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true
        return try {
            val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            powerManager?.isIgnoringBatteryOptimizations(context.packageName) ?: false
        } catch (t: Throwable) {
            Log.w(TAG, "Failed checking battery optimization state: ${t.message}")
            false
        }
    }

    fun isBackgroundRestricted(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false
        return try {
            val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            activityManager?.isBackgroundRestricted ?: false
        } catch (t: Throwable) {
            Log.w(TAG, "Failed checking background restriction state: ${t.message}")
            false
        }
    }

    fun evaluateBackgroundRunStatus(context: Context): BackgroundRunStatus {
        return resolveBackgroundRunStatus(
            ignoringBatteryOptimizations = isIgnoringBatteryOptimizations(context),
            backgroundRestricted = isBackgroundRestricted(context)
        )
    }

    fun isBackgroundRunActivated(context: Context): Boolean {
        return evaluateBackgroundRunStatus(context) == BackgroundRunStatus.ALREADY_ACTIVATED
    }

    fun hasShownInstallPrompt(prefs: SharedPreferences): Boolean =
        prefs.getBoolean(KEY_BATTERY_PROMPT_DISMISSED, false)

    fun markInstallPromptShown(prefs: SharedPreferences) {
        prefs.edit().putBoolean(KEY_BATTERY_PROMPT_DISMISSED, true).apply()
    }

    fun shouldShowBackgroundRunPopup(
        currentRoute: String?,
        cookiesAccepted: Boolean,
        status: BackgroundRunStatus,
        isModalLockedForConfirmation: Boolean,
        alreadyShownOnInstall: Boolean,
        hasBlockingOverlay: Boolean
    ): Boolean {
        val cleanRoute = currentRoute?.trim().orEmpty()
        if (cleanRoute.isBlank() || cleanRoute == "splash") return false
        if (!cookiesAccepted) return false
        if (hasBlockingOverlay) return false

        if (isModalLockedForConfirmation && status == BackgroundRunStatus.ALREADY_ACTIVATED) {
            return true
        }
        if (alreadyShownOnInstall) return false
        return status != BackgroundRunStatus.ALREADY_ACTIVATED
    }

    fun shouldShowBatteryPrompt(context: Context, prefs: SharedPreferences): Boolean {
        return !isBackgroundRunActivated(context) &&
            !hasShownInstallPrompt(prefs)
    }

    fun dismissBatteryPrompt(prefs: SharedPreferences) {
        markInstallPromptShown(prefs)
    }

    /**
     * Opens Zelox's own App Details screen directly so the user immediately sees
     * Battery / App battery usage -> Unrestricted (and OEM Auto-Start if present)
     * instead of scrolling through every app installed on their phone.
     */
    fun openAppBatterySettingsDirect(context: Context): Boolean {
        return try {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", context.packageName, null)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (t: Throwable) {
            Log.w(TAG, "App details settings unavailable, trying battery optimization list: ${t.message}")
            openBatteryOptimizationListSettings(context)
        }
    }

    fun openBatteryOptimizationListSettings(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                return true
            } catch (t: Throwable) {
                Log.w(TAG, "Battery optimization list settings unavailable: ${t.message}")
            }
        }
        return openAppDetailsSettings(context)
    }

    fun openBatteryOptimizationSettings(context: Context): Boolean =
        openAppBatterySettingsDirect(context)

    fun openAppDetailsSettings(context: Context): Boolean {
        return try {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", context.packageName, null)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (t: Throwable) {
            Log.w(TAG, "Failed opening app details settings: ${t.message}")
            false
        }
    }
}
