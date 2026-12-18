package com.example.diagnostics

import android.content.Context
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.crashlytics.FirebaseCrashlytics

object CrashReporter {

    private const val TAG = "CrashReporter"

    fun isFirebaseConfigured(context: Context): Boolean {
        return try {
            FirebaseApp.getApps(context.applicationContext).isNotEmpty()
        } catch (_: Throwable) {
            false
        }
    }

    fun initialize(context: Context, collectionEnabled: Boolean) {
        if (!isFirebaseConfigured(context)) return
        try {
            val crashlytics = FirebaseCrashlytics.getInstance()
            crashlytics.isCrashlyticsCollectionEnabled = collectionEnabled
        } catch (t: Throwable) {
            Log.w(TAG, "Unable to initialize Crashlytics", t)
        }
    }

    fun setCollectionEnabled(context: Context, enabled: Boolean) {
        if (!isFirebaseConfigured(context)) return
        try {
            FirebaseCrashlytics.getInstance().isCrashlyticsCollectionEnabled = enabled
        } catch (_: Throwable) {
        }
    }

    fun setCustomKey(context: Context, key: String, value: String) {
        if (!isFirebaseConfigured(context)) return
        try {
            FirebaseCrashlytics.getInstance().setCustomKey(key, value)
        } catch (_: Throwable) {
        }
    }

    fun log(context: Context, message: String) {
        if (!isFirebaseConfigured(context)) return
        try {
            FirebaseCrashlytics.getInstance().log(message)
        } catch (_: Throwable) {
        }
    }

    fun recordNonFatal(context: Context, throwable: Throwable, tag: String = TAG) {
        Log.w(tag, throwable.message ?: "Non-fatal error", throwable)
        if (!isFirebaseConfigured(context)) return
        try {
            FirebaseCrashlytics.getInstance().recordException(throwable)
        } catch (_: Throwable) {
        }
    }
}
