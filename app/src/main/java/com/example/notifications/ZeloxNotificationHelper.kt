package com.example.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.R

object ZeloxNotificationHelper {
    private const val TAG = "ZeloxNotification"
    const val CHANNEL_BROADCAST_ALERTS = "zelox_broadcast_alerts"
    const val CHANNEL_ACCOUNT_ALERTS = "zelox_account_alerts"
    const val CHANNEL_ROI_UPDATES = "zelox_roi_notifications"

    private const val COLOR_DEEP_OBSIDIAN = 0xFF0D0E11.toInt()
    private val largeIconCache = HashMap<Int, Bitmap>()

    fun channelForCategory(category: String?): String {
        return when (category?.trim()?.uppercase()) {
            "GLOBAL", "BROADCAST" -> CHANNEL_BROADCAST_ALERTS
            "ROI" -> CHANNEL_ROI_UPDATES
            else -> CHANNEL_ACCOUNT_ALERTS
        }
    }

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        try {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val broadcastChannel = NotificationChannel(
                CHANNEL_BROADCAST_ALERTS,
                "Zelox Announcements & Alerts",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Platform-wide announcements, security notices, and urgent alerts"
                enableVibration(true)
            }
            val accountChannel = NotificationChannel(
                CHANNEL_ACCOUNT_ALERTS,
                "Zelox Account & Transaction Alerts",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Deposits, withdrawals, dispute ticket updates, and support replies"
                enableVibration(true)
            }
            val roiChannel = NotificationChannel(
                CHANNEL_ROI_UPDATES,
                "Zelox ROI Notifications",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Channel for daily automated ROI distribution updates"
                enableVibration(true)
            }
            manager.createNotificationChannels(listOf(broadcastChannel, accountChannel, roiChannel))
        } catch (t: Throwable) {
            Log.w(TAG, "Unable to create notification channels: ${t.message}")
        }
    }

    @Synchronized
    private fun buildBrandedLargeIcon(context: Context, ringColorArgb: Int): Bitmap? {
        largeIconCache[ringColorArgb]?.let { cached ->
            if (!cached.isRecycled) return cached
        }
        return try {
            val sizePx = (64 * context.resources.displayMetrics.density).toInt().coerceIn(96, 256)
            val output = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(output)
            val center = sizePx / 2f
            val radius = center - 2f

            // Obsidian circular crest
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_DEEP_OBSIDIAN
                style = Paint.Style.FILL
            }
            canvas.drawCircle(center, center, radius, bgPaint)

            // Crisp outer accent ring matching alert category
            val ringStroke = (sizePx * 0.045f).coerceAtLeast(3f)
            val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = ringColorArgb
                style = Paint.Style.STROKE
                strokeWidth = ringStroke
            }
            canvas.drawCircle(center, center, radius - ringStroke / 2f, ringPaint)

            // Centered full-color 3D Zelox Crystal Logo
            val logoSrc = BitmapFactory.decodeResource(context.resources, R.drawable.ic_zelox_logo)
            if (logoSrc != null) {
                val inset = sizePx * 0.19f
                val destRect = RectF(inset, inset, sizePx - inset, sizePx - inset)
                val imgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                canvas.drawBitmap(logoSrc, null, destRect, imgPaint)
                logoSrc.recycle()
            }

            largeIconCache[ringColorArgb] = output
            output
        } catch (t: Throwable) {
            Log.w(TAG, "Could not build branded notification emblem: ${t.message}")
            null
        }
    }

    fun showAlertNotification(
        context: Context,
        title: String,
        message: String,
        alertId: String? = null,
        ctaUrl: String? = null,
        channelId: String = CHANNEL_BROADCAST_ALERTS,
        category: String? = null,
        deduplicate: Boolean = true
    ): Boolean {
        val styled = ZeloxNotificationFormatter.format(
            rawTitle = title,
            rawMessage = message,
            channelId = channelId,
            rawCategory = category
        )
        if (styled.message.isBlank()) return false

        val prefs = context.getSharedPreferences(AlertPayloadHelper.PREFS_NAME, Context.MODE_PRIVATE)
        if (deduplicate && !AlertPayloadHelper.shouldNotifyAndRecord(prefs, alertId, styled.title, styled.message)) {
            Log.d(TAG, "Skipping duplicate alert notification ($alertId / ${styled.title})")
            return false
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                Log.w(TAG, "POST_NOTIFICATIONS permission not granted; skipping tray notification.")
                return false
            }
        }

        return try {
            ensureChannels(context)
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return false

            val mainActivityClass = Class.forName("com.example.MainActivity")
            val launchIntent = Intent(context, mainActivityClass).apply {
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
                putExtra(AlertPayloadHelper.EXTRA_OPEN_TARGET, AlertPayloadHelper.TARGET_ALERTS)
                if (!alertId.isNullOrBlank()) {
                    putExtra(AlertPayloadHelper.EXTRA_ALERT_ID, alertId.trim())
                }
                if (!ctaUrl.isNullOrBlank()) {
                    putExtra(AlertPayloadHelper.EXTRA_ALERT_URL, ctaUrl.trim())
                }
            }

            val requestCode = ((alertId ?: styled.title).hashCode() and 0x7FFFFFFF).coerceAtLeast(1)
            val pendingIntent = PendingIntent.getActivity(
                context,
                requestCode,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val largeIcon = buildBrandedLargeIcon(context, styled.accentColorArgb)
            val notificationId = ((alertId ?: "${styled.title}::${styled.message}").hashCode() and 0x7FFFFFFF).coerceAtLeast(100)
            val builder = NotificationCompat.Builder(context, channelId)
                .setSmallIcon(R.drawable.ic_zelox_notification)
                .setColor(styled.accentColorArgb)
                .setSubText(styled.subText)
                .setContentTitle(styled.title)
                .setContentText(styled.message)
                .setStyle(
                    NotificationCompat.BigTextStyle()
                        .setBigContentTitle(styled.title)
                        .setSummaryText(styled.summaryText)
                        .bigText(styled.message)
                )
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setDefaults(NotificationCompat.DEFAULT_ALL)
                .setContentIntent(pendingIntent)
                .addAction(R.drawable.ic_zelox_notification, styled.actionLabel, pendingIntent)
                .setAutoCancel(true)

            if (largeIcon != null) {
                builder.setLargeIcon(largeIcon)
            }

            manager.notify(notificationId, builder.build())
            true
        } catch (se: SecurityException) {
            Log.w(TAG, "Notification blocked by OS permission: ${se.message}")
            false
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to post notification: ${t.message}", t)
            false
        }
    }
}
