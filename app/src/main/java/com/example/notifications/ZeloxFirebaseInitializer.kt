package com.example.notifications

import android.content.Context
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.FirebaseMessaging

object ZeloxFirebaseInitializer {
    private const val TAG = "ZeloxFirebaseInit"
    const val ZELOX_FCM_TOPIC = "zelox_all_users"

    private const val PROJECT_ID = "gen-lang-client-0073662250"
    private const val APPLICATION_ID = "1:981562954027:android:a0322187e4e1e06bfe356e"
    private const val API_KEY = "AIzaSyBpuozqaPJt_2wIprXb0OqazbMcbqXZ-vg"
    private const val STORAGE_BUCKET = "gen-lang-client-0073662250.firebasestorage.app"
    private const val GCM_SENDER_ID = "981562954027"

    @Synchronized
    fun ensureFirebaseInitialized(context: Context): FirebaseApp? {
        val appContext = context.applicationContext ?: context
        val existing = FirebaseApp.getApps(appContext)
        if (existing.isNotEmpty()) {
            return existing.firstOrNull()
        }
        return try {
            val options = FirebaseOptions.Builder()
                .setProjectId(PROJECT_ID)
                .setApplicationId(APPLICATION_ID)
                .setApiKey(API_KEY)
                .setStorageBucket(STORAGE_BUCKET)
                .setGcmSenderId(GCM_SENDER_ID)
                .build()
            FirebaseApp.initializeApp(appContext, options).also {
                Log.d(TAG, "FirebaseApp initialized programmatically with GCM Sender ID.")
            }
        } catch (t: Throwable) {
            Log.e(TAG, "FirebaseApp initialization error: ${t.message}", t)
            null
        }
    }

    fun subscribeToGlobalAlertsTopic(context: Context) {
        try {
            ensureFirebaseInitialized(context)
            FirebaseMessaging.getInstance()
                .subscribeToTopic(ZELOX_FCM_TOPIC)
                .addOnCompleteListener { task ->
                    if (task.isSuccessful) {
                        Log.d(TAG, "Subscribed to FCM topic '$ZELOX_FCM_TOPIC'")
                    } else {
                        Log.w(TAG, "Topic subscription deferred/unavailable: ${task.exception?.message}")
                    }
                }
        } catch (t: Throwable) {
            Log.w(TAG, "FCM topic subscription skipped: ${t.message}")
        }
    }
}
