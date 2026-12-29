package com.example.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.os.UserManagerCompat

/**
 * Re-arms Zelox alert channels, FCM broadcast topic subscription, and periodic + immediate
 * background alert sync automatically whenever the device finishes booting or the app updates.
 */
class ZeloxBootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (!isSupportedBootAction(action)) return

        val appContext = context.applicationContext ?: context
        if (!UserManagerCompat.isUserUnlocked(appContext)) {
            Log.d(TAG, "User credential storage still locked on $action; deferring until unlock.")
            return
        }

        val pendingResult = goAsync()
        try {
            ZeloxFirebaseInitializer.ensureFirebaseInitialized(appContext)
            ZeloxNotificationHelper.ensureChannels(appContext)
            ZeloxFirebaseInitializer.subscribeToGlobalAlertsTopic(appContext)
            AlertSyncWorker.schedulePeriodic(appContext)
            AlertSyncWorker.enqueueImmediateSync(appContext)
            Log.d(TAG, "Re-armed background alert workers & FCM topic on $action")
        } catch (t: Throwable) {
            Log.w(TAG, "Boot re-arm error on $action: ${t.message}")
        } finally {
            try {
                pendingResult.finish()
            } catch (_: Throwable) {
            }
        }
    }

    companion object {
        private const val TAG = "ZeloxBootReceiver"

        val SUPPORTED_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            "android.intent.action.QUICKBOOT_POWERON",
            "com.htc.intent.action.QUICKBOOT_POWERON"
        )

        fun isSupportedBootAction(action: String?): Boolean {
            return !action.isNullOrBlank() && action in SUPPORTED_ACTIONS
        }
    }
}
