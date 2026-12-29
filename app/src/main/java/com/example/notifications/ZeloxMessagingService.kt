package com.example.notifications

import android.content.Context
import android.util.Log
import com.example.data.AppDatabase
import com.example.data.Notification
import com.example.ui.SessionGuard
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class ZeloxMessagingService : FirebaseMessagingService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        ZeloxFirebaseInitializer.ensureFirebaseInitialized(applicationContext)
    }

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        Log.d("ZeloxFCM", "Received refreshed FCM token.")
        val prefs = applicationContext.getSharedPreferences(AlertPayloadHelper.PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(AlertPayloadHelper.KEY_FCM_DEVICE_TOKEN, token).apply()
        ZeloxFirebaseInitializer.subscribeToGlobalAlertsTopic(applicationContext)
        AlertSyncWorker.enqueueImmediateSync(applicationContext)
    }

    override fun onMessageReceived(remoteMessage: RemoteMessage) {
        super.onMessageReceived(remoteMessage)
        val data = remoteMessage.data
        val prefs = applicationContext.getSharedPreferences(AlertPayloadHelper.PREFS_NAME, Context.MODE_PRIVATE)
        val activeUser = SessionGuard.normalizeSessionUsername(
            prefs.getString(SessionGuard.PREF_ACTIVE_SESSION_USERNAME, null)
        )
        val targetUser = AlertPayloadHelper.resolveTargetUserForFcmData(data)
        if (!AlertPayloadHelper.shouldDeliverFcmToActiveUser(targetUser, activeUser)) {
            Log.d("ZeloxFCM", "Ignoring targeted FCM notification for $targetUser while active session is $activeUser")
            return
        }

        val title = data["title"]
            ?.takeIf { it.isNotBlank() }
            ?: remoteMessage.notification?.title?.takeIf { it.isNotBlank() }
            ?: "Zelox Official Alert"
        val body = data["body"]
            ?.takeIf { it.isNotBlank() }
            ?: data["message"]?.takeIf { it.isNotBlank() }
            ?: remoteMessage.notification?.body?.takeIf { it.isNotBlank() }
            ?: ""
        val alertId = data["alertId"]
            ?.takeIf { it.isNotBlank() }
            ?: data["id"]?.takeIf { it.isNotBlank() }
            ?: remoteMessage.messageId
        val ctaUrl = data["ctaUrl"]
            ?.takeIf { it.isNotBlank() }
            ?: data["link"]?.takeIf { it.isNotBlank() }
            ?: ""
        val rawCategory = data["category"]?.trim()?.uppercase().orEmpty()
        val resolvedCategory = rawCategory.ifBlank {
            if (targetUser != null) "INFO" else "GLOBAL"
        }
        val channelId = if (targetUser != null) {
            ZeloxNotificationHelper.channelForCategory(resolvedCategory)
        } else {
            ZeloxNotificationHelper.CHANNEL_BROADCAST_ALERTS
        }

        if (body.isNotBlank()) {
            val shouldPersist = if (targetUser != null) {
                AlertPayloadHelper.shouldEmitPersonalEventAndRecord(
                    prefs,
                    targetUser,
                    "fcm_${alertId ?: AlertPayloadHelper.normalizeContentKey(title, body)}"
                )
            } else {
                AlertPayloadHelper.shouldSyncGlobalRoomRowAndRecord(prefs, alertId, title, body)
            }

            ZeloxNotificationHelper.showAlertNotification(
                context = applicationContext,
                title = title,
                message = body,
                alertId = alertId,
                ctaUrl = ctaUrl,
                channelId = channelId,
                category = resolvedCategory,
                deduplicate = true
            )

            if (shouldPersist) {
                // Persist into local Room DB and record ID so ViewModel observer won't re-post
                serviceScope.launch {
                    try {
                        val db = AppDatabase.getDatabase(applicationContext)
                        val rowOwner = targetUser ?: "global"
                        val beforeMaxId = db.notificationDao().getNotificationsForUserOneShot(rowOwner)
                            .maxOfOrNull { it.id } ?: 0
                        db.notificationDao().insertNotification(
                            Notification(
                                username = rowOwner,
                                title = title,
                                description = body,
                                link = ctaUrl,
                                category = resolvedCategory,
                                isRead = false,
                                timestamp = System.currentTimeMillis()
                            )
                        )
                        val insertedIds = db.notificationDao().getNotificationsForUserOneShot(rowOwner)
                            .filter { it.id > beforeMaxId }
                            .map { it.id }
                        AlertPayloadHelper.recordTrayNotifiedRoomIds(prefs, insertedIds)
                    } catch (t: Throwable) {
                        Log.w("ZeloxFCM", "Notice persisting incoming FCM alert locally: ${t.message}")
                    }
                }
            }
        }

        AlertSyncWorker.enqueueImmediateSync(applicationContext)
    }
}
