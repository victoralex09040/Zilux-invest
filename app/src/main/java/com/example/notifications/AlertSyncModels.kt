package com.example.notifications

import android.content.SharedPreferences
import com.example.data.ExternalPaymentGatewayConfig
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory

@JsonClass(generateAdapter = true)
data class CloudBroadcastAlert(
    val id: String,
    val title: String,
    val message: String,
    val ctaUrl: String = "",
    val timestamp: Long = System.currentTimeMillis()
)

object AlertPayloadHelper {
    const val PREFS_NAME = "zelox_prefs"
    const val KEY_LAST_NOTIFIED_ALERT_ID = "last_notified_alert_id"
    const val KEY_LAST_NOTIFIED_ALERT_CONTENT = "last_notified_alert_content"
    const val KEY_LAST_SYNCED_GLOBAL_ALERT_ID = "last_synced_global_alert_id"
    const val KEY_LAST_SYNCED_GLOBAL_ALERT_CONTENT = "last_synced_global_alert_content"
    const val KEY_NOTIFIED_PERSONAL_EVENT_ORDER = "notified_personal_event_order_v1"
    const val KEY_NOTIFIED_ROOM_ID_ORDER = "notified_room_id_order_v1"
    const val KEY_FCM_DEVICE_TOKEN = "fcm_device_token"
    const val KEY_LAST_ACTIVE_USERNAME = "last_active_username"

    const val EXTRA_OPEN_TARGET = "zelox_open_target"
    const val EXTRA_ALERT_ID = "zelox_alert_id"
    const val EXTRA_ALERT_URL = "zelox_alert_url"
    const val TARGET_ALERTS = "alerts"

    private const val MAX_BOUNDED_KEYS = 150
    private const val DELIM = "|||"

    private val moshi: Moshi by lazy {
        try {
            Moshi.Builder().add(KotlinJsonAdapterFactory()).build()
        } catch (_: Throwable) {
            Moshi.Builder().build()
        }
    }
    private val alertAdapter by lazy { moshi.adapter(CloudBroadcastAlert::class.java) }

    fun normalizeContentKey(title: String, message: String): String {
        val cleanTitle = title.trim().lowercase()
        val cleanMessage = message.trim().lowercase()
        return "$cleanTitle:::$cleanMessage"
    }

    fun isNewAlert(
        lastAlertId: String?,
        lastContentKey: String?,
        incomingAlertId: String?,
        title: String,
        message: String
    ): Boolean {
        val cleanTitle = title.trim()
        val cleanMessage = message.trim()
        if (cleanTitle.isBlank() && cleanMessage.isBlank()) return false

        val cleanIncomingId = incomingAlertId?.trim().orEmpty()
        val cleanLastId = lastAlertId?.trim().orEmpty()
        if (cleanIncomingId.isNotBlank() && cleanLastId.isNotBlank()) {
            return cleanIncomingId != cleanLastId
        }

        val incomingContentKey = normalizeContentKey(cleanTitle, cleanMessage)
        val cleanLastContent = lastContentKey?.trim().orEmpty()
        if (cleanLastContent.isNotBlank() && incomingContentKey == cleanLastContent) {
            return false
        }
        return true
    }

    fun shouldNotifyAndRecord(
        prefs: SharedPreferences,
        incomingAlertId: String?,
        title: String,
        message: String
    ): Boolean {
        val lastId = prefs.getString(KEY_LAST_NOTIFIED_ALERT_ID, "")
        val lastContent = prefs.getString(KEY_LAST_NOTIFIED_ALERT_CONTENT, "")
        if (!isNewAlert(lastId, lastContent, incomingAlertId, title, message)) {
            return false
        }
        recordNotifiedAlert(prefs, incomingAlertId, title, message)
        return true
    }

    fun recordNotifiedAlert(
        prefs: SharedPreferences,
        alertId: String?,
        title: String,
        message: String
    ) {
        val editor = prefs.edit()
        val cleanId = alertId?.trim().orEmpty()
        if (cleanId.isNotBlank()) {
            editor.putString(KEY_LAST_NOTIFIED_ALERT_ID, cleanId)
        }
        editor.putString(KEY_LAST_NOTIFIED_ALERT_CONTENT, normalizeContentKey(title, message))
        editor.apply()
    }

    fun shouldSyncGlobalRoomRowAndRecord(
        prefs: SharedPreferences,
        incomingAlertId: String?,
        title: String,
        message: String
    ): Boolean {
        val lastId = prefs.getString(KEY_LAST_SYNCED_GLOBAL_ALERT_ID, "")
        val lastContent = prefs.getString(KEY_LAST_SYNCED_GLOBAL_ALERT_CONTENT, "")
        if (!isNewAlert(lastId, lastContent, incomingAlertId, title, message)) {
            return false
        }
        recordSyncedGlobalAlert(prefs, incomingAlertId, title, message)
        return true
    }

    fun recordSyncedGlobalAlert(
        prefs: SharedPreferences,
        alertId: String?,
        title: String,
        message: String
    ) {
        val editor = prefs.edit()
        val cleanId = alertId?.trim().orEmpty()
        if (cleanId.isNotBlank()) {
            editor.putString(KEY_LAST_SYNCED_GLOBAL_ALERT_ID, cleanId)
        }
        editor.putString(KEY_LAST_SYNCED_GLOBAL_ALERT_CONTENT, normalizeContentKey(title, message))
        editor.apply()
    }

    private fun readBoundedKeys(prefs: SharedPreferences, prefKey: String): MutableList<String> {
        val raw = prefs.getString(prefKey, "").orEmpty()
        if (raw.isBlank()) return mutableListOf()
        return raw.split(DELIM).filter { it.isNotBlank() }.toMutableList()
    }

    private fun writeBoundedKeys(prefs: SharedPreferences, prefKey: String, keys: List<String>) {
        val trimmed = if (keys.size > MAX_BOUNDED_KEYS) {
            keys.takeLast(MAX_BOUNDED_KEYS)
        } else {
            keys
        }
        prefs.edit().putString(prefKey, trimmed.joinToString(DELIM)).apply()
    }

    @Synchronized
    fun shouldEmitPersonalEventAndRecord(
        prefs: SharedPreferences,
        username: String,
        eventKey: String
    ): Boolean {
        val cleanUser = username.trim().lowercase()
        val cleanEvent = eventKey.trim().replace(DELIM, "_")
        if (cleanUser.isBlank() || cleanEvent.isBlank()) return false
        val scopedKey = "$cleanUser::$cleanEvent"
        val current = readBoundedKeys(prefs, KEY_NOTIFIED_PERSONAL_EVENT_ORDER)
        if (scopedKey in current) {
            return false
        }
        current.add(scopedKey)
        writeBoundedKeys(prefs, KEY_NOTIFIED_PERSONAL_EVENT_ORDER, current)
        return true
    }

    @Synchronized
    fun markPersonalEventsSeen(
        prefs: SharedPreferences,
        username: String,
        eventKeys: Collection<String>
    ) {
        val cleanUser = username.trim().lowercase()
        if (cleanUser.isBlank() || eventKeys.isEmpty()) return
        val current = readBoundedKeys(prefs, KEY_NOTIFIED_PERSONAL_EVENT_ORDER)
        var changed = false
        for (rawKey in eventKeys) {
            val cleanEvent = rawKey.trim().replace(DELIM, "_")
            if (cleanEvent.isBlank()) continue
            val scopedKey = "$cleanUser::$cleanEvent"
            if (scopedKey !in current) {
                current.add(scopedKey)
                changed = true
            }
        }
        if (changed) {
            writeBoundedKeys(prefs, KEY_NOTIFIED_PERSONAL_EVENT_ORDER, current)
        }
    }

    @Synchronized
    fun hasRoomNotifBeenShown(prefs: SharedPreferences, notifId: Int): Boolean {
        if (notifId <= 0) return false
        val current = readBoundedKeys(prefs, KEY_NOTIFIED_ROOM_ID_ORDER)
        return notifId.toString() in current
    }

    @Synchronized
    fun recordTrayNotifiedRoomIds(prefs: SharedPreferences, notifIds: Collection<Int>) {
        val validIds = notifIds.filter { it > 0 }.map { it.toString() }
        if (validIds.isEmpty()) return
        val current = readBoundedKeys(prefs, KEY_NOTIFIED_ROOM_ID_ORDER)
        var changed = false
        for (idStr in validIds) {
            if (idStr !in current) {
                current.add(idStr)
                changed = true
            }
        }
        if (changed) {
            writeBoundedKeys(prefs, KEY_NOTIFIED_ROOM_ID_ORDER, current)
        }
    }

    fun resolveGatewayBaseUrl(prefs: SharedPreferences): String {
        val saved = prefs.getString("gateway_base_url", "") ?: ""
        if (saved.isBlank() || saved.contains(ExternalPaymentGatewayConfig.DEPRECATED_PREVIEW_HOST, ignoreCase = true)) {
            return ExternalPaymentGatewayConfig.PRODUCTION_BASE_URL
        }
        return ExternalPaymentGatewayConfig.normalizeBaseUrl(saved)
    }

    fun resolveTargetUserForFcmData(data: Map<String, String>): String? {
        return listOf("targetUser", "targetUsername", "username")
            .firstNotNullOfOrNull { key -> data[key]?.trim()?.takeIf { it.isNotBlank() } }
            ?.lowercase()
    }

    fun shouldDeliverFcmToActiveUser(targetUser: String?, activeUsername: String?): Boolean {
        val cleanTarget = targetUser?.trim()?.lowercase()?.takeIf { it.isNotBlank() }
            ?: return true // Global broadcast
        val cleanActive = activeUsername?.trim()?.lowercase()?.takeIf { it.isNotBlank() }
            ?: return false // Personal alert cannot be shown without an active signed-in user
        return cleanTarget == cleanActive
    }

    fun shouldOpenAlertsTarget(targetExtra: String?): Boolean {
        return targetExtra?.trim()?.equals(TARGET_ALERTS, ignoreCase = true) == true
    }

    fun parseCloudBroadcastAlert(json: String?): CloudBroadcastAlert? {
        if (json.isNullOrBlank()) return null
        return try {
            alertAdapter.fromJson(json)
        } catch (_: Throwable) {
            null
        }
    }

    fun serializeCloudBroadcastAlert(alert: CloudBroadcastAlert): String {
        return alertAdapter.toJson(alert)
    }
}
