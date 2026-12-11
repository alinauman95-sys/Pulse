package com.example.system

import android.app.Notification
import android.content.Context
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationManagerCompat

data class CapturedSystemNotification(
    val key: String,
    val packageName: String,
    val appName: String,
    val title: String,
    val text: String,
    val postedAtMs: Long
)

class PulseNotificationListenerService : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        instance = this
    }

    override fun onListenerDisconnected() {
        if (instance === this) {
            instance = null
        }
        super.onListenerDisconnected()
    }

    override fun onDestroy() {
        if (instance === this) {
            instance = null
        }
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val pkg = sbn.packageName.orEmpty()
        if (pkg.isBlank() || pkg == applicationContext.packageName) return

        val notification = sbn.notification ?: return
        val flags = notification.flags
        if ((flags and Notification.FLAG_ONGOING_EVENT) != 0 ||
            (flags and Notification.FLAG_FOREGROUND_SERVICE) != 0 ||
            (flags and Notification.FLAG_GROUP_SUMMARY) != 0
        ) {
            return
        }

        val extras = notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty().take(120)
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim().orEmpty()
        val bodyText = (bigText.ifBlank {
            extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        }).take(260)

        if (title.isBlank() && bodyText.isBlank()) return

        val fingerprint = "$pkg|$title|$bodyText"
        val now = SystemClock.elapsedRealtime()
        val isDuplicate = synchronized(dedupLock) {
            if (fingerprint == lastFingerprint && now - lastPostedElapsedMs < 2000L) {
                true
            } else {
                lastFingerprint = fingerprint
                lastPostedElapsedMs = now
                false
            }
        }
        if (isDuplicate) {
            return
        }

        val appName = resolveAppLabel(pkg)
        val key = sbn.key.orEmpty().take(180)
        if (key.isBlank()) return

        onNotificationCallback?.invoke(
            CapturedSystemNotification(
                key = key,
                packageName = pkg.take(120),
                appName = appName,
                title = title,
                text = bodyText,
                postedAtMs = sbn.postTime.takeIf { it > 0L } ?: System.currentTimeMillis()
            )
        )
    }

    private fun resolveAppLabel(packageName: String): String {
        return runCatching {
            val pm = applicationContext.packageManager
            val info = pm.getApplicationInfo(packageName, 0)
            pm.getApplicationLabel(info).toString().trim().take(48)
        }.getOrDefault(packageName.substringAfterLast('.').replaceFirstChar { it.uppercase() }.take(48))
    }

    companion object {
        @Volatile
        var instance: PulseNotificationListenerService? = null
            private set

        @Volatile
        private var onNotificationCallback: ((CapturedSystemNotification) -> Unit)? = null

        private val dedupLock = Any()

        private var lastFingerprint: String = ""

        private var lastPostedElapsedMs: Long = 0L

        fun setNotificationCallback(callback: ((CapturedSystemNotification) -> Unit)?) {
            onNotificationCallback = callback
        }

        fun dismissByKey(key: String): Pair<Boolean, String> {
            val cleanKey = key.trim()
            if (cleanKey.isBlank()) return false to "Missing notification key"
            val service = instance
                ?: return false to "Enable Notification Access for PulseLink in Target Settings"
            return runCatching {
                service.cancelNotification(cleanKey)
                true to "Notification dismissed on Target"
            }.getOrElse { err ->
                false to (err.localizedMessage ?: "Failed to dismiss notification")
            }
        }

        fun isListenerEnabled(context: Context): Boolean {
            return runCatching {
                NotificationManagerCompat.getEnabledListenerPackages(context)
                    .contains(context.packageName)
            }.getOrDefault(false)
        }
    }
}
