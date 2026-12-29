package com.example

import android.app.Application
import com.example.diagnostics.AppErrorLogger
import com.example.diagnostics.ErrorCategory
import com.example.notifications.AlertSyncWorker
import com.example.notifications.ZeloxFirebaseInitializer
import com.example.notifications.ZeloxNotificationHelper

class ZeloxApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AppErrorLogger.init(this)
        runCatching {
            ZeloxFirebaseInitializer.ensureFirebaseInitialized(this)
            ZeloxNotificationHelper.ensureChannels(this)
            ZeloxFirebaseInitializer.subscribeToGlobalAlertsTopic(this)
            AlertSyncWorker.schedulePeriodic(this)
        }.onFailure { err ->
            AppErrorLogger.recordThrowable(
                context = this,
                throwable = err,
                category = ErrorCategory.STARTUP,
                screenOrSource = "ZeloxApplication.onCreate"
            )
        }
    }
}
